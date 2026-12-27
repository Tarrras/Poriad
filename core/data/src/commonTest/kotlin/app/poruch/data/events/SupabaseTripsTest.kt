package app.poruch.data.events

import app.poruch.data.SignedInAuth
import app.poruch.data.api.ApiClient
import app.poruch.data.cache.PoruchDatabase
import app.poruch.data.platformDatabaseDriver
import app.poruch.domain.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import kotlin.time.Instant

// Скорочена справжня відповідь dev (public.trip, Київ → Луцьк); fare, sale_from і невідоме поле додані.
private const val TRIP = """{
 "out":{"url":"https://booking.uz.gov.ua/","fare":265,"fast":true,"number":"755","sale_from":"2026-12-28",
  "arrives_at":"2027-01-09T11:00:00+00:00","departs_at":"2027-01-09T05:26:00+00:00"},
 "city":{"in":"у Луцьку","to":"до Луцька","city":"Луцьк","from":"з Луцька","latitude":50.7472,"longitude":25.3254},
 "home":{"in":"у Києві","to":"до Києва","city":"Київ","from":"з Києва","latitude":50.4501,"longitude":30.5234},
 "backs":[{"run":{"url":"https://booking.uz.gov.ua/","fare":null,"fast":false,"number":"98","sale_from":null,
   "arrives_at":"2027-01-10T03:52:00+00:00","departs_at":"2027-01-09T20:22:00+00:00"},"kind":"night","same_day":true},
  {"run":{"url":"https://booking.uz.gov.ua/","fare":null,"fast":true,"number":"756","sale_from":null,
   "arrives_at":"2027-01-10T19:53:00+00:00","departs_at":"2027-01-10T14:17:00+00:00"},"kind":"sunday","same_day":false}],
 "event":{"id":"865e6f9d","why":null,"free":false,"place":"Волинський театр ім. Т.Г. Шевченка","title":"Волинський хор",
  "category":"music","image_url":"https://images.karabas.com/a.jpeg","starts_at":"2027-01-09T16:00:00+00:00","price_from":400},
 "spares":[],"timetable":"2026-12-25","later":{"x":1}
}"""
private const val CITY = """{"in":"у Києві","to":"до Києва","city":"Київ","from":"з Києва","latitude":50.4501,"longitude":30.5234}"""
private const val BOARD = """{"home":$CITY,"cities":[$CITY],"weekends":[{"saturday":"2027-01-09","trips":[$TRIP]},{"saturday":"2027-01-16","trips":[]}]}"""

class SupabaseTripsTest {
    private val sent = mutableListOf<Pair<String, JsonObject>>()

    private fun trips(status: HttpStatusCode = HttpStatusCode.OK, answer: (JsonObject) -> String) = SupabaseTrips(EventRpc(ApiClient(HttpClient(MockEngine { request ->
        val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
        sent += request.url.encodedPath.substringAfterLast('/') to body
        respond(answer(body), status, headersOf(HttpHeaders.ContentType, "application/json"))
    }), "https://test.invalid", "public"), SignedInAuth()))

    private val missing = trips(HttpStatusCode.NotFound) { """{"code":"PGRST202","message":"no function"}""" }

    @Test fun theBoardIsReadWhole() = runTest {
        val board = assertNotNull(trips { BOARD }.trips("Київ", listOf("music")))
        assertEquals("trips", sent.single().first)
        assertEquals("""{"p_home":"Київ","p_interests":["music"]}""", sent.single().second.toString())
        assertEquals("у Києві", board.home.at)
        assertEquals(listOf("2027-01-09", "2027-01-16"), board.weekends.map { it.saturday })
        val trip = board.weekends.first().trips.single()
        assertEquals("Луцьк", trip.city.city)
        assertEquals(TripRun("755", "2027-01-09T05:26:00+00:00", "2027-01-09T11:00:00+00:00", true, "https://booking.uz.gov.ua/", "2026-12-28", 265), trip.out)
        assertEquals(listOf(TripBackKind.NIGHT to true, TripBackKind.SUNDAY to false), trip.backs.map { it.kind to it.sameDay })
        assertEquals(400, trip.event.priceFrom)
        assertNull(trip.event.why)
        assertEquals(Instant.parse("2027-01-09T16:00:00Z"), Instant.parse(trip.event.startsAt))
        assertEquals("2026-12-25", trip.timetable)
    }

    @Test fun oneBadTripDoesNotEmptyTheBoard() = runTest {
        val broken = TRIP.replace("\"timetable\":\"2026-12-25\",", "")
        val noWayBack = TRIP.replace("\"kind\":\"night\"", "\"kind\":\"bus\"").replace("\"kind\":\"sunday\"", "\"kind\":\"tram\"")
        assertEquals(2, setOf(broken, noWayBack).minus(TRIP).size)
        val board = trips { BOARD.replace("[$TRIP]", "[$broken,$TRIP,$noWayBack,null]") }.trips("Київ", emptyList())
        assertEquals(listOf("865e6f9d"), board?.weekends?.first()?.trips?.map { it.event.id })
        assertEquals(2, board?.weekends?.size)
        assertNull(trips { noWayBack }.trip("Київ", "x"), "без потяга назад поїздки нема")
    }

    @Test fun oneTripOrNone() = runTest {
        assertEquals("755", trips { TRIP }.trip("Київ", "865e6f9d")?.out?.number)
        assertEquals("""{"p_home":"Київ","p_event_id":"865e6f9d"}""", sent.single().second.toString())
        assertNull(trips { "null" }.trip("Київ", "x"))
    }

    @Test fun anOldServerHasNoTrips() = runTest {
        assertNull(missing.trips("Київ", emptyList()))
        assertNull(missing.trip("Київ", "x"))
        assertEquals(emptyMap(), missing.check(listOf(savedTrip("a"))))
    }

    @Test fun aRefusalIsNotAnOldServer() = runTest {
        assertFailsWith<AppFailure> { trips(HttpStatusCode.BadRequest) { """{"code":"22023","message":"INVALID_CITY"}""" }.trips("Марс", emptyList()) }
    }

    private suspend fun savedTrip(id: String, back: TripBackKind = TripBackKind.SUNDAY): SavedTrip {
        val trip = trips { TRIP }.trip("Київ", id)!!
        sent.clear()
        return SavedTrip(trip.copy(event = trip.event.copy(id = id)), back, "2026-12-25T10:00:00Z")
    }

    @Test fun savedTripsAreCheckedByTwenty() = runTest {
        val saved = (0..20).map { savedTrip("$it") }
        val states = trips { body ->
            JsonArray(body.getValue("p_trips").jsonArray.map {
                val id = it.jsonObject.getValue("id").jsonPrimitive.content
                val state = when (id) {
                    "0" -> "out_gone"; "1" -> "something_new"; "3" -> "postponed"; "4" -> "off_sale"; "20" -> "cancelled"; else -> "ok"
                }
                buildJsonObject { put("id", id); put("state", state) }
            }).toString()
        }.check(saved)
        assertEquals(listOf(20, 1), sent.map { it.second.getValue("p_trips").jsonArray.size })
        assertEquals(TripState.OUT_GONE, states["0"])
        assertEquals(TripState.UNKNOWN, states["1"])
        assertEquals(TripState.OK, states["2"])
        assertEquals(TripState.POSTPONED, states["3"])
        assertEquals(TripState.OFF_SALE, states["4"])
        assertEquals(TripState.CANCELLED, states["20"])
        assertEquals(
            """{"id":"0","starts_at":"2027-01-09T16:00:00+00:00","home":"Київ","city":"Луцьк","out_departs":"2027-01-09T05:26:00+00:00","out_arrives":"2027-01-09T11:00:00+00:00","back_departs":"2027-01-10T14:17:00+00:00","back_arrives":"2027-01-10T19:53:00+00:00"}""",
            sent.first().second.getValue("p_trips").jsonArray.first().toString()
        )
    }

    @Test fun nothingSavedAsksNothing() = runTest {
        assertEquals(emptyMap(), trips { "[]" }.check(emptyList()))
        assertTrue(sent.isEmpty())
    }
}

class SupabaseRadarTest {
    private val sent = mutableListOf<String>()

    private fun discovery(knowsHome: Boolean) = SupabaseEventDiscovery(EventRpc(ApiClient(HttpClient(MockEngine { request ->
        val body = (request.body as TextContent).text
        sent += body
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        if (!knowsHome && "p_home" in body) respond("""{"code":"PGRST202","message":"no function"}""", HttpStatusCode.NotFound, json)
        else respond("""[{"id":"a1","name":"ТІК"${if ("p_home" in body) ""","trip":{"id":"e2","city":"Львів","starts_at":"2027-01-09T17:00:00+00:00"}""" else ""}}]""", HttpStatusCode.OK, json)
    }), "https://test.invalid", "public"), SignedInAuth()), SignedInAuth(), PoruchDatabase(platformDatabaseDriver()))

    @Test fun theRadarAsksWithTheTripsHomeAndReadsTheTrip() = runTest {
        val row = discovery(knowsHome = true).artistRadar(listOf("a1"), "Київ", "Одеса").single()
        assertEquals("""{"p_ids":["a1"],"p_city":"Київ","p_home":"Одеса"}""", sent.single())
        assertEquals(RadarTrip("e2", "Львів", "2027-01-09T17:00:00+00:00"), row.trip)
    }

    @Test fun noHomeAndAnOldServerKeepTheRadar() = runTest {
        assertNull(discovery(knowsHome = true).artistRadar(listOf("a1"), null, null).single().trip)
        assertEquals("""{"p_ids":["a1"],"p_city":null}""", sent.single())
        sent.clear()
        assertEquals("a1", discovery(knowsHome = false).artistRadar(listOf("a1"), "Київ", "Київ").single().artistId)
        assertEquals(2, sent.size)
    }
}
