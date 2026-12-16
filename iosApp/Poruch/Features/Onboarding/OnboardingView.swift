import SwiftUI
import Shared

/// Відповіді пишуться в стор усі разом наприкінці (артисти й райони — підписками там же); потік завершує стор.
struct OnboardingView: View {
    @EnvironmentObject var model: AppModel
    @State private var step = OnboardingStep.welcome
    @State private var interests: [EventCategory] = []
    @State private var times: [TimeSlot] = []
    @State private var crowd = Crowd.any
    @State private var artists: [String: PopularArtist] = [:]
    @State private var places: Set<Int64> = []
    @State private var citySearch = false
    /// Лише перший замір: клавіатура поля «Знайти артиста» стискає корінь, і чипи інакше зникали б посеред вибору.
    @State private var short: Bool?
    @State private var forward = true
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(spacing: 0) {
            if step != .welcome { topRow.padding(.horizontal, Space.page) }
            GeometryReader { proxy in
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        switch step {
                        case .welcome: welcome
                        case .interests: interestsStep
                        case .times: timesStep
                        case .follow: followStep
                        }
                    }
                    .padding(.horizontal, step == .welcome ? 0 : Space.page)
                    .frame(maxWidth: .infinity, minHeight: proxy.size.height, alignment: .topLeading)
                }
                .scrollBounceBehavior(.basedOnSize)
                .scrollDismissesKeyboard(.interactively)
            }
            .id(step)
            .transition(.push(from: forward ? .trailing : .leading))
            bottomBar.padding(.horizontal, Space.page).padding(.bottom, Space.sm)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .onGeometryChange(for: Bool.self) { $0.size.height <= 700 } action: { if short == nil { short = $0 } }
        .background(Palette.canvas.ignoresSafeArea())
        // Геолокацію питаємо після «Готово», тож артисти — по країні.
        .task { model.app.loadPopularArtists(everywhere: true) }
        .sheet(isPresented: $citySearch) { CitySearchView().presentationDetents([.medium, .large]) }
        .onChange(of: model.state?.city.name) { _, _ in places = [] }
        .onAppear {
            guard let taste = model.state?.taste else { return }
            // ponytail: «Кіно» сховане з вибору, поки вимкнений прапорець `cinema`, тож і зі збереженого смаку його знімаємо —
            // інакше його не прибрати. Повернути разом з плиткою.
            interests = taste.interests.filter { $0 != .cinema }
            times = taste.times
            crowd = taste.crowd
            if !interests.isEmpty || !times.isEmpty || crowd != .any { step = .interests }
        }
    }

    private func go(_ next: OnboardingStep) {
        forward = next.rawValue > step.rawValue
        withAnimation(reduceMotion ? nil : .timingCurve(0.32, 0.72, 0, 1, duration: 0.45)) { step = next }
    }

    private var topRow: some View {
        let position = steps.firstIndex(of: step) ?? 0
        let total = steps.count - 1
        return HStack(spacing: 12) {
            IconPill(glyph: PoruchIcons.chevronLeft, label: Copy.back, size: 44) {
                go(steps.last { $0.rawValue < step.rawValue } ?? .welcome)
            }
            HStack(spacing: 6) {
                ForEach(1...max(total, 1), id: \.self) { index in
                    Capsule().fill(Palette.hairline).frame(height: 6)
                        .overlay(alignment: .leading) {
                            Capsule().fill(index == total && position == total ? PanelTone.yellow.fill : Palette.ink)
                                .scaleEffect(x: index <= position ? 1 : 0.001, anchor: .leading)
                        }
                        .clipShape(Capsule())
                }
            }
            .motion(.spring(duration: 0.45), value: position)
            .accessibilityElement()
            .accessibilityLabel(Copy.onboarding_step("\(position)", "\(total)"))
            Button(Copy.onboarding_skip) { model.app.skipOnboarding() }
                .font(PoruchFont.ticket(17)).foregroundStyle(Palette.inkSecondary)
                .frame(minHeight: 44)
                // На великому шрифті стискається прогрес, а не «Пропустити».
                .layoutPriority(1)
        }
        .padding(.top, Space.sm)
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
    }

    @ViewBuilder private var bottomBar: some View {
        if step == .welcome {
            VStack(spacing: 6) {
                InkButton(title: Copy.onboarding_start, wide: true) { advance() }
                Button(Copy.onboarding_skip) { model.app.skipOnboarding() }
                    .font(PoruchFont.ticket(18)).foregroundStyle(Palette.inkSecondary)
                    .frame(maxWidth: .infinity, minHeight: 48)
            }
        } else {
            HStack(spacing: 14) {
                PickedStack(colors: pickedColors, text: pickedText)
                InkButton(title: actionLabel, wide: true) { advance() }
                    .containerRelativeFrame(.horizontal) { width, _ in width * 0.52 }
            }
            .padding(.top, Space.sm)
        }
    }

    private var pickedColors: [Color] {
        switch step {
        case .welcome: []
        case .interests: interests.map(paint)
        case .times: times.map { slotEvening($0) ? PanelTone.violet.fill : PanelTone.yellow.fill }
        case .follow: Array(repeating: paint(.music), count: artists.count) + Array(repeating: paint(.social), count: places.count)
        }
    }

    private var pickedText: String {
        let count = pickedColors.count
        guard count > 0 else { return "" }
        return step == .follow ? Copy.onboarding_following("\(count)") : Copy.onboarding_picked("\(count)")
    }

    private var welcome: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                BrandMark(size: 28)
                Text(Copy.brand_name).font(PoruchFont.ticket(22))
            }
            .padding(.horizontal, 20).padding(.top, Space.sm)
            .accessibilityElement(children: .combine)
            WelcomeFan().padding(.horizontal, 12).padding(.top, 16)
            Text(Copy.onboarding_welcome_title).font(PoruchFont.ticket(50, .largeTitle)).kerning(-1.25)
                .accessibilityAddTraits(.isHeader)
                .padding(.horizontal, 20).padding(.top, 26)
            Text(Copy.onboarding_live_body).font(PoruchFont.lead).foregroundStyle(Palette.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, 20).padding(.top, 12)
        }
        .foregroundStyle(Palette.ink)
    }

    private var interestsStep: some View {
        question(Copy.onboarding_interests_title, Copy.onboarding_interests_hint) {
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                // ponytail: «Кіно» сховане, поки прапорець `cinema` вимкнений (1.5) — вибір нічого б не дав. Повернути з прапорцем.
                ForEach(categories.filter { $0.0 != .cinema }, id: \.0) { entry in
                    GenreTile(category: entry.0, label: entry.1, on: interests.contains(entry.0)) {
                        interests = interests.toggling(entry.0)
                    }
                }
            }
        }
    }

    private var timesStep: some View {
        question(Copy.onboarding_times_title, Copy.onboarding_times_hint) {
            // Grid, а не LazyVGrid: картки в рядку однакової висоти, навіть коли підпис переноситься.
            Grid(horizontalSpacing: 10, verticalSpacing: 10) {
                ForEach([0, 2], id: \.self) { row in
                    GridRow {
                        ForEach(timeSlots[row..<row + 2], id: \.slot) { option in
                            SlotCard(title: option.title, hint: option.hint, evening: slotEvening(option.slot), on: times.contains(option.slot)) {
                                times = times.toggling(option.slot)
                            }
                        }
                    }
                }
            }
            Text(Copy.onboarding_crowd_title).font(PoruchFont.ticket(26, .title2))
                .accessibilityAddTraits(.isHeader).padding(.top, 8)
            CrowdPicker(options: crowdOptions, crowd: $crowd)
        }
    }

    /// nil (ще вантажаться) теж рахується; порожньо чи збій — секції нема.
    private var hasArtists: Bool { model.state?.popularArtists?.isEmpty != true }

    private var districts: [District] {
        (model.state?.city.districts ?? []).filter { !$0.isLocality }.sorted { $0.name < $1.name }
    }

    private var followStep: some View {
        let followed = model.root.followedDistricts
        return question(Copy.onboarding_follow_title, Copy.onboarding_follow_hint) {
            VStack(alignment: .leading, spacing: Space.section) {
                if hasArtists {
                    VStack(alignment: .leading, spacing: Space.md) {
                        Text(Copy.onboarding_follow_artists).font(PoruchFont.ticket(24, .title3)).accessibilityAddTraits(.isHeader)
                        PopularArtistChips(picked: $artists, dates: false, limit: artistLimit)
                    }
                }
                if !districts.isEmpty {
                    VStack(alignment: .leading, spacing: Space.md) {
                        ViewThatFits(in: .horizontal) {
                            HStack(spacing: Space.sm) { placesTitle; cityChip }
                            VStack(alignment: .leading, spacing: Space.sm) { placesTitle; cityChip }
                        }
                        FlowLayout(spacing: Space.sm) {
                            ForEach(districts, id: \.id) { district in
                                let on = followed.contains(district.id)
                                RadarChip(name: district.shortName, on: on || places.contains(district.id),
                                          onFill: PanelTone.orange.fill, onInk: Palette.paperInk) {
                                    places = places.symmetricDifference([district.id])
                                }
                                .disabled(on)
                            }
                        }
                    }
                }
            }
            .padding(.top, Space.sm)
        }
    }

    private var placesTitle: some View {
        Text(Copy.onboarding_follow_places).font(PoruchFont.ticket(24, .title3)).accessibilityAddTraits(.isHeader)
    }

    private var artistLimit: Int { short == true ? 8 : onboardingArtists }

    private var cityChip: some View {
        Chip(
            label: model.state?.city.name ?? "", glyph: PoruchIcons.pin, trailingGlyph: PoruchIcons.chevronDown, selected: false
        ) { citySearch = true }
        .fixedSize()
    }

    private var steps: [OnboardingStep] {
        OnboardingStep.allCases.filter { $0 != .follow || hasArtists || !districts.isEmpty }
    }

    private var actionLabel: String { step == steps.last ? Copy.onboarding_finish : Copy.next }

    private func slotEvening(_ slot: TimeSlot) -> Bool { slot == .weekdayEvening || slot == .weekendEvening }

    @ViewBuilder private func question<Content: View>(
        _ title: String, _ hint: String, @ViewBuilder content: () -> Content
    ) -> some View {
        VStack(alignment: .leading, spacing: 18) {
            VStack(alignment: .leading, spacing: 10) {
                Text(title).font(PoruchFont.ticket(46, .largeTitle)).kerning(-1.15).foregroundStyle(Palette.ink)
                    .accessibilityAddTraits(.isHeader)
                Text(hint).font(.system(size: 15, weight: .medium)).foregroundStyle(Palette.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            content()
        }
        .foregroundStyle(Palette.ink)
        .padding(.top, 22).padding(.bottom, Space.lg)
    }

    private func advance() {
        if let next = steps.first(where: { $0.rawValue > step.rawValue }) {
            go(next)
            return
        }
        if steps.contains(.follow) && hasArtists {
            model.app.followArtists(picked: Array(artists.values), from: "onboarding")
            let shown = min(model.state?.popularArtists?.count ?? 0, artistLimit)
            model.app.radarPickerClosed(shown: Int32(shown), picked: Int32(artists.count), from: "onboarding")
        }
        // `toggleDistrictZone` — перемикач: уже обрані з профілю в `places` не потрапляють, тож лишаються.
        for district in districts where places.contains(district.id) {
            model.app.toggleDistrictZone(district: district, from: "onboarding")
        }
        model.app.saveTaste(interests: interests, times: times, crowd: crowd)
    }
}

private enum OnboardingStep: Int, CaseIterable {
    case welcome, interests, times, follow
}

private let onboardingArtists = 12

private let timeSlots: [(slot: TimeSlot, title: String, hint: String)] = [
    (.weekdayDay, Copy.slot_weekday_day, Copy.slot_weekday_day_hint),
    (.weekdayEvening, Copy.slot_weekday_evening, Copy.slot_weekday_evening_hint),
    (.weekendDay, Copy.slot_weekend_day, Copy.slot_weekend_day_hint),
    (.weekendEvening, Copy.slot_weekend_evening, Copy.slot_weekend_evening_hint)
]

private let crowdOptions: [(value: Crowd, title: String, hint: String)] = [
    (.intimate, Copy.crowd_intimate, Copy.crowd_intimate_hint),
    (.medium, Copy.crowd_medium, Copy.crowd_medium_hint),
    (.any, Copy.crowd_any, Copy.crowd_any_hint)
]

private extension Array where Element: Equatable {
    func toggling(_ value: Element) -> [Element] { contains(value) ? filter { $0 != value } : self + [value] }
}
