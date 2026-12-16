package app.poruch.domain

import kotlin.test.*
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class LiveTest {
    private val now = Instant.parse("2026-12-16T15:00:00Z")

    private fun at(fromNow: Duration, ends: String? = (now + fromNow + 2.hours).toString()) = Event(
        id = "e", title = "e", description = "", category = EventCategory.MUSIC, city = "Київ", address = "",
        startsAt = (now + fromNow).toString(), endsAt = ends ?: "", timeZone = "Europe/Kyiv",
        status = EventStatus.PUBLISHED, latitude = 0.0, longitude = 0.0
    )

    @Test fun countdownFormatsLikeSite() {
        assertEquals(Countdown.Clock(42, 15), at(42.minutes + 15.seconds).countdown(now))
        assertEquals("42:05", Countdown.Clock(42, 5).clock)
        assertEquals(Countdown.Hours(5, 12), at(5.hours + 12.minutes).countdown(now))
        assertEquals(Countdown.Hours(1, 0), at(1.hours).countdown(now), "рівно година — вже години")
        assertNull(at(2.days).countdown(now), "за замовчуванням лише до доби")
        assertEquals(Countdown.Days(2), at(2.days + 1.hours).countdown(now, withinDays = 7))
        assertEquals(Countdown.Days(1), at(1.days + 1.minutes).countdown(now, withinDays = 7))
        assertNull(at(7.days).countdown(now, withinDays = 7))
        assertNull(at(1.hours).copy(status = EventStatus.CANCELLED).countdown(now), "скасованій не відлічуємо")
    }

    @Test fun countdownAfterStart() {
        assertEquals(Countdown.Underway, at(Duration.ZERO).countdown(now))
        assertEquals(Countdown.Underway, at(-30.minutes).countdown(now))
        assertNull(at(-3.hours).countdown(now), "скінчилась годину тому")
        assertEquals(Countdown.Underway, at(-5.days, ends = (now + 2.days).toString()).countdown(now), "виставка йде")
        assertEquals(Countdown.Underway, at(-90.minutes, ends = null).countdown(now), "без кінця — дві години")
        assertNull(at(-3.hours, ends = null).countdown(now))
        assertNull(at(1.hours).copy(startsAt = "not a date").countdown(now))
    }

    @Test fun theMapKnowsWhatIsOnNow() {
        fun entry(fromNow: Duration, minutes: Int?) = EventIndexEntry(
            "e", 0.0, 0.0, EventCategory.MUSIC, (now + fromNow).toString(), "Europe/Kyiv", "e", EventOrigin.IMPORT, minutes = minutes
        )
        assertTrue(entry(-30.minutes, 120).isUnderway(now))
        assertTrue(entry(Duration.ZERO, 120).isUnderway(now))
        assertFalse(entry(-3.hours, 120).isUnderway(now), "закінчилось")
        assertFalse(entry(5.minutes, 120).isUnderway(now), "ще не почалось")
        assertTrue(entry(-5.days, 30 * 24 * 60).isUnderway(now), "виставка йде")
        assertTrue(entry(-90.minutes, null).isUnderway(now), "без тривалості — дві години")
        assertFalse(entry(-3.hours, null).isUnderway(now))
    }

    @Test fun seatsLikeSite() {
        assertEquals(SeatLayout.Dots(viaPoriad = 3, outside = 2, free = 1, queue = 0), SeatLayout.of(5, 2, 6))
        assertEquals(SeatLayout.Dots(6, 0, 0, 0), SeatLayout.of(9, 0, 6), "більше записаних, ніж місць")
        assertEquals(SeatLayout.Dots(6, 0, 0, 12), SeatLayout.of(6, 0, 6, queue = 20), "черга — до 12 за рискою")
        assertEquals(SeatLayout.Meter(30, 60), SeatLayout.of(30, 0, 60))
        assertEquals(0.5f, (SeatLayout.of(30, 0, 60) as SeatLayout.Meter).fraction)
        assertEquals(SeatLayout.Dots(0, 0, 40, 0), SeatLayout.of(0, 0, 40), "40 — ще крапки")
        assertNull(SeatLayout.of(3, 0, 0))
    }

    @Test fun draftReadiness() {
        assertEquals(DraftPart.entries, DraftPart.ready(emptyList()))
        assertEquals(listOf(DraftPart.ABOUT, DraftPart.SEATS), DraftPart.ready(listOf(DraftField.ENDS_AT, DraftField.LOCATION)))
        assertEquals(listOf(DraftPart.WHEN, DraftPart.PLACE), DraftPart.ready(listOf(DraftField.TITLE, DraftField.PRICE)))
    }

    @Test fun anEventWithoutAnEndIsOnForTwoHoursLikeTheCountdown() {
        assertTrue(at(-90.minutes, ends = null).isUnderway(now))
        assertFalse(at(-3.hours, ends = null).isUnderway(now))
        assertEquals(Countdown.Underway, at(-90.minutes, ends = null).countdown(now))
    }

    @Test fun theCatchBarStartsAtTheNextTenMinutesAndStopsAtHalfPastEleven() {
        val kyiv = kotlinx.datetime.TimeZone.of("Europe/Kyiv")
        val window = CatchWindow.of(Instant.parse("2026-12-16T15:03:00Z"), kyiv)!!
        assertEquals(17 * 60 + 10, window.earliest, "17:03 in Kyiv → 17:10")
        assertEquals(CatchWindow.LATEST, window.latest)
        assertNull(window.at(window.earliest), "the first step means «now»")
        assertEquals(Instant.parse("2026-12-16T18:00:00Z"), window.at(20 * 60))
        assertNull(CatchWindow.of(Instant.parse("2026-12-16T21:25:00Z"), kyiv), "23:25 — too late today")
    }

    @Test fun facesAreTheSameOnBothPlatforms() {
        assertEquals("ХС", Faces.initials("Христина Соловій"))
        assertEquals("KA", Faces.initials("Kalush"))
        assertEquals("ОП", Faces.initials("Олег — Петренко"))
        assertEquals("", Faces.initials("+1"))
        // Сума кодів: "ab" = 97 + 98 = 195, 195 % 7 = 6.
        assertEquals(EventCategory.OUTDOORS, Faces.paint("ab"))
    }

    @Test fun chatRunsAreOneAuthorWithinFiveMinutesOfTheSameDay() {
        fun m(id: String, author: String, at: String) = ChatMessage(id, "e", author, author, null, id, at)
        val rows = ChatRules.rows(listOf(
            m("1", "a", "2026-12-16T10:00:00Z"), m("2", "a", "2026-12-16T10:04:00Z"), m("3", "a", "2026-12-16T10:10:00Z"),
            m("4", "b", "2026-12-16T10:11:00Z"), m("5", "b", "2026-12-16T22:30:00Z")
        ), kotlinx.datetime.TimeZone.of("Europe/Kyiv"))
        assertEquals(listOf(true, false, true, true, true), rows.map { it.first })
        assertEquals(listOf(false, true, true, true, true), rows.map { it.last })
        assertEquals(listOf(true, false, false, false, true), rows.map { it.newDay }, "22:30Z is past midnight in Kyiv")
    }
}
