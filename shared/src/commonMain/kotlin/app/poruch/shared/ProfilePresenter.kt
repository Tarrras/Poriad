package app.poruch.shared

import app.poruch.domain.Event
import app.poruch.domain.EventCategory
import app.poruch.domain.Follow
import app.poruch.domain.PassRules
import app.poruch.domain.Profile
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
    val signedIn: Boolean = false,
    val profile: Profile? = null,
    val needsAgeDeclaration: Boolean = false,
    /** Вхід за посиланням відновлення: профіль просить новий пароль. */
    val passwordRecovery: Boolean = false,
    val mutating: Boolean = false,
    val follows: List<Follow> = emptyList(),
    val newFollowEvents: Int = 0,
    /** Відповіді належать телефону, тож є й у гостя. */
    val interests: List<EventCategory> = emptyList()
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

    /** Початкове значення — згортка поточного стану, а не `Empty`: інакше перший кадр показує гостя, хоч людина ввійшла. */
    val state: StateFlow<ProfileScreenState> = app.state
        .distinctUntilChanged { old, new ->
            old.library === new.library && old.session.userId == new.session.userId && old.tickets === new.tickets &&
                old.home.events === new.home.events && old.cards === new.cards && old.taste === new.taste &&
                old.session.passwordRecovery == new.session.passwordRecovery && old.mutating == new.mutating
        }
        .map(::derive)
        .flowOn(compute)
        .stateIn(scope, SharingStarted.Eagerly, derive(app.state.value))

    fun observe(onChange: (ProfileScreenState) -> Unit): Subscription {
        val job = scope.launch { state.collect { onChange(it) } }
        return Subscription { job.cancel() }
    }

    fun close() = scope.cancel()

    private fun derive(shared: AppState): ProfileScreenState {
        val now = clock.now()
        val device = ProfileScreenState(
            signedIn = shared.signedIn,
            profile = shared.library.profile,
            needsAgeDeclaration = shared.needsAgeDeclaration,
            passwordRecovery = shared.session.passwordRecovery,
            mutating = shared.mutating,
            follows = shared.library.follows,
            newFollowEvents = shared.library.newFollowEvents,
            interests = shared.interests
        )
        val uid = shared.session.userId ?: return device
        val known = (shared.library.myEvents + shared.home.events).associateBy { it.id }
        val stubs = PassRules.stubs(shared.library.myEvents, uid, shared.tickets, { known[it] ?: shared.cards[it] }, now)
        val mine = shared.library.myEvents.filter { it.organizerId == uid }
        val hosted = mine.filter { it.hasEnded(now) && !it.isCancelled }
        val fallback = shared.taste.interests.firstOrNull { it in PassRules.GENRES } ?: EventCategory.SOCIAL
        val pass = PassRules.pass(stubs, shared.library.myRatings.size, hosted, fallback)
        return device.copy(
            pass = pass,
            nextGenre = PassRules.nextGenre(pass, shared.home.events, shared.taste, now),
            organizer = if (mine.isEmpty()) null
            else OrganizerPanel(hosted.size, hosted.sumOf { it.gathering?.attendeeCount ?: 0 }, shared.library.followers)
        )
    }
}
