package app.poruch.android.feature.explore

import androidx.compose.animation.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.poruch.android.EventMap
import app.poruch.android.MapController
import app.poruch.android.rememberMapDepth
import app.poruch.android.LocalSharedMapView
import app.poruch.android.R
import app.poruch.android.ui.*
import app.poruch.domain.CatchWindow
import app.poruch.shared.DateFilter
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Висота градієнта під верхніми контролами і відступ мапи під ними. */
internal val TopControlsInset = 152.dp
/** Смуга шторки, з каруселлю чи порожньою карткою. */
internal val CarouselInset = 284.dp
private val CatchBarInset = 62.dp

@Composable
fun ExploreScreen(state: ExploreState, onIntent: (ExploreIntent) -> Unit) {
    val colors = Poruch.colors
    // Повна шторка накриває мапу й контроли: TalkBack не має ходити по невидимому.
    val covered = state.detent == SheetDetent.FULL
    val controller = remember { MapController() }
    val depth = rememberMapDepth()
    // Повзунок «Встигнути з» під чипами — лише з «Сьогодні»: мапа відступає й під нього.
    val topInset = TopControlsInset + if (state.screen.dateFilter == DateFilter.TODAY) CatchBarInset else 0.dp
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.canvas)) {
        EventMap(
            events = state.screen.mapEvents, latitude = state.screen.cityLatitude, longitude = state.screen.cityLongitude,
            selectedId = state.screen.selectedId, topInset = topInset, bottomInset = CarouselInset, controller = controller, beams = true,
            centerToken = state.recenterToken, retryToken = state.retryToken, district = state.screen.district,
            onSelect = { onIntent(ExploreIntent.SelectEvent(it)) },
            onSelectStack = { onIntent(ExploreIntent.SelectStack(it)) },
            onAreaChanged = { onIntent(ExploreIntent.AreaMoved(it?.let { b -> Area(b.south, b.west, b.north, b.east) })) },
            onViewportChanged = { onIntent(ExploreIntent.Viewport(Area(it.south, it.west, it.north, it.east))) },
            onLoadFailed = { onIntent(ExploreIntent.MapFailed(it)) },
            shared = LocalSharedMapView.current,
            hiddenFromAccessibility = covered,
            places = state.screen.rings, openPlace = state.screen.openCard?.card, placeFocus = state.screen.cardFocus,
            onSelectPlace = { onIntent(ExploreIntent.OpenCard(it, "map")) }
        )
        Box(
            Modifier.fillMaxWidth().height(topInset)
                .background(Brush.verticalGradient(listOf(colors.canvas.copy(alpha = 0.94f), colors.canvas.copy(alpha = 0f))))
        )
        Box(if (covered) Modifier.clearAndSetSemantics {} else Modifier) { TopControls(state, onIntent) }
        DiscoverySheet(
            state, maxHeight, Modifier.align(Alignment.BottomCenter).widthIn(max = ContentMaxWidth),
            controller.takeIf { depth }, onIntent
        )
    }

    when (state.sheet) {
        ExploreSheet.CITY -> CitySearchSheet(
            state.screen.cityName, state.screen.cities, { onIntent(ExploreIntent.SearchCity(it)) },
            { onIntent(ExploreIntent.SelectCity(it)) }, { onIntent(ExploreIntent.ShowSheet(ExploreSheet.NONE)) }
        )
        ExploreSheet.FILTERS -> PoruchSheet({ onIntent(ExploreIntent.ShowSheet(ExploreSheet.NONE)) }) { sheet ->
            FilterSheet(state, onIntent, { sheet.close { onIntent(ExploreIntent.ShowSheet(ExploreSheet.PLACES)) } }) { sheet.close() }
        }
        ExploreSheet.DISTRICTS -> PoruchSheet({ onIntent(ExploreIntent.ShowSheet(ExploreSheet.NONE)) }) { sheet ->
            DistrictSheet(state, { hit -> sheet.close { onIntent(ExploreIntent.PickDistrict(hit)) } }) { hit ->
                onIntent(ExploreIntent.ToggleDistrictZone(hit))
            }
        }
        ExploreSheet.PLACES -> PoruchSheet({ onIntent(ExploreIntent.ShowSheet(ExploreSheet.NONE)) }) { sheet ->
            PlacesSheet(state, onIntent) { card -> sheet.close { onIntent(ExploreIntent.OpenCard(card.id, "list")) } }
        }
        ExploreSheet.NONE -> Unit
    }
    state.screen.openCard?.let { open ->
        PoruchSheet({ onIntent(ExploreIntent.CloseCard) }) { sheet ->
            // Події приїжджають, коли шторка вже стоїть на своїй висоті.
            LaunchedEffect(open.events.size) { if (open.events.isNotEmpty()) sheet.expand() }
            PlaceCardSheet(open, state.screen.cardFollowing, onIntent) { event ->
                sheet.close { onIntent(ExploreIntent.OpenCardEvent(event.id)) }
            }
        }
    }
    if (state.nearDenied) PoruchSheet({ onIntent(ExploreIntent.DismissNearDenied) }) { sheet ->
        Column(
            Modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.section),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Text(stringResource(R.string.location_title), style = PoruchType.brandTitle2, color = colors.ink)
            Text(
                stringResource(R.string.nearer_me_denied), style = MaterialTheme.typography.bodyLarge,
                color = colors.inkSecondary, modifier = Modifier.padding(bottom = Spacing.sm)
            )
            PrimaryButton(
                stringResource(R.string.open_settings), { sheet.close { onIntent(ExploreIntent.OpenLocationSettings) } },
                Modifier.fillMaxWidth()
            )
            SecondaryButton(stringResource(R.string.close), { sheet.close() }, Modifier.fillMaxWidth())
        }
    }
    CoachMarks(
        listOf(CoachTip.SHEET),
        enabled = state.detent == SheetDetent.PEEK && state.sheet == ExploreSheet.NONE && state.screen.openCard == null && state.screen.deckEvents.isNotEmpty()
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TopControls(state: ExploreState, onIntent: (ExploreIntent) -> Unit) {
    val colors = Poruch.colors
    // Дата, обрана у «Фільтрах», інакше лягала за край ряду.
    val pickedDate = remember { BringIntoViewRequester() }
    LaunchedEffect(state.screen.dateFilter) { if (state.screen.dateFilter != DateFilter.ANY) pickedDate.bringIntoView() }
    // Поле тримає набране само, а нагору шле після паузи: значення зі стану презентера приходило на кадр пізніше, і
    // Compose повертав поле й IME на старий текст. Текст ззовні (заклад з пошуку) поле бере.
    val shared = state.screen.searchText
    var text by rememberSaveable { mutableStateOf(shared) }
    var sent by rememberSaveable { mutableStateOf(shared) }
    LaunchedEffect(shared) { if (shared != sent) { sent = shared; text = shared } }
    LaunchedEffect(text) {
        if (text == sent) return@LaunchedEffect
        delay(SEARCH_SETTLE_MS)
        sent = text
        onIntent(ExploreIntent.Search(text))
    }
    val changeCity = stringResource(R.string.a11y_change_city)
    Column(Modifier.statusBarsPadding().padding(vertical = Spacing.page), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        PoruchSearchField(
            text, { text = it }, stringResource(R.string.search_placeholder),
            Modifier.padding(horizontal = Spacing.page),
            activeFilters = state.screen.activeFilters, onFilters = { onIntent(ExploreIntent.ShowSheet(ExploreSheet.FILTERS)) }
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.page),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically
        ) {
            // Назва — видимий текст, а що робить — підписом дії, як підказка на iOS.
            val openCity = { onIntent(ExploreIntent.ShowSheet(ExploreSheet.CITY)) }
            Box(Modifier.clearAndSetSemantics {
                contentDescription = state.screen.cityName; role = Role.Button
                onClick(label = changeCity) { openCity(); true }
            }) {
                PoruchChip(state.screen.cityName, false, openCity, PoruchIcons.pin, trailingIcon = PoruchIcons.chevronDown)
            }
            state.screen.district?.let { district ->
                val description = stringResource(R.string.a11y_clear_district, district.name)
                val clear = { onIntent(ExploreIntent.ClearDistrict) }
                Box(Modifier.clearAndSetSemantics { contentDescription = description; role = Role.Button; onClick { clear(); true } }) {
                    PoruchChip(district.shortName, true, clear, PoruchIcons.district, trailingIcon = PoruchIcons.close)
                }
            }
            val suggested = state.screen.districts.firstOrNull()?.takeIf { it.district != state.screen.district }
            suggested?.let { hit ->
                val description = stringResource(R.string.a11y_suggest_district, hit.district.name)
                val pick = { onIntent(ExploreIntent.SelectDistrict(hit)) }
                Box(Modifier.clearAndSetSemantics { contentDescription = description; role = Role.Button; onClick { pick(); true } }) {
                    PoruchChip(hit.district.name, false, pick, PoruchIcons.district)
                }
            }
            if (state.screen.district == null && suggested == null && state.screen.cityDistricts.isNotEmpty()) {
                val description = stringResource(R.string.a11y_pick_district)
                val open = { onIntent(ExploreIntent.ShowSheet(ExploreSheet.DISTRICTS)) }
                Box(Modifier.clearAndSetSemantics { contentDescription = description; role = Role.Button; onClick { open(); true } }) {
                    PoruchChip(stringResource(R.string.district_chip), false, open, PoruchIcons.district, trailingIcon = PoruchIcons.chevronDown)
                }
            }
            // Одразу після міста: з «Усі N» головної мапа приходить із цим фільтром, і його має бути видно.
            PoruchChip(
                stringResource(R.string.home_with_whom), state.screen.onlyAvailable,
                { onIntent(ExploreIntent.OnlyAvailable(!state.screen.onlyAvailable)) }, PoruchIcons.social
            )
            if (state.screen.hasPlaceCards) PoruchChip(
                stringResource(R.string.search_places_group), false,
                { onIntent(ExploreIntent.ShowSheet(ExploreSheet.PLACES)) }, PoruchIcons.compass, trailingIcon = PoruchIcons.chevronDown
            )
            // Поруч із датами: коли ряд доїжджає до обраної дати, категорію ще видно.
            state.screen.category?.let { category ->
                val label = stringResource(categoryLabel(category))
                val description = stringResource(R.string.a11y_clear_category, label)
                val clear = { onIntent(ExploreIntent.PickCategory(null)) }
                Box(Modifier.clearAndSetSemantics { contentDescription = description; role = Role.Button; onClick { clear(); true } }) {
                    PoruchChip(label, true, clear, dot = category, trailingIcon = PoruchIcons.close)
                }
            }
            // «Будь-коли» лише у «Фільтрах»: зайвий чип виштовхував обрану дату за край.
            dateFilters.filter { it.first != DateFilter.ANY }.forEach { (key, label) ->
                val selected = state.screen.dateFilter == key
                Box(if (selected) Modifier.bringIntoViewRequester(pickedDate) else Modifier) {
                    PoruchChip(stringResource(label), selected, {
                        onIntent(ExploreIntent.PickDate(if (selected) DateFilter.ANY else key))
                    })
                }
            }
        }
        state.catchWindow?.let { window ->
            CatchFromBar(window, { onIntent(ExploreIntent.CatchFrom(it)) }, Modifier.padding(horizontal = Spacing.page))
        }
        if (state.locationDenied) Text(
            stringResource(R.string.location_fallback), style = MaterialTheme.typography.bodySmall, color = colors.ink,
            modifier = Modifier.padding(horizontal = Spacing.page).cardSurface(Radius.sm).padding(Spacing.md)
        )
        AreaPrompts(state, Modifier.align(Alignment.CenterHorizontally), onIntent)
    }
}

// У тій самій колонці, що й контроли: окремий шар зі зсувом перекривав чипи дат.
@Composable
private fun AreaPrompts(state: ExploreState, modifier: Modifier, onIntent: (ExploreIntent) -> Unit) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        AnimatedVisibility(state.undoFilters != null, enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.heightIn(min = 48.dp).cardSurface(Radius.pill, Elevation.raised)
                    .clickable(role = Role.Button) { onIntent(ExploreIntent.UndoReset) }
                    .padding(horizontal = Spacing.lg),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.filters_reset), style = MaterialTheme.typography.labelMedium, color = Poruch.colors.inkSecondary)
                Text(stringResource(R.string.undo), style = MaterialTheme.typography.labelLarge, color = Poruch.colors.ink)
            }
        }
        AnimatedVisibility(
            state.pendingArea != null,
            enter = if (Poruch.reducedMotion) fadeIn() else fadeIn() + scaleIn(initialScale = 0.9f),
            exit = if (Poruch.reducedMotion) fadeOut() else fadeOut() + scaleOut(targetScale = 0.9f)
        ) {
            PrimaryButton(stringResource(R.string.search_here), { onIntent(ExploreIntent.SearchHere) }, icon = PoruchIcons.refresh)
        }
        if (state.mapFailed) Row(
            Modifier.heightIn(min = 48.dp).cardSurface(Radius.pill, Elevation.raised)
                .clickable(role = Role.Button) { onIntent(ExploreIntent.RetryMap) }
                .padding(horizontal = Spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(PoruchIcons.refresh, null, Modifier.size(16.dp), tint = Poruch.colors.ink)
            Text(stringResource(R.string.map_error_short), style = MaterialTheme.typography.labelLarge, color = Poruch.colors.ink)
        }
    }
}

/** Пауза після набору перед пошуком: як `searchSettle` на iOS. */
internal const val SEARCH_SETTLE_MS = 250L

internal val dateFilters = listOf(
    DateFilter.ANY to R.string.any_date,
    DateFilter.TODAY to R.string.today,
    DateFilter.TOMORROW to R.string.tomorrow,
    DateFilter.WEEKEND to R.string.weekend
)

/**
 * «Встигнути з»: з «Сьогодні» гасить події, що скінчаться раніше. Межі й крок — `CatchWindow` ядра; зникнення
 * повзунка повертає «від зараз».
 */
@Composable
private fun CatchFromBar(window: CatchWindow, onCatch: (Int?) -> Unit, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    val earliest = window.earliest.toFloat()
    val latest = window.latest.toFloat()
    var minutes by rememberSaveable { mutableStateOf(earliest) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onCatch(null) } }
    val clock = "%02d:%02d".format(minutes.toInt() / 60, minutes.toInt() % 60)
    val label = if (minutes <= earliest) stringResource(R.string.map_catch_now) else stringResource(R.string.map_catch_from, clock)
    val name = stringResource(R.string.map_catch)
    Row(
        modifier.fillMaxWidth().heightIn(min = 50.dp).cardSurface(Radius.md, Elevation.raised).padding(start = 14.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.width(62.dp).clearAndSetSemantics {}, style = heavy(19f), color = colors.ink, maxLines = 1)
        Column(Modifier.weight(1f)) {
            Slider(
                value = minutes,
                onValueChange = { value ->
                    minutes = value
                    onCatch(value.roundToInt())
                },
                valueRange = earliest..latest,
                steps = (window.latest - window.earliest) / CatchWindow.STEP - 1,
                colors = SliderDefaults.colors(
                    thumbColor = colors.ink, activeTrackColor = colors.ink, inactiveTrackColor = colors.hairline,
                    activeTickColor = androidx.compose.ui.graphics.Color.Transparent,
                    inactiveTickColor = androidx.compose.ui.graphics.Color.Transparent
                ),
                modifier = Modifier.height(30.dp).semantics { contentDescription = name; stateDescription = label }
            )
            // Години під доріжкою: лише ціла година, що вміщається в діапазон.
            BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp).clearAndSetSemantics {}) {
                // До п'яти підписів: удень діапазон довгий, і щогодинні наповзали б один на одного.
                val all = ((earliest.toInt() + 59) / 60..(latest.toInt() / 60)).toList()
                val hours = all.filterIndexed { i, _ -> i % ((all.size + 4) / 5).coerceAtLeast(1) == 0 }
                hours.forEach { hour ->
                    val fraction = (hour * 60 - earliest) / (latest - earliest)
                    Text(
                        "$hour:00", style = MaterialTheme.typography.labelSmall, color = colors.inkTertiary,
                        modifier = Modifier.offset(x = (maxWidth - 24.dp) * fraction + 12.dp - 14.dp)
                    )
                }
            }
        }
    }
}
