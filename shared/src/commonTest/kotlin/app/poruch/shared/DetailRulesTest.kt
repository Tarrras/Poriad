package app.poruch.shared

import app.poruch.domain.*
import kotlin.test.*

class DetailRulesTest {
    private val room = Gathering("host", "Орг", 10, 9, joined = false)
    private val meet = Event(
        id = "m", title = "Настолки", description = "", category = EventCategory.GAMES, city = "Київ", address = "Поділ",
        startsAt = "2090-01-01T16:00:00Z", endsAt = "2090-01-01T19:00:00Z", timeZone = "Europe/Kyiv",
        status = EventStatus.PUBLISHED, latitude = 0.0, longitude = 0.0, gathering = room
    )

    @Test fun theHeroStampGoesByImportance() {
        assertEquals(HeroStamp.SCARCE, DetailScreenState(event = meet).heroStamp, "one seat left")
        assertEquals(HeroStamp.GOING, DetailScreenState(event = meet.copy(gathering = room.copy(joined = true))).heroStamp)
        assertEquals(HeroStamp.ORGANIZING, DetailScreenState(event = meet, organizer = true).heroStamp)
        assertEquals(HeroStamp.CANCELLED, DetailScreenState(event = meet.copy(status = EventStatus.CANCELLED), organizer = true).heroStamp)
        assertNull(DetailScreenState(event = meet.copy(gathering = room.copy(attendeeCount = 2))).heroStamp)
    }

    @Test fun anOrganizerEditsOnlyTheirOwnMeetupBeforeItStarts() {
        assertTrue(DetailScreenState(event = meet, organizer = true).canEdit)
        assertFalse(DetailScreenState(event = meet, organizer = true, started = true).canEdit)
        assertFalse(DetailScreenState(event = meet.copy(status = EventStatus.CANCELLED), organizer = true).canEdit)
        assertFalse(DetailScreenState(event = meet).canEdit, "not the organizer")
    }

    private val show = meet.copy(gathering = null, listing = Listing("Concert.ua", "https://concert.ua/e", priceMin = 300.0))

    @Test fun companyStandsOnTheCardExceptForQuietKidsEvents() {
        val quiet = DetailScreenState(event = show, canWantCompany = true, companyTeaser = CompanyTeaser.Empty)
        val two = CompanyTeaser(2, emptyList(), false)
        assertTrue(quiet.companyOnCard)
        assertEquals(2, quiet.copy(companyTeaser = two).companyCount)
        val kids = quiet.copy(event = show.copy(category = EventCategory.KIDS))
        assertFalse(kids.companyOnCard)
        assertTrue(kids.companyOffer, "лишилось у «Про подію»")
        assertTrue(kids.copy(companyTeaser = two).companyOnCard, "на дитячій уже шукають")
        assertFalse(quiet.copy(event = show.copy(status = EventStatus.CANCELLED), companyTeaser = two).companyOnCard)
    }

    @Test fun anOwnTicketReplacesThePrice() {
        val ticket = WalletTicket("t", "t.pdf", TicketKind.entries.first(), "Стендап", startsAt = show.startsAt, timeZone = show.timeZone, addedAt = "2026-12-22T09:00:00Z")
        assertEquals(DetailBar.PriceFrom(300.0), DetailScreenState(event = show).guestBar)
        assertEquals(DetailBar.OwnTicket, DetailScreenState(event = show, myTickets = listOf(ticket)).guestBar)
        assertNull(DetailScreenState(event = show, lineup = listOf(LineupFollow(Artist("h", "Ведучий", role = ArtistRole.HOST), false))).mainArtist)
    }
}
