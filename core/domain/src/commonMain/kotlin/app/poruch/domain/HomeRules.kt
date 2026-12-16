package app.poruch.domain

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

enum class FeedSource { FOR_YOU, FOLLOWING, CITY }

data class FeedEntry(val event: Event, val source: FeedSource, val followName: String? = null)

enum class FeedFilterKind { ALL, TODAY, TOMORROW, WEEKEND, FREE, CATEGORY }

data class FeedFilter(val kind: FeedFilterKind = FeedFilterKind.ALL, val category: EventCategory? = null) {
    val isTime: Boolean get() = kind != FeedFilterKind.FREE && kind != FeedFilterKind.CATEGORY
}

data class YoursSlots(val plans: Int, val waiting: Boolean, val deck: Boolean, val dates: Int, val follows: Boolean) {
    val isEmpty: Boolean get() = plans == 0 && !waiting && !deck && dates == 0 && !follows
}

/** [selected] null — у межах вихідних нічого нема, панель ховається. [count] — усіх, [entries] — перші [HomeRules.DAY_LIMIT]. */
data class DayPanel(
    val chips: List<FeedFilter> = emptyList(),
    val selected: FeedFilter? = null,
    val entries: List<EventIndexEntry> = emptyList(),
    val count: Int = 0
)

object HomeRules {
    const val PERSONAL_LIMIT = 3

    const val YOURS_ROWS = 4

    /** Дати, що не влізли, видно на «Ви стежите», тож його рядок буває й без [follows]: місце під нього тримаємо заздалегідь. */
    fun yours(plans: Int, waiting: Boolean, deck: Boolean, dates: Int, follows: Boolean): YoursSlots {
        var left = YOURS_ROWS
        val shownPlans = minOf(plans, left).also { left -= it }
        val showsWaiting = (waiting && left > 0).also { if (it) left-- }
        val showsDeck = (deck && left > 0).also { if (it) left-- }
        val tail = follows || dates > minOf(left, RadarRules.HOME_ROWS)
        val shownDates = minOf(dates, RadarRules.HOME_ROWS, left - if (tail) 1 else 0).coerceAtLeast(0).also { left -= it }
        return YoursSlots(shownPlans, showsWaiting, showsDeck, shownDates, tail && left > 0)
    }

    const val FEED_PAGE = 10

    const val MIN_FILTERABLE = 6

    const val MIN_CATEGORY_CHIP = 4

    const val MAX_CATEGORY_CHIPS = 4

    const val HERO_COUNT = 3
    const val DAY_LIMIT = 5
    val DAY_KINDS = listOf(FeedFilterKind.TODAY, FeedFilterKind.TOMORROW, FeedFilterKind.WEEKEND, FeedFilterKind.FREE)

    const val PEOPLE_SECTION_MIN = 1

    /** Власник 30.11: події організаторів завжди вище за афішу — «З ким піти» над «Ваше», щойно є хоч одна. */
    const val PEOPLE_FIRST_MIN = 1

    const val PEOPLE_SECTION_MAX = 8

    const val COMPANY_MAX = 8

    fun company(index: List<EventIndexEntry>, skip: Set<String> = emptySet()): List<EventIndexEntry> =
        index.filter { it.companyCount > 0 && it.id !in skip }.sortedByDescending { it.companyCount }.take(COMPANY_MAX)

    private fun openRooms(forYou: List<Event>, city: List<Event>, following: List<Event>, skip: Set<String>): List<Event> {
        val seen = skip.toHashSet()
        return (forYou + city + following).filter { it.isOpenRoom && seen.add(it.id) }
    }

    private fun sourceOf(event: Event, picked: Set<String>, followed: Set<String>) = when (event.id) {
        in followed -> FeedSource.FOLLOWING
        in picked -> FeedSource.FOR_YOU
        else -> FeedSource.CITY
    }

    fun people(forYou: List<Event>, city: List<Event>, following: List<Event>, skip: Set<String> = emptySet()): List<FeedEntry> {
        val rooms = openRooms(forYou, city, following, skip)
        if (rooms.size < PEOPLE_SECTION_MIN) return emptyList()
        val picked = forYou.mapTo(HashSet()) { it.id }
        val followed = following.mapTo(HashSet()) { it.id }
        return rooms.take(PEOPLE_SECTION_MAX).map { FeedEntry(it, sourceOf(it, picked, followed)) }
    }

    /**
     * Три списки по колу; подія стоїть раз, там, де знайдена першою. [roomsFirst]: перші [HERO_COUNT] відкритих кімнат —
     * великі картки, решта перші в кожному колі; `false`, коли кімнати мають власну секцію ([people]). Наостанок — за
     * щаблем з сервера ([Rankable.tier], у [tiers] лише не-афіша): закріплені, потім від організаторів, потім афіша;
     * усередині щабля порядок кіл лишається. Фільтри й [skip] щабель не обходить.
     */
    fun feed(
        forYou: List<Event>, city: List<Event>, following: List<Event>,
        skip: Set<String> = emptySet(), roomsFirst: Boolean = true, tiers: Map<String, Int> = emptyMap()
    ): List<FeedEntry> {
        val followed = following.mapTo(HashSet()) { it.id }
        val picked = forYou.mapTo(HashSet()) { it.id }
        val rooms = if (roomsFirst) openRooms(forYou, city, following, skip) else emptyList()
        val seen = skip.toHashSet()
        val feed = ArrayList<FeedEntry>()
        fun add(event: Event): Boolean {
            if (!seen.add(event.id)) return false
            feed += FeedEntry(event, sourceOf(event, picked, followed))
            return true
        }
        rooms.forEach { if (feed.size < HERO_COUNT) add(it) }
        val lanes = listOf(rooms, forYou, city, following).map { it.iterator() }
        do {
            var added = false
            for (lane in lanes) {
                while (lane.hasNext()) {
                    if (add(lane.next())) { added = true; break }
                }
            }
        } while (added)
        return feed.sortedBy { tiers[it.event.id] ?: EventIndexEntry.LISTING_TIER }
    }

    fun isLead(event: Event, waiting: Boolean, now: Instant, zoneId: String): Boolean {
        if (event.isCancelled || event.hasEnded(now)) return false
        if (waiting) return true
        val start = event.startInstant ?: return false
        return start < range(FeedFilterKind.TOMORROW, now, TimeZone.of(zoneId)).second
    }

    fun timeChips(entries: List<FeedEntry>, now: Instant, zoneId: String): List<FeedFilter> {
        val kinds = narrowing(entries, listOf(FeedFilterKind.TODAY, FeedFilterKind.TOMORROW, FeedFilterKind.WEEKEND), now, zoneId)
        return if (kinds.isEmpty()) emptyList() else listOf(FeedFilter()) + kinds
    }

    fun chips(entries: List<FeedEntry>, now: Instant, zoneId: String): List<FeedFilter> {
        if (entries.size < MIN_FILTERABLE) return emptyList()
        val categories = entries.groupingBy { it.event.category }.eachCount().entries
            .filter { it.key != EventCategory.UNKNOWN && it.value >= MIN_CATEGORY_CHIP && it.value < entries.size }
            .sortedByDescending { it.value }.take(MAX_CATEGORY_CHIPS).map { FeedFilter(FeedFilterKind.CATEGORY, it.key) }
        return narrowing(entries, listOf(FeedFilterKind.FREE), now, zoneId) + categories
    }

    /** Лише за початком (прокат — будь-яким сеансом): кінця індекс не знає. */
    fun startingWithin(index: List<EventIndexEntry>, filter: FeedFilter, now: Instant, zoneId: String): List<EventIndexEntry> {
        if (!filter.isTime || filter.kind == FeedFilterKind.ALL) return emptyList()
        val (from, to) = range(filter.kind, now, TimeZone.of(zoneId))
        fun within(startsAt: String) = runCatching { Instant.parse(startsAt) }.getOrNull()?.let { it >= from && it < to } == true
        return index.filter { within(it.startsAt) || it.sessions.any { session -> within(session.startsAt) } }
    }

    /**
     * Панель дня в «Афіші»: що з афіші ще йде або почнеться в межах чипа (прокат — будь-яким сеансом), «Безкоштовні» —
     * безкоштовне сьогодні. Чип без подій не показуємо; обраний зник — береться перший. Число — з усього індексу.
     */
    fun dayPanel(index: List<EventIndexEntry>, requested: FeedFilter, now: Instant, zoneId: String): DayPanel {
        val zone = TimeZone.of(zoneId)
        val listings = index.filter { !it.isCommunity }
        val byKind = DAY_KINDS.associateWith { kind ->
            val (from, to) = range(kind, now, zone)
            val after = maxOf(from, now)
            listings.mapNotNull { entry ->
                if (kind == FeedFilterKind.FREE && !entry.free) return@mapNotNull null
                val start = entry.startInstant ?: return@mapNotNull null
                val end = entry.minutes?.let { start + it.minutes }
                val on = if (end != null) start < to && end > after else start >= after && start < to
                val session = entry.sessions.firstNotNullOfOrNull { session ->
                    session.startInstant?.takeIf { it >= after && it < to }
                }
                // Почалось до цієї доби (виставка тижнями) — після тих, що почнуться: інакше вона щодня перша.
                val key = session ?: if (on) (if (start >= from) start else to) else return@mapNotNull null
                entry to key
            }.sortedBy { it.second }.map { it.first }
        }
        val chips = DAY_KINDS.filter { byKind.getValue(it).isNotEmpty() }.map { FeedFilter(it) }
        val selected = requested.takeIf { it in chips } ?: chips.firstOrNull()
        val day = selected?.let { byKind.getValue(it.kind) }.orEmpty()
        return DayPanel(chips, selected, day.take(DAY_LIMIT), day.size)
    }

    private fun narrowing(entries: List<FeedEntry>, kinds: List<FeedFilterKind>, now: Instant, zoneId: String): List<FeedFilter> {
        if (entries.size < MIN_FILTERABLE) return emptyList()
        val zone = TimeZone.of(zoneId)
        return kinds.map { FeedFilter(it) }.filter { filter -> entries.count { matches(filter, it.event, now, zone) } in 1 until entries.size }
    }

    fun apply(entries: List<FeedEntry>, filter: FeedFilter, now: Instant, zoneId: String): List<FeedEntry> {
        if (filter.kind == FeedFilterKind.ALL) return entries
        val zone = TimeZone.of(zoneId)
        return entries.filter { matches(filter, it.event, now, zone) }
    }

    private fun matches(filter: FeedFilter, event: Event, now: Instant, zone: TimeZone): Boolean = when (filter.kind) {
        FeedFilterKind.ALL -> true
        // Кімната без ціни й не «Йдемо разом» на чужу афішу.
        FeedFilterKind.FREE -> event.isFreeToAttend
        FeedFilterKind.CATEGORY -> event.category == filter.category
        // Перетин з добою, а не початок: виставка, що йде, — і «сьогодні», і «завтра».
        else -> {
            val (from, to) = range(filter.kind, now, zone)
            val start = event.startInstant
            start != null && start < to && (event.endInstant ?: start) > from
        }
    }

    /** Межі чипа в поясі пристрою. Вихідні — як `DateFilter.WEEKEND`: з найближчої суботи (сьогодні, якщо вже вихідні) до понеділка. */
    private fun range(kind: FeedFilterKind, now: Instant, zone: TimeZone): Pair<Instant, Instant> {
        val today = now.toLocalDateTime(zone).date
        fun day(offset: Int) = today.plus(offset, DateTimeUnit.DAY).atStartOfDayIn(zone)
        val isoDay = today.dayOfWeek.isoDayNumber
        return when (kind) {
            FeedFilterKind.TOMORROW -> day(1) to day(2)
            FeedFilterKind.WEEKEND -> day((6 - isoDay).coerceAtLeast(0)) to day(8 - isoDay)
            else -> day(0) to day(1)
        }
    }
}
