import SwiftUI
import Shared

extension EventDetailView {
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
