import Foundation
import Capacitor

/**
 * MangaReaderPlugin — Capacitor bridge for the native page-curl manga reader.
 *
 * open({ pages, startIndex, isRTL, title, autoTurnIntervalSec, volumePageTurn })
 *   → presents MangaReaderHostController full screen over the bridge
 *   → resolves { lastPageIndex, isRTL } when the reader closes
 */
@objc(MangaReaderPlugin)
public class MangaReaderPlugin: CAPPlugin, CAPBridgedPlugin {

    public let identifier = "MangaReaderPlugin"
    public let jsName = "MangaReader"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "open", returnType: CAPPluginReturnPromise)
    ]

    /// Strong ref while the reader modal is on screen.
    private var hostController: MangaReaderHostController?

    @objc func open(_ call: CAPPluginCall) {
        guard let pageSources = call.getArray("pages") as? [String], !pageSources.isEmpty else {
            call.reject("MangaReader requires a non-empty pages array")
            return
        }

        let startIndex = call.getInt("startIndex") ?? 0
        let isRTL = call.getBool("isRTL") ?? true
        let title = call.getString("title") ?? ""
        let autoTurnIntervalSec = call.getDouble("autoTurnIntervalSec")
        let volumePageTurn = call.getBool("volumePageTurn") ?? true
        let tapZones = call.getBool("tapZones") ?? true

        DispatchQueue.main.async { [weak self] in
            guard let self, let bridge = self.bridge, let root = bridge.viewController else {
                call.reject("MangaReader bridge unavailable")
                return
            }
            // already open? re-open into a fresh chapter is not supported —
            // reject politely so the web side can fall back
            if self.hostController != nil {
                call.reject("MangaReader is already open")
                return
            }

            let host = MangaReaderHostController(
                pages: pageSources,
                startIndex: startIndex,
                isRTL: isRTL,
                title: title,
                autoTurnIntervalSec: autoTurnIntervalSec,
                volumePageTurn: volumePageTurn,
                tapZones: tapZones
            ) { [weak self] lastPageIndex, finalRTL in
                guard let self else { return }
                self.hostController = nil
                call.resolve([
                    "lastPageIndex": lastPageIndex,
                    "isRTL": finalRTL
                ])
            }
            self.hostController = host
            root.present(host, animated: false, completion: nil)
        }
    }
}
