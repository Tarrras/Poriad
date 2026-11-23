package app.poruch.domain

import kotlin.math.abs

data class Place(
    val id: String,
    val name: String,
    val city: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val upcoming: Int
) {
    /** Те саме число, що покаже стос піна в склеєному [index]. Нема в індексі — як порахував сервер. */
    fun countedIn(index: List<EventIndexEntry>): Place {
        val here = index.count { isAt(it.latitude, it.longitude) }
        return if (here > 0 && here != upcoming) copy(upcoming = here) else this
    }

    /** Шість знаків після коми, як у [MapPins]. */
    fun isAt(latitude: Double, longitude: Double) =
        abs(this.latitude - latitude) < SAME_POINT && abs(this.longitude - longitude) < SAME_POINT

    private companion object {
        const val SAME_POINT = 0.000_000_5
    }
}
