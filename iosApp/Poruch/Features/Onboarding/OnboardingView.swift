import SwiftUI
import Shared

/// Відповіді пишуться в стор усі разом наприкінці (артисти й райони — підписками там же); потік завершує стор.
/// Дорога після «Що вас сюди привело?» — з ядра (`OnboardingFlow.steps`), роль пишеться одразу на дотик.
struct OnboardingView: View {
    @EnvironmentObject var model: AppModel
    @State private var step = OnboardingStep.welcome
    /// Локально, а не зі стану: дорога має змінитись у той самий кадр, що й дотик.
    @State private var purpose: Purpose?
    @State private var askPush = false
    @State private var templates: [MeetupTemplate] = []
    @State private var seats = Int(OnboardingFlow.shared.FIRST_DEFAULT_SEATS)
    @State private var addressHidden = true
    @State private var approve = false
    @State private var often = Frequency.weekly
    @State private var organizer = OrganizerKind.club
    @State private var printed = false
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
                        case .purpose: purposeStep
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
            bottomBar.padding(.horizontal, Space.page).padding(.bottom, Space.sm)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .onGeometryChange(for: Bool.self) { $0.size.height <= 700 } action: { if short == nil { short = $0 } }
        .background(Palette.canvas.ignoresSafeArea())
        // Геолокацію питаємо після «Готово», тож артисти — по країні.
        .task {
            model.app.loadPopularArtists(everywhere: true)
            askPush = await NotificationPermission.askable()
        }
        .sheet(isPresented: $citySearch) { CitySearchView().presentationDetents([.medium, .large]) }
        .onChange(of: model.state?.city.name) { _, _ in places = [] }
        .onAppear {
            guard let taste = model.state?.taste else { return }
            // ponytail: «Кіно» сховане з вибору, поки вимкнений прапорець `cinema`, тож і зі збереженого смаку його знімаємо —
            // інакше його не прибрати. Повернути разом з плиткою.
            interests = taste.interests.filter { $0 != .cinema }
            times = taste.times
            crowd = taste.crowd
            purpose = taste.purpose
            if purpose != nil || !interests.isEmpty || !times.isEmpty || crowd != .any { step = .purpose }
        }
    }

    private func go(_ next: OnboardingStep) {
        forward = (steps.firstIndex(of: next) ?? 0) > (steps.firstIndex(of: step) ?? 0)
        if next == .tools { replayPrint(after: 0.7) }
        withAnimation(reduceMotion ? nil : .timingCurve(0.32, 0.72, 0, 1, duration: 0.45)) { step = next }
    }

    private var topRow: some View {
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

    @ViewBuilder private var bottomBar: some View {
        if step == .purpose {
            EmptyView()
        } else if step == .push {
            VStack(spacing: 6) {
                InkButton(title: Copy.onboarding_push_enable, wide: true) {
                    NotificationPermission.request { granted in
                        if granted { PushDelegate.registerIfAllowed() }
                        model.app.onboardingStep(step: .push, detail: granted ? "on" : "off")
                        finish()
                    }
                }
                Button(Copy.onboarding_push_later) {
                    model.app.onboardingStep(step: .push, detail: "later")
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
                InkButton(title: actionLabel, wide: true) { advance() }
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
        default: []
        }
    }

    private var pickedText: String {
        let count = pickedColors.count
        guard count > 0 else { return "" }
        if step == .kind, purpose == .firstMeetup, let template = templates.first { return label(template) }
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

    private var placesTitle: some View {
        Text(Copy.onboarding_follow_places).font(PoruchFont.ticket(24, .title3)).accessibilityAddTraits(.isHeader)
    }

    private var artistLimit: Int { short == true ? 6 : onboardingArtists }

    private var cityChip: some View {
        Chip(
            label: model.state?.city.name ?? "", glyph: PoruchIcons.pin, trailingGlyph: PoruchIcons.chevronDown, selected: false
        ) { citySearch = true }
        .fixedSize()
    }

    private var steps: [OnboardingStep] {
        OnboardingFlow.shared.steps(purpose: purpose, canFollow: hasArtists || !districts.isEmpty, askPush: askPush)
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
        model.app.onboardingStep(step: step, detail: stepDetail)
        if let index = steps.firstIndex(of: step), index + 1 < steps.count {
            go(steps[index + 1])
            return
        }
        finish()
    }

    /// Грубий вибір для аналітики, ніяких текстів.
    private var stepDetail: String? {
        switch step {
        case .kind: templates.isEmpty ? nil : templates.map(\.key).joined(separator: ",")
        case .startSmall: "\(seats)"
        case .often: often.key
        case .tools: organizer.key
        default: nil
        }
    }

    private func finish() {
        let role = purpose ?? .find
        if role == .find {
            if steps.contains(.follow) && hasArtists {
                model.app.followArtists(picked: Array(artists.values), from: "onboarding")
                let shown = min(model.state?.popularArtists?.count ?? 0, artistLimit)
                model.app.radarPickerClosed(shown: Int32(shown), picked: Int32(artists.count), from: "onboarding")
            }
            // `toggleDistrictZone` — перемикач: уже обрані з профілю в `places` не потрапляють, тож лишаються.
            for district in districts where places.contains(district.id) {
                model.app.toggleDistrictZone(district: district, from: "onboarding")
            }
        }
        let first = role == .firstMeetup
        let made = OnboardingFlow.shared.interestsOf(templates: templates).filter { !interests.contains($0) }
        let start = role.endsInCreate ? CreateStart(
            template: templates.first, seats: first ? KotlinInt(int: Int32(seats)) : nil,
            addressHidden: first && addressHidden, approvalRequired: first && approve
        ) : nil
        model.app.finishOnboarding(interests: interests + made, times: times, crowd: crowd, start: start)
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
                        if first { templates = templates == [entry.template] ? [] : [entry.template] } else { templates = templates.toggling(entry.template) }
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
                Text(Copy.onboarding_small_cancel).font(.system(size: 14, weight: .medium)).foregroundStyle(Palette.inkSecondary)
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
        let dates = switch often {
        case .weekly: SeriesDates.upcoming(12, every: 7)
        case .monthly: SeriesDates.upcoming(3, every: 28)
        default: SeriesDates.upcoming(1, every: 7)
        }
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
            Text(Copy.onboarding_tools_cabinet).font(.system(size: 14, weight: .medium)).foregroundStyle(Palette.inkSecondary)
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
        .foregroundStyle(PanelTone.yellow.text)
        .padding(.horizontal, 20).padding(.top, 26)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(PanelTone.yellow.fill, in: RoundedRectangle(cornerRadius: 28, style: .continuous))
        .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
        .padding(.horizontal, -4).padding(.top, 16).padding(.bottom, Space.sm)
    }

    private func pushNotes(_ role: Purpose) -> [PushNote] {
        if role == .find {
            let artist = artists.values.first?.name ?? model.state?.popularArtists?.first?.name
            return [
                PushNote(category: .comedy, tag: Copy.onboarding_push_tag_soon, title: categoryName(.comedy), body: Copy.onboarding_push_soon),
                PushNote(category: .art, tag: Copy.onboarding_push_tag_change, title: Copy.onboarding_push_moved_title, body: Copy.onboarding_push_moved)
            ] + (artist.map { [PushNote(category: .music, tag: Copy.onboarding_push_tag_follow, title: Copy.onboarding_push_artist($0),
                                        body: Copy.onboarding_push_artist_when)] } ?? []) + [
                PushNote(category: .social, tag: Copy.onboarding_push_tag_near, title: Copy.onboarding_push_near_title, body: Copy.onboarding_push_near)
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
// ponytail: «Кіно» сховане, поки прапорець `cinema` вимкнений (1.5) — вибір нічого б не дав. Повернути з прапорцем.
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
