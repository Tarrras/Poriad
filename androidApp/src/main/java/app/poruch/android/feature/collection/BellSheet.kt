package app.poruch.android.feature.collection

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.poruch.android.R
import app.poruch.android.feature.home.capped
import app.poruch.android.feature.onboarding.BrandMark
import app.poruch.android.feature.onboarding.InkButton
import app.poruch.android.platform.digestText
import app.poruch.android.ui.*
import app.poruch.domain.DigestBell
import app.poruch.domain.EventCategory
import app.poruch.shared.BellScreenState
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// «Дзвоник на тижні» (docs/digest-bell.md, .impeccable/mocks/live-app/Bell): дзвоник їздить під стрічкою справжніх подій
// тижня, кремовим засвічено те, про що він скаже, а вгорі — саме те сповіщення, яке прийде.

private val UKRAINIAN = Locale.forLanguageTag("uk")
private fun DigestBell.dayWord(style: TextStyle): String =
    DayOfWeek.of(day).getDisplayName(style, UKRAINIAN).replaceFirstChar { it.titlecase(UKRAINIAN) }

private val DigestBell.time: String get() = "$hour:00"

/** Коли йдуть сповіщення: «Сповіщати», «Чт о 18:00», «Нд і чт». */
@Composable
internal fun BellPill(bells: List<DigestBell>, onClick: () -> Unit, modifier: Modifier = Modifier, container: Color = Poruch.colors.surface) {
    val colors = Poruch.colors
    val on = bells.isNotEmpty()
    val label = when (bells.size) {
        0 -> stringResource(R.string.digest_every_none)
        1 -> bells.single().let { stringResource(R.string.digest_every_at, it.dayWord(TextStyle.SHORT), it.time) }
        else -> stringResource(R.string.digest_every_two, bells[0].dayWord(TextStyle.SHORT), bells[1].dayWord(TextStyle.SHORT).lowercase())
    }
    val a11y = stringResource(R.string.digest_every_a11y)
    val resources = LocalResources.current
    val spoken = bells.joinToString(", ") { resources.everyWords(it) }
    val fill by animateColorAsState(if (on) container else colors.ink, tween(250), label = "bell-pill")
    val text = if (on) colors.ink else colors.canvas
    Row(
        modifier.heightIn(min = 44.dp).background(fill, CircleShape)
            .clearAndSetSemantics {
                contentDescription = a11y; role = Role.Button; if (on) stateDescription = spoken
                onClick { onClick(); true }
            }
            .pressable(role = null, shape = CircleShape, onClick = onClick).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(if (on) PoruchIcons.bellActive else PoruchIcons.bell, null, Modifier.size(17.dp), tint = text)
        Text(label, style = heavy(17f), color = text, maxLines = 1)
    }
}

/** [onSave] отримує `close`: без дозволу системи аркуш чекає її відповіді. */
@Composable
internal fun BellSheet(state: BellScreenState, onIntent: (BellIntent) -> Unit, onSave: (close: () -> Unit) -> Unit, onDismiss: () -> Unit) {
    PoruchSheet(onDismiss, container = sheetColor()) { sheet ->
        BellContent(
            state, onIntent, { onSave { sheet.close() } }, { onIntent(BellIntent.Off); sheet.close() },
            Modifier.verticalScroll(rememberScrollState())
        )
    }
}

/** Уночі полотно аркуша злилося б із полотном екрана під ним; обідок дзвоника — того ж кольору. */
@Composable
private fun sheetColor(): Color = Poruch.colors.run { if (dark) canvasTint else canvas }

@Composable
private fun BellContent(state: BellScreenState, onIntent: (BellIntent) -> Unit, onSave: () -> Unit, onOff: () -> Unit, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    val two = state.bells.size > 1
    Column(modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.lg)) {
        Moment(state)
        Ribbon(state, onIntent, Modifier.padding(top = 18.dp))
        InkButton(
            when {
                !state.changed -> stringResource(R.string.apply)
                two -> stringResource(R.string.digest_bell_send_two)
                else -> stringResource(R.string.digest_bell_send, resources.everyWords(state.bell))
            },
            onSave, Modifier.fillMaxWidth().padding(top = 6.dp)
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)
        ) {
            WordButton(stringResource(if (two) R.string.digest_bell_remove else R.string.digest_bell_add), Poruch.colors.ink) {
                onIntent(if (two) BellIntent.Remove else BellIntent.Add)
            }
            if (state.on) WordButton(stringResource(R.string.digest_bell_off), Poruch.colors.inkSecondary, onOff)
        }
    }
}

@Composable
private fun WordButton(text: String, color: Color, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).pressable(onClick = onClick).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Text(text, style = heavy(17f), color = color)
    }
}

/** Мить дзвінка: вечір — місяць на фіолетовому, ранок — сонце на жовтому. Унизу — справжнє сповіщення. */
@Composable
private fun Moment(state: BellScreenState) {
    val reduced = Poruch.reducedMotion
    val bell = state.bell
    val tone = panelColors(if (bell.evening) PanelTone.Violet else PanelTone.Yellow)
    val fill by animateColorAsState(tone.fill, if (reduced) snap() else tween(450, easing = Motion.ease), label = "sky")
    val night by animateFloatAsState(if (bell.evening) 1f else 0f, if (reduced) snap() else tween(600, easing = Motion.springy), label = "orb")
    Box(Modifier.fillMaxWidth().heightIn(min = 284.dp).clip(RoundedCornerShape(28.dp)).background(fill)) {
        Canvas(Modifier.matchParentSize()) { sky(night, fill) }
        // Пружина між часом і карткою: довший заголовок не міняє висоти аркуша під пальцем.
        Column(Modifier.heightIn(min = 284.dp), verticalArrangement = Arrangement.SpaceBetween) {
            val time = capped(112f, 1.15f)
            Column(Modifier.padding(start = 20.dp, top = 22.dp).semantics(mergeDescendants = true) { }) {
                Text(bell.dayWord(TextStyle.FULL_STANDALONE), style = heavy(30f, 30f, -0.3f), color = tone.text)
                BasicText(
                    bell.time, Modifier.padding(top = 8.dp), maxLines = 1,
                    style = PoruchType.numeral.copy(color = tone.text, fontSize = time.sp, lineHeight = (time * 0.84f).sp, letterSpacing = (-0.03f * time).sp)
                )
            }
            Preview(state, Modifier.padding(12.dp))
        }
    }
}

private fun DrawScope.sky(night: Float, fill: Color) {
    val center = Offset(size.width - 64.dp.toPx(), 70.dp.toPx())
    val radius = 38.dp.toPx()
    if (night < 1f) drawCircle(Paper.face, radius, center + Offset(0f, 150.dp.toPx() * night), alpha = (1f - night).coerceIn(0f, 1f))
    if (night > 0f) {
        val alpha = night.coerceIn(0f, 1f)
        val moon = center - Offset(0f, 130.dp.toPx() * (1f - night))
        drawCircle(Paper.face, radius, moon, alpha = alpha)
        drawCircle(fill, 32.dp.toPx(), moon + Offset(18.dp.toPx(), -15.dp.toPx()), alpha = alpha)
        listOf(Triple(128f, 24f, 3f), Triple(18f, 22f, 2.2f), Triple(18f, 126f, 2.6f)).forEach { (right, y, r) ->
            drawCircle(Paper.face, r.dp.toPx(), Offset(size.width - right.dp.toPx(), y.dp.toPx()), alpha = alpha)
        }
    }
}

@Composable
private fun Preview(state: BellScreenState, modifier: Modifier) {
    val context = LocalContext.current
    val (title, body) = state.digest?.let { digestText(context, it) }
        ?: (stringResource(R.string.digest_bell_empty) to stringResource(R.string.digest_bell_empty_body))
    Row(
        modifier.fillMaxWidth().heightIn(min = 92.dp).background(Paper.face, RoundedCornerShape(22.dp)).padding(14.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        BrandMark(38.dp)
        if (state.ready) Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = Paper.print, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(body, Modifier.padding(top = 3.dp), fontSize = 14.sp, lineHeight = 18.sp, color = Paper.note, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private const val CELLS = 15
private val RIBBON = 112.dp
private val RAIL = 146.dp
private val HEIGHT = 190.dp
private val KNOB = 56.dp
private val SECOND_KNOB = 44.dp

/** Поле по краях стрічки: крайній дзвоник не лягає під жест «назад». */
private val EDGE = 12.dp

/** Стрічка тижня з рейкою зупинок під нею; клітинка — пів доби, перша — вечір неділі напередодні. */
@Composable
private fun Ribbon(state: BellScreenState, onIntent: (BellIntent) -> Unit, modifier: Modifier) {
    val reduced = Poruch.reducedMotion
    val view = LocalView.current
    val latest by rememberUpdatedState(state)
    val send by rememberUpdatedState(onIntent)
    // Дзвоник приїздить на своє місце, коли аркуш відкрився: видно, що він рухається.
    var arrived by remember { mutableStateOf(reduced) }
    LaunchedEffect(Unit) { arrived = true }
    BoxWithConstraints(
        modifier.fillMaxWidth().height(HEIGHT).systemGestureExclusion().pointerInput(Unit) {
            val cell = (size.width - EDGE.toPx() * 2) / CELLS
            fun center(stop: Int) = EDGE.toPx() + cell * (stop + 0.5f)
            fun move(x: Float) {
                val stop = ((x - EDGE.toPx()) / cell - 0.5f).roundToInt().coerceIn(0, DigestBell.STOPS - 1)
                if (latest.bells.any { it.stop == stop }) return
                send(BellIntent.Move(stop))
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            awaitEachGesture {
                val down = awaitFirstDown()
                val nearest = latest.bells.indices.minBy { abs(center(latest.bells[it].stop) - down.position.x) }
                val held = (down.position.x - center(latest.bells[nearest].stop)).takeIf { abs(it) <= KNOB.toPx() / 2 } ?: 0f
                val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                if (drag == null) {
                    // Палець піднято на місці — дотик; інакше жест забрав аркуш.
                    val up = currentEvent.changes.firstOrNull { it.id == down.id }
                    if (up == null || up.pressed || up.isConsumed) return@awaitEachGesture
                    send(BellIntent.Select(nearest))
                    if (held == 0f) move(up.position.x)
                    return@awaitEachGesture
                }
                send(BellIntent.Select(nearest))
                move(drag.position.x - held)
                horizontalDrag(drag.id) { it.consume(); move(it.position.x - held) }
            }
        }
    ) {
        val cell = (maxWidth - EDGE * 2) / CELLS
        fun x(at: Float): Dp = EDGE + cell * at
        val slide: AnimationSpec<Dp> = if (reduced) snap() else tween(260, easing = Motion.ease)
        val knobs = state.bells.mapIndexed { i, bell ->
            key(i) { animateDpAsState(x(if (arrived) bell.stop + 0.5f else 0.5f), slide, label = "knob") }
        }
        val spans = state.bells.indices.map { i ->
            key(i) {
                val first = state.cells.indexOfFirst { it.bell == i }
                val last = state.cells.indexOfLast { it.bell == i }
                val from = if (!arrived) x(1f) else if (first < 0) x(state.bells[i].stop + 1f) else x(first.toFloat())
                val to = if (last < 0) from else if (last == CELLS - 1) maxWidth else x(last + 1f) - 3.dp
                animateDpAsState(from, slide, label = "from") to animateDpAsState(to, slide, label = "to")
            }
        }
        // 0 — повз дзвоники, 1 — під неактивним, 2 — під активним.
        val lit = List(CELLS) { i ->
            val owner = state.cells.getOrNull(i)?.bell ?: -1
            animateFloatAsState(if (owner < 0) 0f else if (owner == state.active) 2f else 1f, if (reduced) snap() else tween(250), label = "lit")
        }
        Week(state, cell, spans, lit, knobs)
        state.bells.forEachIndexed { i, bell -> key(i) { Knob(state, i, bell, knobs[i], onIntent) } }
    }
}

@Composable
private fun Week(state: BellScreenState, cell: Dp, spans: List<Pair<State<Dp>, State<Dp>>>, lit: List<State<Float>>, knobs: List<State<Dp>>) {
    val colors = Poruch.colors
    val measurer = rememberTextMeasurer()
    val night = panelColors(PanelTone.Violet).fill
    val morning = panelColors(PanelTone.Yellow).fill
    val other = lerp(colors.surfaceMuted, Paper.face, if (colors.dark) 0.14f else 0.72f)
    val otherInk = if (colors.dark) Paper.face.copy(alpha = 0.85f) else Paper.print
    val paints = state.cells.flatMap { it.mix }.map { it.category }.distinct().associateWith { genrePaint(it) }
    // Дні не ростуть із системним шрифтом понад клітинку: повні слова каже панель угорі.
    val word = heavy(capped(15f, 1.2f))
    val labels = remember(word) {
        (0..7).map { day -> measurer.measure(DayOfWeek.of(if (day == 0) 7 else day).getDisplayName(TextStyle.SHORT, UKRAINIAN).replaceFirstChar { it.titlecase(UKRAINIAN) }, word) }
    }
    val tallest = state.cells.maxOfOrNull { it.count } ?: 0
    Canvas(Modifier.fillMaxSize().decorative()) {
        val step = cell.toPx()
        fun x(at: Float) = EDGE.toPx() + step * at
        val height = RIBBON.toPx()
        drawRoundRect(colors.surfaceMuted, size = Size(size.width, height), cornerRadius = CornerRadius(14.dp.toPx()))
        spans.forEachIndexed { i, (from, to) ->
            if (i != state.active) part(from.value.toPx(), to.value.toPx(), height, other)
        }
        spans.getOrNull(state.active)?.let { (from, to) -> part(from.value.toPx(), to.value.toPx(), height, Paper.face) }

        labels.forEachIndexed { day, label ->
            val first = if (day == 0) 0f else day * 2f - 1f
            val width = if (day == 0) step else step * 2
            val light = lit[day * 2].value
            val ink = if (light <= 1f) lerp(colors.inkSecondary, otherInk, light) else lerp(otherInk, Paper.print, light - 1f)
            drawText(label, ink, Offset(x(first) + (width - label.size.width) / 2, 11.dp.toPx()))
        }
        val dots = PathEffect.dashPathEffect(floatArrayOf(0f, 5.dp.toPx()))
        for (day in 0 until 7) {
            val at = 1 + day * 2
            val inside = lit[at].value > 1.5f && lit[at - 1].value > 1.5f
            drawLine(
                if (inside) Paper.tape else colors.inkSecondary.copy(alpha = 0.38f), Offset(x(at.toFloat()), 35.dp.toPx()),
                Offset(x(at.toFloat()), 104.dp.toPx()), 2.dp.toPx(), StrokeCap.Round, dots
            )
        }
        val unit = minOf(9.5f, 64f / maxOf(tallest, 1)).dp.toPx()
        state.cells.forEachIndexed { i, half ->
            val light = lit[i].value
            val width = 17.dp.toPx() * (0.72f + 0.28f * light.coerceAtMost(1f))
            val left = x(i.toFloat()) + (step - width) / 2
            val alpha = if (light <= 1f) 0.34f + 0.16f * light else 0.5f + 0.5f * (light - 1f)
            var bottom = 105.dp.toPx()
            half.mix.forEach { share ->
                val paint = lerp(colors.inkSecondary, paints.getValue(share.category), light.coerceAtMost(1f))
                if (unit >= 5.dp.toPx()) repeat(share.count) {
                    tick(paint, left, bottom, width, unit - 2.5.dp.toPx(), alpha)
                    bottom -= unit
                } else {
                    val tall = maxOf(share.count * unit, 1.5.dp.toPx())
                    tick(paint, left, bottom, width, tall, alpha)
                    bottom -= tall
                }
            }
        }
        val rail = RAIL.toPx()
        for (stop in 0 until DigestBell.STOPS) drawLine(
            if (DigestBell(stop).evening) night else morning, Offset(x(stop.toFloat()) + 3.dp.toPx(), rail),
            Offset(x(stop + 1f) - 5.dp.toPx(), rail), 6.dp.toPx(), StrokeCap.Round
        )
        knobs.forEach { drawLine(colors.ink, Offset(it.value.toPx(), height), Offset(it.value.toPx(), rail), 3.dp.toPx()) }
    }
}

private fun DrawScope.tick(paint: Color, left: Float, bottom: Float, width: Float, height: Float, alpha: Float) =
    drawRoundRect(paint, Offset(left, bottom - height), Size(width, height), CornerRadius(minOf(2.5.dp.toPx(), height / 2)), alpha = alpha)

/** Відірваний шматок стрічки: ліві кути — вирізи квитка. */
private fun DrawScope.part(from: Float, to: Float, height: Float, fill: Color) {
    if (to - from < 1f) return
    val body = Path().apply { addRoundRect(RoundRect(Rect(from, 0f, to, height), CornerRadius(14.dp.toPx()))); addRect(Rect(from, 0f, minOf(from + 14.dp.toPx(), to), height)) }
    val bites = Path().apply { listOf(0f, height).forEach { addOval(Rect(Offset(from, it), 7.dp.toPx())) } }
    drawPath(Path.combine(PathOperation.Difference, body, bites), fill)
}

@Composable
private fun Knob(state: BellScreenState, index: Int, bell: DigestBell, at: State<Dp>, onIntent: (BellIntent) -> Unit) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    val on = index == state.active
    val size by animateDpAsState(if (on) KNOB else SECOND_KNOB, if (reduced) snap() else tween(250, easing = Motion.springy), label = "knob-size")
    val swing = remember { Animatable(0f) }
    LaunchedEffect(bell) {
        if (!reduced) swing.animateTo(0f, keyframes { durationMillis = 550; 18f at 140; -12f at 300; 5f at 440 })
    }
    val label = stringResource(if (state.bells.size == 1) R.string.digest_every_a11y else if (index == 0) R.string.digest_bell_first else R.string.digest_bell_second)
    val words = LocalResources.current.everyWords(bell)
    val ring = with(LocalDensity.current) { 5.dp.toPx() }
    val sheet = sheetColor()
    Box(
        Modifier
            .offset { IntOffset((at.value - size / 2).roundToPx(), (RAIL - size / 2).roundToPx()) }
            .zIndex(if (on) 2f else 1f)
            .size(size)
            .semantics {
                contentDescription = label
                stateDescription = words
                progressBarRangeInfo = ProgressBarRangeInfo(bell.stop.toFloat(), 0f..(DigestBell.STOPS - 1f), DigestBell.STOPS - 2)
                setProgress { value -> onIntent(BellIntent.Select(index)); onIntent(BellIntent.Move(value.roundToInt())); true }
            }
            .graphicsLayer { clip = false }
            .then(if (on) Modifier.shadow(10.dp, CircleShape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawCircle(sheet, this.size.minDimension / 2 + ring)
            drawCircle(if (on) colors.ink else colors.surface)
        }
        if (!on) Box(Modifier.matchParentSize().border(2.dp, colors.ink, CircleShape))
        Icon(
            PoruchIcons.bell, null,
            Modifier.size(if (on) 27.dp else 21.dp).graphicsLayer { rotationZ = swing.value; transformOrigin = TransformOrigin(0.5f, 0.12f) },
            tint = if (on) colors.canvas else colors.ink
        )
    }
}

@androidx.compose.ui.tooling.preview.Preview(widthDp = 390, heightDp = 700)
@Composable
private fun BellPreview() = PoruchTheme(dark = true) {
    val mix = listOf(app.poruch.shared.GenreShare(EventCategory.MUSIC, 3), app.poruch.shared.GenreShare(EventCategory.COMEDY, 2))
    BellContent(
        BellScreenState(
            listOf(DigestBell(8)), ready = true,
            cells = List(CELLS) { app.poruch.shared.BellCell(if (it > 8) 0 else -1, if (it == 0) emptyList() else mix.take(1 + it % 2)) }
        ),
        {}, {}, {}, Modifier.background(sheetColor())
    )
}
