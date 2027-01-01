import SwiftUI
import PhotosUI
import EventKit
import Shared

struct EventRoute: Hashable, Identifiable {
    let id: String
    /// Id квитка-джерела zoom (`morphSource`); nil — звичайний перехід стосу.
    var morph: String? = nil
    var requests = false
    /// Для `event_view`, коли картку відкриває значення, а не `selectEvent`.
    var from: String? = nil
}

struct EventScreen: View {
    let route: EventRoute
    @Environment(\.appModel) private var appModel
    @Environment(\.morphSpace) private var morphSpace
    var body: some View {
        EventDetailView(app: appModel!.app, eventID: route.id, from: route.from, focusRequests: route.requests)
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
    @State var confirmingLeave = false
    @State var askingBirthDate = false
    /// Класом, а не `@State CGFloat`: зміщення читають лише обкладинка, смуга статусу й згасання назви, а не весь екран.
    @State var scroll = DetailScroll()
    @State private var barRisen = false
    @State var showAllPeople = false
    @State var showingPerson = false
    @State var showOthersHere = false
    @State var seekingCompany = false
    @State var companyAsked = false
    @State var requestsFlash = false
    @State var sheet: CardSheet?
    /// Крок після закриття шторки (`leaveSheet`).
    @State var afterSheet: (() -> Void)?
    @State var openedArtist: ArtistRoute?
    @State var followToast = 0
    @State private var toastShown = false
    @State var loaderShown = false
    @State var matched: EventRoute?
    @State var writingTo: ChatRoute?
    @State var payTermsFor: PayTermsTarget?
    @State var payInfoShown = false
    @State var sharing: ShareText?
    @State var inviting = false
    @State var remindPrompt = false
    @State var addingTicket = false
    @State var movingMeet: MeetTarget?
    @State var repeating: RepeatDraft?
    @Environment(\.scenePhase) var scenePhase
    @Environment(\.dynamicTypeSize) var typeSize
    @Environment(\.openMap) var openMap

    /// Id відкритої події від того, хто відкриває, а не зі стану.
    let eventID: String
    let focusRequests: Bool
    @State private var requestsFocused = false

    init(app: PoruchApp, eventID: String, from: String? = nil, focusRequests: Bool = false) {
        self.eventID = eventID
        self.focusRequests = focusRequests
        _actions = StateObject(wrappedValue: EventActionsModel(app: app))
        _screen = StateObject(wrappedValue: DetailScreenModel(app: app, eventID: eventID, from: from))
    }

    var body: some View {
        let view = screen.state
        withPerson(Group {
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
                ZStack {
                    Palette.canvas.ignoresSafeArea()
                    PoruchLoader().opacity(loaderShown ? 1 : 0).frame(maxWidth: .infinity, maxHeight: .infinity)
                }
                .task { try? await Task.sleep(for: .milliseconds(400)); loaderShown = true }
            }
        }, view, inSheet: false)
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
            leaveSheet { matched = EventRoute(id: id) }
        }
        .navigationDestination(item: $matched) { EventDetailView(app: model.app, eventID: $0.id).equatable().id($0.id) }
        .navigationDestination(item: $openedArtist) { ArtistView(route: $0) }
        .navigationDestination(item: $writingTo) { ChatView(eventID: $0.id, thread: $0.thread, fromDetail: true) }
        .modifier(PayTermsFlow(target: $payTermsFor, writingTo: $writingTo, joinTapped: $joinTapped, requested: view.opensPaymentChat))
        .sheet(isPresented: $seekingCompany) { if let event = view.event { CompanionSheet(event: event) } }
        .sheet(item: $movingMeet) { target in
            if let event = view.event, let parent = view.companionOf, let start = parent.startsAt {
                CompanionSheet(moving: event, parent: parent, startsAt: start, to: target.at)
            }
        }
        .onChange(of: scenePhase) { _, phase in
            guard phase == .active else { return }
            Task {
                // Сповіщення вимкнено в налаштуваннях: обіцяти нагадування нема чим.
                guard await NotificationPermission.status() != .denied, model.app.takeRemindPrompt(eventId: screen.sessionID) else { return }
                withAnimation(.snappy) { remindPrompt = true }
            }
        }
        .ticketPicker($addingTicket, source: "detail", event: screen.sessionID)
        .task(id: remindPrompt) {
            guard remindPrompt else { return }
            try? await Task.sleep(for: .seconds(10))
            guard !Task.isCancelled, remindPrompt else { return }
            answerRemind(false)
        }
    }

    private var ageRequired: Bool { (model.root.notice as? AppNoticeFailed)?.error is AppErrorAgeRequired }

    @ViewBuilder
    func detail(_ event: Event, _ view: DetailScreenState) -> some View {
        ScrollViewReader { proxy in
            ZStack(alignment: .bottom) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        hero(event, view).padding(.top, orgView(view) ? 54 : 2)
                        sections(event, view).padding(.horizontal, Space.page).padding(.top, orgView(view) ? 30 : Space.lg)
                            .padding(.bottom, 140)
                            .motion(value: view.loading)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    // Напряму в `scroll`, без `Binding(get:)`: геттер біндингу читався в тілі екрана, і кожен кадр прокрутки перераховував увесь екран.
                    .onGeometryChange(for: CGFloat.self) { $0.frame(in: .named(detailScrollSpace)).minY } action: { scroll.offset = $0 }
                }
                .coordinateSpace(name: detailScrollSpace)
                .refreshable { await screen.refresh() }
                .overlay(alignment: .top) {
                    DetailTopBar(
                        scroll: scroll, title: event.displayTitle, saved: view.canSave && !orgView(view) ? view.saved : nil,
                        back: { dismiss() }, save: { actions.toggleSaved(event) },
                        edit: orgView(view) && view.canEdit && screen.detailsLoaded ? { editing = true } : nil,
                        share: orgView(view) ? nil : { share(event, view) }, sharing: inviting || threadsEvent != nil,
                        invites: view.canInvite && view.signedIn
                    )
                }
                if !orgView(view) {
                    LinearGradient(colors: [Palette.canvas.opacity(0), Palette.canvas], startPoint: .top, endPoint: .bottom)
                        .frame(height: 100).ignoresSafeArea(edges: .bottom).allowsHitTesting(false)
                }
                VStack(spacing: Space.sm) {
                    if toastShown { followedToast }
                    if remindPrompt { remindCard }
                    stickyBar(event, view)
                }
                // Корінець-панель виїжджає знизу пружиною ~700 мс.
                .offset(y: barRisen ? 0 : 220)
                .onAppear {
                    guard !barRisen else { return }
                    withMotion(Motion.bounce(0.7).delay(0.26)) { barRisen = true }
                }
            }
            // Запити приходять після події, тож чекаємо на них; пауза — щоб перехід стосу встиг лягти.
            .onChange(of: focusRequests && view.organizer && !view.requests.isEmpty, initial: true) { _, ready in
                guard ready, !requestsFocused else { return }
                requestsFocused = true
                Task {
                    try? await Task.sleep(for: .milliseconds(350))
                    withMotion(Motion.spring) { proxy.scrollTo(requestsSectionID, anchor: UnitPoint(x: 0.5, y: 0.12)) }
                    withAnimation(.easeOut(duration: 0.2).delay(0.25)) { requestsFlash = true }
                    try? await Task.sleep(for: .milliseconds(1400))
                    withAnimation(.easeOut(duration: 0.6)) { requestsFlash = false }
                }
            }
            .onChange(of: view.companyTeaser?.mine == true) { _, mine in
                guard mine, companyAsked else { return }
                companyAsked = false
                sheet = .people
            }
        }
        .sheet(item: $sheet, onDismiss: {
            let next = afterSheet
            afterSheet = nil
            next?()
        }) { cardSheet($0, event, view) }
        .task(id: followToast) {
            guard followToast > 0 else { return }
            withMotion { toastShown = true }
            try? await Task.sleep(for: .seconds(2.4))
            withMotion { toastShown = false }
        }
        .background(Palette.canvas)
        // Тут, а не в корені: з мапи деталі відкриваються шторкою, і корінь лежав би під нею.
        .coachMarks([.companion, .invite], enabled: view.canSeekCompany || (view.canInvite && view.signedIn))
        .modifier(DetailSheets(event: event, view: view, editing: $editing, actions: actions))
        .sheet(item: $repeating) { EventEditor(event: nil, app: model.app, home: model.state, repeated: $0.draft) }
        .modifier(DetailDialogs(event: event, view: view, openingContact: $openingContact, cancelling: $cancelling, declining: $declining, blocking: $blocking, reporting: $reporting, actions: actions))
    }

    /// Картка людини — над шторкою картки події, якщо її відкрили звідти: два `.sheet` одного екрана не показуються разом.
    func withPerson(_ content: some View, _ view: DetailScreenState, inSheet: Bool) -> some View {
        content.personSheet(model, isPresented: Binding(
            get: { showingPerson && (sheet != nil) == inSheet }, set: { if !$0 { showingPerson = false } }
        ), request: { userId in
            guard let event = view.event, view.organizer, view.requests.contains(where: { $0.userId == userId }) else { return nil }
            return PersonRequest(
                approve: { model.app.approveMember(eventId: event.id, userId: userId) },
                decline: { model.app.declineMember(eventId: event.id, userId: userId) },
                approveTitle: view.payOnline ? Copy.approve_paid : Copy.approve
            )
        }, write: { userId in
            guard let event = view.event, view.canWriteTo(userId: userId) else { return nil }
            return { leaveSheet { writingTo = ChatRoute(id: event.id, thread: userId) } }
        }, onBlocked: { userId in
            if userId == view.event?.organizerId { sheet = nil; dismiss() }
        })
    }

    /// Окремою функцією: в одному виразі компілятор не встигав вивести тип.
    @ViewBuilder
    func sections(_ event: Event, _ view: DetailScreenState) -> some View {
        if orgView(view) { orgSections(event, view) } else { cardSections(event, view) }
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

let rosterCollapsed = 3
let detailScrollSpace = "detail"

let requestsSectionID = "requests-section"

/// Зміщення читають лише вигляди нижче, тож кадр прокрутки не перераховує секції й панель дії.
@Observable final class DetailScroll {
    var offset: CGFloat = 0 {
        // Окремий прапорець, що міняється рідко: шапка читає його, а не зміщення на кожен кадр.
        didSet {
            let compact = offset < -240
            if self.compact != compact { self.compact = compact }
        }
    }
    private(set) var compact = false
    var mediaPage = 0
}
