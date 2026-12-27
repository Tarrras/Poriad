import SwiftUI
import Shared

// Живий «Корінець» (docs/design-live.md): рух лише на справжніх даних, поки сцену видно; дотик зупиняє петлю
// назавжди; «Зменшити рух» показує підсумковий кадр.

// MARK: - Видимість

private struct LiveVisibility: ViewModifier {
    @Binding var live: Bool
    @Environment(\.scenePhase) private var phase
    @State private var onScreen = false
    /// Частка рамки в межах прокрутки. Не `onScrollVisibilityChange` з iOS 18: разом з `onAppear` він позначав
    /// «видимими» елементи під згином.
    @State private var inFrame = true

    func body(content: Content) -> some View {
        content.onGeometryChange(for: Bool.self) { proxy in
            guard let scroll = proxy.bounds(of: .scrollView), proxy.size.height > 0 else { return true }
            let seen = CGRect(origin: .zero, size: proxy.size).intersection(scroll)
            // 35 % — поріг сайту «сцена на екрані».
            return !seen.isNull && seen.height >= proxy.size.height * 0.35
        } action: { inFrame = $0 }
        .onAppear { onScreen = true }
        .onDisappear { onScreen = false }
        .onChange(of: onScreen && inFrame && phase == .active, initial: true) { _, value in live = value }
    }
}

extension View {
    /// `true`, поки вигляд на екрані й застосунок активний: петлі й відлік стоять поза екраном і у фоні.
    func liveWhileVisible(_ live: Binding<Bool>) -> some View { modifier(LiveVisibility(live: live)) }
}

// MARK: - Відлік

/// Щохвилини, в останню годину щосекунди; тікає точно на межі, де змінюється текст. Порожній — коли сцени не видно.
struct CountdownSchedule: TimelineSchedule {
    let start: Date?
    let running: Bool

    func entries(from startDate: Date, mode: TimelineScheduleMode) -> AnyIterator<Date> {
        var next: Date? = running ? startDate : nil
        let start = start
        return AnyIterator {
            guard let current = next else { return nil }
            let left = (start ?? current).timeIntervalSince(current)
            let step: TimeInterval = left > 0 && left <= 3600 && mode == .normal ? 1 : 60
            // Межа, на якій зміниться число (+10 мс, щоб уже по той бік).
            let boundary = left > 0 ? current.addingTimeInterval(left.truncatingRemainder(dividingBy: step) + 0.01) : current.addingTimeInterval(step)
            next = boundary > current ? boundary : current.addingTimeInterval(step)
            return current
        }
    }
}

func instant(_ date: Date) -> KotlinInstant {
    KotlinInstant.companion.fromEpochMilliseconds(epochMilliseconds: Int64(date.timeIntervalSince1970 * 1000))
}

func countdownText(_ value: Countdown) -> String {
    switch value {
    case let clock as CountdownClock: Copy.until_clock(clock.clock)
    case let hours as CountdownHours: Copy.until_hours("\(hours.hours)", "\(hours.minutes)")
    case let days as CountdownDays: Copy.until_days(Int(days.days))
    default: Copy.until_started
    }
}

/// Остання година й «почалось» — рожевий `hot` з крапкою; інакше чорнило з кремовим друком.
func countdownIsHot(_ value: Countdown) -> Bool { value is CountdownClock || value is CountdownUnderway }

/// Чип відліку з превʼю v3. `withinDays` — `TICKET_DAYS` на великому квитку («за 3 дні»), 1 у рейках.
struct CountdownChip: View {
    enum Size { case small, large }
    let event: Event
    var withinDays: Int32 = 1
    var size: Size = .small
    /// На «Ваше» й у підписах — лише текст, без чипа.
    var plain = false
    @State private var live = false

    var body: some View {
        TimelineView(CountdownSchedule(start: parseEventDate(event.startsAt), running: live)) { context in
            if let value = event.countdown(now: instant(context.date), withinDays: withinDays) {
                label(value)
            }
        }
        .liveWhileVisible($live)
    }

    @ViewBuilder private func label(_ value: Countdown) -> some View {
        let hot = countdownIsHot(value)
        let text = Text(countdownText(value)).monospacedDigit().lineLimit(1)
        if plain {
            text
        } else {
            HStack(spacing: size == .large ? 6 : 5) {
                if hot { Circle().fill(Palette.paper).frame(width: size == .large ? 7 : 6, height: size == .large ? 7 : 6) }
                text
            }
            .font(PoruchFont.ticket(size == .large ? 17 : 13, .caption))
            .padding(.horizontal, size == .large ? 14 : 8)
            .frame(height: size == .large ? 36 : 22)
            .foregroundStyle(Palette.paper)
            .background(hot ? Palette.hotFill : Palette.paperInk, in: Capsule())
            .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(countdownText(value))
            .accessibilityAddTraits(.updatesFrequently)
        }
    }
}

// MARK: - Число, що рахується

let ukrainianNumber: NumberFormatter = {
    let formatter = NumberFormatter()
    formatter.locale = Locale(identifier: "uk_UA")
    formatter.numberStyle = .decimal
    return formatter
}()

/// 0 → N при першій появі за 900 мс; далі перекочується до нового значення. «Зменшити рух» — одразу N.
struct RollingNumber: View {
    let value: Int
    @State private var shown: Int?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let current = shown ?? (reduceMotion ? value : 0)
        Text(ukrainianNumber.string(from: NSNumber(value: current)) ?? "\(current)")
            .monospacedDigit()
            .contentTransition(.numericText(value: Double(current)))
            .onChange(of: value, initial: true) { _, new in
                if reduceMotion { shown = new } else { withAnimation(Motion.count) { shown = new } }
            }
            .accessibilityLabel("\(value)")
    }
}

// MARK: - Місця

/// Як `seatsHtml()` сайту: суцільні — через «Поряд», контурні — записані поза ним, пунктир — вільні, жовті за рискою — черга.
struct SeatDots: View {
    enum Style { case big, small }
    let layout: SeatLayout
    let category: EventCategory
    var style: Style = .big
    /// На кремовому обличчі квитка вільні — друк 25 %, на полотні — пунктир `inkTertiary`.
    var onPaper = false
    /// Індекс «вашого» місця: кільце й вискок.
    var mine: Int? = nil
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var size: CGSize { style == .big ? CGSize(width: 17, height: 25) : CGSize(width: 12, height: 16) }
    private var radius: CGFloat { style == .big ? 6 : 4 }
    private var gap: CGFloat { style == .big ? 6 : 4 }

    var body: some View {
        Group {
            if let dots = layout as? SeatLayoutDots {
                FlowRow(spacing: gap) { seats(dots) }
            } else if let meter = layout as? SeatLayoutMeter {
                SeatMeter(fraction: Double(meter.fraction), category: category)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(seatsSentence(layout))
    }

    @ViewBuilder private func seats(_ dots: SeatLayoutDots) -> some View {
        let via = Int(dots.viaPoriad), outside = Int(dots.outside), free = Int(dots.free), queue = Int(dots.queue)
        ForEach(0..<(via + outside + free), id: \.self) { index in
            let kind: SeatKind = index < via ? .via : index < via + outside ? .outside : .free
            seat(kind, index: index)
        }
        if queue > 0 {
            Capsule().fill(Palette.inkTertiary).frame(width: 2, height: size.height * 0.7).frame(height: size.height)
            ForEach(0..<queue, id: \.self) { index in seat(.queue, index: via + outside + free + index) }
        }
    }

    private func seat(_ kind: SeatKind, index: Int) -> some View {
        SeatDot(
            kind: kind, size: size, radius: radius, paint: paint(category), onPaper: onPaper, mine: index == mine,
            delay: reduceMotion ? nil : 0.2 + Double(index) * 0.04
        )
    }
}

enum SeatKind: Equatable { case via, outside, free, queue }

private struct SeatDot: View {
    let kind: SeatKind
    let size: CGSize
    let radius: CGFloat
    let paint: Color
    let onPaper: Bool
    let mine: Bool
    /// nil — без вискоку (Reduce Motion).
    let delay: Double?
    @State private var popped = false
    @State private var pops = 0

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        ZStack {
            switch kind {
            case .via: shape.fill(paint)
            // Записані не через «Поряд» — приглушена заливка, не обводка: так не плутаються з вільними.
            case .outside: shape.fill(onPaper ? Palette.paperInk.opacity(0.2) : Palette.inkTertiary.opacity(0.3))
            case .queue: shape.fill(Palette.queueSeat)
            case .free:
                if onPaper {
                    shape.strokeBorder(Palette.paperInk.opacity(0.25), lineWidth: 2)
                } else {
                    shape.strokeBorder(Palette.inkTertiary, style: StrokeStyle(lineWidth: 2, dash: [3, 3])).opacity(0.75)
                }
            }
        }
        .frame(width: size.width, height: size.height)
        .overlay {
            if mine {
                shape.inset(by: -2).stroke(Palette.canvas, lineWidth: 2)
                    .overlay(shape.inset(by: -4).stroke(Palette.ink, lineWidth: 2))
            }
        }
        .scaleEffect(delay == nil || popped ? 1 : 0.2)
        .keyframeAnimator(initialValue: 1.0, trigger: pops) { content, scale in
            content.scaleEffect(scale)
        } keyframes: { _ in
            KeyframeTrack {
                LinearKeyframe(0.2, duration: 0.01)
                CubicKeyframe(1.35, duration: 0.27)
                CubicKeyframe(1, duration: 0.18)
            }
        }
        .onAppear {
            guard let delay, !popped else { popped = true; return }
            withAnimation(Motion.bounce(0.45).delay(delay)) { popped = true }
        }
        // Повторне оновлення рухає лише те, що змінилось: нова зайнята крапка вискакує.
        .onChange(of: kind) { _, new in if delay != nil, new != .free { pops += 1 } }
        .onChange(of: mine) { _, new in if delay != nil, new { pops += 1 } }
    }
}

/// Понад 40 місць — смужка: доріжка 6, при першій появі росте зліва.
struct SeatMeter: View {
    let fraction: Double
    let category: EventCategory
    @State private var grown = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Capsule().fill(Palette.surfaceMuted)
            .overlay(alignment: .leading) {
                GeometryReader { proxy in
                    Capsule().fill(paint(category)).frame(width: proxy.size.width * (grown || reduceMotion ? min(max(fraction, 0), 1) : 0))
                }
            }
            .frame(height: 6)
            .onAppear { withAnimation(Motion.ease(0.9).delay(0.2)) { grown = true } }
            .accessibilityHidden(true)
    }
}

/// «Зайнято 12 з 12, у черзі 3» — одним реченням для VoiceOver.
func seatsSentence(_ layout: SeatLayout) -> String {
    if let dots = layout as? SeatLayoutDots {
        let taken = Int(dots.viaPoriad + dots.outside), all = taken + Int(dots.free)
        return dots.queue > 0 ? Copy.seats_sentence_queue("\(taken)", "\(all)", "\(dots.queue)") : Copy.seats_sentence("\(taken)", "\(all)")
    }
    if let meter = layout as? SeatLayoutMeter { return Copy.seats_sentence("\(meter.taken)", "\(meter.capacity)") }
    return ""
}

func seatLayout(_ room: Gathering, joinedExtra: Bool = false, queue: Int = 0) -> SeatLayout? {
    SeatLayoutCompanion.shared.of(
        taken: room.attendeeCount + (joinedExtra ? 1 : 0), outside: room.outside, capacity: room.capacity, queue: Int32(queue)
    )
}

/// Рядок, що переносить елементи, як `flex-wrap`.
struct FlowRow: Layout {
    var spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        var x: CGFloat = 0, y: CGFloat = 0, line: CGFloat = 0, widest: CGFloat = 0
        for view in subviews {
            let size = size(view, within: width)
            if x > 0, x + size.width > width { y += line + spacing; x = 0; line = 0 }
            x += size.width + spacing
            line = max(line, size.height)
            widest = max(widest, x - spacing)
        }
        return CGSize(width: proposal.width ?? widest, height: y + line)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, line: CGFloat = 0
        for view in subviews {
            let size = size(view, within: bounds.width)
            if x > bounds.minX, x + size.width > bounds.maxX { y += line + spacing; x = bounds.minX; line = 0 }
            view.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing
            line = max(line, size.height)
        }
    }

    /// Ширший за весь ряд (чип на найбільшому шрифті) міряємо ще раз у його ширині, щоб не виходив за край.
    private func size(_ view: LayoutSubview, within width: CGFloat) -> CGSize {
        let ideal = view.sizeThatFits(.unspecified)
        return ideal.width > width ? view.sizeThatFits(ProposedViewSize(width: width, height: nil)) : ideal
    }
}

// MARK: - Штамп «Ви йдете»

/// 2,4× → 1× за 280 мс під кутом −10°, хаптик в момент удару. `hit` міняється лише від власного дотику людини.
struct GoingStamp: View {
    let shown: Bool
    let hit: Int
    var text = Copy.going
    var color = Palette.stampGreen
    /// На афіші штампу потрібне тло паперу: без нього його з'їдає фото.
    var fill: Color = .clear
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var impact = 0

    var body: some View {
        Text(text.uppercased())
            .font(PoruchFont.ticket(19, .headline)).kerning(1.3)
            .foregroundStyle(color)
            .padding(.horizontal, 10).padding(.top, 7).padding(.bottom, 5)
            .overlay(RoundedRectangle(cornerRadius: 5).strokeBorder(color, lineWidth: 3))
            .padding(3.5)
            .overlay(RoundedRectangle(cornerRadius: 7).strokeBorder(color, lineWidth: 1.5))
            .background(fill, in: RoundedRectangle(cornerRadius: 7))
            .dynamicTypeSize(...DynamicTypeSize.xxLarge)
            .rotationEffect(.degrees(-10))
            .scaleEffect(shown || reduceMotion ? 1 : 2.4)
            .opacity(shown ? 1 : 0)
            .animation(reduceMotion ? nil : shown ? .timingCurve(0.55, 0, 0.8, 0.3, duration: 0.28) : .easeIn(duration: 0.16), value: shown)
            .sensoryFeedback(.impact(weight: .heavy), trigger: impact)
            .onChange(of: hit) { _, _ in
                DispatchQueue.main.asyncAfter(deadline: .now() + (reduceMotion ? 0 : 0.28)) { impact += 1 }
            }
            .accessibilityHidden(true)
    }
}

/// «Ви організатор» / «За посиланням»: друк чорнилом з подвійною рамкою, 2,4× → 1× під −9°.
struct InkStamp: View {
    let text: String
    let shown: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Text(text.uppercased())
            .font(PoruchFont.ticket(15, .subheadline)).kerning(1.05)
            .foregroundStyle(Palette.paperInk)
            .padding(.horizontal, 8).padding(.top, 5).padding(.bottom, 4)
            .background(Palette.paper.opacity(0.6), in: RoundedRectangle(cornerRadius: 5))
            .overlay(RoundedRectangle(cornerRadius: 5).strokeBorder(Palette.paperInk, lineWidth: 2.5))
            .padding(3.5)
            .overlay(RoundedRectangle(cornerRadius: 7).strokeBorder(Palette.paperInk, lineWidth: 1.5))
            .dynamicTypeSize(...DynamicTypeSize.xxLarge)
            .rotationEffect(.degrees(-9))
            .scaleEffect(shown || reduceMotion ? 1 : 2.4)
            .opacity(shown || reduceMotion ? 1 : 0)
            .animation(reduceMotion ? nil : .timingCurve(0.55, 0, 0.8, 0.3, duration: 0.28), value: shown)
    }
}

/// Квиток здригається на 4 pt, коли падає штамп.
struct Thud: ViewModifier {
    let trigger: Int
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    func body(content: Content) -> some View {
        content.keyframeAnimator(initialValue: CGFloat(0), trigger: trigger) { view, drop in
            view.offset(y: reduceMotion ? 0 : drop).scaleEffect(reduceMotion ? 1 : 1 - drop * 0.002)
        } keyframes: { _ in
            KeyframeTrack {
                LinearKeyframe(0, duration: 0.25)
                CubicKeyframe(4, duration: 0.12)
                CubicKeyframe(0, duration: 0.22)
            }
        }
    }
}

// MARK: - Друк на квитку

/// Мітка жанру фарбою: «ІГРИ».
struct GenreTag: View {
    let category: EventCategory
    var size: CGFloat = 13
    /// «Стендап · квиток у гаманці».
    var suffix: String? = nil
    var body: some View {
        Text(([categoryName(category)] + [suffix].compactMap { $0 }).joined(separator: " · ").uppercased())
            .font(PoruchFont.ticket(size, .caption)).kerning(size * 0.06)
            .foregroundStyle(paintInk(category))
            .padding(.horizontal, size * 0.6).padding(.top, 5).padding(.bottom, 4)
            .background(paint(category), in: RoundedRectangle(cornerRadius: 6, style: .continuous))
            .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
            .lineLimit(1)
    }
}

/// Корінець з часом і днем: «19:00 / СЬОГОДНІ».
struct StubClock: View {
    let event: Event
    var timeSize: CGFloat = 40
    var daySize: CGFloat = 11
    var body: some View {
        let parts = stubParts(event, medium: true)
        VStack(spacing: 6) {
            Text(parts.big).font(PoruchFont.figure(timeSize, .title)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6)
            Text(parts.small).font(PoruchFont.ticket(daySize, .caption2)).kerning(daySize * 0.06).lineLimit(2)
                .multilineTextAlignment(.center).minimumScaleFactor(0.7)
        }
        .foregroundStyle(ticketStubInk(event))
        .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
        .padding(.horizontal, Space.xs)
    }
}

// MARK: - Квиток з корінцем ліворуч

/// Рейки головної, «Від людей», «Ваше»: корінець жанрової фарби ліворуч, обличчя кремове або поверхня.
struct StubTicket<Stub: View, Face: View>: View {
    let paint: Color
    var stub: CGFloat = 92
    var radius: CGFloat = 16
    var face: Color = Palette.paper
    /// Поверхня на полотні — з тонким краєм, як `.tk` з `--edge` у превʼю.
    var edged = false
    /// Тінь — зсунута підкладка без розмиття: розмита на квитку, що рухається, перераховується щокадру (як на Android).
    var drop = false
    @ViewBuilder let stubContent: () -> Stub
    @ViewBuilder let content: () -> Face
    @ScaledMetric(relativeTo: .title) private var scale: CGFloat = 1

    var body: some View {
        let width = stub * min(max(scale, 1), 1.3)
        let shape = TicketShape(stub: width, radius: radius, notch: 10, leading: true)
        HStack(spacing: 0) {
            stubContent().frame(width: width).frame(maxHeight: .infinity)
            content().frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        }
        // Корінець фарбуємо на всю площу квитка: окремий шар на ширину корінця під поворотом обрізався б власним круглим кутом.
        .background { ZStack { face; StubArea(width: width).fill(paint) } }
        .overlay(alignment: .leading) { PaperPerforation(vertical: true, color: face).padding(.vertical, 12).offset(x: width - 1.5) }
        .clipShape(shape)
        .background { if drop { shape.fill(Palette.paperInk.opacity(0.2)).offset(y: 8) } }
        .overlay { if edged { shape.stroke(Palette.hairline, lineWidth: 1) } }
        .contentShape(shape)
    }
}

private struct StubArea: Shape {
    let width: CGFloat
    func path(in rect: CGRect) -> Path { Path(CGRect(x: rect.minX, y: rect.minY, width: width, height: rect.height)) }
}

extension StubTicket where Stub == StubClock {
    init(
        event: Event, stub: CGFloat = 92, timeSize: CGFloat = 40, radius: CGFloat = 16,
        face: Color = Palette.paper, edged: Bool = false, @ViewBuilder content: @escaping () -> Face
    ) {
        self.init(paint: ticketStub(event), stub: stub, radius: radius, face: face, edged: edged,
                  stubContent: { StubClock(event: event, timeSize: timeSize) }, content: content)
    }
}
