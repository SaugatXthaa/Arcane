package com.arcane.ios

import androidx.compose.ui.window.ComposeUIViewController
import com.arcane.ui.App
import platform.UIKit.UIViewController

/**
 * iOS entry — creates the Compose Multiplatform root view controller.
 * Exported through ComposeApp.framework for the Swift app shell
 * (ArcaneApp.swift calls MainViewControllerKt.MainViewController()).
 */
fun MainViewController(): UIViewController = ComposeUIViewController(configure = {}) {
    App()
}
