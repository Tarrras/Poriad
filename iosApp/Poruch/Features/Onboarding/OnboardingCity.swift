import SwiftUI
import Shared

enum CityPlace { case ask, finding, found, pick }

/// Стан кроку «Де шукаємо?» живе в `OnboardingView`: повернення на крок його не скидає.
struct CityAnswer {
    var place = CityPlace.ask
    var city: CityResult?
    var choice: CityChoice?
    /// Замість підзаголовка: геолокацію не дозволено або не вийшло визначити.
    var notice: String?
    var searching = false
    var query = ""
    /// Кожне нове місто знову садить шпильку.
    var hop = 0
}

/// Місто з афішею — фарба за порядком `HomeLocation.covered`, інше — «природа».
func cityPaint(_ name: String?) -> EventCategory {
    HomeLocation.companion.covered.firstIndex { $0.city == name }.map { cityPaints[$0 % cityPaints.count] } ?? .outdoors
}

private let cityPaints: [EventCategory] = [.comedy, .games, .social, .music, .art]

/// Бірюзова мапа: шпилька підстрибує серед подій, «Шукаємо…» розходиться колами, знайдене місто лягає штампом.
/// Координати — з дошки 366×578; мапа й шпилька тримаються низу картки.
struct CityCard: View {
    let answer: CityAnswer
    let other: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var height: CGFloat = 578
    @State private var start = Date.now

    private var found: Bool { answer.place == .found }
    private var pick: Bool { answer.place == .pick }
    private var landed: Bool { found || (pick && answer.city != nil) }
    private var looping: Bool { !reduceMotion && !landed }
    /// Низький екран стискає відступи від низу, щоб події не налазили на текст.
    private var fit: CGFloat { min(1, height / 578) }
    /// Великий шрифт: місце під шпильку й події — під текстом, а не поверх нього.
    private var reserve: CGFloat { typeSize.isAccessibilitySize && !pick ? (found ? 460 : 360) : 0 }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(Copy.onboarding_city_title).font(PoruchFont.ticket(50, .largeTitle)).kerning(-1.25)
                .accessibilityAddTraits(.isHeader)
            // Відмова чи збій — лише поки місто не обрано.
            Text((answer.city == nil ? answer.notice : nil) ?? Copy.onboarding_city_body).font(PoruchFont.ticket(19))
                .fixedSize(horizontal: false, vertical: true)
                .padding(.trailing, pick ? 84 : 0)
        }
        .foregroundStyle(paintInk(.kids))
        .padding(.horizontal, 20).padding(.top, 26).padding(.bottom, 20 + reserve)
        .frame(maxWidth: .infinity, alignment: .topLeading)
        .frame(minHeight: pick ? 214 : nil, maxHeight: pick ? nil : .infinity, alignment: .top)
        .background { CityMapArt() }
        .overlay {
            TimelineView(.animation(paused: !looping)) { context in
                pinPoint(looping ? context.date.timeIntervalSince(start) : 0)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: pick ? .bottomTrailing : .bottom)
            .padding(.bottom, pick ? 92 : (found ? 260 : 206) * fit)
            .padding(.trailing, pick ? 50 : 0)
            .accessibilityHidden(true)
        }
        // «Інше місто» під штампом росте зі шрифтом.
        .overlay(alignment: .bottom) { stamp.padding(.bottom, (typeSize.isAccessibilitySize ? 104 : 64) * fit) }
        .overlay(alignment: .bottom) {
            if found {
                Button(action: other) {
                    Text(Copy.onboarding_city_other).font(PoruchFont.ticket(18)).underline()
                        .foregroundStyle(paintInk(.kids)).frame(maxWidth: .infinity, minHeight: 44)
                }
                .buttonStyle(PressableStyle())
                .padding(.bottom, 10)
                .transition(.opacity)
            }
        }
        .background(paint(.kids))
        .clipShape(RoundedRectangle(cornerRadius: Corner.panel, style: .continuous))
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { if !pick { height = $0 } }
        .onChange(of: answer.place) { start = .now }
        .onChange(of: answer.notice) { _, notice in
            if let notice { AccessibilityNotification.Announcement(notice).post() }
        }
        .onChange(of: found) { _, found in
            if found, let name = answer.city?.name { AccessibilityNotification.Announcement("\(Copy.onboarding_city_yours): \(name)").post() }
        }
    }

    // MARK: Шпилька

    private func pinPoint(_ time: Double) -> some View {
        // Підскок шпильки й тінь під нею: 1,8 с туди й назад.
        let bob = looping ? (1 - cos(2 * .pi * time / 1.8)) / 2 : 0
        return ZStack {
            ForEach(Array(nearby.enumerated()), id: \.offset) { index, spot in
                let shown = nearState(index, time)
                MiniTicket(category: spot.category)
                    .scaleEffect(shown.scale).rotationEffect(.degrees(shown.angle)).opacity(shown.opacity)
                    .offset(x: spot.x, y: spot.y)
                    .animation(found && !reduceMotion ? Motion.bounce(0.5).delay(0.25 + Double(index) * 0.07) : nil, value: found)
            }
            if answer.place == .finding {
                ForEach(0..<2, id: \.self) { ring in
                    let wave = ripple(ring, time)
                    Ellipse().strokeBorder(Palette.paper, lineWidth: 3).frame(width: 60, height: 28)
                        .scaleEffect(wave.scale).opacity(wave.opacity)
                }
            }
            Ellipse().fill(Palette.paperInk.opacity(0.3)).frame(width: 32, height: 10)
                .scaleEffect(1 - 0.3 * bob).opacity(1 - 0.6 * bob)
            ZStack(alignment: .topLeading) {
                PinShape().fill(Palette.paperInk)
                Circle().fill(answer.city.map { paint(cityPaint($0.name)) } ?? Palette.paper)
                    .frame(width: 18, height: 18).offset(x: 18, y: 17)
                    .animation(.easeInOut(duration: 0.3), value: answer.city?.name)
            }
            .frame(width: 54, height: 68)
            .keyframeAnimator(initialValue: Landing(), trigger: reduceMotion ? 0 : answer.hop) { pin, landing in
                pin.scaleEffect(x: landing.width, y: landing.height, anchor: .bottom).offset(y: landing.drop)
            } keyframes: { _ in
                KeyframeTrack(\.drop) {
                    MoveKeyframe(-70)
                    CubicKeyframe(0, duration: 0.39)
                    LinearKeyframe(0, duration: 0.31)
                }
                KeyframeTrack(\.width) {
                    LinearKeyframe(1, duration: 0.3)
                    CubicKeyframe(1.08, duration: 0.09)
                    SpringKeyframe(1, duration: 0.31)
                }
                KeyframeTrack(\.height) {
                    LinearKeyframe(1, duration: 0.3)
                    CubicKeyframe(0.9, duration: 0.09)
                    SpringKeyframe(1, duration: 0.31)
                }
            }
            .offset(y: -34 - 10 * bob)
        }
        .frame(width: 0, height: 0)
    }

    /// Події навколо шпильки: поки питаємо, спалахують по черзі (4,2 с на коло); знайшли — вискакують усі.
    private func nearState(_ index: Int, _ time: Double) -> (scale: Double, opacity: Double, angle: Double) {
        let angle = nearby[index].angle
        switch answer.place {
        case .found: return (1, 1, angle)
        case .ask:
            guard !reduceMotion else { return (1, 1, angle) }
            let cycle = (time - Double(index) * 0.84) / 4.2
            guard cycle >= 0 else { return (0.3, 0, angle) }
            let phase = cycle - cycle.rounded(.down)
            let shown = switch phase {
            case ..<0.12: ease(phase / 0.12)
            case ..<0.62: 1.0
            case ..<0.74: 1 - ease((phase - 0.62) / 0.12)
            default: 0.0
            }
            return (0.3 + 0.7 * shown, shown, angle)
        default: return (0.3, 0, 0)
        }
    }

    /// Два кола, друге на 0,65 с пізніше; «Зменшити рух» лишає одне нерухоме.
    private func ripple(_ ring: Int, _ time: Double) -> (scale: Double, opacity: Double) {
        guard !reduceMotion else { return ring == 0 ? (1, 0.9) : (1, 0) }
        let cycle = (time - Double(ring) * 0.65) / 1.3
        guard cycle >= 0 else { return (0.3, 0) }
        let wave = ease(cycle - cycle.rounded(.down))
        return (0.3 + 2.3 * wave, 0.9 * (1 - wave))
    }

    // MARK: Штамп

    private var stamp: some View {
        let category = cityPaint(answer.city?.name)
        let shape = TicketShape(stub: 70, radius: 18, notch: 9)
        return HStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 7) {
                Text(Copy.onboarding_city_yours.uppercased()).font(PoruchFont.ticket(12)).kerning(0.96)
                    .foregroundStyle(Palette.paperInkSoft)
                Text(answer.city?.name ?? "").font(PoruchFont.ticket(38)).kerning(-0.76).foregroundStyle(Palette.paperInk)
                    .lineLimit(1).minimumScaleFactor(0.5)
            }
            .padding(.horizontal, 16).frame(width: 178, alignment: .leading)
            PoruchIcon(glyph: PoruchIcons.pin, size: 30).foregroundStyle(paintInk(category))
                .frame(maxWidth: .infinity, maxHeight: .infinity).background(paint(category))
                .overlay(alignment: .leading) { PaperPerforation(vertical: true).padding(.vertical, 12).offset(x: -1.5) }
        }
        .frame(width: 248, height: 96)
        .background(Palette.paper)
        .clipShape(shape)
        // Нерозмитий силует замість тіні, як у віяла вітання: штамп обертається.
        .background { shape.fill(Palette.paperInk.opacity(0.28)).offset(y: 12) }
        .rotationEffect(.degrees(found ? -3 : -10))
        .scaleEffect(found ? 1 : 0.8)
        .offset(y: found ? 0 : 40)
        .opacity(found ? 1 : 0)
        .animation(reduceMotion ? nil : found ? Motion.bounce(0.6).delay(0.35) : Motion.ease(0.3), value: found)
        .dynamicTypeSize(...DynamicTypeSize.large)
        .accessibilityElement(children: .combine)
        .accessibilityHidden(!found)
    }
}

/// Міста з афішею квитками, як жанри; «Інше місто» відкриває пошук, а потім носить назву знайденого.
struct CityTiles: View {
    @Binding var answer: CityAnswer
    let suggestions: [CityResult]
    let search: (String) -> Void
    let choose: (CityResult, CityChoice) -> Void
    @FocusState private var focused: Bool
    private let searchBox = "citySearch"

    var body: some View {
        ScrollViewReader { scroller in
            // Клавіатура піднімає лише поле, а не підказки під ним: інакше вони лишались би за нижньою панеллю.
            let reveal = { withMotion(Motion.ease(0.3)) { scroller.scrollTo(searchBox, anchor: .bottom) } }
            tiles
                // Коли клавіатура вже стала й наступним тактом: інакше системна прокрутка до поля перебиває нашу.
                .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardDidShowNotification)) { _ in
                    if focused { Task { reveal() } }
                }
                .onChange(of: suggestions) { _, found in if !found.isEmpty { reveal() } }
        }
        .onChange(of: answer.query) { _, query in search(query) }
    }

    private var tiles: some View {
        let covered = HomeLocation.companion.covered
        let other = answer.city.flatMap { city in covered.contains { $0.city == city.name } ? nil : city.name }
        return VStack(alignment: .leading, spacing: 12) {
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                ForEach(covered, id: \.city) { place in
                    GenreTile(category: cityPaint(place.city), label: place.city, on: answer.city?.name == place.city,
                              glyph: PoruchIcons.pin) {
                        choose(CityResult(name: place.city, latitude: place.latitude, longitude: place.longitude), .picked)
                    }
                }
                GenreTile(category: .outdoors, label: other ?? Copy.onboarding_city_other, on: other != nil, glyph: PoruchIcons.search) {
                    withMotion(Motion.ease(0.3)) { answer.searching.toggle() }
                    // Поле зʼявляється цим же проходом: фокус — наступним.
                    if answer.searching { Task { focused = true } }
                }
            }
            if answer.searching {
                VStack(alignment: .leading, spacing: 10) {
                    SearchField(text: $answer.query, placeholder: Copy.onboarding_city_search, label: Copy.onboarding_city_search)
                        .focused($focused)
                    FlowLayout(spacing: Space.sm) {
                        ForEach(suggestions, id: \.self) { city in
                            Chip(label: city.name, glyph: PoruchIcons.pin, selected: answer.city?.name == city.name) {
                                focused = false
                                choose(city, .searched)
                            }
                        }
                    }
                }
                .id(searchBox)
                .transition(.opacity.combined(with: .offset(y: -8)))
            }
        }
    }
}

private struct Landing {
    var drop = 0.0
    var width = 1.0
    var height = 1.0
}

/// Зсув від шпильки, нахил і жанр — `NEAR` з дошки.
private let nearby: [(x: CGFloat, y: CGFloat, angle: Double, category: EventCategory)] = [
    (-118, -46, -12, .music), (104, -88, 10, .comedy), (-96, 58, 8, .art), (112, 30, -8, .games), (-6, -142, 4, .social)
]

/// Крива сайту `cubic-bezier(.2, .8, .2, 1)` наближено: різкий старт, м'який кінець.
private func ease(_ x: Double) -> Double { 1 - pow(1 - x, 3) }

private struct MiniTicket: View {
    let category: EventCategory
    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 6, style: .continuous)
        HStack(spacing: 0) { paint(category).frame(width: 27); Palette.paper }
            .frame(width: 40, height: 26)
            .clipShape(shape)
            .background { shape.fill(Palette.paperInk.opacity(0.22)).offset(y: 5) }
    }
}

/// Шпилька 54×68 з дошки: вістря внизу посередині.
private struct PinShape: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        path.move(to: CGPoint(x: 27, y: 66))
        path.addCurve(to: CGPoint(x: 4, y: 26), control1: CGPoint(x: 27, y: 66), control2: CGPoint(x: 4, y: 43))
        path.addArc(center: CGPoint(x: 27, y: 26), radius: 23, startAngle: .degrees(180), endAngle: .degrees(0), clockwise: false)
        path.addCurve(to: CGPoint(x: 27, y: 66), control1: CGPoint(x: 50, y: 43), control2: CGPoint(x: 27, y: 66))
        path.closeSubpath()
        return path
    }
}

/// Паперова мапа з дошки: річка, вулиці, квартали; тримається низу, як `xMidYMax slice`.
private struct CityMapArt: View {
    var body: some View {
        Canvas { context, size in
            let scale = max(size.width / 366, size.height / 578)
            context.translateBy(x: (size.width - 366 * scale) / 2, y: size.height - 578 * scale)
            context.scaleBy(x: scale, y: scale)
            var river = Path()
            river.move(to: CGPoint(x: -30, y: 452))
            river.addCurve(to: CGPoint(x: 176, y: 470), control1: CGPoint(x: 40, y: 410), control2: CGPoint(x: 96, y: 500))
            river.addCurve(to: CGPoint(x: 400, y: 420), control1: CGPoint(x: 256, y: 440), control2: CGPoint(x: 300, y: 392))
            context.stroke(river, with: .color(Palette.paperInk.opacity(0.12)), style: StrokeStyle(lineWidth: 44, lineCap: .round))
            for street in streets {
                var path = Path()
                path.move(to: CGPoint(x: street.0, y: street.1))
                path.addLine(to: CGPoint(x: street.2, y: street.3))
                context.stroke(path, with: .color(Palette.paper.opacity(0.22)), style: StrokeStyle(lineWidth: street.4, lineCap: .round))
            }
            for block in blocks {
                context.fill(Path(roundedRect: block, cornerRadius: 8), with: .color(Palette.paper.opacity(0.1)))
            }
        }
        .accessibilityHidden(true)
    }
}

private let streets: [(CGFloat, CGFloat, CGFloat, CGFloat, CGFloat)] = [
    (-10, 262, 380, 318, 9), (52, 150, 132, 600, 7), (262, 120, 308, 600, 9), (-10, 540, 380, 496, 7),
    (170, 210, 380, 238, 5), (-10, 356, 200, 386, 5), (196, 300, 214, 600, 5)
]

private let blocks: [CGRect] = [
    CGRect(x: 150, y: 318, width: 42, height: 40), CGRect(x: 72, y: 282, width: 40, height: 52),
    CGRect(x: 226, y: 330, width: 58, height: 36), CGRect(x: 304, y: 250, width: 44, height: 56),
    CGRect(x: 16, y: 380, width: 52, height: 40)
]
