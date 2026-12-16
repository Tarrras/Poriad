package app.poruch.android.feature.chat

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import app.poruch.android.feature.detail.LiveFace
import app.poruch.domain.Event
import java.time.Duration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.poruch.android.R
import app.poruch.android.feature.detail.rememberImagePicker
import app.poruch.android.ui.*
import app.poruch.android.platform.copyText
import app.poruch.domain.ChatRules
import app.poruch.domain.ChatMessage
import app.poruch.domain.ReportReason
import app.poruch.domain.TitleRules
import app.poruch.domain.EventRules
import app.poruch.shared.PaymentStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ChatScreen(state: ChatState, onIntent: (ChatIntent) -> Unit) {
    val colors = Poruch.colors
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding().imePadding()) {
        Header(state, onIntent)
        var declining by remember { mutableStateOf(false) }
        if (state.showsPaymentBar) PaymentRequestBar(
            state.paymentStatus!!, state.organizer, personName(state), state.price, enabled = !state.mutating,
            onConfirm = { onIntent(ChatIntent.ConfirmPayment) }, onDecline = { declining = true }
        )
        if (declining) PoruchConfirmSheet(
            title = stringResource(R.string.decline_confirm_title),
            message = stringResource(R.string.decline_confirm_body_pay, personName(state)),
            confirmLabel = stringResource(R.string.decline),
            dismissLabel = stringResource(R.string.cancel),
            onConfirm = { declining = false; onIntent(ChatIntent.DeclineRequest) },
            onDismiss = { declining = false },
            tone = colors.danger
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !state.available -> EmptyState(
                    PoruchIcons.clock, stringResource(R.string.chat_unavailable_title), stringResource(R.string.chat_unavailable_hint)
                )
                state.offline && state.messages.isEmpty() -> OfflineState(stringResource(R.string.offline_chat_hint))
                state.loading && state.messages.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    PoruchLoader()
                }
                else -> Feed(state, onIntent)
            }
        }
        if (state.readOnly) ClosedNote() else Composer(state, onIntent)
    }
    state.selected?.let { message -> MessageActions(state, message, onIntent) }
    state.viewing?.let { path -> state.proofs[path]?.let { ProofViewer(it) { onIntent(ChatIntent.ViewProof(null)) } } }
    state.deleting?.let { message ->
        PoruchConfirmSheet(
            title = stringResource(R.string.chat_delete_title),
            message = stringResource(R.string.chat_delete_body),
            confirmLabel = stringResource(R.string.chat_delete_confirm),
            dismissLabel = stringResource(R.string.chat_delete_keep),
            onConfirm = { onIntent(ChatIntent.Delete(message.id)) },
            onDismiss = { onIntent(ChatIntent.ConfirmDelete(null)) },
            tone = colors.danger
        )
    }
    state.reporting?.let { message -> ReportMessageSheet(message, onIntent) }
    state.person?.let { person ->
        PersonSheet(
            person, isMe = person.userId == state.userId,
            onDismiss = { onIntent(ChatIntent.ClosePerson) },
            onBlock = { onIntent(ChatIntent.Block(person.userId)) },
            follow = FollowAction(person.userId in state.followedOrganizers) {
                onIntent(ChatIntent.ToggleFollowPerson(person.userId, person.profile?.name.orEmpty()))
            }
        )
    }
    state.blocking?.let { message ->
        PoruchConfirmSheet(
            title = stringResource(R.string.block_user_title),
            message = stringResource(R.string.block_user_body),
            confirmLabel = stringResource(R.string.block_confirm),
            dismissLabel = stringResource(R.string.close),
            onConfirm = { onIntent(ChatIntent.Block(message.authorId)) },
            onDismiss = { onIntent(ChatIntent.ConfirmBlock(null)) },
            tone = colors.danger
        )
    }
}

@Composable
private fun Header(state: ChatState, onIntent: (ChatIntent) -> Unit) {
    val colors = Poruch.colors
    val eventTitle = state.title.takeIf { it.isNotBlank() }?.let(TitleRules::display) ?: stringResource(R.string.chat_title)
    // Організатор у розмові бачить, хто питає; гість — назву події й хто організатор.
    val asking = state.thread != null && state.organizer
    val title = if (asking) stringResource(
        if (state.paymentStatus == null && state.personHasWritten) R.string.question_from else R.string.thread_with, personName(state)
    ) else eventTitle
    val subtitle = when {
        asking -> eventTitle
        state.thread != null -> state.organizerProfile?.let { p ->
            listOfNotNull(
                p.name, memberSince(p.memberSince)?.let { stringResource(R.string.profile_member_since, it) },
                p.organized.takeIf { it > 0 }?.let { "$it " + pluralStringResource(R.plurals.profile_organized, it) }
            ).joinToString(" · ")
        } ?: stringResource(R.string.question_subtitle)
        state.members > 0 -> stringResource(R.string.chat_subtitle, pluralStringResource(R.plurals.chat_members, state.members, state.members))
        else -> stringResource(R.string.chat_subtitle_plain)
    }
    val line = colors.hairline
    Row(
        Modifier.fillMaxWidth().drawBehind {
            val dot = 3.dp.toPx()
            drawLine(
                line, Offset(Spacing.page.toPx(), size.height - dot / 2), Offset(size.width - Spacing.page.toPx(), size.height - dot / 2), dot,
                cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, dot * 2))
            )
        }.padding(start = Spacing.page, end = Spacing.page, top = Spacing.sm, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(colors.surface).pressable(shape = CircleShape) { onIntent(ChatIntent.Back) },
            contentAlignment = Alignment.Center
        ) { Icon(PoruchIcons.arrowLeft, stringResource(R.string.back), Modifier.size(20.dp), tint = colors.ink) }
        Column(Modifier.weight(1f)) {
            Text(title, style = heavy(21f, 22f), color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                subtitle, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = colors.inkSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp)
            )
        }
        state.event?.let { event -> EventStub(event, eventTitle) { onIntent(ChatIntent.OpenEvent) } }
    }
}

/** Корінець події в шапці: день папером, година фарбою жанру; тап — до деталей. */
@Composable
private fun EventStub(event: Event, title: String, onClick: () -> Unit) {
    val (day, hour) = remember(event.startsAt, event.timeZone) { chatStub(event) } ?: return
    val label = "$title, ${fullWhen(event)}"
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.size(58.dp, 54.dp).clip(shape).background(Paper.face).pressable(shape = shape, onClick = onClick)
            .clearAndSetSemantics { contentDescription = label; role = Role.Button },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(day.uppercase(), style = heavy(11f, 11f, 0.9f), color = Paper.print, modifier = Modifier.padding(top = 5.dp, bottom = 3.dp))
        Box(
            Modifier.fillMaxSize().background(genrePaint(event.category)).drawBehind {
                val dot = 2.dp.toPx()
                drawLine(
                    Paper.face, Offset(0f, dot / 2), Offset(size.width, dot / 2), dot,
                    cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, dot * 2))
                )
            },
            contentAlignment = Alignment.Center
        ) { Text(hour, style = heavy(19f, 19f).copy(fontFeatureSettings = "tnum"), color = genrePrint(event.category)) }
    }
}

@Composable
private fun personName(state: ChatState) = state.askerName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.chat_member)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaymentRequestBar(
    status: PaymentStatus, organizer: Boolean, person: String, price: Int?, enabled: Boolean, onConfirm: () -> Unit, onDecline: () -> Unit
) {
    val colors = Poruch.colors
    val awaiting = status != PaymentStatus.PAID && status != PaymentStatus.CANCELLED
    Column(
        Modifier.fillMaxWidth().background(if (awaiting) colors.accentContainer else colors.surfaceMuted)
            .padding(horizontal = Spacing.page, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Text(
                when (status) {
                    PaymentStatus.WAITING_FOR_DETAILS ->
                        if (organizer) stringResource(R.string.pay_thread_details_org, person) else stringResource(R.string.pay_thread_details_mine)
                    PaymentStatus.WAITING_FOR_PAYMENT ->
                        if (organizer) stringResource(R.string.pay_thread_waiting_org, person) else stringResource(R.string.pay_thread_waiting_mine)
                    PaymentStatus.PROOF_SENT ->
                        if (organizer) stringResource(R.string.pay_thread_proof_org, person) else stringResource(R.string.pay_thread_proof_mine)
                    PaymentStatus.PAID ->
                        if (organizer) stringResource(R.string.pay_thread_paid_org, person) else stringResource(R.string.pay_thread_paid_mine)
                    PaymentStatus.CANCELLED ->
                        stringResource(if (organizer) R.string.pay_thread_cancelled_org else R.string.pay_thread_cancelled_mine)
                },
                style = MaterialTheme.typography.bodyMedium, color = colors.ink, modifier = Modifier.weight(1f)
            )
            price?.let { Text(stringResource(R.string.price_value, EventRules.formatPrice(it)), style = MaterialTheme.typography.titleSmall, color = colors.ink) }
        }
        // FlowRow: з великим шрифтом кнопки переносяться, а не вилазять за край.
        if (organizer && awaiting) FlowRow(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            GhostButton(stringResource(R.string.decline), onDecline, tone = colors.inkSecondary)
            // Є скріншот — «Оплату отримано» стоїть під ним (lastProofId).
            if (status != PaymentStatus.PROOF_SENT) PrimaryButton(stringResource(R.string.approve_paid), onConfirm, enabled = enabled)
        }
    }
}

@Composable
private fun Feed(state: ChatState, onIntent: (ChatIntent) -> Unit) {
    val list = rememberLazyListState()
    val zone = remember { ZoneId.systemDefault() }
    val reduced = Poruch.reducedMotion
    // Перша порція (кеш чи завантаження) не виринає; нове — один раз, і після прокрутки вже ні.
    // "" — позначка, що першу порцію вже взято (порожній чат теж рахується).
    val settled = remember(state.eventId, state.thread) { HashSet<String>() }
    if ("" !in settled && !state.loading) { settled += ""; state.messages.mapTo(settled) { it.id } }
    // Список перевернутий: індекс 0 — найновіше внизу. Серія — той самий автор у межах 5 хв того ж дня.
    val rows = remember(state.messages) {
        val stamps = state.messages.map { parse(it.createdAt, zone) }
        fun joined(a: Int, b: Int): Boolean {
            val x = stamps[a]; val y = stamps[b]
            return x != null && y != null && x.toLocalDate() == y.toLocalDate() &&
                state.messages[a].authorId == state.messages[b].authorId && Duration.between(x, y).toMinutes() < GROUP_MINUTES
        }
        state.messages.indices.reversed().map { i ->
            val previous = if (i > 0) stamps[i - 1] else null
            val current = stamps[i]
            FeedRow(
                message = state.messages[i],
                day = if (previous == null || current == null || previous.toLocalDate() != current.toLocalDate()) current?.toLocalDate() else null,
                first = i == 0 || !joined(i - 1, i),
                last = i == state.messages.lastIndex || !joined(i, i + 1)
            )
        }
    }
    LaunchedEffect(state.messages.size) {
        if (list.firstVisibleItemIndex <= 1) list.animateScrollToItem(0)
    }
    val organizerId = state.event?.organizerId
    val paint = state.event?.let { genrePaint(it.category) } ?: Poruch.colors.surface
    val print = state.event?.let { genrePrint(it.category) } ?: Poruch.colors.ink
    LazyColumn(
        state = list, reverseLayout = true, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 16.dp)
    ) {
        items(rows.size, key = { rows[it].message.id }) { index ->
            val row = rows[index]
            val id = row.message.id
            val rise = remember(id) { Animatable(if (reduced || id in settled) 1f else 0f) }
            LaunchedEffect(id) {
                if (rise.value < 1f) rise.animateTo(1f, tween(500, easing = Motion.springy))
                settled += id
            }
            Column {
                row.day?.let { DayLabel(it) }
                Spacer(Modifier.height(if (row.first) 14.dp else 3.dp))
                val mine = state.isMine(row.message)
                Bubble(
                    row.message, row, mine, onIntent,
                    head = row.first && !mine && state.thread == null,
                    fromOrganizer = !mine && row.message.authorId == organizerId,
                    paint = paint, print = print,
                    modifier = Modifier.graphicsLayer {
                        val k = rise.value
                        alpha = k.coerceIn(0f, 1f); translationY = (1f - k) * 18.dp.toPx(); scaleX = 0.94f + 0.06f * k; scaleY = scaleX
                    },
                    proof = row.message.image?.let { state.proofs[it] }, missing = row.message.image?.let { it in state.missingProofs } == true,
                    payWarning = row.message.paymentDetails && !mine && !state.organizer,
                    decision = if (row.message.id == state.lastProofId) {
                        { ProofDecision(state.price, enabled = !state.mutating) { onIntent(ChatIntent.ConfirmPayment) } }
                    } else null
                )
            }
        }
        item(key = "rules") {
            Column {
                Note(
                    stringResource(
                        when {
                            state.thread == null -> R.string.chat_disclaimer
                            state.organizer -> R.string.questions_section_hint
                            else -> R.string.question_subtitle
                        }
                    )
                )
                // Закритий порожній чат не кличе «напишіть першим»: смужка внизу вже все каже.
                if (state.messages.isEmpty() && !state.readOnly) {
                    val (title, hint) = when {
                        state.thread == null -> R.string.chat_empty_title to R.string.chat_empty_hint
                        state.paymentStatus != null && state.organizer -> R.string.pay_empty_title_org to R.string.pay_empty_hint_org
                        state.paymentStatus != null -> R.string.pay_empty_title_mine to R.string.pay_empty_hint_mine
                        state.organizer -> R.string.question_empty_title_org to R.string.question_empty_hint_org
                        else -> R.string.question_empty_title to R.string.question_empty_hint
                    }
                    EmptyState(PoruchIcons.social, stringResource(title), stringResource(hint), Modifier.padding(top = Spacing.section))
                }
            }
        }
    }
}

private const val GROUP_MINUTES = 5

private class FeedRow(val message: ChatMessage, val day: LocalDate?, val first: Boolean, val last: Boolean)

/** Пояснення вгорі розмови: хто пише й хто бачить. */
@Composable
private fun Note(text: String) {
    val colors = Poruch.colors
    Text(
        text, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = colors.inkTertiary, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp)
            .background(colors.surface, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 10.dp)
    )
}

/** День перфорованою пігулкою: «Сьогодні», «Вчора» чи дата. */
@Composable
private fun DayLabel(day: LocalDate) {
    val colors = Poruch.colors
    val today = remember { LocalDate.now() }
    val label = when (day) {
        today -> stringResource(R.string.chat_today)
        today.minusDays(1) -> stringResource(R.string.chat_yesterday)
        else -> remember(day) { day.format(dayFormat) }
    }
    val line = colors.hairline
    val dotted = Modifier.height(3.dp).drawBehind {
        val dot = size.height
        drawLine(line, Offset(0f, dot / 2), Offset(size.width, dot / 2), dot, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, dot * 2)))
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 18.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.weight(1f).then(dotted))
        Text(
            label.uppercase(), style = heavy(13f, 13f, 0.8f), color = colors.inkSecondary,
            modifier = Modifier.background(colors.surface, CircleShape).padding(start = 10.dp, end = 10.dp, top = 5.dp, bottom = 4.dp)
        )
        Box(Modifier.weight(1f).then(dotted))
    }
}

@Composable
private fun Bubble(
    message: ChatMessage, row: FeedRow, mine: Boolean, onIntent: (ChatIntent) -> Unit,
    head: Boolean, fromOrganizer: Boolean, paint: Color, print: Color, modifier: Modifier = Modifier,
    proof: ByteArray? = null, missing: Boolean = false,
    payWarning: Boolean = false,
    decision: (@Composable () -> Unit)? = null
) {
    val colors = Poruch.colors
    val name = message.authorName.ifBlank { stringResource(R.string.chat_member) }
    val time = remember(message.createdAt) { clock(message.createdAt) }
    val shape = bubbleShape(mine, row.last)
    val who = if (mine) stringResource(R.string.chat_you) else name
    val ink = if (mine) colors.canvas else colors.ink
    Row(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "$who, $time: ${message.body}" },
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Bottom
    ) {
        if (!mine) {
            if (row.last) {
                val description = stringResource(R.string.person_open, name)
                LiveFace(
                    name, message.avatarUrl, message.authorId, 32.dp,
                    Modifier.clip(CircleShape).semantics { contentDescription = description }.clickable { onIntent(ChatIntent.OpenPerson(message.authorId)) }
                )
            } else Spacer(Modifier.size(32.dp))
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f, fill = false).widthIn(max = 272.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            if (head) Row(
                Modifier.padding(start = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(name, style = heavy(15f), color = colors.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (fromOrganizer) Text(
                    stringResource(R.string.organizer_short).uppercase(), style = heavy(11f, 11f, 0.66f), color = print,
                    modifier = Modifier.background(paint, RoundedCornerShape(5.dp)).padding(start = 6.dp, end = 6.dp, top = 3.dp, bottom = 2.dp)
                )
            }
            Column(
                Modifier.clip(shape)
                    .background(if (mine) colors.ink else if (fromOrganizer) lerp(colors.surface, paint, 0.3f) else colors.surface)
                    .then(if (!mine && !fromOrganizer && colors.dark) Modifier.border(1.dp, colors.hairline, shape) else Modifier)
                    .pressable(pressedScale = 0.96f, role = null, shape = shape, onLongClick = { onIntent(ChatIntent.Select(message)) }) {}
                    .padding(horizontal = 13.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                message.image?.let { path -> ProofThumb(path, proof, missing, mine, onIntent) }
                decision?.invoke()
                Text(message.body, fontSize = 16.sp, lineHeight = 21.5.sp, fontWeight = FontWeight.Medium, color = ink)
                if (payWarning) PaymentNote(remember(message.body) { ChatRules.paymentNumber(message.body) }) { onIntent(ChatIntent.ShowReport(message)) }
            }
            if (row.last) Text(
                time, fontSize = 12.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium, color = colors.inkTertiary,
                modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp)
            )
        }
        if (!mine) Spacer(Modifier.width(40.dp))
    }
}

@Composable
private fun ProofThumb(path: String, bytes: ByteArray?, missing: Boolean, mine: Boolean, onIntent: (ChatIntent) -> Unit) {
    val colors = Poruch.colors
    val decoded = rememberProof(bytes, THUMB_SIDE)
    val image = decoded?.image
    val label = stringResource(R.string.proof_open)
    when {
        image != null -> Image(
            image, label,
            Modifier.widthIn(max = 240.dp).heightIn(max = 320.dp).clip(RoundedCornerShape(12.dp))
                .clickable(onClickLabel = label) { onIntent(ChatIntent.ViewProof(path)) },
            contentScale = ContentScale.Crop
        )
        missing || decoded != null -> Text(
            stringResource(R.string.proof_unavailable), style = PoruchType.caption,
            color = if (mine) colors.onBrand.copy(alpha = 0.75f) else colors.inkSecondary
        )
        else -> Box(Modifier.size(width = 160.dp, height = 120.dp).clip(RoundedCornerShape(12.dp)).background(colors.surfaceMuted), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(18.dp), color = colors.inkSecondary, strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun ProofDecision(price: Int?, enabled: Boolean, onConfirm: () -> Unit) {
    val colors = Poruch.colors
    Column(Modifier.padding(vertical = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        price?.let { Text(stringResource(R.string.pay_expected, stringResource(R.string.price_value, EventRules.formatPrice(it))), style = PoruchType.caption, color = colors.inkSecondary) }
        PrimaryButton(stringResource(R.string.approve_paid), onConfirm, enabled = enabled)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaymentNote(number: String?, onReport: () -> Unit) {
    val colors = Poruch.colors
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { kotlinx.coroutines.delay(2000); copied = false } }
    val strong = PoruchType.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
    Column(Modifier.padding(top = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        number?.let {
            FlowRow(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.surfaceMuted).padding(start = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    it, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                    color = colors.ink, modifier = Modifier.padding(vertical = 12.dp)
                )
                val copyLabel = stringResource(R.string.copy_number)
                Text(
                    stringResource(if (copied) R.string.chat_copied else R.string.chat_copy), style = strong, color = colors.ink,
                    modifier = Modifier.semantics { contentDescription = copyLabel }
                        // Без пробілів: не всі банки приймають номер групами.
                        .clickable(role = Role.Button) { context.copyText(it.replace(" ", "")); copied = true }
                        .heightIn(min = 48.dp).padding(horizontal = 10.dp).wrapContentHeight(Alignment.CenterVertically)
                )
            }
        }
        Text(stringResource(R.string.payment_warning), style = PoruchType.caption, color = colors.inkSecondary)
        Text(
            stringResource(R.string.pay_report), style = strong, color = colors.ink,
            modifier = Modifier.clickable(role = Role.Button, onClick = onReport).heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically)
        )
    }
}

@Composable
private fun ProofViewer(bytes: ByteArray, onClose: () -> Unit) {
    val image = rememberProof(bytes, ChatRules.PROOF_SIDE)?.image ?: return
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            Image(image, stringResource(R.string.proof_open), Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(Spacing.md)) {
                ScrimButton(PoruchIcons.close, stringResource(R.string.close), onClose)
            }
        }
    }
}

// image null — байти не картинка (на відміну від null замість DecodedProof — ще декодуємо).
private class DecodedProof(val image: ImageBitmap?)

// Мініатюра 240×320 dp — до ~960 px на щільному екрані; повний розмір — лише на весь екран.
private const val THUMB_SIDE = 960

// Поза головним потоком і грубо (`inSampleSize`): у мініатюрі не тримаємо повних 2048 px.
@Composable
private fun rememberProof(bytes: ByteArray?, side: Int): DecodedProof? = produceState<DecodedProof?>(null, bytes, side) {
    value = bytes?.let { data -> withContext(Dispatchers.Default) { DecodedProof(decodeProof(data, side)) } }
}.value

private fun decodeProof(bytes: ByteArray, side: Int): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= side) sample *= 2
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()

// Хвостик — лише в останнього в серії, з боку автора.
private fun bubbleShape(mine: Boolean, last: Boolean): RoundedCornerShape {
    val big = 18.dp; val small = if (last) 6.dp else 18.dp
    return RoundedCornerShape(topStart = big, topEnd = big, bottomStart = if (mine) big else small, bottomEnd = if (mine) small else big)
}

@Composable
private fun ClosedNote() {
    val colors = Poruch.colors
    Text(
        stringResource(R.string.chat_read_only), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium,
        color = colors.inkSecondary, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().background(colors.surface).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 16.dp)
    )
}

@Composable
private fun Composer(state: ChatState, onIntent: (ChatIntent) -> Unit) {
    val colors = Poruch.colors
    val canSend = state.draft.isNotBlank() && !state.sending
    val motion = Motion.quick<Color>(Poruch.reducedMotion)
    val paint = state.event?.let { genrePaint(it.category) } ?: colors.ink
    val print = state.event?.let { genrePrint(it.category) } ?: colors.canvas
    val active = canSend || state.sending
    val sendFill by animateColorAsState(if (active) paint else colors.surface, motion, label = "send")
    val sendInk by animateColorAsState(if (active) print else colors.inkTertiary, motion, label = "sendInk")
    val picker = rememberImagePicker(ChatRules.PROOF_SIDE) { bytes, _ -> onIntent(ChatIntent.SendProof(bytes)) }
    val edge = if (colors.dark) Modifier.border(1.dp, colors.hairline, RoundedCornerShape(23.dp)) else Modifier
    Column(Modifier.fillMaxWidth().background(colors.canvas)) {
        HorizontalDivider(color = colors.hairline)
        if (state.repeatableDetails != null && state.draft.isEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = Spacing.sm)) {
            Text(
                stringResource(R.string.pay_details_again),
                style = PoruchType.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.ink,
                modifier = Modifier.heightIn(min = 48.dp).clip(CircleShape).background(colors.surface)
                    .clickable(role = Role.Button) { onIntent(ChatIntent.EditDraft(state.repeatableDetails)) }
                    .padding(horizontal = Spacing.md).wrapContentHeight(Alignment.CenterVertically)
            )
        }
        if (state.canSendPaymentProof) Text(
            stringResource(if (picker.failed) R.string.photo_read_failed else R.string.proof_hint),
            style = PoruchType.caption, color = if (picker.failed) colors.danger else colors.inkSecondary,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = Spacing.sm)
        )
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.canSendPaymentProof) Box(
                Modifier.size(46.dp).clip(CircleShape).background(colors.surface)
                    .pressable(enabled = !state.sending && !picker.reading, shape = CircleShape, onClick = picker.open),
                contentAlignment = Alignment.Center
            ) {
                if (picker.reading) CircularProgressIndicator(Modifier.size(18.dp), color = colors.ink, strokeWidth = 2.5.dp)
                else Icon(PoruchIcons.plus, stringResource(R.string.proof_attach), Modifier.size(20.dp), tint = colors.ink)
            }
            BasicTextField(
                state.draft, { onIntent(ChatIntent.EditDraft(it)) },
                Modifier.weight(1f).heightIn(min = 46.dp, max = 120.dp).clip(RoundedCornerShape(23.dp)).background(colors.surface).then(edge)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                textStyle = TextStyle(fontSize = 16.sp, lineHeight = 21.5.sp, fontWeight = FontWeight.Medium, color = colors.ink),
                cursorBrush = SolidColor(colors.ink), maxLines = 5,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, keyboardType = KeyboardType.Text, imeAction = ImeAction.Default),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (state.draft.isEmpty()) Text(
                            stringResource(
                                when {
                                    state.thread == null -> R.string.chat_placeholder
                                    state.organizer -> R.string.question_reply_placeholder
                                    else -> R.string.question_placeholder
                                }
                            ), fontSize = 16.sp, lineHeight = 21.5.sp, fontWeight = FontWeight.Medium, color = colors.inkTertiary
                        )
                        field()
                    }
                }
            )
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(sendFill)
                    .pressable(enabled = canSend, shape = CircleShape, onClick = { onIntent(ChatIntent.Send) }),
                contentAlignment = Alignment.Center
            ) {
                if (state.sending) CircularProgressIndicator(Modifier.size(18.dp), color = sendInk, strokeWidth = 2.5.dp)
                else Icon(PoruchIcons.arrowUp, stringResource(R.string.chat_send), Modifier.size(20.dp), tint = sendInk)
            }
        }
    }
}

@Composable
private fun MessageActions(state: ChatState, message: ChatMessage, onIntent: (ChatIntent) -> Unit) {
    val colors = Poruch.colors
    PoruchSheet({ onIntent(ChatIntent.Select(null)) }) { sheet ->
        val actions = buildList {
            add(Triple(R.string.chat_copy, false) { sheet.close { onIntent(ChatIntent.Copy(message)) } })
            if (!state.isMine(message)) {
                add(Triple(R.string.chat_report, false) { sheet.close { onIntent(ChatIntent.ShowReport(message)) } })
                add(Triple(R.string.chat_block, false) { sheet.close { onIntent(ChatIntent.ConfirmBlock(message)) } })
            }
            if (state.canDelete(message)) add(Triple(R.string.chat_delete, true) { sheet.close { onIntent(ChatIntent.ConfirmDelete(message)) } })
        }
        Column(Modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.section)) {
            Text(
                message.body, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = colors.inkSecondary,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 12.dp)
                    .background(colors.surfaceMuted, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 12.dp)
            )
            // Аркуш сам кольору surface: підкладки на тон світліші, щоб читались.
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceMuted)) {
                actions.forEachIndexed { index, (label, danger, go) ->
                    if (index > 0) HorizontalDivider(color = colors.hairline)
                    Text(
                        stringResource(label), style = heavy(19f), color = if (danger) colors.danger else colors.ink,
                        modifier = Modifier.fillMaxWidth().pressable(role = Role.Button, onClick = go).heightIn(min = 54.dp)
                            .padding(horizontal = 18.dp).wrapContentHeight(Alignment.CenterVertically)
                    )
                }
            }
        }
    }
}

@Composable
private fun ReportMessageSheet(message: ChatMessage, onIntent: (ChatIntent) -> Unit) {
    val colors = Poruch.colors
    var reason by rememberSaveable { mutableStateOf(ReportReason.HARASSMENT) }
    var details by rememberSaveable { mutableStateOf("") }
    PoruchSheet({ onIntent(ChatIntent.ShowReport(null)) }) { sheet ->
        Column(
            Modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.section).imePadding(),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Text(stringResource(R.string.chat_report_title), style = PoruchType.brandTitle2, color = colors.ink)
            Text(stringResource(R.string.report_body), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                reportReasons.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().clip(Radius.sm).selectable(reason == value, role = Role.RadioButton) { reason = value }
                            .padding(vertical = Spacing.md, horizontal = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                    ) {
                        Box(
                            Modifier.size(20.dp).background(if (reason == value) colors.brand else colors.surfaceMuted, CircleShape),
                            contentAlignment = Alignment.Center
                        ) { if (reason == value) Icon(PoruchIcons.check, null, Modifier.size(12.dp), tint = colors.onBrand) }
                        Text(stringResource(label), style = MaterialTheme.typography.bodyLarge, color = colors.ink)
                    }
                }
            }
            LabelledField(stringResource(R.string.report_details), details, { details = it }, singleLine = false, minLines = 3)
            PrimaryButton(
                stringResource(R.string.report_send), { sheet.close { onIntent(ChatIntent.SendReport(message, reason, details)) } },
                Modifier.fillMaxWidth()
            )
        }
    }
}

private val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val dayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM", Locale("uk"))

private fun parse(iso: String, zone: ZoneId): ZonedDateTime? = runCatching { Instant.parse(iso).atZone(zone) }.getOrNull()

// Пояс пристрою, а не події: чат читають тут і зараз.
private fun clock(iso: String): String = parse(iso, ZoneId.systemDefault())?.format(clockFormat) ?: ""
