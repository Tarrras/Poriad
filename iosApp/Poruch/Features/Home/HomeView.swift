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
    var openCollection: (DigestPeriod) -> Void
    /// Субота вихідних картки «Куди завгодно».
    var openTrips: (String) -> Void

    private var view: HomeScreenState { model.homeScreen.state }
    @FocusState private var searchFocused: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Вимикає лише «Скасувати»: стертий текст лишає режим пошуку, а не повертає стрічку.
    @State private var searchMode = false
    /// Нове поле після «Скасувати»: інакше набране, але ще не віддане нагору, повернулося б за паузу.
    @State private var searchEpoch = 0
    @State private var resultsLimit = homeResultsLimit
    @State private var citySearch = false
    @AppStorage("poruch.deckWeek") private var deckWeek = ""
    @State private var deck: DeckCards?
    @State private var world: HomeWorld = .afisha

    var body: some View {
        let view = self.view
        VStack(spacing: 0) {
            header(view)
            if searchActive(view) {
                page { search(view) }
            } else {
                // Поле й вкладки поза ScrollView: `refreshable` діставався б горизонтальним рядам чипів.
                WorldTabs(world: $world, peopleCount: Int(view.openRooms + view.postCount))
                    .padding(.horizontal, Space.page).padding(.top, 6)
                    .frame(maxWidth: .infinity, alignment: .leading)
                TabView(selection: $world) {
                    page { afisha(view) }.tag(HomeWorld.afisha)
                    page { people(view) }.tag(HomeWorld.people)
                }
                .tabViewStyle(.page(indexDisplayMode: .never))
            }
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
            startSearch: startSearch, cancelSearch: cancelSearch, openCitySearch: { citySearch = true }
        )
    }

    private func page<Content: View>(@ViewBuilder _ content: @escaping () -> Content) -> some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    Color.clear.frame(height: 0).id(homeTop)
                    content()
                }
                .coordinateSpace(name: homeContent)
                .padding(.bottom, Space.section)
                .motion(value: view.ready)
            }
            .refreshable { await model.reloadAll() }
            // Свій таббар не має системного «вгору» на повторний тап.
            .onReceive(NotificationCenter.default.publisher(for: .homeScrollToTop)) { _ in
                withMotion { proxy.scrollTo(homeTop, anchor: .top) }
            }
        }
    }

    @ViewBuilder private func search(_ view: HomeScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.xxl) {
            if view.searching {
                SearchResults(view: view, resultsLimit: $resultsLimit, open: open, openMap: openMap)
            } else {
                EmptyState(
                    glyph: PoruchIcons.search, title: Copy.search_hint_title,
                    message: Copy.searching_scope("\(view.searchScope)")
                ).padding(.horizontal, Space.page).padding(.top, Space.section)
            }
        }.padding(.top, Space.md)
    }

    @ViewBuilder private func afisha(_ view: HomeScreenState) -> some View {
        // Вхід у «Підбірку» — завжди перший: пуш бачить не кожен (docs/digest-screen.md, В5).
        if !view.collections.isEmpty {
            CollectionEntries(tickets: view.collections, open: openCollection)
                .padding(.horizontal, Space.page).padding(.top, 6).padding(.bottom, 14)
        }
        if !view.dayChips.isEmpty {
            FeedChipsRow(chips: view.dayChips, selected: view.daySelected) { chip in
                if chip != view.daySelected { withMotion { model.homeScreen.selectDay(chip) } }
            }
            .padding(.top, 2)
        }
        if !view.todayTickets.isEmpty { TodayTickets(tickets: view.todayTickets).padding(.top, 14) }
        if view.ready {
            if view.offline && !view.feed.isEmpty { OfflineNote().padding(.horizontal, Space.page).padding(.top, 14) }
            if let day = view.daySelected, !view.day.isEmpty {
                DayPanel(view: view, day: day, open: open, showAll: showDay).padding(.top, 14)
            }
            HomePersonalSection(
                view: view, deckDue: deckWeek != view.deckWeek, open: open,
                openRequests: openRequests, openChat: openChat,
                openMyEvents: openMyEvents, openFollows: openFollows,
                openDeck: {
                    deckWeek = view.deckWeek
                    deck = DeckCards(events: view.deck)
                }
            ).padding(.top, 30)
            HomeTripSlot(entry: view.trip, open: openTrips)
            // Одразу над «У місті»: тап по жанру тут-таки міняє порядок карток під плитками.
            if !view.genres.isEmpty {
                GenreSection(genres: view.genres, picked: view.genresPicked) { model.app.toggleInterest(category: $0) }
                    .padding(.horizontal, Space.page).padding(.top, 30)
            }
            CityGrid(view: view, open: open, showCity: showCity).padding(.top, 30)
            if view.feed.isEmpty { feedState(view).padding(.top, Space.section) }
        } else {
            PoruchLoader().frame(maxWidth: .infinity).padding(.vertical, Space.section)
        }
    }

    @ViewBuilder private func feedState(_ view: HomeScreenState) -> some View {
        if view.loading {
            PoruchLoader().frame(maxWidth: .infinity)
        } else if view.offline {
            OfflineState(message: Copy.offline_home_hint)
        } else if view.isEmpty {
            EmptyState(
                glyph: PoruchIcons.compass, title: Copy.nothing_here, message: Copy.nothing_here_hint,
                actionLabel: Copy.find_on_map, action: openMap
            )
        }
    }

    @ViewBuilder private func people(_ view: HomeScreenState) -> some View {
        if view.listedRooms > 0 || view.openRooms > 0 {
            if view.openRooms > 0 {
                PeopleCount(count: Int(view.openRooms)).padding(.horizontal, Space.page).padding(.top, 6)
            }
            VStack(spacing: 12) {
                ForEach(view.people, id: \.event.id) { entry in
                    PeopleTicket(event: entry.event) { self.open(entry.event.id, from: "home_people") }
                }
                ForEach(view.company, id: \.event.id) { entry in
                    PeopleTicket(event: entry.event, reason: Copy.company_reason(Int(entry.count))) { self.open(entry.event.id, from: "home_company") }
                }
                if view.moreRooms {
                    SecondaryButton(title: view.listedRooms == 0 ? Copy.find_on_map : Copy.home_all_count("\(view.openRooms)"), action: showPeople)
                }
                if !view.signedIn { guestLogin }
            }
            .padding(.horizontal, Space.page).padding(.top, 14)
            posts(view).padding(.top, 34)
            PeoplePanel(world: $world) { createEvent("home_people") }.padding(.top, 30)
        } else {
            posts(view).padding(.top, 6)
            PeoplePanel(world: $world) { createEvent("home_people") }.padding(.top, view.postMoods.isEmpty ? 2 : 30)
            if !view.signedIn { guestLogin.padding(.horizontal, Space.page).padding(.top, 14) }
        }
    }

    @ViewBuilder private func posts(_ view: HomeScreenState) -> some View {
        if !view.postMoods.isEmpty {
            VStack(alignment: .leading, spacing: 18) {
                PeopleCount(count: Int(view.postCount), text: Copy.home_posts_count).padding(.horizontal, Space.page)
                PostMoodGrid(tiles: view.postMoods, open: view.postMood, select: { model.homeScreen.selectPostMood($0) }) {
                    postRail(view)
                }
                .animation(reduceMotion ? nil : .snappy, value: view.postMood)
            }
            .onAppear(perform: { morePosts(view) })
        }
    }

    private func postRail(_ view: HomeScreenState) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            LazyHStack(alignment: .top, spacing: 14) {
                ForEach(Array(view.posts.enumerated()), id: \.element.id) { index, event in
                    PostFlyer(event: event, tilt: index.isMultiple(of: 2) ? -1.6 : 1.3, saved: view.isSaved(event),
                              save: { model.app.toggleSaved(id: event.id) }) { open(event.id, from: "home_post") }
                        .onAppear { if event.id == view.posts.last?.id { morePosts(view) } }
                }
            }
            .padding(.vertical, 14)
        }
        .railContentPadding(spread: 20)
        .onAppear(perform: { morePosts(view) })
        .transition(.opacity)
    }

    private func morePosts(_ view: HomeScreenState) {
        if !view.nextPosts.isEmpty { model.app.loadCards(ids: view.nextPosts) }
    }

    private var guestLogin: some View {
        Button(action: openProfile) {
            HStack(spacing: Space.sm) {
                PoruchIcon(glyph: PoruchIcons.lock, size: 16)
                Text(Copy.guest_home_slim).font(PoruchFont.label)
                Spacer(minLength: Space.sm)
                PoruchIcon(glyph: PoruchIcons.chevronRight, size: 15)
            }
            .foregroundStyle(Palette.inkSecondary)
            .padding(.horizontal, Space.xs).frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(pressedScale: 1))
    }

    private func showDay() {
        model.app.showDayOnMap(day: view.daySelected)
        openMap()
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
        .padding(.top, searchActive ? Space.md : Space.xl).padding(.bottom, searchActive ? Space.md : 0)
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
let homeContent = "home-content"

extension Notification.Name {
    /// Повторний тап «Головна», коли стос уже на корені.
    static let homeScrollToTop = Notification.Name("poruch.homeScrollToTop")
}
