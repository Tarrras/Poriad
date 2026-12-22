package app.poruch.android.feature.collection

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.feature.home.capped
import app.poruch.android.ui.*
import app.poruch.domain.DigestPeriod
import app.poruch.domain.DigestReason
import app.poruch.domain.DigestWords
import app.poruch.domain.Event
import app.poruch.shared.CollectionTicket
import app.poruch.shared.GenreShare

// Квитки «Підбірки» (.impeccable/mocks/live-app/Digest) і вхід у неї з «Афіші»: корінець, папір і язичок «Хочу».

/**
 * Квиток з відривним язичком: відірвав «Хочу» — подія збережена, на квитку штамп «Хочу!»; тап по штампу повертає.
 * [lead] — головна подія набору: більший, кремовий, язичок фарбою жанру й рядок [reason].
 */
@Composable
internal fun WantTicket(
    event: Event, time: String, day: String, saved: Boolean, onSave: () -> Unit, modifier: Modifier = Modifier,
    lead: Boolean = false, reason: String? = null, onOpen: () -> Unit
) {
    val colors = Poruch.colors
    val paint = ticketStub(event)
    val print = ticketPrint(event)
    val face = if (lead) Paper.face else colors.surface
    val ink = if (lead) Paper.print else colors.ink
    val soft = if (lead) Paper.printSoft else colors.inkSecondary
    val reduced = Poruch.reducedMotion
    // Удар штампа — лише від власного дотику, а не на кожну появу збереженого рядка.
    var hits by remember(event.id) { mutableIntStateOf(0) }
    val off by animateFloatAsState(if (saved) 1f else 0f, if (reduced) snap() else tween(500, easing = Motion.ease), label = "want")
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
    val label = a11yWith(ticketA11yLabel(event, at = "$time $day".trim()), reason)
    val save = { if (!saved) hits++; onSave() }
    Box(modifier) {
        // Висота за змістом, не менша за мінімум: язичок і квиток тягнуться до неї.
        Row(
            Modifier.fillMaxWidth().heightIn(min = ((if (lead) 152 else 96) * scale).dp).height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            LiveTicket(
                paint, stub = { StubClock(time, day, print, timeSize = if (lead) 44f else 32f, daySize = if (lead) 12f else 11f) },
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .ticketSemantics({ label }, onOpen)
                    .pressable(role = null, shape = RoundedCornerShape(Corner.ticket), onClick = onOpen),
                stubLength = if (lead) 96.dp else 76.dp, face = face
            ) {
                Column(
                    Modifier.align(Alignment.CenterStart).padding(horizontal = if (lead) 16.dp else 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(if (lead) 7.dp else 5.dp)
                ) {
                    Text(
                        event.cardTitle, style = if (lead) heavy(24f, 24.5f, -0.24f) else heavy(19f, 19.8f), color = ink,
                        maxLines = if (lead) 3 else 2, overflow = TextOverflow.Ellipsis
                    )
                    Text(placeAndSource(event), style = PoruchType.descriptor, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    reason?.let { Text(it.uppercase(), style = stubWord(13f, soft), maxLines = 2) }
                }
            }
            WantTab(
                saved, off, if (lead) paint else colors.surfaceMuted, if (lead) print else colors.ink, if (lead) 52.dp else 46.dp, save
            )
        }
        if (saved) {
            val unsave = stringResource(R.string.unsave)
            PaperStamp(
                stringResource(R.string.post_stamp), key = hits, play = hits > 0, color = Paper.hot,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp)
                    .clearAndSetSemantics { contentDescription = unsave; role = Role.Button; onClick { onSave(); true } }
                    .pressable(role = null, pressedScale = 0.94f, onClick = onSave)
            )
        }
    }
}

/** Язичок «Хочу» праворуч від квитка: відлітає, коли [off] доходить до 1, і тоді вже не натискається. */
@Composable
private fun WantTab(saved: Boolean, off: Float, paint: Color, print: Color, width: Dp, onSave: () -> Unit) {
    val saveLabel = stringResource(R.string.save)
    val tab = stringResource(R.string.post_tab).uppercase()
    Box(
        Modifier
            .width(width)
            .fillMaxHeight()
            .graphicsLayer {
                translationX = 22.dp.toPx() * off
                translationY = 14.dp.toPx() * off
                rotationZ = 16f * off
                alpha = 1f - off
            }
            .background(paint, RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp, topStart = 4.dp, bottomStart = 4.dp))
            .then(
                if (saved) Modifier.clearAndSetSemantics { }
                else Modifier
                    .clearAndSetSemantics { contentDescription = saveLabel; role = Role.Button; onClick { onSave(); true } }
                    .pressable(role = null, pressedScale = 1f, onClick = onSave)
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(tab, Modifier.graphicsLayer { rotationZ = -90f }, style = stubWord(13f, print), maxLines = 1, softWrap = false)
    }
}

/** Смуга жанрів набору: частка кожного — його число. */
@Composable
internal fun MixBar(mix: List<GenreShare>, height: Dp, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(height).decorative(), horizontalArrangement = Arrangement.spacedBy(if (height > 6.dp) 3.dp else 2.dp)) {
        mix.forEach { share ->
            Box(Modifier.weight(share.count.toFloat()).fillMaxHeight().background(genrePaint(share.category), RoundedCornerShape(height / 2)))
        }
    }
}

/** Причини головної події рядком: «від «Вирій» · один вечір у місті». */
@Composable
internal fun reasonsLine(reasons: List<DigestReason>, followName: String?): String? = reasons.map {
    when (it) {
        DigestReason.FOLLOWED -> stringResource(R.string.digest_reason_followed, followName.orEmpty())
        DigestReason.COMPANY -> stringResource(R.string.digest_reason_company)
        DigestReason.NEAR -> stringResource(R.string.digest_reason_near)
        DigestReason.ONE_NIGHT -> stringResource(R.string.digest_reason_one_night)
        DigestReason.FOR_YOU -> stringResource(R.string.digest_reason_for_you)
    }
}.takeIf { it.isNotEmpty() }?.joinToString(" · ")

@Composable
internal fun periodWords(words: DigestWords, untilDay: Int): String = LocalResources.current.periodWords(words, untilDay)

/**
 * Вхід у «Підбірку» вгорі «Афіші»: по квитку на набір, найближчий ([CollectionTicket.first]) кремовий. Читається тим
 * самим реченням, що й пуш і шапка екрана: «16 / для вас / на вихідних». Самотній квиток — на всю ширину; [stacked] —
 * великий шрифт, один під одним.
 */
@Composable
internal fun CollectionEntries(
    tickets: List<CollectionTicket>, stacked: Boolean, modifier: Modifier = Modifier, onOpen: (DigestPeriod) -> Unit
) {
    if (stacked) Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tickets.forEach { ticket -> EntryTicket(ticket, Modifier.fillMaxWidth()) { onOpen(ticket.period) } }
    } else Row(modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        tickets.forEach { ticket -> EntryTicket(ticket, Modifier.weight(1f).fillMaxHeight()) { onOpen(ticket.period) } }
    }
}

@Composable
private fun EntryTicket(ticket: CollectionTicket, modifier: Modifier, onClick: () -> Unit) {
    val colors = Poruch.colors
    val category = ticket.mix.first().category
    val print = genrePrint(category)
    val ink = if (ticket.first) Paper.print else colors.ink
    val what = if (ticket.personal) stringResource(R.string.collection_for_you) else pluralStringResource(R.plurals.collection_events, ticket.count)
    val period = periodWords(ticket.period.words, ticket.period.untilDay)
    val label = "${ticket.count} $what $period, ${collectionRange(ticket.from, ticket.to)}"
    LiveTicket(
        genrePaint(category),
        stub = {
            val big = PoruchType.numeral.copy(color = print, fontSize = capped(38f, 1.5f).sp, lineHeight = capped(38f, 1.5f).sp)
            BasicText(
                groupedNumber(ticket.count), Modifier.padding(horizontal = 6.dp), style = big, maxLines = 1,
                autoSize = TextAutoSize.StepBased(big.fontSize * 0.5f, big.fontSize)
            )
        },
        modifier
            .clearAndSetSemantics { contentDescription = label; role = Role.Button; onClick { onClick(); true } }
            .pressable(role = null, shape = RoundedCornerShape(Corner.ticket), onClick = onClick),
        stubLength = 60.dp, notch = 8.dp, face = if (ticket.first) Paper.face else colors.surface
    ) {
        Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 12.dp, vertical = 14.dp)) {
            Text("$what\n$period", style = heavy(19f, 19.4f, -0.19f), color = ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
            MixBar(ticket.mix, 5.dp, Modifier.padding(top = 10.dp))
        }
    }
}
