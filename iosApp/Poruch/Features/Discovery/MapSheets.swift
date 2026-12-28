import SwiftUI
import Shared

struct FiltersView: View {
    /// Подій нема, а місця є: кнопка веде до них, щойно шторка закриється.
    let openPlaces: () -> Void
    /// Без підписки на весь `AppModel`: шторка стежить лише за `ExploreScreenState`, як і мапа.
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    @Environment(\.dismiss) var dismiss
    private var explore: ExploreScreenState { model.exploreScreen.state }

    var body: some View {
        VStack(spacing: 0) {
            header
            ScrollView {
                VStack(alignment: .leading, spacing: Space.xl) {
                    section(Copy.date) {
                        FlowLayout(spacing: Space.sm) {
                            ForEach(dateFilterKeys, id: \.self) { key in
                                Chip(label: dateLabel(key), selected: explore.dateFilter == key) {
                                    model.app.setDateFilter(filter: explore.dateFilter == key ? DateFilter.any : key)
                                }
                            }
                        }
                    }
                    section(Copy.categories) {
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 76), spacing: Space.sm)], spacing: Space.md) {
                            ForEach(categories, id: \.0) { entry in
                                CategoryTile(category: entry.0, selected: explore.category == entry.0, counted: true,
                                             count: explore.countOf(category: entry.0)?.intValue) {
                                    model.exploreScreen.toggleCategory(entry.0)
                                }
                            }
                        }
                    }
                    Toggle(isOn: Binding(get: { explore.onlyAvailable }, set: { model.app.setOnlyAvailable(available: $0) })) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(Copy.home_with_whom).font(PoruchFont.bodyText).foregroundStyle(Palette.ink)
                            Text(Copy.from_people_hint).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        }
                    }.tint(Palette.settingsOn)
                }
                .padding(.horizontal, Space.page)
                .padding(.vertical, Space.lg)
            }
            actions
        }
        .background(Palette.canvas)
    }

    private var header: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(Copy.filters).font(PoruchFont.brandTitle2).kerning(-0.2).foregroundStyle(Palette.ink)
                .accessibilityAddTraits(.isHeader)
            Spacer(minLength: Space.sm)
            // Лише коли є що скидати, як на Android; ціль 44, а не висота рядка тексту.
            if explore.activeFilters > 0 {
                Button(Copy.reset_filters) { reset() }
                    .font(PoruchFont.label).foregroundStyle(Palette.inkSecondary)
                    .tapTarget()
            }
        }
        .frame(minHeight: 44)
        .padding(.horizontal, Space.page)
        .padding(.top, Space.lg)
    }

    private func reset() {
        if explore.dateFilter != DateFilter.any { model.app.setDateFilter(filter: DateFilter.any) }
        if explore.category != nil { model.app.setCategory(category: nil) }
        if explore.onlyAvailable { model.app.setOnlyAvailable(available: false) }
    }

    private var actions: some View {
        // Під час пошуку кнопка каже «Шукаємо…», але закриває: після кожного тапу у «Фільтрах» вона на мить глухла.
        PrimaryButton(title: resultTitle) {
            if explore.placesInstead > 0 { openPlaces() }
            dismiss()
        }
            .frame(maxWidth: .infinity)
            .padding(Space.page)
            .background(Palette.surface.ignoresSafeArea(edges: .bottom))
            .overlay(alignment: .top) { Rectangle().fill(Palette.hairline).frame(height: 1) }
    }

    private var resultTitle: String {
        if explore.loading { return Copy.searching }
        if explore.outage { return Copy.outage_title }
        if explore.placesInstead > 0 { return Copy.place_cards_show_count("\(explore.placesInstead)") }
        let count = Int(explore.listCount)
        let title = count == 0 ? Copy.show_nothing : Copy.show_events(count)
        return explore.offline ? Copy.offline_count(title) : title
    }

    @ViewBuilder private func section<Content: View>(
        _ title: String, @ViewBuilder content: () -> Content
    ) -> some View {
        VStack(alignment: .leading, spacing: Space.md) {
            SectionHeader(title: title)
            content()
        }
    }
}

struct FlexibleChips: View {
    /// (ключ, підпис, категорія для крапки або nil).
    let items: [(String, String, EventCategory?)]
    let isSelected: (String) -> Bool
    let action: (String) -> Void
    var body: some View {
        FlowLayout(spacing: Space.sm) {
            ForEach(items, id: \.0) { item in
                Chip(label: item.1, dot: item.2, selected: isSelected(item.0)) { action(item.0) }
            }
        }
    }
}

struct FlowLayout: Layout {
    var spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let frames = arrange(subviews, width: proposal.width ?? .infinity)
        return CGSize(width: frames.map(\.maxX).max() ?? 0, height: frames.map(\.maxY).max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (subview, frame) in zip(subviews, arrange(subviews, width: bounds.width)) {
            subview.place(at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY), proposal: ProposedViewSize(frame.size))
        }
    }

    private func arrange(_ subviews: Subviews, width: CGFloat) -> [CGRect] {
        var frames: [CGRect] = []
        var x: CGFloat = 0, y: CGFloat = 0, row: CGFloat = 0
        for subview in subviews {
            var size = subview.sizeThatFits(.unspecified)
            // Чип, довший за рядок, переноситься в межах ширини: інакше розпирав контейнер, і екран деталей ширшав за дисплей.
            if size.width > width {
                size = subview.sizeThatFits(ProposedViewSize(width: width, height: nil))
                size.width = min(size.width, width)
            }
            if x > 0 && x + size.width > width { x = 0; y += row + spacing; row = 0 }
            frames.append(CGRect(origin: CGPoint(x: x, y: y), size: size))
            x += size.width + spacing
            row = max(row, size.height)
        }
        return frames
    }
}

struct CitySearchView: View {
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    @Environment(\.dismiss) var dismiss
    @State private var query = ""

    private var covered: [HomeLocation] { HomeLocation.companion.covered }

    private func open(_ city: CityResult) {
        model.app.selectCity(city: city)
        model.app.dismissEvent()
        dismiss()
    }

    var body: some View {
        NavigationStack {
            List {
                if query.isEmpty {
                    Section(Copy.cities_with_events) {
                        ForEach(covered, id: \.city) { place in
                            Button {
                                open(CityResult(name: place.city, latitude: place.latitude, longitude: place.longitude))
                            } label: {
                                HStack(spacing: Space.md) {
                                    PoruchIcon(glyph: PoruchIcons.pin, size: 18).foregroundStyle(Palette.brand)
                                    Text(place.city).font(PoruchFont.bodyText).foregroundStyle(Palette.ink)
                                }
                            }
                        }
                    }
                } else {
                    ForEach(model.exploreScreen.state.cities, id: \.name) { city in
                        Button { open(city) } label: {
                            HStack(spacing: Space.md) {
                                PoruchIcon(glyph: PoruchIcons.pin, size: 18).foregroundStyle(Palette.brand)
                                Text(city.name).font(PoruchFont.bodyText).foregroundStyle(Palette.ink)
                            }
                        }
                    }
                }
            }
            .listStyle(.plain)
            .searchable(text: $query, prompt: Text(Copy.city_search_prompt))
            // Без автофокуса: `searchFocused` з iOS 18, мінімум проєкту — 17.
            .onSettled(query, after: .milliseconds(220)) { model.app.searchCity(query: $0) }
            .navigationTitle(Copy.find_city)
            .toolbar { Button(Copy.apply) { dismiss() } }
        }
    }
}

/// `from: "places"` («Мої місця»): тап по рядку теж стежить — мапи за шторкою там нема.
struct DistrictsView: View {
    var from = "map"
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    @Environment(\.dismiss) var dismiss
    private var explore: ExploreScreenState { model.exploreScreen.state }
    private var followed: Set<Int64> { model.root.followedDistricts }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 2) {
                Text(Copy.search_districts_group).font(PoruchFont.brandTitle2).kerning(-0.2).foregroundStyle(Palette.ink)
                    .accessibilityAddTraits(.isHeader)
                Text(explore.cityName).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
            }
            .padding(.horizontal, Space.page)
            .padding(.top, Space.lg)
            .padding(.bottom, Space.md)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.lg) {
                    GroupedRows {
                        ForEach(Array(explore.cityDistricts.enumerated()), id: \.element.district.id) { position, hit in
                            if position > 0 { Divider().overlay(Palette.hairline).padding(.leading, Space.lg + 40 + Space.md) }
                            DistrictRow(hit: hit, following: followed.contains(hit.district.id), toggleFollow: { follow(hit) }) { pick(hit) }
                        }
                    }
                    if !explore.cityLocalities.isEmpty {
                        DistrictsGroup(
                            districts: explore.cityLocalities, title: Copy.search_localities_group,
                            followed: followed, toggleFollow: follow
                        ) { pick($0) }
                    }
                }
                .padding(.horizontal, Space.page)
                .padding(.bottom, Space.lg)
            }
        }
        .background(Palette.canvas)
    }

    private func pick(_ hit: DistrictHit) {
        if from == "places" { return follow(hit) }
        model.exploreScreen.pickDistrict(hit)
        dismiss()
    }

    private func follow(_ hit: DistrictHit) { model.app.toggleDistrictZone(district: hit.district, from: from) }
}
