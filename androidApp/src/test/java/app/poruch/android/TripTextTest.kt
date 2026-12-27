package app.poruch.android

import app.poruch.android.platform.tripText
import app.poruch.android.ui.tripClock
import app.poruch.android.ui.tripDate
import app.poruch.android.ui.tripMoment
import app.poruch.android.ui.tripTimes
import app.poruch.android.ui.tripWeekend
import app.poruch.android.ui.tripWhen
import app.poruch.domain.EventReminder
import app.poruch.domain.TripRun
import java.io.File
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TripTextTest {
    private val phone = TimeZone.getDefault()

    // Телефон у Варшаві: час потяга й події все одно київський.
    @BeforeTest fun abroad() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Warsaw"))
    @AfterTest fun home() = TimeZone.setDefault(phone)

    private fun run(from: String, to: String) = TripRun("9", from, to, false, "")

    @Test fun trainTimesAreInKyivAndNameTheDayOnlyWhenItChanges() {
        assertEquals("сб\u00a008:37" to "15:35", tripTimes(run("2027-01-09T06:37:00+00:00", "2027-01-09T13:35:00+00:00")))
        assertEquals("пт\u00a022:12" to "сб\u00a006:44", tripTimes(run("2027-01-08T20:12:00Z", "2027-01-09T04:44:00Z")))
        assertEquals("19:30", tripClock("2027-01-09T17:30:00Z"))
        assertEquals("сб\u00a019:30", tripMoment("2027-01-09T17:30:00Z"))
        assertEquals("сб\u00a09\u00a0січня о\u00a018:00", tripWhen("2027-01-09T16:00:00Z"))
    }

    @Test fun aWeekendIsNamedByItsSaturday() {
        assertEquals("9–10\u00a0січня", tripWeekend("2027-01-09"))
        assertEquals("9–10\u00a0січ", tripWeekend("2027-01-09", short = true))
        assertEquals("26–27\u00a0гру", tripWeekend("2026-12-26", short = true))
        assertEquals("31\u00a0жовтня – 1\u00a0листопада", tripWeekend("2026-10-31"))
        assertEquals("31\u00a0жов – 1\u00a0лис", tripWeekend("2026-10-31", short = true))
        assertEquals("28\u00a0грудня", tripDate("2026-12-28"))
    }

    // Рядки читаємо файлом: юніт-тест ресурсів Android не бачить.
    @Test fun anHourNeverLeavesItsPreposition() {
        val strings = Regex("<string name=\"((?:trip|trips|reminder_trip)(?:_\\w+)?)\">(.*?)</string>")
            .findAll(File("src/main/res/values/strings.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }
        assertTrue("reminder_trip" in strings && "trip_remind" in strings)
        assertEquals(emptyMap(), strings.filterValues { " о %" in it })
    }

    @Test fun aTripReminderSpeaksOfTheTrainAndNotOfTheTicket() {
        val eve = EventReminder("trip:1", "Rock Legends", "Опера", 0, tomorrowAt = "08:37", startsAt = "19:30", tripTo = "до Львова")
        assertEquals(R.string.reminder_trip to listOf("08:37", "до Львова", "19:30"), eve.tripText())
        assertEquals(
            R.string.reminder_trip_day to listOf("22:12", "до Одеси", "у суботу", "16:00"),
            eve.copy(tomorrowAt = "22:12", startsAt = "16:00", tripTo = "до Одеси", eventDay = "у суботу").tripText()
        )
        val sale = EventReminder("trip-sale:1", "Rock Legends", "Опера", 0, tripTo = "до Львова")
        assertEquals(R.string.reminder_trip_sale to listOf("до Львова"), sale.tripText())
        assertNull(EventReminder("1", "Rock Legends", "Опера", 0, startsAt = "19:30").tripText(), "квиток на подію")
    }
}
