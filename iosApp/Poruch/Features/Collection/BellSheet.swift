import SwiftUI
import Shared

/// Обгортка над спільним `BellPresenter`; [period] — «Підбірка», з якої відкрили, nil — налаштування.
final class BellScreenModel: ObservableObject {
    @Published private(set) var state: BellScreenState
    private let presenter: BellPresenter
    private var subscription: Subscription?

    init(app: PoruchApp, period: DigestPeriod?, allowed: Bool) {
        presenter = BellPresenter(app: app, period: period, allowed: allowed)
        state = presenter.state.value as! BellScreenState
        subscription = presenter.observe { [weak self] state in self?.state = state }
    }

    func move(_ stop: Int) { presenter.move(stop: Int32(stop)) }
    func select(_ index: Int) { presenter.select(index: Int32(index)) }
    func add() { presenter.add() }
    func remove() { presenter.remove() }
    func save() { presenter.save() }
    func off() { presenter.off() }
    func answered(_ granted: Bool) { presenter.answered(granted: granted) }

    deinit {
        subscription?.close()
        presenter.close()
    }
}

/// «Дзвоник на тижні» (docs/digest-bell.md): дзвоник їздить під стрічкою справжніх подій тижня, кремовим засвічено те, про що
/// він скаже, а вгорі — саме те сповіщення, яке прийде.
struct BellSheet: View {
    @StateObject private var screen: BellScreenModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var height: CGFloat = 640

    init(app: PoruchApp, period: DigestPeriod?, allowed: Bool) {
        _screen = StateObject(wrappedValue: BellScreenModel(app: app, period: period, allowed: allowed))
    }

    var body: some View {
        let state = screen.state
        let two = state.bells.count > 1
        ScrollView {
            VStack(spacing: 0) {
                BellMoment(state: state)
                BellRibbon(state: state, move: screen.move, select: screen.select).padding(.top, 18)
                InkButton(title: !state.changed ? Copy.apply : two ? Copy.digest_bell_send_two : Copy.digest_bell_send(everyWords(state.bell)), wide: true, action: save)
                    .padding(.top, 6)
                HStack(spacing: 28) {
                    word(two ? Copy.digest_bell_remove : Copy.digest_bell_add, Palette.ink) { two ? screen.remove() : screen.add() }
                    if state.on {
                        word(Copy.digest_bell_off, Palette.inkSecondary) { screen.off(); dismiss() }
                    }
                }.padding(.top, 6)
            }
            .padding(.horizontal, Space.page).padding(.top, 26).padding(.bottom, Space.md)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
        .presentationBackground(Palette.sheet)
        .sensoryFeedback(.selection, trigger: state.bell.stop)
    }

    private func word(_ title: String, _ color: Color, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(PoruchFont.ticket(17, .headline)).foregroundStyle(color).multilineTextAlignment(.center).tapTarget()
        }.buttonStyle(PressableStyle())
    }

    private func save() {
        Task {
            // Питаємо щоразу: дозвіл могли ввімкнути в налаштуваннях, поки аркуш чекав.
            if await NotificationPermission.status() == .authorized { screen.save(); return dismiss() }
            guard await NotificationPermission.askable() else {
                if let url = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(url) }
                return
            }
            NotificationPermission.request { granted in
                screen.answered(granted)
                if granted { PushDelegate.registerIfAllowed(); dismiss() }
            }
        }
    }
}

/// Коли йдуть сповіщення: «Сповіщати», «Чт о 18:00», «Нд і чт».
struct BellPill: View {
    let bells: [DigestBell]
    var fill = Palette.surface
    let action: () -> Void

    private var label: String {
        guard let first = bells.first else { return Copy.digest_every_none }
        return bells.count > 1 ? Copy.digest_every_two(first.shortDay, bells[1].shortDay.lowercased()) : Copy.digest_every_at(first.shortDay, first.time)
    }

    var body: some View {
        let on = !bells.isEmpty
        Button(action: action) {
            HStack(spacing: 7) {
                PoruchIcon(glyph: on ? PoruchIcons.bellActive : PoruchIcons.bell, size: 17)
                Text(label).font(PoruchFont.ticket(17, .subheadline)).lineLimit(1)
            }
            .foregroundStyle(on ? Palette.ink : Palette.canvas)
            .padding(.horizontal, 16).frame(minHeight: 44)
            .background(on ? fill : Palette.ink, in: Capsule())
            .contentShape(Capsule())
        }
        .buttonStyle(PressableStyle())
        .motion(Motion.quick, value: on)
        .accessibilityLabel(Copy.digest_every_a11y)
        .accessibilityValue(bells.map(everyWords).joined(separator: ", "))
    }
}

/// Мить дзвінка: вечір — місяць на фіолетовому, ранок — сонце на жовтому. Унизу — справжнє сповіщення.
private struct BellMoment: View {
    let state: BellScreenState

    var body: some View {
        let bell = state.bell, night = bell.evening
        let tone: PanelTone = night ? .violet : .yellow
        VStack(alignment: .leading, spacing: 12) {
            VStack(alignment: .leading, spacing: 8) {
                Text(bell.fullDay).font(PoruchFont.ticket(30, .title)).kerning(-0.3)
                Text(bell.time).font(PoruchFont.figure(112)).monospacedDigit().kerning(-3.4).lineLimit(1).minimumScaleFactor(0.5)
                    .padding(.vertical, -14)
            }
            .foregroundStyle(tone.text)
            .padding(.leading, 20).padding(.top, 22)
            .accessibilityElement(children: .combine)
            Spacer(minLength: 0)
            preview.padding(.horizontal, 12).padding(.bottom, 12)
        }
        .frame(maxWidth: .infinity, minHeight: 284, alignment: .leading)
        .background(alignment: .topTrailing) { sky(night: night, fill: tone.fill) }
        .background(tone.fill)
        .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        .motion(Motion.ease(0.45), value: night)
    }

    private func sky(night: Bool, fill: Color) -> some View {
        ZStack(alignment: .topLeading) {
            Circle().fill(Palette.paper).frame(width: 76, height: 76).offset(x: 48, y: night ? 182 : 32).opacity(night ? 0 : 1)
            ZStack(alignment: .topLeading) {
                Circle().fill(Palette.paper).frame(width: 76, height: 76)
                Circle().fill(fill).frame(width: 64, height: 64).offset(x: 24, y: -9)
            }
            .offset(x: 48, y: night ? 32 : -98).opacity(night ? 1 : 0)
            Group {
                star(x: 22, y: 24, size: 6)
                star(x: 132, y: 22, size: 4.4)
                star(x: 132, y: 126, size: 5.2)
            }.opacity(night ? 1 : 0)
        }
        .frame(width: 150, height: 190, alignment: .topLeading)
        .motion(Motion.bounce(0.6), value: night)
        .decorative()
    }

    private func star(x: CGFloat, y: CGFloat, size: CGFloat) -> some View {
        Circle().fill(Palette.paper).frame(width: size, height: size).offset(x: x - size / 2, y: y - size / 2)
    }

    private var preview: some View {
        HStack(alignment: .top, spacing: 11) {
            BrandMark(size: 38)
            if state.ready {
                VStack(alignment: .leading, spacing: 3) {
                    Text(state.digest.map(digestTitle) ?? Copy.digest_bell_empty).textFont(15, .semibold).foregroundStyle(Palette.paperInk)
                    Text(state.digest.map(digestBody) ?? Copy.digest_bell_empty_body).textFont(14).foregroundStyle(Palette.paperInkSoft)
                }.lineLimit(2)
            }
            Spacer(minLength: 0)
        }
        .padding(14).frame(minHeight: 92, alignment: .top)
        .background(Palette.paper, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.updatesFrequently)
    }
}

/// Стрічка тижня з рейкою зупинок під нею; клітинка — пів доби, перша — вечір неділі напередодні.
private struct BellRibbon: View {
    let state: BellScreenState
    let move: (Int) -> Void
    let select: (Int) -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var scheme
    /// Дзвоник приїздить на своє місце, коли аркуш відкрився: видно, що він рухається.
    @State private var arrived = false
    /// Відступ пальця від середини дзвоника, поки його тягнуть.
    @State private var held: CGFloat?

    private static let cells = 15
    private static let ribbon: CGFloat = 112
    private static let rail: CGFloat = 146
    private static let edge: CGFloat = 12

    private var stops: Int { Int(DigestBell.companion.STOPS) }

    var body: some View {
        GeometryReader { geo in
            let cell = (geo.size.width - Self.edge * 2) / CGFloat(Self.cells)
            ZStack(alignment: .topLeading) {
                ZStack(alignment: .topLeading) {
                    RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Palette.surfaceMuted).frame(height: Self.ribbon)
                    ForEach(state.bells.indices, id: \.self) { index in part(index, cell: cell, width: geo.size.width) }
                    labels(cell)
                    seams(cell)
                    ForEach(state.cells.indices, id: \.self) { column($0, cell: cell) }
                    ForEach(0..<stops, id: \.self) { stop in
                        Capsule().fill(DigestBell(stop: Int32(stop)).evening ? PanelTone.violet.fill : PanelTone.yellow.fill)
                            .frame(width: cell - 2, height: 6).offset(x: x(CGFloat(stop), cell), y: Self.rail - 3)
                    }
                }
                // Жести тут, а не на спільному контейнері: інакше VoiceOver зливає дзвоник зі стрічкою й губить його значення.
                .frame(width: geo.size.width, height: 190, alignment: .topLeading)
                .contentShape(Rectangle())
                .gesture(drag(cell))
                .onTapGesture { point in tap(point.x, cell) }
                .decorative()
                ForEach(state.bells.indices, id: \.self) { index in knob(index, cell: cell).allowsHitTesting(false) }
            }
        }
        .frame(height: 190)
        .motion(Motion.ease(0.26), value: state)
        .onAppear { withMotion(Motion.ease(0.5)) { arrived = true } }
    }

    private func x(_ at: CGFloat, _ cell: CGFloat) -> CGFloat { Self.edge + cell * at }
    private func center(_ index: Int, _ cell: CGFloat) -> CGFloat { x(CGFloat(state.bells[index].stop) + 0.5, cell) }
    private func owner(_ cell: Int) -> Int { cell < state.cells.count ? Int(state.cells[cell].bell) : -1 }
    private var active: Int { Int(state.active) }

    // MARK: Дотик

    private func nearest(_ at: CGFloat, _ cell: CGFloat) -> Int {
        state.bells.indices.min { abs(center($0, cell) - at) < abs(center($1, cell) - at) } ?? 0
    }

    private func go(_ at: CGFloat, _ cell: CGFloat) {
        move(min(max(Int(((at - Self.edge) / cell - 0.5).rounded()), 0), stops - 1))
    }

    private func drag(_ cell: CGFloat) -> some Gesture {
        DragGesture(minimumDistance: 6)
            .onChanged { value in
                if held == nil {
                    let index = nearest(value.startLocation.x, cell)
                    let shift = value.startLocation.x - center(index, cell)
                    held = abs(shift) <= 28 ? shift : 0
                    select(index)
                }
                go(value.location.x - (held ?? 0), cell)
            }
            .onEnded { _ in held = nil }
    }

    private func tap(_ at: CGFloat, _ cell: CGFloat) {
        let index = nearest(at, cell), onBell = abs(at - center(index, cell)) <= 28
        select(index)
        if !onBell { go(at, cell) }
    }

    // MARK: Малюнок

    @ViewBuilder private func part(_ index: Int, cell: CGFloat, width: CGFloat) -> some View {
        let mine = (0..<Self.cells).filter { owner($0) == index }
        let from = !arrived ? x(1, cell) : mine.first.map { x(CGFloat($0), cell) } ?? x(CGFloat(state.bells[index].stop) + 1, cell)
        let to = mine.last.map { $0 == Self.cells - 1 ? width : x(CGFloat($0) + 1, cell) - 3 } ?? from
        TornPart().fill(index == active ? Palette.paper : Palette.paperDim).frame(width: max(to - from, 0), height: Self.ribbon).offset(x: from)
            .zIndex(index == active ? 1 : 0)
    }

    private func ink(_ cell: Int) -> Color {
        let owner = owner(cell)
        return owner == active || (owner >= 0 && scheme == .light) ? Palette.paperInk : owner >= 0 ? Palette.paper.opacity(0.85) : Palette.inkSecondary
    }

    private func labels(_ cell: CGFloat) -> some View {
        ForEach(0..<8, id: \.self) { day in
            Text(weekday(short: day)).font(PoruchFont.ticket(15, .subheadline)).foregroundStyle(ink(day * 2))
                .lineLimit(1).fixedSize().frame(width: day == 0 ? cell : cell * 2)
                .offset(x: x(day == 0 ? 0 : CGFloat(day * 2 - 1), cell), y: 9)
        }
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
        .zIndex(2)
    }

    private func seams(_ cell: CGFloat) -> some View {
        ForEach(0..<7, id: \.self) { day in
            let at = 1 + day * 2, inside = owner(at) == active && owner(at - 1) == active
            Path { $0.move(to: CGPoint(x: 1, y: 1)); $0.addLine(to: CGPoint(x: 1, y: 69)) }
                .stroke(inside ? Palette.tape : Palette.inkSecondary.opacity(0.38), style: StrokeStyle(lineWidth: 2, lineCap: .round, dash: [0, 5]))
                .frame(width: 2, height: 70).offset(x: x(CGFloat(at), cell) - 1, y: 34)
        }.zIndex(2)
    }

    private func column(_ index: Int, cell: CGFloat) -> some View {
        let mix = state.cells[index].mix, owner = owner(index)
        let tallest = state.cells.map { Int($0.count) }.max() ?? 0
        let unit = min(9.5, 64 / CGFloat(max(tallest, 1)))
        return ZStack(alignment: .bottom) {
            BellTicks(mix: mix, unit: unit, paint: { _ in Palette.inkSecondary }).opacity(owner < 0 ? 0.34 : 0)
            BellTicks(mix: mix, unit: unit, paint: paint).opacity(owner < 0 ? 0 : owner == active ? 1 : 0.5)
        }
        .frame(width: 17, height: 72)
        .scaleEffect(x: owner < 0 ? 0.72 : 1)
        .offset(x: x(CGFloat(index), cell) + (cell - 17) / 2, y: 33)
        .zIndex(2)
    }

    private func knob(_ index: Int, cell: CGFloat) -> some View {
        let bell = state.bells[index], on = index == active, size: CGFloat = on ? 56 : 44
        let at = arrived ? center(index, cell) : x(0.5, cell)
        return ZStack(alignment: .topLeading) {
            Rectangle().fill(Palette.ink).frame(width: 3, height: 34).offset(x: at - 1.5, y: Self.ribbon).decorative()
            ZStack {
                Circle().fill(Palette.sheet).padding(-5)
                Circle().fill(on ? Palette.ink : Palette.surface)
                if !on { Circle().strokeBorder(Palette.ink, lineWidth: 2) }
                PoruchIcon(glyph: PoruchIcons.bell, size: on ? 27 : 21).foregroundStyle(on ? Palette.canvas : Palette.ink)
                    .modifier(Swing(trigger: bell.stop, still: reduceMotion))
            }
            .frame(width: size, height: size)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(state.bells.count == 1 ? Copy.digest_every_a11y : index == 0 ? Copy.digest_bell_first : Copy.digest_bell_second)
            .accessibilityValue(everyWords(bell))
            .accessibilityAdjustableAction { direction in
                let step = direction == .increment ? 1 : -1
                var next = Int(bell.stop) + step
                while state.bells.contains(where: { Int($0.stop) == next }) { next += step }
                select(index)
                move(next)
            }
            .offset(x: at - size / 2, y: Self.rail - size / 2)
        }
        .zIndex(on ? 4 : 3)
    }
}

/// Стовпчик подій половини доби: до пʼяти пунктів на подію — риска кожній, тісніше — суцільні шматки жанрів.
private struct BellTicks: View {
    let mix: [GenreShare]
    let unit: CGFloat
    let paint: (EventCategory) -> Color

    var body: some View {
        VStack(spacing: unit >= 5 ? 2.5 : 0) {
            Spacer(minLength: 0)
            ForEach(mix.reversed(), id: \.category) { share in
                if unit >= 5 {
                    ForEach(0..<Int(share.count), id: \.self) { _ in
                        RoundedRectangle(cornerRadius: 2.5, style: .continuous).fill(paint(share.category)).frame(height: unit - 2.5)
                    }
                } else {
                    RoundedRectangle(cornerRadius: 1).fill(paint(share.category)).frame(height: max(CGFloat(share.count) * unit, 1.5))
                }
            }
        }
    }
}

/// Відірваний шматок стрічки: ліві кути — вирізи квитка.
private struct TornPart: Shape {
    func path(in rect: CGRect) -> Path {
        guard rect.width > 1 else { return Path() }
        let round = min(14, rect.width), bite: CGFloat = min(7, rect.width / 2)
        return Path { path in
            path.move(to: CGPoint(x: rect.minX + bite, y: rect.minY))
            path.addArc(tangent1End: CGPoint(x: rect.maxX, y: rect.minY), tangent2End: CGPoint(x: rect.maxX, y: rect.maxY), radius: round)
            path.addArc(tangent1End: CGPoint(x: rect.maxX, y: rect.maxY), tangent2End: CGPoint(x: rect.minX, y: rect.maxY), radius: round)
            path.addLine(to: CGPoint(x: rect.minX + bite, y: rect.maxY))
            path.addArc(center: CGPoint(x: rect.minX, y: rect.maxY), radius: bite, startAngle: .zero, endAngle: .degrees(-90), clockwise: true)
            path.addLine(to: CGPoint(x: rect.minX, y: rect.minY + bite))
            path.addArc(center: CGPoint(x: rect.minX, y: rect.minY), radius: bite, startAngle: .degrees(90), endAngle: .zero, clockwise: true)
            path.closeSubpath()
        }
    }
}

/// Дзвоник хитається, коли його переставили.
private struct Swing: ViewModifier {
    let trigger: Int32
    let still: Bool
    func body(content: Content) -> some View {
        content.keyframeAnimator(initialValue: 0.0, trigger: trigger) { view, angle in
            view.rotationEffect(.degrees(still ? 0 : angle), anchor: UnitPoint(x: 0.5, y: 0.12))
        } keyframes: { _ in
            CubicKeyframe(18, duration: 0.14)
            CubicKeyframe(-12, duration: 0.16)
            CubicKeyframe(5, duration: 0.14)
            CubicKeyframe(0, duration: 0.11)
        }
    }
}

// MARK: - Слова

private let ukrainian: Calendar = {
    var calendar = Calendar(identifier: .gregorian)
    calendar.locale = Locale(identifier: "uk")
    return calendar
}()

/// 0 і 7 — неділя.
private func weekday(short day: Int) -> String { capital(ukrainian.shortStandaloneWeekdaySymbols[day % 7]) }
private func capital(_ text: String) -> String { text.prefix(1).uppercased() + text.dropFirst() }

extension DigestBell {
    var time: String { "\(hour):00" }
    var shortDay: String { weekday(short: Int(day)) }
    var fullDay: String { capital(ukrainian.standaloneWeekdaySymbols[Int(day) % 7]) }
}

/// «щочетверга ввечері».
func everyWords(_ bell: DigestBell) -> String {
    let days = [
        Copy.digest_every_1, Copy.digest_every_2, Copy.digest_every_3, Copy.digest_every_4,
        Copy.digest_every_5, Copy.digest_every_6, Copy.digest_every_7
    ]
    let day = days[Int(bell.day) - 1]
    return bell.evening ? Copy.digest_every_evening(day) : Copy.digest_every_morning(day)
}

/// «на вихідних», «до пʼятниці»: [untilDay] — `DigestPeriod.untilDay`.
func periodWords(_ words: DigestWords, _ untilDay: Int32) -> String {
    switch words {
    case .week: return Copy.collection_week
    case .thisWeek: return Copy.collection_this_week
    case .weekdays: return Copy.collection_weekdays
    case .weekend: return Copy.collection_weekend
    case .twoDays: return Copy.collection_two_days
    case .tomorrow: return Copy.tomorrow.lowercased()
    case .today: return Copy.today.lowercased()
    default:
        return [
            Copy.collection_until_1, Copy.collection_until_2, Copy.collection_until_3, Copy.collection_until_4,
            Copy.collection_until_5, Copy.collection_until_6, Copy.collection_until_7
        ][Int(untilDay) - 1]
    }
}
