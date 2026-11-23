import SwiftUI
import Shared

/// `Equatable` без полів: `RootView` на кожну емісію стору дає нові замикання, і без `.equatable()` тіло головної
/// перераховувалось би щоразу, хоч стан їй дає `HomeScreenModel`.
struct HomeView: View, Equatable {
    static func == (lhs: HomeView, rhs: HomeView) -> Bool { true }

    /// Без підписки на весь `AppModel`: головна перемальовується зі своїм `HomeScreenState`, не з кожною емісією стору.
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    var openMap: () -> Void
    var openProfile: () -> Void
    var openMyEvents: () -> Void
    var createEvent: (String) -> Void
    /// (id, квиток-джерело морфа, чи одразу до запитів).
    var openEvent: (String, String?, Bool) -> Void
    var openChat: (Event) -> Void
    var openFollows: () -> Void

    private var view: HomeScreenState { model.homeScreen.state }
    @FocusState private var searchFocused: Bool
    /// Вимикає лише «Скасувати»: стертий текст лишає режим пошуку, а не повертає стрічку.
    @State private var searchMode = false
    /// Нове поле після «Скасувати»: інакше набране, але ще не віддане нагору, повернулося б за паузу.
    @State private var searchEpoch = 0
    @State private var resultsLimit = homeResultsLimit
    @State private var feedLimit = Int(HomeRules.shared.FEED_PAGE)
    @State private var citySearch = false
    @AppStorage("poruch.deckWeek") private var deckWeek = ""
    @State private var deck: DeckCards?
    @State private var chipsPinned = false

    var body: some View {
        let view = self.view
        // Поле з фільтрами поза ScrollView: `refreshable` стрічки діставався б горизонтальним рядам чипів
        // (власний індикатор оновлення й вертикальне гойдання).
        VStack(spacing: 0) {
            if searchActive(view) { header(view) }
            feed(view).refreshable { await model.reloadAll() }
        }
        .background(Palette.canvas.ignoresSafeArea())
        .statusBarBand()
        .toolbar(.hidden, for: .navigationBar)
        .sheet(isPresented: $citySearch) { CitySearchView().presentationDetents([.medium, .large]) }
        .fullScreenCover(item: $deck) { DeckView(cards: $0.events) { deck = nil } }
        .onChange(of: view.searchKey) { _, _ in resultsLimit = homeResultsLimit }
    }

    /// Текст зі спільного стану теж тримає режим: інакше фільтри діяли б невидимо.
    private func searchActive(_ view: HomeScreenState) -> Bool { searchMode || view.searching }

    private func startSearch() {
        withMotion { searchMode = true }
        searchFocused = true
    }

    private func cancelSearch() {
        searchFocused = false
        searchEpoch += 1
        model.app.cancelHomeSearch()
        withMotion { searchMode = false }
    }

    private func header(_ view: HomeScreenState) -> some View {
        HomeHeader(
            view: view, searchActive: searchActive(view), searchEpoch: searchEpoch, focus: $searchFocused,
            startSearch: startSearch, cancelSearch: cancelSearch, openCitySearch: { citySearch = true }, selectTime: narrow
        )
    }

    private func feed(_ view: HomeScreenState) -> some View {
        ScrollViewReader { proxy in ScrollView {
            VStack(spacing: 0) {
                Color.clear.frame(height: 0).id(homeTop)
                if !searchActive(view) { header(view) }
                VStack(alignment: .leading, spacing: Space.xxl) {
                    if view.searching {
                        SearchResults(view: view, resultsLimit: $resultsLimit, open: open, openMap: openMap)
                    } else if searchActive(view) {
                        EmptyState(
                            glyph: PoruchIcons.search, title: Copy.search_hint_title,
                            message: Copy.searching_scope("\(view.searchScope)")
                        ).padding(.horizontal, Space.page).padding(.top, Space.section)
                    } else {
                        if !view.todayTickets.isEmpty { TodayTickets(tickets: view.todayTickets) }
                        if view.ready {
                            let people: HomePeopleSection? = view.withWhomPending ? nil : HomePeopleSection(
                                view: view, open: open, showPeople: showPeople, createEvent: createEvent, openProfile: openProfile,
                                compact: !view.peopleFirst
                            )
                            if view.peopleFirst, let people { people }
                            HomePersonalSection(
                                view: view, deckDue: deckWeek != view.deckWeek, open: open,
                                openRequests: openRequests, openChat: openChat,
                                openMyEvents: openMyEvents, openFollows: openFollows,
                                openDeck: {
                                    deckWeek = view.deckWeek
                                    deck = DeckCards(events: view.deck)
                                }
                            )
                            if !view.peopleFirst, view.feed.isEmpty, let people { people }
                            HomeCityFeed(
                                view: view, feedLimit: $feedLimit, open: open, showCity: showCity, openMap: openMap,
                                chipsPinned: $chipsPinned, selectChip: { selectChip($0, proxy: proxy) },
                                afterHeroes: view.peopleFirst ? nil : people.map { AnyView($0) }
                            )
                        } else {
                            PoruchLoader().frame(maxWidth: .infinity).padding(.vertical, Space.section)
                        }
                    }
                }.padding(.top, Space.md).padding(.bottom, Space.section)
                .motion(value: view.ready)
            }
        }
        .morphScrollable()
        .overlay(alignment: .top) {
            if chipsPinned && !searchActive(view) {
                FeedChipsRow(chips: view.chips, selected: view.feedFilter) { selectChip($0, proxy: proxy) }
                    .padding(.top, Space.md).padding(.bottom, Space.sm)
                    .background(Palette.canvas)
                    .overlay(alignment: .bottom) { Divider().overlay(Palette.hairline) }
                    .transition(.opacity)
            }
        }
        // Свій таббар не має системного «вгору» на повторний тап.
        .onReceive(NotificationCenter.default.publisher(for: .homeScrollToTop)) { _ in
            withMotion { proxy.scrollTo(homeTop, anchor: .top) }
        }
        }
    }

    private func selectChip(_ chip: FeedFilter, proxy: ScrollViewProxy) {
        let pinned = chipsPinned
        narrow(chip)
        if pinned { withMotion { proxy.scrollTo(homeFeedChips, anchor: .top) } }
    }

    private func narrow(_ chip: FeedFilter) {
        withMotion { model.homeScreen.selectFeedFilter(chip) }
        feedLimit = Int(HomeRules.shared.FEED_PAGE)
    }

    /// Квитки, що кличуть `open`, мають мати `morphSource("\(from)/\(id)")`, інакше zoom виростає з центру екрана.
    private func open(_ id: String, from: String) {
        model.app.selectEvent(id: id, from: from)
        openEvent(id, "\(from)/\(id)", false)
    }

    private func openRequests(_ id: String) {
        model.app.selectEvent(id: id, from: "home_your")
        openEvent(id, "home_your/\(id)", true)
    }

    private func showCity() { model.app.showEverythingOnMap(); openMap() }

    private func showPeople() { model.app.showPeopleOnMap(); openMap() }
}

private struct HomeHeader: View {
    let view: HomeScreenState
    let searchActive: Bool
    let searchEpoch: Int
    let focus: FocusState<Bool>.Binding
    let startSearch: () -> Void
    let cancelSearch: () -> Void
    let openCitySearch: () -> Void
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    @State private var categoryPicker = false
    let selectTime: (FeedFilter) -> Void

    /// Один рядок: у два шеврон (шлях, а не символ тексту) відставав від останнього слова.
    private var cityButton: some View {
        Button(action: openCitySearch) {
            HStack(alignment: .lastTextBaseline, spacing: Space.xs) {
                Text(view.cityName.isEmpty ? Copy.home_title : view.cityName)
                    .font(PoruchFont.brandDisplay).kerning(-0.5).foregroundStyle(Palette.ink)
                    .lineLimit(1).minimumScaleFactor(0.5)
                PoruchIcon(glyph: PoruchIcons.chevronDown, size: 20).foregroundStyle(Palette.ink.opacity(0.6))
            }
            .frame(minHeight: 48).contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(pressedScale: 1))
        .accessibilityLabel(Copy.a11y_city("\(view.cityName)"))
        .accessibilityHint(Copy.a11y_change_city)
        .accessibilityAddTraits(.isHeader)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            if !searchActive {
                VStack(alignment: .leading, spacing: Space.sm) {
                    HStack(alignment: .center) {
                        cityButton
                        Spacer(minLength: Space.sm)
                        IconPill(glyph: PoruchIcons.search, label: Copy.search_scope("\(view.searchScope)"), action: startSearch)
                    }
                    .padding(.horizontal, Space.page)
                    if !view.timeChips.isEmpty {
                        FeedChipsRow(chips: view.timeChips, selected: view.feedTime, select: selectTime)
                    }
                }
            } else {
                HStack(spacing: Space.md) {
                    SearchBar(placeholder: Copy.search_scope("\(view.searchScope)"), initial: view.searchText) {
                        model.app.setHomeSearchText(query: $0)
                    }
                    .id(searchEpoch)
                    .focused(focus)
                    Button(action: cancelSearch) { Text(Copy.delete_account_cancel).tapTarget() }
                        .font(PoruchFont.bodyText).foregroundStyle(Palette.ink)
                        .transition(.move(edge: .trailing).combined(with: .opacity))
                }
                .padding(.horizontal, Space.page)
                searchFilters
            }
        }
        .padding(.top, searchActive ? Space.md : Space.xl).padding(.bottom, Space.md)
        .motion(value: searchActive)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var searchFilters: some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: Space.sm) {
                    Chip(label: view.cityName, glyph: PoruchIcons.pin, selected: !view.searchEverywhere) {
                        model.app.setHomeSearchEverywhere(everywhere: false)
                    }
                    Chip(label: Copy.everywhere, glyph: PoruchIcons.globe, selected: view.searchEverywhere) {
                        model.app.setHomeSearchEverywhere(everywhere: true)
                    }
                    Divider().frame(height: 24).overlay(Palette.hairline)
                    ForEach(dateFilterKeys, id: \.self) { key in
                        Chip(label: dateLabel(key), selected: view.searchDate == key) {
                            model.app.setHomeSearchDate(filter: view.searchDate == key ? DateFilter.any : key)
                        }
                    }
                    Chip(
                        label: view.searchCategory.map { categoryName($0) } ?? Copy.category_single,
                        dot: view.searchCategory, trailingGlyph: PoruchIcons.chevronDown,
                        selected: view.searchCategory != nil
                    ) { categoryPicker = true }
                }
            }.railContentPadding(spread: 0)
        }
        .sheet(isPresented: $categoryPicker) {
            CategoryPickerSheet(selected: view.searchCategory) { category in
                categoryPicker = false
                model.app.setHomeSearchCategory(category: category)
            }
        }
    }
}

private struct SearchResults: View {
    let view: HomeScreenState
    @Binding var resultsLimit: Int
    let open: (String, String) -> Void
    let openMap: () -> Void
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }

    var body: some View {
        if let city = view.cityMatch {
            BannerCard(
                title: Copy.home_switch_city("\(city.city)"),
                subtitle: Copy.home_switch_city_hint("\(view.cityName)"),
                glyph: PoruchIcons.pin
            ) {
                // Спершу текст: інакше «Харків» лишився б фільтром і в новому місті.
                model.app.setHomeSearchText(query: "")
                model.app.selectCity(city: CityResult(name: city.city, latitude: city.latitude, longitude: city.longitude))
            }.padding(.horizontal, Space.page)
        }
        if view.searchLoading && view.results.isEmpty && view.districts.isEmpty && view.places.isEmpty && view.artists.isEmpty {
            PoruchLoader().frame(maxWidth: .infinity).padding(.vertical, Space.section)
        } else if view.results.isEmpty && view.districts.isEmpty && view.places.isEmpty && view.artists.isEmpty {
            if view.searchEverywhere {
                EmptyState(
                    glyph: PoruchIcons.search, title: Copy.nothing_found,
                    message: Copy.nothing_found_hint
                )
            } else {
                EmptyState(
                    glyph: PoruchIcons.search, title: Copy.nothing_found,
                    message: Copy.nothing_found_city("\(view.cityName)"),
                    actionLabel: Copy.search_everywhere, action: { model.app.setHomeSearchEverywhere(everywhere: true) }
                )
            }
        } else {
            VStack(alignment: .leading, spacing: Space.xl) {
                let localities = view.districts.filter { $0.district.isLocality }
                let adminDistricts = view.districts.filter { !$0.district.isLocality }
                if !adminDistricts.isEmpty {
                    DistrictsGroup(districts: adminDistricts) { hit in
                        model.app.selectDistrict(hit: hit, fromHome: true)
                        openMap()
                    }
                }
                if !localities.isEmpty {
                    DistrictsGroup(districts: localities, title: Copy.search_localities_group) { hit in
                        model.app.selectDistrict(hit: hit, fromHome: true)
                        openMap()
                    }
                }
                if !view.results.isEmpty {
                    let total = max(Int(view.resultsTotal), view.results.count)
                    let shown = view.results(limit: resultsLimit)
                    VStack(alignment: .leading, spacing: Space.sm) {
                        // Пошуки екранів незалежні, тож запит на мапу несемо явно; мапа — лише обране місто, тому не для «всюди».
                        GroupLabel(
                            title: Copy.search_events_group("\(total)"),
                            actionLabel: view.searchEverywhere ? nil : Copy.on_map,
                            action: { model.app.setSearchText(query: view.searchText); openMap() }
                        )
                        GroupedRows {
                            ForEach(Array(shown.enumerated()), id: \.element.id) { position, event in
                                if position > 0 { Divider().overlay(Palette.hairline).padding(.leading, resultRowInset) }
                                EventResultRow(event: event, waitlisted: view.isWaitlisted(event), withCity: view.searchEverywhere) {
                                    open(event.id, "home_search")
                                }
                                .morphSource("home_search/\(event.id)")
                            }
                        }
                        // Картки, яких ще немає, довантажуються; решта приїде в `found`.
                        if view.resultIDs.count > resultsLimit {
                            SecondaryButton(title: Copy.show_more) {
                                resultsLimit += homeResultsLimit
                                model.app.loadCards(ids: Array(view.resultIDs.prefix(resultsLimit)))
                            }
                        }
                    }
                }
                if !view.places.isEmpty {
                    PlacesGroup(places: view.places, withCity: view.searchEverywhere) { place in
                        model.app.focusPlace(place: place)
                        openMap()
                    }
                }
                if !view.artists.isEmpty { ArtistsGroup(artists: view.artists) }
            }.padding(.horizontal, Space.page)
        }
    }
}

/// `select` спершу закриває шторку, потім діє.
private struct CategoryPickerSheet: View {
    let selected: EventCategory?
    let select: (EventCategory?) -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            Text(Copy.categories).font(PoruchFont.brandTitle2).foregroundStyle(Palette.ink).accessibilityAddTraits(.isHeader)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 76), spacing: Space.sm)], spacing: Space.lg) {
                ForEach(categories, id: \.0) { entry in
                    CategoryTile(category: entry.0, selected: selected == entry.0) {
                        select(selected == entry.0 ? nil : entry.0)
                    }
                }
            }
            SecondaryButton(title: Copy.all_categories) { select(nil) }
        }
        .padding(.horizontal, Space.page).padding(.top, Space.xl).padding(.bottom, Space.lg)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .presentationBackground(Palette.canvas)
    }
}

private let homeTop = "home-top"

extension Notification.Name {
    /// Повторний тап «Головна», коли стос уже на корені.
    static let homeScrollToTop = Notification.Name("poruch.homeScrollToTop")
}
