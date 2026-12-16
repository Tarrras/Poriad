package app.poruch.shared

import app.poruch.domain.Event
import app.poruch.domain.EventCategory
import app.poruch.domain.FollowKind
import app.poruch.domain.ShareMode
import app.poruch.domain.ShareRules
import app.poruch.domain.WalletTicket
import app.poruch.domain.JoinRequest
import app.poruch.domain.MyEventsBoard
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MyEventsScreenState(
    val board: MyEventsBoard = MyEventsBoard(),
    val myEvents: List<Event> = emptyList(),
    val waitlistedIds: List<String> = emptyList(),
    val myRatings: Map<String, Int> = emptyMap(),
    val requests: List<JoinRequest> = emptyList(),
    val queues: Map<String, Int> = emptyMap(),
    val signedIn: Boolean = false,
    val loading: Boolean = false,
    val offline: Boolean = false,
    val mutating: Boolean = false,
    val unread: Map<String, Int> = emptyMap(),
    val followedOrganizers: Set<String> = emptySet(),
    val tickets: List<WalletTicket> = emptyList(),
    val pastTickets: List<WalletTicket> = emptyList(),
    /** Жанр квитка гаманця за id квитка — з події в «Моїх подіях». */
    val ticketCategories: Map<String, EventCategory> = emptyMap(),
    /** Чим ділитися з панелі «Збираю» ([ShareRules.mode]) на хвилину [MyEventsPresenter]. */
    val shareModes: Map<String, ShareMode> = emptyMap()
) {
    fun isWaitlisted(id: String): Boolean = id in waitlistedIds
    fun categoryOf(ticket: WalletTicket): EventCategory = ticketCategories[ticket.id] ?: EventCategory.UNKNOWN
    fun shareMode(eventId: String): ShareMode = shareModes[eventId] ?: ShareMode.FRIEND
    fun myScore(id: String): Int? = myRatings[id]
    fun requestsFor(id: String): List<JoinRequest> = requests.filter { it.eventId == id }
    fun queueOf(id: String): Int = queues[id] ?: 0

    companion object {
        val Empty = MyEventsScreenState()
    }
}

class MyEventsPresenter(
    private val app: PoruchApp,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    compute: CoroutineDispatcher = Dispatchers.Default,
    private val clock: Clock = Clock.System
) {
    constructor(app: PoruchApp) : this(app, CoroutineScope(SupervisorJob() + Dispatchers.Main))

    private val minutes = flow { while (true) { emit(Unit); delay(MINUTE_MS) } }

    init {
        app.loadMyEventsIfStale()
    }

    /** Початкове значення — згортка поточного стану, а не `Empty`: без кадру порожніх «Моїх подій». */
    val state: StateFlow<MyEventsScreenState> = combine(
        app.state.distinctUntilChanged { old, new -> sameInputs(old, new) }, minutes
    ) { shared, _ -> derive(shared) }
        .flowOn(compute)
        .stateIn(scope, SharingStarted.Eagerly, derive(app.state.value))

    fun observe(onChange: (MyEventsScreenState) -> Unit): Subscription {
        val job = scope.launch { state.collect { onChange(it) } }
        return Subscription { job.cancel() }
    }

    fun close() = scope.cancel()

    private fun sameInputs(old: AppState, new: AppState): Boolean =
        old.library === new.library && old.session === new.session && old.chatUnread === new.chatUnread &&
            old.mutating == new.mutating && old.tickets === new.tickets

    private fun derive(shared: AppState): MyEventsScreenState = MyEventsScreenState(
        ticketCategories = shared.library.myEvents.associate { it.id to it.category }.let { categories ->
            shared.tickets.mapNotNull { ticket -> ticket.eventId?.let(categories::get)?.let { ticket.id to it } }.toMap()
        },
        shareModes = shared.library.myEvents.associate { it.id to ShareRules.mode(it, shared.session.userId, clock.now()) },
        board = shared.myEventsBoard(clock.now()),
        myEvents = shared.library.myEvents,
        waitlistedIds = shared.library.waitlistedIds,
        myRatings = shared.library.myRatings,
        requests = shared.library.pendingRequests,
        queues = shared.library.queues,
        signedIn = shared.signedIn,
        loading = shared.library.loading,
        offline = shared.library.offline,
        mutating = shared.mutating,
        unread = shared.chatUnread.associate { it.eventId to it.unread },
        followedOrganizers = shared.library.follows.filter { it.kind == FollowKind.ORGANIZER }.mapTo(HashSet()) { it.targetId },
        tickets = shared.tickets.filterNot { it.isPast(clock.now()) },
        pastTickets = shared.tickets.filter { it.isPast(clock.now()) }.reversed()
    )

    private companion object {
        const val MINUTE_MS = 60_000L
    }
}
