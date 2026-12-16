import SwiftUI
import Shared

extension EventDetailView {
    /// Ростер сервер віддає лише своїм; решта бачить тільки організатора.
    func people(_ room: Gathering, _ view: DetailScreenState) -> some View {
        let organizerAvatar = view.organizerAvatar
        let shown = showAllPeople ? view.attendees : Array(view.attendees.prefix(rosterCollapsed))
        return VStack(alignment: .leading, spacing: Space.sm) {
            SectionHeader(title: Copy.detail_who_goes)
            if let layout = seatLayout(room) {
                SeatDots(layout: layout, category: view.event?.category ?? .social, mine: room.joined ? (layout as? SeatLayoutDots).map { max(Int($0.viaPoriad) - 1, 0) } : nil)
                    .padding(.top, Space.xs)
                Text(seatsLine(room)).font(PoruchFont.ticket(19, .headline)).foregroundStyle(Palette.ink)
                    .accessibilityHidden(true)
                    .padding(.bottom, Space.sm)
            }
            GroupedRows {
                personRow(room.organizerName.isEmpty ? Copy.organizer_short : room.organizerName,
                          avatar: organizerAvatar, caption: Copy.organizer_short, userId: room.organizerId, view)
                ForEach(shown, id: \.userId) { person in
                    Divider().overlay(Palette.hairline).padding(.leading, Space.lg + 40 + Space.md)
                    personRow(person.name.isEmpty ? Copy.chat_member : person.name, avatar: person.avatarUrl, caption: nil, userId: person.userId, view)
                }
                if !showAllPeople && view.attendees.count > rosterCollapsed {
                    Divider().overlay(Palette.hairline).padding(.leading, Space.lg)
                    Button { showAllPeople = true } label: {
                        Text("\(Copy.attendees_show_all) · \(view.attendees.count)").font(PoruchFont.button).foregroundStyle(Palette.ink)
                            .frame(maxWidth: .infinity, alignment: .leading).padding(Space.lg).contentShape(Rectangle())
                    }.buttonStyle(.plain)
                }
            }
            // Гість і сторонній бачать лише число: імена — межа RLS.
            if view.attendees.isEmpty && room.attendeeCount > 0 {
                Text(Copy.going_of("\(room.attendeeCount)", "\(room.capacity)")).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
            }
        }
    }

    /// «5 з 8 місць · ще 3 вільні»: VoiceOver читає речення з `SeatDots`, а не цей рядок.
    func seatsLine(_ room: Gathering) -> String {
        let free = Int(room.seatsLeft)
        return Copy.detail_seats_line("\(room.attendeeCount)", "\(room.capacity)") + " · "
            + (free > 0 ? Copy.detail_seats_free(free) : Copy.detail_seats_queue_next)
    }

    func openPerson(_ userId: String) {
        showingPerson = true
        model.app.openPerson(userId: userId)
    }

    func personRow(_ name: String, avatar: String?, caption: String?, userId: String, _ view: DetailScreenState) -> some View {
        Button { if view.signedIn { openPerson(userId) } else { auth = .general } } label: {
            HStack(spacing: Space.md) {
                Avatar(name: name, url: avatar, size: 40)
                VStack(alignment: .leading, spacing: 2) {
                    Text(name).font(PoruchFont.cardName).foregroundStyle(Palette.ink).lineLimit(1)
                    if let caption { Text(caption).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary) }
                }
                Spacer(minLength: 0)
                PoruchIcon(glyph: PoruchIcons.chevronRight, size: 16).foregroundStyle(Palette.inkTertiary)
            }
            .padding(.horizontal, Space.lg).padding(.vertical, Space.md).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Copy.person_open("\(name)"))
    }

    func focusCompany(people: Bool) {
        companyFocusTarget = people && !screen.state.companyPeople.isEmpty ? companyPeopleID : companySectionID
        companyFocusTick += 1
    }

    func companySearchingRow(_ view: DetailScreenState) -> some View {
        let large = typeSize.isAccessibilitySize
        return Button { focusCompany(people: true) } label: {
            HStack(spacing: Space.md) {
                // На великому шрифті — без гліфа й шеврона: поруч із корінцем лишався стовпчик по складах.
                if !large { PoruchIcon(glyph: PoruchIcons.social, size: 20).foregroundStyle(Palette.ink) }
                VStack(alignment: .leading, spacing: 2) {
                    Text(Copy.company_searching).font(PoruchFont.cardName).kerning(-0.2).foregroundStyle(Palette.ink)
                        .fixedSize(horizontal: false, vertical: true)
                    Text(Copy.company_bar_people).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
                if !large { PoruchIcon(glyph: PoruchIcons.chevronDown, size: 16).foregroundStyle(Palette.inkTertiary) }
            }
            .frame(maxWidth: .infinity, minHeight: 52, alignment: .leading).contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(pressedScale: 1))
        // Панель плаває над сторінкою: на AX5 рядок займав увесь екран, тож росте лише до AX2.
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
    }

    /// Поріг «Зберемо — проведемо» (docs/gathering.md). Ставить і міняє його лише кабінет; тут — стан і «Покликати друзів».
    func gatherBlock(_ event: Event, _ goal: GatherGoal, _ room: Gathering, _ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.md) {
            if goal.state == .gathered {
                Text(Copy.gather_done).font(PoruchFont.title3).foregroundStyle(Palette.success)
            } else if goal.state == .unmet {
                Text(Copy.gather_unmet("\(goal.min)")).font(PoruchFont.title3).foregroundStyle(Palette.danger)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                Text(Copy.gather_goal("\(goal.min)")).font(PoruchFont.title3).foregroundStyle(Palette.ink)
                    .fixedSize(horizontal: false, vertical: true)
                GatherMeter(count: Int(room.attendeeCount), min: Int(goal.min))
                let by = gatherWhen(goal.by, zone: event.timeZone)
                Text(room.gatheredSoFar.map { Copy.gather_progress("\($0)", "\(room.stillNeeded)", by) }
                    ?? Copy.gather_progress_empty("\(room.stillNeeded)", by))
                    .font(PoruchFont.bodyText).foregroundStyle(Palette.inkSecondary).fixedSize(horizontal: false, vertical: true)
                if view.callFriends {
                    Text(Copy.gather_joined("\(room.stillNeeded)"))
                        .font(PoruchFont.bodyText).foregroundStyle(Palette.ink).fixedSize(horizontal: false, vertical: true)
                    PrimaryButton(title: Copy.gather_invite, glyph: PoruchIcons.personAdd, loading: inviting) { invite(event) }
                }
            }
        }
        .padding(Space.lg).frame(maxWidth: .infinity, alignment: .leading).cardSurface()
    }

    func meetDecision(_ event: Event, _ parent: CompanionParent, _ pending: PendingMeet, _ view: DetailScreenState) -> some View {
        let zone = event.timeZone
        let newStart = parent.startsAt.map { meetWhen($0, ref: nil, zone: zone) } ?? ""
        let proposed = meetWhen(pending.proposedAt, ref: event.startsAt, zone: zone)
        let otherDay = !sameDay(pending.proposedAt, event.startsAt, zone: zone)
        return VStack(alignment: .leading, spacing: Space.md) {
            TicketStamp(text: Copy.state_moved, tone: .accent)
            if view.organizer {
                Text(Copy.meet_decision_ask(newStart, meetWhen(event.startsAt, ref: event.startsAt, zone: zone), proposed))
                    .font(PoruchFont.bodyText).foregroundStyle(Palette.ink).fixedSize(horizontal: false, vertical: true)
                PrimaryButton(title: Copy.meet_move_to(proposed), loading: view.mutating, enabled: !view.mutating) {
                    model.app.moveCompanion(id: event.id, meetAt: pending.proposedAt)
                }
                HStack(spacing: Space.md) {
                    SecondaryButton(title: Copy.meet_other_time, enabled: !view.mutating) { movingMeet = MeetTarget(at: pending.proposedAt) }
                    if otherDay {
                        SecondaryButton(title: Copy.meet_cancel, tone: Palette.danger, enabled: !view.mutating) { cancelling = true }
                    }
                }
                if !otherDay {
                    Button(Copy.meet_cancel) { cancelling = true }
                        .font(PoruchFont.button).foregroundStyle(Palette.danger).tapTarget()
                }
                Text(Copy.meet_decision_deadline(meetWhen(pending.decideBy, ref: nowInstant().description, zone: zone), proposed))
                    .font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
            } else {
                Text(Copy.meet_decision_wait(newStart))
                    .font(PoruchFont.bodyText).foregroundStyle(Palette.ink).fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(Space.lg).frame(maxWidth: .infinity, alignment: .leading).cardSurface()
    }

    func companionsSection(_ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            SectionHeader(title: Copy.companions_title)
            companionRows(view)
        }
    }

    func companySection(_ view: DetailScreenState) -> some View {
        let teaser = view.companyTeaser
        let mine = teaser?.mine == true
        return VStack(alignment: .leading, spacing: Space.sm) {
            SectionHeader(title: Copy.companions_title)
            VStack(alignment: .leading, spacing: Space.md) {
                if let teaser, teaser.count > 0 { companyTeaserLine(teaser) }
                else if !mine { companyLine(Copy.company_none, Copy.company_none_note, lonely: view.event?.category) }
                if mine {
                    HStack(alignment: .center, spacing: Space.md) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(Copy.company_searching).font(PoruchFont.cardName).kerning(-0.2).foregroundStyle(Palette.ink)
                            Text(Copy.company_searching_note).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        }
                        Spacer(minLength: Space.sm)
                        Button { model.app.dropCompany() } label: {
                            Text(Copy.cancel).font(PoruchFont.button).foregroundStyle(Palette.ink).tapTarget()
                        }.buttonStyle(.plain).disabled(view.mutating)
                    }
                    if view.companyPhotoHint && !view.companyPeople.isEmpty {
                        Text(Copy.company_photo_hint).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                } else {
                    Text(Copy.company_privacy).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .padding(Space.lg).frame(maxWidth: .infinity, alignment: .leading).cardSurface()
            .overlay { companyFlashRing(companySectionID) }
            if !view.companyPeople.isEmpty {
                VStack(spacing: 0) {
                    ForEach(Array(view.companyPeople.enumerated()), id: \.element.userId) { index, person in
                        if index > 0 { Divider().overlay(Palette.hairline) }
                        companyPersonRow(person, view)
                    }
                }
                .cardSurface()
                .overlay { companyFlashRing(companyPeopleID) }
                .id(companyPeopleID)
            }
            if !view.companions.isEmpty { companionRows(view) }
            if view.canSeekCompany {
                LinkRow(glyph: PoruchIcons.edit, title: Copy.company_by_yourself, subtitle: Copy.company_by_yourself_note) {
                    if view.signedIn { seekingCompany = true } else { auth = .company }
                }
                .cardSurface()
            }
        }
    }

    func companyFlashRing(_ id: String) -> some View {
        RoundedRectangle(cornerRadius: Corner.lg, style: .continuous)
            .strokeBorder(Palette.ink, lineWidth: 2)
            .opacity(companyFlash == id ? 1 : 0)
            .allowsHitTesting(false)
    }

    private func companyTeaserLine(_ teaser: CompanyTeaser) -> some View {
        companyLine(Copy.company_count(Int(teaser.count)),
                    teaser.shared.isEmpty ? nil : Copy.company_shared(teaser.shared.map { categoryName($0).lowercased() }.joined(separator: ", ")))
    }

    /// `lonely` — жанр події, коли компанії ще ніхто не шукає: тоді замість гліфа квиток і порожнє місце поруч.
    private func companyLine(_ title: String, _ detail: String?, lonely: EventCategory? = nil) -> some View {
        HStack(alignment: .center, spacing: Space.md) {
            if let lonely {
                MiniTickets(kind: .pair, genres: [lonely], side: 40)
            } else {
                PoruchIcon(glyph: PoruchIcons.social, size: 20).foregroundStyle(Palette.ink)
                    .frame(width: 40, height: 40).background(Palette.surfaceMuted, in: RoundedRectangle(cornerRadius: Corner.xs, style: .continuous))
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(PoruchFont.cardName).kerning(-0.2).foregroundStyle(Palette.ink)
                    .fixedSize(horizontal: false, vertical: true)
                if let detail {
                    Text(detail).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .accessibilityElement(children: .combine)
    }

    private func companyPersonRow(_ person: CompanyPerson, _ view: DetailScreenState) -> some View {
        let together = person.companionId.flatMap { id in view.companions.first { $0.id == id } }
        let joined = together.map { $0.mine || $0.membership == .approved } ?? false
        let asked = person.theySaidYes && !joined
        var traits: [String] = []
        if !person.shared.isEmpty { traits.append(Copy.company_shared(person.shared.map { categoryName($0).lowercased() }.joined(separator: ", "))) }
        // На великому шрифті дія — під рядком: поруч вона стискала імʼя у вузький стовпець.
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.sm)) : AnyLayout(HStackLayout(alignment: .center, spacing: Space.md))
        return layout {
            Button { openPerson(person.userId) } label: {
                HStack(alignment: .top, spacing: Space.md) {
                    Avatar(name: person.name, url: person.avatarUrl, size: 44)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(person.name).font(PoruchFont.cardName).kerning(-0.2).foregroundStyle(Palette.ink).lineLimit(1)
                        if asked { Text(Copy.company_wants_you).font(PoruchFont.caption).foregroundStyle(Palette.accentText) }
                        if !traits.isEmpty {
                            Text(traits.joined(separator: " · ")).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        }
                        if let bio = person.bio { Text(bio).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary).lineLimit(1) }
                        if let handle = person.instagram { Text(verbatim: "@\(handle)").font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary) }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
            }
            .buttonStyle(PressableStyle(pressedScale: 1))
            .accessibilityElement(children: .combine)
            companyAction(person, together, joined, view)
        }
        .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
        .background(asked ? Palette.accentContainer : Color.clear)
    }

    @ViewBuilder
    private func companyAction(_ person: CompanyPerson, _ together: CompanionCard?, _ joined: Bool, _ view: DetailScreenState) -> some View {
        if joined, let together {
            // Ціль дотику 44 pt, хоч бейдж і менший.
            NavigationLink(value: EventRoute(id: together.id)) {
                StatusBadge(text: Copy.company_together, tone: .success, glyph: PoruchIcons.check).tapTarget()
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Copy.company_open_a11y)
            .accessibilityValue(Copy.company_together)
        } else if let id = person.companionId {
            if together?.membership == .requested { StatusBadge(text: Copy.request_pending, tone: .accent, glyph: PoruchIcons.queue) }
            else if together?.isFull == true { StatusBadge(text: Copy.full) }
            else {
                SecondaryButton(title: Copy.company_ask_in, enabled: !view.mutating) {
                    if !actions.joinCompanion(id: id, signedIn: view.signedIn) { auth = .join }
                }.fixedSize()
            }
        } else if person.saidYes {
            StatusBadge(text: Copy.company_waiting)
        } else {
            SecondaryButton(title: Copy.company_go_together, enabled: !view.mutating) {
                model.app.sayCompanyYes(userId: person.userId)
            }.fixedSize()
        }
    }

    func companionRows(_ view: DetailScreenState) -> some View {
            VStack(spacing: 0) {
                ForEach(Array(view.companions.enumerated()), id: \.element.id) { index, card in
                    if index > 0 { Divider().overlay(Palette.hairline) }
                    let label = sessionLabel(EventSession(id: card.id, startsAt: card.meetAt, timeZone: card.timeZone, cancelled: false))
                    HStack(spacing: Space.md) {
                        NavigationLink(value: EventRoute(id: card.id, morph: "companion/\(card.id)")) {
                            VStack(alignment: .leading, spacing: Space.xs) {
                                Text("\(label.day) · \(label.hour)").font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                                Text(card.meetNote ?? Copy.venue).font(PoruchFont.cardName).kerning(-0.2).foregroundStyle(Palette.ink)
                                    .multilineTextAlignment(.leading).lineLimit(2)
                                Text(Copy.attendees_short("\(card.attendeeCount)", "\(card.capacity)")).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
                        }
                        .buttonStyle(PressableStyle(pressedScale: 1))
                        .accessibilityElement(children: .combine)
                        .morphSource("companion/\(card.id)")
                        if card.mine { StatusBadge(text: Copy.companion_mine, tone: .brand) }
                        else if card.membership == .approved { StatusBadge(text: Copy.going, tone: .success, glyph: PoruchIcons.check) }
                        else if card.membership == .requested { StatusBadge(text: Copy.request_pending, tone: .accent, glyph: PoruchIcons.queue) }
                        else if card.isFull { StatusBadge(text: Copy.full) }
                        else {
                            SecondaryButton(title: Copy.companion_join, enabled: !view.mutating) {
                                if !actions.joinCompanion(id: card.id, signedIn: view.signedIn) { auth = .join }
                            }.fixedSize()
                        }
                    }
                    .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
                }
            }
            .cardSurface()
    }
}
