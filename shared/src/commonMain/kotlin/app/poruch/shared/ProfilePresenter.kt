package app.poruch.shared

import app.poruch.domain.Event
import app.poruch.domain.EventCategory
import app.poruch.domain.PassRules
import app.poruch.domain.ProfilePass
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Синя панель організатора: [held] проведених зустрічей, на них [came] людей, [followers] стежать. */
data class OrganizerPanel(val held: Int, val came: Int, val followers: Int)

data class ProfileScreenState(
    val pass: ProfilePass = ProfilePass(),
    /** «Ще не були: …» або, без корінців, «Почніть з того, що любите». */
    val nextGenre: Event? = null,
    val organizer: OrganizerPanel? = null,
    val signedIn: Boolean = false
) {
    companion object {
        val Empty = ProfileScreenState()
    }
}

class ProfilePresenter(
    private val app: PoruchApp,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    compute: CoroutineDispatcher = Dispatchers.Default,
    private val clock: Clock = Clock.System
) {
    constructor(app: PoruchApp) : this(app, CoroutineScope(SupervisorJob() + Dispatchers.Main))

    init {
        app.loadMyEventsIfStale()
    }

    val state: StateFlow<ProfileScreenState> = app.state
        .distinctUntilChanged { old, new ->
            old.library === new.library && old.session.userId == new.session.userId && old.tickets === new.tickets &&
                old.home.events === new.home.events && old.cards === new.cards && old.taste === new.taste
        }
        .map(::derive)
        .flowOn(compute)
        .stateIn(scope, SharingStarted.Eagerly, ProfileScreenState.Empty)

    fun observe(onChange: (ProfileScreenState) -> Unit): Subscription {
        val job = scope.launch { state.collect { onChange(it) } }
        return Subscription { job.cancel() }
    }

    fun close() = scope.cancel()

    private fun derive(shared: AppState): ProfileScreenState {
        val now = clock.now()
        val uid = shared.session.userId ?: return ProfileScreenState.Empty
        val known = (shared.library.myEvents + shared.home.events).associateBy { it.id }
        val stubs = PassRules.stubs(shared.library.myEvents, uid, shared.tickets, { known[it] ?: shared.cards[it] }, now)
        val mine = shared.library.myEvents.filter { it.organizerId == uid }
        val hosted = mine.filter { it.hasEnded(now) && !it.isCancelled }
        val fallback = shared.taste.interests.firstOrNull { it in PassRules.GENRES } ?: EventCategory.SOCIAL
        val pass = PassRules.pass(stubs, shared.library.myRatings.size, hosted, fallback)
        return ProfileScreenState(
            pass = pass,
            nextGenre = PassRules.nextGenre(pass, shared.home.events, shared.taste, now),
            organizer = if (mine.isEmpty()) null
            else OrganizerPanel(hosted.size, hosted.sumOf { it.gathering?.attendeeCount ?: 0 }, shared.library.followers),
            signedIn = true
        )
    }
}
