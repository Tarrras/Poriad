import SwiftUI
import Shared
import Security
import Network
import AmplitudeSwift
import AmplitudeSwiftSessionReplayPlugin

final class KeychainSessionStore: SecureSessionStore {
    private let base: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "app.poruch.session", kSecAttrAccount as String: "session"]
    func read() -> String? {
        var query = base; query[kSecReturnData as String] = true; query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess, let data = result as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }
    /// `value_`: Kotlin/Native так експортує `write(value:)`, бо в `PendingUnregisterStore` метод з тією ж назвою.
    func write(value_ value: String) {
        let data = Data(value.utf8)
        var status = SecItemUpdate(base as CFDictionary, [kSecValueData as String: data] as CFDictionary)
        if status == errSecItemNotFound {
            var query = base; query[kSecValueData as String] = data; query[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            status = SecItemAdd(query as CFDictionary, nil)
        }
        // Лише код статусу, без вмісту сесії.
        if status != errSecSuccess { NSLog("Poruch/keychain: session write failed, status %d", status) }
    }
    func clear() {
        let status = SecItemDelete(base as CFDictionary)
        if status != errSecSuccess && status != errSecItemNotFound { NSLog("Poruch/keychain: session clear failed, status %d", status) }
    }
}

/// Без підписки на `objectWillChange`: екран перемальовується лише зі своїм станом, а не на кожну емісію стору.
private struct AppModelKey: EnvironmentKey { static let defaultValue: AppModel? = nil }
extension EnvironmentValues {
    /// Неявно розгорнутий: ключ пишеться через get-set, і примусове розгортання в getter падало ще до запису.
    var appModel: AppModel! {
        get { self[AppModelKey.self] }
        set { self[AppModelKey.self] = newValue }
    }
}

/// `@Observable` поштучно: `RootView` перераховується лише зі зміною цих полів, а не на кожну емісію стору.
@MainActor @Observable final class RootScreenModel {
    private(set) var ready = false
    private(set) var needsOnboarding = false
    /// Сплеш тримається, доки головна не отримала першу відповідь (або далі однаково онбординг).
    private(set) var launchReady = false
    private(set) var followsMade: Int32 = 0
    private(set) var savesMade: Int32 = 0
    private(set) var reviewMoment = false
    private(set) var waitingEvents = 0
    private(set) var newFollows = false
    private(set) var signedIn = false
    private(set) var passwordRecovery = false
    private(set) var notice: AppNotice?
    private(set) var followedDistricts: Set<Int64> = []
    var ticketIntake: TicketIntake?
    var ticketNext: TicketRoute?
    /// Скидають «Мої події» після перемикання своєї вкладки.
    var ticketAdded = false
    /// Панель організатора в профілі веде на «Мої події», розріз «Організовую».
    var showOrganizing = false
    var shownTicket: TicketRoute?
    /// Зріз для онбордингу й радара артистів: їм не треба весь стор.
    private(set) var popularArtists: [PopularArtist]?
    private(set) var artistMatches: [PopularArtist]?
    private(set) var cityName = ""
    private(set) var districts: [District] = []
    private(set) var citySuggestions: [CityResult] = []
    private(set) var taste: Taste?
    private(set) var followedArtists: Set<String> = []
    private(set) var createStart: CreateStart?
    private(set) var savedTrips: [MineTrip] = []

    func apply(_ state: AppState) {
        if !ready { ready = true }
        if needsOnboarding != state.needsOnboarding { needsOnboarding = state.needsOnboarding }
        if launchReady != state.launchReady { launchReady = state.launchReady }
        if followsMade != state.library.followsMade { followsMade = state.library.followsMade }
        if savesMade != state.library.savesMade { savesMade = state.library.savesMade }
        if reviewMoment != state.reviewMoment { reviewMoment = state.reviewMoment }
        let waiting = Int(state.waitingEvents)
        if waitingEvents != waiting { waitingEvents = waiting }
        let follows = state.library.newFollowEvents > 0
        if newFollows != follows { newFollows = follows }
        if signedIn != state.signedIn { signedIn = state.signedIn }
        if passwordRecovery != state.session.passwordRecovery { passwordRecovery = state.session.passwordRecovery }
        let districts = Set(state.zones.compactMap { ($0 as? ZoneArea)?.districtId })
        if followedDistricts != districts { followedDistricts = districts }
        if popularArtists != state.popularArtists { popularArtists = state.popularArtists }
        if artistMatches != state.artistMatches { artistMatches = state.artistMatches }
        if cityName != state.city.name { cityName = state.city.name }
        if self.districts != state.city.districts { self.districts = state.city.districts }
        if citySuggestions != state.city.suggestions { citySuggestions = state.city.suggestions }
        if taste != state.taste { taste = state.taste }
        let artists = Set(state.library.follows.filter { $0.kind == .artist }.map(\.targetId))
        if followedArtists != artists { followedArtists = artists }
        if createStart != state.createStart { createStart = state.createStart }
        let trips = state.trips.saved.map { MineTrip(saved: $0, remindsAt: state.tripReminderAt(saved: $0)?.int64Value) }
        if savedTrips != trips { savedTrips = trips }
        // Kotlin-інтерфейс — протокол без `Equatable`: порівнюємо за посиланням.
        if (notice as AnyObject?) !== (state.notice as AnyObject?) { notice = state.notice }
    }
}

@MainActor final class AppModel: ObservableObject {
    let graph: AppGraph
    var app: PoruchApp { graph.app }
    @Published var state: AppState?

    /// Swift-копії: кожен доступ до Kotlin-списку — міст.
    @Published private(set) var mapEntries: [EventIndexEntry] = []
    @Published private(set) var cards: [Event] = []
    /// `cards` — лише суцільний початок стрічки; картки стосу майданчика шукати тут.
    @Published private(set) var cardsByID: [String: Event] = [:]

    /// Ревізії — дешеві ключі замість порівняння списків. `eventsRevision` — лише зі складом подій.
    @Published private(set) var eventsRevision = 0
    private(set) var entriesRevision = 0
    private(set) var cardsRevision = 0

    /// Набори: Kotlin-масив був би лінійним пошуком через міст на кожну картку.
    @Published private(set) var savedIDs: Set<String> = []
    @Published private(set) var waitlistedIDs: Set<String> = []

    let root = RootScreenModel()
    lazy var homeScreen = HomeScreenModel(app: app)
    lazy var exploreScreen = ExploreScreenModel(app: app)
    lazy var myEventsScreen = MyEventsScreenModel(app: app)
    lazy var profileScreen = ProfileScreenModel(app: app)

    private var subscription: Subscription?
    private let network = NWPathMonitor()
    /// Порівнюємо версії, а не обходимо тисячі записів через міст на кожну емісію.
    private var lastIndexVersion: Int32 = -1
    private var lastFeedVersion: Int32 = -1
    private var lastSelectedID: String?
    private var indexIDs: Set<String> = []
    init() {
        #if DEBUG
        PoruchLog.shared.enabled = true
        #endif
        let info = Bundle.main.infoDictionary ?? [:]
        // Лише з Config.xcconfig через Info.plist: prod-бінарник не несе dev. Порожні — спільний шар каже «не налаштовано».
        let config = AppConfig(
            supabaseUrl: info["SUPABASE_URL"] as? String ?? "",
            publishableKey: info["SUPABASE_KEY"] as? String ?? "",
            home: HomeLocation.companion.Kyiv,
            authScheme: info["APP_AUTH_SCHEME"] as? String ?? "poriad",
            appVersion: info["CFBundleShortVersionString"] as? String ?? "dev",
            geocoderUrl: "https://photon.komoot.io/api/"
        )
        // Один обʼєкт на всі три ролі: делегат центру сповіщень один.
        let notifications = LocalReminderScheduler.shared
        graph = AppGraph(config: config, sessionStore: KeychainSessionStore(), reminders: notifications, requestNotifier: notifications, chatNotifier: notifications)
        PoruchLog.shared.i(tag: "app") { "graph created" }
        // Після графа: збережена відмова від аналітики діє з першої події. Без мережевого автозбору (URL несуть id);
        // replay ховає весь текст.
        if let key = info["AMPLITUDE_API_KEY"] as? String, !key.isEmpty {
            // Після першого кадру: Amplitude з replay налаштовується довго. Події до того йдуть лише у Firebase.
            Task { @MainActor in
                let amplitude = Amplitude(configuration: Configuration(
                    apiKey: key, optOut: !PoruchAnalytics.shared.enabled,
                    autocapture: AutocaptureOptions.all.subtracting(.networkTracking)
                ))
                amplitude.add(plugin: AmplitudeSwiftSessionReplayPlugin(sampleRate: 0.2, maskLevel: .conservative))
                let firebaseSink = PoruchAnalytics.shared.sink
                PoruchAnalytics.shared.sink = { name, params in
                    firebaseSink?(name, params)
                    amplitude.track(eventType: name, eventProperties: params)
                }
                let firebase = PoruchAnalytics.shared.collection
                PoruchAnalytics.shared.collection = { enabled in
                    firebase?(enabled)
                    amplitude.optOut = !enabled.boolValue
                }
            }
        } else {
            PoruchLog.shared.w(tag: "analytics") { "Amplitude API key missing — analytics disabled" }
        }
        // Не в `start`: монітор після `cancel` не перезапускається.
        network.pathUpdateHandler = { [app] path in app.networkChanged(available: path.status == .satisfied) }
        network.start(queue: .main)
        start()
    }
    func start() {
        guard subscription == nil else { return }
        subscription = app.observe { [weak self] state in
            DispatchQueue.main.async { self?.apply(state) }
        }
    }

    private func apply(_ state: AppState) {
        // Чернетки належать акаунту: після виходу стираємо.
        if self.state?.session.userId != nil && state.session.userId == nil { EventEditorModel.clearDrafts() }
        self.state = state
        root.apply(state)
        // Емісій багато, а індекс міняється рідко: перебудова лише за версією.
        let indexChanged = state.map.indexVersion != lastIndexVersion
        if indexChanged {
            lastIndexVersion = state.map.indexVersion
            indexIDs = Set(state.map.index.map(\.id))
            eventsRevision &+= 1
        }
        let selectedID = state.detail.event?.id
        if indexChanged || selectedID != lastSelectedID {
            lastSelectedID = selectedID
            let index = state.map.index
            // Обрана подія поза видачею — додаємо для піна. Сеанс прокату вже там через представника, інакше рахувався б двічі.
            if let selected = state.detail.event, !indexIDs.contains(selected.id),
               !index.contains(where: { run in run.sessions.contains { $0.id == selected.id } }) {
                mapEntries = index + [selected.asIndexEntry()]
            } else {
                mapEntries = index
            }
            entriesRevision &+= 1
        }
        if state.feedVersion != lastFeedVersion {
            lastFeedVersion = state.feedVersion
            cards = state.map.events
            cardsByID = Dictionary(uniqueKeysWithValues: state.map.events.map { ($0.id, $0) })
                .merging(state.cards.map { ($0.key as String, $0.value) }) { current, _ in current }
            cardsRevision &+= 1
        }
        // Лише зміну: кожне присвоєння @Published перемальовує всіх спостерігачів.
        let saved = Set(state.library.savedIds)
        if saved != savedIDs { savedIDs = saved }
        let waitlisted = Set(state.library.waitlistedIds)
        if waitlisted != waitlistedIDs { waitlistedIDs = waitlisted }
    }
    func stop() { subscription?.close(); subscription = nil }

    // Kotlin suspend — лише з головного потоку: обгортки на `@MainActor`-моделі, а не в `.refreshable` напряму.
    // Збій не кидає: він уже в `state.notice`.
    func reloadAll() async { try? await app.reloadAll() }
    func reloadMyEvents() async { try? await app.reloadMyEvents() }
    func reloadEvent(id: String) async { try? await app.reloadEvent(id: id) }

    /// Подія з повними медіа (картки стрічки їх не несуть). Nil — деталі не доїхали; збій уже в банері.
    func withMedia(_ event: Event) async -> Event? {
        guard !event.mediaLoaded else { return event }
        await reloadEvent(id: event.id)
        guard let detail = (app.state.value as? AppState)?.detail, detail.failure == nil, !detail.loading else { return nil }
        return detail.event.flatMap { $0.id == event.id ? $0 : nil }
    }
    deinit { network.cancel(); subscription?.close(); graph.close() }
}
