import SwiftUI
import Shared

/// Вміст шторки «Квитки» — у картці події й у поїздці. [from] — звідки йдуть до продавця; [leave] закриває шторку й робить
/// крок після неї.
struct TicketsSheet: View {
    let event: Event
    let view: DetailScreenState
    let actions: EventActionsModel
    var from = "sellers"
    let leave: (@escaping () -> Void) -> Void
    let addTicket: () -> Void
    @Environment(\.appModel) private var appModel

    var body: some View {
        if !view.myTickets.isEmpty {
            YourTickets(tickets: view.myTickets) { id in leave { appModel?.root.shownTicket = TicketRoute(id: id) } }
        }
        if let listing = view.listing { sellers(listing) }
        if view.canAddTicket {
            CardRows {
                CardRow(glyph: PoruchIcons.ticket, title: Copy.wallet_have, subtitle: Copy.wallet_have_hint, action: { leave(addTicket) })
            }
        }
    }

    /// Продавці з цінами; скасованій чи знятій — де повертають квиток.
    @ViewBuilder private func sellers(_ listing: Listing) -> some View {
        let refund = view.refundable || listing.isWithdrawn
        let sellers = refund ? listing.sellers : listing.sellers.filter { $0.live }
        if refund, !sellers.isEmpty {
            Text(Copy.sellers_refund_title).font(PoruchFont.bodyText).foregroundStyle(Palette.ink).padding(.horizontal, Space.xs)
            CardRows {
                ForEach(Array(sellers.enumerated()), id: \.offset) { _, offer in
                    CardRow(glyph: PoruchIcons.ticket, title: offer.sourceName, action: { actions.openSeller(offer, of: event, from: "refund") }) {
                        PoruchIcon(glyph: PoruchIcons.chevronRight, size: 15).foregroundStyle(Palette.inkTertiary)
                    }
                }
            }
        } else if !sellers.isEmpty {
            VStack(spacing: 10) {
                ForEach(Array(sellers.enumerated()), id: \.offset) { _, offer in
                    Button { actions.openSeller(offer, of: event, from: from) } label: { SellerTicket(offer: offer, event: event) }
                        .buttonStyle(PressableStyle())
                }
            }
        }
        if let checked = view.checked {
            Text(checkedText(checked)).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
        }
    }
}

struct YourTickets: View {
    let tickets: [WalletTicket]
    let open: (String) -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: Space.md) {
            SectionHeader(title: tickets.count == 1 ? Copy.wallet_yours_one : Copy.wallet_yours)
            ForEach(tickets, id: \.id) { ticket in
                Button { open(ticket.id) } label: { WalletTicketCard(ticket: ticket) }
                    .buttonStyle(PressableStyle())
            }
        }
    }
}

extension EventDetailView {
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

/// Продавець у шторці «Квитки»: ціна на корінці.
private struct SellerTicket: View {
    let offer: Offer
    let event: Event
    var body: some View {
        StubTicket(paint: softPaint(ticketStub(event), Palette.cardPaper), stub: 104, radius: 18, face: Palette.cardPaper) {
            Group {
                if let price = offerStub(offer) {
                    VStack(spacing: 0) {
                        if let small = price.small { Text(small).font(PoruchFont.ticket(14, .caption)) }
                        Text(price.big).font(PoruchFont.figure(28, .title)).monospacedDigit()
                    }
                } else { PoruchIcon(glyph: PoruchIcons.ticket, size: 30) }
            }
            .foregroundStyle(Palette.paperInk).lineLimit(1).minimumScaleFactor(0.6).padding(.horizontal, Space.sm)
        } content: {
            HStack(spacing: Space.md) {
                Text(offer.sourceName).font(PoruchFont.button).multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                PoruchIcon(glyph: PoruchIcons.chevronRight, size: 18)
            }
            .foregroundStyle(Palette.paperInk)
            .padding(.leading, 18).padding(.trailing, 14).padding(.vertical, Space.md).frame(minHeight: 72)
        }
        .fixedSize(horizontal: false, vertical: true)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(offer.sourceName), \(offerPrice(offer))")
    }
}
