import SwiftUI
import Shared

/// Перемикач на три із чорною таблеткою, що перебігає до вибраного.
struct PillPicker<Value: Hashable>: View {
    let options: [(value: Value, title: String)]
    @Binding var selection: Value
    @Namespace private var pill

    var body: some View {
        HStack(spacing: 0) {
            ForEach(options, id: \.value) { option in
                let on = option.value == selection
                Button { selection = option.value } label: {
                    Text(option.title).textFont(15, .semibold).lineLimit(1).minimumScaleFactor(0.8)
                        .foregroundStyle(on ? Palette.canvas : Palette.ink)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background {
                            if on { RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Palette.ink).matchedGeometryEffect(id: "pill", in: pill) }
                        }
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(on ? [.isSelected] : [])
            }
        }
        .padding(4)
        .background(Palette.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(Palette.hairline))
        .motion(.spring(duration: 0.4, bounce: 0.2), value: selection)
    }
}

/// Роль: корінець з іконкою наливається фарбою знизу, як квиток, що відривають.
struct RoleCard: View {
    let category: EventCategory
    let glyph: PoruchGlyph
    let title: String
    let hint: String
    let on: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 0) {
                PoruchIcon(glyph: glyph, size: 28).foregroundStyle(paintInk(category))
                    .frame(width: 72).frame(maxHeight: .infinity)
                    .background {
                        ZStack(alignment: .bottom) {
                            ZStack { Palette.surface; paint(category).opacity(0.55) }
                            paint(category).scaleEffect(y: on ? 1 : 0.001, anchor: .bottom)
                        }
                    }
                VStack(alignment: .leading, spacing: 6) {
                    Text(title).font(PoruchFont.ticket(24, .title3)).foregroundStyle(Palette.ink)
                    Text(hint).textFont(14, .medium).foregroundStyle(Palette.inkSecondary)
                }
                .multilineTextAlignment(.leading)
                .padding(.leading, 14).padding(.trailing, 40).padding(.vertical, 12)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
                .overlay(alignment: .trailing) {
                    PoruchIcon(glyph: PoruchIcons.check, size: 22).foregroundStyle(Palette.ink)
                        .scaleEffect(on ? 1 : 0).opacity(on ? 1 : 0).padding(.trailing, 14)
                }
                .background { ZStack { Palette.surface; paint(category).opacity(0.14) } }
            }
            .frame(minHeight: 92)
            .overlay(alignment: .leading) { PaperPerforation(vertical: true, color: Palette.surface).padding(.vertical, 10).offset(x: 70.5) }
            .clipShape(TicketShape(stub: 72, radius: 20, notch: 7, leading: true))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
        .motion(.spring(duration: 0.45, bounce: 0.2), value: on)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(on ? [.isSelected] : [])
    }
}

/// «Почнімо з малого»: квиток першої зустрічі слухається місць, адреси й схвалення під ним.
struct FirstMeetTicket: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let template: MeetupTemplate
    let label: String
    let seats: Int
    let hidden: Bool
    let approve: Bool

    var body: some View {
        let category = template.category
        HStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 8) {
                    GenreTag(category: category, size: 11)
                    Text(Copy.onboarding_small_when).textFont(13, .semibold).foregroundStyle(Palette.paperInkSoft)
                }
                Text(label).font(PoruchFont.ticket(25)).foregroundStyle(Palette.paperInk).lineLimit(1)
                HStack(spacing: 4) {
                    ForEach(0..<seats, id: \.self) { index in
                        RoundedRectangle(cornerRadius: 3).strokeBorder(paint(category), lineWidth: 2)
                            .frame(width: 12, height: 16)
                            .transition(reduceMotion ? .identity : .scale.combined(with: .opacity).animation(.spring(duration: 0.35).delay(Double(index) * 0.04)))
                    }
                }
                HStack(spacing: 8) {
                    Text(Copy.onboarding_small_address).textFont(13, .medium).foregroundStyle(Palette.paperInkSoft)
                        .blur(radius: hidden ? 5 : 0).opacity(hidden ? 0.7 : 1)
                    Text(Copy.onboarding_small_after).textFont(12, .semibold).foregroundStyle(Palette.paperInkSoft)
                        .opacity(hidden ? 1 : 0)
                }
                .lineLimit(1)
            }
            .padding(.horizontal, 16).padding(.vertical, 14)
            .frame(maxWidth: .infinity, alignment: .leading)
            ZStack {
                paint(category)
                Text("\(seats)").font(PoruchFont.ticket(34)).foregroundStyle(paintInk(category))
                    .contentTransition(.numericText())
                Text(Copy.onboarding_small_badge.uppercased()).font(PoruchFont.ticket(11)).kerning(0.4)
                    .foregroundStyle(Palette.paper)
                    .frame(maxWidth: .infinity).padding(.top, 5).padding(.bottom, 4)
                    .background(Palette.paperInk, in: RoundedRectangle(cornerRadius: 7, style: .continuous))
                    .padding(.horizontal, 8).padding(.bottom, 12)
                    .frame(maxHeight: .infinity, alignment: .bottom)
                    .scaleEffect(approve ? 1 : 0.8).offset(y: approve ? 0 : 10).opacity(approve ? 1 : 0)
            }
            .frame(width: 96)
            .overlay(alignment: .leading) { PaperPerforation(vertical: true).padding(.vertical, 12).offset(x: -1.5) }
        }
        .frame(height: 150)
        .background(Palette.paper)
        .clipShape(TicketShape(stub: 96, radius: 20, notch: 9))
        .background { TicketShape(stub: 96, radius: 20, notch: 9).fill(Palette.paperInk.opacity(0.22)).offset(y: 10) }
        .motion(.spring(duration: 0.45, bounce: 0.25), value: seats)
        .motion(.spring(duration: 0.45, bounce: 0.3), value: approve)
        .motion(.easeOut(duration: 0.3), value: hidden)
        .accessibilityHidden(true)
    }
}

/// Рядок-перемикач під лінією, як налаштування на квитку.
struct LineToggle: View {
    let title: String
    @Binding var on: Bool
    var body: some View {
        Toggle(isOn: $on) { Text(title).textFont(16, .medium).foregroundStyle(Palette.ink) }
            .tint(Palette.settingsOn)
            .frame(minHeight: 56)
            .overlay(alignment: .top) { Rectangle().fill(Palette.hairline).frame(height: 1) }
    }
}

/// Дати серії: стільки квитків, скільки разів зустрінетесь.
struct SeriesDates: View {
    let category: EventCategory
    let dates: [Date]
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private static let weekday: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "uk_UA")
        f.dateFormat = "EE"
        return f
    }()
    private static let day: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "uk_UA")
        f.dateFormat = "dd.MM"
        return f
    }()

    var body: some View {
        let weekly = SeriesDates.upcoming(12, every: 7)
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: 6), spacing: 10) {
            ForEach(0..<12, id: \.self) { index in
                let on = index < dates.count
                let date = on ? dates[index] : weekly[index]
                VStack(spacing: 0) {
                    Text(Self.weekday.string(from: date).uppercased()).font(PoruchFont.ticket(11))
                        .foregroundStyle(paintInk(category))
                        .frame(maxWidth: .infinity, minHeight: 18).background(paint(category))
                    Text(Self.day.string(from: date)).font(PoruchFont.ticket(17)).foregroundStyle(Palette.paperInk)
                        .minimumScaleFactor(0.7).lineLimit(1)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
                .frame(height: 50)
                .background(Palette.paper)
                .clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
                .background { RoundedRectangle(cornerRadius: 9, style: .continuous).fill(Palette.paperInk.opacity(0.22)).offset(y: 4) }
                .rotationEffect(.degrees(on ? (index.isMultiple(of: 2) ? -2 : 2) : 0))
                .scaleEffect(on ? 1 : 0.6).offset(y: on ? 0 : 16).opacity(on ? 1 : 0)
                .animation(reduceMotion ? nil : .spring(duration: 0.45, bounce: 0.3).delay(Double(index) * 0.035), value: dates.count)
            }
        }
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
        .accessibilityHidden(true)
    }

    /// Найближча пʼятниця після сьогодні й далі через [every] днів.
    static func upcoming(_ count: Int, every days: Int) -> [Date] {
        let calendar = Calendar(identifier: .gregorian)
        let start = calendar.nextDate(after: Date(), matching: DateComponents(weekday: 6), matchingPolicy: .nextTime) ?? Date()
        return (0..<count).compactMap { calendar.date(byAdding: .day, value: $0 * days, to: start) }
    }
}

/// Інструмент: іконка й одне речення, що бере на себе «Поряд».
struct ToolRow: View {
    let glyph: PoruchGlyph
    let text: String
    let tint: Color
    var body: some View {
        HStack(spacing: 12) {
            PoruchIcon(glyph: glyph, size: 22).foregroundStyle(tint).accessibilityHidden(true)
            Text(text).textFont(15, .medium).foregroundStyle(Palette.ink)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 14).padding(.vertical, 12).frame(minHeight: 52)
        .background(Palette.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Palette.hairline))
    }
}

/// Анонс з Instagram друкується в квиток «Поряд»: пост відступає, квиток вилітає праворуч.
struct AnnouncePrint: View {
    let category: EventCategory
    let post: String
    let title: String
    let when: String
    let place: String
    let printed: Bool

    var body: some View {
        ZStack(alignment: .topLeading) {
            VStack(alignment: .leading, spacing: 0) {
                LinearGradient(colors: [paint(.art), PanelTone.yellow.fill, PanelTone.violet.fill], startPoint: .topLeading, endPoint: .bottomTrailing)
                    .frame(height: 78)
                Text(post).textFont(12, .medium).foregroundStyle(Palette.inkSecondary)
                    .padding(.horizontal, 12).padding(.vertical, 10)
                Spacer(minLength: 0)
            }
            .frame(width: 150, height: 170)
            .background(Palette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(Palette.hairline))
            .scaleEffect(printed ? 0.9 : 1).rotationEffect(.degrees(printed ? -3 : 0))
            .offset(x: printed ? -12 : 0).opacity(printed ? 0.55 : 1)

            PoruchIcon(glyph: PoruchIcons.arrowRight, size: 24).foregroundStyle(Palette.inkSecondary)
                .offset(x: 158, y: 72).opacity(printed ? 1 : 0)

            VStack(alignment: .leading, spacing: 0) {
                Text(when.uppercased()).font(PoruchFont.ticket(13)).kerning(0.8).foregroundStyle(paintInk(category))
                    .lineLimit(1).minimumScaleFactor(0.8)
                    .padding(.horizontal, 12).frame(maxWidth: .infinity, minHeight: 46, alignment: .leading)
                    .background(paint(category))
                    .overlay(alignment: .bottom) { PaperPerforation().padding(.horizontal, 10).offset(y: 1.5) }
                VStack(alignment: .leading, spacing: 6) {
                    Text(title).font(PoruchFont.ticket(21)).foregroundStyle(Palette.paperInk).lineLimit(2)
                    Text(place).textFont(12, .medium).foregroundStyle(Palette.paperInkSoft).lineLimit(1)
                }
                .padding(.horizontal, 12).padding(.vertical, 10)
                Spacer(minLength: 0)
            }
            .frame(width: 160, height: 150)
            .background(Palette.paper)
            .clipShape(TicketShape(vertical: true, stub: 104, radius: 16, notch: 7))
            .background { TicketShape(vertical: true, stub: 104, radius: 16, notch: 7).fill(Palette.paperInk.opacity(0.22)).offset(y: 10) }
            .scaleEffect(printed ? 1 : 0.7).rotationEffect(.degrees(printed ? 0 : -8))
            .offset(x: printed ? 0 : -90).opacity(printed ? 1 : 0)
            .frame(maxWidth: .infinity, alignment: .trailing)
            .padding(.top, 12)
        }
        .frame(height: 178)
        .motion(.spring(duration: 0.6, bounce: 0.25), value: printed)
        .accessibilityHidden(true)
    }
}

struct PushNote {
    let category: EventCategory
    let tag: String
    let title: String
    let body: String
    /// Коли прийде; nil — «зараз» і «N хв тому» за місцем у стосі.
    var time: String?
}

extension PushNote {
    init(_ digest: WeekendDigest, timed: Bool = false) {
        self.init(
            category: .tours, tag: everyWords(digest.period.bell),
            title: digestTitle(digest), body: digestBody(digest),
            time: timed ? digest.period.bell.time : nil
        )
    }
}

/// Сповіщення падають згори в стос; дотик зупиняє назавжди.
struct PushStack: View {
    let notes: [PushNote]
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var index = 0
    @State private var prep = false
    @State private var stopped = false
    @State private var live = false

    var body: some View {
        ZStack(alignment: .top) {
            ForEach(Array(notes.enumerated()), id: \.offset) { offset, note in
                let count = notes.count
                let position = ((index - offset) % count + count) % count
                PushCard(note: note, position: position)
                    .modifier(StackSpot(position: position, entering: prep && position == count - 1))
                    .zIndex(Double(count - position) + (prep && position == count - 1 ? 10 : 0))
                    .accessibilityHidden(position != 0)
            }
        }
        .frame(height: 300, alignment: .top)
        .contentShape(Rectangle())
        .onTapGesture { stopped = true }
        // За системним алертом сповіщень і у фоні стос стоїть.
        .liveWhileVisible($live)
        .task(id: live && !stopped) {
            guard live, !stopped, !reduceMotion, notes.count > 1 else { return }
            while !Task.isCancelled {
                guard (try? await Task.sleep(for: .seconds(2.8))) != nil else { return }
                var quiet = Transaction()
                quiet.disablesAnimations = true
                withTransaction(quiet) { prep = true }
                guard (try? await Task.sleep(for: .milliseconds(40))) != nil else { return }
                withAnimation(.spring(duration: 0.6, bounce: 0.2)) {
                    index += 1
                    prep = false
                }
            }
        }
    }

}

struct PushCard: View {
    let note: PushNote
    var position = 0
    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            BrandMark(size: 40)
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 8) {
                    Text(note.tag.uppercased()).font(PoruchFont.ticket(11)).kerning(0.7).foregroundStyle(paintInk(note.category))
                        .padding(.horizontal, 7).padding(.top, 4).padding(.bottom, 3)
                        .background(paint(note.category), in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                    Spacer(minLength: 0)
                    Text(note.time ?? (position == 0 ? Copy.onboarding_push_now : Copy.onboarding_minutes_ago(position == 1 ? 3 : 20)))
                        .textFont(12, .medium).foregroundStyle(Palette.paperInkSoft)
                }
                Text(note.title).textFont(15, .semibold).foregroundStyle(Palette.paperInk).padding(.top, 7)
                Text(note.body).textFont(14).foregroundStyle(Palette.paperInkSoft).padding(.top, 2)
            }
            .lineLimit(2)
        }
        .padding(14)
        .background(Palette.paper, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        .background { RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Palette.paperInk.opacity(0.22)).offset(y: 10) }
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
        .accessibilityElement(children: .combine)
    }
}

private struct StackSpot: ViewModifier {
    let position: Int
    let entering: Bool
    func body(content: Content) -> some View {
        let spot: (y: CGFloat, scale: CGFloat, opacity: Double) = switch entering ? -1 : position {
        case -1: (-36, 0.94, 0)
        case 0: (0, 1, 1)
        case 1: (112, 0.95, 0.92)
        case 2: (208, 0.9, 0.6)
        default: (270, 0.86, 0)
        }
        return content.scaleEffect(spot.scale, anchor: .top).offset(y: spot.y).opacity(spot.opacity)
    }
}
