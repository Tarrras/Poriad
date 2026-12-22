import SwiftUI
import Shared

enum HomeWorld: Hashable { case afisha, people }

// MARK: - Вкладки світів

struct WorldTabs: View {
    @Binding var world: HomeWorld
    let peopleCount: Int
    @Namespace private var bar
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        HStack(alignment: .top, spacing: 26) {
            tab(.afisha, Copy.home_world_afisha, badge: nil)
            tab(.people, Copy.from_people, badge: peopleCount > 0 ? peopleCount : nil)
        }
        .padding(.bottom, 12)
        .animation(reduceMotion ? nil : .spring(duration: 0.5, bounce: 0.3), value: world)
    }

    private func tab(_ value: HomeWorld, _ title: String, badge: Int?) -> some View {
        let selected = world == value
        return Button { world = value } label: {
            HStack(alignment: .top, spacing: 6) {
                Text(title)
                    .font(PoruchFont.ticket(40, .largeTitle)).kerning(-0.8)
                    .foregroundStyle(selected ? Palette.ink : Palette.inkTertiary)
                    .lineLimit(1).minimumScaleFactor(0.6)
                    .overlay(alignment: .bottom) {
                        if selected {
                            Capsule().fill(value == .people ? PanelTone.orange.fill : Palette.ink)
                                .frame(height: 5).offset(y: 8)
                                .matchedGeometryEffect(id: "bar", in: bar)
                        }
                    }
                if let badge {
                    Text("\(badge)")
                        .font(PoruchFont.ticket(15, .caption)).monospacedDigit()
                        .foregroundStyle(Palette.paperInk)
                        .padding(.horizontal, 6).frame(minWidth: 24, minHeight: 24)
                        .background(PanelTone.orange.fill, in: Capsule())
                        .padding(.top, 2)
                }
            }
            .frame(minHeight: 52, alignment: .top)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(pressedScale: 1))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(badge.map { "\(title), \($0)" } ?? title)
        .accessibilityAddTraits(selected ? [.isButton, .isSelected] : .isButton)
    }
}

// MARK: - Афіша дня

/// Темна панель: число дня, рейка квитків з корінцем ліворуч, посилання на всю афішу дня.
struct DayPanel: View {
    let view: HomeScreenState
    let day: FeedFilter
    let open: (String, String) -> Void
    let showAll: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var dealt = true

    private var tone: PanelTone { .deep }

    var body: some View {
        let rail = view.day
        VStack(alignment: .leading, spacing: 0) {
            heading.padding(.horizontal, 20)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(alignment: .top, spacing: 12) {
                    ForEach(Array(rail.enumerated()), id: \.element.event.id) { index, entry in
                        RailTicket(event: entry.event) { open(entry.event.id, "home_day") }
                            .offset(x: dealt ? 0 : 48).opacity(dealt ? 1 : 0)
                            .animation(dealt ? Motion.ease(0.5).delay(Double(index) * 0.055) : nil, value: dealt)
                    }
                }
                .fixedSize(horizontal: false, vertical: true)
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.viewAligned)
            .contentMargins(.horizontal, 20, for: .scrollContent)
            .padding(.top, 20).padding(.bottom, 6)
            Button(action: showAll) {
                HStack(spacing: 8) {
                    Text(allLabel)
                    PoruchIcon(glyph: PoruchIcons.arrowRight, size: 18)
                }
                .font(PoruchFont.ticket(19, .headline))
                .frame(minHeight: 44).contentShape(Rectangle())
            }
            .buttonStyle(PressableStyle(pressedScale: 1))
            .padding(.horizontal, 20).padding(.top, 4)
        }
        .foregroundStyle(tone.text)
        .padding(.top, 24).padding(.bottom, 8)
        .background(tone.fill, in: RoundedRectangle(cornerRadius: Corner.panel, style: .continuous))
        .padding(.horizontal, 12)
        .onChange(of: day) { _, _ in redeal() }
    }

    /// Число — з усього індексу за чипом (`dayCount`), не з показаних квитків.
    private var heading: some View {
        let count = Int(view.dayCount)
        let word = day.kind == .free ? Copy.home_day_free(count) : Copy.home_day_events(count)
        return BigCount(count: count, lines: [word, when], figure: 104, caption: 27, leading: 0.98, gap: 12, lift: 3, tracking: -0.3)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(count) \(word) \(when)")
        .accessibilityAddTraits(.isHeader)
    }

    private var when: String {
        switch day.kind {
        case .tomorrow: Copy.home_day_when_tomorrow
        case .weekend: Copy.home_day_when_weekend
        default: Copy.home_day_when_today
        }
    }

    private var allLabel: String {
        switch day.kind {
        case .tomorrow: Copy.home_day_all_tomorrow
        case .weekend: Copy.home_day_all_weekend
        default: Copy.home_day_all_today
        }
    }

    /// Новий день — квитки заходять справа по одному, крок 55 мс.
    private func redeal() {
        guard !reduceMotion else { return }
        var instant = Transaction()
        instant.disablesAnimations = true
        withTransaction(instant) { dealt = false }
        DispatchQueue.main.async { dealt = true }
    }
}


struct RailTicket: View {
    let event: Event
    let open: () -> Void
    @Environment(\.dynamicTypeSize) private var typeSize
    var body: some View {
        let large = typeSize.isAccessibilitySize
        Button(action: open) {
            StubTicket(event: event) {
                VStack(alignment: .leading, spacing: 6) {
                    CountdownChip(event: event, withinDays: CountdownCompanion.shared.TICKET_DAYS)
                    Text(event.cardTitle)
                        .font(PoruchFont.ticket(20, .headline)).foregroundStyle(Palette.paperInk)
                        .lineLimit(large ? 5 : 2).multilineTextAlignment(.leading)
                    Text(eventPlace(event, withCity: false))
                        .font(PoruchFont.caption.weight(.medium)).foregroundStyle(Palette.paperInkSoft).lineLimit(large ? 3 : 1)
                }
                .padding(.horizontal, 14).padding(.vertical, 12)
            }
            .frame(width: 282).frame(minHeight: 128)
        }
        .buttonStyle(PressableStyle())
        .ticketAccessibility(event, state: countdownLine(event))
    }
}

func countdownLine(_ event: Event, withinDays: Int32 = 7) -> String? {
    event.countdown(now: nowInstant(), withinDays: withinDays).map(countdownText)
}

// MARK: - У місті

struct CityGrid: View {
    let view: HomeScreenState
    let open: (String, String) -> Void
    let showCity: () -> Void
    @Environment(\.appModel) private var appModel
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let shown = view.city
        if !shown.isEmpty {
            VStack(alignment: .leading, spacing: 12) {
                SectionHeader(
                    title: Copy.home_in_city, actionLabel: view.totalFound > 0 ? Copy.home_all_count("\(view.totalFound)") : nil,
                    action: view.totalFound > 0 ? showCity : nil
                )
                let columns = Array(repeating: GridItem(.flexible(), spacing: 12, alignment: .top), count: typeSize.isAccessibilitySize ? 1 : 2)
                LazyVGrid(columns: columns, spacing: 12) {
                    ForEach(shown, id: \.event.id) { entry in
                        GridTicket(event: entry.event, saved: view.isSaved(entry.event)) {
                            appModel?.app.toggleSaved(id: entry.event.id)
                        } open: { open(entry.event.id, "home_poster") }
                    }
                }
            }
            .padding(.horizontal, Space.page)
        }
    }
}

private struct GridTicket: View {
    let event: Event
    let saved: Bool
    let onSave: () -> Void
    let open: () -> Void
    var body: some View {
        Button(action: open) { GridTicketFace(event: event) }
            .buttonStyle(PressableStyle())
            .ticketAccessibility(event, saved: saved, onSave: onSave)
    }
}

/// Вертикальний квиток сітки «У місті» й рейки «Схоже» на картці події.
struct GridTicketFace: View {
    let event: Event
    /// На корінці замість дня: «ТОГО Ж ВЕЧОРА».
    var word: String? = nil
    var tagged = true
    /// Рейка «Схоже» на картці події: унизу ціна й джерело, а квиток тихіший за сітку — корінець лише у відтінку жанру.
    var priced = false
    var body: some View {
        let parts = stubParts(event, medium: true)
        Ticket(vertical: true, stubColor: priced ? softPaint(ticketStub(event), Palette.surface, 0.2) : ticketStub(event), stubLength: priced ? 50 : 62, radius: 16) {
            VStack(alignment: .leading, spacing: 8) {
                if tagged { GenreTag(category: event.category, size: 12) }
                Text(event.cardTitle)
                    .font(PoruchFont.ticket(priced ? 18 : 21, .headline)).foregroundStyle(Palette.ink)
                    .lineLimit(priced ? 3 : 4).multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                Text(eventPlace(event, withCity: false))
                    .font(PoruchFont.caption.weight(.medium)).foregroundStyle(Palette.inkSecondary).lineLimit(1)
                if priced {
                    HStack(alignment: .firstTextBaseline, spacing: 6) {
                        if let price = knownPrice(event) {
                            Text(price).font(.system(.footnote, weight: .semibold)).foregroundStyle(Palette.ink).layoutPriority(1)
                        }
                        // Джерело на кожній події обіцяють Умови (розділ 7).
                        if let listing = event.listing {
                            Text(listing.fromInstagram ? Copy.from_people : listing.sourceLabel)
                                .font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
                        }
                    }
                    .lineLimit(1)
                }
            }
            .padding(.horizontal, 14).padding(.top, 14).padding(.bottom, 12)
        } stub: {
            HStack(alignment: .center, spacing: 8) {
                Text(parts.big).font(priced ? PoruchFont.ticket(20, .headline) : PoruchFont.figure(34, .title)).monospacedDigit()
                    .lineLimit(1).minimumScaleFactor(0.6)
                Spacer(minLength: 0)
                Group {
                    if priced { Text(word?.lowercased() ?? parts.small.lowercased()).font(.system(.caption, weight: .medium)) }
                    else { Text(parts.small).font(PoruchFont.ticket(12, .caption)).kerning(0.6) }
                }
                .multilineTextAlignment(.trailing).lineLimit(2).minimumScaleFactor(0.7)
            }
            .foregroundStyle(priced ? Palette.ink : ticketStubInk(event))
            .padding(.horizontal, 14)
        }
        .frame(minHeight: priced ? 190 : 220)
    }
}

// MARK: - Від людей

/// Віяло роздається раз за запуск застосунку: далі стоїть розкладеним.
@MainActor private var fanDealt = false

/// Помаранчева панель: віяло прикладів зустрічей, яке саме перебирає види, поки його видно й не торкались.
struct PeoplePanel: View {
    /// Привʼязка, а не `world == .people`: сторінку за екраном `TabView` не оновлює, і після тапу по вкладці
    /// панель лишалась «неактивною» — віяло не розкладалось.
    @Binding var world: HomeWorld
    let gather: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.homeCovered) private var covered
    @State private var front = 0
    @State private var fill = 1
    /// Для якого переднього квитка місця вже заповнились: повернення на екран не повторює.
    @State private var filled: Int?
    @State private var fanned = fanDealt
    @State private var touched = false
    @State private var live = false

    private var tone: PanelTone { .orange }
    /// Світ «Від людей» відкрито: сторінки `TabView` лишаються змонтованими й у межах свого скролу.
    private var active: Bool { world == .people }
    /// Під шторкою чи на іншій сторінці нічого не крутиться.
    private var running: Bool { live && active && !covered }
    private var touring: Bool { running && !touched && !reduceMotion }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(Copy.home_people_title)
                .font(PoruchFont.ticket(40, .largeTitle)).kerning(-0.8)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            kinds.padding(.top, 16)
            fan.padding(.top, 16)
            Button(action: gather) {
                Text(Copy.home_people_gather)
                    .font(PoruchFont.ticket(21, .headline)).foregroundStyle(Palette.paper)
                    .frame(maxWidth: .infinity).frame(minHeight: 56)
                    .background(Palette.paperInk, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
            .buttonStyle(PressableStyle())
            .padding(.top, 14)
            .zIndex(6)
        }
        .foregroundStyle(tone.text)
        .padding(.horizontal, 20).padding(.top, 26).padding(.bottom, 22)
        .background(tone.fill, in: RoundedRectangle(cornerRadius: Corner.panel, style: .continuous))
        .padding(.horizontal, 12)
        .liveWhileVisible($live)
        .task(id: running ? front : -1) { if running { await fillSeats() } }
        .task(id: touring) { await tour() }
        // Роздаємо, лише коли віяло на екрані: нижче списку зустрічей воно зʼявляється не одразу.
        .onChange(of: running, initial: true) { _, visible in
            guard visible, !fanned else { return }
            fanDealt = true
            if reduceMotion { fanned = true } else { withAnimation(fanSpring.delay(0.38)) { fanned = true } }
        }
    }

    private var kinds: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(meetKinds.indices, id: \.self) { index in
                    let kind = meetKinds[index], on = index == front
                    Button { pick(index) } label: {
                        HStack(spacing: 8) {
                            Circle().fill(paint(kind.category)).frame(width: 12, height: 12)
                                .overlay { Circle().stroke(Palette.paper, lineWidth: 2) }
                            Text(kind.chip)
                        }
                        .font(PoruchFont.ticket(17, .headline))
                        .foregroundStyle(on ? Palette.paper : Palette.paperInk)
                        .padding(.leading, 12).padding(.trailing, 15).frame(minHeight: 44)
                        .background(on ? Palette.paperInk : Palette.paperInk.opacity(0.1), in: Capsule())
                    }
                    .buttonStyle(PressableStyle())
                    .accessibilityAddTraits(on ? .isSelected : [])
                }
            }
        }
        .contentMargins(.horizontal, 20, for: .scrollContent)
        .padding(.horizontal, -20)
    }

    private var fan: some View {
        ZStack(alignment: .topLeading) {
            ForEach(meetKinds.indices, id: \.self) { index in
                let slot = (index - front + meetKinds.count) % meetKinds.count
                let place = fanned ? fanSlots[slot] : FanSlot(x: 4, y: 124, r: 0, s: 0.96, z: fanSlots[slot].z)
                let anchor = UnitPoint(x: 0.3, y: 0.5)
                FanTicket(kind: meetKinds[index], front: slot == 0, fill: slot == 0 ? fill : 0) { pick(index) }
                    // Перекладка рухає лише квитки: вміст міняється одразу, інакше шар перемальовується всі 0,85 с.
                    .animation(nil, value: slot)
                    .frame(width: 300, height: 172)
                    // Квиток — один шар (Metal): поворот і масштаб рухають готовий растр, а не перемальовують текст щокадру.
                    .padding(.bottom, 8).drawingGroup().padding(.bottom, -8)
                    .scaleEffect(place.s, anchor: anchor)
                    .rotationEffect(.degrees(place.r), anchor: anchor)
                    .offset(x: place.x, y: place.y)
                    .zIndex(Double(place.z))
                    .animation(reduceMotion ? nil : fanSpring.delay(Double(360 - place.z * 60) / 1000), value: slot)
            }
        }
        .frame(height: 300, alignment: .topLeading)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.leading, -8)
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
    }

    private func pick(_ index: Int) {
        touched = true
        guard index != front else { return }
        if reduceMotion { front = index } else { withAnimation(fanSpring) { front = index } }
    }

    private func tour() async {
        guard touring else { return }
        while !Task.isCancelled {
            try? await Task.sleep(for: .seconds(5.6))
            guard !Task.isCancelled, touring else { return }
            withAnimation(fanSpring) { front = (front + 1) % meetKinds.count }
        }
    }

    /// Місця переднього квитка заповнюються за ~2,4 с, потім двоє в черзі.
    private func fillSeats() async {
        let seats = meetKinds[front].seats
        if reduceMotion { fill = Int((Double(seats) * 0.6).rounded(.up)); return }
        guard filled != front else { return }
        fill = 1
        try? await Task.sleep(for: .milliseconds(700))
        while !Task.isCancelled, fill < seats + 2 {
            // Без анімації: квиток — шар `drawingGroup`, пружина перемальовувала б його щокадру. Місця заповнюються кроками.
            fill += 1
            try? await Task.sleep(for: .milliseconds(fill < seats ? 2400 / seats : 700))
        }
        if !Task.isCancelled { filled = front }
    }
}

private let fanSpring = Animation.spring(duration: 0.85, bounce: 0.25)

private struct FanSlot { let x: CGFloat, y: CGFloat, r: Double, s: CGFloat, z: Int }

private let fanSlots = [
    FanSlot(x: 4, y: 124, r: -4, s: 1, z: 5), FanSlot(x: 92, y: 50, r: 7, s: 0.9, z: 4),
    FanSlot(x: -18, y: 0, r: -11, s: 0.86, z: 3), FanSlot(x: 118, y: 150, r: 12, s: 0.82, z: 2),
    FanSlot(x: 124, y: -10, r: -4, s: 0.8, z: 1),
]

/// Приклади з превʼю: не справжні події, тому без чисел міста поруч.
private struct MeetKind {
    let chip: String
    let category: EventCategory
    let title: String
    let time: String
    /// `Calendar` — неділя 1.
    let weekday: Int
    let seats: Int
}

private let meetKinds = [
    MeetKind(chip: Copy.template_board_games, category: .games, title: Copy.home_fan_games, time: "19:00", weekday: 6, seats: 6),
    MeetKind(chip: Copy.home_fan_kind_run, category: .sport, title: Copy.home_fan_run, time: "09:00", weekday: 7, seats: 12),
    MeetKind(chip: Copy.home_fan_kind_sketch, category: .art, title: Copy.home_fan_sketch, time: "12:00", weekday: 1, seats: 8),
    MeetKind(chip: Copy.home_fan_kind_jam, category: .music, title: Copy.home_fan_jam, time: "21:00", weekday: 6, seats: 10),
    MeetKind(chip: Copy.home_fan_kind_picnic, category: .outdoors, title: Copy.home_fan_picnic, time: "14:00", weekday: 7, seats: 15),
]

private let ukrainianWeekdays: [String] = {
    var calendar = Calendar(identifier: .gregorian)
    calendar.locale = Locale(identifier: "uk_UA")
    return calendar.weekdaySymbols
}()

private struct FanTicket: View {
    let kind: MeetKind
    let front: Bool
    let fill: Int
    let pick: () -> Void

    private var label: String {
        let queue = fill - kind.seats
        if !front { return Copy.home_fan_free(kind.seats) }
        return queue > 0 ? Copy.home_fan_queue("\(kind.seats)", "\(kind.seats)", "\(queue)") : Copy.detail_seats_line("\(fill)", "\(kind.seats)")
    }

    var body: some View {
        let queued = front && fill > kind.seats
        Button(action: pick) {
            StubTicket(paint: paint(kind.category), stub: 96, radius: 18, drop: true) {
                VStack(spacing: 6) {
                    Text(kind.time).font(PoruchFont.figure(44, .title)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6)
                    Text(ukrainianWeekdays[kind.weekday - 1].uppercased())
                        .font(PoruchFont.ticket(12, .caption)).kerning(0.6).lineLimit(1).minimumScaleFactor(0.7)
                }
                .foregroundStyle(paintInk(kind.category))
            } content: {
                VStack(alignment: .leading, spacing: 6) {
                    Text(kind.title).font(PoruchFont.ticket(23, .headline)).lineLimit(2)
                    Text(Copy.home_fan_yours(categoryName(kind.category)))
                        .font(PoruchFont.caption.weight(.medium)).foregroundStyle(Palette.paperInkSoft).lineLimit(1)
                    FlowRow(spacing: 5) {
                        ForEach(0..<kind.seats, id: \.self) { index in
                            let on = index < fill
                            Circle()
                                .fill(on ? paint(kind.category) : .clear)
                                .overlay { Circle().strokeBorder(on ? paint(kind.category) : Palette.paperInk.opacity(0.22), lineWidth: 2) }
                                .frame(width: 13, height: 13)
                                .scaleEffect(on ? 1 : 0.9)
                        }
                    }
                    .padding(.top, 2)
                    Text(label)
                        .font(PoruchFont.ticket(15, .caption)).monospacedDigit()
                        .foregroundStyle(queued ? Palette.paper : Palette.paperInk)
                        .padding(.horizontal, queued ? 8 : 0).padding(.top, 4).padding(.bottom, 3)
                        .background(queued ? Palette.paperInk : .clear, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                }
                .foregroundStyle(Palette.paperInk)
                .padding(.horizontal, 14).padding(.vertical, 12)
            }
        }
        // Без стискання: квиток — растр, стискання перемальовувало б його щокадру (як на Android).
        .buttonStyle(PressableStyle(pressedScale: 1))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(front ? "\(Copy.home_fan_yours(categoryName(kind.category))), \(kind.title), \(label)" : kind.title)
        .accessibilityAddTraits(.isButton)
    }
}

/// Зустріч від людей: хто збирає, де, місця й скільки лишилось.
struct PeopleTicket: View {
    let event: Event
    var reason: String? = nil
    let open: () -> Void

    var body: some View {
        Button(action: open) {
            StubTicket(event: event, radius: 18) {
                VStack(alignment: .leading, spacing: 7) {
                    Text(event.cardTitle)
                        .font(PoruchFont.ticket(21, .headline)).lineLimit(2).multilineTextAlignment(.leading)
                    Text(byline).font(PoruchFont.caption.weight(.medium)).foregroundStyle(Palette.paperInkSoft).lineLimit(1)
                    if let room = event.gathering, let layout = seatLayout(room) {
                        SeatDots(layout: layout, category: event.category, style: .small, onPaper: true)
                    }
                    left
                }
                .foregroundStyle(Palette.paperInk)
                .padding(.horizontal, 16).padding(.vertical, 12)
            }
            .frame(minHeight: 150)
        }
        .buttonStyle(PressableStyle())
        .ticketAccessibility(event, state: [leftCount.map(leftText), countdownLine(event)].compactMap { $0 }.joined(separator: ", "))
    }

    private var byline: String {
        [hostLine(event) ?? reason, eventPlace(event, withCity: false)].compactMap { $0?.isEmpty == false ? $0 : nil }.joined(separator: " · ")
    }

    private var leftCount: Int? { event.gathering.map { Int($0.seatsLeft) } }

    private func leftText(_ count: Int) -> String { count <= 0 ? Copy.stamp_waitlist : Copy.home_people_left(count) }

    @ViewBuilder private var left: some View {
        let count = leftCount
        let hot = event.gathering?.isScarce == true
        HStack(spacing: 0) {
            if let count {
                Text(leftText(count))
                if count > 0, countdownLine(event) != nil { Text(" · ") }
            }
            if count.map({ $0 > 0 }) ?? true { CountdownChip(event: event, withinDays: CountdownCompanion.shared.TICKET_DAYS, plain: true) }
        }
        .font(PoruchFont.ticket(15, .caption))
        .foregroundStyle(hot ? Palette.paper : Palette.paperInk)
        .padding(.horizontal, hot ? 8 : 0).padding(.top, 4).padding(.bottom, 3)
        .background(hot ? Palette.hotFill : .clear, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
        .lineLimit(1).minimumScaleFactor(0.8)
    }
}

/// Велике число й підпис рядками, як у превʼю: базова лінія числа = базова лінія останнього рядка.
/// Рядки окремими `Text` у рамці висотою з рядок: на iOS 17 інтерліньяж менший за 1,2 інакше не задати.
struct BigCount: View {
    let count: Int
    let lines: [String]
    let figure: CGFloat
    let caption: CGFloat
    let leading: CGFloat
    let gap: CGFloat
    /// На скільки підпис вище базової лінії числа.
    var lift: CGFloat = 0
    var tracking: CGFloat = 0
    @ScaledMetric(relativeTo: .title2) private var unit: CGFloat = 1

    var body: some View {
        HStack(alignment: .lastTextBaseline, spacing: gap) {
            RollingNumber(value: count)
                .font(PoruchFont.figure(figure, .largeTitle)).kerning(-figure * 0.03).monospacedDigit()
                .lineLimit(1).minimumScaleFactor(0.5)
            VStack(alignment: .leading, spacing: 0) {
                ForEach(lines.indices, id: \.self) { index in
                    Text(lines[index])
                        .font(PoruchFont.ticket(caption, .title2)).kerning(tracking)
                        .lineLimit(1).minimumScaleFactor(0.6)
                        // Своя висота тексту, а рамка — висотою рядка: інакше він стискався б до рамки.
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(height: caption * leading * unit)
                }
            }
            .alignmentGuide(.lastTextBaseline) { $0[.lastTextBaseline] + lift }
        }
    }
}

/// «12 зустрічей у місті збирають зараз» — число з індексу, поруч справжній список.
struct PeopleCount: View {
    let count: Int
    var text: (Int) -> String = Copy.home_people_count
    var body: some View {
        BigCount(count: count, lines: text(count).components(separatedBy: "\n"), figure: 66, caption: 23, leading: 1.02, gap: 10)
        .foregroundStyle(Palette.ink)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(count) " + text(count).replacingOccurrences(of: "\n", with: " "))
        .accessibilityAddTraits(.isHeader)
    }
}

/// Анонс закладу чи людей з Instagram: оголошення з дошки з відривними язичками фарби жанру.
/// Відірвав язичок «Хочу» — подія збережена, на оголошенні штамп; ще раз — язичок на місці.
struct PostFlyer: View {
    let event: Event
    /// Нахил у градусах: сусідні оголошення висять по-різному.
    let tilt: Double
    let saved: Bool
    let save: () -> Void
    let open: () -> Void
    @Environment(\.dynamicTypeSize) private var typeSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Росте з назвою: чотири рядки на xxxLarge не вміщались би.
    @ScaledMetric(relativeTo: .headline) private var height: CGFloat = 268
    /// Язичок, який людина відірвала сама; збережене раніше — свій для кожної події.
    @State private var tornTab: Int?
    @State private var hits = 0

    private static let tabs = 6

    var body: some View {
        let parts = stubParts(event, medium: true)
        let large = typeSize.isAccessibilitySize
        VStack(spacing: 0) {
            Button(action: open) {
                VStack(alignment: .leading, spacing: 8) {
                    GenreTag(category: event.category, size: 12)
                    Text(event.cardTitle)
                        .font(PoruchFont.ticket(21, .headline)).foregroundStyle(Palette.paperInk)
                        .lineLimit(large ? 8 : 3).multilineTextAlignment(.leading)
                    Spacer(minLength: 0)
                    Text(eventPlace(event, withCity: false).uppercased())
                        .font(PoruchFont.ticket(12, .caption)).kerning(0.7).foregroundStyle(Palette.paperInkSoft)
                        .lineLimit(large ? 3 : 1)
                    HStack(alignment: .lastTextBaseline, spacing: 8) {
                        Text(parts.big).font(PoruchFont.figure(30, .title)).monospacedDigit()
                        Text(parts.small).font(PoruchFont.ticket(12, .caption)).kerning(0.7)
                    }
                    .foregroundStyle(Palette.paperInk).lineLimit(1).minimumScaleFactor(0.6)
                }
                .padding(.horizontal, 14).padding(.top, 16).padding(.bottom, 14)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                .background(Palette.paper, in: UnevenRoundedRectangle(topLeadingRadius: 4, topTrailingRadius: 4, style: .continuous))
                .overlay(alignment: .bottom) { TearLine(across: true) }
                .overlay(alignment: .topTrailing) { GoingStamp(shown: saved, hit: hits, text: Copy.post_stamp).padding(8) }
            }
            .buttonStyle(PressableStyle())
            .ticketAccessibility(event, state: countdownLine(event))
            tearOffs
        }
        .frame(width: large ? 280 : 216, height: height)
        .overlay(alignment: .top) { tape }
        .rotationEffect(.degrees(tilt))
    }

    private var ownTab: Int { event.id.unicodeScalars.reduce(0) { $0 &+ Int($1.value) } % Self.tabs }

    /// Язички під перфорацією; відірваний падає донизу.
    private var tearOffs: some View {
        let gone = saved ? tornTab ?? ownTab : nil
        return HStack(spacing: 3) {
            ForEach(0..<Self.tabs, id: \.self) { index in
                let off = index == gone
                UnevenRoundedRectangle(bottomLeadingRadius: 4, bottomTrailingRadius: 4, style: .continuous)
                    .fill(ticketStub(event))
                    .overlay {
                        Text(Copy.post_tab.uppercased()).font(PoruchFont.ticket(11, .caption2)).kerning(0.6)
                            .foregroundStyle(ticketStubInk(event)).lineLimit(1).fixedSize().rotationEffect(.degrees(-90))
                    }
                    .rotationEffect(.degrees(off ? 16 : 0), anchor: .top)
                    .offset(y: off ? 40 : 0)
                    .opacity(off ? 0 : 1)
                    .contentShape(Rectangle())
                    .onTapGesture { tear(index) }
            }
        }
        .frame(height: 52)
        .animation(reduceMotion ? nil : .spring(response: 0.42, dampingFraction: 0.72), value: gone)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(saved ? Copy.unsave : Copy.save)
        .accessibilityAddTraits(.isButton)
        .accessibilityAction { tear(tornTab ?? ownTab) }
    }

    private func tear(_ index: Int) {
        if !saved {
            tornTab = index
            hits += 1
        }
        save()
    }

    private var tape: some View {
        Rectangle().fill(Palette.tape)
            .frame(width: 58, height: 20)
            .rotationEffect(.degrees(-tilt * 2.5))
            .offset(y: -10)
            .decorative()
    }
}

/// Плитки настроїв «Від людей»: віяло трьох найближчих оголошень, дієслово, скільки, від якої ціни й коли найближче.
/// Відкрита плитка розгортає рейку [rail] одразу під своїм рядком, щоб її не довелось шукати вгорі.
struct PostMoodGrid<Rail: View>: View {
    let tiles: [PostMoodTile]
    let open: PostMood?
    let select: (PostMood) -> Void
    @ViewBuilder let rail: () -> Rail
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let perRow = typeSize.isAccessibilitySize ? 1 : 2
        let rows = stride(from: 0, to: tiles.count, by: perRow).map { Array(tiles[$0..<min($0 + perRow, tiles.count)]) }
        VStack(alignment: .leading, spacing: 12) {
            ForEach(Array(rows.enumerated()), id: \.offset) { _, row in
                HStack(alignment: .top, spacing: 12) {
                    ForEach(row, id: \.mood) { tile in
                        PostMoodTileView(tile: tile, open: tile.mood == open) { select(tile.mood) }
                    }
                    if row.count < perRow { Color.clear.frame(maxWidth: .infinity) }
                }
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, Space.page)
                if let open, row.contains(where: { $0.mood == open }) { rail() }
            }
        }
    }
}

private struct PostMoodTileView: View {
    let tile: PostMoodTile
    let open: Bool
    let select: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Button(action: select) {
            VStack(alignment: .leading, spacing: 5) {
                fan.frame(maxWidth: .infinity).frame(height: 112)
                Text(tile.mood.title).font(PoruchFont.ticket(22, .title3)).foregroundStyle(Palette.ink)
                    .lineLimit(2).minimumScaleFactor(0.8)
                Text(meta).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .padding(.horizontal, 14).padding(.top, 18).padding(.bottom, 14)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(Palette.surface, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(open ? Palette.ink : Palette.edge, lineWidth: open ? 2 : 1))
        }
        .buttonStyle(PressableStyle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(tile.mood.title + ", " + meta.replacingOccurrences(of: "\n", with: ", "))
        .accessibilityAddTraits(open ? [.isButton, .isSelected] : .isButton)
    }

    private var meta: String {
        let price = tile.free ? Copy.post_mood_free : tile.priceFrom.map { Copy.listing_price_from(String(Int($0.doubleValue))) }
        let first = [Copy.post_mood_count(Int(tile.count)), price].compactMap { $0 }.joined(separator: " · ")
        guard let soonest = tile.fan.first else { return first }
        let parts = stubParts(soonest, medium: true)
        return first + "\n" + Copy.post_mood_nearest(parts.small.lowercased(), parts.big)
    }

    /// Віяло: найближче оголошення спереду з назвою, наступні за ним розходяться ширше, коли плитка відкрита.
    private var fan: some View {
        let cards = Array(tile.fan.prefix(3))
        let front = 0
        let angles: [Double] = cards.count == 1 ? [0] : cards.count == 2 ? [-6, 10] : [0, -12, 12]
        return ZStack {
            ForEach(Array(cards.enumerated()), id: \.element.id) { index, event in
                VStack(alignment: .leading, spacing: 0) {
                    Rectangle().fill(ticketStub(event)).frame(height: 24)
                    if index == front {
                        Text(event.cardTitle).font(PoruchFont.ticket(10, .caption2)).foregroundStyle(Palette.paperInk)
                            .lineLimit(4).padding(.horizontal, 6).padding(.top, 5)
                    }
                    Spacer(minLength: 0)
                }
                .frame(width: 72, height: 96)
                .background(Palette.paper)
                .clipShape(RoundedRectangle(cornerRadius: 4, style: .continuous))
                .shadow(color: Palette.paperInk.opacity(0.14), radius: 3, y: 1.5)
                .rotationEffect(.degrees(angles[index] * (open ? 1.5 : 1)), anchor: UnitPoint(x: 0.5, y: 1.2))
                .zIndex(index == front ? 1 : 0)
            }
        }
        .animation(reduceMotion ? nil : .spring(response: 0.35, dampingFraction: 0.6), value: open)
        .decorative()
    }
}

struct FeedChipsRow: View {
    let chips: [FeedFilter]
    let selected: FeedFilter?
    let select: (FeedFilter) -> Void
    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: Space.sm) {
                ForEach(chips, id: \.self) { chip in
                    Chip(label: feedChipLabel(chip), dot: chip.category, selected: chip == selected) { select(chip) }
                }
            }
        }.railContentPadding(spread: 0)
    }
}

private func feedChipLabel(_ chip: FeedFilter) -> String {
    switch chip.kind {
    case .today: Copy.today
    case .tomorrow: Copy.tomorrow
    case .weekend: Copy.weekend
    case .free: Copy.home_day_chip_free
    case .category: chip.category.map(categoryName) ?? Copy.feed_all
    default: Copy.feed_all
    }
}
