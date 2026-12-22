package app.poruch.android.feature.collection

import androidx.lifecycle.viewModelScope
import app.poruch.android.mvi.MviViewModel
import app.poruch.domain.DigestPeriod
import app.poruch.shared.BellPresenter
import app.poruch.shared.BellScreenState
import app.poruch.shared.PoruchApp
import kotlinx.coroutines.launch

sealed interface BellIntent {
    data class Move(val stop: Int) : BellIntent
    data class Select(val index: Int) : BellIntent
    data object Add : BellIntent
    data object Remove : BellIntent
    data object Save : BellIntent
    data object Off : BellIntent
    data class Answered(val granted: Boolean) : BellIntent
}

/** Аркуш «Дзвоник на тижні»: [period] — «Підбірка», з якої відкрили, null — налаштування. */
class BellViewModel(app: PoruchApp, period: DigestPeriod?, allowed: Boolean, private val presenter: BellPresenter = BellPresenter(app, period, allowed)) :
    MviViewModel<BellScreenState, BellIntent, Nothing>(presenter.state.value) {

    init {
        viewModelScope.launch { presenter.state.collect { next -> reduce { next } } }
    }

    override fun onIntent(intent: BellIntent) = when (intent) {
        is BellIntent.Move -> presenter.move(intent.stop)
        is BellIntent.Select -> presenter.select(intent.index)
        BellIntent.Add -> presenter.add()
        BellIntent.Remove -> presenter.remove()
        BellIntent.Save -> presenter.save()
        BellIntent.Off -> presenter.off()
        is BellIntent.Answered -> presenter.answered(intent.granted)
    }

    override fun onCleared() = presenter.close()
}
