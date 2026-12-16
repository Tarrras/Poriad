package app.poruch.domain

import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

enum class MeetupTemplate(val key: String, val category: EventCategory, val seats: Int, val minutes: Int) {
    // Зустріч, а не жанр `cinema`: той для сеансів з імпорту й у добірки йде лише за інтересом.
    CINEMA("cinema", EventCategory.SOCIAL, 4, 150),
    BOARD_GAMES("board_games", EventCategory.GAMES, 6, 180),
    WALK("walk", EventCategory.OUTDOORS, 6, 120),
    COFFEE("coffee", EventCategory.FOOD, 4, 90),
    WORKSHOP("workshop", EventCategory.ART, 8, 120),
    SPORT("sport", EventCategory.SPORT, 8, 90);

    companion object {
        fun fromKey(key: String?): MeetupTemplate? = entries.firstOrNull { it.key == key }
    }
}

enum class QuickDayKind { TODAY, TOMORROW, WEEKEND }

data class QuickDay(val kind: QuickDayKind, val date: LocalDate) {
    val sunday get() = date.dayOfWeek == DayOfWeek.SUNDAY
}

object QuickEvent {
    const val DEFAULT_SEATS = 6
    const val DEFAULT_MINUTES = 120
    const val LARGE_SEATS = 30
    const val SMALL_SEATS = 12
    private val EVENING = LocalTime(19, 0)

    fun isLarge(capacity: Int) = capacity > LARGE_SEATS
    fun isSmall(capacity: Int) = capacity in 1..SMALL_SEATS

    fun title(current: String, previous: String?, label: String): String =
        if (current.isBlank() || current.trim() == previous) label else current

    fun isMore(field: DraftField) = field !in setOf(
        DraftField.TITLE, DraftField.ADDRESS, DraftField.LOCATION, DraftField.STARTS_AT, DraftField.CAPACITY
    )

    /** Жанр за словами в назві, поки людина пише: квиток фарбується сам. «Кіно вдома» — зустріч, не кінопоказ. */
    fun guessCategory(title: String): EventCategory? {
        val text = title.lowercase()
        return GUESS.firstOrNull { (words, _) -> words.containsMatchIn(text) }?.second
    }

    // Початок слова: «кав» не має знаходитись у «цікаво». Заглядання вперед: «кавер» — не кава, «малюк» — не малювання, «горизонт» — не гори.
    private fun word(stems: String) = Regex("(^|[^а-яіїєґ'’])($stems)")

    private val GUESS = listOf(
        word("настол|квіз|покер|мафі|ігр") to EventCategory.GAMES,
        word("біг|пробіж|футбол|волей|йог|велопро|трену") to EventCategory.SPORT,
        word("прогул|пікнік|парк|похід|гор(и|ах)(?![а-яіїєґ])|озер") to EventCategory.OUTDOORS,
        word("кав(?!ер)|вечер|сніда|піц|вин|їж") to EventCategory.FOOD,
        word("малю(?!к)|скетч|керамі|майстер|акварел") to EventCategory.ART,
        word("джем|кавер|гітар|співа|музик|вініл") to EventCategory.MUSIC,
        word("стендап|імпров|гумор") to EventCategory.COMEDY,
        word("кіно|фільм|серіал") to EventCategory.SOCIAL,
        word("діт|сімей|малюк") to EventCategory.KIDS,
        word("екскурс") to EventCategory.TOURS,
        word("лекці|доповід") to EventCategory.CONFERENCE
    )

    fun placeProblems(problems: List<DraftField>): List<DraftField> =
        if (DraftField.LOCATION in problems) problems - DraftField.ADDRESS else problems

    fun days(now: Long, zone: String): List<QuickDay> {
        val today = Instant.fromEpochMilliseconds(now).toLocalDateTime(zoneOf(zone)).date
        val weekend = generateSequence(today.plus(2, DateTimeUnit.DAY)) { it.plus(1, DateTimeUnit.DAY) }
            .first { it.dayOfWeek == DayOfWeek.SATURDAY || it.dayOfWeek == DayOfWeek.SUNDAY }
        return listOf(
            QuickDay(QuickDayKind.TODAY, today), QuickDay(QuickDayKind.TOMORROW, today.plus(1, DateTimeUnit.DAY)),
            QuickDay(QuickDayKind.WEEKEND, weekend)
        )
    }

    fun dayOf(start: Long, now: Long, zone: String): QuickDayKind? {
        val date = Instant.fromEpochMilliseconds(start).toLocalDateTime(zoneOf(zone)).date
        return days(now, zone).firstOrNull { it.date == date }?.kind
    }

    fun defaultStart(now: Long, zone: String): Long {
        val tz = zoneOf(zone)
        val today = Instant.fromEpochMilliseconds(now).toLocalDateTime(tz).date
        val tonight = LocalDateTime(today, EVENING).toInstant(tz)
        val start = if (tonight >= Instant.fromEpochMilliseconds(now) + 2.hours) tonight
        else LocalDateTime(today.plus(1, DateTimeUnit.DAY), EVENING).toInstant(tz)
        return start.toEpochMilliseconds()
    }

    fun startOn(day: QuickDay, current: Long?, now: Long, zone: String): Long {
        val tz = zoneOf(zone)
        val time = current?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(tz).time } ?: EVENING
        val start = LocalDateTime(day.date, LocalTime(time.hour, time.minute)).toInstant(tz)
        val soon = Instant.fromEpochMilliseconds(now) + 1.hours
        if (start >= soon) return start.toEpochMilliseconds()
        val local = soon.toLocalDateTime(tz)
        val full = LocalDateTime(local.date, LocalTime(local.hour, 0)).toInstant(tz)
        return (if (full >= soon) full else full + 1.hours).toEpochMilliseconds()
    }

    fun end(start: Long, previousStart: Long? = null, previousEnd: Long? = null, minutes: Int = DEFAULT_MINUTES): Long {
        val held = if (previousStart != null && previousEnd != null) previousEnd - previousStart else 0
        return start + if (held > 0) held else minutes.minutes.inWholeMilliseconds
    }

}
