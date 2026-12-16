package app.poruch.domain

import kotlin.test.*
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

class MyEventsRulesTest {
    // Четвер, 25 вересня 2026, 12:00 за Києвом.
    private val now = Instant.parse("2026-09-25T09:00:00Z")
    private val kyiv = TimeZone.of("Europe/Kyiv")

    private fun room(
        id: String, starts: String, hours: Int = 2, organizer: String = "host", joined: Boolean = false,
        membership: Membership = if (joined) Membership.APPROVED else Membership.NONE, status: EventStatus = EventStatus.PUBLISHED
    ): Event {
        val start = Instant.parse(starts)
        return Event(
            id = id, title = id, description = "", category = EventCategory.GAMES, city = "Київ", address = "Поділ",
            startsAt = starts, endsAt = (start + kotlin.time.Duration.parse("${hours}h")).toString(), timeZone = "Europe/Kyiv",
            status = status, latitude = 0.0, longitude = 0.0,
            gathering = Gathering(organizerId = organizer, organizerName = "", capacity = 10, attendeeCount = 3, joined = joined, membership = membership)
        )
    }

    private fun board(
        events: List<Event>, saved: List<String> = emptyList(), queued: List<String> = emptyList(),
        requests: List<JoinRequest> = emptyList(), unread: List<String> = emptyList()
    ) = MyEventsRules.board(events, "me", saved, queued, requests, unread, now, kyiv)

    private fun MyEventsBoard.ids(tab: MyEventsTab) = sections(tab).associate { s -> s.group to s.events.map { it.id } }

    @Test fun requestedAndQueuedEventsAreGoing() {
        val events = listOf(
            room("tonight", "2026-09-25T16:30:00Z", joined = true),
            room("asked", "2026-09-27T09:00:00Z", membership = Membership.REQUESTED),
            room("queued", "2026-09-30T16:00:00Z"),
            room("stranger", "2026-09-30T16:00:00Z")
        )
        val b = board(events, queued = listOf("queued"))
        assertEquals(
            mapOf(MyEventsGroup.TODAY to listOf("tonight"), MyEventsGroup.UPCOMING to listOf("asked", "queued")),
            b.ids(MyEventsTab.GOING)
        )
        assertEquals(3, b.goingAhead)
        assertEquals(1, b.awaiting)
    }

    @Test fun pastKeepsOnlyAttendedNotCancelledNewestFirst() {
        val events = listOf(
            room("old", "2026-09-10T16:00:00Z", joined = true),
            room("cancelled", "2026-09-18T16:00:00Z", joined = true, status = EventStatus.CANCELLED),
            room("fresh", "2026-09-24T16:00:00Z", joined = true),
            room("askedPast", "2026-09-23T16:00:00Z", membership = Membership.REQUESTED)
        )
        assertEquals(mapOf(MyEventsGroup.PAST to listOf("fresh", "old")), board(events).ids(MyEventsTab.GOING))
    }

    @Test fun opensWhereSomethingIsAhead() {
        val mineAhead = room("mine", "2026-10-02T16:00:00Z", organizer = "me")
        val wentBefore = room("went", "2026-09-20T16:00:00Z", joined = true)
        val b = board(listOf(mineAhead, wentBefore))
        assertEquals(MyEventsTab.ORGANIZING, b.openingTab)
        assertTrue(b.nothingAhead(MyEventsTab.GOING))
        assertFalse(b.isEmpty(MyEventsTab.GOING))
        assertFalse(b.nothingAhead(MyEventsTab.ORGANIZING))
        assertEquals(MyEventsTab.GOING, board(emptyList()).openingTab)
    }

    @Test fun underwayCountsAsToday() {
        val events = listOf(room("now", "2026-09-25T08:00:00Z", hours = 3, joined = true))
        assertEquals(mapOf(MyEventsGroup.TODAY to listOf("now")), board(events).ids(MyEventsTab.GOING))
    }

    @Test fun ownEventsGoToOrganizingOnly() {
        val events = listOf(
            room("mine", "2026-09-26T15:00:00Z", organizer = "me"),
            room("minePast", "2026-09-18T15:00:00Z", organizer = "me")
        )
        val b = board(events, requests = listOf(
            JoinRequest("mine", "u1", "Дмитро", null, "2026-09-25T08:40:00Z"),
            JoinRequest("minePast", "u2", "Оля", null, "2026-09-17T08:40:00Z")
        ), unread = listOf("mine", "minePast"))
        assertTrue(b.isEmpty(MyEventsTab.GOING))
        assertEquals(
            mapOf(MyEventsGroup.UPCOMING to listOf("mine"), MyEventsGroup.PAST to listOf("minePast")),
            b.ids(MyEventsTab.ORGANIZING)
        )
        assertEquals(1, b.requests)
        assertEquals(3, b.organizingBadge)
    }

    @Test fun savedSplitsByCalendarWeekAndDropsEnded() {
        val events = listOf(
            room("sunday", "2026-09-27T17:00:00Z"),
            room("monday", "2026-09-28T17:00:00Z"),
            room("gone", "2026-09-20T17:00:00Z")
        )
        val b = board(events, saved = listOf("sunday", "monday", "gone"))
        assertEquals(
            mapOf(MyEventsGroup.THIS_WEEK to listOf("sunday"), MyEventsGroup.LATER to listOf("monday")),
            b.ids(MyEventsTab.SAVED)
        )
        assertEquals(2, b.savedAhead)
        assertEquals(1, b.savedThisWeek)
    }

    @Test fun guestSeesOnlySaved() {
        val listing = room("listing", "2026-09-26T15:00:00Z").copy(gathering = null, listing = Listing(sourceName = "Karabas"))
        val events = listOf(room("x", "2026-09-26T15:00:00Z", joined = true), listing)
        val b = MyEventsRules.board(events, null, listOf("listing"), emptyList(), emptyList(), emptyList(), now, kyiv)
        assertTrue(b.going.isEmpty())
        assertTrue(b.organizing.isEmpty())
        assertEquals(mapOf(MyEventsGroup.THIS_WEEK to listOf("listing")), b.ids(MyEventsTab.SAVED))
        assertEquals(MyEventsTab.SAVED, b.openingTab)
        assertEquals(MyEventsBoard(), MyEventsRules.board(events, null, emptyList(), emptyList(), emptyList(), emptyList(), now, kyiv))
    }

    @Test fun walletTicketsHaveTheirOwnTab() {
        val events = listOf(room("tonight", "2026-09-25T16:30:00Z", joined = true))
        fun ticket(id: String, eventId: String?, startsAt: String) =
            WalletTicket(id, "$id.pdf", TicketKind.PDF, id, startsAt = startsAt, timeZone = "Europe/Kyiv", eventId = eventId, addedAt = startsAt)
        val tickets = listOf(
            ticket("own", "tonight", "2026-09-25T16:30:00Z"),
            ticket("theatre", "afisha", "2026-09-27T14:00:00Z"),
            ticket("cinema", null, "2026-09-28T18:00:00Z"),
            ticket("old", null, "2026-09-01T18:00:00Z")
        )
        val mine = MyEventsRules.board(events, "me", emptyList(), emptyList(), emptyList(), emptyList(), now, kyiv, tickets)
        assertEquals(1, mine.goingAhead, "tickets are not events")
        assertEquals(3, mine.ticketsAhead)
        assertTrue(mine.sections(MyEventsTab.TICKETS).isEmpty())
        val guest = MyEventsRules.board(emptyList(), null, emptyList(), emptyList(), emptyList(), emptyList(), now, kyiv, tickets.drop(1))
        assertEquals(2, guest.ticketsAhead)
        assertTrue(guest.anythingAhead)
        assertFalse(guest.nothingAhead(MyEventsTab.TICKETS))
        assertEquals(MyEventsTab.TICKETS, guest.openingTab)
    }

    @Test fun theGoingPanelShowsTwoActionsThatExist() {
        val joined = room("j", "2026-12-20T16:00:00Z", joined = true)
        assertEquals(listOf(GoingAction.TICKET, GoingAction.ROUTE), MyEventsRules.goingActions(joined, hasTicket = true))
        assertEquals(listOf(GoingAction.ROUTE, GoingAction.CHAT), MyEventsRules.goingActions(joined, hasTicket = false))
        val hidden = joined.copy(address = "", gathering = joined.gathering!!.copy(addressHidden = true, joined = false))
        assertEquals(emptyList(), MyEventsRules.goingActions(hidden, hasTicket = false), "no address, no chat before approval")
    }

    @Test fun theHeroIsTheFirstEventAhead() {
        val board = MyEventsBoard(
            going = listOf(MyEventsSection(MyEventsGroup.TODAY, listOf(room("today", "2026-12-16T16:00:00Z")))),
            organizing = listOf(
                MyEventsSection(MyEventsGroup.PAST, listOf(room("old", "2026-11-01T16:00:00Z"))),
                MyEventsSection(MyEventsGroup.UPCOMING, listOf(room("next", "2026-12-20T16:00:00Z")))
            )
        )
        assertEquals("today", board.hero(MyEventsTab.GOING))
        assertEquals("next", board.hero(MyEventsTab.ORGANIZING))
        assertNull(board.hero(MyEventsTab.SAVED))
    }
}
