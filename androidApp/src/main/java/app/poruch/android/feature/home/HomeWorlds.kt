package app.poruch.android.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.poruch.android.R
import app.poruch.android.feature.editor.label
import app.poruch.android.ui.*
import app.poruch.domain.Countdown
import app.poruch.domain.Event
import app.poruch.domain.FeedFilter
import app.poruch.domain.FeedFilterKind
import app.poruch.domain.MeetupTemplate
import app.poruch.domain.QuickEvent
import app.poruch.domain.SeatLayout
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalResources

// Два світи головної з превʼю v3 (.impeccable/mocks/live-app/Main): «Афіша» з днем і «Від людей» з віялом.

internal const val AFISHA = 0
internal const val PEOPLE = 1

private const val TAB_MS = 500
private const val DEAL_STEP_MS = 55L
private const val DEAL_MS = 550
private const val FAN_TOUR_MS = 5_600L
private const val FAN_OPEN_DELAY_MS = 380L
private val FAN_DROP = Paper.print.copy(alpha = 0.2f)

/** Кегель, вище якого великі слова й числа світу не ростуть: перемикач і число дня вже великі. */
private const val WORLD_FONT_CAP = 1.3f

@Composable
private fun capped(size: Float, cap: Float = WORLD_FONT_CAP): Float {
    val scale = LocalDensity.current.fontScale
    return size * scale.coerceAtMost(cap) / scale
}


/**
 * «Афіша» і «Від людей» словами 40, під обраним — смуга. Змах сторінок веде смугу за пальцем; тап везе її пружиною 500
 * мс, а сторінки — кривою `nav`. «Зменшити рух» перемикає одразу.
 */
@Composable
internal fun WorldTabs(pager: PagerState, rooms: Int, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    val scope = rememberCoroutineScope()
    val orange = panelColors(PanelTone.Orange).fill
    val bar = remember { Animatable(pager.currentPage.toFloat()) }
    var tapping by remember { mutableStateOf(false) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }
            .collect { if (!tapping) bar.snapTo(it.coerceIn(0f, 1f)) }
    }
    // Смуга під словом, без числа: x і ширина кожного слова в рядку.
    val xs = remember { mutableStateListOf(0, 0) }
    val widths = remember { mutableStateListOf(0, 0) }
    val select: (Int) -> Unit = { page ->
        if (page != pager.targetPage) scope.launch {
            if (reduced) {
                bar.snapTo(page.toFloat()); pager.scrollToPage(page); return@launch
            }
            tapping = true
            try {
                coroutineScope {
                    launch { bar.animateTo(page.toFloat(), tween(TAB_MS, easing = Motion.springy)) }
                    pager.animateScrollToPage(page, animationSpec = tween(TAB_MS, easing = Motion.nav))
                }
            } finally {
                tapping = false
            }
        }
    }
    val people = stringResource(R.string.from_people)
    val peopleLabel = if (rooms > 0) "$people, $rooms " + pluralStringResource(R.plurals.home_people_count, rooms, rooms).replace('\n', ' ')
    else people
    Box(modifier.fillMaxWidth().padding(horizontal = Spacing.page).padding(top = 6.dp).selectableGroup()) {
        Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
            WorldTab(
                stringResource(R.string.home_world_afisha), stringResource(R.string.home_world_afisha), pager.targetPage == AFISHA,
                null, { if (xs[AFISHA] != it) xs[AFISHA] = it }, { if (widths[AFISHA] != it) widths[AFISHA] = it }
            ) { select(AFISHA) }
            WorldTab(
                people, peopleLabel, pager.targetPage == PEOPLE, rooms.takeIf { it > 0 }, { if (xs[PEOPLE] != it) xs[PEOPLE] = it },
                { if (widths[PEOPLE] != it) widths[PEOPLE] = it }
            ) { select(PEOPLE) }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = 8.dp)
                .layout { measurable, _ ->
                    val f = bar.value
                    val width = lerp(widths[0].toFloat(), widths[1].toFloat(), f).roundToInt().coerceAtLeast(0)
                    val height = 5.dp.roundToPx()
                    val placeable = measurable.measure(Constraints.fixed(width, height))
                    layout(width, height) { placeable.place(lerp(xs[0].toFloat(), xs[1].toFloat(), f).roundToInt(), 0) }
                }
                .drawBehind { drawRoundRect(lerp(colors.ink, orange, bar.value), cornerRadius = CornerRadius(3.dp.toPx())) }
        )
    }
}

@Composable
private fun WorldTab(
    text: String, label: String, selected: Boolean, badge: Int?, onX: (Int) -> Unit, onWidth: (Int) -> Unit,
    onClick: () -> Unit
) {
    val colors = Poruch.colors
    val ink by animateColorAsState(if (selected) colors.ink else colors.inkTertiary, tween(300), label = "world-tab")
    val size = capped(40f)
    Row(
        Modifier
            .onPlaced { onX(it.positionInParent().x.roundToInt()) }
            .heightIn(min = 52.dp)
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Tab
                this.selected = selected
                onClick { onClick(); true }
            }
            .pressable(pressedScale = 1f, role = null, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Top
    ) {
        BasicText(
            text, Modifier.onSizeChanged { onWidth(it.width) }, style = heavy(size, size, -0.02f * size), color = { ink },
            maxLines = 1
        )
        badge?.let {
            Box(
                Modifier
                    .padding(top = 2.dp)
                    .heightIn(min = 24.dp)
                    .widthIn(min = 24.dp)
                    .background(panelColors(PanelTone.Orange).fill, RoundedCornerShape(12.dp))
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center
            ) { BasicText(groupedNumber(it), style = heavy(capped(15f)).copy(color = Paper.print), maxLines = 1) }
        }
    }
}

/** Дні «Афіші»: ряд пігулок, обраний — чорнилом. Повторний тап нічого не скидає: день обрано завжди. */
@Composable
internal fun DayChips(chips: List<FeedFilter>, selected: FeedFilter, onSelect: (FeedFilter) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Spacing.page),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        chips.forEach { chip -> PoruchChip(dayChipLabel(chip), chip == selected, { if (chip != selected) onSelect(chip) }) }
    }
}

@Composable
private fun dayChipLabel(chip: FeedFilter): String = when (chip.kind) {
    FeedFilterKind.TOMORROW -> stringResource(R.string.tomorrow)
    FeedFilterKind.WEEKEND -> stringResource(R.string.weekend)
    FeedFilterKind.FREE -> stringResource(R.string.home_day_chip_free)
    else -> stringResource(R.string.today)
}

/**
 * Нічна панель дня: живе число подій, рейка квитків за часом і вихід на мапу дня. Новий день здає квитки справа з
 * кроком 55 мс; перший показ — без роздачі.
 */
@Composable
internal fun DayPanel(
    day: FeedFilter, count: Int, events: List<Event>, onOpen: (String) -> Unit, onAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tone = panelColors(PanelTone.Deep)
    val rail = rememberLazyListState()
    // Звичайні поля, не стан: покоління лише рахуємо в композиції, а записуємо після неї (SideEffect).
    val deals = remember { object { var day = day; var generation = 0 } }
    val generation = if (deals.day == day) deals.generation else deals.generation + 1
    SideEffect { if (deals.day != day) { deals.day = day; deals.generation = generation } }
    LaunchedEffect(day) { rail.scrollToItem(0) }
    val word = pluralStringResource(if (day.kind == FeedFilterKind.FREE) R.plurals.home_day_free else R.plurals.home_day_events, count)
    val whenText = when (day.kind) {
        FeedFilterKind.TOMORROW -> stringResource(R.string.home_day_when_tomorrow)
        FeedFilterKind.WEEKEND -> stringResource(R.string.home_day_when_weekend)
        else -> stringResource(R.string.home_day_when_today)
    }
    val all = when (day.kind) {
        FeedFilterKind.TOMORROW -> stringResource(R.string.home_day_all_tomorrow)
        FeedFilterKind.WEEKEND -> stringResource(R.string.home_day_all_weekend)
        // «Безкоштовних» на мапі нема: кнопка відкриває всю афішу дня, тож і обіцяє її.
        else -> stringResource(R.string.home_day_all_today)
    }
    Column(
        modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            .panel(tone)
            .padding(top = 24.dp, bottom = 8.dp)
    ) {
        Row(
            Modifier
                .padding(horizontal = 20.dp)
                .semantics(mergeDescendants = true) { heading() },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            val big = capped(104f, 1f)
            RollingNumber(
                count,
                PoruchType.numeral.copy(
                    color = tone.text, fontSize = big.sp, lineHeight = (big * 0.8f).sp, letterSpacing = (-0.03f * big).sp,
                    fontFeatureSettings = "tnum"
                )
            )
            val small = capped(27f)
            Text(
                "$word\n$whenText", Modifier.padding(bottom = 3.dp), style = heavy(small, small * 0.98f, -0.01f * small),
                color = tone.text
            )
        }
        LazyRow(
            state = rail,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            flingBehavior = rememberSnapFlingBehavior(rail, SnapPosition.Start)
        ) {
            itemsIndexed(events, key = { _, event -> event.id }) { index, event ->
                DayTicket(event, Modifier.dealIn(generation, index)) { onOpen(event.id) }
            }
        }
        Row(
            Modifier
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp)
                .heightIn(min = 44.dp)
                .pressable(pressedScale = 1f, onClick = onAll),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(all, style = heavy(19f), color = tone.text)
            Icon(PoruchIcons.arrowRight, null, Modifier.size(18.dp), tint = tone.text)
        }
    }
}

/** Роздача: квиток заїжджає справа на 48 і проявляється. Раз на покоління — прокрутка назад його не перездає. */
@Composable
private fun Modifier.dealIn(generation: Int, index: Int): Modifier {
    if (generation == 0 || Poruch.reducedMotion) return this
    var played by rememberSaveable(generation) { mutableStateOf(false) }
    val progress = remember(generation) { Animatable(if (played) 1f else 0f) }
    LaunchedEffect(generation) {
        if (played) return@LaunchedEffect
        played = true
        delay(index * DEAL_STEP_MS)
        progress.animateTo(1f, tween(DEAL_MS, easing = Motion.springy))
    }
    val shift = with(LocalDensity.current) { 48.dp.toPx() }
    return graphicsLayer {
        translationX = (1f - progress.value) * shift
        alpha = (progress.value / 0.55f).coerceIn(0f, 1f)
    }
}

/**
 * Квиток «У місті»: афіша з обкладинкою — постер згори, зустріч людей — друкований з міткою жанру (рішення 1 плану).
 * Корінець знизу 62: година ліворуч, день праворуч. [wide] — одна колонка: постер смугою 180 замість 4:5.
 */
@Composable
internal fun CityTicket(
    event: Event, saved: Boolean, onSave: () -> Unit, modifier: Modifier = Modifier, wide: Boolean = false,
    onClick: () -> Unit
) {
    val colors = Poruch.colors
    val words = dateWords()
    val (time, day) = remember(event, words) { stubParts(event, words, medium = true) }
    val poster = event.hasCover && event.gathering == null
    val print = ticketPrint(event)
    val paint = ticketStub(event)
    LiveTicket(
        paint,
        stub = {
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val big = PoruchType.numeral.copy(color = print, fontSize = capped(34f, 1.5f).sp, lineHeight = capped(34f, 1.5f).sp)
                BasicText(
                    time, Modifier.weight(1f, fill = false), style = big, maxLines = 1,
                    autoSize = TextAutoSize.StepBased(big.fontSize * 0.5f, big.fontSize)
                )
                Spacer(Modifier.weight(0.01f))
                BasicText(day.uppercase(), style = stubWord(capped(12f, 1.5f), print), maxLines = 2)
            }
        },
        modifier
            .heightIn(min = 220.dp)
            .ticketSemantics(ticketA11yLabel(event, event.listing?.let { placeAndSource(event) }), onClick, saved, onSave)
            .pressable(role = null, shape = RoundedCornerShape(Corner.ticket), onClick = onClick),
        vertical = true, stubLength = 62.dp, notch = 9.dp, face = colors.surface
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (poster) Box(
                Modifier
                    .fillMaxWidth()
                    .then(if (wide) Modifier.height(180.dp) else Modifier.aspectRatio(4f / 5f))
                    .clipToBounds()
            ) {
                EventArt(event, Modifier.fillMaxSize(), glyph = 130.dp)
                SaveButton(saved, onSave, Modifier.align(Alignment.TopEnd).padding(Spacing.xs))
            }
            Column(
                Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!poster) GenreTag(stringResource(categoryLabel(event.category)), paint, print, size = 12f)
                Text(
                    event.cardTitle, style = heavy(21f, 21.8f), color = colors.ink, maxLines = if (poster) 3 else 4,
                    overflow = TextOverflow.Ellipsis
                )
                event.placeLabel.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = PoruchType.descriptor, color = colors.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                event.listing?.let { listing ->
                    Text(
                        listingSource(listing),
                        style = MaterialTheme.typography.labelSmall, color = colors.inkTertiary, maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

// Віяло «Ваша зустріч»: шаблони швидкої зустрічі (ті самі, що в створенні), різні фарби на помаранчевій панелі.
private val FAN_KINDS = listOf(
    MeetupTemplate.BOARD_GAMES, MeetupTemplate.SPORT, MeetupTemplate.WORKSHOP, MeetupTemplate.WALK, MeetupTemplate.COFFEE
)

private class FanSlot(val x: Float, val y: Float, val rotation: Float, val scale: Float, val z: Int)

// Місця квитків у віялі з превʼю, dp; передній — перший.
private val SLOTS = listOf(
    FanSlot(4f, 124f, -4f, 1f, 5), FanSlot(92f, 50f, 7f, 0.9f, 4), FanSlot(-18f, 0f, -11f, 0.86f, 3),
    FanSlot(118f, 150f, 12f, 0.82f, 2), FanSlot(124f, -10f, -4f, 0.8f, 1)
)
private val CLOSED = FanSlot(4f, 124f, 0f, 0.96f, 0)

// На весь запуск застосунку: вхід віяла грає раз, а дотик зупиняє тур до наступного запуску.
private object FanSession {
    var opened = false
    var touched by mutableStateOf(false)
}

/**
 * Помаранчева панель «Від людей»: чипи типів, віяло й «Зібрати своїх». Кожні 5,6 с наперед виходить наступний квиток,
 * поки світ відкритий ([active]) і саме віяло на екрані; будь-який дотик зупиняє тур. «Зменшити рух» — розкрите віяло
 * без туру.
 */
@Composable
internal fun PeoplePanel(active: Boolean, onCreate: () -> Unit, modifier: Modifier = Modifier) {
    val tone = panelColors(PanelTone.Orange)
    val reduced = Poruch.reducedMotion
    // Віяло під списком зустрічей: вхід не має зіграти за краєм екрана, поки видно лише заголовок панелі.
    var onScreen by remember { mutableStateOf(false) }
    val live = active && onScreen
    var front by rememberSaveable { mutableIntStateOf(0) }
    val touched = FanSession.touched
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(live, touched, reduced) {
        if (!live || touched || reduced) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(FAN_TOUR_MS)
                front = (front + 1) % FAN_KINDS.size
            }
        }
    }
    val pick: (Int) -> Unit = { FanSession.touched = true; front = it }
    Column(
        modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            // Без обрізки: квитки віяла вилітають за панель.
            .background(tone.fill, RoundedCornerShape(Corner.panel))
            .padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 22.dp)
    ) {
        val title = capped(40f)
        Text(
            stringResource(R.string.home_people_title), Modifier.semantics { heading() },
            style = heavy(title, title * 0.94f, -0.02f * title), color = tone.text
        )
        Row(
            Modifier
                .padding(top = 16.dp)
                .bleed(20.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FAN_KINDS.forEachIndexed { index, kind -> KindChip(kind, index == front) { pick(index) } }
        }
        MeetupFan(
            front, pick, live, still = touched || reduced,
            Modifier.padding(top = 16.dp).onVisibilityChanged(minFractionVisible = Motion.SCENE_VISIBLE) { onScreen = it }
        )
        Box(
            Modifier
                .padding(top = 14.dp)
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Paper.print)
                .pressable(onClick = onCreate),
            contentAlignment = Alignment.Center
        ) { Text(stringResource(R.string.home_people_gather), style = heavy(21f), color = Paper.face) }
    }
}

@Composable
private fun KindChip(kind: MeetupTemplate, selected: Boolean, onClick: () -> Unit) {
    val fill by animateColorAsState(if (selected) Paper.print else Paper.print.copy(alpha = 0.1f), tween(200), label = "kind")
    val ink by animateColorAsState(if (selected) Paper.face else Paper.print, tween(200), label = "kind-ink")
    Row(
        Modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .drawBehind { drawRect(fill) }
            .semantics { this.selected = selected }
            .pressable(pressedScale = 0.95f, onClick = onClick)
            .padding(start = 12.dp, end = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(16.dp)
                .background(Paper.face, CircleShape)
                .padding(2.dp)
                .background(genrePaint(kind.category), CircleShape)
        )
        BasicText(stringResource(kind.label), style = heavy(capped(17f)), color = { ink }, maxLines = 1)
    }
}

/**
 * Пʼять квитків «Ваша зустріч» на час, який запропонує створення ([QuickEvent.defaultStart]). Передній заповнюється місце
 * за місцем (усі за 2,4 с), потім дві людини в черзі. Віяло — ілюстрація: TalkBack читає чипи типів.
 */
@Composable
private fun MeetupFan(front: Int, onPick: (Int) -> Unit, live: Boolean, still: Boolean, modifier: Modifier = Modifier) {
    val reduced = Poruch.reducedMotion
    var fanned by remember { mutableStateOf(reduced || FanSession.opened) }
    LaunchedEffect(live) {
        if (fanned || !live) return@LaunchedEffect
        delay(FAN_OPEN_DELAY_MS)
        fanned = true
        FanSession.opened = true
    }
    val today = stringResource(R.string.today)
    val tomorrow = stringResource(R.string.tomorrow)
    // Час рахуємо знову з кожним дотиком (новий передній квиток), а не раз: віяло може стояти годинами.
    val (time, day) = remember(today, tomorrow, front) {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val start = Instant.ofEpochMilli(QuickEvent.defaultStart(now, zone.id)).atZone(zone)
        val sameDay = start.toLocalDate() == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        start.format(DateTimeFormatter.ofPattern("HH:mm")) to if (sameDay) today else tomorrow
    }
    // Уже бачене віяло (вхід зіграв раніше за цей запуск) стоїть заповненим; заповнення грає лише на екрані.
    var played by remember { mutableIntStateOf(if (FanSession.opened) front else -1) }
    var fill by remember { mutableIntStateOf(if (FanSession.opened) FAN_KINDS[front].seats + 2 else 0) }
    LaunchedEffect(front, still, live) {
        val seats = FAN_KINDS[front].seats
        if (still) { fill = ceil(seats * 0.6).toInt(); return@LaunchedEffect }
        if (!live || played == front) return@LaunchedEffect
        fill = 1
        delay(700)
        while (fill < seats + 2) {
            fill++
            delay(if (fill < seats) 2_400L / seats else 700L)
        }
        played = front
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(300.dp)
            .offset(x = (-8).dp)
            .decorative()
    ) {
        FAN_KINDS.forEachIndexed { index, kind ->
            val place = (index - front + FAN_KINDS.size) % FAN_KINDS.size
            val slot = SLOTS[place]
            FanTicket(
                kind, time, day, if (place == 0) fill else 0, place == 0,
                Modifier
                    .zIndex(slot.z.toFloat())
                    .fanSlot(if (fanned) slot else CLOSED, delayMs = 360 - slot.z * 60)
            ) { onPick(index) }
        }
    }
}

@Composable
private fun Modifier.fanSlot(slot: FanSlot, delayMs: Int): Modifier {
    val spec = if (Poruch.reducedMotion) snap() else tween<Float>(850, delayMs, Motion.springy)
    val x by animateFloatAsState(slot.x, spec, label = "fan-x")
    val y by animateFloatAsState(slot.y, spec, label = "fan-y")
    val rotation by animateFloatAsState(slot.rotation, spec, label = "fan-r")
    val scale by animateFloatAsState(slot.scale, spec, label = "fan-s")
    return graphicsLayer {
        translationX = x.dp.toPx()
        translationY = y.dp.toPx()
        rotationZ = rotation
        scaleX = scale
        scaleY = scale
        transformOrigin = TransformOrigin(0.3f, 0.5f)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FanTicket(
    kind: MeetupTemplate, time: String, day: String, filled: Int, front: Boolean, modifier: Modifier, onClick: () -> Unit
) {
    val paint = genrePaint(kind.category)
    val stub = 96.dp
    val length = stub * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    val shape = remember(length) { TicketShape(length, false, Corner.ticketLarge, 10.dp, fromStart = true) }
    val queue = filled - kind.seats
    LiveTicket(
        paint, stub = { StubClock(time, day, genrePrint(kind.category), timeSize = 44f, daySize = 12f) },
        modifier
            .wrapContentSize(Alignment.TopStart, unbounded = true)
            .size(300.dp, 172.dp)
            // Тінь — зсунута підкладка без розмиття: розмита тінь на квитку, що обертається, перераховується щокадру.
            .drawWithCache {
                val outline = shape.createOutline(size, layoutDirection, this)
                val drop = 8.dp.toPx()
                onDrawBehind { translate(top = drop) { drawOutline(outline, FAN_DROP) } }
            }
            .pressable(pressedScale = 1f, role = null, shape = shape, onClick = onClick),
        stubLength = stub, radius = Corner.ticketLarge
    ) {
        Column(
            Modifier
                .align(Alignment.CenterStart)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(stringResource(kind.label), style = heavy(23f), color = Paper.print, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.home_fan_yours, stringResource(categoryLabel(kind.category))),
                style = PoruchType.descriptor, color = Paper.printSoft, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            FlowRow(
                Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) { repeat(kind.seats) { FanDot(it < filled, paint) } }
            val dark = front && queue > 0
            val text = when {
                dark -> stringResource(R.string.home_fan_queue, kind.seats, kind.seats, queue)
                front -> "$filled " + stringResource(R.string.seats_of, kind.seats)
                else -> pluralStringResource(R.plurals.home_fan_free, kind.seats, kind.seats)
            }
            Text(
                text,
                Modifier
                    .offset(x = if (dark) 0.dp else (-8).dp)
                    .background(if (dark) Paper.print else Color.Transparent, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                style = heavy(15f), color = if (dark) Paper.face else Paper.print, maxLines = 1
            )
        }
    }
}

/** Кружок місця на квитку віяла: зайняте вискакує пружиною .2 → 1,3 → 1 за 450 мс. */
@Composable
private fun FanDot(on: Boolean, paint: Color) {
    val reduced = Poruch.reducedMotion
    val scale = remember { Animatable(1f) }
    LaunchedEffect(on) {
        if (!on || reduced) return@LaunchedEffect
        scale.snapTo(0.2f)
        scale.animateTo(1f, keyframes { durationMillis = 450; 1.3f at 270 })
    }
    Box(
        Modifier
            .size(13.dp)
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .then(if (on) Modifier.background(paint, CircleShape) else Modifier)
            .border(2.dp, if (on) paint else Paper.print.copy(alpha = 0.22f), CircleShape)
    )
}

/** «N зустрічі збирають зараз»: число з індексу міста, те саме, що на мапі з «Від людей». */
@Composable
internal fun PeopleCount(rooms: Int, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    val text = pluralStringResource(R.plurals.home_people_count, rooms, rooms)
    Row(
        modifier.clearAndSetSemantics { contentDescription = "$rooms " + text.replace('\n', ' '); heading() },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        val big = capped(66f, 1f)
        BasicText(
            groupedNumber(rooms),
            style = PoruchType.numeral.copy(color = colors.ink, fontSize = big.sp, lineHeight = (big * 0.8f).sp)
        )
        val small = capped(23f)
        Text(text, style = heavy(small, small * 1.02f), color = colors.ink)
    }
}

/**
 * Квиток зустрічі людей 150: хто збирає й де, місця крапками й «Ще N місця · відлік»; останнє місце — рожевим. Для
 * афіші, де шукають компанію, [company] — скільки людей шукає, без місць.
 */
@Composable
internal fun PeopleTicket(event: Event, company: Int?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val words = dateWords()
    val (time, day) = remember(event, words) { stubParts(event, words) }
    val countdown = rememberCountdown(event, withinDays = Countdown.TICKET_DAYS)
    val gathering = event.gathering?.takeIf { company == null }
    val layout = gathering?.let { SeatLayout.of(it.attendeeCount, it.outside, it.capacity) }
    val left = gathering?.seatsLeft
    val fixed = when {
        company != null -> pluralStringResource(R.plurals.company_reason, company, company)
        left == null -> null
        left <= 0 -> stringResource(R.string.stamp_waitlist)
        else -> pluralStringResource(R.plurals.home_people_left, left, left)
    }
    // Відлік — лише поруч із вільними місцями чи без них; читається в листку й у semantics.
    val ticks = company == null && (left == null || left > 0)
    val res = LocalResources.current
    val status = { c: Countdown? ->
        if (!ticks) fixed else listOfNotNull(fixed, c?.let { countdownText(res, it) }).joinToString(" · ").ifBlank { null }
    }
    val seats = layout?.let { seatsSentence(it) }
    val base = ticketA11yLabel(event)
    val hot = left == 1
    val paint = ticketStub(event)
    val host = gathering?.organizerName?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.hosted_by, it) }
    LiveTicket(
        paint, stub = { StubClock(time, day, ticketPrint(event)) },
        modifier
            .fillMaxWidth()
            .heightIn(min = 150.dp)
            .ticketSemantics({ a11yWith(base, seats, status(countdown.value)) }, onClick)
            .pressable(role = null, shape = RoundedCornerShape(Corner.ticketLarge), onClick = onClick),
        radius = Corner.ticketLarge
    ) {
        Column(
            Modifier
                .align(Alignment.CenterStart)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text(event.cardTitle, style = heavy(21f, 21.8f), color = Paper.print, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val line = listOfNotNull(host, event.placeLabel.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { placeAndSource(event) }
            if (line.isNotBlank()) Text(line, style = PoruchType.descriptor, color = Paper.printSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            layout?.let {
                SeatDots(
                    it, paint, size = SeatSize.Small, free = Paper.print.copy(alpha = 0.25f), ring = Paper.print,
                    track = Paper.print.copy(alpha = 0.12f)
                )
            }
            Ticking(countdown) { c -> status(c)?.let {
                Text(
                    it,
                    Modifier
                        .offset(x = if (hot) 0.dp else (-8).dp)
                        .background(if (hot) Paper.hot else Color.Transparent, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    style = heavy(15f), color = if (hot) Paper.face else Paper.print, maxLines = 1
                )
            } }
        }
    }
}
