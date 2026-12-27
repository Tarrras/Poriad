import SwiftUI
import Shared

/// Шторки картки події: на екрані — лише те, що вирішує «йти чи ні», решта тут.
enum CardSheet: String, Identifiable {
    case about, place, people, dates, tickets
    var id: String { rawValue }
}

extension EventDetailView {
    /// Тіло картки гостя: початок опису, тихий список «з ким, де, що ще» і рейка.
    func cardSections(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            if view.canRate { RateEventSection(event: event, mine: view.myRating) }
            if let pending = view.pendingMeet, let parent = view.companionOf { meetDecision(event, parent, pending, view) }
            if let goal = view.gather, let room = view.room { gatherBlock(event, goal, room, view) }
            VStack(alignment: .leading, spacing: 0) {
                cardLead(event, view).padding(.horizontal, Space.xs)
                CardRows {
                    if view.room != nil { roomRow(view) } else if view.companyOnCard {
                        CompanyRow(view: view) { sheet = .people }.coachTarget(.companion, cornerRadius: 20)
                    }
                    CardRow(glyph: PoruchIcons.pin, title: event.addressLocked ? event.city : view.street ?? event.placeLabel,
                            subtitle: placeNote(event, view), action: { sheet = .place }, end: { RowArrow() })
                    cardAction(view)
                }
                .environment(\.cardCategory, event.category)
            }
            if let code = event.activePromo(now: nowInstant()) {
                PromoTicket(event: event, code: code) { model.app.promoCopied(eventId: event.id) }.id(event.id)
            }
            if !view.myTickets.isEmpty, !(view.guestBar is DetailBarOwnTicket) {
                YourTickets(tickets: view.myTickets) { model.root.shownTicket = TicketRoute(id: $0) }
            }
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
            // Коли першим іде повідомлення про стан, речення про подію лишається поруч, а не зникає.
            let lead = notice ?? view.lead
            let rest = notice == nil ? view.snippet ?? "" : [view.lead, view.snippet].compactMap { $0 }.joined(separator: " ")
            let text = !rest.isEmpty ? rest : view.lead == nil ? Copy.card_no_about : nil
            VStack(alignment: .leading, spacing: 6) {
                if let lead {
                    Text(lead).font(.system(.body, weight: .semibold)).lineSpacing(2).foregroundStyle(Palette.ink)
                        .fixedSize(horizontal: false, vertical: true)
                }
                if let text {
                    Text(text).font(.system(.callout)).lineSpacing(2).foregroundStyle(Palette.inkSecondary).lineLimit(lead == nil ? 5 : 3)
                }
            }
            if let report = view.listing?.sellerReport {
                Text(report.reported == .postponed ? Copy.seller_reported_postponed(report.sourceName) : Copy.seller_reported_cancelled(report.sourceName))
                    .font(PoruchFont.bodyText).foregroundStyle(Palette.ink).fixedSize(horizontal: false, vertical: true)
            }
            Button { sheet = .about } label: {
                HStack(spacing: 3) {
                    Text(Copy.deck_more).font(.system(.subheadline, weight: .semibold))
                    PoruchIcon(glyph: PoruchIcons.chevronRight, size: 15)
                }
                .foregroundStyle(Palette.ink).tapTarget()
            }
            .buttonStyle(PressableStyle())
            .accessibilityLabel(Copy.about_event)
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

    /// Організатору — запитати, артисту — стежити. Нема ні того, ні того — рядка нема.
    @ViewBuilder private func cardAction(_ view: DetailScreenState) -> some View {
        if view.canAsk {
            let mine = view.myQuestion
            let label = CardRowLabel(glyph: PoruchIcons.chat, title: mine == nil ? Copy.ask_organizer : Copy.ask_organizer_mine) {
                if let unread = mine?.unread, unread > 0 { CountBadge(count: Int(unread)) }
                RowArrow()
            }
            if view.signedIn, let me = view.userId {
                NavigationLink(value: ChatRoute(id: view.event?.id ?? "", thread: me, fromDetail: true)) { label }.buttonStyle(PressableStyle(pressedScale: 1))
            } else {
                Button { auth = .general } label: { label }.buttonStyle(PressableStyle(pressedScale: 1))
            }
        } else if let main = view.mainArtist {
            CardRow(
                glyph: main.following ? PoruchIcons.check : PoruchIcons.bell,
                title: main.following ? Copy.following : view.mainArtistTitled ? Copy.card_follow : Copy.a11y_follow_name(main.artist.name),
                action: { follow(main, from: "card") }
            )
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

    /// Укриття чи метро поруч; без даних міста — саме місто чи коли відкриється адреса.
    private func placeNote(_ event: Event, _ view: DetailScreenState) -> String {
        if event.addressLocked { return addressText(event) }
        return view.nearestShelter.map { Copy.card_shelter("\($0.distanceMeters)") }
            ?? view.nearestMetro.map { Copy.card_metro("\($0.distanceMeters)") } ?? event.city
    }

    /// Зустріч: скільки місць зайнято й хто вже йде.
    @ViewBuilder private func roomRow(_ view: DetailScreenState) -> some View {
        if let room = view.room {
            let free = Int(room.seatsLeft)
            CardRow(
                glyph: PoruchIcons.social,
                title: room.capacity > 0 ? Copy.detail_seats_line("\(room.attendeeCount)", "\(room.capacity)") : room.organizerName,
                subtitle: room.capacity <= 0 ? Copy.organizer_short : free > 0 ? Copy.detail_seats_free(free) : Copy.detail_seats_queue_next,
                action: { sheet = .people }
            ) {
                RowFaces(people: view.attendees.map { ($0.userId, $0.name, $0.avatarUrl) })
                RowArrow()
            }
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

/// «З ким піти» — рядок над адресою: компанія важливіша, але не кричить. Той самий на картці й у «Про подію».
struct CompanyRow: View {
    let view: DetailScreenState
    let action: () -> Void

    var body: some View {
        let count = Int(view.companyCount), mine = view.companyTeaser?.mine == true
        CardRow(
            glyph: PoruchIcons.social,
            title: count > 0 ? Copy.company_reason(count) : mine ? Copy.company_searching : Copy.home_with_whom,
            subtitle: count > 0 ? (mine ? Copy.card_company_me_too : nil) : mine ? Copy.company_searching_note : Copy.card_company_note,
            action: action
        ) {
            // Обличчя бачать лише ті, хто теж шукає (`company_privacy`), тож решті — кола без імен.
            RowFaces(people: view.companyPeople.map { ($0.userId, $0.name, $0.avatarUrl) }, blank: count)
            RowArrow()
        }
    }
}

struct RowArrow: View {
    var body: some View { PoruchIcon(glyph: PoruchIcons.chevronRight, size: 18).foregroundStyle(Palette.inkSecondary) }
}

/// Без людей — `blank` кіл без імен.
private struct RowFaces: View {
    let people: [(id: String, name: String, url: String?)]
    var blank = 0
    var body: some View {
        if !people.isEmpty || blank > 0 {
            HStack(spacing: -8) {
                if people.isEmpty {
                    ForEach(0..<min(blank, 3), id: \.self) { _ in
                        ring(Circle().fill(Palette.surfaceMuted).frame(width: 32, height: 32)
                            .overlay { PoruchIcon(glyph: PoruchIcons.person, size: 17).foregroundStyle(Palette.ink) })
                    }
                } else {
                    ForEach(people.prefix(3), id: \.id) { ring(Avatar(name: $0.name, url: $0.url, size: 32, paintId: $0.id)) }
                }
            }
            .accessibilityHidden(true)
        }
    }

    private func ring(_ face: some View) -> some View { face.overlay { Circle().stroke(Palette.surface, lineWidth: 2) } }
}

/// «Стежити» на рядку шторки: контур, а ввімкнене — чорнило.
struct CardChip: View {
    let glyph: PoruchGlyph
    let title: String
    let on: Bool
    var body: some View {
        HStack(spacing: Space.sm) {
            PoruchIcon(glyph: glyph, size: 19)
            Text(title).font(PoruchFont.ticket(17, .headline)).lineLimit(1)
        }
        .foregroundStyle(on ? Palette.canvas : Palette.ink)
        .padding(.leading, 13).padding(.trailing, Space.lg).frame(minHeight: 44)
        .background(on ? Palette.ink : Palette.surface, in: RoundedRectangle(cornerRadius: Corner.md, style: .continuous))
        .overlay { RoundedRectangle(cornerRadius: Corner.md, style: .continuous).strokeBorder(Palette.ink, lineWidth: 2) }
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
    }
}
