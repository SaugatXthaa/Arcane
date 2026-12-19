package com.arcane.core.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import org.jetbrains.compose.resources.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import com.arcane.res.Res
import com.arcane.res.roboto
import org.jetbrains.compose.resources.ExperimentalResourceApi

/**
 * ARCANE theme — exact web-version palette (globals.css):
 *   dark  bg #000000 · surface #161616 · surface2 #222222 · text #ffffff
 *         text2 #a3a3a3 · line #232323 · brand white / brand-text black
 *   light bg #ffffff · surface #f2f2f2 · surface2 #e5e5e5 · text #000000
 *         text2 #5c5c5c · line #e5e5e5 · brand black / brand-text white
 *   red accent: #ff3b30 (active nav lens) · progress bars red-600 #dc2626.
 */

val WebBgDark = Color(0xFF000000)
val WebSurfaceDark = Color(0xFF161616)
val WebSurface2Dark = Color(0xFF222222)
val WebTextDark = Color(0xFFFFFFFF)
val WebText2Dark = Color(0xFFA3A3A3)
val WebLineDark = Color(0xFF232323)
val WebChipDark = Color(0xFF1C1C1C)
val WebTooltipDark = Color(0xFFE8E8E8)

val WebBgLight = Color(0xFFFFFFFF)
val WebSurfaceLight = Color(0xFFF2F2F2)
val WebSurface2Light = Color(0xFFE5E5E5)
val WebTextLight = Color(0xFF000000)
val WebText2Light = Color(0xFF5C5C5C)
val WebLineLight = Color(0xFFE5E5E5)
val WebChipLight = Color(0xFFF2F2F2)
val WebTooltipLight = Color(0xFF3C3C3C)

val RedAccent = Color(0xFFFF3B30)      // active tab lens + brand marks
val RedProgress = Color(0xFFDC2626)    // history/progress bars (red-600)
val YTRed = RedAccent                  // legacy alias
val YTRedDark = Color(0xFFD9281F)
val YTBg = WebBgDark
val YTBgElevated = WebSurfaceDark
val YTCard = WebSurfaceDark
val YTChip = WebSurface2Dark
val YTChipSelected = WebTextDark
val YTTextSecondary = WebText2Dark
val YTDivider = WebLineDark
val YTOled = WebBgDark
val YTWhite = WebTextDark
val YTBlue = Color(0xFF3EA6FF)
val YTGreen = Color(0xFF2BA640)

val LightBg = WebBgLight
val LightSurface = WebSurfaceLight
val LightChip = WebChipLight
val LightTextSecondary = WebText2Light
val LightDivider = WebLineLight

/** App theme mode: "dark" | "light" | "oled" | "system" */
val LocalThemeMode = staticCompositionLocalOf { "dark" }

// Roboto — the BUNDLED roboto.ttf (composeResources/font/roboto.ttf), the
// same family the YouTube app ships. Loaded via compose resources in
// [LoadAppFont] (called from the theme root) so BOTH platforms render
// identical glyphs (iOS FontFamily.Default is San Francisco — the source of
// the old font mismatch). Until it lands the platform default is used.
var Roboto: FontFamily = FontFamily.Default

private var appFontLoaded = false

@OptIn(ExperimentalResourceApi::class)
@Composable
fun LoadAppFont() {
    if (appFontLoaded) return
    appFontLoaded = true
    Roboto = FontFamily(
        Font(Res.font.roboto, weight = FontWeight.Normal),
        Font(Res.font.roboto, weight = FontWeight.Medium),
        Font(Res.font.roboto, weight = FontWeight.Bold),
    )
    ArcaneTypography = rebuildTypography(Roboto)
}

var ArcaneTypography: Typography = rebuildTypography(FontFamily.Default)

private fun rebuildTypography(family: FontFamily): Typography = Typography(
    displayLarge = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 57.sp, lineHeight = 64.sp),
    displayMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 45.sp, lineHeight = 52.sp),
    displaySmall = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 36.sp, lineHeight = 44.sp),
    headlineLarge = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 32.sp, lineHeight = 40.sp),
    headlineMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 28.sp, lineHeight = 36.sp),
    headlineSmall = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 24.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.15.sp),
    titleSmall = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.5.sp),
    bodyMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.25.sp),
    bodySmall = TextStyle(fontFamily = family, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.4.sp),
    labelLarge = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    labelMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp),
    labelSmall = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp),
)

private fun darkScheme(oled: Boolean): ColorScheme = darkColorScheme(
    primary = YTWhite,
    onPrimary = Color.Black,
    primaryContainer = WebSurface2Dark,
    onPrimaryContainer = YTWhite,
    secondary = YTBlue,
    onSecondary = Color.Black,
    background = WebBgDark,
    onBackground = YTWhite,
    surface = WebBgDark,
    onSurface = YTWhite,
    surfaceVariant = WebSurfaceDark,
    onSurfaceVariant = WebText2Dark,
    surfaceContainer = WebSurfaceDark,
    surfaceContainerHigh = WebSurface2Dark,
    surfaceContainerHighest = WebSurface2Dark,
    surfaceContainerLow = WebBgDark,
    surfaceContainerLowest = WebBgDark,
    surfaceTint = Color.Transparent,
    error = Color(0xFFFF5252),
    outline = WebLineDark,
    outlineVariant = WebLineDark,
    inverseSurface = Color(0xFFF2F2F2),
    inverseOnSurface = Color(0xFF0F0F0F),
    scrim = Color(0x99000000),
)

private fun lightScheme(): ColorScheme = lightColorScheme(
    primary = Color(0xFF0F0F0F),
    onPrimary = Color.White,
    secondary = Color(0xFF065FD4),
    background = WebBgLight,
    onBackground = WebTextLight,
    surface = WebBgLight,
    onSurface = WebTextLight,
    surfaceVariant = WebSurfaceLight,
    onSurfaceVariant = WebText2Light,
    surfaceContainer = WebSurfaceLight,
    surfaceContainerHigh = WebSurface2Light,
    surfaceContainerHighest = WebSurface2Light,
    surfaceContainerLow = WebBgLight,
    surfaceContainerLowest = WebBgLight,
    surfaceTint = Color.Transparent,
    error = Color(0xFFD93025),
    outline = WebLineLight,
    outlineVariant = WebLineLight,
    scrim = Color(0x99000000),
)

/**
 * Liquid Glass design tokens — iOS 26/27 calibrated (ported from
 * sdegenaar/liquid_glass_widgets). Glass is reserved for FLOATING CHROME
 * (bars, tab bar, sheets, menus, controls); scrolling content stays flat.
 * Radii system: 8 small / 16 standard / 20 large / 26 continuous cards.
 */
object LiquidGlass {
    const val FILL_DARK_ALPHA = 0.68f
    const val FILL_LIGHT_ALPHA = 0.66f
    const val BAR_DARK_ALPHA = 0.72f
    const val BAR_LIGHT_ALPHA = 0.74f
    const val MENU_DARK_ALPHA = 0.82f
    const val MENU_LIGHT_ALPHA = 0.84f
    const val CHIP_DARK_ALPHA = 0.24f
    const val CHIP_LIGHT_ALPHA = 0.12f

    val RimDark = Color(0x16000000)
    val RimDarkHighlight = Color(0x29FFFFFF)
    val RimLight = Color(0x0F000000)
    val RimLightHighlight = Color(0xD9FFFFFF)

    val ShadowDark = Color(0x73000000)
    val ShadowLight = Color(0x2E000000)
    val ContactDark = Color(0x33000000)
    val ContactLight = Color(0x14000000)

    val Barrier = Color(0x8A000000)

    val RadiusSmall = 8.dp
    val RadiusStandard = 16.dp
    val RadiusLarge = 20.dp
    val RadiusCard = 26.dp

    const val PRESS_IN_MS = 150
    const val PRESS_OUT_MS = 60
    const val MATERIALIZE_MS = 250
    const val DEMATERIALIZE_MS = 350
}

/** Material shapes wired to the Liquid Glass radii system. */
private val ArcaneShapes = Shapes(
    extraSmall = RoundedCornerShape(LiquidGlass.RadiusSmall),
    small = RoundedCornerShape(LiquidGlass.RadiusStandard),
    medium = RoundedCornerShape(LiquidGlass.RadiusLarge),
    large = RoundedCornerShape(LiquidGlass.RadiusCard),
    extraLarge = RoundedCornerShape(LiquidGlass.RadiusCard),
)

/** Extra semantic colors used across screens — exact web token names. */
data class ArcaneColors(
    val chipBg: Color,
    val chipSelectedBg: Color,
    val chipText: Color,
    val secondaryText: Color,
    val link: Color,
    val navBg: Color,
    val isDark: Boolean,
    /** Accent from the meetube palette (Settings → Appearance); web red by default. */
    val accent: Color = RedAccent,
    val accentDeep: Color = YTRedDark,
    // web globals.css tokens
    val bg: Color = WebBgDark,
    val surface: Color = WebSurfaceDark,
    val surface2: Color = WebSurface2Dark,
    val text: Color = WebTextDark,
    val text2: Color = WebText2Dark,
    val line: Color = WebLineDark,
    /** brand = white on dark / black on light; brandText = inverse. */
    val brand: Color = YTWhite,
    val brandText: Color = Color.Black,
    val red: Color = RedAccent,
    val redProgress: Color = RedProgress,
    val tooltip: Color = WebTooltipDark,
)

/** Always-dark palette for surfaces that sit on video (player panels,
 *  cast picker) — sheet rows keep white text in the light theme too. */
fun playerPanelColors(): ArcaneColors = ArcaneColors(
    chipBg = WebChipDark,
    chipSelectedBg = Color(0xFFF1F1F1),
    chipText = Color(0xFF0F0F0F),
    secondaryText = WebText2Dark,
    link = YTBlue,
    navBg = WebBgDark,
    isDark = true,
    bg = WebBgDark,
    surface = WebSurfaceDark,
    surface2 = WebSurface2Dark,
    text = WebTextDark,
    text2 = WebText2Dark,
    line = WebLineDark,
    brand = YTWhite,
    brandText = Color.Black,
    tooltip = WebTooltipDark,
)

val LocalArcaneColors = staticCompositionLocalOf {
    ArcaneColors(YTChip, YTChipSelected, Color(0xFF0F0F0F), YTTextSecondary, YTBlue, YTBg, true)
}

@Composable
fun ArcaneTheme(
    mode: String = "dark",
    accentId: String = "ember",
    content: @Composable () -> Unit,
) {
    LoadAppFont()
    val dark = isSystemInDarkTheme()
    val scheme = when (mode) {
        "light" -> lightScheme()
        "system" -> if (dark) darkScheme(false) else lightScheme()
        else -> darkScheme(false)
    }
    val isDark = mode != "light" && (mode == "dark" || mode == "oled" || dark)
    val arcane = if (isDark) {
        ArcaneColors(
            chipBg = WebChipDark,
            chipSelectedBg = Color(0xFFF1F1F1),   // web .glass-chip-active (dark)
            chipText = Color(0xFF0F0F0F),          // DARK text on the lifted glass lens
            secondaryText = WebText2Dark,
            link = YTBlue,
            navBg = WebBgDark,
            isDark = true,
            bg = WebBgDark,
            surface = WebSurfaceDark,
            surface2 = WebSurface2Dark,
            text = WebTextDark,
            text2 = WebText2Dark,
            line = WebLineDark,
            brand = YTWhite,
            brandText = Color.Black,
            tooltip = WebTooltipDark,
        )
    } else {
        ArcaneColors(
            chipBg = WebChipLight,
            chipSelectedBg = Color(0xFF0F0F0F),    // web .glass-chip-active (light)
            chipText = Color(0xFFFFFFFF),          // WHITE text on the dark lens
            secondaryText = WebText2Light,
            link = Color(0xFF065FD4),
            navBg = WebBgLight,
            isDark = false,
            bg = WebBgLight,
            surface = WebSurfaceLight,
            surface2 = WebSurface2Light,
            text = WebTextLight,
            text2 = WebText2Light,
            line = WebLineLight,
            brand = Color(0xFF0F0F0F),
            brandText = Color.White,
            tooltip = WebTooltipLight,
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalThemeMode provides mode,
        LocalArcaneColors provides arcane,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ArcaneTypography,
            shapes = ArcaneShapes,
            content = content,
        )
    }
}
