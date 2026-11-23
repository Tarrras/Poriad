import SwiftUI
import ImageIO
import UIKit

/// Не `AsyncImage`: той не кешує декодоване й розпаковує повнорозмірний JPEG щоразу, коли картка повертається.
struct CachedImage: View {
    let url: URL
    /// pt; пікселі — з масштабу екрана.
    let maxDimension: CGFloat
    /// Для `scaledToFill`: `maxDimension` — найкоротша сторона, а не найдовша.
    var fill = false

    @Environment(\.displayScale) private var displayScale
    @State private var image: UIImage?

    init(url: URL, maxDimension: CGFloat, fill: Bool = false) {
        self.url = url
        self.maxDimension = maxDimension
        self.fill = fill
        // З кешу до першого кадру, щоб не блимало; цього розміру ще нема — найбільша вже розпакована тієї ж адреси.
        let cache = ThumbnailCache.shared
        _image = State(initialValue: cache.image(for: ThumbnailCache.key(url, maxDimension, fill: fill)) ?? cache.largest(for: url))
    }

    var body: some View {
        Group {
            if let image {
                Image(uiImage: image).resizable().scaledToFill()
            } else {
                Color.clear
            }
        }
        .task(id: url) { await load() }
    }

    private func load() async {
        let key = ThumbnailCache.key(url, maxDimension, fill: fill)
        if let cached = ThumbnailCache.shared.image(for: key) {
            if image !== cached { image = cached }
            return
        }
        let pixels = maxDimension * displayScale
        guard let data = try? await URLSession.shared.data(from: url).0, !Task.isCancelled else { return }
        let fill = fill
        let rendered = await Task.detached(priority: .utility) { ThumbnailCache.downsample(data, to: pixels, fill: fill) }.value
        guard let rendered, !Task.isCancelled else { return }
        ThumbnailCache.shared.store(rendered, for: key)
        image = rendered
    }
}

final class ThumbnailCache {
    static let shared = ThumbnailCache()

    private let memory = NSCache<NSString, UIImage>()
    private let largest = NSCache<NSString, UIImage>()

    private init() {
        memory.totalCostLimit = 64 * 1024 * 1024
        largest.totalCostLimit = 32 * 1024 * 1024
    }

    static func key(_ url: URL, _ maxDimension: CGFloat, fill: Bool = false) -> NSString {
        "\(url.absoluteString)|\(Int(maxDimension))\(fill ? "f" : "")" as NSString
    }

    func image(for key: NSString) -> UIImage? { memory.object(forKey: key) }

    func largest(for url: URL) -> UIImage? { largest.object(forKey: url.absoluteString as NSString) }

    func store(_ image: UIImage, for key: NSString) {
        let cost = image.cgImage.map { $0.bytesPerRow * $0.height } ?? 0
        memory.setObject(image, forKey: key, cost: cost)
        let url = String((key as String).prefix { $0 != "|" }) as NSString
        func pixels(_ image: UIImage?) -> Int { image?.cgImage.map { $0.width * $0.height } ?? 0 }
        if pixels(image) > pixels(largest.object(forKey: url)) { largest.setObject(image, forKey: url, cost: cost) }
    }

    /// `kCGImageSourceShouldCache: false` не дає ImageIO тримати повнорозмірну копію.
    /// `fill`: `maxPixel` — найкоротша сторона; найдовшу рахуємо з пропорцій, не більше за оригінал.
    static func downsample(_ data: Data, to maxPixel: CGFloat, fill: Bool = false) -> UIImage? {
        let sourceOptions = [kCGImageSourceShouldCache: false] as CFDictionary
        guard let source = CGImageSourceCreateWithData(data as CFData, sourceOptions) else { return nil }
        var maxPixel = maxPixel
        if fill, let props = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
           let width = props[kCGImagePropertyPixelWidth] as? CGFloat, let height = props[kCGImagePropertyPixelHeight] as? CGFloat,
           min(width, height) > 0 {
            maxPixel = min(max(width, height), maxPixel * max(width, height) / min(width, height))
        }
        let options = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: max(1, maxPixel)
        ] as CFDictionary
        guard let cgImage = CGImageSourceCreateThumbnailAtIndex(source, 0, options) else { return nil }
        return UIImage(cgImage: cgImage)
    }
}
