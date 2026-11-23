package app.poruch.data.local

import app.poruch.data.cache.PoruchDatabase
import app.poruch.domain.AuthRepository
import app.poruch.domain.RequestRules
import app.poruch.domain.SeenRequestStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** Під ключем акаунта і без `device:`: вихід з акаунта їх прибирає, інший акаунт починає з чистого. */
class LocalSeenRequests(
    private val database: PoruchDatabase,
    private val auth: AuthRepository,
    private val namespace: String = "requests-seen"
) : SeenRequestStore {
    private fun key() = "$namespace:${auth.session.value?.userId ?: "guest"}"

    override fun seen(): Set<String> {
        val raw = database.cacheQueries.readDevice(key()).executeAsOneOrNull() ?: return emptySet()
        return runCatching { Json.parseToJsonElement(raw).jsonArray.map { it.jsonPrimitive.content } }
            .getOrDefault(emptyList()).toSet()
    }

    override fun markSeen(keys: Set<String>) {
        if (keys.isEmpty()) return
        val merged = (seen() - keys).toList() + keys
        val kept = merged.takeLast(RequestRules.SEEN_CAPACITY)
        database.cacheQueries.writeDevice(key(), JsonArray(kept.map(::JsonPrimitive)).toString())
    }
}
