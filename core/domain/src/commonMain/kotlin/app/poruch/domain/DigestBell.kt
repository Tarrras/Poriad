package app.poruch.domain

import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.atTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/**
 * Дзвоник на стрічці тижня (docs/digest-bell.md): [stop] 0 — неділя ввечері, 1 — понеділок зранку, 2 — понеділок ввечері …
 * 13 — неділя зранку. Сервер тримає ті самі числа (`private.bell_from`).
 */
data class DigestBell(val stop: Int) {
    val evening: Boolean get() = stop % 2 == 0
    val hour: Int get() = if (evening) EVENING_HOUR else MORNING_HOUR

    /** 1 — понеділок … 7 — неділя. */
    val day: Int get() = if (stop == 0) SUNDAY else (stop + 1) / 2

    /** Коли дзвонить про тиждень, що починається [monday]. */
    fun rings(monday: LocalDate, zone: TimeZone): Instant =
        monday.plus(if (stop == 0) -1 else day - 1, DateTimeUnit.DAY).atTime(hour, 0).toInstant(zone)

    /** Звідки розповідає: вечірній — із завтрашнього дня, ранковий — із сьогоднішнього, але не раніше, ніж за три години. */
    fun tells(monday: LocalDate, zone: TimeZone): Instant =
        if (evening) monday.plus(stop / 2, DateTimeUnit.DAY).atStartOfDayIn(zone)
        else monday.plus(day - 1, DateTimeUnit.DAY).atTime(MORNING_HOUR + LEAD_HOURS, 0).toInstant(zone)

    /** Понеділок тижня, про який він дзвонитиме наступного разу після [now]. */
    fun next(now: Instant, zone: TimeZone): LocalDate {
        val monday = mondayOf(now, zone)
        return if (rings(monday, zone) > now) monday else monday.plus(WEEK, DateTimeUnit.DAY)
    }

    companion object {
        const val STOPS = 14
        const val MORNING_HOUR = 10
        const val EVENING_HOUR = 18

        /** Більше двох на тиждень — уже набридання. */
        const val MAX = 2

        private const val LEAD_HOURS = 3
        private const val SUNDAY = 7
        internal const val WEEK = 7

        internal fun mondayOf(now: Instant, zone: TimeZone): LocalDate =
            now.toLocalDateTime(zone).date.let { it.minus(it.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY) }
    }
}

/** Слова про відрізок; до якого дня [UNTIL] — [DigestPeriod.untilDay]. */
enum class DigestWords { WEEK, THIS_WEEK, WEEKDAYS, WEEKEND, TWO_DAYS, TOMORROW, TODAY, UNTIL }

/** Про що каже дзвоник [bell]: усе правіше від нього до дзвоника [until], а без нього — до кінця неділі. */
data class DigestPeriod(val bell: DigestBell, val until: DigestBell? = null) {
    /** Їде в пуш, маршрут і метрики. Обидва перші — слова випущених застосунків. */
    val key: String
        get() = when (this) {
            WEEKEND -> "weekend"
            WEEKDAYS -> "weekdays"
            else -> listOfNotNull(bell.stop, until?.stop).joinToString("-")
        }

    /** 1 — понеділок … 7 — неділя: перший день, про який каже вже наступний дзвоник; 0 — його нема. */
    val untilDay: Int get() = until?.let { it.stop / 2 + 1 } ?: 0

    /** Слова на мить дзвінка: ними каже пуш. */
    val words: DigestWords
        get() = when {
            this == WEEKDAYS -> DigestWords.WEEKDAYS
            until != null -> DigestWords.UNTIL
            bell.stop == 0 -> DigestWords.WEEK
            bell.stop < WEEKEND.bell.stop -> DigestWords.THIS_WEEK
            bell.stop <= FRIDAY_EVENING -> DigestWords.WEEKEND
            bell.stop == FRIDAY_EVENING + 1 -> DigestWords.TWO_DAYS
            bell.stop == FRIDAY_EVENING + 2 -> DigestWords.TOMORROW
            else -> DigestWords.TODAY
        }

    /** Ті самі слова, коли екран відкрили пізніше за дзвінок (чи задовго до нього): «на тиждень» у середу — вже «цього тижня». */
    fun wordsAt(now: Instant, window: Pair<Instant, Instant>, zone: TimeZone): DigestWords {
        val today = now.toLocalDateTime(zone).date
        val first = window.first.toLocalDateTime(zone).date
        return when (words) {
            DigestWords.WEEK, DigestWords.THIS_WEEK -> if (today < DigestBell.mondayOf(window.first, zone)) DigestWords.WEEK else DigestWords.THIS_WEEK
            DigestWords.TWO_DAYS, DigestWords.TOMORROW, DigestWords.TODAY -> {
                val left = today.daysUntil(DigestBell.mondayOf(window.first, zone).plus(DigestBell.WEEK - 1, DateTimeUnit.DAY))
                when {
                    left == 0 -> DigestWords.TODAY
                    left == 1 -> if (first > today) DigestWords.TOMORROW else DigestWords.TWO_DAYS
                    else -> DigestWords.WEEKEND
                }
            }
            else -> words
        }
    }

    fun window(monday: LocalDate, zone: TimeZone): Pair<Instant, Instant> =
        bell.tells(monday, zone) to (until?.tells(monday, zone) ?: monday.plus(DigestBell.WEEK, DateTimeUnit.DAY).atStartOfDayIn(zone))

    companion object {
        private const val FRIDAY_EVENING = 10
        val WEEKEND = DigestPeriod(DigestBell(8))
        val WEEKDAYS = DigestPeriod(DigestBell(0), DigestBell(8))

        fun parse(key: String): DigestPeriod? = when (key) {
            "weekend" -> WEEKEND
            "weekdays" -> WEEKDAYS
            else -> key.split('-').map { it.toIntOrNull()?.takeIf { stop -> stop in 0 until DigestBell.STOPS } ?: return null }
                .takeIf { it.size <= 2 && it == it.sorted().distinct() }
                ?.let { DigestPeriod(DigestBell(it.first()), it.getOrNull(1)?.let(::DigestBell)) }
        }

        /** Кожен дзвоник каже до наступного, тож та сама подія не приходить двічі. */
        fun of(bells: List<DigestBell>): List<DigestPeriod> =
            bells.distinct().sortedBy { it.stop }.let { sorted -> sorted.mapIndexed { i, bell -> DigestPeriod(bell, sorted.getOrNull(i + 1)) } }
    }
}

/** Пів дня стрічки. [bell] — дзвоник, що про неї скаже (місце у списку), −1 — жоден. [mix] — події за жанрами. */
data class DigestCell(val bell: Int, val mix: List<Pair<EventCategory, Int>>)

/**
 * Стрічка тижня під дзвониками: [cells] — 15 половин доби від вечора неділі до вечора неділі. [digests] — перше сповіщення
 * кожного дзвоника в тому ж порядку; null — подій замало, і він промовчить.
 */
data class DigestWeek(val cells: List<DigestCell>, val digests: List<WeekendDigest?>)
