import SwiftUI
import Shared

// Гра пропуску: корінці, жанри, штампи. Що зароблено — рахує ядро (`PassRules`), тут лише малюємо.

private func stubDate(_ stub: Stub) -> Date { Date(timeIntervalSince1970: Double(stub.startsAt.toEpochMilliseconds()) / 1000) }
private func stubDay(_ stub: Stub) -> String { formatter(zone: stub.timeZone, "dd.MM").string(from: stubDate(stub)) }

/// Заголовок розділу з лічильником «7 / 11»: знаменник приглушений.
private struct CountHeader: View {
    let title: String
    let count: Int
    var total: Int? = nil
    var ink: Color = Palette.ink
    var muted: Color = Palette.inkTertiary
    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Space.md) {
            Text(title).font(PoruchFont.ticket(26, .title2)).foregroundStyle(ink).accessibilityAddTraits(.isHeader)
            Spacer(minLength: 0)
            Group {
                if let total {
                    Text("\(count)").foregroundStyle(ink) + Text(" / \(total)").foregroundStyle(muted)
                } else {
                    Text("\(count)").foregroundStyle(ink)
                }
            }
            .font(PoruchFont.figure(34, .title)).monospacedDigit()
            .accessibilityLabel(total.map { Copy.pass_count_of("\(count)", "\($0)") } ?? "\(count)")
        }
    }
}

// MARK: - Корінці

/// Стос, що падає раз за запуск, коли його вперше видно; дотик розкладає в стрічку, «Стосом» складає назад.
struct PassStubs: View {
    let stubs: [Stub]
    let open: (Stub) -> Void
    @State private var spread = false
    @State private var dropped = stubsDropped
    @State private var live = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private static let pile: [(x: CGFloat, y: CGFloat, angle: Double)] = [
        (0, 4, -4), (-30, 14, -13), (32, 8, 11), (-14, 22, 7), (24, 26, -9), (-36, 30, 15), (8, 34, -16), (36, 36, 5), (-6, 40, 12)
    ]

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .firstTextBaseline, spacing: Space.md) {
                Text(Copy.pass_stubs).font(PoruchFont.ticket(26, .title2)).foregroundStyle(Palette.ink)
                    .accessibilityAddTraits(.isHeader)
                Spacer(minLength: 0)
                if spread {
                    Button { withMotion(Motion.bounce(0.6)) { spread = false } } label: {
                        Text(Copy.pass_stubs_stack).font(PoruchFont.ticket(16, .headline)).foregroundStyle(Palette.ink)
                            .padding(.horizontal, 14).frame(minHeight: 36)
                            .background(Palette.surface, in: Capsule())
                            .overlay(Capsule().strokeBorder(Palette.hairline, lineWidth: 1))
                            .tapTarget()
                    }
                    .buttonStyle(PressableStyle())
                } else if !stubs.isEmpty {
                    Text("\(stubs.count)").font(PoruchFont.figure(34, .title)).monospacedDigit().foregroundStyle(Palette.ink)
                        .accessibilityHidden(true)
                }
            }
            .padding(.horizontal, Space.page)
            Text(stubs.isEmpty ? Copy.pass_stubs_empty_body : Copy.pass_stubs_body)
                .font(.subheadline.weight(.medium)).foregroundStyle(Palette.inkSecondary)
                .padding(.horizontal, Space.page).padding(.top, 6)
            if stubs.isEmpty { empty } else { deck.padding(.top, 6) }
        }
    }

    private var empty: some View {
        HStack(spacing: Space.lg) {
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .strokeBorder(Palette.inkTertiary.opacity(0.7), style: StrokeStyle(lineWidth: 2.5, dash: [7, 5]))
                .frame(width: 84, height: 112)
                .accessibilityHidden(true)
            Text(Copy.pass_stubs_empty).font(PoruchFont.ticket(20, .headline)).foregroundStyle(Palette.ink)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(.horizontal, Space.page).padding(.top, 14)
    }

    private var deck: some View {
        GeometryReader { geo in
            let count = stubs.count
            // У стосі видно лише верхні: решту історії малюємо, тільки коли корінці розкладено.
            let shown: [Stub] = spread ? stubs : Array(stubs.prefix(Self.pile.count))
            ScrollView(.horizontal, showsIndicators: false) {
                ZStack(alignment: .topLeading) {
                    ForEach(Array(shown.enumerated()), id: \.element.id) { index, stub in
                        let spot = Self.pile[min(index, Self.pile.count - 1)]
                        Button { open(stub) } label: {
                            StubCard(stub: stub)
                                .rotationEffect(.degrees(dropped ? 0 : -10))
                                .offset(y: dropped ? 0 : -90)
                                .opacity(dropped ? 1 : 0)
                                .motion(Motion.bounce(0.55).delay(Double(max(min(count, 9) - 1 - index, 0)) * 0.07), value: dropped)
                        }
                        .buttonStyle(PressableStyle(pressedScale: 1))
                        .allowsHitTesting(spread)
                        .accessibilityLabel("\(stub.title), \(stubDay(stub))")
                        .rotationEffect(.degrees(spread ? 0 : spot.angle))
                        .offset(x: spread ? 16 + CGFloat(index) * 142 : (geo.size.width - 132) / 2 + spot.x,
                                y: spread ? 26 : 14 + spot.y)
                        .zIndex(Double(count - index))
                        .motion(Motion.bounce(0.6).delay(spread ? Double(index) * 0.035 : Double(count - index) * 0.025), value: spread)
                    }
                }
                .frame(width: spread ? 32 + CGFloat(count) * 142 : geo.size.width, height: 236, alignment: .topLeading)
                .contentShape(Rectangle())
                .onTapGesture { if !spread { withMotion(Motion.bounce(0.6)) { spread = true } } }
            }
            .scrollDisabled(!spread)
            .accessibilityElement(children: spread ? .contain : .ignore)
            .accessibilityLabel(spread ? Copy.pass_stubs : Copy.a11y_pass_stubs_spread(count))
            .accessibilityAddTraits(spread ? [] : .isButton)
            .accessibilityAction { withMotion(Motion.bounce(0.6)) { spread = true } }
        }
        .frame(height: 236)
        .liveWhileVisible($live)
        .onChange(of: live, initial: true) { _, live in
            guard live, !dropped else { return }
            stubsDropped = true
            if reduceMotion { dropped = true } else { withAnimation { dropped = true } }
        }
    }
}

/// Стос падає раз за запуск: повернення на вкладку його вже не повторює.
@MainActor private var stubsDropped = false

private struct StubCard: View {
    let stub: Stub
    var body: some View {
        let shape = StubCut()
        VStack(alignment: .leading, spacing: 0) {
            PoruchIcon(glyph: categoryGlyph(stub.category), size: 26).foregroundStyle(paintInk(stub.category))
                .frame(maxWidth: .infinity).frame(height: 62).background(paint(stub.category))
                .overlay(alignment: .bottom) { PaperPerforation().offset(y: 1.5) }
            VStack(alignment: .leading, spacing: 5) {
                Text(stubDay(stub)).font(.custom("SofiaSansExtraCondensed-ExtraBold", size: 28)).monospacedDigit()
                Text(stub.title).font(.system(size: 14, weight: .bold)).lineLimit(2)
            }
            .foregroundStyle(Palette.paperInk)
            .padding(.horizontal, 12).padding(.top, 10)
            Spacer(minLength: 0)
        }
        .frame(width: 132, height: 176)
        .background(Palette.paper)
        .clipShape(shape)
        // Тінь — зсунута підкладка, і кожен корінець одним шаром: стос рухається без перемальовування гліфів щокадру.
        .background(shape.fill(Palette.paperInk.opacity(0.2)).offset(y: 6))
        .padding(.bottom, 8).drawingGroup().padding(.bottom, -8)
    }
}

/// Відірваний верх корінця: зубці по 12 pt.
private struct StubCut: Shape {
    func path(in rect: CGRect) -> Path {
        var teeth = Path()
        var x = rect.minX + 6
        while x < rect.maxX {
            teeth.addEllipse(in: CGRect(x: x - 5, y: rect.minY - 5, width: 10, height: 10))
            x += 12
        }
        return Path(roundedRect: rect, cornerRadius: 14, style: .continuous).subtracting(teeth)
    }
}

// MARK: - Жанри

struct PassGenres: View {
    let pass: ProfilePass
    let next: Event?
    let open: (Event) -> Void

    var body: some View {
        let genres = PassRules.shared.GENRES
        VStack(alignment: .leading, spacing: 0) {
            CountHeader(title: Copy.pass_genres, count: Int(pass.genresSeen), total: genres.count)
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 10, alignment: .top), count: 4), spacing: 14) {
                ForEach(genres, id: \.self) { genre in tile(genre, Int(pass.genreCount(genre: genre))) }
            }
            .padding(.top, 16)
            if let next { nextTicket(next).padding(.top, 20) }
        }
    }

    private func tile(_ genre: EventCategory, _ count: Int) -> some View {
        VStack(spacing: 7) {
            PoruchIcon(glyph: categoryGlyph(genre), size: 28)
                .foregroundStyle(count > 0 ? paintInk(genre) : Palette.inkTertiary)
                .frame(width: 66, height: 66)
                .background {
                    if count > 0 {
                        RoundedRectangle(cornerRadius: 20, style: .continuous).fill(paint(genre))
                    } else {
                        RoundedRectangle(cornerRadius: 20, style: .continuous)
                            .strokeBorder(Palette.inkTertiary, style: StrokeStyle(lineWidth: 2, dash: [6, 4]))
                    }
                }
                .opacity(count > 0 ? 1 : 0.75)
                .overlay(alignment: .topTrailing) {
                    if count > 0 {
                        Text("\(count)").font(PoruchFont.ticket(14, .caption)).foregroundStyle(Palette.onBrand)
                            .padding(.horizontal, 6).frame(minWidth: 24, minHeight: 24)
                            .background(Palette.ink, in: Capsule())
                            .offset(x: 6, y: -6)
                            .dynamicTypeSize(...DynamicTypeSize.xxLarge)
                    }
                }
            Text(categoryName(genre)).font(.caption.weight(.bold))
                .foregroundStyle(count > 0 ? Palette.ink : Palette.inkTertiary)
                .multilineTextAlignment(.center).lineLimit(2).minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(count > 0 ? "\(categoryName(genre)), \(count)" : categoryName(genre))
    }

    private func nextTicket(_ event: Event) -> some View {
        let kicker = pass.stubs.isEmpty ? Copy.pass_next_start : Copy.pass_next_new(categoryName(event.category).lowercased())
        return Button { open(event) } label: {
            StubTicket(paint: paint(event.category), stub: 74, radius: 20) {
                PoruchIcon(glyph: categoryGlyph(event.category), size: 28).foregroundStyle(paintInk(event.category))
            } content: {
                VStack(alignment: .leading, spacing: 0) {
                    Text(kicker.uppercased()).font(PoruchFont.ticket(13, .caption)).kerning(0.78).foregroundStyle(Palette.paperInkSoft)
                    Text(event.displayTitle).font(PoruchFont.ticket(22, .title3)).foregroundStyle(Palette.paperInk)
                        .lineLimit(2).padding(.top, 6)
                    Text(whenWhere(event)).font(.subheadline.weight(.medium)).foregroundStyle(Palette.paperInkSoft)
                        .lineLimit(2).padding(.top, 4)
                }
                .multilineTextAlignment(.leading)
                .padding(.horizontal, 16).padding(.vertical, 14)
            }
        }
        .buttonStyle(PressableStyle())
    }

    /// «Пт 20:00 · бар «Хвиля»».
    private func whenWhere(_ event: Event) -> String {
        guard let date = parseEventDate(event.startsAt) else { return event.placeLabel }
        let day = formatter(zone: event.timeZone, "EEE HH:mm").string(from: date)
        return ([day.prefix(1).uppercased() + day.dropFirst(), event.placeLabel].filter { !$0.isEmpty }).joined(separator: " · ")
    }
}

// MARK: - Штампи

/// Чорнила по черзі серед зароблених штампів.
private let stampInks: [Color] = [
    Palette.paperInk, Color(light: 0xB3261E, dark: 0xB3261E), Color(light: 0x2747B0, dark: 0x2747B0), Color(light: 0x1F6B45, dark: 0x1F6B45)
]
private let stampAngles: [Double] = [-6, 4, -3, 7, -8, 5, -4, 6]

struct PassStamps: View {
    let stamps: [StampProgress]
    let earned: Int

    var body: some View {
        let inks = stamps.reduce(into: [Int]()) { result, stamp in
            result.append(stamp.earned ? result.filter { $0 >= 0 }.count : -1)
        }
        VStack(alignment: .leading, spacing: 0) {
            CountHeader(title: Copy.pass_stamps, count: earned, total: stamps.count, ink: Palette.paperInk, muted: Palette.paperInkSoft)
                .padding(.horizontal, 4)
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                ForEach(Array(stamps.enumerated()), id: \.offset) { index, progress in
                    StampTile(progress: progress, ink: inks[index] >= 0 ? stampInks[inks[index] % stampInks.count] : nil,
                              angle: stampAngles[index % stampAngles.count])
                }
            }
            .padding(.top, 14)
        }
        .padding(.horizontal, 16).padding(.top, 20).padding(.bottom, 18)
        .background(Palette.paper, in: RoundedRectangle(cornerRadius: 26, style: .continuous))
    }
}

private struct StampTile: View {
    let progress: StampProgress
    /// nil — ще не заробили.
    let ink: Color?
    let angle: Double
    @State private var hits = 0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        if ink != nil {
            Button { if !reduceMotion { hits += 1 } } label: { tile }
                .buttonStyle(PressableStyle(pressedScale: 1))
                .accessibilityLabel(Copy.a11y_stamp_got(stampName(progress.stamp), note))
        } else {
            tile.accessibilityElement(children: .ignore)
                .accessibilityLabel(Copy.a11y_stamp_need(stampName(progress.stamp), note))
        }
    }

    private var tile: some View {
        VStack(spacing: 8) {
            label
            Text(note).font(.caption.weight(.medium)).foregroundStyle(Palette.paperInkSoft)
                .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
        }
        .padding(.horizontal, 8).padding(.top, 14).padding(.bottom, 10)
        .frame(maxWidth: .infinity, minHeight: 104)
        .background(ink != nil ? Palette.paperInk.opacity(0.035) : .clear, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }

    @ViewBuilder private var label: some View {
        let text = Text(stampName(progress.stamp).uppercased())
            .font(PoruchFont.ticket(16, .headline)).kerning(0.96)
            .lineLimit(1).minimumScaleFactor(0.7)
            .padding(.horizontal, 9).padding(.top, 7).padding(.bottom, 6)
        if let ink {
            text.foregroundStyle(ink)
                .overlay(RoundedRectangle(cornerRadius: 5).strokeBorder(ink, lineWidth: 2.5))
                .padding(3.5)
                .overlay(RoundedRectangle(cornerRadius: 7).strokeBorder(ink, lineWidth: 1.5))
                .padding(-3.5)
                .rotationEffect(.degrees(angle))
                .keyframeAnimator(initialValue: Slam(), trigger: hits) { view, frame in
                    view.scaleEffect(frame.scale).opacity(frame.opacity)
                } keyframes: { _ in
                    KeyframeTrack(\.scale) {
                        LinearKeyframe(2, duration: 0)
                        CubicKeyframe(0.93, duration: 0.275)
                        CubicKeyframe(1, duration: 0.225)
                    }
                    KeyframeTrack(\.opacity) {
                        LinearKeyframe(0, duration: 0)
                        LinearKeyframe(1, duration: 0.275)
                    }
                }
        } else {
            text.foregroundStyle(Palette.paperInkSoft.opacity(0.6))
                .overlay(RoundedRectangle(cornerRadius: 5).strokeBorder(Palette.paperInkSoft.opacity(0.35), style: StrokeStyle(lineWidth: 2, dash: [5, 4])))
        }
    }

    private struct Slam { var scale: CGFloat = 1; var opacity: Double = 1 }

    private var note: String {
        let done = Int(progress.done)
        guard progress.earned else {
            let need = stampNeed(progress.stamp)
            return progress.goal > 1 && done > 0 ? need + " · " + Copy.stamp_progress("\(done)", "\(progress.goal)") : need
        }
        let stub = progress.stub
        switch progress.stamp {
        case .cameBack: return Copy.stamp_got_place(done, stub?.place ?? "")
        case .fiveGenres: return Copy.stamp_got_genres(done)
        case .honestWord: return Copy.stamp_got_ratings(done)
        case .gathered: return Copy.stamp_got_people(done, stub?.title ?? "")
        default: return stub.map { Copy.stamp_got_stub(stubDay($0), $0.title) } ?? ""
        }
    }
}

private func stampName(_ stamp: PassStamp) -> String {
    switch stamp {
    case .firstStub: Copy.stamp_first_stub
    case .earlyBird: Copy.stamp_early_bird
    case .nightShift: Copy.stamp_night_shift
    case .bothDays: Copy.stamp_both_days
    case .cameBack: Copy.stamp_came_back
    case .fiveGenres: Copy.stamp_five_genres
    case .honestWord: Copy.stamp_honest_word
    default: Copy.stamp_gathered
    }
}

private func stampNeed(_ stamp: PassStamp) -> String {
    switch stamp {
    case .firstStub: Copy.stamp_first_stub_need
    case .earlyBird: Copy.stamp_early_bird_need
    case .nightShift: Copy.stamp_night_shift_need
    case .bothDays: Copy.stamp_both_days_need
    case .cameBack: Copy.stamp_came_back_need
    case .fiveGenres: Copy.stamp_five_genres_need
    case .honestWord: Copy.stamp_honest_word_need
    default: Copy.stamp_gathered_need
    }
}
