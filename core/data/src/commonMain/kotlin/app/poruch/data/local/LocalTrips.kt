package app.poruch.data.local

import app.poruch.data.cache.PoruchDatabase
import app.poruch.domain.SavedTrip
import app.poruch.domain.TripState
import app.poruch.domain.TripStore
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class LocalTrips(private val database: PoruchDatabase) : TripStore {
    private val json = Json { ignoreUnknownKeys = true }

    override fun savedTrips(): List<SavedTrip> {
        val stored = database.cacheQueries.readDevice(TRIPS).executeAsOneOrNull() ?: return emptyList()
        val records = runCatching { json.parseToJsonElement(stored).jsonArray }.getOrNull() ?: return emptyList()
        // По одній: зіпсована поїздка не забирає з собою решту.
        return records.mapNotNull { runCatching { json.decodeFromJsonElement(SavedTrip.serializer(), known(it.jsonObject)) }.getOrNull() }
    }

    /** Стан із новішої збірки — «не знаємо», а не дефолтне «все гаразд». */
    private fun known(record: JsonObject): JsonObject {
        val state = record["state"] ?: return record
        if (TripState.entries.any { it.name == state.jsonPrimitive.content }) return record
        return JsonObject(record + ("state" to JsonPrimitive(TripState.UNKNOWN.name)))
    }

    override fun saveTrips(trips: List<SavedTrip>) {
        database.cacheQueries.writeDevice(TRIPS, json.encodeToString(ListSerializer(SavedTrip.serializer()), trips))
    }

    override fun tripHome(): String? = database.cacheQueries.readDevice(HOME).executeAsOneOrNull()

    override fun saveTripHome(city: String) {
        database.cacheQueries.writeDevice(HOME, city)
    }

    private companion object {
        const val TRIPS = "device:trips"
        const val HOME = "device:trip-home"
    }
}
