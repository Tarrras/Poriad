package app.poruch.android.feature.mine

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.feature.wallet.TicketsSection
import app.poruch.android.feature.wallet.WalletUi
import app.poruch.android.feature.detail.RatingSheet
import app.poruch.android.feature.trip.SavedTripTicket
import app.poruch.android.platform.openInMaps
import app.poruch.android.ui.*
import app.poruch.domain.GoingAction
import app.poruch.domain.Countdown
import app.poruch.domain.Event
import app.poruch.domain.EventCategory
import app.poruch.domain.EventRating
import app.poruch.domain.FollowRules
import app.poruch.domain.Gathering
import app.poruch.domain.JoinRequest
import app.poruch.domain.MyEventsBoard
import app.poruch.domain.MyEventsGroup
import app.poruch.domain.MyEventsRules
import app.poruch.domain.MyEventsSection
import app.poruch.domain.MyEventsTab
import app.poruch.domain.RatingRules
import app.poruch.domain.SavedTrip
import app.poruch.domain.SeatLayout
import app.poruch.domain.ShareMode
import app.poruch.domain.WalletTicket
import app.poruch.shared.MyEventsScreenState
import kotlin.time.Clock
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.State
import androidx.compose.ui.platform.LocalResources

@Composable
fun MyEventsScreen(state: MyEventsState, remindable: Boolean, onIntent: (MyEventsIntent) -> Unit) {
    val reduced = Poruch.reducedMotion
    val list = rememberLazyListState()
    // Розріз роздається справа: новий вміст заходить на 28 dp і проявляється, старий зникає одразу. Перший показ не рухається.
    val last = remember { arrayOf(state.tab) }
    val dealt = remember(state.tab) { (last[0] != state.tab).also { last[0] = state.tab } }
    val enter = remember(state.tab) { Animatable(if (dealt && !reduced) 0f else 1f) }
    LaunchedEffect(enter) {
        // Вкладку перемкнули не чипом (доданий квиток), коли шапка вже проїхала.
        if (dealt && list.firstVisibleItemIndex > 0) list.scrollToItem(0)
        enter.animateTo(1f, spring(0.75f, Spring.StiffnessLow))
    }
    PullToRefresh(
        state.refreshing, { onIntent(MyEventsIntent.Refresh) }, Modifier.fillMaxSize().background(Poruch.colors.canvas), underStatusBar = true
    ) {
        LazyColumn(
            Modifier.fillMaxSize(), list, contentPadding = tabBarClearancePadding(), verticalArrangement = Arrangement.spacedBy(ROW_GAP)
        ) {
            // Шапка їде разом зі списком: на великому шрифті чи впоперек квитки поїздок не лишили б йому місця.
            item(key = "header") { Header(state, remindable, onIntent) }
            content(state, Modifier.graphicsLayer { translationX = (1f - enter.value) * 28.dp.toPx(); alpha = enter.value.coerceIn(0f, 1f) }, onIntent)
        }
        StatusBarBand()
    }
    state.rating?.let { event ->
        val mine = state.screen.myRatings[event.id]?.let { EventRating(it, null, "", true) }
        val follow = event.organizerId?.let { FollowRules.followOnRating(it in state.screen.followedOrganizers, mine != null) }
        RatingSheet(
            event,
            mine,
            state.screen.mutating,
            follow,
            { onIntent(MyEventsIntent.DismissRating) }) { score, comment, tags, following ->
            onIntent(MyEventsIntent.Rate(event.id, score, comment, tags, following))
        }
    }
}

@Composable
private fun Header(state: MyEventsState, remindable: Boolean, onIntent: (MyEventsIntent) -> Unit) = Column(
    Modifier.statusBarsPadding().padding(top = Spacing.xl, bottom = Spacing.md - ROW_GAP), verticalArrangement = Arrangement.spacedBy(Spacing.lg)
) {
    Text(
        stringResource(R.string.my_events), Modifier.padding(horizontal = Spacing.page).semantics { heading() },
        style = heavy(40f, 40f, -0.8f), color = Poruch.colors.ink
    )
    SavedTrips(state.trips, remindable) { onIntent(MyEventsIntent.OpenTrip(it)) }
    val chips = if (state.screen.signedIn) MyEventsTab.entries else MyEventsTab.guest
    if (chips.size > 1) Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.page),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        chips.forEach { tab ->
            PoruchChip(
                stringResource(tab.label),
                state.tab == tab,
                { onIntent(MyEventsIntent.PickTab(tab)) },
                badge = when (tab) {
                    MyEventsTab.GOING -> state.screen.board.goingBadge
                    MyEventsTab.ORGANIZING -> state.screen.board.organizingBadge
                    MyEventsTab.SAVED, MyEventsTab.TICKETS -> 0
                }
            )
        }
    }
}

/** Збережені поїздки над вкладками. Кілька — стрічкою вбік: стосом вони відсунули б вкладки за край екрана. */
@Composable
private fun SavedTrips(trips: List<MineTrip>, remindable: Boolean, onOpen: (SavedTrip) -> Unit) {
    if (trips.isEmpty()) return
    BoxWithConstraints {
        val width = (maxWidth - Spacing.page * 2) * if (trips.size == 1) 1f else 0.88f
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.page).height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            trips.forEach { (saved, remindsAt) ->
                key(saved.trip.event.id) {
                    SavedTripTicket(saved, remindsAt.takeIf { remindable }, Modifier.width(width).fillMaxHeight()) { onOpen(saved) }
                }
            }
        }
    }
}

/** Вміст вкладки — елементи того самого списку, що й шапка; [enter] — його заїзд. */
private fun LazyListScope.content(state: MyEventsState, enter: Modifier, onIntent: (MyEventsIntent) -> Unit) {
    val tab = state.tab
    val screen = state.screen
    val board = screen.board
    val sections = board.sections(tab)
    fun whole(content: @Composable () -> Unit) = item(key = "whole:$tab") { Box(enter) { content() } }
    if (tab == MyEventsTab.TICKETS) return whole { TicketsSection(screen.tickets, screen.pastTickets, category = screen::categoryOf) }
    if (!screen.signedIn && board.savedAhead == 0) return whole {
        EmptyState(
            PoruchIcons.ticket,
            stringResource(R.string.guest_empty),
            stringResource(R.string.guest_saved_hint),
            Modifier.padding(top = Spacing.section),
            stringResource(R.string.login),
            { onIntent(MyEventsIntent.SignIn) }
        )
    }
    if (sections.isEmpty()) return whole {
        if (screen.offline && screen.myEvents.isEmpty()) OfflineState(
            stringResource(R.string.offline_mine_hint),
            actionLabel = stringResource(R.string.try_again), onAction = { onIntent(MyEventsIntent.Refresh) }
        )
        else if (screen.loading) Box(
            Modifier
                .fillMaxWidth()
                .padding(Spacing.section),
            contentAlignment = Alignment.Center
        ) { PoruchLoader() }
        else Empty(tab, onIntent)
    }
    val row = enter.padding(horizontal = Spacing.page)
    // Рядки секції — окремі items із проміжком ROW_GAP; між блоками — Spacing.xxl, добираємо відступом зверху.
    var blocks = 0
    fun block(key: String, content: @Composable () -> Unit) {
        val top = if (blocks++ == 0) Spacing.sm else Spacing.xxl - ROW_GAP
        item(key = key) { Box(row.padding(top = top)) { content() } }
    }
    val nothingAhead = board.nothingAhead(tab)
    if (screen.offline) block("offline") { OfflineNote() }
    if (!screen.signedIn) block("guest") { GuestNote { onIntent(MyEventsIntent.SignIn) } }
    if (nothingAhead) block("ahead") { AheadCard(tab, onIntent) }
    val hero = board.hero(tab)
    sections.forEach { section ->
        val events = section.events
        val lead = events.firstOrNull()?.takeIf { it.id == hero }
        val rest = if (lead == null) events else events.drop(1)
        if (lead != null) block("panel:${lead.id}") {
            val unread = screen.unread[lead.id] ?: 0
            if (tab == MyEventsTab.ORGANIZING) {
                val declining = state.declining
                OrganizerPanel(
                    lead, unread, screen.queueOf(lead.id),
                    screen.requestsFor(lead.id).filter { !(declining?.eventId == it.eventId && declining.userId == it.userId) },
                    declining?.takeIf { it.eventId == lead.id },
                    screen.mutating, screen.shareMode(lead.id), onIntent
                )
            } else GoingPanel(lead, screen.tickets.firstOrNull { it.eventId == lead.id }, unread, onIntent)
        }
        val group = section.group.name
        if (section.group == MyEventsGroup.PAST) {
            val shown = if (state.allPast) rest else rest.take(MyEventsRules.PAST_PREVIEW)
            block("past") { MineHeading(stringResource(R.string.section_past)) }
            items(shown, key = { "$group:${it.id}" }) { Box(row) { PastItem(it, state, tab, onIntent) } }
            if (rest.size > shown.size) item(key = "past:more") {
                Box(row) { GhostButton(stringResource(R.string.show_all_past, rest.size), { onIntent(MyEventsIntent.ShowAllPast) }) }
            }
        } else if (rest.isNotEmpty()) {
            block(group) { MineHeading(stringResource(if (lead != null) R.string.section_next else section.group.title)) }
            items(rest, key = { "$group:${it.id}" }) { Box(row) { RowItem(it, state, tab, onIntent) } }
        }
    }
    if (tab == MyEventsTab.ORGANIZING && !nothingAhead) block("create") {
        CreateEventCard(
            stringResource(R.string.home_create_title),
            stringResource(R.string.create_banner_subtitle),
            { onIntent(MyEventsIntent.CreateEvent) }
        )
    }
}

private val MyEventsGroup.title: Int
    get() = when (this) {
        MyEventsGroup.TODAY -> R.string.section_today
        MyEventsGroup.THIS_WEEK -> R.string.section_this_week
        MyEventsGroup.LATER -> R.string.section_later
        MyEventsGroup.PAST -> R.string.section_past
        MyEventsGroup.UPCOMING -> R.string.section_next
    }

@Composable
private fun GuestNote(onSignIn: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onSignIn),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.guest_saved_note), Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium, color = Poruch.colors.inkSecondary
        )
        Text(stringResource(R.string.login), style = MaterialTheme.typography.labelLarge, color = Poruch.colors.ink)
    }
}

private val MyEventsTab.label: Int
    get() = when (this) {
        MyEventsTab.GOING -> R.string.tab_going
        MyEventsTab.ORGANIZING -> R.string.organizing
        MyEventsTab.SAVED -> R.string.saved
        MyEventsTab.TICKETS -> R.string.wallet_title
    }

@Composable
private fun AheadCard(tab: MyEventsTab, onIntent: (MyEventsIntent) -> Unit) {
    if (tab == MyEventsTab.ORGANIZING) CreateEventCard(
        stringResource(R.string.home_create_title),
        stringResource(R.string.home_create_subtitle),
        { onIntent(MyEventsIntent.CreateEvent) }
    ) else CreateEventCard(
        stringResource(R.string.going_nothing_ahead_title),
        stringResource(R.string.going_nothing_ahead_text),
        { onIntent(MyEventsIntent.FindNearby) },
        icon = PoruchIcons.map
    )
}

@Composable
private fun Empty(tab: MyEventsTab, onIntent: (MyEventsIntent) -> Unit) {
    val modifier = Modifier.padding(top = Spacing.section)
    when (tab) {
        MyEventsTab.GOING -> EmptyState(
            PoruchIcons.calendar,
            stringResource(R.string.going_empty_title),
            stringResource(R.string.going_empty_text),
            modifier,
            stringResource(R.string.find_nearby),
            { onIntent(MyEventsIntent.FindNearby) }
        )

        MyEventsTab.ORGANIZING -> EmptyState(
            PoruchIcons.sparkle,
            stringResource(R.string.organizing_empty_title),
            stringResource(R.string.organizing_empty_text),
            modifier,
            stringResource(R.string.create),
            { onIntent(MyEventsIntent.CreateEvent) }
        )

        MyEventsTab.SAVED -> EmptyState(
            PoruchIcons.bookmark,
            stringResource(R.string.saved_empty_title),
            stringResource(R.string.saved_empty_text),
            modifier,
            stringResource(R.string.find_nearby),
            { onIntent(MyEventsIntent.FindNearby) }
        )

        MyEventsTab.TICKETS -> Unit
    }
}

/** Відлік у реченні TalkBack читається вже в `semantics`, без перескладання панелі. */
@Composable
private fun panelLabel(event: Event, countdown: State<Countdown?>, vararg extra: String?): () -> String {
    val cancelled = if (event.isCancelled) stringResource(R.string.cancelled_short) else null
    val base = ticketA11yLabel(event)
    val res = LocalResources.current
    return { a11yWith(base, cancelled, countdown.value?.let { countdownText(res, it) }, *extra) }
}

@Composable
private fun GoingPanel(event: Event, ticket: WalletTicket?, unread: Int, onIntent: (MyEventsIntent) -> Unit) {
    val context = LocalContext.current
    val countdown = rememberCountdown(event, withinDays = Countdown.TICKET_DAYS)
    MinePanel(PanelTone.Violet, countdown) {
        PanelTicket(
            event, ticket?.let { stringResource(R.string.mine_wallet_tag) }, panelLabel(event, countdown),
            { onIntent(MyEventsIntent.OpenEvent(event.id)) }
        ) {
            if (event.isCancelled) TicketStamp(stringResource(R.string.cancelled_short), BadgeTone.Danger, modifier = Modifier.padding(top = 10.dp))
            else if (event.listing == null && event.gathering?.joined != true) eventState(event)?.let { (text, tone) ->
                Box(Modifier.padding(top = 10.dp)) { StatusBadge(text, tone) }
            }
        }
        // Які дві дії — `MyEventsRules.goingActions`; тут лише підпис і дія.
        val actions = MyEventsRules.goingActions(event, ticket != null)
        if (actions.isNotEmpty()) PanelActions { modifier ->
            actions.forEachIndexed { i, action ->
                when (action) {
                    GoingAction.TICKET -> PanelButton(stringResource(R.string.wallet_show), { ticket?.let { WalletUi.shown = it.id } }, modifier, filled = i == 0)
                    GoingAction.ROUTE -> PanelButton(stringResource(R.string.rate_tag_route), { context.openInMaps(event) }, modifier, filled = i == 0)
                    GoingAction.CHAT -> PanelButton(
                        if (unread > 0) stringResource(R.string.chat_short_unread, unread) else stringResource(R.string.chat_short),
                        { onIntent(MyEventsIntent.OpenChat(event.id)) }, modifier, filled = i == 0
                    )
                }
            }
        }
    }
}

@Composable
private fun OrganizerPanel(
    event: Event,
    unread: Int,
    queue: Int,
    requests: List<JoinRequest>,
    declined: JoinRequest?,
    mutating: Boolean,
    share: ShareMode,
    onIntent: (MyEventsIntent) -> Unit
) {
    val countdown = rememberCountdown(event, withinDays = Countdown.TICKET_DAYS)
    val room = event.gathering
    val queued = room?.let { SeatLayout.of(it.attendeeCount, it.outside, it.capacity, queue) }?.takeIf { queue > 0 }
    var menu by remember(event.id) { mutableStateOf(false) }
    MinePanel(PanelTone.Blue, countdown) {
        Box {
            PanelTicket(
                event, stringResource(R.string.mine_you_gather), panelLabel(event, countdown, queued?.let { seatsSentence(it) }),
                { onIntent(MyEventsIntent.OpenEvent(event.id)) }, titleSize = 34f,
                onLongClick = if (event.isOwnMeetup) ({ menu = true }) else null
            ) {
                if (event.isCancelled) TicketStamp(stringResource(R.string.cancelled_short), BadgeTone.Danger, modifier = Modifier.padding(top = 14.dp))
                else if (room != null) PanelSeats(room, event, queue)
            }
            if (event.isOwnMeetup) ActionsMenu(menu, { menu = false }, listOf(stringResource(R.string.repeat_event) to { onIntent(MyEventsIntent.Repeat(event)) }))
        }
        if (declined != null) PanelDeclined(declined) { onIntent(MyEventsIntent.UndoDecline) }
        else requests.firstOrNull()?.let { request ->
            val payOnline = room?.payOnline == true
            PanelRequest(
                request, stringResource(if (payOnline) R.string.request_chat else R.string.approve), !mutating,
                { onIntent(MyEventsIntent.Decline(request)) }
            ) {
                onIntent(
                    if (payOnline) MyEventsIntent.OpenChat(event.id, request.userId)
                    else MyEventsIntent.Approve(event.id, request.userId)
                )
            }
        }
        val writeAll = stringResource(R.string.mine_write_all)
        PanelActions { modifier ->
            PanelButton(if (unread > 0) "$writeAll · $unread" else writeAll, { onIntent(MyEventsIntent.OpenChat(event.id)) }, modifier)
            PanelButton(
                stringResource(R.string.mine_link), { onIntent(MyEventsIntent.Share(event)) }, modifier, filled = false,
                description = stringResource(share.label)
            )
        }
    }
}

@Composable
private fun RowItem(event: Event, state: MyEventsState, tab: MyEventsTab, onIntent: (MyEventsIntent) -> Unit) {
    val colors = Poruch.colors
    val screen = state.screen
    val unread = screen.unread[event.id] ?: 0
    val organizing = tab == MyEventsTab.ORGANIZING
    val asks = if (organizing) screen.requestsFor(event.id).size else 0
    val room = event.gathering
    var menu by remember(event.id) { mutableStateOf(false) }
    val share = stringResource(screen.shareMode(event.id).label)
    val items = when {
        organizing -> listOfNotNull(
            (stringResource(R.string.repeat_event) to { onIntent(MyEventsIntent.Repeat(event)) }).takeIf { event.isOwnMeetup },
            share to { onIntent(MyEventsIntent.Share(event)) }
        )
        else -> emptyList()
    }
    val chat = if (unread > 0) stringResource(R.string.chat_short_unread, unread) else null
    val requests = if (asks > 0) pluralStringResource(R.plurals.join_requests, asks, asks) else null
    val label = ticketA11yLabel(event, listOfNotNull(chat, requests).joinToString(", ").ifBlank { null })
    val saved = tab == MyEventsTab.SAVED
    Box {
        MineRow(
            event, label, { onIntent(MyEventsIntent.OpenEvent(event.id)) },
            onLongClick = if (items.isNotEmpty()) ({ menu = true }) else null,
            saved = saved, onSave = if (saved) ({ onIntent(MyEventsIntent.Unsave(event.id)) }) else null
        ) {
            when {
                requests != null -> Text(requests, style = heavy(15f), color = colors.hot, maxLines = 1)
                organizing && room != null && room.capacity > 0 -> TakenBar(room, event)
                else -> {
                    // Як у превʼю: місце · стан або ціна; джерело афіші тут шум.
                    val stateText = if (event.isCancelled || event.listing == null) eventState(event, event.id in screen.waitlistedIds)?.first else null
                    val extra = stateText ?: event.listing?.let { listingPrice(it) } ?: peoplePrice(event)
                    Text(
                        listOfNotNull(chat, event.placeLabel.takeIf { it.isNotBlank() }, extra).joinToString(" · "),
                        style = PoruchType.descriptor.copy(fontSize = 13.sp), color = if (unread > 0) colors.hot else colors.inkSecondary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        ActionsMenu(menu, { menu = false }, items)
    }
}

@Composable
private fun PastItem(event: Event, state: MyEventsState, tab: MyEventsTab, onIntent: (MyEventsIntent) -> Unit) {
    val score = state.screen.myRatings[event.id]
    val rate = tab == MyEventsTab.GOING && score == null && RatingRules.canRate(event, Clock.System.now())
    val again = tab == MyEventsTab.ORGANIZING && event.isOwnMeetup
    val words = dateWords()
    val date = remember(event, words) { stubParts(event, words).second }
    val mine = score?.let { stringResource(R.string.my_score, it) }
    val note = listOfNotNull(date, mine).joinToString(" · ")
    val action = when {
        rate -> stringResource(R.string.rate_action) to { onIntent(MyEventsIntent.StartRating(event)) }
        again -> stringResource(R.string.repeat_event) to { onIntent(MyEventsIntent.Repeat(event)) }
        else -> null
    }
    PastCard(event, note, mine, action) { onIntent(MyEventsIntent.OpenEvent(event.id)) }
}

@Composable
internal fun countdownOverline(event: Event): String {
    val base = cardOverline(event, dateWords())
    val now = Clock.System.now()
    val start = event.startInstant
    if (start == null || event.hasStarted(now)) return base
    val minutes = (start - now).inWholeMinutes.toInt().coerceAtLeast(1)
    if (minutes >= MyEventsRules.COUNTDOWN_MAX_MINUTES) return base
    val left = if (minutes < 60) stringResource(
        R.string.countdown_minutes,
        minutes
    ) else stringResource(R.string.countdown_hours, minutes / 60)
    return "$base · ${left.uppercase()}"
}

@Composable
private fun ActionsMenu(expanded: Boolean, onDismiss: () -> Unit, items: List<Pair<String, () -> Unit>>) {
    val colors = Poruch.colors
    DropdownMenu(expanded, onDismiss, shape = Radius.md, containerColor = colors.surfaceRaised) {
        items.forEach { (label, action) ->
            DropdownMenuItem(
                { Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.ink) },
                { onDismiss(); action() }
            )
        }
    }
}

// Та сама умова, що на деталях: організатор тут — я.
private val ShareMode.label get() = if (this == ShareMode.PROMOTE) R.string.share_promote else R.string.share_friend

// Спільнотна подія, а не пошук компанії на афішу.

@Preview(heightDp = 900)
@Composable
private fun MineOrganizingPreview() = PoruchTheme(dark = true) {
    MyEventsScreen(MyEventsState(PREVIEW_SCREEN, MyEventsTab.ORGANIZING, tabChosen = true), remindable = true) {}
}

@Preview(heightDp = 900)
@Composable
private fun MineGoingDayPreview() = PoruchTheme(dark = false) {
    MyEventsScreen(MyEventsState(PREVIEW_SCREEN, MyEventsTab.GOING, tabChosen = true), remindable = true) {}
}

private fun previewEvent(id: String, title: String, category: EventCategory, at: String, address: String, room: Gathering) = Event(
    id = id, title = title, description = "", category = category, city = "Київ", address = address, startsAt = at,
    endsAt = at.replace("T19", "T22"), timeZone = "Europe/Kyiv", status = app.poruch.domain.EventStatus.PUBLISHED,
    latitude = 50.45, longitude = 30.52, gathering = room
)

private val PREVIEW_EVENTS = listOf(
    previewEvent(
        "org", "Скетчинг у кавʼярні", EventCategory.ART, "2027-03-21T19:00:00+02:00", "Андріївський узвіз, 2",
        Gathering("me", "Я", capacity = 8, attendeeCount = 8, joined = true, outside = 1)
    ),
    previewEvent(
        "run", "Пробіжка й кава після", EventCategory.SPORT, "2027-03-27T19:00:00+02:00", "Труханів острів",
        Gathering("me", "Я", capacity = 12, attendeeCount = 7, joined = true)
    ),
    previewEvent(
        "go", "Настолки в пʼятницю", EventCategory.GAMES, "2027-03-19T19:00:00+02:00", "вул. Ярославська, 12",
        Gathering("marta", "Марта", capacity = 8, attendeeCount = 6, joined = true)
    ),
    previewEvent(
        "jam", "Джем-сейшн у підвалі", EventCategory.MUSIC, "2026-12-05T19:00:00+02:00", "Поділ",
        Gathering("me", "Я", capacity = 10, attendeeCount = 9, joined = true)
    )
)

private val PREVIEW_REQUESTS = listOf(JoinRequest("org", "olia", "Оля К.", null, "2026-12-16T10:00:00Z"))

private val PREVIEW_SCREEN = MyEventsScreenState(
    board = MyEventsBoard(
        going = listOf(MyEventsSection(MyEventsGroup.UPCOMING, PREVIEW_EVENTS.filter { it.id == "go" })),
        organizing = listOf(
            MyEventsSection(MyEventsGroup.UPCOMING, PREVIEW_EVENTS.filter { it.id == "org" || it.id == "run" }),
            MyEventsSection(MyEventsGroup.PAST, PREVIEW_EVENTS.filter { it.id == "jam" })
        ),
        goingAhead = 1, organizingAhead = 2, requests = 1
    ),
    myEvents = PREVIEW_EVENTS, requests = PREVIEW_REQUESTS, queues = mapOf("org" to 2), signedIn = true
)

/** Проміжок між рядками секції. */
private val ROW_GAP = 10.dp
