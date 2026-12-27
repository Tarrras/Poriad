import SwiftUI
import UserNotifications
import Shared

enum NotificationPermission {
    /// `provisional`: система не питає, сповіщення тихо лягають у Центр сповіщень. Запит без нього з тихого дозволу
    /// показує звичайне системне вікно.
    static func request(provisional: Bool = false, _ completion: @escaping (Bool) -> Void) {
        let options: UNAuthorizationOptions = provisional ? [.alert, .sound, .provisional] : [.alert, .sound]
        UNUserNotificationCenter.current().requestAuthorization(options: options) { granted, _ in
            DispatchQueue.main.async {
                // План міг прийти, поки висіло вікно, а без дозволу iOS запити відкидає.
                if granted { LocalReminderScheduler.shared.reschedule() }
                completion(granted)
            }
        }
    }

    static func status() async -> UNAuthorizationStatus {
        await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
    }

    static func askable() async -> Bool {
        let status = await status()
        return status == .notDetermined || status == .provisional
    }

    static func provisional() {
        Task {
            guard await status() == .notDetermined else { return }
            request(provisional: true) { granted in
                if granted { PushDelegate.registerIfAllowed() }
            }
        }
    }
}

extension View {
    /// Дозвіл на сповіщення: читаємо при появі, після повернення в застосунок (і з системного питання) та зі зміною [again].
    func readsPermission(_ status: Binding<UNAuthorizationStatus?>, again: Bool = false) -> some View {
        task(id: again) { status.wrappedValue = await NotificationPermission.status() }
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in
                Task { status.wrappedValue = await NotificationPermission.status() }
            }
    }
}

/// Система питає лише раз, тож повторні виклики нічого не роблять.
enum FollowPrompt {
    static func ask() {
        Task {
            guard await NotificationPermission.askable() else { return }
            NotificationPermission.request { granted in
                if granted { PushDelegate.registerIfAllowed() }
            }
        }
    }
}

enum ReminderPrompt {
    /// Ставить `DeckView`: у стосі про сповіщення питає його кінець.
    static var paused = false

    static func offer(_ app: PoruchApp) {
        guard !paused, (app.state.value as? AppState)?.remindersEnabled == true else { return }
        Task {
            guard await NotificationPermission.askable() else { return }
            NotificationPermission.request { granted in
                if granted { PushDelegate.registerIfAllowed() }
            }
        }
    }
}

/// Раз на версію. Чи показати вікно, вирішує iOS (до трьох разів на рік), і відповіді не каже.
enum ReviewPrompt {
    static func due() -> Bool {
        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? ""
        let defaults = UserDefaults.standard
        guard defaults.string(forKey: "poruch.reviewAskedVersion") != version else { return false }
        defaults.set(version, forKey: "poruch.reviewAskedVersion")
        return true
    }
}

enum DigestPrompt {
    private static var counted = false

    /// Справжнє найближче сповіщення, з яким питаємо. Скільки разів і як часто — `DigestAsks`.
    @MainActor static func due(_ app: PoruchApp) async -> WeekendDigest? {
        guard !counted else { return nil }
        counted = true
        let defaults = UserDefaults.standard
        let launches = defaults.integer(forKey: "poruch.launches") + 1
        defaults.set(launches, forKey: "poruch.launches")
        guard launches >= 2, await NotificationPermission.askable() else { return nil }
        return try? await app.digestAsk()
    }
}

/// Без делегата iOS у фореграунді банер не показує. Делегатом його ставить `PushDelegate` при запуску.
final class LocalReminderScheduler: NSObject, ReminderScheduler, RequestNotifier, ChatNotifier, UNUserNotificationCenterDelegate {
    static let shared = LocalReminderScheduler()
    private let center = UNUserNotificationCenter.current()
    private let prefix = "poruch.event."
    private let chatPrefix = "poruch.chat."
    private let requestPrefix = "poruch.request."
    /// `poruch.digest.<id>`; голий `poruch.digest` — старі версії, теж знімається за префіксом.
    private let digestID = "poruch.digest"
    /// Останній план: `shared` шле лише зміни, а без дозволу iOS запити відкидає.
    private var lastReminders: [EventReminder] = []
    private var lastDigests: [WeekendDigest] = []
    private var planned = false

    func reschedule() {
        center.getNotificationSettings { settings in
            guard settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional else { return }
            DispatchQueue.main.async { [self] in
                guard planned else { return }
                replace(reminders: lastReminders)
                replaceDigests(digests: lastDigests)
            }
        }
    }

    func replace(reminders: [EventReminder]) {
        lastReminders = reminders
        planned = true
        center.getPendingNotificationRequests { [center, prefix] requests in
            center.removePendingNotificationRequests(withIdentifiers: requests.map(\.identifier).filter { $0.hasPrefix(prefix) })
            for reminder in reminders {
                let interval = Double(reminder.fireAtEpochMillis) / 1000 - Date().timeIntervalSince1970
                guard interval > 0 else { continue }
                let content = UNMutableNotificationContent()
                content.title = reminder.title
                if let text = reminder.tripText {
                    content.body = text
                    content.userInfo = ["eventId": reminder.eventId, "trip": true]
                } else if let start = reminder.startsAt {
                    content.body = [Copy.reminder_ticket_start(start), reminder.address].filter { !$0.isEmpty }.joined(separator: " · ")
                    content.userInfo = ["eventId": reminder.eventId]
                } else if let at = reminder.tomorrowAt {
                    content.body = Copy.reminder_saved_body(at, reminder.address)
                    content.userInfo = ["eventId": reminder.eventId, "saved": true]
                } else {
                    content.body = Copy.reminder_body("\(reminder.address)")
                    content.userInfo = ["eventId": reminder.eventId]
                }
                content.sound = .default
                center.add(UNNotificationRequest(
                    identifier: prefix + reminder.eventId, content: content,
                    trigger: UNTimeIntervalNotificationTrigger(timeInterval: interval, repeats: false)
                ))
            }
        }
    }

    /// Новий план знімає весь старий.
    func replaceDigests(digests: [WeekendDigest]) {
        lastDigests = digests
        center.getPendingNotificationRequests { [center, digestID] requests in
            center.removePendingNotificationRequests(withIdentifiers: requests.map(\.identifier).filter { $0.hasPrefix(digestID) })
            for digest in digests {
                let interval = Double(digest.fireAtEpochMillis) / 1000 - Date().timeIntervalSince1970
                guard interval > 0 else { continue }
                let content = UNMutableNotificationContent()
                content.title = digestTitle(digest)
                content.body = digestBody(digest)
                content.sound = .default
                // Під ключем `week` — id дайджесту; без `period` — запит, поставлений старішим застосунком.
                content.userInfo = ["week": Int(digest.id), "period": digest.period.key]
                center.add(UNNotificationRequest(
                    identifier: "\(digestID).\(digest.id)", content: content,
                    trigger: UNTimeIntervalNotificationTrigger(timeInterval: interval, repeats: false)
                ))
            }
        }
    }

    func notify(alerts: [RequestAlert]) {
        for alert in alerts {
            let content = UNMutableNotificationContent()
            content.title = alert.eventTitle
            content.body = requestBody(Int(alert.count))
            content.sound = .default
            content.userInfo = ["eventId": alert.eventId]
            // Свій префікс: запит і нагадування про ту саму подію — два сповіщення.
            center.add(UNNotificationRequest(identifier: requestPrefix + alert.eventId, content: content, trigger: nil))
        }
    }

    func notifyMessages(alerts: [ChatAlert]) {
        for alert in alerts {
            let content = UNMutableNotificationContent()
            content.title = alert.eventTitle
            let author = alert.authorName.isEmpty ? Copy.chat_member : alert.authorName
            content.body = "\(author): \(alert.preview)"
            content.subtitle = chatCount(Int(alert.count))
            content.sound = .default
            content.userInfo = ["eventId": alert.eventId]
            center.add(UNNotificationRequest(identifier: chatPrefix + alert.eventId, content: content, trigger: nil))
        }
    }

    private func chatCount(_ count: Int) -> String { Copy.chat_new_messages(count) }

    private func requestBody(_ count: Int) -> String { Copy.request_notification_body(count) }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter, willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        let info = notification.request.content.userInfo
        if let kind = info["kind"] as? String {
            PushDelegate.app?.pushReceived(kind: kind, key: info["key"] as? String ?? "", eventId: info["eventId"] as? String)
        }
        completionHandler([.banner, .list, .sound])
    }

    /// Пуш `companion` несе найближчий збір як `eventId`: звичайний шлях на подію.
    func userNotificationCenter(
        _ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        let request = response.notification.request
        let info = request.content.userInfo
        if request.identifier.hasPrefix(digestID) {
            let week = info["week"] as? Int ?? 1
            let period = info["period"] as? String ?? WeekendDigest.companion.periodOf(id: Int32(week)).key
            DispatchQueue.main.async {
                PushDelegate.digestOpened(id: Int32(week), period: period)
                PushDelegate.open(eventId: collectionPrefix + period, chat: false)
            }
        } else if info["kind"] as? String == "digest", let digest = info["digestId"] as? String {
            let kind = info["period"] as? String ?? DigestPeriod.companion.WEEKEND.key, angle = info["angle"] as? String ?? ""
            let trip = info["trip"] as? String, home = info["home"] as? String, saturday = info["saturday"] as? String
            DispatchQueue.main.async {
                if let trip, let home, let saturday {
                    PushDelegate.tripPushOpened(kind: kind, digest: digest)
                    PushDelegate.open(eventId: tripDigestPrefix + [saturday, home, trip].joined(separator: ":"), chat: false)
                    return
                }
                PushDelegate.digestPushOpened(kind: kind, angle: angle)
                PushDelegate.open(eventId: collectionPrefix + kind + ":" + digest, chat: false)
            }
        } else if info["kind"] as? String == "winback" {
            let step = info["step"] as? Int ?? 1
            DispatchQueue.main.async {
                PushDelegate.winbackOpened(step: Int32(step))
                PushDelegate.open(eventId: collectionPrefix + DigestPeriod.companion.WEEKEND.key, chat: false)
            }
        } else {
            // Пуш з сервера каже, що він, у `kind`; локальне сповіщення — префіксом ідентифікатора.
            let id = request.identifier
            let reason = info["kind"] as? String
                ?? (id.hasPrefix(chatPrefix) ? "chat" : id.hasPrefix(requestPrefix) ? "request"
                    : id.hasPrefix(prefix) ? (info["trip"] != nil ? "trip" : info["saved"] != nil ? "saved" : "reminder") : nil)
            let eventId = info["eventId"] as? String, placeId = info["placeId"] as? String, artistId = info["artistId"] as? String
            // `question`: `threadId` — хто питає.
            let thread = info["kind"] as? String == "question" ? info["threadId"] as? String : nil
            let chat = info["kind"] as? String == "chat" || id.hasPrefix(chatPrefix) || thread != nil
            DispatchQueue.main.async {
                guard eventId != nil || placeId != nil || artistId != nil else { return }
                if let reason { PushDelegate.opened(reason: reason) }
                PushDelegate.open(eventId: eventId, chat: chat, placeId: placeId, artistId: artistId, thread: thread)
            }
        }
        completionHandler()
    }
}

func digestTitle(_ digest: WeekendDigest) -> String {
    let city = digest.city ?? Copy.brand_name
    let count = digest.personal ? Copy.digest_count_for_you(Int(digest.count)) : Copy.digest_count(Int(digest.count))
    let words = digest.period.words
    if words != .weekend { return Copy.digest_title_period(city, periodWords(words, digest.period.untilDay), count) }
    return switch digest.week {
    case 2: Copy.digest_title_2(city, count)
    case 3: Copy.digest_title_3(city, count)
    case 4: Copy.digest_title_4(city, count)
    default: Copy.digest_title(city, count)
    }
}

func digestBody(_ digest: WeekendDigest) -> String {
    let more = Int(digest.count) - (digest.lead == nil ? digest.titles.count : 1)
    guard let lead = digest.lead else {
        let titles = digest.titles.joined(separator: ", ")
        return more > 0 ? Copy.digest_more(titles, "\(more)") : titles
    }
    let reasons = digest.reasons.compactMap { reason -> String? in
        if reason == .followed { return digest.followName.map { Copy.digest_reason_followed($0) } }
        if reason == .company { return Copy.digest_reason_company }
        if reason == .oneNight { return Copy.digest_reason_one_night }
        if reason == .forYou { return Copy.digest_reason_for_you }
        if reason == .near { return Copy.digest_reason_near }
        return nil
    }.joined(separator: " · ")
    if reasons.isEmpty { return more > 0 ? Copy.digest_more(lead, "\(more)") : lead }
    return more > 0 ? Copy.digest_lead_more(lead, reasons, "\(more)") : Copy.digest_lead(lead, reasons)
}
