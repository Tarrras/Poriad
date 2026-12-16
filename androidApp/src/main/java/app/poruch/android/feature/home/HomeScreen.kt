package app.poruch.android.feature.home

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import app.poruch.domain.EventCategory
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.semantics.heading
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.Context
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit
import androidx.compose.ui.tooling.preview.Preview
import app.poruch.android.DECK_WEEK
import app.poruch.android.SAVE_ASKED
import app.poruch.android.PROMPTS
import app.poruch.android.LaunchSplash
import app.poruch.android.R
import app.poruch.shared.PoruchApp
import org.koin.compose.koinInject
import app.poruch.android.feature.explore.CitySearchSheet
import app.poruch.android.feature.explore.SEARCH_SETTLE_MS
import app.poruch.android.feature.explore.dateFilters
import app.poruch.android.feature.wallet.TodayTickets
import app.poruch.android.platform.openInMaps
import app.poruch.android.ui.*
import app.poruch.domain.CityResult
import app.poruch.domain.Event
import app.poruch.domain.FeedEntry
import app.poruch.domain.FeedFilter
import app.poruch.domain.FeedFilterKind
import app.poruch.domain.FeedSource
import app.poruch.domain.HomeRules
import app.poruch.domain.RadarDate
import java.time.LocalDate
import java.time.ZoneId
import app.poruch.shared.DateFilter
import app.poruch.shared.PersonalRow
import kotlinx.coroutines.delay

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

@Composable
private fun SearchHome(state: HomeState, onIntent: (HomeIntent) -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(list) { HomeScrollToTop.requests.collect { list.animateScrollToItem(0) } }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.statusBarsPadding()) { SearchHeader(state, onIntent) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = tabBarClearancePadding(top = 0.dp)) {
            item(key = "search") {
                Column(
                    Modifier.padding(top = Spacing.xxl),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xxl)
                ) {
                    if (state.screen.searching) SearchResults(state, onIntent)
                    else EmptyState(
                        PoruchIcons.search, stringResource(R.string.search_hint_title),
                        if (state.screen.searchEverywhere || state.screen.cityName.isBlank()) stringResource(
                            R.string.search_hint_everywhere
                        )
                        else stringResource(R.string.search_hint_in_city, state.screen.cityName)
                    )
                }
            }
        }
    }
}

/** Два світи (превʼю v3): місто й пошук, перемикач «Афіша» / «Від людей» і сторінки, що їдуть за ним. */
@Composable
private fun Worlds(state: HomeState, onIntent: (HomeIntent) -> Unit) {
    val pager = rememberPagerState { 2 }
    val lists = List(2) { rememberLazyListState() }
    LaunchedEffect(pager) { HomeScrollToTop.requests.collect { lists[pager.currentPage].animateScrollToItem(0) } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        CityRow(state, onIntent)
        WorldTabs(pager, state.screen.openRooms)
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

/**
 * День «Афіші»: події обраного дня з уже завантаженої стрічки за правилом ядра ([HomeRules.apply]), за часом.
 * ponytail: число — з карток стрічки, а не з усього індексу міста; чесне число дня має дати спільний код.
 */
private class AfishaDay(
    val chips: List<FeedFilter>, val selected: FeedFilter, val events: List<Event>, val count: Int,
    val select: (FeedFilter) -> Unit
)

private const val DAY_RAIL = 8

@Composable
private fun afishaDay(screen: app.poruch.shared.HomeScreenState): AfishaDay {
    // «Усе» в макеті нема: день обрано завжди, з «Сьогодні».
    val chips = screen.timeChips.filter { it.kind != FeedFilterKind.ALL }
    var kind by rememberSaveable { mutableStateOf(FeedFilterKind.TODAY) }
    val selected = chips.firstOrNull { it.kind == kind } ?: chips.firstOrNull() ?: FeedFilter()
    val day = remember(screen.feed, selected) {
        if (selected.kind == FeedFilterKind.ALL) emptyList()
        else HomeRules.apply(screen.feed, selected, kotlin.time.Clock.System.now(), ZoneId.systemDefault().id)
            .map { it.event }.sortedBy { it.startInstant }
    }
    return AfishaDay(chips, selected, day.take(DAY_RAIL), day.size) { kind = it.kind }
}

@Composable
private fun AfishaWorld(state: HomeState, onIntent: (HomeIntent) -> Unit, list: LazyListState) {
    val screen = state.screen
    val columns = (if (LocalWideLayout.current) 3 else 2) - if (stackedHome()) 1 else 0
    val day = afishaDay(screen)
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
            item(key = "day-chips") {
                if (day.chips.isNotEmpty()) DayChips(day.chips, day.selected, day.select, Modifier.padding(top = 2.dp))
            }
            item(key = "day") {
                if (day.events.isNotEmpty()) DayPanel(
                    day.selected, day.count, day.events, { onIntent(HomeIntent.OpenEvent(it, "home_day")) },
                    { onIntent(HomeIntent.ShowDayOnMap(day.selected)) }, Modifier.padding(top = 14.dp)
                )
            }
            item(key = "yours") { PersonalSection(state, onIntent) }
            cityFeed(state, onIntent, columns, day.events.mapTo(HashSet()) { it.id })
        }
    }
}

@Composable
private fun PeopleWorld(state: HomeState, onIntent: (HomeIntent) -> Unit, list: LazyListState, active: Boolean) {
    val screen = state.screen
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = tabBarClearancePadding(top = 0.dp)) {
        item(key = "people-panel") {
            PeoplePanel(active, { onIntent(HomeIntent.CreateEvent("home_people")) }, Modifier.padding(top = 2.dp))
        }
        if (screen.withWhomPending) item(key = "people-loading") {
            Box(Modifier.fillMaxWidth().padding(Spacing.section), contentAlignment = Alignment.Center) { PoruchLoader() }
        }
        if (screen.openRooms > 0) item(key = "people-count") {
            PeopleCount(screen.openRooms, Modifier.padding(horizontal = Spacing.page).padding(top = 30.dp, bottom = 14.dp))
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
        if (screen.openRooms > screen.people.size + screen.company.size) item(key = "people-all") {
            SecondaryButton(
                stringResource(R.string.show_map), { onIntent(HomeIntent.ShowPeopleOnMap) },
                Modifier.padding(horizontal = Spacing.page).padding(top = Spacing.sm).fillMaxWidth()
            )
        }
        if (!screen.signedIn) item(key = "guest") { GuestLoginRow(onIntent) }
    }
}

@Composable
private fun SearchHeader(state: HomeState, onIntent: (HomeIntent) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.page)
            .padding(top = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        val focus = LocalFocusManager.current
        val cancel = { focus.clearFocus(); onIntent(HomeIntent.CancelSearch) }
        // Набране тримаємо тут, нагору — після паузи: текст зі стану презентера приходив на кадр пізніше, і швидкий
        // набір губив і переставляв літери.
        val shared = state.screen.searchText
        var text by rememberSaveable { mutableStateOf(shared) }
        var sent by rememberSaveable { mutableStateOf(shared) }
        LaunchedEffect(shared) {
            if (shared != sent) {
                sent = shared; text = shared
            }
        }
        LaunchedEffect(text) {
            if (text == sent) return@LaunchedEffect
            delay(SEARCH_SETTLE_MS)
            sent = text
            onIntent(HomeIntent.Search(text))
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PoruchSearchField(
                text, { text = it },
                when {
                    state.screen.searchEverywhere -> stringResource(R.string.home_search_everywhere)
                    state.screen.cityName.isBlank() -> stringResource(R.string.search_placeholder)
                    else -> stringResource(R.string.home_search_in_city, state.screen.cityName)
                },
                Modifier.weight(1f), autoFocus = true
            )
            GhostButton(stringResource(R.string.cancel), cancel)
        }
        SearchFilters(state, onIntent)
    }
}

@Composable
private fun SearchFilters(state: HomeState, onIntent: (HomeIntent) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.screen.cityName.isNotBlank()) PoruchChip(
                state.screen.cityName,
                !state.screen.searchEverywhere,
                { onIntent(HomeIntent.SearchEverywhere(false)) },
                PoruchIcons.pin
            )
            PoruchChip(
                stringResource(R.string.everywhere),
                state.screen.searchEverywhere,
                { onIntent(HomeIntent.SearchEverywhere(!state.screen.searchEverywhere)) },
                PoruchIcons.globe
            )
            dateFilters.forEach { (key, label) ->
                PoruchChip(stringResource(label), state.screen.searchDate == key, {
                    onIntent(HomeIntent.SearchDate(if (state.screen.searchDate == key) DateFilter.ANY else key))
                })
            }
            val category = state.screen.searchCategory
            PoruchChip(
                category?.let { stringResource(categoryLabel(it)) }
                    ?: stringResource(R.string.category_single),
                category != null,
                { picking = true },
                dot = category,
                trailingIcon = PoruchIcons.chevronDown
            )
        }
    }
    if (picking) CategoryPickerSheet(state.screen.searchCategory, { picking = false }) {
        onIntent(
            HomeIntent.SearchCategory(it)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryPickerSheet(
    selected: EventCategory?,
    onDismiss: () -> Unit,
    onSelect: (EventCategory?) -> Unit
) {
    PoruchSheet(onDismiss) { sheet ->
        Column(
            Modifier
                .padding(horizontal = Spacing.page)
                .padding(bottom = Spacing.section),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg)
        ) {
            Text(
                stringResource(R.string.categories),
                style = PoruchType.brandTitle2,
                color = Poruch.colors.ink,
                modifier = Modifier.semantics { heading() })
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.lg)
            ) {
                categories.forEach { key ->
                    CategoryTile(
                        key,
                        selected == key
                    ) { sheet.close { onSelect(if (selected == key) null else key) } }
                }
            }
            SecondaryButton(
                stringResource(R.string.all_categories),
                { sheet.close { onSelect(null) } },
                Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun GuestLoginRow(onIntent: (HomeIntent) -> Unit) {
    val colors = Poruch.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.page)
            .minimumInteractiveComponentSize()
            .pressable(pressedScale = 1f) { onIntent(HomeIntent.OpenProfile) }
            .padding(horizontal = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Icon(PoruchIcons.lock, null, Modifier.size(14.dp), tint = colors.inkSecondary)
        Text(
            stringResource(R.string.guest_home_slim),
            style = MaterialTheme.typography.labelMedium,
            color = colors.inkSecondary,
            modifier = Modifier.weight(1f)
        )
        Icon(PoruchIcons.chevronRight, null, Modifier.size(16.dp), tint = colors.inkSecondary)
    }
}

// Поріг accessibility-розмірів iOS: рейка стає стовпцем, сітка — на колонку менше, постер — на всю ширину.
@Composable
private fun stackedHome() = LocalDensity.current.fontScale >= 1.5f

private val YourTile = 52.dp

@Composable
private fun PersonalSection(state: HomeState, onIntent: (HomeIntent) -> Unit) {
    val app = koinInject<PoruchApp>()
    val context = LocalContext.current
    val prompts = remember { context.getSharedPreferences(PROMPTS, Context.MODE_PRIVATE) }
    var opened by remember { mutableStateOf(prompts.getString(DECK_WEEK, null)) }
    var deckOpen by rememberSaveable { mutableStateOf(false) }
    val screen = state.screen
    val slots = screen.yours(opened != screen.deckWeek)
    if (deckOpen && screen.deck.isNotEmpty()) Dialog({ deckOpen = false }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DeckScreen(app, screen.deck) { deckOpen = false }
    }
    if (slots.isEmpty) return
    val now = kotlin.time.Clock.System.now()
    val zoneId = ZoneId.systemDefault().id
    val personal = screen.personal.take(slots.plans)
    val lead = personal.firstOrNull { HomeRules.isLead(it.event, it.chat != null || it.requests > 0, now, zoneId) }
    val inset = Modifier.padding(start = Spacing.lg + YourTile + Spacing.md)
    val rows = buildList<@Composable () -> Unit> {
        personal.filter { it !== lead }.forEach { row -> add { PlanRow(row, onIntent) } }
        if (slots.waiting) add { WaitingRow(screen.moreWaiting, onIntent) }
        if (slots.deck) add {
            YourRow(
                null, stringResource(R.string.deck_title), stringResource(R.string.deck_row_subtitle),
                onClick = {
                    // SAVE_ASKED: про сповіщення питає кінець стосу, а не перша закладка в ньому.
                    prompts.edit { putString(DECK_WEEK, screen.deckWeek); putBoolean(SAVE_ASKED, true) }
                    opened = screen.deckWeek
                    deckOpen = true
                },
                tile = { MiniTickets(MiniTicketsKind.Deck, listOf(EventCategory.FOOD, EventCategory.ART, EventCategory.MUSIC), side = YourTile) }
            ) { Chevron() }
        }
        screen.radarDates.take(slots.dates).forEach { date -> add { DateRow(date, onIntent) } }
        if (slots.follows) add {
            FollowsRow(screen.followLine(slots.dates), screen.followed, screen.newFollowEvents, screen.followNames.isEmpty()) {
                onIntent(HomeIntent.OpenFollows)
            }
        }
    }
    Column(
        Modifier.padding(horizontal = Spacing.page).padding(top = Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        SectionHeader(
            stringResource(R.string.home_yours),
            actionLabel = if (screen.personal.isEmpty()) null else stringResource(R.string.my_events),
            onAction = { onIntent(HomeIntent.OpenMyEvents) }
        )
        lead?.let { NextPlanCard(it, onIntent) }
        if (rows.isNotEmpty()) GroupedRows {
            rows.forEachIndexed { position, row ->
                if (position > 0) HairLine(inset)
                row()
            }
        }
    }
}

@Composable
private fun Chevron() = Icon(PoruchIcons.chevronRight, null, Modifier.size(18.dp), tint = Poruch.colors.inkTertiary)

private val RADAR_DAY = java.time.format.DateTimeFormatter.ofPattern("EE d.MM", java.util.Locale.forLanguageTag("uk"))

@Composable
private fun DateRow(date: RadarDate, onIntent: (HomeIntent) -> Unit) {
    val day = runCatching {
        java.time.OffsetDateTime.parse(date.event.startsAt).atZoneSameInstant(ZoneId.of(date.event.timeZone)).format(RADAR_DAY).uppercase()
    }.getOrNull()
    val id = date.event.eventId
    UnfoldSource(id, "radar", { onIntent(HomeIntent.OpenEvent(id, "radar")) }, bare = true) { source, open ->
        YourRow(
            day, date.event.displayTitle, date.artists.joinToString(", "),
            onClick = open,
            tile = {
                Box(
                    Modifier.size(YourTile).clip(Radius.sm).background(categoryGradient(date.event.category)),
                    contentAlignment = Alignment.Center
                ) { Icon(categoryIcon(date.event.category), null, Modifier.size(24.dp), tint = categoryInk(date.event.category)) }
            },
            modifier = source,
            brandTitle = true
        ) { Chevron() }
    }
}

@Composable
private fun YourTileIcon(icon: ImageVector) {
    val colors = Poruch.colors
    Box(
        Modifier
            .size(YourTile)
            .background(colors.surfaceMuted, Radius.sm),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = colors.ink)
    }
}

@Composable
private fun WaitingRow(count: Int, onIntent: (HomeIntent) -> Unit) {
    YourRow(
        overline = null,
        title = stringResource(R.string.home_waiting_more, count),
        subtitle = stringResource(R.string.home_waiting_more_hint),
        onClick = { onIntent(HomeIntent.OpenMyEvents) },
        tile = { YourTileIcon(PoruchIcons.chat) }
    ) {
        Icon(
            PoruchIcons.chevronRight,
            null,
            Modifier.size(18.dp),
            tint = Poruch.colors.inkTertiary
        )
    }
}

@Composable
private fun YourRow(
    overline: String?, title: String, subtitle: String?, onClick: () -> Unit,
    tile: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    chat: Pair<Int, () -> Unit>? = null,
    brandTitle: Boolean = false,
    trailing: @Composable () -> Unit = {}
) {
    val colors = Poruch.colors
    val stacked = stackedHome()
    val metaLines = if (stacked) 3 else 1
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) {}
                .pressable(pressedScale = 1f, onClick = onClick),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tile()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                overline?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkTertiary,
                        maxLines = metaLines,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    title,
                    style = if (brandTitle) PoruchType.brandTitle3 else MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                    maxLines = if (stacked) 4 else 2,
                    overflow = TextOverflow.Ellipsis
                )
                subtitle?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = metaLines,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (chat == null) trailing()
        }
        chat?.let { (count, open) ->
            val label = stringResource(R.string.home_chat_a11y, count)
            Box(
                Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .pressable(onClick = open)
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center
            ) { CountBadge(count) }
        }
    }
}

@Composable
private fun PlanRow(row: PersonalRow, onIntent: (HomeIntent) -> Unit) {
    val event = row.event
    val role = when {
        event.isCancelled -> stringResource(R.string.cancelled_short)
        event.hasEnded(kotlin.time.Clock.System.now()) -> null
        else -> event.listing?.let { listingStamp(it)?.first }
            ?: stringResource(if (row.organizing) R.string.home_role_organizer else R.string.going)
    }
    val detail = row.requests.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.requests_count, it, it) }
        ?: row.chat?.let { chat ->
            val body = chat.lastBody.replace('\n', ' ')
            if (body.isBlank()) pluralStringResource(R.plurals.chat_unread_count, chat.unread, chat.unread)
            else stringResource(R.string.home_chat_preview, chat.lastAuthorName.ifBlank { stringResource(R.string.chat_member) }, body)
        } ?: event.placeLabel
    val subtitle = listOfNotNull(role, detail.takeIf { it.isNotBlank() }).joinToString(" · ")
    UnfoldSource(event.id, "home_your", { onIntent(HomeIntent.OpenEvent(event.id, "home_your")) }, bare = true) { source, open ->
        YourRow(
            cardOverline(event, dateWords()),
            event.cardTitle,
            subtitle,
            onClick = open,
            tile = { EventImage(event, Modifier
                .size(YourTile)
                .clip(Radius.sm), glyphSize = 24.dp) },
            modifier = source,
            chat = row.chat?.takeIf { row.requests == 0 }?.let { it.unread to { onIntent(HomeIntent.OpenChat(event.id)) } },
            brandTitle = true
        ) { Chevron() }
    }
}

@Composable
private fun PlanButton(
    text: String,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
    onClick: () -> Unit
) {
    val colors = Poruch.colors
    val content = if (highlight) colors.onBrand else colors.ink
    Row(
        modifier
            .heightIn(min = 48.dp)
            .background(if (highlight) colors.brand else colors.brandContainer, ButtonShape)
            .clip(ButtonShape)
            .pressable(onClick = onClick)
            .padding(horizontal = Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon?.let { Icon(it, null, Modifier.size(16.dp), tint = content) }
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Найближчий план — горизонтальний квиток «Ваше» (превʼю v3): назва, де й ваша роль, живий відлік; під ним — карта,
 * чат і заявки.
 */
@Composable
private fun NextPlanCard(row: PersonalRow, onIntent: (HomeIntent) -> Unit) {
    val colors = Poruch.colors
    val context = LocalContext.current
    val event = row.event
    val open = { onIntent(HomeIntent.OpenEvent(event.id, "home_your")) }
    val words = dateWords()
    val (time, day) = remember(event, words) { stubParts(event, words, medium = true) }
    val countdown = rememberCountdown(event, withinDays = 7)
    val today = runCatching {
        java.time.Instant.parse(event.startsAt).atZone(ZoneId.systemDefault())
            .toLocalDate() == LocalDate.now()
    }.getOrDefault(false)
    val chat = row.chat
    val preview = chat?.takeIf { it.lastBody.isNotBlank() }?.let {
        stringResource(
            R.string.home_chat_preview,
            it.lastAuthorName.ifBlank { stringResource(R.string.chat_member) },
            it.lastBody.replace('\n', ' ')
        )
    }
    val role = when {
        event.isCancelled -> stringResource(R.string.cancelled_short)
        event.listing != null -> event.listing?.let { listingStamp(it)?.first }
        row.requests > 0 -> stringResource(R.string.home_requests_short, row.requests)
        row.organizing -> stringResource(R.string.home_role_organizer)
        else -> stringResource(R.string.going)
    }
    val until = countdown?.let { countdownText(it) }
    val upright = stackedHome()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        LiveTicket(
            ticketStub(event), stub = { StubClock(time, day, ticketPrint(event)) },
            Modifier
                .fillMaxWidth()
                .heightIn(min = 118.dp)
                .ticketSemantics(ticketA11yLabel(event, listOfNotNull(role, until, preview).joinToString(", ")), open)
                .pressable(role = null, shape = RoundedCornerShape(Corner.ticket), onClick = open),
            face = colors.surface
        ) {
            Column(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    event.cardTitle, style = PoruchType.section.copy(fontSize = 21.sp, lineHeight = 22.sp), color = colors.ink,
                    maxLines = if (upright) 4 else 2, overflow = TextOverflow.Ellipsis
                )
                val line = preview ?: listOfNotNull(
                    event.placeLabel.takeIf { it.isNotBlank() }, role?.replaceFirstChar { it.lowercase() }
                ).joinToString(" · ")
                if (line.isNotBlank()) Text(
                    line, style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary,
                    maxLines = if (upright) 3 else 2, overflow = TextOverflow.Ellipsis
                )
                countdown?.let {
                    Text(
                        countdownText(it).uppercase(), style = stubWord(14f, if (it.isHot) colors.hot else colors.inkSecondary),
                        maxLines = 1
                    )
                }
            }
        }
        // Три дії в ряд — без гліфів: на 360 dp з ними написи обрізались.
        val glyphs = row.requests == 0
        val buttons = @Composable { width: Modifier ->
            if (!event.addressLocked) PlanButton(
                stringResource(R.string.open_in_maps), PoruchIcons.directions.takeIf { glyphs }, width,
                highlight = today && !event.hasStarted(kotlin.time.Clock.System.now())
            ) { context.openInMaps(event) }
            PlanButton(
                if (chat != null) stringResource(
                    R.string.chat_short_unread,
                    chat.unread
                ) else stringResource(R.string.chat_short),
                PoruchIcons.chat.takeIf { glyphs }, width, highlight = chat != null
            ) { onIntent(HomeIntent.OpenChat(event.id)) }
            if (row.requests > 0) PlanButton(
                stringResource(R.string.home_requests_short, row.requests),
                null,
                width,
                highlight = true
            ) { onIntent(HomeIntent.OpenRequests(event.id)) }
        }
        if (LocalDensity.current.fontScale >= 1.3f) Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            buttons(Modifier.fillMaxWidth())
        } else Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) { buttons(Modifier.weight(1f)) }
    }
}

@Composable
private fun FollowsRow(names: List<String>, events: List<Event>, new: Int, artistsOnly: Boolean, onClick: () -> Unit) {
    val colors = Poruch.colors
    val lead = if (artistsOnly) 1 else 2
    val shown =
        if (names.isEmpty()) events.firstOrNull()?.displayTitle.orEmpty() else names.take(lead).joinToString(", ")
    YourRow(
        overline = null, title = stringResource(R.string.follows_title),
        subtitle = when {
            names.size <= lead -> shown
            artistsOnly -> "$shown " + pluralStringResource(R.plurals.home_follows_more_artists, names.size - lead, names.size - lead)
            else -> stringResource(R.string.home_follows_more, shown, names.size - lead)
        },
        onClick = onClick,
        tile = { YourTileIcon(PoruchIcons.bellActive) }
    ) {
        if (new > 0) StatusBadge(
            pluralStringResource(R.plurals.follows_new, new, new),
            BadgeTone.Accent
        )
        else Icon(PoruchIcons.chevronRight, null, Modifier.size(18.dp), tint = colors.inkTertiary)
    }
}

/** «У місті»: сітка квитків по два (три на широкому, один з великим шрифтом). [skip] — уже в рейці дня. */
private fun LazyListScope.cityFeed(
    state: HomeState, onIntent: (HomeIntent) -> Unit, columns: Int, skip: Set<String>
) {
    val feed = state.screen.feed.filter { it.event.id !in skip }
    when {
        feed.isNotEmpty() -> {
            item(key = "city") {
                Column(
                    Modifier.padding(top = 30.dp),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    if (state.screen.offline) OfflineNote(Modifier.padding(horizontal = Spacing.page))
                    SectionHeader(
                        stringResource(R.string.home_in_city),
                        Modifier.padding(horizontal = Spacing.page),
                        actionLabel = state.screen.totalFound.takeIf { it > 0 }
                            ?.let { stringResource(R.string.home_all_count, it) },
                        onAction = { onIntent(HomeIntent.ShowEverythingOnMap) }
                    )
                }
            }
            val rows = feed.take(state.feedLimit).chunked(columns)
            itemsIndexed(rows, key = { _, row -> row.first().event.id }, contentType = { _, _ -> "city-row" }) { _, row ->
                // Однакова висота (IntrinsicSize.Min): корінці сусідів на одній лінії.
                Row(
                    Modifier
                        .padding(horizontal = Spacing.page)
                        .padding(top = Spacing.md)
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    row.forEach { entry ->
                        val id = entry.event.id
                        CityTicket(
                            entry.event, id in state.screen.savedIds, { onIntent(HomeIntent.ToggleSaved(id)) },
                            Modifier.weight(1f).fillMaxHeight(), wide = columns == 1
                        ) { onIntent(HomeIntent.OpenEvent(id, "home_poster")) }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (feed.size > state.feedLimit) item(key = "more-feed") {
                SecondaryButton(
                    stringResource(R.string.show_more), { onIntent(HomeIntent.ShowMoreFeed) },
                    Modifier
                        .padding(horizontal = Spacing.page)
                        .padding(top = Spacing.xl)
                        .fillMaxWidth()
                )
            }
        }

        state.screen.loading -> item(key = "loading") {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(Spacing.section),
                contentAlignment = Alignment.Center
            ) { PoruchLoader() }
        }
        state.screen.offline -> item(key = "offline") {
            Box(Modifier.padding(top = Spacing.xxl)) {
                OfflineState(stringResource(R.string.offline_home_hint))
            }
        }

        state.screen.isEmpty -> item(key = "empty") {
            Box(Modifier.padding(top = Spacing.xxl)) {
                EmptyState(
                    PoruchIcons.compass,
                    stringResource(R.string.nothing_here),
                    stringResource(R.string.nothing_here_hint),
                    actionLabel = stringResource(R.string.find_on_map),
                    onAction = { onIntent(HomeIntent.OpenMap) }
                )
            }
        }
    }
}

@Composable
private fun SearchResults(state: HomeState, onIntent: (HomeIntent) -> Unit) {
    val colors = Poruch.colors
    state.screen.cityMatch?.let { city ->
        BannerCard(
            stringResource(R.string.home_switch_city, city.city),
            stringResource(R.string.home_switch_city_hint, state.screen.cityName),
            onClick = {
                onIntent(
                    HomeIntent.SwitchCity(
                        CityResult(
                            city.city,
                            city.latitude,
                            city.longitude
                        )
                    )
                )
            },
            modifier = Modifier.padding(horizontal = Spacing.page), icon = PoruchIcons.pin
        )
    }
    when {
        state.screen.isEmpty && state.screen.busy -> Box(
            Modifier
                .fillMaxWidth()
                .padding(Spacing.section), contentAlignment = Alignment.Center
        ) { PoruchLoader() }
        state.screen.isEmpty && !state.screen.searchEverywhere -> EmptyState(
            PoruchIcons.search,
            stringResource(R.string.nothing_found),
            stringResource(R.string.nothing_found_city_hint, state.screen.cityName),
            actionLabel = stringResource(R.string.search_everywhere),
            onAction = { onIntent(HomeIntent.SearchEverywhere(true)) }
        )
        state.screen.isEmpty -> EmptyState(
            PoruchIcons.search,
            stringResource(R.string.nothing_found),
            stringResource(R.string.nothing_found_hint)
        )

        else -> Column(
            Modifier
                .padding(horizontal = Spacing.page)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Spacing.xl)
        ) {
            val (localities, adminDistricts) = state.screen.districts.partition { it.district.isLocality }
            if (adminDistricts.isNotEmpty()) DistrictsGroup(adminDistricts) {
                onIntent(
                    HomeIntent.OpenDistrict(
                        it
                    )
                )
            }
            if (localities.isNotEmpty()) DistrictsGroup(
                localities,
                title = stringResource(R.string.search_localities_group)
            ) {
                onIntent(HomeIntent.OpenDistrict(it))
            }
            if (state.screen.results.isNotEmpty()) Column(
                verticalArrangement = Arrangement.spacedBy(
                    Spacing.sm
                )
            ) {
                GroupLabel(
                    stringResource(
                        R.string.search_events_group,
                        maxOf(state.screen.resultsTotal, state.screen.results.size)
                    ),
                    // Мапа шукає в межах міста, тож для «усюди» показала б інше.
                    actionLabel = if (state.screen.searchEverywhere) null else stringResource(R.string.on_map),
                    onAction = { onIntent(HomeIntent.ShowResultsOnMap) }
                )
                GroupedRows {
                    state.screen.results.take(state.resultsLimit)
                        .forEachIndexed { position, event ->
                            if (position > 0) HairLine(Modifier.padding(start = ResultRowInset))
                            UnfoldSource(event.id, "home_search", { onIntent(HomeIntent.OpenEvent(event.id, "home_search")) }, bare = true) { source, open ->
                                EventResultRow(
                                    event, source,
                                    waitlisted = event.id in state.screen.waitlistedIds,
                                    withCity = state.screen.searchEverywhere,
                                    onClick = open
                                )
                            }
                        }
                }
                if (state.screen.resultsIndexed > state.resultsLimit) SecondaryButton(
                    stringResource(R.string.show_more),
                    { onIntent(HomeIntent.ShowMoreResults) },
                    Modifier.fillMaxWidth()
                )
            }
            if (state.screen.places.isNotEmpty()) PlacesGroup(
                state.screen.places,
                state.screen.searchEverywhere
            ) { onIntent(HomeIntent.OpenPlace(it)) }
            if (state.screen.artists.isNotEmpty()) ArtistsGroup(state.screen.artists) {
                onIntent(
                    HomeIntent.OpenArtist(it)
                )
            }
        }
    }
}

// Повторний тап «Головна» в таббарі (`MainActivity`).
object HomeScrollToTop {
    private val flow = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val requests: kotlinx.coroutines.flow.Flow<Unit> = flow
    fun request() { flow.tryEmit(Unit) }
}

@Preview(widthDp = 360)
@Composable
private fun NextPlanPreview() = PoruchTheme(dark = false) {
    Column(Modifier.background(Poruch.colors.canvas).padding(Spacing.page), verticalArrangement = Arrangement.spacedBy(Spacing.xl)) {
        NextPlanCard(PersonalRow(PREVIEW_PLAN, null, 0, organizing = true)) {}
        NextPlanCard(PersonalRow(PREVIEW_PLAN.copy(id = "going", category = app.poruch.domain.EventCategory.MUSIC), null, 2, organizing = false)) {}
    }
}

@Preview(widthDp = 360)
@Composable
private fun NextPlanDarkPreview() = PoruchTheme(dark = true) {
    Column(Modifier.background(Poruch.colors.canvas).padding(Spacing.page), verticalArrangement = Arrangement.spacedBy(Spacing.xl)) {
        NextPlanCard(PersonalRow(PREVIEW_PLAN.copy(id = "cancelled", status = app.poruch.domain.EventStatus.CANCELLED), null, 0, organizing = false)) {}
        NextPlanCard(PersonalRow(PREVIEW_PLAN.copy(id = "requests"), null, 2, organizing = true)) {}
    }
}

@Preview(widthDp = 360, fontScale = 1.5f)
@Composable
private fun NextPlanLargeFontPreview() = PoruchTheme(dark = false) {
    Box(Modifier.background(Poruch.colors.canvas).padding(Spacing.page)) {
        NextPlanCard(PersonalRow(PREVIEW_PLAN, null, 0, organizing = false)) {}
    }
}

private val PREVIEW_PLAN = Event(
    id = "preview", title = "Вечір настільних ігор у «Протісто»", description = "", category = app.poruch.domain.EventCategory.GAMES,
    city = "Київ", address = "вул. Велика Васильківська, 5", startsAt = "2026-11-07T17:00:00Z", endsAt = "2026-11-07T20:00:00Z",
    timeZone = "Europe/Kyiv", status = app.poruch.domain.EventStatus.PUBLISHED, latitude = 50.44, longitude = 30.52
)
