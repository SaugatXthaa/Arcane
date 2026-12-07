import UIKit
import Capacitor

/// Bridge root — registers ARCANE's in-app Capacitor plugins.
@objc(ViewController)
public class ViewController: CAPBridgeViewController {

    override public func capacitorDidLoad() {
        super.capacitorDidLoad()
        bridge?.registerPluginInstance(MangaReaderPlugin())
    }
}
