import SwiftUI
import Shared

/// «Підбірка» з дайджесту (docs/digest-screen.md, варіант А «Табло днів»). [kind] — `DigestPeriod.key`,
/// [from] — для `collection_view` (`push`, `home`), [digest] — id набору з пуша сервера.
struct CollectionRoute: Hashable {
    let kind: String
    let from: String
    var digest: String? = nil
}

/// Обгортка над спільним `CollectionPresenter`; знімається разом з `@StateObject`, а не на `onDisappear`.
final class CollectionScreenModel: ObservableObject {
    @Published private(set) var state: CollectionScreenState
    private let presenter: CollectionPresenter
    private var subscription: Subscription?

    init(app: PoruchApp, route: CollectionRoute) {
        presenter = CollectionPresenter(app: app, period: DigestPeriod.companion.parse(key: route.kind) ?? DigestPeriod.companion.WEEKEND, from: route.from, digest: route.digest)
        state = presenter.state.value as! CollectionScreenState
        subscription = presenter.observe { [weak self] state in self?.state = state }
    }

    func selectDay(_ start: Int64) { presenter.selectDay(start: start) }
    func toggleSaved(_ id: String) { presenter.toggleSaved(id: id) }
    func openEvent(_ id: String) { presenter.openEvent(id: id) }
    func showCity() { presenter.showCity() }

    deinit {
        subscription?.close()
        presenter.close()
    }
}

struct CollectionView: View {
    @StateObject private var screen: CollectionScreenModel
    let open: (String) -> Void
    let openMap: () -> Void
    private let app: PoruchApp
    @Environment(\.dismiss) private var dismiss
    /// nil — дозволу ще не прочитано. Тихий дозвіл — не згода: підбірка тоді лежить у Центрі сповіщень непоміченою.
    @State private var allowed: Bool?
    @State private var belling = false

    init(route: CollectionRoute, app: PoruchApp, open: @escaping (String) -> Void, openMap: @escaping () -> Void) {
        _screen = StateObject(wrappedValue: CollectionScreenModel(app: app, route: route))
        self.open = open
        self.openMap = openMap
        self.app = app
    }

    var body: some View {
        let state = screen.state
        VStack(spacing: 0) {
            HStack {
                Button { dismiss() } label: {
                    PoruchIcon(glyph: PoruchIcons.chevronLeft, size: 19).foregroundStyle(Palette.ink)
                        .frame(width: 40, height: 40).background(Palette.surface, in: Circle()).tapTarget()
                }.buttonStyle(PressableStyle()).accessibilityLabel(Copy.back)
                Spacer(minLength: 0)
                if state.saved > 0 { SavedPill(count: Int(state.saved)) }
                if state.ready, let allowed { BellPill(bells: allowed ? state.bells : []) { belling = true } }
            }.padding(.horizontal, Space.page).padding(.vertical, Space.md)
            if !state.ready {
                PoruchLoader().frame(maxWidth: .infinity).padding(.vertical, Space.section)
                Spacer(minLength: 0)
            } else if state.count == 0 {
                EmptyState(
                    glyph: PoruchIcons.compass, title: Copy.nothing_here, message: Copy.nothing_here_hint,
                    actionLabel: Copy.find_on_map, action: showCity
                ).padding(.horizontal, Space.page).padding(.top, Space.xxl)
                Spacer(minLength: 0)
            } else {
                ScrollView { content(state).padding(.bottom, Space.section) }
            }
        }
        .background(Palette.canvas)
        .hidesTabBar()
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden()
        .task { await readPermission() }
        .sheet(isPresented: $belling, onDismiss: { Task { await readPermission() } }) {
            BellSheet(app: app, period: screen.state.period, allowed: allowed == true)
        }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in Task { await readPermission() } }
    }

    private func readPermission() async {
        allowed = await NotificationPermission.status() == .authorized
    }

    @ViewBuilder private func content(_ state: CollectionScreenState) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            header(state).padding(.horizontal, Space.page).padding(.top, 6)
            if !state.mix.isEmpty { mix(state.mix).padding(.horizontal, Space.page).padding(.top, 18) }
            if let lead = state.lead {
                WantTicket(
                    event: lead.event, time: collectionTime(lead.at), day: collectionStubDay(lead.at),
                    saved: state.isSaved(id: lead.event.id), lead: true, reason: reasonsLine(state.reasons, state.followName),
                    save: { screen.toggleSaved(lead.event.id) }, open: { openEvent(lead.event.id) }
                ).padding(.horizontal, Space.page).padding(.top, 24)
            }
            if state.days.count > 1 {
                DayStrip(days: state.days, selected: state.day, compact: state.compact) { start in
                    withMotion { screen.selectDay(start) }
                }.padding(.horizontal, Space.page).padding(.top, 28)
            }
            if let day = state.day {
                HStack(alignment: .lastTextBaseline) {
                    Text(collectionDayTitle(day.start)).font(PoruchFont.ticket(26, .title2)).kerning(-0.26).foregroundStyle(Palette.ink)
                    Spacer(minLength: Space.sm)
                    Text(collectionDaySub(day)).font(PoruchFont.label).foregroundStyle(Palette.inkSecondary)
                }
                .accessibilityElement(children: .combine).accessibilityAddTraits(.isHeader)
                .padding(.horizontal, Space.page).padding(.top, 26).padding(.bottom, 12)
            }
            LazyVStack(spacing: 10) {
                ForEach(state.rows, id: \.event.id) { row in
                    WantTicket(
                        event: row.event, time: collectionTime(row.at),
                        day: state.dated ? collectionStubDay(row.at) : row.more.isEmpty ? "" : Copy.collection_more(collectionMore(row.at, row.more)),
                        saved: state.isSaved(id: row.event.id),
                        save: { screen.toggleSaved(row.event.id) }, open: { openEvent(row.event.id) }
                    )
                }
            }.padding(.horizontal, Space.page).padding(.top, state.dated ? 10 : 0)
            cityLink(state).padding(.horizontal, Space.page).padding(.top, 18)
        }
    }

    /// Одне речення, як у пуші: число і «для вас / в Одесі / на вихідних»; набір сервера — словами свого приводу.
    private func headerLines(_ state: CollectionScreenState) -> [String] {
        let count = Int(state.count), events = Copy.collection_events(count), period = periodWords(state.words, state.period.untilDay)
        let genre = state.genre.map { state.placed(name: categoryName($0)) }
        switch state.angle {
        case .some(.rare): return [events, genre].compactMap { $0 }
        case .some(.genre): return [events, genre, period].compactMap { $0 }
        case .some(.near): return [events, Copy.digest_reason_near, period]
        case .some(.fresh): return [Copy.collection_fresh(count), Copy.collection_for_you, state.where].compactMap { $0 }
        default:
            let first = !state.personal ? events : state.later ? Copy.collection_later : Copy.collection_for_you
            return [first, state.where, period].compactMap { $0 }
        }
    }

    private func header(_ state: CollectionScreenState) -> some View {
        let count = Int(state.count)
        let lines = headerLines(state)
        return BigCount(count: count, lines: lines, figure: 104, caption: 28, leading: 0.98, gap: 12, lift: 3, tracking: -0.3)
            .foregroundStyle(Palette.ink)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(count) " + lines.joined(separator: " "))
            .accessibilityAddTraits(.isHeader)
    }

    private func mix(_ mix: [GenreShare]) -> some View {
        VStack(alignment: .leading, spacing: 9) {
            MixBar(mix: mix, height: 8)
            FlowRow(spacing: 14) {
                ForEach(mix, id: \.category) { share in
                    HStack(spacing: 6) {
                        Circle().fill(paint(share.category)).frame(width: 8, height: 8)
                        Text("\(categoryName(share.category)) \(share.count)").font(PoruchFont.descriptor).foregroundStyle(Palette.inkSecondary)
                    }
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(mix.map { "\(categoryName($0.category)) \($0.count)" }.joined(separator: ", "))
    }

    /// «Усе місто на вихідних · 57»: мапа з днями вікна.
    private func cityLink(_ state: CollectionScreenState) -> some View {
        Button(action: showCity) {
            HStack(spacing: 8) {
                Text(Copy.collection_all(periodWords(state.words, state.period.untilDay))).font(PoruchFont.ticket(19, .headline))
                Spacer(minLength: Space.sm)
                Text("\(state.city)").font(PoruchFont.figure(24, .title2)).monospacedDigit()
                PoruchIcon(glyph: PoruchIcons.arrowRight, size: 18)
            }
            .foregroundStyle(Palette.ink)
            .padding(.horizontal, 18).frame(minHeight: 60)
            .background(Palette.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(Palette.hairline, lineWidth: 1))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
    }

    private func openEvent(_ id: String) {
        screen.openEvent(id)
        open(id)
    }

    private func showCity() {
        screen.showCity()
        openMap()
    }
}

private struct SavedPill: View {
    let count: Int
    var body: some View {
        HStack(spacing: 6) {
            Text("\(count)").font(PoruchFont.figure(19, .headline)).monospacedDigit()
            Text(Copy.collection_saved).font(PoruchFont.ticket(15, .subheadline))
        }
        .foregroundStyle(PanelTone.orange.text)
        .padding(.horizontal, 12).frame(minHeight: 30)
        .background(PanelTone.orange.fill, in: Capsule())
        .accessibilityElement(children: .combine)
    }
}

/// 2–4 дні — повні плитки «Сьогодні / Завтра / Сб 26», 5–7 — стислі «Пн … Нд». Порожній день — рисочка, не натискається.
private struct DayStrip: View {
    let days: [CollectionDayTab]
    let selected: CollectionDayTab?
    let compact: Bool
    let pick: (Int64) -> Void

    var body: some View {
        HStack(spacing: compact ? 6 : 8) {
            ForEach(days, id: \.start) { day in
                let on = day == selected
                let off = day.count == 0
                let shape = RoundedRectangle(cornerRadius: compact ? 12 : 14, style: .continuous)
                Button { pick(day.start) } label: {
                    VStack(alignment: compact ? .center : .leading, spacing: 6) {
                        Text(collectionDayLabel(day, compact: compact).uppercased())
                            .font(PoruchFont.ticket(compact ? 13 : 14, .caption)).kerning(0.6).lineLimit(1).minimumScaleFactor(0.7)
                        Text(off ? "—" : "\(day.count)").font(PoruchFont.figure(compact ? 31 : 36, .title)).monospacedDigit().lineLimit(1)
                    }
                    .foregroundStyle(on ? Palette.canvas : Palette.ink)
                    .frame(maxWidth: .infinity, alignment: compact ? .center : .leading)
                    .padding(.horizontal, compact ? 0 : 14).padding(.vertical, 12).frame(minHeight: 76)
                    .background(on ? Palette.ink : Palette.surface, in: shape)
                    .overlay(shape.stroke(Palette.hairline, lineWidth: on ? 0 : 1))
                    .contentShape(shape)
                }
                .buttonStyle(PressableStyle(pressedScale: 0.96))
                .disabled(off)
                .opacity(off ? 0.42 : 1)
                .accessibilityLabel("\(collectionDayTitle(day.start)), \(collectionDaySub(day)): \(off ? "—" : "\(day.count)")")
                .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
            }
        }
    }
}

// MARK: - Квитки «Підбірки» і вхід з «Афіші»

/// Квиток з відривним язичком: відірвав «Хочу» — подія збережена, на квитку штамп «Хочу!»; тап по штампу повертає.
/// [lead] — головна подія набору: більший, кремовий, язичок фарбою жанру й рядок [reason].
struct WantTicket: View {
    let event: Event
    let time: String
    let day: String
    let saved: Bool
    var lead = false
    var reason: String? = nil
    let save: () -> Void
    let open: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Удар штампа — лише від власного дотику, а не на кожну появу збереженого рядка.
    @State private var hits = 0

    var body: some View {
        let ink = lead ? Palette.paperInk : Palette.ink
        let soft = lead ? Palette.paperInkSoft : Palette.inkSecondary
        HStack(spacing: 3) {
            Button(action: open) {
                StubTicket(paint: ticketStub(event), stub: lead ? 96 : 76, face: lead ? Palette.paper : Palette.surface, edged: !lead) {
                    VStack(spacing: 6) {
                        Text(time).font(PoruchFont.figure(lead ? 44 : 32, .title)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6)
                        if !day.isEmpty {
                            Text(day.uppercased()).font(PoruchFont.ticket(lead ? 12 : 11, .caption2)).kerning(0.7)
                                .lineLimit(2).multilineTextAlignment(.center).minimumScaleFactor(0.7)
                        }
                    }
                    .foregroundStyle(ticketStubInk(event))
                    .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
                    .padding(.horizontal, Space.xs)
                } content: {
                    VStack(alignment: .leading, spacing: lead ? 7 : 5) {
                        Text(event.cardTitle).font(PoruchFont.ticket(lead ? 24 : 19, .headline)).foregroundStyle(ink)
                            .lineLimit(lead ? 3 : 2).multilineTextAlignment(.leading)
                        Text(placeAndSource(event)).font(PoruchFont.descriptor).foregroundStyle(soft).lineLimit(1)
                        if let reason {
                            Text(reason.uppercased()).font(PoruchFont.ticket(13, .caption)).kerning(0.6).foregroundStyle(soft).lineLimit(2)
                        }
                    }
                    .padding(.horizontal, lead ? 16 : 14).padding(.vertical, 10)
                }
                .frame(minHeight: lead ? 152 : 96)
            }
            .buttonStyle(PressableStyle())
            .ticketAccessibility(event, state: reason, at: "\(time) \(day)".trimmingCharacters(in: .whitespaces), saved: saved, onSave: tear)
            tab
        }
        .fixedSize(horizontal: false, vertical: true)
        .overlay(alignment: .trailing) {
            if saved {
                Button(action: save) { GoingStamp(shown: true, hit: hits, text: Copy.post_stamp, color: Palette.hotFill) }
                    .buttonStyle(PressableStyle(pressedScale: 0.94))
                    .padding(.trailing, 4)
                    .accessibilityLabel(Copy.unsave)
                    .transition(reduceMotion ? .opacity : .scale(scale: 2.4).combined(with: .opacity))
            }
        }
        .animation(reduceMotion ? nil : .spring(response: 0.42, dampingFraction: 0.72), value: saved)
    }

    /// Язичок «Хочу» праворуч від квитка: відлітає, коли подію збережено, і тоді вже не натискається.
    private var tab: some View {
        UnevenRoundedRectangle(topLeadingRadius: 4, bottomLeadingRadius: 4, bottomTrailingRadius: 16, topTrailingRadius: 16, style: .continuous)
            .fill(lead ? ticketStub(event) : Palette.surfaceMuted)
            .overlay {
                Text(Copy.post_tab.uppercased()).font(PoruchFont.ticket(13, .caption)).kerning(0.8)
                    .foregroundStyle(lead ? ticketStubInk(event) : Palette.ink)
                    .lineLimit(1).fixedSize().rotationEffect(.degrees(-90))
            }
            .frame(width: lead ? 52 : 46)
            .rotationEffect(.degrees(saved ? 16 : 0), anchor: .top)
            .offset(x: saved ? 22 : 0, y: saved ? 14 : 0)
            .opacity(saved ? 0 : 1)
            .contentShape(Rectangle())
            .onTapGesture(perform: tear)
            .allowsHitTesting(!saved)
            .accessibilityHidden(true)
    }

    private func tear() {
        if !saved { hits += 1 }
        save()
    }
}

/// «Що вам цікаво?» в «Афіші»: жанри міста на тиждень з числами. Тап додає чи знімає інтерес, і афіша з підбірками
/// міняються одразу.
struct GenreSection: View {
    let genres: [GenreShare]
    let picked: [EventCategory]
    let toggle: (EventCategory) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(Copy.onboarding_interests_title).font(PoruchFont.ticket(24, .title2)).kerning(-0.24)
                .foregroundStyle(Palette.ink).accessibilityAddTraits(.isHeader)
            tiles
        }
    }

    private var tiles: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 10), count: 3), spacing: 10) {
            ForEach(genres, id: \.category) { share in
                let on = picked.contains(share.category)
                let shape = RoundedRectangle(cornerRadius: 14, style: .continuous)
                Button { toggle(share.category) } label: {
                    VStack(alignment: .leading, spacing: 10) {
                        Text(categoryName(share.category).uppercased()).font(PoruchFont.ticket(13, .caption)).kerning(0.8)
                            .lineLimit(1).minimumScaleFactor(0.7)
                        Spacer(minLength: 0)
                        HStack {
                            Text("\(share.count)").font(PoruchFont.figure(30, .title)).monospacedDigit()
                            Spacer(minLength: 0)
                            if on { PoruchIcon(glyph: PoruchIcons.check, size: 20) }
                        }
                    }
                    .foregroundStyle(paintInk(share.category))
                    .padding(12).frame(maxWidth: .infinity, minHeight: 84, alignment: .leading)
                    .background(paint(share.category), in: shape)
                    .overlay { if on { shape.strokeBorder(Palette.ink, lineWidth: 3) } }
                    .contentShape(shape)
                }
                .buttonStyle(PressableStyle(pressedScale: 0.96))
                .accessibilityLabel("\(categoryName(share.category)) \(share.count)")
                .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
            }
        }
    }
}

/// Смуга жанрів набору: частка кожного — його число.
struct MixBar: View {
    let mix: [GenreShare]
    let height: CGFloat

    var body: some View {
        let gap: CGFloat = height > 6 ? 3 : 2
        let total = CGFloat(max(mix.reduce(0) { $0 + Int($1.count) }, 1))
        GeometryReader { geo in
            let width = geo.size.width - gap * CGFloat(max(mix.count - 1, 0))
            HStack(spacing: gap) {
                ForEach(mix, id: \.category) { share in
                    Capsule().fill(paint(share.category)).frame(width: max(width * CGFloat(share.count) / total, 0))
                }
            }
        }
        .frame(height: height)
        .accessibilityHidden(true)
    }
}

/// Вхід у «Підбірку» вгорі «Афіші»: по квитку на набір, найближчий (`first`) кремовий. Читається тим самим реченням, що й
/// пуш і шапка екрана: «16 / для вас / на вихідних». Самотній квиток — на всю ширину, на великому шрифті — один під одним.
struct CollectionEntries: View {
    let tickets: [CollectionTicket]
    let open: (DigestPeriod) -> Void
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(spacing: 10)) : AnyLayout(HStackLayout(spacing: 10))
        layout {
            ForEach(tickets, id: \.period.key) { ticket in entry(ticket) }
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    private func entry(_ ticket: CollectionTicket) -> some View {
        let category = ticket.mix.first?.category ?? .social
        let what = ticket.personal ? Copy.collection_for_you : Copy.collection_events(Int(ticket.count))
        let period = periodWords(ticket.period.words, ticket.period.untilDay)
        return Button { open(ticket.period) } label: {
            StubTicket(paint: paint(category), stub: 60, face: ticket.first ? Palette.paper : Palette.surface, edged: !ticket.first) {
                Text("\(ticket.count)").font(PoruchFont.figure(38, .title)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.5)
                    .foregroundStyle(paintInk(category)).padding(.horizontal, 6)
            } content: {
                VStack(alignment: .leading, spacing: 10) {
                    Text("\(what)\n\(period)").font(PoruchFont.ticket(19, .headline)).kerning(-0.19)
                        .foregroundStyle(ticket.first ? Palette.paperInk : Palette.ink)
                        .lineLimit(3).multilineTextAlignment(.leading)
                    MixBar(mix: ticket.mix, height: 5)
                }
                .padding(.horizontal, 12).padding(.vertical, 14)
            }
        }
        .buttonStyle(PressableStyle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(ticket.count) \(what) \(period), \(collectionRange(ticket.from, ticket.to))")
        .accessibilityAddTraits(.isButton)
    }
}

// MARK: - Слова й дати

/// Причини головної події рядком: «від «Вирій» · один вечір у місті».
func reasonsLine(_ reasons: [DigestReason], _ followName: String?) -> String? {
    let words = reasons.map { reason -> String in
        switch reason {
        case .followed: Copy.digest_reason_followed(followName ?? "")
        case .company: Copy.digest_reason_company
        case .near: Copy.digest_reason_near
        case .oneNight: Copy.digest_reason_one_night
        default: Copy.digest_reason_for_you
        }
    }
    return words.isEmpty ? nil : words.joined(separator: " · ")
}

/// Подія на картці «Підбірки»: місце й джерело афіші (атрибуція обов'язкова).
func placeAndSource(_ event: Event) -> String {
    let source = event.listing.map { ($0.isWithdrawn ? listingStamp($0)?.0 : nil) ?? $0.badge }
    return [event.placeLabel.isEmpty ? nil : event.placeLabel, source].compactMap { $0 }.joined(separator: " · ")
}

// Моменти приходять мс зі спільного коду; пишемо їх у поясі пристрою, як і вікно дайджесту.
private func local(_ ms: Int64) -> Date { Date(timeIntervalSince1970: Double(ms) / 1000) }
private func format(_ ms: Int64, _ pattern: String) -> String { formatter(zone: TimeZone.current.identifier, pattern).string(from: local(ms)) }
private func capital(_ text: String) -> String { text.prefix(1).uppercased() + text.dropFirst() }
private func daysFromToday(_ ms: Int64) -> Int {
    let calendar = Calendar.current
    return calendar.dateComponents([.day], from: calendar.startOfDay(for: Date()), to: calendar.startOfDay(for: local(ms))).day ?? 0
}

func collectionTime(_ ms: Int64) -> String { format(ms, "HH:mm") }

/// Решта сеансів події: того ж дня — година, інакше день тижня: «сб, нд», «18:00».
func collectionMore(_ at: Int64, _ more: [KotlinLong]) -> String {
    let calendar = Calendar.current
    var seen: [String] = []
    for value in more.map(\.int64Value) {
        let word = calendar.isDate(local(value), inSameDayAs: local(at)) ? format(value, "HH:mm") : format(value, "EEE")
        if !seen.contains(word) { seen.append(word) }
    }
    return seen.joined(separator: ", ")
}

/// Плитка стрічки: стисла — «Пн», повна — «Сьогодні», «Завтра», «Сб 26».
func collectionDayLabel(_ day: CollectionDayTab, compact: Bool) -> String {
    if compact { return capital(format(day.start, "EEE")) }
    switch day.offset {
    case 0: return Copy.today
    case 1: return Copy.tomorrow
    default: return capital(format(day.start, "EEE d"))
    }
}

/// Заголовок дня «Пʼятниця» і підпис «завтра, 25 грудня».
func collectionDayTitle(_ start: Int64) -> String { capital(format(start, "EEEE")) }

func collectionDaySub(_ day: CollectionDayTab) -> String {
    let near: String? = day.offset == 0 ? Copy.today : day.offset == 1 ? Copy.tomorrow : nil
    return [near?.lowercased(), format(day.start, "d MMMM")].compactMap { $0 }.joined(separator: ", ")
}

/// Корінець головної події: «завтра», «нд 27.12».
func collectionStubDay(_ at: Int64) -> String {
    switch daysFromToday(at) {
    case 0: Copy.today
    case 1: Copy.tomorrow
    default: format(at, "EEE dd.MM")
    }
}

/// Дати вікна: «25–27 грудня», через місяць — «30 грудня – 2 січня». [to] — кінець, не включно.
func collectionRange(_ from: Int64, _ to: Int64) -> String {
    let calendar = Calendar.current
    let start = local(from), end = local(to - 1)
    return calendar.component(.month, from: start) == calendar.component(.month, from: end)
        ? "\(calendar.component(.day, from: start))–\(format(to - 1, "d MMMM"))"
        : "\(format(from, "d MMMM")) – \(format(to - 1, "d MMMM"))"
}
