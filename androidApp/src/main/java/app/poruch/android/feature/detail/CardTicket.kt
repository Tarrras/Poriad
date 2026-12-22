package app.poruch.android.feature.detail

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.feature.home.capped
import app.poruch.android.ui.*
import app.poruch.domain.Event
import kotlinx.coroutines.delay

/** Квиток картки події: афіша, назва й корінець з часом. Висота стала: що коротша назва, то більше місця афіші. */
@Composable
internal fun CardTicket(event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit, modifier: Modifier = Modifier) {
    val paint = ticketStub(event)
    val print = ticketPrint(event)
    val play = state.stampPending && state.screen.action in STAMPED
    LaunchedEffect(state.screen.action) { if (play) onIntent(DetailIntent.StampShown) }
    val reduced = Poruch.reducedMotion
    val thud = remember { Animatable(0f) }
    LaunchedEffect(state.screen.action) {
        if (!play || reduced) return@LaunchedEffect
        delay(GOING_STAMP_MS - 30L)
        thud.animateTo(0f, keyframes { durationMillis = 340; 1f at 120 })
    }
    LiveTicket(
        paint,
        stub = { CardStub(event, state, print, onIntent) },
        modifier = modifier.fillMaxWidth().graphicsLayer {
            translationY = 4.dp.toPx() * thud.value
            scaleX = 1f - 0.008f * thud.value; scaleY = scaleX
        },
        vertical = true, stubLength = STUB, radius = 26.dp, notch = 11.dp
    ) {
        Layout({
            CardPoster(event, state, paint, print, play)
            CardFace(event, state)
        }) { (poster, face), constraints ->
            val width = constraints.maxWidth
            val text = face.measure(Constraints.fixedWidth(width))
            val art = poster.measure(
                Constraints.fixed(width, maxOf((TICKET - STUB).roundToPx() - text.height, POSTER.roundToPx()))
            )
            layout(width, art.height + text.height) { art.place(0, 0); text.place(0, art.height) }
        }
    }
}

@Composable
private fun CardPoster(event: Event, state: DetailState, paint: Color, print: Color, play: Boolean) = Box {
    val media = event.media
    Box(Modifier.fillMaxSize().clipToBounds().then(if (event.isCalledOff) Modifier.greyed() else Modifier)) {
        if (media.isEmpty()) EventArt(event, Modifier.fillMaxSize(), glyph = 170.dp, glyphDrop = 24.dp, focus = POSTER_FOCUS)
        else {
            val pager = rememberPagerState { media.size }
            var onScreen by remember { mutableStateOf(false) }
            MediaCarousel(media, pager, Modifier.fillMaxSize().onVisibilityChanged(minFractionVisible = 0.2f) { onScreen = it }, onScreen)
            if (media.size > 1) PagerDots(pager, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
        }
    }
    val genre = stringResource(categoryLabel(event.category))
    if (genre.isNotBlank()) GenreTag(
        genre, paint, print,
        Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 12.dp)
            .border(2.dp, Paper.face, RoundedCornerShape(8.dp)).padding(2.dp)
    )
    heroStamp(state)?.let { (text, color) ->
        PaperStamp(
            text, key = state.screen.action, play = play, color = color, fill = Paper.face,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 18.dp)
        )
    }
}

@Composable
private fun CardFace(event: Event, state: DetailState) {
    Column(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        state.screen.inviter?.let { InviterLine(it) }
        val title = event.displayTitle
        val size = if (title.length > LONG_TITLE) 36f else 44f
        Text(
            title, color = Paper.print, modifier = Modifier.semantics { heading() },
            style = PoruchType.brandDisplay.copy(
                fontSize = capped(size, 1.6f).sp, lineHeight = capped(size * 0.95f, 1.6f).sp, letterSpacing = (-0.8).sp
            )
        )
        (hostLine(event) ?: event.placeName?.takeIf { it.isNotBlank() })?.let {
            Text(it, color = Paper.note, style = TextStyle(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold))
        }
    }
}

/** Час, день і третій рядок: скільки ще дат чи до котрої. Тап — усі дати, а коли дата одна — свій календар. */
@Composable
private fun CardStub(event: Event, state: DetailState, print: Color, onIntent: (DetailIntent) -> Unit) {
    val words = dateWords()
    val several = state.screen.sessions.size > 1
    val time = remember(event, words) { stubParts(event, words, medium = true).first }
    val day = remember(event, words) { cardDay(event, words) }
    val more = if (several) state.screen.series?.let { seriesNote(it, words) } else cardUntil(event)?.let { stringResource(R.string.card_until, it) }
    var seen by remember { mutableStateOf(false) }
    val countdown = rememberCountdown(event, visible = seen && day.today)
    val res = LocalResources.current
    val struck = if (event.isCalledOff) TextDecoration.LineThrough else null
    Row(
        Modifier.fillMaxSize().onVisibilityChanged(minFractionVisible = 0f) { seen = it }
            .clickable(
                enabled = several || !event.isCancelled, role = Role.Button,
                onClickLabel = stringResource(if (several) R.string.sessions_title else R.string.calendar_short)
            ) { onIntent(if (several) DetailIntent.ShowSheet(CardSheet.DATES) else DetailIntent.AddToCalendar) }
            .clearAndSetSemantics {
                val until = countdown.value?.takeIf { day.today }?.let { countdownText(res, it) }
                contentDescription = listOfNotNull(time, day.day, day.date, until, more).filter { it.isNotBlank() }.joinToString(", ")
            }
            .padding(start = 20.dp, end = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        val big = PoruchType.numeral.copy(color = print, fontSize = capped(72f, 1.4f).sp, lineHeight = capped(72f, 1.4f).sp, textDecoration = struck)
        BasicText(time, Modifier.weight(1f), style = big, maxLines = 1, autoSize = TextAutoSize.StepBased(big.fontSize * 0.5f, big.fontSize))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val line = heavy(capped(19f, 1.4f), capped(21f, 1.4f))
            Text(day.day, style = line, color = print, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Ticking(countdown) { left ->
                (left?.takeIf { day.today }?.let { countdownText(it) } ?: day.date)?.let { Text(it, style = line, color = print, maxLines = 1) }
            }
            more?.let {
                Text(
                    it, color = print, maxLines = 1,
                    style = TextStyle(fontSize = capped(15f, 1.4f).sp, lineHeight = capped(18f, 1.4f).sp, fontWeight = FontWeight.SemiBold)
                )
            }
        }
        if (several) Icon(PoruchIcons.chevronDown, null, Modifier.size(22.dp), tint = print)
        else if (!event.isCancelled) Icon(PoruchIcons.calendarAdd, null, Modifier.size(26.dp), tint = print)
    }
}

/** Скасована подія: афіша сіра. Не `RenderEffect`: він лише з API 31. */
private fun Modifier.greyed(): Modifier = drawWithCache {
    val grey = Paint().apply { colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
    onDrawWithContent {
        drawIntoCanvas { canvas ->
            canvas.saveLayer(Rect(Offset.Zero, size), grey)
            drawContent()
            canvas.restore()
        }
    }
}

private val TICKET = 376.dp
private val STUB = 104.dp
private val POSTER = 120.dp
private const val LONG_TITLE = 26
/** Обличчя на вертикальному постері — у верхній третині, а не посередині. */
private val POSTER_FOCUS = BiasAlignment(0f, -0.4f)
