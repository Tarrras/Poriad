package app.poruch.shared

import app.poruch.domain.DigestAngle
import app.poruch.domain.DigestBell
import app.poruch.domain.DigestCollection
import app.poruch.domain.DigestPeriod
import app.poruch.domain.DigestReason
import app.poruch.domain.DigestRules
import app.poruch.domain.DigestSet
import app.poruch.domain.DigestWords
import app.poruch.domain.Event
import app.poruch.domain.EventCategory
import app.poruch.domain.HomeLocation
import app.poruch.domain.PoruchAnalytics
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.daysUntil
import kotlinx.datetime.toLocalDateTime

/** Жанр набору й скільки в ньому подій: смуга під шапкою й на квитку вгорі «Афіші». */
data class GenreShare(val category: EventCategory, val count: Int)

/** Рядок «Підбірки». [at] і [more] — мс сеансів ([app.poruch.domain.CollectionEntry]): застосунки пишуть їх своїми словами. */
data class CollectionRow(val event: Event, val at: Long, val more: List<Long>)

/** Плитка стрічки днів: [start] — початок дня в мс, [offset] — днів від сьогодні, [count] 0 — рисочка. */
data class CollectionDayTab(val start: Long, val offset: Int, val count: Int)

/**
 * Квиток підбірки вгорі «Афіші»: [from]–[to] — вікно в мс, [mix] — жанри від найбільшого. [first] — найближча, кремова.
 */
data class CollectionTicket(
    val period: DigestPeriod, val from: Long, val to: Long, val count: Int, val personal: Boolean,
    val mix: List<GenreShare>, val first: Boolean
)

/**
 * Екран «Підбірка» (docs/digest-screen.md). [ready] — індекс головної прийшов; до того число було б нулем.
 * [where] — «в Одесі», null для міста поза [HomeLocation.covered]. [later] — частина набору вже минула.
 * [rows] — вибраний день до першої картки, що ще їде; [saved] — скільки з набору збережено.
 * [angle] і [genre] — з пуша сервера: шапка каже те саме, що й він. [dated] — набір без стрічки днів, рядки самі кажуть день.
 * [bells] — коли йдуть пуші; порожньо — вимкнено. Дозвіл системи знає екран.
 */
data class CollectionScreenState(
    val period: DigestPeriod = DigestPeriod.WEEKEND,
    val words: DigestWords = period.words,
    val ready: Boolean = false,
    val where: String? = null,
    val count: Int = 0,
    val personal: Boolean = false,
    val later: Boolean = false,
    val mix: List<GenreShare> = emptyList(),
    val lead: CollectionRow? = null,
    val reasons: List<DigestReason> = emptyList(),
    val followName: String? = null,
    val days: List<CollectionDayTab> = emptyList(),
    val compact: Boolean = false,
    val day: CollectionDayTab? = null,
    val rows: List<CollectionRow> = emptyList(),
    val city: Int = 0,
    val savedIds: List<String> = emptyList(),
    val saved: Int = 0,
    val bells: List<DigestBell> = emptyList(),
    val angle: DigestAngle? = null,
    val genre: EventCategory? = null,
    val dated: Boolean = false,
    internal val missing: List<String> = emptyList()
) {
    fun isSaved(id: String): Boolean = id in savedIds

    /** «Музика в Києві», але «Спорт у Києві»: як у тексті пуша (`digestText` у функції `push`). */
    fun placed(name: String): String {
        val place = where ?: return name
        val harsh = place.startsWith("в ") && place[2].lowercaseChar() !in VOWELS && name.last().lowercaseChar() !in VOWELS
        return if (harsh) "$name у${place.drop(1)}" else "$name $place"
    }

    private companion object { const val VOWELS = "аеєиіїоуюя" }
}

/** [from] — звідки відкрили, для `collection_view`: `push` чи `home`. [digest] — id набору з пуша сервера. */
class CollectionPresenter(
    private val app: PoruchApp,
    val period: DigestPeriod,
    private val from: String,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    compute: CoroutineDispatcher = Dispatchers.Default,
    private val clock: Clock = Clock.System,
    private val digest: String? = null
) {
    constructor(app: PoruchApp, period: DigestPeriod, from: String, digest: String?) :
        this(app, period, from, CoroutineScope(SupervisorJob() + Dispatchers.Main), digest = digest)

    private val picked = MutableStateFlow<Long?>(null)
    /** Перший — чи набір уже питали: доти число було б не те, що в пуші. */
    private val set = MutableStateFlow(Pair<Boolean, DigestSet?>(digest == null, null))
    private val minutes = flow { while (true) { emit(Unit); delay(MINUTE_MS) } }

    val state: StateFlow<CollectionScreenState> = combine(
        app.state.distinctUntilChanged { old, new ->
            old.home === new.home && old.cards === new.cards && old.cardsMissing === new.cardsMissing &&
                old.library === new.library && old.taste === new.taste && old.zones == new.zones && old.city === new.city &&
                old.digestBells == new.digestBells
        },
        picked, minutes, set
    ) { shared, day, _, (asked, set) ->
        derive(shared, day, clock.now(), TimeZone.currentSystemDefault(), set).let { if (asked) it else it.copy(ready = false) }
    }
        .flowOn(compute)
        .stateIn(scope, SharingStarted.Eagerly, CollectionScreenState(period))

    init {
        if (digest != null) scope.launch { set.value = true to app.digestSet(digest) }
        scope.launch {
            val shown = state.first { it.ready }
            PoruchAnalytics.track("collection_view", "kind" to period.key, "from" to from, "count" to shown.count, "personal" to shown.personal, "angle" to shown.angle?.key)
        }
        scope.launch { state.map { it.missing }.distinctUntilChanged().collect { if (it.isNotEmpty()) app.fetchCards(it) } }
    }

    fun selectDay(start: Long) {
        picked.value = start
    }

    fun toggleSaved(id: String) = app.toggleSaved(id, FROM)

    fun openEvent(id: String) = app.selectEvent(id, FROM)

    fun showCity() = state.value.let { app.collectionMore(it.period, it.words) }

    fun observe(onChange: (CollectionScreenState) -> Unit): Subscription {
        val job = scope.launch { state.collect { onChange(it) } }
        return Subscription { job.cancel() }
    }

    fun close() = scope.cancel()

    internal fun derive(shared: AppState, picked: Long?, now: Instant, zone: TimeZone, digest: DigestSet? = null): CollectionScreenState {
        val set = if (digest == null) DigestRules.collection(period, shared.home.index, now, zone, shared.feltTaste(), shared.digestFollowed(), shared::isNear)
            else DigestRules.picked(digest, shared.home.index, now, zone, shared.feltTaste(), shared.digestFollowed(), shared::isNear)
        val dated = set.set != null && set.days.isEmpty()
        val today = now.toLocalDateTime(zone).date
        val tabs = set.days.map { CollectionDayTab(it.date.atStartOfDayIn(zone).toEpochMilliseconds(), today.daysUntil(it.date), it.entries.size) }
        val day = tabs.firstOrNull { it.start == picked && it.count > 0 } ?: tabs.firstOrNull { it.count > 0 }
        // Без стрічки днів головна вже стоїть угорі: у списку під нею вона була б двічі.
        val entries = if (tabs.size > 1) set.days.getOrNull(tabs.indexOf(day))?.entries.orEmpty() else set.entries - setOfNotNull(set.lead)
        val rows = entries.asSequence().filterNot { it.entry.id in shared.cardsMissing }
            .map { entry -> shared.cards[entry.entry.id]?.let { CollectionRow(it, entry.at.toEpochMilliseconds(), entry.more.map { at -> at.toEpochMilliseconds() }) } }
            .takeWhile { it != null }.filterNotNull().toList()
        val lead = set.lead?.let { entry ->
            shared.cards[entry.entry.id]?.let { CollectionRow(it, entry.at.toEpochMilliseconds(), entry.more.map { at -> at.toEpochMilliseconds() }) }
        }
        val ids = set.entries.mapTo(HashSet()) { it.entry.id }
        return CollectionScreenState(
            period = set.period,
            words = set.words,
            ready = shared.home.loaded,
            where = HomeLocation.where(shared.city.name),
            count = set.count,
            personal = set.personal,
            later = set.later,
            mix = if (set.set?.genre == null) set.shares() else emptyList(),
            lead = lead,
            reasons = set.reasons,
            followName = set.followName,
            days = tabs,
            compact = set.compact,
            day = day.takeIf { entries.isNotEmpty() },
            rows = rows,
            city = set.city,
            savedIds = shared.library.savedIds,
            saved = shared.library.savedIds.count { it in ids },
            bells = shared.digestBells,
            angle = set.set?.angle,
            genre = set.set?.genre,
            dated = dated,
            missing = (listOfNotNull(set.lead?.entry) + entries.map { it.entry }).map { it.id }
                .filter { it !in shared.cards && it !in shared.cardsMissing }.distinct()
        )
    }

    private companion object {
        const val FROM = "collection"
        const val MINUTE_MS = 60_000L
    }
}

internal fun DigestCollection.shares() = mix.map { (category, count) -> GenreShare(category, count) }
