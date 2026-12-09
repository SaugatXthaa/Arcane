package com.arcane.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * YouTube header/feed icons — drawn as vectors (no icon-font dependency).
 * Same geometry on Android and iOS, colored via parameter like the real
 * YouTube app (white on dark, #606060 on light).
 */

@Composable
fun YtSearchIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 23.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val stroke = w * 0.085f
        val r = w * 0.30f
        val cx = w * 0.42f
        val cy = w * 0.42f
        drawCircle(color = color, radius = r, center = Offset(cx, cy), style = Stroke(stroke))
        val inner = r * 0.74f
        drawLine(
            color = color,
            start = Offset(cx + inner, cy + inner),
            end = Offset(w * 0.88f, w * 0.88f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun YtMicIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 23.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.085f
        // capsule body
        val bodyW = w * 0.34f
        val bodyH = h * 0.40f
        drawRoundRect(
            color = color,
            topLeft = Offset(w / 2f - bodyW / 2f, h * 0.08f),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(bodyW / 2f, bodyW / 2f),
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
        // stand arc (bottom half)
        val r = w * 0.28f
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w / 2f - r, h * 0.36f),
            size = Size(r * 2f, r * 2f),
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
        // stem + base
        drawLine(color, Offset(w / 2f, h * 0.64f), Offset(w / 2f, h * 0.78f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * 0.30f, h * 0.86f), Offset(w * 0.70f, h * 0.86f), stroke, StrokeCap.Round)
    }
}

@Composable
fun YtBookmarkIcon(filled: Boolean, color: Color, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.09f
        val x0 = w * 0.26f
        val x1 = w * 0.74f
        val y0 = h * 0.14f
        val y1 = h * 0.88f
        val notch = h * 0.12f
        val p = Path().apply {
            moveTo(x0, y0)
            lineTo(x1, y0)
            lineTo(x1, y1)
            lineTo(w / 2f, y1 - notch)
            lineTo(x0, y1)
            close()
        }
        if (filled) drawPath(p, color) else drawPath(p, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun YtMoreIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        repeat(3) { i ->
            drawCircle(color = color, radius = w * 0.062f, center = Offset(w * (0.24f + 0.26f * i), this.size.height / 2f))
        }
    }
}

/** Small filled play triangle — logo mark and view-count glyph. */
@Composable
fun YtPlayGlyph(color: Color, modifier: Modifier = Modifier, size: Dp = 12.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val p = Path().apply {
            moveTo(w * 0.14f, h * 0.06f)
            lineTo(w * 0.94f, h * 0.5f)
            lineTo(w * 0.14f, h * 0.94f)
            close()
        }
        drawPath(p, color)
    }
}

/** Red rounded-square brand mark with a white play triangle (ARCANE logo). */
@Composable
fun YtLogoMark(accent: Color, modifier: Modifier = Modifier, width: Dp = 27.dp, height: Dp = 19.dp) {
    Canvas(modifier.size(width, height)) {
        val w = this.size.width
        val h = this.size.height
        val r = h * 0.30f
        drawRoundRect(color = accent, topLeft = Offset.Zero, size = Size(w, h), cornerRadius = CornerRadius(r, r))
        val tw = h * 0.52f
        val th = h * 0.56f
        val p = Path().apply {
            moveTo(w / 2f - tw * 0.42f, h / 2f - th / 2f)
            lineTo(w / 2f + tw * 0.58f, h / 2f)
            lineTo(w / 2f - tw * 0.42f, h / 2f + th / 2f)
            close()
        }
        drawPath(p, Color.White)
    }
}
