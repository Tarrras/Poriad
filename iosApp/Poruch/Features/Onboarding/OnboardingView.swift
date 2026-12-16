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
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(spacing: 0) {
            topRow
            GeometryReader { proxy in
                ScrollView {
                    VStack(alignment: .leading, spacing: Space.xl) {
                        switch step {
                        case .welcome: welcome
                        case .interests: interestsStep
                        case .times: timesStep
                        case .follow: followStep
                        }
                    }
                    .padding(.top, Space.lg)
                    .frame(maxWidth: .infinity, minHeight: proxy.size.height, alignment: step == .welcome ? .center : .topLeading)
                }
                .scrollBounceBehavior(.basedOnSize)
                .scrollDismissesKeyboard(.interactively)
                .scrollIndicatorsFlash(trigger: step)
            }
            PrimaryButton(title: actionLabel) { advance() }.padding(.vertical, Space.lg)
        }
        .padding(.horizontal, Space.page)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .onGeometryChange(for: Bool.self) { $0.size.height <= 700 } action: { if short == nil { short = $0 } }
        .background(Palette.canvas.ignoresSafeArea())
        .motion(value: step)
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

    private var topRow: some View {
        HStack(spacing: Space.md) {
            if step != .welcome {
                IconPill(glyph: PoruchIcons.chevronLeft, label: Copy.back, size: 40) {
                    step = steps.last { $0.rawValue < step.rawValue } ?? .welcome
                }
                let position = steps.firstIndex(of: step) ?? 0
                HStack(spacing: Space.xs) {
                    ForEach(1..<steps.count, id: \.self) { index in
                        Capsule().fill(index <= position ? Palette.brand : Palette.inkTertiary.opacity(0.5)).frame(height: 4)
                    }
                }
                .accessibilityElement()
                .accessibilityLabel(Copy.onboarding_step("\(position)", "\(steps.count - 1)"))
            } else {
                Spacer(minLength: 0)
            }
            Button(Copy.onboarding_skip) { model.app.skipOnboarding() }
                .font(PoruchFont.button).foregroundStyle(Palette.inkSecondary)
                .frame(minHeight: 44)
                // На великому шрифті стискається прогрес, а не «Пропустити».
                .layoutPriority(1)
        }.frame(height: 56)
    }

    private var welcome: some View {
        VStack(spacing: Space.section) {
            WelcomeTicket()
            VStack(spacing: Space.md) {
                Text(Copy.onboarding_welcome_title).font(PoruchFont.brandTitle2).foregroundStyle(Palette.ink)
                    .accessibilityAddTraits(.isHeader)
                Text(Copy.onboarding_welcome_body)
                    .font(PoruchFont.lead).foregroundStyle(Palette.inkSecondary).multilineTextAlignment(.center)
            }
        }.frame(maxWidth: .infinity)
    }

    private var interestsStep: some View {
        question(Copy.onboarding_interests_title, Copy.onboarding_interests_hint) {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 76), spacing: Space.sm)], spacing: Space.lg) {
                // ponytail: «Кіно» сховане, поки прапорець `cinema` вимкнений (1.5) — вибір нічого б не дав. Повернути з прапорцем.
                ForEach(categories.filter { $0.0 != .cinema }, id: \.0) { entry in
                    CategoryTile(category: entry.0, selected: interests.contains(entry.0)) {
                        interests = interests.toggling(entry.0)
                    }
                }
            }
        }
    }

    private var timesStep: some View {
        question(Copy.onboarding_times_title, Copy.onboarding_times_hint) {
            GroupedRows {
                ForEach(Array(timeSlots.enumerated()), id: \.element.slot) { index, option in
                    ChoiceRow(title: option.title, hint: option.hint, selected: times.contains(option.slot)) {
                        times = times.toggling(option.slot)
                    }
                    if index < timeSlots.count - 1 { Divider().overlay(Palette.hairline).padding(.leading, Space.lg) }
                }
            }
            VStack(alignment: .leading, spacing: Space.sm) {
                GroupLabel(title: Copy.onboarding_crowd_title)
                FlowLayout(spacing: Space.sm) {
                    ForEach(crowdOptions, id: \.value) { option in
                        Chip(label: option.title, selected: crowd == option.value) { crowd = option.value }
                            .accessibilityAddTraits(crowd == option.value ? .isSelected : [])
                    }
                }
                if let hint = crowdOptions.first(where: { $0.value == crowd })?.hint {
                    Text(hint).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                }
            }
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
                        GroupLabel(title: Copy.onboarding_follow_artists)
                        PopularArtistChips(picked: $artists, dates: false, limit: artistLimit)
                    }
                }
                if !districts.isEmpty {
                    VStack(alignment: .leading, spacing: Space.md) {
                        ViewThatFits(in: .horizontal) {
                            HStack(spacing: Space.sm) { GroupLabel(title: Copy.onboarding_follow_places); cityChip }
                            VStack(alignment: .leading, spacing: Space.sm) { GroupLabel(title: Copy.onboarding_follow_places); cityChip }
                        }
                        FlowLayout(spacing: Space.sm) {
                            ForEach(districts, id: \.id) { district in
                                let on = followed.contains(district.id)
                                RadarChip(name: district.shortName, on: on || places.contains(district.id)) {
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

    private var actionLabel: String {
        let picked = artists.count + places.count
        if step == .follow && picked > 0 { return Copy.radar_picker_follow("\(picked)") }
        if step == .welcome { return Copy.onboarding_start }
        return step == steps.last ? Copy.onboarding_finish : Copy.next
    }

    @ViewBuilder private func question<Content: View>(
        _ title: String, _ hint: String, @ViewBuilder content: () -> Content
    ) -> some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            VStack(alignment: .leading, spacing: Space.xs) {
                Text(title).font(PoruchFont.brandDisplay).kerning(-0.5).foregroundStyle(Palette.ink)
                Text(hint).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary)
            }
            content()
        }
    }

    private func advance() {
        if let next = steps.first(where: { $0.rawValue > step.rawValue }) {
            step = next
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

private struct ChoiceRow: View {
    let title: String
    let hint: String
    let selected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: Space.md) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(PoruchFont.title3).foregroundStyle(Palette.ink)
                    Text(hint).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                }
                Spacer(minLength: 0)
                mark
            }
            .padding(Space.lg).frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(pressedScale: 1))
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    @ViewBuilder private var mark: some View {
        // Не токен: `Corner.xs` = 12 робив із квадрата 24 pt коло.
        let shape = RoundedRectangle(cornerRadius: 7, style: .continuous)
        ZStack {
            // Невибране — контуром: заливка вночі мала контраст 1,2:1.
            if selected { shape.fill(Palette.brand) } else { shape.strokeBorder(Palette.inkTertiary, lineWidth: 1.5) }
            if selected {
                PoruchIcon(glyph: PoruchIcons.check, size: 15).foregroundStyle(Palette.onBrand)
            }
        }.frame(width: 24, height: 24)
    }
}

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

private struct WelcomeTicket: View {
    private let genres: [EventCategory] = [.music, .food, .social, .outdoors, .games]
    var body: some View {
        Ticket(vertical: true, stubColor: Palette.canvas, stubLength: 64, radius: Corner.lg) {
            VStack(alignment: .leading, spacing: Space.xl) {
                Text(Copy.onboarding_slogan).font(PoruchFont.brandDisplay).kerning(-0.5).foregroundStyle(Palette.ink)
                    .fixedSize(horizontal: false, vertical: true)
                VStack(alignment: .leading, spacing: 6) {
                    Capsule().fill(Palette.hairline).frame(width: 112, height: 6)
                    Capsule().fill(Palette.hairline).frame(width: 68, height: 6)
                }
                .accessibilityHidden(true)
            }
            .padding(Space.xl)
        } stub: {
            HStack(spacing: 2) {
                ForEach(genres, id: \.self) { genre in
                    PoruchIcon(glyph: categoryGlyph(genre), size: 22).foregroundStyle(paintInk(genre))
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background(categoryStub(genre))
                }
            }
            .accessibilityHidden(true)
        }
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: 320)
        .accessibilityElement(children: .contain)
    }
}

private extension Array where Element: Equatable {
    func toggling(_ value: Element) -> [Element] { contains(value) ? filter { $0 != value } : self + [value] }
}
