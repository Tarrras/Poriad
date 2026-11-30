package app.poruch.data.events

import app.poruch.data.api.ImageStorage
import app.poruch.domain.*
import kotlinx.serialization.json.*
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

internal class SupabaseEventAuthoring(
    private val rpc: EventRpc,
    private val auth: AuthRepository,
    private val storage: ImageStorage
) : EventAuthoring {

    override suspend fun create(id: String, draft: EventDraft): String =
        rpc.call("create_event", draftParams(id, draft)).jsonPrimitive.content

    override suspend fun update(id: String, draft: EventDraft): String =
        rpc.call("update_event", draftParams(id, draft)).jsonPrimitive.content

    override suspend fun cancel(id: String) { rpc.call("cancel_event", rpc.eventParams(id)) }

    override suspend fun moveCompanion(id: String, meetAt: String) {
        rpc.call("move_companion", buildJsonObject { put("p_companion", id); put("p_meet_at", meetAt) })
    }

    override suspend fun createCompanion(parentId: String, meetAt: String, note: String?, capacity: Int): String =
        rpc.call("create_companion", buildJsonObject {
            put("p_parent_id", parentId); put("p_meet_at", meetAt)
            put("p_meet_note", note?.trim()?.ifEmpty { null }); put("p_capacity", capacity)
        }).jsonPrimitive.content

    @OptIn(ExperimentalUuidApi::class)
    override suspend fun uploadImage(eventId: String, bytes: ByteArray, contentType: String): String {
        val extension = ImageRules.extensions[contentType]
            ?: fail(AppError.InvalidDraft(listOf(DraftField.IMAGE_URL)))
        if (bytes.isEmpty() || bytes.size > ImageRules.MAX_BYTES) {
            fail(AppError.InvalidDraft(listOf(DraftField.IMAGE_URL)))
        }
        val uid = auth.session.value?.userId ?: fail(AppError.SessionRequired)
        val token = auth.accessToken() ?: fail(AppError.SessionRequired)
        // Перший сегмент шляху — власник: його читає політика Storage.
        return storage.upload("$uid/$eventId/${Uuid.random()}.$extension", bytes, contentType, token)
    }

    @OptIn(ExperimentalUuidApi::class)
    override suspend fun uploadVideo(eventId: String, bytes: ByteArray): String {
        if (bytes.isEmpty() || bytes.size > MediaRules.VIDEO_MAX_BYTES) fail(AppError.InvalidDraft(listOf(DraftField.IMAGE_URL)))
        val uid = auth.session.value?.userId ?: fail(AppError.SessionRequired)
        val token = auth.accessToken() ?: fail(AppError.SessionRequired)
        return storage.upload("$uid/$eventId/${Uuid.random()}.mp4", bytes, "video/mp4", token, ImageStorage.VIDEOS)
    }

    @OptIn(ExperimentalUuidApi::class)
    override suspend fun copyMedia(url: String, eventId: String): String {
        val uid = auth.session.value?.userId ?: fail(AppError.SessionRequired)
        val token = auth.accessToken() ?: fail(AppError.SessionRequired)
        // Нове ім'я: повтор публікації тієї ж події не впирається в «файл уже є».
        val extension = url.substringAfterLast('/').substringAfterLast('.', "jpg")
        return storage.copy(url, "$uid/$eventId/${Uuid.random()}.$extension", token)
    }

    override suspend fun deleteImage(url: String) {
        storage.delete(url, auth.accessToken() ?: fail(AppError.SessionRequired))
    }

    override suspend fun announcement(text: String, city: String, today: String, timeZone: String): AnnouncementFill {
        val answer = rpc.function("parse-announcement", buildJsonObject {
            put("text", text); put("city", city); put("today", today); put("tz", timeZone)
        })
        // Відповідь не за схемою — як 502: запасну назву клієнт бере з тексту сам.
        val dto = runCatching { rpc.json.decodeFromJsonElement<AnnouncementDto>(answer) }.getOrNull() ?: fail(AppError.ServiceUnavailable)
        return dto.domain(timeZone)
    }

    override suspend fun zoneAudience(latitude: Double, longitude: Double): Int? =
        rpc.call("zone_audience", buildJsonObject { put("p_lat", latitude); put("p_lon", longitude) }).jsonPrimitive.intOrNull

    private fun draftParams(id: String, d: EventDraft) = buildJsonObject {
        put("p_id", id); put("p_title", d.title.trim()); put("p_description", d.description.trim())
        put("p_category", d.category?.key); put("p_city", d.city); put("p_address", d.address)
        put("p_latitude", d.latitude); put("p_longitude", d.longitude)
        put("p_starts_at", d.startsAt); put("p_ends_at", d.endsAt); put("p_time_zone", d.timeZone)
        put("p_capacity", d.capacity)
        put("p_min_age", d.minAge); d.maxAge?.let { put("p_max_age", it) } ?: put("p_max_age", JsonNull)
        put("p_approval_required", d.approvalRequired)
        put("p_image_url", d.imageUrl?.let(::JsonPrimitive) ?: JsonNull)
        // Null — не чіпати (`update_event` бере обкладинку з `p_image_url`). Список — лише файли, що вже в теці події:
        // нове shared вантажить після створення й шле наступним `update_event`.
        put("p_media", d.media?.let { media ->
            JsonArray(media.mapNotNull { (it as? DraftMedia.Remote)?.media }.map { m ->
                buildJsonObject { put("kind", m.kind.key); put("url", m.url); m.poster?.let { put("poster", it) } }
            })
        } ?: JsonNull)
        // Завжди: 0 прибирає ціну, а null сервер читає як старий клієнт і ціну лишає.
        put("p_price", d.price ?: 0)
        // Завжди, але сервер без 20261125190000 / 20261203120000 цих параметрів не знає — спершу міграція.
        put("p_prepay", d.prepay && d.price != null)
        put("p_link_only", d.linkOnly)
        // Без 20261207120000 сервер параметра не знає — спершу міграція.
        put("p_address_hidden", d.addressHidden)
        // Лише коли є: старий сервер параметра не знає, а відсутній означає «без чату».
        ContactRules.normalize(d.contactUrl)?.let { put("p_contact_url", it) }
    }
}
