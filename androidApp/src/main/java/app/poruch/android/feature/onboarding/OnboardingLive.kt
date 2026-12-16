package app.poruch.android.feature.onboarding

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.BlurEffect
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.poruch.android.R
import app.poruch.android.ui.Corner
import app.poruch.android.ui.GenreTag
import app.poruch.android.ui.Motion
import app.poruch.android.ui.PanelTone
import app.poruch.android.ui.Paper
import app.poruch.android.ui.paperDrop
import app.poruch.android.ui.Poruch
import app.poruch.android.ui.PoruchIcons
import app.poruch.android.ui.TicketShape
import app.poruch.android.ui.categoryIcon
import app.poruch.android.ui.genrePaint
import app.poruch.android.ui.genrePrint
import app.poruch.android.ui.heavy
import app.poruch.android.ui.panelColors
import app.poruch.android.ui.pressable
import app.poruch.domain.EventCategory
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs

// Живі сцени онбордингу з превʼю Onboarding: усе рухоме — разова пружина, «зменшити рух» показує підсумковий кадр.

@Composable
private fun <T> live(spec: AnimationSpec<T>): AnimationSpec<T> = if (Poruch.reducedMotion) snap() else spec

private fun <T> bouncy(bounce: Float = 0.25f) = spring<T>(dampingRatio = 1f - bounce, stiffness = Spring.StiffnessLow)

private val PAPER_LINE = Color(0xFFE6DDCB)

/** Тихий фон фарби на поверхні: `color-mix(фарба N%, surface)`. */
@Composable
internal fun tint(paint: Color, amount: Float): Color = paint.copy(alpha = amount).compositeOver(Poruch.colors.surface)

/** Крапки паперу між корінцем і обличчям. [across] — лінія вертикальна на [at] від початку (чи кінця, [fromEnd]). */
internal fun Modifier.perforation(color: Color, at: Dp, across: Boolean, fromEnd: Boolean = false, inset: Dp = 10.dp) = drawWithContent {
    drawContent()
    val dot = 3.dp.toPx()
    val edge = if (across) size.width else size.height
    val p = if (fromEnd) edge - at.toPx() else at.toPx()
    val i = inset.toPx()
    val (start, end) = if (across) Offset(p, i) to Offset(p, size.height - i) else Offset(i, p) to Offset(size.width - i, p)
    drawLine(color, start, end, strokeWidth = dot, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, dot * 2)))
}

@Composable
internal fun BrandMark(size: Dp, modifier: Modifier = Modifier) = Image(
    painterResource(R.drawable.brand_mark), null, modifier.size(size).clip(RoundedCornerShape(size * 0.27f))
)

/** Кнопка чорнилом на всю ширину: «Почати», «Далі», «Увімкнути сповіщення». */
@Composable
internal fun InkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.heightIn(min = 58.dp).clip(shape).background(colors.ink, shape).pressable(shape = shape, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(text, style = heavy(21f), color = colors.canvas, maxLines = 1, modifier = Modifier.padding(horizontal = 12.dp)) }
}

/** Тиха кнопка під чорнильною: «Пропустити», «Не зараз». */
@Composable
internal fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, style = heavy(18f), color = Poruch.colors.inkSecondary)
    }
}

/** Вітання: пʼять жанрових квитків розкриваються з-за головного, як карти в руці (пружина 900 мс). */
@Composable
internal fun WelcomeFan(cards: List<Pair<EventCategory, String>>, slogan: String, modifier: Modifier = Modifier) {
    val reduced = Poruch.reducedMotion
    var fanned by rememberSaveable { mutableStateOf(reduced) }
    LaunchedEffect(Unit) { if (!fanned) { delay(250); fanned = true } }
    Box(
        modifier.fillMaxWidth().height(396.dp).clip(RoundedCornerShape(Corner.panel)).background(panelColors(PanelTone.Orange).fill)
            .clearAndSetSemantics { contentDescription = slogan.replace("\n", " ") }
    ) {
        cards.forEachIndexed { index, (category, label) ->
            val spec = live(tween<Float>(900, delayMillis = abs(index - 2) * 80, easing = Motion.springy))
            val turn by animateFloatAsState(if (fanned) FAN[index] else 0f, spec, label = "fan-turn")
            val rise by animateFloatAsState(if (fanned) 1f else 0f, spec, label = "fan-rise")
            FanCard(
                category, label,
                Modifier.align(Alignment.TopCenter).padding(top = 44.dp).zIndex(index + 1f).graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 1.5f)
                    rotationZ = turn
                    translationY = (1f - rise) * 70.dp.toPx()
                    scaleX = 0.92f + 0.08f * rise; scaleY = scaleX
                }
            )
        }
        val spec = live(tween<Float>(900, delayMillis = 250, easing = Motion.springy))
        val rise by animateFloatAsState(if (fanned) 1f else 0f, spec, label = "fan-front")
        FrontTicket(
            slogan,
            Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp).zIndex(9f).graphicsLayer {
                rotationZ = -2f * rise
                translationY = (1f - rise) * 40.dp.toPx()
                scaleX = 0.94f + 0.06f * rise; scaleY = scaleX
            }
        )
    }
}

private val FAN = listOf(-34f, -17f, 0f, 17f, 34f)

@Composable
private fun FanCard(category: EventCategory, label: String, modifier: Modifier) {
    val shape = TicketShape(132.dp, vertical = true, radius = 16.dp, notch = 7.dp)
    Column(
        modifier.size(124.dp, 196.dp).paperDrop(shape).clip(shape).background(Paper.face)
    ) {
        Box(
            Modifier.fillMaxWidth().height(64.dp).background(genrePaint(category))
                .perforation(Paper.face, 0.dp, across = false, fromEnd = true),
            contentAlignment = Alignment.Center
        ) { Icon(categoryIcon(category), null, Modifier.size(30.dp), tint = genrePrint(category)) }
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(label, style = heavy(20f), color = Paper.print, maxLines = 1, softWrap = false)
            Box(Modifier.size(70.dp, 5.dp).background(PAPER_LINE, CircleShape))
            Box(Modifier.size(44.dp, 5.dp).background(PAPER_LINE, CircleShape))
        }
    }
}

@Composable
private fun FrontTicket(slogan: String, modifier: Modifier) {
    val shape = TicketShape(88.dp, radius = 20.dp, notch = 9.dp)
    Row(modifier.size(300.dp, 168.dp).paperDrop(shape, 8.dp).clip(shape).background(Paper.face)) {
        Box(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) {
            Text(slogan, style = heavy(40f, 37.6f, -0.8f), color = Paper.print, maxLines = 2)
        }
        Box(
            Modifier.width(88.dp).fillMaxHeight().background(Paper.print).perforation(Paper.face, 0.dp, across = true, inset = 12.dp),
            contentAlignment = Alignment.Center
        ) { BrandMark(46.dp) }
    }
}

/** Роль: корінець з іконкою наливається фарбою знизу, як квиток, що відривають. */
@Composable
internal fun RoleCard(category: EventCategory, icon: ImageVector, title: String, hint: String, on: Boolean, onClick: () -> Unit) {
    val colors = Poruch.colors
    val paint = genrePaint(category)
    val fill by animateFloatAsState(if (on) 1f else 0f, live(tween(350, easing = Motion.ease)), label = "role-fill")
    val check by animateFloatAsState(if (on) 1f else 0f, live(bouncy(0.3f)), label = "role-check")
    val shape = TicketShape(72.dp, radius = 20.dp, notch = 7.dp, fromStart = true)
    val face = tint(paint, 0.14f)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 92.dp).height(IntrinsicSize.Min).clip(shape)
            .semantics { selected = on }
            .pressable(role = Role.RadioButton, shape = shape, pressedScale = 0.97f, onClick = onClick)
            .perforation(face, 72.dp, across = true)
    ) {
        Box(
            Modifier.width(72.dp).fillMaxHeight().background(tint(paint, 0.55f)).drawWithContent {
                drawRect(paint, Offset(0f, size.height * (1f - fill)))
                drawContent()
            },
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, Modifier.size(28.dp), tint = genrePrint(category)) }
        Box(Modifier.weight(1f).fillMaxHeight().background(face), contentAlignment = Alignment.CenterStart) {
            Column(Modifier.padding(start = 14.dp, end = 40.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = heavy(24f, 22.8f, -0.24f), color = colors.ink)
                Text(hint, fontSize = 14.sp, lineHeight = 17.5.sp, fontWeight = FontWeight.Medium, color = colors.inkSecondary)
            }
            Icon(
                PoruchIcons.check, null,
                Modifier.align(Alignment.CenterEnd).padding(end = 14.dp).size(22.dp).graphicsLayer { scaleX = check; scaleY = check; alpha = check.coerceIn(0f, 1f) },
                tint = colors.ink
            )
        }
    }
}

/** Плитка жанру чи шаблону: фарба заливає обличчя зліва за 450 мс, галочка вискакує. */
@Composable
internal fun GenreTile(category: EventCategory, label: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = Poruch.colors
    val paint = genrePaint(category)
    val print = genrePrint(category)
    val wash by animateFloatAsState(if (on) 1f else 0f, live(tween(450, easing = Motion.ease)), label = "tile-wash")
    val check by animateFloatAsState(if (on) 1f else 0f, live(bouncy(0.3f)), label = "tile-check")
    val text by animateColorAsState(if (on) print else colors.ink, live(tween(300)), label = "tile-text")
    val face = tint(paint, 0.18f)
    val shape = TicketShape(50.dp, radius = 16.dp, notch = 6.dp, fromStart = true)
    Row(
        modifier.fillMaxWidth().height(64.dp).clip(shape)
            .semantics { selected = on }
            .pressable(role = Role.Checkbox, shape = shape, pressedScale = 0.96f, onClick = onClick)
    ) {
        Box(Modifier.width(50.dp).fillMaxHeight().background(paint), contentAlignment = Alignment.Center) {
            Icon(categoryIcon(category), null, Modifier.size(24.dp), tint = print)
        }
        Box(
            Modifier.weight(1f).fillMaxHeight().background(face).drawWithContent {
                drawRect(paint, size = size.copy(width = size.width * wash))
                drawContent()
            }.perforation(if (on) paint else face, 0.dp, across = true, inset = 8.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            // Великий шрифт зменшує напис, а не рве «Майстер-клас» посеред слова.
            val style = heavy(19f, 19f, -0.2f)
            BasicText(
                label, style = style, color = { text }, maxLines = 1,
                autoSize = TextAutoSize.StepBased(style.fontSize * 0.7f, style.fontSize),
                modifier = Modifier.padding(start = 11.dp, end = 22.dp)
            )
            Icon(
                PoruchIcons.check, null,
                Modifier.align(Alignment.TopEnd).padding(7.dp).size(16.dp).graphicsLayer { scaleX = check; scaleY = check; alpha = check.coerceIn(0f, 1f) },
                tint = print
            )
        }
    }
}

/** Картка часу: удень сонце сходить на жовтому, увечері місяць і зорі на фіолетовому. */
@Composable
internal fun SlotCard(title: String, hint: String, evening: Boolean, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = Poruch.colors
    val tone = panelColors(if (evening) PanelTone.Violet else PanelTone.Yellow)
    val fill by animateColorAsState(if (on) tone.fill else tint(tone.fill, 0.16f), live(tween(300)), label = "slot-fill")
    val text by animateColorAsState(if (on) tone.text else colors.ink, live(tween(300)), label = "slot-text")
    val rise by animateFloatAsState(if (on) 1f else 0f, live(tween(600, easing = Motion.springy)), label = "slot-sky")
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier.heightIn(min = 132.dp).clip(shape).drawBehind { drawRect(fill) }
            .semantics { selected = on }
            .pressable(role = Role.Checkbox, shape = shape, pressedScale = 0.97f, onClick = onClick)
    ) {
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 8.dp).size(64.dp).drawWithContent {
                val r = (if (evening) 13 else 12).dp.toPx()
                val c = Offset(size.width / 2, size.height / 2 + (1f - rise) * 12.dp.toPx())
                if (on) drawCircle(Paper.face, r, c)
                drawCircle(text, r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx()))
                if (evening) {
                    drawCircle(fill, 10.dp.toPx(), c + Offset(6.dp.toPx(), -6.dp.toPx()))
                    val mid = Offset(size.width / 2, size.height / 2)
                    drawCircle(text.copy(alpha = rise.coerceIn(0f, 1f)), 2.dp.toPx() * rise, mid + Offset(-20.dp.toPx(), -18.dp.toPx()))
                    drawCircle(text.copy(alpha = rise.coerceIn(0f, 1f)), 1.6.dp.toPx() * rise, mid + Offset(20.dp.toPx(), 22.dp.toPx()))
                }
            }
        )
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp).padding(top = 50.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = heavy(25f, 23.75f), color = text)
            Text(hint, fontSize = 13.sp, lineHeight = 15.6.sp, fontWeight = FontWeight.Medium, color = text.copy(alpha = 0.8f))
        }
    }
}

/** Перемикач на три із чорною таблеткою, що перебігає до вибраного. */
@Composable
internal fun <T> PillPicker(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    val colors = Poruch.colors
    val index = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val at by animateFloatAsState(index.toFloat(), live(tween(450, easing = Motion.springy)), label = "pill")
    val shape = RoundedCornerShape(16.dp)
    BoxWithConstraints(modifier.fillMaxWidth().clip(shape).background(colors.surface).border(1.dp, colors.hairline, shape).padding(4.dp)) {
        val width = maxWidth / options.size
        Box(Modifier.offset { IntOffset((width.toPx() * at).roundToInt(), 0) }.width(width).height(44.dp).background(colors.ink, RoundedCornerShape(12.dp)))
        Row(Modifier.fillMaxWidth()) {
            options.forEach { (value, label) ->
                val on = value == selected
                val ink by animateColorAsState(if (on) colors.canvas else colors.ink, live(tween(300)), label = "pill-ink")
                Box(
                    Modifier.weight(1f).heightIn(min = 44.dp).semantics { this.selected = on }
                        .pressable(role = Role.RadioButton, pressedScale = 1f) { onPick(value) },
                    contentAlignment = Alignment.Center
                ) { Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1, softWrap = false) }
            }
        }
    }
}

/** Під форматом — місця: від камерного до повної зали, що тане на краю. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CrowdSeats(seats: Int, hint: String) {
    val reduced = Poruch.reducedMotion
    // Попередні місця: нові крісла з'являються з того місця, де закінчились старі. Пишемо після композиції.
    val previous = remember { object { var seats = seats } }
    val start = remember(seats) { previous.seats }
    SideEffect { previous.seats = seats }
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 14.dp).height(54.dp).clearAndSetSemantics { },
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        repeat(CROWD_MAX) { index ->
            val on = index < seats
            val shown by animateFloatAsState(
                if (on) 1f else 0f,
                if (reduced) snap() else tween(350, delayMillis = (index - start).coerceAtLeast(0) * 10, easing = Motion.springy),
                label = "crowd-seat"
            )
            val fade = if (seats == CROWD_MAX && index >= 50) 1f - (index - 50) / 25f else 1f
            Box(
                Modifier.size(10.dp, 14.dp).graphicsLayer { scaleX = shown; scaleY = shown; alpha = shown.coerceIn(0f, 1f) * fade }
                    .background(panelColors(PanelTone.Orange).fill, RoundedCornerShape(3.dp))
            )
        }
    }
    Text(
        hint, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = Poruch.colors.inkSecondary,
        modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }
    )
}

internal const val CROWD_MAX = 75

/** Обрані корінці падають у стос біля «Далі». */
@Composable
internal fun PickedStack(paints: List<Color>, text: String, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    val none = stringResource(R.string.onboarding_picked_none)
    Row(
        modifier.heightIn(min = 58.dp).clearAndSetSemantics { contentDescription = text.ifEmpty { none } },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.padding(start = 18.dp)) {
            paints.takeLast(TILTS.size).forEachIndexed { index, paint ->
                key(paints.size - minOf(paints.size, TILTS.size) + index) {
                    var landed by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) { landed = true }
                    val drop by animateFloatAsState(if (landed) 1f else 0f, live(tween(500, easing = Motion.springy)), label = "picked")
                    Box(
                        Modifier.offset(x = 10.dp * index).size(22.dp, 34.dp).graphicsLayer {
                            rotationZ = TILTS[index] + (1f - drop) * -30f
                            translationY = (1f - drop) * -40.dp.toPx()
                            scaleX = 0.4f + 0.6f * drop; scaleY = scaleX
                            alpha = drop.coerceIn(0f, 1f)
                        }.border(2.dp, colors.canvas, RoundedCornerShape(6.dp)).padding(2.dp).background(paint, RoundedCornerShape(5.dp))
                    )
                }
            }
        }
        if (text.isNotEmpty()) Text(
            text, style = heavy(18f), color = colors.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = if (paints.isEmpty()) 0.dp else 10.dp * minOf(paints.size, TILTS.size) + 22.dp)
        )
    }
}

private val TILTS = listOf(-10f, 6f, -4f, 9f, -7f, 4f)

/** «Почнімо з малого»: квиток першої зустрічі слухається місць, адреси й схвалення під ним. */
@Composable
internal fun FirstMeetTicket(category: EventCategory, label: String, genre: String, seats: Int, hidden: Boolean, approve: Boolean) {
    val paint = genrePaint(category)
    val print = genrePrint(category)
    val blur by animateDpAsState(if (hidden) 5.dp else 0.dp, live(tween(400)), label = "address-blur")
    val badge by animateFloatAsState(if (approve) 1f else 0f, live(tween(450, easing = Motion.springy)), label = "badge")
    val shape = TicketShape(96.dp, radius = 20.dp, notch = 9.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = 150.dp).height(IntrinsicSize.Min).shadow(16.dp, shape).clip(shape).background(Paper.face).clearAndSetSemantics { }) {
        Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GenreTag(genre, paint, print, size = 11f)
                Text(stringResource(R.string.onboarding_small_when), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Paper.printSoft)
            }
            Text(label, style = heavy(25f, 23.75f, -0.25f), color = Paper.print, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(seats) { index ->
                    key(index) {
                        var shown by remember { mutableStateOf(false) }
                        LaunchedEffect(Unit) { shown = true }
                        val pop by animateFloatAsState(if (shown) 1f else 0f, live(tween(350, delayMillis = index * 40, easing = Motion.springy)), label = "seat")
                        Box(
                            Modifier.size(12.dp, 16.dp).graphicsLayer { scaleX = pop; scaleY = pop; alpha = pop.coerceIn(0f, 1f) }
                                .border(2.dp, paint, RoundedCornerShape(3.dp))
                        )
                    }
                }
            }
            // На великому шрифті стискається розмита адреса, а «після запису» лишається цілим.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.onboarding_small_address), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Paper.note,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.weight(1f, fill = false).graphicsLayer {
                        val r = blur.toPx()
                        renderEffect = if (r > 0f) BlurEffect(r, r, TileMode.Decal) else null
                        alpha = if (hidden) 0.7f else 1f
                    }
                )
                Text(
                    stringResource(R.string.onboarding_small_after), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Paper.printSoft,
                    maxLines = 1, softWrap = false, modifier = Modifier.graphicsLayer { alpha = if (hidden) 1f else 0f }
                )
            }
        }
        Box(
            Modifier.width(96.dp).fillMaxHeight().background(paint).perforation(Paper.face, 0.dp, across = true, inset = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("$seats", style = heavy(34f), color = print)
            Text(
                stringResource(R.string.onboarding_small_badge).uppercase(), style = heavy(11f, 11f, 0.44f), color = Paper.face, maxLines = 1,
                modifier = Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = 12.dp).fillMaxWidth()
                    .graphicsLayer { alpha = badge.coerceIn(0f, 1f); translationY = (1f - badge) * 10.dp.toPx(); scaleX = 0.8f + 0.2f * badge; scaleY = scaleX }
                    .background(Paper.print, RoundedCornerShape(7.dp)).padding(top = 5.dp, bottom = 4.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

/** Рядок-перемикач під лінією, як налаштування на квитку. */
@Composable
internal fun LineSwitch(title: String, on: Boolean, onToggle: () -> Unit) {
    val colors = Poruch.colors
    val knob by animateFloatAsState(if (on) 1f else 0f, live(tween(350, easing = Motion.springy)), label = "switch")
    val track by animateColorAsState(if (on) Color(0xFF4FA85A) else colors.hairline, live(tween(250)), label = "switch-track")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 8.dp)
            .drawWithContent { drawContent(); drawLine(colors.hairline, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
            .semantics { selected = on }
            .pressable(role = Role.Switch, pressedScale = 1f, onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = colors.ink, modifier = Modifier.weight(1f))
        Box(Modifier.size(52.dp, 32.dp).drawBehind { drawRoundRect(track, cornerRadius = CornerRadius(16.dp.toPx())) }.padding(3.dp)) {
            Box(
                Modifier.offset { IntOffset((20.dp.toPx() * knob).roundToInt(), 0) }.size(26.dp).shadow(2.dp, CircleShape).background(Paper.face, CircleShape)
            )
        }
    }
}

/** Дати серії: стільки квитків, скільки разів зустрінетесь. */
@Composable
internal fun SeriesDates(category: EventCategory, count: Int, every: Int) {
    val paint = genrePaint(category)
    val print = genrePrint(category)
    val weekday = remember { DateTimeFormatter.ofPattern("EE", Locale.forLanguageTag("uk")) }
    val day = remember { DateTimeFormatter.ofPattern("dd.MM") }
    val friday = remember { LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.FRIDAY)) }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp).clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        (0 until SERIES_MAX).chunked(6).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { index ->
                    val on = index < count
                    val date = friday.plusDays(index.toLong() * (if (on) every else 7))
                    val shown by animateFloatAsState(
                        if (on) 1f else 0f, live(tween(500, delayMillis = index * 35, easing = Motion.springy)), label = "date"
                    )
                    val shape = TicketShape(32.dp, vertical = true, radius = 9.dp, notch = 5.dp)
                    Column(
                        Modifier.weight(1f).height(50.dp).graphicsLayer {
                            alpha = shown.coerceIn(0f, 1f)
                            scaleX = 0.6f + 0.4f * shown; scaleY = scaleX
                            translationY = (1f - shown) * 16.dp.toPx()
                            rotationZ = if (index % 2 == 0) -2f * shown else 2f * shown
                        }.paperDrop(shape, 3.dp).clip(shape).background(Paper.face)
                    ) {
                        Box(
                            Modifier.fillMaxWidth().height(18.dp).background(paint).perforation(Paper.face, 0.dp, across = false, fromEnd = true, inset = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(date.format(weekday).uppercase(), style = heavy(11f), color = print, maxLines = 1)
                        }
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(date.format(day), style = heavy(17f), color = Paper.print, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

private const val SERIES_MAX = 12

/** Інструмент: іконка й одне речення, що бере на себе «Поряд». */
@Composable
internal fun ToolRow(icon: ImageVector, text: String, tint: Color, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).background(colors.surface, shape).border(1.dp, colors.hairline, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
        Text(text, fontSize = 15.sp, lineHeight = 19.5.sp, fontWeight = FontWeight.Medium, color = colors.ink)
    }
}

/** Анонс з Instagram друкується в квиток «Поряд»: пост відступає, квиток вилітає праворуч. Дотик — ще раз. */
@Composable
internal fun AnnouncePrint(
    category: EventCategory, post: String, title: String, time: String, place: String, printed: Boolean, onReplay: () -> Unit
) {
    val colors = Poruch.colors
    val print by animateFloatAsState(if (printed) 1f else 0f, live(tween(700, easing = Motion.springy)), label = "print")
    val back by animateFloatAsState(if (printed) 1f else 0f, live(tween(600, easing = Motion.ease)), label = "post")
    Box(Modifier.fillMaxWidth().padding(top = 16.dp).height(178.dp).clearAndSetSemantics { }.pressable(role = null, pressedScale = 1f, onClick = onReplay)) {
        val postShape = RoundedCornerShape(18.dp)
        Column(
            Modifier.size(150.dp, 170.dp).graphicsLayer {
                translationX = -12.dp.toPx() * back; scaleX = 1f - 0.1f * back; scaleY = scaleX; rotationZ = -3f * back; alpha = 1f - 0.45f * back
            }.clip(postShape).background(colors.surface).border(1.dp, colors.hairline, postShape)
        ) {
            Box(
                Modifier.fillMaxWidth().height(78.dp).background(
                    Brush.linearGradient(listOf(genrePaint(EventCategory.ART), panelColors(PanelTone.Yellow).fill, genrePaint(EventCategory.MUSIC)))
                )
            )
            Text(post, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = colors.inkSecondary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
        }
        Icon(
            PoruchIcons.arrowRight, null, Modifier.offset(x = 158.dp, y = 72.dp).size(24.dp).graphicsLayer { alpha = back },
            tint = colors.inkSecondary
        )
        val shape = TicketShape(104.dp, vertical = true, radius = 16.dp, notch = 7.dp)
        Column(
            Modifier.align(Alignment.TopEnd).padding(top = 12.dp).size(160.dp, 150.dp).graphicsLayer {
                translationX = -90.dp.toPx() * (1f - print); scaleX = 0.7f + 0.3f * print; scaleY = scaleX
                rotationZ = -8f * (1f - print); alpha = print.coerceIn(0f, 1f)
            }.paperDrop(shape).clip(shape).background(Paper.face)
        ) {
            Box(
                Modifier.fillMaxWidth().height(46.dp).background(genrePaint(category))
                    .perforation(Paper.face, 0.dp, across = false, fromEnd = true).padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) { Text(time.uppercase(), style = heavy(13f, 13f, 0.78f), color = genrePrint(category), maxLines = 1) }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = heavy(21f, 20f), color = Paper.print, maxLines = 2)
                Text(place, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, color = Paper.note, maxLines = 1)
            }
        }
    }
}

internal data class PushNote(val category: EventCategory, val tag: String, val title: String, val body: String)

/** Сповіщення падають згори в стос щодві з гаком секунди; дотик зупиняє назавжди, поза екраном стоять. */
@Composable
internal fun PushStack(notes: List<PushNote>, modifier: Modifier = Modifier) {
    val reduced = Poruch.reducedMotion
    var index by rememberSaveable { mutableIntStateOf(0) }
    var prep by remember { mutableStateOf(false) }
    var stopped by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(stopped, reduced, notes.size) {
        if (stopped || reduced || notes.size < 2) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(2800)
                prep = true
                delay(40)
                index++
                prep = false
            }
        }
    }
    val count = notes.size
    Box(modifier.fillMaxWidth().height(300.dp).pressable(role = null, pressedScale = 1f) { stopped = true }) {
        notes.forEachIndexed { offset, note ->
            val position = ((index - offset) % count + count) % count
            val entering = prep && position == count - 1
            val spot = if (entering) SPOTS.first() else SPOTS[1 + minOf(position, SPOTS.size - 2)]
            val spec = if (entering || reduced) snap<Float>() else tween(650, easing = Motion.springy)
            val y by animateFloatAsState(spot.y, spec, label = "push-y")
            val scale by animateFloatAsState(spot.scale, spec, label = "push-scale")
            val alpha by animateFloatAsState(spot.alpha, if (entering || reduced) snap() else tween(400), label = "push-alpha")
            PushCard(
                note, position,
                Modifier.zIndex(count - position + if (entering) 10f else 0f).graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    translationY = y.dp.toPx(); scaleX = scale; scaleY = scale; this.alpha = alpha
                }.then(if (position != 0) Modifier.clearAndSetSemantics { } else Modifier)
            )
        }
    }
}

private data class Spot(val y: Float, val scale: Float, val alpha: Float)

private val SPOTS = listOf(Spot(-36f, 0.94f, 0f), Spot(0f, 1f, 1f), Spot(112f, 0.95f, 0.92f), Spot(208f, 0.9f, 0.6f), Spot(270f, 0.86f, 0f))

@Composable
private fun PushCard(note: PushNote, position: Int, modifier: Modifier) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        // Тінь лише передній: у напівпрозорих задніх вона лишає темну смугу на краю.
        modifier.fillMaxWidth().shadow(if (position == 0) 14.dp else 0.dp, shape).background(Paper.face, shape).padding(14.dp)
            .semantics(mergeDescendants = true) { },
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BrandMark(40.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GenreTag(note.tag, genrePaint(note.category), genrePrint(note.category), size = 11f)
                Spacer(Modifier.weight(1f))
                Text(
                    if (position == 0) stringResource(R.string.onboarding_push_now)
                    else (if (position == 1) 3 else 20).let { pluralStringResource(R.plurals.onboarding_minutes_ago, it, it) },
                    fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Paper.printSoft
                )
            }
            Text(note.title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = Paper.print, maxLines = 2, modifier = Modifier.padding(top = 7.dp))
            Text(note.body, fontSize = 14.sp, lineHeight = 18.sp, color = Paper.note, maxLines = 2, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** Чип артиста з ініціалами чи району; обраний — чорнилом (артист) чи помаранчевим (район) з дзвіночком. */
@Composable
internal fun FollowChip(
    name: String, on: Boolean, enabled: Boolean, onFill: Color, onInk: Color, avatar: Pair<String, Color>? = null, onClick: () -> Unit
) {
    val colors = Poruch.colors
    val fill by animateColorAsState(if (on) onFill else colors.surface, live(tween(250)), label = "chip-fill")
    val ink by animateColorAsState(if (on) onInk else colors.ink, live(tween(250)), label = "chip-ink")
    val shape = CircleShape
    Row(
        Modifier.heightIn(min = 44.dp).clip(shape).drawBehind { drawRect(fill) }
            .then(if (on) Modifier else Modifier.border(1.dp, colors.hairline, shape))
            .semantics { selected = on }
            .pressable(enabled = enabled, role = Role.Checkbox, shape = shape, pressedScale = 0.95f, onClick = onClick)
            .padding(start = if (avatar != null) 5.dp else 16.dp, end = if (avatar != null) 14.dp else 16.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (avatar != null) 8.dp else 7.dp)
    ) {
        avatar?.let { (initials, paint) ->
            Box(Modifier.size(34.dp).background(paint, CircleShape), contentAlignment = Alignment.Center) {
                Text(initials, style = heavy(13f), color = readableOn(paint))
            }
        }
        Text(name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (on) Icon(PoruchIcons.bellActive, null, Modifier.size(16.dp), tint = ink)
    }
}

/** Друк на фарбі аватарки: темний на світлих, кремовий на насичених. */
private fun readableOn(paint: Color): Color = if (paint.luminance() > 0.35f) Paper.print else Paper.face

