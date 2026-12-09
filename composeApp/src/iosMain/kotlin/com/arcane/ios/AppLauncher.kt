package com.arcane.ios

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionModeMoviePlayback
import platform.Foundation.NSStringFromClass
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDelegateProtocol
import platform.UIKit.UIApplicationMain
import platform.UIKit.UIScreen
import platform.UIKit.UIWindow

/**
 * Pure-Kotlin iOS bootstrap — the ARCANE executable IS the app.
 * No Xcode, no WebView, no Capacitor: UIApplicationMain drives a native
 * UIWindow whose root is the Compose Multiplatform UI (shared codebase).
 */
@OptIn(ExperimentalForeignApi::class)
class ArcaneAppDelegate : NSObject(), UIApplicationDelegateProtocol {

    private var window: UIWindow? = null

    override fun application(
        application: UIApplication,
        didFinishLaunchingWithOptions: Map<Any?, *>?,
    ): Boolean {
        // ytkace-style startup: keep the app playback-ready in background.
        runCatching {
            AVAudioSession.sharedInstance().setCategory(
                AVAudioSessionCategoryPlayback,
                AVAudioSessionModeMoviePlayback,
                0uL,
                null,
            )
        }
        val root = MainViewController()
        val w = UIWindow(frame = UIScreen.mainScreen.bounds)
        w.rootViewController = root
        w.makeKeyAndVisible()
        window = w
        return true
    }
}

@OptIn(ExperimentalForeignApi::class)
fun main() {
    UIApplicationMain(0, null, null, NSStringFromClass(ArcaneAppDelegate::class))
}
