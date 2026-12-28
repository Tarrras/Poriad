package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.*
import kotlinx.datetime.TimeZone
import kotlin.coroutines.CoroutineContext
import kotlin.time.Clock

/**
 * [EventDiscovery.discover], але повільний сервер не ховає збережене: мовчить довше за [DiscoveryRules.CACHE_PATIENCE_MS] —
 * [saved] показує кеш, а відповідь замінить його. Повертається вже після [saved]: пізній кеш свіжого не перекриє.
 */
internal suspend fun EventDiscovery.discover(query: EventQuery, compute: CoroutineContext, saved: suspend (DiscoveryPage) -> Unit): DiscoveryPage =
    coroutineScope {
        val slow = launch {
            delay(DiscoveryRules.CACHE_PATIENCE_MS)
            val page = withContext(compute) { cached(query) }
            if (page.index.isNotEmpty()) saved(page)
        }
        try { discover(query) } finally { slow.cancel() }
    }

internal class HomeDiscovery(
    private val events: EventDiscovery,
    private val store: AppStore,
    scope: CoroutineScope,
    private val compute: CoroutineContext,
    home: HomeLocation,
    private val load: (List<String>) -> Job?
) {
    var area = EventQuery(home.south, home.west, home.north, home.east)

    private val WORLD = EventQuery(-90.0, -180.0, 90.0, 180.0)

    private val feedJob = LatestJob(scope)
    private val cardsJob = LatestJob(scope)
    /** Окремо від [cardsJob]: вибір часу не скасовує вікно, що ще їде, а нове вікно — картки часу. */
    private val timeJob = LatestJob(scope)
    private val dayJob = LatestJob(scope)
    private val searchJob = LatestJob(scope)
    private val debounceJob = LatestJob(scope)
    private val placesJob = LatestJob(scope)

    init {
        // Мережа, що висить (два тайм-аути по 30 с), не ховає за лоадером плани з телефону.
        scope.launch {
            delay(DiscoveryRules.HOME_FIRST_LOAD_PATIENCE_MS)
            store.update { if (it.home.loaded) it else it.copy(home = it.home.copy(loaded = true)) }
        }
    }

    fun refresh() {
        val snapshot = area
        // До запуску: див. [DiscoveryEngine.refresh].
        store.update { it.copy(home = it.home.copy(loading = true)) }
        feedJob.launch {
            var failure: AppError? = null
            val page = try {
                events.discover(snapshot, compute) { show(it, failure = null, loading = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PoruchLog.w("discovery") { "home feed failed: ${e.asAppError()}" }
                failure = e.asAppError()
                withContext(compute) { events.cached(snapshot) }
            }
            show(page, failure, loading = false)
        }
    }

    private suspend fun show(page: DiscoveryPage, failure: AppError?, loading: Boolean) {
        val ranked = rank(page, store.value.taste, compute)
        if (failure !is AppError.Network && !loading) awaitFirstCards(ranked, page.cards)
        store.update {
            it.copy(
                cards = it.cards + page.cards.associateBy { card -> card.id },
                home = it.home.received(ranked, failure, loading)
            ).settled(ranked.taste)
        }
        materialize()
    }

    fun cancelRefresh() = feedJob.cancel()

    fun setSearchText(text: String) {
        val trimmed = text.take(DiscoveryRules.SEARCH_TEXT_LIMIT)
        if (trimmed == store.value.home.searchText) return
        debounceJob.cancel(); searchJob.cancel()
        val blank = trimmed.isBlank()
        if (blank) placesJob.cancel()
        store.update {
            it.copy(
                home = if (blank) it.home.copy(
                    searchText = trimmed,
                    results = emptyList(),
                    found = emptyList(),
                    resultsTotal = 0,
                    places = emptyList(),
                    artists = emptyList(),
                    searchLoading = false
                )
                else it.home.copy(searchText = trimmed, searchLoading = true)
            )
        }
        if (!blank) debounceJob.launch { delay(DiscoveryRules.SEARCH_DEBOUNCE_MS); search() }
    }

    fun cancelSearch() {
        debounceJob.cancel(); searchJob.cancel(); placesJob.cancel()
        store.update {
            it.copy(
                home = it.home.copy(
                    searchText = "",
                    results = emptyList(),
                    found = emptyList(),
                    resultsTotal = 0,
                    places = emptyList(),
                    artists = emptyList(),
                    searchLoading = false,
                    searchEverywhere = false,
                    searchCategory = null,
                    searchDate = DateFilter.ANY
                )
            )
        }
    }

    fun setSearchEverywhere(everywhere: Boolean) =
        updateSearch { it.copy(searchEverywhere = everywhere) }

    fun setSearchCategory(category: EventCategory?) =
        updateSearch { it.copy(searchCategory = category) }

    fun setSearchDate(filter: DateFilter) =
        updateSearch { it.copy(searchDate = filter) }

    private fun updateSearch(change: (HomeFeed) -> HomeFeed) {
        val before = store.value.home
        val after = change(before)
        if (after == before) return
        store.update { it.copy(home = change(it.home)) }
        if (after.searching) search()
    }

    fun search() {
        debounceJob.cancel(); searchJob.cancel()
        val home = store.value.home
        val text = home.searchText.trim()
        if (text.isEmpty()) return
        val (from, to) = dateRange(home.searchDate)
        val placesArea = if (home.searchEverywhere) null else area
        val artistsCity = if (home.searchEverywhere) null else store.value.city.takeIf { !it.custom }?.name
        placesJob.launch {
            launch {
                val found = events.placesOrEmpty(text, placesArea)
                store.update { it.copy(home = it.home.copy(places = found)) }
            }
            launch {
                val found = events.artistsOrEmpty(text, artistsCity)
                store.update { it.copy(home = it.home.copy(artists = found)) }
            }
        }
        val snapshot = (if (home.searchEverywhere) WORLD else area).copy(
            text = text,
            category = home.searchCategory,
            from = from?.toString(), to = to?.toString()
        )
        searchJob.launch {
            store.update { it.copy(home = it.home.copy(searchLoading = true)) }
            try {
                val page = events.discover(snapshot)
                val ranked = rank(page, store.value.taste, compute)
                store.update {
                    it.copy(
                        cards = it.cards + page.cards.associateBy { card -> card.id },
                        home = it.home.copy(
                            results = ranked.index,
                            resultsTotal = ranked.total,
                            searchLoading = false
                        )
                    ).settled(ranked.taste)
                }
                materialize()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store.update { it.copy(home = it.home.copy(searchLoading = false)) }
                store.failed(e.asAppError())
            }
        }
    }

    private var time = FeedFilter()

    fun setTime(filter: FeedFilter) {
        if (filter == time) return
        time = filter
        loadIn(timeJob) { timed(curated(store.value.home.index)).map { it.id } }
    }

    private var day = FeedFilter(FeedFilterKind.TODAY)

    fun setDay(filter: FeedFilter) {
        if (filter == day) return
        day = filter
        loadIn(dayJob) { onDay(curated(store.value.home.index)).map { it.id } }
    }

    private fun onDay(city: List<EventIndexEntry>) =
        HomeRules.dayPanel(city, day, Clock.System.now(), TimeZone.currentSystemDefault().id).entries

    private fun curated(index: List<EventIndexEntry>): List<EventIndexEntry> {
        val taste = store.value.taste
        return index.filter { taste.curates(it.category) }
    }

    private fun timed(city: List<EventIndexEntry>) =
        HomeRules.startingWithin(city, time, Clock.System.now(), TimeZone.currentSystemDefault().id).take(DiscoveryRules.FIRST_CARDS)

    fun materialize() = loadIn(cardsJob) {
        val home = store.value.home
        firstCards(home.index, home.suggestedIndex, home.results)
    }

    /** Id рахуємо поза головним потоком (панель дня проходить увесь індекс); скасування [slot] скасовує й завантаження. */
    private fun loadIn(slot: LatestJob, ids: () -> List<String>) = slot.launch {
        val job = load(withContext(compute) { ids() }) ?: return@launch
        try { job.join() } catch (e: CancellationException) { job.cancel(); throw e }
    }

    /**
     * Перші картки нової видачі — до того, як індекс ляже в стан: головна приходить одним оновленням, а не стрибає.
     * Повільні картки не тримають її довше за [DiscoveryRules.HOME_CARDS_WAIT_MS].
     */
    suspend fun awaitFirstCards(ranked: Ranked, inline: List<Event>) {
        val have = inline.mapTo(HashSet()) { it.id }
        // Не в cardsJob: наступний materialize() скасував би повільне довантаження разом з його id. Зміну акаунта
        // скасовує DiscoveryEngine.reset() через inFlight.
        val ids = withContext(compute) { firstCards(ranked.index, ranked.suggested, store.value.home.results).filterNot { it in have } }
        val job = load(ids) ?: return
        withTimeoutOrNull(DiscoveryRules.HOME_CARDS_WAIT_MS) { job.join() }
    }

    private fun firstCards(
        index: List<EventIndexEntry>, suggested: List<EventIndexEntry>, results: List<EventIndexEntry>
    ): List<String> {
        val rooms = index.filter { it.isCommunity && it.roomHasSeats }.take(DiscoveryRules.HOME_ROOM_CARDS)
        val city = curated(index)
        return (suggested.take(DiscoveryRules.FIRST_CARDS) + city.take(DiscoveryRules.FIRST_CARDS) + rooms + timed(city) + onDay(city) +
                HomeRules.company(index) + posts(index) + results.take(DiscoveryRules.FIRST_CARDS)).map { it.id }.distinct()
    }

    /** Анонси для плиток настроїв і перша картка кожного настрою: за межею шматка плитка все одно має віяло. */
    private fun posts(index: List<EventIndexEntry>) =
        HomeRules.posts(index, store.value.taste.interests).let { it.take(HomeRules.POSTS_PAGE) + it.distinctBy(PostMood::of) }

    fun reset() { cardsJob.cancel(); timeJob.cancel(); dayJob.cancel() }

    suspend fun await() {
        feedJob.join(); searchJob.join()
    }
}
