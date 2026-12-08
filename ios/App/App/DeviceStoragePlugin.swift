import Foundation
import Capacitor

/**
 * DeviceStorage — real device storage stats for iOS.
 *
 * navigator.storage.estimate() inside a WKWebView that embeds web content
 * reports a WebKit POLICY quota (≈15% of total disk for non-browser apps —
 * see webkit.org/blog/14403), NOT the phone's free space. That policy quota
 * is the "9.60 GB available on a 256 GB iPhone" bug.
 *
 * This plugin reads the actual volume numbers from the OS:
 *   · volumeTotalCapacity                     → real total capacity (256 GB…)
 *   · volumeAvailableCapacityForImportantUsage → real remaining space
 *   · ARCANE's own app-data size               → what the app itself stores
 */
@objc(DeviceStoragePlugin)
public class DeviceStoragePlugin: CAPPlugin, CAPBridgedPlugin {

    public let identifier = "DeviceStoragePlugin"
    public let jsName = "DeviceStorage"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "getStats", returnType: CAPPluginReturnPromise)
    ]

    @objc func getStats(_ call: CAPPluginCall) {
        DispatchQueue.main.async { [weak self] in
            guard let self else {
                call.reject("plugin released")
                return
            }
            do {
                let url = URL(fileURLWithPath: NSHomeDirectory())
                let values = try url.resourceValues(forKeys: [
                    .volumeTotalCapacityKey,
                    .volumeAvailableCapacityForImportantUsageKey
                ])
                let total = values.volumeTotalCapacity ?? 0
                let free = Int(truncatingIfNeeded: values.volumeAvailableCapacityForImportantUsage ?? 0)
                let appUsed = Self.dirSize(URL(fileURLWithPath: NSHomeDirectory()))

                call.resolve([
                    "totalBytes": total,
                    "freeBytes": free,
                    "appUsedBytes": appUsed,
                    "source": "ios-volume"
                ])
            } catch {
                call.reject("storage stats failed: \(error.localizedDescription)")
            }
        }
    }

    /// Byte size of ARCANE's sandbox (documents + caches + library).
    private static func dirSize(_ dir: URL) -> Int {
        let fm = FileManager.default
        guard let enumerator = fm.enumerator(at: dir, includingPropertiesForKeys: [.fileSizeKey, .isRegularFileKey]) else { return 0 }
        var total = 0
        for case let fileURL as URL in enumerator {
            guard let values = try? fileURL.resourceValues(forKeys: [.fileSizeKey, .isRegularFileKey]),
                  values.isRegularFile == true else { continue }
            total += values.fileSize ?? 0
        }
        return total
    }
}
