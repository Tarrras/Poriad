package app.poruch.android.feature.explore

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.ui.*
import app.poruch.android.MapController
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

// Місце під плаваючий таббар; на широкому вікні таббару нема.
private val TabBarInset = 84.dp

// Скільки списку видно в половинному положенні понад поріг: шапка з плитками й рядок.
private val HalfListMin = 160.dp

private val MapCardMaxWidth = 400.dp

// Скільки мапи лишаємо над повністю піднятою шторкою.
private val SheetTopInset = Spacing.sm

// Частка інерції пальця, що схиляє вибір положення.
private const val COAST_SHARE = 0.25f

// Час інерції від швидкості відпускання, с.
private const val COAST_SECONDS = 0.2f

@Composable
internal fun DiscoverySheet(
    state: ExploreState, screenHeight: Dp, modifier: Modifier, map: MapController?, onIntent: (ExploreIntent) -> Unit
) {
    val colors = Poruch.colors
    val reducedMotion = Poruch.reducedMotion
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    val cardHeight = deckCardHeight()
    val statusTop = WindowInsets.statusBars.getTop(density)
    val tabBarInset = if (LocalWideLayout.current) 0.dp else TabBarInset
    val peekPx =
        with(density) { (48.dp + Spacing.sm + cardHeight + tabBarInset).toPx() } + navBottom
    val screenPx = with(density) { screenHeight.toPx() }
    val fullPx = maxOf(screenPx - statusTop - with(density) { SheetTopInset.toPx() }, peekPx)
    // Не нижче за поріг списку: на малому екрані з великим шрифтом 55 % були нижчими за нього, і тап по лічильнику нічого
    // не відкривав. Не вміщається — половина й є повна.
    val halfPx = maxOf(screenPx * 0.55f, peekPx + with(density) { (Spacing.section + HalfListMin).toPx() }).coerceAtMost(fullPx)
    fun anchor(detent: SheetDetent) = when (detent) {
        SheetDetent.PEEK -> peekPx
        SheetDetent.HALF -> halfPx
        SheetDetent.FULL -> fullPx
    }

    // Звичайний стан, а не Animatable: вкладена прокрутка питає, скільки спожито, тут і зараз, а snapTo у корутині
    // відповідав би на наступному кадрі й губив кроки. Починаємо з положення стану: повернення на мапу не анімує шторку
    // знову, а застаріле положення першого кадру не перебиває нове (FocusEvent закриває шторку).
    var height by remember { mutableFloatStateOf(anchor(state.detent)) }
    var settling by remember { mutableStateOf<Job?>(null) }
    fun settleAt(detent: SheetDetent) {
        settling?.cancel()
        val target = anchor(detent)
        settling = scope.launch {
            if (reducedMotion) height = target
            else animate(height, target, animationSpec = Motion.spring()) { value, _ ->
                height = value
            }
        }
        onIntent(ExploreIntent.SetDetent(detent))
    }

    // Зсув пальця (вниз додатний) у висоту; повертає спожиту частину в тому ж знаку.
    fun dragBy(delta: Float): Float {
        settling?.cancel()
        val before = height
        height = (before - delta).coerceIn(peekPx, fullPx)
        return before - height
    }

    fun settleFrom(velocity: Float) {
        val target = height - velocity * COAST_SECONDS * COAST_SHARE
        settleAt(SheetDetent.entries.minBy { abs(anchor(it) - target) })
    }
    LaunchedEffect(state.detent, peekPx, fullPx) {
        if (settling?.isActive != true && height != anchor(state.detent)) settleAt(state.detent)
    }
    val drag = rememberDraggableState { delta -> dragBy(delta) }
    val handleModifier =
        Modifier.draggable(drag, Orientation.Vertical, onDragStopped = { settleFrom(it) })
    val expandedThreshold = peekPx + with(density) { Spacing.section.toPx() }
    // Від живої висоти: вміст стає списком, щойно палець відкрив місце. Похідний стан: перескладання лише на перетині
    // порога, а не на кожен кадр жесту.
    val expanded by remember(expandedThreshold) { derivedStateOf { height > expandedThreshold } }
    BackHandler(state.detent != SheetDetent.PEEK) { settleAt(SheetDetent.PEEK) }

    // Прокрутка списку тягне шторку: угору — доки не повна, униз — коли список уже на початку.
    val listConnection = remember(peekPx, fullPx) {
        object : NestedScrollConnection {
            // Чи зрушив список шторку в цьому жесті: тоді відпускання сідає на положення.
            var moved = false
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0) return Offset.Zero
                val consumed = dragBy(available.y)
                if (consumed != 0f) moved = true
                return Offset(0f, consumed)
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
                val taken = dragBy(available.y)
                if (taken != 0f) moved = true
                // Нижче порога список зникає разом із жестом, тож сідаємо на згорнуту звідси.
                if (height <= expandedThreshold) {
                    moved = false; settleAt(SheetDetent.PEEK)
                }
                return Offset(0f, taken)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!moved) return Velocity.Zero
                moved = false
                val atAnchor = SheetDetent.entries.any { abs(anchor(it) - height) < 0.5f }
                settleFrom(available.y)
                // Шторка між положеннями — інерція її, а не списку.
                return if (atAnchor) Velocity.Zero else available
            }
        }
    }

    // Клавіатура лягає на шторку (вікно не стискається): згорнуту піднімаємо над нею, мінус таббар (він ховається), плюс
    // Spacing.md (двоповерхова картка вища за слот). Читаємо в offset {}: інакше перескладання на кожен кадр клавіатури.
    val ime = WindowInsets.ime
    val surface = if (expanded) {
        Modifier
            .shadow(
                Elevation.overlay,
                Radius.sheet,
                clip = false,
                ambientColor = colors.shadowAmbient,
                spotColor = colors.shadowSpot
            )
            .background(colors.canvas, Radius.sheet)
            .clip(Radius.sheet)
    } else Modifier
    Column(
        modifier
            .fillMaxWidth()
            .offset {
                val imeLift = ime.getBottom(this) - navBottom - tabBarInset.roundToPx()
                IntOffset(0, if (expanded || imeLift <= 0) 0 else -(imeLift + Spacing.md.roundToPx()))
            }
            // Висота читається у фазі розмітки: жест рухає шторку без перескладання її вмісту.
            .layout { measurable, constraints ->
                val px = height.roundToInt().coerceIn(constraints.minHeight, constraints.maxHeight)
                val placeable = measurable.measure(constraints.copy(minHeight = px, maxHeight = px))
                layout(placeable.width, px) { placeable.place(0, 0) }
            }
            .then(surface)
            .nestedScroll(listConnection)
            .navigationBarsPadding()
            .padding(bottom = tabBarInset),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        SheetHeader(state, expanded, handleModifier, map, onIntent) { settleAt(it) }
        if (expanded) SheetList(state, onIntent) else PeekDeck(state, onIntent)
    }
}

// Один контейнер на всі положення: жест висить на ньому, міняється лише вміст.
@Composable
private fun SheetHeader(
    state: ExploreState, expanded: Boolean, handle: Modifier, map: MapController?,
    onIntent: (ExploreIntent) -> Unit, open: (SheetDetent) -> Unit
) {
    val colors = Poruch.colors
    val label = countLabel(state)
    val showList = stringResource(R.string.show_list)
    val nearer = stringResource(R.string.nearer_me)
    val stackPlace = state.screen.stackPlace.takeIf { state.screen.stackFocused }
    Column(
        Modifier
            .fillMaxWidth()
            .then(handle)
            .padding(horizontal = Spacing.page)
            .padding(top = if (expanded) Spacing.md else 0.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        if (expanded) Box(
            Modifier
                .width(36.dp)
                .height(4.dp)
                .background(colors.inkTertiary, CircleShape)
        )
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = if (expanded) Alignment.Top else Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            if (expanded) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    // Заголовок і для TalkBack; висоту шторки міняють дії на ньому, як на iOS.
                    val sheetAction = if (state.detent == SheetDetent.FULL) stringResource(R.string.a11y_sheet_half)
                    else stringResource(R.string.a11y_sheet_full)
                    Text(
                        stackPlace?.name ?: label,
                        Modifier.semantics {
                            heading()
                            customActions = listOf(CustomAccessibilityAction(sheetAction) {
                                open(if (state.detent == SheetDetent.FULL) SheetDetent.HALF else SheetDetent.FULL); true
                            })
                        },
                        style = PoruchType.brandTitle2, color = colors.ink,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (stackPlace != null) label else areaLabel(state),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    // Під підписом, а не в ряду: на 360 dp кнопки праворуч лишали назві ~80 dp.
                    if (stackPlace != null) FollowPill(
                        state.screen.stackFollowing, { onIntent(ExploreIntent.ToggleFollowStack) },
                        Modifier.padding(top = Spacing.sm).followSemantics(stackPlace.name, state.screen.stackFollowing) {
                            onIntent(ExploreIntent.ToggleFollowStack)
                        }
                    )
                    if (!state.screen.stackFocused) Box(Modifier.padding(top = Spacing.sm)) {
                        PoruchChip(
                            stringResource(R.string.nearer_me), state.screen.nearMe || state.locatingNear,
                            { onIntent(ExploreIntent.ToggleNear) }, PoruchIcons.myLocation
                        )
                    }
                }
            } else {
                if (map != null) DepthButton(map.pitched) { map.toggle3D() }
                IconPill(PoruchIcons.recenter, stringResource(R.string.recenter), size = 40.dp) { onIntent(ExploreIntent.Recenter) }
                IconPill(PoruchIcons.myLocation, stringResource(R.string.nearby), size = 40.dp) { onIntent(ExploreIntent.RequestLocation) }
                // Лічильник бере лише вільне місце: інакше на 360 dp він витискав «×».
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                Row(
                    Modifier
                        .coachTarget(CoachTip.SHEET)
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 40.dp)
                        .cardSurface(Radius.pill, Elevation.raised)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = showList
                        ) { open(SheetDetent.HALF) }
                        .padding(horizontal = Spacing.lg),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
                ) {
                    if (state.screen.loading) CircularProgressIndicator(
                        Modifier.size(14.dp),
                        color = colors.brand,
                        strokeWidth = 2.dp
                    )
                    else if (state.screen.offline) Icon(
                        PoruchIcons.wifiOff,
                        null,
                        Modifier.size(14.dp),
                        tint = colors.accent
                    )
                    if (state.screen.nearMe) Icon(PoruchIcons.myLocation, null, Modifier.size(14.dp), tint = colors.inkSecondary)
                    // Не влазить — лишається число, повний текст чує TalkBack. За шириною, як `ViewThatFits` на iOS, а не за `fontScale`.
                    val short = if (state.screen.offline) stringResource(R.string.offline_count, "${state.screen.listCount}")
                    else if (state.screen.outage) "—" else "${state.screen.listCount}"
                    var tight by remember(label) { mutableStateOf(false) }
                    Text(
                        if (tight && !state.screen.loading) short else label,
                        Modifier.weight(1f, fill = false).semantics { contentDescription = if (state.screen.nearMe) "$label, $nearer" else label },
                        style = MaterialTheme.typography.labelMedium, color = colors.ink, maxLines = 1, softWrap = false,
                        onTextLayout = { if (it.hasVisualOverflow && !tight) tight = true }
                    )
                    Icon(
                        PoruchIcons.chevronUp,
                        null,
                        Modifier.size(16.dp),
                        tint = colors.inkSecondary
                    )
                }
                }
                // Лише дзвінок: назва стала («Стежити: Atlas»), стан — «вибрано», як на iOS.
                if (stackPlace != null) IconPill(
                    if (state.screen.stackFollowing) PoruchIcons.bellActive else PoruchIcons.bell,
                    stringResource(R.string.a11y_follow_name, stackPlace.name),
                    selected = state.screen.stackFollowing, size = 40.dp
                ) { onIntent(ExploreIntent.ToggleFollowStack) }
            }
            // Вихід із фокуса на піні знімає і підсвітку, інакше мапа й список розходились.
            if (state.screen.stackFocused) IconPill(
                PoruchIcons.close,
                stringResource(R.string.show_all_events),
                size = if (expanded) 48.dp else 40.dp
            ) {
                onIntent(ExploreIntent.ClearStack)
            }
            if (expanded) IconPill(
                PoruchIcons.chevronDown,
                stringResource(R.string.show_map)
            ) { open(SheetDetent.PEEK) }
        }
    }
}

// Назва для TalkBack не міняється від тапу; стан — «вибрано».
@Composable
private fun Modifier.followSemantics(place: String, following: Boolean, toggle: () -> Unit): Modifier {
    val name = stringResource(R.string.a11y_follow_name, place)
    return clearAndSetSemantics {
        contentDescription = name
        selected = following
        role = Role.Button
        onClick { toggle(); true }
    }
}

@Composable
private fun countLabel(state: ExploreState): String {
    if (state.screen.loading) return stringResource(R.string.searching)
    if (state.screen.outage) return stringResource(R.string.outage_title)
    val count = if (state.screen.stackFocused) stringResource(R.string.events_here, state.screen.listCount)
    else stringResource(R.string.events_found, state.screen.listCount)
    return if (state.screen.offline) stringResource(R.string.offline_count, count) else count
}

@Composable
private fun areaLabel(state: ExploreState): String {
    val district = state.screen.district
    return when {
        state.screen.stackFocused -> stringResource(R.string.area_stack)
        state.screen.customArea -> stringResource(R.string.area_custom)
        district != null && district.isLocality -> stringResource(R.string.area_locality, district.name, district.radiusKm.orEmpty())
        district != null -> stringResource(R.string.area_district, district.locative)
        // Без «сьогодні»: під фільтром «Вихідні» підпис казав неправду. Як на iOS.
        else -> stringResource(R.string.area_city, state.screen.cityName)
    }
}

@Composable
internal fun distanceLabel(km: Int, within: Int): String =
    if (km == 0) stringResource(R.string.distance_within, within) else stringResource(R.string.distance_km, km)

@Composable
private fun PeekDeck(state: ExploreState, onIntent: (ExploreIntent) -> Unit) {
    // «Тихо» — лише коли порожній сам список: картки району чи категорії часто ще їдуть.
    if (state.screen.deckEvents.isEmpty()) {
        if (!state.screen.loading && state.screen.listEntries.isEmpty()) QuietCard(Modifier.padding(horizontal = Spacing.page), state, onIntent)
    } else EventCarousel(state, onIntent)
}

/** Карусель і мапа ділять один вибір в обидва боки; `userDriven` розриває петлю. */
@Composable
private fun EventCarousel(state: ExploreState, onIntent: (ExploreIntent) -> Unit) {
    val reducedMotion = Poruch.reducedMotion
    val listState = rememberLazyListState()
    var userDriven by remember { mutableStateOf(false) }
    val centered by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - middle) }?.index
        }
    }
    // Лише палець: власна прокрутка до вибору теж «scroll in progress», і обірвана посередині
    // вона обирала проміжну картку замість потрібної.
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragged) {
        if (dragged) userDriven = true
    }
    // Перше вирівнювання — стрибком: карусель щойно з'явилась (напр., «На мапі» з деталей).
    var aligned by remember { mutableStateOf(false) }
    LaunchedEffect(centered, listState.isScrollInProgress) {
        if (listState.isScrollInProgress || !userDriven) return@LaunchedEffect
        userDriven = false
        val event = centered?.let(state.screen.deckEvents::getOrNull) ?: return@LaunchedEffect
        if (event.id != state.screen.selectedId) onIntent(ExploreIntent.SelectEvent(event.id))
    }
    LaunchedEffect(centered, state.screen.deckEvents.size, state.screen.hasMoreCards) {
        val position = centered ?: return@LaunchedEffect
        if (!state.screen.hasMoreCards) return@LaunchedEffect
        if (position >= state.screen.deckEvents.size - PREFETCH_AHEAD) onIntent(
            ExploreIntent.LoadMore(
                state.screen.deckEvents.size + PAGE
            )
        )
    }
    // Нова видача (recenter, запит, «Ближче до мене»): карусель з першої картки, доки людина не гортала чи не обрала подію.
    // Картки приїжджають пізніше й стають перед колишньою першою, а список тримається за ключ видимої — без цього лишався б на ній.
    var atStart by remember { mutableStateOf(false) }
    LaunchedEffect(state.recenterToken, state.screen.queries, state.screen.nearMe) { atStart = true }
    LaunchedEffect(dragged, state.screen.selectedId) { if (dragged || state.screen.selectedId != null) atStart = false }
    LaunchedEffect(atStart, state.screen.deckEvents) { if (atStart) listState.scrollToItem(0) }
    LaunchedEffect(state.screen.selectedId, state.screen.deckEvents) {
        val id = state.screen.selectedId ?: return@LaunchedEffect
        val index = state.screen.deckEvents.indexOfFirst { it.id == id }
        val from = centered
        if (index >= 0 && index != from) {
            userDriven = false
            // Далеко — стрибок: прогін через десятки карток ішов довго, а довантаження дорогою відсувало ціль.
            if (reducedMotion || !aligned || from == null || abs(index - from) > NEAR_CARDS) listState.scrollToItem(index)
            else listState.animateScrollToItem(index)
        }
        if (index >= 0) aligned = true
    }
    BoxWithConstraints {
        val cardWidth = minOf(maxWidth - 64.dp, MapCardMaxWidth)
        LazyRow(
            state = listState,
            flingBehavior = rememberSnapFlingBehavior(listState),
            contentPadding = PaddingValues(horizontal = Spacing.page),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            items(state.screen.deckEvents, key = { it.id }) { event ->
                UnfoldSource(event.id, "map_card", { onIntent(ExploreIntent.OpenEvent(event.id)) }) { source, open ->
                    // Невибрані трохи менші (.94, 300 мс), як у превʼю.
                    val focused = event.id == state.screen.selectedId
                    val scale by animateFloatAsState(
                        if (focused) 1f else 0.94f, if (reducedMotion) snap() else tween(300, easing = Motion.ease), label = "card"
                    )
                    DayTicket(
                        event,
                        Modifier.width(cardWidth).graphicsLayer { scaleX = scale; scaleY = scale }.then(source),
                        onClick = open
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetList(state: ExploreState, onIntent: (ExploreIntent) -> Unit) {
    val colors = Poruch.colors
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Spacing.page),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        categories.forEach { category ->
            CategoryTile(
                category,
                state.screen.category == category,
                counted = true,
                count = state.screen.countOf(category)
            ) { onIntent(ExploreIntent.ToggleCategory(category)) }
        }
    }
    val rows = state.screen.deckEvents
    val places = if (state.screen.stackFocused) emptyList() else state.screen.places
    val artists = if (state.screen.stackFocused) emptyList() else state.screen.artists
    val districts = state.screen.districts
    val cards = state.screen.foundCards
    if (rows.isEmpty() && districts.isEmpty() && places.isEmpty() && cards.isEmpty() && artists.isEmpty()) {
        if (state.screen.loading || state.screen.listEntries.isNotEmpty()) Box(
            Modifier
                .fillMaxWidth()
                .padding(vertical = Spacing.section),
            Alignment.Center
        ) {
            PoruchLoader()
        } else if (state.screen.offline) OfflineState(stringResource(R.string.offline_map_hint))
        else if (state.screen.outage) OutageState { onIntent(ExploreIntent.Retry) }
        else QuietCard(Modifier.padding(Spacing.page), state, onIntent)
        return
    }
    val listState = rememberLazyListState()
    val lastVisible by remember {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        }
    }
    LaunchedEffect(lastVisible, rows.size, state.screen.hasMoreCards) {
        if (state.screen.hasMoreCards && lastVisible >= rows.size - PREFETCH_AHEAD) onIntent(
            ExploreIntent.LoadMore(
                rows.size + PAGE
            )
        )
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(
            start = Spacing.page,
            end = Spacing.page,
            top = Spacing.xs,
            bottom = Spacing.section
        ),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        val (localities, adminDistricts) = districts.partition { it.district.isLocality }
        if (adminDistricts.isNotEmpty()) item(key = "districts") {
            DistrictsGroup(adminDistricts, Modifier.padding(bottom = Spacing.md)) { onIntent(ExploreIntent.SelectDistrict(it)) }
        }
        if (localities.isNotEmpty()) item(key = "localities") {
            DistrictsGroup(localities, Modifier.padding(bottom = Spacing.md), stringResource(R.string.search_localities_group)) {
                onIntent(ExploreIntent.SelectDistrict(it))
            }
        }
        if (places.isNotEmpty() || cards.isNotEmpty()) item(key = "places") {
            PlacesGroup(
                places, withCity = false, Modifier.padding(bottom = Spacing.md), cards, { onIntent(ExploreIntent.OpenCard(it.id, "search")) }
            ) { onIntent(ExploreIntent.FocusPlace(it)) }
        }
        if (artists.isNotEmpty()) item(key = "artists") {
            ArtistsGroup(artists, Modifier.padding(bottom = Spacing.md)) { onIntent(ExploreIntent.OpenArtist(it)) }
        }
        items(rows, key = { it.id }, contentType = { "event" }) { event ->
            val distance = state.screen.kmFromMe(event)?.let { distanceLabel(it, state.screen.nearWithinKm) }
            UnfoldSource(event.id, "map_list", { onIntent(ExploreIntent.OpenEvent(event.id)) }) { source, open ->
                EventResultRow(
                    event, source.cardSurface(),
                    waitlisted = event.id in state.screen.waitlistedIds,
                    distance = distance,
                    onClick = open
                )
            }
        }
        if (state.screen.hasMoreCards) item {
            Box(Modifier
                .fillMaxWidth()
                .padding(vertical = Spacing.lg), Alignment.Center) {
                CircularProgressIndicator(
                    Modifier.size(20.dp),
                    color = colors.brand,
                    strokeWidth = 2.dp
                )
            }
        }
    }
}

@Composable
private fun QuietCard(modifier: Modifier, state: ExploreState, onIntent: (ExploreIntent) -> Unit) {
    val colors = Poruch.colors
    val query = state.screen.searchText.trim()
    val district = state.screen.district
    val suggested = state.screen.districts.firstOrNull()
    val places = state.screen.placesInstead.takeIf { suggested == null } ?: 0
    val (action, intent) = when {
        state.screen.outage -> R.string.outage_retry to ExploreIntent.Retry
        places > 0 -> R.string.place_cards_show to ExploreIntent.ShowSheet(ExploreSheet.PLACES)
        query.isNotEmpty() && suggested != null ->
            (if (suggested.district.isLocality) R.string.show_locality else R.string.show_district) to ExploreIntent.SelectDistrict(suggested)
        query.isNotEmpty() -> R.string.clear_search to ExploreIntent.Search("")
        state.screen.activeFilters > 0 -> R.string.reset_filters_action to ExploreIntent.ResetFilters
        district != null -> R.string.whole_city to ExploreIntent.WholeCity
        else -> R.string.create to ExploreIntent.CreateEvent
    }
    // Дія — у рядку заголовка: у згорнутій шторці картка має висоту каруселі, і під текстом дію зрізало.
    Column(
        modifier
            .fillMaxWidth()
            .cardSurface()
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        val offline = state.screen.offline
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (offline || state.screen.outage) Icon(if (offline) PoruchIcons.wifiOff else PoruchIcons.alert, null, Modifier.size(18.dp), tint = colors.accent)
            Text(
                stringResource(
                    when {
                        offline -> R.string.offline_title
                        state.screen.outage -> R.string.outage_title
                        places > 0 -> R.string.place_cards_no_events
                        else -> R.string.nothing_here
                    }
                ),
                style = PoruchType.brandTitle3,
                color = colors.ink,
                modifier = Modifier.weight(1f)
            )
            if (!offline) GhostButton(stringResource(action), { onIntent(intent) })
        }
        Text(
            when {
                offline -> stringResource(R.string.offline_map_hint)
                state.screen.outage -> stringResource(R.string.outage_hint)
                places > 0 -> pluralStringResource(R.plurals.place_cards_instead, places, places)
                query.isNotEmpty() && suggested != null ->
                    stringResource(R.string.nothing_for_query_district, query, suggested.district.name)
                query.isNotEmpty() -> stringResource(R.string.nothing_for_query, query)
                state.screen.stackFocused -> stringResource(R.string.nothing_here_stack)
                district != null && state.screen.activeFilters == 0 ->
                    if (district.isLocality) stringResource(R.string.nothing_near_locality, district.name)
                    else stringResource(R.string.nothing_in_district, district.locative)
                else -> stringResource(R.string.nothing_here_hint)
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.inkSecondary
        )
    }
}

// Приблизно екран списку.
private const val PREFETCH_AHEAD = 8

private const val NEAR_CARDS = 3

internal const val PAGE = 24

/** Висота квитка каруселі: з великим шрифтом — до 1.6 раза. */
@Composable
private fun deckCardHeight(): Dp = 128.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)

/** «3D» — нахил і обʼєм будинків; натиснута, поки камера нахилена. */
@Composable
private fun DepthButton(on: Boolean, onToggle: () -> Unit) {
    val colors = Poruch.colors
    val name = stringResource(R.string.map_3d)
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .size(40.dp)
            .background(if (on) colors.ink else colors.surface, CircleShape)
            .border(1.dp, if (on || !colors.dark) Color.Transparent else colors.hairline, CircleShape)
            .clip(CircleShape)
            .toggleable(on, role = Role.Switch) { onToggle() }
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center
    ) {
        Text("3D", style = heavy(14f), color = if (on) colors.canvas else colors.ink)
    }
}
