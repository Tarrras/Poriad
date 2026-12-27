package app.poruch.domain

import kotlin.test.*
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

class ReminderRulesTest {
    private val me = "me"
    private val kyiv = TimeZone.of("Europe/Kyiv")
    // Вівторок, 15 вересня 2026, 15:00 за Києвом.
    private val now = Instant.parse("2026-09-15T12:00:00Z")

    private fun event(
        id: String, startsAt: String, organizer: String = "someone", joined: Boolean = false,
        status: EventStatus = EventStatus.PUBLISHED, room: Boolean = true
    ) = Event(
        id = id, title = "Настілки", description = "", category = EventCategory.GAMES, city = "Київ",
        address = "Поділ", startsAt = startsAt, endsAt = startsAt, timeZone = "Europe/Kyiv",
        status = status, latitude = 50.45, longitude = 30.52,
        gathering = if (room) Gathering(organizer, "", 10, 1, joined) else null,
        listing = if (room) null else Listing(sourceName = "Karabas")
    )

    private fun plan(events: List<Event>, saved: List<String> = emptyList(), user: String? = me, enabled: Boolean = true, at: Instant = now, covered: Set<String> = emptySet()) =
        ReminderRules.plan(events, saved, user, enabled, at, kyiv, covered)

    @Test fun ownAndJoinedEventsGetAReminderAnHourBefore() {
        val mine = event("own", "2026-09-15T18:00:00Z", organizer = me)
        val joined = event("joined", "2026-09-16T18:00:00Z", joined = true)
        val reminders = plan(listOf(joined, mine))
        assertEquals(listOf("own", "joined"), reminders.map { it.eventId })
        assertEquals(Instant.parse("2026-09-15T17:00:00Z").toEpochMilliseconds(), reminders.first().fireAtEpochMillis)
        assertTrue(reminders.all { it.tomorrowAt == null })
    }

    @Test fun strangersListingsAndCancelledAreSkipped() {
        val stranger = event("stranger", "2026-09-15T18:00:00Z")
        val listing = event("listing", "2026-09-15T18:00:00Z", room = false)
        val cancelled = event("cancelled", "2026-09-15T18:00:00Z", organizer = me, status = EventStatus.CANCELLED)
        assertTrue(plan(listOf(stranger, listing, cancelled)).isEmpty())
    }

    @Test fun savedEventsGetADayBeforeReminderAtSix() {
        // Четвер, 19:00 за Києвом → середа, 18:00 (15:00 UTC).
        val concert = event("concert", "2026-09-17T16:00:00Z", room = false)
        val reminder = plan(listOf(concert), saved = listOf("concert")).single()
        assertEquals(Instant.parse("2026-09-16T15:00:00Z").toEpochMilliseconds(), reminder.fireAtEpochMillis)
        assertEquals("19:00", reminder.tomorrowAt)
    }

    @Test fun savedForTodayGetsTheHourBefore() {
        // Сьогодні о 21:00: «напередодні о 18:00» вже вчора.
        val tonight = event("tonight", "2026-09-15T18:00:00Z", room = false)
        val reminder = plan(listOf(tonight), saved = listOf("tonight")).single()
        assertEquals(Instant.parse("2026-09-15T17:00:00Z").toEpochMilliseconds(), reminder.fireAtEpochMillis)
        assertNull(reminder.tomorrowAt, "текст — «за годину», а не «завтра»")
    }

    @Test fun savedForTomorrowAfterSixGetsTheHourBefore() {
        // Завтра о 23:00, а зараз за Києвом рівно 18:00.
        val late = event("late", "2026-09-16T20:00:00Z", room = false)
        val six = Instant.parse("2026-09-15T15:00:00Z")
        val reminder = plan(listOf(late), saved = listOf("late"), at = six).single()
        assertEquals(Instant.parse("2026-09-16T19:00:00Z").toEpochMilliseconds(), reminder.fireAtEpochMillis)
        assertNull(reminder.tomorrowAt)
        assertEquals("23:00", plan(listOf(late), saved = listOf("late")).single().tomorrowAt, "до 18:00 — ще напередодні")
    }

    @Test fun savedAndAlreadyToldTheEveningBeforeGetsNoSecondReminder() {
        val tonight = event("tonight", "2026-09-15T18:00:00Z", room = false)
        assertTrue(plan(listOf(tonight), saved = listOf("tonight"), covered = setOf("tonight")).isEmpty())
        // Перенесли на пізніше: вечір напередодні знову попереду.
        val moved = event("tonight", "2026-09-17T16:00:00Z", room = false)
        assertEquals("19:00", plan(listOf(moved), saved = listOf("tonight"), covered = setOf("tonight")).single().tomorrowAt)
    }

    @Test fun toldAreTheEvesThatHaveFiredLately() {
        val at = now.toEpochMilliseconds()
        val eves = mapOf("fired" to at, "ahead" to at + 1, "old" to at - 2.days.inWholeMilliseconds)
        assertEquals(setOf("fired"), ReminderRules.told(eves, now).keys)
    }

    @Test fun savedWithinTheLeadOrCancelledGetsNothing() {
        val soon = event("soon", "2026-09-15T12:30:00Z", room = false)
        val cancelled = event("cancelled", "2026-09-18T16:00:00Z", room = false, status = EventStatus.CANCELLED)
        assertTrue(plan(listOf(soon, cancelled), saved = listOf("soon", "cancelled")).isEmpty())
    }

    @Test fun savedAndJoinedGetsOnlyTheHourBefore() {
        val joined = event("joined", "2026-09-17T16:00:00Z", joined = true)
        val reminder = plan(listOf(joined), saved = listOf("joined")).single()
        assertNull(reminder.tomorrowAt)
        assertEquals(Instant.parse("2026-09-17T15:00:00Z").toEpochMilliseconds(), reminder.fireAtEpochMillis)
    }

    @Test fun nothingWithinTheLeadOrInThePast() {
        val soon = event("soon", "2026-09-15T12:30:00Z", organizer = me)
        val past = event("past", "2026-09-14T18:00:00Z", organizer = me)
        assertTrue(plan(listOf(soon, past)).isEmpty())
    }

    @Test fun nearestFirstUpToTheIosCap() {
        val saved = (1..70).map { day -> event("s$day", (Instant.parse("2026-09-17T16:00:00Z") + day.days).toString(), room = false) }
        val reminders = plan(saved.reversed(), saved = saved.map { it.id })
        assertEquals(ReminderRules.MAX_SCHEDULED, reminders.size)
        assertEquals("s1", reminders.first().eventId)
    }

    @Test fun optOutsGetNothing() {
        val mine = event("own", "2026-09-15T18:00:00Z", organizer = me)
        val concert = event("concert", "2026-09-17T16:00:00Z", room = false)
        assertTrue(plan(listOf(mine, concert), saved = listOf("concert"), enabled = false).isEmpty())
    }

    @Test fun guestsGetOnlyTheirSaves() {
        val joined = event("joined", "2026-09-16T18:00:00Z", joined = true)
        val concert = event("concert", "2026-09-17T16:00:00Z", room = false)
        val reminder = plan(listOf(joined, concert), saved = listOf("concert"), user = null).single()
        assertEquals("concert", reminder.eventId)
        assertEquals("19:00", reminder.tomorrowAt)
        assertTrue(plan(listOf(joined, concert), user = null).isEmpty())
    }

    private fun at(iso: String) = Instant.parse(iso).toEpochMilliseconds()

    @Test fun aSavedTripSaysWhenItWillRemind() {
        val before = Instant.parse("2027-01-01T00:00:00Z")
        assertEquals(at("2027-01-08T16:00:00Z"), ReminderRules.tripEve(saved(), true, before))
        assertNull(ReminderRules.tripEve(saved(), false, before))
        assertNull(ReminderRules.tripEve(saved(), true, Instant.parse("2027-01-08T16:00:00Z")))
        assertNull(ReminderRules.tripEve(saved(state = TripState.MOVED), true, before))
        assertNull(ReminderRules.tripEve(saved().copy(savedAt = "2027-01-08T16:30:00Z"), true, before))
    }

    @Test fun onlyATripThatRemindsSilencesTheEvent() {
        assertTrue(ReminderRules.tripCovers(saved()))
        assertTrue(ReminderRules.tripCovers(saved(state = TripState.UNKNOWN)))
        assertTrue(ReminderRules.tripCovers(saved(state = TripState.OFF_SALE)))
        assertFalse(ReminderRules.tripCovers(saved(state = TripState.CANCELLED)))
        assertFalse(ReminderRules.tripCovers(saved(state = TripState.POSTPONED)))
        assertFalse(ReminderRules.tripCovers(saved().copy(savedAt = "2027-01-08T16:30:00Z")), "напередодні вже минуло")
    }

    @Test fun trips_eve() {
        val reminder = ReminderRules.trips(listOf(saved()), true, now).single()
        assertEquals("trip:e", reminder.eventId)
        assertEquals(at("2027-01-08T16:00:00Z"), reminder.fireAtEpochMillis)
        assertEquals("до Львова", reminder.tripTo)
        assertEquals("08:37", reminder.tomorrowAt)
        assertEquals("19:30", reminder.startsAt)
        assertNull(reminder.eventDay)
    }

    @Test fun trips_eve_friday_night() {
        val night = trip(out = run("2027-01-08T20:34:00Z", "2027-01-09T04:00:00Z"))
        val reminder = ReminderRules.trips(listOf(saved(night)), true, now).single()
        assertEquals(at("2027-01-07T16:00:00Z"), reminder.fireAtEpochMillis)
        assertEquals("у суботу", reminder.eventDay)
        val sunday = trip(startsAt = "2027-01-10T10:00:00Z")
        assertEquals("у неділю", ReminderRules.trips(listOf(saved(sunday)), true, now).single().eventDay)
    }

    @Test fun trips_sale() {
        val closed = trip(
            out = run("2027-01-09T06:37:00Z", "2027-01-09T13:35:00Z", saleFrom = "2026-12-27"),
            back = run("2027-01-09T21:30:00Z", "2027-01-10T04:08:00Z", saleFrom = "2026-12-28")
        )
        val before = Instant.parse("2026-12-20T12:00:00Z")
        val sale = ReminderRules.trips(listOf(saved(closed)), true, before).single { it.eventId == "trip-sale:e" }
        assertEquals(at("2026-12-28T07:00:00Z"), sale.fireAtEpochMillis)
        assertEquals("до Львова", sale.tripTo)
        assertNull(sale.tomorrowAt)
        assertNull(sale.startsAt)
        val after = ReminderRules.trips(listOf(saved(closed)), true, Instant.parse("2026-12-28T07:00:00Z"))
        assertEquals(listOf("trip:e"), after.map { it.eventId })
        for (state in listOf(TripState.UNKNOWN, TripState.OFF_SALE))
            assertEquals(2, ReminderRules.trips(listOf(saved(closed, state)), true, before).size, state.name)
        for (state in TripState.entries - TripState.OK - TripState.UNKNOWN - TripState.OFF_SALE)
            assertEquals(emptyList(), ReminderRules.trips(listOf(saved(closed, state)), true, before), state.name)
        assertEquals(emptyList(), ReminderRules.trips(listOf(saved(closed)), false, before))
    }

    @Test fun aTripReplacesTheUsualReminders() {
        val tomorrow = event("concert", "2026-09-17T16:00:00Z", room = false)
        val tonight = event("tonight", "2026-09-15T18:00:00Z", room = false)
        val ids = listOf("concert", "tonight")
        assertEquals(2, plan(listOf(tomorrow, tonight), saved = ids).size)
        assertTrue(ReminderRules.plan(listOf(tomorrow, tonight), ids, me, true, now, kyiv, trips = ids.toSet()).isEmpty())
    }
}
