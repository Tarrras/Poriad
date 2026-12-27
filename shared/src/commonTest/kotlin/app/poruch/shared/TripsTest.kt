package app.poruch.shared

import app.poruch.domain.*
import kotlin.test.*
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class TripsTest {
    /** `advanceUntilIdle` не чекає роботи з `backgroundScope`. */
    private fun TestScope.settle() { advanceTimeBy(20_000); runCurrent() }

    private fun city(name: String) = TripCity(name, "до $name", "у $name", "зі $name", 50.0, 30.0)
    private val cities = listOf("Київ", "Львів", "Харків", "Одеса", "Вінниця").map(::city)

    private fun run(departs: String, arrives: String) =
        TripRun("9", departs, arrives, false, "https://booking.uz.gov.ua/x", fare = 265)

    private fun trip(id: String, to: String = "Львів", sameDay: Boolean = true) = Trip(
        home = city("Київ"), city = city(to),
        event = TripEvent(id, "Подія $id", "music", "2099-01-10T17:30:00Z", "Зала", null, 590, false, null),
        out = run("2099-01-10T06:37:00Z", "2099-01-10T13:35:00Z"),
        backs = listOf(
            TripBack(TripBackKind.NIGHT, sameDay, run("2099-01-10T21:30:00Z", "2099-01-11T04:08:00Z")),
            TripBack(TripBackKind.SUNDAY, false, run("2099-01-11T14:25:00Z", "2099-01-11T20:22:00Z"))
        ),
        spares = emptyList(), timetable = "2098-12-24"
    )

    private fun board(home: String = "Київ", vararg weekends: List<Trip>) = TripBoard(
        city(home), cities, weekends.mapIndexed { i, trips -> TripWeekend("2099-01-${10 + 7 * i}", trips) }
    )

    private fun saved(trip: Trip = trip("e1")) = SavedTrip(trip, TripBackKind.NIGHT, "2098-12-01T00:00:00Z")

    private fun TestScope.open(
        trips: TripsFake, store: TripStoreFake = TripStoreFake(), events: Events = Events(), cities: CityStore? = null,
        scheduler: ReminderScheduler? = null, now: () -> Instant = { Instant.parse("2098-12-28T10:00:00Z") }
    ) = testApp(
        events, backgroundScope, trips = trips, tripStore = store, cities = cities, reminder = scheduler,
        reminders = Reminders(on = true), tripNow = now
    )

    private fun TestScope.list(app: PoruchApp, source: String = "home", saturday: String? = null) =
        TripsPresenter(app, source, saturday, backgroundScope, StandardTestDispatcher(testScheduler))

    private fun TestScope.screen(
        app: PoruchApp, id: String = "e1", home: String = "Київ", at: String = "2098-12-28T10:00:00Z", source: String = "test"
    ) = TripPresenter(app, home, id, source, backgroundScope, StandardTestDispatcher(testScheduler), clock(at))

    private fun clock(at: String) = object : Clock { override fun now() = Instant.parse(at) }

    private class Plan : ReminderScheduler {
        var ids = emptyList<String>()
        override fun replace(reminders: List<EventReminder>) { ids = reminders.map { it.eventId } }
        override fun replaceDigests(digests: List<WeekendDigest>) {}
    }

    /** Той самий квиток, але туди — іншим потягом. */
    private fun otherTrain(trip: Trip = trip("e1")) = trip.copy(out = run("2099-01-10T05:00:00Z", "2099-01-10T12:00:00Z"))

    private fun TestScope.reconnect(app: PoruchApp) { app.networkChanged(false); app.networkChanged(true); settle() }

    private inline fun tracking(block: (MutableList<Pair<String, Map<String, String>>>) -> Unit) {
        val tracked = mutableListOf<Pair<String, Map<String, String>>>()
        PoruchAnalytics.sink = { name, params -> tracked += name to params }
        try { block(tracked) } finally { PoruchAnalytics.sink = null }
    }

    private fun TestScope.home(app: PoruchApp) =
        HomePresenter(app, backgroundScope, StandardTestDispatcher(testScheduler), clock("2098-12-28T10:00:00Z"))

    @Test fun theHomeCardShowsTheFirstTripOfTheWeekendAndHowManyCities() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", listOf(trip("a"), trip("b", "Харків"))))
        val screen = home(open(fake)); settle()
        val entry = assertNotNull(screen.state.value.trip)
        assertEquals("a", entry.card.trip.event.id)
        assertEquals(TripBackWhen.NIGHT, entry.card.back)
        assertEquals(2, entry.cities)
        assertEquals("2099-01-10", entry.saturday)
        assertEquals(1, fake.asked.size, "головна питає дошку сама")
    }

    @Test fun theHomeCardTakesTheNextWeekendWhenTheFirstIsEmpty() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", emptyList(), listOf(trip("c"))))
        val screen = home(open(fake)); settle()
        assertEquals("c", screen.state.value.trip?.card?.trip?.event?.id)
        assertEquals("2099-01-17", screen.state.value.trip?.saturday)
    }

    @Test fun noHomeCardWithoutTripsABoardOrAKnownHome() = runTest {
        val empty = TripsFake().apply { boards = mapOf("Київ" to board("Київ", emptyList(), emptyList())) }
        val none = TripsFake().apply { missing = true }
        val failed = TripsFake().apply { error = AppError.Network }
        val screens = listOf(empty, none, failed).map { home(open(it)) }
        val unknown = TripsFake().apply { rejects = setOf("Бровари") }
        unknown.boards = mapOf("Київ" to board("Київ", listOf(trip("a"))))
        val town = home(open(unknown, cities = Cities(CityResult("Бровари", 50.5, 30.8))))
        settle()
        (screens + town).forEach { assertNull(it.state.value.trip) }
    }

    @Test fun theHomeCardFollowsTheAfishaCity() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", listOf(trip("a"))), "Львів" to board("Львів", listOf(trip("b", "Київ"))))
        val app = open(fake)
        val screen = home(app); settle()
        app.locatedCity(CityResult("Львів", 49.8, 24.0)); settle()
        assertEquals("b", screen.state.value.trip?.card?.trip?.event?.id)
    }

    @Test fun theOldCitysCardIsGoneWhileTheNewBoardLoads() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", listOf(trip("a"))), "Львів" to board("Львів", listOf(trip("b", "Київ"))))
        fake.delays = mapOf("Львів" to 60_000L)
        val app = open(fake)
        val screen = home(app); settle()
        app.locatedCity(CityResult("Львів", 49.8, 24.0)); runCurrent()
        assertTrue(app.state.value.trips.loading)
        assertNull(screen.state.value.trip)
    }

    @Test fun aSlowOrFailedTripRequestLeavesTheFeedAlone() = runTest {
        val slow = TripsFake().apply { delays = mapOf("Київ" to 600_000L) }
        val failed = TripsFake().apply { error = AppError.Network }
        listOf(slow, failed).forEach { fake ->
            val app = open(fake)
            val screen = home(app); settle()
            fun feed() = screen.state.value.let { assertTrue(it.ready); assertFalse(it.loading); assertFalse(it.offline) }
            feed()
            // Оновлення пальцем не чекає на поїздки.
            app.reloadAll(); runCurrent()
            feed()
            assertEquals(fake === slow, app.state.value.trips.loading)
            assertNull(app.state.value.notice)
        }
    }

    @Test fun pullToRefreshReadsTheBoardAgain() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", listOf(trip("a"))))
        val app = open(fake)
        home(app); settle()
        app.reloadAll(); settle()
        assertEquals(2, fake.asked.size)
    }

    @Test fun theMapNeedsThreeTrips() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", listOf(trip("a"), trip("b", "Харків")), listOf(trip("c"), trip("d", "Харків"), trip("e", "Одеса"))))
        val screen = list(open(fake)); settle()
        assertEquals(listOf("2099-01-10", "2099-01-17"), screen.state.value.chips)
        assertFalse(screen.state.value.showMap)
        assertEquals("Київ", screen.state.value.home?.city)
        screen.selectWeekend(1); runCurrent()
        assertTrue(screen.state.value.showMap)
        assertEquals("Львів", screen.state.value.city)
        screen.selectCity("Одеса"); runCurrent()
        assertEquals("Одеса", screen.state.value.city)
        assertEquals(7, screen.state.value.trips.first().hours)
        assertEquals(TripBackWhen.NIGHT, screen.state.value.trips.first().back)
    }

    @Test fun theDayTripChipExistsOnlyWithADayTrip() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", listOf(trip("a", sameDay = false)), listOf(trip("b"), trip("c", "Харків", sameDay = false))))
        val screen = list(open(fake)); settle()
        assertNull(screen.state.value.dayTripsOnly)
        screen.selectWeekend(1); runCurrent()
        assertEquals(false, screen.state.value.dayTripsOnly)
        screen.toggleDayTrips(); runCurrent()
        assertEquals(listOf("b"), screen.state.value.trips.map { it.trip.event.id })
        screen.selectWeekend(0); runCurrent()
        assertEquals(listOf("a"), screen.state.value.trips.map { it.trip.event.id }, "без чипа фільтр не діє")
    }

    @Test fun anEmptyWeekendOffersTheNextOne() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", emptyList(), listOf(trip("a"))))
        val screen = list(open(fake)); settle()
        assertEquals(0, screen.state.value.selected)
        assertEquals(1, screen.state.value.offer)
    }

    @Test fun aCityOutsideTheListAsksForHomeAndTheAnswerSurvives() = runTest {
        val fake = TripsFake()
        fake.rejects = setOf("Бровари")
        fake.boards = mapOf("Київ" to board("Київ"), "Вінниця" to board("Вінниця", listOf(trip("a"))))
        val store = TripStoreFake()
        val town = Cities(CityResult("Бровари", 50.5, 30.8))
        val app = open(fake, store, cities = town)
        val screen = list(app); settle()
        assertTrue(screen.state.value.needHome)
        assertEquals(cities, screen.state.value.cities, "є з чого обрати")
        assertFalse(screen.state.value.offline)

        app.setTripHome("Вінниця"); settle()
        assertFalse(screen.state.value.needHome)
        assertEquals(1, screen.state.value.trips.size)
        assertEquals("Бровари", app.state.value.city.name)
        assertEquals("Вінниця", open(fake, store, cities = town).state.value.trips.home)
    }

    @Test fun theAfishaCityOutsideTheSixteenNeedsNoRequestOnceTheListIsKnown() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", listOf(trip("a"))))
        val app = open(fake)
        app.loadTrips(false); settle()
        app.locatedCity(CityResult("Бровари", 50.5, 30.8)); settle()
        assertNull(app.state.value.trips.home)
        assertNull(app.state.value.trips.board)
        assertEquals(listOf("Київ"), fake.asked)
    }

    @Test fun theLastChosenHomeWins() = runTest {
        val fake = TripsFake()
        fake.boards = listOf("Київ", "Львів", "Харків").associateWith { board(it, listOf(trip("з-$it"))) }
        fake.delays = mapOf("Львів" to 5_000L, "Київ" to 3_000L)
        val app = open(fake)
        app.loadTrips(false); runCurrent()
        app.setTripHome("Львів"); runCurrent()
        app.setTripHome("Харків"); settle()
        assertEquals("Харків", app.state.value.trips.board?.home?.city)
        assertEquals("Харків", app.state.value.trips.home)
        assertFalse(app.state.value.trips.loading)
        assertFalse(app.state.value.trips.failed)
    }

    @Test fun aForcedLoadReplacesARunningOneWithoutFailing() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", listOf(trip("a"))))
        val app = open(fake)
        app.loadTrips(false); runCurrent()
        app.loadTrips(false); runCurrent()
        assertEquals(1, fake.asked.size, "той самий запит уже їде")
        app.loadTrips(true); runCurrent()
        assertEquals(2, fake.asked.size)
        assertTrue(app.state.value.trips.loading)
        assertFalse(app.state.value.trips.failed)
        settle()
        assertNotNull(app.state.value.trips.board)
        assertFalse(app.state.value.trips.loading)
    }

    @Test fun theBoardIsReReadAfterAnHourAndKeptOnFailure() = runTest {
        var time = Instant.parse("2098-12-28T10:00:00Z")
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", listOf(trip("a"))))
        val app = open(fake, now = { time })
        app.loadTrips(false); settle()
        time += 59.minutes; app.loadTrips(false); settle()
        assertEquals(1, fake.asked.size)
        time += 2.minutes; fake.error = AppError.Network; app.resume(); settle()
        assertEquals(2, fake.asked.size)
        assertTrue(app.state.value.trips.failed)
        assertNotNull(app.state.value.trips.board)
    }

    @Test fun comingBackToTheFirstHomeAfterAFailureReadsItAgain() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", listOf(trip("a"))))
        val app = open(fake)
        app.loadTrips(false); settle()
        fake.error = AppError.Network; app.setTripHome("Львів"); settle()
        assertNull(app.state.value.trips.board, "дошка іншого міста не лишається")
        fake.error = null; app.setTripHome("Київ"); settle()
        assertEquals("Київ", app.state.value.trips.board?.home?.city)
    }

    @Test fun anOldServerLeavesNoScreen() = runTest {
        val fake = TripsFake().apply { missing = true }
        val screen = list(open(fake)); settle()
        val state = screen.state.value
        assertEquals(TripsScreenState(loading = false), state)
    }

    @Test fun savingKeepsTheTripAndBookmarksTheEvent() = runTest {
        val events = Events()
        val store = TripStoreFake()
        val app = open(TripsFake(), store, events)
        settle()
        app.saveTrip(trip("e1"), TripBackKind.SUNDAY); settle()
        assertEquals(listOf(TripBackKind.SUNDAY), store.stored.map { it.back })
        assertEquals(listOf("e1"), events.saves)
        assertTrue(app.state.value.isSaved("e1"))

        app.saveTrip(trip("e1"), TripBackKind.NIGHT); settle()
        assertEquals(listOf("e1"), events.saves, "закладку не перемикаємо")

        app.removeTrip("e1"); settle()
        assertTrue(store.stored.isEmpty())
        assertTrue(app.state.value.isSaved("e1"))
        assertTrue(events.unsaves.isEmpty())
    }

    @Test fun aSavedTripOpensOfflineAndABrokenOneGivesTheUsualReminderBack() = runTest {
        val event = Event(
            "e1", "Подія e1", "", EventCategory.MUSIC, "Львів", "Зала", "2099-01-10T17:30:00Z", "2099-01-10T19:00:00Z",
            "Europe/Kyiv", EventStatus.PUBLISHED, 49.8, 24.0, null
        )
        val events = Events().apply { mine = listOf(event) }
        val scheduler = object : ReminderScheduler {
            var plan = emptyList<EventReminder>()
            override fun replace(reminders: List<EventReminder>) { plan = reminders }
            override fun replaceDigests(digests: List<WeekendDigest>) {}
        }
        // Закладка гостя приїжджає з `events.cards`.
        events.offFeedCards = listOf(event)
        val auth = Auth()
        val fake = TripsFake().apply { error = AppError.Network; checkFails = true }
        val reminders = Reminders(on = true)
        val app = testApp(events, backgroundScope, auth = auth, trips = fake, tripStore = TripStoreFake(listOf(saved())), reminder = scheduler, reminders = reminders)
        app.toggleSaved("e1")
        val screen = screen(app); settle()
        assertEquals("e1", screen.state.value.trip?.event?.id)
        assertNull(screen.state.value.broken)
        assertEquals(listOf("trip:e1"), scheduler.plan.map { it.eventId })
        assertEquals(TripState.OK, app.state.value.trips.saved.single().state, "звірка без мережі нічого не міняє")
        assertTrue(reminders.evening.isEmpty(), "напередодні поїздки нічого не глушить")

        fake.checkFails = false
        fake.states = mapOf("e1" to TripState.OUT_GONE)
        app.networkChanged(false); app.networkChanged(true); settle()
        assertEquals(TripState.OUT_GONE, screen.state.value.broken)
        assertEquals(listOf("e1"), scheduler.plan.map { it.eventId })

        fake.states = mapOf("e1" to TripState.UNKNOWN)
        app.networkChanged(false); app.networkChanged(true); settle()
        assertEquals(TripState.OUT_GONE, screen.state.value.broken, "«не знаємо» збереженого не чіпає")

        fake.checkFails = true
        app.networkChanged(false); app.networkChanged(true); settle()
        assertEquals(TripState.OUT_GONE, app.state.value.trips.saved.single().state)
        fake.checkFails = false

        fake.states = mapOf("e1" to TripState.MOVED)
        app.networkChanged(false); app.networkChanged(true); settle()
        assertEquals(TripState.MOVED, screen.state.value.broken)
        assertEquals(listOf("e1"), scheduler.plan.map { it.eventId }, "перенесеній лишається звичайне")
    }

    @Test fun savedTripsAreCheckedInOneRequestAndPastOnesGo() = runTest {
        val past = trip("old").let { t -> t.copy(backs = listOf(TripBack(TripBackKind.NIGHT, true, run("2098-01-01T00:00:00Z", "2098-01-01T08:00:00Z")))) }
        val fake = TripsFake()
        val app = open(fake, TripStoreFake(listOf(saved(past), saved(trip("e1")), saved(trip("e2")))))
        settle()
        assertEquals(listOf("e1", "e2"), app.state.value.trips.saved.map { it.trip.event.id })
        assertEquals(listOf(listOf("e1", "e2")), fake.checked)
    }

    @Test fun theTripScreenSaysWhatTheScreenDraws() = runTest {
        val fake = TripsFake().apply { one = trip("e1") }
        val store = TripStoreFake()
        val screen = screen(open(fake, store)); settle()
        val night = screen.state.value
        assertEquals(1120, night.total)
        assertFalse(night.overnight)
        assertEquals(418, night.outMinutes)
        assertEquals(235, night.cityMinutes)
        assertTrue(night.backSleeps)
        assertEquals(listOf(TripBackWhen.NIGHT, TripBackWhen.SUNDAY), night.options.map { it.label })

        screen.pickBack(TripBackKind.SUNDAY); runCurrent()
        assertTrue(screen.state.value.overnight)
        assertTrue(store.stored.isEmpty(), "перемикач сам не зберігає")
        screen.save(); settle()
        assertEquals(TripBackKind.SUNDAY, screen.state.value.saved?.back)
        screen.pickBack(TripBackKind.NIGHT); settle()
        assertEquals(TripBackKind.NIGHT, store.stored.single().back)
        screen.remove(); settle()
        assertNull(screen.state.value.saved)
        assertEquals("e1", screen.state.value.trip?.event?.id)
    }

    @Test fun aTripThatCannotBeLoadedSaysOffline() = runTest {
        val fake = TripsFake().apply { error = AppError.Network }
        val screen = screen(open(fake)); settle()
        assertTrue(screen.state.value.offline)
        assertFalse(screen.state.value.loading)
    }

    @Test fun aFailedTripScreenIsAskedAgainByHand() = runTest {
        val fake = TripsFake().apply { error = AppError.ServiceUnavailable }
        val screen = screen(open(fake)); settle()
        assertTrue(screen.state.value.offline)
        fake.error = null; fake.one = trip("e1")
        screen.retry(); runCurrent()
        assertTrue(screen.state.value.loading)
        settle()
        assertEquals("e1", screen.state.value.trip?.event?.id)
        assertFalse(screen.state.value.offline)
    }

    private fun TestScope.offlineScreen(trip: Trip, state: TripState): TripScreenState {
        val fake = TripsFake().apply { error = AppError.Network; checkFails = true }
        val screen = screen(open(fake, TripStoreFake(listOf(saved(trip).copy(state = state))))); settle()
        return screen.state.value
    }

    /** Зниклий потяг «Знайти на УЗ» не прибирає: посилання шукає всі потяги того дня. */
    @Test fun onlyAnEventThatWillNotHappenTakesTheOffersAway() = runTest {
        val closed = trip("e1").let { t ->
            t.copy(out = t.out.copy(saleFrom = "2099-01-05"), backs = t.backs.map { it.copy(run = it.run.copy(saleFrom = "2099-01-06")) })
        }
        for (state in TripState.entries) {
            val shown = offlineScreen(closed, state)
            val stays = state != TripState.CANCELLED && state != TripState.POSTPONED
            assertEquals(stays, shown.canBuy, state.name)
            assertEquals(if (stays) "2099-01-05" to "2099-01-06" else null to null, shown.outSaleFrom to shown.backSaleFrom, state.name)
        }
    }

    @Test fun aTripOffSaleStillReminds() = runTest {
        assertNotNull(offlineScreen(trip("e1"), TripState.OFF_SALE).remindsAt)
        assertNull(offlineScreen(trip("e1"), TripState.POSTPONED).remindsAt)
    }

    /** Розклад застарів, а подію зняли: сервер каже лише «не в продажу», та потяга все одно нема. */
    @Test fun offSaleDoesNotBringBackAGoneTrain() = runTest {
        for (gone in listOf(TripState.OUT_GONE, TripState.BACK_GONE)) {
            val fake = TripsFake().apply { states = mapOf("e1" to gone) }
            val plan = Plan()
            val app = open(fake, TripStoreFake(listOf(saved())), scheduler = plan); settle()
            fun state() = app.state.value.trips.saved.single().state
            fake.states = mapOf("e1" to TripState.OFF_SALE); reconnect(app)
            assertEquals(gone, state())
            assertFalse("trip:e1" in plan.ids)
            fake.states = mapOf("e1" to TripState.OK); reconnect(app)
            assertEquals(TripState.OK, state(), "потяг знову в розкладі")
            fake.states = mapOf("e1" to TripState.OFF_SALE); reconnect(app)
            assertEquals(TripState.OFF_SALE, state())
        }
    }

    @Test fun aMovedEventNamesItsNewTimeOnlyFromAFreshAnswer() = runTest {
        val later = trip("e1").let { it.copy(event = it.event.copy(startsAt = "2099-01-10T16:00:00Z")) }
        fun shown(state: TripState, answer: TripsFake.() -> Unit): TripScreenState {
            val store = TripStoreFake(listOf(saved().copy(state = state)))
            val screen = screen(open(TripsFake().apply { states = mapOf("e1" to state); answer() }, store)); settle()
            assertEquals("2099-01-10T17:30:00Z", store.stored.single().trip.event.startsAt, "копія тримає свій час")
            return screen.state.value
        }
        assertEquals("2099-01-10T16:00:00Z", shown(TripState.MOVED) { one = later }.movedTo)
        assertNull(shown(TripState.MOVED) { one = null }.movedTo, "на новий час поїздка не складається")
        assertNull(shown(TripState.MOVED) { one = later; error = AppError.Network }.movedTo, "без звʼязку")
        assertNull(shown(TripState.MOVED) { one = trip("e1") }.movedTo, "змінилось місто, а не час")
        assertNull(shown(TripState.MOVED) { one = later.copy(city = city("Одеса")) }.movedTo, "інше місто: самого часу замало")
        assertNull(shown(TripState.OUT_GONE) { one = later }.movedTo)
    }

    @Test fun aMovedTimeOnTheBoardIsNotAFreshAnswer() = runTest {
        val later = trip("e1").let { it.copy(event = it.event.copy(startsAt = "2099-01-10T16:00:00Z")) }
        val fake = TripsFake().apply { boards = mapOf("Київ" to board("Київ", listOf(later))); states = mapOf("e1" to TripState.MOVED) }
        val app = open(fake, TripStoreFake(listOf(saved()))); app.loadTrips(false); settle()
        fake.error = AppError.Network
        val screen = screen(app); settle()
        assertNull(screen.state.value.movedTo)
    }

    @Test fun savingATripAsksAboutNotificationsEvenWhenTheEventIsAlreadySaved() = runTest {
        val app = open(TripsFake()); settle()
        app.toggleSaved("e1"); settle()
        val asked = app.state.value.library.savesMade
        app.saveTrip(trip("e1"), TripBackKind.NIGHT); settle()
        assertEquals(asked + 1, app.state.value.library.savesMade)
        app.saveTrip(trip("e1"), TripBackKind.SUNDAY); settle()
        assertEquals(asked + 1, app.state.value.library.savesMade, "інший потяг назад — та сама поїздка")
        app.saveTrip(trip("e2"), TripBackKind.NIGHT); settle()
        assertEquals(asked + 2, app.state.value.library.savesMade, "разом із новою закладкою — один раз")
    }

    @Test fun analyticsCarryNoEventIds() = runTest {
        tracking { tracked ->
            val fake = TripsFake().apply { one = trip("secret-id") }
            val app = open(fake)
            list(app, "push"); val screen = screen(app, "secret-id"); settle()
            screen.save(); settle()
            assertNull(app.tripLink("https://evil.example/", "out"))
            assertEquals("https://booking.uz.gov.ua/x", app.tripLink("https://booking.uz.gov.ua/x", "back"))
            app.ticketOpened("secret-id", "karabas", "trip", "https://karabas.com/x")
            val mine = tracked.filter { it.first.startsWith("trip_") }
            assertEquals(
                listOf(
                    "trip_list" to mapOf("source" to "push"), "trip_open" to mapOf("city" to "Львів", "day" to "true", "source" to "test"),
                    "trip_save" to emptyMap(), "trip_buy" to mapOf("what" to "back"), "trip_buy" to mapOf("what" to "event")
                ),
                mine
            )
            assertFalse(tracked.any { entry -> entry.second.values.any { "secret" in it } })
        }
    }

    @Test fun eachTrainSaysItsOwnSaleDayUntilItComes() = runTest {
        val closed = trip("e1").let { t ->
            t.copy(out = t.out.copy(saleFrom = "2098-12-20"), backs = listOf(t.backs[0].copy(run = t.backs[0].run.copy(saleFrom = "2099-01-05"))))
        }
        val screen = screen(open(TripsFake(), TripStoreFake(listOf(saved(closed))))); settle()
        assertNull(screen.state.value.outSaleFrom, "день продажу минув")
        assertEquals("2099-01-05", screen.state.value.backSaleFrom)
    }

    @Test fun aWayThereNotYetOnSaleSaysItsDay() = runTest {
        val closed = trip("e1").let { it.copy(out = it.out.copy(saleFrom = "2099-01-05")) }
        val screen = screen(open(TripsFake(), TripStoreFake(listOf(saved(closed))))); settle()
        assertEquals("2099-01-05", screen.state.value.outSaleFrom)
    }

    @Test fun theScreenAndTheTicketCarryTheDesignValues() = runTest {
        val free = trip("e1").let { it.copy(event = it.event.copy(priceFrom = null)) }
        val store = TripStoreFake(listOf(saved(free)))
        val app = open(TripsFake(), store)
        val screen = screen(app); settle()
        val state = screen.state.value
        assertNull(state.total)
        assertEquals(530, state.trainsFare)
        assertEquals("2099-01-10", state.saturday)
        assertEquals(TripOutWhen.MORNING, state.outWhen)
        val eve = Instant.parse("2099-01-09T16:00:00Z").toEpochMilliseconds()
        assertEquals(eve, state.remindsAt)
        assertEquals(eve, app.state.value.tripReminderAt(app.state.value.trips.saved.single()))
        app.setRemindersEnabled(false); settle()
        assertNull(screen.state.value.remindsAt)
    }

    @Test fun searchingTheMapAreaKeepsHome() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", listOf(trip("a"))))
        val app = open(fake)
        val screen = list(app); settle()
        app.searchArea(50.0, 30.0, 51.0, 31.0); settle()
        assertTrue(app.state.value.city.custom)
        assertFalse(screen.state.value.needHome)
        assertEquals(1, screen.state.value.trips.size)
    }

    @Test fun anOldServerDoesNotAskForHomeWithoutACityList() = runTest {
        val fake = TripsFake().apply { missing = true; rejects = setOf("Бровари") }
        val screen = list(open(fake, cities = Cities(CityResult("Бровари", 50.5, 30.8)))); settle()
        assertFalse(screen.state.value.needHome)
        assertEquals(emptyList(), screen.state.value.cities)
    }

    @Test fun oneOddRefusalDoesNotForgetAKnownCity() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ"), "Львів" to board("Львів", listOf(trip("a"))))
        fake.rejectsOnce += "Львів"
        val app = open(fake, cities = Cities(CityResult("Львів", 49.8, 24.0)))
        app.loadTrips(false); settle()
        assertEquals("Львів", app.state.value.trips.home)
        assertEquals("Львів", app.state.value.trips.board?.home?.city)

        fake.rejects = setOf("Львів")
        val before = fake.asked.size
        app.loadTrips(true); settle()
        assertEquals("Львів", app.state.value.trips.home)
        assertTrue(app.state.value.trips.failed)
        assertEquals(before + 1, fake.asked.size, "без кола запитів")
    }

    @Test fun anOfflineTripScreenRecoversWhenTheNetworkReturns() = runTest {
        val fake = TripsFake().apply { error = AppError.Network }
        val app = open(fake)
        val screen = screen(app); settle()
        assertTrue(screen.state.value.offline)
        fake.error = null; fake.one = trip("e1")
        reconnect(app)
        assertEquals("e1", screen.state.value.trip?.event?.id)
        assertFalse(screen.state.value.offline)
    }

    @Test fun anOpenedSavedTripIsRefreshedQuietlyWhenTheTrainsAreTheSame() = runTest {
        val fresh = trip("e1").let { it.copy(out = it.out.copy(fare = 300), spares = listOf(it.event.copy(id = "s"))) }
        val fake = TripsFake().apply { one = fresh; states = mapOf("e1" to TripState.MOVED) }
        val store = TripStoreFake(listOf(saved()))
        val screen = screen(open(fake, store)); settle()
        assertEquals(fresh, store.stored.single().trip)
        assertEquals(TripState.MOVED, store.stored.single().state)
        assertEquals("2098-12-01T00:00:00Z", store.stored.single().savedAt)
        assertEquals(565, screen.state.value.trainsFare)
    }

    @Test fun aShiftedArrivalReachesTheSavedCopy() = runTest {
        val shifted = trip("e1").let { it.copy(out = it.out.copy(arrivesAt = "2099-01-10T13:50:00Z")) }
        val fake = TripsFake().apply { one = shifted }
        val store = TripStoreFake(listOf(saved()))
        val screen = screen(open(fake, store)); settle()
        assertEquals("2099-01-10T13:50:00Z", store.stored.single().trip.out.arrivesAt)
        assertEquals("2099-01-10T13:50:00Z", screen.state.value.trip?.out?.arrivesAt)
    }

    private fun sundayOnly(trip: Trip = trip("e1")) = trip.copy(backs = trip.backs.filter { it.kind == TripBackKind.SUNDAY })

    @Test fun aTripSavedAfterRemovingTakesAColumnTheOfferHas() = runTest {
        val fake = TripsFake().apply { one = sundayOnly(); states = mapOf("e1" to TripState.BACK_GONE) }
        val store = TripStoreFake(listOf(saved()))
        val app = open(fake, store)
        val screen = screen(app); settle()
        screen.remove(); settle()
        fake.states = emptyMap()
        screen.save(); settle()
        assertEquals(TripBackKind.SUNDAY, store.stored.single().back)
        fake.states = mapOf("e1" to TripState.CANCELLED); reconnect(app)
        assertEquals(TripState.CANCELLED, screen.state.value.broken)
    }

    @Test fun aStoredColumnTheTripDoesNotHaveIsFixedOnRead() = runTest {
        val fake = TripsFake().apply { states = mapOf("e1" to TripState.CANCELLED) }
        val app = open(fake, TripStoreFake(listOf(saved(sundayOnly())))); settle()
        assertEquals(TripBackKind.SUNDAY, app.state.value.trips.saved.single().back)
        assertEquals(TripState.CANCELLED, app.state.value.trips.saved.single().state)
    }

    @Test fun aTrainThatMovedColumnsIsStoredUnderTheNewOne() = runTest {
        fun at(kind: TripBackKind, arrives: String) =
            trip("e1").copy(backs = listOf(TripBack(kind, false, run("2099-01-11T17:00:00Z", arrives))))
        val moved = at(TripBackKind.NIGHT, "2099-01-11T22:05:00Z")
        val fake = TripsFake().apply { one = moved }
        val store = TripStoreFake(listOf(saved(at(TripBackKind.SUNDAY, "2099-01-11T21:50:00Z")).copy(back = TripBackKind.SUNDAY)))
        screen(open(fake, store)); settle()
        assertEquals(moved, store.stored.single().trip)
        assertEquals(TripBackKind.NIGHT, store.stored.single().back)
    }

    @Test fun aBrokenTrainIsRememberedAcrossASwitchOfTrains() = runTest {
        val fake = TripsFake().apply { states = mapOf("e1" to TripState.BACK_GONE) }
        val app = open(fake, TripStoreFake(listOf(saved()))); settle()
        fake.checkFails = true
        fun state() = app.state.value.trips.saved.single().state
        app.removeTrip("e1"); app.saveTrip(trip("e1"), TripBackKind.SUNDAY); settle()
        app.removeTrip("e1"); app.saveTrip(trip("e1"), TripBackKind.NIGHT); settle()
        assertEquals(TripState.BACK_GONE, state(), "прибрали неділю")

        fake.checkFails = false; fake.states = mapOf("e1" to TripState.BACK_GONE); reconnect(app)
        fake.states = mapOf("e1" to TripState.OK)
        app.saveTrip(trip("e1"), TripBackKind.SUNDAY); settle()
        assertEquals(TripState.OK, state())
        fake.checkFails = true
        app.removeTrip("e1"); app.saveTrip(trip("e1"), TripBackKind.NIGHT); settle()
        assertEquals(TripState.BACK_GONE, state(), "перемкнули без прибирання")
    }

    @Test fun aMergedEventIsFoundByTheIdTheServerAnswersWith() = runTest {
        val fake = TripsFake().apply { one = trip("e1") }
        val store = TripStoreFake()
        val screen = screen(open(fake, store), id = "old"); settle()
        screen.save(); settle()
        assertEquals("e1", screen.state.value.saved?.trip?.event?.id)
        screen.remove(); settle()
        assertTrue(store.stored.isEmpty())
        assertNull(screen.state.value.saved)
    }

    @Test fun aBrokenSavedTripStaysAndTheNewOneComesAfterRemoving() = runTest {
        val fresh = otherTrain()
        val fake = TripsFake().apply { one = fresh; states = mapOf("e1" to TripState.OUT_GONE) }
        val store = TripStoreFake(listOf(saved()))
        val screen = screen(open(fake, store)); settle()
        assertEquals(trip("e1").out, screen.state.value.trip?.out)
        assertEquals(TripState.OUT_GONE, screen.state.value.broken)
        assertEquals(trip("e1"), store.stored.single().trip)

        fake.states = emptyMap()
        screen.remove(); settle()
        assertNull(screen.state.value.broken)
        assertEquals(fresh.out, screen.state.value.trip?.out)
        screen.save(); settle()
        assertEquals(TripState.OK, store.stored.single().state)
        assertEquals("2098-12-28T10:00:00Z", store.stored.single().savedAt)
    }

    @Test fun aTripKnownToBeBrokenIsNeverSavedAsOk() = runTest {
        val fake = TripsFake().apply { states = mapOf("e1" to TripState.OUT_GONE) }
        fake.boards = mapOf("Київ" to board("Київ", listOf(trip("e1"))))
        val store = TripStoreFake(listOf(saved()))
        val plan = Plan()
        val app = open(fake, store, scheduler = plan)
        app.loadTrips(false); settle()
        app.saveTrip(trip("e1"), TripBackKind.NIGHT); settle()
        assertEquals(TripState.OUT_GONE, store.stored.single().state, "повторне збереження стану не скидає")

        fake.error = AppError.Network; fake.checkFails = true
        val screen = screen(app); settle()
        screen.remove(); settle()
        val asked = fake.checked.size
        screen.save(); settle()
        assertEquals(TripState.OUT_GONE, store.stored.single().state)
        assertEquals(asked + 1, fake.checked.size)
        assertFalse("trip:e1" in plan.ids)
    }

    @Test fun aServerThatCannotAssembleTheTripOffersNothingAfterRemoving() = runTest {
        val fake = TripsFake().apply { states = mapOf("e1" to TripState.CANCELLED) }
        val screen = screen(open(fake, TripStoreFake(listOf(saved())))); settle()
        screen.remove(); settle()
        assertNull(screen.state.value.trip)
        assertFalse(screen.state.value.offline)
        assertFalse(screen.state.value.loading)
    }

    @Test fun aTripSavedFromAnotherHomeDoesNotReplaceThisOne() = runTest {
        val fromLviv = trip("e1").let { it.copy(home = city("Львів"), out = run("2099-01-10T04:00:00Z", "2099-01-10T09:00:00Z")) }
        val fake = TripsFake().apply { one = fromLviv }
        val store = TripStoreFake(listOf(saved()))
        val screen = screen(open(fake, store), home = "Львів"); settle()
        assertNull(screen.state.value.saved)
        assertEquals("Львів", screen.state.value.trip?.home?.city)
        screen.save(); settle()
        assertEquals(listOf("Львів"), store.stored.map { it.trip.home.city })
    }

    @Test fun switchingTheReturnTrainAsksTheServerAgain() = runTest {
        val fake = TripsFake()
        val screen = screen(open(fake, TripStoreFake(listOf(saved())))); settle()
        val asked = fake.checked.size
        screen.pickBack(TripBackKind.SUNDAY); settle()
        assertEquals(asked + 1, fake.checked.size)
    }

    @Test fun anAnswerAboutTheOtherReturnTrainIsIgnored() = runTest {
        val fake = TripsFake().apply { states = mapOf("e1" to TripState.BACK_GONE); checkDelay = 5_000 }
        val app = open(fake, TripStoreFake(listOf(saved())))
        runCurrent()
        app.removeTrip("e1"); app.saveTrip(trip("e1"), TripBackKind.SUNDAY)
        settle()
        assertEquals(TripState.OK, app.state.value.trips.saved.single().state)
    }

    @Test fun aRunningCheckDoesNotBringARemovedTripBack() = runTest {
        val fake = TripsFake().apply { states = mapOf("e1" to TripState.OUT_GONE); checkDelay = 5_000 }
        val app = open(fake, TripStoreFake(listOf(saved(), saved(trip("e2")))))
        runCurrent()
        app.removeTrip("e1"); settle()
        assertEquals(listOf("e2"), app.state.value.trips.saved.map { it.trip.event.id })
    }

    @Test fun comingBackToTheAppChecksTheSavedTripsAgain() = runTest {
        var time = Instant.parse("2098-12-28T10:00:00Z")
        val fake = TripsFake()
        val app = open(fake, TripStoreFake(listOf(saved())), now = { time })
        settle()
        time += 1.minutes; app.resume(); settle()
        assertEquals(2, fake.checked.size)
    }

    @Test fun thePlanOfTripRemindersKeepsTheSystemCap() = runTest {
        val plan = Plan()
        open(TripsFake(), TripStoreFake((1..60).map { saved(trip("e$it")) }), scheduler = plan); settle()
        assertEquals(ReminderRules.MAX_SCHEDULED, plan.ids.size)
    }

    @Test fun aTripSavedAfterTheEveLeavesTheUsualReminder() = runTest {
        val event = Event(
            "e1", "Подія e1", "", EventCategory.MUSIC, "Львів", "Зала", "2099-01-10T17:30:00Z", "2099-01-10T19:00:00Z",
            "Europe/Kyiv", EventStatus.PUBLISHED, 49.8, 24.0, null
        )
        val events = Events().apply { offFeedCards = listOf(event) }
        val plan = Plan()
        val late = saved().copy(savedAt = "2099-01-09T17:00:00Z")
        val app = testApp(events, backgroundScope, auth = Auth().apply { session.value = null }, guestSaves = GuestSaves(listOf("e1")),
            trips = TripsFake(), tripStore = TripStoreFake(listOf(late)), reminder = plan, reminders = Reminders(on = true))
        settle()
        assertTrue(app.state.value.isSaved("e1"))
        assertTrue("e1" in plan.ids)
    }

    @Test fun openingATripFromTheListNeedsNoRequest() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", listOf(trip("e1"))))
        val app = open(fake)
        app.loadTrips(false); settle()
        val screen = screen(app, source = "list"); settle()
        assertEquals("e1", screen.state.value.trip?.event?.id)
        reconnect(app)
        assertEquals(0, fake.ones, "список щойно показав свіжу дошку")
    }

    /** Дошка в пам'яті могла прочекати кілька днів: свіжу щойно показав лише список. */
    @Test fun everyOtherWayInAsksTheServerAboutATripFromTheBoard() = runTest {
        for (source in listOf("push", "artist", "mine", "reminder")) {
            val fake = TripsFake()
            fake.boards = mapOf("Київ" to board("Київ", listOf(trip("e1"))))
            val app = open(fake)
            app.loadTrips(false); settle()

            fake.error = AppError.Network
            val screen = screen(app, source = source); runCurrent()
            assertEquals("e1", screen.state.value.trip?.event?.id, "$source: доки питаємо, копія на екрані")
            settle()
            assertEquals(1, fake.ones, source)
            assertEquals("e1", screen.state.value.trip?.event?.id, "$source: без мережі копія лишається")

            fake.error = null
            reconnect(app)
            assertEquals(2, fake.ones, source)
            assertNull(screen.state.value.trip, "$source: сервер сказав «не складається»")
            assertFalse(screen.state.value.loading); assertFalse(screen.state.value.offline)
        }
    }

    @Test fun thePushAndTheClockChooseTheWeekend() = runTest {
        val fake = TripsFake()
        fake.boards = mapOf("Київ" to board("Київ", listOf(trip("a")), listOf(trip("b"))))
        val app = open(fake)
        val pushed = list(app, saturday = "2099-01-17")
        val late = TripsPresenter(app, "home", null, backgroundScope, StandardTestDispatcher(testScheduler), clock("2099-01-09T12:00:00Z"))
        val early = TripsPresenter(app, "home", null, backgroundScope, StandardTestDispatcher(testScheduler), clock("2099-01-08T12:00:00Z"))
        settle()
        assertEquals(1, pushed.state.value.selected)
        assertEquals(1, late.state.value.selected)
        assertEquals(0, early.state.value.selected)
    }

}
