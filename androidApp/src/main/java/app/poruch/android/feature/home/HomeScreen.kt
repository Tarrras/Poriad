package app.poruch.android.feature.home

import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.semantics.heading
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.feature.collection.CollectionEntries
import app.poruch.android.feature.explore.CitySearchSheet
import app.poruch.android.feature.wallet.TodayTickets
import app.poruch.android.ui.*

@Composable
fun HomeScreen(state: HomeState, onIntent: (HomeIntent) -> Unit) {
    val colors = Poruch.colors
    val focus = LocalFocusManager.current
    // На рівні екрана, а не в шапці: шапка — елемент лінивого списку, і після прокрутки її обробник зникав, а «Назад»
    // закривав застосунок.
    BackHandler(state.searchMode) { focus.clearFocus(); onIntent(HomeIntent.CancelSearch) }
    PullToRefresh(
        state.refreshing,
        { onIntent(HomeIntent.Refresh) },
        Modifier
            .fillMaxSize()
            .background(colors.canvas),
        underStatusBar = true
    ) {
        if (state.searchMode) SearchHome(state, onIntent) else Worlds(state, onIntent)
        StatusBarBand()
    }
    if (state.citySheet) CitySearchSheet(
        state.screen.cityName, state.screen.cities, { onIntent(HomeIntent.SearchCity(it)) },
        { onIntent(HomeIntent.SwitchCity(it)) }, { onIntent(HomeIntent.ShowCitySheet(false)) }
    )
}

/** Два світи (превʼю v3): місто й пошук, перемикач «Афіша» / «Від людей» і сторінки, що їдуть за ним. */
@Composable
private fun Worlds(state: HomeState, onIntent: (HomeIntent) -> Unit) {
    val pager = rememberPagerState { 2 }
    val lists = List(2) { rememberLazyListState() }
    LaunchedEffect(pager) { HomeScrollToTop.requests.collect { lists[pager.currentPage].animateScrollToItem(0) } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        CityRow(state, onIntent)
        WorldTabs(pager, state.screen.openRooms + state.screen.postCount)
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.Top, key = { it }) { page ->
            if (page == AFISHA) AfishaWorld(state, onIntent, lists[AFISHA])
            else PeopleWorld(state, onIntent, lists[PEOPLE], active = pager.settledPage == PEOPLE)
        }
    }
}

@Composable
private fun CityRow(state: HomeState, onIntent: (HomeIntent) -> Unit) {
    val colors = Poruch.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.page)
            .padding(top = Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f)) { Row(
            Modifier
                .coachTarget(CoachTip.CITY)
                .clickable(onClickLabel = stringResource(R.string.city_search), role = Role.Button) {
                    onIntent(HomeIntent.ShowCitySheet(true))
                }
                .semantics { heading() }
                .heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                state.screen.cityName.ifBlank { stringResource(R.string.home_title) },
                Modifier.weight(1f, fill = false),
                style = PoruchType.section.copy(fontSize = 24.sp, lineHeight = 26.sp, color = colors.ink),
                overflow = TextOverflow.Ellipsis,
                maxLines = 1
            )
            Icon(PoruchIcons.chevronDown, null, Modifier.size(18.dp), tint = colors.inkSecondary)
        } }
        IconPill(PoruchIcons.search, stringResource(R.string.home_search_action)) { onIntent(HomeIntent.EnterSearch) }
    }
}

@Composable
private fun AfishaWorld(state: HomeState, onIntent: (HomeIntent) -> Unit, list: LazyListState) {
    val screen = state.screen
    val columns = (if (LocalWideLayout.current) 3 else 2) - if (stackedHome()) 1 else 0
    val day = screen.daySelected
    val dayEvents = remember(screen.day) { screen.day.map { it.event } }
    val tripShown = lateCardShown(screen.trip != null, "trip", TRIP_ITEM, list)
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = tabBarClearancePadding(top = 0.dp)) {
        // Ключі верху сталі, навіть порожні: день приходить пізніше за «Ваше», і список, що тримається за перший
        // видимий ключ, лишив би його над екраном.
        item(key = "today-tickets") {
            if (screen.todayTickets.isNotEmpty()) TodayTickets(
                screen.todayTickets, Modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.lg)
            )
        }
        // Один лоадер до `ready`: секції, що приходили по черзі, штовхали одна одну.
        if (!screen.ready) item(key = "first-load") {
            Box(Modifier.fillMaxWidth().padding(Spacing.section), contentAlignment = Alignment.Center) { PoruchLoader() }
        } else {
            // Вхід у «Підбірку» — завжди перший: пуш бачить не кожен (docs/digest-screen.md, В5).
            item(key = "collections") {
                if (screen.collections.isNotEmpty()) CollectionEntries(
                    screen.collections, stackedHome(), Modifier.padding(horizontal = Spacing.page).padding(top = 6.dp, bottom = 14.dp)
                ) { onIntent(HomeIntent.OpenCollection(it)) }
            }
            item(key = "day-chips") {
                if (day != null && screen.dayChips.isNotEmpty()) DayChips(
                    screen.dayChips, day, { onIntent(HomeIntent.SelectDay(it)) }, Modifier.padding(top = 2.dp)
                )
            }
            item(key = "day") {
                if (day != null && dayEvents.isNotEmpty()) DayPanel(
                    day, screen.dayCount, dayEvents, { onIntent(HomeIntent.OpenEvent(it, "home_day")) },
                    { onIntent(HomeIntent.ShowDayOnMap(day)) }, Modifier.padding(top = 14.dp)
                )
            }
            item(key = "yours") { PersonalSection(state, onIntent) }
            // Елемент є й порожній: дошка приходить пізніше, і сталий ключ не дає списку стрибнути.
            item(key = "trip") {
                screen.trip?.takeIf { tripShown }?.let { entry ->
                    HomeTrip(entry, Modifier.padding(horizontal = Spacing.page).padding(top = 30.dp)) {
                        onIntent(HomeIntent.OpenTrips(entry.saturday))
                    }
                }
            }
            // Одразу над «У місті»: тап по жанру тут-таки міняє порядок карток під плитками.
            if (screen.genres.isNotEmpty()) item(key = "genres") {
                GenreSection(screen.genres, screen.genresPicked, { onIntent(HomeIntent.ToggleInterest(it)) }, Modifier.padding(top = 30.dp))
            }
            cityFeed(state, onIntent, columns)
        }
    }
}

/** Місце картки поїздки: today-tickets, collections, day-chips, day, yours — перед нею. */
private const val TRIP_ITEM = 5

/**
 * Картка, що приїхала після стрічки, зʼявляється лише коли список на самому верху або її місце нижче видимого:
 * інакше вона зсуне те, на що людина дивиться. Показана вже не ховається від прокрутки.
 */
@Composable
private fun lateCardShown(arrived: Boolean, key: String, index: Int, list: LazyListState): Boolean {
    var shown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(arrived, list) {
        if (!arrived) shown = false
        else if (!shown) {
            snapshotFlow {
                val info = list.layoutInfo
                val last = info.visibleItemsInfo.lastOrNull()
                last != null && (!list.canScrollBackward || last.index < index ||
                    info.visibleItemsInfo.any { it.key == key && it.offset >= info.viewportEndOffset })
            }.first { it }
            shown = true
        }
    }
    return shown && arrived
}

/**
 * Спершу зустрічі, що збирають зараз, і «Усі N»; віяло «Зібрати своїх» — під ними (власник 16.12: анімацію нема сенсу
 * щоразу показувати першою). Нема зустрічей — віяло саме й зверху.
 */
@Composable
private fun PeopleWorld(state: HomeState, onIntent: (HomeIntent) -> Unit, list: LazyListState, active: Boolean) {
    val screen = state.screen
    val meetups = screen.withWhomPending || screen.openRooms > 0 || screen.listedRooms > 0
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = tabBarClearancePadding(top = 0.dp)) {
        if (screen.openRooms > 0) item(key = "people-count") {
            PeopleCount(screen.openRooms, Modifier.padding(horizontal = Spacing.page).padding(top = 14.dp, bottom = 14.dp))
        }
        if (screen.withWhomPending) item(key = "people-loading") {
            Box(Modifier.fillMaxWidth().padding(Spacing.section), contentAlignment = Alignment.Center) { PoruchLoader() }
        }
        items(screen.people, key = { "people:" + it.event.id }) { entry ->
            val id = entry.event.id
            PeopleTicket(entry.event, null, Modifier.padding(horizontal = Spacing.page).padding(bottom = 12.dp)) {
                onIntent(HomeIntent.OpenEvent(id, "home_people"))
            }
        }
        items(screen.company, key = { "company:" + it.event.id }) { entry ->
            val id = entry.event.id
            PeopleTicket(entry.event, entry.count, Modifier.padding(horizontal = Spacing.page).padding(bottom = 12.dp)) {
                onIntent(HomeIntent.OpenEvent(id, "home_company"))
            }
        }
        if (screen.moreRooms) item(key = "people-all") {
            SecondaryButton(
                if (screen.listedRooms == 0) stringResource(R.string.find_on_map) else stringResource(R.string.home_all_count, screen.openRooms),
                { onIntent(HomeIntent.ShowPeopleOnMap) },
                Modifier.padding(horizontal = Spacing.page).padding(top = Spacing.sm).fillMaxWidth()
            )
        }
        if (screen.postMoods.isNotEmpty()) item(key = "posts") {
            // Решта карток анонсів — щоб плитки знали ціни.
            LaunchedEffect(Unit) { onIntent(HomeIntent.ShowMorePosts) }
            PostMoods(
                screen.postMoods, screen.postMood, screen.postCount, Modifier.padding(top = if (meetups) 34.dp else 14.dp),
                onSelect = { onIntent(HomeIntent.SelectPostMood(it)) }
            ) {
                PostsRail(
                    screen.posts, screen.savedIds, { onIntent(HomeIntent.ShowMorePosts) }, { onIntent(HomeIntent.ToggleSaved(it)) }
                ) { id -> onIntent(HomeIntent.OpenEvent(id, "home_post")) }
            }
        }
        item(key = "people-panel") {
            PeoplePanel(
                active, { onIntent(HomeIntent.CreateEvent("home_people")) },
                Modifier.padding(top = if (meetups || screen.postMoods.isNotEmpty()) 30.dp else 2.dp)
            )
        }
        if (!screen.signedIn) item(key = "guest") { GuestLoginRow(onIntent) }
    }
}

// Повторний тап «Головна» в таббарі (`MainActivity`).
object HomeScrollToTop {
    private val flow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val requests: kotlinx.coroutines.flow.Flow<Unit> = flow
    fun request() { flow.tryEmit(Unit) }
}
