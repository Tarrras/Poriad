package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class FollowUseCases(
    private val follows: Follows?,
    private val events: EventDiscovery,
    private val store: AppStore,
    private val library: UserLibrary,
    private val discovery: DiscoveryEngine,
    private val guestArtists: GuestArtistStore? = null
) {
    /** Запити на сервер — по черзі: швидкі «Стежити» і «Не стежити» не мають розминутись на дорозі. */
    private val serial = Mutex()

    fun set(kind: FollowKind, targetId: String, name: String, following: Boolean, from: String? = null) {
        if (!store.value.signedIn) {
            if (kind == FollowKind.ARTIST) return setGuestArtist(targetId, name, following, from)
            return store.failed(AppError.SessionRequired, byPerson = true)
        }
        val repository = follows ?: return store.failed(AppError.ServiceUnavailable, byPerson = true)
        if (store.value.isFollowing(kind, targetId) == following) return
        change(repository, kind, targetId, name, following, report = true, from = from)
    }

    private fun setGuestArtist(artistId: String, name: String, following: Boolean, from: String?) {
        if (store.value.isFollowing(FollowKind.ARTIST, artistId) == following) return
        PoruchLog.i("action") { "guest follow artist ${artistId.shortId()} on=$following" }
        library.setFollow(FollowKind.ARTIST, artistId, name, following)
        guestArtists?.saveArtists(store.value.library.follows.filter { it.kind == FollowKind.ARTIST }.map { GuestArtist(it.targetId, it.name) })
        if (!following) return
        library.followMade(from)
        PoruchAnalytics.track("follow", "target" to FollowKind.ARTIST.key, "from" to (from ?: "artist"), "guest" to true)
    }

    fun afterRating(organizerId: String, name: String, following: Boolean) {
        val repository = follows ?: return
        if (!store.value.signedIn || store.value.isFollowing(FollowKind.ORGANIZER, organizerId) == following) return
        change(repository, FollowKind.ORGANIZER, organizerId, name, following, report = false)
    }

    private fun change(
        repository: Follows, kind: FollowKind, targetId: String, name: String, following: Boolean, report: Boolean, from: String? = null
    ) {
        PoruchLog.i("action") { "follow ${kind.key} ${targetId.shortId()} on=$following" }
        val uid = store.value.session.userId
        val before = store.value.library.follows.firstOrNull { it.kind == kind && it.targetId == targetId }
        library.setFollow(kind, targetId, name, following)
        library.followStarted()
        store.scope.launch {
            try {
                serial.withLock { send(repository, kind, targetId, following, from) }
                if (following && store.value.session.userId == uid) library.followMade(from)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = e.asAppError()
                PoruchLog.w("action") { "follow ${kind.key} failed: $error" }
                if (store.value.session.userId == uid) {
                    // Назад лише якщо з того часу ніхто не перемкнув: інакше відкотили б чужу зміну.
                    if (store.value.isFollowing(kind, targetId) == following) library.setFollow(kind, targetId, name, !following, before)
                    if (report) store.failed(error, byPerson = true)
                }
            } finally {
                library.followFinished()
            }
        }
    }

    fun seen() {
        val repository = follows ?: return
        if (!store.value.signedIn || store.value.library.newFollowEvents == 0) return
        library.followsSeen()
        library.followStarted()
        store.scope.launch {
            try {
                serial.withLock { repository.seen() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PoruchLog.w("action") { "follows seen failed: ${e.asAppError()}" }
            } finally {
                library.followFinished()
            }
        }
    }

    private suspend fun send(repository: Follows, kind: FollowKind, targetId: String, following: Boolean, from: String?) {
        if (following) {
            repository.follow(kind, targetId)
            if (from != null) PoruchAnalytics.track("follow", "target" to kind.key, "from" to from)
            else PoruchAnalytics.track("follow", "target" to kind.key)
        } else repository.unfollow(kind, targetId)
    }

    fun startRadar() {
        store.scope.launch {
            store.state.map { s -> s.library.follows.filter { it.kind == FollowKind.ARTIST }.map { it.targetId }.sorted() to radarCity(s) }
                .distinctUntilChanged()
                .collectLatest { (ids, city) ->
                    if (ids.isEmpty()) return@collectLatest store.update { it.copy(radar = emptyList()) }
                    try {
                        val rows = events.artistRadar(ids, city)
                        store.update { it.copy(radar = rows) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        PoruchLog.w("follows") { "radar not loaded: ${e.asAppError()}" }
                    }
                }
        }
    }

    fun loadPopular(everywhere: Boolean) {
        val city = if (everywhere) null else radarCity(store.value) ?: return store.update { it.copy(popularArtists = emptyList()) }
        searched = false
        store.update { it.copy(popularArtists = null, artistMatches = null) }
        popularJob.launch {
            val list = try {
                events.popularArtists(city)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PoruchLog.w("follows") { "popular artists not loaded: ${e.asAppError()}" }
                emptyList()
            }
            store.update { it.copy(popularArtists = list) }
        }
    }

    var searched = false
        private set
    private val artistSearch = LatestJob(store.scope)
    private val popularJob = LatestJob(store.scope)

    fun searchArtists(text: String) {
        if (text.trim().length < DiscoveryRules.MIN_ARTIST_QUERY) {
            artistSearch.cancel()
            return store.update { it.copy(artistMatches = null) }
        }
        searched = true
        artistSearch.launch {
            delay(DiscoveryRules.SEARCH_DEBOUNCE_MS)
            val found = events.artistsOrEmpty(text, city = null).map { PopularArtist(it.id, it.name, it.kind, it.upcoming, null) }
            store.update { it.copy(artistMatches = found) }
        }
    }

    fun openPlace(placeId: String) {
        store.scope.launch {
            val known = store.value.library.follows.firstOrNull { it.kind == FollowKind.PLACE && it.targetId == placeId }?.place
            val place = known ?: try {
                placeFrom(placeId, events.placeEvents(placeId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PoruchLog.w("action") { "open place failed: ${e.asAppError()}" }
                null
            }
            // Картка показує лише найближчі події: пуш «5 нових подій» веде до всіх, у стос закладу.
            val card = place?.let { discovery.placeCards.find(it) }
                ?.takeIf { maxOf(it.place.upcoming, place.upcoming) <= PlaceCardRules.EVENTS_SHOWN }
            when {
                card != null -> discovery.showPlaceCard(card, "follow")
                place != null -> discovery.focusPlace(place)
                else -> store.failed(AppError.EventUnavailable)
            }
        }
    }

    private var artistJob: Job? = null

    fun openArtist(artistId: String, name: String? = null, kind: ArtistKind? = null) {
        artistJob?.cancel()
        val known = store.value.library.follows.firstOrNull { it.kind == FollowKind.ARTIST && it.targetId == artistId }
        PoruchLog.i("action") { "open artist ${artistId.shortId()}" }
        store.update {
            it.copy(artist = ArtistState(artistId, name ?: known?.name.orEmpty(), kind ?: known?.artistKind))
        }
        artistJob = store.scope.launch {
            try {
                val cards = events.artistEvents(artistId).foldedRuns()
                val named = cards.firstNotNullOfOrNull { card -> card.artists.firstOrNull { it.id == artistId } }
                store.update { state ->
                    state.artist?.takeIf { it.id == artistId }?.let {
                        state.copy(artist = it.copy(
                            name = it.name.ifBlank { named?.name.orEmpty() }, kind = it.kind ?: named?.kind,
                            events = cards, loading = false
                        ))
                    } ?: state
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PoruchLog.w("action") { "open artist failed: ${e.asAppError()}" }
                store.update { state -> state.artist?.takeIf { it.id == artistId }?.let { state.copy(artist = it.copy(loading = false)) } ?: state }
                store.failed(e.asAppError())
            }
        }
    }

    fun closeArtist() {
        artistJob?.cancel()
        if (store.value.artist != null) store.update { it.copy(artist = null) }
    }

    private fun placeFrom(placeId: String, cards: List<Event>): Place? =
        cards.firstOrNull { it.placeId == placeId }?.let {
            Place(placeId, it.placeName ?: it.placeLabel, it.city, it.address, it.latitude, it.longitude, cards.size)
        }
}

/** Спершу дублі між продавцями, потім прокат: порядок обов'язковий, див. [EventSeries]. */
internal fun List<Event>.foldedRuns(): List<Event> {
    val byId = associateBy { it.id }
    return EventSeries.fold(DuplicateEvents.fold(map { it.asIndexEntry() })).mapNotNull { entry ->
        byId[entry.id]?.copy(sessions = entry.sessions)
    }
}

internal fun radarCity(state: AppState): String? =
    state.city.name.takeIf { name -> !state.city.custom && HomeLocation.covered.any { it.city == name } }
