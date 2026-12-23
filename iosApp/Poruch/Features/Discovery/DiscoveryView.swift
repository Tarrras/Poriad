import SwiftUI
import Shared
import CoreLocation

let dateFilterKeys: [DateFilter] = [.any, .today, .tomorrow, .weekend]

func dateLabel(_ filter: DateFilter) -> String {
    switch filter {
    case .today: Copy.today
    case .tomorrow: Copy.tomorrow
    case .weekend: Copy.weekend
    default: Copy.any_date
    }
}

private let topControlsInset: CGFloat = 140
private let carouselInset: CGFloat = 280

struct DiscoveryView: View, Equatable {
    static func == (lhs: DiscoveryView, rhs: DiscoveryView) -> Bool { lhs.openToken == rhs.openToken }
    var openToken = 0
    var createEvent: (String) -> Void = { _ in }
    /// Деталі події — екраном у стосі мапи, як скрізь, а не шторкою: у шторці потяг униз і закривав її, і оновлював
    /// деталі, а система лишала одне. Другий аргумент — квиток, з якого деталі виростають (`morphSource`).
    var openEvent: (String, String?) -> Void = { _, _ in }
    /// Без підписки на весь `AppModel`: мапа перемальовується зі своїм `ExploreScreenState`.
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    private var explore: ExploreScreenModel { model.exploreScreen }
    @StateObject private var location = LocationFinder()
    /// Положення для «Ближче до мене»: без міста, бо порядок списку не має перемикати місто на екрані.
    @StateObject private var position = LocationFinder(resolvesCity: false)
    @StateObject private var mapController = MapController()
    @State private var locating = false
    @State private var citySearch = false
    @State private var districtList = false
    @State private var onScreen = false
    @State private var filters = false
    @State private var auth = false
    @State private var wall: WallTarget?
    @State private var wallCard: WallPick?
    /// Камера відкривається, щойно картка поїде: дві презентації разом SwiftUI не показує.
    @State private var wallNext: WallTarget?
    @State private var mapFailed = false
    @State private var undoFilters: FilterSnapshot?
    @State private var retryToken = 0
    @State private var centerToken = 0
    @State private var region: MapRegion?
    @State private var detent: SheetDetent = .peek
    /// Клас у `@State`: корінь його не спостерігає, тож кадр жесту перемальовує лише `SheetFrame`.
    /// Не `@GestureState`: той скидається окремим оновленням, і шторка стрибала до старого положення перед новим.
    @State private var drag = SheetDrag()
    @State private var expanded = false
    @State private var screen: CGSize = .zero
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    private var view: ExploreScreenState { explore.state }
    private var category: EventCategory? { view.category }
    var mapEntries: [EventIndexEntry] { view.mapEvents }
    private var selectedID: String? { view.selectedId }
    private var stackFocused: Bool { view.stackFocused }
    private var listEntries: [EventIndexEntry] { view.listEntries }
    private var shownEvents: [Event] { view.deckEvents }

    var body: some View {
        ZStack(alignment: .top) {
            EventMap(
                events: mapEntries, latitude: view.cityLatitude, longitude: view.cityLongitude,
                // Район, як і категорія, — фільтр екрана: ревізія індексу про нього не знає.
                selectedID: selectedID, eventsRevision: Int(view.indexVersion), filterKey: "\(category?.key ?? "")#\(view.district?.id ?? 0)",
                retryToken: retryToken, centerToken: centerToken, district: view.district,
                walls: model.wallPins.marks, selectedWall: { model.app.walls.pick(id: $0) },
                topInset: topControlsInset, bottomInset: carouselInset,
                loadFailed: { mapFailed = $0 },
                selected: { model.app.selectEvent(id: $0.id); open(.peek) },
                selectedStack: { ids in
                    explore.showStack(ids); open(.peek)
                },
                moved: { region = $0 },
                visibleChanged: {
                    explore.viewport($0)
                    model.wallPins.around(latitude: ($0.north + $0.south) / 2, longitude: ($0.east + $0.west) / 2)
                },
                controller: mapController
            )
            .ignoresSafeArea()
            // Під повною шторкою мапу не видно: VoiceOver не має ходити її пінами.
            .accessibilityHidden(detent == .full)
            LinearGradient(colors: [Palette.canvas.opacity(0.94), Palette.canvas.opacity(0)], startPoint: .top, endPoint: .bottom)
                .frame(height: 175).ignoresSafeArea(edges: .top).allowsHitTesting(false)
            VStack(spacing: Space.md) {
                TopControls(openFilters: { filters = true }, openCitySearch: { citySearch = true }, openDistricts: { districtList = true })
                if view.dateFilter == .today { CatchFromBar() }
                AreaPrompts(mapFailed: $mapFailed, retryToken: $retryToken, undoFilters: $undoFilters, region: $region, restore: restore)
            }
            .padding(.horizontal, Space.page)
            .padding(.top, Space.sm)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            // Пошук і чипи під повною шторкою невидимі: фокус VoiceOver їх оминає.
            .accessibilityHidden(detent == .full)
            DiscoverySheet(
                detent: detent, drag: drag, expanded: $expanded, screen: screen, centerToken: centerToken,
                open: open, openDetail: openEvent,
                recenter: { explore.clearStack(); centerToken += 1 }, locate: { location.request() },
                askAuth: { auth = true }, resetFilters: resetFilters, createEvent: createEvent,
                locating: locating, toggleNear: toggleNear,
                pitched: mapController.pitched, toggle3D: { mapController.toggle3D(animated: !reduceMotion) },
                openWalls: { wall = WallTarget() }
            )
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
        }
        .background {
            // Вимір, а не обгортка: екран у GeometryReader не загортаємо, див. statusBarInset.
            GeometryReader { proxy in
                Color.clear
                    .onAppear { screen = proxy.size }
                    .onChange(of: proxy.size) { _, value in screen = value }
            }
        }
        .motion(value: region == nil)
        .motion(value: undoFilters == nil)
        .coachMarks([.sheet], enabled: !expanded && !shownEvents.isEmpty && onScreen && !filters && !citySearch && !auth)
        .onAppear { onScreen = true }
        .onDisappear { onScreen = false }
        .background(Palette.canvas)
        .toolbar(.hidden, for: .navigationBar)
        .onChange(of: view.indexVersion) { _, _ in region = nil }
        // Вибір, зроблений до появи мапи (перший перехід на вкладку), `onChange` не бачить.
        .onAppear { reveal(selectedID) }
        .onChange(of: selectedID) { _, id in reveal(id) }
        .onChange(of: view.focusToken) { _, _ in open(.peek) }
        .onChange(of: openToken) { _, _ in open(.peek) }
        .onChange(of: view.arrivals) { _, _ in
            region = nil
            centerToken += 1
        }
        .onChange(of: view.district?.id) { _, id in
            guard id != nil else { return }
            region = nil
            open(.peek)
        }
        .onChange(of: category) { _, _ in loadHead(cardPage) }
        .onChange(of: view.indexVersion) { _, _ in loadHead(cardPage) }
        .sheet(isPresented: $citySearch) { CitySearchView().presentationDetents([.medium, .large]) }
        .sheet(isPresented: $filters) { FiltersView().presentationDetents([.medium, .large]) }
        .sheet(isPresented: $districtList) { DistrictsView().presentationDetents([.medium, .large]) }
        .onChange(of: model.wallPins.picked, initial: true) { old, mark in
            // Той самий напис оновився — картка читає його сама.
            guard let mark else { wallCard = nil; return }
            guard wallCard?.id != mark.id else { return }
            wallCard = WallPick(mark: mark)
            mapController.show(latitude: mark.latitude, longitude: mark.longitude, above: 200, animated: !reduceMotion)
        }
        .sheet(item: $wallCard, onDismiss: {
            guard wallCard == nil else { return }
            model.app.walls.unpick()
            wall = wallNext
            wallNext = nil
        }) { pick in
            WallCard(first: pick.mark) { wallNext = WallTarget(markID: pick.id); wallCard = nil }.environmentObject(model)
        }
        .fullScreenCover(item: $wall) { target in
            if #available(iOS 18.0, *) { WallView(target: target).environmentObject(model) }
        }
        .sheet(isPresented: $auth) { NavigationStack { AuthView(reason: .follow) } }
        .onReceive(location.$city) { city in
            if let city {
                model.app.followLocation(city: city)
                region = nil
            }
        }
        .sheet(isPresented: Binding(get: { location.message != nil }, set: { if !$0 { location.message = nil } })) {
            PromptSheet(title: Copy.location_title, message: location.message ?? "", primary: Copy.ok, onPrimary: {})
        }
        // Перше положення після тапу — і список від нього. Наступні виміри порядок не смикають.
        .onReceive(position.$point) { point in
            guard locating, let point else { return }
            locating = false
            explore.nearMe(point, accuracy: position.accuracy)
        }
        .onReceive(position.$message) { message in
            guard locating, message != nil else { return }
            locating = false
            explore.nearMeUnavailable()
        }
        .sheet(isPresented: Binding(get: { position.message != nil }, set: { if !$0 { position.message = nil } })) {
            PromptSheet(
                title: Copy.location_title, message: Copy.nearer_me_denied, primary: Copy.open_settings, secondary: Copy.close,
                onPrimary: { if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) } }
            )
        }
    }

    private func toggleNear() {
        if view.nearMe || locating {
            locating = false
            explore.clearNearMe()
        } else {
            locating = true
            position.request()
        }
    }

    private func resetFilters() {
        undoFilters = FilterSnapshot(date: view.dateFilter, category: category, available: view.onlyAvailable)
        apply(FilterSnapshot(date: DateFilter.any, category: nil, available: false))
    }

    private func restore(_ snapshot: FilterSnapshot) {
        undoFilters = nil
        apply(snapshot)
    }

    /// Лише те, що відрізняється: кожен зайвий виклик — ще один запит до сервера.
    private func apply(_ target: FilterSnapshot) {
        if view.dateFilter != target.date { model.app.setDateFilter(filter: target.date) }
        if category != target.category { model.app.setCategory(category: target.category) }
        if view.onlyAvailable != target.available { model.app.setOnlyAvailable(available: target.available) }
    }

    private func open(_ target: SheetDetent) {
        if reduceMotion {
            drag.value = 0
            detent = target
        } else {
            withMotion(Motion.spring) {
                drag.value = 0
                detent = target
            }
        }
    }

    private func reveal(_ id: String?) {
        guard let id else { return }
        if stackFocused, !view.stackIds.contains(id) { explore.resetStack() }
        guard !stackFocused, shownEvents.count < listEntries.count else { return }
        guard let position = shownEvents.firstIndex(where: { $0.id == id }) else {
            if listEntries.contains(where: { $0.id == id }) { model.app.loadCards(ids: [id]) }
            return
        }
        if position >= shownEvents.count - cardPrefetchAhead { loadHead(shownEvents.count + cardPage) }
    }

    private func loadHead(_ count: Int) { explore.loadHead(count) }
}

private struct TopControls: View {
    let openFilters: () -> Void
    let openCitySearch: () -> Void
    let openDistricts: () -> Void
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    private var view: ExploreScreenState { model.exploreScreen.state }
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(spacing: Space.md) {
            SearchBar(
                placeholder: Copy.search_placeholder,
                initial: view.searchText,
                activeFilters: Int(view.activeFilters),
                onFilters: openFilters
            ) { text in
                // Луна тексту, який стер сам застосунок (заклад з пошуку), стос не знімає: інакше знімала б щойно відкритий.
                if text != view.searchText { model.exploreScreen.resetStack() }
                model.app.setSearchText(query: text)
            }
            ScrollViewReader { proxy in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: Space.sm) {
                        Chip(label: view.cityName, glyph: PoruchIcons.pin, trailingGlyph: PoruchIcons.chevronDown, selected: false, action: openCitySearch)
                            // Назва — видимий текст (голосове «Натисни Київ»), а що робить — підказкою.
                            .accessibilityHint(Copy.a11y_change_city)
                        if let district = view.district {
                            Chip(label: district.shortName, glyph: PoruchIcons.district, trailingGlyph: PoruchIcons.close, selected: true) {
                                model.exploreScreen.clearDistrict()
                            }
                            .accessibilityLabel(Copy.a11y_clear_district(district.name))
                        }
                        let suggested = view.districts.first.flatMap { $0.district != view.district ? $0 : nil }
                        if let hit = suggested {
                            Chip(label: hit.district.name, glyph: PoruchIcons.district, selected: false) {
                                model.exploreScreen.selectDistrict(hit)
                            }
                            .accessibilityLabel(Copy.a11y_suggest_district(hit.district.name))
                        }
                        if view.district == nil, suggested == nil, !view.cityDistricts.isEmpty {
                            Chip(label: Copy.district_chip, glyph: PoruchIcons.district, trailingGlyph: PoruchIcons.chevronDown,
                                 selected: false, action: openDistricts)
                                .accessibilityLabel(Copy.a11y_pick_district)
                        }
                        Chip(label: Copy.home_with_whom, glyph: PoruchIcons.social, selected: view.onlyAvailable) {
                            model.app.setOnlyAvailable(available: !view.onlyAvailable)
                        }
                        if let category = view.category {
                            Chip(label: categoryName(category), dot: category, trailingGlyph: PoruchIcons.close, selected: true) {
                                model.app.setCategory(category: nil)
                            }
                            .accessibilityLabel(Copy.a11y_clear_category(categoryName(category)))
                        }
                        ForEach(dateFilterKeys.filter { $0 != DateFilter.any }, id: \.self) { key in
                            Chip(label: dateLabel(key), selected: view.dateFilter == key) {
                                model.app.setDateFilter(filter: view.dateFilter == key ? DateFilter.any : key)
                            }
                            .id(key)
                        }
                    }
                }
                .railContentPadding()
                .padding(.horizontal, -Space.page)
                .onChange(of: view.dateFilter, initial: true) { _, key in
                    guard key != DateFilter.any else { return }
                    if reduceMotion { proxy.scrollTo(key) } else { withAnimation { proxy.scrollTo(key) } }
                }
            }
        }
    }
}

private struct AreaPrompts: View {
    @Binding var mapFailed: Bool
    @Binding var retryToken: Int
    @Binding var undoFilters: FilterSnapshot?
    @Binding var region: MapRegion?
    let restore: (FilterSnapshot) -> Void
    @Environment(\.appModel) private var appModel

    var body: some View {
        if mapFailed {
            // Свій гліф, а не SF Symbol: SF Symbol лише для знака Apple.
            Button { mapFailed = false; retryToken += 1 } label: {
                HStack(spacing: Space.sm) {
                    PoruchIcon(glyph: PoruchIcons.refresh, size: 16)
                    Text(Copy.map_error_short).font(PoruchFont.label.weight(.semibold))
                }
                .foregroundStyle(Palette.ink)
                .padding(.horizontal, Space.lg).frame(minHeight: 44).cardSurface(radius: Corner.pill, elevation: Elevation.raised)
            }.buttonStyle(.plain)
        }
        if let undo = undoFilters {
            Button { restore(undo) } label: {
                HStack(spacing: Space.sm) {
                    Text(Copy.filters_reset).font(PoruchFont.label).foregroundStyle(Palette.inkSecondary)
                    Text(Copy.undo).font(PoruchFont.label.weight(.semibold)).foregroundStyle(Palette.ink)
                }
                .padding(.horizontal, Space.lg).frame(minHeight: 44).cardSurface(radius: Corner.pill, elevation: Elevation.raised)
            }
            .buttonStyle(.plain)
            .transition(.opacity)
            .task(id: undo) {
                try? await Task.sleep(for: .seconds(6))
                if undoFilters == undo { undoFilters = nil }
            }
        }
        if region != nil {
            PrimaryButton(title: Copy.search_here, glyph: PoruchIcons.refresh) {
                if let region { appModel!.app.searchArea(south: region.south, west: region.west, north: region.north, east: region.east) }
                region = nil
            }
            .fixedSize(horizontal: true, vertical: false)
            .transition(.scale(scale: 0.9).combined(with: .opacity))
        }
    }
}

private struct FilterSnapshot: Equatable {
    let date: DateFilter
    let category: EventCategory?
    let available: Bool
}

let cardPrefetchAhead = 8
let cardPage = 24

/// Спостережувана обгортка над спільним `ExplorePresenter` (та сама згортка, що й на Android). Клас, щоб оновлення
/// в тілі не було зміною стану подання; `@Observable` стежить за `state` поштучно.
@MainActor @Observable final class ExploreScreenModel {
    private(set) var state = ExploreScreenState.companion.Empty
    /// Набори, а не списки: кожна картка питає «я збережена?», і список був би лінійним пошуком через міст.
    private(set) var savedIDs: Set<String> = []
    private(set) var waitlistedIDs: Set<String> = []
    private let presenter: ExplorePresenter
    private var subscription: Subscription?

    init(app: PoruchApp) {
        presenter = ExplorePresenter(app: app)
        subscription = presenter.observe { [weak self] state in
            guard let self else { return }
            self.state = state
            let saved = Set(state.savedIds)
            if saved != savedIDs { savedIDs = saved }
            let waitlisted = Set(state.waitlistedIds)
            if waitlisted != waitlistedIDs { waitlistedIDs = waitlisted }
        }
    }

    func showStack(_ ids: [String]) { presenter.showStack(ids: ids) }
    func catchFrom(_ date: Date?) { presenter.catchFrom(at: date.map(instant)) }
    func catchAt(_ window: CatchWindow, minutes: Int) { presenter.catchAt(window: window, minutes: Int32(minutes)) }
    func resetStack() { presenter.resetStack() }
    func viewport(_ area: MapRegion) { presenter.viewport(south: area.south, west: area.west, north: area.north, east: area.east) }
    func clearStack() { presenter.clearStack() }
    func focusEvent(_ id: String) { presenter.focusEvent(id: id) }
    func focusPlace(_ place: Place) { presenter.focusPlace(place: place) }
    func selectDistrict(_ hit: DistrictHit) { presenter.selectDistrict(hit: hit) }
    func pickDistrict(_ hit: DistrictHit) { presenter.pickDistrict(hit: hit) }
    func clearDistrict() { presenter.clearDistrict() }
    func showWholeCity() { presenter.showWholeCity() }
    func toggleCategory(_ category: EventCategory) { presenter.toggleCategory(category: category) }
    func nearMe(_ point: CLLocationCoordinate2D, accuracy: Double) {
        presenter.nearMe(latitude: point.latitude, longitude: point.longitude, accuracy: accuracy)
    }
    func nearMeUnavailable() { presenter.nearMeUnavailable() }
    func clearNearMe() { presenter.clearNearMe() }
    func loadHead(_ count: Int) { presenter.loadHead(count: Int32(count)) }
    /// False для гостя: його ведуть на вхід.
    func toggleFollowStack() -> Bool { presenter.toggleFollowStack() }
    // Без `deinit`: модель живе стільки, скільки `AppModel`.
}

/// «Встигнути з»: з «Сьогодні» гасить події, що скінчаться раніше. Межі й крок — `CatchWindow` ядра.
private struct CatchFromBar: View {
    @Environment(\.appModel) private var appModel
    @State private var minutes: Double?

    var body: some View {
        if let window = appModel?.exploreScreen.state.catchWindow {
            let earliest = Double(window.earliest), latest = Double(window.latest)
            let value = max(minutes ?? earliest, earliest)
            let label = window.at(minutes: Int32(value)) == nil ? Copy.map_catch_now : Copy.map_catch_from(clock(value))
            HStack(spacing: Space.md) {
                Text(label).font(PoruchFont.ticket(19, .headline)).foregroundStyle(Palette.ink)
                    .frame(width: 62, alignment: .leading).lineLimit(1).minimumScaleFactor(0.7)
                    .accessibilityHidden(true)
                Slider(
                    value: Binding(get: { value }, set: { set($0, window) }),
                    in: earliest...latest, step: Double(CatchWindow.companion.STEP)
                )
                .tint(Palette.ink)
                .accessibilityLabel(Copy.map_catch)
                .accessibilityValue(label)
            }
            .padding(.leading, 14).padding(.trailing, 16).frame(minHeight: 50)
            .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .shadow(color: Palette.shadowBar, radius: 5, y: 2)
            .onDisappear { appModel?.exploreScreen.catchFrom(nil) }
        }
    }

    private func set(_ value: Double, _ window: CatchWindow) {
        minutes = value
        appModel?.exploreScreen.catchAt(window, minutes: Int(value))
    }

    private func clock(_ minutes: Double) -> String {
        String(format: "%02d:%02d", Int(minutes) / 60, Int(minutes) % 60)
    }
}
