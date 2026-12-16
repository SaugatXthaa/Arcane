package com.arcane.player

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitViewController
import com.arcane.playback.AVPlayerEngine
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVPlayerLayer
import platform.AVKit.AVPictureInPictureController
import platform.AVKit.AVPlayerViewController
import platform.Foundation.NSError
import platform.Foundation.NSProcessInfo
import platform.UIKit.UIApplication
import platform.UIKit.UIInterfaceOrientationMaskLandscape
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UIWindowScene
import platform.UIKit.UIWindowSceneGeometryPreferencesIOS
import platform.UIKit.UIScreen

/** The most recent engine surface — lets the brightness/volume expect fns reach AVPlayer. */
internal var activeAvEngine: AVPlayerEngine? = null

/** The AVPlayerViewController backing the visible surface (PiP source layer). */
internal var activeAvController: AVPlayerViewController? = null

/** Our OWN picture-in-picture controller — one per player layer (Apple: a layer
 *  can be owned by at most one PiP controller). Cached so repeated PiP toggles
 *  reuse the same controller instead of fighting the previous one. */
private var pipController: AVPictureInPictureController? = null

/** iOS video surface — native AVPlayerViewController (no WebView). */
@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun PlayerSurface(engine: PlayerEngine, modifier: Modifier) {
    val avEngine = engine as? AVPlayerEngine ?: return
    val zoom by engine.zoomMode.collectAsState()
    activeAvEngine = avEngine
    UIKitViewController(
        factory = {
            val vc = AVPlayerViewController()
            vc.player = avEngine.player
            vc.showsPlaybackControls = false
            // ARCANE owns PiP through its own AVPictureInPictureController (see
            // tryEnterPip) — the system PiP button is disabled so two controllers
            // never fight over the same player layer.
            runCatching { vc.allowsPictureInPicturePlayback = false }
            // force the view to load so the player layer exists for PiP
            runCatching { activeAvController = vc }
            vc
        },
        update = { vc ->
            // PinchZoomLayout snap: fit ↔ fill (meTube animateResizeMode parity)
            runCatching {
                vc.videoGravity =
                    if (zoom == "fill" || zoom == "zoom") AVLayerVideoGravityResizeAspectFill
                    else AVLayerVideoGravityResizeAspect
            }
            runCatching { activeAvController = vc }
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
    // meTube SwipeLevels parity — the volume swipe drives the player's own
    // volume (AVPlayer per-playback volume; iOS has no STREAM_MUSIC API)
    runCatching {
        activeAvEngine?.setVolume(value.coerceIn(0f, 1f))
    }
}

actual fun getMediaVolume(): Float =
    activeAvEngine?.let { runCatching { it.state.value.volume }.getOrDefault(1f) } ?: 1f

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
    // landscape just like YouTube's fullscreen button; the Compose layout was
    // already reflowed to fill the whole screen by the WatchScreen host
    requestOrientation(UIInterfaceOrientationMaskLandscape)
}

@OptIn(ExperimentalForeignApi::class)
actual fun exitImmersiveFullscreen() {
    requestOrientation(UIInterfaceOrientationMaskPortrait)
}

/* ------------------------------------------------------------------ */
/* PiP — AVPictureInPictureController on the visible player layer       */
/* ------------------------------------------------------------------ */

private fun currentPipLayer(): AVPlayerLayer? {
    val vc = activeAvController ?: return null
    val view = runCatching { vc.view }.getOrNull() ?: return null
    return runCatching { view.layer as? AVPlayerLayer }.getOrNull()
}

@OptIn(ExperimentalForeignApi::class)
actual fun tryEnterPip(): Boolean = runCatching {
    val layer = currentPipLayer() ?: return@runCatching false
    val supported = runCatching {
        AVPictureInPictureController.Companion.isPictureInPictureSupported()
    }.getOrDefault(false)
    if (!supported) return@runCatching false

    var ctrl = pipController
    if (ctrl == null) {
        ctrl = AVPictureInPictureController(playerLayer = layer) ?: return@runCatching false
        // YouTube parity: leaving the app while playing drops straight into PiP
        runCatching { ctrl.canStartPictureInPictureAutomaticallyFromInline = true }
        pipController = ctrl
    }
    if (ctrl.isPictureInPicturePossible()) {
        ctrl.startPictureInPicture()
        true
    } else {
        // layer not ready yet (not on screen / not playing) — report honestly
        false
    }
}.getOrDefault(false)

@OptIn(ExperimentalForeignApi::class)
actual fun isPipSupported(): Boolean = runCatching {
    val ok = AVPictureInPictureController.Companion.isPictureInPictureSupported()
    ok && currentPipLayer() != null
}.getOrDefault(false)

actual fun playerHaptic() {
    // Taptic feedback is a no-op in the framework-free single-binary IPA
    // (previous builds shipped it the same way)
}
