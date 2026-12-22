import SwiftUI
import Shared

extension EventDetailView {
    @ViewBuilder
    func cardSheet(_ sheet: CardSheet, _ event: Event, _ view: DetailScreenState) -> some View {
        switch sheet {
        case .about: CardSheetFrame(title: Copy.about_event, event: event) { aboutSheet(event, view) }
        case .place:
            CardSheetFrame(title: event.addressLocked ? event.city : event.placeLabel, note: placeAddress(event), event: event) { placeSheet(event, view) }
        case .people:
            withPerson(CardSheetFrame(title: view.room == nil ? Copy.home_with_whom : Copy.detail_who_goes, event: event) {
                if let room = view.room { people(room, view) } else { companySection(view) }
            }, view, inSheet: true)
        case .dates: CardSheetFrame(title: Copy.sessions_title, event: event) { datesSheet(event, view) }
        case .tickets: CardSheetFrame(title: Copy.listing_price_label, event: event) { ticketsSheet(event, view) }
        }
    }

    // MARK: - Про подію

    @ViewBuilder private func aboutSheet(_ event: Event, _ view: DetailScreenState) -> some View {
        if let about = view.about, about.lead != nil || !about.body.isEmpty {
            VStack(alignment: .leading, spacing: Space.md) {
                if let lead = about.lead {
                    Text(lead).font(.system(.body, weight: .semibold)).lineSpacing(2).foregroundStyle(Palette.ink)
                        .fixedSize(horizontal: false, vertical: true).textSelection(.enabled)
                }
                if !about.body.isEmpty { DescriptionText(text: about.body, color: Palette.ink) }
            }
            .padding(.horizontal, Space.xs)
        }
        if view.companyOffer {
            CardRows { CompanyRow(view: view) { sheet = .people } }
        }
        CardRows {
            ForEach(view.lineup, id: \.artist.id) { row in
                CardRow(
                    glyph: PoruchIcons.person,
                    title: row.artist.role == .host ? Copy.artist_host(row.artist.name) : row.artist.name,
                    subtitle: artistKindLabel(row.artist.kind),
                    action: { leaveSheet { openedArtist = ArtistRoute(id: row.artist.id, name: row.artist.name, kind: row.artist.kind) } }
                ) {
                    FollowToggle(on: row.following) { follow(row, from: "lineup") }
                }
            }
            if let url = sourceURL(event) {
                CardRow(glyph: PoruchIcons.link, title: Copy.listing_read_more, subtitle: event.listing?.sourceName, action: { UIApplication.shared.open(url) })
            }
            if event.listing?.fromInstagram == true, let mail = claimMail(event) {
                CardRow(glyph: PoruchIcons.edit, title: Copy.listing_claim_action, subtitle: Copy.listing_claim, action: { UIApplication.shared.open(mail) })
            }
        }
    }

    // MARK: - Місце

    private func placeAddress(_ event: Event) -> String {
        guard !event.addressLocked else { return addressText(event) }
        // Адреса афіші часто вже закінчується містом.
        return [event.address, event.city].filter { !$0.isEmpty }.reduce(into: [String]()) { parts, part in
            if !parts.joined().localizedCaseInsensitiveContains(part) { parts.append(part) }
        }.joined(separator: ", ")
    }

    @ViewBuilder private func placeSheet(_ event: Event, _ view: DetailScreenState) -> some View {
        if !event.addressLocked {
            EventMapSnapshot(latitude: event.latitude, longitude: event.longitude, category: event.category)
                .frame(height: 164).clipped()
                .padding(.horizontal, -Space.lg).padding(.top, -Space.lg)
                .allowsHitTesting(false).accessibilityHidden(true)
            let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(spacing: Space.sm)) : AnyLayout(HStackLayout(spacing: Space.sm))
            layout {
                InkButton(title: Copy.open_in_maps, wide: true) { SystemActions.openInMaps(event) }
                OutlineButton(title: Copy.on_map) {
                    // Вибір до переходу, щоб мапа навелась. Стек закриває `openMap`.
                    leaveSheet { model.app.selectEvent(id: screen.cardID()); screen.handedOff = true; openMap() }
                }
            }
        }
        CardRows {
            safety(event, view)
            if !event.addressLocked {
                if FollowRules.shared.canFollowPlace(event: event), let placeId = event.placeId {
                    CardRow(glyph: PoruchIcons.pin, title: Copy.follow_place_hint) {
                        FollowToggle(on: view.followingPlace) {
                            guard view.signedIn else { return leaveSheet { auth = .follow } }
                            model.app.setFollowing(kind: .place, targetId: placeId, name: event.placeLabel, following: !view.followingPlace)
                        }
                    }
                }
                if !view.othersHere.isEmpty {
                    let expanded = showOthersHere
                    CardRow(glyph: PoruchIcons.calendar, title: Copy.card_others(view.othersHere.count), action: { withMotion { showOthersHere.toggle() } }) {
                        PoruchIcon(glyph: PoruchIcons.chevronDown, size: 16).foregroundStyle(Palette.inkTertiary).rotationEffect(.degrees(expanded ? 180 : 0))
                    }
                    .accessibilityValue(expanded ? Copy.expanded : Copy.collapsed)
                    if expanded {
                        ForEach(view.othersHere, id: \.id) { other in
                            let label = sessionLabel(EventSession(id: other.id, startsAt: other.startsAt, timeZone: other.timeZone, cancelled: false))
                            CardRow(title: TitleRules.shared.display(title: other.title), subtitle: "\(label.day) · \(label.hour)", action: {
                                leaveSheet { matched = EventRoute(id: other.id) }
                            })
                        }
                    }
                }
            }
        }
        if screen.state.safety?.shelters.isEmpty == false {
            // Ліцензія CC BY вимагає вказати джерело.
            Text(Copy.shelters_source).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
        }
    }

    // MARK: - Дати

    @ViewBuilder private func datesSheet(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(spacing: 10) {
            ForEach(view.sessionDays, id: \.first?.id) { SessionTicket(sessions: $0, event: event) { id in
                if id != event.id { screen.pickSession(id) }
                sheet = nil
            } }
        }
        if !event.isCancelled {
            OutlineButton(title: Copy.calendar_short, glyph: PoruchIcons.calendarAdd) { leaveSheet { actions.openCalendar() } }
        }
    }

    // MARK: - Квитки

    @ViewBuilder private func ticketsSheet(_ event: Event, _ view: DetailScreenState) -> some View {
        if !view.myTickets.isEmpty { yourTickets(view.myTickets) }
        if let listing = view.listing { sellers(event, listing, view) }
        if view.canAddTicket {
            CardRows {
                CardRow(glyph: PoruchIcons.ticket, title: Copy.wallet_have, subtitle: Copy.wallet_have_hint, action: {
                    leaveSheet { ticketSource = "detail"; addingTicket = true }
                })
            }
        }
    }
}

/// Шторка картки: корінець кольору жанру з назвою, під перфорацією — вміст. Висота за вмістом.
struct CardSheetFrame<Content: View>: View {
    let title: String
    var note: String?
    let event: Event
    @ViewBuilder var content: Content
    @State private var height: CGFloat = 420

    init(title: String, note: String? = nil, event: Event, @ViewBuilder content: () -> Content) {
        (self.title, self.note, self.event) = (title, note, event)
        self.content = content()
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                header
                VStack(alignment: .leading, spacing: Space.lg) { content }
                    .padding(.horizontal, Space.lg).padding(.vertical, Space.lg)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Palette.sheet)
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        }
        .environment(\.cardCategory, event.category)
        .scrollBounceBehavior(.basedOnSize)
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
        // Відтягнута вгору шторка показує тло над корінцем, а внизу — під вмістом.
        .presentationBackground { VStack(spacing: 0) { band; Palette.sheet } }
    }

    private var band: Color { softPaint(ticketStub(event), Palette.sheet, 0.2) }

    private var header: some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(title).font(PoruchFont.ticket(26, .title2)).kerning(-0.3)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            if let note, !note.isEmpty {
                Text(note).font(.system(.subheadline, weight: .medium)).foregroundStyle(Palette.inkSecondary).fixedSize(horizontal: false, vertical: true).textSelection(.enabled)
            }
        }
        .foregroundStyle(Palette.ink)
        .padding(.horizontal, 20).padding(.top, 30).padding(.bottom, 18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(band)
        .clipped()
        .overlay(alignment: .bottom) { PaperPerforation(color: Palette.sheet, gap: 9, dot: 5).padding(.horizontal, Space.sm).offset(y: 2.5) }
    }
}

extension EnvironmentValues {
    /// Жанр події картки й її шторок: ним підтоновано гліфи рядків.
    @Entry var cardCategory: EventCategory = .social
}

/// День у шторці дат: число на корінці, години — кнопки.
struct SessionTicket: View {
    let sessions: [EventSession]
    let event: Event
    let pick: (String) -> Void

    var body: some View {
        if let first = sessions.first {
            let label = sessionDay(first), date = label.date.split(separator: " ", maxSplits: 1).map(String.init)
            StubTicket(paint: softPaint(categoryStub(event.category), Palette.cardPaper), stub: 88, radius: 18, face: Palette.cardPaper) {
                VStack(spacing: 2) {
                    Text(date.first ?? "").font(PoruchFont.figure(32, .title)).monospacedDigit()
                    Text(date.count > 1 ? date[1].uppercased() : "").font(PoruchFont.ticket(13, .caption)).kerning(0.6)
                }
                .foregroundStyle(Palette.paperInk).lineLimit(1).minimumScaleFactor(0.6).padding(.horizontal, Space.xs).padding(.vertical, Space.sm)
                .accessibilityHidden(true)
            } content: {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: Space.sm) { day(label.day); Spacer(minLength: 0); times(label) }
                    VStack(alignment: .leading, spacing: Space.sm) { day(label.day); FlowRow(spacing: Space.sm) { times(label) } }
                }
                .padding(.leading, 18).padding(.trailing, Space.md).padding(.vertical, Space.md)
            }
            .fixedSize(horizontal: false, vertical: true)
        }
    }

    private func day(_ text: String) -> some View {
        Text(text).font(PoruchFont.button).foregroundStyle(Palette.paperInk).lineLimit(1).accessibilityHidden(true)
    }

    private func times(_ label: (day: String, date: String)) -> some View {
        ForEach(sessions, id: \.id) { session in
            let selected = session.id == event.id, hour = sessionLabel(session).hour
            let started = parseEventDate(session.startsAt).map { $0 <= Date() } ?? false
            let shape = RoundedRectangle(cornerRadius: Corner.sm, style: .continuous)
            Button { pick(session.id) } label: {
                Text(hour).font(PoruchFont.ticket(20, .title3)).monospacedDigit().strikethrough(session.cancelled)
                    .foregroundStyle(selected ? Palette.paper : session.cancelled || started ? Palette.paperInkSoft : Palette.paperInk)
                    .padding(.horizontal, 9).frame(minWidth: 68, minHeight: 46)
                    .background(selected ? Palette.paperInk : .clear, in: shape)
                    .overlay { if !selected { shape.strokeBorder(Palette.paperInk.opacity(0.25), lineWidth: 2) } }
                    .contentShape(shape)
            }
            .buttonStyle(PressableStyle())
            .accessibilityLabel([label.day, label.date, hour, session.cancelled ? Copy.cancelled_short : started ? Copy.session_started : nil]
                .compactMap { $0 }.joined(separator: ", "))
            .accessibilityAddTraits(selected ? .isSelected : [])
        }
    }
}

/// Рядки картки й шторки: білий папір, між рядками — волосина.
struct CardRows<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            // Волосину над першим рядком ховає край картки.
            Group { content }
                .padding(.horizontal, 14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .overlay(alignment: .top) { Palette.hairline.frame(height: 1).padding(.horizontal, 14).offset(y: -1) }
        }
        .background(Palette.surface)
        .clipShape(RoundedRectangle(cornerRadius: Corner.xl, style: .continuous))
    }
}

/// «Стежити» в рядку шторки.
private struct FollowToggle: View {
    let on: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) { CardChip(glyph: on ? PoruchIcons.check : PoruchIcons.bell, title: on ? Copy.following : Copy.follow, on: on) }
            .buttonStyle(PressableStyle())
            .accessibilityAddTraits(on ? .isSelected : [])
            .sensoryFeedback(.selection, trigger: on)
    }
}

struct SheetTile: View {
    let glyph: PoruchGlyph
    @Environment(\.cardCategory) private var category
    var body: some View {
        PoruchIcon(glyph: glyph, size: 20).foregroundStyle(Palette.ink).frame(width: 40, height: 40)
            .background(softPaint(paint(category), Palette.surface, 0.18), in: RoundedRectangle(cornerRadius: Corner.sm, style: .continuous))
    }
}

/// Рядок картки й шторки. `trailing` (`FollowToggle`) — окрема кнопка поза дотиком рядка, `end` — частина самого рядка.
struct CardRow<Trailing: View, End: View>: View {
    var glyph: PoruchGlyph?
    let title: String
    var subtitle: String?
    var action: (() -> Void)?
    @ViewBuilder var end: End
    @ViewBuilder var trailing: Trailing

    init(glyph: PoruchGlyph? = nil, title: String, subtitle: String? = nil, action: (() -> Void)? = nil,
         @ViewBuilder end: () -> End, @ViewBuilder trailing: () -> Trailing = { EmptyView() }) {
        (self.glyph, self.title, self.subtitle, self.action) = (glyph, title, subtitle, action)
        self.end = end()
        self.trailing = trailing()
    }

    var body: some View {
        HStack(spacing: Space.md) {
            if let action {
                Button(action: action) { label }.buttonStyle(PressableStyle(pressedScale: 1))
            } else { label }
            trailing
        }
        .frame(minHeight: 62)
    }

    private var label: some View { CardRowLabel(glyph: glyph, title: title, subtitle: subtitle) { end } }
}

extension CardRow where End == EmptyView {
    init(glyph: PoruchGlyph? = nil, title: String, subtitle: String? = nil, action: (() -> Void)? = nil,
         @ViewBuilder trailing: () -> Trailing = { EmptyView() }) {
        self.init(glyph: glyph, title: title, subtitle: subtitle, action: action, end: { EmptyView() }, trailing: trailing)
    }
}

struct CardRowLabel<End: View>: View {
    var glyph: PoruchGlyph?
    let title: String
    var subtitle: String?
    @ViewBuilder var end: End
    var body: some View {
        HStack(spacing: Space.md) {
            if let glyph { SheetTile(glyph: glyph) }
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(PoruchFont.button).foregroundStyle(Palette.ink)
                if let subtitle, !subtitle.isEmpty { Text(subtitle).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary) }
            }
            .multilineTextAlignment(.leading)
            .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
            end
        }
        .padding(.vertical, Space.sm).frame(minHeight: 62)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}
