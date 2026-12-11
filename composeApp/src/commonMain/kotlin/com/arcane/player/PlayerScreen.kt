package com.arcane.player

<<<<<<< HEAD
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
=======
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
>>>>>>> main
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
<<<<<<< HEAD
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
=======
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
>>>>>>> main
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
<<<<<<< HEAD
import androidx.compose.ui.draw.drawBehind
=======
>>>>>>> main
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
<<<<<<< HEAD
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
=======
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
>>>>>>> main
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.core.store.Settings
<<<<<<< HEAD
import com.arcane.core.store.nowMs
import com.arcane.core.theme.Glass
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.data.providers.ResolvedServer
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.WebIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The ARCANE player — web parity port of components/player/Player.tsx:
 * top gradient "EP n/total • title" + server glass chip, YouTube bottom bar
 * (3dp seek bar with buffered/played/thumb, play, next, mute+volume, time,
 * CC, PiP, settings popup, fullscreen), double-tap seek ripples (+n s / −n s),
 * hold-2x (fast_forward | pause | seek), swipe-to-seek HUD, edge volume /
 * brightness lens, two-finger tap play/pause, 3s auto-hide, skip Intro/Outro
 * pills, up-next 5s countdown overlay and the full settings menu
 * (Servers / Audio track / Subtitles / Speed / Quality / Queue / Loop).
 */

fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0).toInt()
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) "$h:${twoPad(m)}:${twoPad(sec)}" else "$m:${twoPad(sec)}"
=======
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.data.providers.ResolvedServer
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
>>>>>>> main
}

private fun twoPad(n: Int): String = if (n < 10) "0$n" else "$n"

<<<<<<< HEAD
private fun speedLabel(s: Float): String =
    if (s == 1f) "Normal" else "${if (s % 1f == 0f) s.toInt() else s}x"

/** Host surface the watch screen provides to the player. */
=======
fun speedLabel(s: Float): String =
    if (abs(s - 1f) < 0.01f) "Normal"
    else if (abs(s - s.roundToInt()) < 0.01f) "${s.roundToInt()}x"
    else "${(s * 100).roundToInt() / 100.0}x"

/** What the player needs from its page — the watch page and the offline player both implement it. */
>>>>>>> main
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

<<<<<<< HEAD
    /* web-parity extras — default bodies keep OfflinePlayerScreen untouched */
=======
    // YouTube-parity page actions (optional — default no-ops keep the offline player compiling)
    fun onMinimize() {}
    fun likedState(): String? = null
    fun onLikeToggle() {}
    fun onDislikeToggle() {}
    fun onSaveToList() {}
    fun onShareClick() {}
    fun onDownloadClick() {}
    fun onCommentsClick() {}
    fun onOpenSubtitleStyle() {}

>>>>>>> main
    fun serverGroup(): String = ""
    fun servers(): List<ResolvedServer> = emptyList()
    fun serverId(): String = ""
    fun onPickServer(id: String) {}
    fun serversLoading(): Boolean = false
    fun onAudioPick(lang: String) {}
    fun audioLang(): String = "sub"
    fun epNumber(): Int = 0
    fun totalEps(): Int = 0
    fun onGoEp(n: Int) {}
}

<<<<<<< HEAD
private data class DtapRipple(val forward: Boolean, val at: Long, val sec: Int)
private data class SwipeHud(val deltaSec: Double, val targetSec: Double)
=======
/* ------------------------------------------------------------------ */
/* ArcanePlayer — meTube (YouTube) player chrome, 1:1                    */
/*                                                                        */
/* Reference: meetube mobile/src/stmobile/res/layout/                     */
/*   activity_mobile_playback.xml + PlayerContainerLayout.java +          */
/*   MobilePlaybackActivity gesture dispatch + sheet_mobile_*.xml.        */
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

private const val AUTO_HIDE_MS = 3_500L          // meetube MobilePlaybackActivity.AUTO_HIDE_MS
private const val HOLD_SPEED_DEFAULT = 2f        // meetube beginHoldSpeed HOLD_SPEED
private const val PINCH_TRIGGER_RATIO = 1.15f    // meetube PinchZoomLayout.PINCH_TRIGGER_RATIO
private const val MAX_ZOOM = 8f                  // meetube PinchZoomLayout.MAX_ZOOM
private const val LEVEL_ZONE = 3f / 8f           // meetube LEVEL_ZONE (outer 3/8 each side)
>>>>>>> main

@Composable
fun ArcanePlayer(
    engine: PlayerEngine,
    host: PlayerHost,
    modifier: Modifier = Modifier,
    startFullscreen: Boolean = false,
) {
    val state by engine.state.collectAsState()
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    val arcane = LocalArcaneColors.current

    var controlsVisible by remember { mutableStateOf(true) }
<<<<<<< HEAD
    var menu by remember { mutableStateOf<String?>(null) }   // null | root | servers | audio | subs | speed | quality | queue
=======
    var menu by remember { mutableStateOf<String?>(null) }   // null closed | root | quality | speed | captions | audio | servers | queue
>>>>>>> main
    var scrubbing by remember { mutableStateOf(false) }
    var scrubFrac by remember { mutableStateOf(0f) }
    var ripples by remember { mutableStateOf(listOf<DtapRipple>()) }
    var holding2x by remember { mutableStateOf(false) }
<<<<<<< HEAD
    var holdSeekSide by remember { mutableStateOf<String?>(null) }
    var swipeHud by remember { mutableStateOf<SwipeHud?>(null) }
    var brightLens by remember { mutableStateOf<Int?>(null) }
    var upNext by remember { mutableStateOf(false) }
    var countdownSec by remember { mutableIntStateOf(5) }
    var fullscreen by remember { mutableStateOf(startFullscreen) }
    var suppressTap by remember { mutableStateOf(false) }
=======
    var holdSpeed by remember { mutableFloatStateOf(HOLD_SPEED_DEFAULT) }
    var levelHud by remember { mutableStateOf<Pair<Int, Int>?>(null) }   // (kind, percent) kind 2=brightness 3=volume
    var seekHud by remember { mutableStateOf<Pair<Double, Double>?>(null) } // (deltaSec, targetSec)
    var upNext by remember { mutableStateOf(false) }
    var countdownSec by remember { mutableIntStateOf(5) }
    var fullscreen by remember { mutableStateOf(startFullscreen) }
    var locked by remember { mutableStateOf(false) }
>>>>>>> main
    var endedHandled by remember { mutableStateOf(false) }
    var showSkipIntro by remember { mutableStateOf(false) }
    var showSkipOutro by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
<<<<<<< HEAD
    // drag session
    var dragMode by remember { mutableIntStateOf(0) }        // 0 none | 1 seek | 2 brightness | 3 volume
    var dragStart by remember { mutableStateOf(Offset.Zero) }
    var dragT0 by remember { mutableStateOf(0.0) }
    var dragVol0 by remember { mutableStateOf(0f) }
    var dragBright0 by remember { mutableStateOf(0.5f) }

    LaunchedEffect(startFullscreen) { if (startFullscreen) enterImmersiveFullscreen() }

    // auto-hide controls — 3s while playing (web Player.tsx AUTOHIDE)
    LaunchedEffect(controlsVisible, state.playing, menu, holding2x, upNext, scrubbing) {
=======
    // pinch zoom — PinchZoomLayout parity: snap fill/fit + free zoom with pan
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var zoomPan by remember { mutableStateOf(Offset.Zero) }
    var zoomHintShown by remember { mutableStateOf(false) }
    // drag session
    var lastTapAt by remember { mutableLongStateOf(0L) }
    var lastTapX by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(startFullscreen) { if (startFullscreen) enterImmersiveFullscreen() }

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
    val chapterName = when {
        introWin != null && introWin.second > introWin.first && posSecNow >= introWin.first && posSecNow < introWin.second -> "Intro"
        outroWin.second > outroWin.first && posSecNow >= outroWin.first && posSecNow < outroWin.second -> "Outro"
        else -> null
    }
    val chapterStartSec = when (chapterName) {
        "Intro" -> introWin?.first
        "Outro" -> if (outroWin.second > outroWin.first) outroWin.first else null
        else -> null
    }

    // auto-hide controls — 3.5s while playing (meTube AUTO_HIDE_MS)
    LaunchedEffect(controlsVisible, state.playing, menu, holding2x, upNext, scrubbing, locked) {
        if (locked) return@LaunchedEffect
>>>>>>> main
        if (!state.playing) {
            controlsVisible = true
            return@LaunchedEffect
        }
        if (!controlsVisible || menu != null || holding2x || upNext || scrubbing) return@LaunchedEffect
<<<<<<< HEAD
        delay(3000)
=======
        delay(AUTO_HIDE_MS)
>>>>>>> main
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
            if (Settings.current.autoplayNext && host.hasNext()) upNext = true
        }
        if (!state.ended && state.positionMs < 2000) endedHandled = false
    }

<<<<<<< HEAD
    // progress save — every 5s while playing + on pause (unmount handled below)
=======
    // progress save — every 5s while playing + on pause
>>>>>>> main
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

    DisposableEffect(Unit) {
        onDispose {
            runCatching { exitImmersiveFullscreen() }
            val s = engine.state.value
            if (s.durationMs > 0 && s.positionMs > 3000) host.onProgressSave(s.positionMs, s.durationMs)
        }
    }

<<<<<<< HEAD
    Box(modifier.background(Color.Black).onSizeChanged { size = it }) {
        PlayerSurface(engine, Modifier.fillMaxSize())

        // ---------- gesture layer (double-tap / hold / swipe / edge zones) ----------
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(menu) {
                    detectTapGestures(
                        onTap = {
                            if (menu != null) {
                                menu = null
                                return@detectTapGestures
                            }
                            if (!suppressTap) controlsVisible = !controlsVisible
                        },
                        onDoubleTap = { off ->
                            if (menu != null) {
                                menu = null
                                return@detectTapGestures
                            }
                            val s = Settings.current
                            val w = size.width.coerceAtLeast(1).toFloat()
                            val stepSec = s.doubleTapSeconds.coerceIn(5, 60)
                            val forward = off.x > w * 0.65f
                            val back = off.x < w * 0.35f
                            if (s.doubleTapSeek && state.durationMs > 0 && (forward || back)) {
                                engine.seekBy(((if (forward) stepSec else -stepSec) * 1000).toLong())
                                playerHaptic()
                                ripples = ripples + DtapRipple(forward, nowMs(), stepSec)
                            } else {
                                engine.togglePlayPause()
                            }
                        },
                        onPress = { pressOffset ->
                            val s = Settings.current
                            val downX = pressOffset.x
                            val released = withTimeoutOrNull(500L) { awaitRelease(); true }
                            if (released == null && s.holdGesture && state.durationMs > 0 && !state.ended) {
                                suppressTap = true
                                when (s.holdAction) {
                                    "pause" -> {
                                        engine.pause()
                                        controlsVisible = true
                                        awaitRelease()
                                    }
                                    "seek" -> {
                                        val fwd = downX > size.width / 2f
                                        holdSeekSide = if (fwd) "fwd" else "back"
                                        val stepMs = s.holdSeekSeconds.coerceAtLeast(1) * 1000L * (if (fwd) 1L else -1L)
                                        val job = scope.launch {
                                            while (true) {
                                                engine.seekBy(stepMs)
                                                delay(400)
                                            }
                                        }
                                        awaitRelease()
                                        job.cancel()
                                        holdSeekSide = null
                                    }
                                    else -> {
                                        val pre = engine.state.value.speed
                                        holding2x = true
                                        engine.setSpeed(s.holdSpeedRate.coerceIn(0.25f, 5f))
                                        playerHaptic()
                                        awaitRelease()
                                        engine.setSpeed(if (pre > 0f) pre else 1f)
                                        holding2x = false
                                    }
                                }
                                scope.launch { delay(350); suppressTap = false }
                            }
                        },
                    )
                }
                .pointerInput(state.durationMs, menu) {
                    detectDragGestures(
                        onDragStart = { off ->
                            if (menu != null) return@detectDragGestures
                            dragStart = off
                            dragT0 = engine.state.value.positionMs / 1000.0
                            dragVol0 = engine.state.value.volume
                            dragBright0 = runCatching { getSystemBrightness() }.getOrDefault(0.5f)
                            dragMode = 0
                        },
                        onDragEnd = {
                            if (dragMode == 1) {
                                swipeHud?.let { engine.seekTo((it.targetSec * 1000).toLong()) }
                                swipeHud = null
                            }
                            brightLens = null
                            dragMode = 0
                        },
                        onDragCancel = {
                            swipeHud = null
                            brightLens = null
                            dragMode = 0
                        },
                    ) { change, _ ->
                        change.consume()
                        if (menu != null) return@detectDragGestures
                        val s = Settings.current
                        val w = size.width.coerceAtLeast(1).toFloat()
                        val h = size.height.coerceAtLeast(1).toFloat()
                        if (dragMode == 0) {
                            val dx = change.position.x - dragStart.x
                            val dy = change.position.y - dragStart.y
                            if (abs(dx) > 14f && abs(dx) > abs(dy)) {
                                dragMode = 1
                            } else if (abs(dy) > 14f && abs(dy) > abs(dx)) {
                                val zone = s.edgeZone.coerceIn(10, 50) / 100f
                                dragMode = when {
                                    s.volBrightGestures && s.swipeVolume && dragStart.x > w * (1f - zone) -> 3
                                    s.volBrightGestures && s.swipeBrightness && dragStart.x < w * zone -> 2
                                    else -> 0
                                }
                            }
                        }
                        when (dragMode) {
                            1 -> {
                                if (s.swipeSeek && state.durationMs > 0) {
                                    val rangeSec = if (s.seekRange > 0) s.seekRange.toDouble() else maxOf(30.0, state.durationMs / 1000.0)
                                    val target = (dragT0 + (change.position.x - dragStart.x) / maxOf(200f, w) * rangeSec)
                                        .coerceIn(0.0, state.durationMs / 1000.0 - 0.5)
                                    swipeHud = SwipeHud(target - dragT0, target)
                                }
                            }
                            2 -> {
                                val next = (dragBright0 + (dragStart.y - change.position.y) / h).coerceIn(0.2f, 1f)
                                brightLens = (next * 100).roundToInt()
                                runCatching { setSystemBrightness(next) }
                            }
                            3 -> {
                                val next = (dragVol0 + (dragStart.y - change.position.y) / h * 1.5f).coerceIn(0f, 1f)
                                engine.setMuted(false)
                                engine.setVolume(next)
                            }
                        }
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var twoFingers = false
                        var finished = false
                        while (!finished) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } >= 2) twoFingers = true
                            if (event.changes.none { it.pressed }) finished = true
                        }
                        if (twoFingers && Settings.current.twoFingerTap) {
                            suppressTap = true
                            engine.togglePlayPause()
                            scope.launch { delay(350); suppressTap = false }
                        }
                    }
                },
        )

        // ---------- double-tap ripples ----------
        ripples.forEach { r ->
            key(r.at) {
                DtapRippleBubble(r) { ripples = ripples.filterNot { it.at == r.at } }
            }
        }

        // buffering spinner
        if (state.buffering && state.playing && state.error == null) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 4.dp,
                modifier = Modifier.align(Alignment.Center).size(48.dp),
            )
        }

        // error hint — the watch page auto-falls-back to the next server
        state.error?.let {
            Box(
                Modifier.align(Alignment.Center)
                    .clip(RoundedCornerShape(100.dp))
                    .background(Glass.PlayerPill)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text("Playback error — switching server…", color = Color.White, fontSize = 13.sp)
            }
        }

        // swipe-to-seek HUD
        swipeHud?.let { hud ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.clip(RoundedCornerShape(16.dp)).background(Glass.PlayerPill)
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "${if (hud.deltaSec >= 0) "+" else "−"}${abs(hud.deltaSec).roundToInt()}s",
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        formatTime((hud.targetSec * 1000).toLong()),
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp,
                    )
                }
            }
        }

        // hold-to-seek indicator
        holdSeekSide?.let { side ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(112.dp).clip(CircleShape).background(Glass.PlayerPill),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        WebIcon(if (side == "fwd") "chevron-right" else "chevron-left", size = 30.dp, color = Color.White)
                        Text(
                            "${if (side == "fwd") "+" else "−"}${Settings.current.holdSeekSeconds.coerceAtLeast(1)}s",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        // brightness lens (left-edge vertical drag)
        brightLens?.let { pct ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.clip(RoundedCornerShape(100.dp)).background(Glass.PlayerPill)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text("Brightness $pct%", color = Color.White, fontSize = 13.sp)
                }
            }
        }

        // hold-2x pill
        if (holding2x) {
            Row(
                Modifier.align(Alignment.TopCenter).padding(top = 56.dp)
                    .clip(RoundedCornerShape(100.dp)).background(Glass.PlayerPill)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("2x speed", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                WebIcon("chevron-right", size = 14.dp, color = Color.White)
            }
        }

        // skip pills
        if ((showSkipIntro || showSkipOutro) && controlsVisible) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 96.dp)
                    .clip(RoundedCornerShape(8.dp)).background(Glass.PlayerPill)
                    .clickable {
                        if (showSkipIntro) {
                            host.introWindow()?.let { engine.seekTo(it.second * 1000) }
                        } else {
                            host.outroWindow()?.let { engine.seekTo(it.second * 1000) }
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    if (showSkipIntro) "Skip Intro »" else "Skip Outro »",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // up-next overlay
        if (upNext) {
            Box(Modifier.fillMaxSize().background(Color(0xB3000000)), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text("Up next in ${countdownSec.coerceAtLeast(0)}s", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(Color.White)
                            .clickable { upNext = false; host.onNextEpisode() },
                        contentAlignment = Alignment.Center,
                    ) {
                        WebIcon("skip-forward", size = 22.dp, color = Color.Black)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.clip(RoundedCornerShape(100.dp)).background(Color(0x26FFFFFF))
                                .clickable { upNext = false; engine.seekTo(0) }
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        ) {
                            Text("Cancel", color = Color.White, fontSize = 13.sp)
                        }
                        Box(
                            Modifier.clip(RoundedCornerShape(100.dp)).background(Color(0x26FFFFFF))
                                .clickable { upNext = false; Settings.update { it.copy(autoplayNext = false) } }
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        ) {
                            Text("Turn off autoplay", color = Color.White, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        // ---------- top gradient + title ----------
        AnimatedVisibility(
            visible = controlsVisible || menu != null,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
                    .padding(start = 48.dp, end = 12.dp, top = 10.dp, bottom = 22.dp),
            ) {
                Text(
                    "${host.episodeLabel()} • ${host.title()}",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val grp = host.serverGroup()
                val lbl = host.serverLabel()
                if (grp.isNotEmpty() && lbl.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(6.dp))
                            .background(Glass.GlassTint)
                            .border(0.5.dp, Glass.Stroke, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("$grp · $lbl", color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp)
                    }
                }
            }
        }

        // ---------- bottom bar ----------
        AnimatedVisibility(
            visible = controlsVisible || menu != null,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                    .pointerInput(Unit) { detectTapGestures { } }   // bar taps never toggle controls (web stopPropagation)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                SeekBarRow(
                    durationMs = state.durationMs,
                    bufferedMs = state.bufferedMs,
                    positionMs = state.positionMs,
                    scrubbing = scrubbing,
                    scrubFrac = scrubFrac,
                    onScrubbingChange = { scrubbing = it },
                    onScrubChange = { scrubFrac = it },
                    onSeek = { frac -> engine.seekTo((frac * state.durationMs).toLong()) },
                )
                val shownMs = if (scrubbing) (scrubFrac.coerceIn(0f, 1f) * state.durationMs).toLong() else state.positionMs
                val volIcon = when {
                    state.muted || state.volume <= 0f -> "volume-x"
                    state.volume < 0.5f -> "volume-1"
                    else -> "volume-2"
                }
                val subsAvailable = state.subtitleTracks.any { it != "off" }
                val subsOn = state.selectedSubtitle != "off"
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                ) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { engine.togglePlayPause() },
                        contentAlignment = Alignment.Center,
                    ) {
                        WebIcon(if (state.playing) "pause" else "play", size = 26.dp, color = Color.White, filled = true)
                    }
                    if (host.hasNext()) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { host.onNextEpisode() },
                            contentAlignment = Alignment.Center,
                        ) {
                            WebIcon("skip-forward", size = 22.dp, color = Color.White)
                        }
                    }
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { engine.setMuted(!state.muted) },
                        contentAlignment = Alignment.Center,
                    ) {
                        WebIcon(volIcon, size = 20.dp, color = Color.White)
                    }
                    Slider(
                        value = if (state.muted) 0f else state.volume.coerceIn(0f, 1f),
                        onValueChange = { v ->
                            engine.setVolume(v)
                            engine.setMuted(v <= 0.01f)
                        },
                        valueRange = 0f..1f,
                        modifier = Modifier.width(64.dp).height(24.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                        ),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "${formatTime(shownMs)} / ${formatTime(state.durationMs)}",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                    Spacer(Modifier.weight(1f))
                    // CC — tinted red when subs are on
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                val tracks = state.subtitleTracks.filter { it != "off" }
                                if (tracks.isNotEmpty()) {
                                    engine.selectSubtitle(if (state.selectedSubtitle != "off") "off" else tracks.first())
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        WebIcon(
                            "subtitles",
                            size = 20.dp,
                            color = if (subsOn) arcane.red else Color.White,
                            modifier = Modifier.alpha(if (subsAvailable) 1f else 0.5f),
                        )
                    }
                    // PiP
                    if (isPipSupported() && Settings.current.pipEnabled) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape)
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                    runCatching { tryEnterPip() }
                                    host.onPipEntered()
                                    toast.show("Playing in miniplayer")
                                    host.onBack()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            WebIcon("pip", size = 20.dp, color = Color.White)
                        }
                    }
                    // settings
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                menu = if (menu == null) "root" else null
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        WebIcon("settings", size = 20.dp, color = Color.White)
                    }
                    // fullscreen
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                runCatching {
                                    if (fullscreen) exitImmersiveFullscreen() else enterImmersiveFullscreen()
                                    fullscreen = !fullscreen
                                }.onFailure { toast.show("Fullscreen is not available") }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        WebIcon(if (fullscreen) "minimize" else "maximize", size = 20.dp, color = Color.White)
=======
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

    fun enterFullscreen() {
        fullscreen = true
        enterImmersiveFullscreen()
    }

    fun exitFullscreen() {
        fullscreen = false
        exitImmersiveFullscreen()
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
            Box(
                Modifier.fillMaxWidth().height(112.dp).align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color(0xA6000000), Color.Transparent))),
            )
            Box(
                Modifier.fillMaxWidth().height(128.dp).align(Alignment.BottomCenter)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xA6000000)))),
            )

            /* ---- TOP BAR ---- */
            if (fullscreen) {
                // centered title on the top row (meTube placeTitle landscape/vertical-fs)
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(start = 12.dp, top = 10.dp, end = 108.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        host.title(),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        host.episodeLabel(),
                        color = Color(0xCCFFFFFF),
                        fontSize = 13.sp,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(top = 10.dp, start = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerIconButton("chevron-down", "Minimize", Modifier.padding(start = 0.dp)) {
                        minimizeToMiniplayer()
                    }
                    // audio-only headphones — mobile_player_audio
                    PlayerIconButton("headphones", "Audio only", Modifier.padding(start = 0.dp)) {
                        minimizeToMiniplayer()
                        toast.show("Audio only — keeps playing in the miniplayer")
                    }
                    Column(Modifier.weight(1f).padding(start = 8.dp, end = 4.dp)) {
                        Text(
                            host.title(),
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 19.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            host.episodeLabel(),
                            color = Color(0xCCFFFFFF),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // top-right trio (cast omitted — no cast backend): CC + gear
                    PlayerIconButton("subtitles", "Captions") { menu = "captions" }
                    PlayerIconButton("settings", "Player settings") { menu = "root" }
                }
            }

            /* ---- CENTER TRANSPORT: previous / play-pause / next ---- */
            if (!locked) {
                Row(
                    Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Box(Modifier.size(48.dp).clickable(enabled = host.hasPrev()) { host.onPrevEpisode() }, contentAlignment = Alignment.Center) {
                        WebIcon(
                            "skip-back", size = 26.dp,
                            color = if (host.hasPrev()) Color.White else Color.White.copy(alpha = 0.35f),
                        )
                    }
                    Box(Modifier.size(64.dp).clickable { engine.togglePlayPause() }, contentAlignment = Alignment.Center) {
                        WebIcon(
                            when {
                                state.ended -> "refresh"
                                state.playing -> "pause"
                                else -> "play"
                            },
                            size = 40.dp, color = Color.White, filled = true,
                        )
                    }
                    Box(Modifier.size(48.dp).clickable(enabled = host.hasNext()) { host.onNextEpisode() }, contentAlignment = Alignment.Center) {
                        WebIcon(
                            "skip-forward", size = 26.dp,
                            color = if (host.hasNext()) Color.White else Color.White.copy(alpha = 0.35f),
                        )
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
            if (upNext) {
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

            /* ---- FULLSCREEN ACTIONS PILL (like/dislike/comments/share/download/save) ---- */
            if (fullscreen && controlsVisible) {
                Row(
                    Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 26.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(Color(0xB3000000))
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    PlayerActionIcon("thumbs-up", host.likedState() == "liked") { host.onLikeToggle() }
                    PlayerActionIcon("thumbs-down", host.likedState() == "disliked") { host.onDislikeToggle() }
                    PlayerActionIcon("message-square-text", false) { host.onCommentsClick() }
                    PlayerActionIcon("share-2", false) { host.onShareClick() }
                    PlayerActionIcon("download", false) { host.onDownloadClick() }
                    PlayerActionIcon("bookmark", false) { host.onSaveToList() }
                }
            }

            /* ---- BOTTOM ROW: time pill · chapter · speed · quality · fullscreen ---- */
            if (controlsVisible && !locked) {
                Row(
                    Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                        .padding(start = 8.dp, end = 4.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // time on one glass pill (mobile_player_time)
                    Row(
                        Modifier.clip(RoundedCornerShape(100.dp))
                            .background(Color(0xB3000000))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(formatTime(state.positionMs), color = Color.White, fontSize = 12.sp)
                        Text(
                            if (state.durationMs > 0) " / ${formatTime(state.durationMs)}" else "",
                            color = Color.White.copy(alpha = 0.75f),
                            fontSize = 12.sp,
                        )
                    }
                    if (chapterName != null) {
                        Row(
                            Modifier.padding(start = 8.dp)
                                .clip(RoundedCornerShape(100.dp))
                                .background(Color(0xB3000000))
                                .clickable { toast.show("Chapters — $chapterName") }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "· $chapterName",
                                color = Color.White,
                                fontSize = 13.sp,
                                maxLines = 1,
                            )
                            WebIcon("chevron-right", size = 13.dp, color = Color.White.copy(alpha = 0.8f))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (abs(state.speed - 1f) > 0.01f) {
                        GlassPill(speedLabel(state.speed)) { menu = "speed" }
                    }
                    if (state.quality != "auto") {
                        GlassPill(state.quality) { menu = "quality" }
                    }
                    if (fullscreen) {
                        PlayerIconButton("minimize", "Exit fullscreen") { exitFullscreen() }
                    } else {
                        PlayerIconButton("maximize", "Fullscreen") { enterFullscreen() }
                    }
                }
            }

            /* ---- PLAYER TIME BAR (2dp line when hidden, dot + pill when touched) ---- */
            PlayerTimeBar(
                positionMs = state.positionMs,
                durationMs = state.durationMs,
                bufferedMs = state.bufferedMs,
                controlsVisible = controlsVisible,
                locked = locked,
                fullscreen = fullscreen,
                scrubbing = scrubbing,
                scrubFrac = scrubFrac,
                onScrubStart = { scrubbing = true },
                onScrub = { scrubFrac = it },
                onScrubEnd = {
                    scrubbing = false
                    if (state.durationMs > 0) engine.seekTo((it * state.durationMs).toLong())
                },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            )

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
>>>>>>> main
                    }
                }
            }
        }

<<<<<<< HEAD
        // ---------- settings popup (bottom-right) ----------
        if (menu != null) {
            val density = LocalDensity.current
            val maxMenuH = with(density) { (size.height.coerceAtLeast(1) * 0.62f).toDp() }
=======
        /* ---------------- sheets (meTube sheet_mobile_* design) ---------------- */
        if (menu != null) {
>>>>>>> main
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
<<<<<<< HEAD
            val qualityMax = state.qualities.filter { it != "auto" }
                .mapNotNull { it.filter { c -> c.isDigit() }.toIntOrNull() }
                .maxOrNull()
=======
            val resList = state.qualities.filter { it != "auto" }
                .sortedByDescending { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
            val qualityMax = resList.firstOrNull()?.filter { c -> c.isDigit() }?.toIntOrNull()
>>>>>>> main
            val qualityValue = if (state.quality == "auto") {
                if (qualityMax != null) "Auto (${qualityMax}p)" else "Auto"
            } else state.quality
            val epN = host.epNumber()
            val totalE = host.totalEps()
<<<<<<< HEAD
            Column(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 8.dp, bottom = 56.dp)
                    .width(280.dp)
                    .heightIn(max = maxMenuH)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xF21C1C1C))
                    .pointerInput(Unit) { detectTapGestures { } }    // taps inside the menu never fall through (web stopPropagation)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
            ) {
                when (menu) {
                    "servers" -> {
                        MenuHeader("Servers") { menu = "root" }
                        MenuItem("Auto (best available)", host.serverId().isEmpty()) {
                            host.onPickServer("")
                            menu = null
                        }
                        host.servers().forEach { s ->
                            MenuItem("${s.group} · ${s.label}", host.serverId() == s.id) {
                                host.onPickServer(s.id)
                                menu = null
                            }
                        }
                        if (host.serversLoading()) {
                            Text(
                                "Resolving more servers…",
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            )
                        }
                    }
                    "audio" -> {
                        MenuHeader("Audio track") { menu = "root" }
                        val anySub = host.servers().any { it.audio == "sub" }
                        val anyHard = host.servers().any { it.audio == "hardsub" }
                        val anyDub = host.servers().any { it.audio == "dub" }
                        MenuItem(if (anySub) "Sub" else "Sub — no sub server found", laneLabel == "Sub") {
                            host.onAudioPick("sub")
                            menu = null
                        }
                        MenuItem(if (anyHard) "Hardsub" else "Hardsub — no hardsub server found", laneLabel == "Hardsub") {
                            host.onAudioPick("hardsub")
                            menu = null
                        }
                        MenuItem(if (anyDub) "Dub" else "Dub — no dub server found", laneLabel == "Dub") {
                            host.onAudioPick("dub")
                            menu = null
                        }
                        Text(
                            "Switching moves to a server that carries the chosen lane and keeps your position.",
                            color = Color.White.copy(alpha = 0.5f),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    "queue" -> {
                        MenuHeader("Queue — up next") { menu = "root" }
                        if (totalE > 0 && epN in 1 until totalE) {
                            ((epN + 1)..minOf(totalE, epN + 10)).forEach { n ->
                                MenuItem("Episode $n", false) {
                                    host.onGoEp(n)
                                    menu = null
                                }
                            }
                        } else {
                            Text(
                                "Last episode of the season.",
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                    "speed" -> {
                        MenuHeader("Playback speed") { menu = "root" }
                        listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s ->
                            MenuItem(speedLabel(s), abs(state.speed - s) < 0.01f) {
                                engine.setSpeed(s)
                                menu = null
                            }
                        }
                    }
                    "quality" -> {
                        MenuHeader("Quality") { menu = "root" }
                        MenuItem(if (qualityMax != null) "Auto (${qualityMax}p)" else "Auto", state.quality == "auto") {
                            engine.setQuality("auto")
                            menu = null
                        }
                        state.qualities.filter { it != "auto" }.forEach { q ->
                            MenuItem(q, state.quality == q) {
                                engine.setQuality(q)
                                menu = null
                            }
                        }
                    }
                    "subs" -> {
                        MenuHeader("Subtitles") { menu = "root" }
                        val tracks = state.subtitleTracks.filter { it != "off" }
                        if (tracks.isEmpty()) {
                            Text(
                                "No subtitle tracks on this server — switch servers from the Servers row to get subs.",
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        MenuItem("Off", state.selectedSubtitle == "off") {
                            engine.selectSubtitle("off")
                            menu = null
                        }
                        tracks.forEach { t ->
                            MenuItem(t, state.selectedSubtitle == t) {
                                engine.selectSubtitle(t)
                                menu = null
                            }
                        }
                    }
                    else -> {
                        if (host.servers().isNotEmpty()) {
                            MenuRow("antenna", "Servers", activeServer?.label?.takeIf { it.isNotBlank() } ?: "Auto") { menu = "servers" }
                        }
                        MenuRow("volume-2", "Audio track", laneLabel) { menu = "audio" }
                        val subsAvailable = state.subtitleTracks.any { it != "off" }
                        val subsOn = state.selectedSubtitle != "off"
                        MenuRow("subtitles", "Subtitles", if (subsAvailable) (if (subsOn) "On" else "Off") else "None on this server") { menu = "subs" }
                        MenuRow("gauge", "Playback speed", speedLabel(state.speed)) { menu = "speed" }
                        MenuRow("settings", "Quality", qualityValue) { menu = "quality" }
                        MenuRow("list-video", "Queue", "EP $epN" + if (totalE > 0 && epN in 1 until totalE) "–${minOf(totalE, epN + 9)}" else "") { menu = "queue" }
                        MenuRow("rotate-cw", "Loop episode", if (state.loop) "On" else "Off") {
                            engine.setLoop(!state.loop)
                            toast.show(if (!state.loop) "Looping this episode" else "Loop off")
                        }
                    }
                }
=======
            val pipSupported = isPipSupported()
            WebBottomSheet(visible = true, onDismiss = { menu = null }) {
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
                        SheetTitle("Up next", onClose = { menu = "root" })
                        if (totalE > 0 && epN in 1 until totalE) {
                            ((epN + 1)..minOf(totalE, epN + 10)).forEach { n ->
                                SheetCheckRow("Episode $n", false) { host.onGoEp(n); menu = null }
                            }
                        } else {
                            Text("Last episode of the season.", color = LocalArcaneColors.current.text2,
                                fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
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
                        SheetRow("gauge", "Playback speed", speedLabel(state.speed)) { menu = "speed" }
                        SheetRow("list-video", "Episodes", "EP $epN" + if (totalE > 0 && epN in 1 until totalE) "–${minOf(totalE, epN + 9)}" else "") { menu = "queue" }
                        SheetToggleRow("sparkles", "Autoplay next episode", Settings.current.autoplayNext) {
                            Settings.update { it.copy(autoplayNext = !it.autoplayNext) }
                            toast.show(if (Settings.current.autoplayNext) "Autoplay on" else "Autoplay off")
                        }
                        SheetToggleRow("rotate-cw", "Loop episode", state.loop) { engine.setLoop(!state.loop) }
                        SheetToggleRow("sun", "Ambient", Settings.current.ambientMode) {
                            Settings.update { it.copy(ambientMode = !it.ambientMode) }
                            toast.show(if (Settings.current.ambientMode) "Ambient on" else "Ambient off")
                        }
                        if (pipSupported) {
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
>>>>>>> main
            }
        }
    }
}

<<<<<<< HEAD
/** Double-tap ripple — glass circle + "+n s" / "−n s" on the tapped side. */
@Composable
private fun DtapRippleBubble(r: DtapRipple, onDone: () -> Unit) {
    var alpha by remember { mutableStateOf(1f) }
    LaunchedEffect(Unit) {
        animate(1f, 0f, animationSpec = tween(600)) { v, _ -> alpha = v }
        onDone()
    }
    Box(Modifier.fillMaxSize(), contentAlignment = if (r.forward) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier
                .graphicsLayer { this.alpha = alpha }
                .padding(horizontal = 40.dp)
                .size(96.dp)
                .clip(CircleShape)
                .background(Color(0x33FFFFFF)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            WebIcon(if (r.forward) "chevron-right" else "chevron-left", size = 26.dp, color = Color.White)
            Spacer(Modifier.height(2.dp))
            Text("${if (r.forward) "+" else "−"}${r.sec}s", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/**
 * Web seek-bar geometry: 3dp track (5dp while scrubbing), white/30 base,
 * white/50 buffered, brand played fill, 13dp brand thumb (while scrubbing).
 */
@Composable
private fun SeekBarRow(
    durationMs: Long,
    bufferedMs: Long,
    positionMs: Long,
    scrubbing: Boolean,
    scrubFrac: Float,
    onScrubbingChange: (Boolean) -> Unit,
    onScrubChange: (Float) -> Unit,
    onSeek: (Float) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val currentFrac by rememberUpdatedState(scrubFrac)
    var barW by remember { mutableIntStateOf(0) }
    val playedFrac = if (scrubbing) scrubFrac.coerceIn(0f, 1f)
        else if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bufferedFrac = if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    if (scrubbing && durationMs > 0) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                formatTime((scrubFrac.coerceIn(0f, 1f) * durationMs).toLong()),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xCC323232)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }

    Box(
        Modifier.fillMaxWidth().height(26.dp).onSizeChanged { barW = it.width },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxWidth()
                .height(if (scrubbing) 5.dp else 3.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0x4DFFFFFF)),
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(bufferedFrac).background(Color(0x80FFFFFF)))
            Box(Modifier.fillMaxHeight().fillMaxWidth(playedFrac).background(arcane.brand))
        }
        if (scrubbing) {
            Box(
                Modifier
                    .offset { IntOffset((barW * playedFrac).roundToInt() - 6.dp.roundToPx(), 0) }
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(arcane.brand),
            )
        }
        Box(
            Modifier.fillMaxWidth().height(26.dp)
                .pointerInput(durationMs) {
                    detectDragGestures(
                        onDragStart = { off ->
                            if (durationMs <= 0) return@detectDragGestures
                            onScrubbingChange(true)
                            onScrubChange((off.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                        },
                        onDrag = { change, _ ->
                            if (durationMs <= 0) return@detectDragGestures
                            change.consume()
                            onScrubChange((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                        },
                        onDragEnd = {
                            if (durationMs > 0) onSeek(currentFrac.coerceIn(0f, 1f))
                            onScrubbingChange(false)
                        },
                        onDragCancel = { onScrubbingChange(false) },
                    )
                }
                .pointerInput(durationMs) {
                    detectTapGestures { off ->
                        if (durationMs > 0) onSeek((off.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    }
                },
=======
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
>>>>>>> main
        )
    }
}

@Composable
<<<<<<< HEAD
private fun MenuRow(icon: String, label: String, value: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WebIcon(icon, size = 22.dp, color = Color.White)
        Spacer(Modifier.width(12.dp))
        Text(label, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (!value.isNullOrBlank()) {
            Text(value, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            Spacer(Modifier.width(6.dp))
        }
        WebIcon("chevron-right", size = 16.dp, color = Color.White.copy(alpha = 0.6f))
    }
}

@Composable
private fun MenuHeader(label: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onBack)
            .drawBehind { drawLine(Color(0x26FFFFFF), Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WebIcon("chevron-left", size = 22.dp, color = Color.White)
        Spacer(Modifier.width(12.dp))
        Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun MenuItem(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (selected) "✓" else "", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(20.dp))
        Text(label, color = Color.White, fontSize = 14.sp)
=======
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
 * PlayerTimeBar — meTube PlayerTimeBar parity: the 2dp progress line keeps
 * running under the video edge when controls are hidden (portrait), the dot
 * appears while the bar is touched, and a time pill rides above the finger.
 */
@Composable
private fun PlayerTimeBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    controlsVisible: Boolean,
    locked: Boolean,
    fullscreen: Boolean,
    scrubbing: Boolean,
    scrubFrac: Float,
    onScrubStart: () -> Unit,
    onScrub: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val arcane = LocalArcaneColors.current
    val frac = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bufFrac = if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val shownFrac = if (scrubbing) scrubFrac else frac
    val interactive = controlsVisible && !locked
    val barHeight = if (fullscreen || scrubbing) 4.dp else 3.dp

    Box(modifier.heightIn(min = 28.dp)) {
        // scrub band — the full-width touch strip above the line
        Box(
            Modifier.fillMaxWidth().height(28.dp)
                .pointerInput(durationMs, interactive) {
                    if (!interactive) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        onScrubStart()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        onScrub((down.position.x / w).coerceIn(0f, 1f))
                        while (true) {
                            val e = awaitPointerEvent()
                            val pressed = e.changes.firstOrNull { it.pressed } ?: break
                            onScrub((pressed.position.x / w).coerceIn(0f, 1f))
                        }
                        onScrubEnd(shownFrac)
                    }
                },
        )
        // the line itself
        Canvas(Modifier.fillMaxWidth().height(barHeight).align(Alignment.BottomCenter)) {
            val trackW = size.width
            val y = size.height / 2f
            // buffered
            drawLine(
                color = Color.White.copy(alpha = 0.25f),
                start = Offset(0f, y), end = Offset(trackW * bufFrac, y),
                strokeWidth = size.height,
            )
            // played — brand red like YouTube's progress
            drawLine(
                color = arcane.brand,
                start = Offset(0f, y), end = Offset(trackW * shownFrac, y),
                strokeWidth = size.height,
            )
            // dot while scrubbing / controls visible
            if (scrubbing) {
                drawCircle(
                    color = arcane.brand,
                    radius = if (scrubbing) 7.dp.toPx() else 4.5.dp.toPx(),
                    center = Offset(trackW * shownFrac, y),
                )
                drawCircle(
                    color = Color.White,
                    radius = if (scrubbing) 3.dp.toPx() else 2.dp.toPx(),
                    center = Offset(trackW * shownFrac, y),
                )
            }
        }
        // scrub time pill
        if (scrubbing && durationMs > 0) {
            Text(
                formatTime((shownFrac * durationMs).toLong()),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset(x = 260.dp * (shownFrac - 0.5f))
                    .clip(RoundedCornerShape(100.dp))
                    .background(Color(0xB3000000))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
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
>>>>>>> main
    }
}
