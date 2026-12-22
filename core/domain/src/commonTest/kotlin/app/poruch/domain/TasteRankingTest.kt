package app.poruch.domain

import kotlin.test.*
import kotlin.time.Instant

class TasteRankingTest {
    private val now = Instant.parse("2030-09-04T09:00:00Z")

    private fun event(
        id: String, category: EventCategory = EventCategory.MUSIC, startsAt: String = "2030-09-06T19:00:00+03:00",
        capacity: Int = 20, attendees: Int = 0, status: EventStatus = EventStatus.PUBLISHED
    ) = Event(
        id = id, title = id, description = "", category = category, city = "Київ", address = "Поділ",
        startsAt = startsAt, endsAt = startsAt, timeZone = "Europe/Kyiv", status = status,
        latitude = 50.45, longitude = 30.52,
        gathering = Gathering(
            organizerId = "organizer", organizerName = "Організатор",
            capacity = capacity, attendeeCount = attendees, joined = false
        )
    )

    private fun listing(id: String, category: EventCategory = EventCategory.MUSIC, startsAt: String = "2030-09-06T19:00:00+03:00") = Event(
        id = id, title = id, description = "", category = category, city = "Київ", address = "Поділ",
        startsAt = startsAt, endsAt = startsAt, timeZone = "Europe/Kyiv", status = EventStatus.PUBLISHED,
        latitude = 50.45, longitude = 30.52, listing = Listing(sourceName = "Karabas")
    )

    // 2030-09-06 — п'ятниця, 2030-09-07 — субота.
    private val fridayEvening = "2030-09-06T19:00:00+03:00"
    private val fridayMorning = "2030-09-06T10:00:00+03:00"
    private val saturdayEvening = "2030-09-07T20:00:00+03:00"
    private val saturdayMorning = "2030-09-07T11:00:00+03:00"

    @Test fun slotsFollowTheEventsOwnClock() {
        assertEquals(TimeSlot.WEEKDAY_EVENING, TasteRanking.slotOf(event("a", startsAt = fridayEvening)))
        assertEquals(TimeSlot.WEEKDAY_DAY, TasteRanking.slotOf(event("b", startsAt = fridayMorning)))
        assertEquals(TimeSlot.WEEKEND_EVENING, TasteRanking.slotOf(event("c", startsAt = saturdayEvening)))
        assertEquals(TimeSlot.WEEKEND_DAY, TasteRanking.slotOf(event("d", startsAt = saturdayMorning)))
    }

    @Test fun theChosenSubjectComesFirst() {
        val taste = Taste(interests = listOf(EventCategory.ART), answered = true)
        val ranked = TasteRanking.rank(listOf(event("music"), event("art", category = EventCategory.ART)), taste, now)
        assertEquals("art", ranked.first().id)
    }

    @Test fun cinemaIsCuratedOnlyByInterest() {
        val evenings = Taste(times = listOf(TimeSlot.WEEKDAY_EVENING), answered = true)
        val film = listing("film", EventCategory.CINEMA, fridayEvening)
        assertEquals(listOf("concert"), TasteRanking.matching(listOf(film, listing("concert", startsAt = fridayEvening)), evenings).map { it.id })
        assertFalse(TasteRanking.matches(film, evenings))
        assertTrue(TasteRanking.matches(film, evenings.copy(interests = listOf(EventCategory.CINEMA))))
    }

    @Test fun kidsAreCuratedOnlyByInterest() {
        val evenings = Taste(times = listOf(TimeSlot.WEEKDAY_EVENING), answered = true)
        val show = listing("show", EventCategory.KIDS, fridayEvening)
        assertFalse(TasteRanking.matches(show, evenings))
        assertFalse(Taste().curates(EventCategory.KIDS))
        assertTrue(TasteRanking.matches(show, evenings.copy(interests = listOf(EventCategory.KIDS))))
        assertTrue(Taste().curates(EventCategory.ART))
    }

    @Test fun wantedCompanyLiftsAmongEqualsButNotOverInterest() {
        fun entry(id: String, category: EventCategory, company: Int) = EventIndexEntry(
            id, 50.45, 30.52, category, fridayEvening, "Europe/Kyiv", id, EventOrigin.IMPORT, companyCount = company
        )
        val taste = Taste(interests = listOf(EventCategory.ART), answered = true)
        val ranked = TasteRanking.rank(
            listOf(entry("music", EventCategory.MUSIC, 0), entry("art", EventCategory.ART, 0),
                   entry("art-company", EventCategory.ART, 2), entry("music-company", EventCategory.MUSIC, 3)),
            taste, now
        )
        assertEquals(listOf("art-company", "art", "music-company", "music"), ranked.map { it.id })
    }

    @Test fun nothingIsEverDropped() {
        val taste = Taste(interests = listOf(EventCategory.ART), times = listOf(TimeSlot.WEEKEND_DAY), answered = true)
        val all = listOf(event("a"), event("b", category = EventCategory.FOOD), event("c", category = EventCategory.SPORT))
        assertEquals(all.map { it.id }.toSet(), TasteRanking.rank(all, taste, now).map { it.id }.toSet())
    }

    @Test fun aFreeEveningOutranksASubjectlessMatch() {
        val taste = Taste(times = listOf(TimeSlot.WEEKEND_EVENING), answered = true)
        val ranked = TasteRanking.rank(
            listOf(event("friday", startsAt = fridayEvening), event("saturday", startsAt = saturdayEvening)), taste, now
        )
        assertEquals("saturday", ranked.first().id)
    }

    @Test fun aFullEventSinksBelowAnOpenOne() {
        val taste = Taste(interests = listOf(EventCategory.MUSIC), answered = true)
        val ranked = TasteRanking.rank(
            listOf(event("full", capacity = 10, attendees = 10), event("open", capacity = 10)), taste, now
        )
        assertEquals("open", ranked.first().id)
    }

    @Test fun aCancelledEventGoesLast() {
        val taste = Taste(interests = listOf(EventCategory.MUSIC), answered = true)
        val ranked = TasteRanking.rank(
            listOf(event("cancelled", status = EventStatus.CANCELLED), event("other", category = EventCategory.FOOD)), taste, now
        )
        assertEquals("cancelled", ranked.last().id)
    }

    @Test fun anIntimateTasteRanksTheSmallRoomHigher() {
        val taste = Taste(crowd = Crowd.INTIMATE, answered = true)
        val ranked = TasteRanking.rank(listOf(event("hall", capacity = 200), event("table", capacity = 8)), taste, now)
        assertEquals("table", ranked.first().id)
    }

    @Test fun withoutAnswersTheOrderIsSimplyChronological() {
        val ranked = TasteRanking.rank(
            listOf(event("later", startsAt = saturdayEvening), event("sooner", startsAt = fridayMorning)),
            Taste(answered = true), now
        )
        assertEquals(listOf("sooner", "later"), ranked.map { it.id })
    }

    @Test fun onlyAnAnsweredQuestionMakesASuggestion() {
        val taste = Taste(interests = listOf(EventCategory.ART), times = listOf(TimeSlot.WEEKEND_EVENING), answered = true)
        assertTrue(TasteRanking.matches(event("a", category = EventCategory.ART), taste))
        assertFalse(TasteRanking.matches(event("c", category = EventCategory.FOOD, startsAt = fridayMorning), taste))
        assertFalse(TasteRanking.matches(event("d", category = EventCategory.ART, status = EventStatus.CANCELLED), taste))
    }

    @Test fun chosenSubjectsFilterAndTimeOnlyRanks() {
        val taste = Taste(interests = listOf(EventCategory.FOOD), times = listOf(TimeSlot.WEEKEND_EVENING), answered = true)
        // Вистава в обраний вечір — не «для вас», якщо обрано інші жанри: інакше стос добиває театром.
        assertFalse(TasteRanking.matches(event("play", category = EventCategory.ART, startsAt = saturdayEvening), taste))
        assertTrue(TasteRanking.matches(event("dinner", category = EventCategory.FOOD, startsAt = fridayMorning), taste))
        // Жанрів не обрано — підбираємо за часом.
        val evenings = taste.copy(interests = emptyList())
        assertTrue(TasteRanking.matches(event("play", category = EventCategory.ART, startsAt = saturdayEvening), evenings))
        assertFalse(TasteRanking.matches(event("play", category = EventCategory.ART, startsAt = fridayMorning), evenings))
    }

    @Test fun aListingNeverOutranksACommunityEventItTies() {
        val taste = Taste(interests = listOf(EventCategory.MUSIC), answered = true)
        val ranked = TasteRanking.rank(listOf(listing("afisha"), event("community")), taste, now)
        assertEquals(listOf("community", "afisha"), ranked.map { it.id })
        assertTrue(TasteRanking.score(event("community"), taste, now) > TasteRanking.score(listing("afisha"), taste, now))
    }

    @Test fun theOrganizersOwnAnnouncementGoesBeforeAListingItTies() {
        // Обидві далі за SOON_HOURS: бонус близькості не розрізняє їх.
        fun entry(id: String, source: String, startsAt: String = "2030-09-10T19:00:00+03:00") = EventIndexEntry(
            id = id, latitude = 46.48, longitude = 30.73, category = EventCategory.GAMES, startsAt = startsAt,
            timeZone = "Europe/Kyiv", title = id, origin = EventOrigin.IMPORT, source = source
        )
        val afisha = entry("afisha", "karabas")
        val own = entry("own", EventIndexEntry.ORGANIZER_SOURCE, startsAt = "2030-09-12T19:00:00+03:00")
        // Без відповідей і з ними: бал рівний, тож раніша афіша не обходить анонс організатора.
        assertEquals(listOf("own", "afisha"), TasteRanking.rank(listOf(afisha, own), Taste(), now).map { it.id })
        val games = Taste(interests = listOf(EventCategory.GAMES), answered = true)
        assertEquals(listOf("own", "afisha"), TasteRanking.rank(listOf(afisha, own), games, now).map { it.id })
        // Смак сильніший: афіша з вищим балом лишається вище.
        val music = entry("music", "karabas", startsAt = "2030-09-14T19:00:00+03:00").copy(category = EventCategory.MUSIC)
        val musicTaste = Taste(interests = listOf(EventCategory.MUSIC), answered = true)
        assertEquals(listOf("music", "own"), TasteRanking.rank(listOf(own, music), musicTaste, now).map { it.id })
    }

    @Test fun theServerTierBeatsTasteAndTime() {
        fun entry(id: String, tier: Int, category: EventCategory, startsAt: String) = EventIndexEntry(
            id = id, latitude = 46.48, longitude = 30.73, category = category, startsAt = startsAt,
            timeZone = "Europe/Kyiv", title = id, origin = EventOrigin.IMPORT, tier = tier
        )
        val soonMusic = entry("afisha", 2, EventCategory.MUSIC, "2030-09-10T19:00:00+03:00")
        val laterGames = entry("own", 1, EventCategory.GAMES, "2030-09-20T19:00:00+03:00")
        val latest = entry("pin", 0, EventCategory.GAMES, "2030-09-30T19:00:00+03:00")
        val music = Taste(interests = listOf(EventCategory.MUSIC), answered = true)
        for (taste in listOf(Taste(), music)) {
            assertEquals(listOf("pin", "own", "afisha"), TasteRanking.rank(listOf(soonMusic, laterGames, latest), taste, now).map { it.id })
        }
    }

    @Test fun crowdSizeIsNotAskedOfAListing() {
        val taste = Taste(crowd = Crowd.INTIMATE, answered = true)
        assertEquals(
            TasteRanking.score(listing("afisha"), taste, now) + TasteRanking.CROWD + TasteRanking.SEATS,
            TasteRanking.score(event("table", capacity = 8), taste, now)
        )
    }

    @Test fun whatIsAlreadyUnderwayCountsAsNowNotAsTheDayItBegan() {
        val underway = listOf(
            listing("вчорашній", startsAt = "2030-09-03T19:00:00+03:00"),
            listing("липневий", startsAt = "2030-07-16T10:00:00+03:00")
        ).map { it.copy(endsAt = "2030-09-30T20:00:00+03:00") }
        val future = listing("завтрашній", startsAt = "2030-09-06T19:00:00+03:00")

        val ranked = TasteRanking.rank(underway + future, Taste(), now)
        assertEquals(listOf("вчорашній", "липневий", "завтрашній"), ranked.map { it.id })
    }

    @Test fun brokenTimestampsRankWithoutThrowing() {
        val broken = event("broken", startsAt = "not-a-date").copy(timeZone = "Mars/Olympus")
        val ranked = TasteRanking.rank(listOf(broken, event("fine")), Taste(interests = listOf(EventCategory.MUSIC), answered = true), now)
        assertEquals(2, ranked.size)
        assertNull(TasteRanking.slotOf(broken))
    }

    @Test fun twoSavesOfOneGenreCountAsAnInterest() {
        val acted = listOf(EventCategory.ART, EventCategory.MUSIC, EventCategory.ART, EventCategory.UNKNOWN, EventCategory.UNKNOWN,
            EventCategory.FOOD, EventCategory.FOOD, EventCategory.FOOD)
        assertEquals(listOf(EventCategory.FOOD, EventCategory.ART), TasteRanking.felt(acted), "one save is not yet a taste")
        val chosen = Taste(interests = listOf(EventCategory.ART))
        assertEquals(listOf(EventCategory.ART, EventCategory.FOOD), chosen.with(TasteRanking.felt(acted)).interests)
        assertSame(chosen, chosen.with(listOf(EventCategory.ART)), "nothing new keeps the same taste for reference checks")
    }
}
