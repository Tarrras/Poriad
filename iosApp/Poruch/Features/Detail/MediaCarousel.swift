import AVFoundation
import AVKit
import SwiftUI
import Shared

/// Сторінка — розміром з обкладинку й від краю екрана, як `HeroBackdrop`: смугу під годинником малює він із поточною сторінкою.
struct MediaCarousel: View {
    let media: [EventMedia]
    let scroll: DetailScroll
    @State private var playing: PlayingVideo?
    @State private var onScreen = true
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// Reduce Motion чи вимкнене «Автовідтворення відео» — лише постер. Грає, лише поки обкладинку видно й екран зверху.
    private var autoplay: Bool {
        !reduceMotion && UIAccessibility.isVideoAutoplayEnabled && onScreen && scroll.heroVisible && playing == nil
    }

    var body: some View {
        ScrollView(.horizontal) {
            LazyHStack(spacing: 0) {
                ForEach(Array(media.enumerated()), id: \.offset) { index, item in
                    // Лише поточна сторінка: сусідні LazyHStack створює наперед, а кожен перегляд — трафік Storage.
                    page(item, playing: autoplay && index == scroll.mediaPage)
                        .containerRelativeFrame(.horizontal)
                        .frame(height: heroHeight).clipped()
                        .id(index)
                }
            }
            .scrollTargetLayout()
        }
        .scrollTargetBehavior(.paging)
        .scrollIndicators(.hidden)
        .scrollPosition(id: Binding(get: { scroll.mediaPage }, set: { scroll.mediaPage = $0 ?? 0 }))
        .overlay(photoScrim.allowsHitTesting(false))
        .fullScreenCover(item: $playing) { FullScreenVideo(url: VideoCache.cached($0.url) ?? $0.url) }
        .onAppear { onScreen = true }
        .onDisappear { onScreen = false }
    }

    @ViewBuilder private func page(_ item: EventMedia, playing live: Bool) -> some View {
        if item.kind == .video, let url = URL(string: item.url) {
            ZStack {
                if let poster = item.poster.flatMap(URL.init(string:)) { CachedImage(url: poster, maxDimension: heroHeight, fill: true) }
                if live { CachedVideo(remote: url) }
            }
                .contentShape(Rectangle())
                .onTapGesture { playing = PlayingVideo(url: url) }
                .accessibilityElement()
                .accessibilityLabel(Copy.media_play_a11y)
                .accessibilityAddTraits(.isButton)
                .accessibilityAction { playing = PlayingVideo(url: url) }
        } else if let url = URL(string: item.url) {
            CachedImage(url: url, maxDimension: heroHeight, fill: true).decorative()
        }
    }
}

struct MediaDots: View {
    let count: Int
    let scroll: DetailScroll
    var body: some View {
        HStack(spacing: 6) {
            ForEach(0..<count, id: \.self) { index in
                Circle().fill(.white.opacity(index == scroll.mediaPage ? 1 : 0.45)).frame(width: 7, height: 7)
            }
        }
        .padding(.horizontal, Space.sm).padding(.vertical, 6)
        .background(.black.opacity(0.25), in: Capsule())
        .decorative()
    }
}

private struct PlayingVideo: Identifiable {
    let url: URL
    var id: URL { url }
}

private struct CachedVideo: View {
    let remote: URL
    var body: some View {
        LoopingVideo(url: VideoCache.cached(remote) ?? remote)
            .onAppear { VideoCache.prefetch(remote) }
    }
}

/// Відео каруселі файлом у Caches: кожен перегляд зі Storage — наш трафік, а Spend Cap обмежує весь проєкт. Понад [limit] — геть найдавніше зігране.
/// Одне завантаження на адресу, без скасування при прокрутці, з `resumeData` після обриву.
/// ponytail: перший перегляд — два потоки (плеєр і кеш); один потік — через `AVAssetResourceLoader`, якщо трафік болітиме.
@MainActor enum VideoCache {
    /// Кілька відео з кабінету (до 50 МБ без стиснення) і десятки з застосунку (до 8 МБ).
    private static let limit = 100 * 1024 * 1024
    /// Довгі таймаути: повільна мережа не повинна вбивати фонове завантаження.
    private static let session: URLSession = {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 60
        config.timeoutIntervalForResource = 60 * 60
        return URLSession(configuration: config)
    }()
    private static var inFlight: Set<URL> = []
    private static var resumeData: [URL: Data] = [:]

    private static var directory: URL {
        let base = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
        let directory = base.appendingPathComponent("event-videos", isDirectory: true)
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        return directory
    }

    /// Тека події й імʼя файлу (uuid): між подіями не збігаються, адреса бакета в імʼя не потрапляє.
    private static func file(for remote: URL) -> URL {
        directory.appendingPathComponent(remote.pathComponents.suffix(2).joined(separator: "-"))
    }

    /// Оновлює дату файлу: для `prune()` він «грав найпізніше». Нема — nil: граємо з мережі.
    static func cached(_ remote: URL) -> URL? {
        let file = file(for: remote)
        guard FileManager.default.fileExists(atPath: file.path) else { return nil }
        try? FileManager.default.setAttributes([.modificationDate: Date()], ofItemAtPath: file.path)
        return file
    }

    static func prefetch(_ remote: URL) {
        let target = file(for: remote)
        guard !inFlight.contains(remote), !FileManager.default.fileExists(atPath: target.path) else { return }
        inFlight.insert(remote)
        let finish: @Sendable (URL?, URLResponse?, Error?) -> Void = { temp, response, error in
            // Переносимо тут же: тимчасовий файл живе лише до кінця цього обробника.
            var saved = false
            if let temp, (response as? HTTPURLResponse).map({ (200...299).contains($0.statusCode) }) ?? false {
                saved = (try? FileManager.default.moveItem(at: temp, to: target)) != nil
            }
            let partial = (error as NSError?)?.userInfo[NSURLSessionDownloadTaskResumeData] as? Data
            Task { @MainActor in
                inFlight.remove(remote)
                resumeData[remote] = saved ? nil : partial
                if saved { prune() }
            }
        }
        let task = resumeData.removeValue(forKey: remote).map { session.downloadTask(withResumeData: $0, completionHandler: finish) }
            ?? session.downloadTask(with: remote, completionHandler: finish)
        task.resume()
    }

    private static func prune() {
        let keys: [URLResourceKey] = [.contentModificationDateKey, .fileSizeKey]
        let files = (try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: keys)) ?? []
        let sorted = files.compactMap { url -> (URL, Date, Int)? in
            guard let values = try? url.resourceValues(forKeys: Set(keys)) else { return nil }
            return (url, values.contentModificationDate ?? .distantPast, values.fileSize ?? 0)
        }.sorted { $0.1 > $1.1 }
        var total = 0
        for (url, _, size) in sorted {
            total += size
            if total > limit { try? FileManager.default.removeItem(at: url) }
        }
    }
}

/// Сесія `ambient`: чужої музики не перебиває.
struct LoopingVideo: UIViewRepresentable {
    let url: URL

    func makeUIView(context: Context) -> PlayerView {
        try? AVAudioSession.sharedInstance().setCategory(.ambient, options: [.mixWithOthers])
        let view = PlayerView()
        let player = AVQueuePlayer()
        player.isMuted = true
        // Не тягнути весь файл наперед: кожен перегляд — трафік Storage.
        player.automaticallyWaitsToMinimizeStalling = true
        context.coordinator.looper = AVPlayerLooper(player: player, templateItem: AVPlayerItem(url: url))
        view.player.player = player
        view.player.videoGravity = .resizeAspectFill
        player.play()
        return view
    }

    func updateUIView(_ view: PlayerView, context: Context) {}

    static func dismantleUIView(_ view: PlayerView, coordinator: Coordinator) {
        view.player.player?.pause()
        coordinator.looper = nil
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    final class Coordinator {
        var looper: AVPlayerLooper?
    }

    final class PlayerView: UIView {
        override static var layerClass: AnyClass { AVPlayerLayer.self }
        var player: AVPlayerLayer { layer as! AVPlayerLayer }
    }
}

/// Сесія `playback` — звук і з вимкненим дзвінком; після — віддаємо її. Плеєр — з появою екрана, а не в `init`, який SwiftUI кличе часто.
private struct FullScreenVideo: View {
    let url: URL
    @Environment(\.dismiss) private var dismiss
    @State private var player: AVPlayer?

    var body: some View {
        VideoPlayer(player: player)
            .ignoresSafeArea()
            .background(Color.black.ignoresSafeArea())
            .overlay(alignment: .topLeading) {
                IconPill(glyph: PoruchIcons.close, label: Copy.close, size: 40) { dismiss() }.padding(Space.page)
            }
            .onAppear {
                try? AVAudioSession.sharedInstance().setCategory(.playback)
                let player = AVPlayer(url: url)
                self.player = player
                player.play()
            }
            .onDisappear {
                player?.pause()
                player = nil
                let session = AVAudioSession.sharedInstance()
                try? session.setActive(false, options: .notifyOthersOnDeactivation)
                try? session.setCategory(.ambient, options: [.mixWithOthers])
            }
    }
}
