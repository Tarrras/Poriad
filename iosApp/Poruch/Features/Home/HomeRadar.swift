import SwiftUI
import Shared

func radarLine(_ row: ArtistRadar) -> String {
    if let next = row.next, let date = parseEventDate(next.startsAt) {
        return formatter(zone: next.timeZone, "EE d.MM").string(from: date) + " · " + next.displayTitle
    }
    let elsewhere = RadarRules.shared.elsewhere(row: row)
    if !elsewhere.isEmpty {
        let cities = elsewhere.map { city in
            parseEventDate(city.startsAt).map { city.city + "\u{00A0}" + formatter(zone: TripRules.shared.zoneId, "d.MM").string(from: $0) } ?? city.city
        }
        return Copy.radar_elsewhere(cities.joined(separator: ", "))
    }
    return Copy.radar_quiet
}

struct RadarPickerSheet: View {
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    @Environment(\.dismiss) private var dismiss
    @State private var picked: [String: PopularArtist] = [:]

    private var artists: [PopularArtist]? { model.root.popularArtists }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.lg) {
                VStack(alignment: .leading, spacing: Space.xs) {
                    Text(Copy.radar_ask_title).font(PoruchFont.brandTitle1).kerning(-0.4).foregroundStyle(Palette.ink)
                    Text(Copy.radar_picker_hint).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                PopularArtistChips(picked: $picked, dates: true)
            }
            .padding(.horizontal, Space.page).padding(.top, Space.xl).padding(.bottom, Space.section)
        }
        .scrollDismissesKeyboard(.interactively)
        .safeAreaInset(edge: .bottom) {
            if !picked.isEmpty {
                PrimaryButton(title: Copy.radar_picker_follow("\(picked.count)"), glyph: PoruchIcons.bell) { follow() }
                    .padding(.horizontal, Space.page).padding(.vertical, Space.md)
                    .background(Palette.canvas)
            }
        }
        .background(Palette.canvas)
        .presentationDragIndicator(.visible)
        .task { model.app.loadPopularArtists(everywhere: false) }
        .onDisappear {
            model.app.radarPickerClosed(shown: Int32(artists?.count ?? 0), picked: Int32(picked.count), from: "picker")
        }
    }

    private func follow() {
        model.app.followArtists(picked: Array(picked.values), from: "picker")
        dismiss()
    }
}

/// [dates] — найближча дата в місті; в онбордингу список по країні, тож там false.
struct PopularArtistChips: View {
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    @Binding var picked: [String: PopularArtist]
    let dates: Bool
    var limit: Int? = nil
    /// Онбординг: чипи з аватаркою й дзвіночком, як у превʼю.
    var avatars = false
    @State private var query = ""

    private var searching: Bool { query.trimmingCharacters(in: .whitespaces).count >= Int(DiscoveryRules.shared.MIN_ARTIST_QUERY) }

    /// Обрані пошуком — першими, інакше вони зникали б зі списку, лишаючись у «Стежити за N».
    private var shown: [PopularArtist]? {
        if searching { return model.root.artistMatches }
        guard let popular = model.root.popularArtists else { return nil }
        let head = limit.map { Array(popular.prefix($0)) } ?? popular
        let ids = Set(head.map(\.artistId))
        return picked.values.filter { !ids.contains($0.artistId) }.sorted { $0.name < $1.name } + head
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            SearchField(text: $query, placeholder: Copy.radar_search, label: Copy.radar_search)
                .autocorrectionDisabled()
                .onChange(of: query) { _, text in model.app.searchArtists(text: text) }
            if let shown {
                if shown.isEmpty {
                    Text(searching ? Copy.radar_search_empty(query.trimmingCharacters(in: .whitespaces)) : Copy.radar_picker_empty)
                        .font(PoruchFont.bodyText).foregroundStyle(Palette.inkSecondary)
                } else {
                    FlowLayout(spacing: Space.sm) { ForEach(shown, id: \.artistId) { chip($0) } }
                }
            } else {
                ProgressView().tint(Palette.ink).frame(maxWidth: .infinity).padding(.top, Space.xl)
            }
        }
    }

    @ViewBuilder private func chip(_ artist: PopularArtist) -> some View {
        let followed = model.root.followedArtists.contains(artist.artistId)
        let date = dates && !avatars ? artist.firstAt.flatMap(parseEventDate).map { formatter(zone: "Europe/Kyiv", "d.MM").string(from: $0) } : nil
        FollowChip(
            name: artist.name, avatar: avatars ? Faces.shared.paint(id: artist.artistId) : nil, date: date,
            on: followed || picked[artist.artistId] != nil
        ) {
            picked[artist.artistId] = picked[artist.artistId] == nil ? artist : nil
        }
        .disabled(followed)
    }
}
