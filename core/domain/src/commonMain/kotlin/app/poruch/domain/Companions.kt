package app.poruch.domain

import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

data class CompanionCard(
    val id: String,
    val meetAt: String,
    val timeZone: String,
    val meetNote: String?,
    val capacity: Int,
    val attendeeCount: Int,
    val membership: Membership,
    val mine: Boolean
) {
    val isFull get() = attendeeCount >= capacity
}

data class CompanionParent(
    val id: String,
    val title: String,
    val startsAt: String? = null
)

data class PendingMeet(val proposedAt: String, val decideBy: String)

/** Сервер (`create_companion`) тримає ті самі правила. */
object CompanionRules {
    const val NOTE_MAX = 140
    const val MIN_CAPACITY = 2
    const val MAX_CAPACITY = 8
    val capacity = MIN_CAPACITY..MAX_CAPACITY
    const val DEFAULT_CAPACITY = 4
    const val STEP_MINUTES = 15

    private val MEET_WINDOW = 3.hours
    private val DEFAULT_LEAD = 30.minutes
    private val STEP = STEP_MINUTES.minutes

    fun canOffer(event: Event, now: Instant): Boolean {
        val listing = event.listing ?: return false
        return event.isPublished && !listing.isWithdrawn && event.startInstant?.let { it > now } == true
    }

    /** Та сама сітка, що в `move_companion`. Порівнюємо моменти: сервер пише «+00:00», а [meetTimes] — «Z». */
    fun canMoveTo(startsAt: String, meetAt: String, now: Instant): Boolean {
        val meet = runCatching { Instant.parse(meetAt) }.getOrNull() ?: return false
        return meetTimes(startsAt, now).any { Instant.parse(it) == meet }
    }

    fun meetTimes(startsAt: String, now: Instant): List<String> {
        val start = runCatching { Instant.parse(startsAt) }.getOrNull() ?: return emptyList()
        val steps = (MEET_WINDOW / STEP).toInt()
        return (steps downTo 0).map { start - STEP * it }.filter { it > now }.map { it.toString() }
    }

    fun defaultMeetAt(startsAt: String, now: Instant): String? {
        val times = meetTimes(startsAt, now)
        val start = runCatching { Instant.parse(startsAt) }.getOrNull() ?: return null
        return times.firstOrNull { it == (start - DEFAULT_LEAD).toString() } ?: times.firstOrNull()
    }

    fun validate(startsAt: String, meetAt: String, note: String?, capacity: Int, now: Instant): List<DraftField> = buildList {
        val start = runCatching { Instant.parse(startsAt) }.getOrNull()
        val meet = runCatching { Instant.parse(meetAt) }.getOrNull()
        if (start == null || meet == null || meet <= now || meet > start || meet < start - MEET_WINDOW) add(DraftField.STARTS_AT)
        if ((note?.trim()?.length ?: 0) > NOTE_MAX) add(DraftField.DESCRIPTION)
        if (capacity !in CompanionRules.capacity) add(DraftField.CAPACITY)
    }
}
