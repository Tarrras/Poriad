package app.poruch.android.feature.account

import app.poruch.domain.District
import app.poruch.domain.DistrictHit
import app.poruch.domain.Zone
import app.poruch.domain.ZoneRules

data class MyPlacesState(
    val zones: List<Zone> = emptyList(),
    val districts: List<District> = emptyList(),
    val hits: List<DistrictHit> = emptyList(),
    val city: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val addingDistrict: Boolean = false,
    val pickingCircle: Boolean = false
) {
    val followed: Set<Long> get() = zones.mapNotNullTo(HashSet()) { (it as? Zone.Area)?.districtId }
    val full get() = zones.size >= ZoneRules.MAX
}

sealed interface MyPlacesIntent {
    data object Back : MyPlacesIntent
    data class Remove(val key: String) : MyPlacesIntent
    data class ShowDistricts(val show: Boolean) : MyPlacesIntent
    data class ToggleDistrict(val district: District) : MyPlacesIntent
    data class ShowCircle(val show: Boolean) : MyPlacesIntent
    data class SaveCircle(val latitude: Double, val longitude: Double, val radiusM: Int) : MyPlacesIntent
}

sealed interface MyPlacesEffect {
    data object Back : MyPlacesEffect
}
