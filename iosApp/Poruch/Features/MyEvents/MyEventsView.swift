import SwiftUI
import UserNotifications
import Shared

/// Розклад рахує `MyEventsRules` у спільному коді; тут лише малюємо.
struct MyEventsView: View, Equatable {
    static func == (lhs: MyEventsView, rhs: MyEventsView) -> Bool { true }
    /// Без підписки на весь `AppModel`: екран перемальовується зі своїм `MyEventsScreenState`.
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    private var view: MyEventsScreenState { model.myEventsScreen.state }
    @Environment(\.openMap) private var openMap
    @Environment(\.dynamicTypeSize) private var typeSize
    var openEvent: (String, String?) -> Void
    var openChat: (String) -> Void
    var openThread: (String, String) -> Void = { _, _ in }
    var openTrip: (Trip) -> Void = { _ in }
    @State private var tab = MyEventsTab.going
    /// Розріз уже обрано (людиною чи першою дошкою): далі дошка його не перемикає.
    @State private var tabChosen = false
    /// Відхилений запит кілька секунд чекає на «Повернути»; на сервер ще нічого не пішло.
    @State private var declining: JoinRequest?
    @State private var creating = false
    @State private var choosingCreate = false
    @State private var auth = false
    @State private var allPast = false
    /// `EventRoute`, бо `sheet(item:)` потребує identity.
    @State private var rating: EventRoute?
    @State private var repeating: RepeatDraft?
    @State private var preparingRepeat: String?
    @State private var threadsEvent: Event?
    @State private var permission: UNAuthorizationStatus?
    /// Шапка вся поїхала вгору.
    @State private var passed = false
    /// Одна підготовка за раз: «Повторити» й Threads обидві беруть деталі в єдиний слот відкритої події.
    private var preparing: Bool { preparingRepeat != nil || threadsEvent != nil }

    private var tabs: [MyEventsTab] { signedIn ? [.going, .organizing, .saved, .tickets] : MyEventsTab.companion.guest }
    private var signedIn: Bool { view.signedIn }
    private var board: MyEventsBoard? { view.board }

    private var unread: [String: Int] { view.unread.mapValues { $0.intValue } }

    /// Лише з першою дошкою, де щось попереду (порожній знімок закріпив би «Іду»), і поки людина сама не обрала
    /// розріз: інакше він перескакував під нею після повернення з деталей.
    private func chooseOpeningTab() {
        guard !tabChosen, let board, board.anythingAhead, tabs.contains(board.openingTab) else { return }
        tabChosen = true
        tab = board.openingTab
    }

    private func startCreating() {
        model.app.createStarted(from: "mine")
        choosingCreate = true
    }

    var body: some View {
        let board = board
        // Шапка їде разом зі списком: на великому шрифті квитки поїздок не лишили б йому місця.
        ScrollViewReader { proxy in
            ScrollView {
                VStack(spacing: 0) {
                    header(board).id("header")
                        .onGeometryChange(for: Bool.self) { $0.frame(in: .scrollView).maxY <= 0 } action: { passed = $0 }
                    content(board)
                        // Розріз роздається справа: новий вміст заходить на 28 pt і проявляється.
                        .id(tab)
                        .transition(.asymmetric(insertion: .offset(x: 28).combined(with: .opacity), removal: .identity))
                        .motion(.spring(duration: 0.5, bounce: 0.2), value: tab)
                }
            }
            // Вкладку перемкнули не чипом (доданий квиток), коли шапка вже проїхала.
            .onChange(of: tab) { _, _ in if passed { proxy.scrollTo("header", anchor: .top) } }
        }
        .refreshable { await model.reloadMyEvents() }
        .morphScrollable()
        .statusBarBand()
        .background(Palette.canvas)
        .readsPermission($permission)
        .toolbar(.hidden, for: .navigationBar)
        .onChange(of: tab) { _, _ in allPast = false }
        .onChange(of: model.root.ticketAdded, initial: true) { _, added in
            guard added else { return }
            tabChosen = true
            tab = .tickets
            // Скидаємо після цього оновлення: корінь у тому самому мусить ще побачити `true`.
            Task { model.root.ticketAdded = false }
        }
        .onChange(of: model.root.showOrganizing, initial: true) { _, show in
            guard show, signedIn else { return }
            tabChosen = true
            tab = .organizing
            Task { model.root.showOrganizing = false }
        }
        // Гостю «Іду» й «Організовую» нема; сесія доїжджає після першої дошки — тоді розріз вибираємо наново.
        .onChange(of: signedIn, initial: true) { _, signed in
            if !signed, !tabs.contains(tab) { tab = .saved }
            chooseOpeningTab()
        }
        .onChange(of: board?.openingTab, initial: true) { _, _ in chooseOpeningTab() }
        .task(id: declining?.userId) {
            guard declining != nil else { return }
            try? await Task.sleep(for: .seconds(5))
            guard !Task.isCancelled else { return }
            commitDecline()
        }
        .onDisappear { commitDecline() }
        .createChoice(isPresented: $choosingCreate, app: model.app, own: { creating = true }, afisha: openMap)
        .sheet(isPresented: $creating) { EventEditor(event: nil, app: model.app, home: model.state) }
        .sheet(item: $repeating) { EventEditor(event: nil, app: model.app, home: model.state, repeated: $0.draft) }
        .threadsShare($threadsEvent)
        .sheet(isPresented: $auth) { NavigationStack { AuthView() } }
        .sheet(item: $rating) { route in
            if let event = view.myEvents.first(where: { $0.id == route.id }) {
                RateSheet(event: event, mine: view.myScore(id: event.id).map {
                    EventRating(score: $0.int32Value, comment: nil, createdAt: "", mine: true, tags: [])
                })
            }
        }
    }

    private func header(_ board: MyEventsBoard?) -> some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(Copy.my_events).font(PoruchFont.ticket(40, .largeTitle)).kerning(-0.8).foregroundStyle(Palette.ink)
                .accessibilityAddTraits(.isHeader)
                .padding(.horizontal, Space.page)
            savedTrips
            // Значенням, не через `self`: вигляд `Equatable` без полів, тож замикання `ForEach`, що читає лише
            // `self.tab`, SwiftUI вважає незмінним і чипи не перемальовує.
            let current = tab
            // Гортаються: на великому шрифті чипи не вміщались.
            if tabs.count > 1 {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: Space.sm) {
                        ForEach(tabs, id: \.self) { entry in
                            Chip(label: title(entry), badge: badge(entry, board), selected: current == entry) {
                                tabChosen = true
                                tab = entry
                            }
                        }
                    }
                }
                .railContentPadding().sideways()
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.top, Space.xl).padding(.bottom, Space.md)
    }

    /// Збережені поїздки над вкладками. Кілька — стрічкою вбік: стосом вони відсунули б вкладки за край екрана.
    @ViewBuilder private var savedTrips: some View {
        let trips = model.root.savedTrips
        let remindable = permission == .authorized
        if trips.count == 1, let trip = trips.first {
            SavedTripTicket(trip: trip, remindable: remindable) { openTrip(trip.saved.trip) }.padding(.horizontal, Space.page)
        } else if !trips.isEmpty {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: Space.sm) {
                    ForEach(trips, id: \.saved.trip.event.id) { trip in
                        SavedTripTicket(trip: trip, remindable: remindable) { openTrip(trip.saved.trip) }
                            .containerRelativeFrame(.horizontal) { width, _ in typeSize.isAccessibilitySize ? width : width * 0.88 }
                    }
                }
                .fixedSize(horizontal: false, vertical: true)
            }
            .railContentPadding().sideways()
        }
    }

    private func title(_ tab: MyEventsTab) -> String {
        switch tab {
        case .organizing: Copy.organizing
        case .saved: Copy.saved
        case .tickets: Copy.wallet_title
        default: Copy.tab_going
        }
    }

    private func badge(_ tab: MyEventsTab, _ board: MyEventsBoard?) -> Int {
        guard let board else { return 0 }
        switch tab {
        case .going: return Int(board.goingBadge)
        case .organizing: return Int(board.organizingBadge)
        default: return 0
        }
    }

    @ViewBuilder private func content(_ board: MyEventsBoard?) -> some View {
        if tab == .tickets {
            let screen = view
            TicketsSection(tickets: screen.tickets, past: screen.pastTickets) { screen.categoryOf(ticket: $0) }
        } else if !signedIn, (board?.savedAhead ?? 0) == 0 {
            EmptyState(
                glyph: PoruchIcons.ticket, title: Copy.guest_empty,
                message: Copy.guest_saved_hint, actionLabel: Copy.login, action: { auth = true }
            )
        } else if let board, !board.isEmpty(tab: tab) {
            VStack(alignment: .leading, spacing: Space.xxl) {
                if view.offline { OfflineNote() }
                if !signedIn { guestNote }
                if board.nothingAhead(tab: tab) { aheadCard }
                let hero = board.hero(tab: tab)
                ForEach(board.sections(tab: tab), id: \.group) { section in
                    sectionView(section, hero: hero)
                }
                if tab == .organizing, !board.nothingAhead(tab: tab) {
                    CreateEventCard(title: Copy.home_create_title, subtitle: Copy.create_banner_subtitle) { startCreating() }
                }
            }.padding(.horizontal, Space.page).padding(.vertical, Space.md)
        } else if view.offline && view.myEvents.isEmpty {
            OfflineState(message: Copy.offline_mine_hint, actionLabel: Copy.try_again) { model.app.loadMyEvents() }
        } else if view.loading && view.myEvents.isEmpty {
            PoruchLoader().frame(maxWidth: .infinity).containerRelativeFrame(.vertical) { height, _ in height * 0.8 }
        } else {
            emptyState
        }
    }

    /// Закладки гостя живуть лише на телефоні.
    private var guestNote: some View {
        Button { auth = true } label: {
            HStack(alignment: .firstTextBaseline, spacing: Space.md) {
                Text(Copy.guest_saved_note).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
                Text(Copy.login).font(PoruchFont.button).foregroundStyle(Palette.ink)
            }
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder private var aheadCard: some View {
        if tab == .organizing {
            CreateEventCard(title: Copy.home_create_title, subtitle: Copy.home_create_subtitle) { startCreating() }
        } else {
            CreateEventCard(
                title: Copy.going_nothing_ahead_title, subtitle: Copy.going_nothing_ahead_text, glyph: PoruchIcons.map
            ) { openMap() }
        }
    }

    @ViewBuilder private var emptyState: some View {
        switch tab {
        case .organizing:
            EmptyState(glyph: PoruchIcons.sparkle, title: Copy.organizing_empty_title,
                       message: Copy.organizing_empty_text,
                       actionLabel: Copy.create) { startCreating() }
        case .saved:
            EmptyState(glyph: PoruchIcons.bookmark, title: Copy.saved_empty_title,
                       message: Copy.saved_empty_text,
                       actionLabel: Copy.find_nearby) { openMap() }
        default:
            EmptyState(glyph: PoruchIcons.calendar, title: Copy.going_empty_title,
                       message: Copy.going_empty_text,
                       actionLabel: Copy.find_nearby) { openMap() }
        }
    }

    @ViewBuilder private func sectionView(_ section: MyEventsSection, hero: String?) -> some View {
        let events = section.events
        let lead = events.first.flatMap { $0.id == hero ? $0 : nil }
        let rest = lead == nil ? events : Array(events.dropFirst())
        if let lead { panel(lead) }
        if section.group == .past {
            let shown = allPast ? rest : Array(rest.prefix(Int(MyEventsRules.shared.PAST_PREVIEW)))
            sectionTitle(Copy.section_past)
            VStack(spacing: 10) { ForEach(shown, id: \.id) { pastCard($0) } }
            if rest.count > shown.count {
                Button(Copy.show_all_past("\(rest.count)")) { allPast = true }
                    .font(PoruchFont.label).foregroundStyle(Palette.ink).frame(minHeight: 44)
            }
        } else if !rest.isEmpty {
            sectionTitle(lead != nil ? Copy.section_next : groupTitle(section.group))
            let unread = unread
            VStack(spacing: 10) { ForEach(rest, id: \.id) { row($0, unread: unread[$0.id] ?? 0) } }
        }
    }

    private func groupTitle(_ group: MyEventsGroup) -> String {
        switch group {
        case .today: Copy.today
        case .thisWeek: Copy.section_this_week
        case .later: Copy.companion_later
        default: Copy.section_next
        }
    }

    private func sectionTitle(_ text: String) -> some View {
        Text(text).font(PoruchFont.ticket(26, .title2)).foregroundStyle(Palette.ink)
            .accessibilityAddTraits(.isHeader)
            .padding(.top, Space.sm).padding(.bottom, -Space.md)
    }

    @ViewBuilder private func panel(_ event: Event) -> some View {
        if tab == .organizing {
            OrganizerPanel(event: event, screen: view, unread: unread[event.id] ?? 0,
                           requests: view.requestsFor(id: event.id).filter { !isDeclining($0) },
                           declined: declining.flatMap { $0.eventId == event.id ? $0 : nil },
                           preparing: preparing,
                           open: { open($0, from: "my_panel") }, chat: openChat, thread: openThread,
                           decline: startDecline, undo: { declining = nil },
                           threads: startThreads, repeatEvent: startRepeat)
                .padding(.horizontal, -4)
        } else {
            GoingPanel(event: event, ticket: view.tickets.first { $0.eventId == event.id }, unread: unread[event.id] ?? 0,
                       open: { open($0, from: "my_panel") }, chat: openChat)
                .padding(.horizontal, -4)
        }
    }

    private func row(_ event: Event, unread: Int) -> some View {
        let own = tab == .organizing && event.isOwnMeetup
        let asks = tab == .organizing ? view.requestsFor(id: event.id).count : 0
        return Button { open(event.id, from: "my_row") } label: {
            MineRow(event: event) {
                if asks > 0 {
                    Text(Copy.join_requests(asks)).font(PoruchFont.ticket(15)).foregroundStyle(Palette.hot)
                } else if tab == .organizing, let room = event.gathering, room.capacity > 0 {
                    TakenBar(room: room, category: event.category)
                } else {
                    // Як у превʼю: місце · стан або ціна; джерело афіші тут шум.
                    let state = event.isCancelled || event.listing == nil ? eventState(event, waitlisted: view.isWaitlisted(id: event.id))?.0 : nil
                    let extra = state ?? event.listing.map(listingPrice) ?? event.gathering.flatMap(gatheringPrice)
                    let chat = unread > 0 ? Copy.chat_short_unread("\(unread)") : nil
                    Text([chat, eventPlace(event, withCity: false), extra].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · "))
                        .textFont(13, .medium).foregroundStyle(unread > 0 ? Palette.hot : Palette.inkSecondary)
                        .lineLimit(2)
                }
            }
        }
        .buttonStyle(PressableStyle())
        .ticketAccessibility(event)
        .morphSource("my_row/\(event.id)")
        .contextMenu {
            if own {
                Button { startRepeat(event) } label: { Label(Copy.repeat_event, systemImage: "arrow.clockwise") }
                    .disabled(preparing)
                Button { startThreads(event) } label: { Label(Copy.share_promote, systemImage: "square.and.arrow.up") }
                    .disabled(preparing)
            }
            if tab == .saved {
                Button { model.app.toggleSaved(id: event.id) } label: { Label(Copy.unsave, systemImage: "bookmark.slash") }
            }
        }
    }

    private func pastCard(_ event: Event) -> some View {
        let score = view.myScore(id: event.id)?.intValue
        let rate = tab == .going && score == nil && RatingRules.shared.canRate(event: event, now: nowInstant())
        let again = tab == .organizing && event.isOwnMeetup
        let note = [stubParts(event).small, score.map { Copy.my_score("\($0)") }].compactMap { $0 }.joined(separator: " · ")
        let action: (title: String, run: () -> Void)? = rate ? (Copy.rate_action, { rating = EventRoute(id: event.id) })
            : again ? (Copy.repeat_event, { startRepeat(event) }) : nil
        return PastCard(event: event, note: note, action: action) { open(event.id, from: "my_row") }
            .morphSource("my_row/\(event.id)")
    }

    /// Картка «Моїх подій» медіа не несе — спершу деталі.
    private func startRepeat(_ event: Event) {
        guard !preparing else { return }
        preparingRepeat = event.id
        Task {
            let full = await model.withMedia(event)
            preparingRepeat = nil
            if let full, let draft = model.app.repeatDraft(event: full) { repeating = RepeatDraft(draft: draft) }
        }
    }

    private func startThreads(_ event: Event) {
        guard !preparing else { return }
        threadsEvent = event
    }

    /// `from`: найближча подія буває і в панелі, і в рядку, а морф — з того квитка, на який натиснули.
    private func open(_ id: String, from: String) {
        tabChosen = true
        model.app.selectEvent(id: id)
        openEvent(id, "\(from)/\(id)")
    }

    private func isDeclining(_ request: JoinRequest) -> Bool {
        declining.map { $0.eventId == request.eventId && $0.userId == request.userId } ?? false
    }

    /// Попередній відхилений іде одразу: «Повернути» — лише для останнього.
    private func startDecline(_ request: JoinRequest) {
        commitDecline()
        declining = request
    }

    private func commitDecline() {
        guard let request = declining else { return }
        declining = nil
        model.app.declineMember(eventId: request.eventId, userId: request.userId)
    }
}

/// Відлік лише в межах доби, як `COUNTDOWN_MAX_MINUTES`; що показувати, вирішує ядро (`Event.countdown`).
func countdownOverline(_ event: Event) -> String {
    let base = cardOverline(event)
    let left: String? = switch event.countdown(now: nowInstant(), withinDays: 1) {
    case let clock as CountdownClock: Copy.countdown_minutes("\(max(clock.minutes, 1))")
    case let hours as CountdownHours: Copy.countdown_hours("\(hours.hours)")
    default: nil
    }
    return left.map { base + " · " + $0.uppercased(with: Locale(identifier: "uk_UA")) } ?? base
}

private struct GoingPanel: View {
    @Environment(\.appModel) private var appModel
    let event: Event
    let ticket: WalletTicket?
    let unread: Int
    let open: (String) -> Void
    let chat: (String) -> Void

    var body: some View {
        MinePanel(tone: .violet, event: event) {
            Button { open(event.id) } label: {
                PanelTicket(event: event, suffix: ticket == nil ? nil : Copy.mine_wallet_tag) {
                    if event.isCancelled {
                        TicketStamp(text: Copy.cancelled_short, tone: .danger).padding(.top, 10)
                    } else if event.listing == nil, event.gathering?.joined != true, let badge = eventState(event) {
                        StatusBadge(text: badge.0, tone: badge.1, glyph: badge.2).padding(.top, 10)
                    }
                }
            }
            .buttonStyle(PressableStyle())
            .ticketAccessibility(event, state: event.isCancelled ? Copy.cancelled_short : nil)
            .morphSource("my_panel/\(event.id)")
            let actions = actions
            if !actions.isEmpty {
                HStack(spacing: 10) {
                    ForEach(Array(actions.enumerated()), id: \.offset) { index, action in
                        PanelButton(title: action.0, filled: index == 0, action: action.1)
                    }
                }
            }
        }
    }

    /// Які дві дії, вирішує ядро (`goingActions`); тут лише підпис і дія.
    private var actions: [(String, () -> Void)] {
        MyEventsRules.shared.goingActions(event: event, hasTicket: ticket != nil).map { action in
            switch action {
            case .ticket: (Copy.wallet_show, { if let ticket { appModel?.root.shownTicket = TicketRoute(id: ticket.id) } })
            case .route: (Copy.rate_tag_route, { SystemActions.openInMaps(event) })
            default: (unread > 0 ? Copy.chat_short_unread("\(unread)") : Copy.chat_short, { chat(event.id) })
            }
        }
    }
}

/// Для `sheet(item:)`: Kotlin-клас identity не має.
struct RepeatDraft: Identifiable {
    let id = UUID()
    let draft: EventDraft
}

private struct OrganizerPanel: View {
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    let event: Event
    let screen: MyEventsScreenState
    let unread: Int
    let requests: [JoinRequest]
    let declined: JoinRequest?
    let preparing: Bool
    let open: (String) -> Void
    let chat: (String) -> Void
    let thread: (String, String) -> Void
    let decline: (JoinRequest) -> Void
    let undo: () -> Void
    let threads: (Event) -> Void
    private var queue: Int { Int(screen.queueOf(id: event.id)) }
    let repeatEvent: (Event) -> Void

    var body: some View {
        // Збір на афішу не повторюють і не анонсують.
        let own = event.isOwnMeetup
        MinePanel(tone: .blue, event: event) {
            Button { open(event.id) } label: {
                PanelTicket(event: event, suffix: Copy.mine_you_gather, titleSize: 34) { seats }
            }
            .buttonStyle(PressableStyle())
            .ticketAccessibility(event, state: event.isCancelled ? Copy.cancelled_short : nil)
            .morphSource("my_panel/\(event.id)")
            .contextMenu {
                if own {
                    Button { repeatEvent(event) } label: { Label(Copy.repeat_event, systemImage: "arrow.clockwise") }
                        .disabled(preparing)
                }
            }
            if let declined { declinedRow(declined) }
            else if let request = requests.first {
                PanelRequest(
                    request: request,
                    acceptTitle: event.gathering?.payOnline == true ? Copy.request_chat : Copy.approve,
                    decline: { decline(request) },
                    accept: {
                        if event.gathering?.payOnline == true { thread(event.id, request.userId) }
                        else { model.app.approveMember(eventId: event.id, userId: request.userId) }
                    }
                )
                .disabled(screen.mutating)
                .transition(.offset(y: -12).combined(with: .opacity))
            }
            HStack(spacing: 10) {
                PanelButton(title: unread > 0 ? "\(Copy.mine_write_all) · \(unread)" : Copy.mine_write_all) { chat(event.id) }
                share
            }
        }
        .motion(.spring(duration: 0.45, bounce: 0.2), value: requests.first?.key)
    }

    @ViewBuilder private var seats: some View {
        if event.isCancelled {
            TicketStamp(text: Copy.cancelled_short, tone: .danger).padding(.top, 14)
        } else if let room = event.gathering, let layout = seatLayout(room, queue: queue) {
            SeatDots(layout: layout, category: event.category, onPaper: true).padding(.top, 16)
            let taken = Int(room.attendeeCount), capacity = Int(room.capacity)
            let full = room.isFull
            Text(full ? (queue > 0 ? Copy.mine_seats_queue("\(taken)", "\(capacity)", "\(queue)") : Copy.mine_seats_full("\(taken)", "\(capacity)"))
                 : Copy.detail_seats_line("\(taken)", "\(capacity)"))
                .font(PoruchFont.ticket(19)).foregroundStyle(full ? Palette.paper : Palette.paperInk)
                .padding(.horizontal, 9).padding(.top, 5).padding(.bottom, 4)
                .background(full ? Palette.paperInk : .clear, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                .padding(.leading, -9).padding(.top, 12)
                .accessibilityHidden(true)
        }
    }

    @ViewBuilder private var share: some View {
        let promote = screen.shareMode(eventId: event.id) == .promote
        if promote {
            Button { threads(event) } label: { PanelButtonLabel(title: Copy.mine_link, filled: false) }
                .buttonStyle(PressableStyle())
                .accessibilityLabel(Copy.share_promote)
                .disabled(preparing)
        } else {
            ShareLink(item: SystemActions.shareText(for: event)) { PanelButtonLabel(title: Copy.mine_link, filled: false) }
                .simultaneousGesture(TapGesture().onEnded { model.app.eventShared() })
        }
    }

    /// «Повернути» — зліва: справа стоїть «Прийняти» наступного запиту, і запізнілий дотик приймав чужу людину.
    private func declinedRow(_ request: JoinRequest) -> some View {
        HStack(spacing: Space.md) {
            Button(Copy.undo, action: undo)
                .font(PoruchFont.ticket(17)).foregroundStyle(Palette.paper).tapTarget()
            Text(Copy.request_declined(request.name.isEmpty ? Copy.chat_member : request.name))
                .textFont(15, .medium).opacity(0.85).lineLimit(1)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 14).frame(minHeight: 52)
        .background(Palette.paperInk.opacity(0.28), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .accessibilityElement(children: .combine)
    }
}

/// Обгортка над спільним `MyEventsPresenter` (та сама згортка, що на Android); `@Observable` стежить за `state` поштучно.
@MainActor @Observable final class MyEventsScreenModel {
    private(set) var state = MyEventsScreenState.companion.Empty
    private let presenter: MyEventsPresenter
    private var subscription: Subscription?

    init(app: PoruchApp) {
        presenter = MyEventsPresenter(app: app)
        // Перший кадр — уже згорнутий стан ядра: з `Empty` вкладка мить показувала гостя без збереженого, і цей стан
        // анімовано «відходив» з лівого верхнього кута.
        state = presenter.state.value as? MyEventsScreenState ?? state
        subscription = presenter.observe { [weak self] state in self?.state = state }
    }
    // Без `deinit`: модель живе стільки, скільки `AppModel`.
}
