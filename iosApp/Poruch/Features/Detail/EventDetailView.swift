import SwiftUI
import PhotosUI
import EventKit
import Shared

struct EventRoute: Hashable, Identifiable {
    let id: String
    /// Id квитка-джерела zoom (`morphSource`); nil — звичайний перехід стосу.
    var morph: String? = nil
    var requests = false

    /// Zoom-перехід є лише з iOS 18; на 17 — звичайний.
    var zooms: Bool {
        guard #available(iOS 18, *) else { return false }
        return morph != nil
    }
}

struct EventScreen: View {
    let route: EventRoute
    @Environment(\.appModel) private var appModel
    @Environment(\.morphSpace) private var morphSpace
    var body: some View {
        EventDetailView(app: appModel!.app, eventID: route.id, zoomed: route.zooms && morphSpace != nil, focusRequests: route.requests)
            .equatable().id(route.id)
            .morphDestination(route.morph, in: morphSpace)
    }
}

struct MeetTarget: Identifiable {
    let at: String
    var id: String { at }
}

/// `Equatable` за id: стек створює view заново на кожну емісію кореня, а стан екрана дає `DetailScreenModel`.
struct EventDetailView: View, Equatable {
    static func == (lhs: EventDetailView, rhs: EventDetailView) -> Bool { lhs.eventID == rhs.eventID }
    /// Без підписки на весь `AppModel`: деталі перемальовуються лише зі свого `DetailScreenState`.
    @Environment(\.appModel) var appModel
    var model: AppModel { appModel! }
    @Environment(\.dismiss) var dismiss
    @StateObject var actions: EventActionsModel
    @StateObject var screen: DetailScreenModel
    @State var editing = false
    @State var auth: AuthReason?
    @State var cancelling = false
    @State var declining: Attendee?
    @State var reporting: ReportTarget?
    @State var blocking = false
    @State var openingContact = false
    @State var threadsEvent: Event?
    @State var joinTapped = false
    @State var stampHit = 0
    @State var askingBirthDate = false
    /// Класом, а не `@State CGFloat`: зміщення читають лише обкладинка, смуга статусу й згасання назви, а не весь екран.
    @State var scroll = DetailScroll()
    /// У стосі — смуга статусу, у шторці майже нуль, а число з вікна там завищене. Початкове — для першого кадру в стосі; далі `onGeometryChange`.
    @State var topInset: CGFloat = measuredStatusBarInset()
    /// Панель дії виїжджає після zoom: рамка переходу різала її по-живому.
    @State private var barRisen = false
    @State var showAllPeople = false
    @State var showingPerson = false
    @State var showOthersHere = false
    @State var seekingCompany = false
    @State var companyAsked = false
    @State var companyFocusTick = 0
    @State var companyFocusTarget = companySectionID
    @State var companyFlash: String?
    @State var loaderShown = false
    @State var matched: EventRoute?
    @State var writingTo: ChatRoute?
    @State var payTermsFor: PayTermsTarget?
    @State var payInfoShown = false
    @State var sharing: ShareText?
    @State var inviting = false
    @State var boughtPrompt = false
    @State var addingTicket = false
    @State var ticketSource = "bought"
    @State var movingMeet: MeetTarget?
    @Environment(\.scenePhase) var scenePhase
    @Environment(\.dynamicTypeSize) var typeSize
    @Environment(\.openMap) var openMap

    /// Id відкритої події від того, хто відкриває, а не зі стану.
    let eventID: String
    /// З zoom потяг униз згортає деталі, тож оновлення потягом нема: жести билися.
    let zoomed: Bool
    let focusRequests: Bool
    @State private var requestsFocused = false

    init(app: PoruchApp, eventID: String, zoomed: Bool = false, focusRequests: Bool = false) {
        self.eventID = eventID
        self.zoomed = zoomed
        self.focusRequests = focusRequests
        _actions = StateObject(wrappedValue: EventActionsModel(app: app))
        _screen = StateObject(wrappedValue: DetailScreenModel(app: app, eventID: eventID))
    }

    var body: some View {
        let view = screen.state
        Group {
            if let event = view.event {
                detail(event, view)
            } else if !view.loading {
                VStack(spacing: Space.lg) {
                    if view.offline {
                        OfflineState(message: Copy.offline_event_hint, actionLabel: Copy.try_again) { model.app.openEvent(id: eventID) }
                    } else {
                        EmptyState(
                            glyph: PoruchIcons.calendarAlert, title: Copy.err_event_unavailable,
                            message: Copy.event_unavailable_hint,
                            actionLabel: Copy.try_again
                        ) { model.app.openEvent(id: eventID) }
                    }
                    SecondaryButton(title: Copy.back) { dismiss() }
                }
                .padding(Space.page).frame(maxWidth: .infinity, maxHeight: .infinity).background(Palette.canvas)
            } else {
                ZStack(alignment: .top) {
                    Palette.canvas.ignoresSafeArea()
                    if let card = homeCard() {
                        EventArt(event: card, maxDimension: heroHeight, glyphSize: 260, glyphDrop: 120, fill: true)
                            .frame(height: heroHeight).frame(maxWidth: .infinity).clipped()
                            .overlay(photoScrim)
                            .ignoresSafeArea(edges: .top)
                    }
                    PoruchLoader().opacity(loaderShown ? 1 : 0).frame(maxWidth: .infinity, maxHeight: .infinity)
                }
                .task { try? await Task.sleep(for: .milliseconds(400)); loaderShown = true }
            }
        }
        // Інший екран деталей міг перебрати єдиний слот відкритої події: просимо назад.
        .onAppear { screen.reopen() }
        .onChange(of: ageRequired) { _, required in
            guard required else { return }
            model.app.clearNotice()
            askingBirthDate = true
        }
        .sheet(isPresented: $askingBirthDate) {
            AgeDateSheet {
                if let event = screen.state.event { _ = actions.perform(screen.state.action, on: event, signedIn: true) }
            }
        }
        .threadsShare($threadsEvent)
        .hidesTabBar()
        .toolbar(.hidden, for: .navigationBar)
        // Вхід чистить відкриту подію: після шторки просимо її знову, інакше лишався б лоадер.
        .sheet(item: $auth, onDismiss: { screen.reopen() }) { reason in NavigationStack { AuthView(reason: reason) } }
        .personSheet(model, isPresented: $showingPerson, request: { userId in
            guard let event = view.event, view.organizer, view.requests.contains(where: { $0.userId == userId }) else { return nil }
            return PersonRequest(
                approve: { model.app.approveMember(eventId: event.id, userId: userId) },
                decline: { model.app.declineMember(eventId: event.id, userId: userId) },
                approveTitle: view.payOnline ? Copy.approve_paid : Copy.approve
            )
        }, write: { userId in
            guard let event = view.event, view.canWriteTo(userId: userId) else { return nil }
            return { writingTo = ChatRoute(id: event.id, thread: userId) }
        }, onBlocked: { userId in
            if userId == view.event?.organizerId { dismiss() }
        })
        .onDisappear { model.app.closePerson() }
        .onChange(of: view.createdCompanion) { _, created in
            guard let created, let event = view.event else { return }
            model.app.clearCreatedCompanion()
            sharing = ShareText(text: Copy.companion_share_text("\(event.title)", "\(eventDate(event))", EventLinks.shared.url(eventId: created)))
        }
        .sheet(item: $sharing) { share in ActivitySheet(items: [share.text]).presentationDetents([.medium, .large]) }
        .onChange(of: view.matchedCompanion) { _, id in
            guard let id else { return }
            model.app.clearMatchedCompanion()
            matched = EventRoute(id: id)
        }
        .navigationDestination(item: $matched) { EventDetailView(app: model.app, eventID: $0.id).equatable().id($0.id) }
        .navigationDestination(item: $writingTo) { ChatView(eventID: $0.id, thread: $0.thread) }
        .modifier(PayTermsFlow(target: $payTermsFor, writingTo: $writingTo, joinTapped: $joinTapped, requested: view.opensPaymentChat))
        .sheet(isPresented: $seekingCompany) { if let event = view.event { CompanionSheet(event: event) } }
        .sheet(item: $movingMeet) { target in
            if let event = view.event, let parent = view.companionOf, let start = parent.startsAt {
                CompanionSheet(moving: event, parent: parent, startsAt: start, to: target.at)
            }
        }
        .onChange(of: scenePhase) { _, phase in
            guard phase == .active, model.app.takeBoughtPrompt(eventId: screen.sessionID) else { return }
            withAnimation(.snappy) { boughtPrompt = true }
        }
        .ticketPicker($addingTicket, source: ticketSource, event: screen.sessionID)
        .task(id: boughtPrompt) {
            guard boughtPrompt else { return }
            try? await Task.sleep(for: .seconds(10))
            guard !Task.isCancelled, boughtPrompt else { return }
            withAnimation(.snappy) { boughtPrompt = false }
            model.app.boughtPromptAnswered(saved: false, ticket: false)
        }
    }

    private var ageRequired: Bool { (model.root.notice as? AppNoticeFailed)?.error is AppErrorAgeRequired }

    /// Та сама рамка й декодування, що в `HeroBackdrop`: шапка потім бере картинку з кеша, а не блимає.
    private func homeCard() -> Event? {
        let home = model.homeScreen.state
        return home.feed.first { $0.event.id == eventID }?.event
            ?? home.people.first { $0.event.id == eventID }?.event
            ?? home.company.first { $0.event.id == eventID }?.event
    }

    @ViewBuilder
    func detail(_ event: Event, _ view: DetailScreenState) -> some View {
        ScrollViewReader { proxy in
            ZStack(alignment: .bottom) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        if zoomed { Color.clear.frame(height: topInset) }
                        hero(event, view)
                        sections(event, view).padding(.horizontal, Space.page).padding(.top, Space.xl)
                            .padding(.bottom, view.canSeekCompany ? 210 : 140)
                            .motion(value: view.loading)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(Palette.canvas, in: UnevenRoundedRectangle(
                                topLeadingRadius: Corner.xl, topTrailingRadius: Corner.xl, style: .continuous))
                    }
                    // Напряму в `scroll`, без `Binding(get:)`: геттер біндингу читався в тілі екрана, і кожен кадр прокрутки перераховував увесь екран.
                    .onGeometryChange(for: CGFloat.self) { $0.frame(in: .named(detailScrollSpace)).minY } action: { scroll.offset = $0 }
                }
                .coordinateSpace(name: detailScrollSpace)
                .refreshable(if: !zoomed) { await screen.refresh() }
                .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.top } action: { if !zoomed { topInset = $0 } }
                // Під час zoom верхня safe area нульова й зʼявляється лише наприкінці (стрічка стрибала на 60 pt), тож відступ — сталий, з вікна.
                .ignoresSafeArea(.container, edges: zoomed ? .top : [])
                .background(alignment: .top) { HeroBackdrop(event: event, scroll: scroll) }
                .overlay(alignment: .top) { StatusStrip(scroll: scroll, topInset: topInset) }
                VStack(spacing: Space.sm) {
                    if boughtPrompt { boughtCard(event, view) }
                    stickyBar(event, view)
                }
                // Короткий рух, а не виїзд з-за краю: у цю мить головний потік зайнятий, і пружина на 240 pt рвалась кадрами.
                .offset(y: zoomed && !barRisen ? 32 : 0)
                .opacity(zoomed && !barRisen ? 0 : 1)
                // Затримка в самій анімації (~0,3 с): сигналу кінця zoom SwiftUI не дає, а `transitionCoordinator` каже його аж за 1–1,3 с.
                .onAppear {
                    guard zoomed, !barRisen else { return }
                    withMotion(.easeOut(duration: 0.3).delay(0.3)) { barRisen = true }
                }
            }
            .onChange(of: companyFocusTick) { _, _ in
                let target = companyFocusTarget
                withMotion(Motion.spring) { proxy.scrollTo(target, anchor: UnitPoint(x: 0.5, y: 0.12)) }
                withAnimation(.easeOut(duration: 0.2).delay(0.25)) { companyFlash = target }
                Task {
                    try? await Task.sleep(for: .milliseconds(1400))
                    withAnimation(.easeOut(duration: 0.6)) { if companyFlash == target { companyFlash = nil } }
                }
            }
            // Запити приходять після події, тож чекаємо на них; пауза — щоб перехід стосу встиг лягти.
            .onChange(of: focusRequests && view.organizer && !view.requests.isEmpty, initial: true) { _, ready in
                guard ready, !requestsFocused else { return }
                requestsFocused = true
                Task {
                    try? await Task.sleep(for: .milliseconds(350))
                    companyFocusTarget = requestsSectionID
                    companyFocusTick += 1
                }
            }
            .onChange(of: view.companyTeaser?.mine == true) { _, mine in
                guard mine, companyAsked else { return }
                companyAsked = false
                focusCompany(people: false)
            }
        }
        .background(Palette.canvas)
        // Тут, а не в корені: з мапи деталі відкриваються шторкою, і корінь лежав би під нею.
        .coachMarks([.companion, .invite], enabled: view.canSeekCompany || (view.canInvite && view.signedIn))
        .modifier(DetailSheets(event: event, view: view, editing: $editing, actions: actions))
        .modifier(DetailDialogs(event: event, view: view, openingContact: $openingContact, cancelling: $cancelling, declining: $declining, blocking: $blocking, reporting: $reporting, actions: actions))
    }

    /// Окремою функцією: в одному виразі компілятор не встигав вивести тип.
    @ViewBuilder
    func sections(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            if let pending = view.pendingMeet, let parent = view.companionOf { meetDecision(event, parent, pending, view) }
            if let goal = view.gather, let room = view.room { gatherBlock(event, goal, room, view) }
            if let room = view.room, room.hasAgeLimit || room.approvalRequired { restrictions(room) }
            if let parent = view.companionOf {
                NavigationLink(value: EventRoute(id: parent.id)) {
                    HStack(spacing: Space.md) {
                        PoruchIcon(glyph: PoruchIcons.social, size: 20).foregroundStyle(Palette.ink)
                            .frame(width: 40, height: 40).background(Palette.surfaceMuted, in: RoundedRectangle(cornerRadius: Corner.xs, style: .continuous))
                        Text(Copy.companion_parent("\(TitleRules.shared.display(title: parent.title))")).font(PoruchFont.cardName).kerning(-0.2).foregroundStyle(Palette.ink)
                            .multilineTextAlignment(.leading).lineLimit(2)
                        Spacer(minLength: Space.sm)
                        PoruchIcon(glyph: PoruchIcons.chevronRight, size: 16).foregroundStyle(Palette.inkTertiary)
                    }
                    .padding(Space.lg).contentShape(Rectangle())
                }
                .buttonStyle(PressableStyle(pressedScale: 1)).cardSurface()
                .accessibilityElement(children: .combine)
            }
            if let listing = view.listing, listing.needsAttention { ticketsBlock(event, listing, view) }
            externalActions(event, view)
            if view.sessions.count > 1 { sessionRail(event, view.sessions) }
            if !event.artists.isEmpty {
                lineup(event)
                radarRow(view)
            }
            facts(event)
            if let code = event.activePromo(now: nowInstant()) {
                PromoTicket(event: event, code: code) { model.app.promoCopied(eventId: event.id) }.id(event.id)
            }
            if let listing = view.listing, !listing.needsAttention { ticketsBlock(event, listing, view) }
            else if view.listing == nil, !view.myTickets.isEmpty { yourTickets(view.myTickets) }
            if view.canWantCompany && !view.cancelled { companySection(view).id(companySectionID) }
            else if !view.companions.isEmpty && !view.cancelled { companionsSection(view) }
            if let room = view.room, !(view.organizer && view.attendees.isEmpty && room.attendeeCount == 0) { people(room, view) }
            if view.canAsk { askOrganizer(view) }
            if !event.addressLocked { venue(event, view) }
            if !view.organizer && !view.cancelled && !view.ended { safety() }
            description(event)
            if !view.organizer && !view.othersHere.isEmpty { othersHereSection(view.othersHere, placeName: event.placeName) }
            if view.hasChat || view.contactURL != nil { contact(view) }
            if view.organizer && !view.requests.isEmpty {
                joinRequests(event, view).id(requestsSectionID).overlay { companyFlashRing(requestsSectionID).padding(-Space.sm) }
            }
            if view.organizer && !view.questionsWithoutRequests.isEmpty { questions(event, view) }
            if view.canRate { RateEventSection(event: event, mine: view.myRating) }
            if view.organizer && view.ended && !view.cancelled { RatingsSummary(ratings: view.ratings) }
            if view.organizer && !view.cancelled && !view.ended { organizerActions(view) }
            if !view.organizer { safetyActions(view) }
        }
    }

    @ViewBuilder
    func description(_ event: Event) -> some View {
        if !event.displayDescription.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            SectionHeader(title: Copy.description)
            DescriptionText(text: event.displayDescription)
        }
        if let url = sourceURL(event) {
            Link(Copy.listing_read_more, destination: url)
                .font(PoruchFont.button).foregroundStyle(Palette.brand)
        }
    }
}

/// Винесено з `detail`, щоб вираз лишався компільованим.
struct DetailSheets: ViewModifier {
    @EnvironmentObject var model: AppModel
    let event: Event
    let view: DetailScreenState
    @Binding var editing: Bool
    @ObservedObject var actions: EventActionsModel

    func body(content: Content) -> some View {
        content
        .sheet(isPresented: $editing) { EventEditor(event: event, app: model.app, home: model.state) }
        .sheet(item: Binding(
            get: { actions.calendarStore.map(CalendarSession.init) },
            set: { if $0 == nil { actions.calendarStore = nil } }
        )) { session in
            CalendarEditor(event: event, store: session.store)
        }
    }
}

struct DetailDialogs: ViewModifier {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) var dismiss
    let event: Event
    let view: DetailScreenState
    @Binding var openingContact: Bool
    @Binding var cancelling: Bool
    @Binding var declining: Attendee?
    @Binding var blocking: Bool
    @Binding var reporting: ReportTarget?
    @ObservedObject var actions: EventActionsModel

    func body(content: Content) -> some View {
        content
        .confirmationDialog(
            Copy.contact_confirm_body(view.contactURL.map { ContactRules.shared.host(url: $0.absoluteString) } ?? Copy.contact_unknown_site),
            isPresented: $openingContact, titleVisibility: .visible
        ) {
            Button(Copy.contact_confirm_open) { if let url = view.contactURL { UIApplication.shared.open(url) } }
        }
        .confirmationDialog(Copy.cancel_event_confirm, isPresented: $cancelling, titleVisibility: .visible) {
            Button(Copy.cancel_event, role: .destructive) { actions.cancel(event) }
        }
        .confirmationDialog(Copy.decline_confirm_title, isPresented: Binding(get: { declining != nil }, set: { if !$0 { declining = nil } }), titleVisibility: .visible) {
            Button(Copy.decline, role: .destructive) { if let person = declining { model.app.declineMember(eventId: event.id, userId: person.userId) } }
        } message: {
            let name = declining.map { $0.name.isEmpty ? Copy.chat_member : $0.name } ?? Copy.chat_member
            Text(view.payOnline ? Copy.decline_confirm_body_pay(name) : Copy.decline_confirm_body(name))
        }
        .confirmationDialog(
            Copy.block_user_body,
            isPresented: $blocking, titleVisibility: .visible
        ) {
            Button(Copy.block_confirm, role: .destructive) {
                if let organizerId = event.organizerId {
                    model.app.blockUser(userId: organizerId)
                }
                dismiss()
            }
        }
        .sheet(item: $reporting) { target in
            ReportSheet(target: target) { reason, details in
                switch target {
                case .event: model.app.reportEvent(eventId: event.id, reason: reason, details: details)
                case .organizer:
                    if let organizerId = event.organizerId {
                        model.app.reportUser(userId: organizerId, reason: reason, details: details)
                    }
                case .message, .person: break
                }
            }.presentationDetents([.medium, .large])
        }
    }
}

extension View {
    @ViewBuilder func refreshable(if enabled: Bool, action: @escaping @Sendable () async -> Void) -> some View {
        if enabled { refreshable(action: action) } else { self }
    }
}

let rosterCollapsed = 3
let heroHeight: CGFloat = 480
let heroTextFadeFrom: CGFloat = 100
let heroTextFade: CGFloat = 140
let scrimFade: CGFloat = 40
let heroParallax: CGFloat = 0.5
let detailScrollSpace = "detail"

let companySectionID = "company-section"
let requestsSectionID = "requests-section"
let companyPeopleID = "company-people"

/// Зміщення читають лише вигляди нижче, тож кадр прокрутки не перераховує секції й панель дії.
@Observable final class DetailScroll {
    var offset: CGFloat = 0 {
        // Окремий прапорець, що міняється рідко: карусель читає його, а не зміщення на кожен кадр.
        didSet {
            let visible = offset > -heroHeight * 0.8
            if heroVisible != visible { heroVisible = visible }
        }
    }
    var mediaPage = 0
    private(set) var heroVisible = true
}

/// При потягу розтягується, при прокрутці — паралакс (з Reduce Motion — разом зі стрічкою). Стрічка лишається в safe area, щоб індикатор потягу було видно.
private struct HeroBackdrop: View {
    let event: Event
    let scroll: DetailScroll
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Карусель їде зі стрічкою, тож шапка з її сторінкою — без паралаксу.
    private var page: URL? {
        guard !event.media.isEmpty else { return nil }
        let item = event.media[min(scroll.mediaPage, event.media.count - 1)]
        return URL(string: item.kind == .video ? item.poster ?? "" : item.url)
    }
    var body: some View {
        let offset = scroll.offset
        let page = page
        Group {
            if let page {
                CachedImage(url: page, maxDimension: heroHeight, fill: true).id(page)
            } else {
                EventArt(event: event, maxDimension: heroHeight, glyphSize: 260, glyphDrop: 120, fill: true)
            }
        }
            .frame(height: heroHeight + max(offset, 0)).frame(maxWidth: .infinity).clipped()
            .overlay(photoScrim)
            .offset(y: min(offset, 0) * (reduceMotion || !event.media.isEmpty ? 1 : heroParallax))
            .ignoresSafeArea(edges: .top)
    }
}

/// Колір полотна — лише коли аркуш доїхав до годинника: раніше світла смуга відрізала б темну обкладинку.
private struct StatusStrip: View {
    let scroll: DetailScroll
    let topInset: CGFloat
    var body: some View {
        Palette.canvas.frame(height: topInset).ignoresSafeArea(edges: .top)
            .opacity(min(max((-scroll.offset - (heroHeight - topInset - Corner.xl - scrimFade)) / scrimFade, 0), 1))
            .allowsHitTesting(false)
    }
}

/// Окремим виглядом, а не модифікатором: тіло модифікатора SwiftUI рахує разом із батьком, і зміщення перераховувало б увесь екран.
struct HeroTextFade<Content: View>: View {
    let scroll: DetailScroll
    @ViewBuilder let content: Content
    var body: some View {
        let scrolled = min(max(1 - (-scroll.offset - heroTextFadeFrom) / heroTextFade, 0), 1)
        // Скасовану не приглушуємо: біла назва на 70 % втрачала контраст на затемненні; скасування каже штамп.
        content.opacity(scrolled)
    }
}
