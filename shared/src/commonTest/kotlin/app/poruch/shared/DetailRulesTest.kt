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
}
