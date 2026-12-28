package app.poruch.shared

import app.poruch.domain.*
import kotlin.time.Clock
import kotlin.time.Instant

data class MapFeed(
    val index: List<EventIndexEntry> = emptyList(),
    val suggestedIndex: List<EventIndexEntry> = emptyList(),
    val totalFound: Int = 0,
    val events: List<Event> = emptyList(),
    /** Зберігається, а не рахується в `get()`: так коштувало 34 мс на складання головної на iOS. */
    val suggested: List<Event> = emptyList(),
    val indexVersion: Int = 0,
    val searchText: String = "",
    val places: List<Place> = emptyList(),
    val artists: List<ArtistHit> = emptyList(),
    val placeFocus: PlaceFocus? = null,
    val onlyAvailable: Boolean = false,
    val arrivals: Int = 0,
    val queries: Int = 0,
    val answered: Int = 0,
    val category: EventCategory? = null,
    val district: District? = null,
    val dateFilter: DateFilter = DateFilter.ANY,
    val loading: Boolean = false,
    val offline: Boolean = false,
    /** Сервер не відповів, і збереженого для цього запиту нема: порожня видача тут — не «тихо в місті». */
    val outage: Boolean = false,
    val openCard: OpenCard? = null,
    /** Росте, коли мапа має поїхати до кільця відкритої картки: тап по самому кільцю її не рухає. */
    val cardFocus: Int = 0
)

/** Знімок, а не посилання на список міста: оновлення, що викинуло заклад, не закриває картку в людини під рукою. */
data class OpenCard(val card: PlaceCard, val events: List<Event> = emptyList())

data class PlaceFocus(val place: Place, val version: Int, val eventIds: List<String>? = null) {
    internal fun resolved(index: List<EventIndexEntry>) =
        copy(eventIds = index.filter { it.located(place::isAt) == true }.sortedBy { it.startsAt }.map { it.id })
}

data class CityState(
    val name: String = HomeLocation.Kyiv.city,
    val latitude: Double = HomeLocation.Kyiv.latitude,
    val longitude: Double = HomeLocation.Kyiv.longitude,
    val custom: Boolean = false,
    val suggestions: List<CityResult> = emptyList(),
    val districts: List<District> = emptyList(),
    val districtsOf: String? = null,
    val placeCards: List<PlaceCard> = emptyList(),
    val placeCardsOf: String? = null
)

/** Немає мережі — [HomeFeed.offline]; інший збій без збереженого — [HomeFeed.outage]; збій зі збереженим — банер. */
internal fun outage(failure: AppError?, index: List<EventIndexEntry>) = failure != null && failure !is AppError.Network && index.isEmpty()

internal fun HomeFeed.received(ranked: Ranked, failure: AppError?, loading: Boolean) = copy(
    index = ranked.index, suggestedIndex = ranked.suggested, totalFound = ranked.total,
    loading = loading, offline = failure is AppError.Network, outage = outage(failure, ranked.index), loaded = true
)

data class HomeFeed(
    val index: List<EventIndexEntry> = emptyList(),
    val suggestedIndex: List<EventIndexEntry> = emptyList(),
    val totalFound: Int = 0,
    val loading: Boolean = false,
    val offline: Boolean = false,
    /** Див. [MapFeed.outage]. */
    val outage: Boolean = false,
    val loaded: Boolean = false,
    val searchText: String = "",
    val results: List<EventIndexEntry> = emptyList(),
    val resultsTotal: Int = 0,
    val places: List<Place> = emptyList(),
    val artists: List<ArtistHit> = emptyList(),
    val searchLoading: Boolean = false,
    val searchEverywhere: Boolean = false,
    val searchCategory: EventCategory? = null,
    val searchDate: DateFilter = DateFilter.ANY,
    val events: List<Event> = emptyList(),
    val suggested: List<Event> = emptyList(),
    val found: List<Event> = emptyList()
) {
    val searching get() = searchText.isNotBlank()

    /** Той самий предикат, що й фільтр мапи «від людей» на сервері: «Усі N» має збігатися зі «Знайдено подій: N». */
    val openRooms: Int get() = index.count { it.isCommunity && it.roomHasSeats }

    internal fun shownIds(): Set<String> =
        buildSet { index.forEach { add(it.id) }; results.forEach { add(it.id) } }
}

internal fun AppState.ranked(now: Instant = Clock.System.now()): AppState {
    val ordered = TasteRanking.rank(map.index, taste, now)
    val suggested = TasteRanking.matching(ordered, taste)
    // Мапа без фільтрів ділить з головною той самий список (===): ранжуємо раз.
    val sharedWithHome = home.index === map.index
    val homeOrdered = if (sharedWithHome) ordered else TasteRanking.rank(home.index, taste, now)
    return copy(
        map = map.copy(
            index = ordered,
            suggestedIndex = suggested,
            indexVersion = if (ordered == map.index) map.indexVersion else map.indexVersion + 1
        ),
        home = home.copy(
            index = homeOrdered,
            suggestedIndex = if (sharedWithHome) suggested else TasteRanking.matching(homeOrdered, taste),
            results = TasteRanking.rank(home.results, taste, now)
        )
    ).materialized()
}

internal fun AppState.rankedIfTasteChanged(before: Taste): AppState =
    if (taste.ranksLike(before)) this else ranked()

/** Стрічка обривається на першій незавантаженій картці, а не пропускає її: інакше після довантаження картки стрибали б. */
internal fun AppState.materialized(): AppState {
    val cards = cardsWithSessions()
    val shown = ArrayList<Event>(minOf(map.index.size, cards.size))
    for (entry in map.index) shown += cards[entry.id] ?: break
    fun List<EventIndexEntry>.loaded() = mapNotNull { cards[it.id] }
    val homeEvents = if (home.index === map.index) map.index.loaded() else home.index.loaded()
    // Пачка карток для мапи не будить головну й профіль: незмінний список лишається тим самим об'єктом.
    val mapNext = map.copy(events = shown.or(map.events), suggested = map.suggestedIndex.loaded().or(map.suggested))
    val homeNext = home.copy(
        events = homeEvents.or(home.events), suggested = home.suggestedIndex.loaded().or(home.suggested),
        found = home.results.loaded().or(home.found)
    )
    return copy(
        cards = cards,
        map = if (mapNext == map) map else mapNext,
        home = if (homeNext == home) home else homeNext,
        feedVersion = feedVersion + 1
    )
}

/** [old], якщо в ньому ті самі картки тими самими об'єктами. */
private fun List<Event>.or(old: List<Event>): List<Event> =
    if (size == old.size && indices.all { this[it] === old[it] }) old else this

/** Картка без змін лишається тим самим об'єктом: презентери порівнюють за посиланням. */
private fun AppState.cardsWithSessions(): Map<String, Event> {
    val runs = HashMap<String, List<EventSession>>()
    for (entry in map.index) if (entry.isSeries) runs[entry.id] = entry.sessions
    for (entry in home.index) if (entry.isSeries) runs.getOrPut(entry.id) { entry.sessions }
    var changed: MutableMap<String, Event>? = null
    for ((id, card) in cards) {
        val sessions = runs[id] ?: emptyList()
        if (card.sessions == sessions) continue
        val target = changed ?: cards.toMutableMap().also { changed = it }
        target[id] = card.copy(sessions = sessions)
    }
    return changed ?: cards
}

enum class DateFilter { ANY, TODAY, TOMORROW, WEEKEND }
