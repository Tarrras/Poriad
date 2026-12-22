package app.poruch.domain

import kotlin.time.Instant
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.toLocalDateTime

/** [answered] відрізняє «без уподобань» від «ще не питали». */
data class Taste(
    val interests: List<EventCategory> = emptyList(),
    val times: List<TimeSlot> = emptyList(),
    val crowd: Crowd = Crowd.ANY,
    val answered: Boolean = false,
    /** Акаунт, з яким синхронізовано [interests]. Null — відповіді гостя: їх отримує перший порожній акаунт. */
    val interestsOwner: String? = null,
    /** Null — не питали або пропустили. */
    val purpose: Purpose? = null
) {
    val isBlank get() = interests.isEmpty() && times.isEmpty() && crowd == Crowd.ANY

    /** Порядок [TasteRanking] залежить лише від цього: роль, «відповів» і власник його не міняють. */
    fun ranksLike(other: Taste) = interests == other.interests && times == other.times && crowd == other.crowd

    /** Кіно й дитяче — лише тим, хто їх обрав: інакше вони заливають добірки. Мапа, фільтр і пошук показують їх усім. */
    fun curates(category: EventCategory) =
        (category != EventCategory.CINEMA && category != EventCategory.KIDS) || category in interests

    /** Обрані інтереси плюс жанри з дій ([TasteRanking.felt]); той самий об'єкт, коли нового нема. */
    fun with(felt: List<EventCategory>): Taste {
        val extra = felt.filterNot { it in interests }
        return if (extra.isEmpty()) this else copy(interests = interests + extra)
    }
}

/** Вільний час у місцевому часі події. [key] — у сховищі пристрою. */
enum class TimeSlot(val key: String) {
    WEEKDAY_DAY("weekday_day"), WEEKDAY_EVENING("weekday_evening"),
    WEEKEND_DAY("weekend_day"), WEEKEND_EVENING("weekend_evening");

    companion object {
        const val EVENING_FROM_HOUR = 17

        fun fromKey(key: String): TimeSlot? = entries.firstOrNull { it.key == key }
    }
}

/** Бажаний розмір компанії. Пороги — місткість події, а не кількість учасників. */
enum class Crowd(val key: String) {
    INTIMATE("intimate"), MEDIUM("medium"), ANY("any");

    companion object {
        const val INTIMATE_UP_TO = 12
        const val MEDIUM_UP_TO = 40

        fun fromKey(key: String?): Crowd? = entries.firstOrNull { it.key == key }
    }
}

interface TasteStore {
    fun read(): Taste
    fun write(taste: Taste)
}

interface Rankable {
    val category: EventCategory
    val startsAt: String
    val timeZone: String
    val startInstant: Instant?
    val isCancelled: Boolean
    val roomCapacity: Int?
    val roomHasSeats: Boolean
    val companyCount: Int get() = 0
    /** Анонс від самого організатора, а не з афіші: за рівного балу йде першим. */
    val firsthand: Boolean get() = false
    /** Щабель з сервера (`discover_index`): 0 — закріплена, 1 — від організатора, 2 — афіша. Сильніший за смак. */
    val tier: Int get() = EventIndexEntry.LISTING_TIER
}

/** Бал, а не фільтр: лишається все, міняється лише порядок; скасоване — в кінець. */
object TasteRanking {
    const val INTEREST = 40
    const val TIME = 25
    const val CROWD = 15
    const val SEATS = 10
    const val COMPANY = 10
    const val SOON = 10
    const val SOON_HOURS = 72
    private const val CANCELLED = -1000

    fun score(event: Rankable, taste: Taste, now: Instant): Int {
        if (event.isCancelled) return CANCELLED
        var total = 0
        if (event.category in taste.interests) total += INTEREST
        if (slotOf(event) in taste.times) total += TIME
        if (fitsCrowd(event, taste.crowd)) total += CROWD
        if (event.roomHasSeats) total += SEATS
        if (event.companyCount > 0) total += COMPANY
        total += soonness(event, now)
        return total
    }

    /** Подія, що вже йде, — «зараз», як `greatest(starts_at, now())` на сервері. Нерозбірна дата — null, у кінець. */
    private fun interestingAt(event: Rankable, now: Instant): Instant? =
        event.startInstant?.let { if (it < now) now else it }

    fun <T : Rankable> rank(events: List<T>, taste: Taste, now: Instant): List<T> {
        // Бал і ключ раз на подію, а не в компараторі: розбір дати там коштував ~34 мс на головну.
        val keyed = events.map { Triple(it, if (taste.isBlank) 0 else score(it, taste, now), interestingAt(it, now)) }
        // Без відповідей бали однакові, тож скасоване опускає окремий ключ; з відповідями це робить CANCELLED.
        val first = if (taste.isBlank) compareBy<Triple<T, Int, Instant?>> { it.first.isCancelled }
                    else compareByDescending { it.second }
        // Не додавати thenBy { startsAt }: серед того, що вже йде, найдовший прокат знову стане першим.
        // sortedWith стабільне, рівні лишаються в порядку сервера.
        return keyed.sortedWith(compareBy<Triple<T, Int, Instant?>> { it.first.tier }.then(first)
            .then(compareBy { !it.first.firsthand }).then(compareBy(nullsLast()) { it.third })).map { it.first }
    }

    fun <T : Rankable> matching(events: List<T>, taste: Taste): List<T> = events.filter { matches(it, taste) }

    const val FELT_MIN = 2

    /**
     * Жанри, які людина показала ділом: [FELT_MIN] і більше закладок чи «Іду» одного жанру, найчастіші першими.
     * Дайджест, «Підбірка» й вхід у неї рахують з ними, тож пуш і екран не розходяться. Порядок афіші й сервер їх не
     * бачать.
     */
    fun felt(acted: List<EventCategory>): List<EventCategory> =
        acted.filter { it != EventCategory.UNKNOWN }.groupingBy { it }.eachCount().filterValues { it >= FELT_MIN }
            .entries.sortedByDescending { it.value }.map { it.key }

    /** Обрані жанри — фільтр, час — лише бал. Інакше «вашою» ставала будь-яка вечірня вистава для того, хто обрав
     *  вечори, і стос добивав театром (docs/flow-2026-12.md). Без жанрів — за часом. */
    fun matches(event: Rankable, taste: Taste): Boolean =
        !event.isCancelled && taste.curates(event.category) &&
            if (taste.interests.isNotEmpty()) event.category in taste.interests else slotOf(event) in taste.times

    fun slotAt(at: Instant, zoneId: String): TimeSlot = slotOf(at.toLocalDateTime(zoneOf(zoneId)))

    fun dayAt(at: Instant, zoneId: String): DayOfWeek = at.toLocalDateTime(zoneOf(zoneId)).dayOfWeek

    fun slotOf(event: Rankable): TimeSlot? {
        val local = event.startInstant?.toLocalDateTime(zoneOf(event.timeZone)) ?: return null
        return slotOf(local)
    }

    private fun slotOf(local: kotlinx.datetime.LocalDateTime): TimeSlot {
        val weekend = local.dayOfWeek.isoDayNumber >= 6
        val evening = local.hour >= TimeSlot.EVENING_FROM_HOUR
        return when {
            weekend && evening -> TimeSlot.WEEKEND_EVENING
            weekend -> TimeSlot.WEEKEND_DAY
            evening -> TimeSlot.WEEKDAY_EVENING
            else -> TimeSlot.WEEKDAY_DAY
        }
    }

    private fun fitsCrowd(event: Rankable, crowd: Crowd): Boolean {
        val capacity = event.roomCapacity ?: return false
        return when (crowd) {
            Crowd.INTIMATE -> capacity <= Crowd.INTIMATE_UP_TO
            Crowd.MEDIUM -> capacity in (Crowd.INTIMATE_UP_TO + 1)..Crowd.MEDIUM_UP_TO
            Crowd.ANY -> false
        }
    }

    private fun soonness(event: Rankable, now: Instant): Int {
        val start = event.startInstant ?: return 0
        val hours = (start - now).inWholeHours
        if (hours < 0 || hours > SOON_HOURS) return 0
        return (SOON * (SOON_HOURS - hours) / SOON_HOURS).toInt()
    }
}
