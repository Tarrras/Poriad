package app.poruch.data.api
import app.poruch.domain.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlin.test.*
class ApiClientTest {
    @Test fun unauthorizedResponseIsTypedAuthError() = runTest {
        val client = ApiClient(HttpClient(MockEngine { respond("{}", HttpStatusCode.Unauthorized) }), "https://test.invalid", "public")
        val error = assertFailsWith<AppFailure> { client.request("/rest/v1/events") }
        assertEquals(AppError.SessionRequired, error.error)
        client.close()
    }
    @Test fun samePasswordRefusalIsTyped() = runTest {
        val body = """{"code":422,"error_code":"same_password","msg":"New password should be different from the old password."}"""
        val client = ApiClient(HttpClient(MockEngine { respond(body, HttpStatusCode.UnprocessableEntity) }), "https://test.invalid", "public")
        val error = assertFailsWith<AppFailure> { client.request("/auth/v1/user", HttpMethod.Put) }
        assertEquals(AppError.SamePassword, error.error)
        client.close()
    }
    @Test fun noBearerIsSentForGuestPublishableKey() = runTest {
        val client = ApiClient(HttpClient(MockEngine { request ->
            assertNull(request.headers["Authorization"])
            assertEquals("sb_publishable_test", request.headers["apikey"])
            respond("[]", HttpStatusCode.OK)
        }), "https://test.invalid", "sb_publishable_test")
        client.request("/rest/v1/events")
        client.close()
    }

    private fun counting(vararg answers: HttpStatusCode, calls: IntArray) = HttpClient(MockEngine {
        val answer = answers[minOf(calls[0], answers.lastIndex)]
        calls[0]++
        respond(if (answer.isSuccess()) "[]" else "{}", answer)
    })

    @Test fun aReadIsRetriedOnceAfterAGatewayTimeout() = runTest {
        val calls = IntArray(1)
        val client = ApiClient(counting(HttpStatusCode.GatewayTimeout, HttpStatusCode.OK, calls = calls), "https://test.invalid", "public")
        val body = client.request("/rest/v1/rpc/event_details", HttpMethod.Post, idempotent = true)
        assertEquals(JsonArray(emptyList()), body)
        assertEquals(2, calls[0], "один повтор, і відповідь уже є")
        client.close()
    }

    @Test fun aWriteIsNeverRetried() = runTest {
        val calls = IntArray(1)
        val client = ApiClient(counting(HttpStatusCode.GatewayTimeout, HttpStatusCode.OK, calls = calls), "https://test.invalid", "public")
        val error = assertFailsWith<AppFailure> { client.request("/rest/v1/rpc/join_event", HttpMethod.Post) }
        assertEquals(AppError.ServiceUnavailable, error.error)
        assertEquals(1, calls[0])
        client.close()
    }

    @Test fun aDatabaseErrorIsNotRetried() = runTest {
        val calls = IntArray(1)
        val client = ApiClient(counting(HttpStatusCode.InternalServerError, HttpStatusCode.OK, calls = calls), "https://test.invalid", "public")
        assertFailsWith<AppFailure> { client.request("/rest/v1/events") }
        assertEquals(1, calls[0])
        client.close()
    }

    @Test fun retriesAreSpreadInTime() = runTest {
        val client = ApiClient(counting(HttpStatusCode.ServiceUnavailable, calls = IntArray(1)), "https://test.invalid", "public")
        val waits = List(20) {
            val started = currentTime
            assertFailsWith<AppFailure> { client.request("/rest/v1/events") }
            currentTime - started
        }
        assertTrue(waits.distinct().size > 5, "телефони не повторюють усі разом: $waits")
        assertTrue(waits.all { it in 200..1000 }, "$waits")
        client.close()
    }

    @Test fun aReadGivesUpAfterOneRetry() = runTest {
        val calls = IntArray(1)
        val client = ApiClient(counting(HttpStatusCode.ServiceUnavailable, calls = calls), "https://test.invalid", "public")
        val error = assertFailsWith<AppFailure> { client.request("/rest/v1/events") }
        assertEquals(AppError.ServiceUnavailable, error.error)
        assertEquals(2, calls[0], "один повтор, не черга")
        client.close()
    }

    @Test fun aDroppedConnectionIsRetriedForAReadButNotForAWrite() = runTest {
        fun dropping(calls: IntArray) = HttpClient(MockEngine {
            calls[0]++
            if (calls[0] == 1) error("connection reset") else respond("[]", HttpStatusCode.OK)
        })
        val reads = IntArray(1)
        val reader = ApiClient(dropping(reads), "https://test.invalid", "public")
        reader.request("/rest/v1/saved_events")
        assertEquals(2, reads[0])
        reader.close()

        val writes = IntArray(1)
        val writer = ApiClient(dropping(writes), "https://test.invalid", "public")
        val error = assertFailsWith<AppFailure> { writer.request("/rest/v1/saved_events", HttpMethod.Post) }
        assertEquals(AppError.Network, error.error)
        assertEquals(1, writes[0])
        writer.close()
    }
    @Test fun serverErrorsAreMatchedByExactName() {
        fun error(message: String, status: Int = 400) = apiFailure(status, """{"code":"P0001","message":"$message","details":null,"hint":null}""", "POST /rpc").error
        assertEquals(AppError.CapacityBelowAttendance, error("CAPACITY_BELOW_ATTENDANCE"))
        assertEquals(AppError.EventFull, error("EVENT_FULL"))
        assertEquals(AppError.TooManyAttempts, error("TOO_MANY_MOVES"))
        assertEquals(AppError.InvalidDraft(listOf(DraftField.DESCRIPTION)), error("INVALID_DESCRIPTION"))
        assertEquals(AppError.SessionRequired, error("AUTH_REQUIRED", 403))
        // Слова «blocked» чи «capacity» деінде в тексті — не блокування й не заповнена подія.
        assertEquals(AppError.Rejected, error("request blocked by capacity rules"))
        assertEquals(AppError.InvalidCredentials, apiFailure(400, """{"error":"invalid_grant","error_description":"Invalid login credentials"}""", "POST /token").error)
    }

    @Test fun onlyUnrecognizedFailuresAreReported() {
        val issues = mutableListOf<String>()
        PoruchLog.reporter = { issue, _ -> issues += issue }
        try {
            apiFailure(400, """{"code":"P0001","message":"EVENT_FULL"}""", "POST /rest/v1/rpc/join_event")
            apiFailure(401, """{"message":"JWT expired"}""", "GET /rest/v1/profiles")
            apiFailure(400, """{"code":"P0001","message":"RATING_CLOSED"}""", "POST /rest/v1/rpc/rate_event")
            apiFailure(403, """{"code":"42501","message":"new row violates row-level security policy for table \"x\""}""", "POST /rest/v1/user_blocks")
            apiFailure(500, "<html>", "POST /rest/v1/rpc/discover_events")
            assertEquals(
                listOf(
                    "http: POST /rest/v1/rpc/rate_event 400 P0001 RATING_CLOSED",
                    "http: POST /rest/v1/user_blocks 403 42501",
                    "http: POST /rest/v1/rpc/discover_events 500"
                ),
                issues
            )
        } finally {
            PoruchLog.reporter = null
        }
    }

    @kotlinx.serialization.Serializable private data class Row(val id: String, val note: String?, val count: Int = 0)

    @Test fun lenientDecodingKeepsDefaults() {
        val client = ApiClient(HttpClient(MockEngine { respond("[]", HttpStatusCode.OK) }), "https://test.invalid", "public")
        assertEquals(Row("a", null, 0), client.json.decodeFromString(Row.serializer(), """{"id":"a","count":null}"""))
        client.close()
    }
}
