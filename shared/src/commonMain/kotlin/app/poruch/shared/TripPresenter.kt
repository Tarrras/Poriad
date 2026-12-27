package app.poruch.shared

import app.poruch.domain.*
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Кнопка перемикача «Назад»: [label] — яке слово на ній. */
data class TripBackOption(val kind: TripBackKind, val label: TripBackWhen)

/**
 * Екран поїздки. [trip] null без [loading] і [offline] — поїздка не складається. [options] — перемикач, коли їх два;
 * [backWhen] і [outWhen] — слова про потяги. [trainsFare] null — «ціну покаже УЗ», [total] null — якоїсь ціни нема.
 * [overnight] — з ночівлею. [outMinutes], [cityMinutes], [backMinutes] — дорога туди, час у місті до події, дорога назад.
 * [backSleeps] — «спиш у вагоні». [saturday] — субота вихідних. [outSaleFrom], [backSaleFrom] — продаж цього потяга ще не
 * відкрито. [broken] — стан збереженої, про який сказати першим рядком; [movedTo] — новий час перенесеної події, коли його
 * щойно сказав сервер. [remindsAt] — коли збережена нагадає.
 */
data class TripScreenState(
    val trip: Trip? = null,
    val back: TripBack? = null,
    val backWhen: TripBackWhen? = null,
    val outWhen: TripOutWhen? = null,
    val options: List<TripBackOption> = emptyList(),
    val saturday: String? = null,
    val trainsFare: Int? = null,
    val total: Int? = null,
    val overnight: Boolean = false,
    val outMinutes: Int = 0,
    val cityMinutes: Int = 0,
    val backMinutes: Int = 0,
    val backSleeps: Boolean = false,
    val saved: SavedTrip? = null,
    val broken: TripState? = null,
    val movedTo: String? = null,
    val remindsAt: Long? = null,
    val outSaleFrom: String? = null,
    val backSaleFrom: String? = null,
    val loading: Boolean = true,
    val offline: Boolean = false
) {
    /**
     * Чи є ще що купувати, рахувати й шукати: квиток на подію, сума, «Знайти на УЗ». Ні — лише коли події не буде. Зниклий
     * потяг посилання не прибирає: воно відкриває всі потяги того дня, і саме там шукати інший.
     */
    val canBuy: Boolean get() = broken != TripState.CANCELLED && broken != TripState.POSTPONED

    companion object { val Empty = TripScreenState() }
}

/**
 * Поїздка з [home] на подію [eventId]. Збережена чи з дошки показується одразу. Свіжу дошку щойно показав лише список
 * ([source] `list`): решта входів питає сервер, а копія тим часом на екрані й лишається, коли відповіді нема.
 */
class TripPresenter(
    private val app: PoruchApp,
    private val home: String,
    private val eventId: String,
    private val source: String,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    compute: CoroutineDispatcher = Dispatchers.Default,
    private val clock: Clock = Clock.System
) {
    constructor(app: PoruchApp, home: String, eventId: String, source: String) :
        this(app, home, eventId, source, CoroutineScope(SupervisorJob() + Dispatchers.Main))

    /** [trip] — з дошки чи з відповіді сервера; [answered] — сервер сказав своє, тож стара копія вже не запас. */
    private data class Found(
        val trip: Trip?, val loading: Boolean = false, val offline: Boolean = false, val answered: Boolean = false
    )

    private val found = MutableStateFlow(Found(onBoard()))
    private val picked = MutableStateFlow<TripBackKind?>(null)
    private var job: Job? = null

    val state: StateFlow<TripScreenState> = combine(
        app.state.map { it.trips.saved to it.remindersEnabled }.distinctUntilChanged(), found, picked
    ) { (saved, reminders), found, picked -> derive(mine(saved, found.trip), reminders, found, picked) }
        .flowOn(compute)
        .stateIn(scope, SharingStarted.Eagerly, TripScreenState.Empty)

    init {
        PoruchLog.i("trips") { "trip opened from $source" }
        if (stale()) load()
        val restores = app.networkRestores.value
        scope.launch {
            app.networkRestores.filter { it != restores }.collect { if (stale()) load() }
        }
        scope.launch {
            val shown = state.first { it.trip != null }
            PoruchAnalytics.track("trip_open", "city" to shown.trip?.city?.city, "day" to !shown.overnight, "source" to source)
        }
    }

    fun pickBack(kind: TripBackKind) {
        picked.value = kind
        // Збережена поїздка тримає обраний потяг: за ним нагадування й звірка.
        saved()?.let { app.saveTrip(it.trip, kind) }
    }

    /** «Спробувати ще»: сервер міг відмовити й тоді, коли мережа є. */
    fun retry() = load()

    fun save() {
        val trip = saved()?.trip ?: found.value.trip ?: return
        val kind = picked.value ?: saved()?.back ?: trip.backs.defaultBack()?.kind ?: return
        app.saveTrip(trip, kind)
    }

    fun remove() {
        val saved = saved() ?: return
        picked.value = saved.back
        // Справна копія лишається на екрані, доки сервер не відповів; поламану не пропонуємо знову.
        val current = found.value
        if (current.trip == null && !current.answered && saved.broken == null) found.value = current.copy(trip = saved.trip)
        app.removeTrip(saved.trip.event.id)
        if (found.value.trip == null && !found.value.answered) load()
    }

    fun observe(onChange: (TripScreenState) -> Unit): Subscription {
        val job = scope.launch { state.collect { onChange(it) } }
        return Subscription { job.cancel() }
    }

    fun close() = scope.cancel()

    private fun load() {
        job?.cancel()
        found.value = found.value.copy(loading = true, offline = false)
        job = scope.launch {
            try {
                val fresh = app.tripFor(home, eventId)
                found.value = Found(fresh, answered = true)
                if (fresh != null) app.refreshSavedTrip(fresh)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = e.asAppError()
                PoruchLog.w("trips") { "trip not loaded: $error" }
                found.value = found.value.copy(loading = false, offline = error != AppError.Rejected)
            }
        }
    }

    /** Збережена на цю подію саме з цього міста; злиту подію сервер віддає під іншим id. */
    private fun mine(all: List<SavedTrip>, trip: Trip?) = all.firstOrNull {
        it.trip.home.city == home && (it.trip.event.id == eventId || it.trip.event.id == trip?.event?.id)
    }

    private fun stale() = source != "list" || saved() != null || found.value.trip == null

    private fun saved() = mine(app.state.value.trips.saved, found.value.trip)

    private fun onBoard(): Trip? = app.state.value.trips.board?.takeIf { it.home.city == home }?.weekends
        ?.firstNotNullOfOrNull { weekend -> weekend.trips.firstOrNull { it.event.id == eventId } }

    private fun derive(saved: SavedTrip?, reminders: Boolean, found: Found, picked: TripBackKind?): TripScreenState {
        val trip = saved?.trip ?: found.trip
            ?: return TripScreenState(loading = found.loading, offline = found.offline)
        val kind = picked ?: saved?.back
        val back = trip.backs.firstOrNull { it.kind == kind } ?: trip.backs.defaultBack()
        val now = clock.now()
        return TripScreenState(
            trip = trip,
            back = back,
            backWhen = back?.let(TripRules::backWhen),
            outWhen = TripRules.outWhen(trip.out),
            options = if (trip.backs.size > 1) trip.backs.map { TripBackOption(it.kind, TripRules.backWhen(it)) } else emptyList(),
            saturday = TripRules.saturday(trip.event.startsAt),
            trainsFare = back?.let { TripRules.trainsFare(trip, it) },
            total = back?.let { TripRules.total(trip, it) },
            overnight = back?.sameDay == false,
            outMinutes = minutesBetween(trip.out.departsAt, trip.out.arrivesAt),
            cityMinutes = minutesBetween(trip.out.arrivesAt, trip.event.startsAt),
            backMinutes = back?.let { minutesBetween(it.run.departsAt, it.run.arrivesAt) } ?: 0,
            backSleeps = back != null && TripRules.nightRide(back.run),
            saved = saved,
            broken = saved?.broken,
            movedTo = found.trip?.takeIf { found.answered && saved?.broken == TripState.MOVED && it.city.city == trip.city.city }
                ?.event?.startsAt?.takeIf { it != trip.event.startsAt },
            remindsAt = saved?.let { ReminderRules.tripEve(it, reminders, now) },
            outSaleFrom = TripRules.saleFrom(trip.out, now),
            backSaleFrom = back?.let { TripRules.saleFrom(it.run, now) },
            loading = false
        ).run { if (canBuy) this else copy(outSaleFrom = null, backSaleFrom = null) }
    }
}
