import SwiftUI
import PhotosUI
import EventKit
import Shared

extension EventDetailView {
    /// Великий квиток; фото й відео — окремим блоком під ним.
    func hero(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(spacing: Space.lg) {
            DetailTicket(event: event, view: view, state: coverState(view), stampHit: stampHit)
            if event.media.isEmpty, event.hasCover {
                EventThumbnail(event: event, maxDimension: 420, fill: true)
                    .frame(height: 260).frame(maxWidth: .infinity)
                    .clipShape(RoundedRectangle(cornerRadius: Corner.lg, style: .continuous))
            } else if !event.media.isEmpty {
                MediaCarousel(media: event.media, scroll: scroll, height: 260)
                    .frame(height: 260)
                    .clipShape(RoundedRectangle(cornerRadius: Corner.lg, style: .continuous))
                    .overlay(alignment: .bottom) {
                        if event.media.count > 1 { MediaDots(count: event.media.count, scroll: scroll).padding(.bottom, Space.md) }
                    }
            }
        }
        .padding(.horizontal, Space.md)
    }

    /// Який штамп, вирішує ядро (`heroStamp`); тут лише текст, тон і гліф.
    func coverState(_ view: DetailScreenState) -> (String, BadgeTone, PoruchGlyph?)? {
        guard let stamp = view.heroStamp else { return nil }
        return switch stamp {
        case .cancelled: (Copy.cancelled_short, .danger, nil)
        case .listing: view.listing.flatMap(listingStamp)
        case .linkOnly: (Copy.link_only_stamp, .neutral, PoruchIcons.link)
        case .organizing: (Copy.you_organize, .neutral, nil)
        case .went: (Copy.went, .neutral, PoruchIcons.check)
        case .going: (Copy.going, .success, PoruchIcons.check)
        case .queue: (Copy.in_queue, .accent, PoruchIcons.queue)
        case .pay: (Copy.stamp_pay, .accent, PoruchIcons.queue)
        case .requested: (Copy.request_pending, .accent, PoruchIcons.queue)
        case .scarce: view.room.map { (Copy.seats_left("\($0.seatsLeft)"), .accent, nil) }
        default: nil
        }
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
                        FollowChip(name: row.artist.name, on: row.following, offFill: Palette.surfaceMuted, off: PoruchIcons.bell) {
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
                NavigationLink(value: ChatRoute(id: view.event?.id ?? "", fromDetail: true)) {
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
                NavigationLink(value: ChatRoute(id: view.event?.id ?? "", thread: me, fromDetail: true)) { label }.buttonStyle(PressableStyle())
            } else {
                Button { auth = .general } label: { label }.buttonStyle(PressableStyle())
            }
            Text(note).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
        }
        .accessibilityElement(children: .combine)
    }
}
