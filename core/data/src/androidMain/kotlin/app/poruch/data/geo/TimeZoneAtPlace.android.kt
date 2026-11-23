package app.poruch.data.geo

import android.location.Address
import android.location.Geocoder
import android.os.Build
import app.poruch.data.AndroidStorage
import app.poruch.domain.PoruchLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Android не має API «пояс за координатами»: країна з `Geocoder`, пояси країни з ICU. Для України ICU дає два
 * (`Europe/Kyiv`, `Europe/Simferopol`), тож беремо той, що збігається з поясом пристрою за правилами, не за назвою.
 */
actual suspend fun timeZoneAt(latitude: Double, longitude: Double): String? {
    val country = countryAt(latitude, longitude)
    if (country == null) {
        PoruchLog.d("geo") { "no country for $latitude,$longitude — лишаємо пояс пристрою" }
        return null
    }
    val zones = android.icu.util.TimeZone.getAvailableIDs(country)
    val zone = when {
        zones.isEmpty() -> null
        zones.size == 1 -> zones.first()
        else -> zones.firstOrNull(::sameRulesAsDevice)
    }
    // На Android 16 канонічна для України досі `Europe/Kiev`; до `Kyiv` зводить modernZoneName.
    val canonical = zone?.let { android.icu.util.TimeZone.getCanonicalID(it) ?: it }
    PoruchLog.d("geo") { "$country → ${zones.joinToString()} — chose ${canonical ?: "none"}" }
    return canonical
}

private fun sameRulesAsDevice(id: String): Boolean {
    val device = java.util.TimeZone.getDefault()
    return runCatching { java.util.TimeZone.getTimeZone(id).hasSameRules(device) }.getOrDefault(false)
}

private suspend fun countryAt(latitude: Double, longitude: Double): String? {
    val context = runCatching { AndroidStorage.context }.getOrNull() ?: return null
    if (!Geocoder.isPresent()) {
        PoruchLog.d("geo") { "geocoder unavailable on this device" }
        return null
    }
    val geocoder = Geocoder(context)
    val addresses = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { continuation ->
                geocoder.getFromLocation(latitude, longitude, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(results: MutableList<Address>) {
                        if (continuation.isActive) continuation.resume(results.toList())
                    }
                    override fun onError(message: String?) {
                        PoruchLog.d("geo") { "geocoder failed: ${message ?: "unknown"}" }
                        if (continuation.isActive) continuation.resume(emptyList())
                    }
                })
            }
        } else {
            // Синхронний виклик ходить у мережу.
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(latitude, longitude, 1).orEmpty()
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }
    return addresses.firstOrNull()?.countryCode?.takeIf { it.isNotBlank() }
}
