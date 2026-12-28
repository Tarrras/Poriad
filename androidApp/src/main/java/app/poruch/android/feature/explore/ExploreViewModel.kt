package app.poruch.android.feature.explore

import androidx.lifecycle.viewModelScope
import app.poruch.android.mvi.MviViewModel
import app.poruch.domain.CityResult
import app.poruch.domain.Zone
import app.poruch.shared.DateFilter
import app.poruch.shared.ExplorePresenter
import app.poruch.shared.PoruchApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class ExploreViewModel(private val app: PoruchApp) :
    MviViewModel<ExploreState, ExploreIntent, ExploreEffect>(ExploreState()) {
    private val presenter = ExplorePresenter(app, viewModelScope)
    private var arrivals = 0

    init {
        viewModelScope.launch {
            presenter.state.collect { screen ->
                // Свіжа видача — мапа вже показує цю область: «Шукати тут» зникає.
                val freshIndex = screen.indexVersion != state.value.screen.indexVersion
                // «Усі N» з головної: камера, шторки й «Шукати тут» — з чистого аркуша. Перше значення — те, що було до
                // моделі (свіжа модель уже чиста), тож його не рахуємо.
                val arrived = arrivals != 0 && screen.arrivals != arrivals
                arrivals = screen.arrivals
                // Новий район: шторку вниз, щоб видно було його межу. Камеру ставить мапа.
                val district = screen.district
                val newDistrict = district != null && district != state.value.screen.district
                // Картка зі списку, пошуку чи «Ви стежите»: мапа їде до кільця, шторка не має його накривати.
                val toCard = screen.openCard != null && screen.cardFocus != state.value.screen.cardFocus
                val window = if (screen.dateFilter == DateFilter.TODAY) state.value.catchWindow ?: screen.catchWindow else null
                reduce {
                    if (arrived) copy(
                        screen = screen, detent = SheetDetent.PEEK, sheet = ExploreSheet.NONE,
                        pendingArea = null, recenterToken = recenterToken + 1, catchWindow = window
                    ) else if (newDistrict) copy(
                        screen = screen, detent = SheetDetent.PEEK, sheet = ExploreSheet.NONE, pendingArea = null, catchWindow = window
                    ) else if (toCard) copy(screen = screen, detent = SheetDetent.PEEK, sheet = ExploreSheet.NONE, catchWindow = window)
                    else copy(screen = screen, pendingArea = if (freshIndex) null else pendingArea, catchWindow = window)
                }
            }
        }
        viewModelScope.launch {
            app.state.map { shared -> shared.zones.mapNotNullTo(HashSet()) { (it as? Zone.Area)?.districtId } }
                .distinctUntilChanged().collect { ids -> reduce { copy(zoneDistricts = ids) } }
        }
    }

    private val screen get() = state.value.screen

    override fun onIntent(intent: ExploreIntent) {
        // Пошук, область і місто виводять із закладу в місто. Фільтри — ні: вони звужують його події (ExplorePresenter).
        when (intent) {
            is ExploreIntent.Search, ExploreIntent.SearchHere,
            ExploreIntent.Recenter, is ExploreIntent.SelectCity -> presenter.resetStack()
            else -> Unit
        }
        when (intent) {
            is ExploreIntent.Search -> app.setSearchText(intent.text)
            is ExploreIntent.PickDate -> app.setDateFilter(intent.filter)
            is ExploreIntent.PickCategory -> app.setCategory(intent.category)
            is ExploreIntent.OnlyAvailable -> app.setOnlyAvailable(intent.value)
            ExploreIntent.ResetFilters -> {
                val before = FilterSnapshot(screen.dateFilter, screen.category, screen.onlyAvailable)
                apply(FilterSnapshot(DateFilter.ANY, null, false))
                reduce { copy(undoFilters = before) }
                viewModelScope.launch {
                    delay(UNDO_MS)
                    reduce { if (undoFilters === before) copy(undoFilters = null) else this }
                }
            }
            ExploreIntent.UndoReset -> state.value.undoFilters?.let { before ->
                reduce { copy(undoFilters = null) }
                apply(before)
            }

            is ExploreIntent.AreaMoved -> reduce { copy(pendingArea = intent.area) }
            is ExploreIntent.CatchFrom -> {
                val window = state.value.catchWindow
                if (intent.minutes == null || window == null) presenter.catchFrom(null) else presenter.catchAt(window, intent.minutes)
            }
            is ExploreIntent.Viewport -> intent.area.let { presenter.viewport(it.south, it.west, it.north, it.east) }
            ExploreIntent.SearchHere -> {
                state.value.pendingArea?.let { app.searchArea(it.south, it.west, it.north, it.east) }
                reduce { copy(pendingArea = null) }
            }
            ExploreIntent.Recenter -> {
                app.dismissEvent()
                reduce { copy(recenterToken = recenterToken + 1) }
            }
            is ExploreIntent.MapFailed -> reduce { copy(mapFailed = intent.failed) }
            ExploreIntent.Retry -> app.refresh()
            ExploreIntent.RetryMap -> reduce { copy(mapFailed = false, retryToken = retryToken + 1) }

            is ExploreIntent.SelectEvent -> app.selectEvent(intent.id)
            is ExploreIntent.FocusEvent -> {
                reduce { copy(detent = SheetDetent.PEEK, sheet = ExploreSheet.NONE) }
                presenter.focusEvent(intent.id)
            }
            is ExploreIntent.SelectStack -> presenter.showStack(intent.ids)
            is ExploreIntent.FocusPlace -> {
                reduce { copy(detent = SheetDetent.PEEK, sheet = ExploreSheet.NONE) }
                presenter.focusPlace(intent.place)
            }
            is ExploreIntent.OpenCard -> presenter.openCard(intent.id, intent.from)
            ExploreIntent.CloseCard -> presenter.closeCard()
            is ExploreIntent.ShowPlaces -> presenter.showPlaces(intent.on)
            ExploreIntent.ToggleFollowCard -> if (!presenter.toggleFollowCard()) send(ExploreEffect.SignIn)
            is ExploreIntent.OpenCardEvent -> {
                app.selectEvent(intent.id, "place_card")
                send(ExploreEffect.OpenDetail(intent.id))
            }
            ExploreIntent.CardSite -> screen.openCard?.card?.link?.let { presenter.cardLink("site"); send(ExploreEffect.OpenLink(it)) }
            ExploreIntent.CardCall -> screen.openCard?.card?.phone?.let { presenter.cardLink("call"); send(ExploreEffect.Dial(it)) }
            ExploreIntent.CardRoute -> screen.openCard?.card?.let { presenter.cardLink("route"); send(ExploreEffect.OpenMaps(it.place)) }
            ExploreIntent.CardClosed -> screen.openCard?.card?.let { send(ExploreEffect.ReportClosed(it.place)) }
            is ExploreIntent.SelectDistrict -> presenter.selectDistrict(intent.hit)
            is ExploreIntent.PickDistrict -> presenter.pickDistrict(intent.hit)
            is ExploreIntent.ToggleDistrictZone -> app.toggleDistrictZone(intent.hit.district, "map")
            ExploreIntent.ClearDistrict -> presenter.clearDistrict()
            ExploreIntent.WholeCity -> presenter.showWholeCity()
            is ExploreIntent.OpenArtist -> {
                app.openArtist(intent.artist.id, intent.artist.name, intent.artist.kind)
                send(ExploreEffect.OpenArtist(intent.artist.id))
            }
            ExploreIntent.ClearStack -> presenter.clearStack()
            ExploreIntent.ToggleFollowStack -> if (!presenter.toggleFollowStack()) send(ExploreEffect.SignIn)
            is ExploreIntent.OpenEvent -> {
                app.selectEvent(intent.id, "map")
                send(ExploreEffect.OpenDetail(intent.id))
            }
            // Довантажуємо голову звуженого списку: `loadMore` по індексу під фільтром її не дістає.
            is ExploreIntent.LoadMore -> presenter.loadHead(intent.upTo)
            is ExploreIntent.ToggleSaved -> app.toggleSaved(intent.id)
            ExploreIntent.CreateEvent -> { app.createStarted("map"); send(ExploreEffect.CreateEvent) }

            is ExploreIntent.ShowSheet -> reduce { copy(sheet = intent.sheet) }
            is ExploreIntent.SetDetent -> reduce { copy(detent = intent.detent) }
            is ExploreIntent.ToggleCategory -> presenter.toggleCategory(intent.category)

            is ExploreIntent.SearchCity -> app.searchCity(intent.query)
            is ExploreIntent.SelectCity -> {
                app.selectCity(intent.city)
                reduce { copy(sheet = ExploreSheet.NONE) }
            }
            ExploreIntent.RequestLocation -> {
                reduce { copy(locationDenied = false) }
                send(ExploreEffect.AskLocationPermission)
            }
            is ExploreIntent.LocatedAt -> app.followLocation(CityResult(intent.name, intent.latitude, intent.longitude))
            ExploreIntent.LocationDenied -> reduce { copy(locationDenied = true) }
            ExploreIntent.ToggleNear -> if (screen.nearMe || state.value.locatingNear) {
                reduce { copy(locatingNear = false) }
                presenter.clearNearMe()
            } else {
                reduce { copy(locatingNear = true) }
                send(ExploreEffect.LocateNear)
            }
            // Лише перше положення після тапу: пізніший вимір порядок не смикає.
            is ExploreIntent.NearAt -> if (state.value.locatingNear) {
                reduce { copy(locatingNear = false) }
                presenter.nearMe(intent.latitude, intent.longitude, intent.accuracy)
            }
            ExploreIntent.NearUnavailable -> if (state.value.locatingNear) {
                reduce { copy(locatingNear = false, nearDenied = true) }
                presenter.nearMeUnavailable()
            }
            ExploreIntent.DismissNearDenied -> reduce { copy(nearDenied = false) }
            ExploreIntent.OpenLocationSettings -> {
                reduce { copy(nearDenied = false) }
                send(ExploreEffect.OpenLocationSettings)
            }
        }
    }

    // Лише те, що відрізняється: кожен зайвий виклик — ще один запит до сервера.
    private fun apply(target: FilterSnapshot) {
        if (screen.dateFilter != target.date) app.setDateFilter(target.date)
        if (screen.category != target.category) app.setCategory(target.category)
        if (screen.onlyAvailable != target.available) app.setOnlyAvailable(target.available)
    }

    private companion object {
        const val UNDO_MS = 6_000L
    }
}
