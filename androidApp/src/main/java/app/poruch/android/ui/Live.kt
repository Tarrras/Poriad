package app.poruch.android.ui

import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.draw.drawBehind
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.clickable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.poruch.android.R
import app.poruch.domain.Listing
import app.poruch.domain.Countdown
import app.poruch.domain.Event
import app.poruch.domain.SeatLayout
import app.poruch.domain.countdown
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.time.Clock
import android.content.res.Resources
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.DrawScope

// Живі сцени «Корінця» (docs/design-live.md «Компоненти», «Правила руху»): усе рухоме бере справжні дані, стоїть поза
// екраном і у фоні, а «зменшити рух» показує підсумковий кадр.

/**
 * Квиток живого «Корінця»: корінець фарбою жанру ліворуч (горизонтальний) чи знизу (вертикальний), між ними — крапки
 * паперу.
 */
@Composable
fun LiveTicket(
    paint: Color,
    stub: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
    stubLength: Dp = 92.dp,
    radius: Dp = Corner.ticket,
    notch: Dp = 10.dp,
    face: Color = Paper.face,
    /** Обведення обраного квитка. */
    edge: Color? = null,
    main: @Composable BoxScope.() -> Unit
) {
    val colors = Poruch.colors
    // Корінець росте з кеглем цифр до півтора раза, як у звичайного квитка.
    val length = stubLength * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    val shape = remember(length, vertical, radius, notch) { TicketShape(length, vertical, radius, notch, fromStart = !vertical) }
    val ticket = modifier
        // Уночі край кремового обличчя видно й так, а темному потрібна волосина.
        .then(
            when {
                edge != null -> Modifier.border(2.dp, edge, shape)
                colors.dark && face != Paper.face -> Modifier.border(1.dp, colors.hairline, shape)
                else -> Modifier
            }
        )
        .clip(shape)
        .drawWithCache {
            val dot = 3.dp.toPx()
            val at = if (vertical) size.height - length.toPx() else length.toPx()
            val from = notch.toPx() + dot
            onDrawWithContent {
                drawContent()
                perforation(
                    face,
                    if (vertical) Offset(from, at) else Offset(at, from),
                    if (vertical) Offset(size.width - from, at) else Offset(at, size.height - from),
                    dot
                )
            }
        }
    // Без weight і вимірів intrinsic: на обличчі буває карусель фото. Задана висота — корінець унизу, між ними папір.
    if (vertical) Column(ticket.background(face), verticalArrangement = Arrangement.SpaceBetween) {
        Box(Modifier.fillMaxWidth()) { main() }
        Box(Modifier.fillMaxWidth().height(length).background(paint), contentAlignment = Alignment.Center) { stub() }
    } else Layout(
        {
            Box(Modifier.background(paint), contentAlignment = Alignment.Center) { stub() }
            Box(Modifier.background(face)) { main() }
        },
        ticket
    ) { (stubPart, mainPart), constraints ->
        // Intrinsic питаємо лише в корінця: на обличчі буває карусель фото, а в неї їх нема. Обличчя не нижче за корінець,
        // корінець тягнеться до висоти обличчя.
        val stubWidth = length.roundToPx().coerceAtMost(constraints.maxWidth)
        val stubMin = stubPart.minIntrinsicHeight(stubWidth)
        val rest = (constraints.maxWidth - stubWidth).coerceAtLeast(0)
        val facePlaced = mainPart.measure(
            constraints.copy(
                minWidth = (constraints.minWidth - stubWidth).coerceIn(0, rest), maxWidth = rest,
                minHeight = maxOf(constraints.minHeight, stubMin).coerceAtMost(constraints.maxHeight)
            )
        )
        val stubPlaced = stubPart.measure(Constraints.fixed(stubWidth, facePlaced.height))
        layout(stubWidth + facePlaced.width, facePlaced.height) {
            stubPlaced.place(0, 0)
            facePlaced.place(stubWidth, 0)
        }
    }
}

/** Час на корінці: велика година Extra Condensed і день під нею. Росте з кеглем до 1,5×, потім стискається. */
@Composable
fun StubClock(
    time: String, day: String, print: Color, modifier: Modifier = Modifier, timeSize: Float = 40f,
    daySize: Float = 11f, align: Alignment.Horizontal = Alignment.CenterHorizontally
) {
    val density = LocalDensity.current
    val shrink = density.fontScale.coerceAtMost(1.5f) / density.fontScale
    val big = PoruchType.numeral.copy(color = print, fontSize = (timeSize * shrink).sp, lineHeight = (timeSize * shrink * 0.9f).sp)
    val small = stubWord(daySize * shrink, print)
    Column(modifier, horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText(time, style = big, maxLines = 1, autoSize = TextAutoSize.StepBased(big.fontSize * 0.6f, big.fontSize))
        if (day.isNotBlank()) BasicText(
            day.uppercase(), style = small.copy(textAlign = if (align == Alignment.Start) TextAlign.Start else TextAlign.Center),
            maxLines = 2
        )
    }
}

private val dotEffects = HashMap<Long, PathEffect>()

/**
 * Перфорація «Корінця»: круглі крапки діаметром [dot] з проміжком [gap]. Ефект штриха кешується на розмір: кадр його не
 * створює. Малювання — на головному потоці, тож без синхронізації.
 */
fun DrawScope.perforation(color: Color, start: Offset, end: Offset, dot: Float = 3.dp.toPx(), gap: Float = dot * 2) {
    val key = (dot.toRawBits().toLong() shl 32) or (gap.toRawBits().toLong() and 0xffffffffL)
    val effect = dotEffects.getOrPut(key) { PathEffect.dashPathEffect(floatArrayOf(0.01f, gap)) }
    drawLine(color, start, end, strokeWidth = dot, cap = StrokeCap.Round, pathEffect = effect)
}

/** Крапки паперу між корінцем і обличчям. [across] — лінія вертикальна на [at] від початку (чи кінця, [fromEnd]). */
fun Modifier.perforation(color: Color, at: Dp, across: Boolean, fromEnd: Boolean = false, inset: Dp = 10.dp) = drawWithContent {
    drawContent()
    val dot = 3.dp.toPx()
    val edge = if (across) size.width else size.height
    val p = if (fromEnd) edge - at.toPx() else at.toPx()
    val i = inset.toPx()
    val (start, end) = if (across) Offset(p, i) to Offset(p, size.height - i) else Offset(i, p) to Offset(size.width - i, p)
    perforation(color, start, end, dot)
}

/** Слово на корінці: Condensed 800 великими з розрядкою .06em. */
fun stubWord(size: Float, color: Color): TextStyle =
    PoruchType.stamp.copy(color = color, fontSize = size.sp, lineHeight = (size * 1.1f).sp, letterSpacing = (size * 0.06f).sp)

/** Мітка жанру фарбою: «ІГРИ» на обличчі квитка. */
@Composable
fun GenreTag(text: String, paint: Color, print: Color, modifier: Modifier = Modifier, size: Float = 13f) {
    BasicText(
        text.uppercase(), style = stubWord(size, print), maxLines = 1,
        modifier = modifier.background(paint, RoundedCornerShape(6.dp)).padding(start = 8.dp, end = 8.dp, top = 5.dp, bottom = 4.dp)
    )
}

/**
 * Відлік до початку, що тікає лише поки його видно і застосунок на екрані: щосекунди в останню годину, щохвилини
 * далі. [withinDays] — як у [countdown]: великий квиток показує й дні. Значення читає лише [Ticking] чи `semantics`:
 * інакше щосекундний тік перескладав би весь квиток.
 */
@Composable
fun rememberCountdown(event: Event, withinDays: Int = 1, visible: Boolean = true): State<Countdown?> {
    val clock = remember { mutableStateOf(Clock.System.now()) }
    var now by clock
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(event, withinDays, visible) {
        if (!visible) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = Clock.System.now()
                val start = event.startInstant ?: break
                val left = (start - now).inWholeMilliseconds
                val step = when (event.countdown(now, withinDays)) {
                    is Countdown.Clock -> 1_000L
                    null -> if (left <= 0) break else 60_000L
                    else -> 60_000L
                }
                // До межі секунди чи хвилини відносно початку, а не до кругленького годинника.
                delay((Math.floorMod(left, step) + 1).coerceAtLeast(50L))
            }
        }
    }
    return remember(event, withinDays) { derivedStateOf { event.countdown(clock.value, withinDays) } }
}

/** Листок, що єдиний читає відлік: тік перескладає лише його. */
@Composable
fun Ticking(countdown: State<Countdown?>, content: @Composable (Countdown?) -> Unit) = content(countdown.value)

@Composable
fun countdownText(countdown: Countdown): String = countdownText(LocalResources.current, countdown)

/** Для `semantics { }`, що збирається поза композицією. */
fun countdownText(res: Resources, countdown: Countdown): String = when (countdown) {
    is Countdown.Clock -> res.getString(R.string.until_clock, countdown.clock)
    is Countdown.Hours -> res.getString(R.string.until_hours, countdown.hours, countdown.minutes)
    is Countdown.Days -> res.getQuantityString(R.plurals.until_days, countdown.days, countdown.days)
    Countdown.Underway -> res.getString(R.string.until_started)
}

/** Остання година й «почалось» — рожевим [Paper.hot] з крапкою, решта — чорнилом паперу. */
val Countdown.isHot get() = this is Countdown.Clock || this == Countdown.Underway

/**
 * Чип відліку на папері квитка. [big] — на великому квитку деталей (36), інакше — на квитках стрічки (22). Текст для
 * TalkBack читає квиток, тож чип сам не озвучується.
 */
@Composable
fun CountdownChip(countdown: Countdown, modifier: Modifier = Modifier, big: Boolean = false) {
    val hot = countdown.isHot
    val text = countdownText(countdown)
    val fontScale = LocalDensity.current.fontScale
    val shrink = fontScale.coerceAtMost(1.5f) / fontScale
    val style = PoruchType.stamp.copy(
        color = Paper.face, fontSize = ((if (big) 17f else 13f) * shrink).sp, letterSpacing = 0.sp,
        fontFeatureSettings = "tnum"
    )
    Row(
        modifier
            .height((if (big) 36.dp else 22.dp) * fontScale.coerceIn(1f, 1.5f))
            .background(if (hot) Paper.hot else Paper.print, CircleShape)
            .padding(horizontal = if (big) 14.dp else 8.dp)
            .decorative(),
        horizontalArrangement = Arrangement.spacedBy(if (big) 6.dp else 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hot) Box(Modifier.size(if (big) 7.dp else 6.dp).background(Paper.face, CircleShape))
        BasicText(text, style = style, maxLines = 1)
    }
}

// NumberFormat не потокобезпечний: кличеться лише з композиції, на головному потоці.
private val grouping = NumberFormat.getIntegerInstance(Locale.forLanguageTag("uk-UA"))

/** Цифри з українським групуванням: «1 240». */
fun groupedNumber(value: Int): String = grouping.format(value)

/**
 * Число, що рахується від нуля (з першої появи) чи від попереднього значення за 900 мс ease-out-expo. Поки сцену не
 * видно, стоїть на нулі; «зменшити рух» одразу показує кінцеве. TalkBack читає лише кінцеве.
 */
@Composable
fun RollingNumber(value: Int, style: TextStyle, modifier: Modifier = Modifier) {
    val reduced = Poruch.reducedMotion
    val shown = remember { Animatable(if (reduced) value.toFloat() else 0f) }
    var seen by remember { mutableStateOf(reduced) }
    LaunchedEffect(value, seen) {
        if (!seen) return@LaunchedEffect
        if (reduced) shown.snapTo(value.toFloat())
        else shown.animateTo(value.toFloat(), tween(Motion.ROLL_MS, easing = Motion.expoOut))
    }
    RolledText(
        shown, style,
        modifier
            .onVisibilityChanged(minFractionVisible = Motion.SCENE_VISIBLE) { if (it) seen = true }
            .clearAndSetSemantics { contentDescription = groupedNumber(value) }
    )
}

/** Листок, що єдиний читає кадр анімації: число перескладається само, без [RollingNumber]. */
@Composable
private fun RolledText(shown: Animatable<Float, AnimationVector1D>, style: TextStyle, modifier: Modifier) =
    BasicText(groupedNumber(shown.value.roundToInt()), modifier, style = style, maxLines = 1)

/** Розмір крапки-місця: на квитках стрічки 12×16, у розділі 14×20, на великому квитку 17×25. */
enum class SeatSize(val width: Dp, val height: Dp, val corner: Dp, val gap: Dp) {
    Tiny(9.dp, 13.dp, 3.dp, 3.dp), Small(12.dp, 16.dp, 4.dp, 4.dp), Medium(14.dp, 20.dp, 5.dp, 5.dp), Large(17.dp, 25.dp, 6.dp, 6.dp)
}

@Composable
fun seatsSentence(layout: SeatLayout): String = when (layout) {
    is SeatLayout.Meter -> stringResource(R.string.seats_sentence, layout.taken, layout.capacity)
    is SeatLayout.Dots -> {
        val taken = layout.viaPoriad + layout.outside
        val capacity = taken + layout.free
        if (layout.queue > 0) stringResource(R.string.seats_sentence_queue, taken, capacity, layout.queue)
        else stringResource(R.string.seats_sentence, taken, capacity)
    }
}

private enum class Seat { Via, Outside, Free, Mine, Queue }

/**
 * Місця «стільцями», як `seatsHtml()` сайту: через «Поряд» суцільні фарбою жанру, записані поза ним — обведені, вільні —
 * пунктиром, за рискою — черга жовтим. Понад 40 місць — смужка. При першій появі зайняті вискакують пружиною з кроком
 * 40 мс; далі вискакує лише нове. [mine] — місце людини виділене обвідкою (воно вже серед зайнятих). TalkBack читає
 * одне речення.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SeatDots(
    layout: SeatLayout, paint: Color, modifier: Modifier = Modifier, size: SeatSize = SeatSize.Medium,
    mine: Boolean = false, free: Color = Poruch.colors.inkTertiary, ring: Color = Poruch.colors.ink,
    track: Color = Poruch.colors.hairline
) {
    val sentence = seatsSentence(layout)
    val reduced = Poruch.reducedMotion
    var seen by remember { mutableStateOf(reduced) }
    val scene = modifier
        .onVisibilityChanged(minFractionVisible = Motion.SCENE_VISIBLE) { if (it) seen = true }
        .clearAndSetSemantics { contentDescription = sentence }
    when (layout) {
        is SeatLayout.Meter -> SeatMeter(layout.fraction, paint, track, seen, scene)
        is SeatLayout.Dots -> {
            val taken = layout.viaPoriad + layout.outside
            val seats = buildList {
                repeat(layout.viaPoriad) { add(if (mine && it == layout.viaPoriad - 1) Seat.Mine else Seat.Via) }
                repeat(layout.outside) { add(Seat.Outside) }
                repeat(layout.free) { add(Seat.Free) }
            }
            FlowRow(
                scene, horizontalArrangement = Arrangement.spacedBy(size.gap), verticalArrangement = Arrangement.spacedBy(size.gap),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                seats.forEachIndexed { i, seat -> SeatMark(seat, paint, free, ring, size, seen, firstDelay = 200 + i * 40) }
                if (layout.queue > 0) {
                    Box(Modifier.padding(horizontal = 2.dp).size(10.dp, 2.dp).background(free, CircleShape))
                    repeat(layout.queue) { SeatMark(Seat.Queue, paint, free, ring, size, seen, firstDelay = 200 + (taken + it) * 40) }
                }
            }
        }
    }
}

@Composable
private fun SeatMark(seat: Seat, paint: Color, free: Color, ring: Color, size: SeatSize, seen: Boolean, firstDelay: Int) {
    val filled = seat != Seat.Free
    val reduced = Poruch.reducedMotion
    // Зайняте до першої появи стоїть невидимим, щоб вискочити, коли сцену побачать.
    val scale = remember { Animatable(if (filled && !reduced) 0f else 1f) }
    var popped by remember { mutableStateOf(!filled || reduced) }
    LaunchedEffect(filled, seen) {
        if (!seen || reduced) { if (reduced) scale.snapTo(1f); return@LaunchedEffect }
        if (!filled) { scale.snapTo(1f); popped = true; return@LaunchedEffect }
        if (!popped) delay(firstDelay.toLong()) else scale.snapTo(0.2f)
        popped = true
        scale.animateTo(1f, keyframes { durationMillis = 450; 0.2f at 0; 1.35f at 270 using Motion.ease })
    }
    val corner = CornerRadius(size.corner.value, size.corner.value)
    Canvas(Modifier.size(size.width, size.height).graphicsLayer { scaleX = scale.value; scaleY = scale.value }) {
        val r = CornerRadius(corner.x * density, corner.y * density)
        when (seat) {
            Seat.Via -> drawRoundRect(paint, cornerRadius = r)
            Seat.Queue -> drawRoundRect(Paper.queue, cornerRadius = r)
            Seat.Mine -> {
                drawRoundRect(paint, cornerRadius = r)
                val w = 2.dp.toPx()
                drawRoundRect(
                    ring, Offset(-w * 1.5f, -w * 1.5f), androidx.compose.ui.geometry.Size(this.size.width + w * 3, this.size.height + w * 3),
                    CornerRadius(r.x + w * 1.5f, r.y + w * 1.5f), Stroke(w)
                )
            }
            Seat.Outside -> {
                val w = 2.5.dp.toPx()
                drawRoundRect(paint, Offset(w / 2, w / 2), this.size.copy(this.size.width - w, this.size.height - w), r, Stroke(w))
            }
            Seat.Free -> {
                val w = 2.dp.toPx()
                drawRoundRect(
                    free.copy(alpha = 0.75f), Offset(w / 2, w / 2), this.size.copy(this.size.width - w, this.size.height - w), r,
                    Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 1.5f, w * 1.2f)))
                )
            }
        }
    }
}

/** Смужка заповнення: доріжка 6, при першій появі заповнення росте зліва. */
@Composable
fun SeatMeter(fraction: Float, paint: Color, track: Color, seen: Boolean, modifier: Modifier = Modifier) {
    val reduced = Poruch.reducedMotion
    val grown = remember { Animatable(if (reduced) fraction else 0f) }
    LaunchedEffect(fraction, seen) {
        if (!seen) return@LaunchedEffect
        if (reduced) grown.snapTo(fraction) else grown.animateTo(fraction, tween(Motion.ROLL_MS, easing = Motion.ease))
    }
    Canvas(modifier.fillMaxWidth().height(6.dp)) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        drawRoundRect(paint, size = size.copy(width = size.width * grown.value.coerceIn(0f, 1f)), cornerRadius = r)
    }
}

/**
 * Штамп на папері квитка («Ви йдете», «У черзі»): подвійна рамка, −10°. [play] — удар 2,4× → 1× за 280 мс і хаптик; без
 * нього штамп просто стоїть. Ключ [key] перезапускає удар.
 */
@Composable
fun PaperStamp(
    text: String, key: Any?, play: Boolean, modifier: Modifier = Modifier, color: Color = Paper.going, fill: Color = Color.Transparent
) {
    val view = LocalView.current
    val hits = play && !Poruch.reducedMotion
    val scale = remember(key) { Animatable(if (hits) 2.4f else 1f) }
    val shown = remember(key) { Animatable(if (hits) 0f else 1f) }
    LaunchedEffect(key) {
        if (!hits) return@LaunchedEffect
        val hit = CubicBezierEasing(0.55f, 0f, 0.8f, 0.3f)
        launch { shown.animateTo(1f, tween(120)) }
        scale.animateTo(1f, tween(GOING_STAMP_MS, easing = hit))
        view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
        )
    }
    val fontScale = LocalDensity.current.fontScale
    val shrink = fontScale.coerceAtMost(1.5f) / fontScale
    val shape = RoundedCornerShape(5.dp)
    BasicText(
        text.uppercase(), style = stubWord(19f * shrink, color).copy(letterSpacing = (19f * shrink * 0.07f).sp), maxLines = 1,
        modifier = modifier
            .graphicsLayer { rotationZ = -10f; scaleX = scale.value; scaleY = scale.value; alpha = shown.value }
            .background(fill, RoundedCornerShape(8.dp))
            .border(1.5.dp, color, RoundedCornerShape(8.dp))
            .padding(3.5.dp)
            .border(3.dp, color, shape)
            .padding(start = 10.dp, end = 10.dp, top = 7.dp, bottom = 5.dp)
            .decorative()
    )
}

/** Час удару штампа: квиток під ним здригається саме тоді. */
const val GOING_STAMP_MS = 280

/**
 * Кругла кнопка шапки на поверхні з тінню (44). [bump] — лічильник натисків: кожен новий підкидає гліф (×1,25, −8°) на
 * пружині, як закладку «Зберегти».
 */
@Composable
fun ChromeButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, bump: Int = 0, loading: Boolean = false) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    val kick = remember { Animatable(0f) }
    var last by remember { mutableStateOf(bump) }
    LaunchedEffect(bump) {
        if (bump == last) return@LaunchedEffect
        last = bump
        if (reduced) return@LaunchedEffect
        kick.snapTo(0f)
        kick.animateTo(0f, keyframes { durationMillis = 500; 1f at 200 using Motion.springy })
    }
    Box(
        modifier
            .size(44.dp)
            .shadow(6.dp, CircleShape, clip = false, ambientColor = Paper.drop, spotColor = Paper.drop)
            .background(colors.surface, CircleShape)
            .clip(CircleShape)
            .clickable(enabled = !loading, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = colors.ink, strokeWidth = 2.dp)
        else Icon(
            icon, description, tint = colors.ink,
            modifier = Modifier.size(20.dp).graphicsLayer {
                val k = kick.value
                scaleX = 1f + 0.25f * k; scaleY = 1f + 0.25f * k; rotationZ = -8f * k
            }
        )
    }
}

/**
 * Дія на корінці-панелі: 52 заввишки, кут 14, Condensed 20. [going] — зелене «Ви йдете», [outline] — тиха дія з рамкою
 * чорнилом.
 */
@Composable
fun TicketButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, going: Boolean = false,
    outline: Boolean = false, enabled: Boolean = true, loading: Boolean = false, onClickLabel: String? = null
) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    val fill by animateColorAsState(
        when { going -> Paper.going; outline -> colors.surface; else -> colors.brand }, Motion.quick(reduced), label = "fill"
    )
    val ink by animateColorAsState(
        when { going -> Color.White; outline -> colors.ink; else -> colors.onBrand }, Motion.quick(reduced), label = "ink"
    )
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .heightIn(min = 52.dp).widthIn(min = 132.dp)
            .clip(shape).drawBehind { drawRect(fill) }
            .then(if (outline) Modifier.border(2.dp, colors.ink, shape) else Modifier)
            .clickable(enabled = enabled && !loading, onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = ink, strokeWidth = 2.dp)
        else icon?.let { Icon(it, null, Modifier.size(20.dp), tint = ink) }
        Text(
            text, color = ink, maxLines = 2, textAlign = TextAlign.Center,
            style = PoruchType.brandTitle3.copy(fontSize = 20.sp, lineHeight = 21.sp, fontWeight = FontWeight.ExtraBold)
        )
    }
}

/**
 * Тінь паперу — зсунута підкладка без розмиття: розмита тінь на квитку, що рухається чи обертається, перераховується
 * щокадру. Ставити до `clip`.
 */
fun Modifier.paperDrop(shape: Shape, offset: Dp = 6.dp, color: Color = Paper.drop): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val down = offset.toPx()
    onDrawBehind { translate(top = down) { drawOutline(outline, color) } }
}

/** Відступ під тонову панель: радіус 28, тло тону. */
fun Modifier.panel(tone: PanelColors): Modifier = this.clip(RoundedCornerShape(Corner.panel)).background(tone.fill)

/** Рядок на всю ширину батька: прокрутка доходить до його країв, а не до внутрішнього відступу. */
fun Modifier.bleed(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = (by * 2).roundToPx()
    val placeable = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + extra, minWidth = 0))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-by.roundToPx(), 0) }
}

/** Заголовок «Корінця»: Condensed 800 заданого кегля. */
fun heavy(size: Float, line: Float = size, tracking: Float = 0f): TextStyle =
    PoruchType.section.copy(fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking.sp)

/** Рядок «місце · джерело» на папері: афіша завжди підписана джерелом (docs/event-ingestion.md §8). */
@Composable
fun placeAndSource(event: Event): String =
    listOfNotNull(event.placeLabel.takeIf { it.isNotBlank() }, event.listing?.let { listingSource(it) }).joinToString(" · ")

/** Джерело афіші на картці (атрибуція обов'язкова): продавець чи «Знято з продажу». */
@Composable
fun listingSource(listing: Listing): String =
    (if (listing.isWithdrawn) listingStamp(listing)?.first else null) ?: listing.badge()

/** Квиток рейки дня й каруселі мапи, 282 × 128: корінець з часом, на папері — відлік, назва, місце. */
@Composable
fun DayTicket(event: Event, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val words = dateWords()
    val (time, day) = remember(event, words) { stubParts(event, words) }
    val countdown = rememberCountdown(event, withinDays = Countdown.TICKET_DAYS)
    val base = ticketA11yLabel(event)
    val res = LocalResources.current
    LiveTicket(
        ticketStub(event), stub = { StubClock(time, day, ticketPrint(event)) },
        modifier
            .width(282.dp)
            .heightIn(min = 128.dp)
            .ticketSemantics({ a11yWith(base, countdown.value?.let { countdownText(res, it) }) }, onClick)
            .pressable(role = null, shape = RoundedCornerShape(Corner.ticket), onClick = onClick)
    ) {
        Column(
            Modifier
                .align(Alignment.CenterStart)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Ticking(countdown) { c -> c?.let { CountdownChip(it) } }
            Text(event.cardTitle, style = heavy(20f, 20.8f), color = Paper.print, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                placeAndSource(event), style = PoruchType.descriptor, color = Paper.printSoft, maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
