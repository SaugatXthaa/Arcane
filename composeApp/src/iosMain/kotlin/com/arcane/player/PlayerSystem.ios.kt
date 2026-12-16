package com.arcane.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.arcane.playback.WebViewPlayerEngine
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSError
import platform.Foundation.NSProcessInfo
import platform.UIKit.UIApplication
import platform.UIKit.UIInterfaceOrientationMaskLandscape
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UIWindowScene
import platform.UIKit.UIWindowSceneGeometryPreferencesIOS
import platform.UIKit.UIScreen

/** The most recent engine surface — lets the volume expect fn reach the WebView. */
internal var activeWebEngine: WebViewPlayerEngine? = null

/**
 * iOS video surface — hosts the WebViewPlayerEngine's WKWebView (the bundled
 * :ytplayer replica). The same WKWebView instance is re-parented between the
 * watch page and the floating mini window so playback never restarts.
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun PlayerSurface(engine: PlayerEngine, modifier: Modifier) {
    val webEngine = engine as? WebViewPlayerEngine ?: return
    activeWebEngine = webEngine
    androidx.compose.ui.viewinterop.UIKitView(
        factory = {
            webEngine.webView.apply {
                runCatching { setFrame(CGRectMake(0.0, 0.0, 1.0, 1.0)) }
            }
        },
        modifier = modifier,
    )
}

actual fun setSystemBrightness(value: Float) {
    runCatching {
        UIScreen.mainScreen.brightness = value.toDouble().coerceIn(0.01, 1.0)
    }
}

actual fun getSystemBrightness(): Float =
    runCatching { UIScreen.mainScreen.brightness.toFloat() }.getOrDefault(0.5f)

actual fun setMediaVolume(value: Float) {
    // The volume swipe drives the web player's own element volume
    // (iOS has no STREAM_MUSIC API; MPVolumeView is not needed — the replica
    // renders its own slider and the element volume IS the media volume).
    runCatching {
        activeWebEngine?.setVolume(value.coerceIn(0f, 1f))
    }
}

actual fun getMediaVolume(): Float =
    activeWebEngine?.let { runCatching { it.state.value.volume }.getOrDefault(1f) } ?: 1f

/* ------------------------------------------------------------------ */
/* Fullscreen — real geometry change (YouTube full display parity)      */
/* ------------------------------------------------------------------ */

@OptIn(ExperimentalForeignApi::class)
private fun majorIosVersion(): Int = runCatching {
    val v = NSProcessInfo.processInfo.operatingSystemVersion
    v.useContents { majorVersion.toInt() }
}.getOrDefault(16)

@OptIn(ExperimentalForeignApi::class)
private fun keyWindowScene(): UIWindowScene? =
    runCatching { UIApplication.sharedApplication.keyWindow?.windowScene }.getOrNull()

/** iOS 16+ geometry request (landscape <-> portrait, YouTube fullscreen). */
private fun requestOrientation(mask: ULong) {
    if (majorIosVersion() < 16) return
    val scene = keyWindowScene() ?: return
    runCatching {
        val prefs = UIWindowSceneGeometryPreferencesIOS(interfaceOrientations = mask)
        scene.requestGeometryUpdateWithPreferences(prefs) { _: NSError? -> }
    }
}

@OptIn(ExperimentalForeignApi::class)
actual fun enterImmersiveFullscreen() {
    // landscape just like YouTube's fullscreen button; the page reflowed to
    // fill the whole screen via the fullscreen bridge event
    requestOrientation(UIInterfaceOrientationMaskLandscape)
}

@OptIn(ExperimentalForeignApi::class)
actual fun exitImmersiveFullscreen() {
    requestOrientation(UIInterfaceOrientationMaskPortrait)
}

/* ------------------------------------------------------------------ */
/* PiP — WKWebView content cannot feed AVKit's PiP controller.          */
/* The in-app floating window (MiniPlayer) is the PiP path on iOS.      */
/* ------------------------------------------------------------------ */

actual fun tryEnterPip(): Boolean = false

actual fun isPipSupported(): Boolean = false

actual fun playerHaptic() {
    // Taptic feedback is a no-op in the framework-free single-binary IPA
    // (previous builds shipped it the same way)
}

