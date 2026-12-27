import Foundation
import Shared

/// Єдине місце, де `AppNotice` / `AppError` стає текстом.
extension AppNotice {
    var text: String {
        if let failed = self as? AppNoticeFailed { return failed.error.text }
        if let told = self as? AppNoticeTold { return told.message.text }
        if let media = self as? AppNoticeMediaFailed { return Copy.media_failed(Int(media.count)) }
        return ""
    }
}

extension AppError {
    var text: String {
        switch self {
        case is AppErrorNetwork: "Немає звʼязку. Перевірте інтернет і спробуйте ще раз"
        case is AppErrorNotConfigured: "Застосунок не налаштовано: бракує ключа Supabase"
        case is AppErrorServiceUnavailable: "Сервіс тимчасово недоступний. Спробуйте ще раз"
        case is AppErrorRejected: "Не вдалося виконати дію. Перевірте дані та час події"
        case is AppErrorTooManyAttempts: "Забагато спроб. Спробуйте трохи пізніше"
        case is AppErrorSessionRequired: "Увійдіть у свій обліковий запис"
        case is AppErrorInvalidCredentials: "Перевірте email і пароль. Якщо профілю ще немає — створіть його"
        case is AppErrorEmailNotConfirmed: "Підтвердьте email за посиланням у листі"
        case is AppErrorNotOwner: "Ця дія доступна лише організатору"
        case is AppErrorEventUnavailable: "Подія недоступна"
        case is AppErrorEventCancelled: "Подію скасовано"
        case is AppErrorEventFull: "Вільних місць уже немає"
        case is AppErrorCapacityBelowAttendance: "Не можна зменшити кількість місць нижче за тих, хто вже йде"
        case is AppErrorAlreadyMember: "Ви вже берете участь у цій події"
        case is AppErrorOrganizerCannotJoin: "Ви організатор цієї події — місце гостя вам не потрібне"
        case is AppErrorEventHasSpace: "У події вже є вільні місця — приєднуйтесь одразу"
        case is AppErrorImageUploadFailed: "Не вдалося завантажити зображення"
        case is AppErrorNotMember: "Писати можуть лише організатор і підтверджені учасники"
        case is AppErrorChatClosed: "Чат закрито: подія давно минула"
        case is AppErrorTooManyMessages: "Забагато повідомлень поспіль. Зачекайте хвилину"
        case is AppErrorInvalidMessage: "Повідомлення порожнє або задовге (до 2000 символів)"
        case is AppErrorPaymentTermsRequired: Copy.err_payment_terms
        case is AppErrorPaidEventsActive: Copy.err_paid_events_active
        case is AppErrorPaymentDetails: Copy.err_payment_details
        case is AppErrorObjectionableContent: "Текст містить слова, які ми не публікуємо. Перепишіть, будь ласка."
        case is AppErrorLinkExpired: "Посилання застаріло або вже використане. Запросіть новий лист на цьому пристрої"
        case is AppErrorInvalidCode: Copy.err_invalid_code
        case is AppErrorLinkOnAnotherDevice: "Відкрийте посилання з листа на тому самому пристрої, де ви реєструвались або запитували відновлення."
        case is AppErrorInvalidEmail: "Вкажіть коректний email"
        case is AppErrorInvalidName: "Вкажіть імʼя від 2 до 60 символів"
        case is AppErrorWeakPassword: "Пароль має містити щонайменше 8 символів"
        case is AppErrorSamePassword: "Новий пароль збігається з поточним"
        case let draft as AppErrorInvalidDraft:
            draft.fields.map(\.text).joined(separator: ". ")
        default: "Не вдалося виконати дію. Спробуйте ще раз"
        }
    }
}

extension DraftField {
    /// Межі з `EventRules`, тих самих, що перевіряє `EventDraft.validate`.
    var text: String { text(length: nil) }

    func text(length: Int?) -> String {
        let rules = EventRules.shared
        switch name {
        case "TITLE": return lengthRule("Назва", low: Int(rules.titleLength.first), high: Int(rules.titleLength.last), length)
        case "DESCRIPTION": return lengthRule("Опис", low: Int(rules.descriptionLength.first), high: Int(rules.descriptionLength.last), length)
        case "CATEGORY": return "Оберіть категорію"
        case "ADDRESS": return "Вкажіть місто й адресу"
        // Той самий рядок, що на Android (`QuickEvent.placeProblems`).
        case "LOCATION": return Copy.field_location
        case "CAPACITY": return "Кількість місць — від \(rules.capacity.first) до \(rules.capacity.last)"
        case "STARTS_AT": return "Початок має бути в майбутньому"
        case "ENDS_AT": return "Кінець має бути пізніше за початок"
        case "TIME_ZONE": return "Не вдалося визначити часовий пояс. Оберіть місце ще раз"
        case "AGE_LIMITS": return "Вік — від \(SafetyRules.shared.MIN_SIGNUP_AGE) до \(SafetyRules.shared.MAX_AGE_LIMIT), і «від» не більше за «до»"
        case "CONTACT_URL": return "Посилання на чат має починатися з https:// і не містити пробілів"
        case "PRICE": return Copy.err_price
        default: return "Фото — JPEG, PNG або WebP до 5 МБ"
        }
    }

    private func lengthRule(_ subject: String, low: Int, high: Int, _ length: Int?) -> String {
        if let length, length < low { return "\(subject) — щонайменше \(low) \(ukrainianPlural(low, "символ", "символи", "символів"))" }
        if let length, length > high { return "\(subject) — не більше \(high) \(ukrainianPlural(high, "символ", "символи", "символів")) (зараз \(length))" }
        return "\(subject) — від \(low) до \(high) символів"
    }
}

extension AppMessage {
    var text: String {
        switch name {
        case "JOINED_EVENT": "Ви приєдналися до події"
        case "JOINED_WAITLIST": "Ви в черзі. Місце звільниться — додамо вас автоматично"
        case "SIGNED_IN": "Ви увійшли"
        case "EVENT_PUBLISHED": "Подію опубліковано"
        case "CHANGES_SAVED": "Зміни збережено"
        case "PHOTO_ADDED": "Фото додано"
        case "RECOVERY_SENT": "Якщо профіль існує, лист для відновлення вже надіслано"
        case "PASSWORD_CHANGED": "Пароль змінено"
        case "SET_NEW_PASSWORD": "Вкажіть новий пароль у профілі"
        case "EMAIL_CONFIRMED": "Email підтверджено"
        case "ACCOUNT_DELETED": "Обліковий запис видалено"
        case "RATING_SENT": "Дякуємо за оцінку"
        case "REQUEST_SENT": "Запит надіслано організатору"
        case "REPORT_SENT": "Дякуємо. Модерація перегляне скаргу"
        case "USER_BLOCKED": "Заблоковано"
        case "AGE_CONFIRMED": "Вік підтверджено"
        case "PICK_AFISHA_EVENT": Copy.msg_pick_afisha_event
        default: "Збільшіть масштаб мапи, щоб побачити всі події в цій області"
        }
    }
}

extension Listing {
    /// Подія з кабінету без запису — «Організатор», а не «Афіша»; анонс з Instagram — «Від людей».
    var badge: String {
        fromInstagram ? Copy.from_people : byOrganizer ? Copy.organizer_badge(sourceName) : Copy.listing_badge(sellerNames)
    }
}

extension PostMood {
    var title: String {
        switch self {
        case .hands: Copy.post_mood_hands
        case .laugh: Copy.post_mood_laugh
        case .listen: Copy.post_mood_listen
        case .talk: Copy.post_mood_talk
        case .play: Copy.post_mood_play
        case .taste: Copy.post_mood_taste
        case .party: Copy.post_mood_party
        case .move: Copy.post_mood_move
        case .walk: Copy.post_mood_walk
        case .learn: Copy.post_mood_learn
        case .kids: Copy.post_mood_kids
        default: Copy.post_mood_see
        }
    }
}

// MARK: - «Куди завгодно»

// Час потяга й події поїздки — завжди в поясі `TripRules.zoneId`, хоч де телефон. День з годиною й число з місяцем
// склеєні нерозривним пробілом: на вузькому екрані час не йде на інший рядок сам.

private func tripFormat(_ date: Date, _ pattern: String) -> String {
    formatter(zone: TripRules.shared.zoneId, pattern).string(from: date)
}

private func tripDay(_ day: String) -> Date? { formatter(zone: TripRules.shared.zoneId, "yyyy-MM-dd").date(from: day) }

/// «19:30».
func tripClock(_ raw: String) -> String { parseEventDate(raw).map { tripFormat($0, "HH:mm") } ?? raw }

/// «сб 19:30».
func tripMoment(_ raw: String) -> String { parseEventDate(raw).map { tripFormat($0, "EE\u{a0}HH:mm") } ?? raw }

/// Новий час перенесеної події: «сб 9 січня о 18:00».
func tripWhen(_ raw: String) -> String { parseEventDate(raw).map { tripFormat($0, "EE\u{a0}d\u{a0}MMMM 'о'\u{a0}HH:mm") } ?? raw }

/// Година, а не в день [after] — з днем: «15:35», «нд 14:00».
private func tripClock(_ raw: String, after: String) -> String {
    guard let from = parseEventDate(after), let to = parseEventDate(raw),
          calendar(zone: TripRules.shared.zoneId).isDate(from, inSameDayAs: to) else { return tripMoment(raw) }
    return tripClock(raw)
}

/// Виїзд і прибуття: «сб 08:37» і «15:35», через північ — «пт 22:12» і «сб 06:44».
func tripTimes(_ run: TripRun) -> (departs: String, arrives: String) {
    (tripMoment(run.departsAt), tripClock(run.arrivesAt, after: run.departsAt))
}

/// Година події, а не в день прибуття потяга — з днем.
func tripEventTime(_ trip: Trip) -> String { tripClock(trip.event.startsAt, after: trip.out.arrivesAt) }

/// «9–10 січня» за суботою «2027-01-09», [short] — «9–10 січ», через місяць — «31 жовтня – 1 листопада».
func tripWeekend(_ saturday: String, short: Bool = false) -> String {
    guard let from = tripDay(saturday),
          let to = calendar(zone: TripRules.shared.zoneId).date(byAdding: .day, value: 1, to: from) else { return saturday }
    // Не `MMM`: воно дає «січ.» із крапкою.
    func month(_ day: Date) -> String { let word = tripFormat(day, "MMMM"); return short ? String(word.prefix(3)) : word }
    let (first, last) = (month(from), month(to))
    let end = "\(tripFormat(to, "d"))\u{a0}\(last)"
    // Склейки навколо тире: «9–» не лишається на своєму рядку без «10 січня».
    return first == last ? "\(tripFormat(from, "d"))\u{2060}–\u{2060}\(end)" : "\(tripFormat(from, "d"))\u{a0}\(first) – \(end)"
}

/// «28 грудня» за днем «2026-12-28».
func tripDate(_ day: String) -> String { tripDay(day).map { tripFormat($0, "d\u{a0}MMMM") } ?? day }

/// «6 год 58 хв» одним цілим.
func tripSpan(_ minutes: Int) -> String { durationWords(minutes).replacingOccurrences(of: " ", with: "\u{a0}") }

func durationWords(_ minutes: Int) -> String {
    let hours = minutes / 60, rest = minutes % 60
    if hours == 0 { return Copy.duration_minutes("\(rest)") }
    return rest == 0 ? Copy.duration_hours("\(hours)") : Copy.duration_hours("\(hours)") + " " + Copy.duration_minutes("\(rest)")
}

/// «Нагадаємо в пʼятницю о 18:00.» Напередодні буває лише чт–сб: виїзд — з пʼятниці по неділю.
func tripRemind(_ ms: Int64) -> String {
    let at = Date(timeIntervalSince1970: Double(ms) / 1000)
    let day = switch calendar(zone: TripRules.shared.zoneId).component(.weekday, from: at) {
    case 5: Copy.trip_remind_thursday
    case 6: Copy.trip_remind_friday
    default: Copy.trip_remind_saturday
    }
    return Copy.trip_remind(day, tripFormat(at, "HH:mm"))
}

/// «квиток від 400 ₴»; nil — ціни не знаємо.
func tripTicketPrice(_ event: TripEvent) -> String? {
    event.free ? Copy.trips_ticket_free : event.priceFrom.map { Copy.trips_ticket_from("\($0.intValue)") }
}

extension TripBackWhen {
    /// «уночі», «у неділю».
    var word: String {
        switch self {
        case .night: Copy.trip_back_night
        case .saturday: Copy.trip_back_saturday
        case .mondayNight: Copy.trip_back_monday
        default: Copy.trip_back_sunday
        }
    }
}

extension TripState {
    /// Що сталося зі збереженою. [backAt] — виїзд обраного потяга назад, [movedTo] — новий час перенесеної, якщо сервер
    /// його щойно сказав.
    func brokenText(_ trip: Trip, backAt: String?, movedTo: String? = nil) -> String {
        switch self {
        case .cancelled: Copy.trip_broken_cancelled
        case .postponed: Copy.trip_broken_postponed
        case .offSale: Copy.trip_broken_off_sale
        case .outGone: Copy.trip_broken_out(tripClock(trip.out.departsAt))
        case .backGone: Copy.trip_broken_back(tripClock(backAt ?? ""))
        default: movedTo.map { Copy.trip_broken_moved_to(tripWhen($0)) } ?? Copy.trip_broken_moved
        }
    }
}

extension EventReminder {
    /// Слова нагадування про поїздку; nil — звичайна подія чи квиток. Питати першим: напередодні поїздка теж має
    /// `startsAt` і `tomorrowAt`.
    var tripText: String? {
        guard let to = tripTo else { return nil }
        guard let train = tomorrowAt else { return Copy.reminder_trip_sale(to) }
        return eventDay.map { Copy.reminder_trip_day(train, to, $0, startsAt ?? "") } ?? Copy.reminder_trip(train, to, startsAt ?? "")
    }
}
