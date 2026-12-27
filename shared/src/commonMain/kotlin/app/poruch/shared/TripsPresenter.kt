package app.poruch.shared

import app.poruch.domain.*
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Квиток списку: [back] — слово про потяг назад за замовчуванням, [hours] — дорога туди, «7 год». */
data class TripCard(val trip: Trip, val back: TripBackWhen, val dayTrip: Boolean, val hours: Int)

/**
 * Екран «Куди завгодно». [chips] — суботи вихідних («2026-01-09»), [selected] — котра з них. [dayTripsOnly] null — чипа
 * «Без ночівлі» нема. [city] — обране місто на мапі й у списку. [offer] — вихідні, які запропонувати замість порожніх.
 * [home] і [cities] — з сервера: «з Києва», крапки мапи, список «Звідки їдемо?».
 * Дошки нема, а [loading], [offline] і [needHome] — false: сервер поїздок не вміє, показувати нічого.
 */
data class TripsScreenState(
    val chips: List<String> = emptyList(),
    val selected: Int = 0,
    val dayTripsOnly: Boolean? = null,
    val trips: List<TripCard> = emptyList(),
    val showMap: Boolean = false,
    val offer: Int? = null,
    val needHome: Boolean = false,
    val loading: Boolean = true,
    val offline: Boolean = false,
    val city: String? = null,
    val home: TripCity? = null,
    val cities: List<TripCity> = emptyList()
) {
    companion object { val Empty = TripsScreenState() }
}

/** [source] — звідки прийшли, для `trip_list`; [saturday] — вихідні з пуша. */
class TripsPresenter(
    private val app: PoruchApp,
    source: String,
    saturday: String?,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    compute: CoroutineDispatcher = Dispatchers.Default,
    private val clock: Clock = Clock.System
) {
    constructor(app: PoruchApp, source: String, saturday: String?) :
        this(app, source, saturday, CoroutineScope(SupervisorJob() + Dispatchers.Main))

    private data class Picks(val saturday: String?, val dayTrips: Boolean = false, val city: String? = null)

    private val picks = MutableStateFlow(Picks(saturday))

    val state: StateFlow<TripsScreenState> = combine(app.state.map { it.trips }.distinctUntilChanged(), picks) { trips, picks ->
        derive(trips, picks, clock.now())
    }.flowOn(compute).stateIn(scope, SharingStarted.Eagerly, TripsScreenState.Empty)

    init {
        PoruchAnalytics.track("trip_list", "source" to source)
        app.loadTrips(force = false)
    }

    fun selectWeekend(index: Int) {
        val saturday = state.value.chips.getOrNull(index) ?: return
        picks.value = picks.value.copy(saturday = saturday, city = null)
    }

    fun toggleDayTrips() {
        picks.value = picks.value.copy(dayTrips = !picks.value.dayTrips)
    }

    fun selectCity(city: String) {
        picks.value = picks.value.copy(city = city)
    }

    fun observe(onChange: (TripsScreenState) -> Unit): Subscription {
        val job = scope.launch { state.collect { onChange(it) } }
        return Subscription { job.cancel() }
    }

    fun close() = scope.cancel()

    private fun derive(trips: TripsState, picks: Picks, now: Instant): TripsScreenState {
        val weekends = trips.board?.weekends.orEmpty()
        val selected = weekends.indexOfFirst { it.saturday == picks.saturday }.takeIf { it >= 0 }
            ?: TripRules.defaultWeekend(weekends, now)
        val all = weekends.getOrNull(selected)?.trips.orEmpty().map(::tripCard)
        val dayTripsOnly = if (all.any { it.dayTrip }) picks.dayTrips else null
        val shown = if (dayTripsOnly == true) all.filter { it.dayTrip } else all
        return TripsScreenState(
            chips = weekends.map { it.saturday },
            selected = selected,
            dayTripsOnly = dayTripsOnly,
            trips = shown,
            showMap = shown.size >= MAP_MIN,
            offer = if (all.isEmpty()) TripRules.nextWithTrips(weekends, selected) else null,
            needHome = trips.home == null && trips.cities.isNotEmpty(),
            loading = trips.loading && trips.board == null,
            offline = trips.failed && trips.board == null,
            city = shown.firstOrNull { it.trip.city.city == picks.city }?.trip?.city?.city ?: shown.firstOrNull()?.trip?.city?.city,
            home = trips.cities.firstOrNull { it.city == trips.home },
            cities = trips.cities
        )
    }

    private companion object {
        const val MAP_MIN = 3
    }
}

internal fun tripCard(trip: Trip): TripCard {
    val back = trip.backs.defaultBack()
    return TripCard(
        trip, back?.let(TripRules::backWhen) ?: TripBackWhen.SUNDAY, trip.backs.any { it.sameDay },
        (minutesBetween(trip.out.departsAt, trip.out.arrivesAt) / 60.0).roundToInt()
    )
}

/** «Уночі», якщо є; інакше єдиний, що лишився. */
internal fun List<TripBack>.defaultBack(): TripBack? = firstOrNull { it.kind == TripBackKind.NIGHT } ?: firstOrNull()

internal fun minutesBetween(from: String, to: String): Int =
    runCatching { (Instant.parse(to) - Instant.parse(from)).inWholeMinutes.toInt() }.getOrDefault(0)
