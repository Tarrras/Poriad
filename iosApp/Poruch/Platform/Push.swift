import UIKit
import UserNotifications
import Shared

/// Дайджест і `winback` ведуть на «Підбірку»: її `DigestPeriod.key` їде шляхом події з цим префіксом, як квиток гаманця;
/// у дайджесту сервера за ним через «:» — id набору.
let collectionPrefix = "collection:"

/// Нагадування про поїздку ведуть на її екран: за цим префіксом чи `ReminderRules.TRIP_SALE_PREFIX` — id події.
let tripPrefix = ReminderRules.shared.TRIP_PREFIX

/// Поїздка з дайджесту сервера: за префіксом через «:» — субота, дім і id події.
let tripDigestPrefix = "trip-push:"

/// Симулятор на Apple silicon отримує справжні APNs-токени.
final class PushDelegate: NSObject, UIApplicationDelegate {
    /// Делегат створюється раніше за `AppModel`, а токен APNs може прийти ще раніше: тримаємо його до появи стору.
    static var app: PoruchApp? {
        didSet {
            if let token = pendingToken { app?.pushTokenChanged(token: token, platform: PushPlatform.ios) }
            else { registerIfAllowed() }
            if let app, let metric = pendingMetric { pendingMetric = nil; metric(app) }
        }
    }
    private static var pendingToken: String?
    /// (eventId, chat, placeId, artistId, thread). Без події — заклад на мапі чи артист; без нічого — головна.
    /// thread — розмова «Запитати організатора» (хто питає). Ставить корінь.
    static var openEvent: ((String?, Bool, String?, String?, String?) -> Void)? {
        didSet {
            if let openEvent, let pending = pendingOpen {
                pendingOpen = nil; openEvent(pending.id, pending.chat, pending.placeId, pending.artistId, pending.thread)
            }
        }
    }
    /// Тап при холодному старті приходить раніше за корінь.
    private static var pendingOpen: (id: String?, chat: Bool, placeId: String?, artistId: String?, thread: String?)?

    static func open(eventId: String?, chat: Bool, placeId: String? = nil, artistId: String? = nil, thread: String? = nil) {
        if let openEvent { openEvent(eventId, chat, placeId, artistId, thread) } else { pendingOpen = (eventId, chat, placeId, artistId, thread) }
    }

    /// Чекає на `app`: при холодному старті його ще нема.
    private static var pendingMetric: ((PoruchApp) -> Void)?

    static func opened(reason: String) { metric { $0.pushOpened(reason: reason) } }

    static func digestOpened(id: Int32, period: String) { metric { $0.digestOpened(id: id, period: period) } }

    static func digestPushOpened(kind: String, angle: String) { metric { $0.digestPushOpened(kind: kind, angle: angle) } }

    static func tripPushOpened(kind: String, digest: String) { metric { $0.tripPushOpened(kind: kind, digest: digest) } }

    static func winbackOpened(step: Int32) { metric { $0.winbackOpened(step: step) } }

    private static func metric(_ track: @escaping (PoruchApp) -> Void) {
        if let app { track(app) } else { pendingMetric = track }
    }

    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        // До кінця запуску, інакше тап, що запустив застосунок, губиться.
        UNUserNotificationCenter.current().delegate = LocalReminderScheduler.shared
        NotificationPermission.provisional()
        PushDelegate.registerIfAllowed()
        return true
    }

    static func reportPermission() {
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            let allowed = settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional
            let quiet = settings.authorizationStatus == .provisional
            DispatchQueue.main.async { PushDelegate.app?.notificationsAllowed(allowed: allowed, quiet: quiet) }
        }
    }

    /// Лише з дозволом: без нього токен є, а сповіщень нема.
    static func registerIfAllowed() {
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            NSLog("Poruch/push: notification authorization status %d", settings.authorizationStatus.rawValue)
            guard settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional else { return }
            DispatchQueue.main.async {
                NSLog("Poruch/push: registering for remote notifications")
                UIApplication.shared.registerForRemoteNotifications()
            }
        }
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        let token = deviceToken.map { String(format: "%02x", $0) }.joined()
        // NSLog, а не PoruchLog: видно в системному журналі без Xcode.
        NSLog("Poruch/push: apns token received (%d bytes)", deviceToken.count)
        PushDelegate.pendingToken = token
        PushDelegate.app?.pushTokenChanged(token: token, platform: PushPlatform.ios)
    }

    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: Error) {
        NSLog("Poruch/push: apns registration failed: %@", error.localizedDescription)
        // Лише домен і код, без тексту помилки.
        let failure = error as NSError
        PoruchLog.shared.report(tag: "push", issue: "apns registration failed \(failure.domain) \(failure.code)", error: nil)
    }
}
