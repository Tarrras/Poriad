import EventKit
import PhotosUI
import SwiftUI
import Shared

/// Побічні дії деталей (календар, квитки): переживають рендер, тому не в тілі view.
@MainActor final class EventActionsModel: ObservableObject {
    @Published var calendarStore: EKEventStore?

    private let app: PoruchApp

    init(app: PoruchApp) { self.app = app }

    func perform(_ action: DetailAction, on event: Event, signedIn: Bool) -> Bool {
        // Квитки — до перевірки входу: їх купують у джерела, акаунт не потрібен.
        if action == .tickets {
            if let url = sourceURL(event) {
                let tagged = app.ticketOpened(eventId: event.id, source: event.listing?.sourceName ?? "", from: "bar", url: url.absoluteString)
                UIApplication.shared.open(URL(string: tagged) ?? url)
            }
            return true
        }
        guard signedIn else { return false }
        switch action {
        case .join, .request: app.joinEvent(id: event.id); offerReminders()
        case .leave: app.leaveEvent(id: event.id)
        case .joinWaitlist: app.joinWaitlist(id: event.id); offerReminders()
        case .leaveWaitlist: app.leaveWaitlist(id: event.id)
        default: break
        }
        return true
    }

    private func offerReminders() { ReminderPrompt.offer(app) }

    func openSeller(_ offer: Offer, of event: Event, from: String) {
        guard let raw = offer.url, let url = URL(string: raw), url.scheme == "https" else { return }
        let tagged = app.ticketOpened(eventId: event.id, source: offer.sourceName, from: from, url: raw)
        UIApplication.shared.open(URL(string: tagged) ?? url)
    }

    func joinCompanion(id: String, signedIn: Bool) -> Bool {
        guard signedIn else { return false }
        app.joinEvent(id: id); offerReminders()
        return true
    }

    /// Без перевірки входу: закладка гостя лягає на телефон і після входу переходить в акаунт.
    func toggleSaved(_ event: Event) { app.toggleSaved(id: event.id) }

    func cancel(_ event: Event) { app.cancelEvent(id: event.id) }

    /// З iOS 17 редактор EventKit працює поза процесом і доступу до календаря не потребує, тож дозволу не питаємо.
    func openCalendar() { calendarStore = EKEventStore() }
}

struct PhotoProblem: Error {
    let message: String
}

/// JPEG без метаданих; декодування й копіювання в Kotlin — поза головним потоком: це сотні мілісекунд.
func pickedJPEG(_ item: PhotosPickerItem, maxPixel: CGFloat) async -> Result<KotlinByteArray, PhotoProblem> {
    switch await pickedJPEGData(item, maxPixel: maxPixel) {
    case .success(let jpeg): .success(await Task.detached(priority: .userInitiated) { kotlinBytes(jpeg) }.value)
    case .failure(let problem): .failure(problem)
    }
}

/// Фото з камери 24–48 Мп у JPEG завжди більші за ліміт, тому спершу зменшуємо.
func pickedJPEGData(_ item: PhotosPickerItem, maxPixel: CGFloat) async -> Result<Data, PhotoProblem> {
    do {
        guard let data = try await item.loadTransferable(type: Data.self) else { return .failure(PhotoProblem(message: Copy.photo_read_failed)) }
        let jpeg = await Task.detached(priority: .userInitiated) {
            ThumbnailCache.downsample(data, to: maxPixel)?.jpegData(compressionQuality: jpegQuality)
        }.value
        guard let jpeg else { return .failure(PhotoProblem(message: Copy.photo_read_failed)) }
        guard jpeg.count <= Int(ImageRules.shared.MAX_BYTES) else { return .failure(PhotoProblem(message: Copy.photo_too_large)) }
        return .success(jpeg)
    } catch {
        return .failure(PhotoProblem(message: Copy.photo_upload_failed))
    }
}

/// Досить для обкладинки й не виходить за ліміт сховища.
private let jpegQuality: CGFloat = 0.8
