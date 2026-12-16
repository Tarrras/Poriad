package app.poruch.domain

import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime

/** Відлік до початку, як `until()` сайту (site/js/live.js). Текст складає кожен застосунок. */
sealed interface Countdown {
    companion object {
        /** Великий квиток (головна, деталі, «Мої події») рахує дні вже за тиждень. */
        const val TICKET_DAYS = 7
    }

    /** Остання година: «за 42:15», оновлюється щосекунди. */
    data class Clock(val minutes: Int, val seconds: Int) : Countdown {
        val clock: String get() = "$minutes:${seconds.toString().padStart(2, '0')}"
    }

    /** До доби: «за 5 год 12 хв». */
    data class Hours(val hours: Int, val minutes: Int) : Countdown

    /** Далі за добу, лише коли дозволено [Event.countdown] `withinDays`: «за 3 дні». */
    data class Days(val days: Int) : Countdown

    /** Почалось і ще не скінчилось. */
    data object Underway : Countdown
}

/**
 * Null — відліку не показуємо: до початку не менше `withinDays` діб, подія скінчилась, скасована чи перенесена, або дата
 * не читається. Без кінця подія «йде» дві години, як на сайті.
 */
fun Event.countdown(now: Instant, withinDays: Int = 1): Countdown? {
    if (isCalledOff) return null
    val start = startInstant ?: return null
    val left = start - now
    if (left <= kotlin.time.Duration.ZERO) return if (underway(start, endInstant, now)) Countdown.Underway else null
    if (left >= withinDays.days) return null
    if (left >= 1.days) return Countdown.Days((left / 1.days).roundToInt())
    val minutes = left.inWholeMinutes.toInt()
    return if (left < 1.hours) Countdown.Clock(minutes, (left.inWholeSeconds % 60).toInt())
    else Countdown.Hours(minutes / 60, minutes % 60)
}

/**
 * Доріжка «Встигнути з» на мапі: хвилини від півночі сьогодні, від найближчих [STEP] хв до [LATEST], крок [STEP].
 * На [earliest] — «зараз» ([at] null).
 */
data class CatchWindow(val earliest: Int, val latest: Int, val dayStart: Instant) {
    fun at(minutes: Int): Instant? = if (minutes <= earliest) null else dayStart + minutes.coerceAtMost(latest).minutes

    companion object {
        const val STEP = 10
        const val LATEST = 23 * 60 + 30

        /** Null — сьогодні вже пізно ловити. */
        fun of(now: Instant, zone: TimeZone): CatchWindow? {
            val dayStart = now.toLocalDateTime(zone).date.atStartOfDayIn(zone)
            val passed = (now - dayStart).inWholeMinutes.toInt()
            val earliest = (passed + STEP - 1) / STEP * STEP
            return if (earliest >= LATEST) null else CatchWindow(earliest, LATEST, dayStart)
        }
    }
}

/** Йде зараз: від початку до кінця, без кінця — дві години. Одне правило для відліку й стовпів мапи. */
internal fun underway(start: Instant, end: Instant?, now: Instant) = start <= now && (end?.let { now < it } ?: (now - start < 2.hours))

/** Місця крапками, як `seatsHtml()` сайту: записані через «Поряд», записані поза ним, вільні, а за рискою черга. */
sealed interface SeatLayout {
    data class Dots(val viaPoriad: Int, val outside: Int, val free: Int, val queue: Int) : SeatLayout

    /** Понад [MAX_DOTS] місць крапки не читаються: смужка заповнення. */
    data class Meter(val taken: Int, val capacity: Int) : SeatLayout {
        val fraction: Float get() = taken.toFloat() / capacity
    }

    companion object {
        const val MAX_DOTS = 40
        const val MAX_QUEUE = 12

        /** [taken] уже містить [outside] (`attendee_count` з `offline_taken`). Null — у події нема місць. */
        fun of(taken: Int, outside: Int, capacity: Int, queue: Int = 0): SeatLayout? {
            if (capacity <= 0) return null
            val all = taken.coerceIn(0, capacity)
            if (capacity > MAX_DOTS) return Meter(all, capacity)
            val off = outside.coerceIn(0, all)
            return Dots(all - off, off, capacity - all, queue.coerceIn(0, MAX_QUEUE))
        }
    }
}

/** Розділи «Готовність квитка» у створенні: назва, коли, де, місця. */
enum class DraftPart {
    ABOUT, WHEN, PLACE, SEATS;

    companion object {
        /** [problems] — те, що редактор уже рахує для публікації. */
        fun ready(problems: Collection<DraftField>): List<DraftPart> =
            entries.filter { part -> problems.none { it.part == part } }
    }
}
