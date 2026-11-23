package app.poruch.data.geo

import app.poruch.domain.PoruchLog
import app.poruch.domain.TimeZoneLocator
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.TimeZone

/** У базі, міграціях та імпорті пояс пишеться `Europe/Kyiv`: двох написань бути не має. */
class PlatformTimeZoneLocator(
    private val lookup: suspend (Double, Double) -> String? = ::timeZoneAt
) : TimeZoneLocator {
    override suspend fun zoneAt(latitude: Double, longitude: Double): String? {
        val zone = try { lookup(latitude, longitude) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        return zone?.let(::modernZoneName)
    }
}

/** Перейменовані в tzdb 2022b; Android ICU досі вважає канонічним `Europe/Kiev`. Лише те, що бачили на пристроях. */
private val renamed = mapOf(
    "Europe/Kiev" to "Europe/Kyiv",
    "Europe/Uzhgorod" to "Europe/Kyiv",
    "Europe/Zaporozhye" to "Europe/Kyiv"
)

internal fun modernZoneName(id: String): String {
    val modern = renamed[id] ?: return id
    // Лише якщо нову назву знає система, інакше впаде перше ж форматування дати.
    if (modern !in TimeZone.availableZoneIds) return id
    PoruchLog.d("geo") { "$id → $modern" }
    return modern
}
