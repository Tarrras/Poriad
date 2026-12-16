package app.poruch.android.feature.editor

import androidx.compose.ui.draw.clip
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.ui.Corner
import app.poruch.android.ui.GenreTag
import app.poruch.android.ui.LiveTicket
import app.poruch.android.ui.Motion
import app.poruch.android.ui.PanelTone
import app.poruch.android.ui.Paper
import app.poruch.android.ui.Poruch
import app.poruch.android.ui.PoruchIcons
import app.poruch.android.ui.PoruchType
import app.poruch.android.ui.Spacing
import app.poruch.android.ui.StubClock
import app.poruch.android.ui.bleed
import app.poruch.android.ui.categoryIcon
import app.poruch.android.ui.categoryLabel
import app.poruch.android.ui.dateWords
import app.poruch.android.ui.decorative
import app.poruch.android.ui.draftStubParts
import app.poruch.android.ui.genrePaint
import app.poruch.android.ui.genrePrint
import app.poruch.android.ui.heavy
import app.poruch.android.ui.panelColors
import app.poruch.android.ui.pressable
import app.poruch.domain.DraftField
import app.poruch.domain.DraftPart
import app.poruch.domain.EventCategory
import app.poruch.domain.MeetupTemplate
import app.poruch.domain.TitleRules
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.hypot

/**
 * Квиток чернетки над формою (превʼю Create): нова фарба жанру заливає корінець колом від лівого краю, шаблон, анонс
 * чи жанр за назвою підкидають квиток ([bump]). Для TalkBack — повтор форми, тож прихований.
 */
@Composable
internal fun LiveDraftTicket(state: EditorState, modifier: Modifier = Modifier) {
    val reduced = Poruch.reducedMotion
    val form = state.form
    val category = form.category
    val title = form.title.trim()
    val place = form.address.trim()
    val words = dateWords()
    val start = remember(form.starts, form.timeZone) {
        runCatching { LocalDateTime.parse(form.starts, EditorForm.LOCAL_FORMAT).atZone(ZoneId.of(form.timeZone)) }.getOrNull()
    }
    val (time, day) = start?.let { draftStubParts(it, words) } ?: ("––:––" to "")

    var under by remember { mutableStateOf(category) }
    val wash = remember { Animatable(1f) }
    LaunchedEffect(category) {
        if (reduced || under == category) { under = category; return@LaunchedEffect }
        // Перервана хвиля (новий жанр посеред неї) все одно стає основою для наступної.
        try {
            wash.snapTo(0f)
            wash.animateTo(1f, tween(WASH_MS, easing = Motion.ease))
        } finally {
            under = category
        }
    }
    val lift = remember { Animatable(0f) }
    var bumped by remember { mutableStateOf(state.bump) }
    LaunchedEffect(state.bump) {
        if (state.bump == bumped) return@LaunchedEffect
        bumped = state.bump
        if (reduced) return@LaunchedEffect
        lift.animateTo(0f, keyframes { durationMillis = BUMP_MS; 1f at 180 using Motion.ease })
    }

    val seats = form.capacity.toIntOrNull() ?: 0
    val seatsLine = listOfNotNull(
        if (state.taken > 0) stringResource(R.string.detail_seats_line, state.taken, seats)
        else pluralStringResource(R.plurals.create_ticket_seats, seats, seats),
        if (form.paid) form.price.trim().takeIf { it.isNotEmpty() }?.let { stringResource(R.string.price_value, it) }
        else stringResource(R.string.create_ticket_free)
    ).joinToString(" · ")

    LiveTicket(
        genrePaint(under),
        stub = {
            Box(Modifier.matchParentSize().drawBehind {
                if (wash.value < 1f || under != category) drawCircle(
                    genrePaint(category), radius = wash.value * hypot(size.width, size.height) * WASH_REACH, center = Offset(0f, size.height / 2)
                )
            })
            StubClock(time, day, genrePrint(category), Modifier.padding(horizontal = 6.dp), timeSize = 42f, daySize = 12f)
        },
        modifier
            .fillMaxWidth()
            .heightIn(min = 128.dp)
            .graphicsLayer {
                val k = lift.value
                translationY = -6.dp.toPx() * k
                rotationZ = -1.5f * k
                scaleX = 1f + 0.02f * k; scaleY = scaleX
            }
            .decorative(),
        stubLength = 100.dp, radius = Corner.ticketLarge
    ) {
        Column(
            Modifier.align(Alignment.CenterStart).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GenreTag(stringResource(categoryLabel(category)), genrePaint(category), genrePrint(category), size = 11f)
            Text(
                if (title.isEmpty()) stringResource(R.string.create_ticket_title_blank) else TitleRules.display(title),
                style = heavy(22f, 22f), color = if (title.isEmpty()) Paper.printSoft.copy(alpha = 0.75f) else Paper.print,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            Text(
                place.ifEmpty { stringResource(R.string.create_ticket_place_blank) }, style = PoruchType.descriptor,
                color = Paper.printSoft, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(seatsLine, style = heavy(15f), color = Paper.print, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Шаблони — маленькі квитки: згори корінець зі знаком жанру, під ним назва й місця. «Своя» веде до назви. */
@Composable
internal fun TemplateRail(form: EditorForm, onPick: (MeetupTemplate) -> Unit, onOwn: () -> Unit) {
    Row(
        Modifier
            .bleed(Spacing.page)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Spacing.page)
            .padding(top = 16.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top
    ) {
        MiniTicket(
            null, stringResource(R.string.create_template_own), stringResource(R.string.create_template_own_meta),
            on = form.template == null && form.title.trim().length >= OWN_TITLE, Modifier.dealtUp(RAIL_DELAY, RAIL_TILT[0]), onOwn
        )
        MeetupTemplate.entries.forEachIndexed { index, template ->
            MiniTicket(
                template.category, stringResource(template.label),
                stringResource(R.string.create_template_meta, template.seats, hours(template.minutes)), on = form.template == template,
                Modifier.dealtUp(RAIL_DELAY + (index + 1) * RAIL_STEP, RAIL_TILT[(index + 1) % RAIL_TILT.size])
            ) { onPick(template) }
        }
    }
}

private fun hours(minutes: Int) =
    if (minutes % 60 == 0) "${minutes / 60}" else "%.1f".format(java.util.Locale.ROOT, minutes / 60f).replace('.', ',')

/** [category] null — «Своя»: корінець нейтральний, без фарби жанру. Обраний піднімається й нахиляється. */
@Composable
private fun MiniTicket(category: EventCategory?, label: String, meta: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    val shape = TopStub
    val k by animateFloatAsState(if (on) 1f else 0f, if (reduced) tween(0) else spring(0.55f, 400f), label = "mini")
    val face = if (on) Paper.face else colors.surface
    val ink = if (on) Paper.print else colors.ink
    val edge = if (on) category?.let { genrePaint(it) } ?: colors.ink else colors.hairline
    Column(
        modifier
            .graphicsLayer {
                translationY = -10.dp.toPx() * k; rotationZ = -3f * k
                shadowElevation = 10.dp.toPx() * k; this.shape = shape; clip = false
            }
            .width(96.dp)
            .heightIn(min = 120.dp)
            .background(face, shape)
            .border(if (on) 2.dp else 1.dp, edge, shape)
            .pressable(shape = shape, onClick = onClick)
            .semantics { selected = on }
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(50.dp)
                .background(category?.let { genrePaint(it) } ?: colors.hairline, RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                .drawWithContent {
                    drawContent()
                    val dot = 3.dp.toPx()
                    val from = 7.dp.toPx() + dot
                    drawLine(
                        face, Offset(from, size.height), Offset(size.width - from, size.height), strokeWidth = dot,
                        cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, dot * 2))
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                category?.let { categoryIcon(it) } ?: PoruchIcons.plus, null, Modifier.size(22.dp),
                tint = category?.let { genrePrint(it) } ?: colors.ink
            )
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            BasicText(label, style = heavy(18f).copy(color = ink), maxLines = 1, autoSize = TextAutoSize.StepBased(12.sp, 18.sp))
            Text(meta, style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.75f), maxLines = 2)
        }
    }
}

/** Вирізи на межі корінця 50 згори: з великим шрифтом квиток росте вниз, а корінець лишається. */
private object TopStub : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val body = Path().apply { addRoundRect(RoundRect(size.toRect(), CornerRadius(14.dp.toPx()))) }
        val y = 50.dp.toPx()
        val notch = 7.dp.toPx()
        val cuts = Path().apply {
            addOval(Rect(Offset(0f, y), notch))
            addOval(Rect(Offset(size.width, y), notch))
        }
        Outline.Generic(Path.combine(PathOperation.Difference, body, cuts))
    }
}

/** Місця крапками фарби жанру (до 16, далі «+N»): нова крапка вискакує. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SeatPills(seats: Int, category: EventCategory) {
    val reduced = Poruch.reducedMotion
    val paint = genrePaint(category)
    FlowRow(
        Modifier.decorative(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        repeat(seats.coerceAtMost(PILLS)) { index ->
            key(index) {
                val pop = remember { Animatable(if (reduced) 1f else 0f) }
                LaunchedEffect(Unit) { pop.animateTo(1f, tween(400, easing = Motion.springy)) }
                Box(
                    Modifier
                        .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                        .size(14.dp, 20.dp)
                        .background(paint, RoundedCornerShape(5.dp))
                )
            }
        }
        if (seats > PILLS) Text("+${seats - PILLS}", style = heavy(15f), color = Poruch.colors.inkSecondary)
    }
}

/**
 * «Готовність квитка»: чотири позначки з тих самих правил, що й публікація ([DraftPart.ready]), і кнопка фарби жанру.
 * Не вимикається за незаповнену форму: натискання показує, що не так.
 */
@Composable
internal fun ReadyBar(
    problems: List<DraftField>, category: EventCategory, title: String, loading: Boolean, enabled: Boolean, onPublish: () -> Unit
) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    val ready = DraftPart.ready(problems)
    val all = problems.isEmpty()
    val shape = RoundedCornerShape(24.dp)
    val labels = DraftPart.entries.map { stringResource(it.label) }
    val done = stringResource(R.string.published_done)
    val sentence = stringResource(R.string.ready_label) + ": " +
        DraftPart.entries.mapIndexed { i, part -> if (part in ready) "${labels[i]} — $done" else labels[i] }.joinToString(", ")
    Column(
        Modifier
            .padding(horizontal = 10.dp)
            .padding(bottom = 4.dp)
            .shadow(15.dp, shape, clip = false)
            .background(colors.surfaceRaised, shape)
            .border(1.dp, colors.hairline, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = sentence },
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            DraftPart.entries.forEachIndexed { i, part -> ReadyMark(labels[i], part in ready) }
        }
        val fill by animateColorAsState(if (all) genrePaint(category) else colors.hairline, Motion.quick(reduced), label = "ready")
        val ink by animateColorAsState(if (all) genrePrint(category) else colors.inkTertiary, Motion.quick(reduced), label = "ready-ink")
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(14.dp)).drawBehind { drawRect(fill) }
                .pressable(enabled = enabled && !loading, shape = RoundedCornerShape(14.dp), onClick = onPublish)
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = ink, strokeWidth = 2.dp)
            Text(title, style = heavy(21f), color = ink, maxLines = 1)
        }
    }
}

@Composable
private fun ReadyMark(label: String, ok: Boolean) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    val turn by animateFloatAsState(if (ok) -8f else 0f, if (reduced) tween(0) else spring(0.5f, 500f), label = "mark")
    val ink by animateColorAsState(if (ok) colors.ink else colors.inkTertiary, Motion.quick(reduced), label = "mark-ink")
    val yellow = panelColors(PanelTone.Yellow).fill
    val dashed = colors.inkTertiary
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(24.dp)
                .graphicsLayer { rotationZ = turn }
                .then(
                    if (ok) Modifier.background(yellow, CircleShape)
                    else Modifier.drawBehind {
                        val w = 2.dp.toPx()
                        drawCircle(
                            dashed, radius = size.minDimension / 2 - w / 2,
                            style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.5.dp.toPx())))
                        )
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            if (ok) Icon(PoruchIcons.check, null, Modifier.size(13.dp), tint = Paper.print)
        }
        Text(label, style = heavy(15f), color = ink, maxLines = 1)
    }
}

private val DraftPart.label: Int
    get() = when (this) {
        DraftPart.ABOUT -> R.string.ready_title
        DraftPart.WHEN -> R.string.when_label
        DraftPart.PLACE -> R.string.where
        DraftPart.SEATS -> R.string.ready_seats
    }

private const val WASH_MS = 600
// `circle(150%)` CSS: відсотки від діагоналі / √2.
private const val WASH_REACH = 1.06f
private const val BUMP_MS = 600
private const val OWN_TITLE = 3
private const val PILLS = 16
private const val RAIL_DELAY = 120
private const val RAIL_STEP = 55
private val RAIL_TILT = floatArrayOf(6f, -5f, 7f, -4f, 5f, -6f, 4f)
