package app.poruch.android.feature.onboarding

import androidx.compose.ui.draw.drawBehind
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.ui.PoruchType
import app.poruch.android.ui.Corner
import app.poruch.android.ui.Motion
import app.poruch.android.ui.PanelTone
import app.poruch.android.ui.Paper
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
import app.poruch.android.ui.perforation

/** Роль: корінець з іконкою наливається фарбою знизу, як квиток, що відривають. */
@Composable
internal fun RoleCard(category: EventCategory, icon: ImageVector, title: String, hint: String, on: Boolean, onClick: () -> Unit) {
    val colors = Poruch.colors
    val paint = genrePaint(category)
    val fill by animateFloatAsState(if (on) 1f else 0f, live(tween(350, easing = Motion.ease)), label = "role-fill")
    val check by animateFloatAsState(if (on) 1f else 0f, live(bouncy(0.3f)), label = "role-check")
    val shape = TicketShape(72.dp, radius = Corner.ticketLarge, notch = 7.dp, fromStart = true)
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
                Text(hint, style = PoruchType.note, color = colors.inkSecondary)
            }
            Icon(
                PoruchIcons.check, null,
                Modifier.align(Alignment.CenterEnd).padding(end = 14.dp).size(22.dp).graphicsLayer { scaleX = check; scaleY = check; alpha = check.coerceIn(0f, 1f) },
                tint = colors.ink
            )
        }
    }
}

/** Плитка жанру, шаблону чи міста: фарба заливає обличчя зліва за 450 мс, галочка вискакує. */
@Composable
internal fun GenreTile(
    category: EventCategory, label: String, on: Boolean, modifier: Modifier = Modifier,
    icon: ImageVector = categoryIcon(category), role: Role = Role.Checkbox, onClick: () -> Unit
) {
    val colors = Poruch.colors
    val paint = genrePaint(category)
    val print = genrePrint(category)
    val wash by animateFloatAsState(if (on) 1f else 0f, live(tween(450, easing = Motion.ease)), label = "tile-wash")
    val check by animateFloatAsState(if (on) 1f else 0f, live(bouncy(0.3f)), label = "tile-check")
    val text by animateColorAsState(if (on) print else colors.ink, live(tween(300)), label = "tile-text")
    val face = tint(paint, 0.18f)
    val shape = TicketShape(50.dp, radius = Corner.ticket, notch = 6.dp, fromStart = true)
    Row(
        modifier.fillMaxWidth().height(64.dp).clip(shape)
            .semantics { selected = on }
            .pressable(role = role, shape = shape, pressedScale = 0.96f, onClick = onClick)
    ) {
        Box(Modifier.width(50.dp).fillMaxHeight().background(paint), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(24.dp), tint = print)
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
        hint, style = PoruchType.note, color = Poruch.colors.inkSecondary,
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
