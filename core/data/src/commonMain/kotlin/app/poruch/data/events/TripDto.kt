package app.poruch.data.events

import app.poruch.domain.*
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement

/** Відповіді `trips` і `trip` (міграція `20261225130000_trips`). */
@Serializable
internal data class TripCityDto(
    val city: String, val to: String, @SerialName("in") val at: String, val from: String, val latitude: Double, val longitude: Double
) {
    fun domain() = TripCity(city, to, at, from, latitude, longitude)
}

@Serializable
internal data class TripRunDto(
    val number: String,
    @SerialName("departs_at") val departsAt: String,
    @SerialName("arrives_at") val arrivesAt: String,
    val fast: Boolean,
    val url: String,
    @SerialName("sale_from") val saleFrom: String? = null,
    val fare: Int? = null
) {
    fun domain() = TripRun(number, departsAt, arrivesAt, fast, url, saleFrom, fare)
}

@Serializable
internal data class TripBackDto(val kind: String, @SerialName("same_day") val sameDay: Boolean = false, val run: TripRunDto) {
    /** Null — вид, якого ця збірка не знає. */
    fun domain() = TripBackKind.entries.firstOrNull { it.name.equals(kind, ignoreCase = true) }?.let { TripBack(it, sameDay, run.domain()) }
}

@Serializable
internal data class TripEventDto(
    val id: String,
    val title: String,
    val category: String,
    @SerialName("starts_at") val startsAt: String,
    val place: String? = null,
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("price_from") val priceFrom: Int? = null,
    val free: Boolean = false,
    val why: String? = null
) {
    fun domain() = TripEvent(id, title, category, startsAt, place, imageUrl, priceFrom, free, why)
}

@Serializable
internal data class TripDto(
    val home: TripCityDto,
    val city: TripCityDto,
    val event: TripEventDto,
    val out: TripRunDto,
    val backs: List<TripBackDto>,
    val spares: List<TripEventDto> = emptyList(),
    val timetable: String
) {
    /** Null — жодного потяга назад, який ця збірка знає. */
    fun domain(): Trip? {
        val known = backs.mapNotNull { it.domain() }.ifEmpty { return null }
        return Trip(home.domain(), city.domain(), event.domain(), out.domain(), known, spares.map { it.domain() }, timetable)
    }
}

@Serializable
internal data class TripWeekendDto(val saturday: String, val trips: List<JsonElement>) {
    /** Кожна поїздка окремо, як у збережених: одна незрозуміла не спорожнить дошку. */
    fun domain(json: Json) = TripWeekend(saturday, trips.mapNotNull { runCatching { json.decodeFromJsonElement<TripDto>(it).domain() }.getOrNull() })
}

@Serializable
internal data class TripBoardDto(val home: TripCityDto, val cities: List<TripCityDto>, val weekends: List<TripWeekendDto>) {
    fun domain(json: Json): TripBoard {
        val read = weekends.map { it.domain(json) }
        val dropped = weekends.sumOf { it.trips.size } - read.sumOf { it.trips.size }
        if (dropped > 0) PoruchLog.w("trips") { "board: $dropped trips dropped" }
        return TripBoard(home.domain(), cities.map { it.domain() }, read)
    }
}

@Serializable
internal data class TripStateDto(val id: String, val state: String)
