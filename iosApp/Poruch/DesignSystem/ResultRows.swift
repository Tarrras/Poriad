import SwiftUI
import Shared

let resultRowInset: CGFloat = Space.lg + 56 + Space.md

/// Афіша підписана джерелом окремим рядком: атрибуція на картці обов'язкова.
struct EventResultRow: View {
    let event: Event
    var waitlisted = false
    var withCity = false
    var distance: String?
    var reason: String?
    /// Nil — рядок без власної кнопки, для `NavigationLink`: вкладена кнопка забрала б тап.
    var action: (() -> Void)?

    private var subtitle: String {
        var parts = [reason, distance, categoryName(event.category)].compactMap { $0 }
        let place = eventPlace(event, withCity: withCity)
        if !place.isEmpty { parts.append(place) }
        if let listing = event.listing, listing.isFree?.boolValue == true || listing.priceMin != nil {
            let price = listingPrice(listing)
            parts.append(price.prefix(1).lowercased() + price.dropFirst())
        } else if let price = event.gathering.flatMap(gatheringPrice) {
            parts.append(price)
        }
        return parts.joined(separator: " · ")
    }

    private var badge: (String, BadgeTone, PoruchGlyph?)? {
        if event.isCancelled { return (Copy.cancelled_short, .danger, nil) }
        if let listing = event.listing { return listingStamp(listing) }
        guard let room = event.gathering, !event.hasEnded(now: nowInstant()) else { return nil }
        if let stamp = gatherStamp(room) { return stamp }
        if room.joined { return (Copy.going, .success, PoruchIcons.check) }
        if waitlisted { return (Copy.in_queue, .accent, PoruchIcons.queue) }
        if room.isFull { return (Copy.full, .neutral, nil) }
        let seats = Int(room.seatsLeft)
        if room.isScarce { return (Copy.seats_short(seats), .accent, nil) }
        return nil
    }

    private var a11yLabel: String { [ticketA11yLabel(event, state: badge?.0), reason, distance].compactMap { $0 }.joined(separator: ", ") }

    var body: some View {
        if let action {
            Button(action: action) { row }
                .buttonStyle(PressableStyle(pressedScale: 1))
                .accessibilityElement(children: .ignore).accessibilityLabel(a11yLabel)
        } else {
            row.accessibilityElement(children: .ignore).accessibilityLabel(a11yLabel)
        }
    }

    private var row: some View {
        HStack(spacing: Space.md) {
            StubTile(event: event, size: 56)
            VStack(alignment: .leading, spacing: 2) {
                Text(event.displayTitle).font(PoruchFont.brandTitle3).kerning(-0.1).foregroundStyle(Palette.ink)
                    .multilineTextAlignment(.leading).lineLimit(2)
                Text(subtitle).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).lineLimit(1)
                if let artists = artistsLine(event) {
                    Text(artists).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).lineLimit(1)
                }
                if let listing = event.listing {
                    let source = listing.badge
                    Text(source).font(PoruchFont.overline).foregroundStyle(Palette.inkTertiary).lineLimit(1)
                }
            }
            Spacer(minLength: 0)
            if let badge { TicketStamp(text: badge.0, tone: badge.1, glyph: badge.2) }
        }
        .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
        .contentShape(Rectangle())
    }
}

/// Слова ті самі, що в Android `Components.kt`. Імена не тапаються: уся картка вже кнопка.
func artistsLine(_ event: Event) -> String? {
    let shown = event.cardArtists
    guard !shown.isEmpty else { return nil }
    let performers = shown.filter { $0.role != .host }.map(\.name).joined(separator: ", ")
    let hosts = shown.filter { $0.role == .host }.map(\.name).joined(separator: ", ")
    let line = [performers.isEmpty ? nil : performers, hosts.isEmpty ? nil : Copy.artist_line_host("\(hosts)")].compactMap { $0 }.joined(separator: " · ")
    let more = Int(event.moreArtists)
    return more > 0 ? Copy.digest_more("\(line)", "\(more)") : line
}

func artistKindLabel(_ kind: ArtistKind?) -> String? {
    switch kind {
    case .group: return Copy.artist_kind_group
    case .show: return Copy.artist_kind_show
    case .company: return Copy.artist_kind_company
    default: return nil
    }
}

struct ArtistRow: View {
    let artist: ArtistHit

    private var subtitle: String {
        let upcoming = Int(artist.upcoming)
        return [artistKindLabel(artist.kind), Copy.place_upcoming(upcoming)]
            .compactMap { $0 }.joined(separator: " · ")
    }

    var body: some View {
        NavigationLink(value: ArtistRoute(id: artist.id, name: artist.name, kind: artist.kind)) {
            HStack(spacing: Space.md) {
                PoruchIcon(glyph: PoruchIcons.person, size: 20).foregroundStyle(Palette.ink)
                    .frame(width: 40, height: 40)
                    .background(Palette.surfaceMuted, in: RoundedRectangle(cornerRadius: Corner.xs, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(artist.name).font(PoruchFont.brandTitle3).kerning(-0.1).foregroundStyle(Palette.ink).lineLimit(1)
                    Text(subtitle).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).lineLimit(1)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(pressedScale: 1))
        .accessibilityElement(children: .combine)
    }
}

struct ArtistsGroup: View {
    let artists: [ArtistHit]
    var body: some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            GroupLabel(title: Copy.search_artists_group)
            GroupedRows {
                ForEach(Array(artists.prefix(Int(DiscoveryRules.shared.ARTISTS_LIMIT)).enumerated()), id: \.element.id) { position, artist in
                    if position > 0 { Divider().overlay(Palette.hairline).padding(.leading, Space.lg + 40 + Space.md) }
                    ArtistRow(artist: artist)
                }
            }
        }
    }
}

struct PlaceRow: View {
    let place: Place
    var withCity = false
    let action: () -> Void

    private var subtitle: String {
        let address = withCity && !place.city.isEmpty && !place.address.contains(place.city)
            ? [place.city, place.address].filter { !$0.isEmpty }.joined(separator: ", ")
            : place.address
        let upcoming = Int(place.upcoming)
        return [address, Copy.place_upcoming(upcoming)]
            .filter { !$0.isEmpty }.joined(separator: " · ")
    }

    var body: some View {
        Button(action: action) {
            HStack(spacing: Space.md) {
                PoruchIcon(glyph: PoruchIcons.pin, size: 20).foregroundStyle(Palette.ink)
                    .frame(width: 40, height: 40)
                    .background(Palette.surfaceMuted, in: RoundedRectangle(cornerRadius: Corner.xs, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(place.name).font(PoruchFont.brandTitle3).kerning(-0.1).foregroundStyle(Palette.ink).lineLimit(1)
                    Text(subtitle).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        .multilineTextAlignment(.leading).lineLimit(2)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(pressedScale: 1))
        .accessibilityElement(children: .combine)
    }
}

struct PlaceCardRow: View {
    let card: PlaceCard
    var distance: String?
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: Space.md) {
                PoruchIcon(glyph: categoryGlyph(card.genre), size: 20).foregroundStyle(paintInk(card.genre))
                    .frame(width: 40, height: 40)
                    .background(paint(card.genre), in: RoundedRectangle(cornerRadius: Corner.xs, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(card.place.name).font(PoruchFont.brandTitle3).kerning(-0.1).foregroundStyle(Palette.ink).lineLimit(2)
                    Text([distance, card.kind, card.price].compactMap { $0 }.joined(separator: " · "))
                        .font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).lineLimit(2)
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(pressedScale: 1))
        .accessibilityElement(children: .combine)
    }
}

struct GroupLabel: View {
    let title: String
    var actionLabel: String?
    var action: (() -> Void)?
    var body: some View {
        HStack {
            Text(title.uppercased(with: Locale(identifier: "uk_UA"))).font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                .accessibilityAddTraits(.isHeader)
            Spacer(minLength: Space.sm)
            if let actionLabel, let action {
                Button(actionLabel, action: action).font(PoruchFont.label).foregroundStyle(Palette.ink)
            }
        }
    }
}

struct PlacesGroup: View {
    let places: [Place]
    var withCity = false
    /// Місця, куди можна прийти без події, — першими.
    var cards: [PlaceCard] = []
    var openCard: (PlaceCard) -> Void = { _ in }
    let open: (Place) -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            GroupLabel(title: Copy.search_places_group)
            GroupedRows {
                ForEach(Array(cards.enumerated()), id: \.element.id) { position, card in
                    if position > 0 { Divider().overlay(Palette.hairline).padding(.leading, Space.lg + 40 + Space.md) }
                    PlaceCardRow(card: card) { openCard(card) }
                }
                ForEach(Array(places.enumerated()), id: \.element.id) { position, place in
                    if position + cards.count > 0 { Divider().overlay(Palette.hairline).padding(.leading, Space.lg + 40 + Space.md) }
                    PlaceRow(place: place, withCity: withCity) { open(place) }
                }
            }
        }
    }
}

struct DistrictRow: View {
    let hit: DistrictHit
    /// Nil — без дзвінка.
    var following: Bool?
    var toggleFollow: () -> Void = {}
    let action: () -> Void

    private var subtitle: String {
        let upcoming = Int(hit.upcoming)
        return [upcoming > 0 ? Copy.place_upcoming(upcoming) : Copy.district_no_events,
                hit.district.formerShort.map { Copy.district_former($0) },
                hit.district.radiusKm.map { Copy.locality_radius($0) }]
            .compactMap { $0 }.joined(separator: " · ")
    }

    var body: some View {
        HStack(spacing: Space.sm) {
            row
            // Сусід рядка, а не його частина: тап по рядку й по дзвінку — окремі цілі.
            if let following {
                IconPill(
                    glyph: following ? PoruchIcons.bellActive : PoruchIcons.bell,
                    label: following ? Copy.places_unfollow_a11y(hit.district.name) : Copy.places_follow_a11y(hit.district.name),
                    selected: following, size: 40, offFill: Palette.surfaceMuted, action: toggleFollow
                )
                .padding(.trailing, Space.md)
            }
        }
    }

    private var row: some View {
        Button(action: action) {
            HStack(spacing: Space.md) {
                PoruchIcon(glyph: PoruchIcons.district, size: 20).foregroundStyle(Palette.ink)
                    .frame(width: 40, height: 40)
                    .background(Palette.surfaceMuted, in: RoundedRectangle(cornerRadius: Corner.xs, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(hit.district.name).font(PoruchFont.brandTitle3).kerning(-0.1).foregroundStyle(Palette.ink).lineLimit(1)
                    // Два рядки: на великому шрифті «раніше …» не обрізається.
                    Text(subtitle).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        .multilineTextAlignment(.leading).lineLimit(2)
                }
                Spacer(minLength: 0)
            }
            .padding(.leading, Space.lg).padding(.trailing, following == nil ? Space.lg : 0).padding(.vertical, Space.md)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(pressedScale: 1))
        .accessibilityElement(children: .combine)
    }
}

struct DistrictsGroup: View {
    let districts: [DistrictHit]
    var title = Copy.search_districts_group
    /// Nil — без дзвінків.
    var followed: Set<Int64>?
    var toggleFollow: (DistrictHit) -> Void = { _ in }
    let open: (DistrictHit) -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            GroupLabel(title: title)
            GroupedRows {
                ForEach(Array(districts.enumerated()), id: \.element.district.id) { position, hit in
                    if position > 0 { Divider().overlay(Palette.hairline).padding(.leading, Space.lg + 40 + Space.md) }
                    DistrictRow(hit: hit, following: followed.map { $0.contains(hit.district.id) }, toggleFollow: { toggleFollow(hit) }) { open(hit) }
                }
            }
        }
    }
}
