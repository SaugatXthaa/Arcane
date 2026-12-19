package com.arcane.player

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.AVPlayerLayer
import platform.AVKit.AVPictureInPictureController
import platform.AVKit.AVPlayerViewController

/**
 * PiPController — the iOS picture-in-picture bridge (rebuild spec:
 * `iosMain/engine/PiPController.kt`). One AVPictureInPictureController per
 * player layer (Apple: a layer can be owned by at most one PiP controller),
 * cached so repeated PiP toggles reuse the same controller, with
 * canStartPictureInPictureAutomaticallyFromInline for the YouTube
 * "leave the app while playing → PiP" behavior.
 */
object IosPipController {

    /** Our OWN picture-in-picture controller — cached per process. */
    private var pipController: AVPictureInPictureController? = null

    /** Keep the freshest visible player view controller (PiP source layer). */
    private var activeController: AVPlayerViewController? = null

    fun attach(vc: AVPlayerViewController) {
        activeController = vc
    }

    private fun currentPipLayer(): AVPlayerLayer? {
        val vc = activeController ?: return null
        val view = runCatching { vc.view }.getOrNull() ?: return null
        return runCatching { view.layer as? AVPlayerLayer }.getOrNull()
    }

    fun isSupported(): Boolean = runCatching {
        AVPictureInPictureController.Companion.isPictureInPictureSupported() &&
            currentPipLayer() != null
    }.getOrDefault(false)

    @OptIn(ExperimentalForeignApi::class)
    fun enter(): Boolean = runCatching {
        val layer = currentPipLayer() ?: return@runCatching false
        val supported = runCatching {
            AVPictureInPictureController.Companion.isPictureInPictureSupported()
        }.getOrDefault(false)
        if (!supported) return@runCatching false

        var ctrl = pipController
        if (ctrl == null) {
            ctrl = AVPictureInPictureController(playerLayer = layer) ?: return@runCatching false
            runCatching { ctrl.canStartPictureInPictureAutomaticallyFromInline = true }
            pipController = ctrl
        }
        if (ctrl.isPictureInPicturePossible()) {
            ctrl.startPictureInPicture()
            true
        } else {
            false
        }
    }.getOrDefault(false)
}

actual fun tryEnterPip(): Boolean = IosPipController.enter()

actual fun isPipSupported(): Boolean = IosPipController.isSupported()
