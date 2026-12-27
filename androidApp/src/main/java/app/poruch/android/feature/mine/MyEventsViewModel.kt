package app.poruch.android.feature.mine

import androidx.lifecycle.viewModelScope
import app.poruch.android.mvi.MviViewModel
import app.poruch.android.feature.withMedia
import app.poruch.domain.MyEventsTab
import app.poruch.shared.MyEventsPresenter
import app.poruch.shared.PoruchApp
import app.poruch.domain.ShareMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MyEventsViewModel(private val app: PoruchApp) :
    MviViewModel<MyEventsState, MyEventsIntent, MyEventsEffect>(MyEventsState()) {
    private val presenter = MyEventsPresenter(app, viewModelScope)

    private var declineJob: Job? = null

    init {
        viewModelScope.launch {
            presenter.state.collect { screen ->
                reduce {
                    // Відкриваємося там, де щось попереду, — з першою непорожньою дошкою: порожній знімок до завантаження
                    // інакше закріпив би «Іду».
                    val b = screen.board
                    val tabs = if (screen.signedIn) MyEventsTab.entries else MyEventsTab.guest
                    when {
                        !tabChosen && b.anythingAhead && b.openingTab in tabs -> copy(screen = screen, tab = b.openingTab, tabChosen = true)
                        tab !in tabs -> copy(screen = screen, tab = MyEventsTab.SAVED)
                        else -> copy(screen = screen)
                    }
                }
            }
        }
    }

    init {
        observe(app) { shared ->
            copy(trips = shared.trips.saved.sortedBy { it.trip.out.departsAt }.map { MineTrip(it, shared.tripReminderAt(it)) })
        }
    }

    // Попередній відхилений іде одразу: «Повернути» — лише для останнього.
    private fun commitDecline() {
        declineJob?.cancel()
        val request = state.value.declining ?: return
        reduce { copy(declining = null) }
        app.declineMember(request.eventId, request.userId)
    }

    override fun onCleared() {
        // declineJob скасовано разом зі scope: відмова, яку не повернули, іде зараз.
        state.value.declining?.let { app.declineMember(it.eventId, it.userId) }
        super.onCleared()
    }

    override fun onIntent(intent: MyEventsIntent) {
        when (intent) {
            is MyEventsIntent.PickTab -> reduce { copy(tab = intent.tab, allPast = false, tabChosen = true) }
            MyEventsIntent.ToggleTickets -> reduce {
                // Гостю «Іду» нема, а квитки він міг відкрити не кнопкою (перша дошка, щойно доданий квиток).
                val back = beforeTickets.takeIf { screen.signedIn || it in MyEventsTab.guest } ?: MyEventsTab.SAVED
                if (tab == MyEventsTab.TICKETS) copy(tab = back, tabChosen = true)
                else copy(tab = MyEventsTab.TICKETS, beforeTickets = tab, allPast = false, tabChosen = true)
            }
            MyEventsIntent.Refresh -> refresh({ refreshing }, { copy(refreshing = it) }) { app.reloadMyEvents() }
            is MyEventsIntent.OpenEvent -> {
                // Розріз за замовчуванням більше не перемикаємо під людиною.
                reduce { copy(tabChosen = true) }
                app.selectEvent(intent.id)
                send(MyEventsEffect.OpenDetail(intent.id))
            }
            is MyEventsIntent.OpenTrip -> send(MyEventsEffect.OpenTrip(intent.trip.trip.home.city, intent.trip.trip.event.id))
            is MyEventsIntent.OpenChat -> send(MyEventsEffect.OpenChat(intent.id, intent.thread))
            MyEventsIntent.FindNearby -> send(MyEventsEffect.OpenMap)
            MyEventsIntent.ShowAllPast -> reduce { copy(allPast = true) }
            is MyEventsIntent.StartRating -> reduce { copy(rating = intent.event) }
            MyEventsIntent.DismissRating -> reduce { copy(rating = null) }
            is MyEventsIntent.Rate -> {
                app.rateEvent(intent.id, intent.score, intent.comment, intent.tags, intent.follow)
                reduce { copy(rating = null) }
            }
            is MyEventsIntent.Approve -> app.approveMember(intent.eventId, intent.userId)
            is MyEventsIntent.Decline -> {
                commitDecline()
                reduce { copy(declining = intent.request) }
                declineJob = viewModelScope.launch {
                    delay(DECLINE_UNDO_MS)
                    commitDecline()
                }
            }
            MyEventsIntent.UndoDecline -> {
                declineJob?.cancel()
                reduce { copy(declining = null) }
            }
            is MyEventsIntent.Unsave -> app.toggleSaved(intent.id)
            MyEventsIntent.SignIn -> send(MyEventsEffect.SignIn)
            MyEventsIntent.CreateEvent -> { app.createStarted("mine"); send(MyEventsEffect.CreateEvent) }
            is MyEventsIntent.Repeat -> withMedia(intent.event) { send(MyEventsEffect.Repeat(it.id)) }
            is MyEventsIntent.ThreadsPost -> withMedia(intent.event) { send(MyEventsEffect.ThreadsPost(it, app.threadsPost(it))) }
            is MyEventsIntent.Share -> intent.event.let { event ->
                if (state.value.screen.shareMode(event.id) == ShareMode.PROMOTE) onIntent(MyEventsIntent.ThreadsPost(event))
                // Спільний шар дає посилання (при збої — звичайне) і сам рахує `share`.
                else viewModelScope.launch { send(MyEventsEffect.Invite(event, app.inviteLink(event.id))) }
            }
        }
    }

    // Повторний тап, поки деталі дозавантажуються, не починає ще одне.
    private var loadingMedia: Job? = null

    private fun withMedia(event: app.poruch.domain.Event, then: (app.poruch.domain.Event) -> Unit) {
        if (loadingMedia?.isActive == true) return
        loadingMedia = viewModelScope.launch { app.withMedia(event)?.let(then) }
    }

    private companion object {
        const val DECLINE_UNDO_MS = 5_000L
    }
}
