import Foundation
import UIKit

/**
 * MangaImageCache — unified loader + prefetcher for the native manga reader.
 *
 * Decodes every source form the TypeScript bridge can deliver:
 *   • data:image/…;base64,…   (offline pages from IndexedDB)
 *   • file://… or plain paths (pages cached by @capacitor/filesystem)
 *   • http://… / https://…    (MangaDex reader server pages)
 *
 * Adjacent pages (-1, +1, +2) are prefetched so the underside of a curling
 * page paints instantly — zero white flashes or spinners mid-curl.
 */
@objc(MangaImageCache)
final class MangaImageCache: NSObject {

    static let shared = MangaImageCache()

    private let memory = NSCache<NSString, UIImage>()
    private let inflight = NSLock()
    private var inflightKeys = Set<String>()
    private let loaderQueue = DispatchQueue(label: "app.arcane.manga.loader", qos: .userInteractive)

    private override init() {
        super.init()
        memory.countLimit = 80
        memory.totalCostLimit = 220 * 1024 * 1024
    }

    // MARK: - Public API

    /// Load (or fetch from cache) the image for a page source, delivered on main.
    func load(_ source: String, completion: @escaping (UIImage?) -> Void) {
        if let hit = memory.object(forKey: source as NSString) {
            completion(hit)
            return
        }
        // de-duplicate concurrent requests for the same page
        inflight.lock()
        let dup = inflightKeys.contains(source)
        inflightKeys.insert(source)
        inflight.unlock()
        if dup {
            // small wait-retry so concurrent callers coalesce on the cache
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.05) { [weak self] in
                self?.load(source, completion: completion)
            }
            return
        }

        let finish: (UIImage?) -> Void = { [weak self] image in
            guard let self else { return completion(image) }
            if let image {
                let cost = Int(image.size.width * image.size.height * image.scale) * 4
                self.memory.setObject(image, forKey: source as NSString, cost: max(cost, 1))
            }
            self.inflight.lock()
            self.inflightKeys.remove(source)
            self.inflight.unlock()
            DispatchQueue.main.async { completion(image) }
        }

        loaderQueue.async { [weak self] in
            guard let self else { return finish(nil) }
            if source.hasPrefix("data:") {
                finish(self.decodeDataUri(source))
            } else if source.hasPrefix("http://") || source.hasPrefix("https://") {
                finish(self.decodeRemote(source))
            } else {
                finish(self.decodeLocal(source))
            }
        }
    }

    /// Warm the memory cache for upcoming pages (no completion needed).
    func prefetch(_ sources: [String]) {
        for source in sources where memory.object(forKey: source as NSString) == nil {
            load(source) { _ in }
        }
    }

    /// Drop everything (chapter closed — release the memory).
    func purge() {
        memory.removeAllObjects()
    }

    // MARK: - Decoders

    /// data:image/png;base64,AAAA… → UIImage
    private func decodeDataUri(_ source: String) -> UIImage? {
        let meta = source.prefix(while: { $0 != "," })
        let payload = String(source.dropFirst(meta.count + 1))
        guard let data = Data(base64Encoded: payload, options: [.ignoreUnknownCharacters]) else { return nil }
        return decode(data)
    }

    /// file://… / bare absolute path → UIImage
    private func decodeLocal(_ source: String) -> UIImage? {
        var path = source
        if path.hasPrefix("file://") {
            path = String(path.dropFirst("file://".count))
            path = path.removingPercentEncoding ?? path
        }
        return UIImage(contentsOfFile: path)
    }

    /// https://… → UIImage (15 s budget; reader pages are small JPEGs)
    private func decodeRemote(_ source: String) -> UIImage? {
        guard let url = URL(string: source) else { return nil }
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 15
        config.timeoutIntervalForResource = 30
        config.waitsForConnectivity = false
        config.requestCachePolicy = .returnCacheDataElseLoad
        let session = URLSession(configuration: config)
        let semaphore = DispatchSemaphore(value: 0)
        var payload: Data?
        var response: URLResponse?
        let task = session.dataTask(with: url) { data, res, _ in
            payload = data
            response = res
            semaphore.signal()
        }
        task.resume()
        _ = semaphore.wait(timeout: .now() + 20)
        session.invalidateAndCancel()
        guard let data = payload else { return nil }
        // MangaDex serves via CDN with possible gzip — accept honest image data only
        let mime = (response as? HTTPURLResponse)?.value(ofHTTPHeaderField: "Content-Type") ?? ""
        if mime.contains("json") { return nil }
        return decode(data)
    }

    private func decode(_ data: Data) -> UIImage? {
        guard !data.isEmpty, let image = UIImage(data: data) else { return nil }
        return image
    }
}

private extension HTTPURLResponse {
    func value(ofHTTPHeaderField field: String) -> String? {
        allHeaderFields.first(where: { ($0.key as? String)?.caseInsensitiveCompare(field) == .orderedSame })?.value as? String
    }
}
