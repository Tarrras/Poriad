package app.poruch.domain

import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime

data class EventAbout(val line: String?, val excerpt: String?)

/**
 * Час — ISO-8601 в UTC. Рівно одна грань заповнена (`events.origin`): [gathering] — кімната від людини, [listing] — афіша.
 * Поля участі лише в [gathering], щоб афіша не казала «Лишилось 1 місце». Обидві null — зіпсований рядок: подія без дій.
 */
data class Event(
    val id: String, val title: String, val description: String, override val category: EventCategory,
    val city: String, val address: String,
    override val startsAt: String, val endsAt: String, override val timeZone: String, val status: EventStatus,
    val latitude: Double, val longitude: Double, val imageUrl: String? = null,
    val gathering: Gathering? = null,
    val listing: Listing? = null,
    /** Сервер цього поля не знає: заповнює спільний шар з [EventSeries]. */
    val sessions: List<EventSession> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val blurb: String? = null,
    val pitch: String? = null,
    val media: List<EventMedia> = emptyList(),
    /** Картки стрічки медіа не несуть: без цього порожній [media] нічого не каже ([EventEdit.draft]). */
    val mediaLoaded: Boolean = false,
    /** Сервер віддає промокод, поки діє, але строк може минути на відкритому екрані: показ лише через [activePromo]. */
    val promoCode: String? = null,
    val promoNote: String? = null,
    val promoUntil: String? = null
) : Rankable {
    override val isCancelled get() = status == EventStatus.CANCELLED || status == EventStatus.HIDDEN ||
        listing?.state == ListingState.CANCELLED

    val isCalledOff get() = isCancelled || listing?.state == ListingState.POSTPONED

    val isSeries get() = sessions.size > 1

    val otherSessionCount get() = maxOf(sessions.size - 1, 0)

    /** Дні, а не сеанси: два сеанси одного вечора — «ще 1 сеанс», а не «ще 1 дата». */
    val otherSessionDays: Int by lazy { EventSeries.otherDays(sessions) }

    override val roomCapacity get() = gathering?.capacity
    override val roomHasSeats get() = gathering?.isFull == false
    val isPublished get() = status == EventStatus.PUBLISHED

    val isCommunity get() = gathering != null

    /** Афіша з вільним входом або кімната без ціни, що не «Йдемо разом» на чужу подію. Так само рахує сервер. */
    val isFreeToAttend get() = listing?.isFree == true || gathering.let { it != null && it.companionOf == null && it.price == null }

    val isOpenRoom get() = gathering?.isFull == false && !isCancelled

    /** Своя зустріч людей, а не «Йдемо разом» на чужу афішу: її можна повторити. */
    val isOwnMeetup get() = gathering != null && gathering.companionOf == null

    val publisherName get() = gathering?.organizerName?.takeIf { it.isNotBlank() } ?: listing?.sourceName

    val organizerId get() = gathering?.organizerId

    val cardArtists: List<Artist> get() = artists.take(DiscoveryRules.CARD_ARTISTS)
    val moreArtists: Int get() = (artists.size - DiscoveryRules.CARD_ARTISTS).coerceAtLeast(0)

    val placeId get() = listing?.placeId
    val placeName get() = listing?.placeName?.takeIf { it.isNotBlank() }

    val placeLabel: String get() = placeName ?: address.ifBlank { city }

    /** Адресу приховано, а ми не організатор і не підтверджені: [latitude] / [longitude] — центр грубої клітинки, не місце. */
    val addressLocked get() = gathering?.addressHidden == true && address.isBlank()

    val displayTitle: String by lazy { TitleRules.display(title) }

    /** Кіно — градієнт категорії: постерів фільмів свідомо не беремо (docs/cinema-import.md, «Право»). */
    val hasCover: Boolean get() = imageUrl != null || category == EventCategory.CINEMA

    val cardTitle: String by lazy {
        // Префікс ставить сервер супутнику; `companionOf` у даних стрічки буває відсутній.
        if (gathering != null) displayTitle.removePrefix("Йдемо разом: ").ifBlank { displayTitle } else displayTitle
    }

    /** Чужий опис афіші — лише початок: авторське право (docs/event-ingestion.md §8). */
    val displayDescription: String
        get() = if (listing == null || description.length <= LISTING_DESCRIPTION_PREVIEW) description
        else description.take(LISTING_DESCRIPTION_PREVIEW).trimEnd().trimEnd(',', ';', '—', '-', '.') + "…"

    val about: EventAbout
        get() = EventAbout(
            blurb?.trim()?.takeIf { it.isNotEmpty() },
            pitch?.trim()?.takeIf { it.isNotEmpty() }
                ?: displayDescription.replace(WHITESPACE, " ").trim().let { var s = it; while (SELLER_HOOK.containsMatchIn(s)) s = SELLER_HOOK.replaceFirst(s, ""); s }
                    .takeIf { it.isNotEmpty() && it != "…" }
        )

    val descriptionTruncated get() = displayDescription.length < description.length

    // Ліниво й поза конструктором: розбір раз на екземпляр, а `equals`/`copy` не зачіпає.
    override val startInstant: Instant? by lazy { runCatching { Instant.parse(startsAt) }.getOrNull() }
    val endInstant: Instant? by lazy { runCatching { Instant.parse(endsAt) }.getOrNull() }

    /** Те саме правило, що й у відліку ([underway]): без кінця подія йде дві години. */
    fun isUnderway(now: Instant): Boolean = startInstant?.let { underway(it, endInstant, now) } ?: false

    /** Тривалістю, а не календарем: концерт з 23:00 до 02:00 — один вечір. */
    val isMultiDay: Boolean get() {
        val start = startInstant ?: return false
        val end = endInstant ?: return false
        return end - start > RUN_FROM
    }

    /** Кінець справжній. Одноденній афіші його здебільшого домальовує імпорт (`DEFAULT_HOURS`), і показувати його не можна. */
    val endKnown: Boolean get() = gathering != null || listing?.byOrganizer == true || isMultiDay

    fun hasStarted(now: Instant): Boolean = startInstant?.let { it <= now } ?: false

    fun hasEnded(now: Instant): Boolean = endInstant?.let { it <= now } ?: false

    fun isCurrent(now: Instant): Boolean = !hasEnded(now)

    fun activePromo(now: Instant): String? = promoCode?.takeIf { it.isNotBlank() && !isCalledOff }
        ?.takeIf { promoUntil?.let { until -> runCatching { Instant.parse(until) }.getOrNull() }?.let { it > now } == true }

    fun isListed(now: Instant): Boolean {
        val start = startInstant ?: return false
        val end = endInstant ?: return false
        return isListed(start, end, title, now)
    }

    companion object {
        const val LISTING_DESCRIPTION_PREVIEW = 200
        private val WHITESPACE = Regex("\\s+")
        /** «?» усередині назви («Що Нового?») не рахується: за ним «»», а не пробіл. */
        private val SELLER_HOOK = Regex("^[^.?!…]*[?!]+(?=\\s|$)\\s*")

        internal val RUN_FROM = 24.hours

        private val DROP_IN_FROM = 4.hours

        /** Лише разом із [DROP_IN_FROM]. Той самий список у `private.is_listed`. */
        private val DROP_IN = Regex("фест|fest|ярмар|маркет|market|базар|експо|expo|fair|виставк|форум|forum|саміт|summit|конференц|пікнік|picnic|толок|свято|день міста|ринок")

        /** Сеанс пропонуємо до початку, прокат і одноденний ярмарок — до кінця. Дзеркало серверної `private.is_listed`. */
        fun isListed(start: Instant, end: Instant, title: String, now: Instant): Boolean =
            end > now && (start > now || end - start > RUN_FROM ||
                (end - start > DROP_IN_FROM && DROP_IN.containsMatchIn(title.lowercase())))
    }
}

data class Gathering(
    val organizerId: String,
    /** Порожній, поки нема публічного профілю: заміну підбирає UI. */
    val organizerName: String,
    val capacity: Int,
    val attendeeCount: Int,
    val joined: Boolean,
    val membership: Membership = Membership.NONE,
    val approvalRequired: Boolean = false,
    val minAge: Int = SafetyRules.MIN_SIGNUP_AGE,
    val maxAge: Int? = null,
    /** Сервер віддає лише організатору й підтвердженим, решті — null. */
    val contactUrl: String? = null,
    val companionOf: CompanionParent? = null,
    val pendingMeet: PendingMeet? = null,
    /** Гривні, точна. Null — безкоштовно. */
    val price: Int? = null,
    val payOnline: Boolean = false,
    val refundPolicy: RefundPolicy? = null,
    val prepay: Boolean = false,
    val linkOnly: Boolean = false,
    /** Адресу бачать лише організатор і підтверджені; решті сервер шле порожню ([Event.addressLocked]). */
    val addressHidden: Boolean = false,
    /** Поріг «Зберемо — проведемо» (docs/gathering.md). Null — звичайна подія. */
    val goal: GatherGoal? = null,
    /** Записані не через «Поряд», уже в [attendeeCount]. Сервер шле лише організатору, решті — 0. */
    val outside: Int = 0
) {
    val seatsLeft get() = (capacity - attendeeCount).coerceAtLeast(0)

    val isGathering get() = goal?.state == GatherState.GATHERING

    /** «Ще k» — те саме число, що на сайті: мінімум мінус лічильник місць, не менше 0. */
    val stillNeeded get() = goal?.let { (it.min - attendeeCount).coerceAtLeast(0) } ?: 0

    /** «Вже M» у тексті порога; null, поки нікого, як місця на корінці: «0/6» читається як «нікого» (docs/gathering.md). */
    val gatheredSoFar: Int? get() = attendeeCount.takeIf { it > 0 }

    val hasContact get() = !contactUrl.isNullOrBlank()
    val isFull get() = seatsLeft == 0
    val awaitingApproval get() = membership == Membership.REQUESTED

    val hasAgeLimit get() = minAge > SafetyRules.MIN_SIGNUP_AGE || maxAge != null

    val isScarce get() = attendeeCount > 0 && seatsLeft in 1..(capacity / SCARCITY_FRACTION).coerceAtLeast(MIN_SCARCE_SEATS)

    companion object {
        private const val SCARCITY_FRACTION = 5
        private const val MIN_SCARCE_SEATS = 3
    }
}

/** [by] — дедлайн рішення, ISO-8601. [GatherState.UNMET] завжди разом зі скасуванням події. */
data class GatherGoal(val min: Int, val by: String, val state: GatherState)

enum class GatherState(val key: String) {
    GATHERING("gathering"), GATHERED("gathered"), UNMET("unmet");

    companion object {
        fun fromKey(key: String?): GatherState? = entries.firstOrNull { it.key == key }
    }
}

/** [sourceName] обов'язкове: атрибуція — умова права показувати афішу (docs/event-ingestion.md §8). */
data class Listing(
    val sourceName: String,
    val canonicalUrl: String? = null,
    /** Null — джерело не сказало, а не «безкоштовно». */
    val priceMin: Double? = null,
    val isFree: Boolean? = null,
    val status: ImportStatus = ImportStatus.LIVE,
    val placeId: String? = null,
    val placeName: String? = null,
    val state: ListingState = ListingState.of(status),
    val previousStartsAt: String? = null,
    val checkedAt: String? = null,
    val offers: List<Offer> = emptyList(),
    /** Подія з кабінету без запису (`origin = 'partner'`): бейдж «Організатор · [sourceName]», а не «Афіша». */
    val byOrganizer: Boolean = false
) {
    val isWithdrawn get() = state != ListingState.SCHEDULED

    val isMoved get() = state == ListingState.SCHEDULED && previousStartsAt != null

    val hasSource get() = !canonicalUrl.isNullOrBlank()

    /** Анонс з Instagram закладу чи клубу (джерело `instagram`, tools/ingest/radar.py), часто без їхньої згоди:
     *  власнику показуємо, як забрати подію в кабінет або прибрати. */
    val fromInstagram get() = canonicalUrl?.let { INSTAGRAM.containsMatchIn(it) } == true

    /** Подія зі сторінки самого закладу (джерело `places`), і квитків ніхто інший не продає: музей часто має лише касу,
     *  тож «Купити квиток» було б неправдою. */
    val fromVenueSite get() = sellers.isNotEmpty() && sellers.all { it.sourceName == VENUE_SITE }

    val isOpenEntry get() = !hasSource && isFree == true

    val sellers: List<Offer>
        get() = offers.ifEmpty { listOf(Offer(sourceName, canonicalUrl, priceMin, isFree, live = !isWithdrawn)) }
            .filter { !it.url.isNullOrBlank() }

    val sellerReport: Offer? get() = if (isWithdrawn) null else offers.firstOrNull { it.reported != null }

    val needsAttention get() = isWithdrawn || isMoved || sellerReport != null

    /** Джерело самим іменем, без «Афіша ·»: на малому квитку поруч із ціною. */
    val sourceLabel: String get() = if (byOrganizer) sourceName else sellerNames

    val sellerNames: String
        get() = offers.filter { it.live }.map { it.sourceName }.distinct().ifEmpty { listOf(sourceName) }.joinToString(", ")
}

/** `event_sources.name` джерела `places` (tools/ingest/sources.py). */
private const val VENUE_SITE = "Сайт закладу"

internal val INSTAGRAM = Regex("^https://(www\\.)?instagram\\.com/")

data class Offer(
    val sourceName: String,
    val url: String?,
    val priceMin: Double? = null,
    val isFree: Boolean? = null,
    val live: Boolean = true,
    val reported: ListingState? = null
)

enum class ListingState(val key: String) {
    SCHEDULED("scheduled"), CANCELLED("cancelled"), POSTPONED("postponed"),
    /** «Не знайшли в продажу», а не невідоме значення сервера. */
    UNKNOWN("unknown");

    companion object {
        /** Невідоме значення — null, а не [UNKNOWN]: тоді вирішує `import_status`. */
        fun fromKey(key: String?): ListingState? = entries.firstOrNull { it.key == key }

        fun of(status: ImportStatus) = if (status == ImportStatus.WITHDRAWN) UNKNOWN else SCHEDULED
    }
}

data class CheckedLabel(val day: CheckedDay, val time: String, val date: String) {
    companion object {
        fun of(checkedAt: String?, now: Instant, zone: TimeZone): CheckedLabel? {
            val at = checkedAt?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return null
            val local = at.toLocalDateTime(zone)
            val today = now.toLocalDateTime(zone).date
            val day = when (local.date) {
                today -> CheckedDay.TODAY
                today.minus(DatePeriod(days = 1)) -> CheckedDay.YESTERDAY
                else -> CheckedDay.EARLIER
            }
            fun two(n: Int) = n.toString().padStart(2, '0')
            return CheckedLabel(day, "${two(local.hour)}:${two(local.minute)}", "${two(local.dayOfMonth)}.${two(local.monthNumber)}")
        }
    }
}

enum class CheckedDay { TODAY, YESTERDAY, EARLIER }

enum class Membership(val key: String) {
    NONE("none"), REQUESTED("requested"), APPROVED("approved");

    companion object {
        fun fromKey(key: String?): Membership = entries.firstOrNull { it.key == key } ?: NONE
    }
}

enum class EventStatus(val key: String) {
    PUBLISHED("published"), CANCELLED("cancelled"),
    HIDDEN("hidden"),
    UNKNOWN("");

    companion object {
        fun fromKey(key: String?): EventStatus = entries.firstOrNull { it != UNKNOWN && it.key == key } ?: UNKNOWN
    }
}

enum class EventOrigin(val key: String) {
    COMMUNITY("community"), IMPORT("import"), PARTNER("partner"),
    UNKNOWN("");

    companion object {
        fun fromKey(key: String?): EventOrigin = entries.firstOrNull { it != UNKNOWN && it.key == key } ?: UNKNOWN
    }
}

enum class ImportStatus(val key: String) {
    LIVE("live"), STALE("stale"), WITHDRAWN("withdrawn");

    companion object {
        fun fromKey(key: String?): ImportStatus = entries.firstOrNull { it.key == key } ?: LIVE
    }
}

data class Attendee(val userId: String, val name: String, val avatarUrl: String?)

data class Inviter(val name: String, val avatarUrl: String?)
data class CityResult(val name: String, val latitude: Double, val longitude: Double)

interface CityStore {
    fun read(): CityResult?
    fun write(city: CityResult, manual: Boolean)
    fun manual(): Boolean
}
data class EventDraft(
    val title: String, val description: String, val category: EventCategory?, val city: String,
    val address: String, val latitude: Double, val longitude: Double, val startsAt: String,
    val endsAt: String, val timeZone: String, val capacity: Int, val imageUrl: String? = null,
    val minAge: Int = SafetyRules.MIN_SIGNUP_AGE, val maxAge: Int? = null,
    val approvalRequired: Boolean = false,
    val contactUrl: String? = null,
    /**
     * Перше — обкладинка. Null — не чіпати: сервер лишає медіа, обкладинку бере з [imageUrl]. Список, навіть порожній, —
     * саме ці файли.
     */
    val media: List<DraftMedia>? = null,
    /**
     * Файли, з якими редактор відкрився з повних медіа ([EventEdit.draft]). Видаляється лише те, що звідси зникло з
     * [media]; доданого на сервері поза редактором не чіпаємо. Null — нічого не видаляємо.
     */
    val mediaBase: Set<String>? = null,
    /** Null — безкоштовно: правка ціну прибирає. */
    val price: Int? = null,
    val prepay: Boolean = false,
    val linkOnly: Boolean = false,
    val addressHidden: Boolean = false,
    /** Лише для аналітики `event_create`; на сервер не йде. */
    val template: String? = null
) {
    fun validate(now: String): List<DraftField> = buildList {
        if (title.trim().length !in EventRules.titleLength) add(DraftField.TITLE)
        if (description.trim().length !in EventRules.descriptionLength) add(DraftField.DESCRIPTION)
        if (category == null || category == EventCategory.UNKNOWN) add(DraftField.CATEGORY)
        if (city.isBlank() || address.isBlank()) add(DraftField.ADDRESS)
        if (!latitude.isFinite() || !longitude.isFinite() || latitude !in -90.0..90.0 || longitude !in -180.0..180.0) add(DraftField.LOCATION)
        if (capacity !in EventRules.capacity) add(DraftField.CAPACITY)
        val start = runCatching { Instant.parse(startsAt) }.getOrNull()
        val end = runCatching { Instant.parse(endsAt) }.getOrNull()
        val current = runCatching { Instant.parse(now) }.getOrNull()
        if (start == null || current == null || start <= current) add(DraftField.STARTS_AT)
        if (end == null || start == null || end <= start) add(DraftField.ENDS_AT)
        if (runCatching { TimeZone.of(timeZone) }.isFailure) add(DraftField.TIME_ZONE)
        if (imageUrl != null && !imageUrl.startsWith("https://")) add(DraftField.IMAGE_URL)
        if (!SafetyRules.isAgeLimit(minAge, maxAge)) add(DraftField.AGE_LIMITS)
        if (!ContactRules.isContactUrl(contactUrl)) add(DraftField.CONTACT_URL)
        // Окремого поля нема: платформи вже мають текст для IMAGE_URL.
        if ((media?.size ?: 0) > MediaRules.MAX_ITEMS) add(DraftField.IMAGE_URL)
        if (price != null && price !in EventRules.price) add(DraftField.PRICE)
    }
}
