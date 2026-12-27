package app.poruch.data.events

import app.poruch.data.SignedInAuth
import app.poruch.data.api.ApiClient
import app.poruch.data.cache.PoruchDatabase
import app.poruch.data.local.LocalDeviceTouch
import app.poruch.data.local.LocalReminderPreference
import app.poruch.data.platformDatabaseDriver
import app.poruch.domain.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class DigestPushTest {
    private val sent = mutableListOf<String>()

    private fun tokens(answer: (String) -> Pair<HttpStatusCode, String>) = ApiClient(HttpClient(MockEngine { request ->
        val body = (request.body as TextContent).text
        sent += body
        val (status, text) = answer(body)
        respond(text, status, headersOf(HttpHeaders.ContentType, "application/json"))
    }), "https://test.invalid", "public").let { SupabasePushTokens(EventRpc(it, SignedInAuth())) }

    private suspend fun SupabasePushTokens.touch(trips: Boolean = true) =
        touchDevice("t", PushPlatform.IOS, "Одеса", listOf("food"), listOf("weekend_day"), listOf(0, 8), true, trips)

    @Test fun theDigestIsTheServersOnlyWhenItSaysSo() = runTest {
        assertTrue(tokens { HttpStatusCode.OK to "true" }.touch())
        assertTrue("\"p_slots\":[\"weekend_day\"]" in sent.single() && "\"p_bells\":[0,8]" in sent.single() && "\"p_quiet\":true" in sent.single())
        assertTrue("\"p_trips\":true" in sent.single(), "ця збірка вміє відкрити поїздку з пуша")
        assertFalse(tokens { HttpStatusCode.OK to "false" }.touch(), "межа пристроїв: не записано")
        assertFalse(tokens { HttpStatusCode.OK to "null" }.touch())
    }

    @Test fun aDeviceWithoutTripsSaysNothingAboutThem() = runTest {
        assertTrue(tokens { HttpStatusCode.OK to "true" }.touch(trips = false))
        assertFalse("p_trips" in sent.single(), "без параметра сервер ставить false")
    }

    @Test fun aServerWithoutTripsStillServesTheDigest() = runTest {
        val old = tokens { body ->
            if ("p_trips" in body) HttpStatusCode.NotFound to """{"code":"PGRST202","message":"no function"}""" else HttpStatusCode.OK to "true"
        }
        assertTrue(old.touch(), "дайджест шле сервер, лише без поїздок")
        assertEquals(2, sent.size)
        assertEquals(sent.first().replace(",\"p_trips\":true", ""), sent.last(), "той самий виклик")
    }

    @Test fun anOldServerStillRemembersTheDevice() = runTest {
        val old = tokens { body ->
            if ("p_slots" in body) HttpStatusCode.NotFound to """{"code":"PGRST202","message":"no function"}""" else HttpStatusCode.OK to "null"
        }
        assertFalse(old.touch(), "слотів не знає — дайджест лишається локальним")
        assertEquals(3, sent.size)
        assertFalse("p_slots" in sent.last(), "але `last_seen` для winback живий")
    }

    @Test fun aSetIsReadAndAMissingOneIsNull() = runTest {
        val set = tokens { HttpStatusCode.OK to """{"kind":"weekdays","angle":"rare","genre":"food","lead":"a","event_ids":["a","b"]}""" }.digestSet("id")
        assertEquals(DigestSet(DigestPeriod.WEEKDAYS, DigestAngle.RARE, EventCategory.FOOD, "a", listOf("a", "b")), set)
        assertNull(tokens { HttpStatusCode.OK to "null" }.digestSet("id"))
        val trip = tokens { HttpStatusCode.OK to """{"kind":"weekend","angle":"trip","genre":"music","lead":"a","event_ids":["a"]}""" }.digestSet("id")
        assertEquals(DigestAngle.TRIP, trip?.angle)
        val wednesday = tokens { HttpStatusCode.OK to """{"kind":"4-11","angle":"rare","event_ids":["a"]}""" }.digestSet("id")
        assertEquals(DigestPeriod(DigestBell(4), DigestBell(11)), wednesday?.period)
        assertNull(tokens { HttpStatusCode.OK to """{"kind":"weekend","angle":"later","event_ids":[]}""" }.digestSet("id"), "привід, якого ця збірка не знає")
    }

    @Test fun aRecordOfAnOldBuildIsNotServed() {
        val database = PoruchDatabase(platformDatabaseDriver())
        database.cacheQueries.writeDevice("device:winback", """{"token":"t","city":"Київ","at":5,"interests":["music"]}""")
        val store = LocalDeviceTouch(database)
        assertEquals(DeviceTouch("t", "Київ", listOf("music"), 5), store.last())
        val touch = DeviceTouch("t", "Київ", listOf("music"), 6, listOf("weekend_day"), quiet = true, served = true, bells = listOf(8), trips = true)
        store.save(touch)
        assertEquals(touch, store.last())
    }

    @Test fun theBellsSurviveARestart() {
        val database = PoruchDatabase(platformDatabaseDriver())
        assertNull(LocalReminderPreference(database).digestBells(), "не рухала — діє здогад")
        LocalReminderPreference(database).setDigestBells(listOf(DigestBell(0), DigestBell(11)))
        assertEquals(listOf(DigestBell(0), DigestBell(11)), LocalReminderPreference(database).digestBells())
    }
}
