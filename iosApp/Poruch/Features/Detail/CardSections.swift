import SwiftUI
import Shared

/// Шторки картки події: на екрані — лише те, що вирішує «йти чи ні», решта тут.
enum CardSheet: String, Identifiable {
    case about, place, people, dates, tickets
    var id: String { rawValue }
}

extension EventDetailView {
    /// Тіло картки гостя: речення «що це», одна кнопка поруч із «Детальніше», місце з компанією і рейка.
    func cardSections(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            if view.canRate { RateEventSection(event: event, mine: view.myRating) }
            if let pending = view.pendingMeet, let parent = view.companionOf { meetDecision(event, parent, pending, view) }
            if let goal = view.gather, let room = view.room { gatherBlock(event, goal, room, view) }
            VStack(alignment: .leading, spacing: 10) {
                cardLead(event, view).padding(.horizontal, Space.xs)
                if view.room != nil { cardTiles(event, view) } else {
                    if view.companyOnCard {
                        Button { sheet = .people } label: { CompanyPanel(event: event, view: view) }
                            .buttonStyle(PressableStyle()).coachTarget(.companion, cornerRadius: 20)
                    }
                    cardPlaceBlock(event, view)
                }
            }
            if let code = event.activePromo(now: nowInstant()) {
                PromoTicket(event: event, code: code) { model.app.promoCopied(eventId: event.id) }.id(event.id)
            }
            if !view.myTickets.isEmpty, !(view.guestBar is DetailBarOwnTicket) { yourTickets(view.myTickets) }
            if let rail = view.similar {
                similarRail(rail, genre: event.category, instead: event.isCalledOff).padding(.top, 18)
            }
            cardFooter(event, view)
        }
    }

    // MARK: - Речення й одна дія

    private func cardLead(_ event: Event, _ view: DetailScreenState) -> some View {
        let notice = view.listing?.stateHint(event)
        return VStack(alignment: .leading, spacing: Space.sm) {
            if let room = view.room, room.hasAgeLimit || room.approvalRequired { restrictions(room) }
            if let parent = view.companionOf { cardParent(parent) }
            if let lead = notice ?? view.lead {
                Text(lead).font(lead.count > 140 ? PoruchFont.brandTitle3 : PoruchFont.brandTitle2)
                    .foregroundStyle(Palette.ink).fixedSize(horizontal: false, vertical: true)
            }
            if notice == nil, let snippet = view.snippet {
                Text(snippet).font(.system(.callout, weight: .medium)).foregroundStyle(Palette.inkSecondary).lineLimit(2)
            }
            if let report = view.listing?.sellerReport {
                Text(report.reported == .postponed ? Copy.seller_reported_postponed(report.sourceName) : Copy.seller_reported_cancelled(report.sourceName))
                    .font(PoruchFont.bodyText).foregroundStyle(Palette.ink).fixedSize(horizontal: false, vertical: true)
            }
            let layout = typeSize.isAccessibilitySize
                ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.xs)) : AnyLayout(HStackLayout(spacing: Space.md))
            layout {
                Button { sheet = .about } label: {
                    HStack(spacing: 3) {
                        Text(Copy.deck_more).font(.system(.subheadline, weight: .semibold))
                        PoruchIcon(glyph: PoruchIcons.chevronRight, size: 15)
                    }
                    .foregroundStyle(Palette.inkSecondary).tapTarget()
                }
                .buttonStyle(PressableStyle())
                .accessibilityLabel(Copy.about_event)
                if !typeSize.isAccessibilitySize { Spacer(minLength: 0) }
                cardAction(view).padding(.trailing, -Space.xs)
            }
        }
    }

    private func cardParent(_ parent: CompanionParent) -> some View {
        NavigationLink(value: EventRoute(id: parent.id)) {
            HStack(spacing: Space.sm) {
                PoruchIcon(glyph: PoruchIcons.social, size: 18)
                Text(Copy.companion_parent(TitleRules.shared.display(title: parent.title))).font(PoruchFont.cardName)
                    .multilineTextAlignment(.leading).lineLimit(2)
                PoruchIcon(glyph: PoruchIcons.chevronRight, size: 15).foregroundStyle(Palette.inkTertiary)
            }
            .foregroundStyle(Palette.ink).tapTarget()
        }
        .buttonStyle(PressableStyle())
    }

    /// Організатору — запитати, артисту — стежити. Нема ні того, ні того — праворуч порожньо.
    @ViewBuilder private func cardAction(_ view: DetailScreenState) -> some View {
        if view.canAsk {
            let mine = view.myQuestion
            let label = CardChip(glyph: PoruchIcons.chat, title: mine == nil ? Copy.ask_organizer : Copy.ask_organizer_mine, badge: Int(mine?.unread ?? 0))
            if view.signedIn, let me = view.userId {
                NavigationLink(value: ChatRoute(id: view.event?.id ?? "", thread: me, fromDetail: true)) { label }.buttonStyle(PressableStyle())
            } else {
                Button { auth = .general } label: { label }.buttonStyle(PressableStyle())
            }
        } else if let main = view.mainArtist {
            Button { follow(main, from: "card") } label: {
                CardChip(
                    glyph: main.following ? PoruchIcons.check : PoruchIcons.bell,
                    title: main.following ? Copy.following : view.mainArtistTitled ? Copy.card_follow : Copy.a11y_follow_name(main.artist.name)
                )
            }
            .buttonStyle(PressableStyle())
            .accessibilityLabel(main.following ? Copy.a11y_unfollow_name(main.artist.name) : Copy.a11y_follow_name(main.artist.name))
            .accessibilityAddTraits(main.following ? .isSelected : [])
            .sensoryFeedback(.selection, trigger: main.following)
        }
    }

    func follow(_ row: LineupFollow, from: String) {
        guard !row.following else {
            return model.app.setFollowing(kind: .artist, targetId: row.artist.id, name: row.artist.name, following: false)
        }
        model.app.followArtist(artistId: row.artist.id, name: row.artist.name, from: from)
        AccessibilityNotification.Announcement(Copy.radar_hint).post()
        followToast += 1
    }

    // MARK: - Де й з ким

    private func placeTitle(_ event: Event, _ view: DetailScreenState) -> String {
        event.addressLocked ? event.city : view.street ?? event.placeLabel
    }

    /// Укриття й метро поруч; без даних міста — саме місто чи коли відкриється адреса.
    private func placeNotes(_ event: Event, _ view: DetailScreenState) -> [String] {
        if event.addressLocked { return [addressText(event)] }
        let near = [view.nearestShelter.map { Copy.card_shelter("\($0.distanceMeters)") }, view.nearestMetro.map { Copy.card_metro("\($0.distanceMeters)") }]
            .compactMap { $0 }
        return near.isEmpty ? [event.city] : near
    }

    /// Шпилька вища за пів мініатюри, тож знімок більший униз на `drop`. Туди ж ховається підпис мапи: цілим він — у шторці.
    private func cardMap(_ event: Event, drop: CGFloat) -> some View {
        EventMapSnapshot(latitude: event.latitude, longitude: event.longitude, category: event.category)
            .padding(.bottom, -drop).clipped()
            .allowsHitTesting(false).accessibilityHidden(true)
    }

    private func placeText(_ event: Event, _ view: DetailScreenState, size: CGFloat = 21) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(placeTitle(event, view)).font(PoruchFont.ticket(size, .title3)).lineLimit(typeSize.isAccessibilitySize ? 4 : 2)
                .foregroundStyle(Palette.ink)
            Text(placeNotes(event, view)[0]).font(PoruchFont.caption)
                .foregroundStyle(Palette.inkSecondary)
        }
        .multilineTextAlignment(.leading)
        .fixedSize(horizontal: false, vertical: true)
    }

    private func cardPlaceBlock(_ event: Event, _ view: DetailScreenState) -> some View {
        Button { sheet = .place } label: {
            placeText(event, view, size: 19)
                .padding(.leading, Space.lg).padding(.vertical, 10).padding(.trailing, event.addressLocked ? Space.lg : 126)
                .frame(maxWidth: .infinity, minHeight: 66, alignment: .leading)
                .background(Palette.surface)
                .overlay(alignment: .trailing) { if !event.addressLocked { cardMap(event, drop: 44).frame(width: 118) } }
                .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
                .overlay { RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(Palette.edge) }
                .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
        .accessibilityElement(children: .combine)
    }

    private func cardTiles(_ event: Event, _ view: DetailScreenState) -> some View {
        let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(spacing: Space.md)) : AnyLayout(HStackLayout(spacing: Space.md))
        return layout {
            CardTile(action: { sheet = .place }) {
                placeText(event, view)
            } bottom: {
                if !event.addressLocked { cardMap(event, drop: 46).frame(height: 62).padding(.horizontal, -Space.lg).padding(.bottom, -14) }
            }
            CardTile(action: { sheet = .people }) { whoText(view) } bottom: { whoPicture(event, view) }
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    @ViewBuilder private func whoText(_ view: DetailScreenState) -> some View {
        if let room = view.room {
            let free = Int(room.seatsLeft)
            VStack(alignment: .leading, spacing: 5) {
                Text(room.capacity > 0 ? Copy.detail_seats_line("\(room.attendeeCount)", "\(room.capacity)") : room.organizerName)
                    .font(PoruchFont.ticket(21, .title3)).foregroundStyle(Palette.ink).lineLimit(typeSize.isAccessibilitySize ? 4 : 2)
                Text(room.capacity <= 0 ? Copy.organizer_short : free > 0 ? Copy.detail_seats_free(free) : Copy.detail_seats_queue_next)
                    .font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).lineLimit(2)
            }
            .multilineTextAlignment(.leading)
            .fixedSize(horizontal: false, vertical: true)
        }
    }

    @ViewBuilder private func whoPicture(_ event: Event, _ view: DetailScreenState) -> some View {
        if !view.attendees.isEmpty {
            HStack(spacing: -10) {
                ForEach(view.attendees.prefix(3), id: \.userId) { person in
                    Avatar(name: person.name, url: person.avatarUrl, size: 46, paintId: person.userId)
                        .overlay { Circle().stroke(Palette.surface, lineWidth: 3) }
                }
            }
            .accessibilityHidden(true)
        } else if let seats = view.tileSeats {
            SeatDots(layout: seats, category: event.category, style: .small, mine: nil)
        } else if let room = view.room {
            Avatar(name: room.organizerName, url: view.organizerAvatar, size: 46, paintId: room.organizerId).accessibilityHidden(true)
        }
    }

    // MARK: - Низ

    private func cardFooter(_ event: Event, _ view: DetailScreenState) -> some View {
        HStack(spacing: Space.lg) {
            if event.organizerId != nil {
                Button { if view.signedIn { blocking = true } else { auth = .general } } label: {
                    Text(Copy.block_user).multilineTextAlignment(.leading).tapTarget()
                }
            } else if let listing = view.listing {
                Text([listing.badge, view.checked.map(checkedText)].compactMap { $0 }.joined(separator: "\n"))
            }
            Spacer(minLength: 0)
            Button { if view.signedIn { reporting = .event } else { auth = .general } } label: { Text(Copy.chat_report).tapTarget() }
        }
        .font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
    }

    /// Наступний крок — після закриття шторки: два переходи разом SwiftUI губить.
    func leaveSheet(_ next: @escaping () -> Void) {
        guard sheet != nil else { return next() }
        afterSheet = next
        sheet = nil
    }

    var followedToast: some View {
        Text(Copy.radar_hint)
            .font(PoruchFont.bodyText.weight(.semibold)).foregroundStyle(Palette.onBrand)
            .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Palette.ink, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .floating()
            .padding(.horizontal, Space.md)
            .transition(.move(edge: .bottom).combined(with: .opacity))
            .accessibilityHidden(true)
    }
}

/// «З ким піти» — головне після «коли», тож плашка кольору жанру, а адреса під нею тихіша. Та сама на картці й у
/// «Про подію».
struct CompanyPanel: View {
    let event: Event
    let view: DetailScreenState
    @Environment(\.dynamicTypeSize) private var typeSize

    private var count: Int { Int(view.companyCount) }
    private var mine: Bool { view.companyTeaser?.mine == true }
    private var note: String? {
        if count > 0 { return mine ? Copy.card_company_me_too : nil }
        return mine ? Copy.company_searching_note : Copy.card_company_note
    }

    var body: some View {
        let print = paintInk(event.category)
        let picture = count == 0 && !typeSize.isAccessibilitySize
        HStack(spacing: Space.md) {
            if picture { MiniTickets(kind: .pair, genres: [event.category], side: 88, print: print).frame(width: 86, height: 64) }
            VStack(alignment: .leading, spacing: 5) {
                Text(count > 0 ? Copy.company_reason(count) : mine ? Copy.company_searching : Copy.home_with_whom)
                    .font(PoruchFont.ticket(28, .title2))
                if let note { Text(note).font(.system(.subheadline, weight: .semibold)) }
                if count > 0 { faces.padding(.top, Space.xs) }
            }
            .multilineTextAlignment(.leading)
            .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
            PoruchIcon(glyph: PoruchIcons.arrowRight, size: 20).foregroundStyle(Palette.paper).frame(width: 44, height: 44)
                .background(Palette.paperInk, in: RoundedRectangle(cornerRadius: Corner.sm, style: .continuous))
        }
        .foregroundStyle(print)
        .padding(.leading, picture ? 10 : 18).padding(.trailing, 14).padding(.vertical, 14).frame(minHeight: 92)
        .background(categoryStub(event.category), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .accessibilityElement(children: .combine)
    }

    private var faces: some View {
        HStack(spacing: -9) {
            if !view.companyPeople.isEmpty {
                ForEach(view.companyPeople.prefix(3), id: \.userId) { person in
                    ring(Avatar(name: person.name, url: person.avatarUrl, size: 42, paintId: person.userId))
                }
            } else {
                // Обличчя бачать лише ті, хто теж шукає (`company_privacy`), тож решті — кола без імен.
                ForEach(0..<min(count, 3), id: \.self) { _ in
                    ring(Circle().fill(Palette.paper).frame(width: 42, height: 42)
                        .overlay { PoruchIcon(glyph: PoruchIcons.person, size: 20).foregroundStyle(Palette.paperInk) })
                }
            }
        }
        .accessibilityHidden(true)
    }

    private func ring(_ face: some View) -> some View {
        face.overlay { Circle().stroke(categoryStub(event.category), lineWidth: 3) }
    }
}

/// Кнопка поруч із «Детальніше».
struct CardChip: View {
    let glyph: PoruchGlyph
    let title: String
    var badge = 0
    /// Перемикач на білому рядку шторки: контур, а ввімкнений — чорнило. nil — біла кнопка на полотні картки.
    var on: Bool?
    var body: some View {
        HStack(spacing: Space.sm) {
            PoruchIcon(glyph: glyph, size: 19)
            Text(title).font(PoruchFont.ticket(17, .headline)).lineLimit(1)
            if badge > 0 { CountBadge(count: badge) }
        }
        .foregroundStyle(on == true ? Palette.canvas : Palette.ink)
        .padding(.leading, 13).padding(.trailing, Space.lg).frame(minHeight: 44)
        .background(on == true ? Palette.ink : Palette.surface, in: RoundedRectangle(cornerRadius: Corner.md, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: Corner.md, style: .continuous)
                .strokeBorder(on == nil ? Palette.edge : Palette.ink, lineWidth: on == nil ? 1 : 2)
        }
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
    }
}

private struct CardTile<Top: View, Bottom: View>: View {
    let action: () -> Void
    @ViewBuilder var top: Top
    @ViewBuilder var bottom: Bottom
    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 0) {
                top
                Spacer(minLength: 10)
                bottom
            }
            .padding(.horizontal, Space.lg).padding(.vertical, 14)
            .frame(maxWidth: .infinity, minHeight: 134, maxHeight: .infinity, alignment: .topLeading)
            .background(Palette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
            .overlay { RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(Palette.edge) }
        }
        .buttonStyle(PressableStyle())
        .accessibilityElement(children: .combine)
    }
}
