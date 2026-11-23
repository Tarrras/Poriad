package app.poruch.android.mvi

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import app.poruch.shared.AppState
import app.poruch.shared.PoruchApp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/** Інтенти на вхід, стан на вихід, ефекти для того, що стан не виразить. Composable не кличе стор напряму. */
abstract class MviViewModel<State : Any, Intent : Any, Effect : Any>(initial: State) : ViewModel() {
    private val mutable = MutableStateFlow(initial)
    val state: StateFlow<State> = mutable.asStateFlow()

    // Ефекти одноразові: навігація не має повторюватись після повороту, тому канал, а не стан. Без збирача (екран не
    // в композиції) буфер тримає їх до наступного збирача.
    private val channel = Channel<Effect>(Channel.BUFFERED)
    val effects: Flow<Effect> = channel.receiveAsFlow()

    fun dispatch(intent: Intent) = onIntent(intent)

    protected abstract fun onIntent(intent: Intent)

    protected fun reduce(block: State.() -> State) = mutable.update(block)

    protected fun send(effect: Effect) {
        viewModelScope.launch { channel.send(effect) }
    }

    /** Тримає прапорець піднятим, поки [block] не поверне. Другий виклик під час першого нічого не робить. */
    protected fun refresh(refreshing: State.() -> Boolean, set: State.(Boolean) -> State, block: suspend () -> Unit) {
        if (state.value.refreshing()) return
        viewModelScope.launch {
            reduce { set(true) }
            try { block() } finally { reduce { set(false) } }
        }
    }

    /** Згортає спільний стор у стан екрана, поки жива модель (у вкладок — поки жива Activity, і у фоні теж). */
    protected fun observe(app: PoruchApp, fold: State.(AppState) -> State) {
        viewModelScope.launch { app.state.collect { shared -> reduce { fold(shared) } } }
    }
}

/** Сховище моделей Activity для вкладок і онбордингу: всередині `NavDisplay` кожен запис підставляє власне. */
@Composable
fun activityStoreOwner(): ViewModelStoreOwner =
    LocalActivity.current as? ViewModelStoreOwner ?: error("no Activity to own tab view models")
