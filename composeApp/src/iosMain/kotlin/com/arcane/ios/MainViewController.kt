package com.arcane.ios

import androidx.compose.ui.window.ComposeUIViewController
import com.arcane.ui.App
import platform.UIKit.UIViewController

/** Status bar visibility requested by the player's fullscreen mode — read by
 *  the Swift shell through isStatusBarHidden() (YouTube hides the bar while
 *  fullscreen). The old UIApplication.setStatusBarHidden global is deprecated
 *  since iOS 13 and no longer present in current Kotlin/Native bindings, so
 *  the visibility is applied by the SwiftUI shell instead (ArcaneApp.swift). */
object StatusBarVisibility {
    var hidden: Boolean = false
}

/** Swift-side accessor — ArcaneApp.swift polls this to apply the status bar
 *  visibility with the modern SwiftUI statusBarHidden modifier. */
fun isStatusBarHidden(): Boolean = StatusBarVisibility.hidden

/**
 * iOS entry — creates the Compose Multiplatform root view controller.
 * Exported through ComposeApp.framework for the Swift app shell
 * (ArcaneApp.swift calls MainViewControllerKt.MainViewController()).
 */
fun MainViewController(): UIViewController = ComposeUIViewController(configure = {}) {
    App()
}
