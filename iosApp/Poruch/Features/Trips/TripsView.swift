import SwiftUI
import Shared

/// [source] — звідки прийшли, для `trip_list`; [saturday] — вихідні з пуша.
struct TripsRoute: Hashable {
    let source: String
    let saturday: String?
}

/// Обгортка над спільним `TripsPresenter`; знімається разом з `@StateObject`, а не на `onDisappear`.
final class TripsScreenModel: ObservableObject {
    @Published private(set) var state: TripsScreenState
    private let presenter: TripsPresenter
    private var subscription: Subscription?

    init(app: PoruchApp, route: TripsRoute) {
        presenter = TripsPresenter(app: app, source: route.source, saturday: route.saturday)
        state = presenter.state.value as! TripsScreenState
        subscription = presenter.observe { [weak self] state in self?.state = state }
    }

    func selectWeekend(_ index: Int) { presenter.selectWeekend(index: Int32(index)) }
    func toggleDayTrips() { presenter.toggleDayTrips() }
    func selectCity(_ city: String) { presenter.selectCity(city: city) }

    deinit {
        subscription?.close()
        presenter.close()
    }
}

extension View {
    /// Поїздки відкриваються і з головної, і з «Моїх»: обом стосам ті самі екрани.
    func tripDestinations(app: PoruchApp, path: Binding<NavigationPath>) -> some View {
        let open: (any Hashable) -> Void = { path.wrappedValue.append($0) }
        return navigationDestination(for: TripsRoute.self) { TripsView(route: $0, app: app, open: open).id($0) }
            .navigationDestination(for: TripRoute.self) { TripView(route: $0, app: app, open: open).id($0) }
    }
}

/// «Куди завгодно»: вихідні, мапа й по квитку на місто (docs/superpowers/specs/2026-12-24-kudy-zavhodno-design.md).
struct TripsView: View {
    @StateObject private var screen: TripsScreenModel
    private let app: PoruchApp
    private let open: (any Hashable) -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var pickingHome = false
    @State private var scrolled = false

    init(route: TripsRoute, app: PoruchApp, open: @escaping (any Hashable) -> Void) {
        _screen = StateObject(wrappedValue: TripsScreenModel(app: app, route: route))
        self.app = app
        self.open = open
    }

    var body: some View {
        let state = screen.state
        VStack(spacing: 0) {
            header(state)
            HeaderLine(shown: scrolled)
            content(state)
        }
        .frame(maxHeight: .infinity, alignment: .top)
        .background(Palette.canvas)
        .hidesTabBar()
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden()
        .sheet(isPresented: $pickingHome) {
            HomeSheet { HomeCities(state: screen.state) { pickingHome = false; app.setTripHome(city: $0) } }
        }
    }

    private func header(_ state: TripsScreenState) -> some View {
        HStack(alignment: .top, spacing: Space.md) {
            RoundBack { dismiss() }
            VStack(alignment: .leading, spacing: 0) {
                Text(Copy.trips_title).font(PoruchFont.brandTitle1).kerning(-0.4).foregroundStyle(Palette.ink)
                    .lineLimit(1).minimumScaleFactor(0.8)
                    .accessibilityAddTraits(.isHeader)
                    .padding(.top, Space.xs)
                if let home = state.home {
                    Button { pickingHome = true } label: {
                        HStack(spacing: Space.xs) {
                            Text(home.from).textFont(14, .medium)
                            PoruchIcon(glyph: PoruchIcons.chevronDown, size: 16)
                        }
                        .foregroundStyle(Palette.inkSecondary).stepAction()
                    }
                    .buttonStyle(PressableStyle())
                    .accessibilityHint(Copy.trips_change_home)
                }
            }
            // Шапка нерухома: з більшим шрифтом вона забирала б третину екрана.
            .dynamicTypeSize(...DynamicTypeSize.accessibility2)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, Space.page).padding(.top, Space.md)
    }

    @ViewBuilder private func content(_ state: TripsScreenState) -> some View {
        if state.needHome {
            ScrollView { HomeCities(state: state) { app.setTripHome(city: $0) }.padding(.vertical, Space.lg) }
        } else if state.loading {
            PoruchLoader().frame(maxWidth: .infinity).padding(.vertical, Space.section)
        } else if state.offline {
            ScrollView {
                OfflineState(message: Copy.offline_trips_hint, actionLabel: Copy.try_again) { app.loadTrips(force: true) }
            }
        } else if state.chips.isEmpty {
            ScrollView { EmptyState(glyph: PoruchIcons.train, title: Copy.trips_none, message: Copy.trips_none_hint).padding(.top, Space.xxl) }
        } else {
            ScrollViewReader { proxy in
                ScrollView { trips(state, proxy).reportsScrolled(to: $scrolled) }.coordinateSpace(name: scrolledSpace)
            }
        }
    }

    private func trips(_ state: TripsScreenState, _ proxy: ScrollViewProxy) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            FlowRow(spacing: Space.sm) {
                ForEach(Array(state.chips.enumerated()), id: \.element) { index, saturday in
                    Chip(label: tripWeekend(saturday, short: true), selected: index == Int(state.selected)) { screen.selectWeekend(index) }
                }
                if let on = state.dayTripsOnly?.boolValue {
                    Chip(label: Copy.trips_no_overnight, selected: on) { screen.toggleDayTrips() }
                }
            }
            .chipLines()
            if state.showMap {
                TripMapView(trips: state.trips, city: state.city, cities: state.cities) { city in
                    screen.selectCity(city)
                    // Без `anchor`: квиток, що вже цілий на екрані, мапу не зсуває.
                    withMotion { proxy.scrollTo(city) }
                }
            }
            if state.trips.isEmpty { emptyWeekend(state) }
            ForEach(state.trips, id: \.trip.city.city) { card in
                ticket(card, chosen: state.showMap && card.trip.city.city == state.city).id(card.trip.city.city)
            }
        }
        .padding(.horizontal, Space.page).padding(.bottom, Space.section)
    }

    private func ticket(_ card: TripCard, chosen: Bool) -> some View {
        let trip = card.trip
        let place = [trip.city.city, tripMoment(trip.event.startsAt), trip.event.place].compactMap { $0 }.joined(separator: " · ")
        let trains = Copy.trips_trains(tripMoment(trip.out.departsAt), card.back.word)
        let price = tripTicketPrice(trip.event)
        let label = [trip.event.title, place, Copy.duration_hours("\(card.hours)"), trains, price].compactMap { $0 }.joined(separator: ". ")
        return TripTicket(category: trip.event.category, big: "\(card.hours)", small: Copy.trips_hours, label: label, chosen: chosen) {
            open(TripRoute(home: trip.home.city, eventId: trip.event.id, source: "list"))
        } main: {
            Text(trip.event.title).font(PoruchFont.button).foregroundStyle(Palette.paperInk)
            TicketNote(text: place).lineLimit(typeSize.isAccessibilitySize ? 4 : 2)
            TicketNote(text: trains)
            if let price { TicketNote(text: price) }
        }
    }

    private func emptyWeekend(_ state: TripsScreenState) -> some View {
        VStack(spacing: Space.md) {
            Text(Copy.trips_empty).font(PoruchFont.button).foregroundStyle(Palette.ink).multilineTextAlignment(.center)
            if let offer = state.offer?.intValue {
                SecondaryButton(title: Copy.trips_empty_show(tripWeekend(state.chips[offer]))) { screen.selectWeekend(offer) }
            }
        }
        .padding(Space.xl).frame(maxWidth: .infinity).cardSurface().padding(.top, Space.sm)
    }
}

/// Квиток поїздки — одна кнопка [label] для VoiceOver: на корінці фарбою жанру число [big] і слово [small].
struct TripTicket<Main: View>: View {
    let category: String
    let big: String
    let small: String
    let label: String
    var chosen = false
    let action: () -> Void
    @ViewBuilder let main: () -> Main
    @ScaledMetric(relativeTo: .title) private var scale: CGFloat = 1
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        Button(action: action) {
            ticket
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(label)
        }
        .buttonStyle(PressableStyle())
        .accessibilityAddTraits(chosen ? .isSelected : [])
    }

    @ViewBuilder private var ticket: some View {
        let genre = EventCategory.companion.fromKey(key: category)
        let outline: (Color, StrokeStyle)? = chosen ? (Palette.accentText, StrokeStyle(lineWidth: 2)) : nil
        if typeSize.isAccessibilitySize {
            // Поруч з корінцем слова рвались би по літерах: він унизу, а текст — на всю ширину.
            Ticket(vertical: true, stubColor: paint(genre), stubLength: 48, radius: 18, surface: Palette.cardPaper, outline: outline) {
                text
            } stub: {
                HStack(alignment: .firstTextBaseline, spacing: Space.sm) { stubText }.modifier(StubInk(genre: genre, largest: .accessibility2))
            }
        } else {
            // Корінець не росте зі шрифтом, як у `StubTicket`: слова на ньому короткі, а ширина потрібна тексту.
            let stub: CGFloat = 72
            StubTicket(paint: paint(genre), stub: stub / min(max(scale, 1), 1.3), radius: 18, face: Palette.cardPaper) {
                VStack(spacing: 0) { stubText }.modifier(StubInk(genre: genre, largest: .xxxLarge))
            } content: {
                text.frame(minHeight: 72)
            }
            .overlay {
                if let outline { TicketShape(stub: stub, radius: 18, notch: 10, leading: true).stroke(outline.0, style: outline.1) }
            }
        }
    }

    @ViewBuilder private var stubText: some View {
        Text(big).font(PoruchFont.figure(32, .title)).monospacedDigit()
        Text(small).font(PoruchFont.ticket(15, .subheadline))
    }

    private var text: some View {
        VStack(alignment: .leading, spacing: 2, content: main)
            .multilineTextAlignment(.leading)
            .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
    }
}

private struct StubInk: ViewModifier {
    let genre: EventCategory
    let largest: DynamicTypeSize
    func body(content: Content) -> some View {
        content.lineLimit(1).minimumScaleFactor(0.6).foregroundStyle(paintInk(genre)).padding(.horizontal, Space.xs)
            .dynamicTypeSize(...largest)
    }
}

struct TicketNote: View {
    let text: String
    var color = Palette.paperInkSoft
    var body: some View { Text(text).font(PoruchFont.caption).foregroundStyle(color) }
}

struct RoundBack: View {
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            PoruchIcon(glyph: PoruchIcons.chevronLeft, size: 19).foregroundStyle(Palette.ink)
                .frame(width: 40, height: 40).background(Palette.surface, in: Circle()).tapTarget()
        }
        .buttonStyle(PressableStyle()).accessibilityLabel(Copy.back)
    }
}

/// Волосина під нерухомою шапкою, щойно вміст поїхав під неї, — як у картці події.
struct HeaderLine: View {
    let shown: Bool
    var body: some View { Palette.hairline.frame(height: 1).opacity(shown ? 1 : 0).motion(value: shown).decorative() }
}

let scrolledSpace = "trips.scroll"

extension View {
    /// 44 pt зі звичайним шрифтом; з великим повітря навколо лишається.
    func stepAction() -> some View { padding(.vertical, 11).tapTarget() }

    /// Чип, що на найбільшому шрифті ширший за ряд, зменшує слова: два рядки в капсулу не вміщаються.
    func chipLines() -> some View { lineLimit(1).minimumScaleFactor(0.6) }

    /// На вміст `ScrollView` з `.coordinateSpace(name: scrolledSpace)`. Прапорець, а не зміщення: екран не перераховується
    /// щокадру.
    func reportsScrolled(to scrolled: Binding<Bool>) -> some View {
        onGeometryChange(for: Bool.self) { $0.frame(in: .named(scrolledSpace)).minY < -1 } action: { scrolled.wrappedValue = $0 }
    }
}

/// «Звідки їдемо?»: на весь екран, поки місто невідоме, і в шторці — щоб змінити.
private struct HomeCities: View {
    let state: TripsScreenState
    let pick: (String) -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(Copy.trips_home_title).font(PoruchFont.brandTitle2).kerning(-0.2).foregroundStyle(Palette.ink)
                .accessibilityAddTraits(.isHeader)
            if state.needHome { Text(Copy.trips_home_hint).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary).padding(.top, Space.xs) }
            VStack(alignment: .leading, spacing: 0) {
                ForEach(state.cities, id: \.city) { city in
                    let on = city.city == state.home?.city
                    Button { pick(city.city) } label: {
                        HStack(spacing: Space.md) {
                            Text(city.city).font(PoruchFont.bodyText).foregroundStyle(Palette.ink)
                            Spacer(minLength: 0)
                            if on { PoruchIcon(glyph: PoruchIcons.check, size: 20).foregroundStyle(Palette.accentText) }
                        }
                        .padding(.vertical, Space.sm).frame(minHeight: 52).contentShape(Rectangle())
                    }
                    .buttonStyle(PressableStyle(pressedScale: 1))
                    .accessibilityAddTraits(on ? .isSelected : [])
                }
            }
            .padding(.top, Space.sm)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, Space.page)
    }
}

/// Шторка заввишки з вміст, як `PromptSheet`.
private struct HomeSheet<Content: View>: View {
    @ViewBuilder let content: () -> Content
    @State private var height: CGFloat = 320
    var body: some View {
        ScrollView {
            content().padding(.top, Space.xxl).padding(.bottom, Space.lg)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
        .presentationBackground(Palette.canvas)
    }
}
