package com.arcane.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.core.store.Settings
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.features.PlayQueue
import com.arcane.features.SleepTimer
import com.arcane.features.SponsorBlockApi
import com.arcane.features.SponsorBlockController
import com.arcane.features.Transcripts
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.WebBottomSheet
import com.arcane.ui.components.WebIcon
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/* ------------------------------------------------------------------ */
/* Public formatting + host contract                                    */
/* ------------------------------------------------------------------ */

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

/* ------------------------------------------------------------------ */
/* ArcanePlayer — the native Compose YouTube-replica chrome.            */
/* One gesture funnel (swipe ids like PlayerContainerLayout.SwipeListener),*/
/* transport + glass pills exactly on the reference geometry.             */
/* ------------------------------------------------------------------ */

// swipe ids — PlayerContainerLayout parity
private const val SWIPE_NONE = 0
private const val SWIPE_SEEK = 1
private const val SWIPE_BRIGHTNESS = 2
private const val SWIPE_VOLUME = 3
private const val SWIPE_MINIMIZE = 4
private const val SWIPE_ENTER_FULLSCREEN = 5
private const val SWIPE_EXIT_FULLSCREEN = 6
private const val SWIPE_PINCH = 7

private const val AUTO_HIDE_MS = 3_000L          // ytplayer spec: auto-hide 3000ms while playing only
private const val HOLD_SPEED_DEFAULT = 2f        // meetube beginHoldSpeed HOLD_SPEED
private const val PINCH_TRIGGER_RATIO = 1.15f    // meetube PinchZoomLayout.PINCH_TRIGGER_RATIO
private const val MAX_ZOOM = 8f                  // meetube PinchZoomLayout.MAX_ZOOM
private const val LEVEL_ZONE = 3f / 8f           // meetube LEVEL_ZONE (outer 3/8 each side)

/* ---------------- ytplayer preview tokens (1:1 spec) ---------------- */
private val YT_RED = Color(0xFFFF0000)               // yt_accent #FF0000 — progress line + sliders
private val PILL_BG = Color(0xB3000000)              // yt_pill_bg rgba(0,0,0,0.70) — time/chapter pills
private val CENTER_BG = Color(0x80000000)            // rgba(0,0,0,0.50) — center circles + fs circles
private val YT_TRACK = Color(0x40FFFFFF)             // rgba(255,255,255,0.25) — controls-state track
private val YT_BUFFER_TRACK = Color(0x73FFFFFF)      // rgba(255,255,255,0.45) — buffered range
private val YT_IDLE_TRACK = Color(0x33FFFFFF)        // rgba(255,255,255,0.20) — hidden-state unwatched
private val YT_WATCHED = Color(0xCCFFFFFF)           // rgba(255,255,255,0.80) — hidden-state watched
private val YT_TEXT2 = Color(0xFFBBBBBB)             // #bbb — secondary text inside pills

/** One chapter segment — built from the episode's Intro/Outro windows so the
 *  player chrome (center transport, chapter pill, progress gaps) behaves
 *  exactly like the ytplayer reference with its CHAPTERS list. */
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
    val toast = LocalToast.current
    val arcane = LocalArcaneColors.current

    var controlsVisible by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf<String?>(null) }   // null closed | root | quality | speed | captions | audio | servers | queue
    var scrubbing by remember { mutableStateOf(false) }
    var scrubFrac by remember { mutableStateOf(0f) }
    var ripples by remember { mutableStateOf(listOf<DtapRipple>()) }
    var holding2x by remember { mutableStateOf(false) }
    var holdSpeed by remember { mutableFloatStateOf(HOLD_SPEED_DEFAULT) }
    var levelHud by remember { mutableStateOf<Pair<Int, Int>?>(null) }   // (kind, percent) kind 2=brightness 3=volume
    var seekHud by remember { mutableStateOf<Pair<Double, Double>?>(null) } // (deltaSec, targetSec)
    var upNext by remember { mutableStateOf(false) }
    var countdownSec by remember { mutableIntStateOf(5) }
    // fullscreen is HOISTED when the page provides fullscreenState: entering
    // fullscreen moves this composable to a different layout slot, which would
    // otherwise reset a remember-local state mid-session (chrome would flip
    // back to portrait controls inside the fullscreen layout)
    var fullscreenLocal by remember { mutableStateOf(startFullscreen) }
    val fullscreen: Boolean = fullscreenState?.value ?: fullscreenLocal
    fun setFullscreen(v: Boolean) {
        if (fullscreenState != null) fullscreenState.value = v else fullscreenLocal = v
    }
    var locked by remember { mutableStateOf(false) }
    var endedHandled by remember { mutableStateOf(false) }
    var showSkipIntro by remember { mutableStateOf(false) }
    var showSkipOutro by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    // pinch zoom — PinchZoomLayout parity: snap fill/fit + free zoom with pan
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var zoomPan by remember { mutableStateOf(Offset.Zero) }
    var zoomHintShown by remember { mutableStateOf(false) }
    // drag session
    var lastTapAt by remember { mutableLongStateOf(0L) }
    var lastTapX by remember { mutableFloatStateOf(0f) }
    // portrait media (h > w) keeps the phone upright in fullscreen — YouTube
    // fullscreen rule from the shared KMP player
    val mediaPortrait = state.videoW > 0 && state.videoH > 0 && state.videoH > state.videoW
    var rotatedFullscreen by remember { mutableStateOf(false) }
    // ytplayer reference: the bottom row carries TWO fullscreen entries — the
    // expand icon opens the PORTRAIT fullscreen (phone upright, letterboxed,
    // immersive) and the corners icon (always LAST) opens the LANDSCAPE
    // fullscreen (sensor-landscape rotate). rotatedFullscreen == the phone
    // actually rotated; fullscreen && !rotatedFullscreen == portrait fullscreen.
    var castOpen by remember { mutableStateOf(false) }

    // ---- v3.41 ytkace-parity feature state ----
    val settings2 = Settings.current
    val sponsor = remember { SponsorBlockController() }
    val sbSegments by sponsor.segments.collectAsState()
    var sbManualPill by remember { mutableStateOf<SponsorBlockApi.Segment?>(null) }
    var autoFsDone by remember { mutableStateOf(false) }
    var transcript by remember { mutableStateOf<List<Transcripts.Line>?>(null) }
    var transcriptLoading by remember { mutableStateOf(false) }
    var reportStartSec by remember { mutableStateOf<Double?>(null) }

    LaunchedEffect(startFullscreen) { if (startFullscreen) { host.onFullscreenChanged(true); setFullscreen(true); enterImmersiveFullscreen() } }

    // YouTube minimize: collapse the watch page into the floating miniplayer
    fun minimizeToMiniplayer() {
        MiniPlayer.minimizePending = true
        controlsVisible = false
        host.onPipEntered()
        toast.show("Playing in miniplayer")
        host.onBack()
    }

    // current chapter (Intro/Outro windows) — YouTube chapter chip parity
    val posSecNow = state.positionMs / 1000.0
    val introWin = host.introWindow()
    val outroWin = host.outroWindow()
    // ytplayer chapter model — the Intro/Outro windows become real chapters:
    // [0 → intro end) "Intro" · (intro end → outro start) episode title ·
    // [outro start → end) "Outro". With no windows the whole episode is one
    // chapter named after the episode, exactly like the single-chapter case.
    val playerChapters = buildPlayerChapters(introWin, outroWin, state.durationMs, host.title())
    val currentChapter = run {
        var found: PlayerChapter? = null
        for (c in playerChapters) if (c.startSec <= posSecNow) found = c
        found ?: playerChapters.firstOrNull()
    }
    val chapterName = currentChapter?.title
    val chapterStartSec = currentChapter?.startSec?.times(1000)?.toLong()

    // auto-hide controls — 3.5s while playing (meTube AUTO_HIDE_MS); the
    // "keep controls visible" setting pins them on (ytkace parity)
    LaunchedEffect(controlsVisible, state.playing, menu, holding2x, upNext, scrubbing, locked) {
        if (locked) return@LaunchedEffect
        if (!state.playing) {
            controlsVisible = true
            return@LaunchedEffect
        }
        if (Settings.current.keepControlsVisible) return@LaunchedEffect
        if (!controlsVisible || menu != null || holding2x || upNext || scrubbing) return@LaunchedEffect
        delay(AUTO_HIDE_MS)
        if (menu == null && !holding2x && !upNext && !scrubbing) controlsVisible = false
    }

    // up-next countdown 5 → 0, then advance (web parity)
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

    // ended → final save + episode-ended + up-next overlay
    LaunchedEffect(state.ended, state.durationMs) {
        if (state.ended && !endedHandled && state.durationMs > 0) {
            endedHandled = true
            host.onProgressSave(state.durationMs, state.durationMs)
            host.onEpisodeEnded()
            // up-next countdown only when nothing else took over: no queue item
            // advanced, no sleep timer armed (ytkace queue + sleep parity)
            if (Settings.current.autoplayNext && host.hasNext() &&
                !com.arcane.features.SleepTimer.active && !com.arcane.features.SleepTimer.waitingForEpisodeEnd &&
                com.arcane.features.PlayQueue.items.value.isEmpty() &&
                com.arcane.features.PlayQueue.loopMode.value == "off"
            ) upNext = true
        }
        if (!state.ended && state.positionMs < 2000) endedHandled = false
    }

    // hide the autoplay countdown card (ytkace "remove autoplay prompts")
    val showUpNext = upNext && !Settings.current.hideUpNextPrompt

    // progress save — every 5s while playing + on pause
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

    // skip intro/outro windows + auto-skip (settings.autoSkipIntro)
    LaunchedEffect(state.positionMs, state.durationMs) {
        val posSec = state.positionMs / 1000.0
        val intro = host.introWindow()
        val outro = host.outroWindow()
        val s = Settings.current
        if (s.autoSkipIntro && intro != null && intro.second > intro.first &&
            posSec >= intro.first - 0.35 && posSec < intro.second - 0.35
        ) {
            engine.seekTo(intro.second * 1000)
            toast.show("Skipped opening")
        }
        if (s.autoSkipIntro && outro.second > outro.first && host.hasNext() &&
            posSec >= outro.first - 0.35 && posSec < outro.second - 0.35
        ) {
            engine.seekTo(outro.second * 1000)
            toast.show("Skipped ending")
        }
        showSkipIntro = s.showSkipButton && intro != null && intro.second > intro.first &&
            posSec >= intro.first - 1 && posSec < intro.second - 1
        showSkipOutro = s.showSkipButton && outro.second > outro.first && host.hasNext() &&
            posSec >= outro.first - 1 && posSec < outro.second - 1
    }

    // ---- SponsorBlock bind + auto-skip + manual pill (ytkace parity) ----
    LaunchedEffect(host.videoId(), settings2.sponsorBlock, settings2.sbCategories) {
        sponsor.bind(if (settings2.sponsorBlock) host.videoId() else "", settings2.sbCategories)
    }
    DisposableEffect(Unit) {
        onDispose { sponsor.clear() }
    }
    LaunchedEffect(state.positionMs, state.durationMs, sbSegments, settings2.sponsorBlock) {
        if (!settings2.sponsorBlock || state.durationMs <= 0L) {
            sbManualPill = null
            return@LaunchedEffect
        }
        val posSec = state.positionMs / 1000.0
        val skip = runCatching {
            kotlinx.coroutines.withTimeoutOrNull(60L) {
                sponsor.autoSkipTarget(posSec, settings2.sbCategories, settings2.sbAutoSkip)
            }
        }.getOrNull()
        if (skip != null) {
            engine.seekTo((skip.endSec * 1000).toLong())
            if (settings2.sbSkipNotice) toast.show("Skipped ${SponsorBlockApi.categoryLabel(skip.category)}")
            if (settings2.sbSkipSound) com.arcane.player.playSkipSound()
        }
        sbManualPill = if (!settings2.sbAutoSkip) sponsor.segmentNear(posSec, settings2.sbCategories) else null
    }

    // ---- Playback end time (stop at) ----
    LaunchedEffect(state.positionMs, settings2.stopAtSec) {
        val stop = settings2.stopAtSec
        if (stop > 0.0 && state.durationMs > 0L && state.positionMs >= (stop * 1000).toLong() && state.playing) {
            engine.pause()
            toast.show("Stopped at your playback end time")
        }
    }

    // ---- Volume boost above 100% (software gain; iOS caps at hardware 1.0) ----
    LaunchedEffect(settings2.volumeBoost) {
        val b = settings2.volumeBoost
        if (b > 1f) engine.setVolume(b.coerceIn(1f, 2f)) else engine.setVolume(1f)
    }

    // ---- Default speed / quality on every new episode (ytkace defaults —
    //      the per-video picks in the sheets still win for that video) ----
    LaunchedEffect(host.episodeLabel()) {
        val d = Settings.current.defaultSpeed
        if (abs(d - 1f) > 0.01f) engine.setSpeed(d)
        val q = Settings.current.defaultQuality
        if (q != "auto" && q.isNotBlank()) engine.setQuality(q)
    }

    // ---- Default captions (ytkace default captions + language) ----
    LaunchedEffect(state.subtitleTracks, settings2.captionsDefaultOn) {
        if (!settings2.captionsDefaultOn) return@LaunchedEffect
        if (state.selectedSubtitle == "off" && state.subtitleTracks.any { it != "off" }) {
            val want = settings2.subLangDefault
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

    DisposableEffect(Unit) {
        // auto-PiP eligibility — Android's onUserLeaveHint reads PipGate while
        // this player is alive and playing (YouTube home-press behavior)
        PipGate.eligible = false
        onDispose {
            PipGate.eligible = false
            runCatching { exitImmersiveFullscreen() }
            val s = engine.state.value
            if (s.durationMs > 0 && s.positionMs > 3000) host.onProgressSave(s.positionMs, s.durationMs)
        }
    }

    LaunchedEffect(state.playing, state.ended, state.videoW, state.videoH) {
        PipGate.eligible = state.playing && !state.ended
        if (state.videoW > 0 && state.videoH > 0) {
            PipGate.aspect = state.videoW.toFloat() / state.videoH.toFloat()
        }
    }

    /* ---------------- hold 2x (meTube beginHoldSpeed / endHoldSpeed) ---------------- */

    fun beginHold() {
        if (locked || menu != null) return
        holdSpeed = Settings.current.holdSpeedRate.takeIf { it >= 0.25f } ?: HOLD_SPEED_DEFAULT
        engine.setSpeed(holdSpeed)
        holding2x = true
        playerHaptic()
    }

    fun endHold() {
        if (!holding2x) return
        holding2x = false
        val restore = Settings.current.defaultSpeed.takeIf { abs(it - 1f) > 0.01f } ?: 1f
        engine.setSpeed(restore)
    }

    fun doDoubleTap(forward: Boolean) {
        val sec = Settings.current.doubleTapSeconds
        engine.seekBy((if (forward) sec else -sec) * 1000L)
        ripples = ripples + DtapRipple(forward, com.arcane.core.store.nowMs(), sec)
        playerHaptic()
    }

    // ytplayer reference stepChapter: back lands on the current chapter start
    // (or the previous one inside the first 3s), forward jumps to the next
    // chapter boundary; past the last chapter it ends at the tail.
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
    }

    fun enterFullscreen() {
        setFullscreen(true)
        // the page reflows FIRST (player -> fillMaxSize over everything), then
        // the platform hides the system chrome / rotates (YouTube order).
        // Portrait media keeps the phone upright — only the page reflows.
        host.onFullscreenChanged(true)
        if (mediaPortrait) {
            rotatedFullscreen = false
        } else {
            rotatedFullscreen = true
            enterImmersiveFullscreen()
        }
    }

    /** Portrait fullscreen (reference expand icon): the phone stays upright,
     *  the video letterboxes, the system chrome hides — no rotation. */
    fun enterFullscreenPortrait() {
        setFullscreen(true)
        host.onFullscreenChanged(true)
        rotatedFullscreen = false
        enterImmersiveFullscreen()
    }

    /** Landscape fullscreen (reference corners icon, always the last entry):
     *  the phone rotates to sensor-landscape. Vertical media opens the
     *  portrait fullscreen instead (reference rule). */
    fun enterFullscreenLandscape() {
        if (mediaPortrait) {
            enterFullscreenPortrait()
            return
        }
        setFullscreen(true)
        host.onFullscreenChanged(true)
        rotatedFullscreen = true
        enterImmersiveFullscreen()
    }

    fun exitFullscreen() {
        setFullscreen(false)
        exitImmersiveFullscreen()
        host.onFullscreenChanged(false)
    }

    // ---- Auto fullscreen when playback starts (ytkace auto fullscreen) ----
    LaunchedEffect(state.playing, state.videoW) {
        if (settings2.autoFullscreen && state.playing && !autoFsDone &&
            state.videoW > 0 && !fullscreen && menu == null
        ) {
            autoFsDone = true
            enterFullscreen()
        }
    }

    Box(modifier.background(Color.Black).onSizeChanged { size = it }) {
        // video surface with pinch zoom transform (free zoom + pan)
        PlayerSurface(
            engine,
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoomScale
                scaleY = zoomScale
                translationX = zoomPan.x
                translationY = zoomPan.y
            },
        )

        // ---------- ONE gesture funnel (PlayerContainerLayout parity) ----------
        val viewConfig = LocalViewConfiguration.current
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(fullscreen, locked, menu) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        var routed = SWIPE_NONE
                        var lastPos = downPos
                        var minimizedDy = 0f
                        var fsDy = 0f
                        var pinchBaseDist = 0f
                        var pinchBaseScale = 1f
                        var pinchedSnap = false
                        var prevCentroid = Offset.Zero
                        var holdJob: Job? = null
                        // two-finger TAP = pause (ytkace parity): the pinch session
                        // stays still + short → treat as a two-finger tap
                        var pinchStartMs = 0L
                        var pinchMoved = false
                        var pinchStartCentroid = Offset.Zero

                        fun cancelHold() {
                            holdJob?.cancel()
                            if (holding2x) endHold()
                        }

                        fun finishTap(posX: Float) {
                            val now = com.arcane.core.store.nowMs()
                            if (now - lastTapAt < 300 && abs(posX - lastTapX) < size.width * 0.35f) {
                                // second tap of a double-tap — undo the first tap's
                                // controls toggle so the net effect is seek-only
                                // (YouTube: a double-tap never shows the controls)
                                lastTapAt = 0
                                if (!locked && menu == null) {
                                    controlsVisible = !controlsVisible
                                    doDoubleTap(posX > size.width * 0.5f)
                                }
                            } else {
                                lastTapAt = now
                                lastTapX = posX
                                // instant single tap (meTube isInstantSingleTap)
                                if (locked) return
                                if (menu != null) {
                                    menu = null
                                    return
                                }
                                controlsVisible = !controlsVisible
                            }
                        }

                        // hold detection like DoubleTapPlayerViewImpl.HoldListener
                        holdJob = scope.launch {
                            delay(450)
                            if (routed == SWIPE_NONE) beginHold()
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (event.changes.all { !it.pressed }) {
                                cancelHold()
                                // a child control (button / seek bar) consumed this release —
                                // never double-fire the gesture layer behind it
                                val stolen = event.changes.any { it.isConsumed }
                                when (routed) {
                                    SWIPE_SEEK -> {
                                        seekHud?.let { (_, target) -> engine.seekTo((target * 1000).toLong()) }
                                        seekHud = null
                                    }
                                    SWIPE_BRIGHTNESS, SWIPE_VOLUME -> levelHud = null
                                    SWIPE_MINIMIZE -> if (minimizedDy > with(this@pointerInput) { 110.dp.toPx() }) minimizeToMiniplayer()
                                    SWIPE_ENTER_FULLSCREEN -> if (fsDy < -with(this@pointerInput) { 90.dp.toPx() }) {
                                        enterFullscreen(); playerHaptic()
                                    }
                                    SWIPE_EXIT_FULLSCREEN -> if (fsDy > with(this@pointerInput) { 90.dp.toPx() }) {
                                        exitFullscreen(); playerHaptic()
                                    }
                                    SWIPE_PINCH -> {
                                        // still + short two-pointer session = two-finger tap → pause
                                        val still = !pinchMoved && !pinchedSnap && zoomScale <= 1.01f
                                        val quick = com.arcane.core.store.nowMs() - pinchStartMs < 320L
                                        if (still && quick && Settings.current.twoFingerTap) {
                                            engine.togglePlayPause()
                                            playerHaptic()
                                        }
                                    }
                                    SWIPE_NONE -> if (!stolen) finishTap(lastPos.x)
                                }
                                break
                            }
                            // don't route gestures that a front control is already handling
                            if (routed == SWIPE_NONE && event.changes.any { it.isConsumed }) continue
                            if (pressed.size >= 2) {
                                // pinch — PinchZoomLayout parity
                                cancelHold()
                                if (routed != SWIPE_PINCH) {
                                    routed = SWIPE_PINCH
                                    seekHud = null; levelHud = null
                                    pinchBaseDist = kotlin.math.hypot(
                                        (pressed[0].position.x - pressed[1].position.x).toDouble(),
                                        (pressed[0].position.y - pressed[1].position.y).toDouble(),
                                    ).toFloat().coerceAtLeast(1f)
                                    pinchBaseScale = zoomScale
                                    prevCentroid = Offset(
                                        (pressed[0].position.x + pressed[1].position.x) / 2f,
                                        (pressed[0].position.y + pressed[1].position.y) / 2f,
                                    )
                                    pinchStartMs = com.arcane.core.store.nowMs()
                                    pinchMoved = false
                                    pinchStartCentroid = prevCentroid
                                }
                                val d = kotlin.math.hypot(
                                    (pressed[0].position.x - pressed[1].position.x).toDouble(),
                                    (pressed[0].position.y - pressed[1].position.y).toDouble(),
                                ).toFloat()
                                val ratio = (d / pinchBaseDist).coerceIn(0.5f, 2.5f)
                                val centroid = Offset(
                                    (pressed[0].position.x + pressed[1].position.x) / 2f,
                                    (pressed[0].position.y + pressed[1].position.y) / 2f,
                                )
                                if (!pinchedSnap && ratio >= PINCH_TRIGGER_RATIO) {
                                    // snap fill↔fit (animateResizeMode parity) — surface picks the mode up
                                    engine.zoomMode.value = if (engine.zoomMode.value == "fit") "fill" else "fit"
                                    pinchedSnap = true
                                    playerHaptic()
                                    if (!zoomHintShown) {
                                        zoomHintShown = true
                                        toast.show("Pinch to zoom — spread to fill, pinch in to fit")
                                    }
                                }
                                if (kotlin.math.hypot(
                                        (centroid.x - pinchStartCentroid.x).toDouble(),
                                        (centroid.y - pinchStartCentroid.y).toDouble(),
                                    ) > viewConfig.touchSlop * 2
                                ) {
                                    pinchMoved = true
                                }
                                val free = (pinchBaseScale * ratio).coerceIn(1f, MAX_ZOOM)
                                if (free > 1.01f) {
                                    // pan follows the centroid delta (PinchZoomLayout zoom-around-fingers)
                                    zoomScale = free
                                    zoomPan = Offset(
                                        (zoomPan.x + (centroid.x - prevCentroid.x)).coerceIn(
                                            -(zoomScale - 1f) * size.width / 2f,
                                            (zoomScale - 1f) * size.width / 2f,
                                        ),
                                        (zoomPan.y + (centroid.y - prevCentroid.y)).coerceIn(
                                            -(zoomScale - 1f) * size.height / 2f,
                                            (zoomScale - 1f) * size.height / 2f,
                                        ),
                                    )
                                    prevCentroid = centroid
                                } else {
                                    zoomScale = 1f
                                    zoomPan = Offset.Zero
                                    prevCentroid = centroid
                                }
                            } else if (pressed.size == 1) {
                                val pos = pressed[0].position
                                lastPos = pos
                                if (routed == SWIPE_PINCH) {
                                    // pinch ended — treat as fresh single-pointer gesture
                                    routed = SWIPE_NONE
                                    zoomScale = 1f
                                    zoomPan = Offset.Zero
                                }
                                val dx = pos.x - downPos.x
                                val dy = pos.y - downPos.y
                                if (routed == SWIPE_NONE && holding2x) {
                                    // holding — a move kills the hold
                                    cancelHold()
                                }
                                if (event.changes.any { it.isConsumed }) continue
                                if (routed == SWIPE_NONE &&
                                    (abs(dx) > viewConfig.touchSlop * 2 || abs(dy) > viewConfig.touchSlop * 2)
                                ) {
                                    // directionOf parity: 2× slop start, 1.5× axis dominance
                                    holdJob?.cancel()
                                    val vertical = abs(dy) > abs(dx) * 1.5f
                                    routed = when {
                                        locked -> SWIPE_NONE
                                        vertical && fullscreen && dy > 0 -> SWIPE_EXIT_FULLSCREEN
                                        vertical && !fullscreen && dy < 0 && abs(dx) < size.width * 0.25f -> SWIPE_ENTER_FULLSCREEN
                                        vertical && !fullscreen && dy > 0 && abs(dx) < size.width * 0.25f -> SWIPE_MINIMIZE
                                        vertical && Settings.current.volBrightGestures && dx > 0 -> SWIPE_VOLUME
                                        vertical && Settings.current.volBrightGestures -> SWIPE_BRIGHTNESS
                                        !vertical && Settings.current.swipeSeek -> SWIPE_SEEK
                                        else -> SWIPE_NONE
                                    }
                                    when (routed) {
                                        SWIPE_SEEK -> {
                                            scrubbing = false
                                            seekHud = 0.0 to (state.positionMs / 1000.0)
                                        }
                                        SWIPE_BRIGHTNESS -> levelHud = SWIPE_BRIGHTNESS to ((getSystemBrightness() * 100).roundToInt())
                                        SWIPE_VOLUME -> levelHud = SWIPE_VOLUME to ((getMediaVolume() * 100).roundToInt())
                                    }
                                }
                                when (routed) {
                                    SWIPE_SEEK -> {
                                        val rangeSec = Settings.current.seekRange.takeIf { it > 0 } ?: 300
                                        val deltaSec = ((dx / size.width) * rangeSec).toDouble()
                                        val target = ((state.positionMs / 1000.0) + deltaSec)
                                            .coerceIn(0.0, if (state.durationMs > 0) state.durationMs / 1000.0 else 36000.0)
                                        seekHud = deltaSec to target
                                    }
                                    SWIPE_BRIGHTNESS -> {
                                        val range = size.height * 0.75f
                                        val pct = ((levelHud?.second ?: 0) + ((-dy / range) * 100).roundToInt()).coerceIn(1, 100)
                                        setSystemBrightness(pct / 100f)
                                        levelHud = SWIPE_BRIGHTNESS to pct
                                    }
                                    SWIPE_VOLUME -> {
                                        val range = size.height * 0.75f
                                        val pct = ((levelHud?.second ?: 0) + ((-dy / range) * 100).roundToInt()).coerceIn(0, 100)
                                        setMediaVolume(pct / 100f)
                                        levelHud = SWIPE_VOLUME to pct
                                    }
                                    SWIPE_MINIMIZE -> minimizedDy = dy
                                    SWIPE_ENTER_FULLSCREEN -> fsDy = dy
                                    SWIPE_EXIT_FULLSCREEN -> fsDy = dy
                                }
                            }
                        }
                    }
                },
        ) {
            // gesture surface — the funnel above receives every pointer event in
            // the video area; front controls (buttons, seek bar) consume first
        }

        // ---------- controls overlay ----------
        Box(Modifier.fillMaxSize().alpha(if (locked) 0f else 1f)) {
            // scrims — mobile_player_top_scrim / bottom_scrim drawables
            // ("remove dimming" setting turns both off — ytkace parity)
            if (!Settings.current.removeDimming) {
                Box(
                    Modifier.fillMaxWidth().height(112.dp).align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color(0xA6000000), Color.Transparent))),
                )
                Box(
                    Modifier.fillMaxWidth().height(128.dp).align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xA6000000)))),
                )
            }

            /* ---- TOP BAR ---- */
            // ytplayer reference: the landscape fullscreen shows title + channel
            // on the LEFT and the SAME top cluster as the portrait player on
            // the right — autoplay pill, cast, CC, gear. The portrait/inline
            // layout shows ONLY the down arrow (opens the PiP floating window;
            // inside fullscreen it collapses back) plus that same cluster — no
            // title row, no headphones icon (reference portrait overlay).
            if (fullscreen && rotatedFullscreen) {
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(start = 63.dp, top = 8.dp, end = 62.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            host.title(),
                            color = Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 17.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            host.episodeLabel(),
                            color = YT_TEXT2,
                            fontSize = 11.5.sp,
                            lineHeight = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 1.dp),
                        )
                    }
                    AutoplayPillButton(44.dp) {
                        Settings.update { it.copy(autoplayNext = !Settings.current.autoplayNext) }
                        toast.show(if (Settings.current.autoplayNext) "Autoplay is on" else "Autoplay is off")
                    }
                    PlayerIconButton("cast", "Cast", Modifier.size(44.dp)) { castOpen = true }
                    PlayerIconButton("cc", "Captions", Modifier.size(44.dp)) { menu = "captions" }
                    PlayerIconButton("settings", "Player settings", Modifier.size(44.dp)) { menu = "root" }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(top = 8.dp, start = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Down arrow (reference IMG_6414): opens the PiP floating
                    // window; inside the portrait fullscreen it collapses back.
                    PlayerIconButton("chevron-down", if (fullscreen) "Exit fullscreen" else "Open Picture-in-Picture", Modifier.width(41.dp)) {
                        if (fullscreen) exitFullscreen() else minimizeToMiniplayer()
                    }
                    Spacer(Modifier.weight(1f))
                    // top-right cluster per reference IMG_6440/IMG_6442:
                    // autoplay pill (39x24 stadium), cast, CC, gear — 41dp targets
                    AutoplayPillButton(42.dp) {
                        Settings.update { it.copy(autoplayNext = !Settings.current.autoplayNext) }
                        toast.show(if (Settings.current.autoplayNext) "Autoplay is on" else "Autoplay is off")
                    }
                    PlayerIconButton("cast", "Cast", Modifier.size(41.dp)) { castOpen = true }
                    PlayerIconButton("cc", "Captions", Modifier.size(41.dp)) { menu = "captions" }
                    PlayerIconButton("settings", "Player settings", Modifier.size(41.dp)) { menu = "root" }
                }
            }

            /* ---- CENTER TRANSPORT: previous chapter / play-pause / next chapter ---- */
            // ytplayer reference: 40dp side circles + 52dp center circle on
            // rgba(0,0,0,0.5), 44dp apart, stepping CHAPTERS (not episodes).
            // HIDDEN while the "Playing next in" countdown card is up: the
            // reference shows ONLY the card in that state.
            if (!locked && !upNext) {
                val prevEnabled = !(currentChapter === playerChapters.firstOrNull() && posSecNow < (playerChapters.firstOrNull()?.startSec ?: 0.0) + 5.0)
                Row(
                    Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(44.dp),
                ) {
                    // Reference IMG_6440: prev dims (and no-ops) while the video
                    // sits within the first seconds of the first chapter.
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(CENTER_BG)
                            .clickable(enabled = prevEnabled) { stepChapter(-1) },
                        contentAlignment = Alignment.Center,
                    ) {
                        WebIcon("previous", size = 26.dp, color = Color.White.copy(alpha = if (prevEnabled) 1f else 0.45f), filled = true)
                    }
                    Box(
                        Modifier.size(52.dp).clip(CircleShape).background(CENTER_BG)
                            .clickable { engine.togglePlayPause() },
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            state.buffering && state.playing -> CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(30.dp),
                            )
                            state.ended -> WebIcon("refresh", size = 30.dp, color = Color.White, filled = true)
                            else -> WebIcon(
                                if (state.playing) "pause" else "play",
                                size = 34.dp, color = Color.White, filled = true,
                            )
                        }
                    }
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(CENTER_BG)
                            .clickable { stepChapter(1) },
                        contentAlignment = Alignment.Center,
                    ) {
                        WebIcon("next", size = 26.dp, color = Color.White, filled = true)
                    }
                }
            }

            /* ---- BUFFERING / REPLAY ---- */
            if (state.buffering && !state.ended) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.align(Alignment.Center).size(46.dp),
                )
            }

            /* ---- SKIP INTRO / OUTRO ---- */
            if (showSkipIntro || showSkipOutro) {
                Row(
                    Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 64.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (showSkipIntro) SkipPill("Skip intro") { introWin?.let { engine.seekTo(it.second * 1000) } }
                    if (showSkipOutro) SkipPill("Skip ending") { outroWin.let { engine.seekTo(it.second * 1000) } }
                }
            }

            /* ---- UP NEXT CARD ---- */
            if (showUpNext) {
                UpNextCard(
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                    secondsLeft = countdownSec,
                    autoplay = Settings.current.autoplayNext,
                    onToggleAutoplay = { Settings.update { it.copy(autoplayNext = !it.autoplayNext) } },
                    onCancel = { upNext = false },
                    onPlayNow = { upNext = false; host.onNextEpisode() },
                    nextLabel = "EP ${(host.epNumber() + 1).coerceAtMost(if (host.totalEps() > 0) host.totalEps() else host.epNumber() + 1)}",
                )
            }

            /* ---- PLAYER TIME BAR — ytplayer reference Seekbar ----
               Red played line + thumb ONLY while the controls are on (or a
               scrub is live); hidden state = a thin two-tone PROGRESS line —
               watched portion white, rest dimmed — with chapter gaps in both
               states. Pinned to the very bottom edge of the player. */
            PlayerTimeBar(
                positionMs = state.positionMs,
                durationMs = state.durationMs,
                bufferedMs = state.bufferedMs,
                shown = (controlsVisible && !locked) || scrubbing,
                chapterStarts = playerChapters.drop(1).map { (it.startSec / maxOf(1.0, state.durationMs / 1000.0)).toFloat().coerceIn(0f, 1f) },
                scrubbing = scrubbing,
                scrubFrac = scrubFrac,
                markers = if (Settings.current.sponsorBlock && Settings.current.sbMarkers) {
                    sbSegments.mapNotNull { seg ->
                        if (state.durationMs <= 0L) return@mapNotNull null
                        Triple(
                            (seg.startSec * 1000 / state.durationMs).toFloat().coerceIn(0f, 1f),
                            (seg.endSec * 1000 / state.durationMs).toFloat().coerceIn(0f, 1f),
                            Color(SponsorBlockApi.categoryColor(seg.category)),
                        )
                    }
                } else emptyList(),
                onScrubStart = { scrubbing = true; controlsVisible = true },
                onScrub = { scrubFrac = it },
                onScrubEnd = {
                    scrubbing = false
                    if (state.durationMs > 0) engine.seekTo((it * state.durationMs).toLong())
                },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            )

            /* ---- BOTTOM ROWS — ytplayer reference geometry ---- */
            if (controlsVisible && !locked) {
                if (fullscreen && rotatedFullscreen) {
                    // LANDSCAPE FULLSCREEN (reference IMG_6443/IMG_6450):
                    // pill row raised at bottom 77 with the exit circle, and the
                    // action pill at bottom 12 + the "More videos" chip.
                    Row(
                        Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                            .padding(start = 70.dp, end = 68.dp, bottom = 77.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TimePill(state.positionMs, state.durationMs)
                        ChapterPill(chapterName) { toast.show("Chapters — $chapterName") }
                        Spacer(Modifier.weight(1f))
                        // Exit-fullscreen circle at the row's right end: dark
                        // 29dp circle, white arrows (reference IMG_6443/6450).
                        Box(
                            Modifier.size(48.dp).clickable { exitFullscreen() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(29.dp).clip(CircleShape).background(CENTER_BG),
                                contentAlignment = Alignment.Center,
                            ) {
                                WebIcon("full-screen-exit", size = 16.dp, color = Color.White, filled = true)
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                            .padding(start = 74.dp, end = 70.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // Bottom action pill: like · dislike · comment · save ·
                        // share · clip · more inside ONE rounded pill (40dp tall).
                        Row(
                            Modifier.clip(RoundedCornerShape(20.dp))
                                .background(Color(0x80000000))
                                .padding(horizontal = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlayerActionIcon("thumbs-up", host.likedState() == "liked") { host.onLikeToggle() }
                            PlayerActionIcon("thumbs-down", host.likedState() == "disliked") { host.onDislikeToggle() }
                            PlayerActionIcon("message-square-text", false) { host.onCommentsClick() }
                            PlayerActionIcon("bookmark", false) { host.onSaveToList() }
                            PlayerActionIcon("share-2", false) { host.onShareClick() }
                            PlayerActionIcon("clip", false) { toast.show("Clip is not available yet") }
                            PlayerActionIcon("more-vertical", false) { menu = "root" }
                        }
                        Spacer(Modifier.weight(1f))
                        // "More videos" chip (reference bottom-right): translucent
                        // stadium — opens the next episode.
                        Box(
                            Modifier.clip(RoundedCornerShape(100.dp))
                                .background(Color(0x80000000))
                                .clickable { host.onNextEpisode() }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("More videos", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                } else {
                    // PORTRAIT / INLINE (reference IMG_6480): the pill row hugs
                    // the thin progress line at the very bottom edge; TWO
                    // fullscreen entries — expand = portrait fullscreen,
                    // corners = landscape fullscreen, always the LAST icon.
                    Row(
                        Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TimePill(state.positionMs, state.durationMs)
                        ChapterPill(chapterName) { toast.show("Chapters — $chapterName") }
                        Spacer(Modifier.weight(1f))
                        // Portrait fullscreen entry: expand arrows inside the
                        // dark 29dp circle (48dp touch target like the
                        // reference IconBtn); inside the portrait fullscreen
                        // it collapses back.
                        Box(
                            Modifier.size(48.dp).clickable {
                                if (fullscreen && !rotatedFullscreen) exitFullscreen() else enterFullscreenPortrait()
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(29.dp).clip(CircleShape).background(CENTER_BG),
                                contentAlignment = Alignment.Center,
                            ) {
                                WebIcon(
                                    if (fullscreen && !rotatedFullscreen) "full-screen-exit" else "full-screen-expand",
                                    size = 17.dp, color = Color.White, filled = true,
                                )
                            }
                        }
                        // Landscape fullscreen entry (corners) — always LAST.
                        // Hidden inside the portrait fullscreen of a vertical
                        // episode (it would be a no-op there).
                        if (!(fullscreen && !rotatedFullscreen && mediaPortrait)) {
                            Box(
                                Modifier.size(48.dp).clickable {
                                    if (fullscreen && rotatedFullscreen) exitFullscreen() else enterFullscreenLandscape()
                                },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier.size(29.dp).clip(CircleShape).background(CENTER_BG),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    WebIcon("full-screen", size = 17.dp, color = Color.White, filled = true)
                                }
                            }
                        }
                    }
                }
            }

            /* ---- CAPTION OVERLAY (both engines feed engine.activeCues) ---- */
            // ytplayer reference offsets: caption box bottom sits ~46pt above
            // the player bottom in the portrait player (~40dp), ~60dp in the
            // portrait fullscreen and ~115dp in the landscape fullscreen.
            if (activeCues.isNotEmpty()) {
                val captionBottom = when {
                    fullscreen && rotatedFullscreen -> 115.dp
                    fullscreen -> 60.dp
                    else -> 40.dp
                }
                Column(
                    Modifier.align(Alignment.BottomCenter)
                        .padding(start = 24.dp, end = 24.dp, bottom = captionBottom),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    activeCues.forEach { cue ->
                        Text(
                            cue.text,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 20.sp,
                            textAlign = TextAlign.Center,
                            style = androidx.compose.ui.text.TextStyle(
                                shadow = androidx.compose.ui.graphics.Shadow(
                                    color = Color.Black.copy(alpha = 0.9f),
                                    offset = Offset(1f, 1f),
                                    blurRadius = 3f,
                                ),
                            ),
                            modifier = Modifier.padding(vertical = 1.dp),
                        )
                    }
                }
            }

            /* ---- DTAP RIPPLES (YouTubeOverlay parity) ---- */
            ripples.forEach { ripple ->
                val age = com.arcane.core.store.nowMs() - ripple.at
                if (age < 700) {
                    DtapRippleView(
                        forward = ripple.forward,
                        seconds = ripple.sec,
                        appearAtFraction = if (ripple.forward) 0.72f else 0.28f,
                        alpha = (1f - age / 700f).coerceIn(0f, 1f),
                        modifier = Modifier.align(Alignment.CenterStart).fillMaxSize(),
                    )
                }
            }
            LaunchedEffect(ripples.size) {
                if (ripples.isNotEmpty()) {
                    delay(750)
                    ripples = ripples.drop(1)
                }
            }

            /* ---- HOLD 2x PILL ---- */
            if (holding2x) {
                GlassPillLabel("2x", Modifier.align(Alignment.TopCenter).padding(top = 56.dp))
            }

            /* ---- LEVEL PILL (brightness / volume) ---- */
            levelHud?.let { (kind, pct) ->
                Row(
                    Modifier.align(Alignment.Center).clip(RoundedCornerShape(100.dp))
                        .background(Color(0xB3000000))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WebIcon(
                        if (kind == SWIPE_BRIGHTNESS) "sun" else if (pct == 0) "volume-x" else "volume-2",
                        size = 18.dp, color = Color.White,
                    )
                    Text("$pct%", color = Color.White, fontSize = 13.sp)
                }
            }

            /* ---- MANUAL SPONSOR-SKIP PILL (SponsorBlock manual mode) ---- */
            if (sbManualPill != null && !locked) {
                val seg = sbManualPill!!
                Row(
                    Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 64.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SkipPill("Skip ${SponsorBlockApi.categoryLabel(seg.category)}") {
                        engine.seekTo((seg.endSec * 1000).toLong())
                        if (Settings.current.sbSkipNotice) toast.show("Skipped ${SponsorBlockApi.categoryLabel(seg.category)}")
                        if (Settings.current.sbSkipSound) com.arcane.player.playSkipSound()
                    }
                }
            }

            /* ---- SLEEP TIMER PILL ---- */
            if (SleepTimer.active || SleepTimer.waitingForEpisodeEnd) {
                GlassPillLabel(
                    if (SleepTimer.waitingForEpisodeEnd) "Sleeping at episode end"
                    else "Sleeping in ${SleepTimer.remainingLabel()}",
                    Modifier.align(Alignment.TopCenter).padding(top = 56.dp),
                )
            }

            /* ---- SEEK HUD (horizontal swipe) ---- */
            seekHud?.let { (deltaSec, targetSec) ->
                GlassPillLabel(
                    "${if (deltaSec >= 0) "+" else ""}${deltaSec.roundToInt()}s · ${formatTime((targetSec * 1000).toLong())}",
                    Modifier.align(Alignment.TopCenter).padding(top = 56.dp),
                )
            }

            /* ---- LOCK OVERLAY ---- */
            if (locked) {
                Box(Modifier.fillMaxSize()) {
                    Box(
                        Modifier.align(Alignment.BottomStart)
                            .padding(start = 12.dp, bottom = 90.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(Color(0xB3000000))
                            .clickable {
                                locked = false
                                controlsVisible = true
                                toast.show("Screen unlocked")
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WebIcon("lock-open", size = 16.dp, color = Color.White)
                            Text("Unlock", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }

        /* ---------------- player settings panel (ytplayer reference) ---------------- */
        // The settings panel shows in the MIDDLE of the screen (landscape:
        // above the bottom edge; portrait fullscreen: centered) and closes on
        // an outside press — same in normal mode (reference spec).
        if (menu != null) {
            val activeServer = host.servers().firstOrNull { it.id == host.serverId() }
            val laneLabel = when (activeServer?.audio) {
                "dub" -> "Dub"
                "hardsub" -> "Hardsub"
                "sub" -> "Sub"
                else -> when (host.audioLang()) {
                    "dub" -> "Dub"
                    "hardsub" -> "Hardsub"
                    else -> "Sub"
                }
            }
            val resList = state.qualities.filter { it != "auto" }
                .sortedByDescending { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
            val qualityMax = resList.firstOrNull()?.filter { c -> c.isDigit() }?.toIntOrNull()
            val qualityValue = if (state.quality == "auto") {
                if (qualityMax != null) "Auto (${qualityMax}p)" else "Auto"
            } else state.quality
            val epN = host.epNumber()
            val totalE = host.totalEps()
            val pipSupported = isPipSupported()
            PlayerSettingsPanel(
                centered = !(fullscreen && rotatedFullscreen),
                raiseAboveBottom = fullscreen && rotatedFullscreen,
                onDismiss = { menu = null },
            ) {
                when (menu) {
                    "servers" -> {
                        SheetTitle("Servers", onClose = { menu = "root" })
                        SheetCheckRow("Auto (best available)", host.serverId().isEmpty()) {
                            host.onPickServer(""); menu = null
                        }
                        host.servers().forEach { s ->
                            SheetCheckRow("${s.group} · ${s.label}", host.serverId() == s.id) {
                                host.onPickServer(s.id); menu = null
                            }
                        }
                        if (host.serversLoading()) {
                            Text("Resolving more servers…", color = LocalArcaneColors.current.text2, fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                        }
                    }
                    "audio" -> {
                        SheetTitle("Audio track", onClose = { menu = "root" })
                        val anySub = host.servers().any { it.audio == "sub" }
                        val anyHard = host.servers().any { it.audio == "hardsub" }
                        val anyDub = host.servers().any { it.audio == "dub" }
                        SheetCheckRow("Sub (Japanese)", laneLabel == "Sub", enabled = anySub) {
                            host.onAudioPick("sub"); menu = null
                        }
                        SheetCheckRow(
                            "Hardsub (Japanese)", laneLabel == "Hardsub", enabled = anyHard,
                            note = if (anyHard) null else "Not found for this episode",
                        ) { host.onAudioPick("hardsub"); menu = null }
                        SheetCheckRow(
                            "Dub (English)", laneLabel == "Dub", enabled = anyDub,
                            note = if (anyDub) null else "Not found for this episode",
                        ) { host.onAudioPick("dub"); menu = null }
                        Text(
                            "Switching moves to a server that carries the chosen audio and keeps your position.",
                            color = LocalArcaneColors.current.text2, fontSize = 11.sp, lineHeight = 14.sp,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                    "queue" -> {
                        SheetTitle("Play queue", onClose = { menu = "root" })
                        val cur = PlayQueue.current.value
                        if (cur != null) {
                            Text(
                                "Now playing — ${cur.title} · ${cur.epLabel}",
                                color = LocalArcaneColors.current.text2, fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                            )
                        }
                        // queue actions — shuffle / loop / clear (ytkace parity)
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            QueueChip("shuffle", "Shuffle", PlayQueue.shuffled.value) {
                                PlayQueue.toggleShuffle()
                                toast.show(if (PlayQueue.shuffled.value) "Queue shuffled" else "Queue in order")
                            }
                            QueueChip("rotate-cw", "Loop", PlayQueue.loopMode.value != "off") {
                                val next = when (PlayQueue.loopMode.value) { "off" -> "all"; "all" -> "one"; else -> "off" }
                                PlayQueue.setLoop(next)
                                toast.show(
                                    when (next) { "all" -> "Loop queue"; "one" -> "Loop this episode"; else -> "Loop off" },
                                )
                            }
                            QueueChip("trash-2", "Clear", false) {
                                PlayQueue.clear()
                                toast.show("Queue cleared")
                            }
                        }
                        val queued = PlayQueue.effectiveOrder()
                        if (queued.isEmpty()) {
                            Text(
                                "Queue is empty — use Play next / Play last from any episode.",
                                color = LocalArcaneColors.current.text2, fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            )
                        }
                        queued.forEachIndexed { i, item ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    PlayQueue.playById(item.id)
                                    host.onPlayFromQueue(item.mediaId, item.episode)
                                    menu = null
                                }.padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                WebIcon("play", size = 14.dp, color = LocalArcaneColors.current.text2)
                                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                    Text(item.title, color = LocalArcaneColors.current.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(item.epLabel, color = LocalArcaneColors.current.text2, fontSize = 11.sp)
                                }
                                Box(Modifier.size(34.dp).clickable { PlayQueue.move(item.id, i - 1) }, contentAlignment = Alignment.Center) {
                                    WebIcon("chevron-up", size = 16.dp, color = LocalArcaneColors.current.text2)
                                }
                                Box(Modifier.size(34.dp).clickable { PlayQueue.move(item.id, i + 1) }, contentAlignment = Alignment.Center) {
                                    WebIcon("chevron-down", size = 16.dp, color = LocalArcaneColors.current.text2)
                                }
                                Box(Modifier.size(34.dp).clickable { PlayQueue.remove(item.id) }, contentAlignment = Alignment.Center) {
                                    WebIcon("x", size = 16.dp, color = LocalArcaneColors.current.text2)
                                }
                            }
                        }
                        // next episodes of the playing series (existing behavior)
                        if (totalE > 0 && epN in 1 until totalE) {
                            Text(
                                "More from this series",
                                color = LocalArcaneColors.current.text2, fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            )
                            ((epN + 1)..minOf(totalE, epN + 10)).forEach { n ->
                                SheetCheckRow("Episode $n", false) { host.onGoEp(n); menu = null }
                            }
                        }
                    }
                    "sleep" -> {
                        SheetTitle("Sleep timer", onClose = { menu = "root" })
                        listOf(5, 10, 15, 30, 45, 60).forEach { m ->
                            val armed = SleepTimer.active && !SleepTimer.waitingForEpisodeEnd && Settings.current.sleepTimerMin == m
                            SheetCheckRow("$m minutes", armed) {
                                Settings.update { it.copy(sleepTimerMin = m, sleepAtEpisodeEnd = false) }
                                SleepTimer.start(m, false) {
                                    engine.pause()
                                    toast.show("Sleep timer — playback paused")
                                }
                                menu = null
                                toast.show("Sleep timer set — $m minutes")
                            }
                        }
                        SheetToggleRow("clock", "Sleep at the end of this episode", Settings.current.sleepAtEpisodeEnd || SleepTimer.waitingForEpisodeEnd) {
                            val on = !Settings.current.sleepAtEpisodeEnd
                            Settings.update { it.copy(sleepAtEpisodeEnd = on) }
                            if (on) {
                                SleepTimer.start(0, true) {
                                    engine.pause()
                                    toast.show("Sleep timer — playback paused")
                                }
                                toast.show("Will pause at the end of this episode")
                            } else {
                                SleepTimer.cancel()
                                toast.show("Sleep timer canceled")
                            }
                        }
                        if (SleepTimer.active || SleepTimer.waitingForEpisodeEnd) {
                            SheetCheckRow("Turn off sleep timer", false) {
                                SleepTimer.cancel()
                                toast.show("Sleep timer off")
                                menu = null
                            }
                        }
                    }
                    "stopat" -> {
                        SheetTitle("Playback end time", onClose = { menu = "root" })
                        SheetCheckRow(
                            "Off",
                            Settings.current.stopAtSec <= 0.0,
                        ) {
                            Settings.update { it.copy(stopAtSec = -1.0) }
                            toast.show("Playback end time off")
                            menu = null
                        }
                        if (state.durationMs > 0) {
                            SheetCheckRow(
                                "Stop at ${formatTime(state.positionMs)} (current position)",
                                abs(Settings.current.stopAtSec - state.positionMs / 1000.0) < 0.5,
                            ) {
                                Settings.update { it.copy(stopAtSec = state.positionMs / 1000.0) }
                                toast.show("Playback will stop at ${formatTime(state.positionMs)}")
                                menu = null
                            }
                        }
                        Text(
                            "Playback pauses here every time — handy for falling asleep to an episode.",
                            color = LocalArcaneColors.current.text2, fontSize = 11.sp, lineHeight = 14.sp,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                    "sponsorblock" -> {
                        SheetTitle("SponsorBlock", onClose = { menu = "root" })
                        if (host.videoId().isEmpty()) {
                            Text(
                                "This content has no community segments. The provider's intro/outro windows still auto-skip under the same rules.",
                                color = LocalArcaneColors.current.text2, fontSize = 11.sp, lineHeight = 14.sp,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                            )
                        } else {
                            Text(
                                "${sbSegments.size} community segment(s) for this video.",
                                color = LocalArcaneColors.current.text2, fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                            )
                        }
                        SheetToggleRow("fast-forward", "Skip segments automatically", Settings.current.sbAutoSkip) {
                            Settings.update { it.copy(sbAutoSkip = !it.sbAutoSkip) }
                        }
                        SheetToggleRow("sparkles", "Show skip notices", Settings.current.sbSkipNotice) {
                            Settings.update { it.copy(sbSkipNotice = !it.sbSkipNotice) }
                        }
                        SheetToggleRow("volume-2", "Skip sound", Settings.current.sbSkipSound) {
                            Settings.update { it.copy(sbSkipSound = !it.sbSkipSound) }
                        }
                        SheetToggleRow("eye", "Progress markers", Settings.current.sbMarkers) {
                            Settings.update { it.copy(sbMarkers = !it.sbMarkers) }
                        }
                        Text(
                            "Categories",
                            color = LocalArcaneColors.current.text2, fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                        SponsorBlockApi.CATEGORIES.take(8).forEach { c ->
                            val on = c.key in Settings.current.sbCategories
                            SheetCheckRow(SponsorBlockApi.categoryLabel(c.key), on) {
                                val cur = Settings.current.sbCategories
                                Settings.update {
                                    it.copy(sbCategories = if (on) cur - c.key else cur + c.key)
                                }
                                sponsor.bind(if (Settings.current.sponsorBlock) host.videoId() else "", Settings.current.sbCategories)
                            }
                        }
                        if (host.videoId().isNotEmpty()) {
                            if (reportStartSec == null) {
                                SheetRow("plus", "Report a segment", "Start here (${formatTime(state.positionMs)})") {
                                    reportStartSec = state.positionMs / 1000.0
                                    toast.show("Start set — seek to the segment end and pick a category")
                                }
                            } else {
                                Text(
                                    "Segment starts at ${formatTime((reportStartSec!! * 1000).toLong())} — pick the category that ends here (${formatTime(state.positionMs)}):",
                                    color = LocalArcaneColors.current.text, fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                                )
                                SponsorBlockApi.CATEGORIES.take(8).forEach { c ->
                                    SheetCheckRow(c.label, false) {
                                        val s = reportStartSec ?: return@SheetCheckRow
                                        val e = state.positionMs / 1000.0
                                        scope.launch {
                                            SponsorBlockApi.submit(host.videoId(), c.key, s, e)
                                            toast.show("Segment submitted to SponsorBlock")
                                        }
                                        reportStartSec = null
                                        menu = null
                                    }
                                }
                                SheetRow("x", "Cancel report", "") {
                                    reportStartSec = null
                                }
                            }
                        }
                    }
                    "transcript" -> {
                        SheetTitle("Transcript", onClose = { menu = "captions" })
                        val trackUrl = host.subtitleUrlFor(state.selectedSubtitle)
                        LaunchedEffect(state.selectedSubtitle) {
                            if (trackUrl == null) {
                                transcript = null
                                return@LaunchedEffect
                            }
                            transcriptLoading = true
                            transcript = Transcripts.load(trackUrl)
                            transcriptLoading = false
                        }
                        if (state.selectedSubtitle == "off" || trackUrl == null) {
                            Text(
                                "Turn captions on to load the transcript.",
                                color = LocalArcaneColors.current.text2, fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            )
                        } else if (transcriptLoading) {
                            Text(
                                "Loading transcript…",
                                color = LocalArcaneColors.current.text2, fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            )
                        } else {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                PillSmall("Copy all") {
                                    transcript?.let {
                                        com.arcane.player.copyToClipboard("Transcript", Transcripts.asText(it))
                                        toast.show("Transcript copied")
                                    }
                                }
                                PillSmall("Share") {
                                    transcript?.let {
                                        com.arcane.player.shareText(
                                            host.title(),
                                            "Transcript — ${host.title()}\n" + Transcripts.asText(it),
                                        )
                                    }
                                }
                            }
                            val lines = transcript.orEmpty()
                            if (lines.isEmpty()) {
                                Text(
                                    "No transcript lines found for this track.",
                                    color = LocalArcaneColors.current.text2, fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                )
                            }
                            lines.forEach { line ->
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        engine.seekTo((line.startSec * 1000).toLong())
                                        menu = null
                                    }.padding(horizontal = 20.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        Transcripts.formatStamp(line.startSec),
                                        color = LocalArcaneColors.current.brand,
                                        fontSize = 11.sp,
                                        modifier = Modifier.width(52.dp),
                                    )
                                    Text(
                                        line.text,
                                        color = LocalArcaneColors.current.text,
                                        fontSize = 13.sp, lineHeight = 17.sp,
                                        modifier = Modifier.padding(start = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                    "speed" -> {
                        SheetTitle("Playback speed", onClose = { menu = "root" })
                        listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s ->
                            SheetCheckRow(speedLabel(s), abs(state.speed - s) < 0.01f) {
                                engine.setSpeed(s); Settings.update { it.copy(defaultSpeed = s) }
                            }
                        }
                        // fine slider — meTube addFineSpeed (0.25–4, 0.01 steps, −/+ steppers)
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("−", color = LocalArcaneColors.current.text, fontSize = 20.sp, modifier = Modifier
                                .clickable { engine.setSpeed((state.speed - 0.01f).coerceIn(0.25f, 4f)) }
                                .padding(horizontal = 12.dp, vertical = 8.dp))
                            Slider(
                                value = state.speed.coerceIn(0.25f, 4f),
                                onValueChange = { engine.setSpeed((it).coerceIn(0.25f, 4f)) },
                                valueRange = 0.25f..4f,
                                modifier = Modifier.weight(1f),
                            )
                            Text("+", color = LocalArcaneColors.current.text, fontSize = 20.sp, modifier = Modifier
                                .clickable { engine.setSpeed((state.speed + 0.01f).coerceIn(0.25f, 4f)) }
                                .padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                        Text(
                            "Fine speed ${speedLabel(state.speed)}",
                            color = LocalArcaneColors.current.text2, fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                    "quality" -> {
                        SheetTitle("Quality for current video", onClose = { menu = "root" })
                        SheetQualityRow(
                            title = "Auto (recommended)",
                            note = "Adjusts to give you the best experience for your conditions",
                            selected = state.quality == "auto",
                        ) { engine.setQuality("auto"); menu = null }
                        SheetQualityRow(
                            title = "Higher picture quality",
                            note = "Uses more data",
                            selected = state.quality == resList.firstOrNull(),
                        ) { resList.firstOrNull()?.let { engine.setQuality(it) }; menu = null }
                        SheetQualityRow(
                            title = "Data saver",
                            note = "Lower picture quality",
                            selected = state.quality == resList.lastOrNull(),
                        ) { resList.lastOrNull()?.let { engine.setQuality(it) }; menu = null }
                        resList.forEach { q ->
                            SheetCheckRow(q, state.quality == q) { engine.setQuality(q); menu = null }
                        }
                        Text(
                            "This selection only applies to the current video. For all videos, go to You → Settings → Player.",
                            color = LocalArcaneColors.current.text2.copy(alpha = 0.7f), fontSize = 11.sp, lineHeight = 14.sp,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        )
                    }
                    "captions" -> {
                        SheetTitle("Captions", onClose = { menu = "root" })
                        val tracks = state.subtitleTracks.filter { it != "off" }
                        if (tracks.isEmpty()) {
                            Text(
                                "No subtitle tracks on this server — switch servers to get subs.",
                                color = LocalArcaneColors.current.text2, fontSize = 11.sp, lineHeight = 14.sp,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            )
                        }
                        SheetCheckRow("Off", state.selectedSubtitle == "off") { engine.selectSubtitle("off"); menu = null }
                        tracks.forEach { t ->
                            SheetCheckRow(t, state.selectedSubtitle == t) { engine.selectSubtitle(t); menu = null }
                        }
                        if (Settings.current.transcriptEnabled && state.selectedSubtitle != "off") {
                            SheetRow("file-json", "Transcript", "Copy or share the caption text") {
                                menu = "transcript"
                            }
                        }
                        SheetRow("settings", "Style", "Size, font, outline") {
                            host.onOpenSubtitleStyle()
                            menu = null
                        }
                    }
                    else -> {
                        // meTube gear sheet (openPlayerMenu): quality / audio / subtitles / speed /
                        // server / autoplay / loop / zoom / pip / ambient / lock / download / queue
                        if (host.servers().isNotEmpty()) {
                            SheetRow("antenna", "Server", activeServer?.label?.takeIf { it.isNotBlank() } ?: "Auto") { menu = "servers" }
                        }
                        SheetRow("settings", "Quality", qualityValue) { menu = "quality" }
                        SheetRow("languages", "Audio track", laneLabel) { menu = "audio" }
                        val subsAvailable = state.subtitleTracks.any { it != "off" }
                        SheetRow(
                            "subtitles", "Captions",
                            if (subsAvailable) (if (state.selectedSubtitle != "off") "On" else "Off") else "None on this server",
                        ) { menu = "captions" }
                        // Playback speed / Quality rows — always present like the
                        // reference root menu (Servers, Audio, Subs, Speed, Quality,
                        // Queue, Loop)
                        SheetRow("gauge", "Playback speed", speedLabel(state.speed)) { menu = "speed" }
                        if (Settings.current.sleepRow) {
                            SheetRow(
                                "clock", "Sleep timer",
                                when {
                                    SleepTimer.waitingForEpisodeEnd -> "At episode end"
                                    SleepTimer.active -> "In ${SleepTimer.remainingLabel()}"
                                    else -> "Off"
                                },
                            ) { menu = "sleep" }
                        }
                        SheetRow(
                            "clock", "Playback end time",
                            if (Settings.current.stopAtSec > 0.0) formatTime((Settings.current.stopAtSec * 1000).toLong()) else "Off",
                        ) { menu = "stopat" }
                        SheetRow(
                            "shield", "SponsorBlock",
                            if (!Settings.current.sponsorBlock) "Off"
                            else "${sbSegments.size} segments",
                        ) { menu = "sponsorblock" }
                        SheetRow("list-video", "Episodes", "EP $epN" + if (totalE > 0 && epN in 1 until totalE) "–${minOf(totalE, epN + 9)}" else "") { menu = "queue" }
                        SheetToggleRow("sparkles", "Autoplay next episode", Settings.current.autoplayNext) {
                            Settings.update { it.copy(autoplayNext = !it.autoplayNext) }
                            toast.show(if (Settings.current.autoplayNext) "Autoplay on" else "Autoplay off")
                        }
                        if (Settings.current.loopRow) {
                            SheetToggleRow("rotate-cw", "Loop episode", state.loop) { engine.setLoop(!state.loop) }
                        }
                        SheetToggleRow("sun", "Ambient", Settings.current.ambientMode) {
                            Settings.update { it.copy(ambientMode = !it.ambientMode) }
                            toast.show(if (Settings.current.ambientMode) "Ambient on" else "Ambient off")
                        }
                        SheetToggleRow("eye", "Keep controls visible", Settings.current.keepControlsVisible) {
                            Settings.update { it.copy(keepControlsVisible = !it.keepControlsVisible) }
                            if (Settings.current.keepControlsVisible) controlsVisible = true
                        }
                        SheetToggleRow("eye-off", "Remove dimming", Settings.current.removeDimming) {
                            Settings.update { it.copy(removeDimming = !it.removeDimming) }
                        }
                        if (pipSupported && Settings.current.pipRow) {
                            SheetRow("pip", "Pop-up player (PiP)", "Watch in a small window") {
                                menu = null
                                val ok = tryEnterPip()
                                if (ok) host.onPipEntered()
                            }
                        }
                        SheetRow("lock", "Lock screen", if (locked) "On" else "Off") {
                            menu = null
                            locked = true
                            controlsVisible = false
                            toast.show("Screen locked — drag the unlock pill")
                        }
                        SheetRow("download", "Download", host.episodeLabel()) {
                            menu = null
                            host.onDownloadClick()
                        }
                        Text(
                            "More from the video page — likes, share, save, comments.",
                            color = LocalArcaneColors.current.text2.copy(alpha = 0.6f),
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        /* ---- Cast device picker (reference cast button) ---- */
        if (castOpen) {
            CastPanel(
                centered = fullscreen,
                onToast = { toast.show(it) },
                onClose = { castOpen = false },
            )
        }
    }
}

/* ------------------------------------------------------------------ */
/* Pieces                                                               */
/* ------------------------------------------------------------------ */

/** 48dp icon button — mobile_player_icon_button, 12dp glyph padding. */
@Composable
private fun PlayerIconButton(icon: String, desc: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).then(modifier).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        WebIcon(icon, size = 24.dp, color = Color.White)
    }
}

/** Time pill (reference IMG_6481): small 12sp digits on a dark stadium —
 *  position white, duration #bbb. */
@Composable
private fun TimePill(positionMs: Long, durationMs: Long) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(PILL_BG)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(formatTime(positionMs), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(
            if (durationMs > 0) " / ${formatTime(durationMs)}" else "",
            color = YT_TEXT2,
            fontSize = 12.sp,
        )
    }
}

/** Chapter pill: » glyph + current chapter title + small chevron
 *  (reference IMG_6440/IMG_6444). */
@Composable
private fun ChapterPill(title: String?, onClick: () -> Unit) {
    if (title.isNullOrBlank()) return
    Row(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(PILL_BG)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // double-chevron glyph (reference DoubleChevronGlyph, filled)
        Canvas(Modifier.size(12.dp)) {
            val s = size.width / 24f
            fun chevron(x: Float) {
                val p = androidx.compose.ui.graphics.Path().apply {
                    moveTo(x * s, 6f * s)
                    lineTo((x - 1.41f) * s, 7.41f * s)
                    lineTo((x + 3.17f) * s, 12f * s)
                    lineTo((x - 1.41f) * s, 16.59f * s)
                    lineTo(x * s, 18f * s)
                    lineTo((x + 6f) * s, 12f * s)
                    close()
                }
                drawPath(p, Color.White)
            }
            chevron(5.5f)
            chevron(12.5f)
        }
        Text(
            title,
            color = Color.White,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 150.dp),
        )
        WebIcon("chevron-right", size = 12.dp, color = Color.White.copy(alpha = 0.8f))
    }
}

/** Autoplay pill button (reference IcAutoplayPill): the 39x24 stadium with
 *  the toggle knob — ON: light knob + dark play triangle on the right;
 *  OFF: dark knob + white pause bars on the left. */
@Composable
private fun AutoplayPillButton(targetSize: Dp, onClick: () -> Unit) {
    val on = Settings.current.autoplayNext
    Box(Modifier.size(targetSize).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(39.dp, 24.dp)) {
            val s = size.width / 39f
            val h = 24f * s
            drawRoundRect(
                color = Color.White.copy(alpha = 0.30f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(h / 2f, h / 2f),
            )
            if (on) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.55f),
                    radius = 9.6f * s,
                    center = Offset(27.2f * s, 12f * s),
                )
                val tri = androidx.compose.ui.graphics.Path().apply {
                    moveTo(25.4f * s, 7.9f * s)
                    lineTo(25.4f * s, 16.1f * s)
                    lineTo(32f * s, 12f * s)
                    close()
                }
                drawPath(tri, Color(0xFF0F0F0F))
            } else {
                drawCircle(
                    color = Color(0x8C000000),
                    radius = 9.6f * s,
                    center = Offset(11.8f * s, 12f * s),
                )
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(8.6f * s, 8.1f * s),
                    size = androidx.compose.ui.geometry.Size(2.5f * s, 7.8f * s),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(1f * s, 1f * s),
                )
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(12.5f * s, 8.1f * s),
                    size = androidx.compose.ui.geometry.Size(2.5f * s, 7.8f * s),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(1f * s, 1f * s),
                )
            }
        }
    }
}

/**
 * Player settings panel — the ytplayer reference panel opens in the MIDDLE
 * of the screen (landscape: above the bottom edge) and closes on an outside
 * press — same in normal mode. Dark rgba(28,28,28,0.95), 240dp column.
 */
@Composable
private fun PlayerSettingsPanel(
    centered: Boolean,
    raiseAboveBottom: Boolean,
    onDismiss: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(Color(0x66000000))
                .pointerInput(Unit) { detectTapGestures(onTap = { onDismiss() }) },
        ) {
            // the panel sits on video — always the dark palette so sheet rows
            // keep white text in the light theme too
            androidx.compose.runtime.CompositionLocalProvider(
                com.arcane.core.theme.LocalArcaneColors provides com.arcane.core.theme.playerPanelColors(),
            ) {
            Column(
                Modifier
                    .align(if (centered) Alignment.Center else Alignment.BottomCenter)
                    .padding(bottom = if (!centered && raiseAboveBottom) 84.dp else 0.dp)
                    .widthIn(max = 280.dp)
                    .heightIn(max = 430.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xF21C1C1C))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .verticalScroll(rememberScrollState()),
                content = content,
            )
            }
        }
    }
}

/** Cast device picker (reference IMG_6447): "Select a device" + spinner and
 *  the AirPlay & Bluetooth / nearby / add / learn-more rows. The floating
 *  sheet variant in portrait, centered panel in fullscreen. */
@Composable
private fun CastPanel(centered: Boolean, onToast: (String) -> Unit, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(Color(0x66000000))
                .pointerInput(Unit) { detectTapGestures(onTap = { onClose() }) },
        ) {
            Column(
                Modifier
                    .align(if (centered) Alignment.Center else Alignment.BottomCenter)
                    .padding(bottom = if (!centered) 16.dp else 0.dp)
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xF21C1C1C))
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                // always-dark palette (panel sits on video)
                androidx.compose.runtime.CompositionLocalProvider(
                    com.arcane.core.theme.LocalArcaneColors provides com.arcane.core.theme.playerPanelColors(),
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

/** Fullscreen actions-pill icon — MobilePlayerAction style (38dp, 10dp glyph). */
@Composable
private fun PlayerActionIcon(icon: String, active: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(38.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        WebIcon(icon, size = 18.dp, color = if (active) LocalArcaneColors.current.brand else Color.White)
    }
}

/** Glass pill — bg_mobile_player_pill (#B3000000, radius 100dp). */
@Composable
private fun GlassPill(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = Color.White,
        fontSize = 12.sp,
        modifier = Modifier
            .padding(end = 6.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(Color(0xB3000000))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    )
}

@Composable
private fun GlassPillLabel(label: String, modifier: Modifier = Modifier) {
    Text(
        label,
        color = Color.White,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        textAlign = TextAlign.Center,
        modifier = modifier
            .clip(RoundedCornerShape(100.dp))
            .background(Color(0xB3000000))
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

@Composable
private fun SkipPill(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = Color.White,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xB3000000))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    )
}

/** YouTubeOverlay ripple: circle + "N seconds" rolling pill at the tap side. */
@Composable
private fun DtapRippleView(forward: Boolean, seconds: Int, appearAtFraction: Float, alpha: Float, modifier: Modifier = Modifier) {
    Box(modifier) {
        Row(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(appearAtFraction)
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!forward) {
                WebIcon("chevron-left", size = 22.dp, color = Color.White.copy(alpha = alpha))
            }
            Text(
                "$seconds seconds",
                color = Color.White.copy(alpha = alpha),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            if (forward) {
                WebIcon("chevron-right", size = 22.dp, color = Color.White.copy(alpha = alpha))
            }
        }
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = if (forward) (appearAtFraction * 340).dp else 40.dp)
                .size(88.dp)
                .alpha(alpha)
                .clip(CircleShape)
                .background(Color(0x66FFFFFF)),
        )
    }
}

@Composable
private fun UpNextCard(
    modifier: Modifier = Modifier,
    secondsLeft: Int,
    autoplay: Boolean,
    nextLabel: String,
    onToggleAutoplay: () -> Unit,
    onCancel: () -> Unit,
    onPlayNow: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xE6000000))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Up next in ${secondsLeft}s", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(nextLabel, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Cancel",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(Color(0x33FFFFFF))
                    .clickable(onClick = onCancel)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Text(
                "Play now",
                color = Color.Black,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(Color.White)
                    .clickable(onClick = onPlayNow)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        Row(
            Modifier.clickable(onClick = onToggleAutoplay).padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier.size(14.dp).clip(CircleShape)
                    .background(if (autoplay) LocalArcaneColors.current.brand else Color(0x55FFFFFF)),
                contentAlignment = Alignment.Center,
            ) {
                if (autoplay) WebIcon("check", size = 9.dp, color = Color.White)
            }
            Text("Autoplay is ${if (autoplay) "on" else "off"}", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
        }
    }
}

/**
 * PlayerTimeBar — 1:1 port of the ytplayer reference Seekbar, pinned to the
 * very bottom edge of the player:
 *  · shown state (controls on OR a scrub is live) — translucent 25% track,
 *    buffered 45% range, RED played line (#FF0000) + red thumb; only a live
 *    drag grows the line slightly;
 *  · hidden state — a real PROGRESS line: watched portion white (80%), rest
 *    dimmed (20%), no thumb, no red (reference IMG_6512 / recording
 *    12-17-24: "the red line and the thumb appear only when the user presses");
 *  · both states render chapter boundaries as small gaps in the line and the
 *    SponsorBlock markers stay visible (ytkace parity).
 * A 28dp touch strip above the line scrubs; the time bubble rides the thumb.
 */
@Composable
private fun PlayerTimeBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    shown: Boolean,
    chapterStarts: List<Float> = emptyList(),
    scrubbing: Boolean,
    scrubFrac: Float,
    markers: List<Triple<Float, Float, Color>> = emptyList(),
    onScrubStart: () -> Unit,
    onScrub: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val frac = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bufFrac = if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val shownFrac = if (scrubbing) scrubFrac else frac
    val interactive = shown && !scrubbing
    val dragging = scrubbing
    val lineH = if (dragging) 4.dp else 2.dp
    val thumbR = if (dragging) 7.dp else 5.dp
    val density = androidx.compose.ui.platform.LocalDensity.current
    var barWidthPx by remember { mutableIntStateOf(0) }
    // chapter gaps measure ~0.62% of the bar width (reference IMG_6512)
    val GAP = 0.0062f
    // segments between chapter boundaries — the same list serves both states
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

    // latest values for the long-lived gesture block (no stale captures)
    val currentScrubFrac by rememberUpdatedState(shownFrac)
    val currentOnScrubStart by rememberUpdatedState(onScrubStart)
    val currentOnScrub by rememberUpdatedState(onScrub)
    val currentOnScrubEnd by rememberUpdatedState(onScrubEnd)

    Box(modifier.heightIn(min = 28.dp).onSizeChanged { barWidthPx = it.width }) {
        // scrub band — the full-width touch strip above the line
        Box(
            Modifier.fillMaxWidth().height(28.dp)
                .pointerInput(interactive) {
                    if (!interactive) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        currentOnScrubStart()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        currentOnScrub((down.position.x / w).coerceIn(0f, 1f))
                        while (true) {
                            val e = awaitPointerEvent()
                            val pressed = e.changes.firstOrNull { it.pressed } ?: break
                            currentOnScrub((pressed.position.x / w).coerceIn(0f, 1f))
                        }
                        currentOnScrubEnd(currentScrubFrac)
                    }
                },
        )
        // the line itself — pinned to the bottom edge (lineOffset 1dp)
        Canvas(
            Modifier.fillMaxWidth().height(lineH).align(Alignment.BottomCenter).padding(bottom = 1.dp),
        ) {
            val trackW = size.width
            val y = size.height / 2f
            val playedPct = shownFrac
            // track segments (gap at every chapter boundary)
            segs.forEach { (a, b) ->
                if (shown) {
                    drawLine(
                        color = YT_TRACK,
                        start = Offset(trackW * a, y), end = Offset(trackW * b, y),
                        strokeWidth = size.height,
                    )
                } else {
                    // hidden state — a real PROGRESS line per segment
                    val watchedEnd = minOf(b, playedPct)
                    val restStart = maxOf(a, playedPct)
                    if (watchedEnd > a) drawLine(
                        color = YT_WATCHED,
                        start = Offset(trackW * a, y), end = Offset(trackW * watchedEnd, y),
                        strokeWidth = size.height,
                    )
                    if (restStart < b) drawLine(
                        color = YT_IDLE_TRACK,
                        start = Offset(trackW * restStart, y), end = Offset(trackW * b, y),
                        strokeWidth = size.height,
                    )
                }
            }
            // buffered range — only in the shown state
            if (shown) {
                segs.forEach { (a, b) ->
                    val w = minOf(b, bufFrac) - a
                    if (w > 0f) drawLine(
                        color = YT_BUFFER_TRACK,
                        start = Offset(trackW * a, y), end = Offset(trackW * (a + w), y),
                        strokeWidth = size.height,
                    )
                }
            }
            // played range: red, thin — ONLY while pressed / controls on
            if (shown) {
                segs.forEach { (a, b) ->
                    val w = minOf(b, playedPct) - a
                    if (w > 0f) drawLine(
                        color = YT_RED,
                        start = Offset(trackW * a, y), end = Offset(trackW * (a + w), y),
                        strokeWidth = size.height,
                    )
                }
            }
            // SponsorBlock category markers (ytkace parity)
            markers.forEach { (m0, m1, c) ->
                drawLine(
                    color = c.copy(alpha = 0.85f),
                    start = Offset(trackW * m0, y), end = Offset(trackW * m1.coerceAtLeast(m0 + 0.002f), y),
                    strokeWidth = size.height,
                )
            }
            // thumb: red dot sitting ON the line — shown state only
            if (shown) {
                drawCircle(color = YT_RED, radius = thumbR.toPx(), center = Offset(trackW * playedPct, y))
            }
        }
        // scrub time bubble riding the thumb
        if (scrubbing && durationMs > 0) {
            val barWidthDp = with(density) { barWidthPx.toFloat().toDp() }
            Text(
                formatTime((shownFrac * durationMs).toLong()),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(x = (barWidthDp - 104.dp) * (shownFrac - 0.5f))
                    .clip(RoundedCornerShape(16.dp))
                    .background(PILL_BG)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}

/* ---------------- sheet pieces — sheet_mobile_quality.xml anatomy ---------------- */

/** 16sp title + hairline divider (sheet scaffold). */
@Composable
private fun SheetTitle(title: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = LocalArcaneColors.current.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Box(Modifier.size(32.dp).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            WebIcon("chevron-down", size = 18.dp, color = LocalArcaneColors.current.text2)
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(LocalArcaneColors.current.line))
}

/** One choice row — item_mobile_quality_row: check gutter + label, 20dp padding. */
@Composable
private fun SheetCheckRow(label: String, checked: Boolean, enabled: Boolean = true, note: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (checked) WebIcon("check", size = 18.dp, color = LocalArcaneColors.current.text)
        }
        Column(Modifier.padding(start = 8.dp)) {
            Text(
                label,
                color = if (enabled) LocalArcaneColors.current.text else LocalArcaneColors.current.text2.copy(alpha = 0.6f),
                fontSize = 15.sp,
            )
            note?.let {
                Text(it, color = LocalArcaneColors.current.text2, fontSize = 11.sp, lineHeight = 14.sp)
            }
        }
    }
}

/** Root-menu row: icon + label + right value + chevron. */
@Composable
private fun SheetRow(icon: String, label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WebIcon(icon, size = 20.dp, color = LocalArcaneColors.current.text)
        Text(label, color = LocalArcaneColors.current.text, fontSize = 15.sp, modifier = Modifier.padding(start = 14.dp))
        Spacer(Modifier.weight(1f))
        Text(value, color = LocalArcaneColors.current.text2, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 170.dp))
        WebIcon("chevron-right", size = 16.dp, color = LocalArcaneColors.current.text2, modifier = Modifier.padding(start = 6.dp))
    }
}

/** Toggle row (Autoplay / Loop) — check on the right like YouTube's toggles. */
@Composable
private fun SheetToggleRow(icon: String, label: String, on: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WebIcon(icon, size = 20.dp, color = LocalArcaneColors.current.text)
        Text(label, color = LocalArcaneColors.current.text, fontSize = 15.sp, modifier = Modifier.padding(start = 14.dp))
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.width(38.dp).height(22.dp).clip(RoundedCornerShape(100.dp))
                .background(if (on) LocalArcaneColors.current.brand else LocalArcaneColors.current.text.copy(alpha = 0.25f))
                .padding(2.dp),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(18.dp).clip(CircleShape).background(Color.White))
        }
    }
}

/** Queue sheet action chip (shuffle / loop / clear). */
@Composable
private fun QueueChip(icon: String, label: String, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(100.dp))
            .background(
                if (active) LocalArcaneColors.current.brand.copy(alpha = 0.22f)
                else LocalArcaneColors.current.line.copy(alpha = 0.6f),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        WebIcon(icon, size = 15.dp, color = if (active) LocalArcaneColors.current.brand else LocalArcaneColors.current.text)
        Text(label, color = LocalArcaneColors.current.text, fontSize = 12.sp)
    }
}

/** Small pill action (transcript copy/share). */
@Composable
private fun PillSmall(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = LocalArcaneColors.current.text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(LocalArcaneColors.current.line.copy(alpha = 0.6f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

/** Quality rung row — two-line (title + note) with the check gutter. */
@Composable
private fun SheetQualityRow(title: String, note: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (selected) WebIcon("check", size = 18.dp, color = LocalArcaneColors.current.text)
        }
        Column(Modifier.padding(start = 8.dp)) {
            Text(title, color = LocalArcaneColors.current.text, fontSize = 15.sp)
            Text(note, color = LocalArcaneColors.current.text2, fontSize = 12.sp, lineHeight = 15.sp)
        }
    }
}
