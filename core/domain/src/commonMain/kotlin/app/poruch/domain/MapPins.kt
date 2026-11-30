package app.poruch.domain

import kotlin.math.roundToLong

/** Пін — місце, а не подія: події закладу стоять на одній точці кеша майданчиків. */
data class VenuePin(
    val latitude: Double,
    val longitude: Double,
    val eventIds: List<String>,
    val representative: EventIndexEntry
) {
    val count get() = eventIds.size
    val hasMany get() = eventIds.size > 1

    fun contains(eventId: String?) = eventId != null && eventId in eventIds
}

object MapPins {

    /** Шість знаків після коми ≈ 11 см. Округлення захищає від порівняння Double на рівність, а не склеює сусідів. */
    private const val PRECISION = 1_000_000.0

    /**
     * Ключ місця — пара, а не згортка `lat*31 + lon`: та колізіювала для сусідніх майданчиків,
     * а на цьому ж ключі стоїть [DuplicateEvents], яка вже прибирає події зі списку.
     */
    internal data class Place(val latitude: Long, val longitude: Long)

    private fun key(latitude: Double, longitude: Double) =
        Place((latitude * PRECISION).roundToLong(), (longitude * PRECISION).roundToLong())

    internal fun placeOf(entry: EventIndexEntry) = entry.located(::key)

    fun group(events: List<EventIndexEntry>): List<VenuePin> {
        if (events.isEmpty()) return emptyList()
        val byPlace = LinkedHashMap<Place, MutableList<EventIndexEntry>>()
        for (event in events.sortedBy { it.startsAt }) {
            byPlace.getOrPut(placeOf(event) ?: continue) { mutableListOf() }.add(event)
        }
        return byPlace.values.mapNotNull { atPlace ->
            val first = atPlace.first()
            first.located { latitude, longitude -> VenuePin(latitude, longitude, atPlace.map { it.id }, first) }
        }
    }

    fun othersAt(event: Event, index: List<EventIndexEntry>): List<EventIndexEntry> {
        if (event.addressLocked) return emptyList()
        val place = key(event.latitude, event.longitude)
        return index
            .filter { placeOf(it) == place && it.id != event.id && it.sessions.none { s -> s.id == event.id } }
            .sortedBy { it.startsAt }
    }
}
