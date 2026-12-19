package com.arcane.player.gestures

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.player.DtapRipple
import com.arcane.player.ui.YouTubeRoboto
import com.arcane.player.ui.YouTubeSheetBg

/**
 * DoubleTapSeek — the rebuild spec's double-tap layer:
 *  · Double-tap LEFT half → seek -10s
 *  · Double-tap RIGHT half → seek +10s
 *  · YouTube-style feedback: a pulsing ripple arc on the tapped side with the
 *    "+10 / -10 seconds" label inside.
 */

/** Fire a double-tap seek — the engine seeks, the caller adds the ripple. */
fun doubleTapSeekTarget(forward: Boolean, positionMs: Long, durationMs: Long, stepMs: Long = 10_000L): Long {
    val target = positionMs + if (forward) stepMs else -stepMs
    val max = if (durationMs > 0) durationMs else Long.MAX_VALUE
    return target.coerceIn(0L, max)
}

/** Ripple label for the tapped side. */
fun doubleTapLabel(forward: Boolean, stepSec: Int = 10): String =
    if (forward) "+$stepSec seconds" else "-$stepSec seconds"

/** YouTube's double-tap seek feedback — ripple arcs + label on the tapped side. */
@Composable
fun DtapRippleView(forward: Boolean, seconds: Int, alpha: Float, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxSize()
            .padding(horizontal = if (forward) 24.dp else 0.dp),
        contentAlignment = if (forward) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(100.dp))
                .background(Color(0x66000000))
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(34.dp)) {
                scale(this.size.minDimension / 34f, pivot = Offset(center.x, center.y)) {
                    val stroke = Stroke(width = 3f, cap = StrokeCap.Round)
                    val arcColor = Color.White.copy(alpha = alpha)
                    if (forward) {
                        drawArc(
                            arcColor,
                            startAngle = -80f,
                            sweepAngle = 150f,
                            useCenter = false,
                            style = stroke,
                        )
                        drawArc(
                            arcColor.copy(alpha = alpha * 0.45f),
                            startAngle = 90f,
                            sweepAngle = 60f,
                            useCenter = false,
                            style = stroke,
                        )
                    } else {
                        drawArc(
                            arcColor,
                            startAngle = 50f,
                            sweepAngle = 150f,
                            useCenter = false,
                            style = stroke,
                        )
                        drawArc(
                            arcColor.copy(alpha = alpha * 0.45f),
                            startAngle = 210f,
                            sweepAngle = 60f,
                            useCenter = false,
                            style = stroke,
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                "${if (forward) "+" else "-"}${seconds.coerceAtLeast(1)} seconds",
                color = Color.White.copy(alpha = alpha),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = YouTubeRoboto,
            )
        }
    }
}

/** Build the ripple entry for the player's ripple list. */
fun newDtapRipple(forward: Boolean, stepSec: Int = 10, nowMs: Long): DtapRipple =
    DtapRipple(forward = forward, sec = stepSec, at = nowMs)
