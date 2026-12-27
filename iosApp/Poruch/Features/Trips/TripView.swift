import SwiftUI
import UserNotifications
import Shared

/// [source] — звідки прийшли: `list`, `mine`, `reminder`, `push`.
struct TripRoute: Hashable {
    let home: String
    let eventId: String
    let source: String
}

/// Обгортка над спільним `TripPresenter`; знімається разом з `@StateObject`, а не на `onDisappear`.
final class TripScreenModel: ObservableObject {
    @Published private(set) var state: TripScreenState
    private let presenter: TripPresenter
    private var subscription: Subscription?

    init(app: PoruchApp, route: TripRoute) {
        presenter = TripPresenter(app: app, home: route.home, eventId: route.eventId, source: route.source)
        state = presenter.state.value as! TripScreenState
        subscription = presenter.observe { [weak self] state in self?.state = state }
    }

    func pickBack(_ kind: TripBackKind) { presenter.pickBack(kind: kind) }
    func save() { presenter.save() }
    func remove() { presenter.remove() }
    func retry() { presenter.retry() }

    deinit {
        subscription?.close()
        presenter.close()
    }
}

/// Поїздка: подія, лінія часу, сума й «Зберегти». Коли заголовок проїхав, його слова — у шапці, як назва в картці події.
struct TripView: View {
    @StateObject private var screen: TripScreenModel
    private let route: TripRoute
    private let app: PoruchApp
    private let open: (any Hashable) -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var scrolled = false
    @State private var passed = false
    @State private var permission: UNAuthorizationStatus?
    @State private var buying = false
    @State private var addingTicket = false
    @State private var problem: Notice?

    init(route: TripRoute, app: PoruchApp, open: @escaping (any Hashable) -> Void) {
        _screen = StateObject(wrappedValue: TripScreenModel(app: app, route: route))
        self.route = route
        self.app = app
        self.open = open
    }

    var body: some View {
        let state = screen.state
        VStack(spacing: 0) {
            HStack(spacing: Space.md) {
                RoundBack { dismiss() }
                Text(state.trip.map { title(state, $0) } ?? "").font(PoruchFont.brandTitle3).foregroundStyle(Palette.ink)
                    .lineLimit(1).minimumScaleFactor(0.7).dynamicTypeSize(...DynamicTypeSize.xxxLarge)
                    .opacity(passed ? 1 : 0).motion(value: passed).decorative()
                Spacer(minLength: 0)
            }
            .padding(.horizontal, Space.page).padding(.vertical, Space.sm)
            HeaderLine(shown: scrolled)
            ScrollView { content(state).reportsScrolled(to: $scrolled) }.coordinateSpace(name: scrolledSpace)
        }
        .background(Palette.canvas)
        .background { if buying, let trip = state.trip { tickets(trip) } }
        .hidesTabBar()
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden()
        .readsPermission($permission, again: state.saved != nil)
        // Тут, а не в шторці «Квитки»: файл обирають, коли вона вже закрита.
        .ticketPicker($addingTicket, source: "detail", event: state.trip?.event.id)
        .notice(problem) { problem = nil }
    }

    @ViewBuilder private func content(_ state: TripScreenState) -> some View {
        if let trip = state.trip {
            loaded(state, trip)
        } else if state.loading {
            PoruchLoader().frame(maxWidth: .infinity).padding(.vertical, Space.section)
        } else if state.offline {
            OfflineState(message: Copy.offline_trip_hint, actionLabel: Copy.try_again) { screen.retry() }
        } else {
            EmptyState(glyph: PoruchIcons.train, title: Copy.trip_gone, message: Copy.trip_gone_hint, actionLabel: Copy.trip_gone_action) {
                // Прийшли зі списку чи з пуша — список уже під цим екраном.
                if route.source == "list" || route.source == "push" { dismiss() } else { open(TripsRoute(source: "trip", saturday: nil)) }
            }
            .padding(.top, Space.xxl)
        }
    }

    /// «Львів, 9–10 січня».
    private func title(_ state: TripScreenState, _ trip: Trip) -> String {
        [trip.city.city, state.saturday.map { tripWeekend($0) }].compactMap { $0 }.joined(separator: ", ")
    }

    private func loaded(_ state: TripScreenState, _ trip: Trip) -> some View {
        VStack(alignment: .leading, spacing: Space.md) {
            if let broken = state.broken {
                brokenNote(broken.brokenText(trip, backAt: state.back?.run.departsAt, movedTo: state.movedTo), soft: broken == .offSale)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(title(state, trip)).font(PoruchFont.brandTitle1).kerning(-0.4).foregroundStyle(Palette.ink)
                    .accessibilityAddTraits(.isHeader)
                Text(nights(state)).textFont(14, .medium).foregroundStyle(Palette.inkSecondary)
            }
            .onGeometryChange(for: Bool.self) { $0.frame(in: .named(scrolledSpace)).maxY < 0 } action: { passed = $0 }
            if !state.options.isEmpty {
                FlowRow(spacing: Space.sm) {
                    ForEach(Array(state.options.enumerated()), id: \.element.kind) { index, option in
                        Chip(label: word(option, first: index == 0), selected: option.kind == state.back?.kind) { screen.pickBack(option.kind) }
                    }
                }
                .chipLines()
            }
            eventCard(trip.event)
            timeline(state, trip)
            if state.canBuy { sum(state, trip.event) }
            if !trip.spares.isEmpty { spares(trip) }
            keep(state)
            Text(Copy.trip_timetable(tripDate(trip.timetable))).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, Space.page).padding(.top, Space.xs).padding(.bottom, Space.section)
    }

    /// «Без ночівлі: туди зранку, назад уночі».
    private func nights(_ state: TripScreenState) -> String {
        guard !state.overnight, let out = state.outWhen, let back = state.backWhen else { return Copy.trip_overnight }
        let there = switch out {
        case .day: Copy.trip_out_day
        case .evening: Copy.trip_out_evening
        case .night: Copy.trip_out_night
        default: Copy.trip_out_morning
        }
        return Copy.trip_no_overnight(there, back.word)
    }

    /// «Назад уночі» і поруч «У неділю».
    private func word(_ option: TripBackOption, first: Bool) -> String {
        let word = option.label.word
        return first ? Copy.trip_back(word) : word.prefix(1).uppercased() + word.dropFirst()
    }

    /// [soft] — лише примітка, як нейтральний бейдж на картці події.
    private func brokenNote(_ text: String, soft: Bool) -> some View {
        HStack(alignment: .top, spacing: Space.md) {
            LineIcon(glyph: PoruchIcons.alert, font: PoruchFont.button, tint: soft ? Palette.inkSecondary : Palette.danger)
            Text(text).font(PoruchFont.button).foregroundStyle(Palette.ink).frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(Space.lg)
        .background(soft ? Palette.surfaceMuted : Palette.dangerContainer, in: RoundedRectangle(cornerRadius: Corner.md, style: .continuous))
        .accessibilityElement(children: .combine)
    }

    /// Подія, заради якої їдемо: афіша, назва, коли й де, «чому варто». Тап — її картка.
    private func eventCard(_ event: TripEvent) -> some View {
        // На найбільших шрифтах афіша стає над текстом: поруч із нею слова ламались би посередині.
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.md)) : AnyLayout(HStackLayout(alignment: .top, spacing: Space.md))
        return Button { openEvent(event.id) } label: {
            layout {
                TripPoster(event: event)
                VStack(alignment: .leading, spacing: 3) {
                    Text(event.title).font(PoruchFont.button).foregroundStyle(Palette.ink)
                    Text(whenAndWhere(event)).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                    if let why = event.why { Text(why).font(PoruchFont.caption).foregroundStyle(Palette.ink) }
                }
                .multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
                if !typeSize.isAccessibilitySize {
                    PoruchIcon(glyph: PoruchIcons.chevronRight, size: 16).foregroundStyle(Palette.inkTertiary).frame(maxHeight: .infinity)
                }
            }
            .fixedSize(horizontal: false, vertical: true)
            .padding(Space.md).cardSurface()
            // Широка афіша ширша за свою рамку: без цього зона дотику й рамка VoiceOver вилазять за картку.
            .contentShape([.interaction, .accessibility], Rectangle())
            .accessibilityElement(children: .combine)
        }
        .buttonStyle(PressableStyle())
    }

    private func whenAndWhere(_ event: TripEvent) -> String {
        [tripMoment(event.startsAt), event.place].compactMap { $0 }.joined(separator: " · ")
    }

    private func timeline(_ state: TripScreenState, _ trip: Trip) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            train(trip.out, from: trip.home, to: trip.city, way: tripSpan(Int(state.outMinutes)), findable: state.canBuy,
                  saleFrom: state.outSaleFrom, what: "out")
            Step(glyph: PoruchIcons.walk, font: PoruchFont.caption) {
                Text(Copy.trip_city_time(tripSpan(Int(state.cityMinutes)))).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
            }
            Step(glyph: PoruchIcons.ticket) {
                Text("\(tripEventTime(trip)) \(trip.event.title)").font(PoruchFont.button).foregroundStyle(Palette.ink)
                if let place = trip.event.place { Text(place).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary) }
            } action: {
                if !trip.event.free, state.canBuy {
                    StepAction(title: Copy.listing_tickets) { buying = true }.disabled(buying)
                }
            }
            if let back = state.back {
                train(back.run, from: trip.city, to: trip.home, way: state.backSleeps ? Copy.trip_sleeps : tripSpan(Int(state.backMinutes)),
                      findable: state.canBuy, saleFrom: state.backSaleFrom, what: "back")
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, Space.lg).padding(.top, Space.lg).cardSurface()
    }

    private func train(
        _ run: TripRun, from: TripCity, to: TripCity, way: String, findable: Bool, saleFrom: String?, what: String
    ) -> some View {
        let times = tripTimes(run)
        let number = run.fast ? Copy.trip_train_fast(run.number) : Copy.trip_train(run.number)
        return Step(glyph: PoruchIcons.train) {
            Text("\(times.departs) →\u{a0}\(times.arrives)").font(PoruchFont.button).foregroundStyle(Palette.ink)
                .accessibilityLabel(Copy.trip_run(times.departs, times.arrives))
            Text("\(from.city) – \(to.city) · \(number) · \(way)").font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
        } action: {
            if findable {
                if let saleFrom {
                    // Заввишки як дія: ритм лінії однаковий, хоч що стоїть під потягом.
                    Text(Copy.trip_sale_from(tripDate(saleFrom))).textFont(14, .medium).foregroundStyle(Palette.ink).stepAction()
                } else {
                    StepAction(title: Copy.trip_find, glyph: PoruchIcons.external) { findTrain(run.url, what) }
                }
            }
        }
    }

    private func findTrain(_ raw: String, _ what: String) {
        guard let url = app.tripLink(url: raw, what: what).flatMap({ URL(string: $0) }) else {
            problem = Notice(text: Copy.link_unavailable, isError: true)
            return
        }
        UIApplication.shared.open(url)
    }

    private func sum(_ state: TripScreenState, _ event: TripEvent) -> some View {
        func price(_ value: KotlinInt?) -> String? { value.map { Copy.listing_price_from("\($0.intValue)") } }
        return VStack(alignment: .leading, spacing: Space.sm) {
            SumRow(label: Copy.trip_sum_ticket, value: event.free ? Copy.listing_free : price(event.priceFrom) ?? Copy.trip_sum_ticket_unknown)
            SumRow(label: Copy.trip_sum_trains, value: price(state.trainsFare) ?? Copy.trip_sum_trains_unknown)
            if let total = price(state.total) {
                SumRow(label: Copy.trip_sum_total, value: state.overnight ? Copy.trip_sum_no_stay(total) : total, font: PoruchFont.button)
            }
            Text(Copy.trip_sum_note).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(Space.lg).cardSurface()
    }

    private func spares(_ trip: Trip) -> some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            Text(Copy.trip_spares(trip.city.at)).textFont(14, .medium).foregroundStyle(Palette.inkSecondary).accessibilityAddTraits(.isHeader)
            CardRows {
                ForEach(trip.spares, id: \.id) { event in
                    CardRow(title: event.title, subtitle: whenAndWhere(event), action: { openEvent(event.id) }, end: { RowArrow() })
                }
            }
        }
    }

    /// «Зберегти поїздку», а після — що збережено, коли нагадаємо, і «Прибрати».
    @ViewBuilder private func keep(_ state: TripScreenState) -> some View {
        if state.saved == nil {
            PrimaryButton(title: Copy.trip_save) { screen.save() }
            // Не дозволено, але ще можна спитати: спитають одразу після збереження.
            let promised = permission == .authorized || permission == .provisional || permission == .notDetermined
            if promised, (app.state.value as? AppState)?.remindersEnabled == true, state.outSaleFrom ?? state.backSaleFrom != nil {
                Text(Copy.trip_save_sale).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
            }
        } else {
            if state.saved?.stands == true {
                let reminds = permission == .authorized ? state.remindsAt.map { tripRemind($0.int64Value) } : nil
                HStack(alignment: .top, spacing: Space.sm) {
                    LineIcon(glyph: PoruchIcons.check, font: PoruchFont.subhead, tint: Palette.success)
                    Text([Copy.trip_saved, reminds].compactMap { $0 }.joined(separator: " ")).font(PoruchFont.subhead).foregroundStyle(Palette.ink)
                }
                .accessibilityElement(children: .combine)
            }
            SecondaryButton(title: Copy.trip_remove) { screen.remove() }
        }
    }

    private func openEvent(_ id: String) { open(EventRoute(id: id, from: "trip")) }

    private func tickets(_ trip: Trip) -> some View {
        TripTickets(app: app, eventID: trip.event.id) { addingTicket = true } close: { end in
            buying = false
            switch end {
            case .withdrawn: openEvent(trip.event.id)
            // Здебільшого про збій уже каже банер кореня: другий поверх нього зайвий.
            case .failed(let text): if (app.state.value as? AppState)?.notice?.text != text { problem = Notice(text: text, isError: true) }
            case .closed: break
            }
        }
    }
}

/// Афіша події поїздки; без картинки — фарба й значок жанру. Спільна з карткою на «Афіші».
struct TripPoster: View {
    let event: TripEvent
    var body: some View {
        let category = EventCategory.companion.fromKey(key: event.category)
        ZStack {
            categoryGradient(category)
            PoruchIcon(glyph: categoryGlyph(category), size: 28).foregroundStyle(categoryInk(category))
            if let url = event.imageUrl.flatMap({ URL(string: $0) }) { CachedImage(url: url, maxDimension: 100, fill: true) }
        }
        .frame(width: 76, height: 100)
        .clipShape(RoundedRectangle(cornerRadius: Corner.sm, style: .continuous))
        .decorative()
    }
}

/// Рядок лінії часу. Дія заввишки 44 pt уже має повітря над текстом і під ним; без неї той самий відступ — знизу.
private struct Step<Content: View, Action: View>: View {
    let glyph: PoruchGlyph
    var font = PoruchFont.button
    @ViewBuilder let content: () -> Content
    @ViewBuilder let action: () -> Action

    var body: some View {
        HStack(alignment: .top, spacing: Space.md) {
            LineIcon(glyph: glyph, font: font, tint: Palette.accentText)
            VStack(alignment: .leading, spacing: 2) {
                content()
                ZStack { action() }.frame(minHeight: Space.lg)
            }
        }
    }
}

extension Step where Action == EmptyView {
    init(glyph: PoruchGlyph, font: Font, @ViewBuilder content: @escaping () -> Content) {
        self.init(glyph: glyph, font: font, content: content) { EmptyView() }
    }
}

/// Значок посередині першого рядка тексту, хоч який шрифт.
private struct LineIcon: View {
    let glyph: PoruchGlyph
    let font: Font
    let tint: Color
    var body: some View {
        ZStack {
            Text(verbatim: " ").font(font)
            PoruchIcon(glyph: glyph, size: 20).foregroundStyle(tint).frame(height: 0)
        }
        .decorative()
    }
}

private struct StepAction: View {
    let title: String
    var glyph: PoruchGlyph?
    let action: () -> Void
    @Environment(\.isEnabled) private var enabled
    var body: some View {
        Button(action: action) {
            HStack(spacing: Space.sm) {
                Text(title).font(PoruchFont.button).multilineTextAlignment(.leading)
                if let glyph { PoruchIcon(glyph: glyph, size: 16) }
            }
            .foregroundStyle(enabled ? Palette.accentText : Palette.inkTertiary).stepAction()
        }
        .buttonStyle(PressableStyle())
    }
}

/// На великому шрифті сума переходить під підпис.
private struct SumRow: View {
    let label: String
    let value: String
    var font = PoruchFont.subhead
    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: Space.md) { Text(label); Spacer(minLength: 0); Text(value) }
            VStack(alignment: .leading, spacing: 0) { Text(label); Text(value) }
        }
        .font(font).foregroundStyle(Palette.ink)
        .accessibilityElement(children: .combine)
    }
}

/// Продавці квитка — та сама шторка «Квитки», що в картці події, лише `from=trip`. Модель картки живе рівно стільки, скільки
/// вибір: спільний слот деталей не можна тримати під карткою події, яку відкриють звідси далі.
private struct TripTickets: View {
    enum End { case closed, withdrawn, failed(String) }

    let addTicket: () -> Void
    let close: (End) -> Void
    private let app: PoruchApp
    @StateObject private var screen: DetailScreenModel
    @StateObject private var actions: EventActionsModel
    @State private var shown = false
    /// Крок після закриття шторки: два покази разом SwiftUI не тримає.
    @State private var next: (() -> Void)?

    init(app: PoruchApp, eventID: String, addTicket: @escaping () -> Void, close: @escaping (End) -> Void) {
        self.app = app
        self.addTicket = addTicket
        self.close = close
        _screen = StateObject(wrappedValue: DetailScreenModel(app: app, eventID: eventID, from: "trip"))
        _actions = StateObject(wrappedValue: EventActionsModel(app: app))
    }

    private enum Phase: Equatable { case loading, ready, withdrawn, failed(String) }

    private var phase: Phase {
        if screen.detailsLoaded { return screen.state.listing?.sellers.contains { $0.live } == true ? .ready : .withdrawn }
        let slot = (app.state.value as? AppState)?.detail
        // Слот спорожнів і не вантажиться — чекати нема чого, хоч презентер і каже `loading`.
        if screen.state.loading, slot?.loading != false || slot?.event != nil { return .loading }
        return .failed((slot?.failure ?? AppErrorEventUnavailable.shared).text)
    }

    var body: some View {
        Color.clear
            .onChange(of: phase, initial: true) { _, phase in
                switch phase {
                case .loading: break
                case .ready: shown = true
                // Продавців уже нема: картка події скаже, чому.
                case .withdrawn: if !shown { close(.withdrawn) }
                case .failed(let text): if !shown { close(.failed(text)) }
                }
            }
            // Пішли далі, поки продавці вантажились: шторка не має вискочити над іншим екраном.
            .onDisappear { close(.closed) }
            .sheet(isPresented: $shown, onDismiss: { close(.closed); next?() }) {
                if let event = screen.state.event {
                    CardSheetFrame(title: Copy.listing_price_label, event: event) {
                        TicketsSheet(event: event, view: screen.state, actions: actions, from: "trip", leave: { next = $0; shown = false }, addTicket: addTicket)
                    }
                }
            }
    }
}
