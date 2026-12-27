package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.*
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.Duration.Companion.milliseconds

/** Стан акаунта: [clear] — єдине місце, що гарантує його зникнення при зміні акаунта. */
internal class UserLibrary(
    private val events: EventDiscovery,
    private val saved: SavedEvents,
    private val participation: EventParticipation,
    private val requests: EventRequests,
    private val chat: EventChat,
    private val auth: AuthRepository,
    private val preferences: PreferencesRepository?,
    private val safety: SafetyRepository?,
    private val profiles: ProfileRepository?,
    private val follows: Follows?,
    private val taste: TasteStore?,
    private val store: AppStore,
    private val scope: CoroutineScope,
    private val guestSaves: GuestSavedStore? = null,
    private val guestArtists: GuestArtistStore? = null,
    private val compute: CoroutineContext = EmptyCoroutineContext
) {
    private var detailJob: Job? = null
    private var listJob: Job? = null
    private var listedAt: Instant? = null
    private var followJob: Job? = null
    var openEventId: String? = null
        private set
    private var viewedId: String? = null
    private var openFull = false
    /** [load], що стартував до оптимістичної зміни закладок, приносить список без неї: тоді лишаємо закладки зі стану. */
    private var savedEdits = 0

    /** Те саме для підписок. */
    private var followEdits = 0

    /** Запитів «Стежити» в дорозі: поки є хоч один, список із сервера стану не чіпає; останній перечитує сам. */
    private var followBusy = 0
    private var openedFrom: Pair<String, String>? = null
    private var invitedTo: Pair<String, String>? = null

    fun openedFromLink(eventId: String, token: String?) {
        invitedTo = token?.let { eventId to it }
        resolveInvite()
    }

    fun resolveInvite() {
        val invite = invitedTo ?: return store.update { it.copy(invite = null) }
        scope.launch {
            val inviter = optional { events.inviter(invite.second, invite.first) }
            if (invitedTo == invite) store.update { it.copy(invite = inviter?.let { found -> invite.first to found }) }
        }
    }

    suspend fun inviteLink(eventId: String): String {
        val token = if (!store.value.signedIn) null else try {
            participation.invite(eventId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PoruchLog.w("invite") { "plain link for ${eventId.shortId()}: ${e.asAppError()}" }
            null
        }
        PoruchAnalytics.track("share", "kind" to if (token != null) "invite" else "event")
        return EventLinks.url(eventId, token)
    }

    fun openingFrom(id: String, from: String) { openedFrom = id to from }

    /** [held] — деталі, з якими екран повертається в слот: їх видно, поки читаються свіжі. */
    fun select(id: String, full: Boolean = false, from: String? = null, view: Boolean = true, held: DetailState? = null) {
        if (!full) openedFrom = from?.let { id to it }
        openEventId = id; openFull = full
        detailJob?.cancel()
        val known = store.value.let {
            (it.map.events + it.library.myEvents).firstOrNull { event -> event.id == id } ?: it.cards[id]
                ?: sequenceOf(it.home.events, it.home.suggested, it.home.found, it.library.followEvents, it.artist?.events.orEmpty())
                    .flatten().firstOrNull { event -> event.id == id }
        }
        if (full && view && viewedId != id) {
            val entry = store.value.home.index.firstOrNull { it.id == id }
            PoruchAnalytics.track(
                "event_view", "from" to openedFrom?.takeIf { it.first == id }?.second,
                "category" to (known?.category ?: entry?.category)?.key,
                "pinned" to true.takeIf { entry?.pinned == true }
            )
            // Статистика організатора: афішу не рахуємо (сервер її теж відкине), невідому — питаємо.
            if (known?.isCommunity != false) scope.launch { optional { events.noteView(id) } }
        }
        if (full) viewedId = id
        // Інша дата того ж прокату без картки: лишаємо поточну до відповіді, а не порожній екран.
        val stay = known == null && store.value.let { current ->
            val open = current.detail.event
            open != null && open.id != id && current.sessionsOf(open).any { it.id == id }
        }
        val willLoad = full || known == null
        store.update {
            if (held != null) return@update it.copy(detail = held.copy(loading = willLoad, failure = null))
            val shown = known ?: it.detail.event?.takeIf { open -> open.id == id || stay }
            val atPlace = it.detail.placeEvents?.takeIf { place -> shown?.placeId == place.placeId }
            val same = it.detail.event?.id == id
            it.copy(detail = DetailState(
                event = shown, loading = willLoad, placeEvents = atPlace, companions = it.detail.companions?.takeIf { same },
                company = it.detail.company?.takeIf { same }, companyPeople = if (same) it.detail.companyPeople else emptyList(),
                questions = if (same) it.detail.questions else emptyList()
            ))
        }
        if (!willLoad) {
            PoruchLog.d("detail") { "select ${id.shortId()} from memory, no request" }
            return
        }
        detailJob = scope.launch {
            var current = id
            try {
                // `event_details` віддає старий композит без закладу: беремо його з картки.
                val event = events.details(current)?.withPlaceOf(store.value.cards[current] ?: known)
                PoruchLog.d("detail") { "loaded ${current.shortId()} kind=${if (event?.isCommunity == true) "community" else "listing"} joined=${event?.gathering?.joined} attendees=${event?.gathering?.attendeeCount}/${event?.gathering?.capacity} status=${event?.status?.key}" }
                if (openEventId == current) {
                    // Злиту подію сервер віддає живою, під її id: відкритою стає жива ([DetailState.mergedFrom]), інакше екран
                    // чекав би свою й крутив завантаження без кінця.
                    if (event != null && event.id != current) {
                        PoruchLog.i("detail") { "${current.shortId()} merged into ${event.id.shortId()}" }
                        openEventId = event.id
                        detail { copy(mergedFrom = current) }
                        current = event.id
                    }
                    val gone = AppError.EventUnavailable.takeIf { event == null }
                    detail { copy(event = event, loading = false, failure = gone) }
                    gone?.let { store.failed(it) }
                }
                if (event?.listing != null && event.placeId == null) {
                    val withPlace = event.withPlaceOf(optional { events.cards(listOf(current)).firstOrNull() })
                    if (openEventId == current && withPlace != event) detail { copy(event = withPlace) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = e.asAppError()
                if (openEventId == current) detail { copy(loading = false, failure = error) }
                if (!(error is AppError.Network && store.value.detail.event == null)) store.failed(error)
            }
            // Доповнення незалежні: паралельно, а не 5–7 запитів підряд. Збій кожного ковтає optional, тож сусідів він не скасує.
            coroutineScope {
                launch {
                    val placeId = store.value.detail.event?.takeIf { it.id == current }?.placeId
                    if (full && placeId != null) {
                        val atPlace = optional { events.placeEvents(placeId) }
                        if (openEventId == current && atPlace != null) detail { copy(placeEvents = PlaceEvents(placeId, atPlace)) }
                    }
                }
                launch {
                    if (full && store.value.detail.event?.takeIf { it.id == current }?.let { CompanionRules.canOffer(it, Clock.System.now()) } == true) {
                        val companions = optional { events.companions(current) }
                        if (openEventId == current) detail { copy(companions = companions) }
                        loadCompany(current)
                    }
                }
                launch {
                    if (store.value.signedIn && store.value.detail.event?.isCommunity == true) {
                        val roster = optional { events.attendees(current) }.orEmpty()
                        PoruchLog.d("detail") { "roster for ${current.shortId()}: ${roster.size} visible" }
                        if (openEventId == current) detail { copy(attendees = roster) }
                    }
                }
                launch {
                    val organizerId = store.value.detail.event?.takeIf { it.id == current && it.isCommunity }?.organizerId
                    if (store.value.signedIn && organizerId != null) {
                        val avatar = optional { profiles?.profile(organizerId)?.avatarUrl }
                        if (openEventId == current) detail { copy(organizerAvatar = avatar) }
                    }
                }
                launch {
                    val mine = store.value.detail.event?.let { it.id == current && store.value.organizes(it) } == true
                    val requests = if (mine) optional { requests.joinRequests(current) }.orEmpty() else emptyList()
                    if (openEventId == current) detail { copy(joinRequests = requests) }
                }
                launch {
                    if (store.value.signedIn && store.value.detail.event?.takeIf { it.id == current }?.let { it.isCommunity && it.organizerId != null } == true) {
                        val questions = optional { chat.questions(current) }
                        if (openEventId == current && questions != null) detail { copy(questions = questions) }
                    }
                }
                launch {
                    val ended = store.value.detail.event?.takeIf {
                        it.id == current && it.isCommunity && it.hasEnded(Clock.System.now()) && store.value.concerns(it)
                    }
                    val ratings = if (ended != null) optional { participation.ratings(current) }.orEmpty() else emptyList()
                    if (openEventId == current) detail { copy(ratings = ratings) }
                }
                launch {
                    if (full) {
                        val safety = optional { events.safety(current) }
                        if (openEventId == current) detail { copy(safety = safety) }
                    }
                }
            }
        }
    }

    fun refreshQuestions() {
        val id = openEventId ?: return
        if (!store.value.signedIn || store.value.detail.event?.takeIf { it.id == id }?.isCommunity != true) return
        scope.launch {
            val questions = optional { chat.questions(id) } ?: return@launch
            if (openEventId == id) detail { copy(questions = questions) }
        }
    }

    fun refreshCompanions() {
        val id = openEventId ?: return
        if (store.value.detail.event?.takeIf { it.id == id }?.listing == null) return
        scope.launch {
            val companions = optional { events.companions(id) } ?: return@launch
            if (openEventId == id) detail { copy(companions = companions) }
        }
    }

    fun refreshCompany() {
        val id = openEventId ?: return
        if (store.value.detail.event?.takeIf { it.id == id }?.listing == null) return
        scope.launch { loadCompany(id) }
    }

    private suspend fun loadCompany(id: String) {
        val teaser = optional { events.companyTeaser(id) }
        val people = if (teaser?.mine == true) optional { events.companyPeople(id) }.orEmpty() else emptyList()
        if (openEventId == id) detail { copy(company = teaser, companyPeople = people) }
    }

    var afterAccountLoad: (() -> Unit)? = null

    fun consumePendingCompany() {
        val id = store.value.pendingCompany ?: return
        if (!store.value.signedIn) return
        scope.launch {
            try {
                val others = participation.setCompanyIntent(id, true)
                PoruchAnalytics.track("company_intent", "on" to true, "others" to others)
                store.update { it.copy(pendingCompany = null) }
                if (openEventId == id) loadCompany(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = e.asAppError()
                if (error != AppError.AgeRequired) {
                    store.update { it.copy(pendingCompany = null) }
                    store.failed(error)
                }
            }
        }
    }

    private fun Event.withPlaceOf(card: Event?): Event {
        val same = card?.takeIf { it.id == id } ?: return this
        val full = if (artists.isEmpty() && same.artists.isNotEmpty()) copy(artists = same.artists) else this
        val own = full.listing ?: return full
        val place = same.listing ?: return full
        if (own.placeId != null || place.placeId == null) return full
        return full.copy(listing = own.copy(placeId = place.placeId, placeName = place.placeName))
    }

    private fun detail(change: DetailState.() -> DetailState) = store.update { it.copy(detail = it.detail.change()) }

    suspend fun awaitDetail() { detailJob?.join() }

    fun retryDetail() {
        val id = openEventId ?: return
        val detail = store.value.detail
        if (detail.loading || (detail.failure != null && detail.failure != AppError.EventUnavailable)) select(id, full = openFull)
    }

    fun dismiss() {
        openEventId = null; viewedId = null
        detailJob?.cancel()
        store.update { it.copy(detail = DetailState()) }
    }

    /** Повернення в застосунок і перша вкладка: не перечитувати те, що щойно прочитано або ще читається. */
    fun loadIfStale() {
        if (listJob?.isActive == true) return
        val at = listedAt
        if (at != null && Clock.System.now() - at < DiscoveryRules.RESUME_FRESH_MS.milliseconds) return
        load()
    }

    fun load() {
        val uid = auth.session.value?.userId ?: return loadGuest()
        listJob?.cancel()
        val edits = savedEdits
        val followsAtStart = followEdits
        listJob = scope.launch {
            val cached = if (store.value.library.myEvents.isEmpty()) withContext(compute) { events.cachedMine() } else null
            store.update {
                val shown = cached?.let { c -> it.library.copy(myEvents = c.events, savedIds = c.savedIds, waitlistedIds = c.waitlistedIds) }
                it.copy(library = (shown ?: it.library).copy(loading = true))
            }
            try {
                // До `my_events`: інакше збережене гостем з'явилось би лише з наступним читанням.
                val unadopted = adoptGuestSaves()
                // До `my_follows`: інакше артисти гостя зникли б з радару до наступного читання.
                adoptGuestArtists()
                coroutineScope {
                    val mine = async { events.myEvents() }
                    val savedEvents = async { (saved.savedIds() + unadopted).distinct() }
                    val interests = async { adoptInterests(uid) }
                    // Черга вирішує, яку кнопку показати на деталях, тому не best-effort.
                    val queued = async { participation.waitlistIds() }
                    // Решта — best-effort: збій лишає відоме (null), а не порожнечу. Порожні факти після 504 знову питали вік (AGE_ALREADY_SET).
                    val facts = async { optional { safety?.account() } }
                    val blocked = async { optional { safety?.blocked() } }
                    val profile = async { optional { profiles?.profile(uid) } }
                    val pending = async { optional { requests.pendingRequests() } }
                    val unread = async { optional { chat.unread() } }
                    val ratings = async { optional { participation.myRatings() } }
                    val followed = async { optional { follows?.mine() } }
                    val followFeed = async { optional { follows?.upcoming() } }
                    val result = Loaded(
                        mine.await(), savedEvents.await(), interests.await(), queued.await(),
                        facts.await(), blocked.await(), pending.await(), unread.await(), profile.await(), ratings.await(),
                        followed.await(), followFeed.await()
                    )
                    PoruchLog.i("mine") { "${result.mine.size} of mine, ${result.saved.size} saved, ${result.queued.size} queued, ${result.pending?.size} requests, ${result.interests.size} interests" }
                    store.update {
                        val previous = it.library
                        it.copy(
                            library = LibraryState(
                                myEvents = result.mine,
                                savedIds = if (edits == savedEdits) result.saved else previous.savedIds,
                                waitlistedIds = result.queued,
                                pendingRequests = result.pending ?: previous.pendingRequests,
                                queues = previous.queues,
                                myRatings = result.ratings ?: previous.myRatings,
                                account = result.facts ?: previous.account,
                                profile = result.profile ?: previous.profile,
                                blocked = result.blocked ?: previous.blocked,
                                follows = if (followsAtStart == followEdits && followBusy == 0) result.follows ?: previous.follows else previous.follows,
                                followEvents = result.followFeed ?: previous.followEvents,
                                followsMade = previous.followsMade,
                                savesMade = previous.savesMade
                            ),
                            // Відкритий чат уже прочитаний: сервер міг ще не знати.
                            chatUnread = result.unread?.filterNot { u -> u.eventId == it.chat?.eventId } ?: it.chatUnread,
                            taste = it.taste.copy(interests = result.interests, interestsOwner = uid)
                        ).rankedIfTasteChanged(it.taste)
                    }
                }
                loadQueues(uid)
                consumePendingCompany()
                afterAccountLoad?.invoke()
                listedAt = Clock.System.now()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = e.asAppError()
                store.update { it.copy(library = it.library.copy(loading = false, offline = error is AppError.Network)) }
                if (error !is AppError.Network) store.failed(error)
            }
        }
    }

    /** Окремо від списку й лише організатору: `organizer_stats` важчий за решту читань. Збій лишає відоме. */
    private suspend fun loadQueues(uid: String) {
        val organizes = store.value.library.myEvents.any { it.organizerId == uid && it.gathering != null }
        val stats = if (organizes) optional { requests.organizerStats() } ?: return else OrganizerStats()
        store.update { it.copy(library = it.library.copy(queues = stats.queues, followers = stats.followers)) }
    }

    private class Loaded(
        val mine: List<Event>, val saved: List<String>, val interests: List<EventCategory>, val queued: List<String>,
        val facts: AccountFacts?, val blocked: List<Attendee>?, val pending: List<JoinRequest>?, val unread: List<ChatUnread>?,
        val profile: Profile?, val ratings: Map<String, Int>?, val follows: List<Follow>?, val followFeed: List<Event>?
    )

    private fun loadGuest() {
        val artists = guestArtists?.artists().orEmpty().map { Follow(FollowKind.ARTIST, it.id, it.name) }
        if (store.value.library.follows != artists) store.update { it.copy(library = it.library.copy(follows = artists)) }
        val stored = guestSaves ?: return
        val ids = stored.ids()
        listJob?.cancel()
        if (ids.isEmpty()) return store.update { it.copy(library = it.library.copy(myEvents = emptyList(), savedIds = emptyList())) }
        listJob = scope.launch {
            try {
                val cards = liveSaved(ids)
                if (auth.session.value != null) return@launch
                stored.write(cards.map { it.id })
                store.update { it.copy(library = it.library.copy(myEvents = cards, savedIds = cards.map { e -> e.id })) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PoruchLog.w("mine") { "guest saves not refreshed: ${e.asAppError()}" }
            }
        }
    }

    private suspend fun liveSaved(ids: List<String>): List<Event> {
        val now = Clock.System.now()
        return events.cards(ids).filterNot { it.hasEnded(now) }.distinctBy { it.id }
    }

    private suspend fun adoptGuestSaves(): List<String> {
        val stored = guestSaves ?: return emptyList()
        val ids = stored.ids().ifEmpty { return emptyList() }
        return try {
            // Рядок із неіснуючою подією валить увесь масив, тож лише живі.
            val live = liveSaved(ids).map { it.id }
            saved.saveAll(live)
            stored.write(emptyList())
            PoruchLog.i("mine") { "${live.size} guest saves adopted" }
            emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PoruchLog.w("mine") { "guest saves not adopted: ${e.asAppError()}" }
            ids
        }
    }

    private suspend fun adoptGuestArtists() {
        val stored = guestArtists ?: return
        val repository = follows ?: return
        val artists = stored.artists().ifEmpty { return }
        try {
            for (artist in artists) {
                try {
                    repository.follow(FollowKind.ARTIST, artist.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e.asAppError() is AppError.Network) throw e
                }
            }
            stored.saveArtists(emptyList())
            PoruchLog.i("follows") { "${artists.size} guest artists adopted" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PoruchLog.w("follows") { "guest artists not adopted: ${e.asAppError()}" }
        }
    }

    fun setGuestSaved(id: String, saved: Boolean) {
        setSaved(id, saved)
        guestSaves?.write(store.value.library.savedIds)
        loadGuest()
    }

    fun saveMade() = store.update { it.copy(library = it.library.copy(savesMade = it.library.savesMade + 1)) }

    fun setSaved(id: String, saved: Boolean) {
        savedEdits++
        store.update {
            val ids = it.library.savedIds
            it.copy(library = it.library.copy(savedIds = if (saved) (ids + id).distinct() else ids - id))
        }
    }

    fun setFollow(kind: FollowKind, id: String, name: String, following: Boolean, known: Follow? = null) {
        followEdits++
        store.update {
            val current = it.library.follows
            val next = when {
                !following -> current.filterNot { f -> f.kind == kind && f.targetId == id }
                current.any { f -> f.kind == kind && f.targetId == id } -> current
                else -> listOf(known ?: Follow(kind, id, name)) + current
            }
            it.copy(library = it.library.copy(follows = next))
        }
    }

    fun followsSeen() {
        followEdits++
        store.update { it.copy(library = it.library.copy(follows = it.library.follows.map { f -> f.copy(fresh = 0) })) }
    }

    /** Онбординг питає про сповіщення на своєму кроці: його підписки не привід питати знову, навіть після «Не зараз». */
    fun followMade(from: String?) {
        if (from == ONBOARDING) return
        store.update { it.copy(library = it.library.copy(followsMade = it.library.followsMade + 1)) }
    }

    fun followStarted() { followBusy++ }

    fun followFinished() {
        followBusy--; followEdits++
        if (followBusy == 0) refreshFollows()
    }

    fun refreshFollows() {
        val repository = follows ?: return
        val uid = store.value.session.userId ?: return
        followJob?.cancel()
        val edits = followEdits
        followJob = scope.launch {
            val mine = optional { repository.mine() }
            val feed = optional { repository.upcoming() }
            if (edits != followEdits || followBusy > 0 || store.value.session.userId != uid) return@launch
            store.update {
                it.copy(library = it.library.copy(
                    follows = mine ?: it.library.follows, followEvents = feed ?: it.library.followEvents
                ))
            }
        }
    }

    suspend fun awaitList() { listJob?.join() }

    /** Інтереси акаунта A, що лишились на телефоні після виходу, до B не йдуть. */
    private suspend fun adoptInterests(uid: String): List<EventCategory> {
        val local = store.value.taste
        val remote = preferences?.interests().orEmpty()
        if (remote.isEmpty() && local.interests.isNotEmpty() && (local.interestsOwner == null || local.interestsOwner == uid)) {
            optional { preferences?.setInterests(local.interests) }
            if (local.interestsOwner != uid) taste?.write(local.copy(interestsOwner = uid))
            return local.interests
        }
        if (remote != local.interests || local.interestsOwner != uid) taste?.write(store.value.taste.copy(interests = remote, interestsOwner = uid))
        return remote
    }

    fun clear() {
        listJob?.cancel(); detailJob?.cancel(); followJob?.cancel(); openEventId = null; listedAt = null
        events.clearPrivateCache()
    }
}

/** Best-effort: збій (чи сервер без міграції) — null. Скасування не ковтає. */
internal suspend fun <T> optional(block: suspend () -> T?): T? =
    try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

internal const val ONBOARDING = "onboarding"
