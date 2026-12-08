import Foundation
import Capacitor
import UIKit

/**
 * AnimeNative — iOS twin of the Android AnimeNativePlugin.
 *
 * setImmersive({enabled}) is called by the shared fullscreen engine (fs.ts)
 * when a player enters/exits CSS fullscreen:
 *   · enabled  → lock the whole interface to LANDSCAPE (both sides) and hide
 *                the status bar — pressing fullscreen actually rotates the
 *                video, exactly like the Android shell
 *   · disabled → restore the app's normal free-rotation behaviour and bring
 *                the status bar back
 */
@objc(AnimeNativePlugin)
public class AnimeNativePlugin: CAPPlugin, CAPBridgedPlugin {

    public let identifier = "AnimeNativePlugin"
    public let jsName = "AnimeNative"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "setImmersive", returnType: CAPPluginReturnPromise)
    ]

    @objc func setImmersive(_ call: CAPPluginCall) {
        let enabled = call.getBool("enabled") ?? true
        DispatchQueue.main.async { [weak self] in
            guard let self, let root = self.bridge?.viewController else {
                call.reject("bridge unavailable")
                return
            }
            let delegate = UIApplication.shared.delegate
            if enabled {
                // landscape lock (sensor-following: flat landscape, both sides)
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
            // nudge UIKit to re-evaluate supported orientations now
            UIDevice.current.setValue(UIInterfaceOrientation.portrait.rawValue, forKey: "orientation")
            UIDevice.current.setValue(UIInterfaceOrientation.landscapeRight.rawValue, forKey: "orientation")
            UIViewController.attemptRotationToDeviceOrientation()
            call.resolve()
        }
    }
}
