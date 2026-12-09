package com.arcane.core.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * ARCANE Liquid Glass — calibrated on MeeTube's measured glass values
 * (floating chrome: nav capsule, top-bar pills, chips, player controls,
 * sheets) while keeping ARCANE's own YouTube-style layout. Glass is reserved
 * for floating chrome; scrolling content stays flat (website parity).
 *
 * Values straight from meetube source:
 *   nav tint        #B3000000 (70% black)     glass stroke   #24FFFFFF
 *   glass tint      #66000000                 glass rim      #3DFFFFFF
 *   glass fill      #17FFFFFF                 selected fill  #24FFFFFF
 *   player pill     #B3000000 r100            badge          #73000000
 *   grain alpha     4%                        specular rim   45° white
 */

object Glass {
    // fills (dark theme — ARCANE is dark-first like meetube)
    val NavTint = Color(0xB3000000)            // floating nav capsule
    val BarTint = Color(0xB3000000)            // top bar / player pills
    val GlassTint = Color(0x66000000)          // light glass over content
    val GlassFill = Color(0x17FFFFFF)          // selected item on glass
    val GlassSelected = Color(0x24FFFFFF)
    val PlayerPill = Color(0xB3000000)         // r=100 player pills
    val BadgeBg = Color(0x73000000)

    // strokes / rims
    val Stroke = Color(0x24FFFFFF)
    val Rim = Color(0x3DFFFFFF)
    val SheenTop = Color(0x80FFFFFF)
    val SheenLow = Color(0x1AFFFFFF)
    val SheenEnd = Color(0x0AFFFFFF)
    val RimFallback = listOf(
        Color(0x66FFFFFF), Color(0x14FFFFFF), Color(0x0AFFFFFF), Color(0x2EFFFFFF),
    )

    // light theme variants (meetube colors_mobile.xml)
    val NavTintLight = Color(0xC7FFFFFF)
    val GlassTintLight = Color(0x66FAFAFA)
    val StrokeLight = Color(0x1A000000)
    val RimLight = Color(0x1F000000)
    val SheenTopLight = Color(0xFFFFFFFF)

    // elevation + glow
    val Shadow = Color(0x66000000)

    // grain — 4% white noise (meetube GRAIN_ALPHA)
    const val GRAIN_ALPHA = 0.04f

    // motion (meetube Motion.java)
    const val FADE_IN_MS = 150
    const val FADE_OUT_MS = 90
    const val ENTER_MS = 250
    const val EXIT_MS = 200
    const val FROST_MS = 320
    const val AUTO_HIDE_MS = 3_500L
    const val SETTLE_MS = 400L
}

/** Accent palettes — meetube Accent.java (start/end gradient pairs). */
object Accents {
    data class Palette(val id: String, val name: String, val start: Color, val end: Color)

    val All = listOf(
        Palette("ember", "Ember", Color(0xFFFF453A), Color(0xFFFF2791)),
        Palette("sakura", "Sakura", Color(0xFFFF2D87), Color(0xFFFF7AC6)),
        Palette("sunset", "Sunset", Color(0xFFFF7A00), Color(0xFFFFB340)),
        Palette("honey", "Honey", Color(0xFFFFC300), Color(0xFFFFE066)),
        Palette("jade", "Jade", Color(0xFF1FD67A), Color(0xFF7BF1A8)),
        Palette("ocean", "Ocean", Color(0xFF0A84FF), Color(0xFF40C8FF)),
        Palette("amethyst", "Amethyst", Color(0xFF8E5CFF), Color(0xFFD17BFF)),
        Palette("pearl", "Pearl", Color(0xFFF2F2F7), Color(0xFFC7D2FE)),
    )

    fun byId(id: String): Palette = All.firstOrNull { it.id == id } ?: All.first()
}

/**
 * Floating glass bar — the foundation of meetube's chrome: translucent tint,
 * 45° top sheen, hairline stroke + rim, 6 dp elevation. Used by the nav
 * capsule, top-bar pills, chip track, player pills and sheets.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    corner: Dp = 24.dp,
    tint: Color? = null,
    showSheen: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val fill = tint ?: if (arcane.isDark) Glass.NavTint else Glass.NavTintLight
    val stroke = if (arcane.isDark) Glass.Stroke else Glass.StrokeLight
    val sheen = if (arcane.isDark) Glass.SheenTop else Glass.SheenTopLight
    Box(
        modifier
            .shadow(elevation = 6.dp, shape = RoundedCornerShape(corner), ambientColor = Glass.Shadow, spotColor = Glass.Shadow)
            .clip(RoundedCornerShape(corner))
            .background(fill)
            .drawBehind {
                // top sheen — 45° specular edge (meetube rim highlight)
                if (showSheen) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(sheen.copy(alpha = 0.14f), Color.Transparent),
                            startY = 0f,
                            endY = size.height * 0.5f,
                        ),
                    )
                }
            }
            .border(0.5.dp, stroke, RoundedCornerShape(corner)),
        content = content,
    )
}

/** Small glass pill — player time/speed/quality pills (meetube r=100 pills). */
@Composable
fun GlassPill(
    modifier: Modifier = Modifier,
    tint: Color = Glass.PlayerPill,
    corner: Dp = 100.dp,
    content: @Composable BoxScope.() -> Unit,
) = GlassSurface(modifier = modifier, corner = corner, tint = tint, content = content)
