import SwiftUI
import Shared

private let tabBarInset: CGFloat = 92
private let deckGap: CGFloat = Space.md
private let sheetTopInset: CGFloat = Space.sm
private let halfListMin: CGFloat = 160
private let coastShare: CGFloat = 0.25

enum SheetDetent {
    case peek, half, full
}

private struct ListOffsetKey: PreferenceKey {
    static var defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) { value = nextValue() }
}

private extension View {
    /// iOS 18+: від самої прокрутки — GeometryReader у фоні вмісту там не оновлюється й застрягав на нулі.
    /// iOS 17: preference `ListOffsetKey`, який вміст має виставити сам у просторі "sheetList".
    @ViewBuilder
    func listOffset(_ offset: Binding<CGFloat>) -> some View {
        if #available(iOS 18, *) {
            onScrollGeometryChange(for: CGFloat.self) { $0.contentOffset.y + $0.contentInsets.top } action: { _, new in
                offset.wrappedValue = new
            }
        } else {
            coordinateSpace(name: "sheetList")
                .onPreferenceChange(ListOffsetKey.self) { offset.wrappedValue = $0 }
        }
    }
}

/// Міняється щокадру, тож поза `@State` кореня: читає лише `SheetFrame`, решта екрана не перемальовується.
final class SheetDrag: ObservableObject {
    @Published var value: CGFloat = 0
    /// Без `@Published`: потрібна лише жесту.
    var listOffset: CGFloat = 0
}

private struct SheetFrame<Content: View>: View {
    @ObservedObject var drag: SheetDrag
    let detent: SheetDetent
    let heights: (SheetDetent) -> CGFloat
    @Binding var expanded: Bool
    @ViewBuilder let content: Content

    private var height: CGFloat { min(max(heights(detent) - drag.value, heights(.peek)), heights(.full)) }

    var body: some View {
        content
            .frame(height: height, alignment: .top)
            .onChange(of: height, initial: true) { _, height in
                let now = height > heights(.peek) + Space.section
                if now != expanded { expanded = now }
            }
    }
}

struct DiscoverySheet: View {
    let detent: SheetDetent
    /// Корінь не спостерігає навмисно: кадр жесту перемальовує лише `SheetFrame`.
    let drag: SheetDrag
    @Binding var expanded: Bool
    let screen: CGSize
    let centerToken: Int
    let open: (SheetDetent) -> Void
    /// (id події, `morphSource` квитка, з якого виростають деталі).
    let openDetail: (String, String?) -> Void
    let recenter: () -> Void
    let locate: () -> Void
    let askAuth: () -> Void
    let resetFilters: () -> Void
    let createEvent: (String) -> Void
    let openPlaces: () -> Void
    let locating: Bool
    let toggleNear: () -> Void
    var pitched = false
    var toggle3D: () -> Void = {}
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    private var explore: ExploreScreenModel { model.exploreScreen }
    private var view: ExploreScreenState { explore.state }
    /// Зсув пальця, коли протягування перейшло від списку до шторки. `nil` — список гортається сам.
    @State private var listDrag: CGFloat?
    /// VoiceOver не тягне шторку жестом: з ним список гортається й у половинному положенні.
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver
    private var listEntries: [EventIndexEntry] { view.listEntries }
    /// Може бути менше за `listEntries`: решту список просить сам.
    private var shownEvents: [Event] { view.deckEvents }
    private var deckEvents: [Event] { view.deckEvents }

    var body: some View {
        SheetFrame(drag: drag, detent: detent, heights: height(of:), expanded: $expanded) {
            VStack(spacing: 0) {
                handle
                if !expanded {
                    // Порожньо — лише коли порожній сам список: картки району чи категорії часто ще їдуть.
                    if deckEvents.isEmpty {
                        if !view.loading && listEntries.isEmpty { quietCard(compact: true).padding(.horizontal, Space.page) }
                    } else {
                        EventDeck(
                            events: deckEvents, selectedID: view.selectedId, savedIDs: explore.savedIDs,
                            select: { model.app.selectEvent(id: $0) },
                            open: { openEvent($0, from: "map_card") },
                            toggleSaved: { model.app.toggleSaved(id: $0) }
                        )
                        // Нова карусель на новий запит, а не `scrollTo(first)`: `scrollPosition` тримається за id картки, і видача,
                        // що приїжджає слідом, ставила карусель знову посередині. `LazyHStack` перебудовує лише 2–3 видимі картки.
                        .id("\(centerToken)/\(view.queries)/\(view.nearMe)")
                        .padding(.top, deckGap)
                    }
                } else {
                    list
                }
                Spacer(minLength: 0)
            }
            .padding(.bottom, tabBarInset)
        }
        .background {
            // Прозорий фон ловив би дотики замість мапи.
            if expanded {
                RoundedRectangle(cornerRadius: Corner.xl, style: .continuous)
                    .fill(Palette.canvas)
                    .lifted(Elevation.overlay)
                    .ignoresSafeArea(edges: .bottom)
            }
        }
        .motion(Motion.spring, value: detent)
    }

    private func height(of detent: SheetDetent) -> CGFloat {
        switch detent {
        case .peek: return peekHeight
        // Не нижче порога списку: на SE з великим шрифтом 55 % екрана були нижчі за поріг. Не вміщається — половина й є повна.
        case .half: return min(max(screen.height * 0.55, peekHeight + Space.section + halfListMin), height(of: .full))
        case .full: return max(screen.height - sheetTopInset, peekHeight)
        }
    }

    @ScaledMetric(relativeTo: .body) private var cardHeight = mapCardHeight
    private var peekHeight: CGFloat { 44 + deckGap + Space.sm + scaledMapCardHeight(cardHeight) + tabBarInset }

    private var handle: some View {
        // Один контейнер на всі положення, жест на ньому: дві гілки `if` перебудовували
        // подання під час жесту, і протягування вмирало на півдорозі.
        VStack(spacing: Space.sm) {
            Capsule().fill(Palette.inkTertiary)
                .frame(width: 36, height: expanded ? 4 : 0)
                .opacity(expanded ? 1 : 0)
                .padding(.top, expanded ? Space.sm : 0)
            if expanded {
                ListHeader(detent: detent, open: open, askAuth: askAuth, locating: locating, toggleNear: toggleNear)
                    .contentShape(Rectangle())
                    .gesture(dragGesture)
            } else {
                PeekHeader(recenter: recenter, locate: locate, openList: { open(.half) }, askAuth: askAuth, pitched: pitched, toggle3D: toggle3D)
            }
        }
        .padding(.horizontal, Space.page)
        .contentShape(Rectangle())
        .gesture(dragGesture)
    }

    private var dragGesture: some Gesture {
        // Екранні координати: у власних шапка їде разом зі шторкою, і відліки тремтять.
        DragGesture(minimumDistance: 2, coordinateSpace: .global)
            .onChanged { value in drag.value = value.translation.height }
            .onEnded { value in
                settle(translation: value.translation.height, predicted: value.predictedEndTranslation.height)
            }
    }

    private var list: some View {
        VStack(spacing: 0) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: Space.xs) {
                    ForEach(categories, id: \.0) { entry in
                        CategoryTile(category: entry.0, selected: view.category == entry.0, counted: true,
                                     count: view.countOf(category: entry.0)?.intValue) {
                            explore.toggleCategory(entry.0)
                        }
                    }
                }
            }
            .railContentPadding()
            .fixedSize(horizontal: false, vertical: true)
            if shownEvents.isEmpty && view.districts.isEmpty && view.places.isEmpty && view.foundCards.isEmpty && view.artists.isEmpty {
                if view.loading || !listEntries.isEmpty {
                    PoruchLoader().frame(maxWidth: .infinity).padding(.vertical, Space.section)
                } else {
                    quietCard(compact: false).padding(Space.page)
                }
                Spacer(minLength: 0)
            } else {
                ScrollView {
                    SheetRows(open: { openEvent($0, from: "map_row") }, focusPlace: focusPlace, openCard: openCard, selectDistrict: { explore.selectDistrict($0) }, loadMore: loadMore(reaching:))
                }
                .listOffset(Binding(get: { drag.listOffset }, set: { drag.listOffset = $0 }))
                .morphScrollable()
                // Вимкнення під час жесту скасовує прокрутку UIKit, і шторка їде замість гумового краю.
                .scrollDisabled(!voiceOver && (detent != .full || listDrag != nil))
                // Нижче повної жест має перебити натискання картки, інакше протягування відкривало її.
                .highPriorityGesture(listDragGesture, including: detent == .full ? .subviews : .all)
                .simultaneousGesture(listDragGesture, including: detent == .full ? .all : .subviews)
            }
        }
    }

    @ViewBuilder private func quietCard(compact: Bool) -> some View {
        if view.offline && !compact {
            OfflineState(message: Copy.offline_map_hint)
        } else if view.outage && !compact {
            OutageState { model.app.refresh() }
        } else {
            QuietCard(resetFilters: resetFilters, createEvent: createEvent, openPlaces: openPlaces)
        }
    }

    private func openEvent(_ id: String, from: String) {
        model.app.selectEvent(id: id, from: "map")
        openDetail(id, "\(from)/\(id)")
    }

    private func focusPlace(_ place: Place) {
        open(.peek)
        explore.focusPlace(place)
    }

    private func openCard(_ card: PlaceCard) {
        open(.peek)
        explore.openCard(card.id, from: "search")
    }

    private var listDragGesture: some Gesture {
        DragGesture(minimumDistance: 8, coordinateSpace: .global)
            .onChanged { value in
                let dy = value.translation.height
                if listDrag == nil {
                    // Після сідання на згорнуту список зникає, а жест ще шле оновлення.
                    guard detent != .peek else { return }
                    guard detent != .full || (drag.listOffset <= 0.5 && dy > 0) else { return }
                    listDrag = dy
                }
                guard let origin = listDrag else { return }
                let shift = dy - origin
                // Нижче порога список зникає разом із жестом, тож сідаємо на згорнуту звідси.
                if height(of: detent) - shift <= height(of: .peek) + Space.section {
                    listDrag = nil
                    open(.peek)
                    return
                }
                drag.value = shift
            }
            .onEnded { value in
                guard let origin = listDrag else { return }
                listDrag = nil
                settle(translation: value.translation.height - origin, predicted: value.predictedEndTranslation.height - origin)
            }
    }

    private func settle(translation: CGFloat, predicted: CGFloat) {
        let released = height(of: detent) - translation
        let target = released - (predicted - translation) * coastShare
        let nearest = [SheetDetent.peek, .half, .full]
            .min { abs(height(of: $0) - target) < abs(height(of: $1) - target) } ?? .peek
        // Нове положення і скидання зсуву в одному оновленні, інакше стрибок.
        open(nearest)
    }

    private func loadMore(reaching position: Int) {
        guard shownEvents.count < listEntries.count else { return }
        guard position >= shownEvents.count - cardPrefetchAhead else { return }
        explore.loadHead(shownEvents.count + cardPage)
    }
}

private struct PeekHeader: View {
    let recenter: () -> Void
    let locate: () -> Void
    let openList: () -> Void
    let askAuth: () -> Void
    let pitched: Bool
    let toggle3D: () -> Void
    @Environment(\.appModel) private var appModel
    private var view: ExploreScreenState { appModel!.exploreScreen.state }

    var body: some View {
        HStack(spacing: Space.sm) {
            Button(action: toggle3D) {
                Text(verbatim: "3D")
                    .font(PoruchFont.ticket(15, .caption))
                    .foregroundStyle(pitched ? Palette.canvas : Palette.ink)
                    .frame(width: 40, height: 40)
                    .background(pitched ? Palette.ink : Palette.surface, in: Circle())
                    .tapTarget()
            }
            .buttonStyle(PressableStyle())
            .accessibilityLabel(Copy.map_3d)
            .accessibilityAddTraits(pitched ? [.isButton, .isSelected] : .isButton)
            IconPill(glyph: PoruchIcons.recenter, label: Copy.recenter, size: 40, action: recenter)
            IconPill(glyph: PoruchIcons.myLocation, label: Copy.nearby, size: 40, action: locate)
            Spacer(minLength: 0)
            // Не `Button`: кнопка забирає дотик, і протягнути шторку за неї не виходить.
            HStack(spacing: Space.sm) {
                if view.loading { ProgressView().controlSize(.mini) }
                else if view.offline {
                    PoruchIcon(glyph: PoruchIcons.wifiOff, size: 15).foregroundStyle(Palette.accent)
                }
                if view.nearMe { PoruchIcon(glyph: PoruchIcons.myLocation, size: 15).foregroundStyle(Palette.inkSecondary) }
                // На великому шрифті чи зі «Стежити» лишається число; повний текст VoiceOver чує з підпису кнопки.
                ViewThatFits(in: .horizontal) {
                    Text(countLabel(view)).lineLimit(1)
                    Text(view.loading ? countLabel(view) : view.offline ? Copy.offline_count("\(view.listCount)") : view.outage ? "—" : "\(view.listCount)")
                        .lineLimit(1).minimumScaleFactor(0.75)
                }
                .font(PoruchFont.label).foregroundStyle(Palette.ink)
                PoruchIcon(glyph: PoruchIcons.chevronUp, size: 14).foregroundStyle(Palette.inkSecondary)
            }
            .padding(.horizontal, Space.lg).frame(minHeight: 40)
            .cardSurface(radius: Corner.pill, elevation: Elevation.raised)
            // Пігулка 40, а ціль — 44, як у решти кнопок.
            .tapTarget()
            .onTapGesture { openList() }
            .accessibilityElement(children: .combine)
            .accessibilityLabel(Copy.a11y_show_list(view.nearMe ? "\(countLabel(view)), \(Copy.nearer_me)" : countLabel(view)))
            .accessibilityAddTraits(.isButton)
            .accessibilityAction { openList() }
            .coachTarget(.sheet)
            if view.stackFocused {
                StackFollowButton(iconOnly: true, askAuth: askAuth)
                ClearStackButton(size: 40)
            }
        }
        .frame(height: 44)
    }
}

private struct ListHeader: View {
    let detent: SheetDetent
    let open: (SheetDetent) -> Void
    let askAuth: () -> Void
    let locating: Bool
    let toggleNear: () -> Void
    @Environment(\.appModel) private var appModel
    private var view: ExploreScreenState { appModel!.exploreScreen.state }

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Space.sm) {
            VStack(alignment: .leading, spacing: 2) {
                Text(view.stackPlace?.name ?? countLabel(view)).font(PoruchFont.brandTitle2).kerning(-0.2).foregroundStyle(Palette.ink).lineLimit(2)
                    .accessibilityAddTraits(.isHeader)
                    // VoiceOver не тягне шторку: висоту він міняє діями на заголовку.
                    .accessibilityAction(named: detent == .full ? Copy.a11y_sheet_half : Copy.a11y_sheet_full) {
                        open(detent == .full ? .half : .full)
                    }
                Text(view.stackPlace != nil ? countLabel(view) : areaLabel(view)).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).lineLimit(2)
                if view.stackPlace != nil { StackFollowButton(iconOnly: false, askAuth: askAuth).padding(.top, Space.sm) }
                if !view.stackFocused {
                    Chip(label: Copy.nearer_me, glyph: PoruchIcons.myLocation, selected: view.nearMe || locating, action: toggleNear)
                        .padding(.top, Space.sm)
                }
            }
            Spacer(minLength: Space.sm)
            if view.stackFocused { ClearStackButton(size: 48) }
            IconPill(glyph: PoruchIcons.chevronDown, label: Copy.show_map) { open(.peek) }
        }
        .padding(.bottom, Space.md)
    }
}

private struct ClearStackButton: View {
    let size: CGFloat
    @Environment(\.appModel) private var appModel

    var body: some View {
        IconPill(glyph: PoruchIcons.close, label: Copy.show_all_events, size: size) {
            appModel!.exploreScreen.clearStack()
        }
    }
}

private struct StackFollowButton: View {
    let iconOnly: Bool
    let askAuth: () -> Void
    @Environment(\.appModel) private var appModel
    private var explore: ExploreScreenModel { appModel!.exploreScreen }

    var body: some View {
        if let place = explore.state.stackPlace {
            FollowPill(following: explore.state.stackFollowing, iconOnly: iconOnly) {
                if !explore.toggleFollowStack() { askAuth() }
            }
            // Дзвінок без підпису: VoiceOver має чути, за чим стежити. Стан — трейтом «вибрано», а не назвою:
            // «Не стежити» разом із «вибрано» суперечили одне одному.
            .accessibilityLabel(Copy.a11y_follow_name(place.name))
            .accessibilityAddTraits(explore.state.stackFollowing ? .isSelected : [])
        }
    }
}

private struct SheetRows: View {
    let open: (String) -> Void
    let focusPlace: (Place) -> Void
    let openCard: (PlaceCard) -> Void
    let selectDistrict: (DistrictHit) -> Void
    let loadMore: (Int) -> Void
    @Environment(\.appModel) private var appModel
    private var explore: ExploreScreenModel { appModel!.exploreScreen }
    private var view: ExploreScreenState { explore.state }

    var body: some View {
        LazyVStack(spacing: Space.sm) {
            let localities = view.districts.filter { $0.district.isLocality }
            let adminDistricts = view.districts.filter { !$0.district.isLocality }
            if !adminDistricts.isEmpty {
                DistrictsGroup(districts: adminDistricts) { selectDistrict($0) }.padding(.bottom, Space.md)
            }
            if !localities.isEmpty {
                DistrictsGroup(districts: localities, title: Copy.search_localities_group) { selectDistrict($0) }.padding(.bottom, Space.md)
            }
            if !view.places.isEmpty || !view.foundCards.isEmpty {
                PlacesGroup(places: view.places, cards: view.foundCards, openCard: openCard) { focusPlace($0) }.padding(.bottom, Space.md)
            }
            if !view.artists.isEmpty { ArtistsGroup(artists: view.artists).padding(.bottom, Space.md) }
            ForEach(Array(view.deckEvents.enumerated()), id: \.element.id) { position, event in
                EventResultRow(event: event, waitlisted: explore.waitlistedIDs.contains(event.id), distance: distanceLabel(view.kmFromMe(event: event), within: Int(view.nearWithinKm))) {
                    open(event.id)
                }
                .cardSurface()
                .morphSource("map_row/\(event.id)")
                .onAppear { loadMore(position) }
            }
            if view.deckEvents.count < view.listEntries.count {
                ProgressView().frame(maxWidth: .infinity).padding(.vertical, Space.lg)
            }
        }
        .padding(.horizontal, Space.page).padding(.top, Space.md).padding(.bottom, Space.section)
        .background {
            // Запасний вимір для iOS 17; на 18+ його не читають.
            GeometryReader { proxy in
                Color.clear.preference(key: ListOffsetKey.self, value: -proxy.frame(in: .named("sheetList")).minY)
            }
        }
    }
}

private struct QuietCard: View {
    let resetFilters: () -> Void
    let createEvent: (String) -> Void
    let openPlaces: () -> Void
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    private var view: ExploreScreenState { model.exploreScreen.state }
    private var places: Int { view.districts.isEmpty ? Int(view.placesInstead) : 0 }

    var body: some View {
        let query = view.searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        VStack(alignment: .leading, spacing: Space.xs) {
            HStack(alignment: .firstTextBaseline, spacing: Space.sm) {
                if view.offline || view.outage {
                    PoruchIcon(glyph: view.offline ? PoruchIcons.wifiOff : PoruchIcons.alert, size: 18).foregroundStyle(Palette.accent)
                }
                Text(title).font(PoruchFont.brandTitle3).kerning(-0.1).foregroundStyle(Palette.ink)
                Spacer(minLength: Space.sm)
                if view.offline {
                    EmptyView()
                } else if view.outage {
                    quietAction(Copy.outage_retry) { model.app.refresh() }
                } else if places > 0 {
                    quietAction(Copy.place_cards_show, action: openPlaces)
                } else if !query.isEmpty, let hit = view.districts.first {
                    quietAction(hit.district.isLocality ? Copy.show_locality : Copy.show_district) { model.exploreScreen.selectDistrict(hit) }
                } else if !query.isEmpty {
                    quietAction(Copy.clear_search) { model.app.setSearchText(query: "") }
                } else if view.activeFilters > 0 {
                    quietAction(Copy.reset_filters_action, action: resetFilters)
                } else if view.district != nil {
                    quietAction(Copy.whole_city) { model.exploreScreen.showWholeCity() }
                } else {
                    quietAction(Copy.create) { createEvent("map") }
                }
            }
            Text(hint(query))
                .font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
        .frame(maxWidth: .infinity, alignment: .leading).cardSurface()
    }

    private var title: String {
        if view.offline { return Copy.offline_title }
        if view.outage { return Copy.outage_title }
        return places > 0 ? Copy.place_cards_no_events : Copy.nothing_here
    }

    private func hint(_ query: String) -> String {
        if view.offline { return Copy.offline_map_hint }
        if view.outage { return Copy.outage_hint }
        if places > 0 { return Copy.place_cards_instead(places) }
        if !query.isEmpty, let hit = view.districts.first { return Copy.nothing_for_query_district(query, hit.district.name) }
        if !query.isEmpty { return Copy.nothing_for_query(query) }
        if view.stackFocused { return Copy.nothing_here_stack }
        if let district = view.district, view.activeFilters == 0 {
            return district.isLocality ? Copy.nothing_near_locality(district.name) : Copy.nothing_in_district(district.locative)
        }
        return Copy.nothing_here_hint
    }

    private func quietAction(_ title: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(PoruchFont.button).foregroundStyle(Palette.ink)
        }
        .tapTarget()
    }
}

/// Лічильник шторки: з індексу, а не з `totalFound` чи завантажених карток.
private func countLabel(_ view: ExploreScreenState) -> String {
    if view.loading { return Copy.searching }
    if view.outage { return Copy.outage_title }
    let count = view.stackFocused ? Copy.events_here("\(view.listCount)") : Copy.events_found("\(view.listCount)")
    return view.offline ? Copy.offline_count(count) : count
}

/// `km` 0 — у межах похибки положення; nil — «Ближче до мене» вимкнено.
func distanceLabel(_ km: KotlinInt?, within: Int) -> String? {
    guard let km = km?.intValue else { return nil }
    return km == 0 ? Copy.distance_within("\(within)") : Copy.distance_km("\(km)")
}

private func areaLabel(_ view: ExploreScreenState) -> String {
    if view.stackFocused { return Copy.area_stack }
    if let district = view.district, !view.customArea {
        return district.isLocality ? Copy.area_locality(district.name, district.radiusKm ?? "") : Copy.area_district(district.locative)
    }
    return view.customArea ? Copy.area_custom : Copy.area_city("\(view.cityName)")
}
