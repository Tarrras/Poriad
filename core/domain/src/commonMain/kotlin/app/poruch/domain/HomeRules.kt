package app.poruch.domain

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.days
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

    const val GENRE_DAYS = 7
    const val GENRES = 6
    /** Плитки жанрів в «Афіші» стоять, поки інтересів менше за стільки. */
    const val GENRES_UNTIL = 3

    /**
     * Жанри міста на найближчі [GENRE_DAYS] днів за кількістю подій — плитки «Афіші», якими людина з малим смаком
     * одним тапом каже, що їй цікаво. Обрані лишаються серед плиток, навіть коли поза першими [GENRES]: щоб їх зняти.
     */
    fun genres(index: List<EventIndexEntry>, taste: Taste, now: Instant): List<Pair<EventCategory, Int>> {
        if (taste.interests.size >= GENRES_UNTIL) return emptyList()
        val until = now + GENRE_DAYS.days
        val counts = index.filter { entry ->
            !entry.isCancelled && taste.curates(entry.category) &&
                entry.sessions.mapNotNull { it.startInstant }.ifEmpty { listOfNotNull(entry.startInstant) }.any { it >= now && it < until }
        }.groupingBy { it.category }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }
        val top = counts.take(GENRES)
        return top + counts.drop(GENRES).filter { it.first in taste.interests }
    }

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

    /** Сітка «У місті» під панеллю дня: два ряди по три на широкому, три по два на телефоні. Решта — «Усі N». */

    const val CITY_CARDS = 6
    const val DAY_LIMIT = 5
    val DAY_KINDS = listOf(FeedFilterKind.TODAY, FeedFilterKind.TOMORROW, FeedFilterKind.WEEKEND, FeedFilterKind.FREE)

    const val PEOPLE_SECTION_MIN = 1

    /** Власник 30.11: події організаторів завжди вище за афішу — «З ким піти» над «Ваше», щойно є хоч одна. */
    const val PEOPLE_FIRST_MIN = 1

    const val PEOPLE_SECTION_MAX = 8

    const val COMPANY_MAX = 8

    fun company(index: List<EventIndexEntry>): List<EventIndexEntry> =
        index.filter { it.companyCount > 0 }.sortedByDescending { it.companyCount }.take(COMPANY_MAX)

    /** Скільки карток анонсів везе перше завантаження головної і кожен наступний шматок: з ними плитки настроїв знають ціни. */
    const val POSTS_PAGE = 48

    /**
     * «Від людей» під зустрічами: усі анонси з Instagram закладів і клубів міста (радар, [EventIndexEntry.firsthand]).
     * Спершу жанри з [interests], далі решта; усередині — по черзі з кожного жанру, найближчі першими, щоб перші картки
     * показали, що в місті різне, а не дев'ять вистав поспіль. Без тих, що вже стоять у рейці компанії ([skip]).
     * В «Афіші» вони лишаються.
     */
    fun posts(
        index: List<EventIndexEntry>, interests: List<EventCategory> = emptyList(), skip: Set<String> = emptySet()
    ): List<EventIndexEntry> {
        val (mine, rest) = index.filter { it.firsthand && it.id !in skip }.sortedWith(compareBy(nullsLast()) { it.startInstant })
            .groupBy { it.category }.values.partition { it.first().category in interests }
        return interleave(mine) + interleave(rest)
    }

    /** Плитки настроїв: спершу ті, де є жанри з [interests], далі більші. Усередині плитки — найближчі першими. */
    fun postMoods(posts: List<EventIndexEntry>, interests: List<EventCategory> = emptyList()): List<PostMoodGroup> =
        posts.groupBy(PostMood::of).map { (mood, entries) -> PostMoodGroup(mood, entries.sortedWith(compareBy(nullsLast()) { it.startInstant })) }
            .sortedWith(compareBy<PostMoodGroup> { group -> group.entries.none { it.category in interests } }.thenByDescending { it.entries.size })

    private fun <T> interleave(groups: List<List<T>>): List<T> =
        (0 until (groups.maxOfOrNull { it.size } ?: 0)).flatMap { round -> groups.mapNotNull { it.getOrNull(round) } }

    private fun sourceOf(event: Event, picked: Set<String>, followed: Set<String>) = when (event.id) {
        in followed -> FeedSource.FOLLOWING
        in picked -> FeedSource.FOR_YOU
        else -> FeedSource.CITY
    }

    /** Закріплена ([pinned]) — першою ще до обрізання: інакше кімната не з ваших жанрів випадала б за межу. */
    fun people(forYou: List<Event>, city: List<Event>, following: List<Event>, pinned: Set<String> = emptySet()): List<FeedEntry> {
        val seen = HashSet<String>()
        val rooms = (forYou + city + following).filter { it.isOpenRoom && seen.add(it.id) }
        if (rooms.size < PEOPLE_SECTION_MIN) return emptyList()
        val picked = forYou.mapTo(HashSet()) { it.id }
        val followed = following.mapTo(HashSet()) { it.id }
        return rooms.sortedBy { it.id !in pinned }.take(PEOPLE_SECTION_MAX).map { FeedEntry(it, sourceOf(it, picked, followed)) }
    }

    /**
     * «Афіша»: три списки по колу; подія стоїть раз, там, де знайдена першою. Кімнат тут нема ніяких — ні відкритих,
     * ні повних, ні закріплених: вони у світі «Від людей» ([people]). Наостанок — за щаблем з сервера ([Rankable.tier],
     * у [tiers] лише не-афіша): закріплені, потім від організаторів, потім афіша; усередині щабля порядок кіл лишається.
     * Фільтри й [skip] щабель не обходить.
     */
    fun feed(
        forYou: List<Event>, city: List<Event>, following: List<Event>,
        skip: Set<String> = emptySet(), tiers: Map<String, Int> = emptyMap()
    ): List<FeedEntry> {
        val followed = following.mapTo(HashSet()) { it.id }
        val picked = forYou.mapTo(HashSet()) { it.id }
        val seen = skip.toHashSet()
        val feed = ArrayList<FeedEntry>()
        fun add(event: Event): Boolean {
            if (event.isCommunity || !seen.add(event.id)) return false
            feed += FeedEntry(event, sourceOf(event, picked, followed))
            return true
        }
        val lanes = listOf(forYou, city, following).map { it.iterator() }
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
        return start < range(FeedFilterKind.TOMORROW, now, zoneOf(zoneId)).second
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
        val (from, to) = range(filter.kind, now, zoneOf(zoneId))
        fun within(start: Instant?) = start != null && start >= from && start < to
        return index.filter { within(it.startInstant) || it.sessions.any { session -> within(session.startInstant) } }
    }

    /**
     * Панель дня в «Афіші»: що з афіші ще йде або почнеться в межах чипа (прокат — будь-яким сеансом), «Безкоштовні» —
     * безкоштовне сьогодні. Чип без подій не показуємо; обраний зник — береться перший. Число — з усього індексу.
     */
    fun dayPanel(index: List<EventIndexEntry>, requested: FeedFilter, now: Instant, zoneId: String): DayPanel {
        val zone = zoneOf(zoneId)
        val listings = index.filter { !it.isCommunity }
        // Для чипів досить першого збігу; сортуємо лише обраний день.
        val chips = DAY_KINDS.filter { kind -> dayKey(kind, now, zone).let { key -> listings.any { key(it) != null } } }.map { FeedFilter(it) }
        val selected = requested.takeIf { it in chips } ?: chips.firstOrNull()
        val day = selected?.let { chip ->
            val key = dayKey(chip.kind, now, zone)
            listings.mapNotNull { entry -> key(entry)?.let { entry to it } }.sortedBy { it.second }.map { it.first }
        }.orEmpty()
        return DayPanel(chips, selected, day.take(DAY_LIMIT), day.size)
    }

    /** Ключ порядку в чипі; null — подія не в ньому. */
    private fun dayKey(kind: FeedFilterKind, now: Instant, zone: TimeZone): (EventIndexEntry) -> Instant? {
        val (from, to) = range(kind, now, zone)
        val after = maxOf(from, now)
        return key@{ entry ->
            if (kind == FeedFilterKind.FREE && !entry.free) return@key null
            val start = entry.startInstant ?: return@key null
            val end = entry.endInstant
            val on = if (end != null) start < to && end > after else start >= after && start < to
            val session = entry.sessions.firstNotNullOfOrNull { session ->
                session.startInstant?.takeIf { it >= after && it < to }
            }
            // Почалось до цієї доби (виставка тижнями) — після тих, що почнуться: інакше вона щодня перша.
            session ?: if (on) (if (start >= from) start else to) else null
        }
    }

    private fun narrowing(entries: List<FeedEntry>, kinds: List<FeedFilterKind>, now: Instant, zoneId: String): List<FeedFilter> {
        if (entries.size < MIN_FILTERABLE) return emptyList()
        val zone = zoneOf(zoneId)
        return kinds.map { FeedFilter(it) }.filter { filter -> matcher(filter, now, zone).let { match -> entries.count { match(it.event) } } in 1 until entries.size }
    }

    fun apply(entries: List<FeedEntry>, filter: FeedFilter, now: Instant, zoneId: String): List<FeedEntry> {
        if (filter.kind == FeedFilterKind.ALL) return entries
        val match = matcher(filter, now, zoneOf(zoneId))
        return entries.filter { match(it.event) }
    }

    private fun matcher(filter: FeedFilter, now: Instant, zone: TimeZone): (Event) -> Boolean = when (filter.kind) {
        FeedFilterKind.ALL -> { _ -> true }
        // Кімната без ціни й не «Йдемо разом» на чужу афішу.
        FeedFilterKind.FREE -> { event -> event.isFreeToAttend }
        FeedFilterKind.CATEGORY -> { event -> event.category == filter.category }
        // Перетин з добою, а не початок: виставка, що йде, — і «сьогодні», і «завтра».
        else -> {
            val (from, to) = range(filter.kind, now, zone)
            val match: (Event) -> Boolean = { event ->
                val start = event.startInstant
                start != null && start < to && (event.endInstant ?: start) > from
            }
            match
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
