package com.arcane.player.gestures

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.player.ui.YouTubeRoboto
import com.arcane.player.ui.YouTubeSheetBg
import com.arcane.player.ui.YtIcon

/**
 * VolumeDrag — the rebuild spec's edge-drag layer:
 *  · Volume: drag the LEFT edge on Android, the RIGHT edge on iOS
 *  · Brightness: the opposite edge
 *  · Feedback: the vertical OSD pill (dark glass, fill from the bottom, icon
 *    + percentage) exactly like the YouTube/Android System gesture HUD.
 */

/** What the edge drag is adjusting. */
enum class OsdKind { VOLUME, BRIGHTNESS }

/** Which edge drives volume on this platform (spec: Android left / iOS right). */
expect val volumeEdgeIsLeft: Boolean

/**
 * The vertical gesture OSD — a 48dp-wide rounded pill with the icon on top
 * and a white fill level from the bottom, plus the percentage label under it.
 */
@Composable
fun GestureOsd(
    kind: OsdKind,
    value: Float,               // 0..1
    onLeftEdge: Boolean,
    modifier: Modifier = Modifier,
) {
    val pct = (value * 100).toInt().toString()
    val desc = when (kind) {
        OsdKind.VOLUME -> "Volume $pct%"
        OsdKind.BRIGHTNESS -> "Brightness $pct%"
    }
    Column(
        modifier
            .semantics { contentDescription = desc },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .width(48.dp)
                .height(180.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(YouTubeSheetBg),
        ) {
            // fill from the bottom (YouTube HUD direction)
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .width(48.dp)
                    .fillMaxHeight(value.coerceIn(0.02f, 1f))
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White.copy(alpha = 0.92f)),
            )
            YtIcon(
                when {
                    kind == OsdKind.BRIGHTNESS -> "sun"
                    value <= 0.02f -> "volume-x"
                    else -> "volume-2"
                },
                modifier = Modifier.align(Alignment.Center),
                size = 22.dp,
                color = if (value > 0.06f) Color.Black else Color.White,
            )
        }
        Text(
            "${(value * 100).toInt()}%",
            color = Color.White,
            fontSize = 13.sp,
            fontFamily = YouTubeRoboto,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .clip(CircleShape)
                .background(YouTubeSheetBg)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** Map an edge drag to the OSD value (negative dy increases the level). */
fun osdValueFromDrag(current: Float, deltaY: Float, canvasHeightPx: Float): Float =
    dragDeltaToFraction(deltaY, canvasHeightPx / 2f, current)
