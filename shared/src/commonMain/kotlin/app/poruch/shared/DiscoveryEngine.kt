package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.*
import kotlinx.datetime.*
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds

internal class DiscoveryEngine(
    private val events: EventDiscovery,
    private val geo: GeoSearchRepository,
    private val store: AppStore,
    private val scope: CoroutineScope,
    home: HomeLocation,
    private val compute: CoroutineContext,
    private val cityStore: CityStore?,
    now: () -> kotlin.time.Instant
) {
    private var query = EventQuery(home.south, home.west, home.north, home.east)

    val homeFeed = HomeDiscovery(events, store, scope, compute, home, ::load)

    val placeCards = PlaceCards(events, store, scope, now)

    private val searchJob = LatestJob(scope)
    private val cardsJob = LatestJob(scope)
    private val debounceJob = LatestJob(scope)
    private val cityJob = LatestJob(scope)
    private val placesJob = LatestJob(scope)
    private val districtsJob = LatestJob(scope)

    /** Не [LatestJob]: сеанси для інших id не скасовують попередні, див. [prefetch]. */
    private var sessionsJob: Job? = null
    private var sessionsWanted: Set<String> = emptySet()

    private var freshAt: kotlin.time.Instant? = null

    /** Поточний [searchJob] несе й стрічку головної. */
    private var sharedPending = false

    /** Мапа й головна просять той самий початок видачі одночасно. Скасоване завдання неактивне, тож його id знову вільні. */
    private val inFlight = HashMap<String, Job>()

    var onQueryChanged: () -> Unit = {}

    /**
     * Кожна зміна запиту мапи — сюди: знімає вибір і росте [MapFeed.queries]. Далі — або [refresh], або [answer]:
     * інакше номер запиту лишиться без відповіді, і плитки чекатимуть чисел.
     */
    private fun queryChanged() {
        onQueryChanged()
        store.update { it.copy(map = it.map.copy(queries = it.map.queries + 1)) }
    }

    /** [home] — і головна: поки мапа без фільтрів, головна їде тим самим запитом ([sharedPending]). */
    fun refresh(home: Boolean = true, start: CoroutineStart = CoroutineStart.DEFAULT) {
        // Скасовуємо запит, що ніс і головну: тоді вона мусить поїхати сама.
        val needHome = home || (sharedPending && searchJob.active)
        searchJob.cancel()
        cardsJob.cancel()
        val shared = needHome && mapUnfiltered()
        sharedPending = shared
        if (shared) homeFeed.cancelRefresh() else if (needHome) homeFeed.refresh()
        if (home) homeFeed.search()
        val snapshot = query
        searchPlaces(snapshot)
        loadDistricts()
        placeCards.load()
        // До запуску, а не в ньому: інакше між зміною міста й першим кроком стан казав «видача готова», і стос брав старі картки.
        store.update {
            it.copy(
                map = it.map.copy(loading = true),
                home = if (shared) it.home.copy(loading = true) else it.home
            )
        }
        searchJob.launch(start) {
            PoruchLog.d("discovery") {
                "search ${snapshot.south},${snapshot.west}..${snapshot.north},${snapshot.east} " +
                        "category=${snapshot.category?.key ?: "all"} from=${snapshot.from ?: "now"} " +
                        "text=${if (snapshot.text.isNullOrBlank()) "-" else "yes"} available=${snapshot.available}"
            }
            try {
                val page = events.discover(snapshot, compute) { saved ->
                    // Потяг униз по тій самій видачі: вона вже на екрані.
                    if (store.value.map.run { index.isEmpty() || answered != queries }) publish(saved, failure = null, home = shared, loading = true)
                }
                PoruchLog.i("discovery") { "${page.total} events, ${page.cards.size} cards inline" }
                reportEmptyCity(page.total)
                publish(page, failure = null, home = shared)
                answer(snapshot)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val cached = withContext(compute) { events.cached(snapshot) }
                PoruchLog.e("discovery", e) { "search failed, showing ${cached.index.size} cached events" }
                publish(cached, failure = e.asAppError(), home = shared)
                answer(snapshot)
            }
        }
    }

    /** Лише відповідь на поточний [query] закриває [MapFeed.queries]: запізніла на старий — ні. */
    private fun answer(snapshot: EventQuery) {
        if (snapshot == query) store.update { it.copy(map = it.map.copy(answered = it.map.queries)) }
    }

    private fun searchPlaces(snapshot: EventQuery) {
        placesJob.cancel()
        val text = snapshot.text
        if (text == null) {
            if (store.value.map.places.isNotEmpty() || store.value.map.artists.isNotEmpty()) {
                store.update { it.copy(map = it.map.copy(places = emptyList(), artists = emptyList())) }
            }
            return
        }
        val city = store.value.city.takeIf { !it.custom }?.name
        placesJob.launch {
            launch {
                val found = events.placesOrEmpty(text, snapshot)
                store.update { it.copy(map = it.map.copy(places = found)) }
            }
            launch {
                val found = events.artistsOrEmpty(text, city)
                store.update { it.copy(map = it.map.copy(artists = found)) }
            }
        }
    }

    private fun loadDistricts() {
        val city = store.value.city.name
        if (store.value.city.districtsOf == city || districtsJob.active) return
        districtsJob.launch {
            val found = try {
                events.districts(city)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PoruchLog.w("discovery") { "districts of $city failed: ${e.asAppError()}" }
                return@launch
            }
            store.update {
                if (it.city.name != city) it else it.copy(city = it.city.copy(districts = found, districtsOf = city))
            }
        }
    }

    fun selectDistrict(district: District, from: String, shown: Int) {
        debounceJob.cancel(); placesJob.cancel()
        PoruchLog.i("discovery") { "district ${district.name} from $from" }
        PoruchAnalytics.track(
            "district_select", "city" to district.city, "district" to district.name,
            "kind" to if (district.isLocality) "locality" else "district", "from" to from, "events" to shown
        )
        val reload = query.text != null || store.value.city.custom
        val area = homeFeed.area
        query = query.copy(south = area.south, west = area.west, north = area.north, east = area.east, text = null)
        queryChanged()
        store.update {
            it.copy(
                map = it.map.copy(searchText = "", places = emptyList(), artists = emptyList(), district = district),
                city = it.city.copy(custom = false)
            )
        }
        if (reload) refresh(home = false) else if (!searchJob.active) answer(query)
    }

    fun clearDistrict(via: String) {
        if (store.value.map.district == null) return
        queryChanged()
        dropDistrict(via)
        if (!searchJob.active) answer(query)
    }

    private fun dropDistrict(via: String) {
        val district = store.value.map.district ?: return
        PoruchAnalytics.track("district_clear", "city" to district.city, "via" to via)
        store.update { it.copy(map = it.map.copy(district = null)) }
    }

    fun focusPlace(place: Place) {
        debounceJob.cancel(); placesJob.cancel()
        val version = (store.value.map.placeFocus?.version ?: 0) + 1
        PoruchLog.i("discovery") { "focus place ${place.id.shortId()}" }
        dropDistrict("place")
        store.update {
            it.copy(
                map = it.map.copy(
                    searchText = "",
                    places = emptyList(),
                    artists = emptyList(),
                    placeFocus = PlaceFocus(place, version)
                )
            )
        }
        query = query.copy(text = null)
        if (!query.covers(place)) {
            // Інше місто — перегляд, а не вибір: збережене місто не чіпаємо ([showCity]).
            if (place.city.isNotBlank() && place.city != store.value.city.name) {
                showCity(CityResult(place.city, place.latitude, place.longitude))
                return
            }
            val view = HomeLocation(place.city, place.latitude, place.longitude)
            if (moveTo(view.south, view.west, view.north, view.east)) store.update { it.copy(city = it.city.copy(custom = true)) }
        }
        queryChanged(); refresh(home = false)
    }

    /** Як [focusPlace]: інше місто — перегляд, збережене не чіпаємо. */
    fun showPlaceCard(card: PlaceCard, from: String) {
        val place = card.place
        if (place.city != store.value.city.name) showCity(CityResult(place.city, place.latitude, place.longitude))
        placeCards.open(card, from)
    }

    fun placeFocusShown() {
        if (store.value.map.placeFocus != null) store.update { it.copy(map = it.map.copy(placeFocus = null)) }
    }

    private fun EventQuery.covers(place: Place) =
        place.latitude in south..north && (if (west <= east) place.longitude in west..east else place.longitude >= west || place.longitude <= east)

    /** Пошук, що завис на мертвому з'єднанні, замінюємо: інакше [refreshIfStale] чекав би його тайм-ауту. */
    fun networkRestored() {
        if (searchJob.active || freshAt == null) refresh()
    }

    /** Активний пошук не перезапускаємо: на старті платформа кличе це одразу після першого пошуку. */
    fun refreshIfStale() {
        // Першим: у карток місць власний строк, і свіжа стрічка його не відкладає.
        placeCards.load()
        if (searchJob.active) return
        val fresh = freshAt
        if (fresh != null && Clock.System.now() - fresh < DiscoveryRules.RESUME_FRESH_MS.milliseconds) return
        refresh()
    }

    private fun mapUnfiltered() =
        !store.value.city.custom && query.text == null && !query.available && store.value.map.dateFilter == DateFilter.ANY

    private val emptyCities = mutableSetOf<String>()

    private fun reportEmptyCity(total: Int) {
        if (total > 0 || !mapUnfiltered() || query.category != null) return
        val city = store.value.city.name
        if (emptyCities.add(city)) PoruchAnalytics.track("empty_map", "city" to city)
    }

    /** Картки в дорозі несуть членство попереднього акаунта: скасовуємо разом з [inFlight]. Пошуки скасує наступний [refresh]. */
    fun reset() {
        cardsJob.cancel(); homeFeed.reset(); sessionsJob?.cancel()
        inFlight.values.forEach { it.cancel() }
        inFlight.clear(); sessionsWanted = emptySet()
    }

    /** Збій теж викидає картку: краще перепитати, ніж показати старе членство. */
    fun reloadCard(id: String) {
        scope.launch {
            val fresh = try {
                events.cards(listOf(id)).firstOrNull { it.id == id }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PoruchLog.w("discovery") { "card ${id.shortId()} not reloaded: ${e.asAppError()}" }
                null
            }
            store.update {
                if (fresh == null && id !in it.cards) it
                else it.copy(cards = if (fresh != null) it.cards + (id to fresh) else it.cards - id)
                    .materialized()
            }
        }
    }

    suspend fun awaitSearch() {
        searchJob.join(); homeFeed.await()
    }

    fun materialize(count: Int) {
        if (cardsJob.active) return
        load(store.value.map.index.take(count).map { it.id })?.let(cardsJob::set)
    }

    fun loadCards(ids: List<String>) {
        cardsJob.cancel()
        load(ids)?.let(cardsJob::set)
    }

    /** Без скасування чужих: «Підбірка» довантажує свої картки поруч із мапою. */
    fun fetchCards(ids: List<String>) {
        load(ids)
    }

    /** Запит за тими самими id не скасовуємо: безумовний `cancel()` губив повільну відповідь саме при перемиканні дати. */
    fun prefetch(ids: List<String>) {
        if (sessionsJob?.isActive == true && sessionsWanted.containsAll(ids)) return
        load(ids)?.let {
            sessionsJob = it
            sessionsWanted = ids.toSet()
        }
    }

    private fun load(ids: List<String>): Job? {
        val known = store.value.cards
        val wanted = ids.filterNot { it in known || inFlight[it]?.isActive == true }
        if (wanted.isEmpty()) return null
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val loaded = events.cards(wanted)
                val missing = wanted.toSet() - loaded.mapTo(HashSet()) { it.id }
                store.update { current ->
                    current.copy(
                        cards = current.cards + loaded.associateBy { card -> card.id },
                        cardsMissing = if (missing.isEmpty()) current.cardsMissing else current.cardsMissing + missing
                    ).materialized()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PoruchLog.w("discovery") { "cards for ${wanted.size} ids failed: ${e.asAppError()}" }
            } finally {
                val self = coroutineContext[Job]
                for (id in wanted) if (inFlight[id] === self) inFlight.remove(id)
            }
        }
        for (id in wanted) inFlight[id] = job
        job.start()
        return job
    }

    /**
     * Рахунок поза потоком, потім одне `update`, що читає лише свій аргумент: `store.value`, прочитаний до
     * `withContext`, загубив би паралельну закладку чи відповіді онбордингу.
     */
    /** [loading] — це збережене, поки сервер мовчить: свіжа відповідь ще в дорозі. */
    private suspend fun publish(page: DiscoveryPage, failure: AppError?, home: Boolean, loading: Boolean = false) {
        val offline = failure is AppError.Network
        val ranked = rank(page, store.value.taste, compute)
        val outage = outage(failure, ranked.index)
        if (home && !offline && !loading) homeFeed.awaitFirstCards(ranked, page.cards)
        store.update {
            // Картки старої області викидаємо, крім показаних головною: її видача від фільтрів мапи не залежить.
            val keep = (if (home) it.home.copy(index = ranked.index) else it.home).shownIds()
            it.copy(
                map = it.map.copy(
                    index = ranked.index,
                    suggestedIndex = ranked.suggested,
                    indexVersion = it.map.indexVersion + 1,
                    totalFound = ranked.total,
                    loading = loading,
                    offline = offline,
                    outage = outage,
                    placeFocus = it.map.placeFocus?.let { focus -> if (focus.eventIds == null) focus.resolved(ranked.index) else focus }
                ),
                cards = it.cards.filterKeys { id -> id in keep } + page.cards.associateBy { card -> card.id },
                notice = when {
                    failure != null && !offline && !outage -> AppNotice.Failed(failure)
                    page.truncated -> AppNotice.Told(AppMessage.ZOOM_IN_FOR_MORE)
                    else -> it.notice
                },
                home = if (home) it.home.received(ranked, failure, loading) else it.home
            ).settled(ranked.taste)
        }
        if (loading) return
        sharedPending = false
        // Свіжа лише повна відповідь мережі: після офлайну повернення в застосунок має перепитати.
        freshAt = if (failure != null) null else if (home) Clock.System.now() else freshAt
        // Смак міг переставити порядок: перші картки з відповіді вже не перші.
        materialize(DiscoveryRules.FIRST_CARDS)
        if (home) homeFeed.materialize()
    }

    fun searchArea(south: Double, west: Double, north: Double, east: Double) {
        if (!moveTo(south, west, north, east)) return
        dropDistrict("area")
        store.update { it.copy(city = it.city.copy(custom = true)) }
        queryChanged(); refresh(home = false)
    }

    private fun moveTo(south: Double, west: Double, north: Double, east: Double): Boolean {
        if (listOf(south, west, north, east).any { !it.isFinite() } || south > north) return false
        // SDK мап віддають незагорнуті довготи після переходу через лінію зміни дат.
        fun longitude(value: Double) = ((value + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        val wholeWorld = abs(east - west) >= 360.0
        query = query.copy(
            south = south.coerceIn(-90.0, 90.0), west = if (wholeWorld) -180.0 else longitude(west),
            north = north.coerceIn(-90.0, 90.0), east = if (wholeWorld) 180.0 else longitude(east)
        )
        return true
    }

    fun setSearchText(text: String) {
        val trimmed = text.take(DiscoveryRules.SEARCH_TEXT_LIMIT)
        if (trimmed == store.value.map.searchText) return
        val blank = trimmed.isBlank()
        store.update {
            it.copy(
                map = it.map.copy(
                    searchText = trimmed,
                    loading = true,
                    places = if (blank) emptyList() else it.map.places,
                    artists = if (blank) emptyList() else it.map.artists
                )
            )
        }
        query = query.copy(text = trimmed.trim().takeIf { it.isNotEmpty() })
        debounceJob.cancel(); searchJob.cancel(); placesJob.cancel(); queryChanged()
        debounceJob.launch { delay(DiscoveryRules.SEARCH_DEBOUNCE_MS); refresh(home = false) }
    }

    fun showOnMap(available: Boolean) {
        debounceJob.cancel(); placesJob.cancel()
        val target = homeFeed.area.copy(available = available)
        val current = store.value
        dropDistrict("home")
        val same =
            query == target && current.map.onlyAvailable == available && current.map.category == null &&
                    current.map.dateFilter == DateFilter.ANY && current.map.searchText.isEmpty() && !current.city.custom
        store.update {
            it.copy(
                map = it.map.copy(
                    searchText = "",
                    places = emptyList(),
                    artists = emptyList(),
                    onlyAvailable = available,
                    category = null,
                    dateFilter = DateFilter.ANY,
                    arrivals = it.map.arrivals + 1
                ),
                city = it.city.copy(custom = false)
            )
        }
        query = target
        queryChanged()
        if (!same) refresh(home = false) else if (!searchJob.active) answer(query)
    }

    // Фільтри: спершу [queryChanged], потім сам фільтр. Хто стежить за фільтром, може прокинутись ще всередині
    // `store.update` (Main.immediate на Android) і має вже бачити новий номер запиту, щоб чекати відповіді саме на нього.

    fun setOnlyAvailable(available: Boolean) {
        queryChanged()
        store.update { it.copy(map = it.map.copy(onlyAvailable = available)) }
        query = query.copy(available = available); refresh(home = false)
    }

    /** Категорію сервер не отримує: індекс один на всі екрани, і фільтр на сервері звузив би й головну. */
    fun setCategory(category: EventCategory?) {
        queryChanged()
        store.update { it.copy(map = it.map.copy(category = category)) }
        if (!searchJob.active) answer(query)
    }

    fun setDateFilter(filter: DateFilter) {
        val (start, end) = dateRange(filter)
        queryChanged()
        store.update { it.copy(map = it.map.copy(dateFilter = filter)) }
        query = query.copy(from = start?.toString(), to = end?.toString())
        refresh(home = false)
    }

    fun searchCity(text: String) {
        cityJob.cancel()
        if (text.trim().length < DiscoveryRules.MIN_CITY_QUERY) {
            store.update { it.copy(city = it.city.copy(suggestions = emptyList())) }
            return
        }
        cityJob.launch {
            delay(DiscoveryRules.CITY_DEBOUNCE_MS)
            try {
                val result = geo.search(text)
                PoruchLog.d("geo") { "city suggestions: ${result.size}" }
                store.update { it.copy(city = it.city.copy(suggestions = result)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store.failed(e.asAppError())
            }
        }
    }

    fun locatedCity(city: CityResult) {
        if (cityStore?.manual() == true) return PoruchLog.d("discovery") { "located ${city.name}, keeping manual city" }
        selectCity(city, manual = false)
    }

    fun selectCity(city: CityResult, manual: Boolean) {
        val current = store.value
        if (city.name == current.city.name && !current.city.custom) {
            cityStore?.write(CityResult(current.city.name, current.city.latitude, current.city.longitude), manual)
            store.update { it.copy(city = it.city.copy(suggestions = emptyList())) }
            return
        }
        PoruchLog.i("discovery") { "city → ${city.name}${if (manual) " (manual)" else ""}" }
        cityStore?.write(city, manual)
        showCity(city)
    }

    private fun showCity(city: CityResult) {
        dropDistrict("city")
        districtsJob.cancel()
        placeCards.cancel()
        store.update {
            it.copy(
                city = it.city.copy(
                    name = city.name,
                    latitude = city.latitude,
                    longitude = city.longitude,
                    suggestions = emptyList(),
                    districts = emptyList(),
                    districtsOf = null,
                    placeCards = emptyList(),
                    placeCardsOf = null
                )
            )
        }
        val view = HomeLocation(city.name, city.latitude, city.longitude)
        if (!moveTo(view.south, view.west, view.north, view.east)) return
        homeFeed.area = EventQuery(query.south, query.west, query.north, query.east)
        store.update { it.copy(city = it.city.copy(custom = false)) }
        queryChanged(); refresh()
    }
}

/** Одне завдання на місце: нове скасовує попереднє, тож стара відповідь не перекриє свіжу. [cancel] і [join] безпечні будь-коли. */
internal class LatestJob(private val scope: CoroutineScope) {
    private var job: Job? = null
    val active get() = job?.isActive == true
    fun cancel() { job?.cancel() }
    suspend fun join() { job?.join() }
    fun launch(start: CoroutineStart = CoroutineStart.DEFAULT, block: suspend CoroutineScope.() -> Unit) {
        job?.cancel(); job = scope.launch(start = start, block = block)
    }
    fun set(next: Job) { job?.cancel(); job = next }
}

internal class Ranked(
    val index: List<EventIndexEntry>,
    val suggested: List<EventIndexEntry>,
    val total: Int,
    val taste: Taste
)

internal suspend fun rank(page: DiscoveryPage, taste: Taste, compute: CoroutineContext): Ranked {
    // Склеюємо до ранжування, щоб дубль не отримав бали двічі. Порядок обов'язковий:
    // спершу дублі між продавцями, потім прокат, інакше один вечір став би двома сеансами.
    val folded = withContext(compute) { EventSeries.fold(DuplicateEvents.fold(page.index)) }
    if (folded.size != page.index.size) {
        val series = folded.count { it.isSeries }
        PoruchLog.i("discovery") {
            "${page.index.size - folded.size} rows folded away, $series runs"
        }
    }
    return withContext(compute) {
        val ordered = TasteRanking.rank(folded, taste, Clock.System.now())
        Ranked(
            ordered,
            TasteRanking.matching(ordered, taste),
            folded.size + (page.total - page.index.size),
            taste
        )
    }
}

/** Смак міг змінитися, поки рахували: тоді перераховуємо. */
internal fun AppState.settled(taste: Taste) =
    if (this.taste == taste) materialized() else ranked()

internal suspend fun EventDiscovery.artistsOrEmpty(text: String, city: String?): List<ArtistHit> {
    if (text.trim().length < DiscoveryRules.MIN_ARTIST_QUERY) return emptyList()
    return try {
        searchArtists(text, city).also { PoruchLog.d("discovery") { "${it.size} artists" } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        PoruchLog.w("discovery") { "artists failed: ${e.asAppError()}" }
        emptyList()
    }
}

internal suspend fun EventDiscovery.placesOrEmpty(text: String, bounds: EventQuery?): List<Place> = try {
    searchPlaces(text, bounds = bounds)
        .also { PoruchLog.d("discovery") { "${it.size} places" } }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    PoruchLog.w("discovery") { "places failed: ${e.asAppError()}" }
    emptyList()
}

internal fun dateRange(filter: DateFilter): Pair<kotlin.time.Instant?, kotlin.time.Instant?> {
    val zone = TimeZone.currentSystemDefault()
    val now = Clock.System.now()
    val today = now.toLocalDateTime(zone).date
    val daysToSaturday = (6 - today.dayOfWeek.isoDayNumber).coerceAtLeast(0)
    // «Усі» — без меж: сервер сам бере «від зараз» разом із тим, що вже триває. Застиглий
    // `now` ховав виставки й фестивалі і щоразу давав новий ключ кешу.
    val start = when (filter) {
        DateFilter.TODAY -> today.atStartOfDayIn(zone)
        DateFilter.TOMORROW -> today.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
        DateFilter.WEEKEND -> today.plus(daysToSaturday, DateTimeUnit.DAY).atStartOfDayIn(zone)
        DateFilter.ANY -> null
    }
    val end = when (filter) {
        DateFilter.TODAY -> today.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
        DateFilter.TOMORROW -> today.plus(2, DateTimeUnit.DAY).atStartOfDayIn(zone)
        DateFilter.WEEKEND -> today.plus(8 - today.dayOfWeek.isoDayNumber, DateTimeUnit.DAY)
            .atStartOfDayIn(zone)

        DateFilter.ANY -> null
    }
    return start to end
}
