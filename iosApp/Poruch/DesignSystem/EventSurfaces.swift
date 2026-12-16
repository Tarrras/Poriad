import SwiftUI
import Shared

struct EventThumbnail: View {
    let event: Event
    var glyphSize: CGFloat = 24
    /// Найбільша сторона показу в pt: `CachedImage` зменшує зображення ще при розпакуванні.
    var maxDimension: CGFloat = 200
    /// Велика рамка `scaledToFill`: `maxDimension` — найкоротша сторона. Див. `CachedImage.fill`.
    var fill = false
    var body: some View {
        ZStack {
            categoryGradient(event.category)
            PoruchIcon(glyph: categoryGlyph(event.category), size: glyphSize)
                .foregroundStyle(categoryInk(event.category))
        }
        // Фото в накладці, а не в стосі: `scaledToFill` повідомляє розмір заповнення й розпирав сторінку ширше за екран.
        .overlay {
            if let source = event.imageUrl, let url = URL(string: source), url.scheme == "https" {
                CachedImage(url: url, maxDimension: maxDimension, fill: fill)
                    .overlay(
                        LinearGradient(
                            colors: [.black.opacity(0.28), .clear, .black.opacity(0.12)],
                            startPoint: .top, endPoint: .bottom
                        )
                    )
                    // `clipped` ріже лише малюнок: фото в `scaledToFill` поза карткою ловило дотики над сусідами.
                    .allowsHitTesting(false)
            }
        }
        .clipped()
        .decorative()
    }
}

func eventState(_ event: Event, waitlisted: Bool = false) -> (String, BadgeTone, PoruchGlyph?)? {
    if event.isCancelled { return (Copy.cancelled_short, .danger, nil) }
    if let listing = event.listing { return listingStamp(listing) }
    guard let room = event.gathering else { return nil }
    if event.hasEnded(now: nowInstant()) { return nil }
    if let stamp = gatherStamp(room) { return stamp }
    if room.joined { return (Copy.going, .success, PoruchIcons.check) }
    if room.awaitingApproval { return (room.payOnline ? Copy.stamp_pay : Copy.request_pending, .accent, PoruchIcons.queue) }
    if waitlisted { return (Copy.in_queue, .accent, PoruchIcons.queue) }
    if room.isFull { return (Copy.full, .neutral, nil) }
    if room.isScarce { return (Copy.seats_left_short("\(room.seatsLeft)"), .accent, nil) }
    return nil
}

/// «Збираємо M/N» першим: поки поріг не взято, «Ви йдете» ще не обіцянка (docs/gathering.md).
func gatherStamp(_ room: Gathering) -> (String, BadgeTone, PoruchGlyph?)? {
    guard room.isGathering, let goal = room.goal else { return nil }
    let text = room.gatheredSoFar.map { Copy.gather_card("\($0)", "\(goal.min)") } ?? Copy.gather_card_empty("\(goal.min)")
    return (text, .accent, nil)
}

/// Скасовану афішу бере `eventState`.
func listingStamp(_ listing: Listing) -> (String, BadgeTone, PoruchGlyph?)? {
    switch listing.state {
    case .postponed: return (Copy.state_postponed, .danger, nil)
    case .unknown: return (Copy.state_unknown, .neutral, nil)
    default: return listing.isMoved ? (Copy.state_moved, .accent, nil) : nil
    }
}

func communityBadge(_ event: Event) -> (String, BadgeTone, PoruchGlyph?)? {
    event.gathering == nil ? nil : (Copy.from_people, .neutral, PoruchIcons.social)
}

/// Афіша завжди підписана джерелом.
func eventBadge(_ event: Event, waitlisted: Bool = false) -> (String, BadgeTone, PoruchGlyph?)? {
    if let state = eventState(event, waitlisted: waitlisted) { return state }
    guard let listing = event.listing else { return nil }
    return (listing.badge, .neutral, nil)
}

struct EventMeta: View {
    let event: Event
    var short = false
    var body: some View {
        if let room = event.gathering {
            MetaLine(
                glyph: PoruchIcons.social,
                text: short ? Copy.attendees_short("\(room.attendeeCount)", "\(room.capacity)") : Copy.attendees("\(room.attendeeCount)", "\(room.capacity)")
            )
        } else if let listing = event.listing {
            MetaLine(glyph: PoruchIcons.ticket, text: listingPrice(listing))
        }
    }
}

struct EventDescriptor: View {
    let event: Event
    var withCity = false
    /// Категорія лише крапкою; жанр лишається в підписі для VoiceOver.
    var placeFirst = false
    private var place: String { eventPlace(event, withCity: withCity) }
    @Environment(\.dynamicTypeSize) private var typeSize
    var body: some View {
        if placeFirst {
            row.accessibilityElement(children: .ignore)
                .accessibilityLabel([categoryName(event.category), place].filter { !$0.isEmpty }.joined(separator: ", "))
        } else {
            row
        }
    }
    private var row: some View {
        HStack(alignment: typeSize.isAccessibilitySize ? .firstTextBaseline : .center, spacing: Space.sm) {
            CategoryDot(category: event.category)
            if placeFirst {
                Text(place.isEmpty ? categoryName(event.category) : place)
                    .font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
            } else if typeSize.isAccessibilitySize {
                // Одним текстом: двома в ряд на великому шрифті жанр і заклад обрізались.
                (Text(categoryName(event.category)).font(PoruchFont.descriptor).foregroundStyle(categoryInk(event.category))
                    + Text(place.isEmpty ? "" : " · " + place).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary))
                    .lineLimit(3)
            } else {
                Text(categoryName(event.category))
                    .font(PoruchFont.descriptor).foregroundStyle(categoryInk(event.category)).lineLimit(1)
                Text(place.isEmpty ? "" : "· " + place)
                    .font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).lineLimit(1)
            }
        }
    }
}

func eventPlace(_ event: Event, withCity: Bool) -> String {
    let place = event.placeLabel
    guard withCity, !event.city.isEmpty, place != event.city, !place.hasPrefix(event.city + ",") else { return place }
    return place.isEmpty ? event.city : "\(event.city), \(place)"
}

struct SaveButton: View {
    let saved: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            PoruchIcon(glyph: saved ? PoruchIcons.bookmarkFilled : PoruchIcons.bookmark, size: 20)
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(saved ? Palette.ink : Palette.inkSecondary)
                .frame(width: 34, height: 34)
                .background(Palette.surface, in: Circle())
                .overlay(Circle().strokeBorder(Palette.hairline, lineWidth: 1))
                .shadow(color: .black.opacity(0.22), radius: 6, y: 2)
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
        .accessibilityLabel(saved ? Copy.unsave : Copy.save)
    }
}

struct EventCard: View {
    let event: Event
    var saved: Bool = false
    var waitlisted: Bool = false
    var withCity = false
    var onSave: (() -> Void)?
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Ticket(stubColor: ticketStub(event), punched: event.hasEnded(now: nowInstant())) {
                VStack(alignment: .leading, spacing: 0) {
                    if event.hasCover {
                        EventThumbnail(event: event, maxDimension: 420)
                            .frame(height: 180).frame(maxWidth: .infinity).clipped()
                            .overlay(alignment: .topLeading) {
                                if let badge = eventBadge(event, waitlisted: waitlisted) {
                                    TicketStamp(text: badge.0, tone: badge.1, glyph: badge.2, onFill: true).padding(Space.md)
                                }
                            }
                    }
                    VStack(alignment: .leading, spacing: Space.sm) {
                        if !event.hasCover, let badge = eventBadge(event, waitlisted: waitlisted) {
                            TicketStamp(text: badge.0, tone: badge.1, glyph: badge.2)
                        }
                        Text(event.displayTitle).font(PoruchFont.brandTitle3).foregroundStyle(Palette.ink)
                            .multilineTextAlignment(.leading).lineLimit(2)
                        EventDescriptor(event: event, withCity: withCity)
                        if let artists = artistsLine(event) { MetaLine(glyph: PoruchIcons.person, text: artists) }
                        if event.gathering == nil { EventMeta(event: event) }
                    }.padding(Space.lg).frame(maxWidth: .infinity, alignment: .leading)
                }
            } stub: {
                VStack(spacing: 0) {
                    if let onSave { SaveButton(saved: saved, action: onSave).padding(.top, Space.sm) }
                    Spacer(minLength: Space.md)
                    StubTime(event: event)
                    Spacer(minLength: Space.md)
                }
            }
        }
        .buttonStyle(PressableStyle())
        .ticketAccessibility(event, state: eventBadge(event, waitlisted: waitlisted)?.0, saved: saved, onSave: onSave)
    }
}

struct CountBadge: View {
    let count: Int
    var body: some View {
        Text("\(min(count, 99))").font(PoruchFont.overline).foregroundStyle(Palette.onBrand)
            .padding(.horizontal, 5).padding(.vertical, 1)
            // `accentText`, а не `accent`: білий дрібний текст на `accent` давав лише 3,75:1.
            .background(Palette.accentText, in: Capsule())
            .accessibilityHidden(true)
    }
}

struct EventRow: View {
    let event: Event
    var unread: Int = 0
    var waitlisted = false
    var note: String? = nil
    var chevron = true
    var status: (String, BadgeTone, PoruchGlyph?)? = nil
    var body: some View {
        HStack(spacing: Space.md) {
            StubTile(event: event)
            VStack(alignment: .leading, spacing: Space.xs) {
                Text(event.displayTitle).font(PoruchFont.brandTitle3).foregroundStyle(Palette.ink)
                    .multilineTextAlignment(.leading).lineLimit(2)
                if let note { Text(note).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).lineLimit(1) }
                else {
                    if let badge = status ?? eventState(event, waitlisted: waitlisted) {
                        TicketStamp(text: badge.0, tone: badge.1, glyph: badge.2).padding(.top, 2)
                    }
                    if let moved = movedLine(event) {
                        moved.font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).lineLimit(1).minimumScaleFactor(0.8)
                    }
                    EventDescriptor(event: event)
                    if let listing = event.listing, !listing.isWithdrawn {
                        Text(listing.badge).font(PoruchFont.overline)
                            .foregroundStyle(Palette.inkTertiary).lineLimit(1)
                    }
                }
            }
            Spacer(minLength: 0)
            if unread > 0 { CountBadge(count: unread) }
            if chevron {
                PoruchIcon(glyph: PoruchIcons.chevronRight, size: 15).foregroundStyle(Palette.inkTertiary)
            }
        }
        .padding(.vertical, Space.md)
        .contentShape(Rectangle())
        .accessibilityElement(children: .ignore).accessibilityLabel(ticketA11yLabel(event, state: note ?? (status ?? eventBadge(event, waitlisted: waitlisted))?.0))
        .accessibilityValue(unread > 0 ? Copy.unread_messages_a11y("\(unread)") : "")
    }
}

let mapCardHeight: CGFloat = 112

/// Росте з Dynamic Type, але не більше ніж у 1.6 раза.
func scaledMapCardHeight(_ scaled: CGFloat) -> CGFloat { min(max(scaled, mapCardHeight), mapCardHeight * 1.6) }

/// Квиток каруселі мапи з превʼю: кремове обличчя, корінець ліворуч з часом і відліком.
struct EventMapCard: View {
    @ScaledMetric(relativeTo: .body) private var cardHeight = mapCardHeight
    let event: Event
    var focused: Bool = false
    var saved: Bool = false
    var onSave: (() -> Void)?
    var elevation = Elevation.raised
    let action: () -> Void

    private var tag: String {
        if let room = event.gathering, !room.organizerName.isEmpty { return "\(Copy.from_people) · \(room.organizerName)" }
        return categoryName(event.category)
    }

    var body: some View {
        let parts = stubParts(event, medium: true)
        Button(action: action) {
            StubTicket(paint: ticketStub(event), stub: 86, radius: 18) {
                VStack(spacing: 6) {
                    Text(parts.big).font(PoruchFont.figure(30, .title)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6)
                    if countdownLine(event) != nil {
                        CountdownChip(event: event, withinDays: CountdownCompanion.shared.TICKET_DAYS)
                    } else {
                        Text(parts.small).font(PoruchFont.ticket(12, .caption)).kerning(0.5).lineLimit(2)
                            .multilineTextAlignment(.center).minimumScaleFactor(0.7)
                    }
                }
                .foregroundStyle(ticketStubInk(event))
                .padding(.horizontal, 4)
                .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
            } content: {
                VStack(alignment: .leading, spacing: 5) {
                    Text(tag.uppercased()).font(PoruchFont.ticket(12, .caption)).kerning(1)
                        .foregroundStyle(Palette.paperInkSoft).lineLimit(1)
                    Text(event.displayTitle).font(PoruchFont.ticket(20, .headline)).foregroundStyle(Palette.paperInk)
                        .multilineTextAlignment(.leading).lineLimit(2)
                    if let badge = eventState(event) {
                        TicketStamp(text: badge.0, tone: badge.1, glyph: badge.2)
                    } else {
                        Text(eventPlace(event, withCity: false)).font(PoruchFont.caption.weight(.medium))
                            .foregroundStyle(Palette.paperInkSoft).lineLimit(1)
                    }
                }
                .padding(.horizontal, 14)
            }
            .frame(height: scaledMapCardHeight(cardHeight))
            .shadow(color: elevation == Elevation.flat ? .clear : Palette.shadowFloat, radius: 10, y: 8)
        }
        .buttonStyle(PressableStyle())
        .ticketAccessibility(event, state: [eventState(event)?.0, countdownLine(event)].compactMap { $0 }.joined(separator: ", "), saved: saved, onSave: onSave)
        .accessibilityAddTraits(focused ? .isSelected : [])
    }
}

/// VoiceOver: одне речення в незмінному порядку; жанр словом, бо колір корінця не озвучується.
func ticketA11yLabel(_ event: Event, state: String? = nil) -> String {
    var parts = [event.displayTitle, hostLine(event) ?? "", categoryName(event.category), eventPlace(event, withCity: false), eventDate(event)]
    if let room = event.gathering, !event.hasEnded(now: nowInstant()) {
        parts.append(Copy.attendees("\(room.attendeeCount)", "\(room.capacity)"))
    }
    if let state { parts.append(state) }
    return parts.filter { !$0.isEmpty }.joined(separator: ", ")
}

extension View {
    /// Для VoiceOver — одна кнопка; «Зберегти» — дія ротора, а не окрема зупинка.
    func ticketAccessibility(_ event: Event, state: String? = nil, saved: Bool = false, onSave: (() -> Void)? = nil) -> some View {
        accessibilityElement(children: .ignore)
            .accessibilityLabel(ticketA11yLabel(event, state: state))
            .accessibilityAddTraits(.isButton)
            .accessibilityActions {
                if let onSave { Button(saved ? Copy.unsave : Copy.save, action: onSave) }
            }
    }
}

func hostLine(_ event: Event) -> String? {
    guard let room = event.gathering, !room.organizerName.isEmpty else { return nil }
    return Copy.hosted_by(room.organizerName)
}

struct HostLine: View {
    let event: Event
    /// Росте з підписом (Dynamic Type), інакше літера упиралась у коло.
    @ScaledMetric(relativeTo: .footnote) private var avatar: CGFloat = 20
    @Environment(\.dynamicTypeSize) private var typeSize
    var body: some View {
        if let line = hostLine(event), let room = event.gathering {
            HStack(spacing: 6) {
                Avatar(name: room.organizerName, url: nil, size: min(avatar, 36))
                Text(line).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).lineLimit(typeSize.isAccessibilitySize ? 2 : 1)
            }
        }
    }
}

struct ReasonLine: View {
    let text: String
    let glyph: PoruchGlyph
    @Environment(\.dynamicTypeSize) private var typeSize
    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Space.xs) {
            PoruchIcon(glyph: glyph, size: 12)
            Text(text).font(PoruchFont.caption).lineLimit(typeSize.isAccessibilitySize ? nil : 1)
                .fixedSize(horizontal: false, vertical: typeSize.isAccessibilitySize)
        }
        .foregroundStyle(Palette.inkTertiary)
    }
}
