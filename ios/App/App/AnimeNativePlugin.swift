import Foundation
import Capacitor
import UIKit

/**
 * AnimeNative — iOS twin of the Android AnimeNativePlugin.
 *
 * setImmersive({enabled}) is called by the shared fullscreen engine (fs.ts)
 * when a player enters/exits CSS fullscreen:
 *   · enabled  → FORCE the interface into LANDSCAPE (both sides) and hide
 *                the status bar — pressing fullscreen actually rotates the
 *                video, exactly like the Android shell
 *   · disabled → restore the app's normal free-rotation behaviour and bring
 *                the status bar back
 *
 * ROTATION TRUTH (the "fullscreen opens portrait" bug):
 * The previous implementation used the legacy KVC hack
 * (UIDevice.current.setValue(...rawValue, forKey: "orientation")) +
 * attemptRotationToDeviceOrientation(). That stopped rotating the interface
 * on iOS 16+ — it only mutated the device model, UIKit ignored it, and the
 * CSS fullscreen stayed in portrait. The reliable Apple API since iOS 16 is
 * UIWindow.requestGeometryUpdate(.iOS(interfaceOrientations:)) — the very
 * mechanism AVPlayer's fullscreen uses. It rotates IMMEDIATELY, even while
 * the system portrait-lock toggle is on, as long as the app delegate's
 * supportedInterfaceOrientationsFor allows the target orientation (it does —
 * AppDelegate.orientationLock is flipped to .landscape right before).
 */
@objc(AnimeNativePlugin)
public class AnimeNativePlugin: CAPPlugin, CAPBridgedPlugin {

    public let identifier = "AnimeNativePlugin"
    public let jsName = "AnimeNative"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "setImmersive", returnType: CAPPluginReturnPromise)
    ]

    /// The key window of the active scene (scene-based lookup, iOS 13+).
    private static func keyWindow() -> UIWindow? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        for scene in scenes {
            if let key = scene.keyWindow { return key }
            for w in scene.windows where w.isKeyWindow { return w }
        }
        return scenes.first?.windows.first
    }

    @objc func setImmersive(_ call: CAPPluginCall) {
        let enabled = call.getBool("enabled") ?? true
        DispatchQueue.main.async { [weak self] in
            guard let self, let root = self.bridge?.viewController else {
                call.reject("bridge unavailable")
                return
            }
            if enabled {
                // landscape lock (both sides)
                AppDelegate.orientationLock = .landscape
                // keep the screen awake while a video plays
                UIApplication.shared.isIdleTimerDisabled = true
            } else {
                AppDelegate.orientationLock = .allButUpsideDown
                UIApplication.shared.isIdleTimerDisabled = false
            }
            // status bar mirrors fullscreen state (root VC override)
            ViewController.hideStatusBar = enabled
            root.setNeedsStatusBarAppearanceUpdate()

            // --- the actual rotation (iOS 16+ path first, legacy fallbacks) ---
            if #available(iOS 16.0, *) {
                let target: UIInterfaceOrientationMask = enabled ? .landscape : .allButUpsideDown
                if let window = root.view.window ?? AnimeNativePlugin.keyWindow() {
                    // 1. re-evaluate the supported orientations of every VC in the
                    //    hierarchy now that orientationLock flipped
                    window.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
                    root.setNeedsUpdateOfSupportedInterfaceOrientations()
                    // 2. force the geometry update — rotates immediately, even
                    //    with the system portrait lock engaged
                    try? window.requestGeometryUpdate(.iOS(interfaceOrientations: target))
                }
            } else {
                // pre-iOS 16: the supported-orientation dance still worked here
                UIDevice.current.setValue(UIInterfaceOrientation.landscapeRight.rawValue, forKey: "orientation")
                UIViewController.attemptRotationToDeviceOrientation()
            }
            call.resolve()
        }
    }
}
