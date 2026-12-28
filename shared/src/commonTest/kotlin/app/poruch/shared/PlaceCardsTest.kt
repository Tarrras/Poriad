package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import kotlin.test.*
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** «Місця»: картки закладів, куди можна прийти без події. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaceCardsTest {
    private val soon = (Clock.System.now() + 1.hours).toString()

    private fun card(id: String, name: String, genre: EventCategory, latitude: Double = 50.45, longitude: Double = 30.52, upcoming: Int = 0, city: String = "Київ", kind: String = "зал") =
        PlaceCard(Place(id, name, city, "Поділ", latitude, longitude, upcoming), genre, kind, "Прийти й спробувати.", null, null, null, "https://a.invalid/", null, "2026-12-26")

    private val padel = card("padel", "Dynamica", EventCategory.SPORT, 50.46, 30.50, kind = "скеледром і падл")
    private val club = card("club", "Планета Ігор", EventCategory.GAMES, 50.40, 30.60, kind = "клуб настільних ігор")
    private val museum = card("museum", "Музей", EventCategory.ART, 50.45, 30.52, upcoming = 2)

    private fun event(id: String, category: EventCategory, latitude: Double = 50.45, longitude: Double = 30.52, placeId: String? = "museum") = Event(
        id, id, "", category, "Київ", "Поділ", soon, soon, "Europe/Kyiv", EventStatus.PUBLISHED, latitude, longitude,
        listing = Listing("Karabas", placeId = placeId, placeName = placeId?.let { "Музей" })
    )

    private fun events() = Events().apply { placeCards = mapOf("Київ" to listOf(padel, club, museum)) }

    private fun TestScope.settle() { runCurrent(); advanceTimeBy(500); runCurrent() }

    private fun TestScope.presenter(app: PoruchApp) =
        ExplorePresenter(app, backgroundScope, StandardTestDispatcher(testScheduler)).also { runCurrent() }

    private fun tracked(block: (MutableList<Pair<String, Map<String, String>>>) -> Unit) {
        val seen = mutableListOf<Pair<String, Map<String, String>>>()
        PoruchAnalytics.sink = { name, params -> seen += name to params }
        try { block(seen) } finally { PoruchAnalytics.sink = null }
    }

    @Test fun cardsComeWithTheCityAndAreAskedAgainInAnHour() = runTest {
        val events = events()
        var now = Clock.System.now()
        val app = testApp(events, backgroundScope, now = { now }); settle()
        assertEquals(listOf(padel, club, museum), app.state.value.city.placeCards)
        now += 59.minutes
        app.refresh(); settle(); app.resume(); settle()
        assertEquals(listOf("Київ"), events.placeCardCalls, "у межах години не перепитуємо")
        now += 2.minutes
        events.placeCards = mapOf("Київ" to listOf(padel))
        app.resume(); settle()
        assertEquals(2, events.placeCardCalls.size, "стрічка свіжа, а картки перепитуємо")
        assertEquals(listOf(padel), app.state.value.city.placeCards, "прибраний заклад зник, щойно людина повернулась")
        events.placeCards = mapOf("Львів" to listOf(club))
        app.selectCity(CityResult("Львів", 49.84, 24.03)); settle()
        assertEquals(listOf(club), app.state.value.city.placeCards)
        app.close()
    }

    @Test fun aFailureKeepsTheListAndSaysNothing() = runTest {
        val events = events()
        var now = Clock.System.now()
        val app = testApp(events, backgroundScope, now = { now }); settle()
        now += 61.minutes
        events.failPlaceCards = true
        app.resume(); settle()
        assertEquals(3, app.state.value.city.placeCards.size)
        assertNull(app.state.value.notice)
        events.failPlaceCards = false
        app.refresh(); settle()
        assertEquals(3, events.placeCardCalls.size, "невдалу спробу повторюємо, не чекаючи години")
        app.close()
    }

    @Test fun cardsOfTheOldCityNeverLandInTheNewOne() = runTest {
        val events = events().apply { placeCardsDelay = 1_000 }
        val app = testApp(events, backgroundScope); runCurrent()
        app.selectCity(CityResult("Львів", 49.84, 24.03)); runCurrent(); advanceTimeBy(1_500); runCurrent()
        assertEquals(emptyList(), app.state.value.city.placeCards)
        assertEquals("Львів", app.state.value.city.placeCardsOf)
        app.close()
    }

    @Test fun anOpenCardAsksForItsEventsAndMovesTheCameraUnlessItWasTapped() = runTest {
        val events = events().apply { 
            atPlace = mapOf("museum" to listOf(event("run", EventCategory.ART).copy(startsAt = "2020-01-01T10:00:00Z", endsAt = "2090-12-31T18:00:00Z")) +
                (1..9).map { event("e$it", EventCategory.ART).copy(startsAt = "2090-12-1${it}T18:00:00Z", endsAt = "2090-12-1${it}T20:00:00Z") })
        }
        val app = testApp(events, backgroundScope); settle()
        app.openPlaceCard(padel, "map"); settle()
        assertEquals(padel, app.state.value.map.openCard?.card)
        assertEquals(0, app.state.value.map.cardFocus)
        assertEquals(0, events.placeEventCalls, "без подій питати нічого")
        app.openPlaceCard(museum, "list"); settle()
        assertEquals(1, app.state.value.map.cardFocus)
        assertEquals((1..8).map { "e$it" }, app.state.value.map.openCard?.events?.map { it.id }, "виставка, що йде, не відсуває найближчих подій")
        app.closePlaceCard()
        assertNull(app.state.value.map.openCard)
        events.failPlaceEvents = true
        app.openPlaceCard(museum, "search"); settle()
        assertEquals(emptyList(), app.state.value.map.openCard?.events)
        assertNull(app.state.value.notice, "картка корисна й без подій")
        app.close()
    }

    @Test fun anOpenCardSurvivesARefreshThatDropsIt() = runTest {
        val events = events()
        var now = Clock.System.now()
        val app = testApp(events, backgroundScope, now = { now }); settle()
        val presenter = presenter(app)
        presenter.openCard(padel.id, "map"); settle()
        now += 2.hours
        events.placeCards = emptyMap()
        app.resume(); settle()
        assertEquals(padel, presenter.state.value.openCard?.card)
        assertEquals(listOf(padel), presenter.state.value.rings, "її кільце теж лишається")
        presenter.closeCard(); settle()
        assertEquals(emptyList(), presenter.state.value.rings)
        app.close()
    }

    private fun following(place: PlaceCard) = FollowsFake().apply {
        list = listOf(Follow(FollowKind.PLACE, place.id, place.place.name, place.place.city, place.place.address, place.place.latitude, place.place.longitude, upcoming = 0))
    }

    @Test fun aFollowedPlaceOpensItsCard() = runTest {
        val app = testApp(events(), backgroundScope, follows = following(padel)); settle()
        app.openPlace(padel.id); settle()
        assertEquals(padel, app.state.value.map.openCard?.card)
        assertNull(app.state.value.map.placeFocus)
        assertEquals(1, app.state.value.map.cardFocus)
        app.close()
    }

    @Test fun aFollowedPlaceWithMoreEventsThanTheCardShowsOpensThemAll() = runTest {
        val busy = following(padel).apply { list = list.map { it.copy(upcoming = PlaceCardRules.EVENTS_SHOWN + 1) } }
        val app = testApp(events(), backgroundScope, follows = busy); settle()
        app.openPlace(padel.id); settle()
        assertNull(app.state.value.map.openCard)
        assertEquals(padel.id, app.state.value.map.placeFocus?.place?.id)
        app.close()
    }

    @Test fun aFollowedPlaceWithoutACardOpensAsBefore() = runTest {
        val plain = card("plain", "Клуб", EventCategory.MUSIC)
        val app = testApp(events(), backgroundScope, follows = following(plain)); settle()
        app.openPlace(plain.id); settle()
        assertNull(app.state.value.map.openCard)
        assertEquals("plain", app.state.value.map.placeFocus?.place?.id)
        app.close()
    }

    @Test fun aFollowedPlaceInAnotherCitySwitchesTheCityFirst() = runTest {
        val lviv = card("lviv", "Зал", EventCategory.SPORT, 49.84, 24.03, city = "Львів")
        val events = Events().apply { placeCards = mapOf("Львів" to listOf(lviv)) }
        val app = testApp(events, backgroundScope, follows = following(lviv)); settle()
        app.openPlace(lviv.id); settle()
        assertEquals("Львів", app.state.value.city.name)
        assertEquals(lviv, app.state.value.map.openCard?.card)
        assertEquals(listOf(lviv), app.state.value.city.placeCards)
        app.close()
    }

    @Test fun aFollowedPlaceOpensAsBeforeWhenCardsHang() = runTest {
        val lviv = card("lviv", "Зал", EventCategory.SPORT, 49.84, 24.03, city = "Львів")
        val events = events().apply { placeCardsDelay = 60_000 }
        val app = testApp(events, backgroundScope, follows = following(lviv)); runCurrent()
        advanceTimeBy(200); runCurrent()
        app.openPlace(lviv.id); runCurrent(); advanceTimeBy(PlaceCardRules.WAIT_MS + 1); runCurrent()
        assertEquals("Львів", app.state.value.city.name)
        assertEquals("lviv", app.state.value.map.placeFocus?.place?.id)
        app.close()
    }

    @Test fun everyMapFilterHasItsRule() = runTest {
        val events = events()
        val app = testApp(events, backgroundScope); settle()
        val presenter = presenter(app)
        fun shown() = presenter.state.value.placeCards.map { it.id }
        assertEquals(listOf("padel", "club", "museum"), shown())
        assertTrue(presenter.state.value.hasPlaceCards)

        presenter.toggleCategory(EventCategory.SPORT); settle()
        assertEquals(listOf("padel"), shown(), "категорія — лише її жанр")
        presenter.toggleCategory(EventCategory.SPORT); settle()

        app.setSearchText("НАСТІЛЬН"); settle()
        assertEquals(listOf("club"), shown(), "текст — у назві, `kind` чи описі")
        assertEquals(listOf("club"), presenter.state.value.foundCards.map { it.id })
        app.setSearchText(""); settle()
        assertEquals(emptyList(), presenter.state.value.foundCards)

        for (date in listOf(DateFilter.TODAY, DateFilter.TOMORROW, DateFilter.WEEKEND)) {
            app.setDateFilter(date); settle()
            assertEquals(3, shown().size, "дата місць не ховає")
        }
        app.setDateFilter(DateFilter.ANY); settle()

        app.setOnlyAvailable(true); settle()
        assertEquals(emptyList(), shown(), "«З ким» — фільтр про людей")
        assertTrue(presenter.state.value.hasPlaceCards, "чип лишається")
        app.setOnlyAvailable(false); settle()

        val square = District(1, "Київ", "Поділ", null, emptyList(), listOf(doubleArrayOf(30.49, 50.455, 30.51, 50.455, 30.51, 50.465, 30.49, 50.465, 30.49, 50.455)))
        app.selectDistrict(DistrictHit(square, 0), fromHome = false); settle()
        assertEquals(listOf("padel"), shown(), "район — лише в його межах")
        app.close()
    }

    @Test fun anEventAtTheVeryPointReplacesTheRingButNotTheRow() = runTest {
        val events = events().apply { results = listOf(event("a", EventCategory.ART), event("b", EventCategory.ART)) }
        val app = testApp(events, backgroundScope); settle()
        val presenter = presenter(app)
        assertEquals(listOf("padel", "club"), presenter.state.value.rings.map { it.id })
        assertEquals(3, presenter.state.value.placeCards.size)
        presenter.showStack(listOf("a", "b")); settle()
        assertEquals(listOf("padel", "club", "museum"), presenter.state.value.rings.map { it.id }, "відкрите місце має кільце й під міткою")
        presenter.closeCard()
        presenter.toggleCategory(EventCategory.MUSIC); presenter.toggleCategory(EventCategory.MUSIC); settle()
        assertEquals(2, presenter.state.value.totalFound, "місця не входять у лічильник подій")
        assertEquals(mapOf(EventCategory.ART to 2), presenter.state.value.categoryCounts)
        app.close()
    }

    @Test fun aPinOnThePlaceOpensThePlaceUnlessTheLayerIsOff() = runTest {
        val here = event("a", EventCategory.ART)
        val app = testApp(events().apply { results = listOf(here, event("b", EventCategory.ART).copy(latitude = here.latitude + 0.01)) }, backgroundScope); settle()
        val presenter = presenter(app)
        presenter.showStack(listOf("b")); settle()
        assertNull(presenter.state.value.openCard, "мітка деінде — звичайна подія")
        presenter.showStack(listOf("a", "b")); settle()
        assertNull(presenter.state.value.openCard, "кластер із чужою подією — стос")
        presenter.clearStack()
        presenter.showStack(listOf("a")); settle()
        assertEquals("museum", presenter.state.value.openCard?.card?.id)
        assertFalse(presenter.state.value.stackFocused)
        presenter.closeCard(); presenter.showPlaces(false); presenter.showStack(listOf("a")); settle()
        assertNull(presenter.state.value.openCard)
        app.close()
    }

    @Test fun theLayerSwitchHidesRingsExceptTheOpenOne() = tracked { seen ->
        runTest {
            val app = testApp(events(), backgroundScope); settle()
            val presenter = presenter(app)
            presenter.showPlaces(false); settle()
            assertFalse(presenter.state.value.placesOnMap)
            assertEquals(emptyList(), presenter.state.value.rings)
            assertEquals(3, presenter.state.value.placeCards.size, "список лишається")
            presenter.openCard(club.id, "list"); settle()
            assertEquals(listOf(club), presenter.state.value.rings)
            presenter.cardLink("call")
            presenter.showPlaces(true)
            app.close()
        }
        assertEquals(listOf("place_layer", "place_open", "place_link", "place_layer"), seen.map { it.first }.filter { it.startsWith("place_") })
        assertEquals(mapOf<String, Any?>("from" to "list", "genre" to "games", "city" to "Київ"), seen.first { it.first == "place_open" }.second)
        assertEquals(mapOf<String, Any?>("to" to "call", "genre" to "games", "city" to "Київ"), seen.first { it.first == "place_link" }.second)
        assertEquals(mapOf<String, Any?>("on" to "false"), seen.first { it.first == "place_layer" }.second)
    }

    @Test fun placesStandInWhenThereAreNoEvents() = tracked { seen ->
        runTest {
            val events = events().apply { results = listOf(event("m", EventCategory.MUSIC, 50.5, 30.6, null)) }
            val app = testApp(events, backgroundScope); settle()
            val presenter = presenter(app)
            assertEquals(0, presenter.state.value.placesInstead, "події є")
            assertNull(presenter.state.value.countOf(EventCategory.GAMES), "плитка без нуля: подій нема, а місця є")
            assertEquals(0, presenter.state.value.countOf(EventCategory.FOOD))
            assertEquals(1, presenter.state.value.countOf(EventCategory.MUSIC))
            presenter.toggleCategory(EventCategory.GAMES); settle()
            assertEquals(1, presenter.state.value.placesInstead)
            app.close()
        }
        assertEquals(1, seen.count { it.first == "empty_category" }, "подія про брак подій лишається")
    }

    @Test fun aServerPlaceWithACardIsShownOnce() = runTest {
        val events = events().apply { places = listOf(museum.place, Place("hall", "Музей-зал", "Київ", "Поділ", 50.41, 30.41, 4)) }
        val app = testApp(events, backgroundScope); settle()
        val presenter = presenter(app)
        app.setSearchText("музей"); settle()
        assertEquals(listOf("museum"), presenter.state.value.foundCards.map { it.id })
        assertEquals(listOf("hall"), presenter.state.value.places.map { it.id })
        app.close()
    }

    @Test fun nearMeSortsPlacesByDistance() = runTest {
        val app = testApp(events(), backgroundScope); settle()
        val presenter = presenter(app)
        assertNull(presenter.state.value.kmTo(club))
        presenter.nearMe(50.40, 30.60, 10.0); settle()
        assertEquals("club", presenter.state.value.placeCards.first().id)
        assertEquals(0, presenter.state.value.kmTo(club))
        assertTrue(presenter.state.value.kmTo(padel)!! in 9..11)
        app.close()
    }

    @Test fun aPlaceIsFollowedFromItsCard() = runTest {
        val follows = FollowsFake()
        val app = testApp(events(), backgroundScope, follows = follows); settle()
        val presenter = presenter(app)
        presenter.openCard(padel.id, "map"); settle()
        assertTrue(presenter.toggleFollowCard()); settle()
        assertTrue(presenter.state.value.cardFollowing)
        app.close()
    }

    @Test fun aGuestFollowsAfterSigningIn() = runTest {
        val app = testApp(events(), backgroundScope, auth = Auth().apply { session.value = null }); settle()
        val presenter = presenter(app)
        presenter.openCard(padel.id, "map"); settle()
        assertEquals(padel, presenter.state.value.openCard?.card)
        assertFalse(presenter.toggleFollowCard(), "гостя ведемо на вхід")
        app.close()
    }

    @Test fun aServerWithoutCardsLooksLikeBefore() = runTest {
        val app = testApp(Events(), backgroundScope); settle()
        val state = presenter(app).state.value
        assertFalse(state.hasPlaceCards)
        assertEquals(emptyList(), state.rings)
        assertEquals(0, state.countOf(EventCategory.GAMES))
        app.close()
    }

    /** На рівні 15 точка мапи в Одесі — близько 1,65 м: 14 % від 1000 точок — 231 м на південь. */
    @Test fun theRingStaysAboveTheCard() {
        val center = latitudeUnderCard(46.48, height = 1000.0, zoom = 15.0)
        assertTrue(center < 46.48)
        assertEquals(231.0, metersBetween(46.48, 30.73, center, 30.73), 2.0)
    }
}
