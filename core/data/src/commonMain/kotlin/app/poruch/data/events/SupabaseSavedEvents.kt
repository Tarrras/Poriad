package app.poruch.data.events

import app.poruch.data.api.ApiClient
import app.poruch.data.api.string
import app.poruch.domain.*
import io.ktor.http.HttpMethod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

internal class SupabaseSavedEvents(
    private val api: ApiClient,
    private val auth: AuthRepository,
    private val mine: MineCache? = null
) : SavedEvents {

    private fun userId() = auth.session.value?.userId ?: fail(AppError.SessionRequired)

    override suspend fun savedIds(): List<String> {
        val owner = userId()
        val ids = api.request(
            TABLE, token = auth.accessToken(),
            query = mapOf("select" to "event_id", "user_id" to "eq.$owner")
        ).jsonArray.map { it.jsonObject.string("event_id") }
        mine?.let { withContext(Dispatchers.Default) { it.write(MineCache.SAVED, owner, JsonArray(ids.map(::JsonPrimitive)).toString()) } }
        return ids
    }

    override suspend fun save(id: String) {
        api.request(
            TABLE, HttpMethod.Post,
            buildJsonObject { put("user_id", userId()); put("event_id", id) },
            auth.accessToken(),
            query = mapOf("on_conflict" to "user_id,event_id"),
            prefer = "resolution=ignore-duplicates,return=representation"
        )
    }

    override suspend fun saveAll(ids: List<String>) {
        if (ids.isEmpty()) return
        val uid = userId()
        api.request(
            TABLE, HttpMethod.Post,
            JsonArray(ids.map { id -> buildJsonObject { put("user_id", uid); put("event_id", id) } }),
            auth.accessToken(),
            query = mapOf("on_conflict" to "user_id,event_id"),
            prefer = "resolution=ignore-duplicates,return=minimal"
        )
    }

    override suspend fun unsave(id: String) {
        api.request(
            TABLE, HttpMethod.Delete, token = auth.accessToken(),
            query = mapOf("user_id" to "eq.${userId()}", "event_id" to "eq.$id")
        )
    }

    private companion object {
        const val TABLE = "/rest/v1/saved_events"
    }
}
