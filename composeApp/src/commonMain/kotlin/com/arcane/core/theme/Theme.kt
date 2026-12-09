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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * ARCANE theme — same theme family as the ytkace YouTube experience:
 * YouTube dark palette (#0F0F0F background, #FF0000 accent, Roboto type),
 * with the ytkace OLED mode (pure black) option.
 */

val YTRed = Color(0xFFFF0033)          // ARCANE red accent (YouTube-red family)
val YTRedDark = Color(0xFFCC0026)
val YTBg = Color(0xFF0F0F0F)           // YouTube dark background
val YTBgElevated = Color(0xFF212121)   // YouTube dark surface
val YTCard = Color(0xFF1F1F1F)
val YTChip = Color(0xFF272727)
val YTChipSelected = Color(0xFFFFFFFF)
val YTTextSecondary = Color(0xFFAAAAAA)
val YTDivider = Color(0xFF303030)
val YTOled = Color(0xFF000000)
val YTWhite = Color(0xFFFFFFFF)
val YTBlue = Color(0xFF3EA6FF)         // YouTube link blue
val YTGreen = Color(0xFF2BA640)

val LightBg = Color(0xFFFFFFF0)        // YouTube light background (slight cream)
val LightSurface = Color(0xFFFFFFFF)
val LightChip = Color(0xFFF2F2F2)
val LightTextSecondary = Color(0xFF606060)
val LightDivider = Color(0xFFE5E5E5)

/** App theme mode: "dark" | "light" | "oled" | "system" */
val LocalThemeMode = staticCompositionLocalOf { "dark" }

// Roboto — YouTube's typeface. On Android FontFamily.Default IS Roboto;
// the bundled roboto.ttf serves iOS (loaded via platform font registration).
val Roboto: FontFamily = FontFamily.Default

val ArcaneTypography: Typography = Typography(
    displayLarge = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Medium, fontSize = 57.sp, lineHeight = 64.sp),
    displayMedium = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Medium, fontSize = 45.sp, lineHeight = 52.sp),
    displaySmall = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Medium, fontSize = 36.sp, lineHeight = 44.sp),
    headlineLarge = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Medium, fontSize = 32.sp, lineHeight = 40.sp),
    headlineMedium = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Medium, fontSize = 28.sp, lineHeight = 36.sp),
    headlineSmall = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Medium, fontSize = 24.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.15.sp),
    titleSmall = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.5.sp),
    bodyMedium = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.25.sp),
    bodySmall = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.4.sp),
    labelLarge = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp),
    labelMedium = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp),
    labelSmall = TextStyle(fontFamily = Roboto, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp),
)

private fun darkScheme(oled: Boolean): ColorScheme = darkColorScheme(
    primary = YTRed,
    onPrimary = Color.White,
    primaryContainer = YTRedDark,
    onPrimaryContainer = Color.White,
    secondary = YTBlue,
    onSecondary = Color.Black,
    background = if (oled) YTOled else YTBg,
    onBackground = YTWhite,
    surface = if (oled) YTOled else YTBg,
    onSurface = YTWhite,
    surfaceVariant = if (oled) Color(0xFF101010) else YTBgElevated,
    onSurfaceVariant = YTTextSecondary,
    surfaceContainer = if (oled) Color(0xFF0A0A0A) else YTBgElevated,
    surfaceContainerHigh = if (oled) Color(0xFF141414) else Color(0xFF282828),
    surfaceContainerHighest = if (oled) Color(0xFF1A1A1A) else Color(0xFF303030),
    surfaceContainerLow = if (oled) YTOled else Color(0xFF1A1A1A),
    surfaceContainerLowest = if (oled) YTOled else Color(0xFF0D0D0D),
    surfaceTint = Color.Transparent,
    error = Color(0xFFFF5252),
    outline = YTDivider,
    outlineVariant = if (oled) Color(0xFF222222) else YTDivider,
    inverseSurface = Color(0xFFF2F2F2),
    inverseOnSurface = Color(0xFF0F0F0F),
    scrim = Color(0x99000000),
)

private fun lightScheme(): ColorScheme = lightColorScheme(
    primary = YTRed,
    onPrimary = Color.White,
    secondary = YTBlue,
    background = LightBg,
    onBackground = Color(0xFF0F0F0F),
    surface = LightSurface,
    onSurface = Color(0xFF0F0F0F),
    surfaceVariant = Color(0xFFF2F2F2),
    onSurfaceVariant = LightTextSecondary,
    surfaceContainer = LightSurface,
    surfaceContainerHigh = Color(0xFFF8F8F8),
    surfaceContainerHighest = Color(0xFFEEEEEE),
    surfaceContainerLow = Color(0xFFF8F8F8),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceTint = Color.Transparent,
    error = Color(0xFFD93025),
    outline = LightDivider,
    outlineVariant = LightDivider,
    scrim = Color(0x99000000),
)

/**
 * Liquid Glass design tokens — iOS 26/27 calibrated (ported from
 * sdegenaar/liquid_glass_widgets). Glass is reserved for FLOATING CHROME
 * (bars, tab bar, sheets, menus, controls); scrolling content stays flat.
 * Radii system: 8 small / 16 standard / 20 large / 26 continuous cards.
 */
object LiquidGlass {
    // fills — translucent glass over content (dark / light)
    const val FILL_DARK_ALPHA = 0.68f          // glass-nav chrome fill
    const val FILL_LIGHT_ALPHA = 0.66f
    const val BAR_DARK_ALPHA = 0.72f           // pinned top-bar fill
    const val BAR_LIGHT_ALPHA = 0.74f
    const val MENU_DARK_ALPHA = 0.82f          // sheets / menus / dialogs
    const val MENU_LIGHT_ALPHA = 0.84f
    const val CHIP_DARK_ALPHA = 0.24f          // tertiary fill (767680)
    const val CHIP_LIGHT_ALPHA = 0.12f

    // specular rim — light angle 135° upper-left, n=16 highlight
    val RimDark = Color(0x16000000)            // inset stroke
    val RimDarkHighlight = Color(0x29FFFFFF)   // top rim highlight
    val RimLight = Color(0x0F000000)
    val RimLightHighlight = Color(0xD9FFFFFF)

    // elevation 6% black 8px/2px + contact 2% black 2px/1px (scaled for dark chrome)
    val ShadowDark = Color(0x73000000)
    val ShadowLight = Color(0x2E000000)
    val ContactDark = Color(0x33000000)
    val ContactLight = Color(0x14000000)

    // barrier — iOS 26 uses 54% black over modals
    val Barrier = Color(0x8A000000)

    // radii
    val RadiusSmall = 8.dp
    val RadiusStandard = 16.dp
    val RadiusLarge = 20.dp
    val RadiusCard = 26.dp

    // motion — press lift 150ms in / 60ms out, materialize 250ms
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

/** Extra semantic colors used across screens. */
data class ArcaneColors(
    val chipBg: Color,
    val chipSelectedBg: Color,
    val chipText: Color,
    val secondaryText: Color,
    val link: Color,
    val navBg: Color,
    val isDark: Boolean,
    /** Accent from the meetube palette (Settings → Appearance); YTRed by default. */
    val accent: Color = YTRed,
    val accentDeep: Color = YTRedDark,
)

val LocalArcaneColors = staticCompositionLocalOf {
    ArcaneColors(YTChip, YTChipSelected, YTWhite, YTTextSecondary, YTBlue, YTBg, true)
}

@Composable
fun ArcaneTheme(
    mode: String = "dark",
    accentId: String = "ember",
    content: @Composable () -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val scheme = when (mode) {
        "light" -> lightScheme()
        "oled" -> darkScheme(oled = true)
        "system" -> if (dark) darkScheme(false) else lightScheme()
        else -> darkScheme(false)
    }
    val isDark = mode != "light" && (mode == "dark" || mode == "oled" || dark)
    // meetube accent palettes — ember keeps ARCANE's YouTube-red family
    val accent = if (accentId == "ember" || accentId.isEmpty()) YTRed
        else com.arcane.core.theme.Accents.byId(accentId).start
    val accentDeep = if (accentId == "ember" || accentId.isEmpty()) YTRedDark
        else com.arcane.core.theme.Accents.byId(accentId).end
    val arcane = if (isDark) {
        ArcaneColors(
            chipBg = if (mode == "oled") Color(0xFF1A1A1A) else YTChip,
            chipSelectedBg = YTChipSelected,
            chipText = if (mode == "oled") YTWhite else YTWhite,
            secondaryText = YTTextSecondary,
            link = YTBlue,
            navBg = if (mode == "oled") YTOled else YTBg,
            isDark = true,
            accent = accent,
            accentDeep = accentDeep,
        )
    } else {
        ArcaneColors(
            chipBg = LightChip,
            chipSelectedBg = Color(0xFF0F0F0F),
            chipText = Color(0xFF0F0F0F),
            secondaryText = LightTextSecondary,
            link = Color(0xFF065FD4),
            navBg = LightSurface,
            isDark = false,
            accent = accent,
            accentDeep = accentDeep,
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalThemeMode provides mode,
        LocalArcaneColors provides arcane,
    ) {
        MaterialTheme(
            colorScheme = scheme.copy(primary = accent),
            typography = ArcaneTypography,
            shapes = ArcaneShapes,
            content = content,
        )
    }
}
