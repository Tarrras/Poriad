package app.poruch.domain

import kotlin.test.*
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus

class DigestRulesTest {
    private val kyiv = TimeZone.of("Europe/Kyiv")
    // Середа, 23 вересня 2026, полудень у Києві. Четвер — 24-го, пʼятниця — 25-го, вихідні — 26–27-го.
    private val wednesday = Instant.parse("2026-09-23T09:00:00Z")
    private val thursdayFire = Instant.parse("2026-09-24T15:00:00Z").toEpochMilliseconds()

    private fun entry(
        id: String, startsAt: String, sessions: List<String> = emptyList(), origin: EventOrigin = EventOrigin.IMPORT,
        category: EventCategory = EventCategory.GAMES, company: Int = 0
    ) = EventIndexEntry(
        id = id, latitude = 50.45, longitude = 30.52, category = category,
        startsAt = startsAt, timeZone = "Europe/Kyiv", title = "Подія $id", origin = origin,
        sessions = sessions.mapIndexed { i, s -> EventSession("$id-$i", s, "Europe/Kyiv") }, companyCount = company
    )

    /** [bells] null — людина дзвоника не рухала. */
    private fun plan(
        index: List<EventIndexEntry>, city: String? = "Київ", now: Instant = wednesday, taste: Taste = Taste(),
        followed: Map<String, String> = emptyMap(), bells: List<Int>? = null
    ) = DigestRules.plan(DigestPool(index, city, taste, followed), bells?.map(::DigestBell) ?: DigestRules.bells(taste.times), now, kyiv)

    private val weekend = listOf(
        entry("a", "2026-09-26T10:00:00Z"),
        entry("b", "2026-09-27T16:00:00Z"),
        entry("c", "2026-09-25T21:30:00Z") // субота, 00:30 за Києвом
    )

    /** [count] подій на суботу [saturday] (YYYY-MM-DD), полудень за Києвом. */
    private fun saturday(saturday: String, count: Int) = (1..count).map { entry("$saturday-$it", "${saturday}T09:00:00Z") }

    @Test fun weekendFiresThursdayAtSixAndCountsFridayEvening() {
        val fridayDay = entry("fri-day", "2026-09-25T13:00:00Z") // 16:00 за Києвом — ще робота
        val fridayEvening = entry("fri-eve", "2026-09-25T17:00:00Z") // 20:00
        val monday = entry("mon", "2026-09-27T21:00:00Z") // понеділок, 00:00 за Києвом
        val digest = plan(weekend + fridayDay + fridayEvening + monday).single()
        assertEquals(DigestPeriod.WEEKEND, digest.period)
        assertEquals(4, digest.count)
        assertEquals(listOf("Подія a", "Подія b"), digest.titles)
        assertEquals(thursdayFire, digest.fireAtEpochMillis)
        assertEquals("Київ", digest.city)
        assertEquals(1, digest.week)
    }

    @Test fun runCountsWhenAnySessionFallsInTheWindow() {
        val run = entry("run", "2026-09-24T16:00:00Z", listOf("2026-09-24T16:00:00Z", "2026-09-26T16:00:00Z"))
        assertEquals(4, plan(weekend + run, city = null).single().count)
    }

    @Test fun afterThursdaySixItTargetsNextWeek() {
        val thursdayEvening = Instant.parse("2026-09-24T16:00:00Z")
        val next = listOf("2026-10-03T10:00:00Z", "2026-10-03T12:00:00Z", "2026-10-04T10:00:00Z").mapIndexed { i, s -> entry("n$i", s) }
        val digest = plan(weekend + next, now = thursdayEvening).single()
        assertEquals(3, digest.count)
        assertEquals(Instant.parse("2026-10-01T15:00:00Z").toEpochMilliseconds(), digest.fireAtEpochMillis)
        assertEquals(1, digest.week)
    }

    @Test fun ladderCoversFourThursdaysSkipsThinOnesAndStopsAfterTheFourth() {
        // Середа, 14 жовтня: четверги 15, 22, 29 жовтня й 5 листопада; 25 жовтня Київ переходить на зимовий час.
        val now = Instant.parse("2026-10-14T09:00:00Z")
        val index = saturday("2026-10-17", 4) + saturday("2026-10-24", 2) + saturday("2026-10-31", 3) +
            saturday("2026-11-07", 5) + saturday("2026-11-14", 6)
        val ladder = plan(index, now = now)
        assertEquals(listOf(1, 3, 4), ladder.map { it.week })
        assertEquals(listOf(4, 3, 5), ladder.map { it.count })
        assertEquals(
            listOf("2026-10-15T15:00:00Z", "2026-10-29T16:00:00Z", "2026-11-05T16:00:00Z").map { Instant.parse(it).toEpochMilliseconds() },
            ladder.map { it.fireAtEpochMillis }
        )
    }

    @Test fun weekdaysOnlyWhenChosenAndOnlyInChosenSlots() {
        val evenings = (1..3).map { entry("eve$it", "2026-09-29T16:00:00Z") } // вівторок, 19:00
        val day = entry("day", "2026-09-30T07:00:00Z") // середа, 10:00
        val index = weekend + evenings + day
        val digest = plan(index, taste = Taste(times = listOf(TimeSlot.WEEKDAY_EVENING))).single()
        assertEquals(DigestPeriod(DigestBell(0)), digest.period, "один дзвоник каже про весь тиждень")
        assertEquals(3, digest.count)
        assertEquals(Instant.parse("2026-09-27T15:00:00Z").toEpochMilliseconds(), digest.fireAtEpochMillis, "неділя, 18:00")
        assertEquals(1, digest.id)

        val both = plan(index, taste = Taste(times = listOf(TimeSlot.WEEKDAY_EVENING, TimeSlot.WEEKEND_DAY, TimeSlot.WEEKEND_EVENING)))
        assertEquals(listOf(DigestPeriod.WEEKDAYS to 1, DigestPeriod.WEEKEND to 11), both.map { it.period to it.id }, "неділя й четвер ділять тиждень")

        val monday = plan(index, bells = listOf(0)).single()
        assertEquals(DigestWords.WEEK to 3, monday.period.words to monday.count, "вільного часу не казала: у будні — лише вечори")
    }

    @Test fun weekendSlotsNarrowTheWindow() {
        val fridayEvening = entry("fri-eve", "2026-09-25T17:00:00Z")
        val saturdayEvening = entry("sat-eve", "2026-09-26T16:00:00Z") // 19:00
        val digest = plan(weekend + fridayEvening + saturdayEvening, taste = Taste(times = listOf(TimeSlot.WEEKEND_EVENING))).single()
        assertEquals(3, digest.count, "b, Friday evening and Saturday evening")
        assertEquals(listOf("Подія b", "Подія fri-eve"), digest.titles)
    }

    @Test fun leadIsTheRarestOfWhatFits() {
        val run = entry("run", "2026-09-26T10:00:00Z", listOf("2026-09-26T10:00:00Z", "2026-10-03T10:00:00Z"))
        val single = entry("single", "2026-09-26T12:00:00Z")
        val company = entry("company", "2026-09-26T14:00:00Z", company = 2)
        val followed = entry("followed", "2026-09-26T16:00:00Z")
        val digest = plan(listOf(run, single, company, followed), followed = mapOf("followed" to "Атлас")).single()
        assertEquals("Подія company", digest.lead)
        assertEquals(listOf(DigestReason.COMPANY, DigestReason.ONE_NIGHT), digest.reasons)
        assertNull(digest.followName)

        val (lead, reasons) = DigestRules.lead(listOf(run, single, followed), Taste(), mapOf("followed" to "Атлас"))!!
        assertEquals("followed", lead.id)
        assertEquals(listOf(DigestReason.FOLLOWED, DigestReason.ONE_NIGHT), reasons)
    }

    @Test fun nearIsAReason() {
        val single = entry("single", "2026-09-26T12:00:00Z")
        val near = entry("near", "2026-09-26T14:00:00Z")
        val (lead, reasons) = DigestRules.lead(listOf(single, near), Taste(), emptyMap(), near = setOf("near"))!!
        assertEquals("near", lead.id)
        assertEquals(listOf(DigestReason.NEAR, DigestReason.ONE_NIGHT), reasons)
    }

    @Test fun leadFallsBackToTasteOrNothing() {
        val rooms = (1..3).map { entry("room$it", "2026-09-26T10:00:00Z", origin = EventOrigin.COMMUNITY, category = EventCategory.MUSIC) }
        val music = Taste(interests = listOf(EventCategory.MUSIC), answered = true)
        assertEquals("room1" to listOf(DigestReason.FOR_YOU), DigestRules.lead(rooms, music, emptyMap())?.let { it.first.id to it.second })
        assertNull(DigestRules.lead(rooms, Taste(), emptyMap()), "nothing stands out — just the count")
    }

    @Test fun countsOnlyEventsForYou() {
        val music = (1..2).map { entry("m$it", "2026-09-26T12:00:00Z", category = EventCategory.MUSIC) }
        val followedGame = entry("g", "2026-09-26T13:00:00Z")
        val taste = Taste(interests = listOf(EventCategory.MUSIC), answered = true)
        val digest = plan(weekend + music + followedGame, taste = taste, followed = mapOf("g" to "Атлас")).single()
        assertTrue(digest.personal)
        assertEquals(3, digest.count, "дві музичні й та, за чиїм артистом стежу; ігри a, b, c — ні")
        assertEquals(listOf("Подія m1", "Подія m2"), digest.titles)
        assertEquals("Подія g", digest.lead, "вирізнена — теж з «для вас»")
    }

    @Test fun fewForYouFallsBackToTheWholeWindow() {
        val music = entry("m", "2026-09-26T12:00:00Z", category = EventCategory.MUSIC)
        val taste = Taste(interests = listOf(EventCategory.MUSIC), answered = true)
        val digest = plan(weekend + music, taste = taste).single()
        assertFalse(digest.personal)
        assertEquals(4, digest.count)
        assertFalse(plan(weekend).single().personal, "без відповідей — не «для вас»")
    }

    @Test fun idKeepsSlotAndWeekApart() {
        assertEquals(DigestPeriod.WEEKDAYS, WeekendDigest.periodOf(12))
        assertEquals(2, WeekendDigest.weekOf(12))
        assertEquals(DigestPeriod.WEEKEND, WeekendDigest.periodOf(3))
        assertEquals(3, WeekendDigest.weekOf(3))
        assertEquals(listOf(1, 2, 3, 4, 11, 12, 13, 14), WeekendDigest.ids)
    }

    @Test fun silentWhenDisabledOrTooFew() {
        assertTrue(plan(weekend, bells = emptyList()).isEmpty())
        assertTrue(plan(weekend.take(2)).isEmpty())
    }

    // Дзвоник на тижні (docs/digest-bell.md).

    /** Щопівдня від понеділка, 28 вересня, до неділі, 4 жовтня: 11:00 і 19:00 за Києвом, по чотири події. */
    private val halves = (0..6).flatMap { day ->
        val date = LocalDate(2026, 9, 28).plus(day, DateTimeUnit.DAY)
        (1..4).flatMap { listOf(entry("$date-d$it", "${date}T08:00:00Z"), entry("$date-e$it", "${date}T16:00:00Z")) }
    }
    private val sundayNoon = Instant.parse("2026-09-27T09:00:00Z")
    private val anyTime = Taste(times = TimeSlot.entries)

    @Test fun everyBellTellsAboutWhatIsToItsRight() {
        fun told(stop: Int) = plan(halves, now = sundayNoon, taste = anyTime, bells = listOf(stop)).firstOrNull { it.week == 1 }
        val counts = (0 until DigestBell.STOPS).map { told(it)?.count ?: 0 }
        // Ранковий — від 13:00 того ж дня, тож за 11:00 уже не каже; вечірній — із завтра.
        assertEquals(listOf(56, 52, 48, 44, 40, 36, 32, 28, 24, 20, 16, 12, 8, 4), counts)
        assertEquals(listOf("WEEK") + List(7) { "THIS_WEEK" } + List(3) { "WEEKEND" } + listOf("TWO_DAYS", "TOMORROW", "TODAY"),
            (0 until DigestBell.STOPS).map { DigestPeriod(DigestBell(it)).words.name })
        val fires = (0 until DigestBell.STOPS).map { Instant.fromEpochMilliseconds(told(it)!!.fireAtEpochMillis) }
        assertEquals(Instant.parse("2026-09-27T15:00:00Z"), fires.first())
        assertEquals(Instant.parse("2026-10-04T07:00:00Z"), fires.last())
        assertEquals(fires.sorted(), fires)
    }

    @Test fun twoBellsShareTheWeekWithoutRepeatsOrGaps() {
        for (left in 0 until DigestBell.STOPS) for (right in left + 1 until DigestBell.STOPS) {
            val alone = plan(halves, now = sundayNoon, taste = anyTime, bells = listOf(left)).filter { it.week == 1 }.sumOf { it.count }
            val pair = plan(halves, now = sundayNoon, taste = anyTime, bells = listOf(right, left)).filter { it.week == 1 }
            assertEquals(alone, pair.sumOf { it.count }, "$left і $right")
        }
        assertEquals(6, DigestPeriod(DigestBell(4), DigestBell(11)).untilDay, "субота зранку: до суботи")
        assertEquals(5, DigestPeriod(DigestBell(4), DigestBell(8)).untilDay, "четвер ввечері: до пʼятниці")
    }

    @Test fun keysSurviveTheTripThroughAPush() {
        for (left in 0 until DigestBell.STOPS) for (right in listOf(null) + (left + 1 until DigestBell.STOPS)) {
            val period = DigestPeriod(DigestBell(left), right?.let(::DigestBell))
            assertEquals(period, DigestPeriod.parse(period.key), period.key)
        }
        assertEquals("weekend", DigestPeriod(DigestBell(8)).key, "слова випущених застосунків")
        assertEquals("weekdays", DigestPeriod(DigestBell(0), DigestBell(8)).key)
        listOf("", "14", "-1", "5-3", "3-3", "1-2-3", "friday").forEach { assertNull(DigestPeriod.parse(it), it) }
    }

    @Test fun theRibbonAddsUpToThePush() {
        val pool = DigestPool(halves, "Київ", anyTime)
        for (bells in listOf(listOf(8), listOf(8, 0), listOf(3, 11), listOf(12))) {
            val placed = bells.map(::DigestBell)
            val week = DigestRules.week(pool, placed, sundayNoon, kyiv)
            assertEquals(15, week.cells.size)
            placed.indices.forEach { i ->
                // Ранок дня, на який стоїть наступний ранковий дзвоник, — ще про нього, хоч половина доби вже чужа.
                if (placed.none { !it.evening }) assertEquals(week.digests[i]!!.count, week.cells.filter { it.bell == i }.sumOf { c -> c.mix.sumOf { it.second } }, "$bells: $i")
                assertEquals(1, week.digests[i]!!.week)
            }
        }
        val thursday = DigestRules.week(pool, listOf(DigestBell(8)), sundayNoon, kyiv).cells
        assertEquals(List(9) { -1 } + List(6) { 0 }, thursday.map { it.bell }, "четвер ввечері: з ранку пʼятниці")
        assertEquals(0, thursday[0].mix.size)
        assertEquals(4, thursday[1].mix.sumOf { it.second }, "ліворуч — найближчі сім днів")
        assertNull(DigestRules.week(DigestPool(weekend, "Київ"), listOf(DigestBell(0), DigestBell(8)), wednesday, kyiv).digests[0], "замало — промовчить")
    }

    @Test fun wordsFollowTheClockNotTheBell() {
        fun words(stop: Int, at: String): DigestWords {
            val period = DigestPeriod(DigestBell(stop)); val now = Instant.parse(at)
            return period.wordsAt(now, DigestRules.window(period, now, kyiv), kyiv)
        }
        assertEquals(DigestWords.WEEK, words(0, "2026-09-27T16:00:00Z"), "неділя, щойно задзвонив")
        assertEquals(DigestWords.THIS_WEEK, words(0, "2026-09-30T09:00:00Z"), "той самий набір у середу")
        assertEquals(DigestWords.TWO_DAYS, words(11, "2026-09-26T07:30:00Z"))
        assertEquals(DigestWords.TODAY, words(11, "2026-09-27T07:30:00Z"), "субота зранку, відкрита в неділю")
        assertEquals(DigestWords.TOMORROW, words(12, "2026-09-26T16:00:00Z"))
        assertEquals(DigestWords.WEEKEND, words(8, "2026-09-26T16:00:00Z"))
    }

    // «Підбірка»: той самий набір, на момент відкриття.

    @Test fun windowIsTheOneNotOverYet() {
        val saturday = Instant.parse("2026-09-26T11:00:00Z")
        assertEquals(Instant.parse("2026-09-24T21:00:00Z") to Instant.parse("2026-09-27T21:00:00Z"),
            DigestRules.window(DigestPeriod.WEEKEND, saturday, kyiv))
        assertEquals(Instant.parse("2026-09-27T21:00:00Z") to Instant.parse("2026-10-01T21:00:00Z"),
            DigestRules.window(DigestPeriod.WEEKDAYS, saturday, kyiv), "будні цього тижня минули — наступні")
        assertEquals(Instant.parse("2026-09-20T21:00:00Z") to Instant.parse("2026-09-24T21:00:00Z"),
            DigestRules.window(DigestPeriod.WEEKDAYS, wednesday, kyiv))
    }

    @Test fun collectionGroupsByDayAndHidesWhatStarted() {
        val friday = entry("fri", "2026-09-25T16:00:00Z") // 19:00
        val run = entry("run", "2026-09-26T09:00:00Z", listOf("2026-09-26T09:00:00Z", "2026-09-26T15:00:00Z", "2026-09-27T10:00:00Z"))
        val sunday = entry("sun", "2026-09-27T09:00:00Z")
        val cinema = entry("film", "2026-09-27T12:00:00Z", category = EventCategory.CINEMA)
        val index = listOf(friday, run, sunday, cinema)

        val before = DigestRules.collection(DigestPeriod.WEEKEND, index, wednesday, kyiv)
        assertEquals(listOf("fri", "run", "sun"), before.entries.map { it.entry.id }, "кіно — лише тим, хто обрав")
        assertEquals(listOf(1, 1, 1), before.days.map { it.entries.size })
        assertEquals(listOf(Instant.parse("2026-09-26T15:00:00Z"), Instant.parse("2026-09-27T10:00:00Z")), before.entries[1].more)
        assertFalse(before.later)
        assertEquals(4, before.city)

        // Субота, 14:00: пʼятниця минула, ранковий сеанс прокату — теж.
        val saturday = DigestRules.collection(DigestPeriod.WEEKEND, index, Instant.parse("2026-09-26T11:00:00Z"), kyiv)
        assertEquals(listOf("run", "sun"), saturday.entries.map { it.entry.id })
        assertEquals(Instant.parse("2026-09-26T15:00:00Z"), saturday.entries.first().at)
        assertEquals(2, saturday.days.size, "стрічка — від сьогодні")
        assertTrue(saturday.later)
        assertEquals(3, saturday.city)
    }

    @Test fun emptyEdgeDaysGoMiddleOnesStay() {
        val taste = Taste(times = listOf(TimeSlot.WEEKDAY_EVENING))
        val monday = Instant.parse("2026-09-21T10:00:00Z")
        val index = listOf(entry("mon", "2026-09-21T16:00:00Z"), entry("thu", "2026-09-24T16:00:00Z"))
        val week = DigestRules.collection(DigestPeriod.WEEKDAYS, index, monday, kyiv, taste)
        assertEquals(listOf(1, 0, 0, 1), week.days.map { it.entries.size }, "пн, вт, ср, чт; пʼятниці до 17:00 нема")
        assertFalse(week.compact)
    }

    @Test fun personalCollectionLeadsWithThePushLead() {
        val music = (1..3).map { entry("m$it", "2026-09-26T1${it}:00:00Z", category = EventCategory.MUSIC) }
        val followed = entry("f", "2026-09-27T12:00:00Z")
        val taste = Taste(interests = listOf(EventCategory.MUSIC), answered = true)
        val set = DigestRules.collection(DigestPeriod.WEEKEND, weekend + music + followed, wednesday, kyiv, taste, mapOf("f" to "Вирій"))
        assertTrue(set.personal)
        assertEquals(listOf("m1", "m2", "m3", "f"), set.entries.map { it.entry.id })
        assertEquals("f", set.lead?.entry?.id)
        assertEquals("Вирій", set.followName)
        assertEquals(listOf(EventCategory.MUSIC to 3, EventCategory.GAMES to 1), set.mix)
    }

    @Test fun nothingLeftOpensTheNextWindow() {
        val sundayNight = Instant.parse("2026-09-27T20:00:00Z") // 23:00
        val next = listOf(entry("n", "2026-10-03T10:00:00Z"))
        val set = DigestRules.collection(DigestPeriod.WEEKEND, weekend + next, sundayNight, kyiv)
        assertEquals(listOf("n"), set.entries.map { it.entry.id })
        assertEquals(Instant.parse("2026-10-01T21:00:00Z"), set.from)
        assertFalse(set.later)
    }

    @Test fun aServerSetShowsExactlyWhatThePushCounted() {
        val set = DigestSet(DigestPeriod.WEEKEND, DigestAngle.NEAR, null, "run-1", listOf("a", "b", "run-1", "gone"))
        // Сервер порахував недільний сеанс прокату, а в афіші він — один рядок із трьома.
        val run = entry("run", "2026-09-24T16:00:00Z", listOf("2026-09-24T16:00:00Z", "2026-09-27T10:00:00Z", "2026-10-03T10:00:00Z"))
        val shown = DigestRules.picked(set, weekend + run, wednesday, kyiv)
        assertEquals(listOf("a", "run", "b"), shown.entries.map { it.entry.id }, "«c» у вікні, але не в наборі; зняте зникає")
        assertEquals("run", shown.lead?.entry?.id)
        assertEquals(Instant.parse("2026-09-27T10:00:00Z"), shown.lead?.at, "той сеанс, про який був пуш")
        assertTrue(shown.lead!!.more.isEmpty(), "сеанс через тиждень — уже не ці вихідні")
        assertEquals(5, shown.city + 1, "усе місто — за вікном, а не за набором")
        assertSame(set, shown.set)

        val merged = entry("m", "2026-09-26T10:00:00Z").copy(mergedWith = listOf("a"))
        assertEquals(listOf("m", "b"), DigestRules.picked(set, weekend.drop(1) + merged, wednesday, kyiv).entries.map { it.entry.id }, "злитий дублікат — та сама подія")
    }

    @Test fun aFarOrSmallServerSetHasNoDayStrip() {
        val far = entry("far", "2026-10-20T16:00:00Z")
        val rare = DigestSet(DigestPeriod.WEEKEND, DigestAngle.RARE, EventCategory.GAMES, "a", listOf("a", "far"))
        val two = DigestRules.picked(rare, weekend + far, wednesday, kyiv)
        assertEquals(listOf("a", "far"), two.entries.map { it.entry.id }, "рідкісне — і поза вихідними")
        assertTrue(two.days.isEmpty())
        val six = weekend + (1..3).map { entry("s$it", "2026-09-27T1$it:00:00Z") }
        val fresh = DigestSet(DigestPeriod.WEEKEND, DigestAngle.FRESH, null, "a", (six + far).map { it.id })
        assertEquals(listOf(2, 4), DigestRules.picked(fresh, six, wednesday, kyiv).days.map { it.entries.size })
        assertTrue(DigestRules.picked(fresh, six + far, wednesday, kyiv).days.isEmpty(), "двадцять пʼять днів у стрічку не лягають")
    }

    @Test fun aServerSetWithNothingLeftOpensTheUsualCollection() {
        val set = DigestSet(DigestPeriod.WEEKEND, DigestAngle.RARE, EventCategory.GAMES, "x", listOf("x"))
        val shown = DigestRules.picked(set, weekend, wednesday, kyiv)
        assertNull(shown.set)
        assertEquals(DigestRules.collection(DigestPeriod.WEEKEND, weekend, wednesday, kyiv), shown)
    }

    @Test
    fun laterIsAskedAgainAfterAPauseAndNoMoreThanThreeTimes() {
        val start = Instant.parse("2026-12-01T10:00:00Z")
        assertTrue(DigestAsks().due(start))
        val once = DigestAsks().later(start)
        assertFalse(once.due(start + 13.days))
        assertTrue(once.due(start + 14.days))
        assertFalse(once.later(start).later(start).due(start + 100.days))
        assertFalse(DigestAsks().settled(start).due(start + 100.days))
    }
}
