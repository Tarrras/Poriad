package app.poruch.data.events

import app.poruch.data.cache.PoruchDatabase
import app.poruch.domain.AuthRepository
import app.poruch.domain.CachedMine
import kotlinx.serialization.json.Json

/** У `device_store`, щоб не витісняло гортання мапи; ключі без `device:`, тож вихід з акаунта їх стирає. */
internal class MineCache(private val database: PoruchDatabase, private val json: Json, private val auth: AuthRepository) {

    /** [owner] — акаунт на початку запиту: відповідь попереднього не має пережити вихід. */
    fun write(key: String, owner: String?, payload: String) {
        if (owner != null && owner == auth.session.value?.userId) database.cacheQueries.writeDevice(PREFIX + key, payload)
    }

    fun read(): CachedMine? {
        val events = stored(EVENTS) ?: return null
        // Формат міг змінитися з оновленням застосунку.
        return runCatching {
            CachedMine(
                json.decodeFromString<List<EventDto>>(events).map { it.domain() },
                stored(SAVED)?.let { json.decodeFromString<List<String>>(it) }.orEmpty(),
                stored(QUEUED)?.let { json.decodeFromString<List<String>>(it) }.orEmpty()
            )
        }.getOrNull()
    }

    private fun stored(key: String) = database.cacheQueries.readDevice(PREFIX + key).executeAsOneOrNull()

    companion object {
        private const val PREFIX = "mine:"
        const val EVENTS = "events"
        const val SAVED = "saved"
        const val QUEUED = "queued"
    }
}
