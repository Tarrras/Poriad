package app.poruch.android.feature.detail

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.ui.*
import app.poruch.domain.Attendee
import app.poruch.domain.Event
import app.poruch.domain.EventCategory
import app.poruch.domain.Gathering
import app.poruch.domain.RatingRules
import app.poruch.domain.SeatLayout
import com.amplitude.android.sessionreplay.compose.ampBlock
import coil3.compose.AsyncImage
import app.poruch.shared.proofInThread
import app.poruch.shared.questionsWithoutRequests
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

// Деталі очима організатора (превʼю OrgDetail): зала з ініціалами, запити квитками, питання, чат, відгуки, керування.

private val FACE_PAINTS = listOf(
    EventCategory.MUSIC, EventCategory.SPORT, EventCategory.COMEDY, EventCategory.ART, EventCategory.FOOD, EventCategory.CINEMA,
    EventCategory.OUTDOORS
)

/** Фарба людини від її id: та сама в залі, запиті, питанні й чаті. */
internal fun facePaint(key: String): Pair<Color, Color> = FACE_PAINTS[key.hashCode().mod(FACE_PAINTS.size)].let { genrePaint(it) to genrePrint(it) }

@Composable
internal fun LiveFace(name: String, url: String?, key: String, size: Dp, modifier: Modifier = Modifier, ring: Color? = null) {
    val (paint, print) = facePaint(key)
    val face = @Composable {
        Box(Modifier.size(size).clip(CircleShape).background(paint).ampBlock().clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
            Text(name.trim().take(1).uppercase(), style = heavy(size.value * 0.4f), color = print, maxLines = 1)
            url?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
    }
    if (ring == null) Box(modifier) { face() }
    else Box(modifier.background(ring, CircleShape).padding(3.dp)) { face() }
}

@Composable
private fun OrgHeader(text: String, modifier: Modifier = Modifier) =
    Text(text, style = heavy(26f), color = Poruch.colors.ink, modifier = modifier.semantics { heading() })

private enum class Hall { VIA, OUTSIDE, FREE, QUEUE }

/**
 * «Ідуть»: зала квитками. Через «Поряд» — колір людини й ініціал (імені ще нема чи людей понад список — гліф людини),
 * не через «Поряд» — приглушена заливка з гліфом, вільні пунктиром, черга жовта після риски. Організатора в залі нема:
 * він не в attendee_count.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OrgPeople(state: DetailState, room: Gathering, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    val event = state.screen.event ?: return
    val paint = genrePaint(event.category)
    val layout = state.screen.seats
    val taken = room.attendeeCount.coerceAtMost(room.capacity)
    val free = room.seatsLeft
    val queue = state.screen.queue
    val line = stringResource(R.string.detail_seats_line, taken, room.capacity) + when {
        free > 0 -> " · " + pluralStringResource(R.plurals.detail_seats_free, free, free)
        queue > 0 -> " · " + stringResource(R.string.detail_seats_queue_next) + " · " + stringResource(R.string.org_in_queue, queue)
        else -> ""
    }
    val people = state.screen.attendees
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.Bottom) {
            OrgHeader(stringResource(R.string.attendees_going), Modifier.weight(1f))
            Text(
                buildAnnotatedString {
                    append("$taken")
                    withStyle(SpanStyle(color = colors.inkTertiary)) { append(" / ${room.capacity}") }
                },
                style = heavy(34f), color = colors.ink, modifier = Modifier.clearAndSetSemantics { }
            )
        }
        val sentence = layout?.let { seatsSentence(it) }.orEmpty()
        when (layout) {
            is SeatLayout.Dots -> {
                val reduced = Poruch.reducedMotion
                var seen by remember { mutableStateOf(reduced) }
                FlowRow(
                    Modifier.padding(top = 14.dp).onVisibilityChanged(minFractionVisible = Motion.SCENE_VISIBLE) { if (it) seen = true }
                        .graphicsLayer { alpha = if (state.screen.cancelled) 0.45f else 1f }
                        .clearAndSetSemantics { contentDescription = sentence },
                    horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    val kinds = List(layout.viaPoriad) { Hall.VIA } + List(layout.outside) { Hall.OUTSIDE } + List(layout.free) { Hall.FREE }
                    kinds.forEachIndexed { index, kind ->
                        HallSeat(index, kind, seen, people.getOrNull(index)?.takeIf { kind == Hall.VIA })
                    }
                    if (layout.queue > 0) {
                        Box(Modifier.padding(horizontal = 3.dp).size(12.dp, 3.dp).background(colors.inkTertiary, RoundedCornerShape(2.dp)))
                        repeat(layout.queue) { HallSeat(kinds.size + it, Hall.QUEUE, seen, null) }
                    }
                }
            }
            is SeatLayout.Meter -> SeatDots(layout, paint, Modifier.padding(top = 14.dp), size = SeatSize.Large)
            null -> Unit
        }
        Text(line, style = heavy(19f, 21f), color = colors.ink, modifier = Modifier.padding(top = 12.dp).clearAndSetSemantics { })
        if (room.outside > 0) Text(
            pluralStringResource(R.plurals.detail_seats_outside, room.outside, room.outside),
            fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = colors.inkSecondary,
            modifier = Modifier.padding(top = 6.dp)
        )
        if (people.isNotEmpty()) {
            val me = stringResource(R.string.chat_you)
            val names = listOf(me) + people.map { it.name.ifBlank { stringResource(R.string.chat_member) } }
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.clearAndSetSemantics { }) {
                    LiveFace(room.organizerName.ifBlank { me }, state.screen.organizerAvatar, room.organizerId, 36.dp, ring = colors.canvas)
                    people.take(3).forEachIndexed { index, person ->
                        LiveFace(person.name, person.avatarUrl, person.userId, 36.dp, Modifier.offset(x = (-8 * (index + 1)).dp), ring = colors.canvas)
                    }
                }
                Text(
                    if (names.size > 4) stringResource(R.string.org_faces_more, names.take(4).joinToString(", "), names.size - 4) else names.joinToString(", "),
                    fontSize = 15.sp, lineHeight = 19.5.sp, fontWeight = FontWeight.Medium, color = colors.inkSecondary,
                    modifier = Modifier.weight(1f).offset(x = (-8 * minOf(people.size, 3)).dp)
                )
            }
            if (!expanded) QuietPanelButton(stringResource(R.string.attendees_show_all) + " · " + people.size, Modifier.padding(top = 14.dp)) { expanded = true }
            else GroupedRows(Modifier.padding(top = 14.dp)) {
                people.forEachIndexed { index, person ->
                    if (index > 0) HairLine(Modifier.padding(start = Spacing.lg + 40.dp + Spacing.md))
                    PersonRow(person.name.ifBlank { stringResource(R.string.chat_member) }, person.avatarUrl) { onIntent(DetailIntent.OpenPerson(person.userId)) }
                }
            }
        }
    }
}

@Composable
private fun HallSeat(index: Int, kind: Hall, seen: Boolean, person: Attendee?) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    val scale = remember { Animatable(if (reduced) 1f else 0f) }
    var shown by remember { mutableStateOf(reduced) }
    LaunchedEffect(kind, seen) {
        if (!seen || reduced) return@LaunchedEffect
        if (!shown) {
            delay(index * 45L)
            shown = true
            scale.animateTo(1f, tween(500, easing = Motion.springy))
        } else if (kind == Hall.VIA) {
            // Прийнятий займає місце: воно виринає, без тосту.
            scale.snapTo(0.2f)
            scale.animateTo(1f, keyframes { durationMillis = 600; 0.2f at 0; 1.3f at 330 using Motion.springy })
        }
    }
    val (face, print) = facePaint(person?.userId ?: "$index")
    val free = colors.inkTertiary
    val muted = colors.inkTertiary.copy(alpha = 0.3f)
    Box(
        Modifier.size(34.dp, 46.dp).graphicsLayer {
            scaleX = scale.value; scaleY = scale.value; alpha = scale.value.coerceIn(0f, 1f)
            translationY = (1f - scale.value).coerceAtLeast(0f) * 14.dp.toPx()
        }.drawBehind {
            val r = CornerRadius(9.dp.toPx())
            when (kind) {
                Hall.VIA -> {
                    drawRoundRect(face, cornerRadius = r)
                    val dot = 2.dp.toPx()
                    drawLine(
                        Color(0x47140F1F), Offset(4.dp.toPx(), 13.dp.toPx()), Offset(size.width - 4.dp.toPx(), 13.dp.toPx()), dot,
                        cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, dot * 2))
                    )
                }
                Hall.QUEUE -> drawRoundRect(Paper.queue, cornerRadius = r)
                Hall.OUTSIDE -> drawRoundRect(muted, cornerRadius = r)
                Hall.FREE -> {
                    val w = 2.dp.toPx()
                    drawRoundRect(
                        free.copy(alpha = 0.7f), Offset(w / 2, w / 2), size.copy(size.width - w, size.height - w), r,
                        style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx())))
                    )
                }
            }
        },
        contentAlignment = Alignment.Center
    ) {
        val initial = person?.name?.trim()?.take(1)?.uppercase()?.takeIf { it.isNotBlank() }
        when {
            kind == Hall.VIA && initial != null -> Text(initial, style = heavy(15f), color = print)
            kind == Hall.VIA -> Icon(PoruchIcons.person, null, Modifier.size(16.dp), tint = print)
            kind == Hall.OUTSIDE -> Icon(PoruchIcons.person, null, Modifier.size(16.dp), tint = colors.inkSecondary)
            else -> Unit
        }
    }
}

/** Тиха кнопка на всю ширину: «Показати всіх · N». */
@Composable
private fun QuietPanelButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = Poruch.colors
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).background(colors.surface).border(1.dp, colors.hairline, shape)
            .pressable(shape = shape, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(text, style = heavy(17f), color = colors.ink) }
}

/** Запити на участь квитками: аватар на корінці фарби події, «Відхилити» питає, «Прийняти» — одразу. */
@Composable
internal fun OrgRequests(state: DetailState, onIntent: (DetailIntent) -> Unit, highlight: () -> Float, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    val event = state.screen.event ?: return
    var declining by remember { mutableStateOf<Attendee?>(null) }
    declining?.let { person ->
        PoruchConfirmSheet(
            title = stringResource(R.string.decline_confirm_title),
            message = stringResource(if (state.screen.payOnline) R.string.decline_confirm_body_pay else R.string.decline_confirm_body, person.name),
            confirmLabel = stringResource(R.string.decline),
            dismissLabel = stringResource(R.string.cancel),
            onConfirm = { declining = null; onIntent(DetailIntent.DeclineRequest(person.userId)) },
            onDismiss = { declining = null },
            tone = colors.danger
        )
    }
    val ring = colors.ink
    Column(
        modifier.drawWithContent {
            drawContent()
            val alpha = highlight()
            if (alpha > 0f) drawRoundRect(
                ring.copy(alpha = alpha), topLeft = Offset(-Spacing.sm.toPx(), -Spacing.sm.toPx()),
                size = Size(size.width + Spacing.sm.toPx() * 2, size.height + Spacing.sm.toPx() * 2),
                cornerRadius = CornerRadius(Corner.lg.toPx()), style = Stroke(2.dp.toPx())
            )
        }
    ) {
        Row(Modifier.semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OrgHeader(stringResource(R.string.requests_section))
            Box(
                Modifier.heightIn(min = 28.dp).widthIn(min = 28.dp).background(colors.hot, CircleShape).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) { Text("${state.screen.requests.size}", style = heavy(16f), color = Paper.face) }
        }
        val shape = TicketShape(74.dp, radius = 20.dp, notch = 9.dp, fromStart = true)
        state.screen.requests.forEach { person ->
            val open = stringResource(R.string.person_open, person.name)
            Row(Modifier.padding(top = 12.dp).fillMaxWidth().height(IntrinsicSize.Min).clip(shape).background(Paper.face)) {
                Box(
                    Modifier.width(74.dp).fillMaxHeight().background(genrePaint(event.category))
                        .drawBehind {
                            val dot = 3.dp.toPx()
                            drawLine(
                                Paper.face, Offset(size.width - dot / 2, 12.dp.toPx()), Offset(size.width - dot / 2, size.height - 12.dp.toPx()), dot,
                                cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, dot * 2))
                            )
                        }
                        .pressable(shape = null) { onIntent(DetailIntent.OpenPerson(person.userId)) }
                        .semantics { contentDescription = open },
                    contentAlignment = Alignment.Center
                ) { LiveFace(person.name, person.avatarUrl, person.userId, 46.dp, ring = Paper.face) }
                Column(Modifier.weight(1f).padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 14.dp)) {
                    Text(person.name.ifBlank { stringResource(R.string.chat_member) }, style = heavy(22f), color = Paper.print, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (state.screen.payOnline && state.screen.proofInThread(person.userId)) stringResource(R.string.pay_proof_sent)
                        else stringResource(R.string.org_request_wants),
                        fontSize = 14.sp, lineHeight = 17.5.sp, fontWeight = FontWeight.Medium, color = Paper.printSoft, modifier = Modifier.padding(top = 5.dp)
                    )
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PaperButton(stringResource(R.string.decline), Color(0xFFEFE6D6), Paper.print, Modifier.weight(1f)) { declining = person }
                        if (state.screen.payOnline) PaperButton(stringResource(R.string.request_chat), Paper.print, Paper.face, Modifier.weight(1.35f)) {
                            onIntent(DetailIntent.OpenQuestion(person.userId))
                        }
                        else PaperButton(stringResource(R.string.approve), Paper.print, Paper.face, Modifier.weight(1.35f), enabled = !state.screen.mutating) {
                            onIntent(DetailIntent.ApproveRequest(person.userId))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaperButton(text: String, fill: Color, ink: Color, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.heightIn(min = 44.dp).clip(shape).background(fill).pressable(enabled = enabled, shape = shape, onClick = onClick)
            .graphicsLayer { alpha = if (enabled) 1f else 0.5f },
        contentAlignment = Alignment.Center
    ) { Text(text, style = heavy(17f), color = ink, maxLines = 1) }
}

private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("uk"))

@Composable
private fun shortWhen(iso: String): String {
    val zone = ZoneId.systemDefault()
    val at = remember(iso) { runCatching { Instant.parse(iso).atZone(zone) }.getOrNull() } ?: return ""
    val today = LocalDate.now(zone)
    return when (at.toLocalDate()) {
        today -> at.format(CLOCK)
        today.minusDays(1) -> stringResource(R.string.chat_yesterday)
        else -> at.format(DAY)
    }
}

/** «Питання до вас»: непрочитане жирніше, своя відповідь — «Ви: …». */
@Composable
internal fun OrgQuestions(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    Column {
        OrgHeader(stringResource(R.string.questions_section))
        Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surface).border(1.dp, colors.hairline, RoundedCornerShape(20.dp))) {
            state.screen.questionsWithoutRequests.forEachIndexed { index, question ->
                if (index > 0) HairLine()
                val name = question.askerName.ifBlank { stringResource(R.string.chat_member) }
                val unread = question.unread > 0
                Row(
                    Modifier.fillMaxWidth().pressable(shape = null) { onIntent(DetailIntent.OpenQuestion(question.askerId)) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LiveFace(name, question.askerAvatar, question.askerId, 42.dp)
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, style = heavy(18f, 20f), color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(shortWhen(question.lastAt), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.inkTertiary)
                        }
                        Text(
                            if (question.lastMine) stringResource(R.string.chat_you) + ": " + question.lastBody else question.lastBody,
                            fontSize = 15.sp, lineHeight = 19.5.sp, fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (unread) colors.ink else colors.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    val label = stringResource(R.string.unread_messages_a11y, question.unread)
                    if (unread) Box(
                        Modifier.size(24.dp).background(colors.hot, CircleShape).clearAndSetSemantics { contentDescription = label },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("${question.unread}", style = heavy(14f), color = Paper.face)
                    }
                }
            }
        }
    }
}

/** Картка чату: нове з чату одним повідомленням або тихе пояснення, хто там пише. */
@Composable
internal fun OrgChat(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    val event = state.screen.event ?: return
    val closed = state.screen.cancelled || state.screen.ended
    val unread = state.screen.chatUnread?.takeUnless { closed }
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(colors.surface).border(1.dp, colors.hairline, shape)
            .pressable(shape = shape) { onIntent(DetailIntent.OpenChat) }
            .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.chat_open), style = heavy(26f), color = colors.ink, modifier = Modifier.weight(1f))
            if (unread != null && unread.unread > 0) Box(
                Modifier.heightIn(min = 28.dp).background(genrePaint(event.category), CircleShape).padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) { Text(pluralStringResource(R.plurals.chat_unread_count, unread.unread, unread.unread), style = heavy(15f), color = genrePrint(event.category)) }
        }
        if (unread != null) Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LiveFace(unread.lastAuthorName, null, state.screen.attendees.firstOrNull { it.name == unread.lastAuthorName }?.userId ?: unread.lastAuthorName, 28.dp)
            Text(
                unread.lastBody, fontSize = 15.sp, lineHeight = 19.5.sp, fontWeight = FontWeight.Medium, color = colors.ink, maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                // Удень raised = surface, і бульбашка зникала на картці.
                modifier = Modifier.background(if (colors.dark) colors.surfaceRaised else colors.canvas, RoundedCornerShape(16.dp, 16.dp, 16.dp, 6.dp)).padding(horizontal = 12.dp, vertical = 9.dp)
                    .semantics { contentDescription = unread.lastAuthorName + ": " + unread.lastBody }
            )
        }
        else Text(
            stringResource(if (closed) R.string.chat_read_only else R.string.chat_open_hint), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, color = colors.inkTertiary,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}

/** Відгуки після кінця: середня велика, теги смужками, коментарі папірцями. */
@Composable
internal fun OrgRatings(state: DetailState) {
    val colors = Poruch.colors
    val event = state.screen.event ?: return
    val ratings = state.screen.ratings
    Column {
        OrgHeader(stringResource(R.string.ratings_title))
        val average = RatingRules.average(ratings)
        if (average == null) {
            Text(stringResource(R.string.ratings_empty), fontSize = 15.sp, lineHeight = 20.sp, color = colors.inkSecondary, modifier = Modifier.padding(top = 12.dp))
            return@Column
        }
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(average.toString().replace('.', ','), style = heavy(72f, 64f), color = colors.ink)
            Text(stringResource(R.string.org_ratings_of, ratings.size), style = heavy(19f, 21f), color = colors.inkSecondary, modifier = Modifier.padding(bottom = 6.dp))
        }
        val tags = RatingRules.tagCounts(ratings)
        if (tags.isNotEmpty()) Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val paint = genrePaint(event.category)
            tags.forEach { tag ->
                val filled = (tag.count * PIPS.toFloat() / ratings.size).roundToInt().coerceIn(1, PIPS)
                Row(
                    Modifier.semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("${stringResource(tag.tag.label)} · ${tag.count}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.ink, modifier = Modifier.width(132.dp))
                    Row(Modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(PIPS) { Box(Modifier.size(22.dp, 14.dp).background(if (it < filled) paint else colors.hairline, RoundedCornerShape(4.dp))) }
                    }
                }
            }
        }
        val comments = ratings.mapNotNull { it.comment?.takeIf(String::isNotBlank) }
        if (comments.isNotEmpty()) Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            comments.forEachIndexed { index, comment ->
                Text(
                    comment, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = Paper.print,
                    modifier = Modifier.fillMaxWidth().rotate(if (index % 2 == 0) -0.6f else 0.5f)
                        .background(Paper.face, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 14.dp)
                )
            }
        }
    }
}

private const val PIPS = 6

/** «Деталі»: коли, де, вхід — те, що організатор звіряє перед зустріччю. */
@Composable
internal fun OrgFacts(event: Event, room: Gathering) {
    val colors = Poruch.colors
    val shape = RoundedCornerShape(20.dp)
    val entry = (peoplePrice(event) ?: stringResource(R.string.entry_free)) +
        if (room.approvalRequired) " · " + stringResource(R.string.approval_badge).lowercase() else ""
    val rows = listOf(
        Triple(stringResource(R.string.when_label), fullWhen(event), null),
        Triple(stringResource(R.string.where), event.placeName?.takeIf { it.isNotBlank() } ?: event.address, event.address.takeIf { !event.placeName.isNullOrBlank() && it.isNotBlank() }),
        Triple(stringResource(R.string.entry_label), entry, null)
    )
    Column {
        OrgHeader(stringResource(R.string.org_details))
        Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(shape).background(colors.surface).border(1.dp, colors.hairline, shape)) {
            rows.forEachIndexed { index, (label, value, sub) ->
                if (index > 0) HairLine()
                Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp).semantics(mergeDescendants = true) { }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(label.uppercase(), style = heavy(15f, 19.5f, 0.75f), color = colors.inkTertiary, modifier = Modifier.width(72.dp))
                    Column(Modifier.weight(1f)) {
                        Text(value, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = colors.ink)
                        sub?.let { Text(it, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = colors.inkSecondary) }
                    }
                }
            }
        }
    }
}

/** «Редагувати» лише до початку; «Скасувати подію» питає. */
@Composable
internal fun OrgManage(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    val shape = RoundedCornerShape(14.dp)
    val editable = state.screen.companionOf == null && !state.screen.started
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        state.screen.event?.takeIf { state.screen.canMoveMeet }?.let { event ->
            SecondaryButton(
                stringResource(R.string.meet_change), { onIntent(DetailIntent.ShowMeetTime(event.startsAt)) },
                Modifier.fillMaxWidth(), enabled = !state.screen.mutating, icon = PoruchIcons.clock
            )
        }
        if (editable) Box(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).background(colors.surface).border(2.dp, colors.ink, shape)
                .pressable(enabled = state.detailed, shape = shape) { onIntent(DetailIntent.Edit) },
            contentAlignment = Alignment.Center
        ) { Text(stringResource(R.string.edit), style = heavy(18f), color = colors.ink) }
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).pressable(enabled = !state.screen.mutating, shape = shape) {
                onIntent(DetailIntent.ConfirmCancel(true))
            },
            contentAlignment = Alignment.Center
        ) { Text(stringResource(R.string.cancel_event), style = heavy(18f), color = colors.danger) }
    }
    if (state.confirmingCancel) PoruchConfirmSheet(
        title = stringResource(R.string.cancel_event),
        message = stringResource(R.string.cancel_event_confirm),
        confirmLabel = stringResource(R.string.cancel_event),
        dismissLabel = stringResource(R.string.keep),
        onConfirm = { onIntent(DetailIntent.CancelEvent) },
        onDismiss = { onIntent(DetailIntent.ConfirmCancel(false)) },
        tone = colors.danger
    )
}

/** Підпис панелі організатора: скільки вільних, черга, кінець чи скасування. */
@Composable
internal fun orgBarTitle(state: DetailState): String {
    val room = state.screen.room
    return when {
        state.screen.cancelled -> stringResource(R.string.cancelled)
        state.screen.ended -> stringResource(R.string.event_ended)
        room == null -> ""
        room.seatsLeft > 0 -> stringResource(R.string.seats, room.seatsLeft)
        state.screen.queue > 0 -> stringResource(R.string.detail_seats_queue_next).replaceFirstChar { it.uppercase() } + " · " + state.screen.queue
        else -> stringResource(R.string.full)
    }
}

/** Головна дія організатора: поширити, після кінця — повторити, скасовану — неактивна. */
@Composable
internal fun OrgAction(state: DetailState, onIntent: (DetailIntent) -> Unit, modifier: Modifier = Modifier) = when {
    state.screen.cancelled -> TicketButton(stringResource(R.string.cancelled_short), {}, modifier, enabled = false)
    state.screen.ended -> if (state.screen.canRepeat) TicketButton(stringResource(R.string.repeat_event), { onIntent(DetailIntent.Repeat) }, modifier, icon = PoruchIcons.plus)
        else Unit
    else -> PrimaryAction(state, onIntent, modifier)
}

@androidx.compose.ui.tooling.preview.Preview(widthDp = 390, heightDp = 1700)
@Composable
private fun OrgDetailGatheringPreview() = PoruchTheme(dark = true) {
    val room = Gathering("me", "Марта", capacity = 8, attendeeCount = 4, joined = false, approvalRequired = true, outside = 1)
    val event = Event(
        id = "preview", title = "Настолки в пʼятницю", description = "", category = EventCategory.GAMES,
        city = "Київ", address = "Ярославів Вал, 14", startsAt = "2030-12-19T17:00:00Z", endsAt = "2030-12-19T20:00:00Z",
        timeZone = "Europe/Kyiv", status = app.poruch.domain.EventStatus.PUBLISHED, latitude = 50.44, longitude = 30.52, gathering = room
    )
    val state = DetailState(
        screen = app.poruch.shared.DetailScreenState(
            event = event, organizer = true, loading = false,
            attendees = listOf(Attendee("a", "Оля", null), Attendee("b", "Марко", null), Attendee("c", "Іра", null)),
            requests = listOf(Attendee("r1", "Даша", null), Attendee("r2", "Богдан", null)),
            questions = listOf(app.poruch.domain.QuestionThread("q", "Софія", null, "А можна прийти з другом?", "2030-12-18T15:20:00Z", false, 1)),
            chatUnread = app.poruch.domain.ChatUnread("preview", "Настолки", 3, "m", "Оля", "Беру «Сквадро», хто зі мною?", "2030-12-18T15:20:00Z")
        ),
        detailed = true
    )
    Column(Modifier.background(Poruch.colors.canvas).padding(Spacing.page), verticalArrangement = Arrangement.spacedBy(Spacing.section)) {
        OrgPeople(state, room) {}
        OrgRequests(state, {}, { 0f })
        OrgQuestions(state) {}
        OrgChat(state) {}
        OrgFacts(event, room)
        OrgManage(state) {}
    }
}
