package app.poruch.android.feature.trip

import app.poruch.shared.TripsScreenState

data class TripsPageState(val screen: TripsScreenState = TripsScreenState.Empty, val pickingHome: Boolean = false)

sealed interface TripsIntent {
    data object Back : TripsIntent
    data class PickWeekend(val index: Int) : TripsIntent
    data object ToggleDayTrips : TripsIntent
    data class PickCity(val city: String) : TripsIntent
    data class ShowHomes(val open: Boolean) : TripsIntent
    data class PickHome(val city: String) : TripsIntent
    data class OpenTrip(val home: String, val eventId: String) : TripsIntent
    data object Retry : TripsIntent
}

sealed interface TripsEffect {
    data object Back : TripsEffect
    data class OpenTrip(val home: String, val eventId: String) : TripsEffect
}
