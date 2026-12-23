package app.poruch.data.walls

import app.poruch.data.SignedInAuth
import app.poruch.data.api.ApiClient
import app.poruch.data.api.ImageStorage
import app.poruch.domain.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class WallRepositoryTest {
    private val base = "https://test.invalid"
    private val calls = mutableListOf<String>()
    private val bodies = mutableListOf<String>()
    private val note = """{"id":"w1","kind":"note","text":"Я\nТУТ","detail":null,"author_id":"u1","author_name":"Оля","mine":true,
        "latitude":46.48,"longitude":30.72,"photo_path":"u1/w1/photo.jpg","map_path":"u1/w1/wall.map",
        "created_at":"2026-12-23T10:00:00.5+00:00","expires_at":"2026-12-24T10:00:00.5+00:00","left":null,"taken":false}"""
    private val drop = note.replace("\"note\"", "\"drop\"").replace("\"left\":null,\"taken\":false", "\"left\":3,\"taken\":true,\"room_path\":\"u1/w1/room.jpg\"")
    private val draft = WallMarkDraft("ABCD", WallMarkKind.NOTE, "Я\nТУТ", null, 46.48, 30.72, null, null)

    private fun repository(respond: (String) -> Pair<Int, String>): SupabaseWallRepository {
        val http = HttpClient(MockEngine { request ->
            val call = "${request.method.value} ${request.url.encodedPath}"
            calls += call; bodies += request.body.toByteArray().decodeToString()
            val (status, body) = respond(call)
            respond(body, HttpStatusCode.fromValue(status), headersOf(HttpHeaders.ContentType, "application/json"))
        })
        return SupabaseWallRepository(ApiClient(http, base, "public"), SignedInAuth(), ImageStorage(http, base, "public"))
    }

    @Test fun rowsBecomeMarksWithFileLinks() = runTest {
        val (first, second) = repository { 200 to "[$note,$drop]" }.near(46.48, 30.72)
        assertEquals(WallMark("w1", WallMarkKind.NOTE, "Я\nТУТ", null, "u1", "Оля", true, 46.48, 30.72,
            "$base/storage/v1/object/public/wall-files/u1/w1/photo.jpg", "$base/storage/v1/object/public/wall-files/u1/w1/wall.map",
            "2026-12-23T10:00:00.5+00:00", "2026-12-24T10:00:00.5+00:00", null, false), first)
        assertEquals(WallMarkKind.DROP, second.kind); assertEquals(3, second.left); assertTrue(second.taken)
        assertEquals("""{"p_lat":46.48,"p_lon":30.72}""", bodies.single())
    }

    @Test fun aWallWithoutItsFileIsGone() = runTest {
        val walls = repository { if (it.startsWith("GET")) 400 to """{"statusCode":"404","error":"not_found"}""" else 200 to note }
        assertEquals(AppError.WallGone, assertFailsWith<AppFailure> { walls.worldMap(walls.one("w1")) }.error)
    }

    @Test fun ownPlacesAreReadByName() = runTest {
        assertEquals(listOf(WallPlace("p1", "Кава")), repository { 200 to """[{"id":"p1","name":"Кава"}]""" }.places(46.48, 30.72))
        assertEquals("POST /rest/v1/rpc/my_wall_places", calls.single())
    }

    @Test fun filesGoFirstUnderALowercaseId() = runTest {
        assertEquals("w1", repository { 200 to note }.leave(draft, byteArrayOf(1), byteArrayOf(2), null).id)
        assertEquals(listOf("POST /storage/v1/object/wall-files/u1/abcd/photo.jpg", "POST /storage/v1/object/wall-files/u1/abcd/wall.map",
            "POST /rest/v1/rpc/create_wall_mark"), calls)
        val sent = Json.parseToJsonElement(bodies.last()).jsonObject
        assertEquals("abcd", sent["p_id"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, sent["p_stock"])
        assertEquals("false", sent["p_link_only"]!!.jsonPrimitive.content)
    }

    @Test fun aNoteForSomeoneStaysOffTheMap() = runTest {
        val mark = repository { 200 to note.replace("\"taken\":false", "\"taken\":false,\"link_only\":true") }
            .leave(draft.copy(linkOnly = true), byteArrayOf(1), byteArrayOf(2), null)
        assertTrue(mark.linkOnly)
        assertEquals("true", Json.parseToJsonElement(bodies.last()).jsonObject["p_link_only"]!!.jsonPrimitive.content)
    }

    @Test fun aGiftNeedsTheRoomBehindTheWall() = runTest {
        val gift = draft.copy(kind = WallMarkKind.DROP, detail = "Кава", stock = 3, placeId = "p1")
        val walls = repository { 200 to if ("storage" in it) "room" else drop }
        assertEquals(AppError.ImageUploadFailed, assertFailsWith<AppFailure> { walls.leave(gift, byteArrayOf(1), byteArrayOf(2), null) }.error)
        assertTrue(calls.isEmpty(), "nothing is uploaded for a gift that cannot exist")
        val mark = walls.leave(gift, byteArrayOf(1), byteArrayOf(2), byteArrayOf(3))
        assertEquals("POST /storage/v1/object/wall-files/u1/abcd/room.jpg", calls[2])
        assertContentEquals("room".encodeToByteArray(), walls.room(mark))
        assertEquals("GET /storage/v1/object/public/wall-files/u1/w1/room.jpg", calls.last())
        assertNull(walls.room(mark.copy(roomUrl = null)))
    }

    @Test fun aRetryKeepsTheFilesAlreadyThere() = runTest {
        val mark = repository { if ("storage" in it) 400 to """{"statusCode":"409","error":"Duplicate","message":"The resource already exists"}""" else 200 to note }
            .leave(draft, byteArrayOf(1), byteArrayOf(2), null)
        assertEquals("w1", mark.id)
    }

    @Test fun aRefusalCleansUpButSilenceDoesNot() = runTest {
        val refused = repository { if ("rpc" in it) 400 to """{"code":"P0001","message":"TOO_MANY_WALLS"}""" else 200 to "{}" }
        assertEquals(AppError.TooManyWalls, assertFailsWith<AppFailure> { refused.leave(draft, byteArrayOf(1), byteArrayOf(2), null) }.error)
        assertEquals(listOf("DELETE /storage/v1/object/wall-files/u1/abcd/photo.jpg", "DELETE /storage/v1/object/wall-files/u1/abcd/wall.map"), calls.takeLast(2))

        calls.clear()
        val silent = repository { if ("rpc" in it) 504 to "" else 200 to "{}" }
        assertFailsWith<AppFailure> { silent.leave(draft, byteArrayOf(1), byteArrayOf(2), null) }
        assertTrue(calls.none { it.startsWith("DELETE") }, "the mark may exist: its files stay")

        calls.clear()
        val offline = repository { if (it.endsWith("wall.map")) 500 to "" else 200 to "{}" }
        assertFailsWith<AppFailure> { offline.leave(draft, byteArrayOf(1), byteArrayOf(2), null) }
        assertTrue(calls.none { it.startsWith("DELETE") }, "an earlier try with this id may already be on the map")
    }

    @Test fun removingDeletesTheFilesToo() = runTest {
        val walls = repository { if ("DELETE" in it) 500 to "" else 200 to if ("walls_near" in it) "[$note]" else "" }
        walls.remove(walls.near(0.0, 0.0).single())
        assertEquals(listOf("POST /rest/v1/rpc/delete_wall_mark", "DELETE /storage/v1/object/wall-files/u1/w1/photo.jpg",
            "DELETE /storage/v1/object/wall-files/u1/w1/wall.map"), calls.drop(1), "a stuck file does not undo the removal")
    }

    @Test fun serverNamesBecomeErrors() = runTest {
        for ((name, error) in mapOf("WALL_GONE" to AppError.WallGone, "DROP_GONE" to AppError.DropGone, "WALL_TOO_FAR" to AppError.TooFarFromPlace, "NOT_PLACE_OWNER" to AppError.NotOwner)) {
            val failure = assertFailsWith<AppFailure> { repository { 400 to """{"message":"$name"}""" }.take("w1") }
            assertEquals(error, failure.error)
        }
    }

    @Test fun theMapIsReadWithoutAnAccount() = runTest {
        val walls = repository { if ("walls_near" in it) 200 to "[$note]" else 200 to "map" }
        assertContentEquals("map".encodeToByteArray(), walls.worldMap(walls.near(0.0, 0.0).single()))
        assertEquals("GET /storage/v1/object/public/wall-files/u1/w1/wall.map", calls.last())
    }
}
