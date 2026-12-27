package app.poruch.domain

import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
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
    val startsAt: String? = null,
    /** Поїздка: «до Львова». */
    val tripTo: String? = null,
    /** «у суботу», коли подія не в день виїзду. */
    val eventDay: String? = null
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

    /** Null — людина моментів не обирала: діє здогад із вільного часу ([DigestRules.bells]). */
    fun digestBells(): List<DigestBell>? = null
    fun setDigestBells(bells: List<DigestBell>) {}

    fun digestAsks(): DigestAsks = DigestAsks()
    fun setDigestAsks(asks: DigestAsks) {}

    /** Нагадування «напередодні» останнього плану: подія → коли спрацьовує ([ReminderRules.told]). */
    fun eves(): Map<String, Long> = emptyMap()
    fun setEves(eves: Map<String, Long>) {}
}

/** «Не зараз» про дайджест — не «ніколи»: питаємо до [MAX] разів, не частіше ніж раз на [PAUSE]. Відповідь системі — остання. */
data class DigestAsks(val count: Int = 0, val lastAtEpochMillis: Long = 0) {
    fun due(now: Instant): Boolean =
        count < MAX && now.toEpochMilliseconds() - lastAtEpochMillis >= PAUSE.inWholeMilliseconds

    fun later(now: Instant) = DigestAsks(count + 1, now.toEpochMilliseconds())

    fun settled(now: Instant) = DigestAsks(MAX, now.toEpochMilliseconds())

    companion object {
        const val MAX = 3
        val PAUSE = 14.days
    }
}

/** Привід, з яким сервер обрав набір (docs/digest-angles.md). [TRIP] — поїздка: пуш веде на неї, а не в «Підбірку». */
enum class DigestAngle(val key: String) { RARE("rare"), NEAR("near"), FRESH("fresh"), GENRE("genre"), CITY("city"), TRIP("trip") }

/** Набір із пуша `digest`: [ids] — сеанси, які порахував сервер, [lead] — той, що названо. */
data class DigestSet(
    val period: DigestPeriod, val angle: DigestAngle, val genre: EventCategory?, val lead: String?, val ids: List<String>
)

/** Порядок — сила причини. */
enum class DigestReason { FOLLOWED, COMPANY, NEAR, ONE_NIGHT, FOR_YOU }

data class WeekendDigest(
    val city: String?,
    val count: Int,
    val titles: List<String>,
    val fireAtEpochMillis: Long,
    val week: Int,
    val period: DigestPeriod = DigestPeriod.WEEKEND,
    val lead: String? = null,
    val reasons: List<DigestReason> = emptyList(),
    val followName: String? = null,
    val personal: Boolean = false,
    /** Котрий із дзвоників, від 0. */
    val slot: Int = 0
) {
    /** Перший дзвоник — 1–4, другий — 11–14. */
    val id: Int get() = week + slot * SLOT_OFFSET

    companion object {
        const val SLOT_OFFSET = 10

        /** Сповіщення випущених версій періоду не несуть: у них 1–4 — вихідні, 11–14 — будні. */
        fun periodOf(id: Int) = if (id > SLOT_OFFSET) DigestPeriod.WEEKDAYS else DigestPeriod.WEEKEND
        fun weekOf(id: Int) = id % SLOT_OFFSET
        val ids: List<Int> get() = (0 until DigestBell.MAX).flatMap { slot -> (1..DigestRules.WEEKS).map { it + slot * SLOT_OFFSET } }
    }
}

/** Подія «Підбірки»: [at] — сеанс, за яким вона стоїть у своєму дні, [more] — решта її сеансів у вікні після нього. */
data class CollectionEntry(val entry: EventIndexEntry, val at: Instant, val more: List<Instant> = emptyList())

/** День стрічки «Підбірки»; порожній усередині вікна лишається, з країв — ні. */
data class CollectionDay(val date: LocalDate, val entries: List<CollectionEntry>)

/**
 * Набір дайджесту на момент відкриття ([DigestRules.collection]). [entries] — за часом; [lead] — та, яку назвав би пуш.
 * [later] — частина набору вже минула («ще встигнете»). [city] — події вікна без смаку, що ще не почались.
 * [set] — набір із пуша сервера ([DigestRules.picked]). [words] — як назвати період зараз.
 */
data class DigestCollection(
    val period: DigestPeriod,
    val from: Instant,
    val to: Instant,
    val entries: List<CollectionEntry>,
    val days: List<CollectionDay>,
    val lead: CollectionEntry?,
    val reasons: List<DigestReason>,
    val followName: String?,
    val personal: Boolean,
    val later: Boolean,
    val city: Int,
    val words: DigestWords,
    val set: DigestSet? = null
) {
    val count get() = entries.size

    /** Більше [FULL_DAYS] днів — стислі плитки з днем тижня. */
    val compact get() = days.size > FULL_DAYS

    /** Жанри набору, від найбільшого. */
    val mix: List<Pair<EventCategory, Int>>
        get() = entries.groupingBy { it.entry.category }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }

    companion object {
        const val FULL_DAYS = 4
    }
}

object DigestRules {
    const val MIN_EVENTS = 3

    const val TITLES = 2

    const val REASONS = 2

    const val WEEKS = 4

    private const val WEEK_DAYS = 7
    private const val SET_DAYS_FROM = 6

    /** Доки людина не рухала дзвоника: про вихідні — у четвер, а кому вільно в будні — ще й у неділю ввечері. */
    fun bells(times: List<TimeSlot>): List<DigestBell> {
        val weekdays = TimeSlot.WEEKDAY_DAY in times || TimeSlot.WEEKDAY_EVENING in times
        val weekend = TimeSlot.WEEKEND_DAY in times || TimeSlot.WEEKEND_EVENING in times
        return buildList {
            if (weekdays) add(DigestPeriod.WEEKDAYS.bell)
            if (weekend || !weekdays) add(DigestPeriod.WEEKEND.bell)
        }
    }

    /**
     * Сповіщення кожного дзвоника на [WEEKS] тижнів уперед. Подія рахується, якщо хоч один її сеанс у вікні
     * ([DigestPeriod.window]) й у вільному слоті.
     */
    fun plan(pool: DigestPool, bells: List<DigestBell>, now: Instant, zone: TimeZone): List<WeekendDigest> =
        DigestPeriod.of(bells).flatMapIndexed { slot, period ->
            val first = period.bell.next(now, zone)
            (1..WEEKS).mapNotNull { week -> pool.digest(period, first.plus(WEEK_DAYS * (week - 1), DateTimeUnit.DAY), zone, week, slot) }
        }

    /**
     * Стрічка під [bells] у тому порядку, як їх поставлено: половини доби, про які дзвоник скаже, — з першого ж його
     * сповіщення, решта — найближчі сім днів.
     */
    fun week(pool: DigestPool, bells: List<DigestBell>, now: Instant, zone: TimeZone): DigestWeek {
        val owner = IntArray(CELLS) { -1 }
        val mix = List(CELLS) { mutableMapOf<EventCategory, Int>() }
        fun put(cell: Int, category: EventCategory) { mix[cell][category] = (mix[cell][category] ?: 0) + 1 }
        val digests = arrayOfNulls<WeekendDigest>(bells.size)
        val periods = DigestPeriod.of(bells)
        periods.forEachIndexed { slot, period ->
            val place = bells.indexOf(period.bell)
            val monday = period.bell.next(now, zone)
            val (from, to) = period.window(monday, zone)
            for (cell in firstCell(period.bell) until (period.until?.let(::firstCell) ?: CELLS)) owner[cell] = place
            pool.told(from, to).first.forEach { (entry, at) -> put(cell(at, zone), entry.category) }
            digests[place] = pool.digest(period, monday, zone, week = 1, slot = slot)
        }
        val lit = periods.firstOrNull()?.let { firstCell(it.bell) } ?: CELLS
        pool.told(now, now + WEEK_DAYS.days).first.forEach { (entry, at) -> cell(at, zone).let { if (it < lit) put(it, entry.category) } }
        return DigestWeek(List(CELLS) { DigestCell(owner[it], mix[it].entries.sortedBy { e -> e.key.ordinal }.map { e -> e.key to e.value }) }, digests.toList())
    }

    private const val CELLS = DigestBell.STOPS + 1

    private fun firstCell(bell: DigestBell) = if (bell.evening) bell.stop + 1 else bell.stop

    /** 1 — понеділок удень, 2 — ввечері … 14 — неділя ввечері; нульова, вечір перед тижнем, завжди порожня. */
    private fun cell(at: Instant, zone: TimeZone): Int {
        val local = at.toLocalDateTime(zone)
        return local.dayOfWeek.isoDayNumber * 2 - if (local.hour >= TimeSlot.EVENING_FROM_HOUR) 0 else 1
    }

    /**
     * Вільний час звужує лише ту частину тижня, про яку людина казала: без будніх слотів у будні лишаються вечори, без
     * вихідних — вихідні цілком. Пʼятничний вечір — уже вихідні, хоч слот і будній. Дзеркало — `digest_due`.
     */
    internal fun fits(entry: EventIndexEntry, at: Instant, chosen: Set<TimeSlot>): Boolean {
        val slot = TasteRanking.slotAt(at, entry.timeZone)
        if (slot in chosen) return true
        return when (slot) {
            TimeSlot.WEEKEND_DAY, TimeSlot.WEEKEND_EVENING -> TimeSlot.WEEKEND_DAY !in chosen && TimeSlot.WEEKEND_EVENING !in chosen
            TimeSlot.WEEKDAY_EVENING -> TimeSlot.WEEKDAY_DAY !in chosen || TasteRanking.dayAt(at, entry.timeZone) == DayOfWeek.FRIDAY
            else -> false
        }
    }

    /** Вікно [period], що ще не скінчилось; щойно дзвоник озвався про наступний тиждень — той тиждень. */
    fun window(period: DigestPeriod, now: Instant, zone: TimeZone): Pair<Instant, Instant> {
        val monday = DigestBell.mondayOf(now, zone)
        val next = monday.plus(WEEK_DAYS, DateTimeUnit.DAY)
        val current = period.window(monday, zone)
        return if (now >= current.second || now >= period.bell.rings(next, zone)) period.window(next, zone) else current
    }

    /**
     * «Підбірка»: той самий набір, що рахує пуш ([plan]), на момент відкриття й лише з сеансів, що ще не почались. Нічого
     * не лишилось — наступне вікно. Подія стоїть у дні першого такого сеансу. [near] питаємо лише про події набору.
     */
    fun collection(
        period: DigestPeriod, index: List<EventIndexEntry>, now: Instant, zone: TimeZone, taste: Taste = Taste(),
        followed: Map<String, String> = emptyMap(), near: (EventIndexEntry) -> Boolean = { false }
    ): DigestCollection {
        val window = window(period, now, zone)
        val current = collection(period, window, index, now, zone, taste, followed, near)
        if (current.entries.isNotEmpty()) return current
        return collection(period, window(period, window.second, zone), index, now, zone, taste, followed, near)
    }

    private fun collection(
        period: DigestPeriod, bounds: Pair<Instant, Instant>, index: List<EventIndexEntry>, now: Instant, zone: TimeZone, taste: Taste,
        followed: Map<String, String>, near: (EventIndexEntry) -> Boolean
    ): DigestCollection {
        val (from, to) = bounds
        val chosen = taste.times.toSet()
        val inWindow = index.mapNotNull { entry ->
            entry.sessions.mapNotNull { it.startInstant }.ifEmpty { listOfNotNull(entry.startInstant) }
                .filter { it >= from && it < to }.sorted().takeIf { it.isNotEmpty() }?.let { entry to it }
        }
        val city = inWindow.count { (_, times) -> times.last() >= now }
        val window = inWindow.mapNotNull { (entry, times) ->
            if (!taste.curates(entry.category)) return@mapNotNull null
            times.filter { fits(entry, it, chosen) }.takeIf { it.isNotEmpty() }?.let { entry to it }
        }
        val live = window.mapNotNull { (entry, times) ->
            val ahead = times.filter { it >= now }
            if (ahead.isEmpty()) null else CollectionEntry(entry, ahead.first(), ahead.drop(1))
        }
        val mine = mine(live.map { it.entry }, taste, followed).mapTo(HashSet()) { it.id }
        val personal = mine.size >= MIN_EVENTS
        val shown = (if (personal) live.filter { it.entry.id in mine } else live).sortedBy { it.at }
        val whole = if (personal) mine(window.map { it.first }, taste, followed).size else window.size
        val nearIds = shown.filter { near(it.entry) }.mapTo(HashSet()) { it.entry.id }
        val lead = lead(shown.map { it.entry }, taste, followed, nearIds)
        return DigestCollection(
            period, from, to, shown, days(shown, zone),
            lead?.let { (entry, _) -> shown.first { it.entry.id == entry.id } }, lead?.second.orEmpty(),
            lead?.first?.let { followed[it.id] }, personal, later = whole > shown.size, city = city,
            words = period.wordsAt(now, bounds, zone)
        )
    }

    /**
     * «Підбірка» з пуша сервера: саме ті події, які він порахував, що ще не почались і досі в афіші [index]. Жодної —
     * звичайна [collection]. Менше [SET_DAYS_FROM] подій чи понад тиждень — без днів: короткий набір видно одним списком.
     */
    fun picked(
        set: DigestSet, index: List<EventIndexEntry>, now: Instant, zone: TimeZone, taste: Taste = Taste(),
        followed: Map<String, String> = emptyMap(), near: (EventIndexEntry) -> Boolean = { false }
    ): DigestCollection {
        val base = collection(set.period, index, now, zone, taste, followed, near)
        val ids = set.ids.toHashSet()
        val shown = index.mapNotNull { entry ->
            val sessions = entry.sessions.map { it.id to it.startInstant }.ifEmpty { listOf(entry.id to entry.startInstant) }
            if (entry.representedIds.none { it in ids } && sessions.none { it.first in ids }) return@mapNotNull null
            val ahead = sessions.mapNotNull { (id, at) -> at?.takeIf { it >= now }?.let { id to it } }.sortedBy { it.second }
            val at = (ahead.firstOrNull { it.first in ids } ?: ahead.firstOrNull())?.second ?: return@mapNotNull null
            CollectionEntry(entry, at, ahead.map { it.second }.filter { it > at && it < base.to })
        }.sortedBy { it.at }
        if (shown.isEmpty()) return base
        val lead = shown.firstOrNull { (entry) -> set.lead in entry.representedIds || entry.sessions.any { it.id == set.lead } } ?: shown.first()
        val reasons = reasons(lead.entry, followed, if (near(lead.entry)) setOf(lead.entry.id) else emptySet()).take(REASONS)
        val days = days(shown, zone).takeIf { shown.size >= SET_DAYS_FROM && it.size <= WEEK_DAYS }.orEmpty()
        return base.copy(
            entries = shown, days = days, lead = lead,
            reasons = reasons.ifEmpty { listOf(DigestReason.FOR_YOU).filter { TasteRanking.matches(lead.entry, taste) } },
            followName = followed[lead.entry.id], personal = false, later = false, set = set
        )
    }

    /** Від першого дня з подією до останнього; порожній усередині лишається. */
    private fun days(entries: List<CollectionEntry>, zone: TimeZone): List<CollectionDay> {
        val byDay = entries.groupBy { it.at.toLocalDateTime(zone).date }
        val last = byDay.keys.maxOrNull() ?: return emptyList()
        return generateSequence(byDay.keys.min()) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it <= last }
            .map { CollectionDay(it, byDay[it].orEmpty()) }.toList()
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

/** Афіша, з якої кажуть дзвоники; індекс уже склеєний і ранжований за смаком. Сеанси розібрано й просіяно вільним часом один раз, тож під пальцем рахується миттю. */
class DigestPool(
    index: List<EventIndexEntry>, private val city: String?, private val taste: Taste = Taste(),
    private val followed: Map<String, String> = emptyMap(), private val near: Set<String> = emptySet()
) {
    private val entries = taste.times.toSet().let { chosen ->
        index.filter { taste.curates(it.category) }.mapNotNull { entry ->
            entry.sessions.mapNotNull { it.startInstant }.ifEmpty { listOfNotNull(entry.startInstant) }
                .filter { DigestRules.fits(entry, it, chosen) }.sorted().takeIf { it.isNotEmpty() }?.let { entry to it }
        }
    }

    /** Події вікна з першим їхнім сеансом у ньому; true — самі «для вас». */
    internal fun told(from: Instant, to: Instant): Pair<List<Pair<EventIndexEntry, Instant>>, Boolean> {
        val window = entries.mapNotNull { (entry, times) -> times.firstOrNull { it >= from && it < to }?.let { entry to it } }
        val mine = DigestRules.mine(window.map { it.first }, taste, followed).mapTo(HashSet()) { it.id }
        return if (mine.size >= DigestRules.MIN_EVENTS) window.filter { it.first.id in mine } to true else window to false
    }

    internal fun digest(period: DigestPeriod, monday: LocalDate, zone: TimeZone, week: Int, slot: Int): WeekendDigest? {
        val (from, to) = period.window(monday, zone)
        val (told, personal) = told(from, to)
        if (told.size < DigestRules.MIN_EVENTS) return null
        val shown = told.map { it.first }
        val lead = DigestRules.lead(shown, taste, followed, near)
        return WeekendDigest(
            city, shown.size, shown.take(DigestRules.TITLES).map { it.title }, period.bell.rings(monday, zone).toEpochMilliseconds(), week, period,
            lead?.first?.title, lead?.second.orEmpty(), lead?.first?.let { followed[it.id] }, personal, slot
        )
    }
}

object ReminderRules {
    val LEAD = 1.hours

    const val SAVED_HOUR = 18

    /** iOS тримає лише 64 локальних сповіщення на застосунок, ще до 8 — дайджести. */
    const val MAX_SCHEDULED = 52

    /** [covered] — збережені, яким «за годину» зайве: вже нагадали ввечері ([told]) або нагадає квиток ([tickets]). */
    fun plan(
        events: List<Event>,
        savedIds: Collection<String>,
        userId: String?,
        enabled: Boolean,
        now: Instant,
        zone: TimeZone,
        covered: Set<String> = emptySet(),
        /** Події збережених поїздок: їм нагадує поїздка ([trips]). */
        trips: Set<String> = emptySet()
    ): List<EventReminder> {
        if (!enabled) return emptyList()
        val saved = savedIds.toSet()
        return events.asSequence()
            .filter { it.isPublished && it.id !in trips }
            .mapNotNull { event ->
                val start = event.startInstant ?: return@mapNotNull null
                // Одне нагадування на подію: «йду» сильніше за закладку.
                val hourBefore = EventReminder(event.id, event.title, event.address, (start - LEAD).toEpochMilliseconds())
                val reminder = when {
                    userId != null && event.concerns(userId) -> hourBefore
                    event.id in saved -> {
                        val local = start.toLocalDateTime(zone)
                        val fireAt = local.date.minus(1, DateTimeUnit.DAY).atTime(SAVED_HOUR, 0).toInstant(zone)
                        val at = clock(local)
                        if (fireAt > now) hourBefore.copy(fireAtEpochMillis = fireAt.toEpochMilliseconds(), tomorrowAt = at)
                        else hourBefore.takeIf { event.id !in covered }
                    }
                    else -> null
                }
                reminder?.takeIf { it.fireAtEpochMillis > now.toEpochMilliseconds() }
            }
            .sortedBy { it.fireAtEpochMillis }
            .take(MAX_SCHEDULED)
            .toList()
    }

    /**
     * Нагадування «напередодні» минулого плану ([ReminderPreferenceStore.eves]), що вже спрацювали: план рахується знову на
     * кожне відкриття, і без них тап по вечірньому ставив би ще одне, за годину. За дві доби така подія вже минула.
     */
    fun told(eves: Map<String, Long>, now: Instant): Map<String, Long> =
        eves.filterValues { it <= now.toEpochMilliseconds() && it > (now - 2.days).toEpochMilliseconds() }

    /** Id з [TICKET_PREFIX]: окремо від нагадування про збережену афішу, і тап відкриває квиток. */
    fun tickets(
        tickets: List<WalletTicket>, enabled: Boolean, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()
    ): List<EventReminder> {
        if (!enabled) return emptyList()
        return tickets.mapNotNull { ticket ->
            val start = ticket.startInstant ?: return@mapNotNull null
            val local = start.toLocalDateTime(zone)
            val at = clock(local)
            EventReminder(TICKET_PREFIX + ticket.id, ticket.title, ticket.place.orEmpty(), (start - LEAD).toEpochMilliseconds(), startsAt = at)
                .takeIf { it.fireAtEpochMillis > now.toEpochMilliseconds() }
        }
    }

    const val TICKET_PREFIX = "ticket:"

    /** Напередодні виїзду о 18:00 і в день відкриття продажу о 09:00, за Києвом. Без [SavedTrip.stands] мовчить. */
    fun trips(saved: List<SavedTrip>, enabled: Boolean, now: Instant): List<EventReminder> {
        if (!enabled) return emptyList()
        return saved.filter { it.stands }.flatMap { item ->
            val trip = item.trip
            val departs = tripTime(trip.out.departsAt) ?: return@flatMap emptyList()
            val start = tripTime(trip.event.startsAt) ?: return@flatMap emptyList()
            fun reminder(prefix: String, day: LocalDate, hour: Int) = EventReminder(
                prefix + trip.event.id, trip.event.title, trip.event.place.orEmpty(),
                day.atTime(hour, 0).toInstant(TRIP_ZONE).toEpochMilliseconds(), tripTo = trip.city.to
            )
            val eve = reminder(TRIP_PREFIX, departs.date.minus(1, DateTimeUnit.DAY), SAVED_HOUR).copy(
                tomorrowAt = clock(departs), startsAt = clock(start),
                eventDay = if (start.date == departs.date) null else when (start.dayOfWeek) {
                    DayOfWeek.SATURDAY -> "у суботу"
                    DayOfWeek.SUNDAY -> "у неділю"
                    else -> null
                }
            )
            // Пізніший із двох днів: квитки потрібні в обидва боки.
            val sale = listOfNotNull(trip.out.saleFrom, item.chosenBack?.run?.saleFrom)
                .mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.maxOrNull()
            listOfNotNull(eve, sale?.let { reminder(TRIP_SALE_PREFIX, it, SALE_HOUR) })
        }.filter { it.fireAtEpochMillis > now.toEpochMilliseconds() }
    }

    /** Коли поїздка нагадає напередодні («Нагадаємо в пʼятницю о 18:00»); null — вже не нагадає. */
    fun tripEve(saved: SavedTrip, enabled: Boolean, now: Instant): Long? =
        eveMoment(saved.trip)?.takeIf { enabled && it > now && tripCovers(saved) }?.toEpochMilliseconds()

    /**
     * Поїздка глушить звичайні нагадування про подію, лише якщо її власне напередодні було чи буде показане: вона жива
     * й збережена раніше за той момент.
     */
    fun tripCovers(saved: SavedTrip): Boolean {
        if (!saved.stands) return false
        val eve = eveMoment(saved.trip) ?: return false
        return runCatching { Instant.parse(saved.savedAt) < eve }.getOrDefault(false)
    }

    private fun eveMoment(trip: Trip): Instant? =
        tripTime(trip.out.departsAt)?.date?.minus(1, DateTimeUnit.DAY)?.atTime(SAVED_HOUR, 0)?.toInstant(TRIP_ZONE)

    const val TRIP_PREFIX = "trip:"
    const val TRIP_SALE_PREFIX = "trip-sale:"
    private const val SALE_HOUR = 9

    private fun clock(time: LocalDateTime) = "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"

    private fun Event.concerns(userId: String): Boolean {
        val room = gathering ?: return false
        return room.joined || room.organizerId == userId
    }
}
