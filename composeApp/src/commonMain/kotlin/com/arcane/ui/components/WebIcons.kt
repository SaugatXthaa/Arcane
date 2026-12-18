package com.arcane.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Web icon set — lucide icon shapes (24×24 grid, stroke 2, round caps/joins)
 * drawn with Canvas primitives. Names mirror the lucide-react imports used
 * by the web app so ported screens keep their icon vocabulary.
 *
 * SIZING CONTRACT (was the "tiny icons app-wide" bug): the glyph is authored
 * on the lucide 24-unit grid, so the canvas is sized to `size` and the glyph
 * is scaled from 24 units into that box (scale = sizePx / 24). The stroke
 * width is given in lucide units and scales with the glyph, exactly like
 * lucide-react renders <Icon size={22} strokeWidth={2}>.
 */
@Composable
fun WebIcon(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    color: Color = Color.White,
    strokeWidth: Dp = 2.dp,
    filled: Boolean = false,
) {
    Canvas(modifier = modifier.size(size)) {
        val box = this.size.minDimension
        if (box <= 0f) return@Canvas
        val s = box / 24f
        scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
            // stroke in lucide units — after the scale it renders at
            // strokeWidth * size/24 on screen (lucide-react parity)
            val sw = strokeWidth.value
            val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            draw(name, color, sw, stroke, filled)
        }
    }
}

private fun DrawScope.draw(name: String, color: Color, sw: Float, stroke: Stroke, filled: Boolean) {
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
        drawLine(color, Offset(x1, y1), Offset(x2, y2), strokeWidth = sw, cap = StrokeCap.Round)
    }
    fun circle(cx: Float, cy: Float, r: Float, fill: Boolean = false) {
        if (fill) drawCircle(color, r, Offset(cx, cy))
        else drawCircle(color, r, Offset(cx, cy), style = stroke)
    }
    fun path(builder: Path.() -> Unit, close: Boolean = false) {
        val p = Path().apply(builder)
        if (close) p.close()
        if (filled) drawPath(p, color) else drawPath(p, color, style = stroke)
    }
    fun arc(cx: Float, cy: Float, r: Float, startDeg: Float, sweepDeg: Float) {
        val p = Path()
        p.arcTo(
            rect = androidx.compose.ui.geometry.Rect(cx - r, cy - r, cx + r, cy + r),
            startAngleDegrees = startDeg,
            sweepAngleDegrees = sweepDeg,
            forceMoveTo = true,
        )
        drawPath(p, color, style = stroke)
    }

    // THE created player's YouTube-accurate set first (exact Material path
    // data ported from the reference icons.tsx — the icons the player was
    // designed with); then the Icons.fig library, then the lucide fallback.
    if (hasYtPlayerIcon(name)) {
        drawYtPlayerGlyph(name, color, on = filled)
        return
    }
    YtFigIcons.lookup(name)?.let { fig ->
        drawFigGlyph(fig, color, 1f)
        return
    }

    when (name) {
        "search" -> {
            circle(11f, 11f, 8f)
            line(21f, 21f, 16.65f, 16.65f)
        }
        "mic" -> {
            path({ moveTo(12f, 2f); cubicTo(9.2f, 2f, 7f, 4.2f, 7f, 7f); lineTo(7f, 11f)
                cubicTo(7f, 13.8f, 9.2f, 16f, 12f, 16f); cubicTo(14.8f, 16f, 17f, 13.8f, 17f, 11f)
                lineTo(17f, 7f); cubicTo(17f, 4.2f, 14.8f, 2f, 12f, 2f) }, close = true)
            line(12f, 16f, 12f, 22f)
            line(8f, 22f, 16f, 22f)
        }
        "bell" -> {
            path({
                moveTo(18f, 8f); cubicTo(18f, 4.7f, 15.3f, 2f, 12f, 2f); cubicTo(8.7f, 2f, 6f, 4.7f, 6f, 8f)
                cubicTo(6f, 15f, 3f, 17f, 3f, 17f); lineTo(21f, 17f)
                cubicTo(21f, 17f, 18f, 15f, 18f, 8f)
            }, close = true)
            path({ moveTo(13.7f, 21f); cubicTo(13.5f, 21.6f, 12.8f, 22f, 12f, 22f); cubicTo(11.2f, 22f, 10.5f, 21.6f, 10.3f, 21f) })
        }
        "house" -> {
            path({ moveTo(3f, 10f); lineTo(12f, 3f); lineTo(21f, 10f); lineTo(21f, 20f)
                cubicTo(21f, 20.5f, 20.5f, 21f, 20f, 21f); lineTo(4f, 21f)
                cubicTo(3.5f, 21f, 3f, 20.5f, 3f, 20f); close() })
            line(9.5f, 21f, 9.5f, 14.5f)
            line(14.5f, 21f, 14.5f, 14.5f)
        }
        "book-open" -> {
            path({ moveTo(2f, 4f); cubicTo(2f, 3.4f, 2.4f, 3f, 3f, 3f); lineTo(9f, 3f)
                cubicTo(10.7f, 3f, 12f, 4.3f, 12f, 6f); cubicTo(12f, 4.3f, 13.3f, 3f, 15f, 3f)
                lineTo(21f, 3f); cubicTo(21.6f, 3f, 22f, 3.4f, 22f, 4f); lineTo(22f, 18f)
                cubicTo(22f, 18.6f, 21.6f, 19f, 21f, 19f); lineTo(15f, 19f)
                cubicTo(13.3f, 19f, 12f, 20.3f, 12f, 22f); cubicTo(12f, 20.3f, 10.7f, 19f, 9f, 19f)
                lineTo(3f, 19f); cubicTo(2.4f, 19f, 2f, 18.6f, 2f, 18f); close() })
            line(12f, 6f, 12f, 22f)
        }
        "calendar" -> {
            path({ moveTo(5f, 4f); lineTo(19f, 4f); cubicTo(20.1f, 4f, 21f, 4.9f, 21f, 6f)
                lineTo(21f, 20f); cubicTo(21f, 21.1f, 20.1f, 22f, 19f, 22f); lineTo(5f, 22f)
                cubicTo(3.9f, 22f, 3f, 21.1f, 3f, 20f); lineTo(3f, 6f)
                cubicTo(3f, 4.9f, 3.9f, 4f, 5f, 4f) }, close = true)
            line(16f, 2f, 16f, 6f)
            line(8f, 2f, 8f, 6f)
            line(3f, 10f, 21f, 10f)
        }
        "list-video" -> {
            line(21f, 14f, 12f, 14f)
            line(21f, 18f, 12f, 18f)
            line(21f, 6f, 14f, 6f)
            path({ moveTo(3f, 5f); lineTo(9f, 9f); lineTo(3f, 13f); close() })
        }
        "download" -> {
            path({ moveTo(21f, 15f); lineTo(21f, 19f); cubicTo(21f, 20.1f, 20.1f, 21f, 19f, 21f)
                lineTo(5f, 21f); cubicTo(3.9f, 21f, 3f, 20.1f, 3f, 19f); lineTo(3f, 15f) })
            line(12f, 3f, 12f, 15f)
            line(7f, 10f, 12f, 15f)
            line(17f, 10f, 12f, 15f)
        }
        "user-round" -> {
            circle(12f, 8f, 5f)
            path({ moveTo(20f, 21f); cubicTo(20f, 16.6f, 16.4f, 13f, 12f, 13f); cubicTo(7.6f, 13f, 4f, 16.6f, 4f, 21f) })
        }
        "chevron-right" -> {
            path({ moveTo(9f, 18f); lineTo(15f, 12f); lineTo(9f, 6f) })
        }
        "chevron-left" -> {
            path({ moveTo(15f, 18f); lineTo(9f, 12f); lineTo(15f, 6f) })
        }
        "chevron-up" -> {
            path({ moveTo(18f, 15f); lineTo(12f, 9f); lineTo(6f, 15f) })
        }
        "chevron-down" -> {
            path({ moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) })
        }
        "x" -> {
            line(18f, 6f, 6f, 18f)
            line(6f, 6f, 18f, 18f)
        }
        "arrow-left" -> {
            line(19f, 12f, 5f, 12f)
            line(12f, 19f, 5f, 12f)
            line(5f, 12f, 12f, 5f)
        }
        "arrow-up-left" -> {
            line(17f, 17f, 7f, 7f)
            line(7f, 15f, 7f, 7f)
            line(7f, 7f, 15f, 7f)
        }
        "arrow-up" -> {
            line(12f, 19f, 12f, 5f)
            line(5f, 12f, 12f, 5f)
            line(12f, 5f, 19f, 12f)
        }
        "arrow-down" -> {
            line(12f, 5f, 12f, 19f)
            line(19f, 12f, 12f, 19f)
            line(12f, 19f, 5f, 12f)
        }
        "thumbs-up" -> {
            path({ moveTo(7f, 10f); lineTo(12f, 3f); cubicTo(13.1f, 3f, 14f, 3.9f, 14f, 5f); lineTo(14f, 9f)
                lineTo(19f, 9f); cubicTo(20.1f, 9f, 21f, 9.9f, 21f, 11f); cubicTo(21f, 11.3f, 20.9f, 11.5f, 20.9f, 11.7f)
                lineTo(19f, 19f); cubicTo(18.8f, 20.1f, 17.8f, 21f, 16.7f, 21f); lineTo(5f, 21f)
                cubicTo(3.9f, 21f, 3f, 20.1f, 3f, 19f); lineTo(3f, 12f)
                cubicTo(3f, 10.9f, 3.9f, 10f, 5f, 10f); close() })
            line(7f, 10f, 7f, 21f)
        }
        "thumbs-down" -> {
            path({ moveTo(17f, 14f); lineTo(12f, 21f); cubicTo(10.9f, 21f, 10f, 20.1f, 10f, 19f); lineTo(10f, 15f)
                lineTo(5f, 15f); cubicTo(3.9f, 15f, 3f, 14.1f, 3f, 13f); cubicTo(3f, 12.7f, 3.1f, 12.5f, 3.1f, 12.3f)
                lineTo(5f, 5f); cubicTo(5.2f, 3.9f, 6.2f, 3f, 7.3f, 3f); lineTo(19f, 3f)
                cubicTo(20.1f, 3f, 21f, 3.9f, 21f, 5f); lineTo(21f, 12f)
                cubicTo(21f, 13.1f, 20.1f, 14f, 19f, 14f); close() })
            line(17f, 14f, 17f, 3f)
        }
        "share-2" -> {
            circle(18f, 5f, 3f)
            circle(6f, 12f, 3f)
            circle(18f, 19f, 3f)
            line(8.6f, 10.5f, 15.4f, 6.5f)
            line(8.6f, 13.5f, 15.4f, 17.5f)
        }
        "message-square-text" -> {
            path({ moveTo(21f, 15f); cubicTo(21f, 16.1f, 20.1f, 17f, 19f, 17f); lineTo(7f, 17f)
                lineTo(3f, 21f); lineTo(3f, 5f); cubicTo(3f, 3.9f, 3.9f, 3f, 5f, 3f); lineTo(19f, 3f)
                cubicTo(20.1f, 3f, 21f, 3.9f, 21f, 5f); close() })
            line(7f, 8f, 17f, 8f)
            line(7f, 12f, 14f, 12f)
        }
        "more-vertical" -> {
            circle(12f, 5f, 1.6f, fill = true)
            circle(12f, 12f, 1.6f, fill = true)
            circle(12f, 19f, 1.6f, fill = true)
        }
        "headphones" -> {
            // lucide headphones: arc band + two ear cups
            path({ moveTo(3f, 14f); cubicTo(3f, 8.5f, 7f, 4f, 12f, 4f); cubicTo(17f, 4f, 21f, 8.5f, 21f, 14f) })
            path({ moveTo(3f, 14f); lineTo(3f, 18f); cubicTo(3f, 19.1f, 3.9f, 20f, 5f, 20f); lineTo(6f, 20f); cubicTo(7.1f, 20f, 8f, 19.1f, 8f, 18f); lineTo(8f, 15f); cubicTo(8f, 13.9f, 7.1f, 13f, 6f, 13f); lineTo(3f, 13f); close() })
            path({ moveTo(21f, 14f); lineTo(21f, 18f); cubicTo(21f, 19.1f, 20.1f, 20f, 19f, 20f); lineTo(18f, 20f); cubicTo(16.9f, 20f, 16f, 19.1f, 16f, 18f); lineTo(16f, 15f); cubicTo(16f, 13.9f, 16.9f, 13f, 18f, 13f); lineTo(21f, 13f); close() })
        }
        // ---- ytplayer reference player glyphs (exact SVG geometry from the
        //      preview's icons.tsx — stroke 2, round caps/joins) ----
        "cast" -> {
            // IcCast: rounded screen + cast dot + two wave arcs bottom-left
            path({
                moveTo(4.6f, 4.6f)
                lineTo(19.4f, 4.6f)
                quadraticBezierTo(21.4f, 4.6f, 21.4f, 6.6f)
                lineTo(21.4f, 17.4f)
                quadraticBezierTo(21.4f, 19.4f, 19.4f, 19.4f)
                lineTo(4.6f, 19.4f)
                quadraticBezierTo(2.6f, 19.4f, 2.6f, 17.4f)
                lineTo(2.6f, 6.6f)
                quadraticBezierTo(2.6f, 4.6f, 4.6f, 4.6f)
                close()
            })
            circle(4.9f, 18.6f, 1.15f, fill = true)
            arc(3.5f, 18.6f, 3.7f, 270f, 90f)
            arc(3.5f, 18.6f, 7.2f, 270f, 90f)
        }
        "full-screen-expand" -> {
            // IcFullscreen: two diagonal arrows pointing OUT on the
            // top-left / bottom-right diagonal
            line(10.5f, 10.5f, 4f, 4f)
            line(4f, 9f, 4f, 4f); line(4f, 4f, 9f, 4f)
            line(13.5f, 13.5f, 20f, 20f)
            line(20f, 15f, 20f, 20f); line(20f, 20f, 15f, 20f)
        }
        "full-screen-exit" -> {
            // IcFullscreenExit: two diagonal arrows pointing INWARDS on the
            // same diagonal (YouTube fullscreen-exit)
            line(4f, 4f, 10.5f, 10.5f)
            line(10.5f, 5.5f, 10.5f, 10.5f); line(10.5f, 10.5f, 5.5f, 10.5f)
            line(20f, 20f, 13.5f, 13.5f)
            line(13.5f, 18.5f, 13.5f, 13.5f); line(13.5f, 13.5f, 18.5f, 13.5f)
        }
        "clip" -> {
            // IcClip: four-point sparkle (always filled like the reference)
            val sparkle = androidx.compose.ui.graphics.Path().apply {
                moveTo(12f, 2.6f)
                cubicTo(12.7f, 7.5f, 14.5f, 9.3f, 19.4f, 10f)
                cubicTo(14.5f, 10.7f, 12.7f, 12.5f, 12f, 17.4f)
                cubicTo(11.3f, 12.5f, 9.5f, 10.7f, 4.6f, 10f)
                cubicTo(9.5f, 9.3f, 11.3f, 7.5f, 12f, 2.6f)
                close()
            }
            drawPath(sparkle, color)
        }
        "arrow-up-down" -> {
            // lucide arrow-up-down
            path({ moveTo(21f, 3f); lineTo(21f, 9f); lineTo(15f, 9f) })
            path({ moveTo(21f, 9f); lineTo(15.5f, 3.5f) })
            path({ moveTo(3f, 21f); lineTo(3f, 15f); lineTo(9f, 15f) })
            path({ moveTo(3f, 15f); lineTo(8.5f, 20.5f) })
        }
        "layout-grid" -> {
            // lucide layout-grid: four rounded squares
            path({ moveTo(3f, 3f); lineTo(10f, 3f); lineTo(10f, 10f); lineTo(3f, 10f); close() })
            path({ moveTo(14f, 3f); lineTo(21f, 3f); lineTo(21f, 10f); lineTo(14f, 10f); close() })
            path({ moveTo(14f, 14f); lineTo(21f, 14f); lineTo(21f, 21f); lineTo(14f, 21f); close() })
            path({ moveTo(3f, 14f); lineTo(10f, 14f); lineTo(10f, 21f); lineTo(3f, 21f); close() })
        }
        "list-view" -> {
            // lucide list: bullet rows
            line(8f, 6f, 21f, 6f)
            line(8f, 12f, 21f, 12f)
            line(8f, 18f, 21f, 18f)
            circle(3.5f, 6f, 1f, fill = true)
            circle(3.5f, 12f, 1f, fill = true)
            circle(3.5f, 18f, 1f, fill = true)
        }
        "settings" -> {
            circle(12f, 12f, 3f)
            line(12f, 2f, 12f, 5f)
            line(12f, 19f, 12f, 22f)
            line(4.2f, 4.2f, 6.3f, 6.3f)
            line(17.7f, 17.7f, 19.8f, 19.8f)
            line(2f, 12f, 5f, 12f)
            line(19f, 12f, 22f, 12f)
            line(4.2f, 19.8f, 6.3f, 17.7f)
            line(17.7f, 6.3f, 19.8f, 4.2f)
        }
        "sliders-horizontal" -> {
            line(21f, 6f, 14f, 6f)
            line(10f, 6f, 3f, 6f)
            line(21f, 12f, 12f, 12f)
            line(8f, 12f, 3f, 12f)
            line(21f, 18f, 16f, 18f)
            line(12f, 18f, 3f, 18f)
            line(14f, 4f, 14f, 8f)
            line(8f, 10f, 8f, 14f)
            line(16f, 16f, 16f, 20f)
        }
        "maximize" -> {
            path({ moveTo(8f, 3f); lineTo(5f, 3f); cubicTo(3.9f, 3f, 3f, 3.9f, 3f, 5f); lineTo(3f, 8f) })
            path({ moveTo(21f, 8f); lineTo(21f, 5f); cubicTo(21f, 3.9f, 20.1f, 3f, 19f, 3f); lineTo(16f, 3f) })
            path({ moveTo(16f, 21f); lineTo(19f, 21f); cubicTo(20.1f, 21f, 21f, 20.1f, 21f, 19f); lineTo(21f, 16f) })
            path({ moveTo(3f, 16f); lineTo(3f, 19f); cubicTo(3f, 20.1f, 3.9f, 21f, 5f, 21f); lineTo(8f, 21f) })
        }
        "minimize" -> {
            line(4f, 14f, 10f, 14f)
            line(10f, 14f, 10f, 20f)
            line(20f, 10f, 14f, 10f)
            line(14f, 10f, 14f, 4f)
            line(14f, 10f, 21f, 3f)
            line(3f, 21f, 10f, 14f)
        }
        "pip" -> {
            path({ moveTo(21f, 9f); lineTo(21f, 5f); cubicTo(21f, 3.9f, 20.1f, 3f, 19f, 3f); lineTo(5f, 3f)
                cubicTo(3.9f, 3f, 3f, 3.9f, 3f, 5f); lineTo(3f, 15f); cubicTo(3f, 16.1f, 3.9f, 17f, 5f, 17f)
                lineTo(9f, 17f) })
            path({ moveTo(13f, 12f); lineTo(21f, 12f); cubicTo(21.6f, 12f, 22f, 12.4f, 22f, 13f); lineTo(22f, 19f)
                cubicTo(22f, 19.6f, 21.6f, 20f, 21f, 20f); lineTo(13f, 20f)
                cubicTo(12.4f, 20f, 12f, 19.6f, 12f, 19f); lineTo(12f, 13f)
                cubicTo(12f, 12.4f, 12.4f, 12f, 13f, 12f) }, close = true)
        }
        "play" -> {
            path({ moveTo(6f, 4.5f); lineTo(19f, 12f); lineTo(6f, 19.5f); close() })
        }
        "pause" -> {
            path({ moveTo(7f, 4f); lineTo(7f, 20f) })
            path({ moveTo(17f, 4f); lineTo(17f, 20f) })
        }
        "skip-forward" -> {
            path({ moveTo(5f, 5f); lineTo(15f, 12f); lineTo(5f, 19f); close() })
            line(19f, 5f, 19f, 19f)
        }
        "skip-back" -> {
            path({ moveTo(19f, 5f); lineTo(9f, 12f); lineTo(19f, 19f); close() })
            line(5f, 5f, 5f, 19f)
        }
        "lock" -> {
            path({ moveTo(7f, 11f); lineTo(7f, 8f); cubicTo(7f, 5.2f, 9.2f, 3f, 12f, 3f)
                cubicTo(14.8f, 3f, 17f, 5.2f, 17f, 8f); lineTo(17f, 11f) })
            path({ moveTo(5f, 11f); lineTo(19f, 11f); cubicTo(19.6f, 11f, 20f, 11.4f, 20f, 12f); lineTo(20f, 20f)
                cubicTo(20f, 20.6f, 19.6f, 21f, 19f, 21f); lineTo(5f, 21f)
                cubicTo(4.4f, 21f, 4f, 20.6f, 4f, 20f); lineTo(4f, 12f)
                cubicTo(4f, 11.4f, 4.4f, 11f, 5f, 11f) }, close = true)
        }
        "lock-open" -> {
            path({ moveTo(7f, 11f); lineTo(7f, 8f); cubicTo(7f, 5.2f, 9.2f, 3f, 12f, 3f)
                cubicTo(14.8f, 3f, 17f, 5.2f, 17f, 8f); lineTo(17f, 10f) })
            path({ moveTo(5f, 11f); lineTo(19f, 11f); cubicTo(19.6f, 11f, 20f, 11.4f, 20f, 12f); lineTo(20f, 20f)
                cubicTo(20f, 20.6f, 19.6f, 21f, 19f, 21f); lineTo(5f, 21f)
                cubicTo(4.4f, 21f, 4f, 20.6f, 4f, 20f); lineTo(4f, 12f)
                cubicTo(4f, 11.4f, 4.4f, 11f, 5f, 11f) }, close = true)
        }
        "moon" -> {
            path({ moveTo(21f, 12.8f); cubicTo(21f, 12.5f, 20.98f, 12.2f, 20.94f, 11.9f)
                cubicTo(20.1f, 13.1f, 18.7f, 13.9f, 17.1f, 13.9f)
                cubicTo(14.4f, 13.9f, 12.3f, 11.7f, 12.3f, 9f)
                cubicTo(12.3f, 7.4f, 13.1f, 6f, 14.3f, 5.2f)
                cubicTo(13.4f, 5.1f, 13f, 5f, 12f, 5f)
                cubicTo(8.1f, 5f, 5f, 8.1f, 5f, 12f)
                cubicTo(5f, 15.9f, 8.1f, 19f, 12f, 19f)
                cubicTo(15.9f, 19f, 21f, 16f, 21f, 12.8f) }, close = true)
        }
        "camera" -> {
            path({ moveTo(20f, 5f); lineTo(18.2f, 5f); lineTo(16.6f, 3f); lineTo(7.4f, 3f); lineTo(5.8f, 5f); lineTo(4f, 5f)
                cubicTo(2.9f, 5f, 2f, 5.9f, 2f, 7f); lineTo(2f, 19f)
                cubicTo(2f, 20.1f, 2.9f, 21f, 4f, 21f); lineTo(20f, 21f)
                cubicTo(21.1f, 21f, 22f, 20.1f, 22f, 19f); lineTo(22f, 7f)
                cubicTo(22f, 5.9f, 21.1f, 5f, 20f, 5f) }, close = true)
            circle(12f, 13f, 3.6f)
        }
        "bookmark" -> {
            path({ moveTo(6f, 3f); lineTo(18f, 3f); cubicTo(18.6f, 3f, 19f, 3.4f, 19f, 4f); lineTo(19f, 21f)
                lineTo(12f, 16f); lineTo(5f, 21f); lineTo(5f, 4f)
                cubicTo(5f, 3.4f, 5.4f, 3f, 6f, 3f) }, close = true)
        }
        "sun" -> {
            circle(12f, 12f, 4.2f)
            line(12f, 1.5f, 12f, 3.6f)
            line(12f, 20.4f, 12f, 22.5f)
            line(1.5f, 12f, 3.6f, 12f)
            line(20.4f, 12f, 22.5f, 12f)
            line(4.6f, 4.6f, 6.1f, 6.1f)
            line(17.9f, 17.9f, 19.4f, 19.4f)
            line(4.6f, 19.4f, 6.1f, 17.9f)
            line(17.9f, 6.1f, 19.4f, 4.6f)
        }
        "volume-2" -> {
            path({ moveTo(11f, 5f); lineTo(6f, 9f); lineTo(2f, 9f); lineTo(2f, 15f); lineTo(6f, 15f); lineTo(11f, 19f); close() })
            path({ moveTo(15.5f, 8.5f); cubicTo(17f, 10f, 17f, 14f, 15.5f, 15.5f) })
            path({ moveTo(18.5f, 5.5f); cubicTo(21.5f, 8.5f, 21.5f, 15.5f, 18.5f, 18.5f) })
        }
        "volume-1" -> {
            path({ moveTo(11f, 5f); lineTo(6f, 9f); lineTo(2f, 9f); lineTo(2f, 15f); lineTo(6f, 15f); lineTo(11f, 19f); close() })
            path({ moveTo(15.5f, 8.5f); cubicTo(17f, 10f, 17f, 14f, 15.5f, 15.5f) })
        }
        "volume-x" -> {
            path({ moveTo(11f, 5f); lineTo(6f, 9f); lineTo(2f, 9f); lineTo(2f, 15f); lineTo(6f, 15f); lineTo(11f, 19f); close() })
            line(22f, 9f, 16f, 15f)
            line(16f, 9f, 22f, 15f)
        }
        "subtitles" -> {
            path({ moveTo(3f, 5f); lineTo(21f, 5f); cubicTo(21.6f, 5f, 22f, 5.4f, 22f, 6f); lineTo(22f, 18f)
                cubicTo(22f, 18.6f, 21.6f, 19f, 21f, 19f); lineTo(3f, 19f)
                cubicTo(2.4f, 19f, 2f, 18.6f, 2f, 18f); lineTo(2f, 6f)
                cubicTo(2f, 5.4f, 2.4f, 5f, 3f, 5f) }, close = true)
            line(6f, 13f, 11f, 13f)
            line(13f, 13f, 18f, 13f)
            line(6f, 16f, 9f, 16f)
            line(11f, 16f, 18f, 16f)
        }
        "gauge" -> {
            path({ moveTo(12f, 14f); lineTo(15.5f, 8.5f) })
            circle(12f, 12f, 10f)
        }
        "antenna" -> {
            path({ moveTo(4f, 9f); cubicTo(4f, 9f, 7f, 12f, 12f, 12f); cubicTo(17f, 12f, 20f, 9f, 20f, 9f) })
            path({ moveTo(2f, 5f); cubicTo(2f, 5f, 6f, 9f, 12f, 9f); cubicTo(18f, 9f, 22f, 5f, 22f, 5f) })
            path({ moveTo(7f, 13.5f); cubicTo(7f, 13.5f, 9f, 15.5f, 12f, 15.5f); cubicTo(15f, 15.5f, 17f, 13.5f, 17f, 13.5f) })
            circle(12f, 20f, 2f)
        }
        "plus" -> {
            line(12f, 5f, 12f, 19f)
            line(5f, 12f, 19f, 12f)
        }
        "check" -> {
            path({ moveTo(20f, 6f); lineTo(9f, 17f); lineTo(4f, 12f) })
        }
        "trash-2" -> {
            path({ moveTo(3f, 6f); lineTo(21f, 6f) })
            path({ moveTo(19f, 6f); lineTo(19f, 20f); cubicTo(19f, 21.1f, 18.1f, 22f, 17f, 22f); lineTo(7f, 22f)
                cubicTo(5.9f, 22f, 5f, 21.1f, 5f, 20f); lineTo(5f, 6f) })
            path({ moveTo(8f, 6f); lineTo(8f, 4f); cubicTo(8f, 2.9f, 8.9f, 2f, 10f, 2f); lineTo(14f, 2f)
                cubicTo(15.1f, 2f, 16f, 2.9f, 16f, 4f); lineTo(16f, 6f) })
            line(10f, 11f, 10f, 17f)
            line(14f, 11f, 14f, 17f)
        }
        "clock" -> {
            circle(12f, 12f, 10f)
            path({ moveTo(12f, 6f); lineTo(12f, 12f); lineTo(16f, 14f) })
        }
        "rotate-cw" -> {
            path({ moveTo(21f, 12f); cubicTo(21f, 7f, 17f, 3f, 12f, 3f); cubicTo(7f, 3f, 3f, 7f, 3f, 12f)
                cubicTo(3f, 17f, 7f, 21f, 12f, 21f) })
            path({ moveTo(21f, 3f); lineTo(21f, 9f); lineTo(15f, 9f) })
        }
        "rotate-ccw" -> {
            path({ moveTo(3f, 12f); cubicTo(3f, 7f, 7f, 3f, 12f, 3f); cubicTo(17f, 3f, 21f, 7f, 21f, 12f)
                cubicTo(21f, 17f, 17f, 21f, 12f, 21f) })
            path({ moveTo(3f, 3f); lineTo(3f, 9f); lineTo(9f, 9f) })
        }
        "eye" -> {
            path({ moveTo(2f, 12f); cubicTo(4.4f, 6.7f, 8f, 4f, 12f, 4f); cubicTo(16f, 4f, 19.6f, 6.7f, 22f, 12f)
                cubicTo(19.6f, 17.3f, 16f, 20f, 12f, 20f); cubicTo(8f, 20f, 4.4f, 17.3f, 2f, 12f) }, close = true)
            circle(12f, 12f, 3f)
        }
        "eye-off" -> {
            path({ moveTo(9.9f, 5.3f); cubicTo(10.6f, 5.1f, 11.3f, 5f, 12f, 5f); cubicTo(16f, 5f, 19.6f, 7.7f, 22f, 12f)
                cubicTo(21.2f, 13.6f, 20.3f, 14.9f, 19.3f, 16.1f) })
            path({ moveTo(6.6f, 6.6f); cubicTo(4.5f, 8.1f, 2.9f, 9.8f, 2f, 12f); cubicTo(4.4f, 17.3f, 8f, 20f, 12f, 20f)
                cubicTo(13.6f, 20f, 15.1f, 19.5f, 16.5f, 18.5f) })
            line(9.9f, 9.9f, 14.1f, 14.1f)
            line(2f, 2f, 22f, 22f)
        }
        "flame" -> {
            path({
                moveTo(8.5f, 14.5f); cubicTo(8.5f, 16.5f, 10f, 18f, 12f, 18f); cubicTo(14f, 18f, 15.5f, 16.5f, 15.5f, 14.5f)
                cubicTo(15.5f, 12f, 12f, 10.5f, 12f, 7f)
                cubicTo(9f, 9.5f, 8.5f, 12.5f, 8.5f, 14.5f)
            }, close = true)
            path({ moveTo(12f, 22f); cubicTo(16.4f, 22f, 20f, 18.4f, 20f, 14f); cubicTo(20f, 8f, 15f, 4f, 12f, 2f)
                cubicTo(9f, 4f, 4f, 8f, 4f, 14f); cubicTo(4f, 18.4f, 7.6f, 22f, 12f, 22f) })
        }
        "globe" -> {
            circle(12f, 12f, 10f)
            line(2f, 12f, 22f, 12f)
            path({ moveTo(12f, 2f); cubicTo(9f, 5f, 9f, 19f, 12f, 22f); cubicTo(15f, 19f, 15f, 5f, 12f, 2f) })
        }
        "database" -> {
            path({ moveTo(12f, 8f); cubicTo(16.4f, 8f, 20f, 6.7f, 20f, 5f); cubicTo(20f, 3.3f, 16.4f, 2f, 12f, 2f)
                cubicTo(7.6f, 2f, 4f, 3.3f, 4f, 5f); cubicTo(4f, 6.7f, 7.6f, 8f, 12f, 8f) }, close = true)
            path({ moveTo(19.5f, 12f); cubicTo(19.5f, 13.7f, 16.1f, 15f, 12f, 15f); cubicTo(7.9f, 15f, 4.5f, 13.7f, 4.5f, 12f) })
            path({ moveTo(19.5f, 19f); cubicTo(19.5f, 20.7f, 16.1f, 22f, 12f, 22f); cubicTo(7.9f, 22f, 4.5f, 20.7f, 4.5f, 19f) })
            line(4.5f, 5f, 4.5f, 19f)
            line(19.5f, 5f, 19.5f, 19f)
        }
        "shield" -> {
            path({ moveTo(12f, 2f); lineTo(20f, 5f); lineTo(20f, 11f); cubicTo(20f, 16.5f, 16.8f, 20.7f, 12f, 22f)
                cubicTo(7.2f, 20.7f, 4f, 16.5f, 4f, 11f); lineTo(4f, 5f); close() })
        }
        "info" -> {
            circle(12f, 12f, 10f)
            line(12f, 16f, 12f, 12f)
            circle(12f, 8f, 0.9f, fill = true)
        }
        "test-tube" -> {
            path({ moveTo(14.5f, 2f); lineTo(20f, 7.5f); lineTo(7.5f, 20f); cubicTo(5.6f, 21.9f, 2.6f, 21.9f, 1.7f, 20f)
                cubicTo(0.2f, 18.5f, 0.6f, 16f, 2.5f, 14.1f); close() })
            line(15f, 9f, 9.5f, 14.5f)
        }
        "languages" -> {
            path({ moveTo(5f, 8f); lineTo(12f, 8f); lineTo(8.5f, 21f) })
            line(4f, 14f, 12f, 14f)
            path({ moveTo(15f, 3f); lineTo(17f, 3f); lineTo(21f, 21f) })
            path({ moveTo(14f, 15f); lineTo(21f, 15f) })
        }
        "history" -> {
            path({ moveTo(3f, 12f); cubicTo(3f, 7f, 7f, 3f, 12f, 3f); cubicTo(17f, 3f, 21f, 7f, 21f, 12f)
                cubicTo(21f, 17f, 17f, 21f, 12f, 21f); cubicTo(8.5f, 21f, 5.5f, 19f, 4f, 16f) })
            path({ moveTo(3f, 16f); lineTo(3f, 11f); lineTo(8f, 11f) })
            path({ moveTo(12f, 7f); lineTo(12f, 12f); lineTo(15.5f, 14f) })
        }
        "heart" -> {
            path({
                moveTo(12f, 20.5f); lineTo(4.7f, 13.2f); cubicTo(2.2f, 10.7f, 2.2f, 6.7f, 4.7f, 4.4f)
                cubicTo(7f, 2.2f, 10.5f, 2.5f, 12f, 5f); cubicTo(13.5f, 2.5f, 17f, 2.2f, 19.3f, 4.4f)
                cubicTo(21.8f, 6.7f, 21.8f, 10.7f, 19.3f, 13.2f); close()
            })
        }
        "library" -> {
            line(4f, 4f, 4f, 20f)
            path({ moveTo(8f, 4f); lineTo(8f, 20f) })
            path({ moveTo(12.5f, 4.5f); lineTo(17f, 20f) })
            path({ moveTo(17.5f, 4.5f); lineTo(21f, 16f) })
        }
        "sparkles" -> {
            path({ moveTo(12f, 3f); lineTo(13.9f, 8.6f); lineTo(19.5f, 10.5f); lineTo(13.9f, 12.4f); lineTo(12f, 18f)
                lineTo(10.1f, 12.4f); lineTo(4.5f, 10.5f); lineTo(10.1f, 8.6f); close() })
            path({ moveTo(19f, 17f); lineTo(19.7f, 19.3f); lineTo(22f, 20f); lineTo(19.7f, 20.7f); lineTo(19f, 23f)
                lineTo(18.3f, 20.7f); lineTo(16f, 20f); lineTo(18.3f, 19.3f); close() })
        }
        "file-json" -> {
            path({ moveTo(14f, 2f); lineTo(6f, 2f); cubicTo(4.9f, 2f, 4f, 2.9f, 4f, 4f); lineTo(4f, 20f)
                cubicTo(4f, 21.1f, 4.9f, 22f, 6f, 22f); lineTo(18f, 22f); cubicTo(19.1f, 22f, 20f, 21.1f, 20f, 20f)
                lineTo(20f, 8f); close() })
            path({ moveTo(14f, 2f); lineTo(14f, 8f); lineTo(20f, 8f) })
            line(10f, 12f, 10f, 13f)
            line(14f, 12f, 14f, 13f)
        }
        "refresh" -> {
            path({ moveTo(21f, 12f); cubicTo(21f, 7f, 17f, 3f, 12f, 3f); cubicTo(7f, 3f, 3f, 7f, 3f, 12f)
                cubicTo(3f, 17f, 7f, 21f, 12f, 21f) })
            path({ moveTo(21f, 3f); lineTo(21f, 9f); lineTo(15f, 9f) })
        }
        "tv" -> {
            path({ moveTo(3f, 7f); lineTo(21f, 7f); cubicTo(21.6f, 7f, 22f, 7.4f, 22f, 8f); lineTo(22f, 18f)
                cubicTo(22f, 18.6f, 21.6f, 19f, 21f, 19f); lineTo(3f, 19f)
                cubicTo(2.4f, 19f, 2f, 18.6f, 2f, 18f); lineTo(2f, 8f)
                cubicTo(2f, 7.4f, 2.4f, 7f, 3f, 7f) }, close = true)
            path({ moveTo(8f, 3f); lineTo(12f, 7f); lineTo(16f, 3f) })
        }
        "clapperboard" -> {
            line(4f, 11f, 4f, 19f)
            line(4f, 19f, 20f, 19f)
            line(20f, 19f, 20f, 11f)
            line(3f, 11f, 21f, 11f)
            line(4f, 11f, 6.5f, 4f)
            line(20f, 4f, 17.5f, 11f)
            line(8f, 8.5f, 8f, 4f)
            line(13f, 4f, 12.5f, 11f)
            path({ moveTo(4f, 4f); lineTo(20f, 4f) })
        }
        "monitor-play" -> {
            path({ moveTo(3f, 4f); lineTo(21f, 4f); cubicTo(21.6f, 4f, 22f, 4.4f, 22f, 5f); lineTo(22f, 14f)
                cubicTo(22f, 14.6f, 21.6f, 15f, 21f, 15f); lineTo(3f, 15f)
                cubicTo(2.4f, 15f, 2f, 14.6f, 2f, 14f); lineTo(2f, 5f)
                cubicTo(2f, 4.4f, 2.4f, 4f, 3f, 4f) }, close = true)
            path({ moveTo(10f, 7.5f); lineTo(15f, 9.5f); lineTo(10f, 11.5f); close() })
            line(8f, 21f, 16f, 21f)
            line(12f, 15f, 12f, 21f)
        }
        "wifi-off" -> {
            // lucide wifi-off — arcs + slashed diagonal
            path({ moveTo(2f, 8.8f); cubicTo(4.9f, 5.8f, 8.3f, 4.2f, 12f, 4.2f)
                cubicTo(15.7f, 4.2f, 19.1f, 5.8f, 22f, 8.8f) })
            path({ moveTo(5f, 12.5f); cubicTo(7f, 10.4f, 9.3f, 9.3f, 12f, 9.3f)
                cubicTo(14.7f, 9.3f, 17f, 10.4f, 19f, 12.5f) })
            path({ moveTo(8.5f, 16f); cubicTo(9.5f, 15f, 10.6f, 14.4f, 12f, 14.4f)
                cubicTo(13.4f, 14.4f, 14.5f, 15f, 15.5f, 16f) })
            circle(12f, 18.6f, 0.9f)
            line(2f, 2f, 22f, 22f)
        }
        else -> circle(12f, 12f, 8f)
    }
}
