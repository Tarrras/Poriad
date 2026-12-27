package app.poruch.android.feature.trip

import app.poruch.domain.TripBackKind
import app.poruch.shared.TripScreenState

/** [buying] — відкрито вибір продавця. [reminders] — нагадування ввімкнені в налаштуваннях. */
data class TripPageState(
    val screen: TripScreenState = TripScreenState.Empty,
    val buying: Boolean = false,
    val reminders: Boolean = false
)

sealed interface TripIntent {
    data object Back : TripIntent
    data class OpenEvent(val id: String) : TripIntent
    data object OpenTrips : TripIntent
    data class PickBack(val kind: TripBackKind) : TripIntent
    data class Buy(val open: Boolean) : TripIntent
    /** [what] — `out` чи `back`, для `trip_buy`. */
    data class FindTrain(val url: String, val what: String) : TripIntent
    data object Save : TripIntent
    data object Remove : TripIntent
    data object Retry : TripIntent
}

sealed interface TripEffect {
    data object Back : TripEffect
    data class OpenEvent(val id: String) : TripEffect
    data object OpenTrips : TripEffect
    /** Null — адреса не з сайту УЗ. */
    data class OpenLink(val url: String?) : TripEffect
}
