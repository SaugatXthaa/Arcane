package com.arcane.ios

import androidx.compose.ui.window.ComposeUIViewController
import com.arcane.ui.App
import platform.Foundation.NSError
import platform.UIKit.UIApplication
import platform.UIKit.UIInterfaceOrientationMask
import platform.UIKit.UIInterfaceOrientationMaskLandscapeLeft
import platform.UIKit.UIInterfaceOrientationMaskLandscapeRight
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIStatusBarStyle
import platform.UIKit.UIStatusBarStyleLightContent
import platform.UIKit.UIViewController
import platform.UIKit.UIWindowScene
import platform.UIKit.UIWindowSceneGeometryPreferencesIOS
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents

/** Player fullscreen state shared with the UIKit host shell.
 *
 *  The shipped IPA is the framework-free single-binary build (pure-Kotlin
 *  UIApplicationMain entry) — there is NO Swift ArcaneApp.swift shell in it,
 *  so the previous "SwiftUI polls isStatusBarHidden()" design silently did
 *  nothing: the flag was set, nobody read it, the status bar stayed visible
 *  and the landscape geometry request was rejected (the app delegate never
 *  answered supportedInterfaceOrientationsForWindow, so the effective
 *  orientation set never included landscape and iOS ignored the request).
 *  Both are fixed natively here:
 *   · ArcaneAppDelegate.application(supportedInterfaceOrientationsForWindow:)
 *     returns the current mask — the authoritative app-level answer;
 *   · HostViewController overrides the status-bar methods (the bar actually
 *     hides while fullscreen) and hosts the Compose UI filling itself;
 *   · refreshPlayerOrientation() re-asks UIKit + issues the scene geometry
 *     request on every enter/exit fullscreen.
 *  The Compose layer additionally carries its own rotation fallback
 *  (PlayerScreen fsFallback) so the fullscreen look survives even a hostile
 *  geometry layer. */
object StatusBarVisibility {
    /** Status bar hidden while the player is fullscreen (YouTube parity). */
    var hidden: Boolean = false

    /** The player's fullscreen mode asks for landscape (landscape media).
     *  Portrait media fullscreen keeps the phone upright (spec). */
    var landscape: Boolean = false

    fun fullscreenLandscape(): Boolean = hidden && landscape
}

/** The orientation mask the whole app runs under right now. YouTube parity:
 *  the app is portrait-locked while browsing; fullscreen on landscape media
 *  is landscape-locked. */
fun currentOrientationMask(): UIInterfaceOrientationMask = when {
    StatusBarVisibility.fullscreenLandscape() ->
        UIInterfaceOrientationMaskLandscapeLeft or UIInterfaceOrientationMaskLandscapeRight
    else -> UIInterfaceOrientationMaskPortrait
}

/** Status-bar authority lives with the HOST ROOT view controller —
 *  HostViewController.prefersStatusBarHidden returns StatusBarVisibility.hidden
 *  and refreshPlayerOrientation() calls setNeedsStatusBarAppearanceUpdate(), so
 *  the bar hides/shows with the player's fullscreen state.
 *
 *  v3.52 fix — this used to PRESENT an invisible "status bar cover"
 *  (UIViewController, modalPresentationCapturesStatusBarAppearance). UIKit
 *  wraps every presented modal in a full-screen UITransitionView container;
 *  with the cover's own view hit-test disabled, that CONTAINER became the
 *  hit-test target for every touch on screen and swallowed them all — the
 *  Compose player below never saw another tap. The controls auto-hide 3s
 *  after entering fullscreen, and from then on NOTHING responded: the exact
 *  "after full screen mode options and settings doesn't shows even if you
 *  press the display" defect (v3.45-v3.51). The cover is gone; the root-VC
 *  override is the supported mechanism and needs no presented VC. */

/**
 * The window's root view controller — hosts the shared Compose UI as its
 * full-size view and answers the status-bar questions the fullscreen mode
 * depends on. (The orientation MASK is answered app-level by the delegate —
 * the authoritative source whose absence made the old request fail.) */
@OptIn(ExperimentalForeignApi::class)
class HostViewController(private val compose: UIViewController) : UIViewController(nibName = null, bundle = null) {

    init {
        HostHolder.host = this
    }

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.addSubview(compose.view)
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        compose.view.setFrame(view.bounds)
    }

    override fun prefersStatusBarHidden(): Boolean = StatusBarVisibility.hidden

    override fun preferredStatusBarStyle(): UIStatusBarStyle = UIStatusBarStyleLightContent

    /** Re-apply the fullscreen orientation now: refresh the status bar and
     *  issue the scene geometry request (the delegate answers the mask, so
     *  the request can no longer be rejected as an empty intersection).
     *  Called on every enter/exit fullscreen. */
    fun refreshPlayerOrientation() {
        runCatching { setNeedsStatusBarAppearanceUpdate() }
        requestSceneGeometry()
    }

    private fun requestSceneGeometry() {
        runCatching {
            // The same scene walk PlayerSystem.ios.kt uses (keyWindow alone is
            // scene-less on modern iOS; foreground-active scene first).
            val app = UIApplication.sharedApplication
            var scene: UIWindowScene? = null
            var fallback: UIWindowScene? = null
            for (raw in app.connectedScenes) {
                val s = raw as? UIWindowScene ?: continue
                if (s.activationState == UISceneActivationStateForegroundActive) {
                    scene = s
                    break
                }
                if (fallback == null) fallback = s
            }
            val target = scene ?: fallback ?: app.keyWindow?.windowScene ?: return
            val prefs = UIWindowSceneGeometryPreferencesIOS(
                interfaceOrientations = currentOrientationMask(),
            )
            target.requestGeometryUpdateWithPreferences(prefs) { _: NSError? -> }
        }
    }
}

/** Process-lifetime reference to the host — the player's fullscreen entry
 *  points call HostHolder.host?.refreshPlayerOrientation(). */
object HostHolder {
    var host: HostViewController? = null
}

/** Kept for the Swift shell path — creates the bare Compose root controller. */
fun MainViewController(): UIViewController = ComposeUIViewController(configure = {}) {
    App()
}
