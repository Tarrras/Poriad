package app.poruch.android.feature.mine

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.ui.*
import app.poruch.domain.Countdown
import app.poruch.domain.Event
import app.poruch.domain.Gathering
import app.poruch.domain.JoinRequest
import androidx.compose.runtime.State

// Превʼю Mine: тонова панель «Найближча» з великим квитком, рядки-квитки «Далі», картки «Минулі».

/** Тонова панель «Найближча»: заголовок і відлік, під ними великий квиток і дії. */
@Composable
internal fun MinePanel(tone: PanelTone, countdown: State<Countdown?>, content: @Composable ColumnScope.() -> Unit) {
    val colors = panelColors(tone)
    val reduced = Poruch.reducedMotion
    Column(
        Modifier
            .fillMaxWidth()
            .bleed(4.dp)
            .panel(colors)
            // Запит зникає чи змінюється — панель доїжджає до нової висоти, а не стрибає.
            .then(if (reduced) Modifier else Modifier.animateContentSize(spring(0.8f, Spring.StiffnessMediumLow)))
            .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 18.dp)
    ) {
        Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.section_nearest), Modifier.weight(1f).semantics { heading() },
                style = heavy(28f), color = colors.text
            )
            Ticking(countdown) { c -> c?.let { CountdownChip(it, big = true) } }
        }
        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}

/** Великий квиток панелі: кремове обличчя, внизу корінець фарби з часом і днем. TalkBack читає [label] одним реченням. */
@Composable
internal fun PanelTicket(
    event: Event, suffix: String?, label: () -> String, onClick: () -> Unit, titleSize: Float = 38f,
    onLongClick: (() -> Unit)? = null, extra: @Composable ColumnScope.() -> Unit = {}
) {
    val words = dateWords()
    val time = remember(event, words) { stubParts(event, words).first }
    val day = remember(event, words) { panelDay(event, words) }
    val print = ticketPrint(event)
    val tag = listOfNotNull(stringResource(categoryLabel(event.category)), suffix).joinToString(" · ")
    LiveTicket(
        ticketStub(event),
        stub = {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                val big = PoruchType.numeral.copy(color = print, fontSize = 58.sp, lineHeight = 52.sp)
                BasicText(time, Modifier.weight(1f), style = big, maxLines = 1, autoSize = TextAutoSize.StepBased(29.sp, 58.sp))
                BasicText(day, style = stubWord(14f, print).copy(textAlign = TextAlign.End), maxLines = 2)
            }
        },
        Modifier
            .fillMaxWidth()
            .ticketSemantics(label, onClick, longClick = onLongClick)
            .pressable(role = null, shape = RoundedCornerShape(22.dp), onLongClick = onLongClick, onClick = onClick),
        vertical = true, stubLength = 96.dp, radius = 22.dp, notch = 11.dp
    ) {
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 20.dp)) {
            GenreTag(tag, genrePaint(event.category), genrePrint(event.category), size = 12f)
            Text(
                event.displayTitle, Modifier.padding(top = 10.dp),
                style = heavy(titleSize, titleSize * 0.95f, -titleSize * 0.02f), color = Paper.print
            )
            event.placeLabel.takeIf { it.isNotBlank() }?.let {
                Text(it, Modifier.padding(top = 6.dp), style = PoruchType.descriptor.copy(fontSize = 14.sp), color = Paper.printSoft)
            }
            extra()
        }
    }
}

/** «Сьогодні» над «16 грудня» праворуч на корінці; що вже йде чи минуло — як [stubParts]. */
private fun panelDay(event: Event, words: DateWords): String {
    val word = stubDayLong(event, words)
    val date = stubDate(event) ?: return word
    val shown = if (word.equals(date, ignoreCase = true) || word.any(Char::isDigit)) word else "$word\n$date"
    return shown.uppercase()
}

/** Дія на тоновій панелі: кремова суцільна або обведена кремом. */
@Composable
internal fun PanelButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, filled: Boolean = true, height: Dp = 52.dp,
    enabled: Boolean = true, description: String? = null
) {
    val shape = RoundedCornerShape(if (height > 46.dp) 14.dp else 12.dp)
    val ink = if (filled) Paper.print else Paper.face
    val style = heavy(if (height > 46.dp) 18f else 17f).copy(color = ink, textAlign = TextAlign.Center)
    Box(
        modifier
            .heightIn(min = height)
            .then(if (filled) Modifier.background(Paper.face, shape) else Modifier.border(2.dp, Paper.face.copy(alpha = 0.6f), shape))
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .pressable(enabled = enabled, shape = shape, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicText(text, style = style, maxLines = 1, autoSize = TextAutoSize.StepBased(style.fontSize * 0.8f, style.fontSize))
    }
}

/** Дві дії поруч; від 1,3 шрифту — стовпцем, щоб назви не різались. */
@Composable
internal fun PanelActions(content: @Composable (Modifier) -> Unit) {
    if (LocalDensity.current.fontScale > STACK_FONT_SCALE) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        content(Modifier.fillMaxWidth())
    } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { content(Modifier.weight(1f)) }
}

/** Місця з чергою на папері квитка організатора й «6 з 8 місць», повно — на чорнилі. */
@Composable
internal fun PanelSeats(room: Gathering, event: Event, queue: Int) {
    val layout = app.poruch.domain.SeatLayout.of(room.attendeeCount, room.outside, room.capacity, queue) ?: return
    SeatDots(
        layout, genrePaint(event.category), Modifier.padding(top = 16.dp), free = Paper.printSoft, ring = Paper.print,
        track = Paper.print.copy(alpha = 0.15f)
    )
    val taken = room.attendeeCount
    val capacity = room.capacity
    val full = room.isFull
    Text(
        when {
            !full -> stringResource(R.string.detail_seats_line, taken, capacity)
            queue > 0 -> stringResource(R.string.mine_seats_queue, taken, capacity, queue)
            else -> stringResource(R.string.mine_seats_full, taken, capacity)
        },
        Modifier
            .padding(top = 12.dp)
            .offset(x = (-9).dp)
            .background(if (full) Paper.print else Color.Transparent, RoundedCornerShape(8.dp))
            .padding(start = 9.dp, end = 9.dp, top = 5.dp, bottom = 4.dp)
            .decorative(),
        style = heavy(19f), color = if (full) Paper.face else Paper.print
    )
}

/** Запит усередині синьої панелі: аватар, «Оля хоче піти», «Відхилити» / «Прийняти». */
@Composable
internal fun PanelRequest(request: JoinRequest, accept: String, enabled: Boolean, onDecline: () -> Unit, onAccept: () -> Unit) {
    val name = request.name.ifBlank { stringResource(R.string.chat_member) }
    val decline = stringResource(R.string.decline_request_a11y, name)
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .background(Paper.print.copy(alpha = 0.28f), Radius.lg)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(name, request.avatarUrl, 42.dp)
            Text(
                stringResource(R.string.mine_wants, name), Modifier.weight(1f),
                style = PoruchType.descriptor.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = Paper.face
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .background(Paper.face.copy(alpha = 0.16f), shape)
                    .semantics { contentDescription = decline }
                    .pressable(enabled = enabled, shape = shape, onClick = onDecline),
                contentAlignment = Alignment.Center
            ) { Text(stringResource(R.string.decline), style = heavy(17f), color = Paper.face, maxLines = 1) }
            PanelButton(accept, onAccept, Modifier.weight(1.4f), height = 44.dp, enabled = enabled)
        }
    }
}

/** «Повернути» — зліва: справа стоїть «Прийняти» наступного запиту, і запізнілий дотик приймав чужу людину. */
@Composable
internal fun PanelDeclined(request: JoinRequest, onUndo: () -> Unit) {
    val name = request.name.ifBlank { stringResource(R.string.chat_member) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(Paper.print.copy(alpha = 0.28f), Radius.lg)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.undo),
            Modifier.heightIn(min = 48.dp).pressable(onClick = onUndo).wrapContentHeight(Alignment.CenterVertically),
            style = heavy(17f), color = Paper.face
        )
        Text(
            stringResource(R.string.request_declined, name), Modifier.weight(1f).alpha(0.85f),
            style = PoruchType.descriptor.copy(fontSize = 15.sp), color = Paper.face, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

/** Рядок «Далі»: квиток-корінець з часом, назва й підпис. */
@Composable
internal fun MineRow(
    event: Event, label: String, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, saved: Boolean = false,
    onSave: (() -> Unit)? = null, note: @Composable ColumnScope.() -> Unit
) {
    val words = dateWords()
    val (time, day) = remember(event, words) { stubParts(event, words, medium = true) }
    LiveTicket(
        ticketStub(event),
        stub = { StubClock(time, day, ticketPrint(event), timeSize = 28f, daySize = 10f) },
        Modifier
            .fillMaxWidth()
            .heightIn(min = 92.dp)
            .ticketSemantics(label, onClick, saved, onSave, longClick = onLongClick)
            .pressable(role = null, shape = RoundedCornerShape(16.dp), onLongClick = onLongClick, onClick = onClick),
        stubLength = 76.dp, radius = Corner.ticket, face = Poruch.colors.surface
    ) {
        Column(
            Modifier
                .align(Alignment.CenterStart)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text(event.displayTitle, style = heavy(20f), color = Poruch.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            note()
        }
    }
}

/** Скільки місць зайнято: смужка фарби й «7 з 12». */
@Composable
internal fun TakenBar(room: Gathering, event: Event) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        SeatMeter(
            room.attendeeCount.toFloat() / room.capacity, genrePaint(event.category), Poruch.colors.hairline, seen = true,
            Modifier.weight(1f)
        )
        Text(stringResource(R.string.mine_taken, room.attendeeCount, room.capacity), style = heavy(15f), color = Poruch.colors.ink, maxLines = 1)
    }
}

/** «Минулі»: корінець-штамп під нахилом, назва, підпис і одна дія. */
@Composable
internal fun PastCard(event: Event, note: String, score: String?, action: Pair<String, () -> Unit>?, onClick: () -> Unit) {
    val colors = Poruch.colors
    val card = Radius.lg
    // Дату квиток уже називає: до речення — лише оцінка.
    val label = ticketA11yLabel(event, score)
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.surface, card)
            .border(1.dp, colors.hairline, card)
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier
                .weight(1f)
                .ticketSemantics(label, onClick)
                .pressable(role = null, pressedScale = 1f, onClick = onClick),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(58.dp)
                    .rotate(-6f)
                    .background(ticketStub(event), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) { Box(Modifier.size(16.dp).background(colors.surface, CircleShape)) }
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(event.displayTitle, style = heavy(19f, 20f), color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(note, style = PoruchType.descriptor.copy(fontSize = 13.sp), color = colors.inkSecondary)
            }
        }
        action?.let { (text, run) ->
            val shape = RoundedCornerShape(12.dp)
            Text(
                text,
                Modifier
                    .heightIn(min = 44.dp)
                    .background(colors.canvas, shape)
                    .border(1.dp, colors.hairline, shape)
                    .pressable(shape = shape, onClick = run)
                    .padding(horizontal = 14.dp)
                    .wrapContentHeight(Alignment.CenterVertically),
                style = heavy(16f), color = colors.ink, maxLines = 1
            )
        }
    }
}

/** Заголовок розділу: «Далі», «Минулі». */
@Composable
internal fun MineHeading(text: String) = Text(
    text, Modifier.padding(top = Spacing.sm).semantics { heading() }, style = heavy(26f), color = Poruch.colors.ink
)

// 1.3 — найбільший системний шрифт без «екстра».
internal const val STACK_FONT_SCALE = 1.3f
