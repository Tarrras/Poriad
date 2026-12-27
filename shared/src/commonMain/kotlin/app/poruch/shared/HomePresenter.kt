package app.poruch.shared

import app.poruch.domain.ArtistHit
import app.poruch.domain.EventIndexEntry
import app.poruch.domain.RadarDate
import app.poruch.domain.FollowKind
import app.poruch.domain.RadarRules
import app.poruch.domain.WalletTicket
import app.poruch.domain.ChatUnread
import app.poruch.domain.CityResult
import app.poruch.domain.DistrictHit
import app.poruch.domain.Event
import app.poruch.domain.EventCategory
import app.poruch.domain.FeedEntry
import app.poruch.domain.FeedFilter
import app.poruch.domain.FeedFilterKind
import app.poruch.domain.FeedSource
import app.poruch.domain.DeckRules
import app.poruch.domain.DigestPeriod
import app.poruch.domain.DigestRules
import app.poruch.domain.FollowRules
import app.poruch.domain.HomeLocation
import app.poruch.domain.HomeRules
import app.poruch.domain.PostMood
import app.poruch.domain.Place
import app.poruch.domain.RequestRules
import app.poruch.domain.TripRules
import app.poruch.domain.TripWeekend
import app.poruch.domain.YoursSlots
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
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

data class PersonalRow(val event: Event, val chat: ChatUnread?, val requests: Int, val organizing: Boolean)

data class CompanyEntry(val event: Event, val count: Int)

/** Плитка настрою «Від людей»: [fan] — до трьох найближчих карток віялом, [count] — усі анонси настрою в місті.
 *  [priceFrom] — найменша з відомих цін, лише коли картки настрою вже всі тут; [free] — серед них є безкоштовні. */
data class PostMoodTile(val mood: PostMood, val count: Int, val fan: List<Event>, val priceFrom: Double?, val free: Boolean)

/** Картка «Куди завгодно»: [card] — перша (за порядком сервера) поїздка вихідних [saturday], [cities] — скільки там міст. */
data class HomeTripEntry(val card: TripCard, val cities: Int, val saturday: String)

data class HomeScreenState(
    val signedIn: Boolean = false,
    val cityName: String = "",
    val cities: List<CityResult> = emptyList(),
    val loading: Boolean = false,
    val offline: Boolean = false,
    val ready: Boolean = false,
    val personal: List<PersonalRow> = emptyList(),
    val followed: List<Event> = emptyList(),
    val followNames: List<String> = emptyList(),
    val newFollowEvents: Int = 0,
    val moreWaiting: Int = 0,
    val people: List<FeedEntry> = emptyList(),
    val todayTickets: List<WalletTicket> = emptyList(),
    val radarDates: List<RadarDate> = emptyList(),
    val deck: List<Event> = emptyList(),
    val deckWeek: String = "",
    val company: List<CompanyEntry> = emptyList(),
    /** Анонси закладів і людей з Instagram під зустрічами «Від людей» ([HomeRules.posts]); [postCount] — усі в місті.
     *  [postMoods] — плитки настроїв, [postMood] — відкрита: [posts] лише з неї, без неї рейки нема.
     *  [nextPosts] — наступні id без карток (відкритого настрою чи всіх); застосунок просить їх через `loadCards`. */
    val posts: List<Event> = emptyList(),
    val postCount: Int = 0,
    val postMoods: List<PostMoodTile> = emptyList(),
    val postMood: PostMood? = null,
    val nextPosts: List<String> = emptyList(),
    val feed: List<FeedEntry> = emptyList(),
    /** «У місті» під панеллю дня: [feed] без того, що вже на панелі, до [HomeRules.CITY_CARDS]. */
    val city: List<FeedEntry> = emptyList(),
    val timeChips: List<FeedFilter> = emptyList(),
    val feedTime: FeedFilter = FeedFilter(),
    val chips: List<FeedFilter> = emptyList(),
    val feedFilter: FeedFilter = FeedFilter(),
    val totalFound: Int = 0,
    /** Панель дня в «Афіші», окремо від [feed]: чип дня стрічку міста не звужує. [dayCount] — з усього індексу. */
    val dayChips: List<FeedFilter> = emptyList(),
    val daySelected: FeedFilter? = null,
    val day: List<FeedEntry> = emptyList(),
    val dayCount: Int = 0,
    val openRooms: Int = 0,
    val savedIds: List<String> = emptyList(),
    val waitlistedIds: List<String> = emptyList(),
    val searchText: String = "",
    val results: List<Event> = emptyList(),
    val resultIds: List<String> = emptyList(),
    val resultsTotal: Int = 0,
    val places: List<Place> = emptyList(),
    val artists: List<ArtistHit> = emptyList(),
    val districts: List<DistrictHit> = emptyList(),
    val searchLoading: Boolean = false,
    val searchEverywhere: Boolean = false,
    val searchCategory: EventCategory? = null,
    val searchDate: DateFilter = DateFilter.ANY,
    val cityMatch: HomeLocation? = null,
    /**
     * Вхід у «Підбірку» вгорі «Афіші» (docs/digest-screen.md, В5): набори з ≥ [DigestRules.MIN_EVENTS], від найближчого.
     * [genres] — плитки жанрів, поки смак малий ([HomeRules.genres]); [genresPicked] — обрані з них руками.
     */
    val collections: List<CollectionTicket> = emptyList(),
    val genres: List<GenreShare> = emptyList(),
    val genresPicked: List<EventCategory> = emptyList(),
    val trip: HomeTripEntry? = null
) {
    val searching: Boolean get() = searchText.isNotBlank()
    val resultsIndexed: Int get() = resultIds.size
    val isEmpty: Boolean get() =
        if (searching) results.isEmpty() && districts.isEmpty() && places.isEmpty() && artists.isEmpty() else personal.isEmpty() && people.isEmpty() && feed.isEmpty()
    val busy: Boolean get() = if (searching) searchLoading else loading

    val withWhomPending: Boolean get() = loading && feed.isEmpty() && people.isEmpty() && company.isEmpty()

    /** За числом з індексу, а не за рейкою: та доростає з картками, і головна перестрибувала б між порядками. */
    val peopleFirst: Boolean get() = openRooms >= HomeRules.PEOPLE_FIRST_MIN
    /** Скільки зустрічей у списку «Від людей». */
    val listedRooms: Int get() = people.size + company.size
    /** Мапа покаже більше, ніж список: кнопка «Усі N» (чи «Знайти на мапі», коли список порожній). */
    val moreRooms: Boolean get() = openRooms > listedRooms
    fun isSaved(id: String): Boolean = id in savedIds

    fun yours(deckDue: Boolean): YoursSlots = HomeRules.yours(
        personal.size, moreWaiting > 0, deckDue && deck.isNotEmpty(), radarDates.size, followed.isNotEmpty()
    )

    fun followLine(shownDates: Int): List<String> =
        (radarDates.drop(shownDates).flatMap { it.artists } + followNames).distinct()
    fun isWaitlisted(id: String): Boolean = id in waitlistedIds
    fun results(limit: Int): List<Event> = results.take(limit)
    val searchKey: String get() = "$searchText|$searchEverywhere|${searchCategory?.key ?: "*"}|${searchDate.name}"

    companion object {
        val Empty = HomeScreenState()
    }
}

class HomePresenter(
    private val app: PoruchApp,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    compute: CoroutineDispatcher = Dispatchers.Default,
    private val clock: Clock = Clock.System
) {
    constructor(app: PoruchApp) : this(app, CoroutineScope(SupervisorJob() + Dispatchers.Main))

    private val time = MutableStateFlow(FeedFilter())
    private val filter = MutableStateFlow(FeedFilter())
    private val day = MutableStateFlow(FeedFilter(FeedFilterKind.TODAY))
    private val postMood = MutableStateFlow<PostMood?>(null)
    private val districtSearch = DistrictSearch()
    private val minutes = flow { while (true) { emit(Unit); delay(MINUTE_MS) } }

    // Стрічку міста вже просить сам [PoruchApp] на старті: поїздки йдуть за нею й її не чекають.
    init { app.loadTrips(force = false) }

    private val choice = combine(time, filter, day, postMood, ::Choice)

    val state: StateFlow<HomeScreenState> = combine(
        app.state.distinctUntilChanged { old, new -> sameInputs(old, new) }, choice, minutes
    ) { shared, c, _ -> derive(shared, c.filter, clock.now(), TimeZone.currentSystemDefault(), c.time, c.day, c.postMood) }
        .flowOn(compute)
        .stateIn(scope, SharingStarted.Eagerly, HomeScreenState())

    fun selectFeedFilter(filter: FeedFilter) {
        val chosen = if (filter.isTime) time else this.filter
        chosen.value = if (chosen.value == filter) FeedFilter() else filter
        if (filter.isTime) app.setHomeTime(time.value)
    }

    /** Той самий настрій удруге закриває рейку. Перша картка настрою вже є ([HomeDiscovery]), решту довантажить застосунок. */
    fun selectPostMood(mood: PostMood?) {
        postMood.value = mood.takeIf { it != postMood.value }
    }

    fun selectDay(filter: FeedFilter) {
        day.value = filter
        app.setHomeDay(filter)
    }

    fun observe(onChange: (HomeScreenState) -> Unit): Subscription {
        val job = scope.launch { state.collect { onChange(it) } }
        return Subscription { job.cancel() }
    }

    fun close() = scope.cancel()

    private fun sameInputs(old: AppState, new: AppState): Boolean =
        old.home === new.home && old.cards === new.cards && old.cardsMissing === new.cardsMissing && old.library === new.library && old.chatUnread === new.chatUnread &&
            old.city === new.city && old.session === new.session && old.tickets === new.tickets && old.radar === new.radar &&
            old.taste === new.taste && old.zones == new.zones && old.trips.board === new.trips.board

    /** Радар із сервера може відставати від щойно знятої підписки. */
    private fun radarDates(shared: AppState): List<RadarDate> {
        val following = shared.library.follows.filter { it.kind == FollowKind.ARTIST }.mapTo(HashSet()) { it.targetId }
        return RadarRules.dates(shared.radar.filter { it.artistId in following })
    }

    internal fun derive(
        shared: AppState, feedFilter: FeedFilter, now: Instant, zone: TimeZone, feedTime: FeedFilter = FeedFilter(),
        day: FeedFilter = FeedFilter(FeedFilterKind.TODAY), postMood: PostMood? = null
    ): HomeScreenState {
        val zoneId = zone.id
        val today = now.toLocalDateTime(zone).date
        val home = shared.home
        // Сервер не віддає сеанси, що почались, але за час у застосунку вони починаються.
        val ranked = home.events.filter { it.isListed(now) }
        val suggested = home.suggested.filter { it.isListed(now) }.take(SUGGESTED_LIMIT)
        val remaining = ranked.filter { shared.taste.curates(it.category) } - suggested.toSet()
        val (startingToday, later) = remaining.partition { it.startsOn(today, zone) }
        val runningToday = later.filter { it.isUnderway(now) }
        val city = startingToday + runningToday + (later - runningToday.toSet())
        val followed = shared.library.followEvents.filter { it.isPublished && it.isListed(now) }
        val area = HomeLocation(shared.city.name, shared.city.latitude, shared.city.longitude)
        val followedHere = followed.filter { area.contains(it.latitude, it.longitude) }
        val via = followed.associate { it.id to FollowRules.via(it, shared.library.follows)?.name }
        val rowFollows = shared.library.follows.filter { it.kind != FollowKind.ARTIST }
        val rowEvents = followed.filter { FollowRules.via(it, rowFollows) != null }

        val mine = shared.library.myEvents.associateBy { it.id }
        val plans = shared.library.myEvents.filter { shared.concerns(it) && it.isPublished && it.isCurrent(now) }.sortedBy { it.startsAt }
        val chats = shared.chatUnread.associateBy { it.eventId }
        val asks = RequestRules.pendingByEvent(shared.library.pendingRequests)
        val waiting = shared.chatUnread.mapNotNull { mine[it.eventId] } + asks.keys.mapNotNull { mine[it] }.filter { it.isCurrent(now) }
        val mineFirst = (waiting + plans).distinctBy { it.id }
        val personal = mineFirst.take(HomeRules.PERSONAL_LIMIT)
            .map { PersonalRow(it, chats[it.id], asks[it.id] ?: 0, shared.organizes(it)) }
        val shown = personal.mapTo(HashSet()) { it.event.id }
        val mineIds = mineFirst.mapTo(HashSet()) { it.id }
        val pinned = home.index.filter { it.pinned }.mapTo(HashSet()) { it.id }
        // «Від людей» — ті самі зустрічі, що рахує лічильник: усі в місті, закріплена першою, далі з ваших інтересів, ваші теж.
        val people = HomeRules.people(suggested, ranked.sortedBy { !shared.taste.curates(it.category) }, followedHere, pinned)
        val cards = home.events.associateBy { it.id }
        val company = HomeRules.company(home.index)
            .mapNotNull { entry -> cards[entry.id]?.takeIf { it.isListed(now) }?.let { CompanyEntry(it, entry.companyCount) } }
        val allPosts = HomeRules.posts(home.index, shared.taste.interests, skip = company.mapTo(HashSet()) { it.event.id })
            .filterNot { it.id in shared.cardsMissing }
        val moodGroups = HomeRules.postMoods(allPosts, shared.taste.interests)
        val postMoods = moodGroups.mapNotNull { group ->
            val known = group.entries.map { shared.cards[it.id] }
            val listed = known.filterNotNull().filter { it.isListed(now) }.ifEmpty { return@mapNotNull null }
            val priceFrom = listed.mapNotNull { it.listing?.priceMin }.minOrNull()?.takeIf { null !in known }
            PostMoodTile(group.mood, group.entries.size, listed.take(3), priceFrom, listed.any { it.isFreeToAttend })
        }
        val mood = postMood?.takeIf { picked -> postMoods.any { it.mood == picked } }
        val postEntries = moodGroups.firstOrNull { it.mood == mood }?.entries.orEmpty()
        // До першої відсутньої картки, як панель дня: рейка не стрибає, коли довантажується наступний шматок.
        val postCards = postEntries.asSequence().map { shared.cards[it.id] }.takeWhile { it != null }.filterNotNull().toList()
        val posts = postCards.filter { it.isListed(now) }
        // Кімнат «Афіша» не бере сама (HomeRules.feed). Афішу, де шукають компанію, забирає рейка, а закріплену — ні.
        val inCompany = company.map { it.event.id }.filterNot { it in pinned }
        val all = HomeRules.feed(suggested, city, followedHere, mineIds + inCompany,
            tiers = home.index.filter { it.tier < EventIndexEntry.LISTING_TIER }.associate { it.id to it.tier })
            .map { if (it.source == FeedSource.FOLLOWING) it.copy(followName = via[it.event.id]) else it }
        val timeChips = HomeRules.timeChips(all, now, zoneId)
        val time = feedTime.takeIf { it in timeChips } ?: FeedFilter()
        val timed = HomeRules.apply(all, time, now, zoneId)
        val rest = timed.drop(HomeRules.HERO_COUNT)
        val chips = HomeRules.chips(rest, now, zoneId)
        val filter = feedFilter.takeIf { it in chips } ?: FeedFilter()
        val panel = HomeRules.dayPanel(home.index.filter { shared.taste.curates(it.category) }, day, now, zoneId)
        // До першої відсутньої картки: панель не стрибає, коли довантажується середина. Тих, яких сервер не віддав, не чекаємо.
        val dayEvents = panel.entries.asSequence().filterNot { it.id in shared.cardsMissing }.map { shared.cards[it.id] }.takeWhile { it != null }.filterNotNull()
            .map { FeedEntry(it, FeedSource.CITY) }.toList()
        val feed = timed.take(HomeRules.HERO_COUNT) + HomeRules.apply(rest, filter, now, zoneId)
        val onPanel = dayEvents.mapTo(HashSet()) { it.event.id }
        val felt = shared.feltTaste()
        val sets = listOf(DigestPeriod.WEEKDAYS, DigestPeriod.WEEKEND)
            .map { DigestRules.collection(it, home.index, now, zone, felt, shared.digestFollowed(), shared::isNear) }
            .filter { it.count >= DigestRules.MIN_EVENTS }.sortedBy { it.from }
        return HomeScreenState(
            signedIn = shared.signedIn,
            cityName = shared.city.name,
            cities = shared.city.suggestions,
            loading = home.loading,
            offline = home.offline,
            ready = home.loaded,
            personal = personal,
            followed = rowEvents,
            followNames = rowEvents.mapNotNull { FollowRules.via(it, rowFollows)?.name }.distinct(),
            newFollowEvents = rowFollows.sumOf { it.fresh },
            moreWaiting = waiting.mapTo(HashSet()) { it.id }.count { it !in shown },
            people = people,
            company = company,
            posts = posts,
            postCount = allPosts.size,
            postMoods = postMoods,
            postMood = mood,
            nextPosts = (if (mood == null) allPosts.filterNot { it.id in shared.cards } else postEntries.drop(postCards.size))
                .take(HomeRules.POSTS_PAGE).map { it.id },
            todayTickets = shared.tickets.filter { it.isToday(now, zone) },
            radarDates = radarDates(shared),
            // Лише «для вас»: мало збігів — стосу нема, а не стос з усього міста.
            deck = DeckRules.pick(home.suggested, now),
            deckWeek = DeckRules.week(now, zone),
            feed = feed,
            city = feed.filter { it.event.id !in onPanel }.take(HomeRules.CITY_CARDS),
            timeChips = timeChips,
            feedTime = time,
            chips = chips,
            feedFilter = filter,
            totalFound = home.totalFound,
            dayChips = panel.chips,
            daySelected = panel.selected,
            day = dayEvents,
            dayCount = panel.count,
            // Те саме, що покаже мапа з фільтром «З ким піти» (`discover_index`, p_available), і не менше за список:
            // кімнат без ліміту місць мапа не рахує.
            openRooms = maxOf(home.openRooms + home.index.count { it.companyCount > 0 }, people.size + company.size),
            savedIds = shared.library.savedIds,
            waitlistedIds = shared.library.waitlistedIds,
            searchText = home.searchText,
            results = inOrder(home),
            resultIds = home.results.map { it.id },
            resultsTotal = home.resultsTotal,
            places = home.places.map { it.countedIn(home.index) },
            artists = home.artists,
            districts = districtSearch.hits(home.searchText, shared.city.districts, home.index),
            searchLoading = home.searchLoading,
            searchEverywhere = home.searchEverywhere,
            searchCategory = home.searchCategory,
            searchDate = home.searchDate,
            cityMatch = if (home.searching && !home.searchEverywhere) HomeLocation.mentioned(home.searchText, shared.city.name) else null,
            collections = sets.mapIndexed { i, set ->
                CollectionTicket(
                    set.period, set.from.toEpochMilliseconds(), set.to.toEpochMilliseconds(), set.count, set.personal, set.shares(), first = i == 0
                )
            },
            genres = HomeRules.genres(home.index, felt, now).map { (category, count) -> GenreShare(category, count) },
            genresPicked = shared.taste.interests,
            trip = homeTrip(shared.trips.board?.weekends.orEmpty(), now)
        )
    }

    private fun homeTrip(weekends: List<TripWeekend>, now: Instant): HomeTripEntry? {
        var index = TripRules.defaultWeekend(weekends, now)
        if (weekends.getOrNull(index)?.trips?.isEmpty() == true) index = TripRules.nextWithTrips(weekends, index) ?: return null
        val weekend = weekends.getOrNull(index) ?: return null
        return HomeTripEntry(tripCard(weekend.trips.first()), weekend.trips.size, weekend.saturday)
    }

    /** До першої картки, що ще їде: [HomeFeed.found] її пропускає, і нижні картки стрибали б. */
    private fun inOrder(home: HomeFeed): List<Event> {
        val cards = home.found.associateBy { it.id }
        val shown = ArrayList<Event>(home.found.size)
        for (entry in home.results) shown += cards[entry.id] ?: break
        return shown
    }

    private fun Event.startsOn(date: LocalDate, zone: TimeZone): Boolean =
        startInstant?.toLocalDateTime(zone)?.date == date

    private companion object {
        const val SUGGESTED_LIMIT = 4
        const val MINUTE_MS = 60_000L
    }
}

private data class Choice(val time: FeedFilter, val filter: FeedFilter, val day: FeedFilter, val postMood: PostMood?)
