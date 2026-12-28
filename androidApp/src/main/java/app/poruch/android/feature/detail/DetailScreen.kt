package app.poruch.android.feature.detail

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.animation.core.snap
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import org.koin.compose.koinInject
import app.poruch.shared.PoruchApp
import app.poruch.android.feature.editor.BirthDateSheet
import app.poruch.domain.SafetyRules
import app.poruch.android.feature.wallet.WalletUi
import app.poruch.android.platform.TicketFiles
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import app.poruch.domain.ShareMode
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.ui.*
import app.poruch.domain.ContactRules
import app.poruch.domain.Event
import app.poruch.domain.EventRules
import app.poruch.domain.TitleRules
import app.poruch.domain.ListingState
import app.poruch.shared.DetailAction
import app.poruch.shared.DetailBar
import app.poruch.shared.LineupFollow
import app.poruch.domain.Gathering
import app.poruch.android.feature.wallet.ticketSeats
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import app.poruch.shared.opensPaymentChat
import app.poruch.shared.questionsWithoutRequests
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import kotlinx.coroutines.delay
import app.poruch.android.ui.perforation

@Composable
fun DetailScreen(state: DetailState, onIntent: (DetailIntent) -> Unit, focusRequests: Boolean = false) {
    val colors = Poruch.colors
    val event = state.screen.event
    val app = koinInject<PoruchApp>()
    val context = LocalContext.current
    val sessionId = state.screen.sessionId
    var ticketSource by remember { mutableStateOf("bought") }
    val pickTicket = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        WalletUi.intake(context, app) { TicketFiles.load(it, uri, app, ticketSource, sessionId) }
    }
    val addTicket = { source: String -> ticketSource = source; pickTicket.launch(arrayOf("application/pdf", "image/*")) }
    if (event == null) {
        Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding()) {
            PageHeader(stringResource(R.string.about_event), back = { onIntent(DetailIntent.Back) })
            if (state.screen.loading) Box(Modifier.fillMaxWidth().padding(Spacing.section), contentAlignment = Alignment.Center) {
                PoruchLoader()
            } else if (state.screen.offline) OfflineState(
                stringResource(R.string.offline_event_hint),
                actionLabel = stringResource(R.string.try_again), onAction = { onIntent(DetailIntent.Refresh) }
            )
            else EmptyState(
                PoruchIcons.calendarAlert, stringResource(R.string.err_event_unavailable), stringResource(R.string.event_unavailable_hint),
                actionLabel = stringResource(R.string.try_again), onAction = { onIntent(DetailIntent.Refresh) }
            )
        }
        return
    }
    val scroll = rememberScrollState()
    var barHeight by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    var requestsTop by remember { mutableFloatStateOf(0f) }
    val highlight = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val reduced = Poruch.reducedMotion
    val statusTop = WindowInsets.statusBars.getTop(density) + with(density) { TOP_BAR.roundToPx() }
    // top — у координатах вікна.
    val focusAt: (Float) -> Unit = { top ->
        scope.launch {
            val target = (scroll.value + top - statusTop - with(density) { Spacing.lg.toPx() }).toInt().coerceIn(0, scroll.maxValue)
            if (reduced) scroll.scrollTo(target) else scroll.animateScrollTo(target, Motion.spring())
            highlight.snapTo(1f)
            delay(if (reduced) 1_500 else 700)
            if (reduced) highlight.snapTo(0f) else highlight.animateTo(0f, tween(600))
        }
    }
    // «Запити · N» з головної: їдемо до запитів раз, коли вони прийшли й лягли (звідси й пауза).
    var requestsFocused by rememberSaveable { mutableStateOf(false) }
    val requestsReady = focusRequests && state.screen.organizer && state.screen.requests.isNotEmpty()
    LaunchedEffect(requestsReady) {
        if (!requestsReady || requestsFocused) return@LaunchedEffect
        requestsFocused = true
        delay(350)
        focusAt(requestsTop)
    }
    var saves by remember { mutableStateOf(0) }
    var toast by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(toast, saves) { if (toast != null) { delay(TOAST_MS); toast = null } }
    val follow = { row: LineupFollow, from: String ->
        if (!row.following) toast = R.string.radar_hint
        onIntent(DetailIntent.FollowArtist(row.artist, !row.following, from))
    }
    Box(Modifier.fillMaxSize().background(colors.canvas)) {
        PullToRefresh(state.refreshing, { onIntent(DetailIntent.Refresh) }, Modifier.fillMaxSize(), underStatusBar = true) {
            // Виміряна, а не стала висота панелі: з великим шрифтом і другим рядом вона росте й ховала б останню секцію.
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = barHeight + Spacing.md)) {
                Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                if (state.screen.organizer) {
                    Spacer(Modifier.height(TOP_BAR))
                    LiveHero(event, state, onIntent)
                } else {
                    CardTicket(event, state, onIntent, Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp))
                    CardSections(event, state, onIntent, follow)
                }
                // Очима організатора (превʼю OrgDetail): зала, запити, питання, чат, відгуки, деталі, керування.
                if (state.screen.organizer) Column(
                    Modifier.padding(horizontal = Spacing.page).padding(top = Spacing.section),
                    verticalArrangement = Arrangement.spacedBy(Spacing.section)
                ) {
                    event.gathering?.let { OrgPeople(state, it, onIntent) }
                    GatherBlock(state, event, onIntent)
                    state.screen.companionOf?.let { parent ->
                        GroupedRows {
                            LinkRow(PoruchIcons.social, stringResource(R.string.companion_parent, TitleRules.display(parent.title)), onClick = { onIntent(DetailIntent.OpenEvent(parent.id)) })
                        }
                    }
                    if (state.screen.requests.isNotEmpty()) OrgRequests(
                        state, onIntent, { highlight.value }, Modifier.onGloballyPositioned { requestsTop = it.positionInRoot().y }
                    )
                    if (state.screen.questionsWithoutRequests.isNotEmpty()) OrgQuestions(state, onIntent)
                    if (state.screen.hasChat) OrgChat(state, onIntent)
                    if (event.gathering?.hasContact == true) ContactSection(onIntent)
                    if (state.screen.ended && !state.screen.cancelled) OrgRatings(state)
                    event.gathering?.let { OrgFacts(event, it) }
                    event.activePromo(kotlin.time.Clock.System.now())?.let { PromoRow(event, it) { onIntent(DetailIntent.PromoCopied) } }
                    if (!state.screen.cancelled && !state.screen.ended) OrgManage(state, onIntent)
                }
            }
        }
        DetailTopBar(event, state, scroll, onIntent, saves) {
            toast = if (state.screen.saved) R.string.detail_unsaved_toast else R.string.detail_saved_toast
            saves++
            onIntent(DetailIntent.ToggleSaved)
        }
        if (!state.screen.organizer) Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .windowInsetsBottomHeight(WindowInsets.navigationBars.add(WindowInsets(bottom = 100.dp)))
                .background(Brush.verticalGradient(listOf(colors.canvas.copy(alpha = 0f), colors.canvas)))
        )
        SaveToast(toast, Modifier.align(Alignment.BottomCenter).padding(bottom = barHeight + Spacing.sm))
        StickyAction(
            state, event,
            Modifier.align(Alignment.BottomCenter).onSizeChanged { barHeight = with(density) { it.height.toDp() } },
            onIntent
        )
        AnimatedVisibility(
            state.boughtPrompt, Modifier.align(Alignment.BottomCenter).padding(bottom = barHeight),
            enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()
        ) { BoughtCard(state.screen.saved, onIntent, onAddTicket = { addTicket("bought") }) }
        // Без відповіді за 10 с картка зникає сама.
        if (state.boughtPrompt) LaunchedEffect(Unit) { delay(10_000); onIntent(DetailIntent.BoughtPromptAnswered(false)) }
        CoachMarks(
            listOf(CoachTip.COMPANION, CoachTip.INVITE),
            enabled = state.screen.canSeekCompany || (state.screen.canInvite && state.screen.signedIn)
        )
    }
    // До картки людини: вона відкривається над шторкою.
    state.sheet?.let { CardSheets(it, event, state, onIntent, follow, addTicket) }
    if (state.confirmingBlock) PoruchConfirmSheet(
        title = stringResource(R.string.block_user_title),
        message = stringResource(R.string.block_user_body),
        confirmLabel = stringResource(R.string.block_confirm),
        dismissLabel = stringResource(R.string.close),
        onConfirm = { onIntent(DetailIntent.BlockOrganizer) },
        onDismiss = { onIntent(DetailIntent.ConfirmBlock(false)) },
        tone = colors.danger
    )
    if (state.confirmingContact) state.screen.contactUrl?.let { url ->
        PoruchConfirmSheet(
            title = stringResource(R.string.contact_confirm_title),
            message = stringResource(R.string.contact_confirm_body, ContactRules.host(url)),
            confirmLabel = stringResource(R.string.contact_confirm_open),
            dismissLabel = stringResource(R.string.close),
            onConfirm = { onIntent(DetailIntent.OpenContact) },
            onDismiss = { onIntent(DetailIntent.ConfirmContact(false)) }
        )
    }
    state.reporting?.let { target -> ReportSheet(target, onIntent) }
    if (state.seekingCompany) CompanionSheet(event, state.screen.mutating, onIntent)
    if (state.confirmingPayTerms) PoruchConfirmSheet(
        title = stringResource(R.string.pay_terms_title),
        message = listOfNotNull(
            stringResource(R.string.pay_terms_body), stringResource(R.string.pay_terms_direct),
            refundText(state.screen.room?.refundPolicy), stringResource(R.string.pay_terms_doubt)
        ).joinToString("\n\n"),
        confirmLabel = stringResource(R.string.pay_terms_agree),
        dismissLabel = stringResource(R.string.cancel),
        onConfirm = { onIntent(DetailIntent.PayTermsAnswered(true)) },
        onDismiss = { onIntent(DetailIntent.PayTermsAnswered(false)) }
    )
    if (state.askingBirthDate) {
        val limited = state.screen.room?.let { it.minAge > SafetyRules.MIN_SIGNUP_AGE || it.maxAge != null } == true
        BirthDateSheet(
            null, { onIntent(DetailIntent.DeclareBirthDate(null)) },
            title = stringResource(if (limited) R.string.age_date_title else R.string.confirm_age_title),
            body = stringResource(if (limited) R.string.age_date_body else R.string.birth_date_hint),
            confirm = stringResource(R.string.age_date_continue)
        ) { onIntent(DetailIntent.DeclareBirthDate(it)) }
    }
    state.movingMeet?.let { from ->
        val parent = state.screen.companionOf
        val start = parent?.startsAt
        if (parent != null && start != null) MeetTimeSheet(event, parent, start, from, state.screen.mutating, onIntent)
    }
    state.screen.person?.let { person ->
        val request = state.screen.organizer && state.screen.requests.any { it.userId == person.userId }
        PersonSheet(
            person, isMe = person.userId == state.screen.userId,
            onDismiss = { onIntent(DetailIntent.ClosePerson) },
            onBlock = { onIntent(DetailIntent.BlockPerson(person.userId)) },
            onReport = { onIntent(DetailIntent.ReportPerson(person.userId)) },
            follow = FollowAction(person.userId in state.screen.followedOrganizers) {
                onIntent(DetailIntent.ToggleFollowPerson(person.userId, person.profile?.name.orEmpty()))
            }
        ) { sheet ->
            if (state.screen.canWriteTo(person.userId)) SecondaryButton(
                stringResource(R.string.person_write), { sheet.close { onIntent(DetailIntent.OpenQuestion(person.userId)) } },
                Modifier.fillMaxWidth()
            )
            if (request) {
                Text(stringResource(R.string.person_request), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    SecondaryButton(
                        stringResource(R.string.decline), { sheet.close { onIntent(DetailIntent.DeclineRequest(person.userId)) } },
                        Modifier.weight(1f), enabled = !state.screen.mutating
                    )
                    PrimaryButton(
                        stringResource(if (state.screen.payOnline) R.string.approve_paid else R.string.approve), { sheet.close { onIntent(DetailIntent.ApproveRequest(person.userId)) } },
                        Modifier.weight(1f), enabled = !state.screen.mutating
                    )
                }
            }
        }
    }
}

/**
 * Корінець-панель (превʼю v3): папір над сторінкою з перфорацією зверху. Ліворуч — ціна чи «Місце ваше» і пояснення,
 * праворуч — чат і головна дія. Виїжджає знизу пружиною при вході.
 */
@Composable
internal fun StickyAction(
    state: DetailState, event: Event, modifier: Modifier, onIntent: (DetailIntent) -> Unit
) {
    val colors = Poruch.colors
    // Від 1,3 підпис і кнопки — одне під одним: поруч ціна ставала стовпчиком літер.
    val stacked = LocalDensity.current.fontScale >= 1.3f
    val reduced = Poruch.reducedMotion
    val away = remember { Animatable(if (reduced) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (reduced) return@LaunchedEffect
        delay(260)
        away.animateTo(0f, tween(700, easing = Motion.springy))
    }
    val shape = RoundedCornerShape(24.dp)
    val line = colors.hairline
    Box(
        modifier.fillMaxWidth().navigationBarsPadding().padding(start = 10.dp, end = 10.dp, bottom = 12.dp)
            .graphicsLayer { translationY = size.height * 1.3f * away.value }
            .shadow(24.dp, shape, clip = false, ambientColor = colors.shadowSpot, spotColor = colors.shadowSpot)
            .background(colors.surfaceRaised, shape)
            .then(if (colors.dark) Modifier.border(1.dp, colors.hairline, shape) else Modifier)
            .drawBehind {
                val dot = 3.dp.toPx()
                perforation(line, Offset(22.dp.toPx(), 7.dp.toPx()), Offset(size.width - 22.dp.toPx(), 7.dp.toPx()), dot)
            }
            .padding(start = 18.dp, end = 14.dp, top = 20.dp, bottom = 16.dp)
    ) {
        val labels = @Composable { modifier: Modifier ->
            if (state.screen.organizer) Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                state.screen.seats?.let { SeatDots(it, genrePaint(event.category), size = SeatSize.Tiny, free = colors.inkTertiary) }
                Text(state.screen.orgBar.text(), style = heavy(20f, 22f), color = colors.ink)
            } else BarSummary(event, state, onIntent, modifier)
        }
        val actions = @Composable { modifier: Modifier ->
            if (state.screen.organizer) Row(modifier) {
                OrgAction(state, onIntent, if (stacked) Modifier.weight(1f) else Modifier.widthIn(min = 150.dp))
            } else Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.screen.hasChat && state.screen.room != null) ChatSquare { onIntent(DetailIntent.OpenChat) }
                BarAction(state, onIntent, if (stacked) Modifier.weight(1f) else Modifier)
            }
        }
        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            labels(Modifier.fillMaxWidth())
            actions(Modifier.fillMaxWidth())
        } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            labels(Modifier.weight(1f))
            actions(Modifier)
        }
    }
}

@Composable
private fun ChatSquare(onClick: () -> Unit) {
    val colors = Poruch.colors
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.size(52.dp).clip(shape).background(colors.canvas).border(1.dp, colors.hairline, shape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(PoruchIcons.chat, stringResource(R.string.detail_chat), Modifier.size(22.dp), tint = colors.ink) }
}

/** Велике слово й під ним — звідки квитки чи скільки місць. Афіша відкриває шторку продавців, ціна зустрічі — як платити. */
@Composable
private fun BarSummary(event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit, modifier: Modifier) {
    val colors = Poruch.colors
    val screen = state.screen
    val title = screen.guestBar?.text()
    val sub = barSub(state)
    val paid = screen.room?.price != null && !screen.ended && !screen.cancelled
    val opens = screen.hasTicketsCard || screen.canAddTicket || screen.myTickets.isNotEmpty()
    var payShown by remember { mutableStateOf(false) }
    val hint = stringResource(if (paid) R.string.pay_info_a11y else R.string.listing_price_label)
    Box(modifier) {
        Column(
            Modifier.fillMaxWidth().then(
                if (paid || opens) Modifier.clickable(role = Role.Button, onClickLabel = hint, interactionSource = null, indication = null) {
                    if (paid) payShown = true else onIntent(DetailIntent.ShowSheet(CardSheet.TICKETS))
                } else Modifier
            ).semantics(mergeDescendants = true) {}.heightIn(min = 44.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
        ) {
            title?.let { Text(it, style = heavy(22f, 24f), color = colors.ink) }
            // «Подію скасовано» вже у великому слові — двічі не пишемо.
            if (sub.isNotEmpty() && sub != title) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                val ink = if (event.isCalledOff) colors.danger else colors.inkSecondary
                Text(sub, Modifier.weight(1f, fill = false), style = PoruchType.caption, color = ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (paid) Icon(PoruchIcons.info, null, Modifier.size(15.dp), tint = ink)
                else if (opens) Icon(PoruchIcons.chevronDown, null, Modifier.size(14.dp).rotate(180f), tint = ink)
            }
        }
        // Якір без розміру вгорі: спливає над панеллю, а не поверх кнопки.
        if (payShown) Box(Modifier.align(Alignment.TopStart)) {
            Popup(
                Alignment.BottomStart, IntOffset(0, -with(LocalDensity.current) { 28.dp.roundToPx() }),
                onDismissRequest = { payShown = false }, properties = PopupProperties(focusable = true)
            ) {
                Text(
                    screen.room?.let { payInfo(it) }.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = colors.ink,
                    modifier = Modifier.widthIn(max = 280.dp).shadow(12.dp, RoundedCornerShape(14.dp))
                        .background(colors.surface, RoundedCornerShape(14.dp)).padding(Spacing.lg)
                )
            }
        }
    }
}

@Composable
private fun payInfo(room: Gathering): String = when {
    room.payOnline -> listOfNotNull(stringResource(R.string.price_pay_online_hint), refundText(room.refundPolicy)).joinToString(" ")
    room.prepay -> stringResource(R.string.price_prepay_hint)
    else -> stringResource(R.string.price_pay_hint)
}

/** Одна дія на стан: повернути, показати свій, купити чи записатись. */
@Composable
private fun BarAction(state: DetailState, onIntent: (DetailIntent) -> Unit, modifier: Modifier) {
    val screen = state.screen
    val listing = screen.listing
    when {
        screen.refundable && listing != null -> TicketButton(stringResource(R.string.card_refund), {
            onIntent(listing.sellers.singleOrNull()?.let { DetailIntent.OpenSeller(it, "refund") } ?: DetailIntent.ShowSheet(CardSheet.TICKETS))
        }, modifier)
        screen.guestBar == DetailBar.OwnTicket -> TicketButton(stringResource(R.string.wallet_show), {
            screen.myTickets.singleOrNull()?.let { WalletUi.shown = it.id } ?: onIntent(DetailIntent.ShowSheet(CardSheet.TICKETS))
        }, modifier)
        screen.action != DetailAction.NONE && screen.action != DetailAction.CANCELLED -> PrimaryAction(state, onIntent, modifier)
    }
}

/** Велике слово панелі: «Місце ваше», ціна чи «Безкоштовно». Null — лише пояснення. */
@Composable
private fun DetailBar.text(): String = when (this) {
    DetailBar.Cancelled -> stringResource(R.string.cancelled)
    DetailBar.Yours -> stringResource(R.string.detail_bar_yours)
    DetailBar.OwnTicket -> stringResource(R.string.wallet_yours_one)
    DetailBar.Free -> stringResource(R.string.entry_free)
    is DetailBar.Price -> stringResource(R.string.price_value, EventRules.formatPrice(amount))
    is DetailBar.PriceFrom -> stringResource(R.string.listing_price_from, hryvnia(amount))
    DetailBar.PriceAtSource -> stringResource(R.string.listing_price_unknown)
}

@Composable
private fun barSub(state: DetailState): String {
    val screen = state.screen
    val listing = screen.listing
    if (listing != null) {
        if (screen.guestBar == null || screen.cancelled || screen.ended || listing.isWithdrawn || screen.sessionStarted) return stickyHint(state)
        if (screen.guestBar == DetailBar.OwnTicket) screen.myTickets.firstOrNull()?.let { ticketSeats(it) }?.let { return it }
        val live = listing.sellers.count { it.live }
        return if (live > 1) pluralStringResource(R.plurals.card_sellers, live, live)
        else if (listing.fromInstagram || listing.byOrganizer) listing.badge() else listing.sourceName
    }
    val room = screen.room ?: return stickyHint(state)
    return when {
        screen.cancelled || screen.ended || screen.organizer -> stickyHint(state)
        room.joined -> stringResource(R.string.detail_bar_reminder)
        room.awaitingApproval || (room.approvalRequired && !room.joined) -> stickyHint(state)
        room.isFull -> stringResource(R.string.detail_seats_queue_next).replaceFirstChar { it.uppercase() }
        // Платній досить «Оплата на зустрічі»: місця вже показує плитка «Хто йде».
        room.price != null -> payWhenText(room)
        else -> pluralStringResource(R.plurals.detail_bar_free, room.seatsLeft, room.seatsLeft, room.capacity)
    }
}

/** «Збережено в «Мої події»» на 2,2 с над панеллю. */
@Composable
private fun SaveToast(text: Int?, modifier: Modifier) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    AnimatedVisibility(
        text != null, modifier.padding(horizontal = 24.dp),
        enter = fadeIn(Motion.quick(reduced)) + slideInVertically(if (reduced) snap() else tween(400, easing = Motion.springy)) { it / 3 },
        exit = fadeOut(Motion.quick(reduced))
    ) {
        var last by remember { mutableStateOf(text ?: R.string.detail_saved_toast) }
        if (text != null) last = text
        Row(
            Modifier.fillMaxWidth().shadow(12.dp, RoundedCornerShape(16.dp)).background(colors.ink, RoundedCornerShape(16.dp))
                .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(PoruchIcons.check, null, Modifier.size(18.dp), tint = colors.canvas)
            Text(stringResource(last), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.canvas)
        }
    }
}

private const val TOAST_MS = 2_200L

@Composable
internal fun PrimaryAction(state: DetailState, onIntent: (DetailIntent) -> Unit, modifier: Modifier = Modifier) {
    val action = state.screen.action
    val busy = state.screen.mutating
    when {
        state.screen.opensPaymentChat -> TicketButton(
            stringResource(R.string.pay_chat_open), { onIntent(DetailIntent.OpenQuestion()) }, modifier, icon = PoruchIcons.chat, outline = true
        )
        action == DetailAction.ORGANIZER -> when {
            state.screen.shareMode == ShareMode.PROMOTE -> TicketButton(
                stringResource(R.string.share_promote), { onIntent(DetailIntent.ThreadsPost) }, modifier,
                enabled = state.detailed, icon = PoruchIcons.share
            )
            state.screen.canInvite -> TicketButton(
                stringResource(R.string.share_friend), { onIntent(DetailIntent.Share) }, modifier,
                loading = state.inviting, icon = PoruchIcons.personAdd
            )
            else -> TicketButton(stringResource(R.string.share), { onIntent(DetailIntent.Share) }, modifier, icon = PoruchIcons.share)
        }
        // Зелене «Ви йдете» — це й вихід: що станеться, каже підпис дії для TalkBack.
        action == DetailAction.LEAVE -> TicketButton(
            stringResource(R.string.going), { onIntent(DetailIntent.PrimaryAction) }, modifier, icon = PoruchIcons.check,
            going = true, enabled = !busy, onClickLabel = stringResource(R.string.leave)
        )
        action in STAMPED -> TicketButton(
            stringResource(action.label), { onIntent(DetailIntent.PrimaryAction) }, modifier, outline = true,
            enabled = action.isEnabled && !busy
        )
        else -> TicketButton(
            stringResource(
                when {
                    action == DetailAction.JOIN -> R.string.detail_go
                    action == DetailAction.TICKETS && state.screen.event?.listing?.fromInstagram == true -> R.string.listing_announcement
                    action == DetailAction.TICKETS && state.screen.event?.listing?.fromVenueSite == true -> R.string.place_card_site
                    else -> action.label
                }
            ), { onIntent(DetailIntent.PrimaryAction) },
            modifier, enabled = action.isEnabled && !busy, loading = busy
        )
    }
}

@Composable
internal fun stickyHint(state: DetailState): String {
    if (state.screen.cancelled) return stringResource(R.string.cancelled)
    state.screen.listing?.let { listing ->
        return when {
            listing.state == ListingState.POSTPONED -> stringResource(R.string.state_postponed_summary)
            listing.isWithdrawn -> stringResource(R.string.state_unknown)
            state.screen.ended -> stringResource(R.string.event_ended)
            state.screen.sessionStarted -> stringResource(R.string.session_started_hint)
            listing.isOpenEntry -> stringResource(R.string.listing_open_entry)
            listing.hasSource || listing.priceMin != null -> listingPrice(listing)
            else -> stringResource(R.string.listing_hint_no_link)
        }
    }
    val room = state.screen.room ?: return ""
    return when {
        state.screen.ended -> stringResource(R.string.event_ended)
        room.awaitingApproval -> stringResource(if (room.payOnline) R.string.pay_waiting_hint else R.string.request_pending_hint)
        room.approvalRequired && !room.joined && !state.screen.organizer -> stringResource(R.string.approval_guest_hint)
        room.isFull && !room.joined && !state.screen.organizer -> stringResource(R.string.waitlist_hint)
        else -> stringResource(R.string.seats, room.seatsLeft)
    }.let { hint ->
        val payWhen = payWhenText(room).replaceFirstChar { it.lowercase() }
        // Ціна першою, як на квитку в стрічці; після кінця — без неї.
        room.price?.takeIf { !state.screen.ended }?.let { stringResource(R.string.price_value, EventRules.formatPrice(it)) + ", " + payWhen + " · " + hint } ?: hint
    }
}

internal val DetailAction.label: Int
    get() = when (this) {
        DetailAction.JOIN -> R.string.join
        DetailAction.LEAVE -> R.string.leave
        DetailAction.JOIN_WAITLIST -> R.string.join_waitlist
        DetailAction.LEAVE_WAITLIST -> R.string.leave_waitlist
        DetailAction.REQUEST -> R.string.request_join
        DetailAction.REQUESTED -> R.string.request_pending
        DetailAction.ORGANIZER -> R.string.you_organize
        DetailAction.TICKETS -> R.string.listing_tickets
        DetailAction.CANCELLED, DetailAction.NONE -> R.string.cancelled
    }
