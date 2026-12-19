package com.arcane.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.core.store.nowMs
import com.arcane.player.ui.YouTubeDims
import com.arcane.player.ui.YouTubeRed
import com.arcane.player.ui.YouTubeRoboto
import com.arcane.player.ui.YouTubeText
import com.arcane.player.ui.YouTubeText2
import com.arcane.player.ui.YouTubeTrack
import com.arcane.player.ui.YouTubeTrackBg

/**
 * YouTubeProgressBar — the rebuilt player's seekbar (rebuild spec:
 * `player/YouTubeProgressBar.kt`). The exact official numbers:
 *  · Normal height 3dp · touch/scrub height 5dp
 *  · Fill #FF0000 · buffered rgba(255,255,255,0.3) · track rgba(255,255,255,0.2)
 *  · Thumb: 12dp white circle, visible ONLY while scrubbing
 *  · Chapter markers: small white dots at chapter timestamps
 *  · Scrubbing: pointer events throttled to ~1 frame
 *  · Time labels: "0:00" left (white) · " / -12:34" gray tail, 12sp
 *  · Accessibility: slider role + current value announced
 */

@Composable
fun PlayerTimeBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    shown: Boolean,
    chapterStarts: List<Float>,
    enabled: Boolean,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    var scrubbing by remember { mutableStateOf(false) }
    var scrubFrac by remember { mutableFloatStateOf(0f) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var lastSeekAt by remember { mutableStateOf(0L) }
    var touched by remember { mutableStateOf(false) }

    // the bar animates 3dp → 5dp while touched/scrubbed (spec)
    val barHeight = if (touched || scrubbing) YouTubeDims.progressActive else YouTubeDims.progressNormal
    val frac = if (scrubbing) scrubFrac else {
        if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    }
    val bufferedFrac = if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    // scrub haptic tick (accessibility spec: haptic on seek)
    LaunchedEffect(scrubbing) { if (scrubbing) playerHaptic() }

    Column(modifier.fillMaxWidth().alpha(if (shown) 1f else 0f)) {
        if (!compact) {
            // two-tone timestamps — "0:00" white · " / total" gray (12sp spec)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    formatTime(positionMs),
                    color = YouTubeText,
                    fontSize = 12.sp,
                    fontFamily = YouTubeRoboto,
                )
                if (durationMs > 0) {
                    Text(
                        " / ${formatTime(durationMs)}",
                        color = YouTubeText2,
                        fontSize = 12.sp,
                        fontFamily = YouTubeRoboto,
                    )
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (compact) 24.dp else 26.dp)
                .onSizeChanged { canvasSize = it }
                .semantics {
                    // slider semantics: ProgressBarRangeInfo carries aria-valuenow
                    progressBarRangeInfo = ProgressBarRangeInfo(frac, 0f..1f)
                    contentDescription =
                        if (durationMs > 0) "Seekbar ${positionMs / 1000} of ${durationMs / 1000} seconds"
                        else "Seekbar"
                }
                .pointerInput(enabled, durationMs) {
                    if (!enabled || durationMs <= 0) return@pointerInput
                    detectTapGestures(
                        onPress = {
                            touched = true
                            runCatching { awaitRelease() }
                            touched = false
                        },
                        onTap = { pos ->
                            val f = (pos.x / canvasSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            onSeek(f)
                        },
                    )
                }
                .pointerInput(enabled, durationMs) {
                    if (!enabled || durationMs <= 0) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { pos ->
                            scrubbing = true
                            scrubFrac = (pos.x / canvasSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            onSeek(scrubFrac)
                            scrubbing = false
                        },
                        onDragCancel = { scrubbing = false },
                    ) { change, _ ->
                        val f = (change.position.x / canvasSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        scrubFrac = f
                        // throttle live preview seeks to ~1 rAF (spec)
                        val now = nowMs()
                        if (now - lastSeekAt > 16) {
                            lastSeekAt = now
                            onSeek(f)
                        }
                        change.consume()
                    }
                },
        ) {
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .align(Alignment.CenterStart),
            ) {
                val w = size.width
                val h = size.height
                val y = h / 2f
                // track (unplayed) — rgba(255,255,255,0.2)
                drawLine(
                    YouTubeTrackBg,
                    Offset(0f, y),
                    Offset(w, y),
                    strokeWidth = h,
                    cap = StrokeCap.Round,
                )
                // buffered — rgba(255,255,255,0.3)
                if (bufferedFrac > frac) {
                    drawLine(
                        YouTubeTrack,
                        Offset(0f, y),
                        Offset(w * bufferedFrac, y),
                        strokeWidth = h,
                        cap = StrokeCap.Round,
                    )
                }
                // watched fill — #FF0000 (spec)
                if (frac > 0f) {
                    drawLine(
                        YouTubeRed,
                        Offset(0f, y),
                        Offset(w * frac, y),
                        strokeWidth = h,
                        cap = StrokeCap.Round,
                    )
                }
                // chapter markers — small white dots (spec)
                for (c in chapterStarts) {
                    drawCircle(
                        Color.White.copy(alpha = 0.95f),
                        radius = 2.dp.toPx() / 2f,
                        center = Offset(w * c.coerceIn(0f, 1f), y),
                    )
                }
            }
            // thumb — 12dp white circle, scrubbing only (spec)
            if (scrubbing || touched) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .offset {
                            val w = canvasSize.width.coerceAtLeast(1)
                            val thumbHalf = YouTubeDims.progressThumb.toPx() / 2f
                            IntOffset(((w * frac) - thumbHalf).toInt(), 0)
                        }
                        .size(YouTubeDims.progressThumb)
                        .clip(CircleShape)
                        .background(Color.White),
                )
            }
        }
    }
}
