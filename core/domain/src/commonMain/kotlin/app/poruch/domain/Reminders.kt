package app.poruch.domain

import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.atTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** [tomorrowAt] — «19:00» у нагадуванні напередодні про збережену; null — «за годину». */
data class EventReminder(
    val eventId: String,
    val title: String,
    val address: String,
    val fireAtEpochMillis: Long,
    val tomorrowAt: String? = null,
    /** Квиток: «19:40». Текст «Початок о …», а не «за годину»: без точних будильників Android ставить його раніше. */
    val startsAt: String? = null
)

/** Отримує повний список і сама вирішує, що скасувати; порожній — нічого не нагадувати. */
interface ReminderScheduler {
    fun replace(reminders: List<EventReminder>)

    /** Новий план замінює весь старий, порожній знімає. */
    fun replaceDigests(digests: List<WeekendDigest>)
}

interface ReminderPreferenceStore {
    fun enabled(): Boolean
    fun setEnabled(enabled: Boolean)

    fun digestEnabled(): Boolean
    fun setDigestEnabled(enabled: Boolean)
}

enum class DigestKind(val key: String) { WEEKDAYS("weekdays"), WEEKEND("weekend") }

/** Порядок — сила причини. */
enum class DigestReason { FOLLOWED, COMPANY, NEAR, ONE_NIGHT, FOR_YOU }

data class WeekendDigest(
    val city: String?,
    val count: Int,
    val titles: List<String>,
    val fireAtEpochMillis: Long,
    val week: Int,
    val kind: DigestKind = DigestKind.WEEKEND,
    val lead: String? = null,
    val reasons: List<DigestReason> = emptyList(),
    val followName: String? = null,
    val personal: Boolean = false
) {
    /** Вихідні — 1–4, будні — 11–14. Старі версії знали лише 1–4, тож ті — вихідні. */
    val id: Int get() = week + if (kind == DigestKind.WEEKDAYS) WEEKDAYS_OFFSET else 0

    companion object {
        const val WEEKDAYS_OFFSET = 10
        fun kindOf(id: Int) = if (id > WEEKDAYS_OFFSET) DigestKind.WEEKDAYS else DigestKind.WEEKEND
        fun weekOf(id: Int) = id % WEEKDAYS_OFFSET
    }
}

object DigestRules {
    const val WEEKEND_HOUR = 18
    const val WEEKDAYS_HOUR = 17

    const val MIN_EVENTS = 3

    const val TITLES = 2

    const val REASONS = 2

    const val WEEKS = 4

    fun kinds(times: List<TimeSlot>): List<DigestKind> {
        val weekdays = TimeSlot.WEEKDAY_DAY in times || TimeSlot.WEEKDAY_EVENING in times
        val weekend = TimeSlot.WEEKEND_DAY in times || TimeSlot.WEEKEND_EVENING in times
        return buildList {
            if (weekend || !weekdays) add(DigestKind.WEEKEND)
            if (weekdays) add(DigestKind.WEEKDAYS)
        }
    }

    fun weekdaysOnly(times: List<TimeSlot>) = DigestKind.WEEKEND !in kinds(times)

    /**
     * Вихідні — четвер о [WEEKEND_HOUR] про пт 17:00 – пн 00:00; будні — понеділок о [WEEKDAYS_HOUR] про пн 17:00 – пт 17:00.
     * Подія рахується, якщо хоч один її сеанс у вікні й у вільному слоті. [index] уже склеєний і ранжований за смаком.
     */
    fun plan(
        index: List<EventIndexEntry>, city: String?, enabled: Boolean, now: Instant, zone: TimeZone,
        taste: Taste = Taste(), followed: Map<String, String> = emptyMap(), near: Set<String> = emptySet()
    ): List<WeekendDigest> {
        if (!enabled) return emptyList()
        val starts = index.filter { taste.curates(it.category) }.map { entry ->
            entry to entry.sessions.map { it.startsAt }.ifEmpty { listOf(entry.startsAt) }
                .mapNotNull { runCatching { Instant.parse(it) }.getOrNull() }
        }
        return kinds(taste.times).flatMap { plan(it, starts, city, now, zone, taste, followed, near) }
    }

    private fun plan(
        kind: DigestKind, starts: List<Pair<EventIndexEntry, List<Instant>>>, city: String?, now: Instant, zone: TimeZone,
        taste: Taste, followed: Map<String, String>, near: Set<String>
    ): List<WeekendDigest> {
        val (day, hour) = if (kind == DigestKind.WEEKEND) DayOfWeek.THURSDAY to WEEKEND_HOUR else DayOfWeek.MONDAY to WEEKDAYS_HOUR
        val today = now.toLocalDateTime(zone).date
        var first = today.plus((day.isoDayNumber - today.dayOfWeek.isoDayNumber + 7) % 7, DateTimeUnit.DAY)
        if (first.atTime(hour, 0).toInstant(zone) <= now) first = first.plus(7, DateTimeUnit.DAY)
        val chosen = taste.times.toSet()
        val weekendChosen = TimeSlot.WEEKEND_DAY in chosen || TimeSlot.WEEKEND_EVENING in chosen
        return (1..WEEKS).mapNotNull { week ->
            val fireDay = first.plus(7 * (week - 1), DateTimeUnit.DAY)
            val fireAt = fireDay.atTime(hour, 0).toInstant(zone)
            val (from, to) = if (kind == DigestKind.WEEKEND) {
                val friday = fireDay.plus(1, DateTimeUnit.DAY)
                friday.atTime(TimeSlot.EVENING_FROM_HOUR, 0).toInstant(zone) to friday.plus(3, DateTimeUnit.DAY).atStartOfDayIn(zone)
            } else {
                fireAt to fireDay.plus(4, DateTimeUnit.DAY).atTime(TimeSlot.EVENING_FROM_HOUR, 0).toInstant(zone)
            }
            val window = starts.filter { (entry, times) ->
                times.any { at ->
                    if (at < from || at >= to) return@any false
                    val slot = TasteRanking.slotAt(at, entry.timeZone)
                    when (kind) {
                        // Пʼятничний вечір — уже вихідні, хоч слот і будній.
                        DigestKind.WEEKEND -> !weekendChosen || slot == TimeSlot.WEEKDAY_EVENING || slot in chosen
                        DigestKind.WEEKDAYS -> slot in chosen
                    }
                }
            }.map { it.first }
            if (window.size < MIN_EVENTS) return@mapNotNull null
            val mine = mine(window, taste, followed)
            val personal = mine.size >= MIN_EVENTS
            val shown = if (personal) mine else window
            val lead = lead(shown, taste, followed, near)
            WeekendDigest(
                city, shown.size, shown.take(TITLES).map { it.title }, fireAt.toEpochMilliseconds(), week, kind,
                lead?.first?.title, lead?.second.orEmpty(), lead?.first?.let { followed[it.id] }, personal
            )
        }
    }

    fun mine(window: List<EventIndexEntry>, taste: Taste, followed: Map<String, String>): List<EventIndexEntry> =
        window.filter { it.category in taste.interests || it.id in followed }

    fun lead(
        window: List<EventIndexEntry>, taste: Taste, followed: Map<String, String>, near: Set<String> = emptySet()
    ): Pair<EventIndexEntry, List<DigestReason>>? {
        val matching = TasteRanking.matching(window, taste).map { it.id }.toSet()
        val candidates = if (matching.isEmpty()) window else window.filter { it.id in matching || it.id in followed }
        val best = candidates.map { it to reasons(it, followed, near) }.maxByOrNull { it.second.size } ?: return null
        if (best.second.isNotEmpty()) return best.first to best.second.take(REASONS)
        return if (TasteRanking.matches(best.first, taste)) best.first to listOf(DigestReason.FOR_YOU) else null
    }

    private fun reasons(entry: EventIndexEntry, followed: Map<String, String>, near: Set<String>) = buildList {
        if (entry.id in followed) add(DigestReason.FOLLOWED)
        if (entry.companyCount > 0) add(DigestReason.COMPANY)
        if (entry.id in near) add(DigestReason.NEAR)
        if (entry.origin == EventOrigin.IMPORT && entry.sessions.size <= 1) add(DigestReason.ONE_NIGHT)
    }
}

object ReminderRules {
    val LEAD = 1.hours

    const val SAVED_HOUR = 18

    /** iOS тримає лише 64 локальних сповіщення на застосунок, ще до 8 — дайджести. */
    const val MAX_SCHEDULED = 52

    fun plan(
        events: List<Event>,
        savedIds: Collection<String>,
        userId: String?,
        enabled: Boolean,
        now: Instant,
        zone: TimeZone
    ): List<EventReminder> {
        if (!enabled) return emptyList()
        val saved = savedIds.toSet()
        return events.asSequence()
            .filter { it.isPublished }
            .mapNotNull { event ->
                val start = event.startInstant ?: return@mapNotNull null
                // Одне нагадування на подію: «йду» сильніше за закладку.
                val reminder = when {
                    userId != null && event.concerns(userId) -> EventReminder(event.id, event.title, event.address, (start - LEAD).toEpochMilliseconds())
                    event.id in saved -> {
                        val local = start.toLocalDateTime(zone)
                        val fireAt = local.date.minus(1, DateTimeUnit.DAY).atTime(SAVED_HOUR, 0).toInstant(zone)
                        val at = "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
                        EventReminder(event.id, event.title, event.address, fireAt.toEpochMilliseconds(), at)
                    }
                    else -> null
                }
                reminder?.takeIf { it.fireAtEpochMillis > now.toEpochMilliseconds() }
            }
            .sortedBy { it.fireAtEpochMillis }
            .take(MAX_SCHEDULED)
            .toList()
    }

    /** Id з [TICKET_PREFIX]: окремо від нагадування про збережену афішу, і тап відкриває квиток. */
    fun tickets(
        tickets: List<WalletTicket>, enabled: Boolean, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()
    ): List<EventReminder> {
        if (!enabled) return emptyList()
        return tickets.mapNotNull { ticket ->
            val start = ticket.startInstant ?: return@mapNotNull null
            val local = start.toLocalDateTime(zone)
            val at = "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
            EventReminder(TICKET_PREFIX + ticket.id, ticket.title, ticket.place.orEmpty(), (start - LEAD).toEpochMilliseconds(), startsAt = at)
                .takeIf { it.fireAtEpochMillis > now.toEpochMilliseconds() }
        }
    }

    const val TICKET_PREFIX = "ticket:"

    private fun Event.concerns(userId: String): Boolean {
        val room = gathering ?: return false
        return room.joined || room.organizerId == userId
    }
}
