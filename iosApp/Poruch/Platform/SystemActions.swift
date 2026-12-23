import EventKit
import EventKitUI
import SwiftUI
import Shared

enum SystemActions {
    /// Посилання в кінці: месенджери розгортають з нього прев'ю.
    static func shareText(for event: Event) -> String {
        "\(event.title) · \(eventDate(event)) · \(event.city), \(event.address)\n\(EventLinks.shared.url(eventId: event.id))"
    }

    /// Самих слів напису в повідомленні нема: їх читають на місці.
    static func shareText(for wall: WallMark) -> String {
        let until = parseEventDate(wall.expiresAt).map { formatter(zone: TimeZone.current.identifier, "d MMMM, HH:mm").string(from: $0) } ?? ""
        let link = WallLinks.shared.url(id: wall.id)
        return wall.kind == .drop ? Copy.wall_share_drop(wall.detail ?? "", until, link) : Copy.wall_share_text(until, link)
    }

    static func inviteText(for event: Event, link: String) -> String {
        Copy.invite_share_text(event.displayTitle, eventDate(event), "\(event.city), \(event.address)", link)
    }

    /// Файлами, бо адреса в меню стала б посиланням, а не фото. Теку прибирає той, хто показав меню.
    static func download(_ urls: [String], into folder: URL) async -> [URL] {
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var files: [URL] = []
        for raw in urls {
            guard !Task.isCancelled else { break }
            guard let url = URL(string: raw), let (temp, _) = try? await downloads.download(from: url) else { continue }
            let file = folder.appendingPathComponent(url.lastPathComponent)
            if (try? FileManager.default.moveItem(at: temp, to: file)) != nil { files.append(file) } else { try? FileManager.default.removeItem(at: temp) }
        }
        return files
    }

    private static let downloads: URLSession = {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 15
        config.timeoutIntervalForResource = 45
        return URLSession(configuration: config)
    }()

    @MainActor static func openInMaps(_ event: Event) {
        openInMaps(latitude: event.latitude, longitude: event.longitude, label: event.title)
    }

    @MainActor static func openInMaps(latitude: Double, longitude: Double, label: String) {
        let query = label.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? ""
        guard let url = URL(string: "https://maps.apple.com/?ll=\(latitude),\(longitude)&q=\(query)") else { return }
        UIApplication.shared.open(url)
    }
}

struct CalendarEditor: UIViewControllerRepresentable {
    let title: String
    let notes: String?
    let location: String
    let timeZone: String
    let start: Date
    let end: Date
    let store: EKEventStore
    @Environment(\.dismiss) private var dismiss

    init(event: Event, store: EKEventStore) {
        let start = parseEventDate(event.startsAt) ?? Date()
        self.init(
            title: event.title, notes: event.description_, location: "\(event.city), \(event.address)", timeZone: event.timeZone,
            start: start, end: parseEventDate(event.endsAt) ?? start.addingTimeInterval(defaultDuration), store: store
        )
    }

    init(title: String, notes: String?, location: String, timeZone: String, start: Date, end: Date, store: EKEventStore) {
        self.title = title; self.notes = notes; self.location = location; self.timeZone = timeZone
        self.start = start; self.end = end; self.store = store
    }

    func makeCoordinator() -> Coordinator { Coordinator { dismiss() } }

    func makeUIViewController(context: Context) -> EKEventEditViewController {
        let controller = EKEventEditViewController()
        controller.eventStore = store
        let entry = EKEvent(eventStore: store)
        entry.title = title
        entry.notes = notes
        entry.location = location
        entry.timeZone = TimeZone(identifier: timeZone)
        entry.startDate = start
        entry.endDate = end
        controller.event = entry
        controller.editViewDelegate = context.coordinator
        return controller
    }

    func updateUIViewController(_ controller: EKEventEditViewController, context: Context) {}

    final class Coordinator: NSObject, EKEventEditViewDelegate {
        private let dismiss: () -> Void
        init(_ dismiss: @escaping () -> Void) { self.dismiss = dismiss }
        func eventEditViewController(_ controller: EKEventEditViewController, didCompleteWith action: EKEventEditViewAction) {
            dismiss()
        }
    }
}

private let defaultDuration: TimeInterval = 3600
