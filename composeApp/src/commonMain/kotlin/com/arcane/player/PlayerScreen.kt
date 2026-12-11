package com.arcane.player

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.core.store.Settings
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
}

private fun twoPad(n: Int): String = if (n < 10) "0$n" else "$n"

private fun speedLabel(s: Float): String =
    if (s == 1f) "Normal" else "${if (s % 1f == 0f) s.toInt() else s}x"

/** Host surface the watch screen provides to the player. */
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

    /* web-parity extras — default bodies keep OfflinePlayerScreen untouched */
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

private data class DtapRipple(val forward: Boolean, val at: Long, val sec: Int)
private data class SwipeHud(val deltaSec: Double, val targetSec: Double)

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
    var menu by remember { mutableStateOf<String?>(null) }   // null | root | servers | audio | subs | speed | quality | queue
    var scrubbing by remember { mutableStateOf(false) }
    var scrubFrac by remember { mutableStateOf(0f) }
    var ripples by remember { mutableStateOf(listOf<DtapRipple>()) }
    var holding2x by remember { mutableStateOf(false) }
    var holdSeekSide by remember { mutableStateOf<String?>(null) }
    var swipeHud by remember { mutableStateOf<SwipeHud?>(null) }
    var brightLens by remember { mutableStateOf<Int?>(null) }
    var volumeLens by remember { mutableStateOf<Int?>(null) }
    var upNext by remember { mutableStateOf(false) }
    var countdownSec by remember { mutableIntStateOf(5) }
    var fullscreen by remember { mutableStateOf(startFullscreen) }
    var suppressTap by remember { mutableStateOf(false) }
    var endedHandled by remember { mutableStateOf(false) }
    var showSkipIntro by remember { mutableStateOf(false) }
    var showSkipOutro by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    // drag session
    var dragMode by remember { mutableIntStateOf(0) }        // 0 none | 1 seek | 2 brightness | 3 volume | 4 enter-fs | 5 exit-fs
    var lastDragY by remember { mutableStateOf(0f) }
    var dragStart by remember { mutableStateOf(Offset.Zero) }
    var dragT0 by remember { mutableStateOf(0.0) }
    var dragVol0 by remember { mutableStateOf(0f) }
    var dragBright0 by remember { mutableStateOf(0.5f) }

    LaunchedEffect(startFullscreen) { if (startFullscreen) enterImmersiveFullscreen() }

    // auto-hide controls — 3s while playing (web Player.tsx AUTOHIDE)
    LaunchedEffect(controlsVisible, state.playing, menu, holding2x, upNext, scrubbing) {
        if (!state.playing) {
            controlsVisible = true
            return@LaunchedEffect
        }
        if (!controlsVisible || menu != null || holding2x || upNext || scrubbing) return@LaunchedEffect
        delay(3000)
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

    // progress save — every 5s while playing + on pause (unmount handled below)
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
                            lastDragY = 0f
                            dragMode = 0
                        },
                        onDragEnd = {
                            if (dragMode == 1) {
                                swipeHud?.let { engine.seekTo((it.targetSec * 1000).toLong()) }
                                swipeHud = null
                            }
                            // commit the fullscreen swipes (MeeTube GESTURES.md)
                            val dy = lastDragY
                            if (dragMode == 4 && dy < -size.height * 0.08f) {
                                enterImmersiveFullscreen()
                                fullscreen = true
                                playerHaptic()
                            }
                            if (dragMode == 5 && dy > size.height * 0.08f) {
                                exitImmersiveFullscreen()
                                fullscreen = false
                                playerHaptic()
                            }
                            lastDragY = 0f
                            // lens pills linger 700ms after the finger lifts
                            scope.launch { delay(700); brightLens = null; volumeLens = null }
                            dragMode = 0
                        },
                        onDragCancel = {
                            swipeHud = null
                            brightLens = null
                            volumeLens = null
                            dragMode = 0
                        },
                    ) { change, _ ->
                        change.consume()
                        lastDragY = change.position.y - dragStart.y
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
                                    // MeeTube/YouTube fullscreen swipes (always on):
                                    // portrait video — swipe UP (outside side zones)
                                    // enters fullscreen; fullscreen centre — swipe
                                    // DOWN leaves it. Side bands stay reserved for
                                    // brightness/volume and edge Back.
                                    s.fullscreenSwipe && !fullscreen && dy < 0f -> 4
                                    s.fullscreenSwipe && fullscreen &&
                                        dragStart.x > w * 0.375f && dragStart.x < w * 0.625f && dy > 0f -> 5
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
                                volumeLens = (next * 100).roundToInt()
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

        // brightness / volume lenses (edge vertical drags) — MeeTube-style
        // top-centre pill: icon + thin level bar + percent
        brightLens?.let { pct ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                GesturePill(
                    icon = { WebIcon("sun", size = 15.dp, color = Color.White) },
                    level = pct / 100f,
                )
            }
        }
        volumeLens?.let { pct ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                GesturePill(
                    icon = {
                        WebIcon(if (pct == 0) "volume-x" else "volume-2", size = 15.dp, color = Color.White)
                    },
                    level = pct / 100f,
                )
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
                    }
                }
            }
        }

        // ---------- settings popup (bottom-right) ----------
        if (menu != null) {
            val density = LocalDensity.current
            val maxMenuH = with(density) { (size.height.coerceAtLeast(1) * 0.62f).toDp() }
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
            val qualityMax = state.qualities.filter { it != "auto" }
                .mapNotNull { it.filter { c -> c.isDigit() }.toIntOrNull() }
                .maxOrNull()
            val qualityValue = if (state.quality == "auto") {
                if (qualityMax != null) "Auto (${qualityMax}p)" else "Auto"
            } else state.quality
            val epN = host.epNumber()
            val totalE = host.totalEps()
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
            }
        }
    }
}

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
        )
    }
}

@Composable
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
    }
}


/** MeeTube-style gesture pill: glass capsule, icon + thin level bar. */
@Composable
private fun GesturePill(icon: @Composable () -> Unit, level: Float) {
    Row(
        Modifier.padding(top = 64.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(Glass.PlayerPill)
            .border(0.5.dp, Glass.Stroke, RoundedCornerShape(100.dp))
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Spacer(Modifier.width(9.dp))
        Box(
            Modifier.size(width = 74.dp, height = 4.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color.White.copy(alpha = 0.28f)),
        ) {
            Box(
                Modifier.fillMaxWidth(level.coerceIn(0.04f, 1f)).fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White),
            )
        }
    }
}
