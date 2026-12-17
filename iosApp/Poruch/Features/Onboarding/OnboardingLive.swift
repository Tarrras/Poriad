import SwiftUI
import Shared

/// Вітання: п'ять жанрових квитків розкриваються з-за головного, як карти в руці (пружина 900 мс).
struct WelcomeFan: View {
    var height: CGFloat = 396
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var fanned = false

    private let cards: [(EventCategory, String)] = [
        (.music, Copy.onboarding_fan_concert), (.art, Copy.onboarding_fan_exhibition), (.games, Copy.template_board_games),
        (.sport, Copy.home_fan_kind_run), (.comedy, Copy.comedy)
    ]
    private let angles: [Double] = [-34, -17, 0, 17, 34]

    var body: some View {
        ZStack {
            ForEach(Array(cards.enumerated()), id: \.offset) { index, card in
                fanCard(card.0, label: card.1)
                    .rotationEffect(.degrees(fanned ? angles[index] : 0), anchor: UnitPoint(x: 0.5, y: 1.5))
                    .scaleEffect(fanned ? 1 : 0.92)
                    .offset(y: fanned ? 0 : 70)
                    .motion(.spring(duration: 0.9, bounce: 0.3).delay(Double(abs(index - 2)) * 0.08), value: fanned)
                    .frame(maxHeight: .infinity, alignment: .top).padding(.top, 44)
            }
            front
                .rotationEffect(.degrees(fanned ? -2 : 0))
                .scaleEffect(fanned ? 1 : 0.94)
                .offset(y: fanned ? 0 : 40)
                .motion(.spring(duration: 0.9, bounce: 0.25).delay(0.25), value: fanned)
                .frame(maxHeight: .infinity, alignment: .bottom).padding(.bottom, 28)
        }
        // Нижчий телефон стискає всю сцену, а не насуває головний квиток на віяло.
        .frame(height: 396).scaleEffect(min(1, height / 396)).frame(height: height).frame(maxWidth: .infinity)
        .background(PanelTone.orange.fill)
        .clipShape(RoundedRectangle(cornerRadius: Corner.panel, style: .continuous))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Copy.onboarding_live_slogan.replacingOccurrences(of: "\n", with: " "))
        .task {
            if reduceMotion { fanned = true; return }
            try? await Task.sleep(for: .milliseconds(250))
            fanned = true
        }
    }

    private func fanCard(_ category: EventCategory, label: String) -> some View {
        VStack(spacing: 0) {
            PoruchIcon(glyph: categoryGlyph(category), size: 30).foregroundStyle(paintInk(category))
                .frame(maxWidth: .infinity).frame(height: 64).background(paint(category))
                .overlay(alignment: .bottom) { PaperPerforation().padding(.horizontal, 10).offset(y: 1.5) }
            VStack(alignment: .leading, spacing: 7) {
                Text(label).font(PoruchFont.ticket(20)).foregroundStyle(Palette.paperInk).lineLimit(1).minimumScaleFactor(0.7)
                Capsule().fill(Palette.paperRule).frame(width: 70, height: 5)
                Capsule().fill(Palette.paperRule).frame(width: 44, height: 5)
            }
            .padding(.horizontal, 12).padding(.top, 14)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
        .frame(width: 124, height: 196)
        .background(Palette.paper)
        .clipShape(TicketShape(vertical: true, stub: 132, radius: 16, notch: 7))
        // Нерозмитий силует замість тіні: розмиття на картці, що обертається, перераховується щокадру.
        .background { TicketShape(vertical: true, stub: 132, radius: 16, notch: 7).fill(Palette.paperInk.opacity(0.22)).offset(y: 10) }
        .dynamicTypeSize(...DynamicTypeSize.large)
    }

    private var front: some View {
        HStack(spacing: 0) {
            Text(Copy.onboarding_live_slogan)
                .font(PoruchFont.ticket(40, .largeTitle)).kerning(-0.8).lineSpacing(-4)
                .foregroundStyle(Palette.paperInk).minimumScaleFactor(0.6)
                .padding(.horizontal, 18).frame(maxWidth: .infinity, alignment: .leading)
            BrandMark(size: 46)
                .frame(width: 88).frame(maxHeight: .infinity).background(Palette.paperInk)
                .overlay(alignment: .leading) { PaperPerforation(vertical: true).padding(.vertical, 12).offset(x: -1.5) }
        }
        .frame(width: 300, height: 168)
        .background(Palette.paper)
        .clipShape(TicketShape(stub: 88, radius: 20, notch: 10))
        .background { TicketShape(stub: 88, radius: 20, notch: 10).fill(Palette.paperInk.opacity(0.28)).offset(y: 12) }
        .dynamicTypeSize(...DynamicTypeSize.large)
    }
}

struct BrandMark: View {
    var size: CGFloat
    var body: some View {
        Image("BrandMark").resizable().frame(width: size, height: size)
            .clipShape(RoundedRectangle(cornerRadius: size * 0.27, style: .continuous))
            .accessibilityHidden(true)
    }
}

/// Плитка жанру: фарба заливає обличчя зліва за 450 мс, галочка вискакує.
struct GenreTile: View {
    let category: EventCategory
    let label: String
    let on: Bool
    /// Замість гліфа жанру: шпилька міста, пошук.
    var glyph: PoruchGlyph?
    let action: () -> Void

    var body: some View {
        let tint = Palette.surface.overlay(paint(category).opacity(0.18))
        Button(action: action) {
            HStack(spacing: 0) {
                PoruchIcon(glyph: glyph ?? categoryGlyph(category), size: 24).foregroundStyle(paintInk(category))
                    .frame(width: 50).frame(maxHeight: .infinity).background(paint(category))
                Text(label).font(PoruchFont.ticket(19)).kerning(-0.2)
                    .foregroundStyle(on ? paintInk(category) : Palette.ink)
                    .lineLimit(2).minimumScaleFactor(0.8)
                    .padding(.leading, 11).padding(.trailing, 22)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
                    .background(alignment: .leading) { paint(category).scaleEffect(x: on ? 1 : 0.001, anchor: .leading) }
                    .overlay(alignment: .topTrailing) {
                        PoruchIcon(glyph: PoruchIcons.check, size: 16).foregroundStyle(paintInk(category))
                            .scaleEffect(on ? 1 : 0).opacity(on ? 1 : 0).padding(7)
                    }
                    .background(tint)
            }
            .frame(minHeight: 64)
            .overlay(alignment: .leading) { PaperPerforation(vertical: true, color: on ? paint(category) : Palette.surface).padding(.vertical, 8).offset(x: 48.5) }
            .clipShape(TicketShape(stub: 50, radius: 16, notch: 6, leading: true))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
        .motion(.spring(duration: 0.45, bounce: 0.2), value: on)
        .accessibilityLabel(label)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// Картка часу: удень сонце сходить на жовтому, увечері місяць і зорі на фіолетовому.
struct SlotCard: View {
    let title: String
    let hint: String
    let evening: Bool
    let on: Bool
    let action: () -> Void

    private var tone: PanelTone { evening ? .violet : .yellow }
    @ViewBuilder private var fill: some View {
        if on { tone.fill } else { ZStack { Palette.surface; tone.fill.opacity(0.16) } }
    }
    private var text: Color { on ? tone.text : Palette.ink }

    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 6) {
                Text(title).font(PoruchFont.ticket(25, .title2)).multilineTextAlignment(.leading)
                Text(hint).textFont(13, .medium).opacity(0.8).multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .foregroundStyle(text)
            .padding(14).padding(.top, 50)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
            .frame(minHeight: 132)
            .background(alignment: .topTrailing) { sky.padding(.top, 6).padding(.trailing, 8) }
            .background { fill.clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous)) }
            .contentShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
        }
        .buttonStyle(PressableStyle())
        .motion(.spring(duration: 0.5, bounce: 0.3), value: on)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    private var sky: some View {
        let radius: CGFloat = evening ? 13 : 12
        return ZStack {
            ZStack {
                Circle().fill(on ? Palette.paper : .clear)
                Circle().stroke(text, lineWidth: 2.5)
            }
            .frame(width: radius * 2, height: radius * 2)
            .overlay {
                if evening { fill.clipShape(Circle()).frame(width: 20, height: 20).offset(x: 6, y: -6) }
            }
            .offset(y: on ? 0 : 12)
            if evening {
                star(2, x: -20, y: -18, delay: 0)
                star(1.6, x: 20, y: 22, delay: 0.12)
            }
        }
        .frame(width: 64, height: 64)
        .accessibilityHidden(true)
    }

    private func star(_ r: CGFloat, x: CGFloat, y: CGFloat, delay: Double) -> some View {
        Circle().fill(text).frame(width: r * 2, height: r * 2)
            .scaleEffect(on ? 1 : 0.2).opacity(on ? 1 : 0).offset(x: x, y: y)
            .motion(.spring(duration: 0.5).delay(delay), value: on)
    }
}

/// Формат: перемикач із чорною таблеткою, під ним місця — від камерного до повної зали.
struct CrowdPicker: View {
    let options: [(value: Crowd, title: String, hint: String)]
    @Binding var crowd: Crowd
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var from = 75

    private static let seats: [Crowd: Int] = [.intimate: 12, .medium: 40, .any: 75]

    var body: some View {
        let shown = Self.seats[crowd] ?? 75
        VStack(alignment: .leading, spacing: 0) {
            PillPicker(options: options.map { ($0.value, $0.title) }, selection: Binding(get: { crowd }, set: {
                from = shown
                crowd = $0
            }))

            FlowRow(spacing: 4) {
                ForEach(0..<75, id: \.self) { index in
                    let on = index < shown
                    RoundedRectangle(cornerRadius: 3).fill(PanelTone.orange.fill)
                        .frame(width: 10, height: 14)
                        .scaleEffect(on ? 1 : 0)
                        .opacity(on ? (crowd == .any && index >= 50 ? 1 - Double(index - 50) / 25 : 1) : 0)
                        .animation(reduceMotion ? nil : .spring(duration: 0.35).delay(Double(max(0, index - from)) * 0.01), value: shown)
                }
            }
            .frame(height: 54, alignment: .top).clipped()
            .padding(.top, 14)
            .accessibilityHidden(true)

            if let hint = options.first(where: { $0.value == crowd })?.hint {
                Text(hint).textFont(14, .medium).foregroundStyle(Palette.inkSecondary).padding(.top, 8)
            }
        }
    }
}

/// Обрані корінці падають у стос біля «Далі».
struct PickedStack: View {
    let colors: [Color]
    let text: String
    private let tilts: [Double] = [-10, 6, -4, 9, -7, 4]

    var body: some View {
        HStack(spacing: 0) {
            HStack(spacing: -12) {
                ForEach(Array(colors.suffix(6).enumerated()), id: \.offset) { index, color in
                    RoundedRectangle(cornerRadius: 6, style: .continuous).fill(color)
                        .frame(width: 22, height: 34)
                        .overlay(RoundedRectangle(cornerRadius: 6, style: .continuous).stroke(Palette.canvas, lineWidth: 2))
                        .rotationEffect(.degrees(tilts[index]))
                        .transition(.offset(y: -40).combined(with: .opacity))
                }
            }
            .padding(.leading, 18)
            if !text.isEmpty {
                Text(text).font(PoruchFont.ticket(18)).foregroundStyle(Palette.inkSecondary).lineLimit(1)
                    .padding(.leading, colors.isEmpty ? 0 : 10)
            }
        }
        .frame(maxWidth: .infinity, minHeight: 58, alignment: .leading)
        .motion(.spring(duration: 0.45, bounce: 0.3), value: colors.count)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(colors.isEmpty ? Copy.onboarding_picked_none : text)
    }
}

/// Чип «Про що сказати?»: аватарка з ініціалами у фарбі (для артиста), обраний — заливка й дзвіночок після імені.
/// Чип «стежити»: артист, район, склад події. Дзвіночок — коли обрано.
struct FollowChip: View {
    let name: String
    var avatar: EventCategory?
    /// Найближча дата артиста в місті.
    var date: String?
    let on: Bool
    var offFill: Color = Palette.surface
    var onFill: Color = Palette.ink
    var onInk: Color = Palette.onBrand
    /// Гліф перед назвою, поки не обрано.
    var off: PoruchGlyph?
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if let avatar {
                    Text(Faces.shared.initials(name: name)).font(PoruchFont.ticket(13)).foregroundStyle(paintInk(avatar))
                        .frame(width: 34, height: 34).background(paint(avatar), in: Circle())
                        .dynamicTypeSize(...DynamicTypeSize.xLarge)
                } else if !on, let off {
                    PoruchIcon(glyph: off, size: 14)
                }
                Text(name).textFont(15, .semibold).multilineTextAlignment(.leading)
                if let date { Text(date).font(PoruchFont.caption).opacity(0.7) }
                if on { PoruchIcon(glyph: PoruchIcons.bell, size: 16).transition(.scale.combined(with: .opacity)) }
            }
            .foregroundStyle(on ? onInk : Palette.ink)
            .padding(.leading, avatar == nil ? 16 : 5).padding(.trailing, avatar == nil ? 16 : 14)
            .frame(minHeight: 44)
            .background(on ? onFill : offFill, in: Capsule())
            .overlay { if !on { Capsule().strokeBorder(Palette.hairline) } }
            .contentShape(Capsule())
            .motion(.spring(duration: 0.3), value: on)
        }
        .buttonStyle(PressableStyle())
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}
