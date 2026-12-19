package com.arcane.player.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import org.jetbrains.compose.resources.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.sp
import com.arcane.res.Res
import com.arcane.res.roboto
import org.jetbrains.compose.resources.ExperimentalResourceApi

/**
 * YouTube player theme — every color, dimension and font below is the exact
 * value the official YouTube mobile player uses (the numbers come from the
 * rebuild spec + pixel measurement of the official app screenshots).
 *
 * Font: the BUNDLED Roboto file (composeResources/font/roboto.ttf) — the same
 * family the YouTube app ships. The app theme AND the player use it so the
 * player chrome and the rest of the app render identical glyphs on Android
 * AND iOS (iOS FontFamily.Default is San Francisco, NOT Roboto — the old
 * build's font mismatch).
 */

val YouTubeRed = Color(0xFFFF0000)
val YouTubeScrimTop = Color(0x66000000)          // top gradient black 40%
val YouTubeScrimBottom = Color(0xB3000000)       // bottom gradient rgba(0,0,0,0.7)
val YouTubeSheetBg = Color(0xE6212121)           // settings sheet #212121 @ 90%
val YouTubePanelBg = Color(0xEE212121)           // landscape dropdown panel
val YouTubePillBg = Color(0x8C000000)            // time/chapter pill rgba(0,0,0,0.55)
val YouTubeCenterBg = Color(0x66000000)          // 68dp center circle rgba(0,0,0,0.4)
val YouTubeToastBg = Color(0xE6212121)
val YouTubeText = Color(0xFFFFFFFF)
val YouTubeText2 = Color(0xFFAAAAAA)             // " / total" gray in timestamps
val YouTubeTrack = Color(0x4DFFFFFF)             // buffered rgba(255,255,255,0.3)
val YouTubeTrackBg = Color(0x33FFFFFF)           // unplayed track rgba(255,255,255,0.2)
val YouTubeSwitchOn = YouTubeRed

/**
 * The bundled Roboto — registered once for the normal weight (the single
 * bundled TTF); heavier weights are resolved by the platform's synthetic
 * bold so headings keep YouTube's look on both platforms.
 */
var YouTubeRoboto: FontFamily = FontFamily.Default

/** Styles are rebuilt once the bundled font lands (see [LoadYouTubeFont]). */
var YouTubeTimeStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Medium,
    fontSize = 12.sp,
    letterSpacing = 0.2.sp,
)
var YouTubeTitleStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Bold,
    fontSize = 16.sp,
)
var YouTubeHandleStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Normal,
    fontSize = 12.sp,
)
var YouTubeSheetTitleStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Medium,
    fontSize = 14.sp,
)
var YouTubeSheetValueStyle = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Normal,
    fontSize = 12.sp,
)

private var youtubeFontLoaded = false

/**
 * Loads the BUNDLED Roboto once (first player composition) and rebuilds the
 * shared text styles — the same family the YouTube app ships, on BOTH
 * platforms (iOS FontFamily.Default is San Francisco — the old mismatch).
 * Call at the top of the player composable.
 */
@OptIn(ExperimentalResourceApi::class)
@Composable
fun LoadYouTubeFont() {
    if (youtubeFontLoaded) return
    youtubeFontLoaded = true
    val fam = FontFamily(
        Font(Res.font.roboto, weight = FontWeight.Normal),
        Font(Res.font.roboto, weight = FontWeight.Medium),
        Font(Res.font.roboto, weight = FontWeight.Bold),
    )
    YouTubeRoboto = fam
    YouTubeTimeStyle = YouTubeTimeStyle.copy(fontFamily = fam)
    YouTubeTitleStyle = YouTubeTitleStyle.copy(fontFamily = fam)
    YouTubeHandleStyle = YouTubeHandleStyle.copy(fontFamily = fam)
    YouTubeSheetTitleStyle = YouTubeSheetTitleStyle.copy(fontFamily = fam)
    YouTubeSheetValueStyle = YouTubeSheetValueStyle.copy(fontFamily = fam)
}

/**
 * Dimensions — the spec numbers (48dp control bar, 24dp icons, 16dp spacing,
 * 3dp/5dp progress, 12dp thumb, 68dp center circle, 3000ms auto-hide…).
 */
object YouTubeDims {
    val controlBarHeight: Dp = 48.dp
    val iconSize: Dp = 24.dp
    val iconSpacing: Dp = 16.dp
    val progressNormal: Dp = 3.dp
    val progressActive: Dp = 5.dp
    val progressThumb: Dp = 12.dp
    val centerPlay: Dp = 68.dp
    val centerGlyph: Dp = 40.dp
    val skipGlyph: Dp = 26.dp
    val timePillHeight: Dp = 26.dp
    val autoHideMs = 3000L
    val fadeMs = 300
    val doubleTapMs = 300L
    val swipeVelocity = 300f            // dp/s — swipe-up fullscreen threshold
    val seekStepMs = 10_000L
    val miniPlayerWidth: Dp = 320.dp
    val miniPlayerHeight: Dp = 180.dp
    val miniPlayerMargin: Dp = 16.dp
    val landscapeBarRaise: Dp = 62.dp   // fullscreen seekbar raised above the rail
}

/** Detects the sheet host (kept for the settings sheet presentation). */
val LocalPlayerSheetBg = staticCompositionLocalOf { YouTubeSheetBg }
