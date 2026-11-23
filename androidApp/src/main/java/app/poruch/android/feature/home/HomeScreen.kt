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
    val columns = (if (LocalWideLayout.current) 3 else 2) - if (stackedHome()) 1 else 0
    PullToRefresh(
        state.refreshing,
        { onIntent(HomeIntent.Refresh) },
        Modifier
            .fillMaxSize()
            .background(colors.canvas),
        underStatusBar = true
    ) {
        // Проміжки — відступами самих блоків: вони різні всередині «У місті» й між зонами.
        Column(Modifier.fillMaxSize()) {
        if (state.searchMode) Box(Modifier.statusBarsPadding()) { Header(state, onIntent) }
        val list = rememberLazyListState()
        LaunchedEffect(list) { HomeScrollToTop.requests.collect { list.animateScrollToItem(0) } }
        val chipsStuck by remember {
            derivedStateOf {
                list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == FEED_CHIPS }
                    ?.let { list.firstVisibleItemIndex > it.index || (list.firstVisibleItemIndex == it.index && list.firstVisibleItemScrollOffset > 0) } == true
            }
        }
        // Чип із закріпленого ряду міняє сітку: гортаємо на її початок.
        LaunchedEffect(state.screen.feedFilter) {
            val chips = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == FEED_CHIPS }?.index ?: return@LaunchedEffect
            if (list.firstVisibleItemIndex > chips) list.animateScrollToItem(chips)
        }
        // statusBarsPadding на самому списку: інакше липкий ряд чипів прилипав би під годинник.
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().then(if (state.searchMode) Modifier else Modifier.statusBarsPadding()),
            state = list,
            contentPadding = tabBarClearancePadding(top = 0.dp)
        ) {
            if (!state.searchMode) item(key = "header") { Header(state, onIntent) }
            if (!state.searchMode && state.screen.timeChips.isNotEmpty()) item(key = "time") {
                FeedChips(state.screen.timeChips, state.screen.feedTime, onIntent, Modifier.padding(top = Spacing.sm))
            }
            if (state.searchMode) item(key = "search") {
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
            } else {
                if (state.screen.todayTickets.isNotEmpty()) item(key = "today-tickets") {
                    TodayTickets(state.screen.todayTickets, Modifier.padding(horizontal = Spacing.page).padding(top = Spacing.xxl))
                }
                // Один лоадер до `ready`: секції, що приходили по черзі, штовхали одна одну.
                if (!state.screen.ready) item(key = "first-load") {
                    Box(Modifier.fillMaxWidth().padding(Spacing.section), contentAlignment = Alignment.Center) { PoruchLoader() }
                } else {
                    val people = !state.screen.withWhomPending
                    if (people && state.screen.peopleFirst) item(key = "people") { PeopleSection(state, onIntent) }
                    item(key = "yours") { PersonalSection(state, onIntent) }
                    // Лямбдою: прочитане тут стає залежністю вмісту списку, а значення — з його ж виміру, тож у простої
                    // список перемірявся щокадру (~25 кадрів/с, ANR на 360-емуляторі). Читає сам ряд чипів.
                    cityFeed(state, onIntent, columns, peopleRows = people && !state.screen.peopleFirst) { chipsStuck }
                }
            }
        }
        }
        StatusBarBand()
    }
    if (state.citySheet) CitySearchSheet(
        state.screen.cityName, state.screen.cities, { onIntent(HomeIntent.SearchCity(it)) },
        { onIntent(HomeIntent.SwitchCity(it)) }, { onIntent(HomeIntent.ShowCitySheet(false)) }
    )
}

@Composable
private fun Header(state: HomeState, onIntent: (HomeIntent) -> Unit) {
    val colors = Poruch.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.page)
            .padding(top = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        if (!state.searchMode) Row(verticalAlignment = Alignment.CenterVertically) {
            // Назва в один рядок і дрібнішає до половини: у два рядки шеврон відставав від останнього слова.
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier
                        .coachTarget(CoachTip.CITY)
                        .clickable(
                            onClickLabel = stringResource(R.string.city_search),
                            role = Role.Button
                        ) {
                            onIntent(HomeIntent.ShowCitySheet(true))
                        }
                        .semantics { heading() }
                        .heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val title = PoruchType.brandDisplay.copy(color = colors.ink)
                    BasicText(
                        state.screen.cityName.ifBlank { stringResource(R.string.home_title) },
                        Modifier.weight(1f, fill = false),
                        style = title,
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 1,
                        autoSize = TextAutoSize.StepBased(title.fontSize * 0.5f, title.fontSize)
                    )
                    Icon(
                        PoruchIcons.chevronDown,
                        null,
                        Modifier.size(22.dp),
                        tint = colors.ink.copy(alpha = 0.6f)
                    )
                }
            }
            IconPill(
                PoruchIcons.search,
                stringResource(R.string.home_search_action)
            ) { onIntent(HomeIntent.EnterSearch) }
        } else {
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

// Як одна колонка сітки: третій квиток визирає з-за краю.
private val PeopleCardWidth = 176.dp

// Поріг accessibility-розмірів iOS: рейка стає стовпцем, сітка — на колонку менше, постер — на всю ширину.
@Composable
private fun stackedHome() = LocalDensity.current.fontScale >= 1.5f

@Composable
private fun PeopleSection(state: HomeState, onIntent: (HomeIntent) -> Unit) {
    Column(
        Modifier.padding(top = Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        SectionHeader(
            stringResource(R.string.home_with_whom), Modifier.padding(horizontal = Spacing.page),
            actionLabel = state.screen.openRooms.takeIf { it > 0 }
                ?.let { stringResource(R.string.home_all_count, it) },
            onAction = { onIntent(HomeIntent.ShowPeopleOnMap) }
        )
        // Квитки однакової висоти (IntrinsicSize.Min) — корінці стоять в одну лінію.
        val stacked = stackedHome()
        val cards: @Composable (Modifier) -> Unit = { size ->
            state.screen.people.forEach { entry ->
                val id = entry.event.id
                UnfoldSource(id, "home_people", { onIntent(HomeIntent.OpenEvent(id, "home_people")) }) { source, open ->
                    // Друкований: одна обкладинка 4:5 тягнула всю рейку до ~410 dp.
                    PosterCard(
                        entry.event,
                        entry.source,
                        id in state.screen.savedIds,
                        id in state.screen.waitlistedIds,
                        { onIntent(HomeIntent.ToggleSaved(id)) },
                        size.then(source),
                        showOrigin = false,
                        followName = entry.followName,
                        printedOnly = true,
                        onClick = open
                    )
                }
            }
            state.screen.company.forEach { entry ->
                val id = entry.event.id
                val because = pluralStringResource(R.plurals.company_reason, entry.count, entry.count)
                UnfoldSource(id, "home_company", { onIntent(HomeIntent.OpenEvent(id, "home_company")) }) { source, open ->
                    PosterCard(
                        entry.event, FeedSource.CITY,
                        id in state.screen.savedIds, id in state.screen.waitlistedIds,
                        { onIntent(HomeIntent.ToggleSaved(id)) },
                        size.then(source),
                        because = because,
                        printedOnly = true,
                        onClick = open
                    )
                }
            }
            CreateCard(onIntent, size, vertical = !stacked)
        }
        val railless = state.screen.people.isEmpty() && state.screen.company.isEmpty()
        if (!railless) {
            if (stacked) Column(
                Modifier.padding(horizontal = Spacing.page),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                // Висота за вмістом: вага поля під назвою в нескінченній висоті списку стиснула б його до нуля.
                cards(Modifier.fillMaxWidth().height(IntrinsicSize.Min))
            }
            else Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.page)
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                verticalAlignment = Alignment.Top
            ) { cards(Modifier.width(PeopleCardWidth).fillMaxHeight()) }
        }
        if (railless || !state.screen.signedIn) Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (railless) CreateCard(onIntent, Modifier.padding(horizontal = Spacing.page), vertical = false)
            if (!state.screen.signedIn) GuestLoginRow(onIntent)
        }
    }
}

@Composable
private fun PeopleRows(state: HomeState, onIntent: (HomeIntent) -> Unit, modifier: Modifier = Modifier.padding(top = Spacing.xxl)) {
    val fromPeople = stringResource(R.string.from_people)
    val entries = state.screen.people.map { Triple(it.event, "home_people", fromPeople) } +
        state.screen.company.map { Triple(it.event, "home_company", pluralStringResource(R.plurals.company_reason, it.count, it.count)) }
    Column(modifier.padding(horizontal = Spacing.page), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        if (entries.isNotEmpty()) GroupedRows {
            entries.forEachIndexed { position, (event, from, reason) ->
                if (position > 0) HairLine(Modifier.padding(start = ResultRowInset))
                UnfoldSource(event.id, from, { onIntent(HomeIntent.OpenEvent(event.id, from)) }, bare = true) { source, open ->
                    EventResultRow(event, source, waitlisted = event.id in state.screen.waitlistedIds, reason = reason, onClick = open)
                }
            }
        }
        CreateCard(onIntent, Modifier, vertical = false)
    }
}

@Composable
private fun CreateCard(onIntent: (HomeIntent) -> Unit, modifier: Modifier, vertical: Boolean) = CreateEventCard(
    stringResource(R.string.home_create_title), stringResource(R.string.home_create_subtitle),
    { onIntent(HomeIntent.CreateEvent("home_top")) }, modifier, vertical = vertical
)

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

@Composable
private fun NextPlanCard(row: PersonalRow, onIntent: (HomeIntent) -> Unit) =
    UnfoldSource(row.event.id, "home_next", { onIntent(HomeIntent.OpenEvent(row.event.id, "home_your")) }) { source, open ->
        NextPlanCard(row, source, open, onIntent)
    }

@Composable
private fun NextPlanCard(row: PersonalRow, modifier: Modifier, open: () -> Unit, onIntent: (HomeIntent) -> Unit) {
    val colors = Poruch.colors
    val context = LocalContext.current
    val event = row.event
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
    val listingState = event.listing?.let { listingStamp(it) }
    val stamp = when {
        event.isCancelled -> stringResource(R.string.cancelled_short) to BadgeTone.Danger
        listingState != null -> listingState
        row.requests > 0 -> stringResource(R.string.home_requests_short, row.requests) to BadgeTone.Accent
        row.organizing -> stringResource(R.string.home_role_organizer) to BadgeTone.Brand
        else -> stringResource(R.string.going) to BadgeTone.Success
    }
    // Штамп падає лише для нового плану й лише коли його видно над таббаром (на 360 × 640 квиток складається під ним).
    // Тоді ж пишемо id: повернення з деталей чи прокрутка — вже не новий план.
    val prompts = remember { context.getSharedPreferences(PROMPTS, Context.MODE_PRIVATE) }
    val fresh = remember(event.id) { prompts.getString(PLAN_STAMPED, null) != event.id }
    var seen by remember(event.id) { mutableStateOf(false) }
    // inView не прив'язаний до плану: новий план на тому самому місці видно одразу. Удар — лише коли сплеш пішов і над
    // головною нічого нема (RESUMED і вікно у фокусі, тобто без системного питання чи діалогу): інакше пройшов би під ними.
    var inView by remember { mutableStateOf(false) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val front = lifecycle.isAtLeast(Lifecycle.State.RESUMED) && LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(event.id, inView, LaunchSplash.gone, front) { if (inView && LaunchSplash.gone && front) seen = true }
    LaunchedEffect(event.id, seen) { if (seen) prompts.edit { putString(PLAN_STAMPED, event.id) } }
    val window = LocalWindowInfo.current.containerSize.height
    val density = LocalDensity.current
    // Верх самого таббара (56 + відступ), а не запас стрічки під ним. Широке вікно — таббар зліва.
    val bar = if (LocalWideLayout.current) 0.dp else 56.dp + Spacing.md
    val covered = with(density) { bar.toPx() } + WindowInsets.navigationBars.getBottom(density)
    // Прозорий до удару, щоб не стояв на місці до того, як упасти. У прев'ю — уже побачено.
    val waiting = fresh && !seen && !Poruch.reducedMotion && !LocalInspectionMode.current
    val upright = stackedHome()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Ticket(
            ticketStub(event),
            stub = { StubTime(event, row = upright) },
            modifier = Modifier.fillMaxWidth().then(if (upright) Modifier.height(IntrinsicSize.Min) else Modifier)
                .ticketSemantics(ticketA11yLabel(event, listOfNotNull(stamp.first, preview).joinToString(", ")), open),
            vertical = upright, stubLength = if (upright) 64.dp else 80.dp,
            radius = Corner.lg, surface = colors.surfaceRaised, onClick = open
        ) {
            Column(
                Modifier.padding(start = Spacing.lg, end = Spacing.md, top = Spacing.md, bottom = Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                SlamStamp(
                    stamp.first, stamp.second, key = event.id to seen, play = fresh && seen,
                    modifier = Modifier.align(Alignment.End).padding(top = Spacing.xs, end = Spacing.xs)
                        .onGloballyPositioned { place ->
                            val bounds = place.boundsInWindow()
                            inView = bounds.height >= place.size.height - 1 && bounds.bottom <= window - covered
                        }
                        .graphicsLayer { alpha = if (waiting) 0f else 1f }
                )
                Text(
                    event.cardTitle,
                    style = PoruchType.brandTitle2,
                    color = colors.ink,
                    maxLines = if (upright) 4 else 2,
                    overflow = TextOverflow.Ellipsis
                )
                (preview ?: event.placeLabel).takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkSecondary,
                        maxLines = if (upright) 3 else if (preview == null) 1 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        // Три дії в ряд — без гліфів: на 360 dp з ними написи обрізались.
        val glyphs = row.requests == 0
        val buttons = @Composable { width: Modifier ->
            PlanButton(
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

// Id плану, на який штамп уже падав.
private const val PLAN_STAMPED = "home_plan_stamped"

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

@Composable
private fun lane(source: FeedSource, followName: String?): String? = when (source) {
    FeedSource.FOR_YOU -> stringResource(R.string.picked_for_you)
    FeedSource.FOLLOWING -> followName?.let { stringResource(R.string.follow_via, it) }
        ?: stringResource(R.string.following)

    FeedSource.CITY -> null
}

private const val FEED_CHIPS = "feed-chips"

private fun LazyListScope.cityFeed(
    state: HomeState, onIntent: (HomeIntent) -> Unit, columns: Int, peopleRows: Boolean, chipsStuck: () -> Boolean
) {
    if (peopleRows && state.screen.feed.isEmpty()) item(key = "people") { PeopleRows(state, onIntent) }
    when {
        state.screen.feed.isNotEmpty() -> {
            val picks = state.screen.feed.take(HomeRules.HERO_COUNT)
            val rest = state.screen.feed.drop(HomeRules.HERO_COUNT)
            item(key = "city") {
                Column(
                    Modifier.padding(top = Spacing.xxl),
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
                    HeroPager(picks, state.screen.savedIds, onIntent)
                }
            }
            if (peopleRows) item(key = "people") { PeopleRows(state, onIntent, Modifier.padding(top = Spacing.xl, bottom = Spacing.sm)) }
            if (state.screen.chips.isNotEmpty()) stickyHeader(key = FEED_CHIPS) {
                Box(Modifier.fillMaxWidth().background(Poruch.colors.canvas).padding(top = Spacing.md, bottom = Spacing.sm)) {
                    FeedChips(state.screen.chips, state.screen.feedFilter, onIntent)
                    if (chipsStuck()) HairLine(Modifier.align(Alignment.BottomCenter).offset(y = Spacing.sm))
                }
            }
            val rows = rest.take(state.feedLimit).chunked(columns)
            itemsIndexed(rows, key = { _, pair -> pair.first().event.id }, contentType = { _, _ -> "poster-row" }) { index, pair ->
                // Однакова висота (IntrinsicSize.Min): корінці сусідів на одній лінії.
                Row(
                    Modifier
                        .padding(horizontal = Spacing.page)
                        .padding(top = if (index == 0 && state.screen.chips.isEmpty()) Spacing.xxl else Spacing.xl)
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    pair.forEach { entry ->
                        val id = entry.event.id
                        UnfoldSource(id, "home_poster", { onIntent(HomeIntent.OpenEvent(id, "home_poster")) }) { source, open ->
                            PosterCard(
                                entry.event,
                                entry.source,
                                id in state.screen.savedIds,
                                id in state.screen.waitlistedIds,
                                { onIntent(HomeIntent.ToggleSaved(id)) },
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .then(source),
                                followName = entry.followName,
                                onClick = open
                            )
                        }
                    }
                    repeat(columns - pair.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (rest.size > state.feedLimit) item(key = "more-feed") {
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
private fun FeedChips(chips: List<FeedFilter>, selected: FeedFilter, onIntent: (HomeIntent) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Spacing.page),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        chips.forEach { chip ->
            PoruchChip(
                feedChipLabel(chip),
                chip == selected,
                { onIntent(HomeIntent.SelectFeedFilter(chip)) },
                dot = chip.category
            )
        }
    }
}

@Composable
private fun feedChipLabel(chip: FeedFilter): String = when (chip.kind) {
    FeedFilterKind.TODAY -> stringResource(R.string.today)
    FeedFilterKind.TOMORROW -> stringResource(R.string.tomorrow)
    FeedFilterKind.WEEKEND -> stringResource(R.string.weekend)
    FeedFilterKind.FREE -> stringResource(R.string.listing_free)
    FeedFilterKind.CATEGORY -> chip.category?.let { stringResource(categoryLabel(it)) }
        ?: stringResource(R.string.feed_all)

    FeedFilterKind.ALL -> stringResource(R.string.feed_all)
}

@Composable
private fun HeroPager(
    picks: List<FeedEntry>,
    savedIds: List<String>,
    onIntent: (HomeIntent) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val pageWidth = if (picks.size > 1) maxWidth * 0.86f else maxWidth - Spacing.page * 2
        HorizontalPager(
            rememberPagerState { picks.size },
            contentPadding = PaddingValues(horizontal = Spacing.page),
            pageSpacing = Spacing.md,
            pageSize = PageSize.Fixed(pageWidth)
        ) { index ->
            val entry = picks[index]
            val id = entry.event.id
            val eyebrow = lane(entry.source, entry.followName)
            UnfoldSource(id, "home_hero", { onIntent(HomeIntent.OpenEvent(id, "home_hero")) }) { source, open ->
                EventHeroCard(
                    entry.event,
                    source,
                    eyebrow = eyebrow,
                    saved = id in savedIds,
                    onSave = { onIntent(HomeIntent.ToggleSaved(id)) },
                    onClick = open
                )
            }
        }
    }
}

@Composable
private fun PosterCard(
    // Подія й джерело окремо, а не `FeedEntry`: обгортка нова на кожну згортку стану, а екземпляр події
    // спільний стор зберігає — картка пропускає перескладання, поки не змінилась сама подія чи її стан.
    event: Event,
    source: FeedSource,
    saved: Boolean,
    waitlisted: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    showOrigin: Boolean = true,
    followName: String? = null,
    because: String? = null,
    printedOnly: Boolean = false,
    onClick: () -> Unit
) {
    val colors = Poruch.colors
    val state =
        if (event.gathering == null && !event.isCancelled) null else eventState(event, waitlisted)
    val laneLabel = lane(source, followName)
    val reason: Pair<String, ImageVector>? = when {
        because != null -> because to PoruchIcons.social
        source == FeedSource.FOLLOWING -> (followName
            ?: stringResource(R.string.following)) to PoruchIcons.bellActive

        laneLabel != null -> laneLabel to PoruchIcons.sparkle
        showOrigin && event.gathering != null -> stringResource(R.string.from_people) to PoruchIcons.social
        else -> null
    }
    val price =
        event.listing?.takeIf { event.gathering == null && (it.isFree == true || it.priceMin != null) }
            ?.let { listingPrice(it) } ?: peoplePrice(event)
    // Афіша завжди підписана джерелом (docs/event-ingestion.md §8).
    val note: Pair<String, Color>? = event.listing?.let {
        ((if (it.isWithdrawn) listingStamp(it)?.first else null)
            ?: stringResource(R.string.listing_badge, it.sellerNames)) to colors.inkTertiary
    }
    val words = dateWords()
    val series = remember(event, words) { seriesNote(event, words) }
    val stamp: Triple<String, BadgeTone, ImageVector?>? =
        state?.let { Triple(it.first, it.second, null) }
    val printed = printedOnly || !event.hasCover
    // На всю ширину фото смугою 180, як у квитка стрічки: 4:5 зайняло б екран.
    val wide = stackedHome()
    val titleLines = if (wide) Int.MAX_VALUE
    else (if (printedOnly) 3 else if (printed) 4 else 2) + if (LocalDensity.current.fontScale >= 1.3f) 1 else 0
    Ticket(
        ticketStub(event), stub = { StubTime(event, row = true) },
        modifier = modifier
            .ticketSemantics(
                ticketA11yLabel(
                    event,
                    listOfNotNull(
                        stamp?.first,
                        reason?.first,
                        price,
                        note?.first
                    ).joinToString(", ")
                ), onClick, saved, onSave
            ),
        vertical = true, onClick = onClick,
        // 64: жанр над часом — два рядки, і в 52 вони впирались у перфорацію та нижній край.
        stubLength = 64.dp
    ) {
        Column(Modifier.fillMaxHeight()) {
            if (!printed) Box(Modifier
                .fillMaxWidth()
                .then(if (wide) Modifier.height(180.dp) else Modifier.aspectRatio(4f / 5f))
                .clipToBounds()) {
                EventArt(event, Modifier.fillMaxSize(), glyph = 130.dp)
                // end = 52: штамп не заходить під «Зберегти».
                stamp?.let { (text, tone, icon) ->
                    TicketStamp(
                        text, tone, icon, onFill = true,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = Spacing.sm, top = Spacing.sm, end = 52.dp)
                    )
                }
                SaveButton(saved, onSave, Modifier
                    .align(Alignment.TopEnd)
                    .padding(Spacing.xs))
                price?.let {
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(Spacing.sm)
                    ) { StatusBadge(it) }
                }
            } else Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = Spacing.sm, end = Spacing.sm, top = Spacing.sm),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .padding(top = Spacing.xs)
                ) { stamp?.let { (text, tone, icon) -> TicketStamp(text, tone, icon) } }
                SaveButton(saved, onSave)
            }
            // Вага лише в розпірки: фото бере свої 4:5 першим.
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = Spacing.md)
                    .padding(top = Spacing.md, bottom = Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                Text(
                    event.cardTitle,
                    style = if (printed) PoruchType.brandTitle2 else PoruchType.brandTitle3,
                    color = colors.ink,
                    maxLines = titleLines,
                    overflow = TextOverflow.Ellipsis
                )
                HostLine(event)
                Spacer(Modifier.weight(1f))
                reason?.let { (text, icon) -> ReasonLine(text, icon) }
                EventDescriptor(event, placeFirst = true)
                if (printed) price?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                series?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                note?.let { (text, color) ->
                    Text(
                        text,
                        style = MaterialTheme.typography.labelSmall,
                        color = color,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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
        NextPlanCard(PersonalRow(PREVIEW_PLAN, null, 0, organizing = true), Modifier, {}) {}
        NextPlanCard(PersonalRow(PREVIEW_PLAN.copy(id = "going", category = app.poruch.domain.EventCategory.MUSIC), null, 2, organizing = false), Modifier, {}) {}
    }
}

@Preview(widthDp = 360)
@Composable
private fun NextPlanDarkPreview() = PoruchTheme(dark = true) {
    Column(Modifier.background(Poruch.colors.canvas).padding(Spacing.page), verticalArrangement = Arrangement.spacedBy(Spacing.xl)) {
        NextPlanCard(PersonalRow(PREVIEW_PLAN.copy(id = "cancelled", status = app.poruch.domain.EventStatus.CANCELLED), null, 0, organizing = false), Modifier, {}) {}
        NextPlanCard(PersonalRow(PREVIEW_PLAN.copy(id = "requests"), null, 2, organizing = true), Modifier, {}) {}
    }
}

@Preview(widthDp = 360, fontScale = 1.5f)
@Composable
private fun NextPlanLargeFontPreview() = PoruchTheme(dark = false) {
    Box(Modifier.background(Poruch.colors.canvas).padding(Spacing.page)) {
        NextPlanCard(PersonalRow(PREVIEW_PLAN, null, 0, organizing = false), Modifier, {}) {}
    }
}

private val PREVIEW_PLAN = Event(
    id = "preview", title = "Вечір настільних ігор у «Протісто»", description = "", category = app.poruch.domain.EventCategory.GAMES,
    city = "Київ", address = "вул. Велика Васильківська, 5", startsAt = "2026-11-07T17:00:00Z", endsAt = "2026-11-07T20:00:00Z",
    timeZone = "Europe/Kyiv", status = app.poruch.domain.EventStatus.PUBLISHED, latitude = 50.44, longitude = 30.52
)
