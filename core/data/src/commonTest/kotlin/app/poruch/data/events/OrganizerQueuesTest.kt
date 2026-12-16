package app.poruch.data.events

import app.poruch.data.SignedInAuth
import app.poruch.data.api.ApiClient
import app.poruch.domain.OrganizerStats
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class OrganizerQueuesTest {
    private fun requests(body: String) = ApiClient(HttpClient(MockEngine { request ->
        assertEquals("/rest/v1/rpc/organizer_stats", request.url.encodedPath)
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
    }), "https://test.invalid", "public").let { SupabaseEventRequests(EventRpc(it, SignedInAuth())) }

    @Test fun onlyEventsWithAQueue() = runTest {
        val stats = """{"followers":2,"events":[{"id":"a","waitlist":3,"capacity":10},{"id":"b","waitlist":0},{"id":"c"}]}"""
        assertEquals(OrganizerStats(mapOf("a" to 3), followers = 2), requests(stats).organizerStats())
    }

    @Test fun noStatsForAGuest() = runTest {
        assertEquals(OrganizerStats(), requests("null").organizerStats())
    }
}
