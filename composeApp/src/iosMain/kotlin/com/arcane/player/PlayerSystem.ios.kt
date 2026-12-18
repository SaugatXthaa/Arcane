package com.arcane.player

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitViewController
import com.arcane.ios.HostHolder
import com.arcane.ios.StatusBarVisibility
import com.arcane.ios.dismissStatusBarCover
import com.arcane.ios.presentStatusBarCover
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
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.UIKit.UIApplication
import platform.UIKit.UIInterfaceOrientationMaskLandscape
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UISceneActivationStateForegroundActive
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
/*                                                                      */
/* v3.45 fix — fullscreen used to silently do nothing on iOS: the old   */
/* scene lookup went through UIApplication.keyWindow, which Apple has   */
/* deprecated since iOS 13 and which returns nil for scene-based apps   */
/* (Compose Multiplatform apps are scene-based). With no scene the      */
/* landscape request was never issued, so the fullscreen button only    */
/* made the inline video bigger instead of rotating. The lookup now     */
/* walks the app's connected scenes directly (foreground-active first)  */
/* and falls back to keyWindow for the pre-scene path, and the status   */
/* bar is hidden while fullscreen is up (SwiftUI shell applies it; the  */
/* Xcode path) — the same immersive treatment as Android.               */
/* ------------------------------------------------------------------ */

@OptIn(ExperimentalForeignApi::class)
private fun majorIosVersion(): Int = runCatching {
    val v = NSProcessInfo.processInfo.operatingSystemVersion
    v.useContents { majorVersion.toInt() }
}.getOrDefault(16)

/** The app's window scene — foreground-active scene first, then any scene,
 *  then the legacy keyWindow scene. Never relies on keyWindow alone. */
@OptIn(ExperimentalForeignApi::class)
private fun appWindowScene(): UIWindowScene? = runCatching {
    val app = UIApplication.sharedApplication
    var fallback: UIWindowScene? = null
    for (raw in app.connectedScenes) {
        val scene = raw as? UIWindowScene ?: continue
        if (scene.activationState == UISceneActivationStateForegroundActive) return@runCatching scene
        if (fallback == null) fallback = scene
    }
    fallback ?: app.keyWindow?.windowScene
}.getOrNull()

/** iOS 16+ geometry request (landscape <-> portrait, YouTube fullscreen). */
private fun requestOrientation(mask: ULong) {
    val scene = appWindowScene() ?: return
    if (majorIosVersion() < 16) return
    runCatching {
        val prefs = UIWindowSceneGeometryPreferencesIOS(interfaceOrientations = mask)
        scene.requestGeometryUpdateWithPreferences(prefs) { _: NSError? -> }
    }
}

/** Status bar visibility — the flag is applied by the SwiftUI shell
 *  (ArcaneApp.swift reads MainViewControllerKt.isStatusBarHidden() and uses
 *  the modern statusBarHidden modifier; the deprecated UIApplication global
 *  is no longer available in current Kotlin/Native bindings). */
private fun setStatusBarHidden(hidden: Boolean) {
    com.arcane.ios.StatusBarVisibility.hidden = hidden
}

@OptIn(ExperimentalForeignApi::class)
actual fun enterImmersiveFullscreen(mediaLandscape: Boolean) {
    // YouTube parity: landscape media rotates to landscape; portrait media
    // keeps the phone upright (spec). The Compose layout was already reflowed
    // to fill the whole screen by the WatchScreen host.
    setStatusBarHidden(true)
    StatusBarVisibility.landscape = mediaLandscape
    // The invisible cover takes the status-bar authority (the child-VC
    // category properties are not overridable from Kotlin/Native — see
    // StatusBarCoverController). Both mechanisms run together.
    presentStatusBarCover()
    // Primary path: the host view controller re-asks UIKit with the delegate
    // + view-controller answers in place (this is what actually rotates the
    // window). The scene geometry request below stays as a second kick.
    HostHolder.host?.apply {
        refreshPlayerOrientation()
    }
    requestOrientation(
        if (mediaLandscape) UIInterfaceOrientationMaskLandscape
        else UIInterfaceOrientationMaskPortrait,
    )
}

@OptIn(ExperimentalForeignApi::class)
actual fun exitImmersiveFullscreen() {
    setStatusBarHidden(false)
    StatusBarVisibility.landscape = false
    dismissStatusBarCover()
    HostHolder.host?.apply {
        refreshPlayerOrientation()
    }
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

/* ------------------------------------------------------------------ */
/* v3.41 bridges — skip sound, clipboard, OS share sheet, Photos save,  */
/* backup export.                                                       */
/* ------------------------------------------------------------------ */

actual fun playSkipSound() {
    runCatching {
        platform.AudioToolbox.AudioServicesPlaySystemSound(1104u) // key-click blip
    }
}

actual fun copyToClipboard(label: String, text: String) {
    runCatching {
        platform.UIKit.UIPasteboard.generalPasteboard.string = text
    }
}

actual fun getClipboardText(): String? = runCatching {
    platform.UIKit.UIPasteboard.generalPasteboard.string
}.getOrNull()

/** UIActivityViewController — items presented from the window root controller. */
@OptIn(ExperimentalForeignApi::class)
private fun presentSheet(items: List<Any?>) {
    runCatching {
        val root = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return
        val ctrl = platform.UIKit.UIActivityViewController(
            activityItems = items,
            applicationActivities = null,
        )
        root.presentViewController(ctrl, animated = true, completion = null)
    }
}

actual fun shareText(title: String, text: String) {
    presentSheet(listOf(text))
}

@OptIn(ExperimentalForeignApi::class)
actual fun shareFile(title: String, filePath: String, mime: String): Boolean = runCatching {
    val url = platform.Foundation.NSURL.fileURLWithPath(filePath)
    if (!platform.Foundation.NSFileManager.defaultManager.fileExistsAtPath(url.path ?: "")) {
        return@runCatching false
    }
    presentSheet(listOf(url))
    true
}.getOrDefault(false)

@OptIn(ExperimentalForeignApi::class)
actual fun saveToGallery(title: String, filePath: String, isVideo: Boolean): Boolean = runCatching {
    val library = platform.Photos.PHPhotoLibrary.sharedPhotoLibrary()
    val status = platform.Photos.PHPhotoLibrary.authorizationStatusForAccessLevel(
        platform.Photos.PHAccessLevelAddOnly,
    )
    fun saveNow() {
        library.performChanges(
            {
                val url = platform.Foundation.NSURL.fileURLWithPath(filePath)
                if (isVideo) {
                    platform.Photos.PHAssetChangeRequest.creationRequestForAssetFromVideoAtFileURL(url)
                } else {
                    platform.Photos.PHAssetChangeRequest.creationRequestForAssetFromImageAtFileURL(url)
                }
            },
            completionHandler = { _, _ -> },
        )
    }
    when (status) {
        platform.Photos.PHAuthorizationStatusAuthorized -> { saveNow(); true }
        platform.Photos.PHAuthorizationStatusNotDetermined -> {
            platform.Photos.PHPhotoLibrary.requestAuthorizationForAccessLevel(
                platform.Photos.PHAccessLevelAddOnly,
            ) { _ -> saveNow() }
            true
        }
        else -> false
    }
}.getOrDefault(false)

@OptIn(ExperimentalForeignApi::class)
actual fun exportTextFile(name: String, content: String): String? = runCatching {
    val docs = platform.Foundation.NSSearchPathForDirectoriesInDomains(
        platform.Foundation.NSDocumentDirectory,
        platform.Foundation.NSUserDomainMask,
        true,
    ).firstOrNull() as? String ?: return@runCatching null
    val path = "$docs/$name"
    val ok = NSString.create(string = content).writeToFile(
        path,
        true,
        NSUTF8StringEncoding,
        null,
    )
    if (ok) path else null
}.getOrNull()

/* ------------------------------------------------------------------ */
/* Lock-screen controls — MPNowPlayingInfoCenter + MPRemoteCommandCenter */
/* (the ytkace "lock screen skip" feature on iOS). Commands are installed*/
/* once per process and always act on the current engine.               */
/* ------------------------------------------------------------------ */

object IosNowPlaying {
    private var current: AVPlayerEngine? = null
    private var commandsInstalled = false

    fun update(engine: AVPlayerEngine, lockScreenSkip: Boolean) {
        current = engine
        val center = platform.MediaPlayer.MPNowPlayingInfoCenter.defaultCenter()
        if (!lockScreenSkip) {
            center.nowPlayingInfo = null
            return
        }
        installCommands()
        val s = engine.state.value
        if (s.durationMs <= 0) return
        runCatching {
            val info: Map<Any?, Any?> = mapOf(
                platform.MediaPlayer.MPMediaItemPropertyTitle to (s.title.ifBlank { "ARCANE" }),
                platform.MediaPlayer.MPMediaItemPropertyArtist to s.episodeLabel,
                platform.MediaPlayer.MPMediaItemPropertyPlaybackDuration to (s.durationMs / 1000.0),
                platform.MediaPlayer.MPNowPlayingInfoPropertyElapsedPlaybackTime to (s.positionMs / 1000.0),
                platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackRate to
                    (if (s.playing) s.speed.toDouble() else 0.0),
            )
            center.nowPlayingInfo = info
        }
    }

    private fun installCommands() {
        if (commandsInstalled) return
        commandsInstalled = true
        val center = platform.MediaPlayer.MPRemoteCommandCenter.sharedCommandCenter()
        fun handle(action: (AVPlayerEngine) -> Unit): (platform.MediaPlayer.MPRemoteCommandEvent?) ->
            platform.MediaPlayer.MPRemoteCommandHandlerStatus =
            { _ ->
                val e = current
                if (e == null) {
                    platform.MediaPlayer.MPRemoteCommandHandlerStatusCommandFailed
                } else {
                    action(e)
                    platform.MediaPlayer.MPRemoteCommandHandlerStatusSuccess
                }
            }
        runCatching {
            center.togglePlayPauseCommand.addTargetWithHandler(handle { it.togglePlayPause() })
            center.playCommand.addTargetWithHandler(handle { it.play() })
            center.pauseCommand.addTargetWithHandler(handle { it.pause() })
            runCatching { center.skipForwardCommand.preferredIntervals = listOf(10.0) }
            center.skipForwardCommand.addTargetWithHandler(handle { it.seekBy(10_000) })
            runCatching { center.skipBackwardCommand.preferredIntervals = listOf(10.0) }
            center.skipBackwardCommand.addTargetWithHandler(handle { it.seekBy(-10_000) })
            center.nextTrackCommand.addTargetWithHandler(handle { it.seekBy(30_000) })
            center.previousTrackCommand.addTargetWithHandler(handle { it.seekBy(-30_000) })
        }
    }

    fun clear() {
        current = null
        runCatching { platform.MediaPlayer.MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = null }
    }
}
