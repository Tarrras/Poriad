package app.poruch.android.feature.wallet

import android.content.Context
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.poruch.domain.EventCategory
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.feature.editor.DateTimeSheet
import app.poruch.android.PROMPTS
import app.poruch.android.TICKET_ASKED
import app.poruch.android.platform.NotificationPermission
import app.poruch.android.platform.TicketFiles
import app.poruch.android.platform.TicketImport
import app.poruch.android.platform.TicketSlide
import app.poruch.domain.TicketKind
import app.poruch.android.platform.toast
import app.poruch.android.ui.*
import app.poruch.domain.EventLinks
import app.poruch.domain.StoreLinks
import app.poruch.domain.TicketSeat
import app.poruch.domain.WalletTicket
import app.poruch.shared.PoruchApp
import android.graphics.Bitmap
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject

// Що корінь показує поверх будь-якої вкладки (docs/ticket-wallet.md): шторку квитка з файлу й квиток на весь екран.
object WalletUi {
    var intake by mutableStateOf<TicketIntake?>(null)
    var shown by mutableStateOf<String?>(null)
    var inviting by mutableStateOf(false)
    var added by mutableStateOf(false)

    fun close() {
        shown = null
        inviting = false
    }

    fun fold() {
        shown?.let { id -> if (!Unfold.fold(id, ::close)) close() }
    }

    // Скоуп процесу, а не екрана: поворот під час читання не лишає шторку в «Читаємо квиток…» назавжди.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun intake(context: Context, app: PoruchApp, load: suspend (Context) -> TicketImport?) {
        val reading = TicketIntake.Reading()
        intake = reading
        val context = context.applicationContext
        scope.launch {
            val ticket = load(context)
            // Шторку закрили, поки читали: копію стираємо.
            if (intake !== reading) { ticket?.let { TicketFiles.remove(context, it.file) }; return@launch }
            intake = when (val existing = ticket?.let { app.ticketWithFingerprint(it.fingerprint) }) {
                null -> ticket?.let { TicketIntake.Ready(it) } ?: TicketIntake.Failed
                else -> TicketIntake.Duplicate(existing.id).also { TicketFiles.remove(context, ticket.file) }
            }
        }
    }
}

sealed interface TicketIntake {
    // Клас, а не object: порівнюємо за екземпляром, тож результат старого читання не перепише нове.
    class Reading : TicketIntake
    data class Ready(val ticket: TicketImport) : TicketIntake
    data class Duplicate(val id: String) : TicketIntake
    data object Failed : TicketIntake
}

private val UKRAINIAN = Locale.forLanguageTag("uk")
private val STUB_HOUR = DateTimeFormatter.ofPattern("HH:mm")
private val STUB_DAY = DateTimeFormatter.ofPattern("EE d.MM", UKRAINIAN)

private fun WalletTicket.start(): java.time.ZonedDateTime? =
    runCatching { Instant.parse(startsAt).atZone(ZoneId.of(timeZone)) }.getOrNull()

fun ticketWhen(ticket: WalletTicket): String = ticket.start()?.format(WHEN).orEmpty()

private val WHEN = DateTimeFormatter.ofPattern("EE d.MM, HH:mm", UKRAINIAN)

@Composable
private fun ticketSeat(seat: TicketSeat): String =
    seat.row?.let { stringResource(R.string.wallet_seat, it, seat.seat) } ?: stringResource(R.string.wallet_seat_only, seat.seat)

@Composable
private fun ticketSeats(ticket: WalletTicket): String? =
    ticket.seats.takeIf { it.isNotEmpty() }?.map { ticketSeat(it) }?.joinToString(" · ")

// Лише коли сторінок стільки ж, скільки місць (Multiplex: сторінка — квиток).
private fun pageSeat(ticket: WalletTicket, page: Int, pages: Int): TicketSeat? =
    ticket.seats.takeIf { it.size == pages }?.getOrNull(page)

@Composable
private fun pageLabel(ticket: WalletTicket, page: Int, pages: Int): String =
    stringResource(R.string.wallet_page, (page + 1).toString(), pages.toString()) +
        (pageSeat(ticket, page, pages)?.let { " · " + ticketSeat(it) } ?: "")

@Composable
fun TicketIntakeSheet(app: PoruchApp, intake: TicketIntake, onAdded: () -> Unit, onDone: () -> Unit) {
    val colors = Poruch.colors
    val context = LocalContext.current
    var added by remember { mutableStateOf(false) }
    PoruchSheet({ if (!added) (intake as? TicketIntake.Ready)?.let { TicketFiles.remove(context, it.ticket.file) }; onDone() }) { sheet ->
        LaunchedEffect(intake) { if (intake !is TicketIntake.Reading) sheet.expand() }
        val title = if (intake is TicketIntake.Duplicate) R.string.wallet_duplicate_title else R.string.wallet_import_title
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.page).padding(bottom = Spacing.section),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg)
        ) {
            Text(stringResource(title), style = PoruchType.brandTitle1, color = colors.ink, modifier = Modifier.semantics { heading() })
            when (intake) {
                // Живий регіон: TalkBack каже, коли «Читаємо квиток…» змінюється на квиток чи помилку.
                is TicketIntake.Reading -> Row(
                    Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = colors.ink, strokeWidth = 2.dp)
                    Text(stringResource(R.string.wallet_reading), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary)
                }
                TicketIntake.Failed -> {
                    Text(
                        stringResource(R.string.wallet_failed), style = MaterialTheme.typography.bodyLarge, color = colors.inkSecondary,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                    SecondaryButton(stringResource(R.string.close), { sheet.close(onDone) }, Modifier.fillMaxWidth())
                }
                is TicketIntake.Duplicate -> {
                    val show = { sheet.close { onDone(); WalletUi.shown = intake.id } }
                    walletTicket(app, intake.id)?.let { Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { WalletTicketCard(it, onClick = show) } }
                    PrimaryButton(stringResource(R.string.wallet_show), show, Modifier.fillMaxWidth(), icon = PoruchIcons.ticket)
                }
                is TicketIntake.Ready -> TicketImportContent(app, intake.ticket) {
                    added = true
                    val fromEvent = intake.ticket.event != null
                    if (!fromEvent) WalletUi.added = true
                    sheet.close {
                        onDone()
                        if (!fromEvent) onAdded()
                        if (fromEvent || intake.ticket.count > 1) { WalletUi.inviting = intake.ticket.count > 1; WalletUi.shown = intake.ticket.id }
                    }
                }
            }
        }
    }
}

@Composable
private fun TicketImportContent(app: PoruchApp, ticket: TicketImport, editing: WalletTicket? = null, onAdded: () -> Unit) {
    val colors = Poruch.colors
    val state by app.state.collectAsStateWithLifecycle()
    val zone = ZoneId.systemDefault()
    var title by rememberSaveable { mutableStateOf(editing?.title ?: ticket.draft.title.orEmpty()) }
    var place by rememberSaveable { mutableStateOf(editing?.place ?: ticket.draft.place.orEmpty()) }
    var start by rememberSaveable {
        val millis = editing?.startInstant?.toEpochMilliseconds() ?: app.ticketStartMillis(ticket.draft)
        mutableStateOf(millis?.let { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone) })
    }
    var picking by remember { mutableStateOf<Boolean?>(null) }
    val matchId = remember { if (editing != null) editing.eventId else app.ticketMatch(ticket.draft) ?: ticket.event }
    LaunchedEffect(matchId) { if (matchId != null && state.cards[matchId] == null) app.loadCards(listOf(matchId)) }
    val matched = matchId?.let { state.cards[it] }
    var linked by rememberSaveable { mutableStateOf(true) }
    val onListing = linked && matched != null
    val canSave = onListing || (title.isNotBlank() && start != null)
    val context = LocalContext.current

    Text(pluralStringResource(R.plurals.wallet_count, ticket.count, ticket.count), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary)
    ticket.preview?.let {
        // Висота — з пропорції растру, не більше 220: інакше `Image` брав би висоту з пікселів, а `aspectRatio` при повній
        // ширині наїжджав на поля (квиток A6 з QR).
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val height = minOf(maxWidth * it.height.toFloat() / it.width.coerceAtLeast(1), 220.dp)
            Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().height(height).clip(Radius.md), contentScale = ContentScale.Fit)
        }
    }
    if (ticket.draft.parsed == "none" && !onListing) {
        Text(stringResource(R.string.wallet_unreadable), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary)
    }
    matched?.let { event ->
        // Рядок — один перемикач: TalkBack читає підпис, назву й стан разом.
        Row(
            Modifier.fillMaxWidth().cardSurface(Radius.md).toggleable(linked, role = Role.Switch) { linked = it }.padding(Spacing.lg),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.wallet_match), style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                Text(event.displayTitle, style = MaterialTheme.typography.titleSmall, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(eventTime(event, dateWords()), style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
            }
            PoruchSwitch(linked, null)
        }
    }
    if (!onListing) {
        LabelledField(stringResource(R.string.wallet_name), title, { title = it }, placeholder = stringResource(R.string.wallet_name_hint))
        LabelledField(stringResource(R.string.wallet_place), place, { place = it }, placeholder = stringResource(R.string.wallet_place_hint))
        DateTimeField(
            stringResource(R.string.wallet_when),
            start?.format(DateTimeFormatter.ofPattern("EE, d MMMM", UKRAINIAN))?.replaceFirstChar { it.uppercase() }.orEmpty(),
            start?.format(DateTimeFormatter.ofPattern("HH:mm")).orEmpty(),
            null, onDate = { picking = false }, onTime = { picking = true }
        )
    }
    PrimaryButton(stringResource(if (editing == null) R.string.wallet_save else R.string.wallet_update), {
        val event = matched?.takeIf { onListing }
        val millis = event?.startInstant?.toEpochMilliseconds() ?: start?.atZone(zone)?.toInstant()?.toEpochMilli() ?: return@PrimaryButton
        if (editing != null) {
            app.updateTicket(ticket.id, event?.displayTitle ?: title, event?.placeLabel ?: place, millis, event?.id)
            onAdded()
            return@PrimaryButton
        }
        app.addTicket(
            ticket.id, ticket.file, ticket.kind, event?.displayTitle ?: title, event?.placeLabel ?: place, millis,
            ticket.count, ticket.draft.seats, event?.id, ticket.source, ticket.draft.parsed, ticket.fingerprint
        )
        // Коди шукаємо одразу: на вході квиток відкриється без секунд розбору.
        TicketFiles.warm(context, ticket.file, ticket.kind)
        onAdded()
    }, Modifier.fillMaxWidth(), enabled = canSave, icon = PoruchIcons.ticket)
    // Не обіцяємо нагадування, якщо дозвіл уже питали й не дали.
    val remindable = remember {
        NotificationPermission(context).granted() || !context.getSharedPreferences(PROMPTS, Context.MODE_PRIVATE).getBoolean(TICKET_ASKED, false)
    }
    if (editing == null && state.remindersEnabled && remindable) Text(
        stringResource(R.string.wallet_remind_hint), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall,
        color = colors.inkSecondary, textAlign = TextAlign.Center
    )
    picking?.let { time ->
        DateTimeSheet(
            start ?: LocalDateTime.now().withHour(19).withMinute(0), null,
            stringResource(R.string.wallet_when), time, onDismiss = { picking = null }
        ) { start = it; picking = null }
    }
}

// Зрізом стану: оновлення чату чи мапи не перескладають квиток на весь екран.
@Composable
private fun walletTicket(app: PoruchApp, id: String): WalletTicket? {
    val flow = remember(app, id) { app.state.map { state -> state.tickets.firstOrNull { it.id == id } }.distinctUntilChanged() }
    return flow.collectAsStateWithLifecycle(remember(app, id) { app.state.value.tickets.firstOrNull { it.id == id } }).value
}

// Шар у тому самому вікні, а не `Dialog`: квиток зі списку розгортається в нього й складається назад (Morph.kt).
@Composable
fun TicketOverlay(app: PoruchApp) {
    val shown = WalletUi.shown
    val scope = rememberCoroutineScope()
    val close = WalletUi::fold
    if (shown != null) {
        // Максимальна яскравість, поки квиток на екрані: сканер на вході читає QR і на мінімальній яскравості телефона.
        val window = LocalActivity.current?.window
        DisposableEffect(window) {
            fun bright(level: Float) { window?.let { it.attributes = it.attributes.apply { screenBrightness = level } } }
            bright(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL)
            onDispose { bright(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
        }
    }
    // Обробник — разом із квитком, а не з коренем: зареєстрований останнім, він перший, і «Назад» не дістається навігації.
    if (shown != null) key(shown) {
        PredictiveBackHandler { events ->
            val folds = Unfold.canFold(shown)
            try {
                events.collect { if (folds) Unfold.preview(shown, it.progress) }
                close()
            } catch (cancelled: CancellationException) {
                if (folds) scope.launch { Unfold.cancelPreview() }
                throw cancelled
            }
        }
    }
    val reduced = Poruch.reducedMotion
    AnimatedContent(
        shown, Modifier.fillMaxSize(),
        // Квиток зі списку вже накрив екран — під ним заміна миттєва; інакше коротке згасання.
        transitionSpec = {
            val instant = (targetState ?: initialState)?.let(Unfold::covers) == true || reduced
            if (instant) EnterTransition.None togetherWith ExitTransition.None
            else fadeIn(tween(Motion.QUICK_MS)) togetherWith fadeOut(tween(Motion.QUICK_MS))
        },
        label = "ticket"
    ) { id ->
        if (id != null) TicketViewer(app, id, WalletUi.inviting, close)
    }
}

@Composable
private fun TicketViewer(app: PoruchApp, ticketId: String, invite: Boolean, onClose: () -> Unit) {
    val colors = Poruch.colors
    val context = LocalContext.current
    val ticket = walletTicket(app, ticketId) ?: return
    val width = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    // null — ще шукаємо коди, порожньо — файл не відкрився.
    var slides by remember(ticketId) { mutableStateOf<List<TicketSlide>?>(null) }
    val count = slides?.size ?: 0
    var whole by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    LaunchedEffect(ticketId) {
        slides = TicketFiles.slides(context, ticket)
        app.ticketShown(ticketId)
    }
    // Місце слайда — лише коли код на сторінці один: «Надіслати місце 13» віддає всю сторінку.
    fun alone(index: Int) = slides?.let { all -> index < all.size && all.count { it.page == all[index].page } == 1 } == true
    val pager = rememberPagerState { count }
    val scope = rememberCoroutineScope()
    val failed = slides?.isEmpty() == true

    val header = @Composable {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(ticket.title, style = PoruchType.brandTitle2, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(ticketWhen(ticket), ticket.place).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary)
                if (count > 1) Text(pageLabel(ticket, pager.currentPage, count), style = MaterialTheme.typography.labelLarge, color = colors.ink)
                else ticketSeats(ticket)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary) }
            }
            val close = stringResource(R.string.close)
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(colors.surface).pressable(onClick = onClose)
                    .semantics { contentDescription = close },
                contentAlignment = Alignment.Center
            ) { Icon(PoruchIcons.close, null, Modifier.size(20.dp), tint = colors.ink) }
        }
    }
    val code = @Composable { modifier: Modifier ->
        Box(modifier, contentAlignment = Alignment.Center) {
            val all = slides
            when {
                all == null -> Column(
                    Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = colors.ink, strokeWidth = 2.dp)
                    Text(stringResource(R.string.wallet_finding_code), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary, textAlign = TextAlign.Center)
                }
                all.isEmpty() -> Column(
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.lg)
                ) {
                    Text(stringResource(R.string.wallet_failed), style = MaterialTheme.typography.bodyLarge, color = colors.inkSecondary, textAlign = TextAlign.Center)
                    SecondaryButton(stringResource(R.string.edit), { editing = true }, icon = PoruchIcons.edit)
                }
                else -> HorizontalPager(pager, Modifier.fillMaxSize(), pageSpacing = Spacing.md) { index ->
                    // Растр — лише для сторінки, до якої догорнули: PDF на десять квитків не тримає десять растрів.
                    val slide = all[index]
                    var bitmap by remember(index, whole) { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(index, whole) { bitmap = TicketFiles.slideImage(context, ticket, slide, whole, (width * 2).coerceAtMost(2560)) }
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        bitmap?.let {
                            // Білий під ним і вночі: QR на темному тлі сканер не бере. Вирізку збільшуємо без згладжування,
                            // щоб модулі коду лишались чіткими.
                            val crisp = slide.code != null && !whole && ticket.kind == TicketKind.IMAGE
                            Zoomable(Modifier.weight(1f, fill = false)) {
                                Image(
                                    it.asImageBitmap(), pageLabel(ticket, index, count),
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Corner.md)).background(Color.White),
                                    contentScale = ContentScale.Fit, filterQuality = if (crisp) FilterQuality.None else FilterQuality.Low
                                )
                            }
                            // Під карткою, а не на ній: на коді кнопка закрила б модулі.
                            if (slide.code != null) GhostButton(stringResource(if (whole) R.string.wallet_code else R.string.wallet_whole), { whole = !whole })
                        } ?: CircularProgressIndicator(Modifier.size(24.dp), color = colors.ink, strokeWidth = 2.dp)
                    }
                }
            }
        }
    }
    val sendText = stringResource(
        R.string.wallet_send_text, ticket.title, listOfNotNull(ticketWhen(ticket), ticket.place).filter { it.isNotBlank() }.joinToString(" · ")
    ) + "\n" + (ticket.eventId?.let { EventLinks.url(it) } ?: StoreLinks.SHARE)
    val footer = @Composable { modifier: Modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            if (count > 1) Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                repeat(count) { i ->
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (i == pager.currentPage) colors.ink else colors.inkTertiary.copy(alpha = 0.5f)))
                }
            }
            if (invite && !sent && count > 1) {
                Text(stringResource(R.string.wallet_together), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary)
            }
            val seat = pageSeat(ticket, pager.currentPage, count)?.takeIf { alone(pager.currentPage) }
            SecondaryButton(seat?.let { stringResource(R.string.wallet_send_seat, it.seat) } ?: stringResource(R.string.wallet_send), {
                val page = slides?.getOrNull(pager.currentPage)?.page ?: return@SecondaryButton
                scope.launch {
                    if (TicketFiles.share(context, ticket, page, sendText)) { app.ticketSent(ticket.id); sent = true }
                    else context.toast(R.string.wallet_failed)
                }
            }, Modifier.fillMaxWidth(), enabled = count > 0, icon = PoruchIcons.share)
            Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(Spacing.xl)) {
                if (!failed) GhostButton(stringResource(R.string.edit), { editing = true })
                GhostButton(stringResource(R.string.wallet_delete), { deleting = true }, tone = colors.danger)
            }
        }
    }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .background(colors.canvas)
            // Шар, а не вікно: не пускаємо дотики під квиток.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .systemBarsPadding().padding(horizontal = Spacing.page, vertical = Spacing.md)
    ) {
        if (maxHeight < 480.dp) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Spacing.xl)) {
            code(Modifier.weight(1f).fillMaxHeight())
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                header()
                footer(Modifier.fillMaxWidth())
            }
        } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            header()
            code(Modifier.weight(1f).fillMaxWidth())
            footer(Modifier.fillMaxWidth())
        }
    }
    if (editing) PoruchSheet({ editing = false }) { sheet ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.page).padding(bottom = Spacing.section),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg)
        ) {
            Text(stringResource(R.string.wallet_import_title), style = PoruchType.brandTitle1, color = colors.ink, modifier = Modifier.semantics { heading() })
            TicketImportContent(
                app, TicketImport(ticket.id, ticket.file, ticket.kind, ticket.draft(), ticket.count, null, "edit", ticket.fingerprint.orEmpty()), ticket
            ) { sheet.close { editing = false } }
        }
    }
    if (deleting) PoruchConfirmSheet(
        stringResource(R.string.wallet_delete_title), stringResource(R.string.wallet_delete_body),
        stringResource(R.string.wallet_delete), stringResource(R.string.cancel),
        onConfirm = {
            app.removeTicket(ticket.id)
            TicketFiles.remove(context, ticket.file)
            deleting = false
            // Квитка в списку вже нема — складатись нікуди.
            WalletUi.close()
        },
        onDismiss = { deleting = false }, tone = colors.danger
    )
}

// Один палець без наближення жест не бере — сторінки гортаються.
// ponytail: без меж зсуву, квиток можна відвести за край; додати, якщо заважатиме.
@Composable
private fun Zoomable(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier.clipToBounds()
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 2.5f; offset = Offset.Zero }) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1 || scale > 1f) {
                            scale = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                            offset = if (scale > 1f) offset + event.calculatePan() else Offset.Zero
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
fun TicketsSection(
    tickets: List<WalletTicket>, past: List<WalletTicket>, modifier: Modifier = Modifier,
    /** Фарба жанру події, до якої привʼязаний квиток; без події — загальна. */
    category: (WalletTicket) -> EventCategory = { EventCategory.UNKNOWN }
) {
    val colors = Poruch.colors
    val app = koinInject<PoruchApp>()
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        WalletUi.intake(context, app) { TicketFiles.load(it, uri, app, "picker") }
    }
    var showsPast by rememberSaveable { mutableStateOf(false) }
    val expanded = stringResource(R.string.expanded)
    val collapsed = stringResource(R.string.collapsed)
    val add = { pick.launch(arrayOf("application/pdf", "image/*")) }
    if (tickets.isEmpty() && past.isEmpty()) return EmptyState(
        PoruchIcons.ticket,
        stringResource(R.string.wallet_empty_title),
        stringResource(R.string.wallet_empty_text),
        modifier.padding(top = Spacing.section),
        stringResource(R.string.wallet_add_title),
        add
    )
    Column(modifier.padding(start = Spacing.page, end = Spacing.page, top = 20.dp, bottom = Spacing.md), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (tickets.isNotEmpty()) WalletStack(tickets, category)
        TicketButton(stringResource(R.string.wallet_add_title), add, Modifier.fillMaxWidth(), outline = true)
        if (past.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(role = Role.Button, pressedScale = 1f) { showsPast = !showsPast }
                    .semantics { stateDescription = if (showsPast) expanded else collapsed },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.wallet_past, past.size.toString()), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary)
                Icon(PoruchIcons.chevronDown, null, Modifier.size(16.dp).rotate(if (showsPast) 180f else 0f), tint = colors.inkTertiary)
            }
            if (showsPast) past.forEach { ticket -> WalletTicketCard(ticket, punched = true, morph = "wallet", category = category(ticket)) { WalletUi.shown = ticket.id } }
        }
    }
}

/**
 * Квитки складені стосом: кожен наступний на 14 нижче й на 5 % менший. Дотик розкладає їх один під одним пружиною 600 мс;
 * один квиток — одразу кнопка. TalkBack бачить складений стос однією кнопкою «Квитки».
 */
@Composable
private fun WalletStack(tickets: List<WalletTicket>, category: (WalletTicket) -> EventCategory) {
    var spread by rememberSaveable { mutableStateOf(false) }
    val open = spread || tickets.size < 2
    val reduced = Poruch.reducedMotion
    val progress by animateFloatAsState(
        if (open) 1f else 0f, if (reduced) snap() else spring(0.6f, Spring.StiffnessLow), label = "wallet_spread"
    )
    val title = stringResource(R.string.wallet_title)
    val collapsed = stringResource(R.string.collapsed)
    val gap = 14.dp
    val shadow = RoundedCornerShape(18.dp)
    Layout(
        content = {
            tickets.forEachIndexed { i, ticket ->
                Box(
                    Modifier
                        .zIndex((tickets.size - i).toFloat())
                        .shadow(12.dp, shadow, clip = false, ambientColor = Color(0x47000000), spotColor = Color(0x47000000))
                ) {
                    // Складений стос — один дотик розкладає, а не відкриває верхній квиток.
                    WalletTicketCard(ticket, morph = if (open) "wallet" else null, category = category(ticket)) {
                        if (open) WalletUi.shown = ticket.id else spread = true
                    }
                }
            }
        },
        modifier = if (open) Modifier else Modifier
            .clearAndSetSemantics { contentDescription = title; stateDescription = collapsed; role = Role.Button; onClick { spread = true; true } }
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        val step = gap.roundToPx()
        val tops = placeables.runningFold(0) { y, p -> y + p.height + step }
        val shown = placeables.indices.map { i ->
            val folded = minOf(i, 2) * step
            (folded + (tops[i] - folded) * progress).toInt()
        }
        val height = placeables.indices.maxOf { shown[it] + placeables[it].height }
        layout(constraints.maxWidth, height) {
            placeables.forEachIndexed { i, p ->
                val shrink = minOf(i, 2) * 0.05f * (1f - progress)
                val hidden = if (i > 2) progress else 1f
                p.placeWithLayer(0, shown[i]) {
                    scaleX = 1f - shrink; scaleY = 1f - shrink
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    alpha = hidden
                }
            }
        }
    }
}

@Composable
fun TodayTickets(tickets: List<WalletTicket>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SectionHeader(stringResource(R.string.wallet_today))
        tickets.forEach { ticket -> WalletTicketCard(ticket, morph = "today") { WalletUi.shown = ticket.id } }
    }
}

@Composable
fun WalletTicketCard(
    ticket: WalletTicket, punched: Boolean = false,
    morph: String? = null,
    category: EventCategory = EventCategory.UNKNOWN,
    onClick: () -> Unit
) {
    val source = morph?.let { "$it:${ticket.id}" }
    val open = if (source == null) onClick else ({ Unfold.open(TicketFlight(ticket.id, source) { WalletTicketCard(ticket, punched, category = category) {} }, onClick) })
    // На великому шрифті корінець ширшає: два рядки обрізали б назву й місце.
    val lines = if (LocalDensity.current.fontScale >= 1.5f) Int.MAX_VALUE else 2
    val start = ticket.start()
    val label = listOfNotNull(ticket.title, ticketWhen(ticket), ticket.place, pluralStringResource(R.plurals.wallet_count, ticket.count, ticket.count))
        .filter { it.isNotBlank() }.joinToString(", ")
    val print = genrePrint(category)
    val seats = ticketSeats(ticket) ?: pluralStringResource(R.plurals.wallet_count, ticket.count, ticket.count)
    LiveTicket(
        genrePaint(category),
        stub = { start?.let { StubClock(it.format(STUB_HOUR), it.format(STUB_DAY), print, timeSize = 30f, daySize = 10f) } },
        (if (source != null) Modifier.unfoldSource(source) else Modifier)
            .fillMaxWidth()
            .heightIn(min = 132.dp)
            // Використаний квиток — блідий, як погашений.
            .graphicsLayer { alpha = if (punched) 0.6f else 1f }
            .semantics(mergeDescendants = true) { contentDescription = label }
            .pressable(shape = RoundedCornerShape(18.dp), onClick = open),
        stubLength = 76.dp, radius = 18.dp
    ) {
        Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(ticket.title, style = heavy(22f, 22.5f), color = Paper.print, maxLines = lines, overflow = TextOverflow.Ellipsis)
            ticket.place?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = PoruchType.descriptor.copy(fontSize = 13.sp), color = Paper.printSoft, maxLines = lines)
            }
            Text(seats.uppercase(), style = stubWord(13f, Paper.print), maxLines = lines)
        }
    }
}
