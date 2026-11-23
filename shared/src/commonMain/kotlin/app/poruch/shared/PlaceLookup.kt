package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** «Останній запит виграє» для підказок і поясу; адресу крапки — ні: її питають і ціль, і крапка одночасно, старі відсікає екран. */
internal class PlaceLookup(
    private val addresses: AddressSearch?,
    private val timeZones: TimeZoneLocator?,
    private val scope: CoroutineScope
) {
    private var searchJob: Job? = null
    private var zoneJob: Job? = null

    fun searchAddress(query: String, latitude: Double, longitude: Double, city: String = "", onFound: (List<PlaceResult>) -> Unit) {
        val search = addresses ?: return onFound(emptyList())
        searchJob?.cancel()
        searchJob = scope.launch {
            // Геокодер віддає ту саму адресу кількома входами.
            val found = optional { search.places(query, latitude, longitude) }.orEmpty()
                .distinctBy { it.label.trim().lowercase() to it.detail.trim().lowercase() }
            // Місто форми — першим: геокодер за близькістю ставив Боярку над Хрещатиком.
            onFound(found.sortedByDescending { city.isNotBlank() && it.city.equals(city.trim(), ignoreCase = true) })
        }
    }

    fun resolveAddress(latitude: Double, longitude: Double, onFound: (PlaceResult?) -> Unit) {
        val search = addresses ?: return onFound(null)
        scope.launch { onFound(optional { search.placeAt(latitude, longitude) }) }
    }

    fun resolveTimeZone(latitude: Double, longitude: Double, onResolved: (String?) -> Unit) {
        val locator = timeZones ?: return onResolved(null)
        zoneJob?.cancel()
        zoneJob = scope.launch { onResolved(locator.zoneAt(latitude, longitude)) }
    }
}
