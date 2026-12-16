import SwiftUI
import Shared

/// Тонова панель «Найближча»: заголовок і відлік, під ними великий квиток і дії.
struct MinePanel<Content: View>: View {
    let tone: PanelTone
    let event: Event
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                Text(Copy.section_nearest).font(PoruchFont.ticket(28, .title)).accessibilityAddTraits(.isHeader)
                Spacer(minLength: 0)
                CountdownChip(event: event, withinDays: CountdownCompanion.shared.TICKET_DAYS, size: .large)
            }
            .padding(.horizontal, 4)
            VStack(spacing: 12) { content() }.padding(.top, 16)
        }
        .foregroundStyle(tone.text)
        .padding(.horizontal, 16).padding(.top, 22).padding(.bottom, 18)
        .background(tone.fill, in: RoundedRectangle(cornerRadius: 28, style: .continuous))
    }
}

/// Великий квиток панелі: кремове обличчя, внизу корінець фарби з часом і днем.
struct PanelTicket<Extra: View>: View {
    let event: Event
    var suffix: String?
    var titleSize: CGFloat = 38
    @ViewBuilder let extra: () -> Extra

    var body: some View {
        VStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 0) {
                GenreTag(category: event.category, size: 12, suffix: suffix)
                Text(event.displayTitle).font(PoruchFont.ticket(titleSize, .largeTitle)).kerning(-titleSize * 0.02).lineSpacing(-3)
                    .foregroundStyle(Palette.paperInk).multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 10)
                let place = eventPlace(event, withCity: false)
                if !place.isEmpty {
                    Text(place).font(.system(size: 14, weight: .medium)).foregroundStyle(Palette.paperInkSoft).padding(.top, 6)
                }
                extra()
            }
            .padding(.horizontal, 18).padding(.top, 18).padding(.bottom, 20)
            .frame(maxWidth: .infinity, alignment: .leading)
            HStack(alignment: .center, spacing: 12) {
                Text(stubParts(event).big).font(PoruchFont.figure(58)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.5)
                Spacer(minLength: 0)
                Text(ticketDay(event).replacingOccurrences(of: ", ", with: "\n"))
                    .font(PoruchFont.ticket(14, .caption)).kerning(0.8).multilineTextAlignment(.trailing).lineLimit(2)
            }
            .foregroundStyle(ticketStubInk(event))
            .padding(.horizontal, 18).frame(minHeight: 96)
            .background(ticketStub(event))
            .overlay(alignment: .top) { PaperPerforation().padding(.horizontal, 14).offset(y: -1.5) }
            .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
        }
        .background(Palette.paper)
        .clipShape(TicketShape(vertical: true, stub: 96, radius: 22, notch: 11))
    }
}

/// Дія на тоновій панелі: кремова суцільна або обведена.
struct PanelButton: View {
    let title: String
    var filled = true
    var height: CGFloat = 52
    let action: () -> Void

    var body: some View {
        Button(action: action) { PanelButtonLabel(title: title, filled: filled, height: height) }
            .buttonStyle(PressableStyle())
    }
}

struct PanelButtonLabel: View {
    let title: String
    var filled = true
    var height: CGFloat = 52
    var body: some View {
        let shape = RoundedRectangle(cornerRadius: height > 46 ? 14 : 12, style: .continuous)
        Text(title).font(PoruchFont.ticket(height > 46 ? 18 : 17)).lineLimit(1).minimumScaleFactor(0.8)
            .foregroundStyle(filled ? Palette.paperInk : Palette.paper)
            .frame(maxWidth: .infinity, minHeight: height)
            .background(filled ? Palette.paper : .clear, in: shape)
            .overlay { if !filled { shape.strokeBorder(Palette.paper.opacity(0.6), lineWidth: 2) } }
            .contentShape(shape)
    }
}

/// Рядок «Далі»: квиток-корінець з часом, назва й підпис.
struct MineRow<Note: View>: View {
    let event: Event
    @ViewBuilder let note: () -> Note
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        StubTicket(event: event, stub: 76, timeSize: 28, radius: 16, face: Palette.surface, edged: true) {
            VStack(alignment: .leading, spacing: 7) {
                Text(event.displayTitle).font(PoruchFont.ticket(20)).foregroundStyle(Palette.ink)
                    .lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
                note()
            }
            .padding(.horizontal, 16).padding(.vertical, 12)
        }
        .frame(minHeight: 92)
    }
}

/// Скільки місць зайнято: смужка фарби й «7 з 12».
struct TakenBar: View {
    let room: Gathering
    let category: EventCategory
    var body: some View {
        HStack(spacing: 10) {
            SeatMeter(fraction: room.capacity > 0 ? Double(room.attendeeCount) / Double(room.capacity) : 0, category: category)
            Text(Copy.mine_taken("\(room.attendeeCount)", "\(room.capacity)")).font(PoruchFont.ticket(15)).foregroundStyle(Palette.ink)
                .fixedSize()
        }
    }
}

/// «Минулі»: корінець-штамп під нахилом, назва, підпис і одна дія.
struct PastCard: View {
    let event: Event
    let note: String
    let action: (title: String, run: () -> Void)?
    let open: () -> Void

    var body: some View {
        HStack(spacing: 14) {
            Button(action: open) {
                HStack(spacing: 14) {
                    RoundedRectangle(cornerRadius: 12, style: .continuous).fill(ticketStub(event))
                        .frame(width: 58, height: 58)
                        .overlay { Circle().fill(Palette.surface).frame(width: 16, height: 16) }
                        .rotationEffect(.degrees(-6))
                        .accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 5) {
                        Text(event.displayTitle).font(PoruchFont.ticket(19)).foregroundStyle(Palette.ink).lineLimit(2)
                            .multilineTextAlignment(.leading)
                        Text(note).font(.system(size: 13, weight: .medium)).foregroundStyle(Palette.inkSecondary)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(PressableStyle(pressedScale: 1))
            if let action {
                Button(action: action.run) {
                    Text(action.title).font(PoruchFont.ticket(16)).foregroundStyle(Palette.ink)
                        .padding(.horizontal, 14).frame(minHeight: 44)
                        .background(Palette.canvas, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                        .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Palette.hairline))
                }
                .buttonStyle(PressableStyle()).fixedSize()
            }
        }
        .padding(14)
        .background(Palette.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(Palette.hairline))
    }
}

/// Запит усередині синьої панелі: аватар, «Оля хоче піти», «Відхилити» / «Прийняти».
struct PanelRequest: View {
    let request: JoinRequest
    let acceptTitle: String
    let decline: () -> Void
    let accept: () -> Void

    var body: some View {
        let name = request.name.isEmpty ? Copy.chat_member : request.name
        VStack(spacing: 12) {
            HStack(spacing: 12) {
                Avatar(name: name, url: request.avatarUrl, size: 42)
                Text(Copy.mine_wants(name)).font(.system(size: 15, weight: .semibold))
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .accessibilityElement(children: .combine)
            HStack(spacing: 8) {
                Button(action: decline) {
                    Text(Copy.decline).font(PoruchFont.ticket(17)).foregroundStyle(Palette.paper)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(Palette.paper.opacity(0.16), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(PressableStyle())
                .accessibilityLabel(Copy.decline_request_a11y(name))
                Button(action: accept) { PanelButtonLabel(title: acceptTitle, height: 44) }
                    .buttonStyle(PressableStyle())
            }
        }
        .padding(14)
        .background(Palette.paperInk.opacity(0.28), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}
