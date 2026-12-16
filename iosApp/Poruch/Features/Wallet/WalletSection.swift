import SwiftUI
import Shared

struct TicketsSection: View {
    @Environment(\.appModel) private var appModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    private var model: AppModel { appModel! }
    let tickets: [WalletTicket]
    var past: [WalletTicket] = []
    var category: (WalletTicket) -> EventCategory = { _ in .unknown }
    @State private var choosing = false
    @State private var showsPast = false
    /// Гаманець складений у стос; дотик розкладає квитки один під одним.
    @State private var spread = false
    @Namespace private var stack

    /// [stacked] — квиток колоди: з тінню й переходом зі стосу.
    private func ticketButton(_ ticket: WalletTicket, punched: Bool = false, stacked: Bool = false) -> some View {
        let morph = "mine/\(ticket.id)"
        return Button { model.root.shownTicket = TicketRoute(id: ticket.id, morph: morph) } label: {
            Group {
                if stacked { card(ticket) } else { WalletTicketCard(ticket: ticket, punched: punched, category: category(ticket)) }
            }
            .morphSource(morph)
        }
        .buttonStyle(PressableStyle())
    }

    private func card(_ ticket: WalletTicket) -> some View {
        WalletTicketCard(ticket: ticket, category: category(ticket), drop: true)
            .matchedGeometryEffect(id: ticket.id, in: stack)
    }

    var body: some View {
        Group {
            if tickets.isEmpty, past.isEmpty {
                EmptyState(
                    glyph: PoruchIcons.ticket, title: Copy.wallet_empty_title, message: Copy.wallet_empty_text,
                    actionLabel: Copy.wallet_add_title
                ) { choosing = true }
            } else {
                VStack(alignment: .leading, spacing: 18) {
                    wallet
                    Button { choosing = true } label: {
                        Text(Copy.wallet_add_title).font(PoruchFont.ticket(18)).foregroundStyle(Palette.ink)
                            .frame(maxWidth: .infinity, minHeight: 52)
                            .background(Palette.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                            .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Palette.ink, lineWidth: 2))
                    }
                    .buttonStyle(PressableStyle())
                    if !past.isEmpty {
                        Button { withMotion { showsPast.toggle() } } label: {
                            HStack(spacing: Space.sm) {
                                Text(Copy.wallet_past("\(past.count)")).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary)
                                Spacer(minLength: 0)
                                PoruchIcon(glyph: PoruchIcons.chevronDown, size: 16).foregroundStyle(Palette.inkTertiary)
                                    .rotationEffect(.degrees(showsPast ? 180 : 0))
                            }
                            .tapTarget()
                        }
                        .buttonStyle(.plain)
                        .accessibilityValue(showsPast ? Copy.expanded : Copy.collapsed)
                        if showsPast {
                            ForEach(past, id: \.id) { ticketButton($0, punched: true) }
                        }
                    }
                }
                .padding(.horizontal, Space.page).padding(.top, 20).padding(.bottom, Space.md)
            }
        }
        .ticketPicker($choosing)
    }

    /// Один квиток — одразу кнопка; кілька — стос із зсувом 14 pt, що розкладається пружиною 600 мс.
    @ViewBuilder private var wallet: some View {
        if tickets.count < 2 || spread {
            VStack(spacing: 14) {
                ForEach(tickets, id: \.id) { ticketButton($0, stacked: true) }
            }
        } else if !tickets.isEmpty {
            Button {
                withAnimation(reduceMotion ? nil : .spring(duration: 0.6, bounce: 0.25)) { spread = true }
            } label: {
                ZStack(alignment: .top) {
                    ForEach(Array(tickets.prefix(3).enumerated().reversed()), id: \.element.id) { index, ticket in
                        card(ticket)
                            .scaleEffect(1 - CGFloat(index) * 0.05, anchor: .top)
                            .offset(y: CGFloat(index) * 14)
                    }
                }
                .padding(.bottom, CGFloat(min(tickets.count, 3) - 1) * 14)
            }
            .buttonStyle(PressableStyle())
            .accessibilityLabel(Copy.wallet_title)
            .accessibilityValue(Copy.collapsed)
        }
    }
}

struct WalletTicketCard: View {
    let ticket: WalletTicket
    var punched = false
    /// Фарба жанру події, до якої прив'язаний квиток; без події — «інше».
    var category: EventCategory = .unknown
    /// Колода гаманця: квитки їздять, тож тінь — зсунута підкладка.
    var drop = false
    @Environment(\.dynamicTypeSize) private var typeSize
    /// На великому шрифті корінець ширшає в півтора раза: два рядки обрізали б назву й місце.
    private var lines: Int? { typeSize.isAccessibilitySize ? nil : 2 }

    var body: some View {
        let date = parseEventDate(ticket.startsAt)
        StubTicket(paint: paint(category), stub: 76, radius: 18, drop: drop) {
            VStack(spacing: 5) {
                if let date {
                    Text(formatter(zone: ticket.timeZone, "HH:mm").string(from: date))
                        .font(PoruchFont.figure(30, .title)).monospacedDigit().minimumScaleFactor(0.6).lineLimit(1)
                    Text(formatter(zone: ticket.timeZone, "EE d.MM").string(from: date).uppercased())
                        .font(PoruchFont.ticket(10, .caption2)).kerning(0.5).lineLimit(1).minimumScaleFactor(0.7)
                }
            }
            .foregroundStyle(paintInk(category)).padding(.horizontal, Space.xs)
        } content: {
            VStack(alignment: .leading, spacing: 6) {
                Text(ticket.title).font(PoruchFont.ticket(22)).foregroundStyle(Palette.paperInk).lineLimit(lines)
                    .multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                if let place = ticket.place, !place.isEmpty {
                    Text(place).textFont(13, .medium).foregroundStyle(Palette.paperInkSoft).lineLimit(lines)
                }
                Text((ticketSeats(ticket) ?? Copy.wallet_count(Int(ticket.count))).uppercased())
                    .font(PoruchFont.ticket(13, .caption)).kerning(0.6).foregroundStyle(Palette.paperInk).lineLimit(lines)
            }
            .padding(.horizontal, 16).padding(.vertical, 14)
        }
        .frame(minHeight: 132)
        .overlay(alignment: .topTrailing) {
            if punched { Circle().fill(Palette.canvas).frame(width: 12, height: 12).padding(14).accessibilityHidden(true) }
        }
        .opacity(punched ? 0.7 : 1)
        .accessibilityElement(children: .combine)
        // Минулий — словами для VoiceOver: пробиття видно лише оком.
        .accessibilityLabel(
            [ticket.title, ticketWhen(ticket), ticket.place ?? "", ticketSeats(ticket) ?? Copy.wallet_count(Int(ticket.count)), punched ? Copy.event_ended : ""]
                .filter { !$0.isEmpty }.joined(separator: ", ")
        )
        .accessibilityAddTraits(.isButton)
    }
}
