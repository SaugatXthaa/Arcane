package com.arcane.player.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * THE rebuilt player's vector icon set — ui/Icons.kt per the rebuild spec.
 *
 * Spec matched:
 *  · Size: 24dp (YouTubeDims.iconSize)
 *  · Style: Material-outlined look, rendered white, semi-transparent (0.9)
 *  · Pressed: opacity 1.0 + scale 1.1 (PlayerIconButton)
 *  · Spacing between icons: 16dp horizontal (YouTubeDims.iconSpacing)
 *  · All icons are REAL ImageVectors (vector path data, no external library,
 *    no web assets) and every button carries a contentDescription.
 */

private const val VIEWPORT = 24f

/** Builder helper — filled Material path. */
private fun materialVector(name: String, block: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = VIEWPORT,
        viewportHeight = VIEWPORT,
    ).path(
        fill = androidx.compose.ui.graphics.SolidColor(Color.White),
        fillAlpha = 1f,
        strokeAlpha = 1f,
        pathFillType = PathFillType.NonZero,
    ) { block() }.build()

/** Builder helper — stroked (outlined) path, the YouTube 2px rounded look. */
private fun outlinedVector(
    name: String,
    strokeWidth: Float = 1.8f,
    block: PathBuilder.() -> Unit,
): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = VIEWPORT,
        viewportHeight = VIEWPORT,
    ).path(
        stroke = androidx.compose.ui.graphics.SolidColor(Color.White),
        strokeLineWidth = strokeWidth,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathFillType = PathFillType.NonZero,
    ) { block() }.build()

/** The icon library — real YouTube/Material vector path data. */
object YtIcons {

    val play by lazy {
        materialVector("yt_play") {
            // M8 5v14l11-7z — Material play_arrow
            moveTo(8f, 5f)
            verticalLineTo(19f)
            lineToRelative(11f, -7f)
            close()
        }
    }

    val pause by lazy {
        materialVector("yt_pause") {
            // M6 19h4V5H6v14zm8-14v14h4V5h-4z
            moveTo(6f, 19f)
            horizontalLineTo(10f)
            verticalLineTo(5f)
            horizontalLineTo(6f)
            verticalLineTo(19f)
            close()
            moveTo(14f, 5f)
            verticalLineTo(19f)
            horizontalLineTo(18f)
            verticalLineTo(5f)
            horizontalLineTo(14f)
            close()
        }
    }

    val fullscreen by lazy {
        materialVector("yt_fullscreen") {
            // M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z
            moveTo(7f, 14f)
            horizontalLineTo(5f)
            verticalLineToRelative(5f)
            horizontalLineToRelative(5f)
            verticalLineTo(-2f)
            horizontalLineTo(7f)
            verticalLineTo(-3f)
            close()
            moveTo(5f, 10f)
            horizontalLineToRelative(2f)
            verticalLineTo(7f)
            horizontalLineToRelative(3f)
            verticalLineTo(5f)
            horizontalLineTo(5f)
            verticalLineToRelative(5f)
            close()
            moveTo(17f, 17f)
            horizontalLineToRelative(-3f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(5f)
            verticalLineTo(-5f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(3f)
            close()
            moveTo(14f, 5f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(3f)
            verticalLineToRelative(3f)
            horizontalLineToRelative(2f)
            verticalLineTo(5f)
            horizontalLineToRelative(-5f)
            close()
        }
    }

    val fullscreenExit by lazy {
        materialVector("yt_fullscreen_exit") {
            // M5 16h3v3h2v-5H5v2zm3-8H5v2h5V5H8v3zm6 11h2v-3h3v-2h-5v5zm2-11V5h-2v5h5V8h-3z
            moveTo(5f, 16f)
            horizontalLineToRelative(3f)
            verticalLineToRelative(3f)
            horizontalLineToRelative(2f)
            verticalLineTo(-5f)
            horizontalLineTo(5f)
            verticalLineToRelative(2f)
            close()
            moveTo(8f, 8f)
            horizontalLineTo(5f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(5f)
            verticalLineTo(5f)
            horizontalLineTo(8f)
            verticalLineToRelative(3f)
            close()
            moveTo(14f, 19f)
            horizontalLineToRelative(2f)
            verticalLineTo(-3f)
            horizontalLineToRelative(3f)
            verticalLineTo(-2f)
            horizontalLineToRelative(-5f)
            verticalLineToRelative(5f)
            close()
            moveTo(16f, 8f)
            verticalLineTo(5f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(5f)
            horizontalLineToRelative(5f)
            verticalLineTo(8f)
            horizontalLineToRelative(-3f)
            close()
        }
    }

    val settings by lazy {
        materialVector("yt_settings") {
            // Material settings gear (filled)
            moveTo(19.14f, 12.94f)
            curveToRelative(0.04f, -0.3f, 0.06f, -0.61f, 0.06f, -0.94f)
            curveToRelative(0f, -0.32f, -0.02f, -0.64f, -0.07f, -0.94f)
            lineToRelative(2.03f, -1.58f)
            curveToRelative(0.18f, -0.14f, 0.23f, -0.41f, 0.12f, -0.61f)
            lineToRelative(-1.92f, -3.32f)
            curveToRelative(-0.12f, -0.22f, -0.37f, -0.29f, -0.59f, -0.22f)
            lineToRelative(-2.39f, 0.96f)
            curveToRelative(-0.5f, -0.38f, -1.03f, -0.7f, -1.62f, -0.94f)
            lineToRelative(-0.36f, -2.54f)
            curveToRelative(-0.04f, -0.24f, -0.24f, -0.41f, -0.48f, -0.41f)
            horizontalLineToRelative(-3.84f)
            curveToRelative(-0.24f, 0f, -0.43f, 0.17f, -0.47f, 0.41f)
            lineToRelative(-0.36f, 2.54f)
            curveToRelative(-0.59f, 0.24f, -1.13f, 0.57f, -1.62f, 0.94f)
            lineToRelative(-2.39f, -0.96f)
            curveToRelative(-0.22f, -0.08f, -0.47f, 0f, -0.59f, 0.22f)
            lineTo(2.74f, 8.87f)
            curveToRelative(-0.12f, 0.21f, -0.08f, 0.47f, 0.12f, 0.61f)
            lineToRelative(2.03f, 1.58f)
            curveToRelative(-0.05f, 0.3f, -0.09f, 0.63f, -0.09f, 0.94f)
            reflectiveCurveToRelative(0.02f, 0.64f, 0.07f, 0.94f)
            lineToRelative(-2.03f, 1.58f)
            curveToRelative(-0.18f, 0.14f, -0.23f, 0.41f, -0.12f, 0.61f)
            lineToRelative(1.92f, 3.32f)
            curveToRelative(0.12f, 0.22f, 0.37f, 0.29f, 0.59f, 0.22f)
            lineToRelative(2.39f, -0.96f)
            curveToRelative(0.5f, 0.38f, 1.03f, 0.7f, 1.62f, 0.94f)
            lineToRelative(0.36f, 2.54f)
            curveToRelative(0.05f, 0.24f, 0.24f, 0.41f, 0.48f, 0.41f)
            horizontalLineToRelative(3.84f)
            curveToRelative(0.24f, 0f, 0.44f, -0.17f, 0.47f, -0.41f)
            lineToRelative(0.36f, -2.54f)
            curveToRelative(0.59f, -0.24f, 1.13f, -0.56f, 1.62f, -0.94f)
            lineToRelative(2.39f, 0.96f)
            curveToRelative(0.22f, 0.08f, 0.47f, 0f, 0.59f, -0.22f)
            lineToRelative(1.92f, -3.32f)
            curveToRelative(0.12f, -0.22f, 0.07f, -0.47f, -0.12f, -0.61f)
            lineToRelative(-2.01f, -1.58f)
            close()
            moveTo(12f, 15.6f)
            curveToRelative(-1.98f, 0f, -3.6f, -1.62f, -3.6f, -3.6f)
            reflectiveCurveToRelative(1.62f, -3.6f, 3.6f, -3.6f)
            reflectiveCurveToRelative(3.6f, 1.62f, 3.6f, 3.6f)
            reflectiveCurveToRelative(-1.62f, 3.6f, -3.6f, 3.6f)
            close()
        }
    }

    val moreVert by lazy {
        materialVector("yt_more") {
            // M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z
            moveTo(12f, 8f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            reflectiveCurveToRelative(-0.9f, -2f, -2f, -2f)
            reflectiveCurveToRelative(-2f, 0.9f, -2f, 2f)
            reflectiveCurveToRelative(0.9f, 2f, 2f, 2f)
            close()
            moveTo(12f, 10f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            reflectiveCurveToRelative(0.9f, 2f, 2f, 2f)
            reflectiveCurveToRelative(2f, -0.9f, 2f, -2f)
            reflectiveCurveToRelative(-0.9f, -2f, -2f, -2f)
            close()
            moveTo(12f, 16f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            reflectiveCurveToRelative(0.9f, 2f, 2f, 2f)
            reflectiveCurveToRelative(2f, -0.9f, 2f, -2f)
            reflectiveCurveToRelative(-0.9f, -2f, -2f, -2f)
            close()
        }
    }

    val close by lazy {
        materialVector("yt_close") {
            // M19 6.41 17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z
            moveTo(19f, 6.41f)
            lineTo(17.59f, 5f)
            lineTo(12f, 10.59f)
            lineTo(6.41f, 5f)
            lineTo(5f, 6.41f)
            lineTo(10.59f, 12f)
            lineTo(5f, 17.59f)
            lineTo(6.41f, 19f)
            lineTo(12f, 13.41f)
            lineTo(17.59f, 19f)
            lineTo(19f, 17.59f)
            lineTo(13.41f, 12f)
            close()
        }
    }

    val check by lazy {
        materialVector("yt_check") {
            // M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z
            moveTo(9f, 16.17f)
            lineTo(4.83f, 12f)
            lineToRelative(-1.42f, 1.41f)
            lineTo(9f, 19f)
            lineTo(21f, 7f)
            lineToRelative(-1.41f, -1.41f)
            close()
        }
    }

    val cast by lazy {
        materialVector("yt_cast") {
            // Material cast
            moveTo(1f, 18f)
            verticalLineToRelative(3f)
            horizontalLineToRelative(3f)
            curveToRelative(0f, -1.66f, -1.34f, -3f, -3f, -3f)
            close()
            moveTo(1f, 14f)
            verticalLineToRelative(2f)
            curveToRelative(2.76f, 0f, 5f, 2.24f, 5f, 5f)
            horizontalLineToRelative(2f)
            curveToRelative(0f, -3.87f, -3.13f, -7f, -7f, -7f)
            close()
            moveTo(1f, 10f)
            verticalLineToRelative(2f)
            curveToRelative(4.97f, 0f, 9f, 4.03f, 9f, 9f)
            horizontalLineToRelative(2f)
            curveToRelative(0f, -6.08f, -4.93f, -11f, -11f, -11f)
            close()
            moveTo(21f, 3f)
            horizontalLineTo(3f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            verticalLineToRelative(3f)
            horizontalLineToRelative(2f)
            verticalLineTo(5f)
            horizontalLineToRelative(18f)
            verticalLineToRelative(14f)
            horizontalLineToRelative(-7f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(7f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            verticalLineTo(5f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            close()
        }
    }

    val captions by lazy {
        materialVector("yt_cc") {
            // Material closed_caption
            moveTo(19f, 4f)
            horizontalLineTo(5f)
            curveToRelative(-1.11f, 0f, -2f, 0.9f, -2f, 2f)
            verticalLineToRelative(12f)
            curveToRelative(0f, 1.1f, 0.89f, 2f, 2f, 2f)
            horizontalLineToRelative(14f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            verticalLineTo(6f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            close()
            moveTo(11f, 11f)
            horizontalLineTo(9.5f)
            verticalLineTo(-0.5f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(3f)
            horizontalLineToRelative(2f)
            verticalLineTo(13f)
            horizontalLineTo(11f)
            verticalLineToRelative(1f)
            curveToRelative(0f, 0.55f, -0.45f, 1f, -1f, 1f)
            horizontalLineTo(7f)
            curveToRelative(-0.55f, 0f, -1f, -0.45f, -1f, -1f)
            verticalLineToRelative(-4f)
            curveToRelative(0f, -0.55f, 0.45f, -1f, 1f, -1f)
            horizontalLineToRelative(3f)
            curveToRelative(0.55f, 0f, 1f, 0.45f, 1f, 1f)
            verticalLineToRelative(1f)
            close()
            moveTo(18f, 11f)
            horizontalLineToRelative(-1.5f)
            verticalLineTo(-0.5f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(3f)
            horizontalLineToRelative(2f)
            verticalLineTo(13f)
            horizontalLineTo(18f)
            verticalLineToRelative(1f)
            curveToRelative(0f, 0.55f, -0.45f, 1f, -1f, 1f)
            horizontalLineToRelative(-3f)
            curveToRelative(-0.55f, 0f, -1f, -0.45f, -1f, -1f)
            verticalLineToRelative(-4f)
            curveToRelative(0f, -0.55f, 0.45f, -1f, 1f, -1f)
            horizontalLineToRelative(3f)
            curveToRelative(0.55f, 0f, 1f, 0.45f, 1f, 1f)
            verticalLineToRelative(1f)
            close()
        }
    }

    val thumbUp by lazy {
        materialVector("yt_thumb_up") {
            // Material thumb_up (filled)
            moveTo(1f, 21f)
            horizontalLineToRelative(4f)
            verticalLineTo(9f)
            horizontalLineTo(1f)
            verticalLineToRelative(12f)
            close()
            moveTo(23f, 10f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            horizontalLineToRelative(-6.31f)
            lineToRelative(0.95f, -4.57f)
            lineToRelative(0.03f, -0.32f)
            curveToRelative(0f, -0.41f, -0.17f, -0.79f, -0.44f, -1.06f)
            lineTo(14.17f, 1f)
            lineTo(7.59f, 7.59f)
            curveTo(7.22f, 7.95f, 7f, 8.45f, 7f, 9f)
            verticalLineToRelative(10f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(9f)
            curveToRelative(0.83f, 0f, 1.54f, -0.5f, 1.84f, -1.22f)
            lineToRelative(3.02f, -7.05f)
            curveToRelative(0.09f, -0.23f, 0.14f, -0.47f, 0.14f, -0.73f)
            verticalLineToRelative(-2f)
            close()
        }
    }

    val thumbDown by lazy {
        materialVector("yt_thumb_down") {
            moveTo(15f, 3f)
            horizontalLineTo(6f)
            curveToRelative(-0.83f, 0f, -1.54f, 0.5f, -1.84f, 1.22f)
            lineToRelative(-3.02f, 7.05f)
            curveToRelative(-0.09f, 0.23f, -0.14f, 0.47f, -0.14f, 0.73f)
            verticalLineToRelative(2f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(6.31f)
            lineToRelative(-0.95f, 4.57f)
            lineToRelative(-0.03f, 0.32f)
            curveToRelative(0f, 0.41f, 0.17f, 0.79f, 0.44f, 1.06f)
            lineTo(9.83f, 23f)
            lineToRelative(6.59f, -6.59f)
            curveToRelative(0.36f, -0.36f, 0.58f, -0.86f, 0.58f, -1.41f)
            verticalLineTo(5f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            close()
            moveTo(19f, 3f)
            verticalLineToRelative(12f)
            horizontalLineToRelative(4f)
            verticalLineTo(3f)
            horizontalLineToRelative(-4f)
            close()
        }
    }

    val comment by lazy {
        materialVector("yt_comment") {
            // Material chat_bubble_outline
            moveTo(20f, 2f)
            horizontalLineTo(4f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            verticalLineToRelative(18f)
            lineToRelative(4f, -4f)
            horizontalLineToRelative(14f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            verticalLineTo(4f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            close()
            moveTo(20f, 16f)
            horizontalLineTo(5.17f)
            lineTo(4f, 17.17f)
            verticalLineTo(4f)
            horizontalLineToRelative(16f)
            verticalLineToRelative(12f)
            close()
        }
    }

    val save by lazy {
        materialVector("yt_save") {
            // Material bookmark_border
            moveTo(17f, 3f)
            horizontalLineTo(7f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            verticalLineToRelative(16f)
            lineToRelative(7f, -3f)
            lineToRelative(7f, 3f)
            verticalLineTo(5f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            close()
            moveTo(17f, 18f)
            lineToRelative(-5f, -2.18f)
            lineTo(7f, 18f)
            verticalLineTo(5f)
            horizontalLineToRelative(10f)
            verticalLineToRelative(13f)
            close()
        }
    }

    val share by lazy {
        materialVector("yt_share") {
            // Material share
            moveTo(18f, 16.08f)
            curveToRelative(-0.76f, 0f, -1.44f, 0.3f, -1.96f, 0.77f)
            lineTo(8.91f, 12.7f)
            curveToRelative(0.05f, -0.23f, 0.09f, -0.46f, 0.09f, -0.7f)
            reflectiveCurveToRelative(-0.04f, -0.47f, -0.09f, -0.7f)
            lineToRelative(7.05f, -4.11f)
            curveToRelative(0.54f, 0.5f, 1.25f, 0.81f, 2.04f, 0.81f)
            curveToRelative(1.66f, 0f, 3f, -1.34f, 3f, -3f)
            reflectiveCurveToRelative(-1.34f, -3f, -3f, -3f)
            reflectiveCurveToRelative(-3f, 1.34f, -3f, 3f)
            curveToRelative(0f, 0.24f, 0.04f, 0.47f, 0.09f, 0.7f)
            lineTo(8.04f, 9.81f)
            curveTo(7.5f, 9.31f, 6.79f, 9f, 6f, 9f)
            curveToRelative(-1.66f, 0f, -3f, 1.34f, -3f, 3f)
            reflectiveCurveToRelative(1.34f, 3f, 3f, 3f)
            curveToRelative(0.79f, 0f, 1.5f, -0.31f, 2.04f, -0.81f)
            lineToRelative(7.12f, 4.16f)
            curveToRelative(-0.05f, 0.21f, -0.08f, 0.43f, -0.08f, 0.65f)
            curveToRelative(0f, 1.61f, 1.31f, 2.92f, 2.92f, 2.92f)
            curveToRelative(1.61f, 0f, 2.92f, -1.31f, 2.92f, -2.92f)
            reflectiveCurveToRelative(-1.31f, -2.92f, -2.92f, -2.92f)
            close()
        }
    }

    val download by lazy {
        materialVector("yt_download") {
            // Material download
            moveTo(19f, 9f)
            horizontalLineToRelative(-4f)
            verticalLineTo(3f)
            horizontalLineTo(9f)
            verticalLineToRelative(6f)
            horizontalLineTo(5f)
            lineToRelative(7f, 7f)
            lineToRelative(7f, -7f)
            close()
            moveTo(5f, 18f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(14f)
            verticalLineToRelative(-2f)
            horizontalLineTo(5f)
            close()
        }
    }

    val volume by lazy {
        materialVector("yt_volume") {
            // Material volume_up
            moveTo(3f, 9f)
            verticalLineToRelative(6f)
            horizontalLineToRelative(4f)
            lineToRelative(5f, 5f)
            verticalLineTo(4f)
            lineTo(7f, 9f)
            horizontalLineTo(3f)
            close()
            moveTo(16.5f, 12f)
            curveToRelative(0f, -1.77f, -1.02f, -3.29f, -2.5f, -4.03f)
            verticalLineToRelative(8.05f)
            curveToRelative(1.48f, -0.73f, 2.5f, -2.25f, 2.5f, -4.02f)
            close()
            moveTo(14f, 3.23f)
            verticalLineToRelative(2.06f)
            curveToRelative(2.89f, 0.86f, 5f, 3.54f, 5f, 6.71f)
            reflectiveCurveToRelative(-2.11f, 5.85f, -5f, 6.71f)
            verticalLineToRelative(2.06f)
            curveToRelative(4.01f, -0.91f, 7f, -4.49f, 7f, -8.77f)
            reflectiveCurveToRelative(-2.99f, -7.86f, -7f, -8.77f)
            close()
        }
    }

    val volumeOff by lazy {
        materialVector("yt_volume_off") {
            // Material volume_off
            moveTo(16.5f, 12f)
            curveToRelative(0f, -1.77f, -1.02f, -3.29f, -2.5f, -4.03f)
            verticalLineToRelative(2.21f)
            lineToRelative(2.45f, 2.45f)
            curveToRelative(0.03f, -0.2f, 0.05f, -0.41f, 0.05f, -0.63f)
            close()
            moveTo(19f, 5.36f)
            verticalLineToRelative(2.06f)
            curveToRelative(1.27f, 1.18f, 2f, 2.85f, 2f, 4.58f)
            curveToRelative(0f, 0.79f, -0.15f, 1.56f, -0.44f, 2.27f)
            lineToRelative(1.53f, 1.53f)
            curveToRelative(0.59f, -0.97f, 0.91f, -2.08f, 0.91f, -3.27f)
            curveToRelative(0f, -2.36f, -1.03f, -4.47f, -2.67f, -5.95f)
            close()
            moveTo(14.5f, 4f)
            lineToRelative(-4f, 4f)
            horizontalLineTo(6f)
            lineToRelative(-4f, 4f)
            horizontalLineToRelative(3.73f)
            lineTo(1f, 17.27f)
            lineTo(2.27f, 18.5f)
            lineTo(19.73f, 1f)
            lineTo(16.5f, 4f)
            close()
            moveTo(4f, 12f)
            verticalLineToRelative(6f)
            horizontalLineToRelative(4f)
            lineToRelative(4f, 4f)
            verticalLineTo(5.82f)
            lineTo(8.18f, 12f)
            horizontalLineTo(4f)
            close()
        }
    }

    val sun by lazy {
        materialVector("yt_sun") {
            // Material brightness_6-ish sun
            moveTo(20f, 8.69f)
            verticalLineTo(4f)
            horizontalLineToRelative(-4.69f)
            lineTo(12f, 0.69f)
            lineTo(8.69f, 4f)
            horizontalLineTo(4f)
            verticalLineToRelative(4.69f)
            lineTo(0.69f, 12f)
            lineTo(4f, 15.31f)
            verticalLineToRelative(20f)
            horizontalLineToRelative(4.69f)
            lineTo(12f, 23.31f)
            lineTo(15.31f, 20f)
            horizontalLineToRelative(20f)
            verticalLineTo(-4.69f)
            lineTo(23.31f, 12f)
            lineTo(20f, 8.69f)
            close()
            moveTo(12f, 18f)
            curveToRelative(-3.31f, 0f, -6f, -2.69f, -6f, -6f)
            reflectiveCurveToRelative(2.69f, -6f, 6f, -6f)
            reflectiveCurveToRelative(6f, 2.69f, 6f, 6f)
            reflectiveCurveToRelative(-2.69f, 6f, -6f, 6f)
            close()
            moveTo(12f, 8f)
            curveToRelative(-2.21f, 0f, -4f, 1.79f, -4f, 4f)
            reflectiveCurveToRelative(1.79f, 4f, 4f, 4f)
            reflectiveCurveToRelative(4f, -1.79f, 4f, -4f)
            reflectiveCurveToRelative(-1.79f, -4f, -4f, -4f)
            close()
        }
    }

    val moon by lazy {
        materialVector("yt_moon") {
            // Material bedtime (sleep timer)
            moveTo(12.34f, 2.02f)
            curveTo(6.59f, 1.82f, 2f, 6.42f, 2f, 12f)
            curveToRelative(0f, 5.52f, 4.48f, 10f, 10f, 10f)
            curveToRelative(3.71f, 0f, 6.93f, -2.02f, 8.66f, -5.02f)
            curveToRelative(-7.51f, -0.25f, -12.09f, -8.43f, -8.32f, -14.96f)
            close()
        }
    }

    val clock by lazy {
        materialVector("yt_clock") {
            // Material schedule
            moveTo(11.99f, 2f)
            curveTo(6.47f, 2f, 2f, 6.48f, 2f, 12f)
            reflectiveCurveToRelative(4.47f, 10f, 9.99f, 10f)
            curveTo(17.52f, 22f, 22f, 17.52f, 22f, 12f)
            reflectiveCurveTo(17.52f, 2f, 11.99f, 2f)
            close()
            moveTo(12f, 20f)
            curveToRelative(-4.42f, 0f, -8f, -3.58f, -8f, -8f)
            reflectiveCurveToRelative(3.58f, -8f, 8f, -8f)
            reflectiveCurveToRelative(8f, 3.58f, 8f, 8f)
            reflectiveCurveToRelative(-3.58f, 8f, -8f, 8f)
            close()
            moveTo(12.5f, 7f)
            horizontalLineTo(11f)
            verticalLineToRelative(6f)
            lineToRelative(5.25f, 3.15f)
            lineToRelative(0.75f, -1.23f)
            lineToRelative(-4.5f, -2.67f)
            close()
        }
    }

    val help by lazy {
        materialVector("yt_help") {
            // Material help_outline
            moveTo(11f, 18f)
            horizontalLineToRelative(2f)
            verticalLineTo(-2f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(2f)
            close()
            moveTo(12f, 2f)
            curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12f)
            reflectiveCurveToRelative(4.48f, 10f, 10f, 10f)
            reflectiveCurveToRelative(10f, -4.48f, 10f, -10f)
            reflectiveCurveTo(17.52f, 2f, 12f, 2f)
            close()
            moveTo(12f, 20f)
            curveToRelative(-4.41f, 0f, -8f, -3.59f, -8f, -8f)
            reflectiveCurveToRelative(3.59f, -8f, 8f, -8f)
            reflectiveCurveToRelative(8f, 3.59f, 8f, 8f)
            reflectiveCurveToRelative(-3.59f, 8f, -8f, 8f)
            close()
            moveTo(12f, 6f)
            curveToRelative(-2.21f, 0f, -4f, 1.79f, -4f, 4f)
            horizontalLineToRelative(2f)
            curveToRelative(0f, -1.1f, 0.9f, -2f, 2f, -2f)
            reflectiveCurveToRelative(2f, 0.9f, 2f, 2f)
            curveToRelative(0f, 2f, -3f, 1.75f, -3f, 5f)
            horizontalLineToRelative(2f)
            curveToRelative(0f, -2.25f, 3f, -2.5f, 3f, -5f)
            curveToRelative(0f, -2.21f, -1.79f, -4f, -4f, -4f)
            close()
        }
    }

    val lock by lazy {
        materialVector("yt_lock") {
            // Material lock
            moveTo(18f, 8f)
            horizontalLineToRelative(-1f)
            verticalLineTo(6f)
            curveToRelative(0f, -2.76f, -2.24f, -5f, -5f, -5f)
            reflectiveCurveTo(7f, 3.24f, 7f, 6f)
            verticalLineToRelative(2f)
            horizontalLineTo(6f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            verticalLineToRelative(10f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(12f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            verticalLineTo(10f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            close()
            moveTo(12f, 17f)
            curveToRelative(-1.1f, 0f, -2f, -0.9f, -2f, -2f)
            reflectiveCurveToRelative(0.9f, -2f, 2f, -2f)
            reflectiveCurveToRelative(2f, 0.9f, 2f, 2f)
            reflectiveCurveToRelative(-0.9f, 2f, -2f, 2f)
            close()
            moveTo(15.1f, 8f)
            horizontalLineTo(8.9f)
            verticalLineTo(6f)
            curveToRelative(0f, -1.71f, 1.39f, -3.1f, 3.1f, -3.1f)
            curveToRelative(1.71f, 0f, 3.1f, 1.39f, 3.1f, 3.1f)
            verticalLineToRelative(2f)
            close()
        }
    }

    val lockOpen by lazy {
        materialVector("yt_lock_open") {
            // Material lock_open
            moveTo(12f, 17f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            reflectiveCurveToRelative(-0.9f, -2f, -2f, -2f)
            reflectiveCurveToRelative(-2f, 0.9f, -2f, 2f)
            reflectiveCurveToRelative(0.9f, 2f, 2f, 2f)
            close()
            moveTo(18f, 8f)
            horizontalLineToRelative(-1f)
            verticalLineTo(6f)
            curveToRelative(0f, -2.76f, -2.24f, -5f, -5f, -5f)
            reflectiveCurveTo(7f, 3.24f, 7f, 6f)
            horizontalLineToRelative(1.9f)
            curveToRelative(0f, -1.71f, 1.39f, -3.1f, 3.1f, -3.1f)
            curveToRelative(1.71f, 0f, 3.1f, 1.39f, 3.1f, 3.1f)
            verticalLineToRelative(2f)
            horizontalLineTo(6f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            verticalLineToRelative(10f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(12f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            verticalLineTo(10f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            close()
            moveTo(18f, 20f)
            horizontalLineTo(6f)
            verticalLineTo(10f)
            horizontalLineToRelative(12f)
            verticalLineToRelative(10f)
            close()
        }
    }

    val headphones by lazy {
        materialVector("yt_audio") {
            // Material headphones (audio track)
            moveTo(12f, 3f)
            curveToRelative(-4.97f, 0f, -9f, 4.03f, -9f, 9f)
            verticalLineToRelative(7f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(4f)
            verticalLineTo(-8f)
            horizontalLineTo(5f)
            verticalLineTo(-1f)
            curveToRelative(0f, -3.87f, 3.13f, -7f, 7f, -7f)
            reflectiveCurveToRelative(7f, 3.13f, 7f, 7f)
            verticalLineToRelative(1f)
            horizontalLineToRelative(-4f)
            verticalLineToRelative(8f)
            horizontalLineToRelative(4f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            verticalLineToRelative(-7f)
            curveToRelative(0f, -4.97f, -4.03f, -9f, -9f, -9f)
            close()
        }
    }

    val repeat by lazy {
        materialVector("yt_loop") {
            // Material repeat (loop video)
            moveTo(7f, 7f)
            horizontalLineToRelative(10f)
            verticalLineToRelative(2f)
            lineToRelative(4f, -4f)
            lineToRelative(-4f, -4f)
            verticalLineToRelative(2f)
            horizontalLineTo(5f)
            verticalLineToRelative(6f)
            horizontalLineToRelative(2f)
            verticalLineTo(7f)
            close()
            moveTo(17f, 17f)
            horizontalLineTo(7f)
            verticalLineTo(-2f)
            lineToRelative(-4f, 4f)
            lineToRelative(4f, 4f)
            verticalLineTo(-2f)
            horizontalLineToRelative(12f)
            verticalLineTo(-6f)
            horizontalLineToRelative(-2f)
            verticalLineToRelative(2f)
            close()
        }
    }

    val camera by lazy {
        materialVector("yt_camera") {
            // Material photo_camera (screenshot)
            moveTo(12f, 15.2f)
            curveToRelative(1.77f, 0f, 3.2f, -1.43f, 3.2f, -3.2f)
            reflectiveCurveToRelative(-1.43f, -3.2f, -3.2f, -3.2f)
            reflectiveCurveTo(8.8f, 10.23f, 8.8f, 12f)
            reflectiveCurveToRelative(1.43f, 3.2f, 3.2f, 3.2f)
            close()
            moveTo(9f, 2f)
            lineTo(7.17f, 4f)
            horizontalLineTo(4f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            verticalLineToRelative(12f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(16f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            verticalLineTo(6f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            horizontalLineToRelative(-3.17f)
            lineTo(15f, 2f)
            horizontalLineTo(9f)
            close()
            moveTo(12f, 17f)
            curveToRelative(-2.76f, 0f, -5f, -2.24f, -5f, -5f)
            reflectiveCurveToRelative(2.24f, -5f, 5f, -5f)
            reflectiveCurveToRelative(5f, 2.24f, 5f, 5f)
            reflectiveCurveToRelative(-2.24f, 5f, -5f, 5f)
            close()
        }
    }

    val pip by lazy {
        materialVector("yt_pip") {
            // Material picture_in_picture
            moveTo(19f, 11f)
            horizontalLineToRelative(-8f)
            verticalLineToRelative(6f)
            horizontalLineToRelative(8f)
            verticalLineTo(-6f)
            close()
            moveTo(23f, 19f)
            verticalLineTo(4.98f)
            curveTo(23f, 3.88f, 22.1f, 3f, 21f, 3f)
            horizontalLineTo(3f)
            curveToRelative(-1.1f, 0f, -2f, 0.88f, -2f, 1.98f)
            verticalLineTo(19f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(18f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            close()
            moveTo(21f, 19.02f)
            horizontalLineTo(3f)
            verticalLineTo(4.97f)
            horizontalLineToRelative(18f)
            verticalLineToRelative(14.05f)
            close()
        }
    }

    val skipNext by lazy {
        materialVector("yt_next") {
            // Material skip_next
            moveTo(6f, 18f)
            lineToRelative(8.5f, -6f)
            lineTo(6f, 6f)
            verticalLineToRelative(12f)
            close()
            moveTo(16f, 6f)
            verticalLineToRelative(12f)
            horizontalLineToRelative(2f)
            verticalLineTo(6f)
            horizontalLineToRelative(-2f)
            close()
        }
    }

    val skipPrev by lazy {
        materialVector("yt_previous") {
            // Material skip_previous
            moveTo(6f, 6f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(12f)
            horizontalLineTo(6f)
            close()
            moveTo(9.5f, 12f)
            lineToRelative(8.5f, 6f)
            verticalLineTo(6f)
            close()
        }
    }

    val chevronDown by lazy {
        materialVector("yt_chevron_down") {
            // Material expand_more
            moveTo(16.59f, 8.59f)
            lineTo(12f, 13.17f)
            lineTo(7.41f, 8.59f)
            lineTo(6f, 10f)
            lineToRelative(6f, 6f)
            lineToRelative(6f, -6f)
            close()
        }
    }

    val chevronLeft by lazy {
        materialVector("yt_chevron_left") {
            // Material arrow_back_ios-ish chevron
            moveTo(15.41f, 7.41f)
            lineTo(14f, 6f)
            lineToRelative(-6f, 6f)
            lineToRelative(6f, 6f)
            lineToRelative(1.41f, -1.41f)
            lineTo(10.83f, 12f)
            close()
        }
    }

    val chevronRight by lazy {
        materialVector("yt_chevron_right") {
            moveTo(10f, 6f)
            lineTo(8.59f, 7.41f)
            lineTo(13.17f, 12f)
            lineToRelative(-4.58f, 4.59f)
            lineTo(10f, 18f)
            lineToRelative(6f, -6f)
            close()
        }
    }

    val arrowBack by lazy {
        materialVector("yt_arrow_back") {
            // Material arrow_back
            moveTo(20f, 11f)
            horizontalLineTo(7.83f)
            lineToRelative(5.59f, -5.59f)
            lineTo(12f, 4f)
            lineToRelative(-8f, 8f)
            lineToRelative(8f, 8f)
            lineToRelative(1.41f, -1.41f)
            lineTo(7.83f, 13f)
            horizontalLineTo(20f)
            verticalLineTo(-2f)
            close()
        }
    }

    val replay by lazy {
        materialVector("yt_replay") {
            // Material refresh
            moveTo(17.65f, 6.35f)
            curveTo(16.2f, 4.9f, 14.21f, 4f, 12f, 4f)
            curveToRelative(-4.42f, 0f, -7.99f, 3.58f, -7.99f, 8f)
            reflectiveCurveToRelative(3.57f, 8f, 8f, 8f)
            curveToRelative(3.73f, 0f, 6.84f, -2.55f, 7.73f, -6f)
            horizontalLineToRelative(-2.08f)
            curveToRelative(-0.82f, 2.33f, -3.04f, 4f, -5.65f, 4f)
            curveToRelative(-3.31f, 0f, -6f, -2.69f, -6f, -6f)
            reflectiveCurveToRelative(2.69f, -6f, 6f, -6f)
            curveToRelative(1.66f, 0f, 3.14f, 0.69f, 4.22f, 1.78f)
            lineTo(13f, 11f)
            horizontalLineToRelative(7f)
            verticalLineTo(4f)
            lineToRelative(-2.35f, 2.35f)
            close()
        }
    }

    val doubleChevronRight by lazy {
        materialVector("yt_double_chevron") {
            moveTo(6.5f, 7f)
            lineTo(5.1f, 8.4f)
            lineToRelative(3.6f, 3.6f)
            lineToRelative(-3.6f, 3.6f)
            lineTo(6.5f, 17f)
            lineToRelative(5f, -5f)
            close()
            moveTo(12.5f, 7f)
            lineTo(11.1f, 8.4f)
            lineToRelative(3.6f, 3.6f)
            lineToRelative(-3.6f, 3.6f)
            lineToRelative(1.4f, 1.4f)
            lineToRelative(5f, -5f)
            close()
        }
    }

    val onTheGo by lazy {
        materialVector("yt_on_the_go") {
            // Material directions_run (the On-the-go row icon)
            moveTo(13.49f, 5.48f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            reflectiveCurveToRelative(-0.9f, -2f, -2f, -2f)
            reflectiveCurveToRelative(-2f, 0.9f, -2f, 2f)
            reflectiveCurveToRelative(0.9f, 2f, 2f, 2f)
            close()
            moveToRelative(-3.6f, 13.9f)
            lineToRelative(1f, -4.4f)
            lineToRelative(2.1f, 2f)
            verticalLineToRelative(6f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(-7.5f)
            lineToRelative(-2.1f, -2f)
            lineToRelative(0.6f, -3f)
            curveToRelative(1.3f, 1.5f, 3.3f, 2.5f, 5.5f, 2.5f)
            verticalLineToRelative(-2f)
            curveToRelative(-1.9f, 0f, -3.5f, -1f, -4.3f, -2.4f)
            lineToRelative(-1f, -1.6f)
            curveToRelative(-0.4f, -0.6f, -1f, -1f, -1.7f, -1f)
            curveToRelative(-0.3f, 0f, -0.5f, 0.1f, -0.8f, 0.1f)
            lineToRelative(-5.2f, 2.2f)
            verticalLineToRelative(4.6f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(-3.4f)
            lineToRelative(1.8f, -0.7f)
            lineToRelative(-1.6f, 8.1f)
            lineToRelative(-4.3f, -1f)
            lineToRelative(-0.4f, 2f)
            lineToRelative(6f, 1.5f)
            close()
        }
    }

    val info by lazy {
        materialVector("yt_info") {
            // Material info outline
            moveTo(11f, 7f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(2f)
            horizontalLineToRelative(-2f)
            verticalLineTo(-2f)
            close()
            moveTo(11f, 11f)
            horizontalLineToRelative(2f)
            verticalLineToRelative(6f)
            horizontalLineToRelative(-2f)
            verticalLineTo(-6f)
            close()
            moveTo(12f, 2f)
            curveTo(6.48f, 2f, 2f, 6.48f, 2f, 12f)
            reflectiveCurveToRelative(4.48f, 10f, 10f, 10f)
            reflectiveCurveToRelative(10f, -4.48f, 10f, -10f)
            reflectiveCurveTo(17.52f, 2f, 12f, 2f)
            close()
            moveTo(12f, 20f)
            curveToRelative(-4.41f, 0f, -8f, -3.59f, -8f, -8f)
            reflectiveCurveToRelative(3.59f, -8f, 8f, -8f)
            reflectiveCurveToRelative(8f, 3.59f, 8f, 8f)
            reflectiveCurveToRelative(-3.59f, 8f, -8f, 8f)
            close()
        }
    }
}

/**
 * Seek±10 glyph — the circular arrow with the "10" counter inside, drawn as
 * the replay vector + text (the official YouTube scrub buttons).
 */
@Composable
fun Seek10Icon(forward: Boolean, size: Dp = 24.dp, color: Color = Color.White) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            drawSeekArc(forward, color)
        }
        androidx.compose.material3.Text(
            "10",
            color = color,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            style = YouTubeTimeStyle.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
        )
    }
}

private fun DrawScope.drawSeekArc(forward: Boolean, color: Color) {
    val s = size.minDimension / 24f
    scale(s, s, pivot = Offset.Zero) {
        val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round)
        if (forward) {
            // arrow head at the right + clockwise arc
            val p = androidx.compose.ui.graphics.Path().apply {
                moveTo(20.3f, 6.2f)
                lineTo(17.6f, 10.2f)
                lineTo(13.9f, 7.1f)
                close()
            }
            drawPath(p, color)
            drawArc(
                color = color,
                startAngle = -50f,
                sweepAngle = 305f,
                useCenter = false,
                topLeft = Offset(3.5f, 3.5f),
                size = androidx.compose.ui.geometry.Size(17f, 17f),
                style = stroke,
            )
        } else {
            val p = androidx.compose.ui.graphics.Path().apply {
                moveTo(3.7f, 6.2f)
                lineTo(6.4f, 10.2f)
                lineTo(10.1f, 7.1f)
                close()
            }
            drawPath(p, color)
            drawArc(
                color = color,
                startAngle = 230f,
                sweepAngle = 305f,
                useCenter = false,
                topLeft = Offset(3.5f, 3.5f),
                size = androidx.compose.ui.geometry.Size(17f, 17f),
                style = stroke,
            )
        }
    }
}

/** Custom canvas glyph: the autoplay pill (rounded pill + play triangle). */
@Composable
private fun AutoplayPillGlyph(size: Dp, color: Color, filled: Boolean) {
    Canvas(Modifier.size(size)) {
        val s = this.size.minDimension / 24f
        scale(s, s, pivot = Offset.Zero) {
            val stroke = Stroke(width = if (filled) 2.2f else 1.8f, cap = StrokeCap.Round)
            // rounded pill outline
            drawRoundRect(
                color = color,
                topLeft = Offset(3f, 7f),
                size = androidx.compose.ui.geometry.Size(18f, 10f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(5f, 5f),
                style = stroke,
            )
            // play triangle
            if (filled) {
                val tri = androidx.compose.ui.graphics.Path().apply {
                    moveTo(10.4f, 9.2f)
                    lineTo(15f, 12f)
                    lineTo(10.4f, 14.8f)
                    close()
                }
                drawPath(tri, color)
            } else {
                val tri = androidx.compose.ui.graphics.Path().apply {
                    moveTo(10.4f, 9.2f)
                    lineTo(15f, 12f)
                    lineTo(10.4f, 14.8f)
                    close()
                }
                drawPath(tri, color, style = Stroke(width = 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

/** Special non-vector glyphs by name. */
@Composable
private fun SpecialGlyph(name: String, size: Dp, color: Color, on: Boolean) {
    when (name) {
        "autoplay-pill" -> AutoplayPillGlyph(size, color, filled = on)
        "quality-badge" -> QualityBadgeGlyph(size, color)
        else -> {}
    }
}

/** "HD" quality badge — rounded rect outline + HD letters (YouTube quality row). */
@Composable
private fun QualityBadgeGlyph(size: Dp, color: Color) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val s = this.size.minDimension / 24f
            scale(s, s, pivot = Offset.Zero) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(3f, 6.5f),
                    size = androidx.compose.ui.geometry.Size(18f, 11f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.5f, 2.5f),
                    style = Stroke(width = 1.8f, cap = StrokeCap.Round),
                )
            }
        }
        androidx.compose.material3.Text(
            "HD",
            color = color,
            fontSize = 7.sp,
            fontWeight = FontWeight.Bold,
            style = YouTubeTimeStyle.copy(fontSize = 7.sp, fontWeight = FontWeight.Bold),
        )
    }
}

/**
 * PlayerNamedIconButton — the spec icon behavior for the string-name glyphs
 * (autoplay pill, cast, CC, gear…): 48dp target · 0.9 idle → 1.0 pressed ·
 * scale 1.1 pressed · contentDescription.
 */
@Composable
fun PlayerNamedIconButton(
    name: String,
    desc: String,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    on: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 1.1f else 1f,
        animationSpec = tween(YouTubeDims.fadeMs),
        label = "namedIconScale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (pressed) 1f else 0.9f,
        animationSpec = tween(YouTubeDims.fadeMs),
        label = "namedIconAlpha",
    )
    Box(
        modifier = modifier
            .size(48.dp)
            .alpha(alpha)
            .scale(scale)
            .clickable(
                interactionSource = interaction,
                indication = null,
            ) { onClick() }
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        YtIcon(name, size = size, color = Color.White, on = on)
    }
}

/**
 * PlayerIconButton — the spec's icon behavior in one button:
 * 24dp glyph · 48dp touch target · idle opacity 0.9 · pressed opacity 1.0
 * + scale 1.1 · contentDescription for accessibility.
 */
@Composable
fun PlayerIconButton(
    icon: ImageVector,
    desc: String,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = Color.White,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 1.1f else 1f,
        animationSpec = tween(YouTubeDims.fadeMs),
        label = "iconScale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (pressed) 1f else 0.9f,
        animationSpec = tween(YouTubeDims.fadeMs),
        label = "iconAlpha",
    )
    Box(
        modifier = modifier
            .size(48.dp)
            .alpha(alpha)
            .scale(scale)
            .clickable(
                interactionSource = interaction,
                indication = null,
            ) { onClick() }
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(size),
        )
    }
}

/**
 * YtIcon — string-name resolver used across the player chrome (keeps the
 * call-site vocabulary). Resolves to the vector set or a special glyph.
 */
@Composable
fun YtIcon(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = YouTubeDims.iconSize,
    color: Color = Color.White,
    on: Boolean = true,
) {
    val vec: ImageVector? = when (name) {
        "play" -> YtIcons.play
        "pause" -> YtIcons.pause
        "settings" -> YtIcons.settings
        "full-screen" -> YtIcons.fullscreen
        "full-screen-exit" -> YtIcons.fullscreenExit
        "dots-menu" -> YtIcons.moreVert
        "x" -> YtIcons.close
        "check" -> YtIcons.check
        "cast" -> YtIcons.cast
        "cc" -> YtIcons.captions
        "thumb-up" -> YtIcons.thumbUp
        "thumb-down" -> YtIcons.thumbDown
        "comment" -> YtIcons.comment
        "save" -> YtIcons.save
        "share" -> YtIcons.share
        "download" -> YtIcons.download
        "volume-2" -> YtIcons.volume
        "volume-x" -> YtIcons.volumeOff
        "sun" -> YtIcons.sun
        "moon" -> YtIcons.moon
        "clock" -> YtIcons.clock
        "help" -> YtIcons.help
        "lock" -> YtIcons.lock
        "lock-open" -> YtIcons.lockOpen
        "headphones" -> YtIcons.headphones
        "repeat" -> YtIcons.repeat
        "camera" -> YtIcons.camera
        "pip" -> YtIcons.pip
        "next" -> YtIcons.skipNext
        "previous" -> YtIcons.skipPrev
        "chevron-down" -> YtIcons.chevronDown
        "chevron-left" -> YtIcons.chevronLeft
        "chevron-right" -> YtIcons.chevronRight
        "arrow-left" -> YtIcons.arrowBack
        "refresh" -> YtIcons.replay
        "double-chevron-right" -> YtIcons.doubleChevronRight
        "info" -> YtIcons.info
        "on-the-go" -> YtIcons.onTheGo
        "seek-back-10" -> null
        "seek-forward-10" -> null
        else -> null
    }
    if (vec != null) {
        androidx.compose.material3.Icon(
            imageVector = vec,
            contentDescription = null,
            tint = color,
            modifier = modifier.size(size),
        )
        return
    }
    when (name) {
        "seek-back-10" -> Seek10Icon(false, size, color)
        "seek-forward-10" -> Seek10Icon(true, size, color)
        else -> SpecialGlyph(name, size, color, on)
    }
}
