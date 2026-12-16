import SwiftUI
import Shared

// Деталі для організатора (превʼю OrgDetail): зал місць, запити-квитки, питання, чат, відгуки, деталі, дії.
extension EventDetailView {
    /// Екран організатора — для власних зустрічей; афіша лишається звичайною.
    func orgView(_ view: DetailScreenState) -> Bool { view.organizer && view.listing == nil }

    /// Супутник і почату подію сервер правити не дає: лишається скасувати.
    func orgEditable(_ view: DetailScreenState) -> Bool { view.companionOf == nil && !view.started && !view.ended && !view.cancelled }

    func orgSections(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: 34) {
            if let pending = view.pendingMeet, let parent = view.companionOf { meetDecision(event, parent, pending, view) }
            if let goal = view.gather, let room = view.room { gatherBlock(event, goal, room, view) }
            if let room = view.room { hall(event, room, view) }
            if !view.requests.isEmpty && !view.cancelled {
                requestTickets(event, view).id(requestsSectionID).overlay { companyFlashRing(requestsSectionID).padding(-Space.sm) }
            }
            if !view.questionsWithoutRequests.isEmpty { questions(event, view) }
            if view.hasChat { chatCard(event, view) }
            if view.ended && !view.cancelled { RatingsSummary(ratings: view.ratings, category: event.category) }
            orgFacts(event, view)
            if !view.cancelled && !view.ended { organizerActions(view) }
        }
        .foregroundStyle(Palette.ink)
    }

    // MARK: - Зал

    func hall(_ event: Event, _ room: Gathering, _ view: DetailScreenState) -> some View {
        let taken = Int(room.attendeeCount)
        let names = [Copy.chat_you] + view.attendees.map { $0.name.isEmpty ? Copy.chat_member : $0.name }
        let first = names.prefix(4).joined(separator: ", ")
        return VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .firstTextBaseline, spacing: Space.md) {
                Text(Copy.attendees_going).font(PoruchFont.ticket(26, .title2)).accessibilityAddTraits(.isHeader)
                Spacer(minLength: 0)
                Text("\(taken)\(Text(" / \(room.capacity)").foregroundStyle(Palette.inkTertiary))")
                    .font(PoruchFont.figure(34, .title)).monospacedDigit()
                    .contentTransition(.numericText(value: Double(taken)))
                    .motion(.spring(duration: 0.5, bounce: 0.4), value: taken)
                    .accessibilityHidden(true)
            }
            if let layout = view.seats {
                HallSeats(layout: layout, attendees: view.attendees, category: event.category)
                    .opacity(view.cancelled ? 0.45 : 1)
                    .padding(.top, 14)
            }
            Text(seatsLine(room)).font(PoruchFont.ticket(19, .headline)).padding(.top, 12).accessibilityHidden(true)
            if room.outside > 0 {
                Text(Copy.detail_seats_outside(Int(room.outside))).font(.subheadline.weight(.medium))
                    .foregroundStyle(Palette.inkSecondary).padding(.top, 6)
            }
            HStack(spacing: 12) {
                HStack(spacing: -8) {
                    InitialAvatar(name: room.organizerName, id: room.organizerId, url: view.organizerAvatar, size: 36)
                    ForEach(view.attendees.prefix(3), id: \.userId) { InitialAvatar(name: $0.name, id: $0.userId, url: $0.avatarUrl, size: 36) }
                }
                .accessibilityHidden(true)
                Text(names.count > 4 ? Copy.orgdetail_faces_more(first, "\(names.count - 4)") : first)
                    .font(.subheadline.weight(.medium)).foregroundStyle(Palette.inkSecondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.top, 16)
            if !view.attendees.isEmpty {
                Button { withMotion { showAllPeople.toggle() } } label: {
                    Text("\(Copy.attendees_show_all) · \(view.attendees.count)").font(PoruchFont.ticket(17, .headline))
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .background(Palette.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        .overlay { edge(14) }
                }
                .buttonStyle(PressableStyle())
                .padding(.top, 14)
                if showAllPeople {
                    GroupedRows {
                        ForEach(Array(view.attendees.enumerated()), id: \.element.userId) { index, person in
                            if index > 0 { Divider().overlay(Palette.hairline).padding(.leading, Space.lg + 40 + Space.md) }
                            personRow(person.name.isEmpty ? Copy.chat_member : person.name, avatar: person.avatarUrl, caption: nil, userId: person.userId, view)
                        }
                    }
                    .padding(.top, Space.md)
                }
            }
        }
    }

    // MARK: - Запити

    func requestTickets(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                Text(Copy.requests_section).font(PoruchFont.ticket(26, .title2)).accessibilityAddTraits(.isHeader)
                Text("\(view.requests.count)").font(PoruchFont.ticket(16, .headline)).foregroundStyle(Palette.paper)
                    .padding(.horizontal, 8).frame(minWidth: 28, minHeight: 28)
                    .background(Palette.hotFill, in: Capsule())
            }
            ForEach(view.requests, id: \.userId) { person in
                requestTicket(event, person, view)
                    .transition(.asymmetric(insertion: .opacity, removal: .opacity.combined(with: .offset(x: 40))))
            }
        }
        .motion(.easeOut(duration: 0.32), value: view.requests.map(\.userId))
    }

    private func requestTicket(_ event: Event, _ person: Attendee, _ view: DetailScreenState) -> some View {
        let name = person.name.isEmpty ? Copy.chat_member : person.name
        let proof = view.payOnline && view.proofInThread(userId: person.userId)
        return HStack(spacing: 0) {
            Button { openPerson(person.userId) } label: {
                InitialAvatar(name: name, id: person.userId, url: person.avatarUrl, size: 40)
                    .padding(3).background(Palette.paper, in: Circle())
                    .frame(width: 75).frame(maxHeight: .infinity)
                    .background(paint(event.category))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Copy.person_open(name))
            VStack(alignment: .leading, spacing: 0) {
                let nameText = Text(name).font(PoruchFont.ticket(22, .title3))
                let wants = Text(proof ? Copy.pay_proof_sent : Copy.orgdetail_wants).font(.subheadline.weight(.medium))
                    .foregroundStyle(Palette.paperInkSoft)
                ViewThatFits(in: .horizontal) {
                    HStack(alignment: .firstTextBaseline, spacing: 8) { nameText.lineLimit(1); wants.lineLimit(1) }
                    VStack(alignment: .leading, spacing: 3) { nameText.lineLimit(2); wants }
                }
                RatioRow {
                    Button { declining = person } label: {
                        Text(Copy.decline).ticketButton(fill: Palette.paperMuted, ink: Palette.paperInk)
                    }
                    .buttonStyle(PressableStyle())
                    if view.payOnline {
                        let unread = Int(view.unreadInThread(userId: person.userId))
                        Button { writingTo = ChatRoute(id: event.id, thread: person.userId) } label: {
                            HStack(spacing: Space.xs) {
                                Text(Copy.request_chat)
                                if unread > 0 { CountBadge(count: unread) }
                            }
                            .ticketButton(fill: Palette.paperInk, ink: Palette.paper)
                        }
                        .buttonStyle(PressableStyle())
                        .accessibilityLabel(unread > 0 ? "\(Copy.thread_with(name)), \(Copy.unread_messages_a11y("\(unread)"))" : Copy.thread_with(name))
                    } else {
                        Button { model.app.approveMember(eventId: event.id, userId: person.userId) } label: {
                            Text(Copy.approve).ticketButton(fill: Palette.paperInk, ink: Palette.paper)
                        }
                        .buttonStyle(PressableStyle())
                    }
                }
                .padding(.top, 10)
            }
            .foregroundStyle(Palette.paperInk)
            .padding(.leading, 16).padding(.trailing, 14).padding(.vertical, 12)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .background(Palette.paper)
        .clipShape(TicketShape(stub: 75, radius: 20, notch: 9, leading: true))
        .overlay(alignment: .leading) { PaperPerforation(vertical: true).padding(.vertical, 12).offset(x: 73.5) }
    }

    // MARK: - Питання й чат

    func questions(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(Copy.questions_section).font(PoruchFont.ticket(26, .title2)).accessibilityAddTraits(.isHeader)
            VStack(spacing: 0) {
                ForEach(Array(view.questionsWithoutRequests.enumerated()), id: \.element.askerId) { index, question in
                    if index > 0 { Divider().overlay(Palette.hairline) }
                    let name = question.askerName.isEmpty ? Copy.chat_member : question.askerName
                    NavigationLink(value: ChatRoute(id: event.id, thread: question.askerId, fromDetail: true)) {
                        HStack(spacing: 12) {
                            InitialAvatar(name: name, id: question.askerId, url: question.askerAvatar, size: 42)
                            VStack(alignment: .leading, spacing: 4) {
                                HStack(alignment: .firstTextBaseline, spacing: 8) {
                                    Text(name).font(PoruchFont.ticket(18, .headline)).lineLimit(1)
                                    Spacer(minLength: 0)
                                    Text(threadTime(question.lastAt)).font(.footnote.weight(.medium)).foregroundStyle(Palette.inkTertiary)
                                }
                                Text(question.lastMine ? "\(Copy.chat_you): \(question.lastBody)" : question.lastBody)
                                    .font(.subheadline.weight(question.unread > 0 ? .semibold : .medium))
                                    .foregroundStyle(question.unread > 0 ? Palette.ink : Palette.inkSecondary)
                                    .lineLimit(1)
                            }
                            if question.unread > 0 {
                                Text("\(question.unread)").font(PoruchFont.ticket(14, .footnote)).foregroundStyle(Palette.paper)
                                    .frame(minWidth: 24, minHeight: 24).background(Palette.hotFill, in: Circle())
                            }
                        }
                        .padding(14).contentShape(Rectangle())
                    }
                    .buttonStyle(PressableStyle(pressedScale: 1))
                    .accessibilityElement(children: .combine)
                }
            }
            .background(Palette.surface, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            .overlay { edge(20) }
        }
    }

    func chatCard(_ event: Event, _ view: DetailScreenState) -> some View {
        NavigationLink(value: ChatRoute(id: event.id, fromDetail: true)) {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 10) {
                    Text(Copy.chat_open).font(PoruchFont.ticket(26, .title2))
                    Spacer(minLength: 0)
                    if let unread = view.chatUnread, unread.unread > 0 {
                        Text(Copy.chat_unread_count(Int(unread.unread))).font(PoruchFont.ticket(15, .subheadline))
                            .foregroundStyle(paintInk(event.category))
                            .padding(.horizontal, 10).frame(minHeight: 28)
                            .background(paint(event.category), in: Capsule())
                    }
                }
                if let unread = view.chatUnread {
                    HStack(alignment: .bottom, spacing: 8) {
                        InitialAvatar(name: unread.lastAuthorName, id: unread.lastAuthorName, url: nil, size: 28)
                        Text(unread.lastBody).font(.subheadline.weight(.medium)).lineLimit(3)
                            .padding(.horizontal, 12).padding(.vertical, 9)
                            .background(Palette.surfaceRaised, in: UnevenRoundedRectangle(
                                topLeadingRadius: 16, bottomLeadingRadius: 6, bottomTrailingRadius: 16, topTrailingRadius: 16, style: .continuous))
                    }
                    .padding(.top, 14)
                } else {
                    Text(Copy.chat_open_hint).font(.footnote.weight(.medium)).foregroundStyle(Palette.inkTertiary).padding(.top, 12)
                }
            }
            .padding(.horizontal, 16).padding(.top, 18).padding(.bottom, 16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Palette.surface, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
            .overlay { edge(24) }
        }
        .buttonStyle(PressableStyle())
        .accessibilityElement(children: .combine)
    }

    // MARK: - Деталі й дії

    func orgFacts(_ event: Event, _ view: DetailScreenState) -> some View {
        let address = addressText(event)
        let place = event.placeName.flatMap { $0.isEmpty ? nil : $0 }
        return VStack(alignment: .leading, spacing: 12) {
            Text(Copy.orgdetail_details).font(PoruchFont.ticket(26, .title2)).accessibilityAddTraits(.isHeader)
            VStack(spacing: 0) {
                factRow(Copy.date, eventDate(event), nil)
                Divider().overlay(Palette.hairline)
                factRow(Copy.where, place ?? address, place == nil ? nil : address)
                if let room = view.room {
                    Divider().overlay(Palette.hairline)
                    factRow(Copy.price_fact, gatheringPrice(room) ?? Copy.listing_free, nil)
                }
            }
            .background(Palette.surface, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            .overlay { edge(20) }
        }
    }

    private func factRow(_ label: String, _ value: String, _ detail: String?) -> some View {
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4)) : AnyLayout(HStackLayout(alignment: .firstTextBaseline, spacing: 10))
        return layout {
            Text(label.uppercased()).font(PoruchFont.ticket(15, .subheadline)).kerning(0.75).foregroundStyle(Palette.inkTertiary)
                .frame(minWidth: 72, alignment: .leading)
            VStack(alignment: .leading, spacing: 2) {
                Text(value).font(.callout.weight(.semibold))
                if let detail, !detail.isEmpty { Text(detail).font(.callout.weight(.medium)).foregroundStyle(Palette.inkSecondary) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, 16).padding(.vertical, 14)
        .accessibilityElement(children: .combine)
    }

    func organizerActions(_ view: DetailScreenState) -> some View {
        VStack(spacing: 10) {
            if view.canMoveMeet, let event = view.event {
                OutlineButton(title: Copy.meet_change, glyph: PoruchIcons.clock) { movingMeet = MeetTarget(at: event.startsAt) }
            }
            // Лише з повними деталями: з картки (`media = []`) правка стерла б фото й відео.
            if orgEditable(view) { OutlineButton(title: Copy.edit, enabled: screen.detailsLoaded) { editing = true } }
            Button { cancelling = true } label: {
                Text(Copy.cancel_event).font(PoruchFont.ticket(18, .headline)).foregroundStyle(Palette.danger)
                    .frame(maxWidth: .infinity, minHeight: 48).contentShape(Rectangle())
            }
            .buttonStyle(PressableStyle())
        }
        .padding(.top, -10)
    }

    // MARK: - Панель

    func orgBar(_ event: Event, _ view: DetailScreenState) -> some View {
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.md)) : AnyLayout(HStackLayout(spacing: 12))
        return layout {
            VStack(alignment: .leading, spacing: 7) {
                if let seats = view.seats { SeatDots(layout: seats, category: event.category, style: .small).accessibilityHidden(true) }
                Text(orgBarTitle(view)).font(PoruchFont.ticket(20, .title3)).lineLimit(1).minimumScaleFactor(0.8)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if view.cancelled {
                InkButton(title: Copy.cancelled_short, enabled: false) {}
            } else if view.ended {
                InkButton(title: Copy.repeat_event, enabled: view.canRepeat && screen.detailsLoaded) {
                    if let draft = model.app.repeatDraft(event: event) { repeating = RepeatDraft(draft: draft) }
                }
            } else if view.shareMode == .promote {
                InkButton(title: Copy.share_promote, enabled: screen.detailsLoaded && threadsEvent == nil) { threadsEvent = event }
            } else {
                // «Лише за посиланням»: особисте посилання другу.
                InkButton(title: Copy.share_friend, enabled: !inviting) { invite(event) }
            }
        }
        .foregroundStyle(Palette.ink)
    }

    private func orgBarTitle(_ view: DetailScreenState) -> String {
        if view.cancelled { return Copy.cancelled }
        if view.ended { return Copy.event_ended }
        guard let room = view.room, room.capacity > 0 else { return Copy.you_organize }
        if room.seatsLeft > 0 { return Copy.seats("\(room.seatsLeft)") }
        guard view.queue > 0 else { return Copy.full }
        let next = Copy.detail_seats_queue_next
        return next.prefix(1).uppercased() + next.dropFirst() + " · \(view.queue)"
    }

    /// Обведення карток лише вночі: удень край дає тінь полотна.
    private func edge(_ radius: CGFloat) -> some View {
        RoundedRectangle(cornerRadius: radius, style: .continuous).strokeBorder(Palette.hairline, lineWidth: scheme == .dark ? 1 : 0)
    }
}

private func threadTime(_ iso: String) -> String {
    guard let date = parseEventDate(iso) else { return "" }
    if Calendar.current.isDateInToday(date) { return formatter(zone: TimeZone.current.identifier, "HH:mm").string(from: date) }
    if Calendar.current.isDateInYesterday(date) { return Copy.chat_yesterday.lowercased() }
    return formatter(zone: TimeZone.current.identifier, "d.MM").string(from: date)
}

private extension View {
    func ticketButton(fill: Color, ink: Color) -> some View {
        font(PoruchFont.ticket(17, .headline)).foregroundStyle(ink).lineLimit(1).minimumScaleFactor(0.8)
            .frame(maxWidth: .infinity, minHeight: 44)
            .background(fill, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

/// Кружок з ініціалами у фарбі палітри; фото — якщо є.
struct InitialAvatar: View {
    let name: String
    let id: String
    let url: String?
    let size: CGFloat

    var body: some View {
        let tone = Faces.shared.paint(id: id)
        ZStack {
            Circle().fill(paint(tone))
            Text(Faces.shared.initials(name: name))
                .font(PoruchFont.ticket(size * 0.4, .headline)).foregroundStyle(paintInk(tone))
            if url != nil { Avatar(name: name, url: url, size: size) }
        }
        .frame(width: size, height: size)
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
        .accessibilityHidden(true)
    }
}

/// Місця квитками 34×46: записані через «Поряд» — з ініціалами, не через нас — обведені, вільні — пунктир,
/// черга — жовті після риски. Понад 40 місць — шкала.
struct HallSeats: View {
    let layout: SeatLayout
    let attendees: [Attendee]
    let category: EventCategory
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var entered = false

    var body: some View {
        Group {
            if let dots = layout as? SeatLayoutDots {
                FlowRow(spacing: 7) { seats(dots) }
                    .motion(.spring(duration: 0.6, bounce: 0.5), value: dots.viaPoriad)
            } else if let meter = layout as? SeatLayoutMeter {
                SeatMeter(fraction: Double(meter.fraction), category: category)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(seatsSentence(layout))
        .onAppear { entered = true }
    }

    @ViewBuilder private func seats(_ dots: SeatLayoutDots) -> some View {
        let via = Int(dots.viaPoriad), outside = Int(dots.outside), all = via + outside + Int(dots.free)
        ForEach(0..<all, id: \.self) { index in
            let kind: SeatKind = index < via ? .via : index < via + outside ? .outside : .free
            seat(kind, index: index).id("\(index)-\(kind)").transition(.scale(scale: 0.2))
        }
        if dots.queue > 0 {
            Capsule().fill(Palette.inkTertiary).frame(width: 12, height: 3).padding(.horizontal, 3).frame(height: 46)
            ForEach(0..<Int(dots.queue), id: \.self) { index in seat(.queue, index: all + index) }
        }
    }

    private func seat(_ kind: SeatKind, index: Int) -> some View {
        let shape = RoundedRectangle(cornerRadius: 9, style: .continuous)
        let person = kind == .via && index < attendees.count ? attendees[index] : nil
        let tone = Faces.shared.paint(id: person?.userId ?? "\(index)")
        return ZStack(alignment: .top) {
            switch kind {
            case .via:
                shape.fill(paint(tone))
                // Імені ще нема (учасники не прийшли або їх понад список) — гліф людини замість ініціала.
                if let name = person?.name, !Faces.shared.initials(name: name).isEmpty {
                    Text(Faces.shared.initials(name: name))
                        .font(PoruchFont.ticket(15)).foregroundStyle(paintInk(tone)).frame(maxHeight: .infinity)
                } else {
                    PoruchIcon(glyph: PoruchIcons.person, size: 15).foregroundStyle(paintInk(tone)).frame(maxHeight: .infinity)
                }
            case .outside:
                shape.fill(Palette.inkTertiary.opacity(0.3))
                PoruchIcon(glyph: PoruchIcons.person, size: 15).foregroundStyle(Palette.inkSecondary).frame(maxHeight: .infinity)
            case .free: shape.strokeBorder(Palette.inkTertiary, style: StrokeStyle(lineWidth: 2, dash: [4, 3])).opacity(0.7)
            case .queue: shape.fill(Palette.queueSeat)
            }
            if kind == .via || kind == .queue {
                Line().stroke(Palette.paperInk.opacity(0.28), style: StrokeStyle(lineWidth: 2, lineCap: .round, dash: [0.1, 4]))
                    .frame(height: 2).padding(.horizontal, 4).padding(.top, 13)
            }
        }
        .frame(width: 34, height: 46)
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
        .scaleEffect(entered ? 1 : 0.3).offset(y: entered ? 0 : 14).opacity(entered ? 1 : 0)
        .animation(reduceMotion ? nil : .spring(duration: 0.5, bounce: 0.4).delay(Double(index) * 0.045), value: entered)
    }
}

/// Дві кнопки запиту 1 : 1.35, як у превʼю; висота — за вищою.
/// Дві кнопки 1 : 1,35: друга — головна дія.
struct RatioRow: Layout {
    var ratio: CGFloat = 1.35
    var spacing: CGFloat = 8

    private func widths(_ total: CGFloat) -> [CGFloat] {
        let first = (total - spacing) / (1 + ratio)
        return [first, first * ratio]
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let total = proposal.width ?? 320
        let height = zip(subviews, widths(total)).map { $0.sizeThatFits(ProposedViewSize(width: $1, height: nil)).height }.max() ?? 0
        return CGSize(width: total, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX
        for (view, width) in zip(subviews, widths(bounds.width)) {
            view.place(at: CGPoint(x: x, y: bounds.minY), proposal: ProposedViewSize(width: width, height: bounds.height))
            x += width + spacing
        }
    }
}

private struct Line: Shape {
    func path(in rect: CGRect) -> Path {
        Path { $0.move(to: CGPoint(x: rect.minX, y: rect.midY)); $0.addLine(to: CGPoint(x: rect.maxX, y: rect.midY)) }
    }
}
