import SwiftUI
import Shared
import FirebaseCore
import FirebaseAnalytics
import FirebaseCrashlytics
import StoreKit
import GoogleSignIn

@main struct PoruchApplication: App {
    @UIApplicationDelegateAdaptor(PushDelegate.self) private var pushDelegate
    @StateObject private var model = AppModel()
    @Environment(\.scenePhase) private var scenePhase
    init() {
        // Єдиний системний заголовок («Знайти місто»): шрифт бренду, росте з Dynamic Type.
        if let display = UIFont(name: "SofiaSansCondensed-ExtraBold", size: 38) {
            UINavigationBar.appearance().largeTitleTextAttributes = [
                .font: UIFontMetrics(forTextStyle: .largeTitle).scaledFont(for: display), .kern: -0.4
            ]
        }
        // Збірка без ключів: без GoogleService-Info.plist `FirebaseApp.configure()` падає.
        if Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist") != nil {
            FirebaseApp.configure()
            PoruchAnalytics.shared.sink = { name, params in Analytics.logEvent(name, parameters: params) }
            // NSError групується за domain — туди назва проблеми; текст — лише безпечний підсумок винятку.
            let crashlytics = Crashlytics.crashlytics()
            PoruchLog.shared.breadcrumbs = { crashlytics.log($0) }
            PoruchLog.shared.reporter = { issue, error in
                crashlytics.record(error: NSError(domain: issue, code: 0, userInfo: error.map { [NSLocalizedDescriptionKey: $0.summary()] }))
            }
            // Хук кличеться одразу з поточним значенням; збережене спільний шар ставить до першої події.
            PoruchAnalytics.shared.collection = { enabled in
                Analytics.setAnalyticsCollectionEnabled(enabled.boolValue)
                crashlytics.setCrashlyticsCollectionEnabled(enabled.boolValue)
            }
        }
    }
    var body: some Scene {
        WindowGroup {
            RootView().environmentObject(model).environment(\.appModel, model).tint(Palette.brand)
                .overlay { SplashView(root: model.root) }
                .onOpenURL { url in
                    if url.isFileURL {
                        TicketFiles.intake(model) { await TicketFiles.load(url, app: model.app, origin: "share") }
                        return
                    }
                    if GIDSignIn.sharedInstance.handle(url) { return }
                    if let id = EventLinks.shared.eventId(link: url.absoluteString) {
                        model.app.eventLinkOpened(link: url.absoluteString)
                        PushDelegate.open(eventId: id, chat: false)
                    } else {
                        model.app.handleAuthCallback(url: url.absoluteString)
                    }
                }
                .onAppear { PushDelegate.app = model.app }
                .onChange(of: scenePhase) { _, phase in
                    if phase == .active {
                        model.start(); model.app.resume(); LocalReminderScheduler.shared.reschedule(); PushDelegate.reportPermission()
                    }
                    if phase == .background { model.stop() }
                }
        }
    }
}

/// Вступ грає раз; якщо головна ще без відповіді — петля `idle`, доки `launchReady` (не довше 3,5 с від появи).
private struct SplashView: View {
    let root: RootScreenModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var done = false
    @State private var titled = false
    @State private var idle = false
    var body: some View {
        if !done, !reduceMotion {
            ZStack {
                Palette.canvas.ignoresSafeArea()
                BrandAnimation(name: "Splash", marker: idle ? "idle" : "intro", loop: idle, onFinish: introEnded)
                    .frame(width: 280, height: 280)
                    // Оверлеєм, не в стовпці: мапа лишається точно в центрі, як на екрані запуску.
                    .overlay(alignment: .bottom) {
                        VStack(spacing: Space.xs) {
                            Text(Copy.brand_name).font(PoruchFont.brandDisplay).kerning(-0.5).foregroundStyle(Palette.ink)
                        }
                        .fixedSize()
                        .alignmentGuide(.bottom) { $0[.top] - Space.xs }
                        .opacity(titled ? 1 : 0).offset(y: titled ? 0 : 8)
                    }
            }
            .transition(.asymmetric(insertion: .identity, removal: .scale(scale: 2.4).combined(with: .opacity)))
            .onChange(of: root.launchReady) { _, ready in if ready && idle { finish() } }
            .task {
                try? await Task.sleep(for: .milliseconds(750))
                withAnimation(.easeOut(duration: 0.4)) { titled = true }
                // Страховка: мережа висить чи анімація не відіграла.
                try? await Task.sleep(for: .milliseconds(2750))
                finish()
            }
        }
    }

    private func introEnded() {
        guard !idle else { return }
        if root.launchReady { finish() } else { idle = true }
    }

    private func finish() {
        guard !done else { return }
        withAnimation(.easeIn(duration: 0.45)) { done = true }
    }
}

private func tabItems(waiting: Int, newFollows: Bool) -> [TabItem] {
    [
        TabItem(id: 0, label: Copy.home, glyph: PoruchIcons.tabHome, selectedGlyph: PoruchIcons.tabHomeOn),
        TabItem(id: 1, label: Copy.map, glyph: PoruchIcons.tabMap, selectedGlyph: PoruchIcons.tabMapOn),
        TabItem(id: 2, label: Copy.my_events, glyph: PoruchIcons.tabMine, selectedGlyph: PoruchIcons.tabMineOn, badge: waiting),
        TabItem(id: 3, label: Copy.profile, glyph: PoruchIcons.tabProfile, selectedGlyph: PoruchIcons.tabProfileOn, dot: newFollows)
    ]
}

struct RootView: View {
    /// Без підписки на весь `AppModel`: корінь перераховується лише з `RootScreenModel`.
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    private var root: RootScreenModel { model.root }
    @State private var tab = 0
    @State private var newPassword = false
    @State private var creating = false
    @State private var choosingCreate = false
    @State private var createStart: CreateStart?
    @State private var tabBarHidden = false
    /// Явні шляхи, не `navigationDestination(isPresented:)`: після `dismiss()` SwiftUI не завжди скидав біндінг.
    @State private var homePath = NavigationPath()
    @State private var minePath = NavigationPath()
    @State private var profilePath = NavigationPath()
    @State private var mapPath = NavigationPath()
    /// Мапа закриває свої шторки на кожну зміну.
    @State private var mapToken = 0
    @StateObject private var location = LocationFinder()
    @State private var digest: WeekendDigest?
    @State private var digestAsking = false
    @AppStorage("poruch.deckDone") private var deckDone = false
    @State private var deck: DeckCards?
    @State private var digestAnswered = false
    /// Лічильник збільшує `DigestPrompt` уже після цього читання, тож на першому запуску тут 0.
    @State private var newcomer = UserDefaults.standard.integer(forKey: "poruch.launches") < 2
    @Environment(\.requestReview) private var requestReview
    @Namespace private var morph
    /// Морф вимкнено: вміст головної стрибав при переході в деталі й назад.
    private let morphs = false
    var body: some View {
        // Поки стану нема, невідомо, чи потрібен онбординг: нейтральне полотно, без запиту геолокації.
        if root.ready {
            if root.needsOnboarding {
                OnboardingView()
            } else {
                app
                    // Одразу після онбордингу: стос чекає на місто. Обране в онбордингу руками — без системного питання.
                    .onAppear { if model.app.cityChosen() { location.skip() } else { location.request() } }
                    .task {
                        digest = await DigestPrompt.due(model.app)
                        // Видачу могли чекати кілька секунд: поверх іншого екрана чи стосу не питаємо, спитає наступний запуск.
                        digestAsking = digest != nil && tab == 0 && homePath.isEmpty && !creating && deck == nil && root.shownTicket == nil
                    }
                    .task { await openFirstDeck() }
                    .fullScreenCover(item: $deck) { DeckView(cards: $0.events) { deck = nil } }
                    .onChange(of: root.followsMade) { _, made in if made > 0 { FollowPrompt.ask() } }
                    // У стосі про сповіщення питає його кінець, а не перша закладка.
                    .onChange(of: root.savesMade) { _, made in if made > 0 && deck == nil { ReminderPrompt.offer(model.app) } }
                    .onChange(of: root.reviewMoment) { _, moment in
                        guard moment else { return }
                        let due = ReviewPrompt.due()
                        model.app.reviewMomentHandled(prompted: due)
                        // Шторка оцінки ще закривається: вікно поверх анімації iOS мовчки пропускає.
                        if due { Task { try? await Task.sleep(for: .seconds(1)); requestReview() } }
                    }
                    // Не `alert`: усі питання в застосунку — нижнім листом.
                    .sheet(isPresented: $digestAsking, onDismiss: { if !digestAnswered { model.app.digestPromptLater(from: nil) } }) {
                        if let digest {
                            PromptSheet(
                                title: Copy.digest_prompt_title, message: Copy.digest_prompt_body, note: PushNote(digest, timed: true),
                                primary: Copy.digest_prompt_yes, secondary: Copy.digest_prompt_no,
                                onPrimary: {
                                    digestAnswered = true
                                    NotificationPermission.request { granted in
                                        model.app.digestPromptAnswered(granted: granted, from: nil)
                                        if granted { PushDelegate.registerIfAllowed() }
                                    }
                                }
                            )
                        }
                    }
                    .onReceive(location.$city) { city in
                        if let city { model.app.locatedCity(city: city) }
                    }
            }
        } else {
            Palette.canvas.ignoresSafeArea()
        }
    }

    /// Відповідь на системне питання чекаємо скільки треба, а місто й видачу — до 5 с: пізніше стос вискочив би посеред
    /// іншого екрана. Нове місто ставить `home.loading` одразу, тож стара видача за готову не зійде.
    /// ponytail: опитування раз на 200 мс, а не підписка на стан — раз за життя застосунку.
    private func openFirstDeck() async {
        guard newcomer, !deckDone else { return }
        while location.undecided {
            guard (try? await Task.sleep(for: .milliseconds(200))) != nil else { return }
        }
        let deadline = ContinuousClock.now + .seconds(5)
        var cards: [Event] = []
        while ContinuousClock.now < deadline {
            // Зі стору напряму: `model.state` оновлюється наступним проходом.
            if location.settled, let home = (model.app.state.value as? AppState)?.home, home.loaded, !home.loading {
                cards = model.app.deckCards()
                break
            }
            guard (try? await Task.sleep(for: .milliseconds(200))) != nil else { return }
        }
        deckDone = true
        // Людина вже пішла далі: стос поверх іншого екрана загубився б і вимкнув підказку «+».
        guard cards.count >= Int(DeckRules.shared.MIN), tab == 0, homePath.isEmpty, !creating, root.shownTicket == nil else { return }
        UserDefaults.standard.set(model.app.deckWeek(), forKey: "poruch.deckWeek")
        deck = DeckCards(events: cards)
    }

    /// Стоси скидаємо самі: `dismiss()` разом зі зміною вкладки SwiftUI пропускав, і `hidesTabBar()` деталей ховав таббар.
    private func showMap() {
        homePath = NavigationPath()
        minePath = NavigationPath()
        profilePath = NavigationPath()
        mapPath = NavigationPath()
        mapToken += 1
        tab = 1
    }

    private func reselectTab(_ tab: Int) {
        guard tab == 0 else { return }
        if homePath.isEmpty { NotificationCenter.default.post(name: .homeScrollToTop, object: nil) } else { homePath = NavigationPath() }
    }

    private func startCreating(from: String) {
        model.app.createStarted(from: from)
        choosingCreate = true
    }

    private var app: some View {
        ZStack(alignment: .bottom) {
            Palette.canvas.ignoresSafeArea()
            TabView(selection: $tab) {
                NavigationStack(path: $homePath) {
                    HomeView(
                        openMap: showMap, openProfile: { tab = 3 }, openMyEvents: { tab = 2 },
                        createEvent: { startCreating(from: $0) },
                        openEvent: { homePath.append(EventRoute(id: $0, morph: $1, requests: $2)) },
                        openChat: { homePath.append(ChatRoute(id: $0.id)) },
                        openFollows: { homePath.append(FollowsRoute()) },
                        openCollection: { homePath.append(CollectionRoute(kind: $0.key, from: "home")) },
                        openTrips: { homePath.append(TripsRoute(source: "home", saturday: $0)) }
                    )
                    .equatable()
                    .environment(\.homeCovered, deck != nil || (newcomer && !deckDone) || digestAsking || creating || choosingCreate
                        || !homePath.isEmpty || tab != 0 || root.shownTicket != nil)
                    .safeAreaPadding(.bottom, 92)
                    .toolbar(.hidden, for: .tabBar)
                    // Пуш ставить нову подію в той самий слот стосу: без `.id` SwiftUI лишав екран попередньої з її станом.
                    .navigationDestination(for: EventRoute.self) { EventScreen(route: $0) }
                    .navigationDestination(for: ChatRoute.self) { ChatView(eventID: $0.id, thread: $0.thread, fromDetail: $0.fromDetail).id($0) }
                    .navigationDestination(for: FollowsRoute.self) { _ in FollowsView() }
                    .navigationDestination(for: ArtistRoute.self) { ArtistView(route: $0) }
                    .navigationDestination(for: CollectionRoute.self) {
                        CollectionView(route: $0, app: model.app, open: { homePath.append(EventRoute(id: $0)) }, openMap: showMap)
                    }
                    .tripDestinations(app: model.app, path: $homePath)
                }.tag(0)
                NavigationStack(path: $mapPath) {
                    DiscoveryView(
                        openToken: mapToken, createEvent: { startCreating(from: $0) },
                        openEvent: { mapPath.append(EventRoute(id: $0, morph: $1)) }
                    ).equatable().toolbar(.hidden, for: .tabBar)
                        .navigationDestination(for: ArtistRoute.self) { ArtistView(route: $0) }
                        .navigationDestination(for: EventRoute.self) { EventScreen(route: $0) }
                        .navigationDestination(for: ChatRoute.self) { ChatView(eventID: $0.id, thread: $0.thread, fromDetail: $0.fromDetail).id($0) }
                }.tag(1)
                NavigationStack(path: $minePath) {
                    MyEventsView(
                        openEvent: { minePath.append(EventRoute(id: $0, morph: $1)) }, openChat: { minePath.append(ChatRoute(id: $0)) },
                        openThread: { minePath.append(ChatRoute(id: $0, thread: $1)) },
                        openTrip: { minePath.append(TripRoute(home: $0.home.city, eventId: $0.event.id, source: "mine")) }
                    )
                        .equatable()
                        .safeAreaPadding(.bottom, 92).toolbar(.hidden, for: .tabBar)
                        .navigationDestination(for: EventRoute.self) { EventScreen(route: $0) }
                        .navigationDestination(for: ChatRoute.self) { ChatView(eventID: $0.id, thread: $0.thread, fromDetail: $0.fromDetail) }
                        .navigationDestination(for: ArtistRoute.self) { ArtistView(route: $0) }
                        .tripDestinations(app: model.app, path: $minePath)
                }.tag(2)
                NavigationStack(path: $profilePath) {
                    ProfileView(
                        openFollows: { profilePath.append(FollowsRoute()) }, openPlaces: { profilePath.append(PlacesRoute()) },
                        openInterests: { profilePath.append(InterestsRoute()) }, openSettings: { profilePath.append(SettingsRoute()) },
                        openEvent: { profilePath.append(EventRoute(id: $0)) }
                    )
                        .safeAreaPadding(.bottom, 92).toolbar(.hidden, for: .tabBar)
                        .navigationDestination(for: FollowsRoute.self) { _ in FollowsView() }
                        .navigationDestination(for: PlacesRoute.self) { _ in MyPlacesView() }
                        .navigationDestination(for: InterestsRoute.self) { _ in InterestsView() }
                        .navigationDestination(for: SettingsRoute.self) { _ in SettingsView() }
                        .navigationDestination(for: BlockedRoute.self) { _ in BlockedView() }
                        .navigationDestination(for: ArtistRoute.self) { ArtistView(route: $0) }
                        .navigationDestination(for: EventRoute.self) { EventScreen(route: $0) }
                        .tripDestinations(app: model.app, path: $profilePath)
                }.tag(3)
            }
            .toolbar(.hidden, for: .tabBar)
            .onPreferenceChange(HidesTabBarKey.self) { hidden in tabBarHidden = hidden }
            if !tabBarHidden {
                PoruchTabBar(
                    items: tabItems(waiting: root.waitingEvents, newFollows: root.newFollows), selection: $tab, reselect: reselectTab,
                    createLabel: tab == 3 ? Copy.create : Copy.pass_org_create
                ) { startCreating(from: "fab") }
                .padding(.bottom, Space.sm)
                // Під клавіатурою, а не над нею: інакше закриває результати пошуку.
                .ignoresSafeArea(.keyboard, edges: .bottom)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .motion(value: tabBarHidden)
        .coachMarks(
            [.create],
            enabled: newcomer && tab == 0 && homePath.isEmpty && !tabBarHidden && !digestAsking && deck == nil && !creating
                && !location.undecided && deckDone
        )
        .onAppear {
            PushDelegate.openEvent = { id, chat, placeId, artistId, thread in
                creating = false
                choosingCreate = false
                dismissPresentedSheets()
                tab = 0
                minePath = NavigationPath()
                profilePath = NavigationPath()
                mapPath = NavigationPath()
                mapToken += 1
                if id == nil, let placeId { showMap(); model.app.openPlace(placeId: placeId); return }
                if let id, id.hasPrefix(collectionPrefix) {
                    var path = NavigationPath()
                    let parts = id.dropFirst(collectionPrefix.count).split(separator: ":").map(String.init)
                    path.append(CollectionRoute(kind: parts.first ?? "", from: "push", digest: parts.dropFirst().first))
                    homePath = path
                    return
                }
                if let id, id.hasPrefix(tripDigestPrefix) {
                    let parts = id.dropFirst(tripDigestPrefix.count).split(separator: ":").map(String.init)
                    guard parts.count == 3 else { homePath = NavigationPath(); return }
                    var path = NavigationPath()
                    path.append(TripsRoute(source: "push", saturday: parts[0]))
                    path.append(TripRoute(home: parts[1], eventId: parts[2], source: "push"))
                    homePath = path
                    return
                }
                if let id, id.hasPrefix(ReminderRules.shared.TICKET_PREFIX) {
                    root.shownTicket = TicketRoute(id: String(id.dropFirst(ReminderRules.shared.TICKET_PREFIX.count)))
                    return
                }
                if let id, let prefix = [tripPrefix, ReminderRules.shared.TRIP_SALE_PREFIX].first(where: id.hasPrefix) {
                    let event = String(id.dropFirst(prefix.count))
                    var path = NavigationPath()
                    if let saved = (model.app.state.value as? AppState)?.trips.saved.first(where: { $0.trip.event.id == event }) {
                        path.append(TripRoute(home: saved.trip.home.city, eventId: event, source: "reminder"))
                    } else {
                        // Поїздку вже прибрали — лишається подія.
                        model.app.selectEvent(id: event)
                        path.append(EventRoute(id: event))
                    }
                    homePath = path
                    return
                }
                if id == nil, let artistId {
                    var path = NavigationPath()
                    path.append(ArtistRoute(id: artistId))
                    homePath = path
                    return
                }
                guard let id else { homePath = NavigationPath(); return }
                model.app.selectEvent(id: id)
                var path = NavigationPath()
                if chat { path.append(ChatRoute(id: id, thread: thread)) } else { path.append(EventRoute(id: id)) }
                homePath = path
            }
        }
        .environment(\.openMap, showMap)
        .environment(\.morphSpace, morphs ? morph : nil)
        .createChoice(isPresented: $choosingCreate, app: model.app, own: { creating = true }, afisha: showMap)
        .sheet(isPresented: $creating, onDismiss: { createStart = nil }) {
            EventEditor(event: nil, app: model.app, home: model.state, start: createStart)
        }
        // Онбординг творця кінчається в редакторі; `initial`, бо стан приходить разом із появою застосунку.
        .onChange(of: root.createStart, initial: true) { _, start in
            guard let start else { return }
            model.app.createStartTaken()
            model.app.createStarted(from: "onboarding")
            createStart = start
            creating = true
        }
        // Шторка лишається після збереження: на ній друкується «Готово», закриває «Далі».
        .onChange(of: root.passwordRecovery, initial: true) { _, on in if on { newPassword = true } }
        .sheet(isPresented: $newPassword) { NewPasswordView() }
        .sheet(
            item: Binding(get: { root.ticketIntake.flatMap { $0.local ? nil : $0 } }, set: { root.ticketIntake = $0 }),
            onDismiss: { if let next = root.ticketNext { root.ticketNext = nil; root.shownTicket = next } }
        ) { TicketIntakeSheet(intake: $0) }
        .onChange(of: root.ticketAdded || root.showOrganizing) { _, show in
            guard show else { return }
            tab = 2
            minePath = NavigationPath()
        }
        .fullScreenCover(item: Binding(get: { root.shownTicket }, set: { root.shownTicket = $0 })) {
            TicketViewer(ticketID: $0.id, invite: $0.invite).morphDestination($0.morph, in: morphs ? morph : nil)
        }
        .notice(root.notice?.presented) { model.app.clearNotice() }
    }
}

/// SwiftUI-прапорці шторок у кожної вкладки свої, тож закриваємо все, що показує корінь вікна.
@MainActor private func dismissPresentedSheets() {
    let root = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first?.rootViewController
    root?.presentedViewController?.dismiss(animated: false)
}

/// UIKit вимикає свайп «назад» разом зі схованою панеллю (`.toolbar(.hidden)`): повертаємо його. З iOS 26 — і змах
/// з будь-якого місця екрана (`interactiveContentPopGestureRecognizer`). На корені стосу жест не починається.
extension UINavigationController: @retroactive UIGestureRecognizerDelegate {
    override open func viewDidLoad() {
        super.viewDidLoad()
        interactivePopGestureRecognizer?.delegate = self
        if #available(iOS 26, *) { interactiveContentPopGestureRecognizer?.delegate = self }
    }

    public func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        viewControllers.count > 1
    }

    /// Змах посеред екрана не забирає жест у горизонтального списку, мапи, повзунка й перемикача. Від краю — завжди «назад».
    public func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        guard gestureRecognizer !== interactivePopGestureRecognizer else { return true }
        let map: AnyClass? = NSClassFromString("MLNMapView")
        var view = touch.view
        while let current = view {
            if current is UISlider || current is UISwitch { return false }
            if let map, current.isKind(of: map) { return false }
            if let scroll = current as? UIScrollView, scroll.contentSize.width > scroll.bounds.width + 1,
               scroll.contentOffset.x > -scroll.adjustedContentInset.left + 1 { return false }
            view = current.superview
        }
        return true
    }
}
