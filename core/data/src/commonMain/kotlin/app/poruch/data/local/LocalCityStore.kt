package app.poruch.data.local

import app.poruch.data.cache.PoruchDatabase
import app.poruch.domain.CityResult
import app.poruch.domain.CityStore
import kotlinx.serialization.json.*

class LocalCityStore(private val database: PoruchDatabase) : CityStore {
    override fun read(): CityResult? {
        val json = stored() ?: return null
        val name = json["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val latitude = json["latitude"]?.jsonPrimitive?.doubleOrNull ?: return null
        val longitude = json["longitude"]?.jsonPrimitive?.doubleOrNull ?: return null
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
        return CityResult(name, latitude, longitude)
    }

    override fun write(city: CityResult, manual: Boolean) {
        val payload = buildJsonObject {
            put("name", city.name)
            put("latitude", city.latitude)
            put("longitude", city.longitude)
            put("manual", manual)
        }
        database.cacheQueries.writeDevice(KEY, payload.toString())
    }

    // Запис старої версії без позначки: місто тоді ставила геолокація.
    override fun manual(): Boolean = read() != null && stored()?.get("manual")?.jsonPrimitive?.booleanOrNull == true

    private fun stored(): JsonObject? {
        val stored = database.cacheQueries.readDevice(KEY).executeAsOneOrNull() ?: return null
        return runCatching { Json.parseToJsonElement(stored).jsonObject }.getOrNull()
    }

    private companion object {
        const val KEY = "device:city"
    }
}
