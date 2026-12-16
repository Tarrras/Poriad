package app.poruch.domain

import kotlin.test.*
import kotlin.time.Instant

class PassRulesTest {
    private val now = Instant.parse("2026-12-16T12:00:00Z")
    private val me = "me"

    // Київ узимку — UTC+2: 06:00Z = 08:00, 20:30Z = 22:30.
    private fun event(
        id: String, startsAt: String = "2026-11-10T16:00:00Z", category: EventCategory = EventCategory.GAMES,
        joined: Boolean = true, organizer: String = "org", came: Int = 5, status: EventStatus = EventStatus.PUBLISHED,
        address: String = "Поділ"
    ) = Event(
        id = id, title = id, description = "", category = category, city = "Київ", address = address,
        startsAt = startsAt, endsAt = Instant.parse(startsAt).plus(kotlin.time.Duration.parse("2h")).toString(),
        timeZone = "Europe/Kyiv", status = status, latitude = 0.0, longitude = 0.0,
        gathering = Gathering(organizer, "Орг", 10, came, joined)
    )

    private fun ticket(id: String, startsAt: String, eventId: String? = null, addedAt: String = startsAt) = WalletTicket(
        id = id, file = "$id.pdf", kind = TicketKind.PDF, title = "Концерт $id", place = "Палац", startsAt = startsAt,
        timeZone = "Europe/Kyiv", eventId = eventId, addedAt = addedAt
    )

    private fun stubs(events: List<Event>, tickets: List<WalletTicket> = emptyList(), known: (String) -> Event? = { null }) =
        PassRules.stubs(events, me, tickets, known, now)

    @Test fun theStubDateIsTheDayWhereTheEventHappened() {
        // 22:30Z 31.12 — у Києві вже 00:30 першого січня.
        val stub = Stub("s", "e", "Новий рік", EventCategory.MUSIC, Instant.parse("2026-12-31T22:30:00Z"), "Europe/Kyiv", null)
        assertEquals("01.01", stub.dayMonth)
    }

    @Test fun onlyConfirmedPastAttendanceAndPastTicketsLeaveStubs() {
        val events = listOf(
            event("went"), event("future", startsAt = "2026-12-20T16:00:00Z"), event("notJoined", joined = false),
            event("cancelled", status = EventStatus.CANCELLED), event("mine", organizer = me)
        )
        val tickets = listOf(ticket("t1", "2026-11-01T17:00:00Z"), ticket("t2", "2026-12-30T17:00:00Z"), ticket("dup", "2026-11-10T16:00:00Z", eventId = "went"))
        assertEquals(listOf("went", "ticket:t1"), stubs(events, tickets).map { it.id })
    }

    @Test fun aTicketAddedAfterTheEventIsNotAStub() {
        val late = ticket("late", "2026-11-01T17:00:00Z", addedAt = "2026-11-02T09:00:00Z")
        val atTheDoor = ticket("door", "2026-11-03T17:00:00Z", addedAt = "2026-11-03T17:30:00Z")
        assertEquals(listOf("ticket:door"), stubs(emptyList(), listOf(late, atTheDoor)).map { it.id })
    }

    @Test fun guestHasNoStubs() {
        assertEquals(emptyList(), PassRules.stubs(listOf(event("went")), null, emptyList(), { null }, now))
    }

    @Test fun walletTicketTakesTheGenreOfItsEvent() {
        val concert = event("concert", category = EventCategory.MUSIC, joined = false)
        val stub = stubs(emptyList(), listOf(ticket("t", "2026-11-01T17:00:00Z", eventId = "concert"))) { concert }.single()
        assertEquals(EventCategory.MUSIC, stub.category)
        assertEquals(EventCategory.UNKNOWN, stubs(emptyList(), listOf(ticket("x", "2026-11-01T17:00:00Z"))).single().category)
    }

    @Test fun levelsByStubCountAndTapeToTheNext() {
        fun pass(n: Int) = PassRules.pass(
            (1..n).map { stubs(listOf(event("e$it", startsAt = "2026-11-${(it % 28 + 1).toString().padStart(2, '0')}T16:00:00Z"))).single() },
            0, emptyList(), EventCategory.SOCIAL
        )
        assertNull(pass(0).level); assertEquals(PassLevel.FIRST, pass(0).next); assertEquals(1, pass(0).toNext)
        with(pass(7)) { assertEquals(PassLevel.REGULAR, level); assertEquals(PassLevel.SOUL, next); assertEquals(5, toNext); assertEquals(7, tapeTotal); assertEquals(2, tapeFilled) }
        with(pass(25)) { assertEquals(PassLevel.LEGEND, level); assertNull(next); assertEquals(0, toNext) }
    }

    @Test fun passColourIsTheMostVisitedGenreThenTheLatest() {
        val s = stubs(listOf(
            event("a", "2026-11-01T16:00:00Z", EventCategory.MUSIC), event("b", "2026-11-02T16:00:00Z", EventCategory.GAMES),
            event("c", "2026-11-03T16:00:00Z", EventCategory.MUSIC), event("d", "2026-11-04T16:00:00Z", EventCategory.GAMES)
        ))
        assertEquals(EventCategory.GAMES, PassRules.pass(s, 0, emptyList(), EventCategory.SOCIAL).color)
        assertEquals(EventCategory.ART, PassRules.pass(emptyList(), 0, emptyList(), EventCategory.ART).color)
    }

    @Test fun stampsComeFromRealHabits() {
        val s = stubs(listOf(
            event("run", "2026-11-28T06:00:00Z", EventCategory.SPORT, address = "Труханів"),   // сб 08:00
            event("night", "2026-11-29T20:30:00Z", EventCategory.ART, address = "Плюс один"), // нд 22:30
            event("games", "2026-11-12T16:00:00Z", EventCategory.GAMES, address = "плюс один ")
        ))
        val hosted = listOf(event("host", organizer = me, came = 4))
        val stamps = PassRules.pass(s, 2, hosted, EventCategory.SOCIAL).stamps.associateBy { it.stamp }
        assertEquals("games", stamps.getValue(PassStamp.FIRST_STUB).stub?.id)
        assertEquals("run", stamps.getValue(PassStamp.EARLY_BIRD).stub?.id)
        assertEquals("night", stamps.getValue(PassStamp.NIGHT_SHIFT).stub?.id)
        assertEquals("run", stamps.getValue(PassStamp.BOTH_DAYS).stub?.id)
        with(stamps.getValue(PassStamp.CAME_BACK)) { assertTrue(earned); assertEquals("night", stub?.id) }
        with(stamps.getValue(PassStamp.FIVE_GENRES)) { assertFalse(earned); assertEquals(3, done) }
        with(stamps.getValue(PassStamp.HONEST_WORD)) { assertFalse(earned); assertEquals(2, done); assertEquals(3, goal) }
        with(stamps.getValue(PassStamp.GATHERED)) { assertTrue(earned); assertEquals(4, done); assertEquals("host", stub?.id) }
    }

    @Test fun nextGenreIsTheSoonestOneNotVisitedYet() {
        val pass = PassRules.pass(stubs(listOf(event("went", category = EventCategory.GAMES))), 0, emptyList(), EventCategory.SOCIAL)
        val feed = listOf(
            event("games", "2026-12-17T16:00:00Z", EventCategory.GAMES, joined = false),
            event("comedyLate", "2026-12-19T16:00:00Z", EventCategory.COMEDY, joined = false),
            event("comedy", "2026-12-18T16:00:00Z", EventCategory.COMEDY, joined = false)
        )
        assertEquals("comedy", PassRules.nextGenre(pass, feed, Taste(), now)?.id)
        assertEquals("games", PassRules.nextGenre(ProfilePass(), feed, Taste(listOf(EventCategory.GAMES)), now)?.id)
        assertNull(PassRules.nextGenre(pass, feed.take(1), Taste(), now))
    }

    @Test fun nextGenreSkipsWhatTheFeedDoesNotOfferAndTakesWhatIsOnNowFirst() {
        val pass = PassRules.pass(stubs(listOf(event("went", category = EventCategory.MUSIC))), 0, emptyList(), EventCategory.SOCIAL)
        val feed = listOf(
            event("kids", "2026-12-17T10:00:00Z", EventCategory.KIDS, joined = false),
            event("art", "2026-12-17T16:00:00Z", EventCategory.ART, joined = false),
            // Виставка йде три тижні: зараз, але не «раніше за все».
            event("show", "2026-11-25T08:00:00Z", EventCategory.COMEDY, joined = false).copy(endsAt = "2027-01-10T18:00:00Z")
        )
        val music = Taste(listOf(EventCategory.MUSIC))
        assertEquals("show", PassRules.nextGenre(pass, feed, music, now)?.id)
        assertEquals("art", PassRules.nextGenre(pass, feed.take(2), music, now)?.id)
        assertEquals("kids", PassRules.nextGenre(pass, feed.take(2), Taste(listOf(EventCategory.KIDS)), now)?.id)
    }

    @Test fun oneEveningIsOneStub() {
        val listing = event("listing", joined = false).copy(gathering = null)
        val together = event("together").let { it.copy(gathering = it.gathering!!.copy(companionOf = CompanionParent("listing", "Концерт"))) }
        val twoSeats = listOf(ticket("a", "2026-11-01T17:00:00Z", eventId = "gig"), ticket("b", "2026-11-01T17:00:00Z", eventId = "gig"))
        val sameShow = listOf("c", "d").map { ticket(it, "2026-10-01T17:00:00Z").copy(title = "Стендап", place = "Клуб") }
        val s = stubs(listOf(listing, together), listOf(ticket("t", "2026-11-10T16:00:00Z", eventId = "listing")) + twoSeats + sameShow)
        assertEquals(listOf("together", "ticket:a", "ticket:c"), s.map { it.id })
        assertFalse(PassRules.pass(s, 0, emptyList(), EventCategory.SOCIAL).stamps.single { it.stamp == PassStamp.CAME_BACK }.earned)
        assertEquals("a", s[1].ticketId)
        assertNull(s[0].ticketId)
    }
}
