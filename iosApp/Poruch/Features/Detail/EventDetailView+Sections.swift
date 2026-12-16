import SwiftUI
import PhotosUI
import EventKit
import Shared

extension EventDetailView {
    /// Великий квиток; фото й відео — окремим блоком під ним.
    func hero(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(spacing: Space.lg) {
            DetailTicket(event: event, view: view, state: coverState(event, view), stampHit: stampHit)
            if event.media.isEmpty, event.hasCover {
                EventThumbnail(event: event, maxDimension: 420, fill: true)
                    .frame(height: 260).frame(maxWidth: .infinity)
                    .clipShape(RoundedRectangle(cornerRadius: Corner.lg, style: .continuous))
            } else if !event.media.isEmpty {
                MediaCarousel(media: event.media, scroll: scroll)
                    .frame(height: 260)
                    .clipShape(RoundedRectangle(cornerRadius: Corner.lg, style: .continuous))
                    .overlay(alignment: .bottom) {
                        if event.media.count > 1 { MediaDots(count: event.media.count, scroll: scroll).padding(.bottom, Space.md) }
                    }
            }
        }
        .padding(.horizontal, Space.md)
    }

    func coverState(_ event: Event, _ view: DetailScreenState) -> (String, BadgeTone, PoruchGlyph?)? {
        if view.cancelled { return (Copy.cancelled_short, .danger, nil) }
        if let listing = view.listing { return listingStamp(listing) }
        if view.organizer, view.room?.linkOnly == true { return (Copy.link_only_stamp, .neutral, PoruchIcons.link) }
        if view.organizer { return (Copy.you_organize, .neutral, nil) }
        if view.ended { return view.room?.joined == true ? (Copy.went, .neutral, PoruchIcons.check) : nil }
        if view.room?.joined == true { return (Copy.going, .success, PoruchIcons.check) }
        if view.waitlisted { return (Copy.in_queue, .accent, PoruchIcons.queue) }
        if view.room?.awaitingApproval == true { return (view.payOnline ? Copy.stamp_pay : Copy.request_pending, .accent, PoruchIcons.queue) }
        if eventScarce(event), let room = view.room { return (Copy.seats_left("\(room.seatsLeft)"), .accent, nil) }
        return nil
    }

    /// Афіша завжди підписана джерелом: атрибуція обов'язкова.
    func coverMeta(_ event: Event, _ view: DetailScreenState) -> String {
        var parts = [categoryName(event.category)]
        if let listing = view.listing {
            parts.append(listing.badge)
        }
        return parts.filter { !$0.isEmpty }.joined(separator: " · ")
    }

    func restrictions(_ room: Gathering) -> some View {
        HStack(spacing: Space.sm) {
            if let limit = ageLimitLabel(room) { StatusBadge(text: limit, tone: .brand, glyph: PoruchIcons.person) }
            if room.approvalRequired { StatusBadge(text: Copy.approval_badge, tone: .neutral, glyph: PoruchIcons.lock) }
        }
    }

    func sessionRail(_ event: Event, _ sessions: [EventSession]) -> some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            SectionHeader(title: Copy.sessions_title)
            ScrollViewReader { proxy in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: Space.sm) {
                        ForEach(sessions, id: \.id) { session in
                            sessionChip(session, selected: session.id == event.id).id(session.id)
                        }
                    }
                }
                .railContentPadding()
                .padding(.horizontal, -Space.page)
                .onAppear { proxy.scrollTo(event.id, anchor: .center) }
            }
        }
        // Без zIndex дотики до стрічки перехоплює сусідня секція.
        .zIndex(1)
    }

    func sessionChip(_ session: EventSession, selected: Bool) -> some View {
        let label = sessionLabel(session)
        let started = parseEventDate(session.startsAt).map { $0 <= Date() } ?? false
        let status = session.cancelled ? Copy.cancelled_short : started ? Copy.session_started : nil
        return Button {
            if !selected { screen.pickSession(session.id) }
        } label: {
            VStack(alignment: .leading, spacing: 2) {
                Text(label.day).font(PoruchFont.caption).lineLimit(1)
                    .foregroundStyle(selected ? Palette.surface.opacity(0.8) : Palette.inkSecondary)
                Text(label.hour).font(PoruchFont.cardName).strikethrough(session.cancelled)
                    .foregroundStyle(selected ? Palette.surface : Palette.ink)
                if let status {
                    Text(status).font(PoruchFont.caption).lineLimit(1)
                        .foregroundStyle(session.cancelled ? Palette.danger : selected ? Palette.surface.opacity(0.8) : Palette.inkTertiary)
                }
            }
            .padding(.horizontal, Space.md).padding(.vertical, Space.sm)
            .frame(minWidth: 96, alignment: .leading)
            .background(selected ? Palette.ink : Palette.surface,
                        in: RoundedRectangle(cornerRadius: Corner.sm, style: .continuous))
            .opacity(session.cancelled && !selected ? 0.6 : 1)
        }
        .buttonStyle(PressableStyle())
        .accessibilityLabel([label.day, label.hour, status].compactMap { $0 }.joined(separator: ", "))
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    func lineup(_ event: Event) -> some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            SectionHeader(title: Copy.lineup_title)
            FlowLayout(spacing: Space.sm) {
                ForEach(event.artists, id: \.id) { artist in
                    NavigationLink(value: ArtistRoute(id: artist.id, name: artist.name, kind: artist.kind)) {
                        Text(artist.role == .host ? Copy.artist_host("\(artist.name)") : artist.name)
                            .font(PoruchFont.label).foregroundStyle(Palette.ink)
                            .padding(.horizontal, Space.lg).frame(minHeight: 44)
                            .background(Palette.surface, in: Capsule())
                            .contentShape(Capsule())
                    }
                    .buttonStyle(PressableStyle())
                }
            }
        }
    }

    @ViewBuilder
    func radarRow(_ view: DetailScreenState) -> some View {
        if !view.radarLineup.isEmpty {
            VStack(alignment: .leading, spacing: Space.md) {
                Text(Copy.radar_hint).font(PoruchFont.subhead).foregroundStyle(Palette.ink)
                    .fixedSize(horizontal: false, vertical: true)
                FlowLayout(spacing: Space.sm) {
                    ForEach(view.radarLineup, id: \.artist.id) { row in
                        RadarChip(name: row.artist.name, on: row.following, offFill: Palette.surfaceMuted, off: PoruchIcons.bell) {
                            if row.following {
                                model.app.setFollowing(kind: .artist, targetId: row.artist.id, name: row.artist.name, following: false)
                            } else {
                                model.app.followArtist(artistId: row.artist.id, name: row.artist.name, from: "hint")
                            }
                        }
                    }
                }
            }
            .padding(.horizontal, Space.lg).padding(.vertical, Space.md).frame(maxWidth: .infinity, alignment: .leading)
            .cardSurface()
        }
    }

    func facts(_ event: Event) -> some View {
        var cells: [(String, String)] = [
            (Copy.date, eventDate(event)),
            (Copy.where, [event.city, addressText(event)].filter { !$0.isEmpty }.joined(separator: " · "))
        ]
        if let room = event.gathering {
            cells.append((Copy.organizer_short, room.organizerName.isEmpty ? Copy.organizer_short : room.organizerName))
            cells.append((Copy.capacity_label, Copy.attendees_short("\(room.attendeeCount)", "\(room.capacity)")))
            if let price = gatheringPrice(room) { cells.append((Copy.price_fact, price)) }
        }
        return LazyVGrid(columns: [GridItem(.flexible(), alignment: .topLeading), GridItem(.flexible(), alignment: .topLeading)], spacing: Space.xl) {
            ForEach(Array(cells.enumerated()), id: \.offset) { _, cell in
                VStack(alignment: .leading, spacing: Space.xs) {
                    Text(cell.0.uppercased()).font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                    if cell.0 == Copy.price_fact {
                        HStack(spacing: Space.xs) {
                            Text(cell.1).font(PoruchFont.title3).foregroundStyle(Palette.ink)
                            Button { payInfoShown = true } label: {
                                // Ціль дотику 44 pt — формою, не рамкою: рамка розсунула б рядок ціни.
                                PoruchIcon(glyph: PoruchIcons.info, size: 18).foregroundStyle(Palette.inkSecondary)
                                    .contentShape(Rectangle().inset(by: -13))
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(Copy.pay_info_a11y)
                            .popover(isPresented: $payInfoShown, arrowEdge: .bottom) {
                                Text(event.gathering?.payOnline == true ? [Copy.price_pay_online_hint, refundText(event.gathering?.refundPolicy)].compactMap { $0 }.joined(separator: " ")
                                    : event.gathering?.prepay == true ? Copy.price_prepay_hint : Copy.price_pay_hint)
                                    .font(PoruchFont.subhead).foregroundStyle(Palette.ink)
                                    .fixedSize(horizontal: false, vertical: true)
                                    .frame(maxWidth: 280, alignment: .leading)
                                    .padding(Space.lg)
                                    .presentationCompactAdaptation(.popover)
                            }
                        }
                        if let room = event.gathering {
                            Text(payWhenText(room)).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        }
                    } else {
                        Text(cell.1).font(PoruchFont.title3).foregroundStyle(Palette.ink).fixedSize(horizontal: false, vertical: true)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityElement(children: .combine)
            }
        }.padding(Space.xl).cardSurface()
    }

    /// Ростер сервер віддає лише своїм; решта бачить тільки організатора.
    func people(_ room: Gathering, _ view: DetailScreenState) -> some View {
        let organizerAvatar = view.organizerAvatar
        let shown = showAllPeople ? view.attendees : Array(view.attendees.prefix(rosterCollapsed))
        return VStack(alignment: .leading, spacing: Space.sm) {
            SectionHeader(title: Copy.detail_who_goes)
            if let layout = seatLayout(room) {
                SeatDots(layout: layout, category: view.event?.category ?? .social, mine: room.joined ? max(Int(room.attendeeCount - room.outside) - 1, 0) : nil)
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

    func addressText(_ event: Event) -> String {
        guard event.addressLocked else { return event.address }
        return event.gathering?.approvalRequired == true ? Copy.address_after_approval : Copy.address_after_join
    }

    func externalActions(_ event: Event, _ view: DetailScreenState) -> some View {
        HStack(alignment: .top, spacing: Space.sm) {
            Button { actions.openCalendar() } label: {
                RoundAction(title: Copy.calendar_short, enabled: !view.cancelled) { PoruchIcon(glyph: PoruchIcons.calendar, size: 20) }
            }.buttonStyle(PressableStyle()).disabled(view.cancelled)
            if !event.addressLocked {
                Button { SystemActions.openInMaps(event) } label: {
                    RoundAction(title: Copy.rate_tag_route) { PoruchIcon(glyph: PoruchIcons.directions, size: 20) }
                }.buttonStyle(PressableStyle())
            }
            if sharesOnPanel(view) {
                // Поширення — на панелі дії.
            } else if view.canInvite && view.shareMode == .promote {
                Button { threadsEvent = event } label: {
                    RoundAction(title: Copy.share_promote, enabled: screen.detailsLoaded && threadsEvent == nil) {
                        if threadsEvent != nil { ProgressView() } else { PoruchIcon(glyph: PoruchIcons.share, size: 20) }
                    }
                }.buttonStyle(PressableStyle())
                .disabled(!screen.detailsLoaded || threadsEvent != nil)
            } else if view.canInvite {
                Button { invite(event) } label: {
                    RoundAction(title: Copy.share_friend) {
                        if inviting { ProgressView() } else { PoruchIcon(glyph: PoruchIcons.personAdd, size: 20) }
                    }
                }.buttonStyle(PressableStyle())
                .coachTarget(view.signedIn ? .invite : nil)
            } else {
                ShareLink(item: SystemActions.shareText(for: event)) {
                    RoundAction(title: Copy.share) { PoruchIcon(glyph: PoruchIcons.share, size: 20) }
                }.buttonStyle(PressableStyle())
                .simultaneousGesture(TapGesture().onEnded { model.app.eventShared() })
            }
            if !event.addressLocked {
                Button { screen.handedOff = true; model.app.selectEvent(id: screen.cardID()); openMap() } label: {
                    RoundAction(title: Copy.on_map) { PoruchIcon(glyph: PoruchIcons.map, size: 20) }
                }.buttonStyle(PressableStyle())
            }
        }
    }

    /// Посилання дає спільний шар, і він же рахує `share`.
    func invite(_ event: Event) {
        guard !inviting else { return }
        inviting = true
        Task {
            let link = (try? await model.app.inviteLink(eventId: event.id)) ?? EventLinks.shared.url(eventId: event.id)
            inviting = false
            sharing = ShareText(text: SystemActions.inviteText(for: event, link: link))
        }
    }

    func venue(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            SectionHeader(title: event.isCommunity ? Copy.venue : Copy.rate_tag_place)
            ZStack(alignment: .bottomTrailing) {
                EventMapSnapshot(latitude: event.latitude, longitude: event.longitude, category: event.category)
                .frame(height: 180)
                .clipShape(RoundedRectangle(cornerRadius: Corner.md, style: .continuous))
                .allowsHitTesting(false)
                StatusBadge(text: Copy.show_map, tone: .neutral, glyph: PoruchIcons.map).padding(Space.sm)
            }
            .contentShape(Rectangle())
            .onTapGesture {
                // Вибір до переходу, щоб мапа навелась. Без `dismiss()`: деталі закриває `openMap` разом зі стеком, а pop лише верхніх показував нижчі, і їхній `.task` знову обирав свою подію.
                model.app.selectEvent(id: model.app.cardIdOf(id: event.id))
                screen.handedOff = true; openMap()
            }
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isButton)
            .accessibilityLabel(Copy.show_map)
            if FollowRules.shared.canFollowPlace(event: event), let placeId = event.placeId {
                followPlace(event, placeId, view)
            }
        }
    }

    func followPlace(_ event: Event, _ placeId: String, _ view: DetailScreenState) -> some View {
        let following = view.followingPlace
        return HStack(spacing: Space.md) {
            VStack(alignment: .leading, spacing: 2) {
                Text(event.placeLabel).font(PoruchFont.cardName).kerning(-0.2).foregroundStyle(Palette.ink)
                    .multilineTextAlignment(.leading).lineLimit(2)
                Text(Copy.follow_place_hint).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
            }
            Spacer(minLength: Space.sm)
            FollowPill(following: following) {
                guard view.signedIn else { auth = .follow; return }
                model.app.setFollowing(kind: .place, targetId: placeId, name: event.placeLabel, following: !following)
            }
        }
        .padding(.horizontal, Space.lg).padding(.vertical, Space.md).frame(maxWidth: .infinity, alignment: .leading)
        .cardSurface()
    }

    /// Правила Мінкульту вимагають заздалегідь казати учасникам про найближче укриття. Нема даних міста — нема секції.
    @ViewBuilder
    func safety() -> some View {
        let shelters = screen.state.safety?.shelters ?? []
        let curfew = screen.state.curfew
        if !shelters.isEmpty || curfew != nil {
            VStack(alignment: .leading, spacing: Space.sm) {
                SectionHeader(title: Copy.safety_title)
                VStack(spacing: 0) {
                    if let curfew {
                        let tight = curfew.minutesLeft <= 60
                        HStack(spacing: Space.md) {
                            PoruchIcon(glyph: PoruchIcons.moon, size: 19)
                            Text(curfew.minutesLeft == 0
                                 ? Copy.curfew_during("\(curfew.endsAt)", "\(curfew.curfew.starts)")
                                 : Copy.curfew_left("\(curfew.endsAt)", "\(curfew.curfew.starts)", "\(durationWords(Int(curfew.minutesLeft)))"))
                                .font(PoruchFont.bodyText).multilineTextAlignment(.leading)
                            Spacer(minLength: 0)
                        }
                        .foregroundStyle(tight ? Palette.danger : Palette.inkSecondary)
                        .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
                    }
                    ForEach(Array(shelters.enumerated()), id: \.offset) { index, shelter in
                        if index > 0 || curfew != nil { Divider().overlay(Palette.hairline) }
                        Button { SystemActions.openInMaps(latitude: shelter.latitude, longitude: shelter.longitude, label: shelter.address) } label: {
                            HStack(spacing: Space.md) {
                                PoruchIcon(glyph: shelter.kind == .metro ? PoruchIcons.subway : PoruchIcons.shield, size: 20)
                                    .font(.system(size: 16, weight: .semibold)).foregroundStyle(Palette.inkTertiary)
                                VStack(alignment: .leading, spacing: Space.xs) {
                                    Text(Copy.shelter_kind_distance("\(shelterLabel(shelter.kind))", "\(shelter.distanceMeters)"))
                                        .font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                                    Text(shelter.address).font(PoruchFont.cardName).kerning(-0.2).foregroundStyle(Palette.ink)
                                        .multilineTextAlignment(.leading).lineLimit(2)
                                    let extras = [shelter.hours, shelter.accessible ? Copy.shelter_accessible : nil].compactMap { $0 }
                                    if !extras.isEmpty {
                                        Text(extras.joined(separator: " · ")).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                                    }
                                }
                                Spacer(minLength: 0)
                                PoruchIcon(glyph: PoruchIcons.chevronRight, size: 15).foregroundStyle(Palette.inkTertiary)
                            }
                            .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(PressableStyle())
                        .accessibilityElement(children: .combine)
                        .accessibilityHint(Copy.a11y_route_shelter)
                    }
                }
                .cardSurface()
                // Ліцензія CC BY вимагає вказати джерело.
                if !shelters.isEmpty {
                    Text(Copy.shelters_source)
                        .font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
                }
            }
        }
    }

    func shelterLabel(_ kind: ShelterKind) -> String {
        switch kind {
        case .metro: Copy.shelter_metro
        case .underpass: Copy.shelter_underpass
        case .parking: Copy.shelter_parking
        default: Copy.shelter_basement
        }
    }

    func durationWords(_ minutes: Int) -> String {
        let hours = minutes / 60, rest = minutes % 60
        if hours == 0 { return Copy.duration_minutes("\(rest)") }
        return rest == 0 ? Copy.duration_hours("\(hours)") : Copy.duration_hours("\(hours)") + " " + Copy.duration_minutes("\(rest)")
    }

    /// Окремий екран поверх, а не підміна: «назад» має повертати сюди.
    func othersHereSection(_ othersHere: [EventIndexEntry], placeName: String?) -> some View {
        // Значенням, не через `self`: вигляд `Equatable` за id, тож замикання, що читає лише `self.showOthersHere`, SwiftUI вважає незмінним.
        let expanded = showOthersHere
        return VStack(alignment: .leading, spacing: Space.sm) {
            Button { withMotion { showOthersHere.toggle() } } label: {
                HStack(spacing: Space.sm) {
                    Text(placeName.map { Copy.others_here_at("\($0)") } ?? Copy.others_here).font(PoruchFont.brandTitle2).kerning(-0.2)
                        .foregroundStyle(Palette.ink).multilineTextAlignment(.leading)
                    Spacer(minLength: Space.sm)
                    Text("\(othersHere.count)").font(PoruchFont.label).foregroundStyle(Palette.inkSecondary).monospacedDigit()
                    PoruchIcon(glyph: PoruchIcons.chevronDown, size: 16).foregroundStyle(Palette.inkTertiary)
                        .rotationEffect(.degrees(expanded ? 180 : 0))
                }
                .frame(minHeight: 44).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityValue(showOthersHere ? Copy.expanded : Copy.collapsed)
            .accessibilityHint(Copy.a11y_events_count("\(othersHere.count)"))
            if showOthersHere { othersHereList(othersHere) }
        }
    }

    func othersHereList(_ othersHere: [EventIndexEntry]) -> some View {
            VStack(spacing: 0) {
                ForEach(othersHere, id: \.id) { other in
                    let label = sessionLabel(EventSession(id: other.id, startsAt: other.startsAt, timeZone: other.timeZone, cancelled: false))
                    NavigationLink(value: EventRoute(id: other.id, morph: "here/\(other.id)")) {
                        HStack(spacing: Space.md) {
                            VStack(alignment: .leading, spacing: Space.xs) {
                                Text("\(label.day) · \(label.hour)").font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                                Text(TitleRules.shared.display(title: other.title)).font(PoruchFont.brandTitle3).kerning(-0.1).foregroundStyle(Palette.ink)
                                    .multilineTextAlignment(.leading).lineLimit(2)
                            }
                            Spacer(minLength: 0)
                            PoruchIcon(glyph: PoruchIcons.chevronRight, size: 15).foregroundStyle(Palette.inkTertiary)
                        }
                        .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(PressableStyle())
                    .accessibilityElement(children: .combine)
                    .morphSource("here/\(other.id)")
                }
            }
            .cardSurface()
    }

    /// Кнопка веде на попередження, а не в браузер: посилання чуже, ми його не перевіряли.
    func contact(_ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            SectionHeader(title: Copy.contact_section)
            if view.hasChat {
                NavigationLink(value: ChatRoute(id: view.event?.id ?? "")) {
                    HStack(spacing: Space.sm) {
                        PoruchIcon(glyph: PoruchIcons.chat, size: 18)
                        Text(Copy.contact_label).font(PoruchFont.button).lineLimit(1)
                    }
                    .foregroundStyle(Palette.ink)
                    .padding(.horizontal, Space.xxl).frame(height: 52).frame(maxWidth: .infinity)
                    .background(Palette.brandContainer, in: buttonShape)
                }
                .buttonStyle(PressableStyle())
                Text(Copy.chat_open_hint)
                    .font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
            }
            if view.contactURL != nil {
                SecondaryButton(title: Copy.contact_open, glyph: PoruchIcons.link) { openingContact = true }
                    .frame(maxWidth: .infinity)
                Text(Copy.contact_members_hint)
                    .font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
            }
        }
    }

    func askOrganizer(_ view: DetailScreenState) -> some View {
        let mine = view.myQuestion
        let label = HStack(spacing: Space.sm) {
            PoruchIcon(glyph: PoruchIcons.chat, size: 18)
            Text(mine == nil ? Copy.ask_organizer : Copy.ask_organizer_mine).font(PoruchFont.button).lineLimit(2)
            if let mine, mine.unread > 0 { CountBadge(count: Int(mine.unread)) }
        }
        .foregroundStyle(Palette.ink)
        .padding(.horizontal, Space.xxl).padding(.vertical, Space.sm).frame(minHeight: 52).frame(maxWidth: .infinity)
        .background(Palette.brandContainer, in: buttonShape)
        let note: String
        if let mine { note = mine.unread > 0 || !mine.lastMine ? Copy.ask_organizer_answered : Copy.ask_organizer_waiting }
        else { note = Copy.ask_organizer_hint }
        return VStack(alignment: .leading, spacing: Space.sm) {
            if view.signedIn, let me = view.userId {
                NavigationLink(value: ChatRoute(id: view.event?.id ?? "", thread: me)) { label }.buttonStyle(PressableStyle())
            } else {
                Button { auth = .general } label: { label }.buttonStyle(PressableStyle())
            }
            Text(note).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
        }
        .accessibilityElement(children: .combine)
    }

    func questions(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            SectionHeader(title: Copy.questions_section)
            GroupedRows {
                ForEach(Array(view.questionsWithoutRequests.enumerated()), id: \.element.askerId) { index, question in
                    if index > 0 { Divider().overlay(Palette.hairline).padding(.leading, Space.lg + 40 + Space.md) }
                    NavigationLink(value: ChatRoute(id: event.id, thread: question.askerId)) {
                        HStack(spacing: Space.md) {
                            let name = question.askerName.isEmpty ? Copy.chat_member : question.askerName
                            Avatar(name: name, url: question.askerAvatar, size: 40)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(name).font(PoruchFont.cardName).foregroundStyle(Palette.ink).lineLimit(1)
                                Text(question.lastMine ? "\(Copy.chat_you): \(question.lastBody)" : question.lastBody)
                                    .font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).lineLimit(2)
                            }
                            Spacer(minLength: 0)
                            if question.unread > 0 { CountBadge(count: Int(question.unread)) }
                            PoruchIcon(glyph: PoruchIcons.chevronRight, size: 15).foregroundStyle(Palette.inkTertiary)
                        }
                        .padding(.horizontal, Space.lg).padding(.vertical, Space.md).contentShape(Rectangle())
                    }
                    .buttonStyle(PressableStyle())
                    .accessibilityElement(children: .combine)
                }
            }
            Text(Copy.questions_section_hint).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
        }
    }

    func joinRequests(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.md) {
            SectionHeader(title: Copy.request_notification_channel)
            ForEach(view.requests, id: \.userId) { person in
                VStack(alignment: .leading, spacing: Space.md) {
                    Button { openPerson(person.userId) } label: {
                        HStack(spacing: Space.md) {
                            Avatar(name: person.name, url: person.avatarUrl, size: 36)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(person.name.isEmpty ? Copy.chat_member : person.name)
                                    .font(PoruchFont.cardName).foregroundStyle(Palette.ink).lineLimit(2)
                                if view.payOnline && view.proofInThread(userId: person.userId) {
                                    Text(Copy.pay_proof_sent).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                                }
                            }
                            Spacer(minLength: 0)
                        }.contentShape(Rectangle())
                    }.buttonStyle(.plain).accessibilityLabel(Copy.person_open("\(person.name)"))
                    .accessibilityValue(view.payOnline && view.proofInThread(userId: person.userId) ? Copy.pay_proof_sent : "")
                    HStack(spacing: Space.md) {
                        Spacer(minLength: 0)
                        // Поля й тло — у мітці: поза міткою SwiftUI зараховує до дотику лише саме слово.
                        Button { declining = person } label: {
                            Text(Copy.decline).font(PoruchFont.button).foregroundStyle(Palette.inkSecondary).lineLimit(1).fixedSize()
                                .tapTarget()
                        }.buttonStyle(.plain)
                        if view.payOnline {
                            let unread = Int(view.unreadInThread(userId: person.userId))
                            Button { writingTo = ChatRoute(id: event.id, thread: person.userId) } label: {
                                HStack(spacing: Space.xs) {
                                    Text(Copy.request_chat).font(PoruchFont.button).foregroundStyle(Palette.onBrand).lineLimit(1).fixedSize()
                                    if unread > 0 { CountBadge(count: unread) }
                                }
                                .padding(.horizontal, Space.lg).frame(height: 40)
                                .background(Palette.brand, in: buttonShape)
                                .tapTarget()
                            }.buttonStyle(PressableStyle())
                            // Лічильник прихований від VoiceOver: кажемо його в назві кнопки разом з іменем.
                            .accessibilityLabel(unread > 0 ? "\(Copy.thread_with(person.name)), \(Copy.unread_messages_a11y("\(unread)"))" : Copy.thread_with(person.name))
                        } else {
                            Button { model.app.approveMember(eventId: event.id, userId: person.userId) } label: {
                                Text(Copy.approve).font(PoruchFont.button).foregroundStyle(Palette.onBrand).lineLimit(1).fixedSize()
                                    .padding(.horizontal, Space.lg).frame(height: 40)
                                    .background(Palette.brand, in: buttonShape)
                                    .tapTarget()
                            }.buttonStyle(PressableStyle())
                        }
                    }
                }.padding(Space.lg).frame(maxWidth: .infinity, alignment: .leading).cardSurface()
            }
        }
    }

    func safetyActions(_ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.md) {
            Divider().overlay(Palette.hairline)
            HStack(spacing: Space.lg) {
                Button { if view.signedIn { reporting = .event } else { auth = .general } } label: { Text(Copy.chat_report).tapTarget() }
                if view.event?.organizerId != nil {
                    Button { if view.signedIn { blocking = true } else { auth = .general } } label: { Text(Copy.block_user).tapTarget() }
                }
                Spacer(minLength: 0)
            }.font(PoruchFont.button).foregroundStyle(Palette.inkSecondary)
        }
    }

    func organizerActions(_ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.md) {
            Divider().overlay(Palette.hairline)
            // Супутник і почату подію сервер правити не дає: лишається скасувати.
            let editable = view.companionOf == nil && !view.started
            if view.canMoveMeet, let event = view.event {
                SecondaryButton(title: Copy.meet_change, glyph: PoruchIcons.clock) { movingMeet = MeetTarget(at: event.startsAt) }
            }
            HStack(spacing: Space.md) {
                // Лише з повними деталями: з картки (`media = []`) правка стерла б фото й відео.
                if editable { SecondaryButton(title: Copy.edit, glyph: PoruchIcons.edit, enabled: screen.detailsLoaded) { editing = true } }
                SecondaryButton(title: Copy.delete_account_cancel, glyph: PoruchIcons.close, tone: Palette.danger) { cancelling = true }
            }
        }
    }

    /// Корінець-панель з превʼю: кремовий друк, пунктир відриву вгорі, без бічного корінця.
    func stickyBar(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.md) {
            if view.canWantCompany || view.canSeekCompany {
                // На великому шрифті — одне під одним: кнопка з fixedSize розпирала панель ширше за екран.
                if typeSize.isAccessibilitySize {
                    summary(view)
                    if view.action != .none { secondaryAction(event, view) }
                } else {
                    HStack(spacing: Space.md) {
                        summary(view)
                        Spacer(minLength: 0)
                        if view.action != .none { secondaryAction(event, view).fixedSize(horizontal: true, vertical: false) }
                    }
                }
            } else {
                let layout = typeSize.isAccessibilitySize
                    ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.md)) : AnyLayout(HStackLayout(spacing: Space.md))
                layout {
                    summary(view).frame(maxWidth: .infinity, alignment: .leading)
                    HStack(spacing: Space.md) {
                        if view.hasChat, view.action == .leave || view.action == .organizer {
                            NavigationLink(value: ChatRoute(id: event.id)) {
                                PoruchIcon(glyph: PoruchIcons.chat, size: 22).foregroundStyle(Palette.ink)
                                    .frame(width: 52, height: 52)
                                    .background(Palette.canvas, in: RoundedRectangle(cornerRadius: Corner.md, style: .continuous))
                                    .overlay(RoundedRectangle(cornerRadius: Corner.md, style: .continuous).strokeBorder(Palette.hairline, lineWidth: 1))
                            }
                            .buttonStyle(PressableStyle())
                            .accessibilityLabel(Copy.contact_label)
                        }
                        if view.action != .none { primaryAction(event, view) }
                    }
                }
            }
            if view.canWantCompany && view.companyTeaser?.mine == true {
                companySearchingRow(view)
            } else if view.canWantCompany {
                // На великому шрифті без гліфа: поруч із корінцем напис обрізався.
                OutlineButton(title: Copy.company_want, glyph: typeSize.isAccessibilitySize ? nil : PoruchIcons.social, enabled: !view.mutating) {
                    // Гостя спільний шар веде на вхід і ставить намір після нього.
                    model.app.wantCompany()
                    companyAsked = true
                    if !view.signedIn { auth = .company }
                }
                .coachTarget(.companion)
            }
        }
        // Б'є лише щойно зроблений запис, а не стан, з яким екран відкрили.
        .onChange(of: participationStamp(view)?.0) { _, stamp in
            guard stamp != nil, joinTapped else { return }
            joinTapped = false
            stampHit += 1
        }
        .padding(.top, 20).padding(.bottom, 16).padding(.leading, 18).padding(.trailing, 14)
        .background(Palette.surfaceRaised, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: 24, style: .continuous).strokeBorder(Palette.hairline, lineWidth: scheme == .dark ? 1 : 0)
        }
        .overlay(alignment: .top) { PaperPerforation(color: Palette.hairline).padding(.horizontal, 22).padding(.top, 6) }
        .shadow(color: .black.opacity(0.3), radius: 15, y: 10)
        .padding(.horizontal, 10)
        .confirmationDialog(Copy.leave, isPresented: $confirmingLeave, titleVisibility: .hidden) {
            Button(Copy.leave, role: .destructive) { _ = actions.perform(.leave, on: event, signedIn: view.signedIn) }
        }
    }
}

extension EventDetailView {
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

    @ViewBuilder func primaryAction(_ event: Event, _ view: DetailScreenState) -> some View {
        if view.opensPaymentChat, let me = view.userId {
            SecondaryButton(title: Copy.pay_chat_open, glyph: PoruchIcons.chat, lines: 3) { writingTo = ChatRoute(id: event.id, thread: me) }
                .frame(maxWidth: .infinity)
                .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        } else if sharesOnPanel(view) {
            if view.shareMode == .promote {
                PrimaryButton(
                    title: Copy.share_promote, glyph: PoruchIcons.share,
                    loading: threadsEvent != nil, enabled: screen.detailsLoaded && threadsEvent == nil
                ) { threadsEvent = event }
            } else {
                // «Лише за посиланням»: особисте посилання другу, як на Android.
                PrimaryButton(title: Copy.share_friend, glyph: PoruchIcons.personAdd, loading: inviting) { invite(event) }
            }
        } else if view.action == .leave {
            GoButton(going: true, loading: view.mutating) { confirmingLeave = true }
        } else if view.action == .join {
            GoButton(going: false, loading: view.mutating, enabled: !view.mutating) {
                if actions.perform(view.action, on: event, signedIn: view.signedIn) { joinTapped = true } else { auth = .join }
            }
        } else if participationStamp(view) != nil {
            SecondaryButton(title: view.action.title, enabled: view.action.isEnabled && !view.mutating, lines: 3) {
                if !actions.perform(view.action, on: event, signedIn: view.signedIn) { auth = .join }
            }
            .frame(maxWidth: .infinity)
            // На AX3 напис поруч із корінцем обрізався; до AX1 вміщається в три рядки.
            .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        } else {
            PrimaryButton(title: view.action.title, loading: view.mutating, enabled: view.action.isEnabled && !view.mutating) {
                let joining = view.action == .join || view.action == .request || view.action == .joinWaitlist
                // Прапорець — лише коли запит справді пішов: штамп після входу гостя — не його дотик.
                if view.payOnline && view.action == .request && view.signedIn { payTermsFor = PayTermsTarget(event: event); return }
                if actions.perform(view.action, on: event, signedIn: view.signedIn) {
                    joinTapped = joining
                    if view.payOnline && view.action == .request, let me = view.userId { writingTo = ChatRoute(id: event.id, thread: me) }
                } else { auth = .join }
            }
        }
    }

    func sharesOnPanel(_ view: DetailScreenState) -> Bool {
        view.action == .organizer && view.canInvite
    }

    func participationStamp(_ view: DetailScreenState) -> (String, BadgeTone, PoruchGlyph?)? {
        switch view.action {
        case .leave: (Copy.going, .success, PoruchIcons.check)
        case .requested: (view.payOnline ? Copy.stamp_pay : Copy.stamp_request, .accent, nil)
        case .leaveWaitlist: (Copy.stamp_waitlist, .accent, nil)
        default: nil
        }
    }

    private func summary(_ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            if let title = barTitle(view) {
                Text(title).font(PoruchFont.ticket(22, .title3)).foregroundStyle(Palette.ink).lineLimit(1).minimumScaleFactor(0.8)
            }
            if view.listing == nil { subline(view) }
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    private func subline(_ view: DetailScreenState) -> some View {
        Text([view.room.flatMap { $0.price != nil && !view.ended && !view.cancelled ? payWhenText($0) : nil }, view.seatsSummary]
                .compactMap { $0 }.joined(separator: " · ")).font(PoruchFont.subhead)
                .foregroundStyle(view.event?.isCalledOff == true ? Palette.danger : Palette.inkSecondary)
                .lineLimit(3)
    }

    /// Афіша: ціна чи стан джерела голосом квитка; зустріч: «Місце ваше», ціна або «Безкоштовно».
    func barTitle(_ view: DetailScreenState) -> String? {
        if view.listing != nil { return view.seatsSummary }
        guard let room = view.room, !view.ended, !view.cancelled else { return view.room.flatMap(gatheringPrice) }
        if room.joined && !view.organizer { return Copy.detail_bar_yours }
        return gatheringPrice(room) ?? Copy.listing_free
    }

    func secondaryAction(_ event: Event, _ view: DetailScreenState) -> some View {
        InkButton(title: view.action.title, enabled: view.action.isEnabled && !view.mutating) {
            if !actions.perform(view.action, on: event, signedIn: view.signedIn) { auth = .join }
        }
    }

    func tickets(_ event: Event, _ listing: Listing, _ view: DetailScreenState) -> some View {
        let refund = listing.isWithdrawn
        let sellers = refund ? listing.sellers : listing.sellers.filter { $0.live }
        let stamp = view.cancelled ? (Copy.cancelled_short, BadgeTone.danger, nil) : listingStamp(listing)
        return VStack(alignment: .leading, spacing: Space.md) {
            if let stamp {
                TicketStamp(text: stamp.0, tone: stamp.1)
                if let hint = listing.stateHint(event) {
                    Text(hint).font(PoruchFont.bodyText).foregroundStyle(Palette.ink).fixedSize(horizontal: false, vertical: true)
                }
            }
            if let report = listing.sellerReport {
                Text(report.reported == .postponed ? Copy.seller_reported_postponed(report.sourceName) : Copy.seller_reported_cancelled(report.sourceName))
                    .font(PoruchFont.bodyText).foregroundStyle(Palette.ink).fixedSize(horizontal: false, vertical: true)
            }
            if !sellers.isEmpty {
                Text((refund ? Copy.sellers_refund_title : Copy.listing_price_label).uppercased())
                    .font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                VStack(spacing: 0) {
                    ForEach(Array(sellers.enumerated()), id: \.offset) { index, offer in
                        if index > 0 { Divider().overlay(Palette.hairline) }
                        Button { actions.openSeller(offer, of: event, from: refund ? "refund" : "sellers") } label: {
                            HStack(spacing: Space.md) {
                                Text(offer.sourceName).font(PoruchFont.cardName).foregroundStyle(Palette.ink)
                                Spacer(minLength: Space.sm)
                                if !refund { Text(offerPrice(offer)).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary) }
                                PoruchIcon(glyph: PoruchIcons.chevronRight, size: 15).foregroundStyle(Palette.inkTertiary)
                            }
                            .frame(minHeight: 48).contentShape(Rectangle())
                        }
                        .buttonStyle(PressableStyle(pressedScale: 1))
                        .accessibilityElement(children: .combine)
                    }
                }
            }
            if let checked = view.checked {
                Text(checkedText(checked)).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
            }
            if !refund && !view.ended {
                Divider().overlay(Palette.hairline)
                Button { actions.toggleSaved(event) } label: {
                    HStack(spacing: Space.md) {
                        PoruchIcon(glyph: view.saved ? PoruchIcons.bookmarkFilled : PoruchIcons.bookmark, size: 20).foregroundStyle(Palette.ink)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(view.saved ? Copy.saved_short : Copy.save).font(PoruchFont.cardName).foregroundStyle(Palette.ink)
                            Text(Copy.save_promise).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        }
                        Spacer(minLength: 0)
                    }
                    .frame(minHeight: 48).contentShape(Rectangle())
                }
                .buttonStyle(PressableStyle(pressedScale: 1))
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(view.saved ? .isSelected : [])
            }
        }
        .padding(Space.lg).frame(maxWidth: .infinity, alignment: .leading).cardSurface()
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

    @ViewBuilder func ticketsBlock(_ event: Event, _ listing: Listing, _ view: DetailScreenState) -> some View {
        if !view.myTickets.isEmpty { yourTickets(view.myTickets) }
        if view.hasTicketsCard { tickets(event, listing, view) }
        if view.canAddTicket { haveTicket() }
    }

    func yourTickets(_ tickets: [WalletTicket]) -> some View {
        VStack(alignment: .leading, spacing: Space.md) {
            SectionHeader(title: tickets.count == 1 ? Copy.wallet_yours_one : Copy.wallet_yours)
            ForEach(tickets, id: \.id) { ticket in
                Button { model.root.shownTicket = TicketRoute(id: ticket.id) } label: { WalletTicketCard(ticket: ticket) }
                    .buttonStyle(PressableStyle())
            }
        }
    }

    func haveTicket() -> some View {
        LinkRow(glyph: PoruchIcons.ticket, title: Copy.wallet_have, subtitle: Copy.wallet_have_hint) {
            ticketSource = "detail"
            addingTicket = true
        }
        .cardSurface()
    }

    func boughtCard(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.md) {
            HStack(alignment: .top, spacing: Space.sm) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(Copy.bought_prompt).font(PoruchFont.cardName).foregroundStyle(Palette.ink)
                    Text(Copy.bought_prompt_hint).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
                Button { boughtPrompt = false; model.app.boughtPromptAnswered(saved: false, ticket: false) } label: {
                    PoruchIcon(glyph: PoruchIcons.close, size: 16).foregroundStyle(Palette.inkSecondary).frame(width: 40, height: 40)
                }.accessibilityLabel(Copy.close)
            }
            HStack(spacing: Space.sm) {
                // Закладку ставить сам квиток: збереження тут покликало б системне питання про оцінку поверх вибору.
                Button {
                    boughtPrompt = false
                    model.app.boughtPromptAnswered(saved: true, ticket: true)
                    ticketSource = "bought"
                    addingTicket = true
                } label: {
                    HStack(spacing: Space.xs) {
                        PoruchIcon(glyph: PoruchIcons.ticket, size: 16)
                        Text(Copy.wallet_add_title)
                    }
                    .font(PoruchFont.button).foregroundStyle(Palette.onBrand)
                    .padding(.horizontal, Space.lg).frame(minHeight: 40).background(Palette.ink, in: buttonShape)
                }
                if !view.saved {
                    Button(Copy.bought_prompt_save) {
                        boughtPrompt = false
                        model.app.boughtPromptAnswered(saved: true, ticket: false)
                        actions.toggleSaved(event)
                    }
                    .font(PoruchFont.button).foregroundStyle(Palette.ink)
                    .padding(.horizontal, Space.lg).frame(minHeight: 40)
                }
            }
        }
        .padding(.leading, Space.lg).padding(.trailing, Space.sm).padding(.vertical, Space.md)
        .background(Palette.surfaceRaised, in: RoundedRectangle(cornerRadius: Corner.lg, style: .continuous))
        .lifted(Elevation.overlay)
        .padding(.horizontal, Space.md)
        .transition(.move(edge: .bottom).combined(with: .opacity))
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

private struct InviterLine: View {
    let inviter: Inviter
    @ScaledMetric(relativeTo: .body) private var avatar: CGFloat = 28
    var body: some View {
        HStack(spacing: Space.sm) {
            Avatar(name: inviter.name, url: inviter.avatarUrl, size: min(avatar, 42))
                .overlay(Circle().stroke(.white.opacity(0.85), lineWidth: 1.5))
            Text(Copy.invite_from(inviter.name)).font(PoruchFont.button).foregroundStyle(.white)
                .lineLimit(2).fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)
    }
}

/// Після тапу під кодом — «Скопійовано…», і VoiceOver чує те саме.
struct PromoTicket: View {
    let event: Event
    let code: String
    let onCopy: () -> Void
    @State private var copied = false
    var body: some View {
        Button(action: copy) {
            Ticket(stubColor: ticketStub(event)) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(Copy.promo_label.uppercased()).font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                    // Код — одним рядком: розірваний «PORIAD / 15» на великому шрифті читався б як два слова.
                    Text(code).font(PoruchFont.title2).kerning(1).foregroundStyle(Palette.ink).lineLimit(1).minimumScaleFactor(0.5)
                    if let note = event.promoNote, !note.isEmpty {
                        Text(note).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary)
                    }
                    if copied {
                        Text(Copy.promo_copied).font(PoruchFont.caption).foregroundStyle(Palette.ink).padding(.top, Space.xs)
                    }
                }
                .multilineTextAlignment(.leading)
                .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
            } stub: {
                VStack(spacing: Space.xs) {
                    PoruchIcon(glyph: copied ? PoruchIcons.check : PoruchIcons.copy, size: 22)
                    Text((copied ? Copy.chat_copied : Copy.chat_copy).uppercased())
                        .font(PoruchFont.stamp).kerning(0.6).lineLimit(1).minimumScaleFactor(0.6)
                }
                .foregroundStyle(ticketStubInk(event))
                .padding(.horizontal, Space.sm)
                // Корінець росте лише до 1,5×, тож і друк на ньому — як у `StubTime`.
                .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
            }
        }
        .buttonStyle(PressableStyle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(["\(Copy.promo_label) \(code)", event.promoNote].compactMap { $0 }.joined(separator: ", "))
        .accessibilityValue(copied ? Copy.promo_copied : "")
        .accessibilityHint(Copy.chat_copy)
    }

    private func copy() {
        UIPasteboard.general.string = code
        copied = true
        onCopy()
        AccessibilityNotification.Announcement(Copy.promo_copied).post()
    }
}
