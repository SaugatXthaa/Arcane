package com.arcane.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.MutableState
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.arcane.core.store.Settings
import com.arcane.core.store.nowMs
import com.arcane.player.gestures.ScreenEdge
import com.arcane.player.gestures.edgeOf
import com.arcane.player.gestures.newDtapRipple
import com.arcane.player.gestures.DtapRippleView
import com.arcane.player.gestures.GestureOsd
import com.arcane.player.gestures.OsdKind
import com.arcane.player.gestures.volumeEdgeIsLeft
import com.arcane.player.ui.LoadYouTubeFont
import com.arcane.player.ui.YouTubeCenterBg
import com.arcane.player.ui.YouTubeDims
import com.arcane.player.ui.YouTubePillBg
import com.arcane.player.ui.YouTubeRed
import com.arcane.player.ui.YouTubeRoboto
import com.arcane.player.ui.YouTubeScrimBottom
import com.arcane.player.ui.YouTubeScrimTop
import com.arcane.player.ui.YouTubeSheetBg
import com.arcane.player.ui.YouTubeText2
import com.arcane.player.ui.YtIcon
import com.arcane.player.ui.PlayerNamedIconButton
import com.arcane.player.ui.YtIcons
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * YouTubePlayer — THE rebuilt player (rebuild spec: `player/YouTubePlayer.kt`).
 * One composable renders the entire YouTube-identical chrome over the native
 * engine surface (Media3/ExoPlayer on Android, AVPlayer on iOS — no WebView):
 *
 *  · Portrait: top bar (chevron · autoplay · cast · CC · gear) · center
 *    prev/play/next triple (68dp circle) · time + chapter pills · fullscreen
 *    bottom-right · seekbar (3dp→5dp) pinned to the bottom edge
 *  · Fullscreen: title + @handle top-left · engagement rail pill
 *    (like/dislike/comment/save/share/more) bottom-left · raised seekbar ·
 *    More-videos tray · slide-down exits (YouTube parity)
 *  · Bright-background contrast: ALWAYS-on top/bottom scrims (the official
 *    gradient transparent→rgba(0,0,0,0.7)) so every control stays visible on
 *    bright anime frames
 *  · Gestures: tap toggle · double-tap ±10s · hold 2x/seek/pause · horizontal
 *    scrub · vertical brightness/volume · pinch zoom · swipe up→fullscreen ·
 *    swipe down→exit · two-finger tap pause
 *  · Settings sheet: exact official pages (no "Premium" text anywhere)
 *  · Auto-hide 3000ms / fade 300ms · captions · lock screen · up-next ·
 *    on-the-go · SponsorBlock · sleep timer · PiP
 */

/* ------------------------- timing constants ------------------------- */
private const val HOLD_MS = 500L
private const val DBL_TAP_MS = 300L
private const val VERT_RANGE = 0.7f
private const val ZOOM_DRAG_GAIN = 0.5f
private val PILL_BG = YouTubePillBg
private val TOAST_BG = YouTubeSheetBg
private val SHEET_BG = YouTubeSheetBg
private val CENTER_BG = YouTubeCenterBg

/**
 * What the player needs from its page — the watch page and the offline
 * player both implement it. (App glue contract, unchanged API.)
 */
interface PlayerHost {
    fun onBack()
    fun onNextEpisode()
    fun onPrevEpisode()
    fun hasNext(): Boolean
    fun hasPrev(): Boolean
    fun introWindow(): Pair<Long, Long>?   // seconds
    fun outroWindow(): Pair<Long, Long>    // seconds, (0, 0) = none
    fun onProgressSave(positionMs: Long, durationMs: Long)
    fun onEpisodeEnded()
    fun serverLabel(): String
    fun onServersClicked()
    fun episodeLabel(): String
    fun title(): String
    fun onQualityPicked(q: String)
    fun onPipEntered()

    /** Fullscreen toggle notify — the page must reflow the player to fill the
     *  whole screen (YouTube: fullscreen video covers everything). */
    fun onFullscreenChanged(fs: Boolean) {}

    fun onMinimize() {}

    /** The floating window's X / the PiP close mark closes the playing tab
     *  completely (never expands back to fullscreen) — YouTube parity. */
    fun onCloseTab() {}
    fun likedState(): String? = null
    fun onLikeToggle() {}
    fun onDislikeToggle() {}
    fun onSaveToList() {}
    fun onShareClick() {}
    fun onDownloadClick() {}
    fun onCommentsClick() {}
    fun onOpenSubtitleStyle() {}

    /** "@channel" handle under the fullscreen title (YouTube parity). */
    fun channelHandle(): String = ""

    /** Next-episode thumbnail for the fullscreen "More videos" tray. */
    fun nextEpisodeThumb(): String = ""

    /** Engagement rail available (like/dislike/comments/save/share/more). */
    fun railActions(): Boolean = true

    fun serverGroup(): String = ""
    fun servers(): List<com.arcane.data.providers.ResolvedServer> = emptyList()
    fun serverId(): String = ""
    fun onPickServer(id: String) {}
    fun serversLoading(): Boolean = false
    fun onAudioPick(lang: String) {}
    fun audioLang(): String = "sub"
    fun epNumber(): Int = 0
    fun totalEps(): Int = 0
    fun onGoEp(n: Int) {}

    // ---- feature hooks ----

    /** YouTube video key for the playing content — SponsorBlock + DeArrow. */
    fun videoId(): String = ""

    /** Caption file URL for a track label — the transcript feature. */
    fun subtitleUrlFor(label: String): String? = null

    /** The user tapped a queued item (possibly another series) in the queue sheet. */
    fun onPlayFromQueue(mediaId: Int, episode: Int) {}
}

/* ================================================================== */
/* YouTubePlayer                                                       */
/* ================================================================== */

@Composable
fun YouTubePlayer(
    engine: PlayerEngine,
    host: PlayerHost,
    modifier: Modifier = Modifier,
    startFullscreen: Boolean = false,
    fullscreenState: MutableState<Boolean>? = null,
) {
    LoadYouTubeFont()
    val state by engine.state.collectAsState()
    val activeCues by engine.activeCues.collectAsState()
    val vm = remember(engine, host) { YouTubePlayerViewModel(engine, host) }
    val scope = rememberCoroutineScope()
    val viewConfig = LocalViewConfiguration.current

    /* ---- player canvas + window sizes ---- */
    var size by remember { mutableStateOf(IntSize.Zero) }
    var windowSize by remember { mutableStateOf(IntSize.Zero) }

    /* ---- fullscreen (hoisted when the page provides fullscreenState) ---- */
    var fullscreenLocal by remember { mutableStateOf(startFullscreen) }
    val fullscreen: Boolean = fullscreenState?.value ?: fullscreenLocal
    fun setFullscreen(v: Boolean) {
        if (fullscreenState != null) fullscreenState.value = v else fullscreenLocal = v
    }
    // fullscreen on landscape media rotates the device; portrait media keeps
    // the phone upright (spec)
    val mediaPortrait = state.videoW > 0 && state.videoH > 0 && state.videoH > state.videoW
    val rotatedFullscreen = fullscreen && !mediaPortrait

    fun enterFullscreen() {
        vm.page = null
        setFullscreen(true)
        host.onFullscreenChanged(true)
        enterImmersiveFullscreen(!mediaPortrait)
    }

    fun exitFullscreen() {
        vm.page = null
        setFullscreen(false)
        exitImmersiveFullscreen()
        host.onFullscreenChanged(false)
    }

    /* ---- rotation state survives the fullscreen slot-swap: DERIVED from the
       hoisted state so a fresh instance heals itself; the native immersive
       call is re-issued too (the request can be lost mid-swap) ---- */
    LaunchedEffect(fullscreen, mediaPortrait) {
        if (SystemPip.active) return@LaunchedEffect
        if (fullscreen) enterImmersiveFullscreen(!mediaPortrait) else exitImmersiveFullscreen()
    }
    LaunchedEffect(startFullscreen) {
        if (startFullscreen) {
            host.onFullscreenChanged(true)
            setFullscreen(true)
            enterImmersiveFullscreen(!mediaPortrait)
        }
    }

    /* ---- fullscreen guarantee: when the OS refuses the rotation request the
       window stays portrait while the landscape chrome is already up — after
       a 700ms grace the whole player canvas self-rotates 90° (video + chrome
       BOTH landscape; fixes "fullscreen shows settings but content stays
       portrait") ---- */
    var fsFallback by remember { mutableStateOf(false) }
    LaunchedEffect(fullscreen, rotatedFullscreen, mediaPortrait, windowSize) {
        fsFallback = false
        if (fullscreen && rotatedFullscreen && !mediaPortrait) {
            delay(700)
            fsFallback = windowSize.height > windowSize.width
        }
    }

    // entering/leaving a stage resets the zoom matrix
    LaunchedEffect(fullscreen, rotatedFullscreen) { vm.resetZoom() }

    /* ---- VM effects + dispose ---- */
    LaunchedEffect(Unit) { vm.startEffects() }
    DisposableEffect(Unit) { onDispose { vm.dispose() } }

    // up-next card reappears per episode
    LaunchedEffect(host.epNumber(), host.videoId()) { vm.notifyEpisodeChanged() }

    /* ---- chapters ---- */
    val posSecNow = state.positionMs / 1000.0
    val playerChapters = buildPlayerChapters(host.introWindow(), host.outroWindow(), state.durationMs, host.title())
    val currentChapter = run {
        var found: PlayerChapter? = null
        for (c in playerChapters) if (c.startSec <= posSecNow) found = c
        found ?: playerChapters.firstOrNull()
    }
    val chapterName = currentChapter?.title

    /* ---- derived layout flags ---- */
    val landscape = rotatedFullscreen || (fullscreen && fsFallback)
    val selfRotated = fullscreen && rotatedFullscreen && fsFallback
    val showCountdown = vm.upNext && !Settings.current.hideUpNextPrompt
    val captionsOn = state.selectedSubtitle != "off"

    /* ---- gesture helpers on the funnel ---- */
    var pendingTapJob by remember { mutableStateOf<Job?>(null) }
    var lastTapAt by remember { mutableStateOf(0L) }
    var lastTapX by remember { mutableStateOf(0f) }
    var lastTapY by remember { mutableStateOf(0f) }

    fun onSwipeDownExit() {
        if (landscape) exitFullscreen()
    }

    Box(
        modifier
            .onSizeChanged {
                size = it
                windowSize = it
            },
    ) {
        /* ---- inner canvas — self-rotated when the OS rotation is refused ---- */
        val density = androidx.compose.ui.platform.LocalDensity.current
        Box(
            Modifier
                .align(Alignment.Center)
                .then(
                    if (selfRotated) {
                        Modifier.size(
                            with(density) { windowSize.height.toDp() },
                            with(density) { windowSize.width.toDp() },
                        )
                    } else {
                        Modifier.fillMaxSize()
                    },
                )
                .graphicsLayer { rotationZ = if (selfRotated) 90f else 0f },
        ) {
            /* ============ VIDEO SURFACE ============ */
            PlayerSurface(
                engine,
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = vm.zoomScale
                    scaleY = vm.zoomScale
                    translationX = vm.zoomPan.x
                    translationY = vm.zoomPan.y
                },
            )

            /* ============ SCRIMS (always on — bright-background contrast fix) ============ */
            if (vm.controlsVisible) {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to YouTubeScrimTop,
                            0.22f to Color.Transparent,
                            0.72f to Color.Transparent,
                            1f to YouTubeScrimBottom,
                        ),
                    ),
                )
            }

            /* ============ BUFFERING SPINNER (spec 48dp white) ============ */
            if (state.buffering && !state.ended) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(48.dp),
                    )
                }
            }

            /* ============ ERROR (spec: center icon + message + retry) ============ */
            state.error?.let { err ->
                Box(Modifier.fillMaxSize().background(Color(0xB3000000)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        YtIcon("refresh", size = 44.dp, color = Color.White.copy(alpha = 0.9f))
                        Text(
                            err,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontFamily = YouTubeRoboto,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 32.dp, vertical = 10.dp),
                        )
                        Box(
                            Modifier.clip(RoundedCornerShape(18.dp))
                                .background(Color.White)
                                .clickable {
                                    // real retry: re-prepare the same source at the same position
                                    engine.retry()
                                }
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                        ) {
                            Text(
                                "Retry",
                                color = Color(0xFF0F0F0F),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = YouTubeRoboto,
                            )
                        }
                    }
                }
            }

            /* ============ CAPTIONS OVERLAY ============ */
            if (captionsOn && activeCues.isNotEmpty()) {
                Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Column(
                        Modifier.padding(
                            bottom = if (landscape) YouTubeDims.landscapeBarRaise + 74.dp else 84.dp,
                        ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val capScale = when (Settings.current.captionSize) {
                            "small" -> 0.85f
                            "large" -> 1.25f
                            else -> 1f
                        }
                        val backdrop = (Settings.current.captionOpacity / 100f)
                        activeCues.forEach { cue ->
                            Text(
                                cue.text,
                                color = Color.White,
                                fontSize = (16 * capScale).sp,
                                fontFamily = YouTubeRoboto,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .padding(vertical = 1.dp)
                                    .background(Color(0, 0, 0, (backdrop * 255).toInt()))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }

            /* ============ THE GESTURE FUNNEL ============ */
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(fullscreen, vm.locked, landscape) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val downPos = down.position
                            var routed = "idle"          // idle|tap|horiz|vert|pinch
                            var vertKind = "brightness"  // brightness|volume|zoom
                            var x0 = 0f
                            var y0 = 0f
                            var startMs = 0.0
                            var targetMs = 0.0
                            var baseBright = 1f
                            var baseVol = 1f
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
                                if (holdFired) {
                                    vm.endHold()
                                    holdFired = false
                                }
                            }
                            if (vm.locked || vm.page != null) {
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    if (ev.changes.all { !it.pressed }) break
                                    ev.changes.forEach { it.consume() }
                                }
                                return@awaitEachGesture
                            }
                            // YouTube parity: hidden at down → tap SHOWS; visible at
                            // down → tap HIDES. Down only refreshes the timer.
                            val controlsAtDown = vm.controlsVisible
                            if (vm.controlsVisible) vm.activityTick = nowMs()
                            x0 = downPos.x
                            y0 = downPos.y
                            routed = "tap"
                            holdJob = scope.launch {
                                delay(HOLD_MS)
                                if (routed == "tap") {
                                    holdFired = true
                                    vm.beginHold(x0, size.width.toFloat())
                                }
                            }
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (event.changes.all { !it.pressed }) {
                                    cancelHold()
                                    val stolen = event.changes.any { it.isConsumed }
                                    val upMs = nowMs()
                                    if (!stolen && !holdFired) {
                                        when (routed) {
                                            "horiz" -> vm.scrubCommit(targetMs)
                                            "vert" -> vm.flashChip(null)
                                            "pinch" -> vm.flashChip(null)
                                        }
                                        if (routed == "tap") {
                                            // EVERY clean release is a tap (YouTube parity —
                                            // slower deliberate presses toggle the controls too)
                                            val isDouble = upMs - lastTapAt < DBL_TAP_MS &&
                                                abs(x0 - lastTapX) < with(this@pointerInput) { 70.dp.toPx() } &&
                                                abs(y0 - lastTapY) < with(this@pointerInput) { 70.dp.toPx() }
                                            if (isDouble) {
                                                pendingTapJob?.cancel()
                                                pendingTapJob = null
                                                lastTapAt = 0
                                                vm.doDoubleTap(x0 > size.width / 2f)
                                            } else {
                                                lastTapAt = upMs
                                                lastTapX = x0
                                                lastTapY = y0
                                                pendingTapJob?.cancel()
                                                pendingTapJob = scope.launch {
                                                    delay(DBL_TAP_MS)
                                                    if (controlsAtDown) {
                                                        vm.controlsVisible = false
                                                    } else {
                                                        vm.showControls()
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        if (routed == "horiz") vm.scrubCancel()
                                    }
                                    // two-finger tap → play/pause (ytkace)
                                    if (routed == "pinch" && !pinchMoved &&
                                        pinchBaseScale <= 1.01f && upMs - pinchStartMs < 320L &&
                                        Settings.current.twoFingerTap
                                    ) vm.togglePlayPause()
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
                                        vm.scrubCancel()
                                        vm.osd = null
                                        val a = pressed[0].position
                                        val b = pressed[1].position
                                        pinchDist = kotlin.math.hypot(
                                            (a.x - b.x).toDouble(),
                                            (a.y - b.y).toDouble(),
                                        ).toFloat().coerceAtLeast(1f)
                                        pinchBaseScale = vm.zoomScale
                                        basePan = vm.zoomPan
                                        prevCentroid = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
                                        pinchStartMs = nowMs()
                                        pinchMoved = false
                                    }
                                    val a = pressed[0].position
                                    val b = pressed[1].position
                                    val d = kotlin.math.hypot(
                                        (a.x - b.x).toDouble(),
                                        (a.y - b.y).toDouble(),
                                    ).toFloat()
                                    val ratio = (d / pinchDist).coerceIn(0.5f, 2.5f)
                                    val centroid = Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
                                    if (kotlin.math.hypot(
                                            (centroid.x - prevCentroid.x).toDouble(),
                                            (centroid.y - prevCentroid.y).toDouble(),
                                        ) > viewConfig.touchSlop * 2
                                    ) pinchMoved = true
                                    val free = vm.pinchZoom(pinchBaseScale, ratio, centroid - prevCentroid, size)
                                    prevCentroid = centroid
                                    vm.flashChip("${(free * 10).roundToInt() / 10.0}x", 9999L)
                                    continue
                                }
                                if (pressed.size == 1) {
                                    val pos = pressed[0].position
                                    val dx = pos.x - downPos.x
                                    val dy = pos.y - downPos.y
                                    if (routed == "pinch") {
                                        routed = "idle"
                                        vm.resetZoom()
                                        vm.flashChip(null)
                                        continue
                                    }
                                    if (routed == "tap") {
                                        if (vm.holding2x) cancelHold()
                                        if (abs(dx) > viewConfig.touchSlop * 2 || abs(dy) > viewConfig.touchSlop * 2) {
                                            holdJob?.cancel()
                                            val vertical = abs(dy) > abs(dx) * 1.5f
                                            val strip = size.width * (Settings.current.edgeZone / 100f).coerceIn(0.3f, 0.5f)
                                            routed = when {
                                                vertical && Settings.current.volBrightGestures && pos.x < strip -> "vert"
                                                vertical && Settings.current.volBrightGestures && pos.x > size.width - strip -> "vert"
                                                vertical -> "vert"
                                                !vertical && Settings.current.swipeSeek -> "horiz"
                                                else -> "idle"
                                            }
                                            if (routed == "vert") {
                                                // spec: volume on the LEFT edge (Android) / RIGHT
                                                // edge (iOS); brightness on the other edge; middle
                                                // vertical drag = one-finger zoom
                                                val onLeft = pos.x < size.width * 0.5f
                                                val volumeSide = if (volumeEdgeIsLeft) onLeft else !onLeft
                                                if (Settings.current.volBrightGestures && volumeSide) {
                                                    vertKind = "volume"
                                                    baseVol = runCatching { getMediaVolume() }.getOrDefault(1f)
                                                    vm.osd = Triple(OsdKind.VOLUME, baseVol, if (volumeEdgeIsLeft) 0 else 1)
                                                } else if (Settings.current.volBrightGestures) {
                                                    vertKind = "brightness"
                                                    baseBright = runCatching { getSystemBrightness() }.getOrDefault(1f)
                                                    vm.brightnessPct = baseBright
                                                    vm.osd = Triple(OsdKind.BRIGHTNESS, baseBright, if (volumeEdgeIsLeft) 1 else 0)
                                                } else {
                                                    vertKind = "zoom"
                                                    baseZoom = vm.zoomScale
                                                    vm.flashChip("${(vm.zoomScale * 10).roundToInt() / 10.0}x", 900L)
                                                }
                                            } else if (routed == "horiz") {
                                                startMs = state.positionMs / 1000.0
                                                targetMs = startMs
                                                vm.scrubPreview(0.0, startMs)
                                            }
                                        }
                                    }
                                    when (routed) {
                                        "horiz" -> {
                                            val durSec = if (state.durationMs > 0) state.durationMs / 1000.0 else 0.0
                                            targetMs = (startMs + (dx / size.width) * durSec)
                                                .coerceIn(0.0, if (durSec > 0) durSec else 36000.0)
                                            vm.scrubPreview(targetMs - startMs, targetMs)
                                        }
                                        "vert" -> {
                                            val dv = ((y0 - pos.y) / (size.height * VERT_RANGE)).coerceIn(-1f, 1f)
                                            when (vertKind) {
                                                "brightness" -> {
                                                    val b = (baseBright + dv).coerceIn(0.01f, 1f)
                                                    vm.brightnessPct = b
                                                    setSystemBrightness(b)
                                                    vm.flashOsd(OsdKind.BRIGHTNESS, b, left = !volumeEdgeIsLeft)
                                                }
                                                "volume" -> {
                                                    val v = (baseVol + dv).coerceIn(0f, 1f)
                                                    setMediaVolume(v)
                                                    vm.flashOsd(OsdKind.VOLUME, v, left = volumeEdgeIsLeft)
                                                }
                                                else -> {
                                                    val z = (baseZoom + dv * ZOOM_DRAG_GAIN).coerceIn(
                                                        YouTubePlayerViewModel.ZOOM_MIN,
                                                        YouTubePlayerViewModel.ZOOM_MAX,
                                                    )
                                                    vm.zoomScale = z
                                                    if (z <= 1.01f) vm.zoomPan = Offset.Zero
                                                    vm.flashChip("${(z * 10).roundToInt() / 10.0}x", 900L)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
            )

            /* ============ CONTROLS (fade 300ms; removed from composition when hidden) ============ */
            val chromeAlpha by animateFloatAsState(
                targetValue = if (vm.controlsVisible) 1f else 0f,
                animationSpec = tween(YouTubeDims.fadeMs),
                label = "chromeAlpha",
            )
            var chromeAlive by remember { mutableStateOf(true) }
            LaunchedEffect(vm.controlsVisible) {
                if (vm.controlsVisible) {
                    chromeAlive = true
                } else {
                    delay(YouTubeDims.fadeMs + 40L)
                    chromeAlive = false
                }
            }
            if (chromeAlive) {
                Box(Modifier.fillMaxSize().alpha(chromeAlpha)) {
                    if (!landscape) {
                        PortraitOverlay(
                            host = host,
                            state = state,
                            vm = vm,
                            captionsOn = captionsOn,
                            fullscreen = fullscreen,
                            chapterName = chapterName,
                            onChevron = { if (fullscreen) exitFullscreen() else vm.minimizeToMiniplayer() },
                            onEnterFullscreen = { enterFullscreen() },
                            onExitFullscreen = { exitFullscreen() },
                            onChapterLeft = { vm.stepChapter(playerChapters, -1) },
                            onChapterRight = { vm.stepChapter(playerChapters, 1) },
                        )
                    } else {
                        LandscapeOverlay(
                            host = host,
                            state = state,
                            vm = vm,
                            chapterName = chapterName,
                            chapters = playerChapters,
                            captionsOn = captionsOn,
                            onExit = { exitFullscreen() },
                            onNextEpisode = { host.onNextEpisode() },
                        )
                    }
                }
            }

            /* ============ SEEK BUBBLE (scrub preview) ============ */
            vm.seekBubble?.let { (deltaSec, targetSec) ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(TOAST_BG)
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            formatTime((targetSec * 1000).toLong()),
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = YouTubeRoboto,
                        )
                        Text(
                            (if (deltaSec >= 0) "+" else "") + "${(deltaSec * 10).roundToInt() / 10.0}s",
                            color = YouTubeText2,
                            fontSize = 12.sp,
                            fontFamily = YouTubeRoboto,
                        )
                    }
                }
            }

            /* ============ OSD (volume/brightness) + RIPPLES + CHIPS ============ */
            vm.osd?.let { (kind, value, side) ->
                GestureOsd(
                    kind,
                    value,
                    onLeftEdge = side == 0,
                    modifier = Modifier.align(
                        if (side == 0) Alignment.CenterStart else Alignment.CenterEnd,
                    ).padding(horizontal = 12.dp),
                )
            }
            vm.ripples.forEach { ripple ->
                val age = nowMs() - ripple.at
                if (age < 700) {
                    DtapRippleView(
                        ripple.forward,
                        ripple.sec,
                        alpha = 1f - age / 700f,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            vm.centerChip?.let { chip ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        chip,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = YouTubeRoboto,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(TOAST_BG)
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                    )
                }
            }

            /* ============ LOCK OVERLAY ============ */
            if (vm.locked) {
                LockOverlay(onUnlock = { vm.unlock() })
            }

            /* ============ UP-NEXT CARD ============ */
            if (showCountdown && vm.controlsVisible) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CountdownCard(
                        nextLabel = host.episodeLabel(),
                        seconds = vm.countdownSec,
                        onCancel = { vm.dismissUpNext() },
                        onPlayNow = {
                            vm.upNext = false
                            host.onNextEpisode()
                        },
                    )
                }
            }

            /* ============ ON-THE-GO DIALOG ============ */
            if (vm.otgActive) {
                OnTheGoDialog(
                    title = host.title(),
                    epLabel = host.episodeLabel(),
                    playing = state.playing,
                    buffering = state.buffering,
                    posMs = state.positionMs,
                    durMs = state.durationMs,
                    chapters = playerChapters,
                    speed = state.speed,
                    onTogglePlay = { vm.togglePlayPause() },
                    onSeekBy = { vm.seekBy(it) },
                    onSeek = { vm.seekTo(it) },
                    onChapter = { vm.stepChapter(playerChapters, it) },
                    onSpeed = {
                        vm.setSpeed(it)
                        vm.otgActive = false
                    },
                    onExit = { vm.otgActive = false },
                )
            }

            /* ============ TOAST ============ */
            vm.toast?.let { t ->
                Text(
                    t,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontFamily = YouTubeRoboto,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = if (landscape) 76.dp else 12.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(TOAST_BG)
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                )
            }

            /* ============ SETTINGS — landscape dropdown / portrait sheet ============ */
            // captured local BEFORE the guard (the dialog subcomposition must not
            // re-read the mutable state — the v3.48 NPE class)
            val landscapePanelPage = vm.page
            if (landscape && landscapePanelPage != null) {
                Box(
                    Modifier.fillMaxSize()
                        .detectTapGesturesCompat { vm.page = null },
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
                        onBack = { vm.openSettings(PlayerSettingsPage.MAIN) },
                        onClose = { vm.page = null },
                        onPage = { vm.openSettings(it) },
                        onAction = { vm.onSettingsAction(it) },
                        onToast = { vm.showToast(it) },
                        sleepRemainingSec = com.arcane.features.SleepTimer.remainingSec.longValue,
                    )
                }
            }
            val sheetPage = vm.page
            if (!landscape && sheetPage != null) {
                Dialog(
                    onDismissRequest = { vm.page = null },
                    properties = DialogProperties(dismissOnClickOutside = true, usePlatformDefaultWidth = false),
                ) {
                    androidx.compose.foundation.layout.BoxWithConstraints(
                        Modifier.fillMaxSize().background(Color(0x52000000))
                            .detectTapGesturesCompat { vm.page = null },
                    ) {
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
                                onBack = { vm.openSettings(PlayerSettingsPage.MAIN) },
                                onClose = { vm.page = null },
                                onPage = { vm.openSettings(it) },
                                onAction = { vm.onSettingsAction(it) },
                                onToast = { vm.showToast(it) },
                                sleepRemainingSec = com.arcane.features.SleepTimer.remainingSec.longValue,
                            )
                        }
                    }
                }
            }

            /* ============ CAST PANEL ============ */
            if (vm.castOpen) {
                CastPanel(
                    centered = fullscreen,
                    onToast = { vm.showToast(it) },
                    onClose = { vm.castOpen = false },
                )
            }

            /* ============ ABOUT DIALOG ============ */
            if (vm.showAbout) {
                Dialog(onDismissRequest = { vm.showAbout = false }) {
                    Column(
                        Modifier.clip(RoundedCornerShape(16.dp)).background(SHEET_BG).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "ARCANE Player",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = YouTubeRoboto,
                        )
                        Text(
                            "A fully native YouTube-identical player — Media3/ExoPlayer on Android, AVPlayer on iOS. No WebView anywhere.",
                            color = YouTubeText2,
                            fontSize = 12.sp,
                            fontFamily = YouTubeRoboto,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }

            /* ============ SEEKBAR — ONE bar pinned to the bottom edge ============ */
            val seekbarShown = (vm.controlsVisible && !vm.locked && vm.page == null) || vm.seekBubble != null
            val barBottomInset by animateDpAsState(
                targetValue = if (landscape && seekbarShown) YouTubeDims.landscapeBarRaise else 0.dp,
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
                enabled = !vm.locked && vm.page == null,
                onSeek = { frac ->
                    if (state.durationMs > 0) engine.seekTo((frac * state.durationMs).toLong())
                    vm.showControls()
                },
                compact = (!vm.controlsVisible || landscape),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .alpha(if (seekbarShown) 1f else 0.9f)
                    .offset(y = -barBottomInset),
            )
        }
    }
}

/* ================================================================== */
/* Portrait overlay                                                    */
/* ================================================================== */

@Composable
private fun BoxScope.PortraitOverlay(
    host: PlayerHost,
    state: PlayerState,
    vm: YouTubePlayerViewModel,
    captionsOn: Boolean,
    fullscreen: Boolean,
    chapterName: String?,
    onChevron: () -> Unit,
    onEnterFullscreen: () -> Unit,
    onExitFullscreen: () -> Unit,
    onChapterLeft: () -> Unit,
    onChapterRight: () -> Unit,
) {
    /* top row — official YouTube portrait: ⌄ ··· [autoplay pill] [cast] [CC] [⚙] */
    Row(
        Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(start = 4.dp, top = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerNamedIconButton("chevron-down", if (fullscreen) "Exit fullscreen" else "Collapse to mini player") { onChevron() }
        Spacer(Modifier.weight(1f))
        PlayerNamedIconButton("autoplay-pill", "Autoplay", on = Settings.current.autoplayNext) { vm.toggleAutoplay() }
        PlayerNamedIconButton("cast", "Cast") { vm.castOpen = true }
        PlayerNamedIconButton("cc", "Captions", on = captionsOn) { vm.toggleCaptions() }
        PlayerNamedIconButton("settings", "Settings") { vm.openSettings(PlayerSettingsPage.MAIN) }
    }
    /* center transport — official YouTube: prev · play/pause · next */
    CenterTriple(
        state = state,
        countdownUp = vm.upNext,
        buffering = state.buffering,
        onPrev = onChapterLeft,
        onNext = onChapterRight,
        onPlayPause = { vm.togglePlayPause() },
        onReplay = { vm.seekTo(0) },
    )
    /* bottom row — chapter pill ··· fullscreen expand, ABOVE the seekbar
       (the two-tone 0:00 / total labels live in the seekbar itself, spec) */
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 52.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!chapterName.isNullOrBlank()) {
                Row(
                    Modifier.clip(RoundedCornerShape(100.dp)).background(PILL_BG)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    YtIcon("double-chevron-right", size = 12.dp, color = Color.White)
                    Text(
                        chapterName,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontFamily = YouTubeRoboto,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            PlayerNamedIconButton(
                if (fullscreen) "full-screen-exit" else "full-screen",
                if (fullscreen) "Exit fullscreen" else "Enter fullscreen",
            ) { if (fullscreen) onExitFullscreen() else onEnterFullscreen() }
        }
    }
}


/* ================================================================== */
/* Landscape overlay — official fullscreen                             */
/* ================================================================== */

@Composable
private fun BoxScope.LandscapeOverlay(
    host: PlayerHost,
    state: PlayerState,
    vm: YouTubePlayerViewModel,
    chapterName: String?,
    chapters: List<PlayerChapter>,
    captionsOn: Boolean,
    onExit: () -> Unit,
    onNextEpisode: () -> Unit,
) {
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
                fontFamily = YouTubeRoboto,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (host.channelHandle().isNotBlank()) {
                Text(
                    host.channelHandle(),
                    color = YouTubeText2,
                    fontSize = 12.sp,
                    fontFamily = YouTubeRoboto,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        PlayerNamedIconButton("autoplay-pill", "Autoplay", on = Settings.current.autoplayNext) { vm.toggleAutoplay() }
        PlayerNamedIconButton("cast", "Cast") { vm.castOpen = true }
        PlayerNamedIconButton("cc", "Captions", on = captionsOn) { vm.toggleCaptions() }
        PlayerNamedIconButton("settings", "Settings") { vm.openSettings(PlayerSettingsPage.MAIN) }
    }
    /* center transport — pause with the dark scrim circle, official YouTube */
    CenterTriple(
        state = state,
        countdownUp = vm.upNext,
        buffering = state.buffering,
        onPrev = { vm.stepChapter(chapters, -1) },
        onNext = { vm.stepChapter(chapters, 1) },
        onPlayPause = { vm.togglePlayPause() },
        onReplay = { vm.seekTo(0) },
    )
    /* engagement rail pill — bottom-left above the raised bar (spec:
       [like][dislike][comments][save][share][more] in one dark pill) */
    if (host.railActions()) {
        Row(
            Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = YouTubeDims.landscapeBarRaise + 8.dp)
                .clip(RoundedCornerShape(100.dp)).background(PILL_BG).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            RailBtn(YtIcons.thumbUp, "Like") { host.onLikeToggle() }
            RailBtn(YtIcons.thumbDown, "Dislike") { host.onDislikeToggle() }
            RailBtn(YtIcons.comment, "Comments") { host.onCommentsClick() }
            RailBtn(YtIcons.save, "Save") { host.onSaveToList() }
            RailBtn(YtIcons.share, "Share") { host.onShareClick() }
            RailBtn(YtIcons.moreVert, "More") { vm.openSettings(PlayerSettingsPage.MORE) }
        }
    }
    /* time + chapter + fullscreen-exit row above the raised bar */
    Row(
        Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = YouTubeDims.landscapeBarRaise + 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            formatTime(state.positionMs),
            color = Color.White,
            fontSize = 12.sp,
            fontFamily = YouTubeRoboto,
        )
        if (state.durationMs > 0) {
            Text(
                " / ${formatTime(state.durationMs)}",
                color = YouTubeText2,
                fontSize = 12.sp,
                fontFamily = YouTubeRoboto,
            )
        }
        if (!chapterName.isNullOrBlank()) {
            Row(
                Modifier.clip(RoundedCornerShape(100.dp)).background(PILL_BG)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                YtIcon("double-chevron-right", size = 12.dp, color = Color.White)
                Text(
                    chapterName,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontFamily = YouTubeRoboto,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        PlayerNamedIconButton("full-screen-exit", "Exit fullscreen") { onExit() }
    }
    /* More-videos tray — bottom-right (YouTube fullscreen parity) */
    if (host.hasNext()) {
        Row(
            Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (host.nextEpisodeThumb().isNotEmpty()) {
                AsyncImage(
                    host.nextEpisodeThumb(),
                    contentDescription = "Next video",
                    modifier = Modifier
                        .width(96.dp)
                        .height(54.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x33000000))
                        .clickable { onNextEpisode() },
                )
            }
            Column(Modifier.clickable { onNextEpisode() }) {
                Text(
                    "More videos",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = YouTubeRoboto,
                )
                Text(
                    host.episodeLabel(),
                    color = YouTubeText2,
                    fontSize = 11.sp,
                    fontFamily = YouTubeRoboto,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    /* swipe DOWN exits fullscreen — the YouTube slide-down exit (spec).
       Fires only on a FAST downward flick (>120px within 400ms) so the slow
       brightness/volume edge drags never trigger an exit. */
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val t0 = nowMs()
                var totalDy = 0f
                var lastY = down.position.y
                while (true) {
                    val ev = awaitPointerEvent()
                    val pressed = ev.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    val ch = pressed.first()
                    totalDy += ch.position.y - lastY
                    lastY = ch.position.y
                }
                if (totalDy > 120f && nowMs() - t0 < 400L) onExit()
            }
        },
    )
}

@Composable
private fun RailBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Icon(icon, contentDescription = desc, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

/* ================================================================== */
/* Shared transport + cards                                            */
/* ================================================================== */

@Composable
private fun BoxScope.CenterTriple(
    state: PlayerState,
    countdownUp: Boolean,
    buffering: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onPlayPause: () -> Unit,
    onReplay: () -> Unit,
) {
    when {
        state.ended && !countdownUp -> {
            Box(Modifier.align(Alignment.Center)) {
                CenterBtn(onClick = onReplay) {
                    YtIcon("refresh", size = 28.dp, color = Color.White)
                }
            }
        }
        !state.ended && !countdownUp -> {
            Row(
                Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                CenterBtn(onClick = onPrev) {
                    YtIcon("previous", size = 26.dp, color = Color.White)
                }
                CenterBtn(onClick = onPlayPause) {
                    when {
                        buffering && state.playing -> Box(
                            Modifier.size(YouTubeDims.centerPlay).clip(CircleShape).background(CENTER_BG),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                        else -> Box(
                            // spec: the 68dp center circle — semi-transparent bg,
                            // play/pause glyph 40dp
                            Modifier.size(YouTubeDims.centerPlay).clip(CircleShape).background(CENTER_BG),
                            contentAlignment = Alignment.Center,
                        ) {
                            YtIcon(
                                if (state.playing) "pause" else "play",
                                size = YouTubeDims.centerGlyph,
                                color = Color.White,
                            )
                        }
                    }
                }
                CenterBtn(onClick = onNext) {
                    YtIcon("next", size = 26.dp, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun CenterBtn(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(64.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** Lock overlay — consumes everything; unlock button bottom-center. */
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
        YtIcon("lock", size = 44.dp, color = Color.White.copy(alpha = 0.85f))
        Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)
                .size(56.dp).clip(CircleShape).background(Color(0x38FFFFFF))
                .clickable(onClick = onUnlock),
            contentAlignment = Alignment.Center,
        ) {
            YtIcon("lock-open", size = 24.dp, color = Color.White)
        }
    }
}

/** Autoplay countdown card. */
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
                    .background(Brush.linearGradient(listOf(Color(0xFF3A2F28), Color(0xFF181818)))),
            )
            Column {
                Text(
                    nextLabel,
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = YouTubeRoboto,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "Playing next in ${seconds}s",
                    color = YouTubeRed,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = YouTubeRoboto,
                    modifier = Modifier.padding(top = 3.dp),
                )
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
            ) {
                Text("Cancel", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, fontFamily = YouTubeRoboto)
            }
            Box(
                Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(16.dp))
                    .background(Color.White).clickable(onClick = onPlayNow),
                contentAlignment = Alignment.Center,
            ) {
                Text("Play now", color = Color(0xFF0F0F0F), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, fontFamily = YouTubeRoboto)
            }
        }
    }
}

/** Scrim tap helper (tap outside panels closes them). */
private fun Modifier.detectTapGesturesCompat(onTap: () -> Unit): Modifier =
    this.pointerInput(onTap) {
        detectTapGestures(
            onTap = { onTap() },
        )
    }
