import Foundation
import Capacitor
import UIKit

@objc(ScreenModePlugin)
public class ScreenModePlugin: CAPPlugin {

    private func apply(mask: UIInterfaceOrientationMask, fallback: UIDeviceOrientation?) {
        DispatchQueue.main.async {
            let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first
            if #available(iOS 16.0, *), let scene = scene {
                scene.requestGeometryUpdate(.iOS(interfaceOrientations: mask)) { error in
                    NSLog("ARCANE ScreenMode geometry: \(error.localizedDescription)")
                }
                for window in scene.windows {
                    window.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
                }
            } else if let o = fallback {
                UIDevice.current.setValue(o.rawValue, forKey: "orientation")
                UIViewController.attemptRotationToDeviceOrientation()
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) {
                    UIDevice.current.setValue(UIDeviceOrientation.unknown.rawValue, forKey: "orientation")
                }
                // setNeedsUpdateOfSupportedInterfaceOrientations is iOS 16+ —
                // on older iOS the rotation dance above is the only lever
                if #available(iOS 16.0, *) {
                    for window in (scene?.windows ?? []) {
                        window.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
                    }
                }
            }
        }
    }

    @objc func landscape(_ call: CAPPluginCall) {
        apply(mask: [.landscapeLeft, .landscapeRight], fallback: .landscapeRight)
        call.resolve()
    }

    @objc func portrait(_ call: CAPPluginCall) {
        apply(mask: [.portrait], fallback: .portrait)
        call.resolve()
    }

    @objc func unlock(_ call: CAPPluginCall) {
        apply(mask: [.portrait, .landscapeLeft, .landscapeRight], fallback: nil)
        call.resolve()
    }

    @objc func pipSupported(_ call: CAPPluginCall) {
        call.resolve(["supported": true])
    }
}
