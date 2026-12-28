package app.poruch.domain

import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** Рядок мапи: лише щоб поставити пін, дати бал і склеїти дублікат. Кожне нове поле множиться на кількість подій у місті. */
data class EventIndexEntry(
    val id: String,
    /** Null — адресу приховано від нас ([Event.addressLocked]): подія є в стрічці, але без мітки на мапі. */
    val latitude: Double?,
    val longitude: Double?,
    override val category: EventCategory,
    override val startsAt: String,
    override val timeZone: String,
    val title: String,
    val origin: EventOrigin,
    val source: String? = null,
    /** Null — кімнати немає, а не «місць нуль». */
    val capacity: Int? = null,
    val attendeeCount: Int = 0,
    val mergedWith: List<String> = emptyList(),
    /** Усі сеанси прокату за часом, включно з власним: заповнює [EventSeries], кінопрокат сервер віддає вже зібраним. */
    val sessions: List<EventSession> = emptyList(),
    override val companyCount: Int = 0,
    /** Назва кінотеатру лише в кіносеансу: за нею [TicketMatch] звіряє зал. */
    val place: String? = null,
    val pinned: Boolean = false,
    override val tier: Int = LISTING_TIER,
    /** Тривалість; null — сервер до `20261216120000` її не шле. */
    val minutes: Int? = null,
    /** [Event.isFreeToAttend]; сервер до `20261216130000` не шле, тоді false. */
    val free: Boolean = false
) : Rankable {
    val representedIds get() = listOf(id) + mergedWith

    val sessionCount get() = maxOf(sessions.size, 1)

    val otherSessionCount get() = maxOf(sessions.size - 1, 0)

    val isSeries get() = sessions.size > 1

    val isCommunity get() = origin == EventOrigin.COMMUNITY

    override val firsthand get() = source == ORGANIZER_SOURCE

    val seatsLeft get() = capacity?.let { (it - attendeeCount).coerceAtLeast(0) }
    val isFull get() = seatsLeft == 0

    /** Сервер кладе в індекс лише `status='published'`. */
    override val isCancelled get() = false
    override val roomCapacity get() = capacity
    override val roomHasSeats get() = seatsLeft?.let { it > 0 } == true

    // Розбір один раз на рядок: правила головної, смаку й мапи читають його в циклах і компараторах.
    override val startInstant: Instant? by lazy { runCatching { Instant.parse(startsAt) }.getOrNull() }

    val endInstant: Instant? get() = minutes?.let { startInstant?.plus(it.minutes) }

    /** [Event.isMultiDay]: година відкриття на мітці виставки, що йде місяць, лише плутає. */
    val isMultiDay: Boolean get() = minutes?.let { it.minutes > Event.RUN_FROM } == true

    /** Як [Countdown.Underway]: стовп над міткою. Без тривалості (старий сервер) — дві години від початку. */
    fun isUnderway(now: Instant): Boolean {
        val start = startInstant ?: return false
        return underway(start, endInstant, now)
    }

    /** [block] від точки мітки; null — мітки нема. */
    inline fun <T> located(block: (latitude: Double, longitude: Double) -> T): T? =
        block(latitude ?: return null, longitude ?: return null)

    companion object {
        /** Slug джерела в `event_sources`: події з Instagram організатора за його згодою (`tools/ingest/radar.py`). */
        const val ORGANIZER_SOURCE = "instagram"

        /** Щабель афіші — останній ([Rankable.tier]). */
        const val LISTING_TIER = 2
    }
}

fun Event.asIndexEntry() = EventIndexEntry(
    id = id, latitude = latitude.takeUnless { addressLocked }, longitude = longitude.takeUnless { addressLocked }, category = category,
    startsAt = startsAt, timeZone = timeZone, title = title,
    origin = if (isCommunity) EventOrigin.COMMUNITY else EventOrigin.IMPORT,
    source = listing?.sourceName,
    capacity = gathering?.capacity, attendeeCount = gathering?.attendeeCount ?: 0,
    minutes = endInstant?.let { end -> startInstant?.let { (end - it).inWholeMinutes.toInt() } },
    free = isFreeToAttend
)

data class DiscoveryPage(
    val index: List<EventIndexEntry>,
    val total: Int,
    val truncated: Boolean,
    val cards: List<Event>
) {
    companion object {
        val Empty = DiscoveryPage(emptyList(), 0, false, emptyList())
    }
}

data class EventSession(
    val id: String,
    val startsAt: String,
    val timeZone: String,
    /** З індексу не приходить: лише для відкритої події, яку зняли ([EventSeries.sessionsOf]). */
    val cancelled: Boolean = false
) {
    val startInstant: Instant? by lazy { runCatching { Instant.parse(startsAt) }.getOrNull() }
}
