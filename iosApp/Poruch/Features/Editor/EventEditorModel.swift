import PhotosUI
import SwiftUI
import Shared

struct EditorForm: Codable, Equatable {
    var title = ""
    var description = ""
    /// Категорія зберігається ключем: enum з Kotlin не буває `Codable`, а старі чернетки лежать із рядком.
    var categoryKey = defaultCategory.key
    var category: EventCategory {
        get { EventCategory.companion.fromKey(key: categoryKey) }
        set { categoryKey = newValue.key }
    }
    var city = ""
    var address = ""
    var latitude = 0.0
    var longitude = 0.0
    /// Без прапорця подія публікувалась би в центрі міста (координати тримають його для мапи). Optional — старі чернетки.
    var placed: Bool?

    var point: (latitude: Double, longitude: Double)? {
        placed == true ? (latitude, longitude) : nil
    }
    var starts = defaultStart()
    var ends = defaultStart().addingTimeInterval(defaultDuration)
    var timeZone = TimeZone.current.identifier
    var capacity = defaultCapacity
    var minAge = Int(SafetyRules.shared.MIN_SIGNUP_AGE)
    var maxAge: Int?
    var approvalRequired = false
    /// Optional, щоб старі чернетки читались далі.
    var contactUrl: String?
    /// Перше — обкладинка. Optional, щоб старі чернетки читались далі.
    var media: [DraftItem]?
    var price: Int?
    /// Optional, щоб старі чернетки читались далі.
    var prepay: Bool?
    var paid: Bool?
    var isPaid: Bool { paid ?? (price != nil) }
    var template: String?
    var meetup: MeetupTemplate? { MeetupTemplate.companion.fromKey(key: template) }
    /// Optional, щоб старі чернетки читались далі.
    var linkOnly: Bool?
    var addressHidden: Bool?

    private enum CodingKeys: String, CodingKey {
        case title, description, categoryKey = "category", city, address, latitude, longitude, placed
        case starts, ends, timeZone, capacity, minAge, maxAge, approvalRequired, contactUrl, media, price, prepay, paid, template, linkOnly, addressHidden
    }

    /// Ним публікація заповнює порожній опис: сервер без опису подію не прийме.
    var about: String { meetupAbout(meetup) }

    var contactLink: String? { ContactRules.shared.normalize(value: contactUrl) }

    /// Довжина опису так, як її рахує `EventDraft.validate`: без крайових пробілів, у UTF-16.
    var descriptionLength: Int { description.trimmed.utf16.count }

    /// Правила — з `EventDraft.validate` (як на Android і в спільному шарі): межі `EventRules` тут числами не дублювати.
    func issues(imageUrl: String?) -> [DraftField] {
        QuickEvent.shared.placeProblems(problems: build(imageUrl: imageUrl, media: nil, mediaBase: nil).validate(now: iso.string(from: Date())))
    }

    /// [media] nil — медіа події не чіпати; [mediaBase] — з `PoruchApp.editDraft`, з якими файлами правка відкрилась.
    func draft(imageUrl: String?, media: [DraftMedia]?, mediaBase: Set<String>?) -> EventDraft? {
        let draft = build(imageUrl: imageUrl, media: media, mediaBase: mediaBase)
        return draft.validate(now: iso.string(from: Date())).isEmpty ? draft : nil
    }

    private func build(imageUrl: String?, media: [DraftMedia]?, mediaBase: Set<String>?) -> EventDraft {
        EventDraft(
            title: title.trimmed, description: description.trimmed.isEmpty ? about : description.trimmed, category: category,
            // Без обраної крапки — NaN: правило LOCATION не пропустить центр міста як місце зустрічі.
            city: city.trimmed, address: address.trimmed,
            latitude: placed == true ? latitude : .nan, longitude: placed == true ? longitude : .nan,
            startsAt: iso.string(from: starts), endsAt: iso.string(from: ends),
            timeZone: timeZone, capacity: Int32(capacity), imageUrl: imageUrl,
            minAge: Int32(minAge), maxAge: maxAge.map { KotlinInt(int: Int32($0)) },
            approvalRequired: approvalRequired, contactUrl: contactLink, media: media, mediaBase: mediaBase,
            // Платно без ціни — 0: правило ціни назве поле, а не опублікує безкоштовну подію.
            price: isPaid ? KotlinInt(int: Int32(clamping: price ?? 0)) : nil, prepay: isPaid && prepay == true,
            linkOnly: linkOnly == true, addressHidden: addressHidden == true, template: template
        )
    }
}

let meetupTemplates: [(template: MeetupTemplate, label: String)] = [
    (.cinema, Copy.template_cinema), (.boardGames, Copy.template_board_games), (.walk, Copy.template_walk),
    (.coffee, Copy.template_coffee), (.workshop, Copy.template_workshop), (.sport, Copy.sport)
]

func meetupAbout(_ template: MeetupTemplate?) -> String {
    switch template {
    case .cinema?: Copy.quick_about_cinema
    case .boardGames?: Copy.quick_about_board_games
    case .walk?: Copy.quick_about_walk
    case .coffee?: Copy.quick_about_coffee
    case .workshop?: Copy.quick_about_workshop
    case .sport?: Copy.quick_about_sport
    default: Copy.quick_about_default
    }
}

@MainActor final class EventEditorModel: ObservableObject {
    @Published var form = EditorForm() { didSet { issues = form.issues(imageUrl: event?.imageUrl); syncOrphans() } }
    @Published private(set) var more = false
    @Published private(set) var issues: [DraftField] = []
    @Published private(set) var revealed = false
    /// `jump` — лічильник-сигнал: той самий збій двічі має прокрутити двічі.
    @Published private(set) var focus: DraftField?
    @Published private(set) var jump = 0
    @Published private(set) var submitted = false { didSet { syncOrphans() } }
    private var finished = false { didSet { syncOrphans() } }
    @Published private(set) var addressSuggestions: [PlaceResult] = []
    @Published private(set) var pointChosen = false
    @Published private(set) var placedAt = 0

    @Published private(set) var aimAddress = ""
    @Published private(set) var audience: Int?
    /// Лічильник-сигнал: шаблон чи анонс підкидає квиток чернетки.
    @Published private(set) var bump = 0

    @Published private(set) var preparing = 0
    @Published private(set) var compressing = false
    @Published private(set) var mediaError: String?

    @Published var announceText = ""
    @Published private(set) var announcing = false
    @Published var announced: AnnounceResult?

    private let app: PoruchApp
    private let event: Event?
    private let home: AppState?
    private let repeated: EventDraft?
    private let edited: EventDraft?
    private var original: EditorForm?
    private var resumed = false
    private static let draftPrefix = "poruch.draft."
    private var storageKey: String { Self.draftPrefix + (event?.id ?? "new") }
    /// Вихід з акаунта: чернетки належать людині, а не телефону.
    static func clearDrafts() {
        let defaults = UserDefaults.standard
        for key in defaults.dictionaryRepresentation().keys where key.hasPrefix(draftPrefix) { defaults.removeObject(forKey: key) }
        DraftFiles.deleteAll()
    }
    private let encoder = JSONEncoder()
    private var pendingSave: Task<Void, Never>?
    private var pendingAddress: Task<Void, Never>?
    private var pendingAim: Task<Void, Never>?
    private var aimed: (point: (latitude: Double, longitude: Double), place: PlaceResult)?
    private var aimPoint: (latitude: Double, longitude: Double)?

    init(app: PoruchApp, event: Event?, home: AppState?, repeated: EventDraft? = nil, start: CreateStart? = nil) {
        self.app = app
        self.event = event
        self.home = home
        self.repeated = repeated
        edited = event.flatMap { app.editDraft(event: $0) }
        restore()
        if let start, event == nil, repeated == nil { begin(start) }
        issues = form.issues(imageUrl: event?.imageUrl)
        resumed = canStartOver
        track("quick")
    }

    private func track(_ reached: String) {
        if !editing { app.createStep(step: reached, draft: resumed, mediaCount: Int32(form.media?.count ?? 0)) }
    }
    /// Воронка пише `more` лише тут: розгортання через помилку в схованому полі не рахуємо (як на Android).
    func toggleMore() {
        more.toggle()
        if more { track("more") }
    }

    private func blocked(by field: DraftField) {
        if !editing { app.createBlocked(step: QuickEvent.shared.isMore(field: field) ? "more" : "quick", field: field) }
    }

    var cabinet: URL? { event.flatMap { URL(string: LegalLinks.shared.cabinetEvent(id: $0.id)) } }

    func pick(_ template: MeetupTemplate, label: String) {
        let previous = meetupTemplates.first { $0.template == form.meetup }?.label
        form.title = QuickEvent.shared.title(current: form.title, previous: previous, label: label)
        form.template = template.key
        form.category = template.category
        form.capacity = Int(template.seats)
        form.ends = form.starts.addingTimeInterval(TimeInterval(template.minutes) * 60)
        bump += 1
    }

    /// Відповіді онбордингу поверх відновленої чернетки (`CreateStart.applyTo`): шаблон тапом, потім решта.
    private func begin(_ start: CreateStart) {
        let draft = start.applyTo(capacity: Int32(form.capacity), addressHidden: form.addressHidden == true, approvalRequired: form.approvalRequired)
        if let template = draft.template_, let entry = meetupTemplates.first(where: { $0.template == template }) {
            pick(template, label: entry.label)
        }
        form.capacity = Int(draft.capacity)
        form.addressHidden = draft.addressHidden
        form.approvalRequired = draft.approvalRequired
    }

    /// Жанр за назвою (`QuickEvent.guessCategory`), поки назва своя, а не з шаблону.
    func titleChanged() {
        guard !editing, form.meetup == nil, let guess = QuickEvent.shared.guessCategory(title: form.title) else { return }
        if form.category != guess { form.category = guess }
    }

    private var now: Int64 { Date().millis }

    var days: [QuickDay] { QuickEvent.shared.days(now: now, zone: form.timeZone) }
    var pickedDay: QuickDayKind? { QuickEvent.shared.dayOf(start: form.starts.millis, now: now, zone: form.timeZone) }

    func pick(_ day: QuickDay) {
        moveStart(to: Date(millis: QuickEvent.shared.startOn(day: day, current: KotlinLong(value: form.starts.millis), now: now, zone: form.timeZone)))
    }

    func moveStart(to value: Date) {
        let end = QuickEvent.shared.end(
            start: value.millis, previousStart: KotlinLong(value: form.starts.millis), previousEnd: KotlinLong(value: form.ends.millis),
            minutes: form.meetup?.minutes ?? QuickEvent.shared.DEFAULT_MINUTES
        )
        form.starts = value
        form.ends = Date(millis: end)
    }

    var editing: Bool { event != nil }
    var payOnline: Bool { event?.gathering?.payOnline == true }
    var repeating: Bool { repeated != nil }

    var host: String? {
        let name = event?.gathering?.organizerName ?? home?.library.profile?.name ?? ""
        return name.isEmpty ? nil : name
    }
    var taken: Int { Int(event?.gathering?.attendeeCount ?? 0) }

    var dirty: Bool { (editing || repeated != nil) && form != original }

    var canStartOver: Bool {
        !editing && repeated == nil && !(form.title.isEmpty && form.description.isEmpty && form.address.isEmpty)
    }

    func startOver() {
        DraftFiles.delete(form.media ?? [])
        UserDefaults.standard.removeObject(forKey: storageKey)
        pendingSave?.cancel(); pendingSave = nil
        form = EditorForm()
        more = false
        revealed = false
        pointChosen = false
        accepted = nil
        addressSuggestions = []
        announced = nil
        announceText = ""
        restore()
        resumed = false
    }

    /// По черзі: відео стискаються по одному, а не всі разом у памʼяті.
    func addMedia(_ items: [PhotosPickerItem]) {
        let room = Int(MediaRules.shared.MAX_ITEMS) - (form.media?.count ?? 0) - preparing
        let chosen = Array(items.prefix(max(room, 0)))
        guard !chosen.isEmpty else { return }
        mediaError = nil
        preparing += chosen.count
        Task { @MainActor in
            for item in chosen {
                compressing = item.supportedContentTypes.contains { $0.conforms(to: .movie) }
                let prepared = await DraftMediaPicker.prepare(item)
                preparing -= 1
                compressing = false
                guard let prepared else { mediaError = Copy.media_not_added; continue }
                guard !finished else { DraftFiles.delete([prepared]); continue }
                form.media = (form.media ?? []) + [prepared]
                // Шторку могли закрити, поки стискалось: зберігаємо без `onChange` екрана.
                persist()
                app.mediaAdded(kind: prepared.kind)
            }
        }
    }

    func removeMedia(_ item: DraftItem) {
        form.media?.removeAll { $0 == item }
        DraftFiles.delete([item])
    }

    func moveMedia(_ id: String, to target: String) {
        guard var media = form.media, let from = media.firstIndex(where: { $0.id == id }),
              let to = media.firstIndex(where: { $0.id == target }), from != to else { return }
        media.insert(media.remove(at: from), at: to)
        form.media = media
    }

    func fillFromAnnouncement() {
        let text = announceText.trimmed
        guard !announcing else { return }
        guard !text.isEmpty else { announced = AnnounceResult(text: Copy.announce_clipboard_empty, failed: true); return }
        announcing = true
        Task { @MainActor in
            var fill: AnnouncementFill
            do { fill = try await app.fillFromAnnouncement(text: text, city: form.city, timeZone: form.timeZone) }
            catch { fill = AnnouncementRules.shared.fallback(text: text, failure: .error) }
            if fill.failure == nil && fill.filled.isEmpty { fill = AnnouncementRules.shared.fallback(text: text, failure: .error) }
            announcing = false
            apply(fill)
        }
    }

    private func apply(_ fill: AnnouncementFill) {
        bump += 1
        if let title = fill.title { form.title = title }
        if let description = fill.description_ { form.description = description }
        if let category = fill.category { form.category = category }
        if let starts = fill.startsAt.flatMap(parseEventDate) {
            let length = max(form.ends.timeIntervalSince(form.starts), defaultDuration)
            form.starts = starts
            form.ends = fill.endsAt.flatMap(parseEventDate) ?? starts.addingTimeInterval(length)
        }
        if let address = fill.address {
            form.address = address
            form.placed = false
            pointChosen = false
            accepted = nil
            suggestAddresses(address)
        }
        if let capacity = fill.capacity { form.capacity = Int(truncating: capacity) }
        if let minAge = fill.minAge {
            form.minAge = Int(truncating: minAge)
            if let maxAge = form.maxAge, maxAge < form.minAge { form.maxAge = nil }
        }
        if let contact = fill.contactUrl { form.contactUrl = contact }
        if let failure = fill.failure {
            announced = AnnounceResult(text: failure == .limit ? Copy.announce_limited : Copy.announce_failed, failed: true)
        } else {
            announced = AnnounceResult(text: Copy.announce_filled(fill.filled.map(\.part).joined(separator: ", ")), failed: false)
        }
    }

    func reopenAnnouncement() { announced = nil }

    func issue(_ field: DraftField) -> String? {
        guard issues.contains(field) else { return nil }
        let touched: Bool
        switch field.name {
        case "CONTACT_URL": touched = form.contactLink != nil
        case "TITLE", "DESCRIPTION", "ADDRESS", "LOCATION", "CATEGORY": touched = false
        default: touched = true
        }
        guard revealed || touched else { return nil }
        switch field.name {
        case "TITLE": return field.text(length: form.title.trimmed.utf16.count)
        case "DESCRIPTION": return field.text(length: form.descriptionLength)
        default: return field.text
        }
    }

    var issueTexts: [DraftField: String] {
        Dictionary(uniqueKeysWithValues: issues.compactMap { field in issue(field).map { (field, $0) } })
    }

    private func show(_ field: DraftField) {
        if QuickEvent.shared.isMore(field: field) { more = true }
        revealed = true
        focus = field
        jump += 1
    }

    /// Обрана адреса: інакше вибір підказки міняв поле, а зміна поля відкривала список знову.
    private var accepted: String?

    func suggestAddresses(_ query: String) {
        guard query != accepted else { return }
        guard query.trimmingCharacters(in: .whitespacesAndNewlines).count >= minAddressQuery else {
            addressSuggestions = []
            return
        }
        app.searchAddress(
            query: query, latitude: form.latitude, longitude: form.longitude, city: form.city
        ) { [weak self] found in
            self?.addressSuggestions = found
        }
    }

    func pick(_ place: PlaceResult) {
        accepted = place.label
        form.address = place.label
        if !place.city.isEmpty { form.city = place.city }
        form.latitude = place.latitude
        form.longitude = place.longitude
        form.placed = true
        addressSuggestions = []
        pointChosen = true
        placedAt += 1
        resolveTimeZone(latitude: place.latitude, longitude: place.longitude)
    }

    func moveTo(latitude: Double, longitude: Double) {
        form.latitude = latitude
        form.longitude = longitude
        form.placed = true
        pointChosen = true
        pendingAddress?.cancel()
        pendingAddress = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(600))
            guard !Task.isCancelled else { return }
            app.resolveAddress(latitude: latitude, longitude: longitude) { [weak self] place in
                // Колбек живе поза задачею, тож `Task.isCancelled` тут нічого не знає: застарілу
                // відповідь відсікає лише порівняння з крапкою, яка стоїть зараз.
                guard let self, let place, form.latitude == latitude, form.longitude == longitude else { return }
                accepted = place.label
                form.address = place.label
                if !place.city.isEmpty { form.city = place.city }
                addressSuggestions = []
            }
            resolveTimeZone(latitude: latitude, longitude: longitude)
        }
    }

    func countAudience() {
        guard !editing, let point = form.point else { audience = nil; return }
        app.zoneAudience(latitude: point.latitude, longitude: point.longitude) { [weak self] count in
            guard let self, form.point.map({ $0 == point }) == true else { return }
            audience = count.map { Int(truncating: $0) }
        }
    }

    func aim(at latitude: Double, longitude: Double) {
        pendingAim?.cancel()
        aimAddress = ""
        aimPoint = (latitude, longitude)
        pendingAim = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(200))
            guard !Task.isCancelled else { return }
            app.resolveAddress(latitude: latitude, longitude: longitude) { [weak self] place in
                guard let self, let place, aimPoint.map({ $0 == (latitude, longitude) }) == true else { return }
                aimed = ((latitude, longitude), place)
                aimAddress = place.label
            }
        }
    }

    func confirmAim(latitude: Double, longitude: Double) {
        pendingAim?.cancel()
        let known = aimed.flatMap { $0.point == (latitude, longitude) ? $0.place : nil }
        guard let known else { return moveTo(latitude: latitude, longitude: longitude) }
        accepted = known.label
        form.address = known.label
        if !known.city.isEmpty { form.city = known.city }
        form.latitude = latitude
        form.longitude = longitude
        form.placed = true
        addressSuggestions = []
        pointChosen = true
        placedAt += 1
        resolveTimeZone(latitude: latitude, longitude: longitude)
    }

    func resolveTimeZone(latitude: Double, longitude: Double) {
        app.resolveTimeZone(latitude: latitude, longitude: longitude) { [weak self] zone in
            guard let self, let zone, zone != form.timeZone, form.latitude == latitude, form.longitude == longitude else { return }
            form.timeZone = zone
        }
    }

    func submit() {
        // Інакше файл, що ще стискається, мовчки випав би з публікації.
        guard preparing == 0 else { return }
        // Свіжа перевірка: поки людина дивилась на форму, початок міг стати минулим.
        issues = form.issues(imageUrl: event?.imageUrl)
        if let field = issues.first { blocked(by: field); return show(field) }
        // Нетронуті медіа правки — nil: сервер лишає як є. Інакше обкладинку дає перше фото, а не стара адреса.
        let media = editing && form.media == original?.media ? nil : (form.media ?? []).map(\.draftMedia)
        guard let draft = form.draft(imageUrl: media == nil ? edited?.imageUrl : nil, media: media, mediaBase: edited?.mediaBase) else { return }
        persist()
        app.clearCompletedEvent()
        submitted = true
        if let event { app.updateEvent(id: event.id, draft: draft) } else { app.createEvent(draft: draft) }
    }

    func failed(fields: [DraftField]) {
        submitted = false
        if let field = fields.first { show(field) }
    }

    func finish() {
        UserDefaults.standard.removeObject(forKey: storageKey)
        // Інакше після повтору зі зміненими полями `dirty` не пускав би закрити змахом.
        original = form
        DraftFiles.delete(form.media ?? [])
        // Далі `onDisappear` кличе `persist`: без прапорця він записав би опубліковану форму назад,
        // і наступне «+» відкривало б ту саму подію.
        finished = true
        submitted = false
        app.clearCompletedEvent()
        if event == nil { ReminderPrompt.offer(app) }
    }

    /// Після паузи: кодування на кожну літеру відчувалось як залипання.
    /// `persist` — для моментів, коли чекати не можна: вихід, згортання, публікація.
    func scheduleSave() {
        pendingSave?.cancel()
        pendingSave = Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(600))
            guard !Task.isCancelled else { return }
            persist()
        }
    }

    /// Лише для нової події: у наявної джерело правди — сервер, і стара локальна копія переважила б свіжіші зміни.
    func persist() {
        pendingSave?.cancel(); pendingSave = nil
        guard event == nil, repeated == nil, !submitted, !finished, let data = try? encoder.encode(form) else { return }
        UserDefaults.standard.set(data, forKey: storageKey)
    }

    private let orphans = OrphanFiles()
    private func syncOrphans() {
        orphans.items = (event != nil || repeated != nil) && !submitted && !finished ? form.media ?? [] : []
    }

    private func restore() {
        if let source = repeated ?? edited {
            form = EditorForm(draft: source)
            original = form
            pointChosen = true
            accepted = source.address
            return
        }
        if event == nil, let data = UserDefaults.standard.data(forKey: storageKey),
           let saved = try? JSONDecoder().decode(EditorForm.self, from: data) {
            form = saved
            if form.starts <= Date() {
                let fresh = EditorForm()
                form.starts = fresh.starts
                form.ends = fresh.ends
            }
            pointChosen = saved.placed ?? false
            accepted = saved.address.isEmpty ? nil : saved.address
            return
        }
        if event == nil {
            form.city = home?.city.name ?? HomeLocation.companion.Kyiv.city
            form.latitude = home?.city.latitude ?? HomeLocation.companion.Kyiv.latitude
            form.longitude = home?.city.longitude ?? HomeLocation.companion.Kyiv.longitude
        }
    }
}

/// Файли нового з правки чи повтору стираються разом з моделлю. Не в `onDisappear`: той спрацьовує
/// й під `fullScreenCover` вибору точки, коли редактор ще живий.
private final class OrphanFiles {
    var items: [DraftItem] = []
    deinit { DraftFiles.delete(items) }
}

extension EditorForm {
    init(draft: EventDraft) {
        self.init(
            title: draft.title, description: draft.description_, categoryKey: (draft.category ?? defaultCategory).key,
            city: draft.city, address: draft.address, latitude: draft.latitude, longitude: draft.longitude, placed: true,
            starts: parseEventDate(draft.startsAt) ?? defaultStart(), ends: parseEventDate(draft.endsAt) ?? defaultStart().addingTimeInterval(defaultDuration),
            timeZone: draft.timeZone, capacity: Int(draft.capacity), minAge: Int(draft.minAge), maxAge: draft.maxAge.map { Int(truncating: $0) },
            approvalRequired: draft.approvalRequired, contactUrl: draft.contactUrl,
            media: (draft.media ?? []).compactMap { item in
                (item as? DraftMediaCopied).map { DraftItem($0.media, origin: .copied) }
                    ?? (item as? DraftMediaRemote).map { DraftItem($0.media, origin: .remote) }
            },
            price: draft.price.map { Int(truncating: $0) }, prepay: draft.prepay, paid: draft.price != nil,
            template: draft.template_, linkOnly: draft.linkOnly, addressHidden: draft.addressHidden
        )
    }
}

struct AnnounceResult: Equatable {
    let text: String
    let failed: Bool
}

private extension AnnounceField {
    var part: String {
        switch self {
        case .title: Copy.announce_part_title
        case .description_: Copy.announce_part_description
        case .category: Copy.announce_part_category
        case .date: Copy.announce_part_date
        case .place: Copy.announce_part_place
        case .capacity: Copy.announce_part_capacity
        case .age: Copy.announce_part_age
        default: Copy.announce_part_contact
        }
    }
}

private extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
}

private let iso = ISO8601DateFormatter()

private let minAddressQuery = 3

private func defaultStart() -> Date {
    Date(millis: QuickEvent.shared.defaultStart(now: Date().millis, zone: TimeZone.current.identifier))
}
private let defaultDuration = TimeInterval(QuickEvent.shared.DEFAULT_MINUTES) * 60
private let defaultCategory = EventCategory.social
private let defaultCapacity = Int(QuickEvent.shared.DEFAULT_SEATS)

private extension Date {
    var millis: Int64 { Int64((timeIntervalSince1970 * 1000).rounded()) }
    init(millis: Int64) { self.init(timeIntervalSince1970: TimeInterval(millis) / 1000) }
}
