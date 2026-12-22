package app.poruch.domain

import kotlin.test.*

class EventFacetsTest {

    private fun base(gathering: Gathering? = null, listing: Listing? = null, description: String = "") = Event(
        id = "e", title = "Подія", description = description, category = EventCategory.MUSIC,
        city = "Київ", address = "Поділ", startsAt = "2030-09-06T19:00:00Z",
        endsAt = "2030-09-06T22:00:00Z", timeZone = "Europe/Kyiv", status = EventStatus.PUBLISHED,
        latitude = 50.45, longitude = 30.52, gathering = gathering, listing = listing
    )

    private val room = Gathering(organizerId = "u1", organizerName = "Оля", capacity = 10, attendeeCount = 3, joined = false)
    private val afisha = Listing(sourceName = "Karabas", canonicalUrl = "https://kyiv.karabas.com/e/1", priceMin = 350.0)

    @Test fun aListingHasNoSeatsToShow() {
        val event = base(listing = afisha)
        assertNull(event.gathering)
        assertFalse(event.isCommunity)
        assertEquals("Karabas", event.publisherName)
        assertNull(event.organizerId)
    }

    @Test fun aRoomKnowsItsOwnArithmetic() {
        val event = base(gathering = room)
        assertEquals(7, event.gathering?.seatsLeft)
        assertFalse(event.gathering!!.isFull)
        assertTrue(event.isCommunity)
        assertEquals("u1", event.organizerId)
        assertEquals("Оля", event.publisherName)
    }

    @Test fun scarcityIsAFifthOfTheRoomAndNeverFewerThanThree() {
        assertTrue(room.copy(capacity = 100, attendeeCount = 80).isScarce)   // 20 з 100
        assertFalse(room.copy(capacity = 100, attendeeCount = 79).isScarce)  // 21 з 100
        assertTrue(room.copy(capacity = 6, attendeeCount = 3).isScarce)      // 3 місця з малої кімнати
        assertFalse(room.copy(capacity = 6, attendeeCount = 2).isScarce)
        assertFalse(room.copy(capacity = 10, attendeeCount = 10).isScarce)
        // Порожня кімната — не дефіцит.
        assertFalse(room.copy(capacity = 2, attendeeCount = 0).isScarce)
        assertTrue(room.copy(capacity = 2, attendeeCount = 1).isScarce)
    }

    @Test fun stillNeededIsTheMinimumMinusTheCountAndNeverBelowZero() {
        val goal = GatherGoal(8, "2030-09-04T09:00:00Z", GatherState.GATHERING)
        assertEquals(3, room.copy(attendeeCount = 5, goal = goal).stillNeeded)
        assertEquals(0, room.copy(attendeeCount = 8, goal = goal).stillNeeded)
        assertEquals(0, room.copy(attendeeCount = 9, goal = goal).stillNeeded)
        assertEquals(0, room.stillNeeded, "no threshold, nothing to gather")
        assertTrue(room.copy(goal = goal).isGathering)
        assertFalse(room.copy(goal = goal.copy(state = GatherState.GATHERED)).isGathering)
        assertFalse(room.isGathering)
        assertEquals(5, room.copy(attendeeCount = 5, goal = goal).gatheredSoFar)
        assertNull(room.copy(attendeeCount = 0, goal = goal).gatheredSoFar, "nobody yet reads as a count, not 0/8")
    }

    @Test fun onlyABorrowedDescriptionIsCut() {
        val long = "я".repeat(Event.LISTING_DESCRIPTION_PREVIEW + 50)
        val borrowed = base(listing = afisha, description = long)
        assertTrue(borrowed.descriptionTruncated)
        assertEquals(Event.LISTING_DESCRIPTION_PREVIEW + 1, borrowed.displayDescription.length)
        assertTrue(borrowed.displayDescription.endsWith("…"))

        val ours = base(gathering = room, description = long)
        assertFalse(ours.descriptionTruncated)
        assertEquals(long, ours.displayDescription)

        val short = base(listing = afisha, description = "Концерт у МЦКМ")
        assertFalse(short.descriptionTruncated)
        assertEquals("Концерт у МЦКМ", short.displayDescription)
    }

    @Test fun aWithdrawnListingSaysSoAndAButtonWithoutAnAddressIsNotOffered() {
        assertFalse(afisha.isWithdrawn)
        assertTrue(afisha.hasSource)
        // Стан рахується при створенні: `copy(status = …)` його не перераховує, тож знята — новим рядком.
        assertTrue(Listing("Karabas", status = ImportStatus.WITHDRAWN).isWithdrawn)
        assertEquals(ListingState.UNKNOWN, Listing("Karabas", status = ImportStatus.WITHDRAWN).state)
        assertFalse(afisha.copy(canonicalUrl = null).hasSource)
        assertFalse(afisha.copy(canonicalUrl = " ").hasSource)
    }

    @Test fun onlyAnInstagramPostIsAVenueAnnouncement() {
        assertTrue(Listing("Instagram", "https://www.instagram.com/p/DgNyJogoX53/").fromInstagram)
        assertTrue(Listing("Instagram", "https://instagram.com/p/1/").fromInstagram)
        assertFalse(afisha.fromInstagram)
        assertFalse(Listing("X", "https://evil.example/?u=https://www.instagram.com/p/1/").fromInstagram)
        assertFalse(Listing("Instagram", null).fromInstagram)
    }

    @Test fun listingStatesDriveTheStubAndTheTicketButton() {
        val cancelled = base(listing = afisha.copy(state = ListingState.CANCELLED))
        val postponed = base(listing = afisha.copy(state = ListingState.POSTPONED))
        val unknown = base(listing = afisha.copy(state = ListingState.UNKNOWN))
        val moved = afisha.copy(previousStartsAt = "2030-09-05T16:00:00Z")
        assertTrue(cancelled.isCancelled && cancelled.isCalledOff)
        assertTrue(!postponed.isCancelled && postponed.isCalledOff, "postponed greys the stub but is not cancelled")
        assertTrue(!unknown.isCalledOff && unknown.listing!!.isWithdrawn, "not found: no alarm, no ticket button")
        assertTrue(moved.isMoved && !moved.isWithdrawn, "moved is alive")
        assertFalse(afisha.copy(state = ListingState.POSTPONED, previousStartsAt = "2030-09-05T16:00:00Z").isMoved)
    }

    @Test fun aPromoShowsOnlyWhileItLasts() {
        val promo = base(listing = afisha).copy(promoCode = "PORIAD15", promoNote = "−15% на квитки", promoUntil = "2030-09-06T19:00:00Z")
        assertEquals("PORIAD15", promo.activePromo(kotlin.time.Instant.parse("2030-09-06T18:00:00Z")))
        assertNull(promo.activePromo(kotlin.time.Instant.parse("2030-09-06T19:00:00Z")))
        assertNull(promo.copy(promoUntil = null).activePromo(kotlin.time.Instant.parse("2030-09-06T18:00:00Z")))
        assertNull(promo.copy(status = EventStatus.CANCELLED).activePromo(kotlin.time.Instant.parse("2030-09-06T18:00:00Z")))
    }

    @Test fun openEntryIsAFreeListingWithNoTicketLink() {
        assertTrue(Listing("Кафе", isFree = true).isOpenEntry)
        assertFalse(afisha.copy(isFree = true).isOpenEntry, "з посиланням — квитки, хай і безкоштовні")
        assertFalse(Listing("Кафе", priceMin = 200.0).isOpenEntry, "вхід з ціною на місці")
        assertFalse(Listing("Афіша").isOpenEntry, "ціни не знаємо — про вільний вхід не кажемо")
    }

    @Test fun sellersPutThePrimaryFirstAndNameEveryLiveOne() {
        assertEquals(listOf(Offer("Karabas", afisha.canonicalUrl, afisha.priceMin, afisha.isFree, true)), afisha.sellers)
        assertEquals("Karabas", afisha.sellerNames)
        val many = afisha.copy(offers = listOf(
            Offer("Concert.ua", "https://concert.ua/1", 400.0), Offer("Karabas", "https://karabas.com/1", 450.0),
            Offer("Badseller", "https://badseller.net/1", 300.0, live = false), Offer("Без посилання", null)
        ))
        assertEquals("Concert.ua, Karabas, Без посилання", many.sellerNames, "badge names every live seller, not the withdrawn one")
        assertEquals(listOf("Concert.ua", "Karabas", "Badseller"), many.sellers.map { it.sourceName }, "no link, no button")
    }

    @Test fun aSellerReportShowsOnlyWhileTheEventStands() {
        val report = Offer("Badseller", "https://badseller.net/1", live = false, reported = ListingState.CANCELLED)
        val disputed = afisha.copy(offers = listOf(Offer("Concert.ua", "https://concert.ua/1", 400.0), report))
        assertEquals(report, disputed.sellerReport)
        assertTrue(disputed.needsAttention && !disputed.isWithdrawn, "the event stands, the tickets block comes first")
        assertNull(disputed.copy(state = ListingState.CANCELLED).sellerReport, "cancelled: the stamp already says it")
        assertFalse(afisha.needsAttention)
    }

    @Test fun checkedLabelSaysTodayYesterdayOrTheDate() {
        val zone = kotlinx.datetime.TimeZone.of("Europe/Kyiv")
        val now = kotlin.time.Instant.parse("2030-09-06T12:00:00Z")
        assertEquals(CheckedLabel(CheckedDay.TODAY, "09:00", "06.09"), CheckedLabel.of("2030-09-06T06:00:00Z", now, zone))
        assertEquals(CheckedDay.YESTERDAY, CheckedLabel.of("2030-09-05T20:30:00Z", now, zone)?.day)
        // 22:30 UTC 5-го — уже 6-те за Києвом.
        assertEquals(CheckedDay.TODAY, CheckedLabel.of("2030-09-05T22:30:00Z", now, zone)?.day)
        assertEquals(CheckedLabel(CheckedDay.EARLIER, "12:00", "01.09"), CheckedLabel.of("2030-09-01T09:00:00Z", now, zone))
        assertNull(CheckedLabel.of(null, now, zone))
        assertNull(CheckedLabel.of("вчора", now, zone))
    }
}
