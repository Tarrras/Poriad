package app.poruch.shared

import app.poruch.domain.*
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal class TripUseCases(
    private val repository: TripRepository?,
    private val tripStore: TripStore?,
    private val store: AppStore,
    private val events: EventUseCases,
    private val now: () -> Instant = { Clock.System.now() }
) {
    private data class Key(val home: String?, val interests: List<String>)

    private var chosen = tripStore?.tripHome()
    /** Місто, яке сервер не визнав серед своїх (`INVALID_CITY`). */
    private var rejected: String? = null
    /** Дошку вже просили показати: до того місто й інтереси міняються без запитів. */
    private var wanted = false
    private var running: Pair<Key, Job>? = null
    private var loaded: Pair<Key, Instant>? = null
    private var checkJob: Job? = null
    private var checkedAt: Instant? = null
    /** Замінені чи прибрані з поламаним станом: повторне збереження тих самих потягів не стає «все гаразд». */
    private val broken = mutableListOf<SavedTrip>()

    fun start() {
        val saved = TripRules.live(tripStore?.savedTrips().orEmpty(), now()).map { it.onItsColumn() }
        store.update { it.copy(trips = TripsState(home = home(it), saved = saved)) }
        store.scope.launch {
            store.state.map { home(it) to interests(it) }.distinctUntilChanged().collect { (home, _) ->
                store.update { it.copy(trips = it.trips.copy(home = home)) }
                if (wanted) sync(force = false)
            }
        }
        check(force = true)
    }

    fun load(force: Boolean) {
        wanted = true
        sync(force)
    }

    /** Жест оновлення: дошку перечитуємо, лише якщо її вже хтось просив. */
    fun reload() {
        if (wanted) sync(force = true)
    }

    fun setHome(city: String) {
        chosen = city
        rejected = null
        tripStore?.saveTripHome(city)
        store.update { it.copy(trips = it.trips.copy(home = home(it))) }
        load(force = false)
    }

    fun resumed() {
        dropPast()
        check(force = false)
        if (wanted) sync(force = false)
    }

    fun networkRestored() {
        check(force = true)
        if (wanted && store.value.trips.failed) sync(force = true)
    }

    fun save(trip: Trip, back: TripBackKind) {
        val id = trip.event.id
        val all = store.value.trips.saved
        val old = all.firstOrNull { it.trip.event.id == id }
        val wish = SavedTrip(trip, back, "").onItsColumn()
        old?.let(::remember)
        // Інші потяги, час події чи місто виїзду — це вже нова поїздка: і стан, і час збереження свої.
        val before = (listOfNotNull(old) + broken.asReversed()).filter { TripRules.sameWayThere(it.trip, trip) }
        val train = before.firstOrNull { TripRules.sameBack(it, trip)?.kind == wish.back }
        val known = train ?: before.firstOrNull()
        val state = when {
            known == null -> TripState.OK
            train != null || known.state in STAYS -> known.state
            else -> TripState.UNKNOWN
        }
        write(all.filterNot { it.trip.event.id == id } + wish.copy(savedAt = before.firstOrNull()?.savedAt ?: now().toString(), state = state))
        if (known != null && (train == null || state != TripState.OK)) check(force = true)
        if (old == null) {
            PoruchAnalytics.track("trip_save")
            // Про дозвіл на сповіщення платформа питає після закладки; є вона вже — питаємо самі, бо поїздка обіцяє нагадати.
            if (!store.value.isSaved(id)) events.toggleSaved(id, "trip") else events.saveMade()
        }
    }

    /** Закладка на подію лишається. */
    fun remove(eventId: String) {
        val all = store.value.trips.saved
        all.firstOrNull { it.trip.event.id == eventId }?.let(::remember)
        write(all.filterNot { it.trip.event.id == eventId })
    }

    /** Свіжа відповідь із тими самими потягами тихо замінює копію: ціни, дні продажу, запасні, місце. */
    fun refresh(fresh: Trip) {
        val all = store.value.trips.saved
        val next = all.map { item -> TripRules.sameBack(item, fresh)?.let { item.copy(trip = fresh, back = it.kind) } ?: item }
        if (next != all) write(next)
    }

    /** Пам'ять про поламаний потяг; свіжіший запис про той самий потяг її заміняє. */
    private fun remember(item: SavedTrip) {
        broken.removeAll { it.trip.event.id == item.trip.event.id && TripRules.sameBack(it, item.trip)?.kind == item.back }
        if (item.broken != null) broken += item
    }

    /** Колонка, якої в поїздки нема, заглушила б кожну звірку. */
    private fun SavedTrip.onItsColumn() = copy(back = chosenBack?.kind ?: back)

    fun link(url: String, what: String): String? = TripRules.link(url)?.also { PoruchAnalytics.track("trip_buy", "what" to what) }

    suspend fun trip(home: String, eventId: String): Trip? = repository?.trip(home, eventId)

    private fun home(state: AppState): String? {
        // `city.custom` описує область мапи, а не дім: назва міста афіші лишається.
        val city = chosen ?: state.city.name
        val known = state.trips.cities
        // Коли список міст є, віримо йому: одна дивна відмова сервера не забуває місто.
        return city.takeIf { if (known.isEmpty()) it != rejected else known.any { c -> c.city == it } }
    }

    private fun interests(state: AppState) = state.interests.filter { it != EventCategory.UNKNOWN }.map { it.key }.sorted()

    private fun sync(force: Boolean) {
        val repository = repository ?: return
        val state = store.value
        val key = Key(home(state), interests(state))
        if (state.trips.board != null && state.trips.board.home.city != key.home) {
            loaded = null
            store.update { it.copy(trips = it.trips.copy(board = null)) }
        }
        if (!force) {
            if (running?.let { it.first == key && it.second.isActive } == true) return
            val last = loaded
            if (running?.second?.isActive != true && last?.first == key && now() - last.second <= BOARD_FRESH) return
        }
        // Дім невідомий, а список міст уже є: питати нема чого.
        if (key.home == null && state.trips.cities.isNotEmpty()) {
            running?.second?.cancel()
            running = null
            return store.update { it.copy(trips = it.trips.copy(loading = false, failed = false)) }
        }
        store.update { it.copy(trips = it.trips.copy(loading = true, failed = false)) }
        running?.second?.cancel()
        running = key to store.scope.launch { fetch(repository, key) }
    }

    private suspend fun fetch(repository: TripRepository, key: Key) {
        try {
            var home = key.home
            var board: TripBoard? = null
            if (home != null) try {
                board = repository.trips(home, key.interests)
            } catch (e: AppFailure) {
                // Відмова про місто, яке ми знаємо, — звичайний збій, а не «звідки їдемо».
                if (e.error != AppError.Rejected || store.value.trips.cities.any { it.city == home }) throw e
                rejected = home
                home = null
            }
            // Щоб було з чого обрати дім, потрібен список міст: беремо його з дошки першого з міст афіші.
            val cities = if (home != null) board?.cities else repository.trips(HomeLocation.Kyiv.city, emptyList())?.cities
            loaded = key.copy(home = home) to now()
            PoruchLog.i("trips") { "board: ${board?.weekends?.sumOf { it.trips.size } ?: "none"} trips" }
            store.update {
                it.copy(trips = it.trips.copy(board = board, home = home, cities = cities ?: it.trips.cities, loading = false, failed = false))
            }
            // Список міст показав, що відмова була помилковою: місто своє, питаємо ще раз.
            if (home == null && home(store.value) != null) {
                store.update { it.copy(trips = it.trips.copy(home = home(it))) }
                sync(force = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val error = e.asAppError()
            PoruchLog.w("trips") { "board not loaded: $error" }
            store.update { it.copy(trips = it.trips.copy(loading = false, failed = true)) }
        }
    }

    private fun check(force: Boolean) {
        val repository = repository ?: return
        val asked = store.value.trips.saved
        if (asked.isEmpty()) return
        if (!force) {
            if (checkJob?.isActive == true) return
            checkedAt?.let { if (now() - it < DiscoveryRules.RESUME_FRESH_MS.milliseconds) return }
        }
        checkJob?.cancel()
        checkJob = store.scope.launch {
            try {
                val states = repository.check(asked)
                checkedAt = now()
                val saved = store.value.trips.saved
                val next = saved.map { item ->
                    val state = states[item.trip.event.id]
                    // Відповідь — про той потяг назад, про який питали.
                    val chosen = item.trip.copy(backs = listOfNotNull(item.chosenBack))
                    val same = asked.any { TripRules.sameTrains(it, chosen) }
                    // «Не в продажу» повертає нагадування, а про зниклий потяг сервер із застарілим розкладом уже мовчить.
                    val gone = state == TripState.OFF_SALE && (item.state == TripState.OUT_GONE || item.state == TripState.BACK_GONE)
                    if (state == null || state == TripState.UNKNOWN || gone || !same) item else item.copy(state = state)
                }
                if (next != saved) write(next)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PoruchLog.w("trips") { "check failed: ${e.asAppError()}" }
            }
        }
    }

    private fun dropPast() {
        val saved = store.value.trips.saved
        val live = TripRules.live(saved, now())
        if (live.size != saved.size) write(live)
    }

    private fun write(trips: List<SavedTrip>) {
        val sorted = trips.sortedBy { it.trip.out.departsAt }
        tripStore?.saveTrips(sorted)
        store.update { it.copy(trips = it.trips.copy(saved = sorted)) }
    }

    private companion object {
        val BOARD_FRESH = 1.hours
        val STAYS = setOf(TripState.CANCELLED, TripState.POSTPONED, TripState.OFF_SALE, TripState.MOVED, TripState.OUT_GONE)
    }
}
