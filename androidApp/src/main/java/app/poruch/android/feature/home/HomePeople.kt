package app.poruch.android.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Text
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.poruch.android.R
import app.poruch.shared.PostMoodTile
import app.poruch.domain.PostMood
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateContentSize
import app.poruch.android.feature.editor.label
import app.poruch.android.ui.*
import app.poruch.domain.Countdown
import app.poruch.domain.Event
import app.poruch.domain.MeetupTemplate
import app.poruch.domain.QuickEvent
import app.poruch.domain.SeatLayout
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import androidx.compose.ui.platform.LocalResources

private const val FAN_TOUR_MS = 5_600L
private const val FAN_OPEN_DELAY_MS = 380L
private val FAN_DROP = Paper.print.copy(alpha = 0.2f)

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

/** «N зустрічі збирають зараз»: число з індексу міста, те саме, що на мапі з «Від людей». [plural] — інший підпис до числа. */
@Composable
internal fun PeopleCount(rooms: Int, modifier: Modifier = Modifier, plural: Int = R.plurals.home_people_count) {
    val colors = Poruch.colors
    val text = pluralStringResource(plural, rooms, rooms)
    Row(
        modifier.clearAndSetSemantics { contentDescription = "$rooms " + text.replace('\n', ' '); heading() },
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val big = capped(66f, 1f)
        BasicText(
            groupedNumber(rooms), Modifier.alignBy(LastBaseline),
            style = PoruchType.numeral.copy(color = colors.ink, fontSize = big.sp, lineHeight = (big * 0.8f).sp)
        )
        val small = capped(23f)
        Text(text, Modifier.alignBy(LastBaseline), style = heavy(small, small * 1.02f), color = colors.ink)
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


/**
 * «N анонсів від закладів і людей» і плитки настроїв ([HomeScreenState.postMoods]): віяло трьох найближчих оголошень,
 * дієслово, скільки, від якої ціни й коли найближче. Відкрита плитка розгортає [rail] одразу під своїм рядком.
 */
@Composable
internal fun PostMoods(
    tiles: List<PostMoodTile>, open: PostMood?, count: Int, modifier: Modifier = Modifier,
    onSelect: (PostMood) -> Unit, rail: @Composable () -> Unit
) {
    val perRow = if (LocalDensity.current.fontScale > 1.3f) 1 else 2
    Column(
        modifier.then(if (Poruch.reducedMotion) Modifier else Modifier.animateContentSize()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PeopleCount(count, Modifier.padding(horizontal = Spacing.page).padding(bottom = 6.dp), plural = R.plurals.home_posts_count)
        tiles.chunked(perRow).forEach { row ->
            Row(Modifier.padding(horizontal = Spacing.page).height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { tile -> PostMoodCard(tile, tile.mood == open, Modifier.weight(1f).fillMaxHeight()) { onSelect(tile.mood) } }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
            if (row.any { it.mood == open }) rail()
        }
    }
}

@Composable
private fun PostMoodCard(tile: PostMoodTile, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = Poruch.colors
    val words = dateWords()
    val name = tile.mood.title()
    val price = if (tile.free) stringResource(R.string.post_mood_free)
        else tile.priceFrom?.let { stringResource(R.string.listing_price_from, it.toInt().toString()) }
    val first = listOfNotNull(pluralStringResource(R.plurals.post_mood_count, tile.count, tile.count), price).joinToString(" · ")
    val nearest = tile.fan.firstOrNull()?.let { stubParts(it, words, medium = true) }
        ?.let { (time, day) -> stringResource(R.string.post_mood_nearest, day.lowercase(), time) }
    val meta = listOfNotNull(first, nearest).joinToString("\n")
    val spread by animateFloatAsState(
        if (open) 1.5f else 1f, if (Poruch.reducedMotion) snap() else spring(dampingRatio = 0.6f, stiffness = 380f), label = "fan"
    )
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .clip(shape)
            .background(colors.surface)
            .border(if (open) 2.dp else 1.dp, if (open) colors.ink else colors.hairline, shape)
            .pressable(shape = shape, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = "$name, ${meta.replace("\n", ", ")}"
                role = Role.Button
                selected = open
                onClick { onClick(); true }
            }
            .padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        MoodFan(tile.fan.take(3), spread, Modifier.fillMaxWidth().height(112.dp))
        Text(name, style = heavy(22f), color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(meta, style = PoruchType.caption, color = colors.inkSecondary)
    }
}

/** Віяло: найближче оголошення спереду з назвою, наступні за ним розходяться ширше, коли плитка відкрита. */
@Composable
private fun MoodFan(cards: List<Event>, spread: Float, modifier: Modifier) {
    val angles = when (cards.size) { 1 -> listOf(0f); 2 -> listOf(-6f, 10f); else -> listOf(0f, -12f, 12f) }
    val flyer = RoundedCornerShape(4.dp)
    Box(modifier, contentAlignment = Alignment.Center) {
        cards.forEachIndexed { index, event ->
            val paint = ticketStub(event)
            Column(
                Modifier
                    .zIndex(if (index == 0) 1f else 0f)
                    .size(72.dp, 96.dp)
                    .graphicsLayer { transformOrigin = TransformOrigin(0.5f, 1.2f); rotationZ = angles[index] * spread }
                    .shadow(2.dp, flyer)
                    .background(Paper.face, flyer)
            ) {
                Box(Modifier.fillMaxWidth().height(24.dp).background(paint))
                if (index == 0) {
                    Text(
                        event.cardTitle, Modifier.padding(start = 6.dp, end = 6.dp, top = 5.dp), style = heavy(10f, 11f), color = Paper.print,
                        maxLines = 4, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** Рейка оголошень відкритого настрою ([HomeScreenState.posts]); дійшовши до краю, просить наступні картки. */
@Composable
internal fun PostsRail(
    posts: List<Event>, saved: List<String>, onMore: () -> Unit, onSave: (String) -> Unit, onOpen: (String) -> Unit
) {
    LaunchedEffect(Unit) { onMore() }
    LazyRow(
        contentPadding = PaddingValues(horizontal = Spacing.page, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.Top
    ) {
        itemsIndexed(posts, key = { _, event -> event.id }) { index, event ->
            if (index == posts.lastIndex) LaunchedEffect(posts.size) { onMore() }
            PostFlyer(event, if (index % 2 == 0) -1.6f else 1.3f, event.id in saved, { onSave(event.id) }) { onOpen(event.id) }
        }
    }
}

private const val FLYER_TABS = 6

/**
 * Анонс закладу чи людей з Instagram: оголошення з дошки з відривними язичками фарби жанру.
 * Відірвав язичок «Хочу» — подія збережена, на оголошенні штамп; ще раз — язичок на місці.
 */
@Composable
internal fun PostFlyer(
    event: Event, tilt: Float, saved: Boolean, onSave: () -> Unit, modifier: Modifier = Modifier, onClick: () -> Unit
) {
    val words = dateWords()
    val (time, day) = remember(event, words) { stubParts(event, words, medium = true) }
    val paint = ticketStub(event)
    val print = ticketPrint(event)
    val canvas = Poruch.colors.canvas
    val tape = Paper.tape
    val reduced = Poruch.reducedMotion
    val own = remember(event.id) { event.id.sumOf { it.code } % FLYER_TABS }
    // Язичок, який людина відірвала сама; збережене раніше — свій для кожної події.
    var torn by remember(event.id) { mutableStateOf<Int?>(null) }
    var hits by remember(event.id) { mutableIntStateOf(0) }
    val gone = if (saved) torn ?: own else null
    val tear = { index: Int ->
        if (!saved) { torn = index; hits++ }
        onSave()
    }
    val label = ticketA11yLabel(event)
    val genre = stringResource(categoryLabel(event.category))
    val saveLabel = stringResource(if (saved) R.string.unsave else R.string.save)
    val tab = stringResource(R.string.post_tab).uppercase()
    val stamp = stringResource(R.string.post_stamp)
    // Росте з шрифтом: на великому назва не вміщалась би.
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    Column(
        modifier
            .width(if (scale > 1.3f) 280.dp else 216.dp)
            .height((268 * scale).dp)
            .graphicsLayer { rotationZ = tilt }
            .drawWithContent {
                drawContent()
                rotate(-tilt * 2.5f, pivot = Offset(size.width / 2, 0f)) {
                    drawRect(tape, Offset(size.width / 2 - 29.dp.toPx(), -10.dp.toPx()), Size(58.dp.toPx(), 20.dp.toPx()))
                }
            }
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .ticketSemantics({ label }, onClick)
                .pressable(role = null, onClick = onClick)
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(Paper.face, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                    .perforation(canvas, at = 0.dp, across = false, fromEnd = true, inset = 11.dp)
                    .padding(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GenreTag(genre, genrePaint(event.category), genrePrint(event.category), size = 12f)
                Text(event.cardTitle, style = heavy(21f, 21.8f), color = Paper.print, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                Text(event.placeLabel.uppercase(), style = stubWord(12f, Paper.printSoft), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BasicText(
                        time, Modifier.alignBy(LastBaseline), maxLines = 1,
                        style = PoruchType.numeral.copy(color = Paper.print, fontSize = 30.sp, lineHeight = 26.sp)
                    )
                    Text(day, Modifier.alignBy(LastBaseline), style = stubWord(12f, Paper.print), maxLines = 1)
                }
            }
            if (saved) PaperStamp(stamp, key = hits, play = hits > 0, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clearAndSetSemantics {
                    contentDescription = saveLabel
                    role = Role.Button
                    onClick { tear(torn ?: own); true }
                },
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            repeat(FLYER_TABS) { index ->
                val off by animateFloatAsState(
                    if (index == gone) 1f else 0f, if (reduced) snap() else spring(dampingRatio = 0.72f, stiffness = 300f), label = "tab"
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0.5f, 0f)
                            rotationZ = 16f * off
                            translationY = 40.dp.toPx() * off
                            alpha = 1f - off
                        }
                        .background(paint, RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp))
                        .pressable(role = null, pressedScale = 1f) { tear(index) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(tab, Modifier.graphicsLayer { rotationZ = -90f }, style = stubWord(11f, print), maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Preview(widthDp = 360)
@Composable
private fun PostsRailPreview() = PoruchTheme(dark = false) {
    Box(Modifier.background(Poruch.colors.canvas).padding(vertical = Spacing.page)) {
        PostsRail(
            listOf(
                PREVIEW_POST,
                PREVIEW_POST.copy(id = "b", title = "Кіновечір з ліпкою з глини: «Клаус»", category = app.poruch.domain.EventCategory.ART)
            ),
            listOf("b"), {}, {}
        ) {}
    }
}

@Preview(widthDp = 360, heightDp = 720)
@Composable
private fun PostMoodsDarkPreview() = PoruchTheme(dark = true) {
    val clay = PREVIEW_POST.copy(id = "b", title = "Кіновечір з ліпкою з глини: «Клаус»", category = app.poruch.domain.EventCategory.ART)
    Box(Modifier.background(Poruch.colors.canvas).padding(vertical = Spacing.page)) {
        PostMoods(
            listOf(
                PostMoodTile(PostMood.HANDS, 7, listOf(clay, clay.copy(id = "c"), clay.copy(id = "d")), 300.0, false),
                PostMoodTile(PostMood.PLAY, 3, listOf(PREVIEW_POST), 250.0, false),
                PostMoodTile(PostMood.TALK, 4, listOf(PREVIEW_POST.copy(id = "t", category = app.poruch.domain.EventCategory.SOCIAL)), null, true)
            ),
            PostMood.PLAY, 26, onSelect = {}
        ) { PostsRail(listOf(PREVIEW_POST), emptyList(), {}, {}) {} }
    }
}

private val PREVIEW_POST = Event(
    id = "preview", title = "«Святкова Наша гра» — квіз The Quiz", description = "", category = app.poruch.domain.EventCategory.GAMES,
    city = "Одеса", address = "Ресторан Black Sea, Дерибасівська, 1", startsAt = "2026-12-21T17:00:00Z", endsAt = "2026-12-21T19:00:00Z",
    timeZone = "Europe/Kyiv", status = app.poruch.domain.EventStatus.PUBLISHED, latitude = 46.48, longitude = 30.73
)

