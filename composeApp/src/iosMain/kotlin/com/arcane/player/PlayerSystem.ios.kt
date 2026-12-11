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
<<<<<<< HEAD
=======
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
>>>>>>> main
import platform.AVKit.AVPlayerViewController
import platform.Foundation.NSError
import platform.UIKit.UIScreen

<<<<<<< HEAD
=======
/** The most recent engine surface — lets the brightness/volume expect fns reach AVPlayer. */
internal var activeAvEngine: AVPlayerEngine? = null

>>>>>>> main
/** iOS video surface — native AVPlayerViewController (no WebView). */
@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun PlayerSurface(engine: PlayerEngine, modifier: Modifier) {
    val avEngine = engine as? AVPlayerEngine ?: return
<<<<<<< HEAD
=======
    val zoom by engine.zoomMode.collectAsState()
    activeAvEngine = avEngine
>>>>>>> main
    UIKitViewController(
        factory = {
            val vc = AVPlayerViewController()
            vc.player = avEngine.player
            vc.showsPlaybackControls = false
<<<<<<< HEAD
            vc
        },
        update = { vc ->
            // aspect-fit by default; rotation and layout handled natively
=======
            // PiP affordance — the system shows the PiP control when the
            // entitlement/session allow it (meTube parity)
            runCatching { vc.allowsPictureInPicturePlayback = true }
            vc
        },
        update = { vc ->
            // PinchZoomLayout snap: fit ↔ fill (meTube animateResizeMode parity)
            runCatching {
                vc.videoGravity =
                    if (zoom == "fill" || zoom == "zoom") AVLayerVideoGravityResizeAspectFill
                    else AVLayerVideoGravityResizeAspect
            }
>>>>>>> main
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
<<<<<<< HEAD
    // AVPlayer volume is engine-side (per-playback)
}

actual fun getMediaVolume(): Float = 1f
=======
    // meTube SwipeLevels parity — the volume swipe drives the player's own
    // volume (AVPlayer per-playback volume; iOS has no STREAM_MUSIC API)
    runCatching {
        activeAvEngine?.setVolume(value.coerceIn(0f, 1f))
    }
}

actual fun getMediaVolume(): Float =
    activeAvEngine?.let { runCatching { it.state.value.volume }.getOrDefault(1f) } ?: 1f
>>>>>>> main

@OptIn(ExperimentalForeignApi::class)
actual fun enterImmersiveFullscreen() {
    // Screen keeps playing via AVAudioSession; orientation support comes
    // from Info.plist (portrait + both landscapes).
}

@OptIn(ExperimentalForeignApi::class)
actual fun exitImmersiveFullscreen() {
    runCatching { /* orientation restored by Info.plist defaults */ }
}

actual fun tryEnterPip(): Boolean = false  // AVPictureInPictureController wired in Swift layer

actual fun isPipSupported(): Boolean = false

actual fun playerHaptic() {
    // Taptic feedback wired through the Swift layer
}
