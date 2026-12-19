package com.arcane.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.arcane.core.store.Settings
import com.arcane.features.SleepTimer
import com.arcane.features.SponsorBlockApi
import com.arcane.features.SponsorBlockController
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.WebIcon
import com.arcane.ui.components.YtPlayerIcon
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/* ================================================================== */
/* The Arcane player — 1:1 implementation of the YouTube player we     */
/* created (the :ytplayer preview, app/player-sim.tsx). Every control, */
/* gesture, sheet page, overlay and timing below mirrors that spec;    */
/* the previous built-in player and ALL of its settings were removed.  */
/* ================================================================== */

/* ---------------- spec tokens (mirrors the ytplayer constants) ------ */

private val YT_RED = Color(0xFFFF0000)          // accent — dots, switch, rail
private val YT_TRACK = Color(0x33FFFFFF)        // rgba(255,255,255,0.20) — seekbar track
private val YT_BUFFER_TRACK = Color(0x6BFFFFFF) // rgba(255,255,255,0.42) — buffered range
private val YT_WATCHED = Color(0xFFFF0000)      // the watched line — RED (official app: the persistent line is red)
private val PILL_BG = Color(0xB3000000)         // rgba(0,0,0,0.70) — time/chapter pills
private val CENTER_BG = Color(0x80000000)       // rgba(0,0,0,0.50) — center circles
private val SHEET_BG = Color(0xF7212121)        // rgba(33,33,33,0.97) — settings sheet
private val YT_TEXT2 = Color(0xFFBBBBBB)        // #bbb — secondary text in pills
private val YT_ROW_VALUE = Color(0xFFAAAAAA)    // #aaa — sheet row values
private val TOAST_BG = Color(0xF0EEEEEE)        // rgba(238,238,238,0.94)

/** detectTapGestures with an outside-safe signature (used for scrim/blockers). */
private fun Modifier.detectTapGesturesCompat(onTap: () -> Unit): Modifier =
    this.pointerInput(Unit) { detectTapGestures(onTap = { onTap() }) }

private const val AUTO_HIDE_MS = 3_000L         // controls auto-hide while playing
private const val FADE_IN_MS = 200
private const val FADE_OUT_MS = 300
private const val HOLD_MS = 500L                // long-press → hold speed
private const val DBL_TAP_MS = 300L             // double-tap window
private const val VERT_RANGE = 0.7f             // vertical gesture maps 70% of height
private const val ZOOM_DRAG_GAIN = 2.2f         // one-finger zoom gain
private const val ZOOM_MIN = 1f
private const val ZOOM_MAX = 4f

private data class DtapRipple(val forward: Boolean, val at: Long, val sec: Int)

fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSec = ms / 1000
    val h = (totalSec / 3600).toInt()
    val m = ((totalSec % 3600) / 60).toInt()
    val s = (totalSec % 60).toInt()
    return if (h > 0) "$h:${twoPad(m)}:${twoPad(s)}" else "$m:${twoPad(s)}"
}

private fun twoPad(n: Int): String = if (n < 10) "0$n" else "$n"

fun speedLabel(s: Float): String =
    if (abs(s - 1f) < 0.01f) "Normal"
    else if (abs(s - s.roundToInt()) < 0.01f) "${s.roundToInt()}x"
    else "${(s * 100).roundToInt() / 100.0}x"

/** One chapter segment — built from the episode's Intro/Outro windows so the
 *  center transport, chapter pill and progress gaps behave exactly like the
 *  ytplayer reference with its CHAPTERS list. */
private data class PlayerChapter(val startSec: Double, val endSec: Double, val title: String)

private fun buildPlayerChapters(
    introWin: Pair<Long, Long>?,
    outroWin: Pair<Long, Long>,
    durationMs: Long,
    episodeTitle: String,
): List<PlayerChapter> {
    val durSec = durationMs / 1000.0
    if (durSec <= 0.0) return emptyList()
    val intro = introWin?.takeIf { it.second > it.first && it.first / 1000.0 < durSec }
    val outro = outroWin.takeIf { it.second > it.first && it.first / 1000.0 < durSec && (intro == null || it.first != intro.first) }
    val introEnd = intro?.second?.div(1000.0)
    val outroStart = outro?.first?.div(1000.0)
    return when {
        introEnd != null && outroStart != null && outroStart > introEnd -> listOf(
            PlayerChapter(0.0, introEnd, "Intro"),
            PlayerChapter(introEnd, outroStart, episodeTitle),
            PlayerChapter(outroStart, durSec, "Outro"),
        )
        introEnd != null -> listOf(
            PlayerChapter(0.0, introEnd, "Intro"),
            PlayerChapter(introEnd, durSec, episodeTitle),
        )
        outroStart != null -> listOf(
            PlayerChapter(0.0, outroStart, episodeTitle),
            PlayerChapter(outroStart, durSec, "Outro"),
        )
        else -> listOf(PlayerChapter(0.0, durSec, episodeTitle))
    }
}

/** Settings sheet pages — exactly the ytplayer spec pages. */
private enum class PlayerSettingsPage { MAIN, QUALITY, SPEED, CAPTIONS, AUDIO, SLEEP, MORE, ONTHEGO }

/* ================================================================== */
/* ArcanePlayer                                                        */
/* ================================================================== */

@Composable
fun ArcanePlayer(
    engine: PlayerEngine,
    host: PlayerHost,
    modifier: Modifier = Modifier,
    startFullscreen: Boolean = false,
    fullscreenState: MutableState<Boolean>? = null,
) {
    val state by engine.state.collectAsState()
    val activeCues by engine.activeCues.collectAsState()
    val scope = rememberCoroutineScope()
    val viewConfig = LocalViewConfiguration.current

    /* ---- player-local toast (spec light pill, bottom-center) ---- */
    var playerToast by remember { mutableStateOf<String?>(null) }
    var toastJob by remember { mutableStateOf<Job?>(null) }
    fun showToast(text: String) {
        playerToast = text
        toastJob?.cancel()
        toastJob = scope.launch {
            delay(2200)
            playerToast = null
        }
    }

    /* ---- controls + sheet state ---- */
    var controlsVisible by remember { mutableStateOf(true) }
    var activityTick by remember { mutableLongStateOf(0L) }
    fun showControls() {
        controlsVisible = true
        activityTick = com.arcane.core.store.nowMs()
    }
    var page by remember { mutableStateOf<PlayerSettingsPage?>(null) }   // null = closed
    fun openSettings(p: PlayerSettingsPage) {
        page = p
        showControls()
    }

    /* ---- feedback (spec overlays) ---- */
    var ripples by remember { mutableStateOf(listOf<DtapRipple>()) }
    var zoomChip by remember { mutableStateOf<String?>(null) }
    var speedChip by remember { mutableStateOf<String?>(null) }
    var seekBubble by remember { mutableStateOf<Pair<Double, Double>?>(null) } // (targetSec, deltaSec)
    var osd by remember { mutableStateOf<Triple<String, Float, Int>?>(null) }  // (kind, value0..1, side: 0 left / 1 right)
    var chipJob by remember { mutableStateOf<Job?>(null) }
    fun flashChip(text: String?, holdMs: Long = 1000L) {
        zoomChip = null
        speedChip = if (text != null && holdMs > 900L) text else null
        zoomChip = if (text != null && holdMs <= 900L) text else null
        chipJob?.cancel()
        if (text != null) {
            chipJob = scope.launch {
                delay(holdMs)
                zoomChip = null
                speedChip = null
            }
        }
    }
    fun fadeFeedback() {
        chipJob?.cancel()
        chipJob = scope.launch {
            delay(1000)
            zoomChip = null
            speedChip = null
        }
    }

    /* ---- brightness / volume / zoom ---- */
    var brightnessPct by remember { mutableFloatStateOf(1f) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var zoomPan by remember { mutableStateOf(Offset.Zero) }
    var locked by remember { mutableStateOf(false) }
    var otgActive by remember { mutableStateOf(false) }
    // the player canvas size — set by the root Box (or its rotated fallback)
    var size by remember { mutableStateOf(IntSize.Zero) }
    // the WINDOW size — stays portrait in the fallback, drives the rotated canvas
    var windowSize by remember { mutableStateOf(IntSize.Zero) }

    /* ---- fullscreen (HOISTED when the page provides fullscreenState) ---- */
    var fullscreenLocal by remember { mutableStateOf(startFullscreen) }
    val fullscreen: Boolean = fullscreenState?.value ?: fullscreenLocal
    fun setFullscreen(v: Boolean) {
        if (fullscreenState != null) fullscreenState.value = v else fullscreenLocal = v
    }
    var rotatedFullscreen by remember { mutableStateOf(false) }
    // portrait media (h > w) keeps the phone upright in fullscreen
    val mediaPortrait = state.videoW > 0 && state.videoH > 0 && state.videoH > state.videoW

    /* ---- up next / autoplay countdown ---- */
    var upNext by remember { mutableStateOf(false) }
    var countdownSec by remember { mutableIntStateOf(5) }
    var upNextDismissed by remember { mutableStateOf(false) }
    var endedHandled by remember { mutableStateOf(false) }

    // the Up-next card reappears for each new episode after a dismissal
    LaunchedEffect(host.epNumber(), host.videoId()) { upNextDismissed = false }

    /* ---- captions memory (CC toggle) ---- */
    var lastCaptionTrack by remember { mutableStateOf<String?>(null) }
    var castOpen by remember { mutableStateOf(false) }
    var autoFsDone by remember { mutableStateOf(false) }
    // hold-to-seek ticker (holdAction "seek" repeats while the finger is down)
    var holdSeekJob by remember { mutableStateOf<Job?>(null) }
    var holdSeekForward by remember { mutableStateOf(true) }

    /* ---- hold speed (long-press) ---- */
    var holding2x by remember { mutableStateOf(false) }
    var holdSpeed by remember { mutableFloatStateOf(2f) }

    /* ---- single-tap pending toggle (spec: 300ms confirm window) ---- */
    var pendingTapJob by remember { mutableStateOf<Job?>(null) }
    var lastTapAt by remember { mutableLongStateOf(0L) }
    var lastTapX by remember { mutableFloatStateOf(0f) }
    var lastTapY by remember { mutableFloatStateOf(0f) }

    /* ---- chapters (Intro / episode / Outro windows) ---- */
    val posSecNow = state.positionMs / 1000.0
    val playerChapters = buildPlayerChapters(host.introWindow(), host.outroWindow(), state.durationMs, host.title())
    val currentChapter = run {
        var found: PlayerChapter? = null
        for (c in playerChapters) if (c.startSec <= posSecNow) found = c
        found ?: playerChapters.firstOrNull()
    }
    val chapterName = currentChapter?.title

    /* ---- SponsorBlock engine (auto-skip only — no markers, no sheet:
            the created player's chrome has neither) ---- */
    val sponsor = remember { SponsorBlockController() }
    val sbSegments by sponsor.segments.collectAsState()
    LaunchedEffect(host.videoId(), Settings.current.sponsorBlock, Settings.current.sbCategories) {
        sponsor.bind(if (Settings.current.sponsorBlock) host.videoId() else "", Settings.current.sbCategories)
    }
    DisposableEffect(Unit) {
        onDispose { sponsor.clear() }
    }
    LaunchedEffect(state.positionMs, state.durationMs, sbSegments, Settings.current.sponsorBlock) {
        if (!Settings.current.sponsorBlock || state.durationMs <= 0L) return@LaunchedEffect
        val posSec = state.positionMs / 1000.0
        val skip = runCatching {
            kotlinx.coroutines.withTimeoutOrNull(60L) {
                sponsor.autoSkipTarget(posSec, Settings.current.sbCategories, Settings.current.sbAutoSkip)
            }
        }.getOrNull()
        if (skip != null) {
            engine.seekTo((skip.endSec * 1000).toLong())
            if (Settings.current.sbSkipNotice) showToast("Skipped ${SponsorBlockApi.categoryLabel(skip.category)}")
            if (Settings.current.sbSkipSound) com.arcane.player.playSkipSound()
        }
    }

    /* ---- minimize to the floating window (spec chevron / PiP) ---- */
    fun minimizeToMiniplayer() {
        MiniPlayer.minimizePending = true
        controlsVisible = false
        page = null
        // "Keep Playing" off → minimizing pauses (ytkace toggle is live)
        if (!Settings.current.keepPlayingMinimized) engine.pause()
        host.onPipEntered()
        showToast("Playing in miniplayer")
        host.onBack()
    }

    /* ---- fullscreen ---- */
    fun enterFullscreen() {
        page = null
        setFullscreen(true)
        host.onFullscreenChanged(true)
        if (mediaPortrait) {
            rotatedFullscreen = false
        } else {
            // landscape chrome immediately; the native rotation runs in
            // parallel (and the fsFallback below guarantees the full-screen
            // look even if the OS refuses the rotate request)
            rotatedFullscreen = true
        }
        enterImmersiveFullscreen(!mediaPortrait)
    }

    fun exitFullscreen() {
        page = null
        setFullscreen(false)
        exitImmersiveFullscreen()
        host.onFullscreenChanged(false)
    }

    /* ---- rotation state survives the fullscreen slot-swap ----
       The watch page swaps the inline player for a fullscreen-slot player the
       instant fullscreen turns on (a different composition slot = fresh
       remember{} state). A remembered rotatedFullscreen silently reset to
       false inside the new instance: fullscreen then kept the portrait chrome,
       the rotation request was never re-issued and fsFallback (which requires
       rotatedFullscreen) never armed — the exact "no full screen mode" state
       in the user's screenshots. The flag is DERIVED from the hoisted state so
       every new instance heals itself, and the native immersive call is
       re-issued too (the old instance's request can be lost mid-swap). */
    LaunchedEffect(fullscreen, mediaPortrait) {
        rotatedFullscreen = fullscreen && !mediaPortrait
        if (com.arcane.player.SystemPip.active) return@LaunchedEffect
        if (fullscreen) enterImmersiveFullscreen(!mediaPortrait) else exitImmersiveFullscreen()
    }

    LaunchedEffect(startFullscreen) {
        if (startFullscreen) {
            host.onFullscreenChanged(true)
            setFullscreen(true)
            enterImmersiveFullscreen(!mediaPortrait)
        }
    }

    /* ---- fullscreen guarantee (iOS rotate-request safety net) ----
       When the OS rotation request is refused (some containers/sideload
       paths reject scene geometry updates), the window stays portrait
       while the landscape chrome is already up — the user would see the
       video letterboxed mid-screen with the chrome squeezed at the top.
       After a short grace (native rotation normally lands in <300ms) a
       still-portrait window flips the whole player into a self-rotated
       landscape canvas — the video fills the screen either way. */
    var fsFallback by remember { mutableStateOf(false) }
    LaunchedEffect(fullscreen, rotatedFullscreen, mediaPortrait, windowSize) {
        fsFallback = false
        if (fullscreen && rotatedFullscreen && !mediaPortrait) {
            delay(700)
            // native rotation succeeded → the window is already landscape;
            // a late rotation also lands here (windowSize re-runs the effect)
            fsFallback = windowSize.height > windowSize.width
        }
    }

    // entering/leaving a stage resets the zoom matrix (TextureView parity)
    LaunchedEffect(fullscreen, rotatedFullscreen) {
        zoomScale = 1f
        zoomPan = Offset.Zero
    }

    /* ---- auto-hide (3s while playing; "keep controls visible" pins them) ---- */
    LaunchedEffect(controlsVisible, activityTick, state.playing, page, holding2x, upNext, seekBubble, locked) {
        if (locked) return@LaunchedEffect
        if (!state.playing) {
            controlsVisible = true
            return@LaunchedEffect
        }
        if (Settings.current.keepControlsVisible) return@LaunchedEffect
        if (!controlsVisible || page != null || holding2x || upNext || seekBubble != null) return@LaunchedEffect
        delay(AUTO_HIDE_MS)
        if (page == null && !holding2x && !upNext && seekBubble == null) controlsVisible = false
    }

    /* ---- up-next countdown 5 → 0, then advance ---- */
    LaunchedEffect(upNext) {
        if (!upNext) return@LaunchedEffect
        countdownSec = 5
        while (countdownSec > 0) {
            delay(1000)
            if (!upNext) return@LaunchedEffect
            countdownSec -= 1
        }
        upNext = false
        host.onNextEpisode()
    }

    /* ---- ended → final save + episode-ended + autoplay takeover ---- */
    LaunchedEffect(state.ended, state.durationMs) {
        if (state.ended && !endedHandled && state.durationMs > 0) {
            endedHandled = true
            host.onProgressSave(state.durationMs, state.durationMs)
            host.onEpisodeEnded()
            if (Settings.current.autoplayNext && host.hasNext() &&
                !SleepTimer.active && !SleepTimer.waitingForEpisodeEnd &&
                com.arcane.features.PlayQueue.items.value.isEmpty() &&
                com.arcane.features.PlayQueue.loopMode.value == "off"
            ) upNext = true
        }
        if (!state.ended && state.positionMs < 2000) endedHandled = false
    }

    // hide the autoplay countdown card (ytkace "remove autoplay prompts")
    val showCountdown = upNext && !Settings.current.hideUpNextPrompt

    /* ---- progress save — every 5s while playing + on pause ---- */
    LaunchedEffect(state.playing) {
        while (state.playing) {
            delay(5000)
            val s = engine.state.value
            if (s.playing && s.durationMs > 0) host.onProgressSave(s.positionMs, s.durationMs)
        }
    }
    LaunchedEffect(state.playing) {
        if (!state.playing) {
            val s = engine.state.value
            if (s.durationMs > 0 && s.positionMs > 0) host.onProgressSave(s.positionMs, s.durationMs)
        }
    }

    /* ---- auto-skip intro/outro (settings) — no visible pill (spec) ---- */
    LaunchedEffect(state.positionMs, state.durationMs) {
        val posSec = state.positionMs / 1000.0
        val intro = host.introWindow()
        val outro = host.outroWindow()
        val s = Settings.current
        if (s.autoSkipIntro && intro != null && intro.second > intro.first &&
            posSec >= intro.first - 0.35 && posSec < intro.second - 0.35
        ) {
            engine.seekTo(intro.second * 1000)
            showToast("Skipped opening")
        }
        if (s.autoSkipIntro && outro.second > outro.first && host.hasNext() &&
            posSec >= outro.first - 0.35 && posSec < outro.second - 0.35
        ) {
            engine.seekTo(outro.second * 1000)
            showToast("Skipped ending")
        }
    }

    /* ---- sleep timer firing ---- */
    val sleepRemainingSec by SleepTimer.remainingSec

    /* ---- volume boost above 100% (software gain; iOS caps at hardware) ---- */
    LaunchedEffect(Settings.current.volumeBoost) {
        val b = Settings.current.volumeBoost
        if (b > 1f) engine.setVolume(b.coerceIn(1f, 2f)) else engine.setVolume(1f)
    }

    /* ---- default speed / quality on every new episode ---- */
    LaunchedEffect(host.episodeLabel()) {
        val d = Settings.current.defaultSpeed
        if (abs(d - 1f) > 0.01f) engine.setSpeed(d)
        val q = Settings.current.defaultQuality
        if (q != "auto" && q.isNotBlank()) engine.setQuality(q)
    }

    /* ---- default captions (ytkace default captions + language) ---- */
    LaunchedEffect(state.subtitleTracks, Settings.current.captionsDefaultOn) {
        if (!Settings.current.captionsDefaultOn) return@LaunchedEffect
        if (state.selectedSubtitle == "off" && state.subtitleTracks.any { it != "off" }) {
            val want = Settings.current.subLangDefault
            fun matches(t: String): Boolean = when (want) {
                "Japanese" -> t.contains("日本") || t.lowercase().contains("japan") || t.lowercase().startsWith("jp")
                "English" -> t.contains("English") || t.lowercase().startsWith("en")
                else -> false
            }
            val pick = state.subtitleTracks.firstOrNull { it != "off" && matches(it) }
                ?: state.subtitleTracks.firstOrNull { it != "off" }
            pick?.let { engine.selectSubtitle(it) }
        }
    }

    /* ---- PiP eligibility (system PiP on Home press) ---- */
    DisposableEffect(Unit) {
        PipGate.eligible = false
        onDispose {
            PipGate.eligible = false
            runCatching { exitImmersiveFullscreen() }
            otgMotionStop()
            val s = engine.state.value
            if (s.durationMs > 0 && s.positionMs > 3000) host.onProgressSave(s.positionMs, s.durationMs)
        }
    }
    LaunchedEffect(state.playing, state.ended, state.videoW, state.videoH) {
        PipGate.eligible = state.playing && !state.ended && Settings.current.autoPip
        if (state.videoW > 0 && state.videoH > 0) {
            PipGate.aspect = state.videoW.toFloat() / state.videoH.toFloat()
        }
    }

    /* ---- auto fullscreen when playback starts (ytkace auto fullscreen) ---- */
    LaunchedEffect(state.playing, state.videoW) {
        if (Settings.current.autoFullscreen && state.playing && !autoFsDone &&
            state.videoW > 0 && !fullscreen && page == null
        ) {
            autoFsDone = true
            enterFullscreen()
        }
    }

    /* ---- on-the-go motion tracking (60s of movement auto-activates) ---- */
    LaunchedEffect(state.playing, Settings.current.otgAuto, locked, page, otgActive) {
        if (state.playing && Settings.current.otgAuto && !locked && page == null && !otgActive) {
            otgMotionStart { otgActive = true }
        } else {
            otgMotionStop()
        }
    }

    /* ---- sleep at episode end (ytkace) — fires here on ended ---- */
    LaunchedEffect(state.ended) {
        if (state.ended && SleepTimer.waitingForEpisodeEnd) {
            SleepTimer.fireOnEpisodeEnd()
        }
    }

    /* ---- hold speed (long-press 2x) ---- */
    fun beginHold(downX: Float) {
        if (locked || page != null) return
        if (!Settings.current.holdGesture) return
        holdSpeed = Settings.current.holdSpeedRate.takeIf { it >= 0.25f } ?: 2f
        when (Settings.current.holdAction) {
            "pause" -> engine.togglePlayPause()
            "seek" -> {
                // left side rewinds, right side advances (per-tick while held)
                holdSeekForward = downX > size.width / 2f
                holdSeekJob = scope.launch {
                    while (true) {
                        engine.seekBy((if (holdSeekForward) 1 else -1) * Settings.current.holdSeekSeconds * 1000L)
                        delay(350)
                    }
                }
            }
            else -> {
                engine.setSpeed(holdSpeed)
                speedChip = "${speedLabel(holdSpeed)} speed"
            }
        }
        holding2x = true
        playerHaptic()
    }

    fun endHold() {
        if (!holding2x) return
        holding2x = false
        speedChip = null
        holdSeekJob?.cancel()
        holdSeekJob = null
        if (Settings.current.holdAction == "fast_forward" || Settings.current.holdAction.isBlank()) {
            val restore = Settings.current.defaultSpeed.takeIf { abs(it - 1f) > 0.01f } ?: 1f
            engine.setSpeed(restore)
        }
    }

    fun doDoubleTap(forward: Boolean) {
        if (!Settings.current.doubleTapSkip) return
        val sec = Settings.current.doubleTapSeconds
        engine.seekBy((if (forward) sec else -sec) * 1000L)
        ripples = ripples + DtapRipple(forward, com.arcane.core.store.nowMs(), sec)
        playerHaptic()
    }

    // ytplayer stepChapter: back lands on the current chapter start (or the
    // previous one inside the first 3s), forward jumps to the next boundary;
    // past the last chapter it ends at the tail.
    fun stepChapter(dir: Int) {
        val pos = state.positionMs / 1000.0
        if (dir < 0) {
            var idx = 0
            for (i in playerChapters.indices.reversed()) {
                if (playerChapters[i].startSec <= pos) { idx = i; break }
            }
            val cur = playerChapters.getOrNull(idx) ?: return
            val prev = playerChapters.getOrNull(maxOf(0, idx - 1))
            val target = if (pos - cur.startSec > 3.0 || idx == 0) cur.startSec else (prev?.startSec ?: 0.0)
            engine.seekTo((target * 1000).toLong())
        } else {
            val next = playerChapters.firstOrNull { it.startSec > pos + 0.5 }
            if (next != null) {
                engine.seekTo((next.startSec * 1000).toLong())
            } else if (state.durationMs > 0) {
                engine.seekTo(state.durationMs - 250)
                engine.pause()
            }
        }
        showControls()
    }

    /* ================= THE GESTURE FUNNEL (spec) =================
       One layer receives every pointer in the video area. Front controls
       (buttons, seek bar) consume first; the funnel below never fires when
       an event was consumed. Mirrors the created player's GestureHandler:
       tap / double-tap / long-press-2x / horizontal seek / vertical
       brightness·volume·zoom / pinch zoom / two-finger tap pause. */
    val playerContent: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {
        PlayerSurface(
            engine,
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoomScale
                scaleY = zoomScale
                translationX = zoomPan.x
                translationY = zoomPan.y
            },
        )

        // gesture surface — sits UNDER the controls; controls consume first
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(fullscreen, locked) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        var routed = "idle"          // idle|tap|horiz|vert|pinch|long
                        var vertKind = "brightness"  // brightness|volume|zoom
                        var x0 = 0f; var y0 = 0f
                        var t0 = 0L
                        var startMs = 0.0; var targetMs = 0.0
                        var baseBright = 1f; var baseVol = 1f
                        var baseZoom = 1f
                        var basePan = Offset.Zero
                        var pinchDist = 1f
                        var prevCentroid = Offset.Zero
                        var pinchBaseScale = 1f
                        var pinchStartMs = 0L
                        var pinchMoved = false
                        var holdJob: Job? = null
                        var holdFired = false

                        fun cancelHold() {
                            holdJob?.cancel()
                            if (holdFired) { endHold(); holdFired = false }
                        }

                        if (locked || page != null) {
                            // locked / sheet open — the overlay consumes everything;
                            // swallow this gesture entirely
                            while (true) {
                                val ev = awaitPointerEvent()
                                if (ev.changes.all { !it.pressed }) break
                                ev.changes.forEach { it.consume() }
                            }
                            return@awaitEachGesture
                        }

                        // YouTube parity: a single tap toggles the controls — hidden
                        // before the tap means SHOW (and stay for the hide timer);
                        // visible before the tap means hide. The down event only
                        // refreshes the hide timer when the controls are already up —
                        // it must NOT force them visible (the old code forced them
                        // visible on every down, so the tap's toggle then hid them
                        // again 300ms later — the "options disappear fast" defect).
                        val controlsAtDown = controlsVisible
                        if (controlsVisible) activityTick = com.arcane.core.store.nowMs()
                        x0 = downPos.x; y0 = downPos.y
                        t0 = com.arcane.core.store.nowMs()
                        routed = "tap"
                        holdJob = scope.launch {
                            delay(HOLD_MS)
                            if (routed == "tap") {
                                holdFired = true
                                beginHold(x0)
                            }
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (event.changes.all { !it.pressed }) {
                                cancelHold()
                                val stolen = event.changes.any { it.isConsumed }
                                val upMs = com.arcane.core.store.nowMs()
                                if (!stolen && !holdFired) {
                                    when (routed) {
                                        "horiz" -> {
                                            engine.seekTo((targetMs * 1000).toLong())
                                            seekBubble = null
                                        }
                                        "vert" -> fadeFeedback()
                                        "pinch" -> fadeFeedback()
                                    }
                                    if (routed == "tap") {
                                        // YouTube parity: EVERY clean release (no
                                        // movement, no long-press hold, not stolen by
                                        // a front control) is a tap — regardless of
                                        // how long the finger stayed down. The old
                                        // `upDur < TAP_UP_MS` cap silently DROPPED
                                        // slower presses (very common when a user
                                        // deliberately presses the screen to bring
                                        // the controls back — the fullscreen
                                        // "pressing does nothing" defect).
                                        val isDouble = upMs - lastTapAt < DBL_TAP_MS &&
                                            abs(x0 - lastTapX) < with(this@pointerInput) { 70.dp.toPx() } &&
                                            abs(y0 - lastTapY) < with(this@pointerInput) { 70.dp.toPx() }
                                        if (isDouble) {
                                            pendingTapJob?.cancel()
                                            pendingTapJob = null
                                            lastTapAt = 0
                                            doDoubleTap(x0 > size.width / 2f)
                                        } else {
                                            lastTapAt = upMs
                                            lastTapX = x0
                                            lastTapY = y0
                                            // single tap — toggle controls after the
                                            // 300ms confirm window (spec): hidden at down
                                            // → show + restart the hide timer; visible at
                                            // down → hide (exactly the YouTube app)
                                            pendingTapJob?.cancel()
                                            pendingTapJob = scope.launch {
                                                delay(DBL_TAP_MS)
                                                if (controlsAtDown) {
                                                    controlsVisible = false
                                                } else {
                                                    controlsVisible = true
                                                    activityTick = com.arcane.core.store.nowMs()
                                                }
                                            }
                                        }
                                    } else if (routed == "tap" && holdFired) {
                                        // hold ended — the release restores speed (endHold already ran)
                                    }
                                } else {
                                    if (routed == "horiz") seekBubble = null
                                }
                                // still + short two-pointer session = two-finger tap → play/pause (ytkace)
                                if (routed == "pinch" && !pinchMoved &&
                                    zoomScale <= 1.01f && upMs - pinchStartMs < 320L &&
                                    Settings.current.twoFingerTap
                                ) engine.togglePlayPause()
                                break
                            }
                            // a front control consumed the stream — stop routing
                            if (event.changes.any { it.isConsumed } && routed == "tap") {
                                cancelHold()
                                routed = "idle"
                                continue
                            }
                            if (pressed.size >= 2) {
                                cancelHold()
                                if (routed != "pinch") {
                                    routed = "pinch"
                                    seekBubble = null
                                    osd = null
                                    val a = pressed[0].position
                                    val b = pressed[1].position
                                    pinchDist = kotlin.math.hypot(
                                        (a.x - b.x).toDouble(), (a.y - b.y).toDouble(),
                                    ).toFloat().coerceAtLeast(1f)
                                    pinchBaseScale = zoomScale
                                    basePan = zoomPan
                                    prevCentroid = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
                                    pinchStartMs = com.arcane.core.store.nowMs()
                                    pinchMoved = false
                                }
                                val a = pressed[0].position
                                val b = pressed[1].position
                                val d = kotlin.math.hypot(
                                    (a.x - b.x).toDouble(), (a.y - b.y).toDouble(),
                                ).toFloat()
                                val ratio = (d / pinchDist).coerceIn(0.5f, 2.5f)
                                val centroid = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
                                if (kotlin.math.hypot(
                                        (centroid.x - prevCentroid.x).toDouble(),
                                        (centroid.y - prevCentroid.y).toDouble(),
                                    ) > viewConfig.touchSlop * 2
                                ) pinchMoved = true
                                val free = (pinchBaseScale * ratio).coerceIn(ZOOM_MIN, ZOOM_MAX)
                                zoomScale = free
                                if (free > 1.01f) {
                                    zoomPan = Offset(
                                        (basePan.x + (centroid.x - prevCentroid.x)).coerceIn(
                                            -(free - 1f) * size.width / 2f,
                                            (free - 1f) * size.width / 2f,
                                        ),
                                        (basePan.y + (centroid.y - prevCentroid.y)).coerceIn(
                                            -(free - 1f) * size.height / 2f,
                                            (free - 1f) * size.height / 2f,
                                        ),
                                    )
                                } else {
                                    zoomPan = Offset.Zero
                                }
                                prevCentroid = centroid
                                flashChip("${(free * 10).roundToInt() / 10.0}x", 9999L)
                                // still + short two-pointer session = two-finger tap → pause
                                // (handled on release below via pinchMoved/pinchStartMs)
                                continue
                            }
                            if (pressed.size == 1) {
                                val pos = pressed[0].position
                                val dx = pos.x - downPos.x
                                val dy = pos.y - downPos.y
                                if (routed == "pinch") {
                                    // pinch ended down to one finger — do not morph into a drag
                                    routed = "idle"
                                    zoomScale = 1f
                                    zoomPan = Offset.Zero
                                    fadeFeedback()
                                    continue
                                }
                                if (routed == "tap") {
                                    if (holding2x) cancelHold()
                                    if (abs(dx) > viewConfig.touchSlop * 2 || abs(dy) > viewConfig.touchSlop * 2) {
                                        holdJob?.cancel()
                                        val vertical = abs(dy) > abs(dx) * 1.5f
                                        // spec zones: left 40% brightness · right 40% volume ·
                                        // middle = one-finger zoom (edge-zone setting widens the strips)
                                        val strip = size.width * (Settings.current.edgeZone / 100f).coerceIn(0.3f, 0.5f)
                                        routed = when {
                                            vertical && Settings.current.volBrightGestures && pos.x < strip -> "vert"
                                            vertical && Settings.current.volBrightGestures && pos.x > size.width - strip -> "vert"
                                            vertical -> "vert"
                                            !vertical && Settings.current.swipeSeek -> "horiz"
                                            else -> "idle"
                                        }
                                        if (routed == "vert") {
                                            if (Settings.current.volBrightGestures && pos.x < size.width * 0.5f) {
                                                vertKind = "brightness"
                                                baseBright = runCatching { getSystemBrightness() }.getOrDefault(1f)
                                                brightnessPct = baseBright
                                                osd = Triple("brightness", baseBright, 0)
                                            } else if (Settings.current.volBrightGestures) {
                                                vertKind = "volume"
                                                baseVol = runCatching { getMediaVolume() }.getOrDefault(1f)
                                                osd = Triple("volume", baseVol, 1)
                                            } else {
                                                vertKind = "zoom"
                                                baseZoom = zoomScale
                                                flashChip("${(zoomScale * 10).roundToInt() / 10.0}x", 900L)
                                            }
                                        } else if (routed == "horiz") {
                                            startMs = state.positionMs / 1000.0
                                            targetMs = startMs
                                            seekBubble = 0.0 to startMs
                                        }
                                    }
                                }
                                when (routed) {
                                    "horiz" -> {
                                        // full-width swipe maps the whole video (spec)
                                        val durSec = if (state.durationMs > 0) state.durationMs / 1000.0 else 0.0
                                        targetMs = (startMs + (dx / size.width) * durSec)
                                            .coerceIn(0.0, if (durSec > 0) durSec else 36000.0)
                                        seekBubble = (targetMs - startMs) to targetMs
                                    }
                                    "vert" -> {
                                        val dv = ((y0 - pos.y) / (size.height * VERT_RANGE)).coerceIn(-1f, 1f)
                                        when (vertKind) {
                                            "brightness" -> {
                                                val b = (baseBright + dv).coerceIn(0.01f, 1f)
                                                brightnessPct = b
                                                runCatching { setSystemBrightness(b) }
                                                osd = Triple("brightness", b, 0)
                                            }
                                            "volume" -> {
                                                val v = (baseVol + dv).coerceIn(0f, 1f)
                                                runCatching { setMediaVolume(v) }
                                                osd = Triple("volume", v, 1)
                                            }
                                            else -> {
                                                // middle vertical drag = one-finger zoom (spec)
                                                val z = (baseZoom + dv * ZOOM_DRAG_GAIN).coerceIn(ZOOM_MIN, ZOOM_MAX)
                                                zoomScale = z
                                                if (z <= 1.01f) zoomPan = Offset.Zero
                                                flashChip("${(z * 10).roundToInt() / 10.0}x", 900L)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
        ) {
            // gesture surface — the funnel above receives every pointer event in
            // the video area; front controls (buttons, seek bar) consume first
        }

        /* ================= CONTROLS + OVERLAYS (spec) ================= */
        val controlsAlpha by animateFloatAsState(
            targetValue = if (controlsVisible) 1f else 0f,
            animationSpec = tween(if (controlsVisible) FADE_IN_MS else FADE_OUT_MS),
            label = "controlsAlpha",
        )
        val landscape = fullscreen && rotatedFullscreen

        /* ---- caption overlay (both engines feed activeCues) ---- */
        if (activeCues.isNotEmpty() && !state.ended) {
            val fs = when (Settings.current.captionSize) {
                "small" -> 12; "large" -> 17; else -> 14
            }.sp
            Column(
                Modifier.align(Alignment.BottomCenter)
                    .padding(start = 24.dp, end = 24.dp, bottom = if (landscape) 104.dp else 64.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                activeCues.forEach { cue ->
                    Text(
                        cue.text,
                        color = Color.White,
                        fontSize = fs,
                        lineHeight = (fs.value * 1.55f).sp,
                        fontWeight = FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        style = androidx.compose.ui.text.TextStyle(
                            background = Color(0xFF080808).copy(alpha = Settings.current.captionOpacity / 100f),
                        ),
                        modifier = Modifier.padding(vertical = 1.dp),
                    )
                }
            }
        }

        /* ---- portrait / inline overlay (top bar · center triple · bottom row) ---- */
        Box(Modifier.fillMaxSize().alpha(controlsAlpha)) {
            if (controlsVisible || controlsAlpha > 0.05f) {
                if (landscape) {
                    // OFFICIAL YouTube fullscreen: chevron · title ··· cast · CC ·
                    // gear · ⋮ / center triple / time ··· PiP · exit-fullscreen
                    LandscapeOverlay(
                        host = host,
                        state = state,
                        chapterName = chapterName,
                        playing = state.playing,
                        captionsOn = state.selectedSubtitle != "off",
                        countdownUp = showCountdown && countdownSec > 0,
                        autoplayNext = Settings.current.autoplayNext,
                        onExit = { exitFullscreen() },
                        onCast = { castOpen = true },
                        onPlayPause = { engine.togglePlayPause() },
                        onCaptions = {
                            val tracks = state.subtitleTracks.filter { it != "off" }
                            if (state.selectedSubtitle != "off") {
                                lastCaptionTrack = state.selectedSubtitle
                                engine.selectSubtitle("off")
                            } else {
                                engine.selectSubtitle(lastCaptionTrack ?: tracks.firstOrNull() ?: "off")
                            }
                        },
                        onSettings = { openSettings(page ?: PlayerSettingsPage.MAIN) },
                        onMore = { openSettings(PlayerSettingsPage.MORE) },
                        onAutoplayToggle = {
                            val next = !Settings.current.autoplayNext
                            Settings.update { it.copy(autoplayNext = next) }
                            showToast(if (next) "Autoplay is on" else "Autoplay is off")
                        },
                        onPrevChapter = { stepChapter(-1) },
                        onNextChapter = { stepChapter(1) },
                        onReplay = {
                            engine.seekTo(0)
                            engine.play()
                        },
                        onToast = { showToast(it) },
                    )
                } else {
                    // OFFICIAL YouTube portrait: ⌄ ··· [autoplay pill] [cast] [CC] [⚙]
                    // — the gear opens the settings sheet (quality/speed/captions…)
                    PortraitOverlay(
                        state = state,
                        fullscreen = fullscreen,
                        captionsOn = state.selectedSubtitle != "off",
                        countdownUp = showCountdown && countdownSec > 0,
                        autoplayNext = Settings.current.autoplayNext,
                        onChevron = {
                            if (fullscreen) exitFullscreen() else minimizeToMiniplayer()
                        },
                        onCast = { castOpen = true },
                        onCaptions = {
                            val tracks = state.subtitleTracks.filter { it != "off" }
                            if (state.selectedSubtitle != "off") {
                                lastCaptionTrack = state.selectedSubtitle
                                engine.selectSubtitle("off")
                            } else {
                                engine.selectSubtitle(lastCaptionTrack ?: tracks.firstOrNull() ?: "off")
                            }
                        },
                        onSettings = { openSettings(page ?: PlayerSettingsPage.MAIN) },
                        onAutoplayToggle = {
                            val next = !Settings.current.autoplayNext
                            Settings.update { it.copy(autoplayNext = next) }
                            showToast(if (next) "Autoplay is on" else "Autoplay is off")
                        },
                        onPrevChapter = { stepChapter(-1) },
                        onNextChapter = { stepChapter(1) },
                        onPlayPause = { engine.togglePlayPause() },
                        onReplay = {
                            engine.seekTo(0)
                            engine.play()
                        },
                    )
                    // bottom row: time pill · chapter pill ··· fullscreen icon
                    // (official YouTube geometry — pinned above the seekbar).
                    // BottomCenter-aligned Box: a plain child of the overlay Box
                    // defaults to TopStart.
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                        PortraitBottomRow(
                            state = state,
                            fullscreen = fullscreen,
                            chapterName = chapterName,
                            onFullscreen = {
                                if (fullscreen) exitFullscreen() else enterFullscreen()
                            },
                        )
                    }
                }
            }
        }

        /* ---- SEEKBAR — ONE YouTube bar pinned to the bottom edge; identical
                look with controls up or hidden (red watched · 42% buffered ·
                20% track · chapter ticks · thumb only while scrubbing).
                In fullscreen landscape the official app raises the bar above
                the engagement-rail pill (reference f42r: bar ≈ 70pt from the
                bottom edge) — animated so the cluster glides with the chrome. */
        val seekbarShown = (controlsVisible && !locked && page == null) || seekBubble != null
        val barBottomInset by animateDpAsState(
            targetValue = if (landscape && seekbarShown) 62.dp else 0.dp,
            animationSpec = tween(200),
            label = "barBottomInset",
        )
        PlayerTimeBar(
            positionMs = state.positionMs,
            durationMs = state.durationMs,
            bufferedMs = state.bufferedMs,
            shown = seekbarShown,
            chapterStarts = playerChapters.drop(1).map {
                (it.startSec / maxOf(1.0, state.durationMs / 1000.0)).toFloat().coerceIn(0f, 1f)
            },
            enabled = !locked && page == null,
            onSeek = { frac ->
                if (state.durationMs > 0) engine.seekTo((frac * state.durationMs).toLong())
                showControls()
            },
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(bottom = barBottomInset),
        )

        /* ---- gesture feedback (spec overlays) ---- */
        osd?.let { (kind, value, side) ->
            GestureOsd(kind, value, side == 0, Modifier.align(if (side == 0) Alignment.CenterStart else Alignment.CenterEnd))
        }
        ripples.forEach { ripple ->
            val age = com.arcane.core.store.nowMs() - ripple.at
            if (age < 700) {
                DtapRippleView(ripple.forward, ripple.sec, alpha = 1f - age / 700f)
            }
        }
        LaunchedEffect(ripples.size) {
            if (ripples.isNotEmpty()) {
                delay(750)
                ripples = ripples.drop(1)
            }
        }
        zoomChip?.let { CenterChip(it) }
        speedChip?.let { CenterChip(it) }
        seekBubble?.let { (deltaSec, targetSec) ->
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(PILL_BG)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    formatTime((targetSec * 1000).toLong()),
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "  (${if (deltaSec >= 0) "+" else "-"}${formatTime((abs(deltaSec) * 1000).toLong())})",
                    color = YT_TEXT2,
                    fontSize = 12.5.sp,
                )
            }
        }

        /* ---- autoplay countdown card (autoplay ON · spec CountdownCard) ---- */
        if (showCountdown && countdownSec > 0) {
            CountdownCard(
                nextLabel = "EP ${(host.epNumber() + 1).coerceAtMost(if (host.totalEps() > 0) host.totalEps() else host.epNumber() + 1)}",
                seconds = countdownSec,
                onCancel = { upNext = false },
                onPlayNow = { upNext = false; host.onNextEpisode() },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 34.dp),
            )
        }

        /* ---- ended with autoplay OFF · spec UpNextCard ---- */
        if (state.ended && !upNext && !Settings.current.autoplayNext && host.hasNext() && !upNextDismissed) {
            UpNextCard(
                nextLabel = "EP ${(host.epNumber() + 1)}",
                onPlay = { upNextDismissed = true; host.onNextEpisode() },
                onDismiss = { upNextDismissed = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 34.dp),
            )
        }

        /* ---- lock overlay (spec) ---- */
        if (locked) {
            LockOverlay(onUnlock = {
                locked = false
                showControls()
            })
        }

        /* ---- player toast (spec light pill) ---- */
        playerToast?.let { t ->
            Text(
                t,
                color = Color(0xFF111111),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (landscape) 76.dp else 12.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(TOAST_BG)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }

        /* ---- landscape settings panel — right-anchored dropdown (spec) ----
           The panel page is captured into an immutable local BEFORE the guard:
           the guard and the panel body are two separate compositions (the body
           recomposes on measure/subcomposition), and reading the mutable state
           again inside the body can observe the null written by a dismissal
           that ran in between — the NullPointerException from the user's crash
           report (v3.48.0, BoxWithConstraintsScope + ComposerImpl stack). */
        val landscapePanelPage = page
        if (landscape && landscapePanelPage != null) {
            // scrim: taps outside the panel close it (rows inside consume first)
            Box(
                Modifier
                    .fillMaxSize()
                    .detectTapGesturesCompat { page = null },
            )
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 56.dp, end = 12.dp)
                    .width(340.dp)
                    .heightIn(max = 460.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SHEET_BG)
                    .detectTapGesturesCompat { }
                    .verticalScroll(rememberScrollState()),
            ) {
                SettingsPages(
                    page = landscapePanelPage,
                    landscape = true,
                    engine = engine,
                    host = host,
                    state = state,
                    onBack = { openSettings(PlayerSettingsPage.MAIN) },
                    onClose = { page = null },
                    onPage = { openSettings(it) },
                    onAction = { action ->
                        when (action) {
                            "lock" -> { page = null; locked = true }
                            "pip" -> { page = null; minimizeToMiniplayer() }
                            "screenshot" -> {
                                page = null
                                val ok = runCatching { capturePlayerScreenshot(engine) }.getOrDefault(false)
                                showToast(if (ok) "Screenshot saved" else "Couldn't capture screenshot")
                            }
                            "otg" -> { page = null; otgActive = true }
                        }
                    },
                    onToast = { showToast(it) },
                    sleepRemainingSec = sleepRemainingSec,
                )
            }
        }

        /* ---- cast panel (kept — cast button per spec) ---- */
        if (castOpen) {
            CastPanel(
                centered = fullscreen,
                onToast = { showToast(it) },
                onClose = { castOpen = false },
            )
        }

        /* ---- portrait settings sheet — bottom sheet with drag handle (spec)
           Same captured-local guard as the landscape panel: the Dialog content
           composes in its own subcomposition, so a second read of `page` there
           can observe a dismissal-null between the outer guard and the inner
           read (the v3.48.0 NPE crash). */
        val sheetPage = page
        if (!landscape && sheetPage != null) {
            Dialog(
                onDismissRequest = { page = null },
                properties = DialogProperties(dismissOnClickOutside = true, usePlatformDefaultWidth = false),
            ) {
                androidx.compose.foundation.layout.BoxWithConstraints(
                    Modifier.fillMaxSize().background(Color(0x52000000))
                        .detectTapGesturesCompat { page = null },
                ) {
                    // spec: the sheet caps at 72% of the screen height
                    val sheetMaxHeight = maxHeight * 0.72f
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .heightIn(max = sheetMaxHeight)
                            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                            .background(SHEET_BG)
                            .detectTapGesturesCompat { }
                            .verticalScroll(rememberScrollState()),
                    ) {
                        // drag handle (spec 32x4)
                        Box(
                            Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp, bottom = 2.dp)
                                .width(32.dp).height(4.dp).clip(RoundedCornerShape(2.dp))
                                .background(Color(0x73FFFFFF)),
                        )
                        SettingsPages(
                            page = sheetPage,
                            landscape = false,
                            engine = engine,
                            host = host,
                            state = state,
                            onBack = { openSettings(PlayerSettingsPage.MAIN) },
                            onClose = { page = null },
                            onPage = { openSettings(it) },
                            onAction = { action ->
                                when (action) {
                                    "lock" -> { page = null; locked = true }
                                    "pip" -> { page = null; minimizeToMiniplayer() }
                                    "screenshot" -> {
                                        page = null
                                        val ok = runCatching { capturePlayerScreenshot(engine) }.getOrDefault(false)
                                        showToast(if (ok) "Screenshot saved" else "Couldn't capture screenshot")
                                    }
                                    "otg" -> { page = null; otgActive = true }
                                }
                            },
                            onToast = { showToast(it) },
                            sleepRemainingSec = sleepRemainingSec,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }

        /* ---- on-the-go (spec full-screen, audio keeps playing) ---- */
        if (otgActive) {
            OnTheGoDialog(
                title = host.title(),
                epLabel = host.episodeLabel(),
                playing = state.playing,
                buffering = state.buffering && state.playing,
                posMs = state.positionMs,
                durMs = state.durationMs,
                chapters = playerChapters,
                speed = state.speed,
                onTogglePlay = { engine.togglePlayPause() },
                onSeekBy = { engine.seekBy(it) },
                onSeek = { engine.seekTo(it) },
                onChapter = { stepChapter(it) },
                onSpeed = { engine.setSpeed(it) },
                onExit = { otgActive = false; showControls() },
            )
        }
    }

    if (fsFallback) {
        /* ---- fullscreen guarantee — the OS rotation was refused ----
           The portrait window hosts a LANDSCAPE-sized canvas rotated 90°,
           so the video + chrome + gestures all fill the screen in landscape
           exactly as a real rotation would show them (YouTube parity even
           when requestGeometryUpdate is rejected). Pointer input follows
           the graphicsLayer transform, so every gesture stays correct. */
        val density = androidx.compose.ui.platform.LocalDensity.current
        Box(
            Modifier.fillMaxSize().background(Color.Black).onSizeChanged { windowSize = it },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .requiredSize(
                        width = with(density) { windowSize.height.toDp() },
                        height = with(density) { windowSize.width.toDp() },
                    )
                    .graphicsLayer { rotationZ = 90f }
                    .background(Color.Black)
                    .onSizeChanged { size = it },
                content = playerContent,
            )
        }
    } else {
        Box(
            modifier.background(Color.Black).onSizeChanged {
                windowSize = it
                size = it
            },
            content = playerContent,
        )
    }
}

/* ================================================================== */
/* Pieces — 1:1 ports of the created player's components                */
/* ================================================================== */

/** 40dp icon button (spec IconBtn). */
@Composable
private fun IconBtn(
    icon: String,
    desc: String,
    filled: Boolean = false,
    alpha: Float = 1f,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(48.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        WebIcon(icon, size = 24.dp, color = Color.White.copy(alpha = alpha), filled = filled)
    }
}

/** Center transport button — a 64dp plain touch target with NO background:
 *  the official YouTube app draws the center prev/play/next as bare white
 *  glyphs directly on the video (no dark circles). */
@Composable
private fun CenterBtn(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(64.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** The center transport triple — shared by the portrait and fullscreen
 *  overlays (official YouTube shows prev · play/pause · next whenever the
 *  controls are up, in both orientations). */
@Composable
private fun BoxScope.CenterTriple(
    state: PlayerState,
    countdownUp: Boolean,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onPlayPause: () -> Unit,
    onReplay: () -> Unit,
) {
    when {
        state.ended && !countdownUp -> {
            Box(Modifier.align(Alignment.Center)) {
                CenterBtn(onClick = onReplay) { ReplayGlyph() }
            }
        }
        !state.ended && !countdownUp -> {
            Row(
                Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                // official YouTube: skip-to-play center distance ≈ 84dp on a
                // 64dp touch target → 20dp gap (reference f5/f42r measurement)
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                CenterBtn(onClick = onPrevChapter) {
                    WebIcon("previous", size = 26.dp, color = Color.White, filled = true)
                }
                CenterBtn(onClick = onPlayPause) {
                    when {
                        state.buffering && state.playing -> Box(
                            Modifier.size(64.dp).clip(CircleShape).background(CENTER_BG),
                            contentAlignment = Alignment.Center,
                        ) { Spinner(34) }
                        else -> Box(
                            // the official app draws a dark scrim circle behind
                            // the play/pause glyph only (reference f5/sheet_zoom
                            // crop: pause has the circle, skips are bare)
                            Modifier.size(64.dp).clip(CircleShape).background(CENTER_BG),
                            contentAlignment = Alignment.Center,
                        ) {
                            WebIcon(
                                if (state.playing) "pause" else "play",
                                size = 40.dp, color = Color.White, filled = true,
                            )
                        }
                    }
                }
                CenterBtn(onClick = onNextChapter) {
                    WebIcon("next", size = 26.dp, color = Color.White, filled = true)
                }
            }
        }
    }
}

@Composable
private fun Spinner(sizeDp: Int = 30) {
    CircularProgressIndicator(
        color = Color.White,
        strokeWidth = 2.5.dp,
        modifier = Modifier.size(sizeDp.dp),
    )
}

/** Replay glyph — circular arrow (spec ReplayGlyph). */
@Composable
private fun ReplayGlyph() {
    WebIcon("refresh", size = 28.dp, color = Color.White, filled = true)
}

/** PORTRAIT / INLINE overlay — the OFFICIAL YouTube app's inline player:
 *  top: chevron-down (minimize) ··· autoplay pill · cast · CC · settings gear
 *  center: prev · play/pause · next — bare white glyphs, no dark circles
 *  (the bottom row — time pill + chapter pill + fullscreen — is composed
 *  separately beneath the overlay so the seekbar sits under it). */
@Composable
private fun PortraitOverlay(
    state: PlayerState,
    fullscreen: Boolean,
    captionsOn: Boolean,
    countdownUp: Boolean,
    autoplayNext: Boolean,
    onChevron: () -> Unit,
    onCast: () -> Unit,
    onCaptions: () -> Unit,
    onSettings: () -> Unit,
    onAutoplayToggle: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onPlayPause: () -> Unit,
    onReplay: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
    /* top row — official YouTube portrait: ⌄ ··· [autoplay pill] [cast] [CC] [⚙]
       (reference ScreenRecording 12-18 f12/fs30: the gear opens the settings
       sheet and the autoplay pill sits LEFT of cast) */
    Row(
        Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(start = 4.dp, top = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBtn("chevron-down", if (fullscreen) "Exit fullscreen" else "Collapse to mini player") { onChevron() }
        Spacer(Modifier.weight(1f))
        IconBtn("autoplay-pill", "Autoplay", filled = autoplayNext) { onAutoplayToggle() }
        IconBtn("cast", "Cast") { onCast() }
        IconBtn("cc", "Captions", filled = captionsOn) { onCaptions() }
        IconBtn("settings", "Settings") { onSettings() }
    }

    /* center transport — bare white glyphs, official YouTube; hidden while
       the countdown card is up (the screen shows ONLY the card then) */
    CenterTriple(
        state = state,
        countdownUp = countdownUp,
        onPrevChapter = onPrevChapter,
        onNextChapter = onNextChapter,
        onPlayPause = onPlayPause,
        onReplay = onReplay,
    )
    }
}

/** Bottom row of the portrait overlay — OFFICIAL YouTube: a dark time pill
 *  at the left (current time white · " / total" gray, reference f12), the
 *  chapter pill "» {chapter} ›" next to it, and the fullscreen (expand)
 *  icon at the right, above the seekbar. Composed separately so the
 *  seekbar sits under it. */
@Composable
internal fun PortraitBottomRow(
    state: PlayerState,
    fullscreen: Boolean,
    chapterName: String?,
    onFullscreen: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // time pill — current time white, " / total" gray (reference f12 crop)
        Row(
            Modifier.clip(RoundedCornerShape(100.dp)).background(PILL_BG)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                formatTime(state.positionMs),
                color = Color.White,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
            )
            if (state.durationMs > 0) {
                Text(
                    " / ${formatTime(state.durationMs)}",
                    color = YT_TEXT2,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        // chapter pill — "» {name} ›" (reference f12: » Intro ›)
        if (!chapterName.isNullOrBlank()) {
            Row(
                Modifier.clip(RoundedCornerShape(100.dp)).background(PILL_BG)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                WebIcon("double-chevron-right", size = 12.dp, color = Color.White)
                Text(
                    chapterName,
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                WebIcon("chevron-right", size = 12.dp, color = Color.White)
            }
        }
        Spacer(Modifier.weight(1f))
        IconBtn(
            if (fullscreen) "full-screen-exit" else "full-screen",
            if (fullscreen) "Exit fullscreen" else "Fullscreen",
        ) { onFullscreen() }
    }
}

/** LANDSCAPE overlay — the OFFICIAL YouTube fullscreen, rebuilt 1:1 from the
 *  reference recording (f42r, 12-18 screen recording frame):
 *  top-left: title (bold) + @channel handle ··· top-right: [autoplay pill]
 *  [cast] [CC] [⚙] — no chevron, no dots (the official app has neither);
 *  center: prev · play/pause (dark scrim circle) · next;
 *  above the seekbar: two-tone time + chapter pill ··· exit-fullscreen;
 *  below the seekbar: the engagement rail pill 👍 👎 💬 🔖 ↗ ✨ ⋯ (left) and
 *  the "More videos" tray (right). The PiP button is gone from the chrome —
 *  the official fullscreen doesn't carry it; PiP stays reachable through the
 *  system Home gesture (auto-PiP) and the auto-PiP setting. */
@Composable
private fun LandscapeOverlay(
    host: PlayerHost,
    state: PlayerState,
    chapterName: String?,
    playing: Boolean,
    captionsOn: Boolean,
    countdownUp: Boolean,
    autoplayNext: Boolean,
    onExit: () -> Unit,
    onCast: () -> Unit,
    onPlayPause: () -> Unit,
    onCaptions: () -> Unit,
    onSettings: () -> Unit,
    onMore: () -> Unit,
    onAutoplayToggle: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onReplay: () -> Unit,
    onToast: (String) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
    /* top row — title + @handle ··· [autoplay pill] [cast] [CC] [⚙] */
    Row(
        Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(start = 16.dp, top = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                host.title(),
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (host.channelHandle().isNotBlank()) {
                Text(
                    host.channelHandle(),
                    color = YT_TEXT2,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconBtn("autoplay-pill", "Autoplay", filled = autoplayNext) { onAutoplayToggle() }
        IconBtn("cast", "Cast") { onCast() }
        IconBtn("cc", "Captions", filled = captionsOn) { onCaptions() }
        IconBtn("settings", "Settings") { onSettings() }
    }

    /* center transport — pause with the dark scrim circle, official YouTube */
    CenterTriple(
        state = state,
        countdownUp = countdownUp,
        onPrevChapter = onPrevChapter,
        onNextChapter = onNextChapter,
        onPlayPause = onPlayPause,
        onReplay = onReplay,
    )

    /* bottom stack — [time + chapter ··· exit] / gap (the raised seekbar
       lives here, 62dp from the bottom edge) / [rail pill ··· More videos] */
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                formatTime(state.positionMs),
                color = Color.White,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
            )
            if (state.durationMs > 0) {
                Text(
                    " / ${formatTime(state.durationMs)}",
                    color = YT_TEXT2,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (!chapterName.isNullOrBlank()) {
                Row(
                    Modifier.clip(RoundedCornerShape(100.dp)).background(PILL_BG)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    WebIcon("double-chevron-right", size = 12.dp, color = Color.White)
                    Text(
                        chapterName,
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                    WebIcon("chevron-right", size = 12.dp, color = Color.White)
                }
            }
            Spacer(Modifier.weight(1f))
            IconBtn("full-screen-exit", "Exit fullscreen") { onExit() }
        }
        // gap the raised seekbar sits in (PlayerTimeBar bottom inset 62dp)
        Spacer(Modifier.height(21.dp))
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (host.railActions()) {
                Row(
                    Modifier.clip(RoundedCornerShape(100.dp)).background(PILL_BG)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RailBtn("thumbs-up", "Like", filled = host.likedState() == "like") { host.onLikeToggle() }
                    RailBtn("thumbs-down", "Dislike", filled = host.likedState() == "dislike") { host.onDislikeToggle() }
                    RailBtn("comments", "Comments") { host.onCommentsClick() }
                    RailBtn("bookmark", "Save") { host.onSaveToList() }
                    RailBtn("share", "Share") { host.onShareClick() }
                    RailBtn("sparkles", "Ask") { onToast("Ask isn't available on this video") }
                    RailBtn("dots-menu", "More") { onMore() }
                }
            }
            Spacer(Modifier.weight(1f))
            // "More videos" tray — next-episode thumbnail, official YouTube;
            // hidden when there is nothing to play next (offline player)
            if (host.hasNext()) {
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(PILL_BG)
                        .clickable { host.onNextEpisode() }
                        .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "More videos",
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    val thumb = host.nextEpisodeThumb()
                    if (thumb.isNotEmpty()) {
                        AsyncImage(
                            thumb,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(width = 64.dp, height = 34.dp)
                                .clip(RoundedCornerShape(8.dp)).background(Color(0x14FFFFFF)),
                        )
                    } else {
                        Box(
                            Modifier.size(width = 64.dp, height = 34.dp)
                                .clip(RoundedCornerShape(8.dp)).background(Color(0x14FFFFFF)),
                            contentAlignment = Alignment.Center,
                        ) {
                            WebIcon("play", size = 16.dp, color = Color.White)
                        }
                    }
                }
            }
        }
    }
    }
}

/** Engagement-rail button — 28dp touch target, 20dp glyph (the official
 *  rail pill is tighter than the top-bar buttons). */
@Composable
private fun RailBtn(
    icon: String,
    desc: String,
    filled: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(28.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        WebIcon(icon, size = 20.dp, color = Color.White, filled = filled)
    }
}

/** Gesture OSD — brightness/volume bar on the tapped side (spec Osd). */
@Composable
private fun GestureOsd(kind: String, value: Float, left: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxHeight()
            .width(72.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        WebIcon(
            if (kind == "brightness") "sun" else if (value <= 0.01f) "volume-x" else "volume-2",
            size = 24.dp,
            color = Color.White,
        )
        Box(
            Modifier.padding(top = 10.dp)
                .width(6.dp).height(120.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0x73000000)),
        ) {
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(value.coerceIn(0f, 1f))
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White),
            )
        }
        Text(
            "${(value * 100).roundToInt().coerceIn(0, 100)}%",
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/** Double-tap ripple — 104dp circle + ±10 glyph + "10 seconds" (spec). */
@Composable
private fun DtapRippleView(forward: Boolean, seconds: Int, alpha: Float) {
    Box(
        Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .offset(x = if (forward) (18).dp else (-18).dp)
                .alpha(alpha)
                .size(104.dp)
                .clip(CircleShape)
                .background(Color(0x8C000000)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Seek10Glyph(forward, 34)
            Text("10 seconds", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** ±10 glyph — IcSeek10: the Material replay/forward arc + the number
 *  (exact path data from the created player's icons.tsx). */
@Composable
private fun Seek10Glyph(forward: Boolean, sizeDp: Int) {
    Box(Modifier.size(sizeDp.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = this.size.minDimension / 24f
            scale(s, s, Offset.Zero) {
                val arc = if (forward) {
                    "M 12 5 L 12 1 L 17 6 L 12 11 L 12 7 C 8.7 7 6 9.7 6 13 C 6 16.3 8.7 19 12 19 " +
                        "C 15.3 19 18 16.3 18 13 L 20 13 C 20 17.4 16.4 21 12 21 " +
                        "C 7.6 21 4 17.4 4 13 C 4 8.6 7.6 5 12 5 Z"
                } else {
                    "M 12 5 L 12 1 L 7 6 L 12 11 L 12 7 C 15.3 7 18 9.7 18 13 C 18 16.3 15.3 19 12 19 " +
                        "C 8.7 19 6 16.3 6 13 L 4 13 C 4 17.4 7.6 21 12 21 " +
                        "C 16.4 21 20 17.4 20 13 C 20 8.6 16.4 5 12 5 Z"
                }
                val p = Path().apply { SvgPathParseIntoCompat(arc, this) }
                drawPath(p, Color.White)
            }
        }
        Text(
            "10",
            color = Color.White,
            fontSize = (sizeDp * 0.30f).sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

/** Local bridge to the components SVG parser (M/L/C/Q/Z on the 24 grid). */
private fun SvgPathParseIntoCompat(d: String, path: Path) {
    com.arcane.ui.components.parseSvgPath(d, path)
}

/** Center chip — zoom / speed pill at 18% height (spec CenterChip). */
@Composable
private fun CenterChip(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Text(
            text,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .offset(y = (42).dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xB8000000))
                .padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

/** Lock overlay — spec: dark 55%, lock center, unlock circle bottom. */
@Composable
private fun LockOverlay(onUnlock: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color(0x8C000000))
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.changes.all { !it.pressed }) break
                        ev.changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        WebIcon("lock", size = 44.dp, color = Color.White.copy(alpha = 0.85f))
        Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)
                .size(56.dp).clip(CircleShape).background(Color(0x38FFFFFF))
                .clickable(onClick = onUnlock),
            contentAlignment = Alignment.Center,
        ) {
            WebIcon("lock-open", size = 24.dp, color = Color.White)
        }
    }
}

/** Autoplay countdown card (spec CountdownCard). */
@Composable
private fun CountdownCard(
    nextLabel: String,
    seconds: Int,
    onCancel: () -> Unit,
    onPlayNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .width(250.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xE6000000))
            .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(12.dp))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(96.dp, 54.dp).clip(RoundedCornerShape(6.dp))
                    .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF3A2F28), Color(0xFF181818)))),
            )
            Column {
                Text(nextLabel, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("Playing next in ${seconds}s", color = YT_RED, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp))
            }
        }
        Row(
            Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF323232)).clickable(onClick = onCancel),
                contentAlignment = Alignment.Center,
            ) { Text("Cancel", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold) }
            Box(
                Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(16.dp))
                    .background(Color.White).clickable(onClick = onPlayNow),
                contentAlignment = Alignment.Center,
            ) { Text("Play now", color = Color(0xFF0F0F0F), fontSize = 12.5.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/** Up-next card, autoplay OFF ended (spec UpNextCard). */
@Composable
private fun UpNextCard(
    nextLabel: String,
    onPlay: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .width(250.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xE6000000))
            .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(12.dp))
            .clickable(onClick = onPlay)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Up next", color = YT_ROW_VALUE, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(Modifier.size(24.dp).clickable(onClick = onDismiss), contentAlignment = Alignment.Center) {
                WebIcon("x", size = 18.dp, color = Color.White)
            }
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(96.dp, 54.dp).clip(RoundedCornerShape(6.dp))
                    .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF2F3A3A), Color(0xFF181818)))),
            )
            Text(nextLabel, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The settings pages — spec structure exactly:
 *  MAIN: Quality / Playback speed / Captions / Audio Track / Lock screen /
 *        On-the-go / More
 *  Sub pages: quality (red dots) · speed · captions (+ size/opacity) ·
 *             audio · sleep (+ footnote) · more · on-the-go. */
@Composable
private fun SettingsPages(
    page: PlayerSettingsPage,
    landscape: Boolean,
    engine: PlayerEngine,
    host: PlayerHost,
    state: PlayerState,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onPage: (PlayerSettingsPage) -> Unit,
    onAction: (String) -> Unit,
    onToast: (String) -> Unit,
    sleepRemainingSec: Long,
) {
    val dark = com.arcane.core.theme.playerPanelColors()
    androidx.compose.runtime.CompositionLocalProvider(
        com.arcane.core.theme.LocalArcaneColors provides dark,
    ) {
        when (page) {
            PlayerSettingsPage.MAIN -> {
                val laneLabel = when (host.servers().firstOrNull { it.id == host.serverId() }?.audio ?: host.audioLang()) {
                    "dub" -> "Dub"; "hardsub" -> "Hardsub"; else -> "Sub"
                }
                val resList = state.qualities.filter { it != "auto" }
                    .sortedByDescending { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
                val qualityMax = resList.firstOrNull()?.filter { c -> c.isDigit() }?.toIntOrNull()
                val qualityValue = if (state.quality == "auto") {
                    if (qualityMax != null) "Auto (${qualityMax}p)" else "Auto"
                } else state.quality
                val subsAvailable = state.subtitleTracks.any { it != "off" }
                // the official sheet has NO close button — just the drag handle
                // above (v3.52: the X the user's screenshot showed is gone)
                SheetRow("sliders-horizontal", "Quality", qualityValue) { onPage(PlayerSettingsPage.QUALITY) }
                SheetRow("play-2", "Playback speed", speedLabel(state.speed)) { onPage(PlayerSettingsPage.SPEED) }
                SheetRow(
                    "cc", "Captions",
                    if (subsAvailable) (if (state.selectedSubtitle != "off") state.selectedSubtitle else "Off") else "Off",
                ) { onPage(PlayerSettingsPage.CAPTIONS) }
                SheetRow("audio", "Audio Track", laneLabel) { onPage(PlayerSettingsPage.AUDIO) }
                SheetRow("lock", "Lock screen", null) { onAction("lock") }
                SheetRow("headphones", "On-the-go", null, sub = "Premium") { onPage(PlayerSettingsPage.ONTHEGO) }
                SheetRow("settings", "More", null) { onPage(PlayerSettingsPage.MORE) }
            }

            PlayerSettingsPage.QUALITY -> {
                SubPageHeader("Quality", landscape, onBack, onClose)
                val resList = state.qualities.filter { it != "auto" }
                    .sortedByDescending { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
                val qualityMax = resList.firstOrNull()?.filter { c -> c.isDigit() }?.toIntOrNull()
                DotRow("Auto (${qualityMax ?: "720"}p)", state.quality == "auto") {
                    engine.setQuality("auto")
                    Settings.update { it.copy(defaultQuality = "auto") }
                    onPage(PlayerSettingsPage.MAIN)
                }
                resList.forEach { q ->
                    DotRow(q, state.quality == q) {
                        engine.setQuality(q)
                        onPage(PlayerSettingsPage.MAIN)
                    }
                }
            }

            PlayerSettingsPage.SPEED -> {
                SubPageHeader("Playback speed", landscape, onBack, onClose)
                listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s ->
                    DotRow(speedLabel(s), abs(state.speed - s) < 0.01f) {
                        engine.setSpeed(s)
                        Settings.update { it.copy(defaultSpeed = s) }
                    }
                }
            }

            PlayerSettingsPage.CAPTIONS -> {
                SubPageHeader("Captions", landscape, onBack, onClose)
                val tracks = state.subtitleTracks.filter { it != "off" }
                DotRow("Off", state.selectedSubtitle == "off") { engine.selectSubtitle("off") }
                tracks.forEach { t ->
                    DotRow(t, state.selectedSubtitle == t) { engine.selectSubtitle(t) }
                }
                if (tracks.isEmpty()) {
                    SheetNote("No subtitle tracks on this stream.")
                }
                // caption size / opacity cyclers (spec CaptionSizeRow + CaptionOpacityRow)
                val sizes = listOf("small", "normal", "large")
                val sizeLabels = mapOf("small" to "Small", "normal" to "Normal", "large" to "Large")
                SheetValueRow("Caption size", sizeLabels[Settings.current.captionSize] ?: "Normal") {
                    val i = sizes.indexOf(Settings.current.captionSize).coerceAtLeast(0)
                    Settings.update { it.copy(captionSize = sizes[(i + 1) % sizes.size]) }
                }
                val opacities = listOf(25, 50, 75, 100)
                SheetValueRow(
                    "Caption background opacity",
                    "${Settings.current.captionOpacity}%",
                ) {
                    val i = opacities.indexOf(Settings.current.captionOpacity).coerceAtLeast(0)
                    Settings.update { it.copy(captionOpacity = opacities[(i + 1) % opacities.size]) }
                }
            }

            PlayerSettingsPage.AUDIO -> {
                SubPageHeader("Audio Track", landscape, onBack, onClose)
                val anySub = host.servers().any { it.audio == "sub" }
                val anyHard = host.servers().any { it.audio == "hardsub" }
                val anyDub = host.servers().any { it.audio == "dub" }
                val current = host.servers().firstOrNull { it.id == host.serverId() }?.audio ?: host.audioLang()
                DotRow("Sub (Japanese)", current == "sub", enabled = anySub) {
                    host.onAudioPick("sub"); onPage(PlayerSettingsPage.MAIN)
                }
                DotRow("Hardsub (Japanese)", current == "hardsub", enabled = anyHard) {
                    host.onAudioPick("hardsub"); onPage(PlayerSettingsPage.MAIN)
                }
                DotRow("Dub (English)", current == "dub", enabled = anyDub) {
                    host.onAudioPick("dub"); onPage(PlayerSettingsPage.MAIN)
                }
                if (!anyHard || !anyDub) SheetNote("Audio not found for this episode switches to a server that carries it and keeps your position.")
            }

            PlayerSettingsPage.SLEEP -> {
                SubPageHeader("Sleep timer", landscape, onBack, onClose)
                listOf(0, 5, 10, 15, 30, 60).forEach { m ->
                    val armed = SleepTimer.active && !SleepTimer.waitingForEpisodeEnd &&
                        Settings.current.sleepTimerMin == m
                    DotRow(if (m == 0) "Off" else "$m min", armed) {
                        Settings.update { it.copy(sleepTimerMin = m) }
                        if (m == 0) {
                            SleepTimer.cancel()
                            onToast("Sleep timer off")
                        } else {
                            SleepTimer.start(m, false) { onToast("Sleep timer: playback stopped") }
                            onToast("Sleep timer set — $m minutes")
                        }
                    }
                }
                SheetNote("Playback stops automatically when the timer ends.")
            }

            PlayerSettingsPage.MORE -> {
                // official YouTube "More" page (reference recording): text-only
                // rows — Loop video switch · Sleep timer · Help/screenshot.
                // Autoplay lives on the top-bar pill, On-the-go on its own page,
                // Ambient in Settings → Experimental, PiP via the system Home
                // gesture + auto-PiP — no dead or duplicated rows here.
                SubPageHeader("More", landscape, onBack, onClose)
                SwitchRow(null, "Loop video", state.loop) { engine.setLoop(!state.loop) }
                SheetRow(
                    null, "Sleep timer",
                    when {
                        SleepTimer.waitingForEpisodeEnd -> "At episode end"
                        SleepTimer.active && sleepRemainingSec > 0 -> "Active · ${formatTime(sleepRemainingSec * 1000)}"
                        else -> if (Settings.current.sleepTimerMin > 0) "${Settings.current.sleepTimerMin} min" else "Off"
                    },
                ) { onPage(PlayerSettingsPage.SLEEP) }
                SheetRow(null, "Capture screenshot", null) { onAction("screenshot") }
            }

            PlayerSettingsPage.ONTHEGO -> {
                SubPageHeader("On-the-go", landscape, onBack, onClose)
                SheetRow("headphones", "Switch to on-the-go now", null) { onAction("otg") }
                SwitchRow(null, "Activate after 60s of motion", Settings.current.otgAuto) {
                    Settings.update { it.copy(otgAuto = !it.otgAuto) }
                }
                SheetNote("Audio-first playback with big controls — it keeps playing while you move.")
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

/** Sub-page header — back arrow + title (+ close X in the portrait sheet). */
@Composable
private fun SubPageHeader(
    title: String?,
    landscape: Boolean,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!landscape) {
            Box(Modifier.size(40.dp).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                WebIcon("chevron-left", size = 22.dp, color = Color.White)
            }
        }
        if (title != null) {
            Text(
                title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(start = if (!landscape) 4.dp else 0.dp),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (!landscape) {
            Box(Modifier.size(40.dp).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                WebIcon("x", size = 18.dp, color = Color.White)
            }
        }
    }
}

/** Root / sub-page row — icon + title (+ optional premium subtitle under
 *  the title, reference f16 "On-the-go / Premium") + value + chevron. */
@Composable
private fun SheetRow(
    icon: String?,
    title: String,
    value: String?,
    sub: String? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                WebIcon(icon, size = 22.dp, color = Color.White)
            }
            Spacer(Modifier.width(18.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            if (sub != null) {
                Text(sub, color = YT_ROW_VALUE, fontSize = 11.5.sp)
            }
        }
        if (value != null) {
            Text(value, color = YT_ROW_VALUE, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        WebIcon("chevron-right", size = 20.dp, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = 6.dp))
    }
}

/** Sub-page choice row with the red dot (spec Row dot). */
@Composable
private fun DotRow(title: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            color = if (enabled) Color.White else Color.White.copy(alpha = 0.4f),
            fontSize = 15.sp,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(YT_RED))
        }
    }
}

/** Toggle row with the YouTube switch (34x20, red when on). */
@Composable
private fun SwitchRow(icon: String?, title: String, on: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                WebIcon(icon, size = 22.dp, color = Color.White)
            }
            Spacer(Modifier.width(18.dp))
        }
        Text(title, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Box(
            Modifier.width(34.dp).height(20.dp).clip(RoundedCornerShape(10.dp))
                .background(if (on) YT_RED else Color.White.copy(alpha = 0.28f))
                .padding(2.dp),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(16.dp).clip(CircleShape).background(Color.White))
        }
    }
}

/** Value-cycler row (caption size / opacity — spec chevron rows). */
@Composable
private fun SheetValueRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(value, color = YT_ROW_VALUE, fontSize = 13.sp)
        WebIcon("chevron-right", size = 20.dp, color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun SheetNote(text: String) {
    Text(
        text,
        color = Color(0xFF8A8A8A),
        fontSize = 12.sp,
        lineHeight = 16.sp,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
    )
}

/** THE SEEKBAR — the official YouTube bar, rebuilt 1:1 from the reference
 *  recording (f5/f24 bottom crop + f42r fullscreen):
 *  · ONE thin line pinned to the very bottom edge — watched portion RED,
 *    buffered range 42% white, track 20% white, chapter ticks as tiny notches
 *    — identical whether the controls are up or hidden (the official app's
 *    line never moves or grows a passive thumb; v3.51 drew the red line at
 *    bottom-12dp with a 12dp thumb floating ABOVE the line at bottom-27dp —
 *    the stray red circle beside the time pill and the "progress bar too
 *    high" defect).
 *  · While the finger is DOWN: the line thickens and the 14dp red thumb
 *    appears centered on the line, with the drag time bubble above — the
 *    only state that ever shows a thumb (YouTube parity).
 *  · The fullscreen landscape variant raises the whole strip (bottomInset)
 *    so the bar clears the engagement-rail pill below it. */
@Composable
private fun PlayerTimeBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    shown: Boolean,
    chapterStarts: List<Float>,
    enabled: Boolean,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val frac = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bufFrac = if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val density = androidx.compose.ui.platform.LocalDensity.current
    var barWidthPx by remember { mutableIntStateOf(0) }
    var dragFrac by remember { mutableStateOf<Float?>(null) }
    val GAP = 0.0062f
    val segs = remember(chapterStarts) {
        val b = chapterStarts.map { it.coerceIn(0f, 1f) }.sorted()
        val out = mutableListOf<Pair<Float, Float>>()
        for (i in 0..b.size) {
            val a = if (i == 0) 0f else (b[i - 1] + GAP / 2f)
            val e = if (i == b.size) 1f else (b[i] - GAP / 2f)
            if (e > a) out.add(a to e)
        }
        out.toList()
    }
    val scrubbing = dragFrac != null
    val shownFrac = dragFrac ?: frac

    Box(modifier.heightIn(min = 26.dp).onSizeChanged { barWidthPx = it.width }) {
        if (shown && enabled) {
            // touch strip — the full-width drag surface above the line
            Box(
                Modifier.fillMaxWidth().height(26.dp)
                    .pointerInput(durationMs) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            dragFrac = (down.position.x / w).coerceIn(0f, 1f)
                            while (true) {
                                val e = awaitPointerEvent()
                                val pressed = e.changes.firstOrNull { it.pressed } ?: break
                                dragFrac = (pressed.position.x / w).coerceIn(0f, 1f)
                                e.changes.forEach { it.consume() }
                            }
                            val f = dragFrac
                            dragFrac = null
                            f?.let(onSeek)
                        }
                    },
            )
        }
        // chapter ticks — tiny notches directly above the line
        segs.drop(1).forEach { (a, _) ->
            Box(
                Modifier.offset(x = with(density) { (barWidthPx * a).toDp() } - 1.dp)
                    .align(Alignment.BottomStart).padding(bottom = 3.dp)
                    .width(2.dp).height(4.dp)
                    .background(Color(0x99FFFFFF)),
            )
        }
        // THE line — full width, at the very bottom edge; thickens while scrubbing
        Canvas(
            Modifier.fillMaxWidth().height(if (scrubbing) 4.dp else 2.5.dp)
                .align(Alignment.BottomCenter).padding(bottom = 1.dp),
        ) {
            val y = size.height / 2f
            segs.forEach { (a, b) ->
                drawLine(YT_TRACK, Offset(size.width * a, y), Offset(size.width * b, y), size.height)
                val w = minOf(b, bufFrac) - a
                if (w > 0f) drawLine(YT_BUFFER_TRACK, Offset(size.width * a, y), Offset(size.width * (a + w), y), size.height)
                val p = minOf(b, shownFrac) - a
                if (p > 0f) drawLine(YT_WATCHED, Offset(size.width * a, y), Offset(size.width * (a + p), y), size.height)
            }
        }
        // thumb — scrubbing only, 14dp red centered on the line (line center
        // = bottom-3dp while scrubbing; the thumb straddles it, poking 4dp
        // below the edge exactly like the official app)
        if (shown && scrubbing) {
            Box(
                Modifier.offset(
                    x = with(density) { ((barWidthPx * shownFrac) - 7.dp.toPx()).toDp() },
                    y = 4.dp,
                ).align(Alignment.BottomStart)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(YT_WATCHED),
            )
        }
        // drag bubble
        if (scrubbing && durationMs > 0) {
            val barWidthDp = with(density) { barWidthPx.toFloat().toDp() }
            Text(
                formatTime((shownFrac * durationMs).toLong()),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(x = (barWidthDp - 104.dp) * (shownFrac - 0.5f), y = (-30).dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(PILL_BG)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

/** ON-THE-GO — the spec full-screen audio-first player. The engine keeps
 *  playing; this dialog replaces the whole screen while it does. */
@Composable
private fun OnTheGoDialog(
    title: String,
    epLabel: String,
    playing: Boolean,
    buffering: Boolean,
    posMs: Long,
    durMs: Long,
    chapters: List<PlayerChapter>,
    speed: Float,
    onTogglePlay: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeek: (Long) -> Unit,
    onChapter: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
    onExit: () -> Unit,
) {
    Dialog(
        onDismissRequest = onExit,
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        val chapter = chapters.lastOrNull { it.startSec <= posMs / 1000.0 } ?: chapters.firstOrNull()
        val pct = if (durMs > 0) ((posMs.toFloat() / durMs).coerceIn(0f, 1f)) else 0f
        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF0F0F0F))
                .detectTapGesturesCompat { }
                .padding(horizontal = 18.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Spacer(Modifier.height(48.dp))
            /* header */
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        WebIcon("headphones", size = 15.dp, color = Color(0xFF888888))
                        Text("On the go", color = Color(0xFF888888), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(Color(0xFF212121))
                        .clickable(onClick = onExit),
                    contentAlignment = Alignment.Center,
                ) {
                    WebIcon("full-screen-exit", size = 20.dp, color = Color.White, filled = true)
                }
            }

            /* chapter navigation */
            Row(
                Modifier.padding(top = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable { onChapter(-1) },
                    contentAlignment = Alignment.Center,
                ) { WebIcon("previous", size = 20.dp, color = Color.White, filled = true) }
                Box(
                    Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(19.dp))
                        .background(Color(0xFF212121)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        chapter?.title ?: epLabel,
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable { onChapter(1) },
                    contentAlignment = Alignment.Center,
                ) { WebIcon("next", size = 20.dp, color = Color.White, filled = true) }
            }

            /* chapter strip */
            if (chapters.size > 1) {
                Row(
                    Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    chapters.forEach { c ->
                        val active = c.title == chapter?.title
                        Text(
                            "${formatTime((c.startSec * 1000).toLong())} · ${c.title}",
                            color = if (active) Color(0xFF0F0F0F) else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (active) Color.White else Color(0xFF212121))
                                .clickable { onSeek((c.startSec * 1000).toLong()) }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            /* big transport */
            Row(
                Modifier.fillMaxWidth().weight(1f, fill = false).padding(vertical = 26.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(26.dp),
            ) {
                Box(
                    Modifier.size(92.dp).clip(CircleShape).clickable { onSeekBy(-10_000L) },
                    contentAlignment = Alignment.Center,
                ) { Seek10Glyph(false, 62) }
                Box(
                    Modifier.size(104.dp).clip(CircleShape).clickable(onClick = onTogglePlay),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        buffering -> Spinner(46)
                        else -> WebIcon(
                            if (playing) "pause" else "play",
                            size = 64.dp, color = Color.White, filled = true,
                        )
                    }
                }
                Box(
                    Modifier.size(92.dp).clip(CircleShape).clickable { onSeekBy(10_000L) },
                    contentAlignment = Alignment.Center,
                ) { Seek10Glyph(true, 62) }
            }

            /* speed pills */
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s ->
                    val active = abs(speed - s) < 0.001f
                    Text(
                        "${s}x",
                        color = if (active) Color(0xFF0F0F0F) else Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (active) Color.White else Color(0xFF212121))
                            .clickable { onSpeed(s) }
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                    )
                }
            }

            /* seek row */
            Row(
                Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(formatTime(posMs), color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(42.dp))
                Box(
                    Modifier.weight(1f).height(24.dp).clickable {
                        onSeek(if (durMs > 0) (pct * durMs).toLong() else 0)
                    },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(1.5.dp)).background(YT_TRACK))
                    Box(Modifier.fillMaxWidth(pct).height(3.dp).clip(RoundedCornerShape(1.5.dp)).background(YT_RED))
                }
                Text(
                    if (durMs > 0) "-${formatTime(durMs - posMs)}" else "-0:00",
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(42.dp),
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Cast panel (kept from the app — the cast button is in the spec top bar). */
@Composable
private fun CastPanel(centered: Boolean, onToast: (String) -> Unit, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(dismissOnClickOutside = true, usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(Color(0x66000000))
                .detectTapGesturesCompat { onClose() },
        ) {
            Column(
                Modifier
                    .align(if (centered) Alignment.Center else Alignment.BottomCenter)
                    .padding(bottom = if (!centered) 16.dp else 0.dp)
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xF21C1C1C))
                    .detectTapGesturesCompat { },
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Select a device", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                }
                CastRow("cast", "AirPlay & Bluetooth devices", null) { onToast("No AirPlay or Bluetooth device found") }
                CastRow("cast", "Find nearby devices automatically", "Allow local network access in Settings") { onToast("Searching for nearby devices…") }
                CastRow("plus", "Add a device", null) { onToast("Pairing is not available yet") }
                CastRow("info", "Learn More", null) { onToast("Opens casting help") }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun CastRow(icon: String, title: String, sub: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WebIcon(icon, size = 24.dp, color = Color.White)
        Column(Modifier.padding(start = 22.dp)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            if (sub != null) {
                Text(sub, color = YT_TEXT2, fontSize = 11.5.sp, lineHeight = 14.sp)
            }
        }
    }
}
