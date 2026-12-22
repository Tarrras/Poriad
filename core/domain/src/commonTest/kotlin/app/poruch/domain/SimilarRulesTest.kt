package app.poruch.domain

import kotlin.test.*
import kotlin.time.Instant

class SimilarRulesTest {
    private val now = Instant.parse("2026-12-22T09:00:00Z")

    private fun event(
        startsAt: String = "2026-12-25T17:00:00Z", category: EventCategory = EventCategory.MUSIC, city: HomeLocation = HomeLocation.Kyiv,
        hidden: Boolean = false
    ) = Event(
        id = "open", title = "Відкрита", description = "", category = category, city = city.city, address = if (hidden) "" else "Поділ",
        startsAt = startsAt, endsAt = startsAt, timeZone = "Europe/Kyiv", status = EventStatus.PUBLISHED,
        latitude = if (hidden) 0.0 else city.latitude, longitude = if (hidden) 0.0 else city.longitude,
        gathering = if (hidden) Gathering("o", "Оля", 10, 0, false, addressHidden = true) else null
    )

    private fun entry(
        id: String, startsAt: String, category: EventCategory = EventCategory.MUSIC, sessions: List<Pair<String, String>> = emptyList(),
        at: HomeLocation = HomeLocation.Kyiv, mergedWith: List<String> = emptyList()
    ) = EventIndexEntry(
        id = id, latitude = at.latitude, longitude = at.longitude, category = category, startsAt = startsAt, timeZone = "Europe/Kyiv",
        title = id, origin = EventOrigin.IMPORT, mergedWith = mergedWith,
        sessions = sessions.map { (sid, start) -> EventSession(sid, start, "Europe/Kyiv") }
    )

    private fun pick(
        event: Event, home: List<EventIndexEntry>, map: List<EventIndexEntry> = emptyList(), taste: Taste = Taste(), at: Instant = now
    ) = SimilarRules.pick(event, HomeLocation.Kyiv, home, map, taste, at)

    @Test fun sameEveningComesFirstThenTheNearestDays() {
        val rail = pick(event(), listOf(
            entry("next", "2026-12-26T17:00:00Z"), entry("far", "2026-12-29T17:00:00Z"), entry("before", "2026-12-24T16:00:00Z"),
            entry("late", "2026-12-25T19:00:00Z"), entry("noon", "2026-12-25T10:00:00Z"), entry("other", "2026-12-25T17:00:00Z", EventCategory.ART)
        ))!!
        assertEquals(SimilarKind.GENRE, rail.kind)
        assertEquals(listOf("late", "noon", "next", "before"), rail.picks.map { it.id })
        assertEquals(listOf(SimilarKind.EVENING, SimilarKind.DAY, null, null), rail.picks.map { it.same })
        assertEquals(0, rail.all, "усе вже на рейці")
    }

    @Test fun theOpenedEventItsDuplicateAndItsRunAreNotSimilar() {
        assertNull(pick(event(), listOf(
            entry("open", "2026-12-25T17:00:00Z"), entry("twin", "2026-12-25T17:00:00Z", mergedWith = listOf("open")),
            entry("run", "2026-12-24T17:00:00Z", sessions = listOf("run" to "2026-12-24T17:00:00Z", "open" to "2026-12-25T17:00:00Z"))
        )))
    }

    @Test fun aRunOffersTheSessionNearestToTheOpenedEvent() {
        val run = entry("run", "2026-12-22T17:00:00Z", sessions = listOf("run" to "2026-12-22T17:00:00Z", "run-25" to "2026-12-25T18:00:00Z"))
        assertEquals(listOf("run-25", "x"), pick(event(), listOf(run, entry("x", "2026-12-26T17:00:00Z")))!!.picks.map { it.id })
    }

    @Test fun aLoneGenreFallsBackToTheSameEveningOfAnyGenre() {
        val index = listOf(
            entry("food", "2026-12-26T17:00:00Z", EventCategory.FOOD), entry("art", "2026-12-25T16:00:00Z", EventCategory.ART),
            entry("jazz", "2026-12-25T17:30:00Z"), entry("kids", "2026-12-25T17:00:00Z", EventCategory.KIDS),
            entry("morning", "2026-12-25T08:00:00Z", EventCategory.ART)
        )
        val rail = pick(event(category = EventCategory.FOOD), index)!!
        assertEquals(SimilarKind.EVENING, rail.kind)
        assertEquals(listOf("jazz", "art"), rail.picks.map { it.id }, "дитяче — лише тим, хто його обрав")
        assertNull(pick(event(category = EventCategory.FOOD), index.take(2)), "одної події замало для рейки")
    }

    @Test fun aPastEventCountsFromTodayAndHasNoSameEvening() {
        val past = event(startsAt = "2026-12-10T17:00:00Z")
        val rail = pick(past, listOf(entry("a", "2026-12-23T17:00:00Z"), entry("b", "2026-12-22T17:00:00Z"), entry("gone", "2026-12-22T08:00:00Z")))!!
        assertEquals(listOf("b", "a"), rail.picks.map { it.id })
        assertNull(pick(past, listOf(entry("a", "2026-12-22T17:00:00Z", EventCategory.ART), entry("b", "2026-12-22T18:00:00Z", EventCategory.ART))))
    }

    @Test fun anotherCityUsesOnlyTheMapAroundTheEvent() {
        val odesa = HomeLocation.covered.first { it.city == "Одеса" }
        val home = listOf(entry("k1", "2026-12-25T17:00:00Z"), entry("k2", "2026-12-25T18:00:00Z"))
        assertNull(pick(event(city = odesa), home, home))
        val map = home + List(10) { entry("o$it", "2026-12-25T1$it:00:00Z", at = odesa) }.filter { it.startInstant != null }
        val rail = pick(event(city = odesa), home, map)!!
        assertTrue(rail.picks.all { it.id.startsWith("o") })
        assertEquals(0, rail.all, "«Усі» веде на мапу свого міста, а не Одеси")
    }

    @Test fun aHiddenAddressStillFindsItsCity() {
        val home = listOf(entry("a", "2026-12-25T17:00:00Z"), entry("b", "2026-12-25T18:00:00Z"))
        assertEquals(2, pick(event(hidden = true), home)!!.picks.size)
        assertNull(pick(event(hidden = true, city = HomeLocation("Одеса", 46.48, 30.72)), home, home))
    }

    @Test fun theRailIsCappedAndCountsTheGenreForTheMap() {
        val home = List(10) { entry("m$it", "2026-12-25T1$it:00:00Z") } + entry("next-month", "2027-01-25T17:00:00Z") +
            entry("art", "2026-12-25T17:00:00Z", EventCategory.ART)
        val rail = pick(event(), home)!!
        assertEquals(SimilarRules.LIMIT, rail.picks.size)
        assertEquals(11, rail.all)
    }
}
