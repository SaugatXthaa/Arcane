package com.arcane.ios

import androidx.compose.ui.window.ComposeUIViewController
import com.arcane.ui.App
import platform.Foundation.NSError
import platform.UIKit.UIColor
import platform.UIKit.UIApplication
import platform.UIKit.UIModalPresentationOverFullScreen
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

/** Invisible fullscreen cover whose OWN prefersStatusBarHidden=true hides the
 *  system status bar while the player is fullscreen.
 *
 *  WHY A COVER — UIKit's childViewControllerForStatusBarHidden/Style live in
 *  the UIViewController(UIStatusBarAppearance) CATEGORY, which Kotlin/Native
 *  exposes as extension properties: they cannot be overridden, so the
 *  topmost child (the Compose root, default answer "visible") always decided
 *  the status bar and the parent's prefersStatusBarHidden was never honored —
 *  the app chrome collided with the system clock (the user's screenshots).
 *  A presented cover with modalPresentationCapturesStatusBarAppearance=true
 *  takes the status-bar authority instead — the official mechanism for
 *  exactly this situation. Its view is clear and hit-test disabled, so the
 *  Compose player below stays fully interactive. */
private class StatusBarCoverController : UIViewController(nibName = null, bundle = null) {
    override fun viewDidLoad() {
        super.viewDidLoad()
        runCatching {
            view.setBackgroundColor(UIColor.clearColor)
            view.setUserInteractionEnabled(false)
        }
    }

    override fun prefersStatusBarHidden(): Boolean = true

    override fun preferredStatusBarStyle(): UIStatusBarStyle = UIStatusBarStyleLightContent
}

/** The presented cover — non-null while the player is fullscreen. */
private var statusBarCover: UIViewController? = null

fun presentStatusBarCover() {
    runCatching {
        val host = HostHolder.host ?: return@runCatching
        if (statusBarCover != null) return@runCatching
        if (host.view.window == null) return@runCatching
        val vc = StatusBarCoverController()
        vc.modalPresentationStyle = UIModalPresentationOverFullScreen
        vc.modalPresentationCapturesStatusBarAppearance = true
        host.presentViewController(vc, animated = false, completion = null)
        statusBarCover = vc
    }
}

fun dismissStatusBarCover() {
    runCatching {
        val cover = statusBarCover ?: return@runCatching
        statusBarCover = null
        cover.dismissViewControllerAnimated(false, completion = null)
    }
}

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
