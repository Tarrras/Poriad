import SwiftUI
import PhotosUI
import EventKit
import Shared

extension EventDetailView {
    /// Гостю — квиток з афішею (`CardTicket`); організатору — великий квиток, а фото й відео окремим блоком під ним.
    @ViewBuilder func hero(_ event: Event, _ view: DetailScreenState) -> some View {
        if orgView(view) { orgHero(event, view) } else {
            CardTicket(event: event, view: view, state: coverState(view), stampHit: stampHit, scroll: scroll) {
                if view.sessions.count > 1 { sheet = .dates } else { actions.openCalendar() }
            }
            .padding(.horizontal, Space.md)
        }
    }

    private func orgHero(_ event: Event, _ view: DetailScreenState) -> some View {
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

    func addressText(_ event: Event) -> String {
        guard event.addressLocked else { return event.address }
        return event.gathering?.approvalRequired == true ? Copy.address_after_approval : Copy.address_after_join
    }

    /// Поширення вгорі картки: своє — постером, другові — особистим посиланням, минулу чи скасовану — просто текстом.
    func share(_ event: Event, _ view: DetailScreenState) {
        if !view.canInvite {
            model.app.eventShared()
            sharing = ShareText(text: SystemActions.shareText(for: event))
        } else if view.shareMode == .promote {
            if screen.detailsLoaded, threadsEvent == nil { threadsEvent = event }
        } else { invite(event) }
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

    /// «Схоже цими днями»: наступна картка стосом, щоб «назад» повертало сюди. «Усі N» — мапа з тим самим жанром.
    func similarRail(_ rail: SimilarRail, genre: EventCategory, instead: Bool = false) -> some View {
        let mixed = rail.kind != .genre
        return VStack(alignment: .leading, spacing: Space.md) {
            SectionHeader(
                title: instead ? Copy.card_instead : mixed ? similarWord(rail.kind) : Copy.similar_title,
                actionLabel: rail.all > 0 ? Copy.home_all_count("\(rail.all)") : nil,
                action: rail.all > 0 ? { model.app.showGenreOnMap(category: genre); openMap() } : nil,
                size: 22
            )
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: Space.md) {
                    ForEach(rail.cards, id: \.event.id) { card in
                        // Та сама подія буває в рейках кількох карток стосу: джерело zoom — рейка саме цієї.
                        let morph = "similar/\(eventID)/\(card.event.id)"
                        NavigationLink(value: EventRoute(id: card.event.id, morph: morph, from: "similar")) {
                            GridTicketFace(
                                event: card.event, word: mixed ? nil : card.same.map(similarWord), tagged: mixed, priced: true
                            )
                            .frame(width: typeSize.isAccessibilitySize ? 260 : 172)
                        }
                        .buttonStyle(PressableStyle())
                        .ticketAccessibility(card.event, state: knownPrice(card.event))
                        .morphSource(morph)
                    }
                }
                .fixedSize(horizontal: false, vertical: true)
            }
            .railContentPadding()
            .padding(.horizontal, -Space.page)
        }
        // Без zIndex дотики до рейки перехоплює сусідня секція, бо смуга виходить за поля сторінки.
        .zIndex(1)
    }

    var requestsRing: some View {
        RoundedRectangle(cornerRadius: Corner.lg, style: .continuous)
            .strokeBorder(Palette.ink, lineWidth: 2)
            .opacity(requestsFlash ? 1 : 0)
            .allowsHitTesting(false)
    }

    private func similarWord(_ kind: SimilarKind) -> String { kind == .evening ? Copy.similar_evening : Copy.similar_day }

}
