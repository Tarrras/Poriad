package app.poruch.domain

import java.util.TimeZone
import kotlin.test.*
import kotlin.time.Instant

class TripZoneTest {
    @Test fun trips_other_zone() {
        val before = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Warsaw"))
        try {
            assertEquals("Europe/Warsaw", kotlinx.datetime.TimeZone.currentSystemDefault().id)
            val reminder = ReminderRules.trips(listOf(saved()), true, Instant.parse("2026-12-25T10:00:00Z")).single()
            assertEquals(Instant.parse("2027-01-08T16:00:00Z").toEpochMilliseconds(), reminder.fireAtEpochMillis)
            assertEquals("08:37", reminder.tomorrowAt)
            assertEquals("19:30", reminder.startsAt)
        } finally {
            TimeZone.setDefault(before)
        }
    }
}
