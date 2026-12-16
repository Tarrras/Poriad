package app.poruch.android.feature.account

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.poruch.android.R
import app.poruch.android.feature.detail.LiveFace
import app.poruch.android.ui.*
import app.poruch.domain.Event
import app.poruch.domain.PassLevel
import app.poruch.domain.PassRules
import app.poruch.domain.PassStamp
import app.poruch.domain.Profile
import app.poruch.domain.ProfilePass
import app.poruch.domain.StampProgress
import app.poruch.domain.Stub
import app.poruch.shared.OrganizerPanel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.min

// Профіль-пропуск (превʼю Profile): квиток з рівнем, стрічка до наступного, корінці, жанри й штампи. Рух — раз за запуск і
// лише на екрані; дотик його закінчує, «зменшити рух» показує підсумок.

// Нахил кожного зі штампів по черзі.
private val TURNS = listOf(-6f, 4f, -3f, 7f, -8f, 5f, -4f, 6f)
/** Стос корінців: зсув від центру, зсув униз і поворот кожного з дев'яти верхніх. */
private val PILE = listOf(
    Triple(0, 4, -4f), Triple(-30, 14, -13f), Triple(32, 8, 11f), Triple(-14, 22, 7f), Triple(24, 26, -9f),
    Triple(-36, 30, 15f), Triple(8, 34, -16f), Triple(36, 36, 5f), Triple(-6, 40, 12f)
)
private val STUB_W = 132.dp
private val STUB_H = 176.dp
private val STUB_STEP = 142.dp
private val HIT = CubicBezierEasing(0.55f, 0f, 0.8f, 0.3f)

// ponytail: java.time, бо kotlinx-datetime у core — `implementation`, і `stub.local` застосунку не видно. Перейти на local, коли ядро віддасть дату.
private val DAY_MONTH: java.time.format.DateTimeFormatter = java.time.format.DateTimeFormatter.ofPattern("dd.MM")

private fun Stub.dayMonth(): String = java.time.Instant.ofEpochMilli(startsAt.toEpochMilliseconds())
    .atZone(runCatching { java.time.ZoneId.of(timeZone) }.getOrDefault(java.time.ZoneId.systemDefault())).format(DAY_MONTH)

/** Вхід стосу й стрічки — раз за запуск, як віяло «Від людей». */
private object PassSession {
    var tape = false
    var pile = false
}

/** Extra Condensed великих чисел і імені на пропуску. */
internal fun xheavy(size: Float, line: Float = size): TextStyle =
    PoruchType.numeral.copy(fontSize = size.sp, lineHeight = line.sp, fontFeatureSettings = "tnum")

/** Група рядків живого «Корінця»: поверхня з кутом 20, уночі — волосина замість тіні. */
@Composable
internal fun Modifier.liveGroup(): Modifier {
    val colors = Poruch.colors
    val shape = RoundedCornerShape(20.dp)
    return fillMaxWidth().clip(shape).background(colors.surface).then(if (colors.dark) Modifier.border(1.dp, colors.hairline, shape) else Modifier)
}

/** «7 / 11»: хвіст після числа тихішим кольором. */
@Composable
private fun CountOf(done: Int, total: Int, ink: Color, tail: Color) {
    val text = stringResource(R.string.pass_count_of, done, total)
    val spoken = stringResource(R.string.attendees_short, done, total)
    val cut = text.indexOf(' ').takeIf { it > 0 } ?: text.length
    Text(
        buildAnnotatedString { append(text.take(cut)); withStyle(SpanStyle(color = tail)) { append(text.drop(cut)) } },
        Modifier.semantics { contentDescription = spoken },
        style = xheavy(34f, 34f), color = ink, maxLines = 1
    )
}

@Composable
private fun SectionTitle(text: String, ink: Color, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, style = heavy(26f), color = ink)

internal fun DrawScope.dots(color: Color, from: Offset, to: Offset) {
    val dot = 3.dp.toPx()
    drawLine(color, from, to, strokeWidth = dot, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, dot * 2)))
}

private fun Modifier.dashed(color: Color, radius: Dp, width: Dp = 2.dp) = drawBehind {
    val w = width.toPx()
    drawRoundRect(
        color, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(radius.toPx() - w / 2),
        style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
    )
}

// ── Пропуск ────────────────────────────────────────────────────────────────────────────────────────────────────

@Composable
internal fun PassCard(state: ProfileState, onIntent: (ProfileIntent) -> Unit, modifier: Modifier = Modifier) {
    val pass = state.pass.pass
    val signed = state.signedIn
    val category = if (signed) pass.color else app.poruch.domain.EventCategory.SOCIAL
    val paint = genrePaint(category)
    val print = genrePrint(category)
    val stubW = 104.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    val shape = TicketShape(stubW, radius = 26.dp, notch = 12.dp)
    Row(modifier.fillMaxWidth().clip(shape).background(Paper.face).height(IntrinsicSize.Min)) {
        Column(Modifier.weight(1f).padding(start = 20.dp, end = 18.dp, top = 20.dp, bottom = 22.dp)) {
            val profile = state.profile
            if (signed) PassOwner(profile, onIntent) else PassGuest(onIntent)
        }
        Column(
            Modifier.width(stubW).fillMaxHeight().background(paint)
                .drawBehind { dots(Paper.face, Offset(1.5.dp.toPx(), 15.dp.toPx()), Offset(1.5.dp.toPx(), size.height - 15.dp.toPx())) }
                .padding(horizontal = 8.dp, vertical = 16.dp)
                .semantics(mergeDescendants = true) { },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
        ) {
            if (signed) {
                Text(stringResource(R.string.pass_level).uppercase(), style = stubWord(12f, print.copy(alpha = 0.85f)))
                Text((pass.level?.number ?: 0).toString(), style = xheavy(78f, 64f), color = print, maxLines = 1)
                pass.level?.let { Text(stringResource(levelName(it)), style = heavy(14f, 15f), color = print, textAlign = TextAlign.Center) }
            } else {
                Text("№", Modifier.clearAndSetSemantics { }, style = xheavy(44f), color = print)
                Box(
                    Modifier.width(56.dp).height(3.dp).graphicsLayer { alpha = 0.7f }
                        .drawBehind { dots(print, Offset(0f, size.height / 2), Offset(size.width, size.height / 2)) }
                        .clearAndSetSemantics { }
                )
            }
        }
    }
}

private fun levelName(level: PassLevel) = when (level) {
    PassLevel.FIRST -> R.string.pass_level_first
    PassLevel.REGULAR -> R.string.pass_level_regular
    PassLevel.SOUL -> R.string.pass_level_soul
    PassLevel.LEGEND -> R.string.pass_level_legend
}

@Composable
private fun PassOwner(profile: Profile?, onIntent: (ProfileIntent) -> Unit) {
    val name = profile?.name.orEmpty()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(Modifier.background(Paper.print, CircleShape).padding(2.dp)) {
            LiveFace(name, profile?.avatarUrl, profile?.userId.orEmpty(), 64.dp, ring = Paper.face)
        }
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Paper.pencil)
                .pressable(shape = CircleShape) { onIntent(ProfileIntent.ShowEdit(true)) },
            contentAlignment = Alignment.Center
        ) { Icon(PoruchIcons.edit, stringResource(R.string.profile_edit), Modifier.size(18.dp), tint = Paper.print) }
    }
    Text(name, Modifier.padding(top = 14.dp), style = xheavy(38f, 35f), color = Paper.print)
    val since = memberSince(profile?.memberSince)?.let { stringResource(R.string.profile_member_since, it) }
    val line = listOfNotNull(profile?.instagram?.takeIf { it.isNotBlank() }?.let { "@" + it.removePrefix("@") }, since).joinToString(" · ")
    if (line.isNotEmpty()) Text(
        line, Modifier.padding(top = 8.dp), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = Paper.printSoft
    )
}

@Composable
private fun PassGuest(onIntent: (ProfileIntent) -> Unit) {
    Box(Modifier.size(64.dp).dashed(Paper.blankInk, 32.dp, 2.5.dp), contentAlignment = Alignment.Center) {
        Icon(PoruchIcons.person, null, Modifier.size(28.dp), tint = Paper.faint)
    }
    Text(
        stringResource(R.string.pass_guest_title), Modifier.padding(top = 14.dp).semantics { heading() },
        style = xheavy(38f, 35f), color = Paper.print
    )
    Text(
        stringResource(R.string.pass_guest_body), Modifier.padding(top = 8.dp),
        fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Paper.printSoft
    )
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.padding(top = 16.dp).fillMaxWidth().heightIn(min = 52.dp).clip(shape).background(Paper.print)
            .pressable(shape = shape) { onIntent(ProfileIntent.SignIn) },
        contentAlignment = Alignment.Center
    ) { Text(stringResource(R.string.profile_guest_cta), style = heavy(20f), color = Paper.face) }
}

/** Стрічка під пропуском: поділки до наступного рівня, заповнені синім. */
@Composable
internal fun PassTape(pass: ProfilePass, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    val blue = panelColors(PanelTone.Blue).fill
    val play = remember(pass.tapeFilled > 0) { pass.tapeFilled > 0 && !PassSession.tape }
    val reduced = Poruch.reducedMotion
    var onScreen by remember { mutableStateOf(false) }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().height(22.dp).clearAndSetSemantics { }
                .onVisibilityChanged(minFractionVisible = Motion.SCENE_VISIBLE) { onScreen = it },
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            repeat(pass.tapeTotal) { i ->
                val filled = i < pass.tapeFilled
                val grow = remember(filled) { Animatable(if (filled && play && !reduced) 0.2f else 1f) }
                LaunchedEffect(onScreen, filled) {
                    if (!onScreen || grow.value == 1f) return@LaunchedEffect
                    PassSession.tape = true
                    delay(300L + i * 60L)
                    grow.animateTo(1f, tween(400, easing = Motion.springy))
                }
                Box(
                    Modifier.weight(1f).fillMaxHeight().graphicsLayer { scaleY = grow.value }
                        .background(if (filled) blue else colors.hairline, RoundedCornerShape(4.dp))
                )
            }
        }
        val line = when {
            pass.next == null -> stringResource(R.string.pass_tape_top)
            pass.level == null -> stringResource(R.string.pass_tape_first)
            else -> pluralStringResource(R.plurals.pass_tape_next, pass.toNext, stringResource(levelName(pass.next!!)), pass.toNext)
        }
        Text(line, Modifier.padding(top = 10.dp), style = heavy(19f, 22f), color = colors.ink)
    }
}

/** Гостеві замість корінців — три порожні місця пунктиром. */
@Composable
internal fun PassGhosts(modifier: Modifier = Modifier) {
    val line = Poruch.colors.hairline
    Box(modifier.fillMaxWidth().height(150.dp).clearAndSetSemantics { }, contentAlignment = Alignment.TopCenter) {
        listOf(-70 to -12f, 70 to 10f, 0 to -2f).forEach { (x, turn) ->
            Box(
                Modifier.padding(top = 10.dp).offset(x = x.dp).size(110.dp, 140.dp).graphicsLayer { rotationZ = turn }
                    .dashed(line, 14.dp, 2.5.dp)
            )
        }
    }
}

// ── Організатор ────────────────────────────────────────────────────────────────────────────────────────────────

@Composable
internal fun OrganizerCard(panel: OrganizerPanel, onIntent: (ProfileIntent) -> Unit, modifier: Modifier = Modifier) {
    val tone = panelColors(PanelTone.Blue)
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(tone.fill).padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 20.dp)) {
        Text(
            stringResource(R.string.pass_org_kicker).uppercase(),
            Modifier.background(Paper.face, RoundedCornerShape(6.dp)).padding(start = 8.dp, end = 8.dp, top = 5.dp, bottom = 4.dp),
            style = stubWord(13f, Paper.print)
        )
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(
                panel.came to R.plurals.pass_org_came, panel.held to R.plurals.pass_org_held, panel.followers to R.plurals.pass_org_followers
            ).forEach { (value, label) ->
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                    Text(value.toString(), style = xheavy(52f, 46f), color = tone.text, maxLines = 1)
                    Text(pluralStringResource(label, value), fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = tone.text)
                }
            }
        }
        val shape = RoundedCornerShape(14.dp)
        Box(
            Modifier.padding(top = 18.dp).fillMaxWidth().heightIn(min = 48.dp).clip(shape).background(Paper.face)
                .pressable(shape = shape) { onIntent(ProfileIntent.OpenOrganizing) },
            contentAlignment = Alignment.Center
        ) { Text(stringResource(R.string.pass_org_events), style = heavy(18f), color = Paper.print) }
    }
}

// ── Корінці ────────────────────────────────────────────────────────────────────────────────────────────────────

/** Верхній край корінця з напівкруглими вирізами кожні 12 dp, як відірваний від квитка. */
private object TornShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val step = 12.dp.toPx()
        val r = 5.dp.toPx()
        val bites = Path()
        var x = step / 2
        while (x < size.width) { bites.addOval(Rect(Offset(x, 0f), r)); x += step }
        val body = Path().apply { addRoundRect(RoundRect(size.toRect(), CornerRadius(14.dp.toPx()))) }
        Outline.Generic(Path.combine(PathOperation.Difference, body, bites))
    }
}

@Composable
internal fun PassStubs(stubs: List<Stub>, onIntent: (ProfileIntent) -> Unit, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    val n = stubs.size
    var row by rememberSaveable { mutableStateOf(false) }
    val spread = row && n > 0
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.pass_stubs), colors.ink, Modifier.weight(1f))
            if (spread) {
                val shape = RoundedCornerShape(50)
                Box(
                    Modifier.heightIn(min = 36.dp).clip(shape).background(colors.surface)
                        .then(if (colors.dark) Modifier.border(1.dp, colors.hairline, shape) else Modifier)
                        .pressable(shape = shape) { row = false }.padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) { Text(stringResource(R.string.pass_stubs_stack), style = heavy(16f), color = colors.ink) }
            } else Text(n.toString(), style = xheavy(34f), color = colors.ink)
        }
        Text(
            stringResource(if (n > 0) R.string.pass_stubs_body else R.string.pass_stubs_empty_body),
            Modifier.padding(horizontal = 16.dp).padding(top = 6.dp), fontSize = 15.sp, lineHeight = 20.sp, color = colors.inkSecondary
        )
        if (n == 0) Row(Modifier.padding(horizontal = 16.dp).padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(84.dp, 112.dp).graphicsLayer { alpha = 0.7f }.dashed(colors.inkTertiary, 12.dp, 2.5.dp))
            Text(stringResource(R.string.pass_stubs_empty), Modifier.padding(start = 16.dp), style = heavy(20f, 23f), color = colors.ink)
        } else BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            val width = maxWidth
            val density = LocalDensity.current
            val strip = rememberLazyListState()
            // Звідки корінці їдуть у стос: з тих місць стрічки, де їх лишили (скільки dp прокручено).
            var rolled by remember { mutableStateOf<Float?>(null) }
            // Вхід стосу вирішується, коли корінці вперше є: до завантаження список порожній.
            val drops = remember { !reduced && !PassSession.pile }
            var onScreen by remember { mutableStateOf(false) }
            val spreadLabel = pluralStringResource(R.plurals.a11y_pass_stubs_spread, n, n)
            fun pileAt(i: Int) = PILE.getOrElse(i) { Triple(0, 0, 0f) }.let { (dx, dy, turn) -> Triple((width - STUB_W).value / 2 + dx, 14f + dy, turn) }
            if (spread) {
                LaunchedEffect(strip) {
                    snapshotFlow { strip.firstVisibleItemIndex * STUB_STEP.value + with(density) { strip.firstVisibleItemScrollOffset.toDp().value } }
                        .collect { rolled = it }
                }
                // Розкладено — стрічка: компонується лише видиме, а верхні корінці стосу їдуть зі своїх місць.
                LazyRow(
                    Modifier.fillMaxWidth().height(236.dp), state = strip,
                    contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(STUB_STEP - STUB_W)
                ) {
                    itemsIndexed(stubs, key = { _, stub -> stub.id }) { i, stub ->
                        Box(Modifier.size(STUB_W, 236.dp)) {
                            val from = pileAt(i).takeIf { i < PILE.size }?.let { (x, y, turn) -> Triple(x - (16f + i * STUB_STEP.value), y, turn) }
                            StubCard(
                                stub, 0f, 26f, 0f, spread = true, delay = min(i * 35, 300), drop = false, dropDelay = 0, onScreen = true,
                                modifier = Modifier, from = from
                            ) { onIntent(ProfileIntent.OpenStub(stub)) }
                        }
                    }
                }
            } else Box(
                Modifier.fillMaxWidth().height(236.dp)
                    .onVisibilityChanged(minFractionVisible = Motion.SCENE_VISIBLE) { onScreen = it }
                    .pressable(pressedScale = 1f) { row = true }
                    .clearAndSetSemantics { role = Role.Button; contentDescription = spreadLabel }
            ) {
                // Згорнуто видно лише верхні корінці стосу: решта лежить під ними й не компонується.
                val back = rolled
                stubs.take(PILE.size).forEachIndexed { i, stub ->
                    key(stub.id) {
                        val (x, y, turn) = pileAt(i)
                        StubCard(
                            stub, x, y, turn, spread = false,
                            delay = min((min(n, PILE.size) - i) * 25, 300),
                            drop = drops && back == null, dropDelay = (min(n, PILE.size) - 1 - i) * 70, onScreen = onScreen,
                            modifier = Modifier.zIndex((PILE.size - i).toFloat()),
                            from = back?.let { Triple(16f + i * STUB_STEP.value - it, 26f, 0f) }
                        ) { }
                    }
                }
            }
        }
    }
}

@Composable
private fun StubCard(
    stub: Stub, x: Float, y: Float, turn: Float, spread: Boolean, delay: Int, drop: Boolean, dropDelay: Int, onScreen: Boolean,
    modifier: Modifier, from: Triple<Float, Float, Float>? = null, onOpen: () -> Unit
) {
    val reduced = Poruch.reducedMotion
    // [from] — звідки корінець їде, коли стос розкладають у стрічку чи збирають назад.
    val px = remember { Animatable(if (reduced) x else from?.first ?: x) }
    val py = remember { Animatable(if (reduced) y else from?.second ?: y) }
    val pr = remember { Animatable(if (reduced) turn else from?.third ?: turn) }
    LaunchedEffect(x, y, turn) {
        if (reduced || (px.value == x && py.value == y && pr.value == turn)) { px.snapTo(x); py.snapTo(y); pr.snapTo(turn); return@LaunchedEffect }
        delay(delay.toLong())
        val spec = tween<Float>(600, easing = Motion.springy)
        launch { px.animateTo(x, spec) }
        launch { py.animateTo(y, spec) }
        pr.animateTo(turn, spec)
    }
    val fall = remember { Animatable(if (drop) 0f else 1f) }
    LaunchedEffect(onScreen, spread) {
        if (fall.value == 1f) return@LaunchedEffect
        // Дотик розкладає стос: падіння закінчується одразу.
        if (spread) { fall.snapTo(1f); return@LaunchedEffect }
        if (!onScreen) return@LaunchedEffect
        PassSession.pile = true
        delay(dropDelay.toLong())
        fall.animateTo(1f, tween(550, easing = Motion.springy))
    }
    val paint = genrePaint(stub.category)
    val print = genrePrint(stub.category)
    val date = remember(stub) { stub.dayMonth() }
    Column(
        modifier
            .graphicsLayer {
                translationX = px.value.dp.toPx(); translationY = py.value.dp.toPx() - 90.dp.toPx() * (1f - fall.value)
                rotationZ = pr.value - 10f * (1f - fall.value); alpha = fall.value.coerceIn(0f, 1f)
            }
            .size(STUB_W, STUB_H)
            .drawWithCache {
                val outline = TornShape.createOutline(size, layoutDirection, this)
                onDrawBehind { translate(top = 6.dp.toPx()) { drawOutline(outline, Paper.drop) } }
            }
            .clip(TornShape).background(Paper.face)
            .then(
                if (spread) Modifier.pressable(pressedScale = 0.96f, onClick = onOpen).semantics(mergeDescendants = true) { }
                else Modifier
            )
    ) {
        Box(
            Modifier.fillMaxWidth().height(62.dp).background(paint)
                .drawBehind { dots(Paper.face, Offset(6.dp.toPx(), size.height - 1.5.dp.toPx()), Offset(size.width - 6.dp.toPx(), size.height - 1.5.dp.toPx())) },
            contentAlignment = Alignment.Center
        ) { Icon(categoryIcon(stub.category), null, Modifier.size(26.dp), tint = print) }
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(date, style = xheavy(28f, 25f), color = Paper.print, maxLines = 1)
            Text(
                stub.title, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, color = Paper.print,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ── Жанри ──────────────────────────────────────────────────────────────────────────────────────────────────────

@Composable
internal fun PassGenres(pass: ProfilePass, next: Event?, onIntent: (ProfileIntent) -> Unit, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.pass_genres), colors.ink, Modifier.weight(1f))
            CountOf(pass.genresSeen, PassRules.GENRES.size, colors.ink, colors.inkTertiary)
        }
        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            PassRules.GENRES.chunked(4).forEach { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    line.forEach { genre ->
                        val count = pass.genres[genre] ?: 0
                        val label = stringResource(categoryLabel(genre))
                        Column(
                            Modifier.weight(1f).clearAndSetSemantics { contentDescription = if (count > 0) "$label, $count" else label },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(Modifier.size(66.dp)) {
                                val tile = Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp))
                                Box(
                                    if (count > 0) tile.background(genrePaint(genre))
                                    else tile.graphicsLayer { alpha = 0.75f }.dashed(colors.inkTertiary, 20.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(categoryIcon(genre), null, Modifier.size(28.dp), tint = if (count > 0) genrePrint(genre) else colors.inkTertiary)
                                }
                                if (count > 0) Box(
                                    Modifier.align(Alignment.TopEnd).offset(6.dp, (-6).dp).heightIn(min = 24.dp).widthIn(min = 24.dp)
                                        .background(colors.ink, RoundedCornerShape(50)).padding(horizontal = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) { Text(count.toString(), style = heavy(14f), color = colors.canvas) }
                            }
                            BasicText(
                                label, maxLines = 2, autoSize = TextAutoSize.StepBased(8.4.sp, 12.sp),
                                style = TextStyle(
                                    fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                                    color = if (count > 0) colors.ink else colors.inkTertiary
                                )
                            )
                        }
                    }
                    repeat(4 - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        next?.let { event ->
            val kicker = if (pass.stubs.isEmpty()) stringResource(R.string.pass_next_start)
            else stringResource(R.string.pass_next_new, stringResource(categoryLabel(event.category)).lowercase())
            val where = remember(event) {
                listOfNotNull(
                    chatStub(event)?.let { (day, time) -> "${day.replaceFirstChar { it.uppercase() }} $time" },
                    event.placeLabel.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
            }
            LiveTicket(
                genrePaint(event.category), stub = {
                    Icon(categoryIcon(event.category), null, Modifier.size(28.dp), tint = genrePrint(event.category))
                },
                modifier = Modifier.padding(top = 20.dp).fillMaxWidth().pressable { onIntent(ProfileIntent.OpenEvent(event.id)) }
                    .semantics(mergeDescendants = true) { },
                stubLength = 74.dp, radius = Corner.ticketLarge, notch = 0.dp
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(kicker.uppercase(), style = stubWord(13f, Paper.printSoft))
                    Text(event.displayTitle, Modifier.padding(top = 6.dp), style = heavy(22f, 23f), color = Paper.print)
                    if (where.isNotEmpty()) Text(where, Modifier.padding(top = 4.dp), fontSize = 14.sp, lineHeight = 18.sp, color = Paper.note)
                }
            }
        }
    }
}

// ── Штампи ─────────────────────────────────────────────────────────────────────────────────────────────────────

@Composable
internal fun PassStamps(pass: ProfilePass, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Paper.face).padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 18.dp)) {
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.pass_stamps), Paper.print, Modifier.weight(1f))
            CountOf(pass.stampsEarned, pass.stamps.size, Paper.print, Paper.faint)
        }
        var ink = 0
        val cells = pass.stamps.mapIndexed { i, progress -> Triple(progress, TURNS.getOrElse(i) { 0f }, if (progress.earned) Stamp.inks[ink++ % Stamp.inks.size] else null) }
        Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            cells.chunked(2).forEach { line ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    line.forEach { (progress, turn, color) -> StampCell(progress, turn, color, Modifier.weight(1f).fillMaxHeight()) }
                    if (line.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun StampCell(progress: StampProgress, turn: Float, color: Color?, modifier: Modifier) {
    val view = LocalView.current
    val reduced = Poruch.reducedMotion
    val got = color != null
    val name = stringResource(stampName(progress.stamp))
    val note = stampNote(progress)
    val scale = remember { Animatable(1f) }
    val shown = remember { Animatable(1f) }
    var slams by remember { mutableIntStateOf(0) }
    LaunchedEffect(slams) {
        if (slams == 0) return@LaunchedEffect
        launch { shown.snapTo(0f); shown.animateTo(1f, tween(275, easing = HIT)) }
        scale.snapTo(2f)
        scale.animateTo(1f, keyframes { durationMillis = 500; 0.93f at 275 using HIT })
        view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
        )
    }
    val label = stringResource(if (got) R.string.a11y_stamp_got else R.string.a11y_stamp_need, name, note)
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.heightIn(min = 104.dp).clip(shape)
            .background(if (got) Paper.print.copy(alpha = 0.035f) else Color.Transparent)
            .then(if (got) Modifier.pressable(shape = shape) { if (!reduced) slams++ } else Modifier)
            .clearAndSetSemantics { contentDescription = label; if (got) role = Role.Button }
            .padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
    ) {
        val word = stubWord(16f, color ?: Paper.blankInk).copy(letterSpacing = 0.96.sp)
        val inner = RoundedCornerShape(5.dp)
        Text(
            name.uppercase(), style = word.copy(textAlign = TextAlign.Center), maxLines = 2,
            modifier = if (color != null) Modifier
                .graphicsLayer { rotationZ = turn; scaleX = scale.value; scaleY = scale.value; alpha = shown.value }
                .border(1.5.dp, color, RoundedCornerShape(8.dp)).padding(2.dp).border(2.5.dp, color, inner)
                .padding(start = 9.dp, end = 9.dp, top = 7.dp, bottom = 6.dp)
            else Modifier.dashed(Paper.blankLine, 5.dp).padding(start = 9.dp, end = 9.dp, top = 7.dp, bottom = 6.dp)
        )
        Text(note, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, color = if (got) Paper.note else Paper.faint, textAlign = TextAlign.Center)
    }
}

private fun stampName(stamp: PassStamp) = when (stamp) {
    PassStamp.FIRST_STUB -> R.string.stamp_first_stub
    PassStamp.EARLY_BIRD -> R.string.stamp_early_bird
    PassStamp.NIGHT_SHIFT -> R.string.stamp_night_shift
    PassStamp.BOTH_DAYS -> R.string.stamp_both_days
    PassStamp.CAME_BACK -> R.string.stamp_came_back
    PassStamp.FIVE_GENRES -> R.string.stamp_five_genres
    PassStamp.HONEST_WORD -> R.string.stamp_honest_word
    PassStamp.GATHERED -> R.string.stamp_gathered
}

private fun stampNeed(stamp: PassStamp) = when (stamp) {
    PassStamp.FIRST_STUB -> R.string.stamp_first_stub_need
    PassStamp.EARLY_BIRD -> R.string.stamp_early_bird_need
    PassStamp.NIGHT_SHIFT -> R.string.stamp_night_shift_need
    PassStamp.BOTH_DAYS -> R.string.stamp_both_days_need
    PassStamp.CAME_BACK -> R.string.stamp_came_back_need
    PassStamp.FIVE_GENRES -> R.string.stamp_five_genres_need
    PassStamp.HONEST_WORD -> R.string.stamp_honest_word_need
    PassStamp.GATHERED -> R.string.stamp_gathered_need
}

@Composable
private fun stampNote(progress: StampProgress): String {
    val stub = progress.stub
    if (!progress.earned) {
        val need = stringResource(stampNeed(progress.stamp))
        return if (progress.goal > 1 && progress.done > 0) "$need · ${stringResource(R.string.stamp_progress, progress.done, progress.goal)}" else need
    }
    return when (progress.stamp) {
        PassStamp.FIRST_STUB, PassStamp.EARLY_BIRD, PassStamp.NIGHT_SHIFT, PassStamp.BOTH_DAYS ->
            stub?.let { stringResource(R.string.stamp_got_stub, it.dayMonth(), it.title) }
        PassStamp.CAME_BACK -> stub?.place?.let { pluralStringResource(R.plurals.stamp_got_place, progress.done, it, progress.done) }
        PassStamp.FIVE_GENRES -> pluralStringResource(R.plurals.stamp_got_genres, progress.done, progress.done)
        PassStamp.HONEST_WORD -> pluralStringResource(R.plurals.stamp_got_ratings, progress.done, progress.done)
        PassStamp.GATHERED -> stub?.let { pluralStringResource(R.plurals.stamp_got_people, progress.done, it.title, progress.done) }
    }.orEmpty()
}
