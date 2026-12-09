package com.arcane.ios

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCClass
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionModeMoviePlayback
import platform.Foundation.NSStringFromClass
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDelegateProtocol
import platform.UIKit.UIApplicationMain
import platform.UIKit.UIScreen
import platform.UIKit.UIWindow
import platform.darwin.NSObject

/**
 * Pure-Kotlin iOS bootstrap — the ARCANE executable IS the app.
 * No Xcode, no WebView, no Capacitor: UIApplicationMain drives a native
 * UIWindow whose root is the Compose Multiplatform UI (shared codebase).
 */
@OptIn(ExperimentalForeignApi::class)
class ArcaneAppDelegate : NSObject(), UIApplicationDelegateProtocol {

    private var mainWindow: UIWindow? = null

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
        mainWindow = w
        // feed the legacy lifecycle window, if the runtime expects it
        runCatching { (this as UIApplicationDelegateProtocol).window = w }
        return true
    }
}

@OptIn(ExperimentalForeignApi::class)
fun main() {
    val appDelegateClass: ObjCClass = ArcaneAppDelegate::class as ObjCClass
    UIApplicationMain(0, null, null, NSStringFromClass(appDelegateClass))
}
