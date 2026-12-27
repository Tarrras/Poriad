package app.poruch.android.feature.home

import app.poruch.domain.PostMood
import app.poruch.domain.ArtistHit
import app.poruch.domain.EventCategory
import app.poruch.domain.CityResult
import app.poruch.domain.DigestPeriod
import app.poruch.domain.DistrictHit
import app.poruch.domain.FeedFilter
import app.poruch.domain.Place
import app.poruch.shared.DateFilter
import app.poruch.shared.HomeScreenState

data class HomeState(
    val screen: HomeScreenState = HomeScreenState(),
    // Окремо від `loading`: те піднімає й мапа, а індикатор жесту має слухати лише жест.
    val refreshing: Boolean = false,
    val searchMode: Boolean = false,
    val resultsLimit: Int = RESULTS_PAGE,
    val citySheet: Boolean = false
)

const val RESULTS_PAGE = 12

sealed interface HomeIntent {
    data object EnterSearch : HomeIntent
    data object CancelSearch : HomeIntent
    data class Search(val text: String) : HomeIntent
    data class SearchEverywhere(val everywhere: Boolean) : HomeIntent
    data class SearchCategory(val category: EventCategory?) : HomeIntent
    data class SearchDate(val filter: DateFilter) : HomeIntent
    data class SwitchCity(val city: CityResult) : HomeIntent
    data class ShowCitySheet(val show: Boolean) : HomeIntent
    data class SearchCity(val query: String) : HomeIntent
    data object ShowMoreResults : HomeIntent
    data object ShowMorePosts : HomeIntent
    data class SelectPostMood(val mood: PostMood?) : HomeIntent
    data object ShowResultsOnMap : HomeIntent
    data class OpenEvent(val id: String, val from: String) : HomeIntent
    data class OpenCollection(val period: DigestPeriod) : HomeIntent
    data class ToggleInterest(val category: EventCategory) : HomeIntent
    data class OpenRequests(val id: String) : HomeIntent
    data class OpenPlace(val place: Place) : HomeIntent
    data class OpenDistrict(val hit: DistrictHit) : HomeIntent
    data class OpenArtist(val artist: ArtistHit) : HomeIntent
    data class OpenChat(val id: String) : HomeIntent
    data class ToggleSaved(val id: String) : HomeIntent
    data class SelectFeedFilter(val filter: FeedFilter) : HomeIntent
    data class CreateEvent(val from: String) : HomeIntent
    data object OpenMap : HomeIntent
    data object ShowPeopleOnMap : HomeIntent
    data object ShowEverythingOnMap : HomeIntent
    data class ShowDayOnMap(val day: FeedFilter) : HomeIntent
    data class SelectDay(val day: FeedFilter) : HomeIntent
    data object OpenProfile : HomeIntent
    data object OpenMyEvents : HomeIntent
    data object OpenFollows : HomeIntent
    data class OpenTrips(val saturday: String) : HomeIntent
    data object Refresh : HomeIntent
}

sealed interface HomeEffect {
    data class Navigate(val destination: HomeDestination, val id: String = "") : HomeEffect
}

enum class HomeDestination { DETAIL, REQUESTS, CHAT, MAP, PROFILE, MINE, FOLLOWS, EDITOR, ARTIST, COLLECTION, TRIPS }
