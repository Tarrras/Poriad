package app.poruch.data.walls

import app.poruch.data.api.ApiClient
import app.poruch.data.api.ImageStorage
import app.poruch.data.api.string
import app.poruch.domain.*
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
internal data class WallMarkDto(
    val id: String,
    val kind: String,
    val text: String,
    val detail: String? = null,
    @SerialName("author_id") val authorId: String,
    @SerialName("author_name") val authorName: String = "",
    val mine: Boolean = false,
    val latitude: Double,
    val longitude: Double,
    @SerialName("photo_path") val photoPath: String,
    @SerialName("map_path") val mapPath: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("expires_at") val expiresAt: String,
    val left: Int? = null,
    val taken: Boolean = false,
    @SerialName("room_path") val roomPath: String? = null,
    @SerialName("link_only") val linkOnly: Boolean = false
) {
    fun domain(url: (String) -> String) = WallMark(
        id, WallMarkKind.entries.firstOrNull { it.key == kind } ?: WallMarkKind.NOTE, text, detail, authorId, authorName, mine,
        latitude, longitude, url(photoPath), url(mapPath), createdAt, expiresAt, left, taken, roomPath?.let(url), linkOnly
    )
}

class SupabaseWallRepository(
    private val api: ApiClient, private val auth: AuthRepository, private val storage: ImageStorage
) : WallRepository {

    override suspend fun near(latitude: Double, longitude: Double): List<WallMark> {
        val rows = rpc("walls_near", idempotent = true) { put("p_lat", latitude); put("p_lon", longitude) }
        return api.json.decodeFromJsonElement<List<WallMarkDto>>(rows).map { it.domain(::url) }
    }

    override suspend fun places(latitude: Double, longitude: Double): List<WallPlace> =
        rpc("my_wall_places", idempotent = true) { put("p_lat", latitude); put("p_lon", longitude) }
            .jsonArray.map { WallPlace(it.jsonObject.string("id"), it.jsonObject.string("name")) }

    override suspend fun one(id: String): WallMark = mark(rpc("wall_mark", idempotent = true) { put("p_id", id) })

    override suspend fun worldMap(mark: WallMark): ByteArray = file(mark.mapUrl)

    override suspend fun room(mark: WallMark): ByteArray? = mark.roomUrl?.let { file(it) }

    private suspend fun file(url: String): ByteArray = try {
        storage.download(url)
    } catch (e: AppFailure) {
        // Файл перестає віддаватись разом із написом: для людини це одне й те саме.
        if (e.error == AppError.Network || e.error == AppError.ServiceUnavailable) throw e else fail(AppError.WallGone)
    }

    override suspend fun leave(draft: WallMarkDraft, photo: ByteArray, worldMap: ByteArray, room: ByteArray?): WallMark {
        val uid = auth.session.value?.userId ?: fail(AppError.SessionRequired)
        val token = auth.accessToken() ?: fail(AppError.SessionRequired)
        if (photo.isEmpty() || photo.size > MAX_PHOTO || worldMap.isEmpty() || worldMap.size > MAX_MAP ||
            (draft.kind == WallMarkKind.DROP && (room == null || room.isEmpty() || room.size > MAX_ROOM))) fail(AppError.ImageUploadFailed)
        // `UUID().uuidString` у Swift — великими, а база складає шлях малими.
        val id = draft.id.lowercase()
        val files = listOfNotNull(
            Triple("$uid/$id/photo.jpg", photo, "image/jpeg"), Triple("$uid/$id/wall.map", worldMap, "application/octet-stream"),
            room?.takeIf { draft.kind == WallMarkKind.DROP }?.let { Triple("$uid/$id/room.jpg", it, "image/jpeg") }
        )
        for ((path, bytes, mime) in files) upload(path, bytes, mime, token)
        try {
            return mark(rpc("create_wall_mark", idempotent = true) {
                put("p_id", id); put("p_kind", draft.kind.key); put("p_text", draft.text); put("p_detail", draft.detail)
                put("p_latitude", draft.latitude); put("p_longitude", draft.longitude)
                put("p_stock", draft.stock); put("p_place_id", draft.placeId); put("p_link_only", draft.linkOnly)
            })
        } catch (e: AppFailure) {
            // Лише явна відмова: без відповіді напис міг і створитись (і в минулій спробі теж), тоді файли — його.
            // Зайві за годину прибере сервер.
            if (e.error != AppError.Network && e.error != AppError.ServiceUnavailable) discard(files.map { url(it.first) }, token)
            throw e
        }
    }

    override suspend fun take(id: String): WallMark = mark(rpc("take_wall_drop", idempotent = true) { put("p_id", id) })

    override suspend fun remove(mark: WallMark) {
        rpc("delete_wall_mark") { put("p_id", mark.id) }
        discard(listOfNotNull(mark.photoUrl, mark.mapUrl, mark.roomUrl), auth.accessToken() ?: return)
    }

    override suspend fun report(id: String, reason: ReportReason, details: String?) {
        rpc("report_wall_mark") { put("p_id", id); put("p_reason", reason.key); put("p_details", details?.trim()?.take(1800)) }
    }

    /** Файл уже є — його завантажила попередня спроба з тим самим [WallMarkDraft.id]. */
    private suspend fun upload(path: String, bytes: ByteArray, mime: String, token: String) {
        try {
            storage.upload(path, bytes, mime, token, ImageStorage.WALLS)
        } catch (e: AppFailure) {
            if (e.serverCode != "Duplicate") throw e
        }
    }

    private suspend fun discard(urls: List<String>, token: String) = urls.forEach { url ->
        try {
            storage.delete(url, token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PoruchLog.w("walls") { "file not deleted: ${e.asAppError()}" }
        }
    }

    private fun url(path: String) = storage.publicUrl(ImageStorage.WALLS, path)

    private fun mark(row: JsonElement) = api.json.decodeFromJsonElement<WallMarkDto>(row).domain(::url)

    /** [idempotent] — повтор після збою шлюзу безпечний: читання, створення з тим самим id і повторне взяття. */
    private suspend fun rpc(name: String, idempotent: Boolean = false, params: JsonObjectBuilder.() -> Unit) =
        api.request("/rest/v1/rpc/$name", HttpMethod.Post, buildJsonObject(params), auth.accessToken(), idempotent = idempotent)

    private companion object {
        /** Як у `create_wall_mark` і бакеті `wall-files`. */
        const val MAX_PHOTO = 1024 * 1024
        const val MAX_ROOM = 2 * 1024 * 1024
        const val MAX_MAP = 25 * 1024 * 1024
    }
}
