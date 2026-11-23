import SwiftUI
import Shared

struct HomePeopleSection: View {
    let view: HomeScreenState
    let open: (String, String) -> Void
    let showPeople: () -> Void
    let createEvent: (String) -> Void
    let openProfile: () -> Void
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    /// На accessibility-розмірах рейка стає стовпцем: у 176 pt назви рвались посеред слова.
    @Environment(\.dynamicTypeSize) private var typeSize
    var compact = false

    var body: some View {
        if compact { rows } else { rail }
    }

    private var rows: some View {
        let entries: [(event: Event, from: String, reason: String)] =
            view.people.map { ($0.event, "home_people", Copy.from_people) }
            + view.company.map { ($0.event, "home_company", Copy.company_reason(Int($0.count))) }
        return VStack(alignment: .leading, spacing: Space.md) {
            if !entries.isEmpty {
                GroupedRows {
                    ForEach(entries.indices, id: \.self) { position in
                        let entry = entries[position]
                        if position > 0 { Divider().overlay(Palette.hairline).padding(.leading, resultRowInset) }
                        EventResultRow(event: entry.event, waitlisted: view.isWaitlisted(entry.event), reason: entry.reason) {
                            open(entry.event.id, entry.from)
                        }
                        .morphSource("\(entry.from)/\(entry.event.id)")
                    }
                }
            }
            createCard(vertical: false)
        }.padding(.horizontal, Space.page)
    }

    private var rail: some View {
        VStack(alignment: .leading, spacing: Space.md) {
            SectionHeader(
                title: Copy.home_with_whom, actionLabel: view.openRooms > 0 ? Copy.home_all_count("\(view.openRooms)") : nil,
                action: view.openRooms > 0 ? showPeople : nil
            ).padding(.horizontal, Space.page)
            if !view.people.isEmpty || !view.company.isEmpty {
                if typeSize.isAccessibilitySize {
                    VStack(spacing: Space.md) { cards(width: nil) }.padding(.horizontal, Space.page)
                } else {
                    ScrollView(.horizontal, showsIndicators: false) {
                        // fixedSize + maxHeight .infinity: квитки за найвищим, корінці на одній лінії.
                        HStack(alignment: .top, spacing: Space.md) { cards(width: peopleCardWidth) }
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .morphScrollable()
                    .railContentPadding(spread: 0)
                    .zIndex(1)
                }
            }
            if view.people.isEmpty && view.company.isEmpty || !view.signedIn {
                VStack(alignment: .leading, spacing: Space.xs) {
                    if view.people.isEmpty && view.company.isEmpty { createCard(vertical: false) }
                    if !view.signedIn { guestLoginRow }
                }.padding(.horizontal, Space.page)
            }
        }
    }

    @ViewBuilder private func cards(width: CGFloat?) -> some View {
        ForEach(view.people, id: \.event.id) { entry in
            let id = entry.event.id
            PosterCard(
                entry: entry, saved: view.isSaved(entry.event), waitlisted: view.isWaitlisted(entry.event),
                showsOrigin: false, printedOnly: true, morph: "home_people", onSave: { model.app.toggleSaved(id: id) }
            ) { open(id, "home_people") }
            .frame(width: width).frame(maxHeight: .infinity)
        }
        ForEach(view.company, id: \.event.id) { entry in
            let id = entry.event.id
            PosterCard(
                entry: FeedEntry(event: entry.event, source: .city, followName: nil),
                saved: view.isSaved(entry.event), waitlisted: view.isWaitlisted(entry.event),
                because: Copy.company_reason(Int(entry.count)), printedOnly: true, morph: "home_company",
                onSave: { model.app.toggleSaved(id: id) }
            ) { open(id, "home_company") }
            .frame(width: width).frame(maxHeight: .infinity)
        }
        createCard(vertical: width != nil).frame(width: width).frame(maxHeight: .infinity)
    }

    private func createCard(vertical: Bool) -> some View {
        CreateEventCard(
            title: Copy.home_create_title, subtitle: Copy.home_create_subtitle, vertical: vertical,
            action: { createEvent("home_top") }
        )
    }

    private var guestLoginRow: some View {
        Button(action: openProfile) {
            HStack(spacing: Space.sm) {
                PoruchIcon(glyph: PoruchIcons.lock, size: 16)
                Text(Copy.guest_home_slim).font(PoruchFont.label)
                Spacer(minLength: Space.sm)
                PoruchIcon(glyph: PoruchIcons.chevronRight, size: 15)
            }
            .foregroundStyle(Palette.inkSecondary)
            .padding(.horizontal, Space.xs).frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(pressedScale: 1))
        .accessibilityLabel(Copy.guest_home_slim)
    }
}

struct HomeCityFeed: View {
    let view: HomeScreenState
    @Binding var feedLimit: Int
    let open: (String, String) -> Void
    let showCity: () -> Void
    let openMap: () -> Void
    /// Ряд чипів за верхом, а сітка ще на екрані: `HomeView` показує його закріпленим угорі.
    @Binding var chipsPinned: Bool
    let selectChip: (FeedFilter) -> Void
    var afterHeroes: AnyView? = nil
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    /// На accessibility-розмірах сітка в одну колонку: у дві назви рвались посеред слова.
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var narrow = false

    var body: some View {
        if !view.feed.isEmpty {
            let picks = Array(view.feed.prefix(homeHeroCount))
            // Сітку вже звузив презентер обраним чипом.
            let shown = Array(view.feed.dropFirst(homeHeroCount))
            VStack(alignment: .leading, spacing: Space.md) {
                if view.offline { OfflineNote().padding(.horizontal, Space.page) }
                SectionHeader(
                    title: Copy.home_in_city, actionLabel: view.totalFound > 0 ? Copy.home_all_count("\(view.totalFound)") : nil,
                    action: view.totalFound > 0 ? showCity : nil
                ).padding(.horizontal, Space.page)
                heroPager(picks)
                if let afterHeroes { afterHeroes.padding(.top, Space.lg).padding(.bottom, Space.sm) }
                // Один блок: поки він під верхом екрана, ряд чипів закріплений угорі.
                VStack(alignment: .leading, spacing: Space.md) {
                    if !view.chips.isEmpty {
                        FeedChipsRow(chips: view.chips, selected: view.feedFilter, select: selectChip)
                            .opacity(chipsPinned ? 0 : 1).accessibilityHidden(chipsPinned)
                    }
                    if !shown.isEmpty {
                        let visible = Array(shown.prefix(feedLimit))
                        LazyVStack(spacing: Space.xl) {
                            // Ряд за першою подією, а не за номером: після «Зберегти» чи чипа ряди не перебудовуються з нуля.
                            let columns = typeSize.isAccessibilitySize ? 1 : 2
                            let rows = stride(from: 0, to: visible.count, by: columns).map { Array(visible[$0..<min($0 + columns, visible.count)]) }
                            ForEach(rows, id: \.[0].event.id) { pair in
                                HStack(alignment: .top, spacing: Space.md) {
                                    cityPoster(pair[0])
                                    if pair.count > 1 { cityPoster(pair[1]) } else if columns > 1 { Color.clear }
                                }
                                .fixedSize(horizontal: false, vertical: true)
                            }
                        }
                        .padding(.horizontal, Space.page).padding(.top, Space.md)
                        if shown.count > feedLimit {
                            SecondaryButton(title: Copy.show_more) { feedLimit += Int(HomeRules.shared.FEED_PAGE) }
                                .padding(.horizontal, Space.page)
                        }
                    }
                }
                .id(homeFeedChips)
                .onGeometryChange(for: Bool.self) { proxy in
                    let frame = proxy.frame(in: .scrollView)
                    return !view.chips.isEmpty && frame.minY < 0 && frame.maxY > 160
                } action: { chipsPinned = $0 }
            }
        } else if view.loading {
            PoruchLoader().frame(maxWidth: .infinity).padding(.vertical, Space.section)
        } else if view.offline {
            OfflineState(message: Copy.offline_home_hint)
        } else if view.isEmpty {
            EmptyState(
                glyph: PoruchIcons.compass, title: Copy.nothing_here,
                message: Copy.nothing_here_hint,
                actionLabel: Copy.find_on_map, action: openMap
            )
        }
    }

    private func cityPoster(_ entry: FeedEntry) -> some View {
        PosterCard(
            entry: entry, saved: view.isSaved(entry.event), waitlisted: view.isWaitlisted(entry.event),
            morph: "home_poster", onSave: { model.app.toggleSaved(id: entry.event.id) }
        ) {
            open(entry.event.id, "home_poster")
        }
        .frame(maxHeight: .infinity)
    }

    private func heroPager(_ picks: [FeedEntry]) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: Space.md) {
                ForEach(picks, id: \.event.id) { entry in
                    EventHeroCard(
                        event: entry.event, eyebrow: lane(entry), titleLines: narrow ? 3 : 2,
                        saved: view.isSaved(entry.event), onSave: { model.app.toggleSaved(id: entry.event.id) }
                    ) { open(entry.event.id, "home_hero") }
                    .morphSource("home_hero/\(entry.event.id)")
                    .containerRelativeFrame(.horizontal) { width, _ in picks.count > 1 ? width * 0.86 : width - 2 * Space.page }
                    .frame(maxHeight: .infinity)
                }
            }
            .fixedSize(horizontal: false, vertical: true)
            .scrollTargetLayout()
        }
        .scrollTargetBehavior(.viewAligned)
        .onGeometryChange(for: Bool.self) { $0.size.width <= 375 } action: { narrow = $0 }
        .railContentPadding(spread: 0)
        .morphScrollable()
        .zIndex(1)
    }
}

let homeFeedChips = "home-feed-chips"

struct FeedChipsRow: View {
    let chips: [FeedFilter]
    let selected: FeedFilter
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
    case .free: Copy.listing_free
    case .category: chip.category.map(categoryName) ?? Copy.feed_all
    default: Copy.feed_all
    }
}

private func lane(_ entry: FeedEntry) -> String? {
    switch entry.source {
    case .forYou: Copy.picked_for_you
    case .following: entry.followName.map { Copy.follow_via($0) } ?? Copy.following
    default: nil
    }
}

private let peopleCardWidth: CGFloat = 176

private struct PosterCard: View {
    let entry: FeedEntry
    let saved: Bool
    let waitlisted: Bool
    var showsOrigin = true
    var because: String? = nil
    var printedOnly = false
    var morph: String? = nil
    let onSave: () -> Void
    let open: () -> Void

    private var event: Event { entry.event }
    private var printed: Bool { printedOnly || !event.hasCover }

    private var price: String? {
        if let room = event.gathering { return gatheringPrice(room) }
        guard let listing = event.listing,
              listing.isFree?.boolValue == true || listing.priceMin != nil else { return nil }
        return listingPrice(listing)
    }

    private var state: (String, BadgeTone, PoruchGlyph?)? {
        if event.isCancelled { return (Copy.cancelled_short, .danger, nil) }
        return event.gathering == nil ? nil : eventState(event, waitlisted: waitlisted)
    }

    /// Афіша завжди підписана джерелом.
    private var note: (String, Color)? {
        guard let listing = event.listing else { return nil }
        if listing.isWithdrawn, let stamp = listingStamp(listing) { return (stamp.0, Palette.inkTertiary) }
        return (Copy.listing_badge(listing.sellerNames), Palette.inkTertiary)
    }

    @Environment(\.dynamicTypeSize) private var typeSize
    /// На accessibility-розмірах квиток на всю ширину, корінець знизу: у 176 pt назва рвалась посеред слова.
    private var wide: Bool { typeSize.isAccessibilitySize }

    private var titleLines: Int? { wide ? nil : printedOnly ? 3 : printed ? 4 : 2 }

    @ViewBuilder private func stampView(onFill: Bool) -> some View {
        if let state { TicketStamp(text: state.0, tone: state.1, glyph: state.2, onFill: onFill) }
    }

    private var reason: (String, PoruchGlyph)? {
        if let because { return (because, PoruchIcons.social) }
        if entry.source == .following { return (entry.followName ?? Copy.following, PoruchIcons.bell) }
        if let label = lane(entry) { return (label, PoruchIcons.sparkle) }
        if showsOrigin, event.gathering != nil { return (Copy.from_people, PoruchIcons.social) }
        return nil
    }

    var body: some View {
        Button(action: open) {
            // 64: жанр над часом — два рядки, у 52 вони впирались у перфорацію.
            Ticket(vertical: true, stubColor: ticketStub(event), stubLength: 64) {
                VStack(alignment: .leading, spacing: 0) {
                    if !printed {
                        // layoutPriority: у ряду однакової висоти фото бере свої 4:5 першим, запас іде полю під назвою.
                        Group {
                            if wide { Color.clear.frame(maxWidth: .infinity).frame(height: 180) }
                            else { Color.clear.aspectRatio(4.0 / 5.0, contentMode: .fit) }
                        }
                            .overlay { EventArt(event: event, maxDimension: 420, glyphSize: 130) }
                            .clipped()
                            .layoutPriority(1)
                            .overlay(alignment: .topLeading) {
                                // Поле праворуч — під «Зберегти»: довгий штамп стискається, а не лягає на кнопку.
                                stampView(onFill: true).padding(Space.sm).padding(.trailing, 40)
                            }
                            .overlay(alignment: .topTrailing) { SaveButton(saved: saved, action: onSave).padding(Space.xs) }
                            .overlay(alignment: .bottomLeading) {
                                if let price { StatusBadge(text: price, onPhoto: true).padding(Space.sm) }
                            }
                    } else {
                        HStack(alignment: .top) {
                            stampView(onFill: false).padding(.top, Space.xs)
                            Spacer(minLength: Space.xs)
                            SaveButton(saved: saved, action: onSave)
                        }
                        .padding([.top, .horizontal], Space.sm)
                    }
                    VStack(alignment: .leading, spacing: Space.xs) {
                        Text(event.cardTitle)
                            .font(printed ? PoruchFont.brandTitle2 : PoruchFont.brandTitle3).foregroundStyle(Palette.ink)
                            .multilineTextAlignment(.leading)
                            .lineLimit(titleLines)
                        HostLine(event: event)
                        Spacer(minLength: Space.sm)
                        if let reason { ReasonLine(text: reason.0, glyph: reason.1) }
                        EventDescriptor(event: event, placeFirst: true)
                        if printed, let price {
                            Text(price).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).lineLimit(1)
                        }
                        if let series = seriesNote(event) {
                            Text(series).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).lineLimit(1)
                        }
                        if let note { Text(note.0).font(PoruchFont.overline).foregroundStyle(note.1).lineLimit(1) }
                    }
                    .padding(.horizontal, Space.md).padding(.top, Space.md).padding(.bottom, Space.lg)
                    .frame(maxHeight: .infinity, alignment: .top)
                }
            } stub: {
                StubTime(event: event, row: true)
            }
            .morphSource(morph.map { "\($0)/\(event.id)" })
        }
        .buttonStyle(PressableStyle())
        .ticketAccessibility(event, state: [state?.0, reason?.0, price, note?.0].compactMap { $0 }.joined(separator: ", "), saved: saved, onSave: onSave)
    }
}
