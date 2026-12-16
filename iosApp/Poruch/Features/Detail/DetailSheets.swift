import SwiftUI
import PhotosUI
import EventKit
import Shared

struct ShareText: Identifiable {
    let text: String
    var id: String { text }
}

struct ShareItems: Identifiable {
    let id = UUID()
    let items: [Any]
}

/// Threads із системного меню бере лише медіа, тож текст — у буфер. Ставлять [event] — меню відкривається, щойно файли доїхали.
private struct ThreadsShare: ViewModifier {
    @Binding var event: Event?
    @Environment(\.appModel) private var model
    @State private var share: ShareItems?
    @State private var folder: URL?
    @State private var copied = false

    func body(content: Content) -> some View {
        content
            .task(id: event?.id) {
                guard let model, let picked = event else { return }
                // nil — деталі не доїхали; збій уже каже банер.
                guard let full = await model.withMedia(picked) else { event = nil; return }
                let text = model.app.threadsPost(event: full)
                UIPasteboard.general.string = text
                copied = true
                let files = FileManager.default.temporaryDirectory.appendingPathComponent("threads-\(UUID().uuidString)", isDirectory: true)
                let downloaded = await SystemActions.download(full.media.isEmpty ? full.imageUrl.map { [$0] } ?? [] : full.media.map(\.url), into: files)
                guard !Task.isCancelled else { try? FileManager.default.removeItem(at: files); return }
                folder = files
                share = ShareItems(items: [text] + downloaded)
                event = nil
            }
            .sheet(item: $share, onDismiss: {
                if let folder { try? FileManager.default.removeItem(at: folder) }
                folder = nil
            }) { ActivitySheet(items: $0.items).presentationDetents([.medium, .large]) }
            .notice(copied ? Notice(text: Copy.threads_copied, isError: false) : nil) { copied = false }
    }
}

extension View {
    func threadsShare(_ event: Binding<Event?>) -> some View { modifier(ThreadsShare(event: event)) }
}

/// `AGE_REQUIRED`: подія просить дату народження (її ніхто не бачить); після неї [onSaved] повторює перервану дію.
struct AgeDateSheet: View {
    let onSaved: () -> Void
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var date: Date?
    private let latest = Calendar.current.date(byAdding: .year, value: -Int(SafetyRules.shared.MIN_SIGNUP_AGE), to: Date()) ?? Date()
    private let earliest = Calendar.current.date(byAdding: .year, value: -100, to: Date()) ?? Date.distantPast

    var body: some View {
        let mutating = model.state?.mutating == true
        ScrollView {
            VStack(alignment: .leading, spacing: Space.lg) {
                Text(Copy.age_date_title).font(PoruchFont.brandTitle1).kerning(-0.4).foregroundStyle(Palette.ink)
                Text(Copy.age_date_body).font(PoruchFont.bodyText).foregroundStyle(Palette.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                VStack(alignment: .leading, spacing: Space.sm) {
                    Text(Copy.birth_date.uppercased()).font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                    BirthDateField(date: $date, range: earliest...latest)
                }
                PrimaryButton(title: Copy.age_date_continue, loading: mutating, enabled: date != nil && !mutating) {
                    if let date { model.app.declareBirthDate(birthDate: isoDay(date)) }
                }
                SecondaryButton(title: Copy.cancel, enabled: !mutating) { dismiss() }.frame(maxWidth: .infinity)
            }
            .padding(Space.page).padding(.top, Space.sm)
        }
        .background(Palette.canvas)
        .presentationDetents([.large])
        // Банер кореня лишається під шторкою, тож відмову показуємо тут.
        .notice(model.state?.notice?.presented) { model.app.clearNotice() }
        .onChange(of: model.state?.library.account.birthDate) { _, saved in
            guard saved != nil else { return }
            dismiss()
            onSaved()
        }
    }
}

/// `ShareLink` — лише кнопка; тут аркуш відкриваємо програмно.
struct ActivitySheet: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}

struct CompanionSheet: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    private let title: String
    private let parentId: String
    private let timeZone: String
    /// Збір, час якого міняємо: тоді шторка — лише час.
    private let moving: String?
    private let times: [String]
    @State private var at: Int
    @State private var note = ""
    @State private var capacity = Int(CompanionRules.shared.DEFAULT_CAPACITY)

    init(event: Event) {
        title = event.displayTitle; parentId = event.id; timeZone = event.timeZone; moving = nil
        let now = nowInstant()
        let times = CompanionRules.shared.meetTimes(startsAt: event.startsAt, now: now)
        let fallback = CompanionRules.shared.defaultMeetAt(startsAt: event.startsAt, now: now)
        self.times = times
        _at = State(initialValue: fallback.flatMap { times.firstIndex(of: $0) } ?? 0)
    }

    init(moving companion: Event, parent: CompanionParent, startsAt: String, to target: String) {
        title = TitleRules.shared.display(title: parent.title); parentId = parent.id; timeZone = companion.timeZone
        moving = companion.id
        let times = CompanionRules.shared.meetTimes(startsAt: startsAt, now: nowInstant())
        self.times = times
        let wanted = parseEventDate(target)
        _at = State(initialValue: times.firstIndex { parseEventDate($0) == wanted } ?? max(times.count - 3, 0))
    }

    private var mutating: Bool { model.state?.mutating == true }
    private var meetAt: String? { times.indices.contains(at) ? times[at] : nil }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.lg) {
                Text(moving == nil ? Copy.companion_seek : Copy.meet_sheet_title).font(PoruchFont.brandTitle2).kerning(-0.2).foregroundStyle(Palette.ink)
                Text(title).font(PoruchFont.brandTitle3).kerning(-0.1).foregroundStyle(Palette.inkSecondary).lineLimit(2)
                Text(moving == nil ? Copy.companion_sheet_body : Copy.meet_sheet_body)
                    .font(PoruchFont.bodyText).foregroundStyle(Palette.inkSecondary)
                if let meetAt {
                    let lead = (times.count - 1 - at) * Int(CompanionRules.shared.STEP_MINUTES)
                    stepper(Copy.companion_meet_time, value: sessionLabel(EventSession(id: parentId, startsAt: meetAt, timeZone: timeZone, cancelled: false)).hour,
                            caption: lead == 0 ? Copy.companion_at_start : Copy.companion_lead("\(leadWords(lead))"),
                            minus: (Copy.companion_earlier, at > 0, { at -= 1 }), plus: (Copy.companion_later, at < times.count - 1, { at += 1 }))
                }
                if let moving {
                    PrimaryButton(title: Copy.meet_sheet_save, loading: mutating, enabled: meetAt != nil && !mutating) {
                        guard let meetAt else { return }
                        model.app.moveCompanion(id: moving, meetAt: meetAt)
                        dismiss()
                    }
                } else {
                    LabelledField(label: Copy.companion_meet_note, text: $note, placeholder: Copy.companion_meet_note_hint)
                        .onChange(of: note) { _, value in
                            let limit = Int(CompanionRules.shared.NOTE_MAX)
                            if value.count > limit { note = String(value.prefix(limit)) }
                        }
                    stepper(Copy.companion_capacity, value: "\(capacity)", caption: nil,
                            minus: (Copy.companion_fewer, capacity > Int(CompanionRules.shared.MIN_CAPACITY), { capacity -= 1 }),
                            plus: (Copy.companion_more, capacity < Int(CompanionRules.shared.MAX_CAPACITY), { capacity += 1 }))
                    PrimaryButton(title: Copy.companion_create, glyph: PoruchIcons.share, loading: mutating,
                                  enabled: meetAt != nil && !mutating) {
                        guard let meetAt else { return }
                        model.app.createCompanion(parentId: parentId, meetAt: meetAt, note: note, capacity: Int32(capacity))
                        dismiss()
                    }
                }
            }
            .padding(Space.page)
        }
        .background(Palette.canvas)
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    private func leadWords(_ minutes: Int) -> String {
        let hours = minutes / 60, rest = minutes % 60
        if hours == 0 { return Copy.duration_minutes("\(rest)") }
        return rest == 0 ? Copy.duration_hours("\(hours)") : Copy.duration_hours("\(hours)") + " " + Copy.duration_minutes("\(rest)")
    }

    /// Підписи кнопок «−» і «+» — для VoiceOver.
    private func stepper(_ label: String, value: String, caption: String?,
                         minus: (String, Bool, () -> Void), plus: (String, Bool, () -> Void)) -> some View {
        HStack(spacing: Space.md) {
            VStack(alignment: .leading, spacing: 2) {
                Text(label.uppercased()).font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                Text(value).font(PoruchFont.title2).foregroundStyle(Palette.ink).monospacedDigit()
                if let caption { Text(caption).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary) }
            }
            Spacer(minLength: 0)
            ForEach([(minus, PoruchIcons.minus), (plus, PoruchIcons.plus)], id: \.0.0) { step, glyph in
                Button(action: step.2) {
                    PoruchIcon(glyph: glyph, size: 19)
                        .foregroundStyle(step.1 ? Palette.ink : Palette.inkTertiary)
                        .frame(width: 44, height: 44).background(Palette.surfaceMuted, in: Circle())
                }
                .buttonStyle(PressableStyle()).disabled(!step.1).accessibilityLabel(step.0)
            }
        }
        .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
        .cardSurface()
    }
}

/// Сторінка джерела афіші. Лише https: інші схеми з чужого рядка не мають ставати посиланням.
func sourceURL(_ event: Event) -> URL? {
    guard let raw = event.listing?.canonicalUrl, let url = URL(string: raw), url.scheme == "https" else { return nil }
    return url
}

/// Опис події: веб-адреси й `@нік` (Instagram) клікабельні. Правило спільне з Android — `DescriptionLinks`.
struct DescriptionText: View {
    let text: String

    var body: some View {
        Text(linked).font(PoruchFont.lead).foregroundStyle(Palette.inkSecondary).lineSpacing(5).tint(Palette.brand)
    }

    private var linked: AttributedString {
        DescriptionLinks.shared.parts(text: text).reduce(into: AttributedString()) { out, part in
            var piece = AttributedString(part.text)
            if let raw = part.url, let url = URL(string: raw) {
                piece.link = url
                piece.underlineStyle = .single
                piece.foregroundColor = Palette.brand
            }
            out.append(piece)
        }
    }
}

/// `sheet(item:)` потребує identity, а в `EKEventStore` її нема.
struct CalendarSession: Identifiable {
    let store: EKEventStore
    var id: ObjectIdentifier { ObjectIdentifier(store) }
}

struct ScrimGlyph: View {
    let glyph: PoruchGlyph
    var body: some View {
        // Гліф завжди темний: коло біле на будь-якому фото, а `Palette.ink` у темній темі майже білий.
        PoruchIcon(glyph: glyph, size: 19).foregroundStyle(Color(light: 0x1D1D1F, dark: 0x1D1D1F))
            .frame(width: 40, height: 40).background(.white.opacity(0.92), in: Circle())
            .overlay(Circle().strokeBorder(.black.opacity(0.06), lineWidth: 1))
    }
}

struct ScrimButton: View {
    let glyph: PoruchGlyph
    let label: String
    let action: () -> Void
    var body: some View {
        Button(action: action) { ScrimGlyph(glyph: glyph).tapTarget() }
            .buttonStyle(.plain)
            .accessibilityLabel(label)
    }
}

enum ReportTarget: String, Identifiable {
    case event, organizer, message, person
    var id: String { rawValue }
    var title: String {
        switch self {
        case .event: Copy.report_event_title
        case .organizer: Copy.report_user_title
        case .message: Copy.chat_report_title
        case .person: Copy.report_person_title
        }
    }
}

struct RateEventSection: View {
    let event: Event
    let mine: EventRating?
    @State private var open = false
    var body: some View {
        VStack(alignment: .leading, spacing: Space.md) {
            SectionHeader(title: Copy.rate_title)
            if let mine {
                SecondaryButton(title: Copy.my_score_change("\(mine.score)")) { open = true }
            } else {
                PrimaryButton(title: Copy.rate_action) { open = true }
            }
        }
        .sheet(isPresented: $open) { RateSheet(event: event, mine: mine) }
    }
}

struct RateSheet: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    let event: Event
    let mine: EventRating?
    @State private var score: Int
    @State private var tags: Set<String>
    @State private var comment: String
    /// Nil — не чіпали: значення дає стан підписок.
    @State private var follow: Bool?

    init(event: Event, mine: EventRating?) {
        self.event = event; self.mine = mine
        _score = State(initialValue: mine.map { Int($0.score) } ?? 0)
        _tags = State(initialValue: Set((mine?.tags ?? []).map(\.key)))
        _comment = State(initialValue: mine?.comment ?? "")
    }

    private var mutating: Bool { model.state?.mutating == true }
    private var offered: [RatingTag] { RatingRules.shared.tagsFor(category: event.category) }
    private var organizerId: String? { event.organizerId.flatMap { $0 == model.state?.session.userId ? nil : $0 } }
    private var followOrganizer: Bool {
        guard let organizerId else { return false }
        return follow ?? FollowRules.shared.followOnRating(
            alreadyFollowing: model.state?.isFollowing(kind: .organizer, targetId: organizerId) == true, alreadyRated: mine != nil
        )
    }

    var body: some View {
        VStack(spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: Space.lg) {
                    HStack(spacing: Space.md) {
                        EventThumbnail(event: event, maxDimension: 52).frame(width: 52, height: 52)
                            .clipShape(RoundedRectangle(cornerRadius: Corner.xs, style: .continuous))
                        VStack(alignment: .leading, spacing: 2) {
                            Text(cardOverline(event)).font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                            Text(event.displayTitle).font(PoruchFont.brandTitle3).kerning(-0.1).foregroundStyle(Palette.ink).lineLimit(2)
                        }
                    }
                    Text(Copy.rate_title).font(PoruchFont.brandTitle2).kerning(-0.2).foregroundStyle(Palette.ink)
                    VStack(spacing: Space.sm) {
                        HStack(spacing: Space.sm) {
                            ForEach(1...5, id: \.self) { value in
                                Button { score = value } label: {
                                    Text("\(value)").font(PoruchFont.cardName)
                                        .foregroundStyle(value == score ? Palette.onBrand : Palette.ink)
                                        .frame(maxWidth: .infinity).frame(height: 56)
                                        .background {
                                            let shape = RoundedRectangle(cornerRadius: Corner.sm, style: .continuous)
                                            if value == score { shape.fill(brandGradient) } else { shape.fill(Palette.surface) }
                                        }
                                }
                                .buttonStyle(PressableStyle())
                                .accessibilityLabel(Copy.rate_star("\(value)"))
                                .accessibilityAddTraits(value == score ? .isSelected : [])
                            }
                        }
                        HStack {
                            Text(Copy.rate_low)
                            Spacer()
                            Text(Copy.rate_high)
                        }.font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
                    }
                    VStack(alignment: .leading, spacing: Space.sm) {
                        Text(Copy.rate_liked.uppercased()).font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                        FlexibleChips(
                            items: offered.map { ($0.key, ratingTagTitle($0), nil) },
                            isSelected: { tags.contains($0) },
                            action: { key in if tags.contains(key) { tags.remove(key) } else { tags.insert(key) } }
                        )
                    }
                    LabelledField(label: Copy.rate_comment, text: $comment, placeholder: Copy.rate_optional, multiline: true)
                        .onChange(of: comment) { _, value in
                            let limit = Int(RatingRules.shared.COMMENT_MAX)
                            if value.count > limit { comment = String(value.prefix(limit)) }
                        }
                    if organizerId != nil {
                        VStack(alignment: .leading, spacing: Space.sm) {
                            Toggle(isOn: Binding(get: { followOrganizer }, set: { follow = $0 })) {
                                Text(Copy.rate_follow_title).font(PoruchFont.bodyText).foregroundStyle(Palette.ink)
                            }
                            .tint(Palette.settingsOn)
                            Text(Copy.follow_organizer_hint).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
                        }.padding(Space.lg).frame(maxWidth: .infinity, alignment: .leading).cardSurface()
                    }
                }
                .padding(Space.page)
            }
            Divider().overlay(Palette.hairline)
            VStack(spacing: Space.xs) {
                PrimaryButton(title: mine == nil ? Copy.rate_send : Copy.rate_update, loading: mutating,
                              enabled: score > 0 && !mutating) {
                    // Теги в порядку шторки, не тапів.
                    model.app.rateEvent(id: event.id, score: Int32(score), comment: comment,
                                        tags: offered.filter { tags.contains($0.key) },
                                        followOrganizer: organizerId == nil ? nil : KotlinBoolean(bool: followOrganizer))
                    dismiss()
                }
                Button(Copy.rate_skip) { dismiss() }
                    .font(PoruchFont.button).foregroundStyle(Palette.inkSecondary).frame(minHeight: 44)
            }
            .padding(.horizontal, Space.page).padding(.top, Space.lg)
        }
        .background(Palette.canvas)
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }
}

func ratingTagTitle(_ tag: RatingTag) -> String {
    switch tag.key {
    case "atmosphere": Copy.rate_tag_atmosphere
    case "organization": Copy.rate_tag_organization
    case "place": Copy.rate_tag_place
    case "people": Copy.rate_tag_people
    case "on_time": Copy.rate_tag_on_time
    case "music": Copy.music
    case "sound": Copy.rate_tag_sound
    case "humor": Copy.rate_tag_humor
    case "host": Copy.rate_tag_host
    case "program": Copy.rate_tag_program
    case "coach": Copy.rate_tag_coach
    case "workout": Copy.rate_tag_workout
    case "route": Copy.rate_tag_route
    case "views": Copy.rate_tag_views
    case "pace": Copy.rate_tag_pace
    case "guide": Copy.rate_tag_guide
    case "stories": Copy.rate_tag_stories
    case "food": Copy.food
    case "drinks": Copy.rate_tag_drinks
    case "game_choice": Copy.rate_tag_game_choice
    case "rules": Copy.rate_tag_rules
    case "conversation": Copy.rate_tag_conversation
    case "kids_liked": Copy.rate_tag_kids_liked
    case "safety": Copy.rate_tag_safety
    case "speakers": Copy.rate_tag_speakers
    case "useful": Copy.rate_tag_useful
    case "networking": Copy.rate_tag_networking
    default: tag.key
    }
}

/// Відгуки для організатора: велика оцінка, теги смужками (заповнено — скільки відзначили), коментарі записками.
struct RatingsSummary: View {
    let ratings: [EventRating]
    let category: EventCategory
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(Copy.ratings_title).font(PoruchFont.ticket(26, .title2)).accessibilityAddTraits(.isHeader)
            if let average = RatingRules.shared.average(ratings: ratings)?.doubleValue {
                let score = String(format: "%.1f", average).replacingOccurrences(of: ".", with: ",")
                HStack(alignment: .firstTextBaseline, spacing: 10) {
                    Text(score).font(PoruchFont.figure(72))
                    Text(Copy.orgdetail_ratings_of("\(ratings.count)")).font(PoruchFont.ticket(19, .headline)).foregroundStyle(Palette.inkSecondary)
                }
                .padding(.top, 12)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(Copy.ratings_summary(score, "\(ratings.count)"))
                VStack(alignment: .leading, spacing: 10) {
                    ForEach(RatingRules.shared.tagCounts(ratings: ratings), id: \.tag) { tag in
                        let layout = typeSize.isAccessibilitySize
                            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 6)) : AnyLayout(HStackLayout(spacing: 10))
                        layout {
                            Text(ratingTagTitle(tag.tag)).font(.subheadline.weight(.semibold)).frame(minWidth: 132, alignment: .leading)
                            HStack(spacing: 4) {
                                ForEach(0..<min(ratings.count, 10), id: \.self) { index in
                                    RoundedRectangle(cornerRadius: 4, style: .continuous)
                                        .fill(index < Int(tag.count) ? paint(category) : Palette.hairline)
                                        .frame(width: 22, height: 14)
                                }
                            }
                            .accessibilityHidden(true)
                        }
                        .accessibilityElement(children: .combine)
                        .accessibilityValue("\(tag.count)")
                    }
                }
                .padding(.top, 16)
                VStack(spacing: 10) {
                    ForEach(Array(ratings.compactMap { $0.comment?.isEmpty == false ? $0.comment : nil }.enumerated()), id: \.offset) { index, comment in
                        Text(comment).font(.subheadline.weight(.medium)).foregroundStyle(Palette.paperInk)
                            .padding(.horizontal, 16).padding(.vertical, 14)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(Palette.paper, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                            .rotationEffect(.degrees(index.isMultiple(of: 2) ? -0.6 : 0.5))
                    }
                }
                .padding(.top, 18)
            } else {
                Text(Copy.ratings_empty).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary).padding(.top, 12)
            }
        }
        .foregroundStyle(Palette.ink)
    }
}

struct Stars: View {
    let score: Int
    var size: CGFloat
    var body: some View {
        HStack(spacing: 2) {
            ForEach(1...5, id: \.self) { value in
                PoruchIcon(glyph: value <= score ? PoruchIcons.starFilled : PoruchIcons.star, size: 20)
                    .font(.system(size: size)).foregroundStyle(value <= score ? Palette.brand : Palette.inkTertiary)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Copy.rate_star("\(score)"))
    }
}

struct ReportSheet: View {
    let target: ReportTarget
    let send: (ReportReason, String) -> Void
    @Environment(\.dismiss) private var dismiss
    /// Без причини за замовчуванням: інакше поспіх дає хибні скарги найвищого пріоритету.
    @State private var reason: ReportReason?
    @State private var details = ""

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.md) {
                Text(target.title).font(PoruchFont.brandTitle1).kerning(-0.4).foregroundStyle(Palette.ink)
                Text(Copy.report_body)
                    .font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary)
                ForEach(reportReasons, id: \.value) { option in
                    Button { reason = option.value } label: {
                        HStack(spacing: Space.md) {
                            ZStack {
                                Circle().fill(reason == option.value ? Palette.brand : Palette.surfaceMuted)
                                if reason == option.value {
                                    PoruchIcon(glyph: PoruchIcons.check, size: 14)
                                        .foregroundStyle(Palette.onBrand)
                                }
                            }.frame(width: 20, height: 20)
                            Text(option.title).font(PoruchFont.bodyText).foregroundStyle(Palette.ink)
                            Spacer(minLength: 0)
                        }.padding(.vertical, Space.sm).contentShape(Rectangle())
                    }.buttonStyle(.plain)
                    .accessibilityAddTraits(reason == option.value ? .isSelected : [])
                }
                LabelledField(label: Copy.report_details, text: $details, multiline: true)
                PrimaryButton(title: Copy.report_send, enabled: reason != nil) {
                    if let reason { send(reason, details); dismiss() }
                }
            }
            .padding(Space.page)
        }
        .background(Palette.canvas)
    }
}
