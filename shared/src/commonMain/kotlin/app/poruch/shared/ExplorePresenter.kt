package app.poruch.shared

import app.poruch.domain.ArtistHit
import app.poruch.domain.CatchWindow
import app.poruch.domain.CityResult
import app.poruch.domain.DiscoveryRules
import app.poruch.domain.District
import app.poruch.domain.DistrictHit
import app.poruch.domain.Event
import app.poruch.domain.EventCategory
import app.poruch.domain.EventIndexEntry
import app.poruch.domain.FollowKind
import app.poruch.domain.Place
import app.poruch.domain.PlaceCard
import app.poruch.domain.PoruchAnalytics
import app.poruch.domain.PoruchLog
import app.poruch.domain.asIndexEntry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

private data class ExploreLocal(
    val stackIds: List<String> = emptyList(),
    /** Стос — це місце, а не список: знятий фільтр повертає всі події цих точок, яких під час тапу у видачі не було. */
    val stackPoints: Set<Pair<Double, Double>> = emptySet(),
    val focusToken: Int = 0,
    val near: NearPoint? = null,
    val catchFrom: Instant? = null,
    val placesOnMap: Boolean = true
)

private data class NearPoint(val latitude: Double, val longitude: Double, val accuracy: Double) {
    val withinKm get() = ceil(accuracy / 1000).toInt().coerceAtLeast(1)
}

data class ExploreScreenState(
    val mapEvents: List<EventIndexEntry> = emptyList(),
    val listEntries: List<EventIndexEntry> = emptyList(),
    val deckEvents: List<Event> = emptyList(),
    val totalFound: Int = 0,
    val selectedId: String? = null,
    val focused: Event? = null,
    val savedIds: List<String> = emptyList(),
    val waitlistedIds: List<String> = emptyList(),
    val cityName: String = "",
    val cityLatitude: Double = 0.0,
    val cityLongitude: Double = 0.0,
    val cities: List<CityResult> = emptyList(),
    val searchText: String = "",
    val places: List<Place> = emptyList(),
    val artists: List<ArtistHit> = emptyList(),
    val districts: List<DistrictHit> = emptyList(),
    val cityDistricts: List<DistrictHit> = emptyList(),
    val cityLocalities: List<DistrictHit> = emptyList(),
    val district: District? = null,
    val category: EventCategory? = null,
    val dateFilter: DateFilter = DateFilter.ANY,
    val onlyAvailable: Boolean = false,
    val loading: Boolean = false,
    val offline: Boolean = false,
    val outage: Boolean = false,
    val customArea: Boolean = false,
    val signedIn: Boolean = false,
    val stackIds: List<String> = emptyList(),
    val stackFocused: Boolean = false,
    val stackPlace: PlaceRef? = null,
    val stackFollowing: Boolean = false,
    val indexVersion: Int = 0,
    val arrivals: Int = 0,
    val queries: Int = 0,
    val focusToken: Int = 0,
    val categoryCounts: Map<EventCategory, Int>? = null,
    val nearMe: Boolean = false,
    val nearLatitude: Double = 0.0,
    val nearLongitude: Double = 0.0,
    /** Геолокація свідомо приблизна (iOS — зменшена точність, Android — COARSE), тож чесно лише «до N км». */
    val nearWithinKm: Int = 1,
    val nearAccuracy: Double = 0.0,
    /** «Встигнути з»: лише з «Сьогодні» гасить те, що закінчиться раніше. Null — від зараз. */
    val catchFrom: Instant? = null,
    /** Межі доріжки «Встигнути з» на час останньої згортки. Null — не «Сьогодні» або сьогодні вже пізно: доріжки нема. */
    val catchWindow: CatchWindow? = null,
    /** У місті є місця, куди можна прийти без події: показуємо чип, хай що сховали фільтри. */
    val hasPlaceCards: Boolean = false,
    /** Місця під фільтрами мапи: з «Поруч зі мною» — від найближчого, інакше за назвою. */
    val placeCards: List<PlaceCard> = emptyList(),
    /** Кільця на мапі: без тих, де в тій самій точці вже стоїть мітка події. Відкрита картка — завжди. */
    val rings: List<PlaceCard> = emptyList(),
    val placesOnMap: Boolean = true,
    /** Місця, знайдені текстом: ідуть у групу «Місця» перед [places]. */
    val foundCards: List<PlaceCard> = emptyList(),
    /** Скільки місць запропонувати замість «нічого нема». 0 — події є або місць теж нема. */
    val placesInstead: Int = 0,
    val openCard: OpenCard? = null,
    val cardFocus: Int = 0,
    val cardFollowing: Boolean = false,
    internal val placeGenres: Set<EventCategory> = emptySet()
) {
    val activeFilters: Int get() = listOf(dateFilter != DateFilter.ANY, category != null, onlyAvailable).count { it }
    val hasMoreCards: Boolean get() = deckEvents.size < listEntries.size
    val listCount: Int get() = if (category == null && district == null && !stackFocused) totalFound else listEntries.size

    /** Null — числа нема або подій нема, а місця є: плитка тоді не сіра й без нуля. */
    fun countOf(category: EventCategory): Int? = eventsOf(category)?.takeIf { it > 0 || category !in placeGenres }

    internal fun eventsOf(category: EventCategory): Int? = categoryCounts?.let { it[category] ?: 0 }

    fun kmFromMe(event: Event): Int? = if (event.addressLocked) null else kmTo(event.latitude, event.longitude)

    fun kmTo(card: PlaceCard): Int? = kmTo(card.place.latitude, card.place.longitude)

    private fun kmTo(latitude: Double, longitude: Double): Int? {
        if (!nearMe) return null
        val meters = metersBetween(nearLatitude, nearLongitude, latitude, longitude)
        return if (meters <= maxOf(nearAccuracy, 1000.0)) 0 else (meters / 1000).roundToInt()
    }

    companion object {
        val Empty = ExploreScreenState()
    }
}

class ExplorePresenter(
    private val app: PoruchApp,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    compute: CoroutineDispatcher = Dispatchers.Default
) {
    constructor(app: PoruchApp) : this(app, CoroutineScope(SupervisorJob() + Dispatchers.Main))

    private val local = MutableStateFlow(ExploreLocal())
    private var areaFrom: Pair<List<EventIndexEntry>, District?>? = null
    private var area: List<EventIndexEntry> = emptyList()
    private var visibleFrom: Triple<List<EventIndexEntry>, EventCategory?, Instant?>? = null
    private var visible: List<EventIndexEntry> = emptyList()
    private val districtSearch = DistrictSearch()
    private val cityDistricts = DistrictSearch()
    private var viewport: DoubleArray? = null

    val state: StateFlow<ExploreScreenState> = combine(
        app.state.distinctUntilChanged { old, new -> sameInputs(old, new) }, local
    ) { shared, local -> derive(shared, local) }
        .flowOn(compute)
        .stateIn(scope, SharingStarted.Eagerly, ExploreScreenState.Empty)

    init {
        // Поточне значення приходить першим: презентер міг зʼявитись уже після тапу.
        scope.launch {
            app.state.map { it.map.placeFocus }.distinctUntilChanged().collect { focus ->
                val ids = focus?.eventIds ?: return@collect
                showStack(ids)
                local.update { it.copy(focusToken = it.focusToken + 1) }
                app.placeFocusShown()
            }
        }
        scope.launch {
            app.state.map { it.map.arrivals }.distinctUntilChanged().collect { arrivals ->
                if (arrivals > 0) resetStack()
            }
        }
        scope.launch {
            var before: Pair<Triple<DateFilter, EventCategory?, Boolean>, Int>? = null
            app.state.map { Triple(it.map.dateFilter, it.map.category, it.map.onlyAvailable) to it.map.arrivals }
                .distinctUntilChanged().collectLatest { now ->
                    val previous = before
                    before = now
                    if (previous == null || previous.first == now.first) return@collectLatest
                    if (previous.second != now.second) return@collectLatest
                    app.state.first { it.map.answered == it.map.queries }
                    if (local.value.stackPoints.isEmpty()) revealNearest()
                }
        }
        scope.launch {
            app.state.map { it.map.district }.distinctUntilChanged().drop(1).collect { if (it != null) resetStack() }
        }
        scope.launch {
            state.map { it.district?.id to it.indexVersion }.distinctUntilChanged().collect { (district, _) ->
                if (district != null) loadHead(DiscoveryRules.FIRST_CARDS)
            }
        }
        scope.launch {
            state.map { it.nearMe }.distinctUntilChanged().drop(1).collect { loadHead(DiscoveryRules.FIRST_CARDS) }
        }
    }

    /** Мітка на точці місця відкриває саме місце: виставка тримає її місяцями, і до картки з мапи інакше не дійти. */
    fun showStack(ids: List<String>) {
        val shared = app.state.value
        val under = ids.map { id -> shared.map.index.firstOrNull { id in it.representedIds } }
        val card = if (!local.value.placesOnMap || under.isEmpty()) null else shared.city.placeCards.firstOrNull { card ->
            under.all { it?.located(card.place::isAt) == true }
        }
        if (card != null) {
            resetStack()
            return app.openPlaceCard(card, "pin")
        }
        if (ids.size <= 1) {
            resetStack()
            ids.firstOrNull()?.let { app.selectEvent(it) }
        } else {
            val wanted = ids.toSet()
            val points = app.state.value.map.index.filter { it.id in wanted }.mapNotNullTo(HashSet()) { it.located { latitude, longitude -> latitude to longitude } }
            local.update { it.copy(stackIds = ids, stackPoints = points) }
            app.loadCards(ids)
            app.selectEvent(ids.first())
        }
    }

    fun viewport(south: Double, west: Double, north: Double, east: Double) {
        viewport = doubleArrayOf(south, west, north, east)
    }

    private fun revealNearest() {
        // ponytail: межі всього вікна, разом зі смугою під каруселлю; відступи врахувати, якщо пін під нею лишатиме екран «порожнім».
        val (south, west, north, east) = viewport ?: return
        val shared = app.state.value
        val shown = visibleOf(inDistrict(shared.map.index, shared.map.district), shared.map.category, state.value.catchFrom)
        val onScreen = shown.count { it.located { latitude, longitude -> latitude in south..north && longitude in west..east } == true }
        PoruchLog.d("map") { "filter settled: ${shown.size} shown, $onScreen on screen" }
        if (shown.isEmpty() || onScreen > 0) return
        val latitude = (south + north) / 2
        val longitude = (west + east) / 2
        val nearest = shown.minBy { it.located { lat, lng -> metersBetween(latitude, longitude, lat, lng) } ?: Double.MAX_VALUE }
        app.selectEvent(nearest.id)
    }

    fun nearMe(latitude: Double, longitude: Double, accuracy: Double) {
        val near = NearPoint(latitude, longitude, accuracy.coerceAtLeast(0.0))
        if (local.value.near == null) PoruchAnalytics.track("map_nearest", "on" to true, "located" to true, "within_km" to near.withinKm)
        local.update { it.copy(near = near) }
    }

    fun nearMeUnavailable() = PoruchAnalytics.track("map_nearest", "on" to true, "located" to false)

    fun catchFrom(at: Instant?) = local.update { it.copy(catchFrom = at) }

    /** Межі доріжки «Встигнути з» на цю хвилину. Null — сьогодні вже пізно: доріжки нема. */
    @Deprecated("Межі вже в стані екрана", ReplaceWith("state.value.catchWindow"))
    fun catchWindow(): CatchWindow? = CatchWindow.of(Clock.System.now(), TimeZone.currentSystemDefault())

    /** Хвилини від півночі з доріжки: на найближчому кроці — «зараз», без фільтра. */
    fun catchAt(window: CatchWindow, minutes: Int) = catchFrom(window.at(minutes))

    fun clearNearMe() {
        if (local.value.near == null) return
        PoruchAnalytics.track("map_nearest", "on" to false)
        local.update { it.copy(near = null) }
    }

    fun resetStack() = local.update { it.copy(stackIds = emptyList(), stackPoints = emptySet()) }

    fun clearStack() {
        resetStack()
        app.dismissEvent()
    }

    fun focusEvent(id: String) {
        resetStack()
        app.selectEvent(id)
    }

    fun focusPlace(place: Place) {
        resetStack()
        app.focusPlace(place)
    }

    fun selectDistrict(hit: DistrictHit) = app.selectDistrict(hit, fromHome = false)

    fun pickDistrict(hit: DistrictHit) = app.pickDistrict(hit)

    fun clearDistrict() = app.clearDistrict(fromEmpty = false)

    fun showWholeCity() = app.clearDistrict(fromEmpty = true)

    fun toggleCategory(category: EventCategory) {
        val picking = app.state.value.map.category != category
        val shown = state.value
        if (picking && shown.eventsOf(category) == 0 && !shown.stackFocused && shown.district == null && shown.searchText.isBlank()) {
            PoruchAnalytics.track(
                "empty_category", "category" to category.key, "date" to shown.dateFilter.name.lowercase(),
                "people" to shown.onlyAvailable
            )
        }
        app.setCategory(if (picking) category else null)
    }

    fun loadHead(count: Int) {
        val ids = state.value.listEntries.take(count).map { it.id }
        if (ids.isNotEmpty()) app.loadCards(ids)
    }

    fun toggleFollowStack(): Boolean {
        val current = state.value
        val place = current.stackPlace ?: return true
        if (!current.signedIn) return false
        app.setFollowing(FollowKind.PLACE, place.id, place.name, !current.stackFollowing)
        return true
    }

    /** [from]: `map`, `list`, `search`; з мітки події — `pin`, його шле [showStack]. */
    fun openCard(id: String, from: String) {
        app.state.value.city.placeCards.firstOrNull { it.id == id }?.let { app.openPlaceCard(it, from) }
    }

    fun closeCard() = app.closePlaceCard()

    fun showPlaces(on: Boolean) {
        PoruchAnalytics.track("place_layer", "on" to on)
        local.update { it.copy(placesOnMap = on) }
    }

    /** False — гість: екран веде на вхід. */
    fun toggleFollowCard(): Boolean {
        val shared = app.state.value
        val card = shared.map.openCard?.card ?: return true
        if (!shared.signedIn) return false
        app.setFollowing(FollowKind.PLACE, card.id, card.place.name, !shared.isFollowing(FollowKind.PLACE, card.id), from = "place_card")
        return true
    }

    /** [to]: `site`, `call` або `route`. */
    fun cardLink(to: String) {
        val card = app.state.value.map.openCard?.card ?: return
        PoruchAnalytics.track("place_link", "to" to to, "genre" to card.genre.key, "city" to card.place.city)
    }

    fun observe(onChange: (ExploreScreenState) -> Unit): Subscription {
        val job = scope.launch { state.collect { onChange(it) } }
        return Subscription { job.cancel() }
    }

    fun close() = scope.cancel()

    /** Без кінця (старий сервер) подію не гасимо. */
    private fun visibleOf(index: List<EventIndexEntry>, category: EventCategory?, catchFrom: Instant?) =
        if (category == null && catchFrom == null) index
        else index.filter { entry ->
            (category == null || entry.category == category) && (catchFrom == null || entry.endInstant?.let { it > catchFrom } != false)
        }

    /** Лише події з міткою: прихована адреса — у стрічці головної, не на мапі. */
    private fun inDistrict(index: List<EventIndexEntry>, district: District?) =
        if (district == null && index.all { it.latitude != null }) index
        else index.filter { it.located { latitude, longitude -> district?.contains(latitude, longitude) ?: true } == true }

    private fun sameInputs(old: AppState, new: AppState): Boolean =
        // З деталей мапа читає лише саму подію: решта (учасники, чат, безпека) приходить кроками й мапу не чіпає.
        old.map === new.map && old.cards === new.cards && old.detail.event === new.detail.event && old.home.index === new.home.index &&
            old.library === new.library && old.city === new.city && old.session === new.session

    private fun derive(shared: AppState, local: ExploreLocal): ExploreScreenState {
        val index = shared.map.index
        val category = shared.map.category
        val district = shared.map.district
        // Ті самі екземпляри, поки не змінились індекс, район чи категорія: мапа не переписує GeoJSON.
        val inArea = areaFrom
        if (inArea == null || inArea.first !== index || inArea.second != district) {
            area = inDistrict(index, district)
            areaFrom = index to district
        }
        val catchFrom = local.catchFrom?.takeIf { shared.map.dateFilter == DateFilter.TODAY }
        val from = visibleFrom
        if (from == null || from.first !== area || from.second != category || from.third != catchFrom) {
            visible = visibleOf(area, category, catchFrom)
            visibleFrom = Triple(area, category, catchFrom)
        }
        val focused = shared.detail.event
        // Сеанс прокату «вже там» через представника, інакше пін майданчика рахував би прокат двічі.
        val present = focused == null || visible.any { entry -> entry.id == focused.id || entry.sessions.any { it.id == focused.id } }
        val mapEvents = if (present) visible else visible + focused.asIndexEntry()
        val stackFocused = local.stackPoints.isNotEmpty()
        val stack = if (stackFocused) visible.filter { it.located { latitude, longitude -> (latitude to longitude) in local.stackPoints } == true } else emptyList()
        val near = local.near
        val shown = if (stackFocused) stack else mapEvents
        // У межах похибки — порядок «для вас» (сортування стабільне), далі — від найближчої.
        val listEntries = if (near == null) shown else shown.sortedBy {
            it.located { latitude, longitude -> maxOf(metersBetween(near.latitude, near.longitude, latitude, longitude), near.accuracy) }
                ?: Double.MAX_VALUE
        }
        val settled = !shared.map.loading && !shared.map.offline && !shared.map.outage && shared.map.answered == shared.map.queries
        val counted = if (stackFocused) area.filter { it.located { latitude, longitude -> (latitude to longitude) in local.stackPoints } == true } else area
        val cards = shared.cards
        val deckEvents = listEntries.mapNotNull { entry -> cards[entry.id] ?: focused?.takeIf { it.id == entry.id } }
        val stackPlace = if (stackFocused) shared.placeOfStack(local.stackIds) else null
        // «З ким» — фільтр про людей, у закладу їх нема. Дату не чіпаємо: графік у нас текстом.
        val inFilters = if (shared.map.onlyAvailable) emptyList() else shared.city.placeCards.filter {
            (district == null || district.contains(it.place.latitude, it.place.longitude)) && it.matches(shared.map.searchText)
        }
        val ofGenre = inFilters.filter { category == null || it.genre == category }
        val placeCards = if (near == null) ofGenre else ofGenre.sortedBy {
            maxOf(metersBetween(near.latitude, near.longitude, it.place.latitude, it.place.longitude), near.accuracy)
        }
        val openCard = shared.map.openCard
        val rings = placeCards.filter { card ->
            card.id != openCard?.card?.id && local.placesOnMap && mapEvents.none { it.located(card.place::isAt) == true }
        } + listOfNotNull(openCard?.card)
        val foundCards = if (stackFocused || shared.map.searchText.isBlank()) emptyList() else placeCards
        val cityHits = cityDistricts.all(shared.city.districts, shared.home.index)
        return ExploreScreenState(
            mapEvents = mapEvents,
            listEntries = listEntries,
            deckEvents = deckEvents,
            totalFound = shared.map.totalFound,
            selectedId = focused?.id,
            focused = focused,
            savedIds = shared.library.savedIds,
            waitlistedIds = shared.library.waitlistedIds,
            cityName = shared.city.name,
            cityLatitude = shared.city.latitude,
            cityLongitude = shared.city.longitude,
            cities = shared.city.suggestions,
            searchText = shared.map.searchText,
            places = if (stackFocused) emptyList() else shared.map.places.filter { place -> foundCards.none { it.id == place.id } }
                .map { it.countedIn(shared.home.index) },
            artists = if (stackFocused) emptyList() else shared.map.artists,
            districts = if (stackFocused) emptyList() else districtSearch.hits(shared.map.searchText, shared.city.districts, shared.home.index),
            cityDistricts = cityHits.filter { !it.district.isLocality },
            cityLocalities = cityHits.filter { it.district.isLocality && it.upcoming > 0 },
            district = district,
            category = category,
            dateFilter = shared.map.dateFilter,
            onlyAvailable = shared.map.onlyAvailable,
            loading = shared.map.loading,
            offline = shared.map.offline,
            outage = shared.map.outage,
            customArea = shared.city.custom,
            signedIn = shared.signedIn,
            stackIds = stack.map { it.id },
            stackFocused = stackFocused,
            stackPlace = stackPlace,
            stackFollowing = stackPlace != null && shared.isFollowing(FollowKind.PLACE, stackPlace.id),
            indexVersion = shared.map.indexVersion,
            arrivals = shared.map.arrivals,
            queries = shared.map.queries,
            focusToken = local.focusToken,
            categoryCounts = if (settled) counted.groupingBy { it.category }.eachCount() else null,
            nearMe = near != null,
            nearLatitude = near?.latitude ?: 0.0,
            nearLongitude = near?.longitude ?: 0.0,
            nearWithinKm = near?.withinKm ?: 1,
            nearAccuracy = near?.accuracy ?: 0.0,
            catchFrom = catchFrom,
            catchWindow = if (shared.map.dateFilter == DateFilter.TODAY) CatchWindow.of(Clock.System.now(), TimeZone.currentSystemDefault()) else null,
            hasPlaceCards = shared.city.placeCards.isNotEmpty(),
            placeCards = placeCards,
            rings = rings,
            placesOnMap = local.placesOnMap,
            foundCards = foundCards,
            placesInstead = if (listEntries.isEmpty() && !stackFocused && !shared.map.loading && !shared.map.offline && !shared.map.outage) placeCards.size else 0,
            openCard = openCard,
            cardFocus = shared.map.cardFocus,
            cardFollowing = openCard != null && shared.isFollowing(FollowKind.PLACE, openCard.card.id),
            placeGenres = if (stackFocused) emptySet() else inFilters.mapTo(HashSet()) { it.genre }
        )
    }
}

internal fun metersBetween(fromLatitude: Double, fromLongitude: Double, toLatitude: Double, toLongitude: Double): Double {
    val squeeze = cos((fromLatitude + toLatitude) / 2 * PI / 180)
    return hypot(toLatitude - fromLatitude, (toLongitude - fromLongitude) * squeeze) * METERS_PER_DEGREE
}

/** Метрів в одному градусі широти: π/180 радіуса Землі. */
private const val METERS_PER_DEGREE = 111_195.0
