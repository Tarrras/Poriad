package app.poruch.android.feature.trip

import androidx.lifecycle.viewModelScope
import app.poruch.android.mvi.MviViewModel
import app.poruch.shared.PoruchApp
import app.poruch.shared.TripsPresenter
import kotlinx.coroutines.launch

class TripsViewModel(private val app: PoruchApp, source: String, saturday: String?) :
    MviViewModel<TripsPageState, TripsIntent, TripsEffect>(TripsPageState()) {
    private val presenter = TripsPresenter(app, source, saturday, viewModelScope)

    init {
        viewModelScope.launch { presenter.state.collect { next -> reduce { copy(screen = next) } } }
    }

    override fun onIntent(intent: TripsIntent) = when (intent) {
        TripsIntent.Back -> send(TripsEffect.Back)
        is TripsIntent.PickWeekend -> presenter.selectWeekend(intent.index)
        TripsIntent.ToggleDayTrips -> presenter.toggleDayTrips()
        is TripsIntent.PickCity -> presenter.selectCity(intent.city)
        is TripsIntent.ShowHomes -> reduce { copy(pickingHome = intent.open) }
        is TripsIntent.PickHome -> app.setTripHome(intent.city)
        is TripsIntent.OpenTrip -> send(TripsEffect.OpenTrip(intent.home, intent.eventId))
        TripsIntent.Retry -> app.loadTrips(force = true)
    }
}
