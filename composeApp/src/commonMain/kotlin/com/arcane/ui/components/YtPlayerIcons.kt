package com.arcane.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * THE created player's icon set — a 1:1 Kotlin port of the ytplayer reference
 * (app/icons.tsx): YouTube-accurate glyphs on the 24dp grid, matching the
 * reference screenshots. Filled icons use the exact Material path data the
 * reference embeds; stroke icons keep YouTube's 1.8–2px rounded look.
 *
 * Names use the app's WebIcon vocabulary so every call site renders these
 * glyphs without edits. Resolution order: YtPlayerIcon first, then the
 * Icons.fig library (YtFigIcons), then the lucide fallback in WebIcons.kt.
 *
 * `on` drives two-state glyphs: the CC badge (filled badge when captions are
 * on, outlined badge when off).
 */

@Composable
fun YtPlayerIcon(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    color: Color = Color.White,
    on: Boolean = true,
) {
    Canvas(modifier = modifier.size(size)) {
        val box = this.size.minDimension
        if (box <= 0f) return@Canvas
        val s = box / 24f
        scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
            drawYtPlayerGlyph(name, color, on)
        }
    }
}

internal fun hasYtPlayerIcon(name: String): Boolean = when (name) {
    "chevron-down", "chevron-up", "chevron-left", "chevron-right",
    "arrow-left", "arrow-right", "arrow-up", "arrow-up-down", "x", "dots-menu",
    "settings", "play", "pause", "previous", "next",
    "full-screen", "full-screen-exit", "pip", "cc",
    "sliders-horizontal", "play-2", "audio",
    "lock", "lock-open", "headphones", "repeat", "moon", "clock",
    "camera", "sun", "volume-2", "volume-x", "refresh", "check",
    "cast", "share", "thumbs-up", "thumb-up", "thumbs-down", "thumb-down",
    "premium", "on-the-go", "wifi", "battery",
    "download", "bell", "mic", "globe", "book-open", "history",
    "library", "search", "double-chevron-right", "autoplay-pill", "plus", "info",
    "house", "home", "calendar", "user", "user-round", "eye", "eye-off",
    "wifi-off", "sparkles", "more-vertical", "filter", "delete", "copy",
    "link", "grid", "bookmark", "comments", "account", "report",
    -> true
    else -> false
}

/** Shared SVG path-data parser bridge (M/L/C/Q/Z on the 24 grid) so other
 *  files can render reference path data without reaching into the internal
 *  parser object. */
fun parseSvgPath(d: String, path: Path) {
    SvgPathParser.parseInto(d, path)
}

/** CC letters — used by both badge states. */
private const val CC_LETTERS =
    "M 11 10.5 L 9.7 10.5 L 9.7 10.2 L 8.1 10.2 L 8.1 13.8 L 9.7 13.8 L 9.7 13.5 L 11 13.5 L 11 14.6 " +
    "C 11 15.26 10.46 15.8 9.8 15.8 L 7.7 15.8 C 7.04 15.8 6.5 15.26 6.5 14.6 L 6.5 10.4 " +
    "C 6.5 9.74 7.04 9.2 7.7 9.2 L 9.8 9.2 C 10.46 9.2 11 9.74 11 10.4 L 11 10.5 Z " +
    "M 17.5 10.5 L 16.2 10.5 L 16.2 10.2 L 14.6 10.2 L 14.6 13.8 L 16.2 13.8 L 16.2 13.5 L 17.5 13.5 L 17.5 14.6 " +
    "C 17.5 15.26 16.96 15.8 16.3 15.8 L 14.2 15.8 C 13.54 15.8 13 15.26 13 14.6 L 13 10.4 " +
    "C 13 9.74 13.54 9.2 14.2 9.2 L 16.3 9.2 C 16.96 9.2 17.5 9.74 17.5 10.4 L 17.5 10.5 Z"

internal fun DrawScope.drawYtPlayerGlyph(name: String, color: Color, on: Boolean) {
    val stroke2 = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val stroke18 = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)

    fun fillPath(vararg segs: Pair<String, Int>) {
        for ((d, rule) in segs) {
            val p = Path()
            p.fillType = if (rule == 1) PathFillType.EvenOdd else PathFillType.NonZero
            SvgPathParser.parseInto(d, p)
            drawPath(p, color)
        }
    }
    fun strokePath(d: String, width: Stroke) {
        val p = Path()
        SvgPathParser.parseInto(d, p)
        drawPath(p, color, style = width)
    }
    fun parsedPath(d: String): Path = Path().apply { SvgPathParser.parseInto(d, this) }

    when (name) {
        /* ---- created player: IcChevronDown (Material keyboard_arrow_down) ---- */
        "chevron-down" -> fillPath("M 7.41 8.59 L 12 13.17 L 16.59 8.59 L 18 10 L 12 16 L 6 10 L 7.41 8.59 Z" to 0)
        "chevron-up" -> fillPath("M 7.41 15.41 L 12 10.83 L 16.59 15.41 L 18 14 L 12 8 L 6 14 L 7.41 15.41 Z" to 0)
        "chevron-left" -> fillPath("M 15.41 7.41 L 14 6 L 8 12 L 14 18 L 15.41 16.59 L 10.83 12 L 15.41 7.41 Z" to 0)
        "chevron-right" -> fillPath("M 10 6 L 8.59 7.41 L 13.17 12 L 8.59 16.59 L 10 18 L 16 12 L 10 6 Z" to 0)

        /* ---- created player: IcBack (Material arrow_back) ---- */
        "arrow-left" -> fillPath("M 20 11 L 7.83 11 L 13.42 5.41 L 12 4 L 4 12 L 12 20 L 13.41 18.59 L 7.83 13 L 20 13 L 20 11 Z" to 0)
        "arrow-right" -> fillPath("M 12 4 L 10.59 5.41 L 16.17 11 L 4 11 L 4 13 L 16.17 13 L 10.59 18.59 L 12 20 L 20 12 L 12 4 Z" to 0)
        "arrow-up" -> fillPath("M 4 12 L 5.41 13.41 L 11 7.83 L 11 20 L 13 20 L 13 7.83 L 18.58 13.41 L 20 12 L 12 4 L 4 12 Z" to 0)
        "arrow-up-down" -> fillPath(
            "M 16 17.01 L 16 10 L 14 10 L 14 17.01 L 11 17.01 L 15 21 L 19 17.01 L 16 17.01 Z" to 0,
            "M 9 3 L 5 6.99 L 8 6.99 L 8 14 L 10 14 L 10 6.99 L 13 6.99 L 9 3 Z" to 0,
        )

        /* ---- created player: IcClose (Material close) ---- */
        "x" -> fillPath("M 19 6.41 L 17.59 5 L 12 10.59 L 6.41 5 L 5 6.41 L 10.59 12 L 5 17.59 L 6.41 19 L 12 13.41 L 17.59 19 L 19 17.59 L 13.41 12 L 19 6.41 Z" to 0)

        /* ---- created player: IcMore (Material more_vert) ---- */
        "dots-menu" -> fillPath("M 12 8 C 13.1 8 14 7.1 14 6 C 14 4.9 13.1 4 12 4 C 10.9 4 10 4.9 10 6 C 10 7.1 10.9 8 12 8 Z M 12 10 C 10.9 10 10 10.9 10 12 C 10 13.1 10.9 14 12 14 C 13.1 14 14 13.1 14 12 C 14 10.9 13.1 10 12 10 Z M 12 16 C 10.9 16 10 16.9 10 18 C 10 19.1 10.9 20 12 20 C 13.1 20 14 19.1 14 18 C 14 16.9 13.1 16 12 16 Z" to 0)

        /* ---- created player: IcSettings (Material gear) ---- */
        "settings" -> fillPath("M 19.14 12.94 C 19.18 12.64 19.2 12.33 19.2 12 C 19.2 11.68 19.18 11.36 19.13 11.06 L 21.16 9.48 C 21.34 9.34 21.39 9.09 21.27 8.88 L 19.35 5.56 C 19.23 5.35 18.98 5.27 18.78 5.36 L 16.39 6.32 C 15.89 5.94 15.36 5.62 14.77 5.38 L 14.41 2.84 C 14.38 2.61 14.18 2.43 13.93 2.43 L 10.09 2.43 C 9.85 2.43 9.66 2.6 9.62 2.84 L 9.26 5.38 C 8.67 5.62 8.13 5.95 7.64 6.32 L 5.25 5.36 C 5.03 5.28 4.78 5.36 4.66 5.58 L 2.74 8.9 C 2.62 9.11 2.66 9.37 2.86 9.51 L 4.89 11.09 C 4.84 11.39 4.8 11.72 4.8 12 C 4.8 12.28 4.82 12.64 4.89 12.94 L 2.86 14.52 C 2.68 14.66 2.63 14.91 2.75 15.12 L 4.67 18.44 C 4.79 18.66 5.04 18.73 5.26 18.65 L 7.65 17.69 C 8.15 18.07 8.68 18.39 9.27 18.63 L 9.63 21.17 C 9.68 21.4 9.87 21.58 10.11 21.58 L 13.95 21.58 C 14.19 21.58 14.39 21.41 14.43 21.17 L 14.79 18.63 C 15.38 18.39 15.92 18.07 16.41 17.69 L 18.8 18.65 C 19.02 18.73 19.27 18.66 19.39 18.44 L 21.31 15.12 C 21.43 14.91 21.38 14.66 21.18 14.52 L 19.17 12.94 Z M 12 15.6 C 10.02 15.6 8.4 13.98 8.4 12 C 8.4 10.02 10.02 8.4 12 8.4 C 13.98 8.4 15.6 10.02 15.6 12 C 15.6 13.98 13.98 15.6 12 15.6 Z" to 0)

        /* ---- created player: IcPlay / IcPause (Material) ---- */
        "play" -> fillPath("M 8 5 L 8 19 L 19 12 L 8 5 Z" to 0)
        "pause" -> fillPath("M 6 19 L 10 19 L 10 5 L 6 5 L 6 19 Z M 14 5 L 14 19 L 18 19 L 18 5 L 14 5 Z" to 0)

        /* ---- created player: IcSkipPrev / IcSkipNext (Material skip icons) ---- */
        "previous" -> fillPath("M 6 6 L 8 6 L 8 18 L 6 18 L 6 6 Z M 9.5 12 L 18 18 L 18 6 L 9.5 12 Z" to 0)
        "next" -> fillPath("M 6 18 L 14.5 12 L 6 6 L 6 18 Z M 16 6 L 16 18 L 18 18 L 18 6 L 16 6 Z" to 0)

        /* ---- created player: IcFullscreen (open_in_full diagonal arrows, stroke) ---- */
        "full-screen" -> {
            strokePath("M 13.5 10.5 L 20 4", stroke2)
            strokePath("M 20 9 L 20 4 L 15 4", stroke2)
            strokePath("M 10.5 13.5 L 4 20", stroke2)
            strokePath("M 4 15 L 4 20 L 9 20", stroke2)
        }
        /* ---- created player: IcFullscreenExit (close_fullscreen arrows in, stroke) ---- */
        "full-screen-exit" -> {
            strokePath("M 20 4 L 13.5 10.5", stroke2)
            strokePath("M 15 10 L 20 10 L 20 5", stroke2)
            strokePath("M 4 20 L 10.5 13.5", stroke2)
            strokePath("M 9 14 L 4 14 L 4 19", stroke2)
        }

        /* ---- created player: IcPip (Material picture_in_picture) ---- */
        "pip" -> fillPath(
            "M 21 3 L 3 3 C 1.9 3 1 3.9 1 5 L 1 19 C 1 20.1 1.9 21 3 21 L 21 21 C 22.1 21 23 20.1 23 19 L 23 5 C 23 3.9 22.1 3 21 3 Z M 21 19 L 3 19 L 3 5 L 21 5 L 21 19 Z" to 0,
            "M 19 11 L 11 11 L 11 17 L 19 17 L 19 11 Z" to 0,
        )

        /* ---- created player: IcCC — filled badge when on, outlined when off ---- */
        "cc" -> {
            val badge = Path().apply {
                arcTo(Rect(2.5f, 5f, 4.5f, 7f), 180f, 90f, false)
                lineTo(19.5f, 5f)
                arcTo(Rect(19.5f, 5f, 21.5f, 7f), 270f, 90f, false)
                lineTo(21.5f, 17f)
                arcTo(Rect(19.5f, 17f, 21.5f, 19f), 0f, 90f, false)
                lineTo(4.5f, 19f)
                arcTo(Rect(2.5f, 17f, 4.5f, 19f), 90f, 90f, false)
                close()
            }
            if (on) {
                drawPath(badge, color)
                drawPath(parsedPath(CC_LETTERS), Color(0xFF000000).copy(alpha = 0.92f))
            } else {
                drawPath(badge, color, style = Stroke(width = 1.8f))
                drawPath(parsedPath(CC_LETTERS), color)
            }
        }

        /* ---- created player: IcTune (quality sliders, stroke) ---- */
        "sliders-horizontal" -> {
            strokePath("M 3 7 L 9 7", stroke18)
            strokePath("M 13 7 L 21 7", stroke18)
            drawCircle(color, 2.1f, Offset(11f, 7f), style = stroke18)
            strokePath("M 3 17 L 11 17", stroke18)
            strokePath("M 15 17 L 21 17", stroke18)
            drawCircle(color, 2.1f, Offset(13f, 17f), style = stroke18)
        }

        /* ---- created player: IcPlayCircle (speed — dashed circle + play, stroke) ---- */
        "play-2" -> {
            val dashed = Stroke(
                width = 1.8f, cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.1f, 2.2f)),
            )
            drawCircle(color, 9f, Offset(12f, 12f), style = dashed)
            fillPath("M 10 8.5 L 10 15.5 L 16 12 L 10 8.5 Z" to 0)
        }

        /* ---- created player: IcAudioTrack (person + waves, stroke) ---- */
        "audio" -> {
            drawCircle(color, 3f, Offset(8f, 7.4f), style = stroke18)
            strokePath("M 2.8 20.5 L 2.8 19.1 C 2.8 16.5 5.1 14.5 8 14.5 C 10.9 14.5 13.2 16.5 13.2 19.1 L 13.2 20.5", stroke18)
            strokePath("M 16 8.5 C 17.2 9.7 17.2 11.7 16 12.9", stroke18)
            strokePath("M 18.6 6 C 20.9 8.3 20.9 12.1 18.6 14.4", stroke18)
        }

        /* ---- created player: IcLock / IcLockOpen (Material) ---- */
        "lock" -> fillPath("M 18 8 L 17 8 L 17 6 C 17 3.24 14.76 1 12 1 C 9.24 1 7 3.24 7 6 L 7 8 L 6 8 C 4.9 8 4 8.9 4 10 L 4 20 C 4 21.1 4.9 22 6 22 L 18 22 C 19.1 22 20 21.1 20 20 L 20 10 C 20 8.9 19.1 8 18 8 Z M 12 17 C 10.9 17 10 16.1 10 15 C 10 13.9 10.9 13 12 13 C 13.1 13 14 13.9 14 15 C 14 16.1 13.1 17 12 17 Z M 15.1 8 L 8.9 8 L 8.9 6 C 8.9 4.29 10.29 2.9 12 2.9 C 13.71 2.9 15.1 4.29 15.1 6 L 15.1 8 Z" to 0)
        "lock-open" -> fillPath("M 12 17 C 13.1 17 14 16.1 14 15 C 14 13.9 13.1 13 12 13 C 10.9 13 10 13.9 10 15 C 10 16.1 10.9 17 12 17 Z M 18 8 L 17 8 L 17 6 C 17 3.24 14.76 1 12 1 C 9.49 1 7.42 2.86 7.05 5.27 L 9.02 5.68 C 9.27 4.13 10.52 3 12 3 C 13.66 3 15 4.34 15 6 L 15 8 L 6 8 C 4.9 8 4 8.9 4 10 L 4 20 C 4 21.1 4.9 22 6 22 L 18 22 C 19.1 22 20 21.1 20 20 L 20 10 C 20 8.9 19.1 8 18 8 Z M 18 20 L 6 20 L 6 10 L 18 10 L 18 20 Z" to 0)

        /* ---- created player: IcHeadphones (Material headset) ---- */
        "headphones" -> fillPath("M 12 1 C 7.03 1 3 5.03 3 10 L 3 17 C 3 18.66 4.34 20 6 20 L 9 20 L 9 12 L 5 12 L 5 10 C 5 6.13 8.13 3 12 3 C 15.87 3 19 6.13 19 10 L 19 12 L 15 12 L 15 20 L 18 20 C 19.66 20 21 18.66 21 17 L 21 10 C 21 5.03 16.97 1 12 1 Z" to 0)

        /* ---- created player: IcLoop (Material repeat) ---- */
        "repeat" -> fillPath("M 7 7 L 17 7 L 17 10 L 21 6 L 17 2 L 17 5 L 5 5 L 5 11 L 7 11 L 7 7 Z M 17 17 L 7 17 L 7 14 L 3 18 L 7 22 L 7 19 L 19 19 L 19 13 L 17 13 L 17 17 Z" to 0)

        /* ---- created player: IcMoon (dark moon) ---- */
        "moon" -> fillPath("M 12 3 C 7.58 3 4 6.58 4 11 C 4 15.42 7.58 19 12 19 C 16.42 19 20 15.42 20 11 C 20 10.54 19.96 10.08 19.9 9.64 C 18.92 11.01 17.32 11.9 15.5 11.9 C 12.52 11.9 10.1 9.48 10.1 6.5 C 10.1 4.69 10.99 3.08 12.36 2.1 C 12.24 2.08 12.12 2.06 12 2.06 Z" to 0)

        /* ---- created player: IcCamera (Material photo_camera) ---- */
        "camera" -> fillPath("M 20 5 L 16.83 5 L 15 3 L 9 3 L 7.17 5 L 4 5 C 2.9 5 2 5.9 2 7 L 2 19 C 2 20.1 2.9 21 4 21 L 20 21 C 21.1 21 22 20.1 22 19 L 22 7 C 22 5.9 21.1 5 20 5 Z M 12 18 C 9.24 18 7 15.76 7 13 C 7 10.24 9.24 8 12 8 C 14.76 8 17 10.24 17 13 C 17 15.76 14.76 18 12 18 Z M 12 9.5 C 10.07 9.5 8.5 11.07 8.5 13 C 8.5 14.93 10.07 16.5 12 16.5 C 13.93 16.5 15.5 14.93 15.5 13 C 15.5 11.07 13.93 9.5 12 9.5 Z" to 0)

        /* ---- created player: IcTimer (sleep timer — Material timer) ---- */
        "clock" -> fillPath("M 15 1 L 9 1 L 9 3 L 15 3 L 15 1 Z M 13 7 L 11 7 L 11 13 L 13 13 L 13 7 Z M 19.03 8.61 L 20.45 7.19 C 20.02 6.68 19.55 6.2 19.04 5.78 L 17.62 7.2 C 16.07 5.74 14.12 5 12 5 C 7.03 5 3 9.03 3 14 C 3 18.97 7.02 23 12 23 C 16.97 23 21 18.97 21 14 C 21 11.88 20.26 9.93 19.03 8.61 Z M 12 21 C 8.13 21 5 17.87 5 14 C 5 10.13 8.13 7 12 7 C 15.87 7 19 10.13 19 14 C 19 17.87 15.87 21 12 21 Z" to 0)

        /* ---- created player: IcVolume (Material volume_up) ---- */
        "volume-2" -> fillPath("M 3 9 L 3 15 L 7 15 L 12 20 L 12 4 L 7 9 L 3 9 Z M 16.5 12 C 16.5 10.23 15.48 8.71 14 7.97 L 14 16.02 C 15.48 15.29 16.5 13.77 16.5 12 Z M 14 3.23 L 14 5.29 C 16.89 6.15 19 8.83 19 12 C 19 15.17 16.89 17.85 14 18.71 L 14 20.77 C 18.01 19.86 21 16.28 21 12 C 21 7.72 18.01 4.14 14 3.23 Z" to 0)
        /* Material volume_off — the muted OSD state */
        "volume-x" -> fillPath("M 16.5 12 C 16.5 10.23 15.48 8.71 14 7.97 L 14 10.18 L 16.45 12.63 C 16.48 12.43 16.5 12.22 16.5 12 Z M 19 5.36 L 19 7.42 C 20.86 8.7 22 10.81 22 13 C 22 15.19 20.86 17.3 19 18.58 L 19 20.64 C 21.98 19.25 24 16.35 24 13 C 24 9.65 21.98 6.75 19 5.36 Z M 4.27 3 L 3 4.27 L 7.73 9 L 3 9 L 3 15 L 7 15 L 12 20 L 12 16.73 L 16.25 20.98 C 15.58 21.5 14.83 21.91 14 22.16 L 14 24.22 C 15.38 23.91 16.63 23.27 17.69 22.41 L 19.73 24.45 L 21 23.18 L 12 14.18 L 3 5.27 Z M 12 4 L 9.91 6.09 L 12 8.18 L 12 4 Z" to 0)

        /* ---- created player: IcBrightness (Material brightness_high) ---- */
        "sun" -> fillPath("M 12 7 C 9.24 7 7 9.24 7 12 C 7 14.76 9.24 17 12 17 C 14.76 17 17 14.76 17 12 C 17 9.24 14.76 7 12 7 Z M 2 13 L 4 13 L 4 11 L 2 11 L 2 13 Z M 20 13 L 22 13 L 22 11 L 20 11 L 20 13 Z M 11 2 L 11 4 L 13 4 L 13 2 L 11 2 Z M 11 20 L 11 22 L 13 22 L 13 20 L 11 20 Z M 4.22 5.64 L 5.64 7.06 L 7.05 5.64 L 5.64 4.23 L 4.22 5.64 Z M 16.93 17.35 L 18.35 18.77 L 19.76 17.35 L 18.35 15.94 L 16.93 17.35 Z M 18.35 5.64 L 16.93 4.23 L 15.51 5.64 L 16.93 7.06 L 18.35 5.64 Z M 5.64 18.36 L 4.22 19.77 L 5.64 21.19 L 7.05 19.77 L 5.64 18.36 Z" to 0)

        /* ---- created player: ReplayGlyph / IcSeek10 arc (Material replay) ---- */
        "refresh" -> fillPath("M 12 5 L 12 1 L 7 6 L 12 11 L 12 7 C 15.3 7 18 9.7 18 13 C 18 16.3 15.3 19 12 19 C 8.7 19 6 16.3 6 13 L 4 13 C 4 17.4 7.6 21 12 21 C 16.4 21 20 17.4 20 13 C 20 8.6 16.4 5 12 5 Z" to 0)

        /* ---- created player: IcCheck (Material check) ---- */
        "check" -> fillPath("M 9 16.17 L 4.83 12 L 3.41 13.41 L 9 19 L 21 7 L 19.59 5.59 L 9 16.17 Z" to 0)

        /* ---- created player: IcCast (Material cast) ---- */
        "cast" -> fillPath("M 21 3 L 3 3 C 1.9 3 1 3.9 1 5 L 1 8 L 3 8 L 3 5 L 21 5 L 21 19 L 14 19 L 14 21 L 21 21 C 22.1 21 23 20.1 23 19 L 23 5 C 23 3.9 22.1 3 21 3 Z M 1 18 L 1 21 L 4 21 C 4 19.34 2.66 18 1 18 Z M 1 14 L 1 16 C 3.76 16 6 18.24 6 21 L 8 21 C 8 17.13 4.87 14 1 14 Z M 1 10 L 1 12 C 5.97 12 10 16.03 10 21 L 12 21 C 12 14.92 7.07 10 1 10 Z" to 0)

        /* ---- created player: IcShare (Material share) ---- */
        "share" -> fillPath("M 18 16.08 C 17.24 16.08 16.56 16.38 16.04 16.85 L 8.91 12.7 C 8.96 12.47 9 12.24 9 12 C 9 11.76 8.96 11.53 8.91 11.3 L 15.96 7.19 C 16.5 7.69 17.21 8 18 8 C 19.66 8 21 6.66 21 5 C 21 3.34 19.66 2 18 2 C 16.34 2 15 3.34 15 5 C 15 5.24 15.04 5.47 15.09 5.7 L 8.04 9.81 C 7.5 9.31 6.79 9 6 9 C 4.34 9 3 10.34 3 12 C 3 13.66 4.34 15 6 15 C 6.79 15 7.5 14.69 8.04 14.19 L 15.16 18.35 C 15.11 18.56 15.08 18.78 15.08 19 C 15.08 20.61 16.39 21.92 18 21.92 C 19.61 21.92 20.92 20.61 20.92 19 C 20.92 17.39 19.61 16.08 18 16.08 Z" to 0)

        /* ---- created player: IcThumbUp / IcThumbDown (Material) ---- */
        "thumbs-up", "thumb-up" -> fillPath("M 1 21 L 5 21 L 5 9 L 1 9 L 1 21 Z M 23 10 C 23 8.9 22.1 8 21 8 L 14.69 8 L 15.64 3.43 L 15.67 3.11 C 15.67 2.7 15.5 2.32 15.23 2.05 L 14.17 1 L 7.59 7.59 C 7.22 7.95 7 8.45 7 9 L 7 19 C 7 20.1 7.9 21 9 21 L 18 21 C 18.83 21 19.54 20.5 19.84 19.78 L 22.86 12.73 C 22.95 12.5 23 12.26 23 12 L 23 10 Z" to 0)
        "thumbs-down", "thumb-down" -> fillPath("M 23 3 L 19 3 L 19 15 L 23 15 L 23 3 Z M 1 14 C 1 15.1 1.9 16 3 16 L 9.31 16 L 8.36 20.57 L 8.33 20.89 C 8.33 21.3 8.5 21.68 8.77 21.95 L 9.83 23 L 16.42 16.41 C 16.78 16.05 17 15.55 17 15 L 17 5 C 17 3.9 16.1 3 15 3 L 6 3 C 5.17 3 4.46 3.5 4.16 4.22 L 1.14 11.27 C 1.05 11.5 1 11.74 1 12 L 1 14 Z" to 0)

        /* ---- created player: IcPremium (star) ---- */
        "premium" -> fillPath("M 12 2 L 14.4 7.4 L 20 8.3 L 16 12 L 17.1 17.5 L 12 14.8 L 6.9 17.5 L 8 12 L 4 8.3 L 9.6 7.4 L 12 2 Z" to 0)

        /* ---- created player: IcOnTheGo (walking person) ---- */
        "on-the-go" -> {
            drawCircle(color, 2f, Offset(13.5f, 4f))
            fillPath("M 9.8 8.9 L 7 21 L 9.1 21 L 10.9 13 L 13 15 L 13 21 L 15 21 L 15 13.5 L 12.9 11.5 L 13.5 8.5 C 14.8 10 16.8 11 19 11 L 19 9 C 17.1 9 15.5 8 14.7 6.6 L 13.7 5 C 13.3 4.4 12.7 4 12 4 C 11.7 4 11.5 4.1 11.2 4.1 L 6 8.3 L 6 13 L 8 13 L 8 9.6 L 9.8 8.9 Z" to 0)
        }

        /* ---- created player: IcWifi / IcBattery (16dp helpers) ---- */
        "wifi" -> fillPath("M 12 21 L 15.5 16.6 C 14.6 15.85 13.35 15.5 12 15.5 C 10.65 15.5 9.4 15.85 8.5 16.6 L 12 21 Z M 12 12.4 C 14 12.4 15.9 13.1 17.4 14.3 L 19.7 11.4 C 17.6 9.7 14.9 8.6 12 8.6 C 9.1 8.6 6.4 9.6 4.3 11.3 L 6.6 14.2 C 8.1 13.1 10 12.4 12 12.4 Z M 12 4 C 7.9 4 4.1 5.4 1.1 7.8 L 3.4 10.7 C 5.9 8.8 8.8 7.6 12 7.6 C 15.2 7.6 18.2 8.7 20.6 10.6 L 22.9 7.7 C 19.9 5.4 16.1 4 12 4 Z" to 0)
        "battery" -> fillPath("M 4 1 L 8 1 L 8 3 L 10 3 C 10.6 3 11 3.4 11 4 L 11 22 C 11 22.6 10.6 23 10 23 L 2 23 C 1.4 23 1 22.6 1 22 L 1 4 C 1 3.4 1.4 3 2 3 L 4 3 L 4 1 Z" to 0)

        /* ---- app extras: Material glyphs in the same YouTube vocabulary ---- */
        "download" -> fillPath("M 19 9 L 15 9 L 15 3 L 9 3 L 9 9 L 5 9 L 12 16 L 19 9 Z M 5 18 L 5 20 L 19 20 L 19 18 L 5 18 Z" to 0)
        "bell" -> fillPath("M 12 22 C 13.1 22 14 21.1 14 20 L 10 20 C 10 21.1 10.89 22 12 22 Z M 18 16 L 18 11 C 18 7.93 16.36 5.36 13.5 4.68 L 13.5 4 C 13.5 3.17 12.83 2.5 12 2.5 C 11.17 2.5 10.5 3.17 10.5 4 L 10.5 4.68 C 7.63 5.36 6 7.92 6 11 L 6 16 L 4 18 L 4 19 L 20 19 L 20 18 L 18 16 Z" to 0)
        "mic" -> fillPath("M 12 14 C 13.66 14 14.99 12.66 14.99 11 L 15 5 C 15 3.34 13.66 2 12 2 C 10.34 2 9 3.34 9 5 L 9 11 C 9 12.66 10.34 14 12 14 Z M 17.3 11 C 17.3 14 14.76 16.1 12 16.1 C 9.24 16.1 6.7 14 6.7 11 L 5 11 C 5 14.41 7.72 17.23 11 17.72 L 11 21 L 13 21 L 13 17.72 C 16.28 17.24 19 14.42 19 11 L 17.3 11 Z" to 0)
        "globe" -> fillPath("M 11.99 2 C 6.47 2 2 6.48 2 12 C 2 17.52 6.47 22 11.99 22 C 17.52 22 22 17.52 22 12 C 22 6.48 17.52 2 11.99 2 Z M 18.92 8 L 15.97 8 C 15.65 6.75 15.19 5.55 14.59 4.44 C 16.43 5.07 17.96 6.35 18.92 8 Z M 12 4.04 C 12.83 5.24 13.48 6.57 13.91 8 L 10.09 8 C 10.52 6.57 11.17 5.24 12 4.04 Z M 4.26 14 C 4.1 13.36 4 12.69 4 12 C 4 11.31 4.1 10.64 4.26 10 L 7.64 10 C 7.56 10.66 7.5 11.32 7.5 12 C 7.5 12.68 7.56 13.34 7.64 14 L 4.26 14 Z M 5.08 16 L 8.03 16 C 8.35 17.25 8.81 18.45 9.41 19.56 C 7.57 18.93 6.04 17.65 5.08 16 Z M 8.03 8 L 5.08 8 C 6.04 6.34 7.57 5.07 9.41 4.44 C 8.81 5.55 8.35 6.75 8.03 8 Z M 12 19.96 C 11.17 18.76 10.52 17.43 10.09 16 L 13.91 16 C 13.48 17.43 12.83 18.76 12 19.96 Z M 14.34 14 L 9.66 14 C 9.57 13.34 9.5 12.68 9.5 12 C 9.5 11.32 9.57 10.65 9.66 10 L 14.34 10 C 14.43 10.65 14.5 11.32 14.5 12 C 14.5 12.68 14.43 13.34 14.34 14 Z M 14.59 19.56 C 15.19 18.45 15.65 17.25 15.97 16 L 18.92 16 C 17.96 17.65 16.43 18.93 14.59 19.56 Z M 16.36 14 C 16.44 13.34 16.5 12.68 16.5 12 C 16.5 11.32 16.44 10.66 16.36 10 L 19.74 10 C 19.9 10.64 20 11.31 20 12 C 20 12.69 19.9 13.36 19.74 14 L 16.36 14 Z" to 0)
        "book-open" -> fillPath("M 21 5 C 19.89 4.65 18.67 4.5 17.5 4.5 C 15.55 4.5 13.45 4.9 12 6 C 10.55 4.9 8.45 4.5 6.5 4.5 C 4.55 4.5 2.45 4.9 1 6 L 1 20.65 C 1 20.9 1.25 21.15 1.5 21.15 C 1.6 21.15 1.65 21.1 1.75 21.1 C 3.1 20.45 5.05 20 6.5 20 C 8.45 20 10.55 20.4 12 21.5 C 13.35 20.65 15.8 20 17.5 20 C 19.15 20 20.85 20.3 22.25 21.05 C 22.35 21.1 22.4 21.1 22.5 21.1 C 22.75 21.1 23 20.85 23 20.6 L 23 6 C 22.4 5.55 21.75 5.25 21 5 Z M 21 18.5 C 19.9 18.15 18.7 18 17.5 18 C 15.8 18 13.35 18.65 12 19.5 L 12 8 C 13.35 7.15 15.8 6.5 17.5 6.5 C 18.7 6.5 19.9 6.65 21 7 L 21 18.5 Z" to 0)
        "history" -> fillPath("M 13 3 C 8.03 3 4 7.03 4 12 L 1 12 L 4.89 15.89 L 4.96 16.03 L 9 12 L 6 12 C 6 8.13 9.13 5 13 5 C 16.87 5 20 8.13 20 12 C 20 15.87 16.87 19 13 19 C 11.07 19 9.32 18.21 8.06 16.94 L 6.64 18.36 C 8.27 19.99 10.51 21 13 21 C 17.97 21 22 16.97 22 12 C 22 7.03 17.97 3 13 3 Z M 12 8 L 12 13 L 16.28 15.54 L 17 14.33 L 13.5 12.25 L 13.5 8 L 12 8 Z" to 0)
        "library" -> fillPath("M 4 6 L 2 6 L 2 20 C 2 21.1 2.9 22 4 22 L 18 22 L 18 20 L 4 20 L 4 6 Z M 20 2 L 8 2 C 6.9 2 6 2.9 6 4 L 6 16 C 6 17.1 6.9 18 8 18 L 20 18 C 21.1 18 22 17.1 22 16 L 22 4 C 22 2.9 21.1 2 20 2 Z M 12 16 L 12 5.97 C 14.32 7 16.68 7 19 5.97 L 19 14 C 16.68 15.03 14.32 15.03 12 16 Z" to 0)
        "search" -> fillPath("M 15.5 14 L 14.71 14 L 14.43 13.73 C 15.41 12.59 16 11.11 16 9.5 C 16 5.91 13.09 3 9.5 3 C 5.91 3 3 5.91 3 9.5 C 3 13.09 5.91 16 9.5 16 C 11.11 16 12.59 15.41 13.73 14.43 L 14 14.71 L 14 15.5 L 19 20.49 L 20.49 19 L 15.5 14 Z M 9.5 14 C 7.01 14 5 11.99 5 9.5 C 5 7.01 7.01 5 9.5 5 C 11.99 5 14 7.01 14 9.5 C 14 11.99 11.99 14 9.5 14 Z" to 0)

        /* ---- created player: IcDoubleChevronRight (chapter pill glyph) ---- */
        "double-chevron-right" -> fillPath(
            "M 5.5 6 L 4.09 7.41 L 8.67 12 L 4.09 16.59 L 5.5 18 L 11.5 12 L 5.5 6 Z" to 0,
            "M 12.5 6 L 11.09 7.41 L 15.67 12 L 11.09 16.59 L 12.5 18 L 18.5 12 L 12.5 6 Z" to 0,
        )

        /* ---- created player: IcAutoplayPill — filled stadium + dark play when on ---- */
        /* official YouTube autoplay toggle: pill + white knob circle with a
           black play triangle inside — knob sits RIGHT when ON, LEFT when OFF
           (reference ScreenRecording 12-18: f12 off-state, fs30 on-state) */
        "autoplay-pill" -> {
            drawRoundRect(
                color = if (on) color else color.copy(alpha = 0.55f),
                topLeft = Offset(1f, 6f),
                size = androidx.compose.ui.geometry.Size(22f, 12f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f),
            )
            val knobCx = if (on) 15.4f else 8.6f
            drawCircle(Color.White, 5f, Offset(knobCx, 12f))
            drawPath(
                parsedPath("M ${knobCx - 1.8f} 9.4 L ${knobCx - 1.8f} 14.6 L ${knobCx + 3f} 12 L ${knobCx - 1.8f} 9.4 Z"),
                Color(0xFF0F0F0F),
            )
        }
        /* ---- Material add (cast panel) ---- */
        "plus" -> fillPath("M 19 13 L 13 13 L 13 19 L 11 19 L 11 13 L 5 13 L 5 11 L 11 11 L 11 5 L 13 5 L 13 11 L 19 11 L 19 13 Z" to 0)

        /* ---- Material info (cast panel) ---- */
        "info" -> fillPath("M 11 7 L 13 7 L 13 9 L 11 9 L 11 7 Z M 11 11 L 13 11 L 13 17 L 11 17 L 11 11 Z M 12 2 C 6.48 2 2 6.48 2 12 C 2 17.52 6.48 22 12 22 C 17.52 22 22 17.52 22 12 C 22 6.48 17.52 2 12 2 Z M 12 20 C 7.59 20 4 16.41 4 12 C 4 7.59 7.59 4 12 4 C 16.41 4 20 7.59 20 12 C 20 16.41 16.41 20 12 20 Z" to 0)

        /* ---- NAV / APP GLYPHS — exact Material filled path data so NO screen
           falls back to the old lucide web icons (home pills, schedule,
           account, privacy rows, offline banner, suggestions) ---- */
        "house", "home" -> fillPath("M 10 20 L 10 14 L 14 14 L 14 20 L 19 20 L 19 12 L 22 12 L 12 3 L 2 12 L 5 12 L 5 20 L 10 20 Z" to 0)
        "calendar" -> fillPath(
            "M 19 4 L 18 4 L 18 2 L 16 2 L 16 4 L 8 4 L 8 2 L 6 2 L 6 4 L 5 4 C 3.89 4 3.01 4.9 3.01 6 L 3 20 C 3 21.1 3.89 22 5 22 L 19 22 C 20.1 22 21 21.1 21 20 L 21 6 C 21 4.9 20.1 4 19 4 Z M 19 20 L 5 20 L 5 10 L 19 10 L 19 20 Z M 19 8 L 5 8 L 5 6 L 19 6 L 19 8 Z M 12 13 L 7 18 L 12 18 L 12 13 Z" to 0,
        )
        "user", "user-round" -> fillPath(
            "M 12 12 C 14.21 12 16 10.21 16 8 C 16 5.79 14.21 4 12 4 C 9.79 4 8 5.79 8 8 C 8 10.21 9.79 12 12 12 Z M 12 14 C 9.33 14 4 15.34 4 18 L 4 20 L 20 20 L 20 18 C 20 15.34 14.67 14 12 14 Z" to 0,
        )
        "eye" -> fillPath(
            "M 12 4.5 C 7 4.5 2.73 7.61 1 12 C 2.73 16.39 7 19.5 12 19.5 C 17 19.5 21.27 16.39 23 12 C 21.27 7.61 17 4.5 12 4.5 Z M 12 17 C 9.24 17 7 14.76 7 12 C 7 9.24 9.24 7 12 7 C 14.76 7 17 9.24 17 12 C 17 14.76 14.76 17 12 17 Z M 12 9 C 10.34 9 9 10.34 9 12 C 9 13.66 10.34 15 12 15 C 13.66 15 15 13.66 15 12 C 15 10.34 13.66 9 12 9 Z" to 0,
        )
        "eye-off" -> fillPath(
            "M 12 7 C 14.76 7 17 9.24 17 12 C 17 12.65 16.87 13.26 16.64 13.83 L 19.56 16.75 C 21.07 15.49 22.26 13.86 22.99 12 C 21.26 7.61 16.99 4.5 11.99 4.5 C 10.59 4.5 9.25 4.75 8.01 5.2 L 10.17 7.36 C 10.74 7.13 11.35 7 12 7 Z M 2 4.27 L 4.28 6.55 L 4.74 7.01 C 3.08 8.3 1.78 10.02 1 12 C 2.73 16.39 7 19.5 12 19.5 C 13.55 19.5 15.03 19.2 16.38 18.66 L 16.8 19.08 L 19.73 22 L 21 20.73 L 3.27 3 L 2 4.27 Z M 7.53 9.8 L 9.08 11.35 C 9.03 11.56 9 11.78 9 12 C 9 13.66 10.34 15 12 15 C 12.22 15 12.44 14.97 12.65 14.92 L 14.2 16.47 C 13.53 16.8 12.79 17 12 17 C 9.24 17 7 14.76 7 12 C 7 11.21 7.2 10.47 7.53 9.8 Z M 11.84 9.02 L 14.99 12.17 L 15.01 12.01 C 15.01 10.35 13.67 9.01 12.01 9.01 L 11.84 9.02 Z" to 0,
        )
        "wifi-off" -> fillPath(
            "M 23.64 7 C 23.19 6.66 18.71 3 12 3 C 10.5 3 9.11 3.19 7.85 3.48 L 18.18 13.8 L 23.64 7 Z M 17.04 15.22 L 3.27 1.44 L 2 2.72 L 4.05 4.78 C 1.91 5.76 0.59 6.82 0.36 7 L 11.99 21.49 L 12 21.5 L 12.01 21.49 L 15.91 16.63 L 19.23 19.95 L 20.5 18.68 L 17.04 15.22 Z" to 0,
        )
        "sparkles" -> fillPath(
            "M 19 9 L 20.25 6.25 L 23 5 L 20.25 3.75 L 19 1 L 17.75 3.75 L 15 5 L 17.75 6.25 L 19 9 Z M 11.5 9.5 L 9 4 L 6.5 9.5 L 1 12 L 6.5 14.5 L 9 20 L 11.5 14.5 L 17 12 L 11.5 9.5 Z M 19 15 L 17.75 17.75 L 15 19 L 17.75 20.25 L 19 23 L 20.25 20.25 L 23 19 L 20.25 17.75 L 19 15 Z" to 0,
        )
        "more-vertical" -> fillPath("M 12 8 C 13.1 8 14 7.1 14 6 C 14 4.9 13.1 4 12 4 C 10.9 4 10 4.9 10 6 C 10 7.1 10.9 8 12 8 Z M 12 10 C 10.9 10 10 10.9 10 12 C 10 13.1 10.9 14 12 14 C 13.1 14 14 13.1 14 12 C 14 10.9 13.1 10 12 10 Z M 12 16 C 10.9 16 10 16.9 10 18 C 10 19.1 10.9 20 12 20 C 13.1 20 14 19.1 14 18 C 14 16.9 13.1 16 12 16 Z" to 0)
        "filter" -> fillPath("M 10 18 L 14 18 L 14 16 L 10 16 L 10 18 Z M 3 6 L 3 8 L 21 8 L 21 6 L 3 6 Z M 6 13 L 18 13 L 18 11 L 6 11 L 6 13 Z" to 0)
        "delete" -> fillPath("M 6 19 C 6 20.1 6.9 21 8 21 L 16 21 C 17.1 21 18 20.1 18 19 L 18 7 L 6 7 L 6 19 Z M 19 4 L 15.5 4 L 14.5 3 L 9.5 3 L 8.5 4 L 5 4 L 5 6 L 19 6 L 19 4 Z" to 0)
        "copy" -> fillPath(
            "M 16 1 L 4 1 C 2.9 1 2 1.9 2 3 L 2 17 L 4 17 L 4 3 L 16 3 L 16 1 Z M 19 5 L 8 5 C 6.9 5 6 5.9 6 7 L 6 21 C 6 22.1 6.9 23 8 23 L 19 23 C 20.1 23 21 22.1 21 21 L 21 7 C 21 5.9 20.1 5 19 5 Z M 19 21 L 8 21 L 8 7 L 19 7 L 19 21 Z" to 0,
        )
        "link" -> fillPath(
            "M 3.9 12 C 3.9 10.29 5.29 8.9 7 8.9 L 11 8.9 L 11 7 L 7 7 C 4.24 7 2 9.24 2 12 C 2 14.76 4.24 17 7 17 L 11 17 L 11 15.1 L 7 15.1 C 5.29 15.1 3.9 13.71 3.9 12 Z M 8 13 L 16 13 L 16 11 L 8 11 L 8 13 Z M 17 7 L 13 7 L 13 8.9 L 17 8.9 C 18.71 8.9 20.1 10.29 20.1 12 C 20.1 13.71 18.71 15.1 17 15.1 L 13 15.1 L 13 17 L 17 17 C 19.76 17 22 14.76 22 12 C 22 9.24 19.76 7 17 7 Z" to 0,
        )
        "grid" -> fillPath("M 3 13 L 11 13 L 11 3 L 3 3 L 3 13 Z M 3 21 L 11 21 L 11 15 L 3 15 L 3 21 Z M 13 21 L 21 21 L 21 11 L 13 11 L 13 21 Z M 13 3 L 13 9 L 21 9 L 21 3 L 13 3 Z" to 0)
        "bookmark" -> fillPath("M 17 3 L 7 3 C 5.9 3 5 3.9 5 5 L 5 21 L 12 18 L 19 21 L 19 5 C 19 3.9 18.1 3 17 3 Z" to 0)
        "comments" -> fillPath("M 20 2 L 4 2 C 2.9 2 2.01 2.9 2.01 4 L 2 22 L 6 18 L 20 18 C 21.1 18 22 17.1 22 16 L 22 4 C 22 2.9 21.1 2 20 2 Z" to 0)
        "language" -> fillPath(
            "M 11.99 2 C 6.47 2 2 6.48 2 12 C 2 17.52 6.47 22 11.99 22 C 17.52 22 22 17.52 22 12 C 22 6.48 17.52 2 11.99 2 Z M 18.92 8 L 15.97 8 C 15.65 6.75 15.19 5.55 14.59 4.44 C 16.43 5.07 17.96 6.35 18.92 8 Z M 12 4.04 C 12.83 5.24 13.48 6.57 13.91 8 L 10.09 8 C 10.52 6.57 11.17 5.24 12 4.04 Z M 4.26 14 C 4.1 13.36 4 12.69 4 12 C 4 11.31 4.1 10.64 4.26 10 L 7.64 10 C 7.56 10.66 7.5 11.32 7.5 12 C 7.5 12.68 7.56 13.34 7.64 14 L 4.26 14 Z M 5.08 16 L 8.03 16 C 8.35 17.25 8.81 18.45 9.41 19.56 C 7.57 18.93 6.04 17.65 5.08 16 Z M 8.03 8 L 5.08 8 C 6.04 6.34 7.57 5.07 9.41 4.44 C 8.81 5.55 8.35 6.75 8.03 8 Z M 12 19.96 C 11.17 18.76 10.52 17.43 10.09 16 L 13.91 16 C 13.48 17.43 12.83 18.76 12 19.96 Z M 14.34 14 L 9.66 14 C 9.57 13.34 9.5 12.68 9.5 12 C 9.5 11.32 9.57 10.66 9.66 10 L 14.34 10 C 14.43 10.66 14.5 11.32 14.5 12 C 14.5 12.68 14.43 13.34 14.34 14 Z M 14.59 19.56 C 15.19 18.45 15.65 17.25 15.97 16 L 18.92 16 C 17.96 17.65 16.43 18.93 14.59 19.56 Z M 16.36 14 C 16.44 13.34 16.5 12.68 16.5 12 C 16.5 11.32 16.44 10.66 16.36 10 L 19.74 10 C 19.9 10.64 20 11.31 20 12 C 20 12.69 19.9 13.36 19.74 14 L 16.36 14 Z" to 0,
        )
        "account" -> fillPath(
            "M 12 2 C 6.48 2 2 6.48 2 12 C 2 17.52 6.48 22 12 22 C 17.52 22 22 17.52 22 12 C 22 6.48 17.52 2 12 2 Z M 12 6 C 13.93 6 15.5 7.57 15.5 9.5 C 15.5 11.43 13.93 13 12 13 C 10.07 13 8.5 11.43 8.5 9.5 C 8.5 7.57 10.07 6 12 6 Z M 12 20 C 9.41 20 7.12 18.59 5.88 16.53 C 5.91 14.42 10.05 13.3 12 13.3 C 13.94 13.3 18.08 14.42 18.11 16.53 C 16.87 18.59 14.59 20 12 20 Z" to 0,
        )
        "report" -> fillPath(
            "M 15.73 3 L 8.27 3 L 3 8.27 L 3 15.73 L 8.27 21 L 15.73 21 L 21 15.73 L 21 8.27 L 15.73 3 Z M 12 17.3 C 11.28 17.3 10.7 16.72 10.7 16 C 10.7 15.28 11.28 14.7 12 14.7 C 12.72 14.7 13.3 15.28 13.3 16 C 13.3 16.72 12.72 17.3 12 17.3 Z M 13 13 L 11 13 L 11 7 L 13 7 L 13 13 Z" to 0,
        )

        else -> { /* not covered here — WebIcons lucide fallback */ }
    }
}
