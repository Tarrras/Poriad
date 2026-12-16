package app.poruch.domain

import kotlin.time.Instant
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

/** Корінець: подія, де людина була підтвердженим учасником, або минулий квиток з гаманця ([eventId] null — без афіші). */
data class Stub(
    val id: String,
    val eventId: String?,
    val title: String,
    val category: EventCategory,
    val startsAt: Instant,
    val timeZone: String,
    val place: String?
) {
    val local: LocalDateTime by lazy { startsAt.toLocalDateTime(zoneOf(timeZone)) }

    /** «31.12» у поясі події: дата на корінці й у штампі. Застосунки не бачать kotlinx-datetime, тож беруть готовий рядок. */
    val dayMonth: String get() = "${local.dayOfMonth.toString().padStart(2, '0')}.${local.monthNumber.toString().padStart(2, '0')}"

    /** Квиток з гаманця, з якого корінець: його й відкривати. Null — корінець від зустрічі. */
    val ticketId: String? get() = if (id.startsWith(TICKET)) id.removePrefix(TICKET) else null

    internal companion object {
        const val TICKET = "ticket:"
    }
}

enum class PassLevel(val from: Int) {
    FIRST(1), REGULAR(5), SOUL(12), LEGEND(25);

    /** Номер рівня на пропуску: «Рівень 2». */
    val number: Int get() = ordinal + 1
}

enum class PassStamp { FIRST_STUB, EARLY_BIRD, NIGHT_SHIFT, BOTH_DAYS, CAME_BACK, FIVE_GENRES, HONEST_WORD, GATHERED }

/** [stub] — чим штамп заробили (для GATHERED — ваша зустріч, [done] — скільки прийшло); null, поки не заробили. */
data class StampProgress(val stamp: PassStamp, val done: Int, val goal: Int, val stub: Stub? = null) {
    val earned get() = done >= goal
}

data class ProfilePass(
    /** Найновіші першими. */
    val stubs: List<Stub> = emptyList(),
    val level: PassLevel? = null,
    val next: PassLevel? = PassLevel.FIRST,
    /** Стрічка під пропуском: [tapeFilled] з [tapeTotal] поділок до [next]. */
    val tapeTotal: Int = 1,
    val tapeFilled: Int = 0,
    /** Кожен з [PassRules.GENRES]: скільки корінців. */
    val genres: Map<EventCategory, Int> = emptyMap(),
    val stamps: List<StampProgress> = emptyList(),
    /** Фарба пропуску. */
    val color: EventCategory = EventCategory.SOCIAL
) {
    val toNext: Int get() = next?.let { it.from - stubs.size } ?: 0
    val genresSeen: Int get() = genres.count { it.value > 0 }
    val stampsEarned: Int get() = stamps.count { it.earned }
    fun genreCount(genre: EventCategory): Int = genres[genre] ?: 0
}

/** Гра профілю лише з того, що вже є на пристрої (docs/code/domain.md, «Профіль»). Бачить її лише сама людина. */
object PassRules {
    /** Як в онбордингу, без кіно: кіно не імпортуємо. */
    val GENRES: List<EventCategory> = EventCategory.selectable - EventCategory.CINEMA

    const val EARLY_BEFORE = 11
    const val NIGHT_FROM = 22
    const val MORNING_FROM = 5
    const val GENRES_GOAL = 5
    const val RATINGS_GOAL = 3
    const val GATHERED_GOAL = 3

    fun stubs(events: List<Event>, userId: String?, tickets: List<WalletTicket>, known: (String) -> Event?, now: Instant): List<Stub> {
        if (userId == null) return emptyList()
        val went = events.filter { event ->
            val room = event.gathering ?: return@filter false
            room.joined && room.organizerId != userId && event.hasEnded(now) && !event.isCancelled
        }
        val joined = went.mapNotNull { event ->
            Stub(event.id, event.id, event.displayTitle, event.category, event.startInstant ?: return@mapNotNull null, event.timeZone, event.placeLabel)
        }
        // Один похід — один корінець: «Йдемо разом» на афішу й квиток на ту саму афішу — це той самий вечір.
        val ids = went.flatMapTo(HashSet()) { listOfNotNull(it.id, it.gathering?.companionOf?.id) }
        // Присутність не перевірити ніяк. Квиток, доданий уже після події, — спогад, а не похід: не корінець.
        // Два квитки на ту саму подію (на двох людей) — теж один похід.
        val fromWallet = tickets.filter { it.isPast(now) && it.addedInTime() && (it.eventId == null || it.eventId !in ids) }
            .distinctBy { it.eventId ?: "${it.title.trim().lowercase()}@${it.startsAt}" }
            .mapNotNull { ticket ->
                val category = ticket.eventId?.let(known)?.category ?: EventCategory.UNKNOWN
                Stub(Stub.TICKET + ticket.id, ticket.eventId, ticket.title, category, ticket.startInstant ?: return@mapNotNull null, ticket.timeZone, ticket.place)
            }
        return (joined + fromWallet).sortedByDescending { it.startsAt }
    }

    fun pass(stubs: List<Stub>, ratings: Int, hosted: List<Event>, fallback: EventCategory): ProfilePass {
        val n = stubs.size
        val level = PassLevel.entries.lastOrNull { n >= it.from }
        val next = PassLevel.entries.firstOrNull { n < it.from }
        val from = level?.from ?: 0
        val genres = GENRES.associateWith { genre -> stubs.count { it.category == genre } }
        // Однакова кількість — фарба того жанру, де були останнім.
        val color = genres.filterValues { it > 0 }.keys
            .maxWithOrNull(compareBy<EventCategory> { genres.getValue(it) }.thenBy { genre -> -stubs.indexOfFirst { it.category == genre } })
            ?: fallback
        return ProfilePass(
            stubs = stubs, level = level, next = next,
            tapeTotal = next?.let { it.from - from } ?: 1, tapeFilled = if (next == null) 1 else n - from,
            genres = genres, stamps = stamps(stubs, genres, ratings, hosted), color = color
        )
    }

    /**
     * Найближча подія жанру, де людина ще не була; без корінців — з її інтересів. Лише жанри, які стрічка їй показує
     * ([Taste.curates]: дитяче — тим, хто його обрав). [events] — у порядку стрічки: те, що вже йде, — «зараз», і серед
     * рівних першою лишається та, що вище в стрічці.
     */
    fun nextGenre(pass: ProfilePass, events: List<Event>, taste: Taste, now: Instant): Event? {
        val open = events.filter { it.category in GENRES && taste.curates(it.category) && !it.isCalledOff && it.isListed(now) }
        val interests = taste.interests
        val wanted = if (pass.stubs.isEmpty()) open.filter { it.category in interests }.ifEmpty { open }
        else open.filter { pass.genreCount(it.category) == 0 }.let { fresh -> fresh.filter { it.category in interests }.ifEmpty { fresh } }
        return wanted.minByOrNull { event -> event.startInstant?.let { maxOf(it, now) } ?: Instant.DISTANT_FUTURE }
    }

    private fun stamps(stubs: List<Stub>, genres: Map<EventCategory, Int>, ratings: Int, hosted: List<Event>): List<StampProgress> {
        val oldest = stubs.asReversed()
        fun once(stamp: PassStamp, test: (Stub) -> Boolean) = oldest.firstOrNull(test).let { StampProgress(stamp, if (it != null) 1 else 0, 1, it) }

        val sundays = oldest.filter { it.local.dayOfWeek == DayOfWeek.SUNDAY }.mapTo(HashSet()) { it.local.date }
        val weekend = oldest.firstOrNull { sat ->
            sat.local.dayOfWeek == DayOfWeek.SATURDAY && sat.local.date.plus(DatePeriod(days = 1)) in sundays
        }
        val places = oldest.filter { !it.place.isNullOrBlank() }.groupBy { it.place!!.trim().lowercase() }.values
        val again = places.maxByOrNull { it.size }
        val seen = genres.count { it.value > 0 }
        val best = hosted.maxByOrNull { it.gathering?.attendeeCount ?: 0 }
        val came = best?.gathering?.attendeeCount ?: 0
        return listOf(
            once(PassStamp.FIRST_STUB) { true },
            once(PassStamp.EARLY_BIRD) { it.local.hour in MORNING_FROM until EARLY_BEFORE },
            once(PassStamp.NIGHT_SHIFT) { it.local.hour >= NIGHT_FROM || it.local.hour < MORNING_FROM },
            StampProgress(PassStamp.BOTH_DAYS, if (weekend != null) 1 else 0, 1, weekend),
            StampProgress(PassStamp.CAME_BACK, again?.size ?: 0, 2, again?.takeIf { it.size >= 2 }?.get(1)),
            StampProgress(PassStamp.FIVE_GENRES, seen, GENRES_GOAL),
            StampProgress(PassStamp.HONEST_WORD, ratings, RATINGS_GOAL),
            StampProgress(PassStamp.GATHERED, came, GATHERED_GOAL, best?.takeIf { came >= GATHERED_GOAL }?.let {
                Stub(it.id, it.id, it.displayTitle, it.category, it.startInstant ?: Instant.DISTANT_PAST, it.timeZone, it.placeLabel)
            })
        )
    }
}

private fun WalletTicket.addedInTime(): Boolean {
    val start = startInstant ?: return false
    val added = runCatching { Instant.parse(addedAt) }.getOrNull() ?: return false
    return added < start + WalletTicket.PAST_AFTER
}

internal fun zoneOf(id: String): TimeZone = runCatching { TimeZone.of(id) }.getOrDefault(TimeZone.currentSystemDefault())
