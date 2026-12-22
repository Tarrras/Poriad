import SwiftUI
import Shared

extension EventDetailView {
    /// Ростер сервер віддає лише своїм; решта бачить тільки організатора.
    func people(_ room: Gathering, _ view: DetailScreenState) -> some View {
        let shown = showAllPeople ? view.attendees : Array(view.attendees.prefix(rosterCollapsed))
        return VStack(alignment: .leading, spacing: Space.sm) {
            if let layout = seatLayout(room) {
                HallSeats(layout: layout, attendees: view.attendees, category: view.event?.category ?? .social)
                Text(seatsLine(room)).font(PoruchFont.ticket(19, .headline)).foregroundStyle(Palette.ink)
                    .accessibilityHidden(true)
                // Імена й фото сервер дає лише тим, хто йде, й організатору.
                if !room.joined, !view.organizer, room.attendeeCount > 0 {
                    Text(Copy.people_names_private).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                }
                Spacer().frame(height: Space.xs)
            }
            CardRows {
                personRow(room.organizerName.isEmpty ? Copy.organizer_short : room.organizerName,
                          avatar: view.organizerAvatar, caption: Copy.organizer_short, userId: room.organizerId, view)
                ForEach(shown, id: \.userId) { person in
                    personRow(person.name.isEmpty ? Copy.chat_member : person.name, avatar: person.avatarUrl, caption: nil, userId: person.userId, view)
                }
                if !showAllPeople && view.attendees.count > rosterCollapsed {
                    CardRow(title: "\(Copy.attendees_show_all) · \(view.attendees.count)", action: { showAllPeople = true })
                }
                if view.hasChat {
                    CardRow(glyph: PoruchIcons.chat, title: Copy.contact_label, subtitle: Copy.chat_open_hint, action: {
                        leaveSheet { writingTo = ChatRoute(id: view.event?.id ?? "", fromDetail: true) }
                    })
                }
                if view.contactURL != nil {
                    // Не в браузер, а на попередження: посилання чуже, ми його не перевіряли.
                    CardRow(glyph: PoruchIcons.link, title: Copy.contact_open, subtitle: Copy.contact_members_hint, action: { leaveSheet { openingContact = true } })
                }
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
                Avatar(name: name, url: avatar, size: 40, paintId: userId)
                VStack(alignment: .leading, spacing: 2) {
                    Text(name).font(PoruchFont.ticket(19, .headline)).foregroundStyle(Palette.ink).lineLimit(1)
                    if let caption { Text(caption).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary) }
                }
                Spacer(minLength: 0)
                PoruchIcon(glyph: PoruchIcons.chevronRight, size: 16).foregroundStyle(Palette.inkTertiary)
            }
            .padding(.vertical, Space.md).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Copy.person_open("\(name)"))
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

    /// «З ким піти»: хто шукає, своє «хочу» й зустрічі, які вже зібрали.
    @ViewBuilder func companySection(_ view: DetailScreenState) -> some View {
        let teaser = view.companyTeaser
        let mine = teaser?.mine == true
        if view.canWantCompany, !view.cancelled {
            if let teaser, teaser.count > 0 { companyTeaserLine(teaser) }
            else if !mine { companyLine(Copy.company_none, Copy.company_none_note, lonely: view.event?.category) }
            if mine {
                HStack(alignment: .center, spacing: Space.md) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(Copy.company_searching).font(PoruchFont.ticket(19, .headline)).foregroundStyle(Palette.ink)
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
                VStack(alignment: .leading, spacing: Space.md) {
                    InkButton(title: Copy.company_want, enabled: !view.mutating, wide: true) {
                        // Гостя спільний шар веде на вхід і ставить намір після нього.
                        model.app.wantCompany()
                        guard !view.signedIn else { return }
                        companyAsked = true
                        leaveSheet { auth = .company }
                    }
                    Text(Copy.company_privacy).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        if !view.companyPeople.isEmpty {
            CardRows { ForEach(view.companyPeople, id: \.userId) { companyPersonRow($0, view) } }
        }
        if !view.companions.isEmpty { companionRows(view) }
        CardRows {
            if view.canInvite, let event = view.event {
                CardRow(glyph: PoruchIcons.personAdd, title: Copy.share_friend, action: { leaveSheet { invite(event) } })
            }
            if view.canSeekCompany {
                CardRow(glyph: PoruchIcons.social, title: Copy.company_by_yourself, subtitle: Copy.company_by_yourself_note, action: {
                    leaveSheet { if view.signedIn { seekingCompany = true } else { auth = .company } }
                })
            }
        }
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
                SheetTile(glyph: PoruchIcons.social)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(PoruchFont.ticket(19, .headline)).foregroundStyle(Palette.ink)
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
                    Avatar(name: person.name, url: person.avatarUrl, size: 44, paintId: person.userId)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(person.name).font(PoruchFont.ticket(19, .headline)).foregroundStyle(Palette.ink).lineLimit(1)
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
        .padding(.vertical, Space.md)
    }

    @ViewBuilder
    private func companyAction(_ person: CompanyPerson, _ together: CompanionCard?, _ joined: Bool, _ view: DetailScreenState) -> some View {
        if joined, let together {
            // Ціль дотику 44 pt, хоч бейдж і менший.
            Button { leaveSheet { matched = EventRoute(id: together.id) } } label: {
                StatusBadge(text: Copy.company_together, tone: .success, glyph: PoruchIcons.check).tapTarget()
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Copy.company_open_a11y)
            .accessibilityValue(Copy.company_together)
        } else if let id = person.companionId {
            if together?.membership == .requested { StatusBadge(text: Copy.request_pending, tone: .accent, glyph: PoruchIcons.queue) }
            else if together?.isFull == true { StatusBadge(text: Copy.full) }
            else {
                inkAction(Copy.company_ask_in, view) { if !actions.joinCompanion(id: id, signedIn: view.signedIn) { auth = .join } }
            }
        } else if person.saidYes {
            StatusBadge(text: Copy.company_waiting)
        } else {
            inkAction(Copy.company_go_together, view) { model.app.sayCompanyYes(userId: person.userId) }
        }
    }

    /// Дія в рядку людини чи на квитку зустрічі.
    private func inkAction(_ title: String, _ view: DetailScreenState, face: Color = Palette.ink, print: Color = Palette.canvas,
                           action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(PoruchFont.ticket(17, .callout)).foregroundStyle(print)
                .padding(.horizontal, 14).frame(minHeight: 44)
                .background(face, in: RoundedRectangle(cornerRadius: Corner.sm, style: .continuous))
        }
        .buttonStyle(PressableStyle()).disabled(view.mutating).fixedSize()
    }

    /// Зустріч на цю подію — теж подія: час на корінці.
    func companionRows(_ view: DetailScreenState) -> some View {
        VStack(spacing: 10) {
            ForEach(view.companions, id: \.id) { card in
                let label = sessionLabel(EventSession(id: card.id, startsAt: card.meetAt, timeZone: card.timeZone, cancelled: false))
                let category = view.event?.category ?? .social
                StubTicket(paint: softPaint(categoryStub(category), Palette.cardPaper), stub: 88, radius: 18, face: Palette.cardPaper) {
                    VStack(spacing: 4) {
                        Text(label.hour).font(PoruchFont.figure(26, .title)).monospacedDigit().lineLimit(1)
                        Text(label.day.uppercased()).font(PoruchFont.ticket(12, .caption)).kerning(0.5).lineLimit(2).multilineTextAlignment(.center)
                    }
                    .foregroundStyle(Palette.paperInk).minimumScaleFactor(0.6).padding(.horizontal, Space.xs)
                    .accessibilityHidden(true)
                } content: {
                    let layout = typeSize.isAccessibilitySize
                        ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.sm)) : AnyLayout(HStackLayout(spacing: Space.md))
                    layout {
                        Button { leaveSheet { matched = EventRoute(id: card.id) } } label: {
                            VStack(alignment: .leading, spacing: Space.xs) {
                                Text(card.meetNote ?? Copy.venue).font(PoruchFont.button).foregroundStyle(Palette.paperInk)
                                    .multilineTextAlignment(.leading).lineLimit(2)
                                Text(Copy.attendees_short("\(card.attendeeCount)", "\(card.capacity)")).font(PoruchFont.caption)
                                    .foregroundStyle(Palette.paperInkSoft)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
                        }
                        .buttonStyle(PressableStyle(pressedScale: 1))
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel("\(label.day), \(label.hour), \(card.meetNote ?? Copy.venue), " + Copy.attendees_short("\(card.attendeeCount)", "\(card.capacity)"))
                        if card.mine { StatusBadge(text: Copy.companion_mine, tone: .brand) }
                        else if card.membership == .approved { StatusBadge(text: Copy.going, tone: .success, glyph: PoruchIcons.check) }
                        else if card.membership == .requested { StatusBadge(text: Copy.request_pending, tone: .accent, glyph: PoruchIcons.queue) }
                        else if card.isFull { StatusBadge(text: Copy.full) }
                        else {
                            inkAction(Copy.companion_join, view, face: Palette.paperInk, print: Palette.paper) {
                                if !actions.joinCompanion(id: card.id, signedIn: view.signedIn) { auth = .join }
                            }
                        }
                    }
                    .padding(.leading, 18).padding(.trailing, Space.md).padding(.vertical, Space.md)
                }
                .fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}
