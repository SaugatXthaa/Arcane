package com.arcane.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.arcane.core.store.Settings
import com.arcane.core.store.nowMs
import com.arcane.features.PlayQueue
import com.arcane.features.SleepTimer
import com.arcane.features.SponsorBlockApi
import com.arcane.features.SponsorBlockController
import com.arcane.player.gestures.OsdKind
import com.arcane.player.gestures.doubleTapLabel
import com.arcane.player.gestures.osdValueFromDrag
import com.arcane.player.ui.YouTubeDims
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * YouTubePlayerViewModel — the rebuilt player's state holder (rebuild spec:
 * `player/YouTubePlayerViewModel.kt`). Owns every UI state + effect loop of
 * the player chrome so YouTubePlayer.kt stays pure layout:
 *
 *  · controls visibility + the 3000ms auto-hide ticker (300ms fade)
 *  · the settings-sheet page stack
 *  · gesture feedback (double-tap ripples, OSD, chips, seek bubble)
 *  · hold-2x / hold-seek behavior, chapter stepping
 *  · progress save (5s cadence + on pause), ended → autoplay takeover
 *  · SponsorBlock auto-skip, intro/outro auto-skip
 *  · default speed/quality/captions per episode, volume boost + stable volume
 *  · up-next countdown, sleep-timer firing, on-the-go motion activation
 */
class YouTubePlayerViewModel(
    val engine: PlayerEngine,
    val host: PlayerHost,
) {
    /* ------------------------- compose ui state ------------------------- */

    var controlsVisible by mutableStateOf(true)
    var activityTick by mutableLongStateOf(0L)
    var page by mutableStateOf<PlayerSettingsPage?>(null)
    var toast by mutableStateOf<String?>(null)
    var ripples by mutableStateOf(listOf<DtapRipple>())
    var osd by mutableStateOf<Triple<OsdKind, Float, Int>?>(null)   // (kind, 0..1, side 0 left/1 right)
    var centerChip by mutableStateOf<String?>(null)
    var seekBubble by mutableStateOf<Pair<Double, Double>?>(null)   // (targetSec, deltaSec)
    var locked by mutableStateOf(false)
    var otgActive by mutableStateOf(false)
    var castOpen by mutableStateOf(false)
    var upNext by mutableStateOf(false)
    var countdownSec by mutableIntStateOf(5)
    var upNextDismissed by mutableStateOf(false)
    var holding2x by mutableStateOf(false)
    var zoomScale by mutableFloatStateOf(1f)
    var zoomPan by mutableStateOf(Offset.Zero)
    var brightnessPct by mutableFloatStateOf(1f)
    var lastCaptionTrack by mutableStateOf<String?>(null)
    var showAbout by mutableStateOf(false)

    private var toastJob: Job? = null
    private var chipJob: Job? = null
    private var osdJob: Job? = null
    private var holdSeekJob: Job? = null
    private var holdSeekForward = true
    private var upNextAccumMs = 0

    val state: PlayerState get() = engine.state.value

    /* --------------------------- basic actions --------------------------- */

    fun showToast(text: String) {
        toast = text
        toastJob?.cancel()
        toastJob = pendingClear { toast = null }
    }

    private fun pendingClear(clear: () -> Unit): Job = effectsScope.launch {
        delay(2200)
        clear()
    }

    fun showControls() {
        controlsVisible = true
        activityTick = nowMs()
    }

    fun openSettings(p: PlayerSettingsPage) {
        page = p
        showControls()
    }

    fun closeSettings() {
        page = null
        showControls()
    }

    fun flashChip(text: String?, holdMs: Long = 1000L) {
        centerChip = text
        chipJob?.cancel()
        if (text != null) {
            chipJob = effectsScope.launch {
                delay(holdMs)
                centerChip = null
            }
        }
    }

    fun flashOsd(kind: OsdKind, value: Float, left: Boolean) {
        osd = Triple(kind, value, if (left) 0 else 1)
        osdJob?.cancel()
        osdJob = effectsScope.launch {
            delay(900)
            osd = null
        }
    }

    /* --------------------------- transport --------------------------- */

    fun togglePlayPause() {
        engine.togglePlayPause()
        showControls()
    }

    fun seekTo(ms: Long) {
        engine.seekTo(ms)
        showControls()
    }

    fun seekBy(deltaMs: Long) {
        engine.seekBy(deltaMs)
        showControls()
    }

    fun doDoubleTap(forward: Boolean) {
        if (!Settings.current.doubleTapSkip) return
        val sec = Settings.current.doubleTapSeconds
        engine.seekBy((if (forward) sec else -sec) * 1000L)
        ripples = ripples + DtapRipple(forward, sec, nowMs())
        playerHaptic()
    }

    /** Horizontal drag → scrub preview bubble (committed on release by the
     *  funnel). seekBubble = (deltaSec, targetSec). */
    fun scrubPreview(deltaSec: Double, targetSec: Double) {
        seekBubble = deltaSec to targetSec
    }

    fun scrubCommit(targetSec: Double) {
        seekBubble = null
        engine.seekTo((targetSec * 1000).toLong())
        showControls()
    }

    fun scrubCancel() {
        seekBubble = null
    }

    fun setSpeed(speed: Float) {
        engine.setSpeed(speed)
        Settings.update { it.copy(defaultSpeed = speed) }
        flashChip(speedLabel(speed))
        playerHaptic()
    }

    fun setQuality(q: String) {
        engine.setQuality(q)
        Settings.update { it.copy(defaultQuality = q) }
    }

    fun toggleCaptions() {
        val s = state
        val tracks = s.subtitleTracks.filter { it != "off" }
        if (s.selectedSubtitle != "off") {
            lastCaptionTrack = s.selectedSubtitle
            engine.selectSubtitle("off")
        } else {
            engine.selectSubtitle(lastCaptionTrack ?: tracks.firstOrNull() ?: "off")
        }
    }

    fun toggleLoop() {
        engine.setLoop(!state.loop)
    }

    fun toggleAutoplay() {
        val next = !Settings.current.autoplayNext
        Settings.update { it.copy(autoplayNext = next) }
        showToast(if (next) "Autoplay is on" else "Autoplay is off")
    }

    fun stepChapter(chapters: List<PlayerChapter>, dir: Int) {
        val pos = state.positionMs / 1000.0
        if (dir < 0) {
            var idx = 0
            for (i in chapters.indices.reversed()) {
                if (chapters[i].startSec <= pos) {
                    idx = i
                    break
                }
            }
            val cur = chapters.getOrNull(idx) ?: return
            val prev = chapters.getOrNull(maxOf(0, idx - 1))
            val target = if (pos - cur.startSec > 3.0 || idx == 0) cur.startSec else (prev?.startSec ?: 0.0)
            engine.seekTo((target * 1000).toLong())
        } else {
            val next = chapters.firstOrNull { it.startSec > pos + 0.5 }
            if (next != null) {
                engine.seekTo((next.startSec * 1000).toLong())
            } else if (state.durationMs > 0) {
                engine.seekTo(state.durationMs - 250)
                engine.pause()
            }
        }
        showControls()
    }

    /* --------------------------- hold (2x / seek / pause) --------------------------- */

    fun beginHold(downX: Float, canvasWidth: Float) {
        if (locked || page != null) return
        if (!Settings.current.holdGesture) return
        when (Settings.current.holdAction) {
            "pause" -> engine.togglePlayPause()
            "seek" -> {
                holdSeekForward = downX > canvasWidth / 2f
                holdSeekJob = effectsScope.launch {
                    while (isActive) {
                        engine.seekBy((if (holdSeekForward) 1 else -1) * Settings.current.holdSeekSeconds * 1000L)
                        delay(350)
                    }
                }
            }
            else -> {
                val rate = Settings.current.holdSpeedRate.takeIf { it >= 0.25f } ?: 2f
                engine.setSpeed(rate)
                flashChip("${speedLabel(rate)} speed")
            }
        }
        holding2x = true
        playerHaptic()
    }

    fun endHold() {
        if (!holding2x) return
        holding2x = false
        centerChip = null
        holdSeekJob?.cancel()
        holdSeekJob = null
        if (Settings.current.holdAction == "fast_forward" || Settings.current.holdAction.isBlank()) {
            val restore = Settings.current.defaultSpeed.takeIf { abs(it - 1f) > 0.01f } ?: 1f
            engine.setSpeed(restore)
        }
    }

    /* --------------------------- edge drags --------------------------- */

    fun brightnessDrag(deltaY: Float, canvasHeightPx: Float, current: Float) {
        val v = osdValueFromDrag(current, deltaY, canvasHeightPx)
        brightnessPct = v
        setSystemBrightness(v.coerceIn(0.01f, 1f))
        flashOsd(OsdKind.BRIGHTNESS, v, left = true)
    }

    fun volumeDrag(deltaY: Float, canvasHeightPx: Float, current: Float) {
        val v = osdValueFromDrag(current, deltaY, canvasHeightPx)
        setMediaVolume(v)
        flashOsd(OsdKind.VOLUME, v, left = false)
    }

    fun volumeDragOnLeft(deltaY: Float, canvasHeightPx: Float, current: Float) {
        val v = osdValueFromDrag(current, deltaY, canvasHeightPx)
        setMediaVolume(v)
        flashOsd(OsdKind.VOLUME, v, left = true)
    }

    fun brightnessDragOnRight(deltaY: Float, canvasHeightPx: Float, current: Float) {
        val v = osdValueFromDrag(current, deltaY, canvasHeightPx)
        brightnessPct = v
        setSystemBrightness(v.coerceIn(0.01f, 1f))
        flashOsd(OsdKind.BRIGHTNESS, v, left = false)
    }

    /* --------------------------- pinch zoom --------------------------- */

    fun pinchZoom(baseScale: Float, ratio: Float, centroidDelta: Offset, canvasSize: androidx.compose.ui.unit.IntSize): Float {
        val free = (baseScale * ratio).coerceIn(ZOOM_MIN, ZOOM_MAX)
        zoomScale = free
        if (free > 1.01f) {
            zoomPan = Offset(
                (zoomPan.x + centroidDelta.x).coerceIn(-(free - 1f) * canvasSize.width / 2f, (free - 1f) * canvasSize.width / 2f),
                (zoomPan.y + centroidDelta.y).coerceIn(-(free - 1f) * canvasSize.height / 2f, (free - 1f) * canvasSize.height / 2f),
            )
        } else {
            zoomPan = Offset.Zero
        }
        return free
    }

    fun resetZoom() {
        zoomScale = 1f
        zoomPan = Offset.Zero
    }

    /* --------------------------- miniplayer / actions --------------------------- */

    fun minimizeToMiniplayer() {
        MiniPlayer.minimizePending = true
        controlsVisible = false
        page = null
        // "Keep Playing" off → minimizing pauses (the settings toggle is live)
        if (!Settings.current.keepPlayingMinimized) engine.pause()
        host.onPipEntered()
        showToast("Playing in miniplayer")
        host.onBack()
    }

    fun onSettingsAction(action: String) {
        when (action) {
            "lock" -> {
                page = null
                locked = true
            }
            "pip" -> {
                page = null
                minimizeToMiniplayer()
            }
            "screenshot" -> {
                page = null
                val ok = runCatching { capturePlayerScreenshot(engine) }.getOrDefault(false)
                showToast(if (ok) "Screenshot saved" else "Couldn't capture screenshot")
            }
            "otg" -> {
                page = null
                otgActive = true
            }
            "help" -> {
                page = null
                showToast("Help & feedback — ARCANE player v3.53")
            }
            "about" -> {
                page = null
                showAbout = true
            }
        }
    }

    fun unlock() {
        locked = false
        showControls()
    }

    /* ============================ effect loops ============================ */

    private var effectsScope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    private var started = false
    private val sponsor = SponsorBlockController()
    private var endedHandled = false

    fun startEffects() {
        if (started) return
        started = true
        autoHideLoop()
        progressSaveLoop()
        playbackTicksLoop()
        defaultsLoop()
        otgLoop()
        sponsorBindLoop()
    }

    fun dispose() {
        // cancel every effect loop (the scope is recreated so this VM can be
        // re-armed if the same engine returns to composition later)
        effectsScope.cancel()
        effectsScope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
        started = false
        otgMotionStop()
        runCatching { sponsor.clear() }
        holdSeekJob?.cancel()
        toastJob?.cancel()
        chipJob?.cancel()
        osdJob?.cancel()
    }

    /** Auto-hide — 3000ms of no interaction while playing (spec); paused or
     *  pinned ("keep controls visible") keeps them up; sheet/hold/bubble hold. */
    private fun autoHideLoop() = effectsScope.launch {
        while (isActive) {
            delay(250)
            val s = state
            if (locked) continue
            if (!s.playing) {
                if (!controlsVisible) controlsVisible = true
                continue
            }
            if (Settings.current.keepControlsVisible) continue
            if (!controlsVisible || page != null || holding2x || upNext || seekBubble != null || castOpen || otgActive) continue
            if (nowMs() - activityTick >= YouTubeDims.autoHideMs) controlsVisible = false
        }
    }

    /** Progress save — every 5s while playing + on pause (watch-page resume). */
    private fun progressSaveLoop() = effectsScope.launch {
        var lastPlaying = state.playing
        while (isActive) {
            delay(1000)
            val s = state
            if (s.playing && s.durationMs > 0 && s.positionMs > 0) {
                host.onProgressSave(s.positionMs, s.durationMs)
            }
            if (lastPlaying && !s.playing && s.durationMs > 0 && s.positionMs > 0) {
                host.onProgressSave(s.positionMs, s.durationMs)
            }
            lastPlaying = s.playing
        }
    }

    /** 500ms playback ticks — ended takeover, sleep-at-end, up-next countdown,
     *  SponsorBlock auto-skip, intro/outro auto-skip, ripple cleanup. */
    private fun playbackTicksLoop() = effectsScope.launch {
        while (isActive) {
            delay(500)
            val s = state

            // up-next countdown 5 → 0 (1s cadence — the loop ticks at 500ms),
            // then advance
            if (upNext) {
                upNextAccumMs += 500
                if (upNextAccumMs >= 1000) {
                    upNextAccumMs = 0
                    countdownSec -= 1
                    if (countdownSec <= 0) {
                        upNext = false
                        host.onNextEpisode()
                    }
                }
            }

            // ended → final save + autoplay takeover + sleep-at-end
            if (s.ended && !endedHandled && s.durationMs > 0) {
                endedHandled = true
                if (SleepTimer.waitingForEpisodeEnd) SleepTimer.fireOnEpisodeEnd()
                host.onProgressSave(s.durationMs, s.durationMs)
                host.onEpisodeEnded()
                if (Settings.current.autoplayNext && host.hasNext() &&
                    !SleepTimer.active && !SleepTimer.waitingForEpisodeEnd &&
                    PlayQueue.items.value.isEmpty() && PlayQueue.loopMode.value == "off"
                ) {
                    if (!upNextDismissed) {
                        upNext = true
                        countdownSec = 5
                    }
                }
            }
            if (!s.ended && s.positionMs < 2000) endedHandled = false

            // SponsorBlock auto-skip
            if (Settings.current.sponsorBlock && s.durationMs > 0) {
                val posSec = s.positionMs / 1000.0
                val skip = runCatching {
                    kotlinx.coroutines.withTimeoutOrNull(60L) {
                        sponsor.autoSkipTarget(posSec, Settings.current.sbCategories, Settings.current.sbAutoSkip)
                    }
                }.getOrNull()
                if (skip != null) {
                    engine.seekTo((skip.endSec * 1000).toLong())
                    if (Settings.current.sbSkipNotice) showToast("Skipped ${SponsorBlockApi.categoryLabel(skip.category)}")
                    if (Settings.current.sbSkipSound) playSkipSound()
                }
            }

            // auto-skip intro/outro (settings) — no visible pill
            val posSec2 = s.positionMs / 1000.0
            val intro = host.introWindow()
            val outro = host.outroWindow()
            if (Settings.current.autoSkipIntro && intro != null && intro.second > intro.first &&
                posSec2 >= intro.first - 0.35 && posSec2 < intro.second - 0.35
            ) {
                engine.seekTo(intro.second * 1000)
                showToast("Skipped opening")
            }
            if (Settings.current.autoSkipIntro && outro.second > outro.first && host.hasNext() &&
                posSec2 >= outro.first - 0.35 && posSec2 < outro.second - 0.35
            ) {
                engine.seekTo(outro.second * 1000)
                showToast("Skipped ending")
            }

            // ripple cleanup (700ms life)
            if (ripples.isNotEmpty()) {
                ripples = ripples.filter { nowMs() - it.at < 700 }
            }
        }
    }

    /** Defaults per new episode — speed/quality + default captions + stable volume. */
    private fun defaultsLoop() = effectsScope.launch {
        var lastEp = host.episodeLabel()
        var lastStable: Boolean? = null
        var lastBoost: Float? = null
        var lastSubTracks: List<String>? = null
        while (isActive) {
            delay(600)
            val s = state
            val ep = host.episodeLabel()
            if (ep != lastEp) {
                lastEp = ep
                val d = Settings.current.defaultSpeed
                if (abs(d - 1f) > 0.01f) engine.setSpeed(d)
                val q = Settings.current.defaultQuality
                if (q != "auto" && q.isNotBlank()) engine.setQuality(q)
            }
            if (Settings.current.stableVolume != lastStable) {
                lastStable = Settings.current.stableVolume
                if (lastStable) engine.setVolume(1f) else engine.setVolume(Settings.current.volumeBoost.coerceIn(1f, 2f))
            }
            if (Settings.current.volumeBoost != lastBoost) {
                lastBoost = Settings.current.volumeBoost
                if (!Settings.current.stableVolume) engine.setVolume(lastBoost.coerceIn(1f, 2f))
            }
            if (Settings.current.captionsDefaultOn && s.selectedSubtitle == "off" &&
                s.subtitleTracks.any { it != "off" } && s.subtitleTracks != lastSubTracks
            ) {
                lastSubTracks = s.subtitleTracks
                val want = Settings.current.subLangDefault
                val pick = s.subtitleTracks.firstOrNull { t ->
                    when (want) {
                        "Japanese" -> t.contains("日本") || t.lowercase().contains("japan") || t.lowercase().startsWith("jp")
                        "English" -> t.contains("English") || t.lowercase().startsWith("en")
                        else -> false
                    }
                } ?: s.subtitleTracks.firstOrNull { it != "off" }
                if (pick != null) engine.selectSubtitle(pick)
            }
        }
    }

    /** On-the-go motion activation (60s accumulated movement while playing). */
    private fun otgLoop() = effectsScope.launch {
        var lastOtg = false
        while (isActive) {
            delay(800)
            val want = Settings.current.otgAuto && state.playing
            if (want != lastOtg) {
                lastOtg = want
                if (want) {
                    otgMotionStart { otgActive = true }
                } else {
                    otgMotionStop()
                }
            }
        }
    }

    private fun sponsorBindLoop() = effectsScope.launch {
        var lastKey = ""
        while (isActive) {
            delay(1200)
            val key = host.videoId() + "|" + Settings.current.sponsorBlock
            if (key != lastKey) {
                lastKey = key
                sponsor.bind(if (Settings.current.sponsorBlock) host.videoId() else "", Settings.current.sbCategories)
            }
        }
    }

    /** Reset per-episode dismissal (the up-next card reappears each episode). */
    fun notifyEpisodeChanged() {
        upNextDismissed = false
    }

    fun dismissUpNext() {
        upNext = false
        upNextDismissed = true
    }

    companion object {
        const val ZOOM_MIN = 1f
        const val ZOOM_MAX = 2.5f
    }
}
