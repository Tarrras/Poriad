package app.poruch.data.local

import app.poruch.data.cache.PoruchDatabase
import app.poruch.data.platformDatabaseDriver
import app.poruch.domain.*
import kotlin.test.*

class LocalTripsTest {
    private val database = PoruchDatabase(platformDatabaseDriver())
    private val city = TripCity("Київ", "до Києва", "у Києві", "з Києва", 50.4501, 30.5234)
    private val run = TripRun("9", "2027-01-09T06:37:00+00:00", "2027-01-09T13:35:00+00:00", false, "https://booking.uz.gov.ua/", fare = 265)
    private val event = TripEvent("e", "Опера", "music", "2027-01-09T17:30:00+00:00", null, null, null, true, null)
    private val saved = SavedTrip(
        Trip(city, city, event, run, listOf(TripBack(TripBackKind.NIGHT, true, run)), listOf(event), "2026-12-24"),
        TripBackKind.NIGHT, "2026-12-25T10:00:00Z", TripState.MOVED
    )

    @Test fun tripsAndHomeSurviveARestart() {
        assertEquals(emptyList(), LocalTrips(database).savedTrips())
        assertNull(LocalTrips(database).tripHome())
        LocalTrips(database).saveTrips(listOf(saved))
        LocalTrips(database).saveTripHome("Львів")
        assertEquals(listOf(saved), LocalTrips(database).savedTrips())
        assertEquals("Львів", LocalTrips(database).tripHome())
    }

    @Test fun aLaterBuildsFieldsDoNotBreakReading() {
        LocalTrips(database).saveTrips(listOf(saved))
        val stored = database.cacheQueries.readDevice("device:trips").executeAsOne()
        database.cacheQueries.writeDevice("device:trips", stored.replace("\"savedAt\"", "\"later\":1,\"savedAt\"").replace("\"MOVED\"", "\"SOLD_OUT\""))
        assertEquals(listOf(saved.copy(state = TripState.UNKNOWN)), LocalTrips(database).savedTrips())
    }

    @Test fun aBrokenTripDoesNotTakeTheOthers() {
        val three = listOf("a", "b", "c").map { saved.copy(trip = saved.trip.copy(event = event.copy(id = it))) }
        LocalTrips(database).saveTrips(three)
        val stored = database.cacheQueries.readDevice("device:trips").executeAsOne()
        database.cacheQueries.writeDevice("device:trips", stored.replace("\"id\":\"b\"", "\"id\":null"))
        assertEquals(listOf(three[0], three[2]), LocalTrips(database).savedTrips())
    }

    @Test fun damagedRecordMeansNoTrips() {
        database.cacheQueries.writeDevice("device:trips", "not json")
        assertEquals(emptyList(), LocalTrips(database).savedTrips())
    }
}
