package app.poruch.android.feature.collection

import androidx.lifecycle.viewModelScope
import app.poruch.android.mvi.MviViewModel
import app.poruch.domain.DigestPeriod
import app.poruch.shared.CollectionPresenter
import app.poruch.shared.CollectionScreenState
import app.poruch.shared.PoruchApp
import kotlinx.coroutines.launch

class CollectionViewModel(app: PoruchApp, period: DigestPeriod, from: String, digest: String?) :
    MviViewModel<CollectionScreenState, CollectionIntent, CollectionEffect>(CollectionScreenState(period)) {
    private val presenter = CollectionPresenter(app, period, from, viewModelScope, digest = digest)

    init {
        viewModelScope.launch { presenter.state.collect { next -> reduce { next } } }
    }

    override fun onIntent(intent: CollectionIntent) = when (intent) {
        CollectionIntent.Back -> send(CollectionEffect.Back)
        is CollectionIntent.OpenEvent -> {
            presenter.openEvent(intent.id)
            send(CollectionEffect.OpenDetail(intent.id))
        }
        is CollectionIntent.ToggleSaved -> presenter.toggleSaved(intent.id)
        is CollectionIntent.SelectDay -> presenter.selectDay(intent.start)
        CollectionIntent.ShowCity -> {
            presenter.showCity()
            send(CollectionEffect.OpenMap)
        }
    }
}
