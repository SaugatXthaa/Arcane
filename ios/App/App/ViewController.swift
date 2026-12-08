import UIKit
import Capacitor

/// Bridge root — registers ARCANE's in-app Capacitor plugins and mirrors the
/// fullscreen state in the status bar.
@objc(ViewController)
public class ViewController: CAPBridgeViewController {

    /// The fullscreen bridge (AnimeNative.setImmersive) flips this while a
    /// video is fullscreen — the status bar hides with the player chrome.
    static var hideStatusBar = false

    override public var prefersStatusBarHidden: Bool {
        return ViewController.hideStatusBar
    }

    override public var preferredStatusBarUpdateAnimation: UIStatusBarAnimation {
        return .slide
    }

    override public func capacitorDidLoad() {
        super.capacitorDidLoad()
        // native page-curl manga reader
        bridge?.registerPluginInstance(MangaReaderPlugin())
        // real device storage stats (256 GB-class reality, not WebKit quotas)
        bridge?.registerPluginInstance(DeviceStoragePlugin())
        // player fullscreen bridge — landscape lock + status bar control
        bridge?.registerPluginInstance(AnimeNativePlugin())
        // player screen modes — real orientation lock (landscape fullscreen)
        bridge?.registerPluginInstance(ScreenModePlugin())
    }
}
