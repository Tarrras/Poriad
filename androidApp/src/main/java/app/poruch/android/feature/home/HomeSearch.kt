package app.poruch.android.feature.home

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import app.poruch.domain.EventCategory
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.feature.explore.SEARCH_SETTLE_MS
import app.poruch.android.feature.explore.dateFilters
import app.poruch.android.ui.*
import app.poruch.domain.CityResult
import app.poruch.shared.DateFilter
import kotlinx.coroutines.delay

@Composable
internal fun SearchHome(state: HomeState, onIntent: (HomeIntent) -> Unit) {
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
