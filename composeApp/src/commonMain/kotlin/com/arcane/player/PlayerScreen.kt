package com.arcane.player

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.core.theme.YTRed
import com.arcane.core.theme.YTTextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The ARCANE player — the full YouTube (ytkace) player experience:
 * tap to show/hide controls (3s auto-hide), double-tap seek with ripple,
 * horizontal drag seek preview, left-vertical brightness, right-vertical
 * volume, center-vertical zoom, quality/speed/subtitles settings sheet,
 * PiP, landscape fullscreen, skip intro/outro, autoplay next.
 */

fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0).toInt()
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) "$h:${twoDigits(m)}:${twoDigits(sec)}" else "${twoDigits(m)}:${twoDigits(sec)}"
}

fun twoDigits(n: Int): String = if (n < 10) "0$n" else "$n"

/** Host surface the watch screen provides to the player. */
interface PlayerHost {
    fun onBack()
    fun onNextEpisode()
    fun onPrevEpisode()
    fun hasNext(): Boolean
    fun hasPrev(): Boolean
    fun introWindow(): Pair<Long, Long>?   // seconds
    fun outroWindow(): Pair<Long, Long>
    fun onProgressSave(positionMs: Long, durationMs: Long)
    fun onEpisodeEnded()
    fun serverLabel(): String
    fun onServersClicked()
    fun episodeLabel(): String
    fun title(): String
    fun onQualityPicked(q: String)
    fun onPipEntered()
}

@Composable
fun ArcanePlayer(
    engine: PlayerEngine,
    host: PlayerHost,
    modifier: Modifier = Modifier,
    startFullscreen: Boolean = false,
) {
    val state by engine.state.collectAsState()
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var controlsVisible by remember { mutableStateOf(true) }
    var centerFlash by remember { mutableStateOf<String?>(null) }   // play/pause/next/prev flash
    var seekPreview by remember { mutableStateOf<SeekPreviewData?>(null) }
    var brightnessOverlay by remember { mutableStateOf<Float?>(null) }
    var volumeOverlay by remember { mutableStateOf<Float?>(null) }
    var ripples by remember { mutableStateOf(listOf<SeekRipple>()) }
    var settingsSheet by remember { mutableStateOf<SettingsSheet?>(null) }
    var zoomMode by remember { mutableStateOf("fit") }               // fit|fill|zoom
    var showSkipIntro by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var lastSavedPos by remember { mutableStateOf(-1L) }
    val density = LocalDensity.current

    // auto-hide controls
    LaunchedEffect(controlsVisible, state.playing, state.buffering) {
        if (controlsVisible && state.playing && settingsSheet == null) {
            delay(3000)
            if (settingsSheet == null) controlsVisible = false
        }
        if (!state.playing) controlsVisible = true
    }

    // center flash clear
    LaunchedEffect(centerFlash) {
        if (centerFlash != null) {
            delay(600)
            centerFlash = null
        }
    }

    // skip intro/outro visibility + autoplay-next (fired ONCE per episode)
    var episodeEndedHandled by remember { mutableStateOf(false) }
    LaunchedEffect(state.positionMs, state.durationMs) {
        val intro = host.introWindow()
        showSkipIntro = intro != null &&
            state.positionMs / 1000 >= intro.first &&
            state.positionMs / 1000 <= intro.second &&
            state.playing
        val outro = host.outroWindow()
        val outroHit = state.durationMs > 0 && outro.second > 0 &&
            state.positionMs / 1000 >= outro.second
        val tailHit = state.durationMs > 0 &&
            state.durationMs - state.positionMs in 1..2500
        if ((outroHit || tailHit) && !episodeEndedHandled) {
            episodeEndedHandled = true
            host.onEpisodeEnded()
        }
        // reset the latch when a fresh episode starts
        if (state.durationMs > 0 && state.positionMs < 2000) episodeEndedHandled = false
        // throttled progress save (every ~4s, not every poll tick)
        if (state.durationMs > 0 && kotlin.math.abs(state.positionMs - lastSavedPos) >= 4000) {
            lastSavedPos = state.positionMs
            host.onProgressSave(state.positionMs, state.durationMs)
        }
        if (state.ended && !episodeEndedHandled) {
            episodeEndedHandled = true
            host.onEpisodeEnded()
        }
    }

    Box(modifier.background(Color.Black).onSizeChanged { size = it }) {
        PlayerSurface(engine, Modifier.fillMaxSize())

        // gestures layer
        val gesture = Modifier.pointerInput(state.durationMs, settingsSheet) {
            detectTapGestures(
                onTap = {
                    if (settingsSheet != null) {
                        settingsSheet = null
                    } else {
                        controlsVisible = !controlsVisible
                    }
                },
                onDoubleTap = { offset ->
                    if (settingsSheet != null) {
                        settingsSheet = null
                        return@detectTapGestures
                    }
                    if (com.arcane.core.store.Settings.current.doubleTapSeek && state.durationMs > 0) {
                        val step = (com.arcane.core.store.Settings.current.seekStepSec * 1000).toLong()
                        val forward = offset.x > size.width / 2
                        engine.seekBy(if (forward) step else -step)
                        playerHaptic()
                        ripples = ripples + SeekRipple(forward, com.arcane.core.store.nowMs())
                    }
                },
            )
        }.pointerInput(state.durationMs) {
            detectDragGestures(
                onDragStart = { offset ->
                    if (settingsSheet != null) return@detectDragGestures
                },
                onDragEnd = {
                    seekPreview?.let { engine.seekTo(it.targetMs, playAfter = true) }
                    seekPreview = null
                    brightnessOverlay = null
                    volumeOverlay = null
                    if (state.playing) {
                        scope.launch { delay(1500); if (brightnessOverlay == null && volumeOverlay == null) controlsVisible = false }
                    }
                },
                onDragCancel = {
                    seekPreview = null
                    brightnessOverlay = null
                    volumeOverlay = null
                },
            ) { change, dragAmount ->
                change.consume()
                if (settingsSheet != null) return@detectDragGestures
                val pos = change.position
                val width = size.width.toFloat()
                val height = size.height.toFloat()
                val s = com.arcane.core.store.Settings.current

                if (s.playerGestures && height > 0 && width > 0 && seekPreview == null &&
                    (abs(dragAmount.y) > abs(dragAmount.x) * 1.4f) && pos.x > width * 0.25f && pos.x < width * 0.75f
                ) {
                    // center vertical drag → zoom cycle
                    if (dragAmount.y < -8 && zoomMode != "zoom") { zoomMode = if (zoomMode == "fit") "fill" else "zoom"; centerFlash = "ZOOM ${zoomMode.uppercase()}" }
                } else if (s.playerGestures && s.swipeBrightness && seekPreview == null && volumeOverlay == null &&
                    abs(dragAmount.y) > abs(dragAmount.x) * 1.4f && pos.x <= width * 0.25f
                ) {
                    val cur = brightnessOverlay ?: getSystemBrightness()
                    val next = (cur + dragAmount.y / (height * 1.4f)).coerceIn(0f, 1f)
                    brightnessOverlay = next
                    setSystemBrightness(next)
                } else if (s.playerGestures && s.swipeVolume && seekPreview == null && brightnessOverlay == null &&
                    abs(dragAmount.y) > abs(dragAmount.x) * 1.4f && pos.x >= width * 0.75f
                ) {
                    val cur = volumeOverlay ?: engine.state.value.volume
                    val next = (cur - dragAmount.y / (height * 1.4f)).coerceIn(0f, 2f)
                    volumeOverlay = next
                    engine.setVolume(next)
                } else if (state.durationMs > 0 && abs(dragAmount.x) > abs(dragAmount.y) * 1.4f) {
                    // horizontal drag → seek preview
                    val totalMs = state.durationMs
                    val deltaMs = (dragAmount.x / width * totalMs * 1.1f).toLong()
                    val target = (state.positionMs + deltaMs).coerceIn(0, totalMs)
                    seekPreview = SeekPreviewData(
                        targetMs = target,
                        deltaMs = target - state.positionMs,
                        xFraction = pos.x / width,
                    )
                }
            }
        }
        Box(gesture.fillMaxSize())

        // double-tap ripples
        ripples.forEach { ripple ->
            key(ripple.at) {
                RippleArc(forward = ripple.forward, modifier = Modifier.fillMaxSize()) {
                    ripples = ripples.filterNot { it == ripple }
                }
            }
        }

        // buffering spinner
        if (state.buffering && state.error == null) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 3.dp,
                modifier = Modifier.align(Alignment.Center).size(52.dp),
            )
        }

        // error
        state.error?.let { err ->
            Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Playback error", color = Color.White, fontWeight = FontWeight.Medium, fontSize = 16.sp)
                    Text(err, color = YTTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
                    Text(
                        "SWITCH SERVER",
                        color = YTRed, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                        modifier = Modifier.clickable { host.onServersClicked() }.padding(8.dp),
                    )
                }
            }
        }

        // seek preview bubble
        seekPreview?.let { sp ->
            SeekPreviewBubble(sp, Modifier.align(if (sp.xFraction < 0.12f) Alignment.BottomStart else if (sp.xFraction > 0.88f) Alignment.BottomEnd else Alignment.BottomCenter))
        }

        // brightness overlay indicator
        brightnessOverlay?.let { b ->
            BrightnessIndicator(b, Modifier.align(Alignment.CenterStart))
        }
        volumeOverlay?.let { v ->
            VolumeIndicator(v, Modifier.align(Alignment.CenterEnd))
        }

        // center flash (play/pause feedback)
        centerFlash?.let { flash ->
            Text(
                flash, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.Center)
                    .background(Color(0x88000000), RoundedCornerShape(24.dp))
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }

        // skip intro button
        AnimatedVisibility(
            visible = showSkipIntro,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 84.dp),
        ) {
            Text(
                "SKIP INTRO",
                color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .background(Color(0xD9000000), RoundedCornerShape(8.dp))
                    .border1()
                    .clickable {
                        host.introWindow()?.let { engine.seekTo(it.second * 1000 + 500) }
                        showSkipIntro = false
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }

        // controls overlay
        AnimatedVisibility(
            visible = controlsVisible || settingsSheet != null,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.fillMaxSize(),
        ) {
            ControlsOverlay(
                engine = engine,
                host = host,
                settingsSheet = settingsSheet,
                onSettings = { settingsSheet = it },
                onCloseSettings = { settingsSheet = null },
                onFlash = { centerFlash = it },
                zoomMode = zoomMode,
                onZoom = { zoomMode = it },
            )
        }
    }
}

private fun Modifier.border1(): Modifier = this.then(
    Modifier.drawBehind {
        drawRoundRect(
            color = Color(0x66FFFFFF),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()),
            style = Stroke(width = 1.dp.toPx()),
        )
    }
)

data class SeekPreviewData(val targetMs: Long, val deltaMs: Long, val xFraction: Float)
data class SeekRipple(val forward: Boolean, val at: Long)
sealed class SettingsSheet {
    data object Main : SettingsSheet()
    data object Quality : SettingsSheet()
    data object Speed : SettingsSheet()
    data object Subtitles : SettingsSheet()
}

@Composable
private fun SeekPreviewBubble(sp: SeekPreviewData, modifier: Modifier) {
    val delta = if (sp.deltaMs >= 0) "+${formatTime(sp.deltaMs)}" else "-${formatTime(-sp.deltaMs)}"
    Column(modifier.padding(bottom = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.background(Color(0xE6000000), RoundedCornerShape(20.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(
                "$delta (${formatTime(sp.targetMs)})",
                color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun BrightnessIndicator(value: Float, modifier: Modifier) {
    Row(modifier.padding(start = 24.dp)) {
        Box(
            Modifier.background(Color(0xE6000000), RoundedCornerShape(24.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("☀", color = Color.White, fontSize = 15.sp)
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.width(90.dp).height(4.dp).background(Color(0x55FFFFFF), RoundedCornerShape(2.dp)),
                ) {
                    Box(
                        Modifier.fillMaxHeight().width(90.dp * value.coerceIn(0f, 1f))
                            .background(Color.White, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
    }
}

@Composable
private fun VolumeIndicator(value: Float, modifier: Modifier) {
    Row(modifier.padding(end = 24.dp)) {
        Box(
            Modifier.background(Color(0xE6000000), RoundedCornerShape(24.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (value <= 0f) "🔇" else if (value < 0.7f) "🔉" else "🔊", color = Color.White, fontSize = 14.sp)
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.width(90.dp).height(4.dp).background(Color(0x55FFFFFF), RoundedCornerShape(2.dp)),
                ) {
                    Box(
                        Modifier.fillMaxHeight().width(90.dp * (value / 2f).coerceIn(0f, 1f))
                            .background(Color.White, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
    }
}

/** YouTube double-tap ripple arc (semi-circle arrows on the tapped side). */
@Composable
private fun RippleArc(forward: Boolean, modifier: Modifier, onDone: () -> Unit) {
    var progress by remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        animate(0f, 1f, animationSpec = tween(450)) { v, _ -> progress = v }
        onDone()
    }
    val alpha = (1f - progress).coerceIn(0f, 1f)
    Canvas(modifier) {
        val radius = size.height * 0.32f * (0.6f + 0.5f * progress)
        val cx = if (forward) size.width * 0.82f else size.width * 0.18f
        val cy = size.height / 2f
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0x33FFFFFF).copy(alpha = 0.33f * alpha), Color.Transparent),
                center = Offset(cx, cy), radius = radius,
            ),
            radius = radius, center = Offset(cx, cy),
        )
        // arc strokes (YouTube's double-arrow ripple)
        for (r in intArrayOf(0, 1)) {
            val rr = radius * (0.55f + 0.14f * r)
            val sweep = 100f * alpha
            val start = if (forward) -50f else 130f
            drawArc(
                color = Color.White.copy(alpha = 0.9f * alpha),
                startAngle = start, sweepAngle = if (forward) sweep else -sweep, useCenter = false,
                topLeft = Offset(cx - rr, cy - rr), size = androidx.compose.ui.geometry.Size(rr * 2, rr * 2),
                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun ControlsOverlay(
    engine: PlayerEngine,
    host: PlayerHost,
    settingsSheet: SettingsSheet?,
    onSettings: (SettingsSheet) -> Unit,
    onCloseSettings: () -> Unit,
    onFlash: (String) -> Unit,
    zoomMode: String,
    onZoom: (String) -> Unit,
) {
    val state by engine.state.collectAsState()
    val settings = com.arcane.core.store.Settings.current

    Box(Modifier.fillMaxSize()) {
        if (settingsSheet != null) {
            // dim behind sheets
            Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable { onCloseSettings() })
            SettingsSheets(
                engine = engine,
                sheet = settingsSheet,
                onSheet = onSettings,
                onClose = onCloseSettings,
                settings = settings,
                zoomMode = zoomMode,
                onZoom = onZoom,
            )
        } else {
            // top gradient + bar
            Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent)))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "✕",
                            color = Color.White, fontSize = 20.sp,
                            modifier = Modifier.clickable { host.onBack() }.padding(12.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                host.title(),
                                color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            Text(
                                "${host.episodeLabel()}  •  ${host.serverLabel()}",
                                color = Color(0xCCFFFFFF), fontSize = 12.sp,
                                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                        if (com.arcane.player.isPipSupported() && com.arcane.core.store.Settings.current.pipEnabled) {
                            Text(
                                "⧉", color = Color.White, fontSize = 18.sp,
                                modifier = Modifier.clickable {
                                    com.arcane.player.tryEnterPip()
                                    host.onPipEntered()
                                }.padding(12.dp),
                            )
                        }
                        Text(
                            "⚙", color = Color.White, fontSize = 18.sp,
                            modifier = Modifier.clickable { onSettings(SettingsSheet.Main) }.padding(12.dp),
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                // center transport (visible when paused or briefly)
                if (!state.playing && !state.buffering) {
                    Row(
                        Modifier.align(Alignment.CenterHorizontally),
                        horizontalArrangement = Arrangement.spacedBy(40.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (host.hasPrev()) {
                            Text(
                                "⏮", color = Color.White, fontSize = 26.sp,
                                modifier = Modifier.clickable { host.onPrevEpisode(); onFlash("Previous episode") }.padding(8.dp),
                            )
                        }
                        Box(
                            Modifier.size(64.dp).background(Color(0x66000000), CircleShape).clickable {
                                engine.play()
                                onFlash("Play")
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("▶", color = Color.White, fontSize = 26.sp)
                        }
                        if (host.hasNext()) {
                            Text(
                                "⏭", color = Color.White, fontSize = 26.sp,
                                modifier = Modifier.clickable { host.onNextEpisode(); onFlash("Next episode") }.padding(8.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }

                // bottom gradient + seek bar row
                Box(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000))))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Column {
                        SeekBarRow(engine, state)
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("SPEED ${state.speed}×", color = Color(0xCCFFFFFF), fontSize = 11.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable { onSettings(SettingsSheet.Speed) }.padding(6.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("QUALITY ${state.quality.uppercase()}", color = Color(0xCCFFFFFF), fontSize = 11.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable { onSettings(SettingsSheet.Quality) }.padding(6.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("CC ${state.selectedSubtitle.uppercase().take(3)}", color = Color(0xCCFFFFFF), fontSize = 11.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable { onSettings(SettingsSheet.Subtitles) }.padding(6.dp))
                            Spacer(Modifier.weight(1f))
                            Text("SERVERS", color = Color(0xCCFFFFFF), fontSize = 11.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable { host.onServersClicked() }.padding(6.dp))
                            if (state.loop) {
                                Text("LOOP", color = YTRed, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(6.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeekBarRow(engine: PlayerEngine, state: PlayerState) {
    var dragging by remember { mutableStateOf(false) }
    var dragPos by remember { mutableStateOf(0f) }
    var barWidth by remember { mutableStateOf(1f) }
    val scope = rememberCoroutineScope()

    Column {
        Box(
            Modifier.fillMaxWidth().height(30.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.fillMaxWidth().height(3.dp)
                    .background(Color(0x55FFFFFF), RoundedCornerShape(2.dp)),
            ) {
                // buffered
                val bufferedFrac = if (state.durationMs > 0) state.bufferedMs.toFloat() / state.durationMs else 0f
                Box(
                    Modifier.fillMaxHeight().fillMaxWidth(bufferedFrac.coerceIn(0f, 1f))
                        .background(Color(0xAAFFFFFF)),
                )
                // played + thumb
                val playedFrac = if (dragging) dragPos / barWidth else if (state.durationMs > 0) state.positionMs.toFloat() / state.durationMs else 0f
                Box(
                    Modifier.fillMaxHeight().fillMaxWidth(playedFrac.coerceIn(0f, 1f)).background(YTRed),
                )
                Box(
                    Modifier.offset(x = (barWidth * playedFrac.coerceIn(0f, 1f)).dp - 7.dp)
                        .size(14.dp).background(if (dragging) YTRed else Color.White, CircleShape),
                )
            }
            // drag surface
            Box(
                Modifier.fillMaxWidth().height(30.dp)
                    .pointerInput(state.durationMs) {
                        detectDragGestures(
                            onDragStart = { off ->
                                dragging = true
                                barWidth = size.width.toFloat()
                                dragPos = off.x
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                dragPos = change.position.x.coerceIn(0f, size.width.toFloat())
                            },
                            onDragEnd = {
                                val frac = (dragPos / barWidth.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                engine.seekTo((frac * state.durationMs).toLong())
                                dragging = false
                            },
                            onDragCancel = { dragging = false },
                        )
                    }
                    .pointerInput(state.durationMs) {
                        detectTapGestures { off ->
                            val frac = (off.x / size.width).coerceIn(0f, 1f)
                            engine.seekTo((frac * state.durationMs).toLong())
                        }
                    },
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                formatTime(if (dragging) ((dragPos / barWidth.coerceAtLeast(1f)).coerceIn(0f, 1f) * state.durationMs).toLong() else state.positionMs),
                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            )
            Text("  /  ", color = Color(0x88FFFFFF), fontSize = 12.sp)
            Text(formatTime(state.durationMs), color = Color(0xCCFFFFFF), fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(
                "⤢", color = Color.White, fontSize = 19.sp,
                modifier = Modifier
                    .clickable {
                        com.arcane.player.enterImmersiveFullscreen()
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun SettingsSheets(
    engine: PlayerEngine,
    sheet: SettingsSheet,
    onSheet: (SettingsSheet) -> Unit,
    onClose: () -> Unit,
    settings: com.arcane.core.store.AppSettings,
    zoomMode: String,
    onZoom: (String) -> Unit,
) {
    val state by engine.state.collectAsState()
    Surface(
        color = Color(0xF2212121),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            when (sheet) {
                SettingsSheet.Main -> {
                    SheetRow("QUALITY", state.quality.uppercase()) { onSheet(SettingsSheet.Quality) }
                    SheetRow("SPEED", "${state.speed}×") { onSheet(SettingsSheet.Speed) }
                    SheetRow("SUBTITLES", if (state.selectedSubtitle == "off") "Off" else state.selectedSubtitle) { onSheet(SettingsSheet.Subtitles) }
                    SheetRow("LOOP", if (state.loop) "On" else "Off") { engine.setLoop(!state.loop) }
                    SheetRow("ZOOM", zoomMode.uppercase()) {
                        onZoom(if (zoomMode == "fit") "fill" else if (zoomMode == "fill") "zoom" else "fit")
                    }
                    SheetRow("AUTOPLAY NEXT", if (settings.autoplayNext) "On" else "Off") {
                        com.arcane.core.store.Settings.update { it.copy(autoplayNext = !it.autoplayNext) }
                    }
                }
                SettingsSheet.Quality -> {
                    SheetHeader("Quality") { onSheet(SettingsSheet.Main) }
                    state.qualities.forEach { q ->
                        SheetCheck(q, state.quality == q) { engine.setQuality(q); onClose() }
                    }
                }
                SettingsSheet.Speed -> {
                    SheetHeader("Playback speed") { onSheet(SettingsSheet.Main) }
                    listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { sp ->
                        SheetCheck(if (sp == 1f) "Normal" else "${sp}×", state.speed == sp) { engine.setSpeed(sp); onClose() }
                    }
                }
                SettingsSheet.Subtitles -> {
                    SheetHeader("Subtitles") { onSheet(SettingsSheet.Main) }
                    if (state.subtitleTracks.isEmpty()) {
                        Text("No subtitle tracks on this server", color = YTTextSecondary, fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                    }
                    SheetCheck("Off", state.selectedSubtitle == "off") { engine.selectSubtitle("off"); onClose() }
                    state.subtitleTracks.filter { it != "off" }.forEach { label ->
                        SheetCheck(label, state.selectedSubtitle == label) { engine.selectSubtitle(label); onClose() }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
        Text("‹", color = Color.White, fontSize = 22.sp, modifier = Modifier.clickable { onBack() }.padding(10.dp))
        Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SheetRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        Text(value, color = YTTextSecondary, fontSize = 13.sp)
    }
}

@Composable
private fun SheetCheck(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (selected) "✓" else " ", color = YTRed, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(28.dp))
        Text(label, color = if (selected) Color.White else Color(0xCCFFFFFF), fontSize = 14.sp, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal)
    }
}
