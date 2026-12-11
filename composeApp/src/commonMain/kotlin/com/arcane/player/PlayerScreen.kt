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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.arcane.core.store.Settings
import com.arcane.core.store.nowMs
import com.arcane.core.theme.Glass
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.data.providers.ResolvedServer
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.WebBottomSheet
import com.arcane.ui.components.WebIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

/* ------------------------------------------------------------------ */
/* Public formatting + host contract                                   */
/* ------------------------------------------------------------------ */

private data class DtapRipple(val forward: Boolean, val at: Long, val sec: Int)
private data class SwipeHud(val deltaSec: Double, val targetSec: Double)

fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSec = ms / 1000
    val h = (totalSec / 3600).toInt()
    val m = ((totalSec % 3600) / 60).toInt()
    val s = (totalSec % 60).toInt()
    return if (h > 0) "$h:${twoPad(m)}:${twoPad(s)}" else "$m:${twoPad(s)}"
}

private fun twoPad(n: Int): String = if (n < 10) "0$n" else "$n"

private fun speedLabel(s: Float): String =
    if (abs(s - 1f) < 0.01f) "Normal"
    else if (abs(s - s.roundToInt()) < 0.01f) "${s.roundToInt()}x"
    else "${(s * 100).roundToInt() / 100.0}x"

/** What the player needs from its page — the watch page and the offline player both implement it. */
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

    // YouTube-parity page actions (optional — default no-ops keep the offline player compiling)
    fun onMinimize() {}
    fun likedState(): String? = null
    fun onLikeToggle() {}
    fun onDislikeToggle() {}
    fun onSaveToList() {}
    fun onShareClick() {}
    fun onDownloadClick() {}
    fun onCommentsClick() {}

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

/* ------------------------------------------------------------------ */
/* ArcanePlayer — YouTube-parity player chrome                          */
/* ------------------------------------------------------------------ */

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
    var menu by remember { mutableStateOf<String?>(null) }   // null closed | root | quality | speed | captions | audio | servers | queue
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
    var locked by remember { mutableStateOf(false) }
    var suppressTap by remember { mutableStateOf(false) }
    var endedHandled by remember { mutableStateOf(false) }
    var showSkipIntro by remember { mutableStateOf(false) }
    var showSkipOutro by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    // drag session
    var dragMode by remember { mutableIntStateOf(0) }        // 0 none | 1 seek | 2 brightness | 3 volume | 4 enter-fs | 5 exit-fs | 6 minimize
    var lastDragY by remember { mutableStateOf(0f) }
    var dragStart by remember { mutableStateOf(Offset.Zero) }
    var dragT0 by remember { mutableStateOf(0.0) }
    var dragVol0 by remember { mutableStateOf(0f) }
    var dragBright0 by remember { mutableStateOf(0.5f) }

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

    // auto-hide controls — 3s while playing (web Player.tsx AUTOHIDE)
    LaunchedEffect(controlsVisible, state.playing, menu, holding2x, upNext, scrubbing, locked) {
        if (locked) return@LaunchedEffect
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
                .pointerInput(menu, locked) {
                    detectTapGestures(
                        onTap = {
                            if (locked) return@detectTapGestures
                            if (menu != null) {
                                menu = null
                                return@detectTapGestures
                            }
                            if (!suppressTap) controlsVisible = !controlsVisible
                        },
                        onDoubleTap = { off ->
                            if (locked || menu != null) return@detectTapGestures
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
                            if (released == null && s.holdGesture && !locked && state.durationMs > 0 && !state.ended) {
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
                .pointerInput(state.durationMs, menu, locked, fullscreen) {
                    detectDragGestures(
                        onDragStart = { off ->
                            if (menu != null || locked) return@detectDragGestures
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
                            // commit the fullscreen swipes (MeeTube GESTURES.md / YouTube)
                            val dy = lastDragY
                            if (dragMode == 4 && dy < -size.height * 0.06f) {
                                enterImmersiveFullscreen()
                                fullscreen = true
                                playerHaptic()
                            }
                            if (dragMode == 5 && dy > size.height * 0.06f) {
                                exitImmersiveFullscreen()
                                fullscreen = false
                                playerHaptic()
                            }
                            // YouTube: portrait centre swipe-DOWN → floating miniplayer
                            if (dragMode == 6 && dy > size.height * 0.10f) {
                                minimizeToMiniplayer()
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
                        if (menu != null || locked) return@detectDragGestures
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
                                val inCentre = dragStart.x > w * 0.375f && dragStart.x < w * 0.625f
                                dragMode = when {
                                    s.volBrightGestures && s.swipeVolume && dragStart.x > w * (1f - zone) -> 3
                                    s.volBrightGestures && s.swipeBrightness && dragStart.x < w * zone -> 2
                                    // YouTube zoom gestures — press & slide UP enters
                                    // fullscreen; fullscreen centre-down exits. Side
                                    // bands stay brightness/volume and edge Back.
                                    s.fullscreenSwipe && !fullscreen && dy < 0f -> 4
                                    s.fullscreenSwipe && fullscreen && inCentre && dy > 0f -> 5
                                    // YouTube: portrait centre swipe DOWN → miniplayer
                                    !fullscreen && inCentre && dy > 0f -> 6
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
                        if (twoFingers && Settings.current.twoFingerTap && !locked) {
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
        if ((showSkipIntro || showSkipOutro) && controlsVisible && !locked) {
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

        // ---------- LOCKED: only the unlock affordance shows ----------
        if (locked) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                Column(
                    Modifier.padding(end = 16.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(Glass.PlayerPill)
                        .border(0.5.dp, Glass.Stroke, RoundedCornerShape(100.dp))
                        .clickable {
                            locked = false
                            controlsVisible = true
                            toast.show("Screen unlocked")
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    WebIcon("lock-open", size = 20.dp, color = Color.White)
                }
            }
        }

        // ---------- TOP chrome (YouTube layout) ----------
        if (!locked) {
            AnimatedVisibility(
                visible = controlsVisible || menu != null,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(150)),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                Column(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
                        .pointerInput(Unit) { detectTapGestures { } },
                ) {
                    Row(
                        Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!fullscreen) {
                            // YouTube portrait: chevron-down collapses into the miniplayer
                            PlayerCtrlBtn("chevron-down", 22.dp) { minimizeToMiniplayer() }
                        }
                        Spacer(Modifier.weight(1f))
                        if (fullscreen) {
                            // YouTube landscape top-right actions
                            PlayerCtrlBtn("thumbs-up", 20.dp, active = host.likedState() == "like") { host.onLikeToggle() }
                            PlayerCtrlBtn("thumbs-down", 20.dp, active = host.likedState() == "dislike") { host.onDislikeToggle() }
                            PlayerCtrlBtn("bookmark", 20.dp) { host.onSaveToList() }
                            PlayerCtrlBtn("share-2", 20.dp) { host.onShareClick() }
                            PlayerCtrlBtn("download", 20.dp) { host.onDownloadClick() }
                        } else {
                            // YouTube portrait top-right: captions + settings
                            val subsAvailable = state.subtitleTracks.any { it != "off" }
                            val subsOn = state.selectedSubtitle != "off"
                            PlayerCtrlBtn(
                                "subtitles", 20.dp,
                                tint = if (subsOn) arcane.red else Color.White,
                                dim = !subsAvailable,
                            ) {
                                val tracks = state.subtitleTracks.filter { it != "off" }
                                if (tracks.isNotEmpty()) {
                                    engine.selectSubtitle(if (state.selectedSubtitle != "off") "off" else tracks.first())
                                } else {
                                    menu = "captions"
                                }
                            }
                            PlayerCtrlBtn("settings", 20.dp) { menu = "root" }
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    if (!fullscreen) {
                        // title + server chip (portrait)
                        Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 20.dp)) {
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
                    } else {
                        // YouTube landscape: seek bar pinned at the very top,
                        // time + chapter left, episode title right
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
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${formatTime(if (scrubbing) (scrubFrac.coerceIn(0f, 1f) * state.durationMs).toLong() else state.positionMs)} / ${formatTime(state.durationMs)}",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            chapterName?.let {
                                Spacer(Modifier.width(10.dp))
                                ChapterChip(it) {
                                    chapterStartSec?.let { s -> engine.seekTo((s * 1000).toLong()) }
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                "${host.title()} — ${host.episodeLabel()}",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        }

        // ---------- centre transport (YouTube: prev / play / next) ----------
        if (!locked) {
            AnimatedVisibility(
                visible = controlsVisible || menu != null,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(150)),
                modifier = Modifier.align(Alignment.Center),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(34.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.pointerInput(Unit) { detectTapGestures { } },
                ) {
                    if (host.hasPrev()) {
                        PlayerCtrlBtn("skip-back", 26.dp, glyph = 26.dp) { host.onPrevEpisode() }
                    }
                    PlayerCtrlBtn(if (state.playing) "pause" else "play", 30.dp, glyph = 34.dp, filled = true) {
                        engine.togglePlayPause()
                    }
                    if (host.hasNext()) {
                        PlayerCtrlBtn("skip-forward", 26.dp, glyph = 26.dp) { host.onNextEpisode() }
                    }
                }
            }
        }

        // ---------- BOTTOM chrome ----------
        if (!locked) {
            AnimatedVisibility(
                visible = controlsVisible || menu != null,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(150)),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                if (fullscreen) {
                    // YouTube landscape bottom: up-next panel left, CC/PiP/gear/exit right
                    Row(
                        Modifier.fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                            .pointerInput(Unit) { detectTapGestures { } }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        if (host.hasNext()) {
                            UpNextCard(
                                label = "Up next — ${nextEpLabel(host)}",
                                onClick = { host.onNextEpisode() },
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        val subsAvailable = state.subtitleTracks.any { it != "off" }
                        val subsOn = state.selectedSubtitle != "off"
                        PlayerCtrlBtn(
                            "subtitles", 20.dp,
                            tint = if (subsOn) arcane.red else Color.White,
                            dim = !subsAvailable,
                        ) {
                            val tracks = state.subtitleTracks.filter { it != "off" }
                            if (tracks.isNotEmpty()) {
                                engine.selectSubtitle(if (state.selectedSubtitle != "off") "off" else tracks.first())
                            } else {
                                menu = "captions"
                            }
                        }
                        PlayerCtrlBtn("pip", 20.dp) { minimizeToMiniplayer() }
                        PlayerCtrlBtn("settings", 20.dp) { menu = "root" }
                        PlayerCtrlBtn("minimize", 20.dp) {
                            runCatching {
                                exitImmersiveFullscreen()
                                fullscreen = false
                            }.onFailure { toast.show("Fullscreen is not available") }
                        }
                    }
                } else {
                    // YouTube portrait bottom: seek bar → time + chapter chip → fullscreen
                    Column(
                        Modifier.fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                            .pointerInput(Unit) { detectTapGestures { } }
                            .padding(horizontal = 8.dp, vertical = 2.dp),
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
                        ) {
                            Text(
                                "${formatTime(if (scrubbing) (scrubFrac.coerceIn(0f, 1f) * state.durationMs).toLong() else state.positionMs)} / ${formatTime(state.durationMs)}",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                            chapterName?.let {
                                Spacer(Modifier.width(10.dp))
                                ChapterChip(it) {
                                    chapterStartSec?.let { s -> engine.seekTo((s * 1000).toLong()) }
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            PlayerCtrlBtn("maximize", 20.dp) {
                                runCatching {
                                    enterImmersiveFullscreen()
                                    fullscreen = true
                                    playerHaptic()
                                }.onFailure { toast.show("Fullscreen is not available") }
                            }
                        }
                    }
                }
            }
        }

        // ---------- settings sheet (YouTube bottom sheet) ----------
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
            WebBottomSheet(visible = true, onDismiss = { menu = null }) {
                when (menu) {
                    "servers" -> {
                        SheetHeader("Servers") { menu = "root" }
                        SheetCheckRow("Auto (best available)", host.serverId().isEmpty()) {
                            host.onPickServer("")
                            menu = null
                        }
                        host.servers().forEach { s ->
                            SheetCheckRow("${s.group} · ${s.label}", host.serverId() == s.id) {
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
                        SheetHeader("Audio track") { menu = "root" }
                        val anySub = host.servers().any { it.audio == "sub" }
                        val anyHard = host.servers().any { it.audio == "hardsub" }
                        val anyDub = host.servers().any { it.audio == "dub" }
                        SheetCheckRow(if (anySub) "Sub (Japanese)" else "Sub (Japanese)", laneLabel == "Sub", enabled = anySub) {
                            host.onAudioPick("sub")
                            menu = null
                        }
                        SheetCheckRow("Hardsub (Japanese)", laneLabel == "Hardsub", enabled = anyHard, note = if (anyHard) null else "Not found for this episode") {
                            host.onAudioPick("hardsub")
                            menu = null
                        }
                        SheetCheckRow("Dub (English)", laneLabel == "Dub", enabled = anyDub, note = if (anyDub) null else "Not found for this episode") {
                            host.onAudioPick("dub")
                            menu = null
                        }
                        Text(
                            "Switching moves to a server that carries the chosen audio and keeps your position.",
                            color = Color.White.copy(alpha = 0.5f),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    "queue" -> {
                        SheetHeader("Up next") { menu = "root" }
                        if (totalE > 0 && epN in 1 until totalE) {
                            ((epN + 1)..minOf(totalE, epN + 10)).forEach { n ->
                                SheetCheckRow("Episode $n", false) {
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
                        SheetHeader("Playback speed") { menu = "root" }
                        listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s ->
                            SheetCheckRow(speedLabel(s), abs(state.speed - s) < 0.01f) {
                                engine.setSpeed(s)
                                menu = null
                            }
                        }
                    }
                    "quality" -> {
                        SheetHeader("Quality for current video") { menu = "root" }
                        SheetQualityRow(
                            title = "Auto (recommended)",
                            note = "Adjusts to give you the best experience for your conditions",
                            selected = state.quality == "auto",
                        ) {
                            engine.setQuality("auto")
                            menu = null
                        }
                        SheetQualityRow(
                            title = "Higher picture quality",
                            note = "Uses more data",
                            selected = state.quality == resList.firstOrNull(),
                        ) {
                            resList.firstOrNull()?.let { engine.setQuality(it) }
                            menu = null
                        }
                        SheetQualityRow(
                            title = "Data saver",
                            note = "Lower picture quality",
                            selected = state.quality == resList.lastOrNull(),
                        ) {
                            resList.lastOrNull()?.let { engine.setQuality(it) }
                            menu = null
                        }
                        Text(
                            "Advanced — select a specific resolution",
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        resList.forEach { q ->
                            SheetCheckRow(q, state.quality == q) {
                                engine.setQuality(q)
                                menu = null
                            }
                        }
                        Text(
                            "This selection only applies to the current video. For all videos, go to Settings → Player.",
                            color = Color.White.copy(alpha = 0.45f),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    "captions" -> {
                        SheetHeader("Captions") { menu = "root" }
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
                        SheetCheckRow("Off", state.selectedSubtitle == "off") {
                            engine.selectSubtitle("off")
                            menu = null
                        }
                        tracks.forEach { t ->
                            SheetCheckRow(t, state.selectedSubtitle == t) {
                                engine.selectSubtitle(t)
                                menu = null
                            }
                        }
                    }
                    else -> {
                        // YouTube root rows: icon + label + right-aligned value + chevron
                        if (host.servers().isNotEmpty()) {
                            SheetRow("antenna", "Servers", activeServer?.label?.takeIf { it.isNotBlank() } ?: "Auto") { menu = "servers" }
                        }
                        SheetRow("languages", "Audio track", laneLabel) { menu = "audio" }
                        val subsAvailable = state.subtitleTracks.any { it != "off" }
                        val subsOn = state.selectedSubtitle != "off"
                        SheetRow(
                            "subtitles", "Captions",
                            if (subsAvailable) (if (subsOn) "On" else "Off") else "None on this server",
                        ) { menu = "captions" }
                        SheetRow("gauge", "Playback speed", speedLabel(state.speed)) { menu = "speed" }
                        SheetRow("settings", "Quality", qualityValue) { menu = "quality" }
                        SheetRow("lock", "Lock screen", if (locked) "On" else "Off") {
                            menu = null
                            locked = true
                            controlsVisible = false
                            toast.show("Screen locked — tap the lock to unlock")
                        }
                        SheetRow("list-video", "Up next", "EP $epN" + if (totalE > 0 && epN in 1 until totalE) "–${minOf(totalE, epN + 9)}" else "") { menu = "queue" }
                        SheetRow("rotate-cw", "Loop episode", if (state.loop) "On" else "Off") {
                            engine.setLoop(!state.loop)
                            toast.show(if (!state.loop) "Looping this episode" else "Loop off")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/** Label of the next episode for the up-next card. */
private fun nextEpLabel(host: PlayerHost): String {
    val n = host.epNumber() + 1
    val total = host.totalEps()
    return if (total > 0 && n <= total) "EP $n" else host.episodeLabel()
}

/* ------------------------------------------------------------------ */
/* Player chrome pieces                                                */
/* ------------------------------------------------------------------ */

/** Round YouTube-style control button inside the video surface. */
@Composable
private fun PlayerCtrlBtn(
    icon: String,
    size: androidx.compose.ui.unit.Dp,
    glyph: androidx.compose.ui.unit.Dp = size,
    tint: Color = Color.White,
    active: Boolean = false,
    dim: Boolean = false,
    filled: Boolean = false,
    onClick: () -> Unit,
) {
    val color = if (active) Color(0xFFE50915) else tint
    Box(
        Modifier.size(size + 20.dp)
            .clip(CircleShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        WebIcon(icon, size = glyph, color = color, filled = filled, modifier = Modifier.alpha(if (dim) 0.5f else 1f))
    }
}

/** YouTube chapter chip: "» Intro ›" — tap seeks to the chapter start. */
@Composable
private fun ChapterChip(name: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(6.dp))
            .background(Color(0x40FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "» $name",
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.width(3.dp))
        WebIcon("chevron-right", size = 11.dp, color = Color.White.copy(alpha = 0.8f))
    }
}

/** Landscape "Up next" glass card (YouTube's More-videos panel). */
@Composable
private fun UpNextCard(label: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(Color(0x66101010))
            .border(0.5.dp, Color(0x2EFFFFFF), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(width = 52.dp, height = 30.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0x33FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            WebIcon("play", size = 14.dp, color = Color.White, filled = true)
        }
        Spacer(Modifier.width(10.dp))
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

/* ---------------- settings-sheet rows (YouTube style) ---------------- */

@Composable
private fun SheetHeader(label: String, onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onBack)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WebIcon("chevron-left", size = 22.dp, color = arcane.text)
        Spacer(Modifier.width(10.dp))
        Text(label, color = arcane.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** YouTube root row: icon left, label, right-aligned current value, chevron. */
@Composable
private fun SheetRow(icon: String, label: String, value: String?, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WebIcon(icon, size = 21.dp, color = arcane.text)
        Spacer(Modifier.width(16.dp))
        Text(label, color = arcane.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (!value.isNullOrBlank()) {
            Text(value, color = arcane.text2, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(6.dp))
        }
        WebIcon("chevron-right", size = 16.dp, color = arcane.text2)
    }
}

/** YouTube option row with a leading check column. */
@Composable
private fun SheetCheckRow(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    note: String? = null,
    onClick: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(26.dp), contentAlignment = Alignment.CenterStart) {
            if (selected) WebIcon("check", size = 18.dp, color = arcane.text)
        }
        Column(Modifier.weight(1f)) {
            Text(label, color = arcane.text, fontSize = 15.sp)
            if (note != null) {
                Text(note, color = arcane.text2, fontSize = 12.sp, modifier = Modifier.padding(top = 1.dp))
            }
        }
    }
}

/** YouTube quality row: title + description under it. */
@Composable
private fun SheetQualityRow(
    title: String,
    note: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(26.dp), contentAlignment = Alignment.CenterStart) {
            if (selected) WebIcon("check", size = 18.dp, color = arcane.text)
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = arcane.text, fontSize = 15.sp)
            Text(note, color = arcane.text2, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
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
