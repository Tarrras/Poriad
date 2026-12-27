package app.poruch.android.feature.trip

import androidx.lifecycle.viewModelScope
import app.poruch.android.mvi.MviViewModel
import app.poruch.shared.PoruchApp
import app.poruch.shared.TripPresenter
import kotlinx.coroutines.launch

class TripViewModel(private val app: PoruchApp, home: String, eventId: String, source: String) :
    MviViewModel<TripPageState, TripIntent, TripEffect>(TripPageState()) {
    private val presenter = TripPresenter(app, home, eventId, source, viewModelScope)

    init {
        viewModelScope.launch { presenter.state.collect { next -> reduce { copy(screen = next) } } }
        observe(app) { copy(reminders = it.remindersEnabled) }
    }

    override fun onIntent(intent: TripIntent) = when (intent) {
        TripIntent.Back -> send(TripEffect.Back)
        is TripIntent.OpenEvent -> send(TripEffect.OpenEvent(intent.id))
        TripIntent.OpenTrips -> send(TripEffect.OpenTrips)
        is TripIntent.PickBack -> presenter.pickBack(intent.kind)
        is TripIntent.Buy -> reduce { copy(buying = intent.open) }
        is TripIntent.FindTrain -> send(TripEffect.OpenLink(app.tripLink(intent.url, intent.what)))
        TripIntent.Save -> presenter.save()
        TripIntent.Remove -> presenter.remove()
        TripIntent.Retry -> presenter.retry()
    }
}
