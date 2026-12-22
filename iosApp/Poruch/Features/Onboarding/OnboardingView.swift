import SwiftUI
import Shared

/// Відповіді пишуться в стор усі разом наприкінці (артисти й райони — підписками там же); потік завершує стор.
/// Дорога після «Що вас сюди привело?» — з ядра (`OnboardingFlow.steps`), роль пишеться одразу на дотик.
struct OnboardingView: View {
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    @State private var step = OnboardingStep.welcome
    /// Локально, а не зі стану: дорога має змінитись у той самий кадр, що й дотик.
    @State private var purpose: Purpose?
    @State private var askPush = false
    /// Найближчий дайджест обраного міста — перше сповіщення на кроці «Сповіщення».
    @State private var digest: WeekendDigest?
    @State private var templates = OnboardingAnswers.companion.Initial.templates
    @State private var seats = Int(OnboardingAnswers.companion.Initial.seats)
    @State private var addressHidden = OnboardingAnswers.companion.Initial.addressHidden
    @State private var approve = OnboardingAnswers.companion.Initial.approve
    @State private var often = OnboardingAnswers.companion.Initial.often
    @State private var organizer = OnboardingAnswers.companion.Initial.organizer
    @State private var printed = false
    @State private var interests = OnboardingAnswers.companion.Initial.interests
    @State private var times = OnboardingAnswers.companion.Initial.times
    @State private var crowd = OnboardingAnswers.companion.Initial.crowd
    @State private var artists: [String: PopularArtist] = [:]
    @State private var places: Set<Int64> = []
    @State private var citySearch = false
    @State private var city = CityAnswer()
    /// Свій, а не кореня: той питає вже на головній, і лише коли місто не обрали руками.
    @StateObject private var finder = LocationFinder()
    /// Лише перший замір: клавіатура поля «Знайти артиста» стискає корінь, і чипи інакше зникали б посеред вибору.
    @State private var short: Bool?
    @State private var forward = true
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(spacing: 0) {
            let steps = steps
            if step != .welcome { topRow(steps).padding(.horizontal, Space.page) }
            GeometryReader { proxy in
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        switch step {
                        case .welcome: welcome(fan: welcomeFan(proxy.size.height))
                        case .purpose: purposeStep
                        case .city: cityStep
                        case .interests: interestsStep
                        case .times: timesStep
                        case .follow: followStep
                        case .kind: kindStep
                        case .startSmall: smallStep
                        case .often: oftenStep
                        case .tools: toolsStep
                        default: pushStep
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
            bottomBar(steps).padding(.horizontal, Space.page).padding(.bottom, Space.sm)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .onGeometryChange(for: Bool.self) { $0.size.height <= 700 } action: { if short == nil { short = $0 } }
        .background(Palette.canvas.ignoresSafeArea())
        // Артисти по країні, доки крок «Де шукаємо?» не назве місто.
        .task {
            model.app.loadPopularArtists(everywhere: true)
            askPush = await NotificationPermission.askable()
        }
        .sheet(isPresented: $citySearch) { CitySearchView().presentationDetents([.medium, .large]) }
        .onChange(of: model.root.districts, initial: true) { _, all in
            districts = OnboardingFlow.shared.districts(all: all)
            places = []
        }
        .onAppear {
            guard let taste = model.root.taste else { return }
            let answers = OnboardingAnswers.companion.from(taste: taste)
            interests = answers.interests
            times = answers.times
            crowd = answers.crowd
            purpose = answers.purpose
            step = OnboardingFlow.shared.firstStep(taste: taste)
        }
    }

    private func go(_ next: OnboardingStep) {
        forward = (steps.firstIndex(of: next) ?? 0) > (steps.firstIndex(of: step) ?? 0)
        if next == .tools { replayPrint(after: 0.7) }
        withAnimation(reduceMotion ? nil : .timingCurve(0.32, 0.72, 0, 1, duration: 0.45)) { step = next }
    }

    private func topRow(_ steps: [OnboardingStep]) -> some View {
        let position = steps.firstIndex(of: step) ?? 0
        let total = steps.count - 1
        return HStack(spacing: 12) {
            IconPill(glyph: PoruchIcons.chevronLeft, label: Copy.back, size: 44) {
                go(steps.firstIndex(of: step).flatMap { $0 > 0 ? steps[$0 - 1] : nil } ?? .welcome)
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
                // На сповіщеннях вихід — «Не зараз» унизу; місце лишаємо, щоб прогрес не стрибав.
                .opacity(step == .push ? 0 : 1).disabled(step == .push).accessibilityHidden(step == .push)
        }
        .padding(.top, Space.sm)
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
    }

    @ViewBuilder private func bottomBar(_ steps: [OnboardingStep]) -> some View {
        if step == .purpose {
            EmptyView()
        } else if step == .city && (city.place == .ask || city.place == .finding) {
            let finding = city.place == .finding
            VStack(spacing: 6) {
                InkButton(title: finding ? Copy.onboarding_city_locating : Copy.onboarding_city_locate, wide: true,
                          glyph: PoruchIcons.myLocation) { locate() }
                    .opacity(finding ? 0.6 : 1)
                Button(Copy.onboarding_city_pick) { withMotion(Motion.ease(0.55)) { city.place = .pick } }
                    .font(PoruchFont.ticket(18)).foregroundStyle(Palette.inkSecondary)
                    .frame(maxWidth: .infinity, minHeight: 48)
            }
        } else if step == .push {
            VStack(spacing: 6) {
                InkButton(title: Copy.onboarding_push_enable, wide: true) {
                    NotificationPermission.request { granted in
                        if granted { PushDelegate.registerIfAllowed() }
                        model.app.onboardingStep(step: .push, detail: granted ? "on" : "off")
                        model.app.digestPromptAnswered(granted: granted, from: "onboarding")
                        finish()
                    }
                }
                Button(Copy.onboarding_push_later) {
                    model.app.onboardingStep(step: .push, detail: "later")
                    model.app.digestPromptLater(from: "onboarding")
                    finish()
                }
                .font(PoruchFont.ticket(18)).foregroundStyle(Palette.inkSecondary)
                .frame(maxWidth: .infinity, minHeight: 48)
            }
        } else if step == .welcome {
            VStack(spacing: 6) {
                InkButton(title: Copy.onboarding_start, wide: true) { advance() }
                Button(Copy.onboarding_skip) { model.app.skipOnboarding() }
                    .font(PoruchFont.ticket(18)).foregroundStyle(Palette.inkSecondary)
                    .frame(maxWidth: .infinity, minHeight: 48)
            }
        } else {
            HStack(spacing: 14) {
                PickedStack(colors: pickedColors, text: pickedText)
                InkButton(title: step == steps.last ? Copy.onboarding_finish : Copy.next, wide: true) { advance() }
                    .containerRelativeFrame(.horizontal) { width, _ in width * 0.52 }
            }
            .padding(.top, Space.sm)
        }
    }

    private var pickedColors: [Color] {
        switch step {
        case .interests: interests.map(paint)
        case .times: times.map { slotEvening($0) ? PanelTone.violet.fill : PanelTone.yellow.fill }
        case .follow: Array(repeating: paint(.music), count: artists.count) + Array(repeating: paint(.social), count: places.count)
        case .kind: templates.map { paint($0.category) }
        case .city: city.city.map { [paint(cityPaint($0.name))] } ?? []
        default: []
        }
    }

    private var pickedText: String {
        let count = pickedColors.count
        guard count > 0 else { return "" }
        if step == .city { return city.city?.name ?? "" }
        if step == .kind, purpose == .firstMeetup, let template = templates.first { return label(template) }
        return step == .follow ? Copy.onboarding_following("\(count)") : Copy.onboarding_picked("\(count)")
    }

    /// Віяло зменшується на нижчих телефонах, щоб текст вітання вміщався над кнопками; на великому шрифті — прокрутка.
    private func welcomeFan(_ height: CGFloat) -> CGFloat { min(396, max(180, height - 290)) }

    private func welcome(fan: CGFloat) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                BrandMark(size: 28)
                Text(Copy.brand_name).font(PoruchFont.ticket(22))
            }
            .padding(.horizontal, 20).padding(.top, Space.sm)
            .accessibilityElement(children: .combine)
            WelcomeFan(height: fan).padding(.horizontal, 12).padding(.top, 16)
            Text(Copy.onboarding_welcome_title).font(PoruchFont.ticket(40, .largeTitle)).kerning(-1)
                .accessibilityAddTraits(.isHeader)
                .padding(.horizontal, 20).padding(.top, 22)
            Text(Copy.onboarding_live_body).font(PoruchFont.lead).foregroundStyle(Palette.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, 20).padding(.top, 10)
        }
        .foregroundStyle(Palette.ink)
    }

    private var interestsStep: some View {
        question(Copy.onboarding_interests_title, Copy.onboarding_interests_hint) {
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                ForEach(onboardingGenres, id: \.0) { entry in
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
    private var hasArtists: Bool { model.root.popularArtists?.isEmpty != true }

    /// Раз на зміну міста, а не в кожному звертанні.
    @State private var districts: [District] = []

    private var followStep: some View {
        let followed = model.root.followedDistricts
        return question(Copy.onboarding_follow_title, Copy.onboarding_follow_hint) {
            VStack(alignment: .leading, spacing: Space.section) {
                if hasArtists {
                    VStack(alignment: .leading, spacing: Space.md) {
                        Text(Copy.onboarding_follow_artists).font(PoruchFont.ticket(24, .title3)).accessibilityAddTraits(.isHeader)
                        PopularArtistChips(picked: $artists, dates: false, limit: artistLimit, avatars: true)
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
                                FollowChip(name: district.shortName, on: on || places.contains(district.id),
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

    /// Район, який людина обрала на «Стежити»; перший за абеткою — лише якщо не обрала жодного.
    private var nearDistrict: District? {
        districts.first { places.contains($0.id) || model.root.followedDistricts.contains($0.id) } ?? districts.first
    }

    private var placesTitle: some View {
        Text(Copy.onboarding_follow_places).font(PoruchFont.ticket(24, .title3)).accessibilityAddTraits(.isHeader)
    }

    private var artistLimit: Int { short == true ? 6 : onboardingArtists }

    private var cityChip: some View {
        Chip(
            label: model.root.cityName, glyph: PoruchIcons.pin, trailingGlyph: PoruchIcons.chevronDown, selected: false
        ) { citySearch = true }
        .fixedSize()
    }

    private var steps: [OnboardingStep] {
        OnboardingFlow.shared.steps(purpose: purpose, canFollow: hasArtists || !districts.isEmpty, askPush: askPush)
    }

    private func slotEvening(_ slot: TimeSlot) -> Bool { slot == .weekdayEvening || slot == .weekendEvening }

    @ViewBuilder private func question<Content: View>(
        _ title: String, _ hint: String, @ViewBuilder content: () -> Content
    ) -> some View {
        VStack(alignment: .leading, spacing: 18) {
            VStack(alignment: .leading, spacing: 10) {
                Text(title).font(PoruchFont.ticket(46, .largeTitle)).kerning(-1.15).foregroundStyle(Palette.ink)
                    .accessibilityAddTraits(.isHeader)
                Text(hint).textFont(15, .medium).foregroundStyle(Palette.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            content()
        }
        .foregroundStyle(Palette.ink)
        .padding(.top, 22).padding(.bottom, Space.lg)
    }

    private func advance() {
        // «Далі» без вибору: лишається поточне місто, але вже обране, тож головна не питає про геолокацію.
        if step == .city, city.choice == nil, let current = model.state?.city {
            let kept = CityResult(name: current.name, latitude: current.latitude, longitude: current.longitude)
            city.city = kept
            city.choice = .kept
            model.app.chooseCity(city: kept, located: false)
        }
        model.app.onboardingStep(step: step, detail: stepDetail)
        if let index = steps.firstIndex(of: step), index + 1 < steps.count {
            go(steps[index + 1])
            return
        }
        finish()
    }

    private var stepDetail: String? { answers.detail(step: step) }

    /// Відповіді як є; що з них іде в інтереси, стеження й редактор, вирішує ядро.
    private var answers: OnboardingAnswers {
        let shown = steps.contains(.follow) && hasArtists ? min(model.root.popularArtists?.count ?? 0, artistLimit) : 0
        return OnboardingAnswers.companion.Initial.doCopy(
            purpose: purpose, interests: interests, times: times, crowd: crowd, templates: templates, seats: Int32(seats),
            addressHidden: addressHidden, approve: approve, often: often, organizer: organizer,
            artists: Array(artists.values), artistsShown: Int32(shown), districts: districts.filter { places.contains($0.id) },
            city: city.choice
        )
    }

    private func finish() { model.app.finishOnboarding(answers: answers) }

    // MARK: Місто

    private var cityStep: some View {
        VStack(spacing: 14) {
            CityCard(answer: city) { withMotion(Motion.ease(0.55)) { city.place = .pick } }
            if city.place == .pick {
                CityTiles(answer: $city, suggestions: model.root.citySuggestions, search: { model.app.searchCity(query: $0) },
                          choose: chooseCity)
                    .padding(.horizontal, 4)
                    .transition(.opacity.animation(reduceMotion ? nil : Motion.ease(0.35).delay(0.15)))
            }
        }
        .padding(.horizontal, -4).padding(.top, 16).padding(.bottom, Space.sm)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
    }

    private func locate() {
        guard city.place != .finding else { return }
        withMotion(Motion.ease(0.55)) {
            city.place = .finding
            city.notice = nil
        }
        finder.request()
        Task {
            let started = ContinuousClock.now
            for await settled in finder.$settled.values where settled { break }
            // Не менше ~800 мс: інакше «Шукаємо…» лише блимне.
            try? await Task.sleep(until: started + .milliseconds(reduceMotion ? 0 : 800), clock: .continuous)
            // Тим часом людина могла сама перейти до списку.
            guard city.place == .finding else { return }
            // «Поруч зі мною» — геокодер не назвав місто: на штампі це не місто.
            if let found = finder.city, found.name != Copy.nearby {
                chooseCity(found, .located)
            } else {
                withMotion(Motion.ease(0.55)) {
                    city.place = .pick
                    city.notice = finder.denied ? Copy.onboarding_city_denied : Copy.onboarding_city_failed
                }
            }
        }
    }

    private func chooseCity(_ found: CityResult, _ choice: CityChoice) {
        withMotion(Motion.ease(0.55)) {
            if choice == .located { city.place = .found }
            city.city = found
            city.choice = choice
            city.hop += 1
        }
        model.app.chooseCity(city: found, located: choice == .located)
    }

    private func label(_ template: MeetupTemplate) -> String {
        meetupTemplates.first { $0.template == template }?.label ?? categoryName(template.category)
    }

    private func replayPrint(after delay: Double) {
        printed = reduceMotion
        guard !reduceMotion else { return }
        Task {
            guard (try? await Task.sleep(for: .seconds(delay))) != nil else { return }
            printed = true
        }
    }

    // MARK: Ролі

    private var purposeStep: some View {
        question(Copy.onboarding_purpose_title, Copy.onboarding_purpose_hint) {
            VStack(spacing: 10) {
                ForEach(roles, id: \.purpose) { role in
                    RoleCard(category: role.category, glyph: role.glyph, title: role.title, hint: role.hint,
                             on: purpose == role.purpose) { choose(role.purpose) }
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityLabel(Copy.onboarding_purpose_title)
        }
    }

    private func choose(_ role: Purpose) {
        // Інша роль — інші відповіді: шаблони першого разу не переходять у «вже збираю».
        if role != purpose { templates = [] }
        purpose = role
        model.app.choosePurpose(purpose: role)
        Task {
            if !reduceMotion { guard (try? await Task.sleep(for: .milliseconds(380))) != nil else { return } }
            guard step == .purpose else { return }
            advance()
        }
    }

    private var kindStep: some View {
        let first = purpose == .firstMeetup
        return question(first ? Copy.onboarding_kind_first_title : Copy.onboarding_kind_host_title,
                        first ? Copy.onboarding_kind_first_hint : Copy.onboarding_kind_host_hint) {
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                ForEach(meetupTemplates, id: \.template) { entry in
                    GenreTile(category: entry.template.category, label: entry.label, on: templates.contains(entry.template)) {
                        templates = OnboardingFlow.shared.toggle(templates: templates, template: entry.template, purpose: purpose)
                    }
                }
            }
        }
    }

    private var smallStep: some View {
        let template = templates.first ?? .boardGames
        return question(Copy.onboarding_small_title, Copy.onboarding_small_hint) {
            FirstMeetTicket(template: template, label: label(template), seats: seats, hidden: addressHidden, approve: approve)
            HStack(spacing: 12) {
                Text(Copy.onboarding_small_seats).font(PoruchFont.ticket(22))
                Spacer(minLength: 0)
                HStack(spacing: 6) {
                    ForEach(OnboardingFlow.shared.FIRST_SEATS.map(\.intValue), id: \.self) { count in
                        let on = count == seats
                        Button { seats = count } label: {
                            Text("\(count)").font(PoruchFont.ticket(19)).foregroundStyle(on ? Palette.canvas : Palette.ink)
                                .frame(width: 48, height: 44)
                                .background(on ? Palette.ink : Palette.surface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                                .overlay { if !on { RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(Palette.hairline) } }
                        }
                        .buttonStyle(PressableStyle())
                        .accessibilityLabel(Copy.create_ticket_seats(count))
                        .accessibilityAddTraits(on ? [.isSelected] : [])
                    }
                }
            }
            .padding(.top, 2)
            VStack(spacing: 0) {
                LineToggle(title: Copy.onboarding_small_hidden, on: $addressHidden)
                LineToggle(title: Copy.onboarding_small_approve, on: $approve)
                Text(Copy.onboarding_small_cancel).textFont(14, .medium).foregroundStyle(Palette.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.top, 12)
                    .overlay(alignment: .top) { Rectangle().fill(Palette.hairline).frame(height: 1) }
            }
            .padding(.top, -10)
        }
    }

    private var oftenStep: some View {
        let category = templates.first?.category ?? .games
        let dates = SeriesDates.upcoming(Int(often.previewDates), every: Int(often.previewEveryDays))
        return question(Copy.onboarding_often_title, Copy.onboarding_often_hint) {
            PillPicker(options: [(Frequency.once, Copy.onboarding_often_once), (.monthly, Copy.onboarding_often_monthly),
                                 (.weekly, Copy.onboarding_often_weekly)], selection: $often)
            SeriesDates(category: category, dates: dates)
            VStack(spacing: 8) {
                if often.offersSeries {
                    ToolRow(glyph: PoruchIcons.calendar, text: Copy.onboarding_tool_series, tint: PanelTone.orange.fill)
                        .transition(.offset(y: -8).combined(with: .opacity))
                }
                ToolRow(glyph: PoruchIcons.queue, text: Copy.onboarding_tool_queue, tint: PanelTone.orange.fill)
                ToolRow(glyph: PoruchIcons.link, text: Copy.onboarding_tool_link, tint: PanelTone.orange.fill)
                ToolRow(glyph: PoruchIcons.chat, text: Copy.onboarding_tool_chat, tint: PanelTone.orange.fill)
            }
            .motion(.spring(duration: 0.4, bounce: 0.2), value: often)
        }
    }

    private var toolsStep: some View {
        let demo = organizerDemo
        return VStack(alignment: .leading, spacing: 16) {
            Text(Copy.onboarding_tools_title).font(PoruchFont.ticket(46, .largeTitle)).kerning(-1.15)
                .accessibilityAddTraits(.isHeader)
            PillPicker(options: [(OrganizerKind.venue, Copy.onboarding_who_venue), (.club, Copy.onboarding_who_club),
                                 (.artist, Copy.onboarding_who_artist)],
                       selection: Binding(get: { organizer }, set: { organizer = $0; replayPrint(after: 0.5) }))
            AnnouncePrint(category: demo.category, post: demo.post, title: demo.title, when: demo.when, place: demo.place, printed: printed)
                .onTapGesture { replayPrint(after: 0.5) }
            VStack(spacing: 8) {
                ForEach(demo.tools, id: \.text) { tool in
                    ToolRow(glyph: tool.glyph, text: tool.text, tint: PanelTone.violet.fill)
                }
            }
            Text(Copy.onboarding_tools_cabinet).textFont(14, .medium).foregroundStyle(Palette.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .foregroundStyle(Palette.ink)
        .padding(.top, 22).padding(.bottom, Space.lg)
    }

    private var organizerDemo: (category: EventCategory, post: String, title: String, when: String, place: String,
                                tools: [(glyph: PoruchGlyph, text: String)]) {
        let announce = (PoruchIcons.camera, Copy.onboarding_tool_announce)
        return switch organizer {
        case .venue: (.music, Copy.onboarding_demo_venue_post, Copy.onboarding_demo_venue_title, Copy.onboarding_demo_venue_when,
                      Copy.onboarding_demo_venue_place,
                      [announce, (PoruchIcons.home, Copy.onboarding_tool_scenes), (PoruchIcons.bell, Copy.onboarding_tool_venue_followers)])
        case .artist: (.art, Copy.onboarding_demo_artist_post, Copy.onboarding_demo_artist_title, Copy.onboarding_demo_artist_when,
                       Copy.onboarding_demo_artist_place,
                       [announce, (PoruchIcons.bell, Copy.onboarding_tool_artist_followers), (PoruchIcons.link, Copy.onboarding_tool_link)])
        default: (.games, Copy.onboarding_demo_club_post, Copy.onboarding_demo_club_title, Copy.onboarding_demo_club_when,
                  Copy.onboarding_demo_club_place,
                  [announce, (PoruchIcons.calendar, Copy.onboarding_tool_club_series), (PoruchIcons.queue, Copy.onboarding_tool_club_list)])
        }
    }

    private var pushStep: some View {
        let role = purpose ?? .find
        let text = switch role {
        case .find: Copy.onboarding_push_find
        case .organize: Copy.onboarding_push_organize
        default: Copy.onboarding_push_host
        }
        return VStack(alignment: .leading, spacing: 0) {
            Text(Copy.onboarding_push_title).font(PoruchFont.ticket(50, .largeTitle)).kerning(-1.25)
                .accessibilityAddTraits(.isHeader)
            Text(text).font(PoruchFont.ticket(19)).fixedSize(horizontal: false, vertical: true).padding(.top, 14)
            PushStack(notes: pushNotes(role)).padding(.horizontal, -4).padding(.top, 24)
        }
        .task { digest = try? await model.app.nextDigest() }
        .foregroundStyle(PanelTone.yellow.text)
        .padding(.horizontal, 20).padding(.top, 26)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(PanelTone.yellow.fill, in: RoundedRectangle(cornerRadius: Corner.panel, style: .continuous))
        .clipShape(RoundedRectangle(cornerRadius: Corner.panel, style: .continuous))
        .padding(.horizontal, -4).padding(.top, 16).padding(.bottom, Space.sm)
    }

    private func pushNotes(_ role: Purpose) -> [PushNote] {
        if role == .find {
            let artist = artists.values.first?.name ?? model.root.popularArtists?.first?.name
            let inCity = HomeLocation.companion.where(city: model.root.cityName)
            return (digest.map { [PushNote($0)] } ?? []) + [
                PushNote(category: .comedy, tag: Copy.onboarding_push_tag_soon, title: categoryName(.comedy), body: Copy.onboarding_push_soon),
                PushNote(category: .art, tag: Copy.onboarding_push_tag_change, title: Copy.onboarding_push_moved_title, body: Copy.onboarding_push_moved)
            ] + (artist.map { name in
                [PushNote(category: .music, tag: Copy.onboarding_push_tag_follow,
                          title: inCity.map { Copy.onboarding_push_artist(name, $0) } ?? Copy.onboarding_push_artist_near(name),
                          body: Copy.onboarding_push_artist_when)]
            } ?? []) + [
                PushNote(category: .social, tag: Copy.onboarding_push_tag_near, title: Copy.onboarding_push_near_title,
                         body: nearDistrict.map { Copy.onboarding_push_near_in($0.shortName) } ?? Copy.onboarding_push_near)
            ]
        }
        let (category, title): (EventCategory, String) = role == .organize
            ? (organizerDemo.category, organizerDemo.title)
            : ((templates.first ?? .boardGames).category, label(templates.first ?? .boardGames))
        return [
            PushNote(category: category, tag: Copy.onboarding_push_tag_join, title: title, body: Copy.onboarding_push_joined(Copy.onboarding_demo_name_joined)),
            PushNote(category: category, tag: Copy.onboarding_push_tag_request, title: title, body: Copy.onboarding_push_asks(Copy.onboarding_demo_name_asks)),
            PushNote(category: category, tag: Copy.onboarding_push_tag_chat, title: title,
                     body: Copy.onboarding_push_chat(Copy.onboarding_demo_name_chat, Copy.onboarding_demo_chat)),
            PushNote(category: category, tag: Copy.onboarding_push_tag_soon, title: title, body: Copy.onboarding_push_soon)
        ]
    }
}

private let roles: [(purpose: Purpose, category: EventCategory, glyph: PoruchGlyph, title: String, hint: String)] = [
    (.find, .music, PoruchIcons.pin, Copy.onboarding_purpose_find, Copy.onboarding_purpose_find_hint),
    (.firstMeetup, .social, PoruchIcons.plus, Copy.onboarding_purpose_first, Copy.onboarding_purpose_first_hint),
    (.host, .games, PoruchIcons.social, Copy.onboarding_purpose_host, Copy.onboarding_purpose_host_hint),
    (.organize, .conference, PoruchIcons.ticket, Copy.onboarding_purpose_organize, Copy.onboarding_purpose_organize_hint)
]

private let onboardingArtists = 8

/// Порядок превʼю (по два в рядок), лише для онбордингу.
// «Кіно» сховане, поки прапорець `cinema` вимкнений (1.5) — вибір нічого б не дав. Повернути з прапорцем.
private let onboardingGenres: [(EventCategory, String)] = [
    EventCategory.music, .art, .comedy, .games, .food, .outdoors, .sport, .social, .kids, .tours, .conference
].map { ($0, categoryName($0)) }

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
