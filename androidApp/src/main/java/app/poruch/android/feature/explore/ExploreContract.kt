package app.poruch.android.feature.explore

import app.poruch.domain.ArtistHit
import app.poruch.domain.CatchWindow
import app.poruch.domain.EventCategory
import app.poruch.domain.CityResult
import app.poruch.domain.DistrictHit
import app.poruch.domain.Place
import app.poruch.shared.DateFilter
import app.poruch.shared.ExploreScreenState

data class ExploreState(
    val screen: ExploreScreenState = ExploreScreenState.Empty,
    val detent: SheetDetent = SheetDetent.PEEK,
    val sheet: ExploreSheet = ExploreSheet.NONE,
    val pendingArea: Area? = null,
    val locationDenied: Boolean = false,
    val locatingNear: Boolean = false,
    val nearDenied: Boolean = false,
    val mapFailed: Boolean = false,
    val retryToken: Int = 0,
    val recenterToken: Int = 0,
    val undoFilters: FilterSnapshot? = null,
    val zoneDistricts: Set<Long> = emptySet(),
    /** Межі доріжки «Встигнути з», узяті раз, коли «Сьогодні» увімкнули; null — доріжки нема. */
    val catchWindow: CatchWindow? = null
)

data class FilterSnapshot(
    val date: DateFilter,
    val category: EventCategory?,
    val available: Boolean
)

data class Area(val south: Double, val west: Double, val north: Double, val east: Double)

enum class ExploreSheet { NONE, FILTERS, CITY, DISTRICTS, PLACES }

enum class SheetDetent { PEEK, HALF, FULL }

sealed interface ExploreIntent {
    data class Search(val text: String) : ExploreIntent
    data class PickDate(val filter: DateFilter) : ExploreIntent
    data class PickCategory(val category: EventCategory?) : ExploreIntent
    data class OnlyAvailable(val value: Boolean) : ExploreIntent
    data object ResetFilters : ExploreIntent
    data object UndoReset : ExploreIntent

    data class AreaMoved(val area: Area?) : ExploreIntent
    data class Viewport(val area: Area) : ExploreIntent
    data object SearchHere : ExploreIntent
    data object Recenter : ExploreIntent
    data class MapFailed(val failed: Boolean) : ExploreIntent
    data object RetryMap : ExploreIntent
    data object Retry : ExploreIntent

    data class SelectEvent(val id: String) : ExploreIntent
    data class FocusEvent(val id: String) : ExploreIntent
    data class SelectStack(val ids: List<String>) : ExploreIntent
    data class FocusPlace(val place: Place) : ExploreIntent
    /** [from]: `map`, `list` або `search`. */
    data class OpenCard(val id: String, val from: String) : ExploreIntent
    data object CloseCard : ExploreIntent
    data class ShowPlaces(val on: Boolean) : ExploreIntent
    data object ToggleFollowCard : ExploreIntent
    data class OpenCardEvent(val id: String) : ExploreIntent
    data object CardSite : ExploreIntent
    data object CardCall : ExploreIntent
    data object CardRoute : ExploreIntent
    data object CardClosed : ExploreIntent
    data class SelectDistrict(val hit: DistrictHit) : ExploreIntent
    data class PickDistrict(val hit: DistrictHit) : ExploreIntent
    data class ToggleDistrictZone(val hit: DistrictHit) : ExploreIntent
    data object ClearDistrict : ExploreIntent
    data object WholeCity : ExploreIntent
    data class OpenArtist(val artist: ArtistHit) : ExploreIntent
    data object ClearStack : ExploreIntent
    data object ToggleFollowStack : ExploreIntent
    data class OpenEvent(val id: String) : ExploreIntent
    data class LoadMore(val upTo: Int) : ExploreIntent
    data class ToggleSaved(val id: String) : ExploreIntent
    data object CreateEvent : ExploreIntent

    data class ShowSheet(val sheet: ExploreSheet) : ExploreIntent
    data class SetDetent(val detent: SheetDetent) : ExploreIntent
    data class ToggleCategory(val category: EventCategory) : ExploreIntent

    data class SearchCity(val query: String) : ExploreIntent
    data class SelectCity(val city: CityResult) : ExploreIntent
    data object RequestLocation : ExploreIntent
    data class LocatedAt(val name: String, val latitude: Double, val longitude: Double) :
        ExploreIntent

    data object LocationDenied : ExploreIntent
    data object ToggleNear : ExploreIntent
    data class NearAt(val latitude: Double, val longitude: Double, val accuracy: Double) :
        ExploreIntent

    data object NearUnavailable : ExploreIntent
    /** Хвилини від півночі з доріжки; null — доріжка зникла, знову «від зараз». */
    data class CatchFrom(val minutes: Int?) : ExploreIntent
    data object DismissNearDenied : ExploreIntent
    data object OpenLocationSettings : ExploreIntent
}

sealed interface ExploreEffect {
    data class OpenDetail(val id: String) : ExploreEffect
    data class OpenArtist(val id: String) : ExploreEffect
    data object CreateEvent : ExploreEffect
    data object SignIn : ExploreEffect
    data object AskLocationPermission : ExploreEffect
    data object LocateNear : ExploreEffect
    data object OpenLocationSettings : ExploreEffect
    data class OpenLink(val url: String) : ExploreEffect
    data class Dial(val phone: String) : ExploreEffect
    data class OpenMaps(val place: Place) : ExploreEffect
    data class ReportClosed(val place: Place) : ExploreEffect
}
