package app.poruch.android.feature.mine

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.layout.BoxWithConstraints
import app.poruch.android.R
import app.poruch.android.feature.wallet.TicketsSection
import app.poruch.android.feature.detail.RatingSheet
import app.poruch.android.platform.openInMaps
import app.poruch.android.platform.shareEvent
import app.poruch.android.ui.*
import app.poruch.domain.Event
import app.poruch.domain.EventRating
import app.poruch.domain.FollowRules
import app.poruch.domain.JoinRequest
import app.poruch.domain.MyEventsGroup
import app.poruch.domain.MyEventsRules
import app.poruch.domain.MyEventsSection
import app.poruch.domain.MyEventsTab
import app.poruch.domain.RatingRules
import app.poruch.domain.ShareMode
import app.poruch.domain.ShareRules
import kotlin.time.Clock

@Composable
fun MyEventsScreen(state: MyEventsState, onIntent: (MyEventsIntent) -> Unit) {
    val colors = Poruch.colors
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.canvas)
    ) {
        Column(
            Modifier
                .statusBarsPadding()
                .padding(top = Spacing.xl, bottom = Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg)
        ) {
            Row(Modifier.padding(horizontal = Spacing.page), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(
                        stringResource(R.string.my_events),
                        style = PoruchType.brandDisplay,
                        color = colors.ink
                    )
                    if (state.screen.signedIn) Text(
                        subtitle(state), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary
                    )
                }
                IconPill(PoruchIcons.ticket, stringResource(R.string.wallet_title), selected = state.tab == MyEventsTab.TICKETS) {
                    onIntent(MyEventsIntent.ToggleTickets)
                }
            }
            val chips = (if (state.screen.signedIn) MyEventsTab.entries else MyEventsTab.guest).filter { it != MyEventsTab.TICKETS }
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
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + TabBarClearance
        if (state.tab == MyEventsTab.TICKETS) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = bottom)) {
            TicketsSection(state.screen.tickets, state.screen.pastTickets)
        } else if (!state.screen.signedIn && state.screen.board.savedAhead == 0) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            EmptyState(
                PoruchIcons.ticket,
                stringResource(R.string.guest_empty),
                stringResource(R.string.guest_saved_hint),
                Modifier.padding(top = Spacing.section),
                stringResource(R.string.login),
                { onIntent(MyEventsIntent.SignIn) }
            )
        } else PullToRefresh(
            state.refreshing,
            { onIntent(MyEventsIntent.Refresh) },
            Modifier.fillMaxSize()
        ) {
            val sections = state.screen.board.sections(state.tab)
            // Порожній стан теж прокручується: інакше потягу нема за що зачепитись.
            if (sections.isEmpty()) Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                if (state.screen.offline && state.screen.myEvents.isEmpty()) OfflineState(
                    stringResource(R.string.offline_mine_hint),
                    actionLabel = stringResource(R.string.try_again), onAction = { onIntent(MyEventsIntent.Refresh) }
                )
                else if (state.screen.loading) Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(Spacing.section),
                    contentAlignment = Alignment.Center
                ) { PoruchLoader() }
                else Empty(state.tab, onIntent)
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = Spacing.page, end = Spacing.page, top = Spacing.sm, bottom = bottom),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xxl)
                ) {
                    val nothingAhead = state.screen.board.nothingAhead(state.tab)
                    if (state.screen.offline) item(key = "offline") { OfflineNote() }
                    if (!state.screen.signedIn) item(key = "guest") { GuestNote { onIntent(MyEventsIntent.SignIn) } }
                    if (nothingAhead) item(key = "ahead") { AheadCard(state.tab, onIntent) }
                    items(sections, key = { it.group.name }) { Section(it, state, onIntent) }
                    if (state.tab == MyEventsTab.ORGANIZING && !nothingAhead) item(key = "create") {
                        CreateEventCard(
                            stringResource(R.string.home_create_title),
                            stringResource(R.string.create_banner_subtitle),
                            { onIntent(MyEventsIntent.CreateEvent) }
                        )
                    }
                }
            }
        }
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
private fun subtitle(state: MyEventsState): String {
    val b = state.screen.board
    val parts = buildList {
        when (state.tab) {
            MyEventsTab.GOING -> {
                if (b.goingAhead > 0) add(
                    pluralStringResource(
                        R.plurals.going_ahead,
                        b.goingAhead,
                        b.goingAhead
                    )
                )
                if (b.awaiting > 0) add(
                    pluralStringResource(
                        R.plurals.awaiting_reply,
                        b.awaiting,
                        b.awaiting
                    )
                )
            }

            MyEventsTab.ORGANIZING -> {
                if (b.organizingAhead > 0) add(
                    pluralStringResource(
                        R.plurals.organizing_ahead,
                        b.organizingAhead,
                        b.organizingAhead
                    )
                )
                if (b.requests > 0) add(
                    pluralStringResource(
                        R.plurals.join_requests,
                        b.requests,
                        b.requests
                    )
                )
            }

            MyEventsTab.SAVED -> {
                if (b.savedAhead > 0) add(
                    pluralStringResource(
                        R.plurals.saved_ahead,
                        b.savedAhead,
                        b.savedAhead
                    )
                )
                if (b.savedThisWeek > 0) add(
                    stringResource(
                        R.string.saved_this_week,
                        b.savedThisWeek
                    )
                )
            }

            MyEventsTab.TICKETS -> if (b.ticketsAhead > 0) add(pluralStringResource(R.plurals.tickets_ahead, b.ticketsAhead, b.ticketsAhead))
        }
    }
    return if (parts.isEmpty()) stringResource(R.string.my_events_subtitle) else parts.joinToString(
        " · "
    )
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

@Composable
private fun Section(
    section: MyEventsSection,
    state: MyEventsState,
    onIntent: (MyEventsIntent) -> Unit
) {
    val events = section.events
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        when (section.group) {
            MyEventsGroup.TODAY -> {
                Overline(R.string.section_today)
                GoingHero(events.first(), state.screen.unread[events.first().id] ?: 0, onIntent)
                Rows(events.drop(1), state, onIntent)
            }

            MyEventsGroup.UPCOMING -> if (state.tab == MyEventsTab.ORGANIZING) {
                Overline(R.string.section_nearest)
                val first = events.first()
                val declining = state.declining
                OrganizerPanel(
                    first,
                    state.screen.unread[first.id] ?: 0,
                    state.screen.requests.filter {
                        it.eventId == first.id && !(declining?.eventId == it.eventId && declining.userId == it.userId)
                    },
                    declining?.takeIf { it.eventId == first.id },
                    state.screen.mutating,
                    onIntent
                )
                if (events.size > 1) {
                    Overline(R.string.section_next, Modifier.padding(top = Spacing.lg))
                    Rows(events.drop(1), state, onIntent)
                }
            } else {
                Overline(R.string.section_next)
                Rows(events, state, onIntent)
            }

            MyEventsGroup.PAST -> {
                val shown = if (state.allPast) events else events.take(MyEventsRules.PAST_PREVIEW)
                Overline(R.string.section_past)
                Rows(shown, state, onIntent, past = true)
                if (events.size > shown.size) GhostButton(
                    stringResource(R.string.show_all_past, events.size),
                    { onIntent(MyEventsIntent.ShowAllPast) }
                )
            }

            MyEventsGroup.THIS_WEEK -> {
                Overline(R.string.section_this_week)
                Rows(events, state, onIntent)
            }

            MyEventsGroup.LATER -> {
                Overline(R.string.section_later)
                Rows(events, state, onIntent)
            }
        }
    }
}

@Composable
private fun Overline(text: Int, modifier: Modifier = Modifier) = Text(
    stringResource(text).uppercase(),
    modifier,
    style = MaterialTheme.typography.labelSmall,
    color = Poruch.colors.inkTertiary
)

@Composable
private fun Rows(events: List<Event>, state: MyEventsState, onIntent: (MyEventsIntent) -> Unit, past: Boolean = false) {
    if (events.isEmpty()) return
    val now = Clock.System.now()
    // Від 1.3 включно «Оцінити» й «Повторити» стають під рядок: поруч вони лишали назві кілька літер.
    val stacked = LocalDensity.current.fontScale >= STACK_FONT_SCALE
    GroupedRows {
        events.forEachIndexed { index, event ->
            val score = state.screen.myRatings[event.id]
            val rate =
                state.tab == MyEventsTab.GOING && score == null && RatingRules.canRate(event, now)
            val organizing = state.tab == MyEventsTab.ORGANIZING
            val repeat = organizing && event.repeatable && past
            val asks =
                if (state.tab == MyEventsTab.ORGANIZING) state.screen.requests.count { it.eventId == event.id } else 0
            val note = score?.let { stringResource(R.string.my_score, it) }
            val status = if (asks > 0) pluralStringResource(R.plurals.join_requests, asks, asks) to BadgeTone.Accent
                else if (organizing && event.gathering?.linkOnly == true) stringResource(R.string.link_only_stamp) to BadgeTone.Neutral
                else null
            var menu by remember(event.id) { mutableStateOf(false) }
            UnfoldSource(event.id, "mine", { onIntent(MyEventsIntent.OpenEvent(event.id)) }, bare = true) { source, open ->
                Box { EventRow(
                    event,
                    source,
                    unread = state.screen.unread[event.id] ?: 0,
                    waitlisted = event.id in state.screen.waitlistedIds,
                    note = note,
                    trailing = when {
                        rate && !stacked -> {
                            {
                                RateButton { onIntent(MyEventsIntent.StartRating(event)) }
                            }
                        }

                        repeat && !stacked -> {
                            { RowAction(stringResource(R.string.repeat_event)) { onIntent(MyEventsIntent.Repeat(event)) } }
                        }

                        state.tab == MyEventsTab.SAVED -> {
                            { SaveButton(true, { onIntent(MyEventsIntent.Unsave(event.id)) }) }
                        }

                        else -> null
                    },
                    status = status,
                    onLongClick = if (organizing && !past) ({ menu = true }) else null,
                    onClick = open
                )
                if (organizing && !past) ActionsMenu(
                    menu, { menu = false },
                    listOfNotNull(
                        (stringResource(R.string.repeat_event) to { onIntent(MyEventsIntent.Repeat(event)) }).takeIf { event.repeatable },
                        stringResource(if (event.promotes()) R.string.share_promote else R.string.share_friend) to { onIntent(MyEventsIntent.Share(event)) }
                    )
                ) }
            }
            if (rate && stacked) Box(Modifier.padding(start = Spacing.lg, bottom = Spacing.md)) {
                RateButton { onIntent(MyEventsIntent.StartRating(event)) }
            }
            if (repeat && stacked) Box(Modifier.padding(start = Spacing.lg, bottom = Spacing.md)) {
                RowAction(stringResource(R.string.repeat_event)) { onIntent(MyEventsIntent.Repeat(event)) }
            }
            if (index < events.lastIndex) HairLine(Modifier.padding(start = Spacing.lg + 60.dp + Spacing.md))
        }
    }
}

@Composable
private fun RateButton(onClick: () -> Unit) = RowAction(stringResource(R.string.rate_action), onClick)

@Composable
private fun RowAction(text: String, onClick: () -> Unit) {
    val colors = Poruch.colors
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = colors.ink,
        maxLines = 1,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 36.dp)
            .background(colors.brandContainer, ButtonShape)
            .clip(ButtonShape)
            .pressable(onClick = onClick)
            .padding(horizontal = Spacing.md)
            .wrapContentHeight(Alignment.CenterVertically)
    )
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

// Лише відлік, без дати: день і час уже друкує корінець.
@Composable
private fun panelCountdown(event: Event): String? {
    val now = Clock.System.now()
    if (event.isUnderway(now)) return stringResource(R.string.underway_now).uppercase()
    val start = event.startInstant ?: return null
    if (start <= now) return null
    val minutes = (start - now).inWholeMinutes.toInt().coerceAtLeast(1)
    if (minutes >= MyEventsRules.COUNTDOWN_MAX_MINUTES) return null
    return (if (minutes < 60) stringResource(R.string.countdown_minutes, minutes)
    else stringResource(R.string.countdown_hours, minutes / 60)).uppercase()
}

@Composable
private fun HeroHead(event: Event, status: @Composable () -> Unit, onClick: () -> Unit) =
    UnfoldSource(event.id, "mine_next", onClick) { source, open -> HeroHead(event, source, status, open) }

@Composable
private fun HeroHead(event: Event, modifier: Modifier, status: @Composable () -> Unit, onClick: () -> Unit) {
    val colors = Poruch.colors
    val cancelled = stringResource(R.string.cancelled_short)
    Ticket(
        ticketStub(event),
        stub = { StubTime(event) },
        modifier = modifier.fillMaxWidth()
            .ticketSemantics(ticketA11yLabel(event, if (event.isCancelled) cancelled else null), onClick),
        onClick = onClick
    ) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            panelCountdown(event)?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = colors.accentText)
            }
            Text(
                event.displayTitle,
                style = PoruchType.brandTitle3,
                color = colors.ink,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            status()
        }
    }
}

@Composable
private fun GoingHero(event: Event, unread: Int, onIntent: (MyEventsIntent) -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        HeroHead(event, {
            if (event.isCancelled) TicketStamp(stringResource(R.string.cancelled_short), BadgeTone.Danger) else EventDescriptor(event)
        }) { onIntent(MyEventsIntent.OpenEvent(event.id)) }
        PanelActions { weight ->
            if (!event.addressLocked) SecondaryButton(
                stringResource(R.string.open_in_maps),
                { context.openInMaps(event) },
                weight,
                icon = PoruchIcons.directions
            )
            // Чат бачать лише підтверджені: із запитом чи в черзі сервер не пускає.
            if (event.gathering?.joined == true) SecondaryButton(
                if (unread > 0) stringResource(
                    R.string.chat_short_unread,
                    unread
                ) else stringResource(R.string.chat_short),
                { onIntent(MyEventsIntent.OpenChat(event.id)) },
                weight,
                icon = PoruchIcons.chat
            )
        }
    }
}

@Composable
private fun PanelActions(content: @Composable (Modifier) -> Unit) {
    if (LocalDensity.current.fontScale > STACK_FONT_SCALE) Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        content(Modifier.fillMaxWidth())
    } else Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        content(Modifier.weight(1f))
    }
}

// Найдовший з [labels] не вміщається в свою частку ряду — кнопки стають стовпцем, а круглі — рядом під ними: інакше
// «Учасники» рвались посеред слова.
@Composable
private fun OrganizerActions(labels: List<String>, trailing: @Composable () -> Unit, content: @Composable (Modifier) -> Unit) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    BoxWithConstraints {
        val share = (maxWidth - ROUND_ACTION * 2 - Spacing.sm * 3) / 2 - Spacing.lg * 2
        val widest = labels.maxOf { with(density) { measurer.measure(it, style).size.width.toDp() } }
        if (widest > share) Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            content(Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) { trailing() }
        } else Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            content(Modifier.weight(1f))
            trailing()
        }
    }
}

private val ROUND_ACTION = 48.dp

@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val colors = Poruch.colors
    Box(
        Modifier.size(ROUND_ACTION).background(colors.brandContainer, CircleShape).clip(CircleShape)
            .semantics { contentDescription = label }.pressable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, Modifier.size(18.dp), tint = colors.ink) }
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
private fun Event.promotes() = ShareRules.mode(this, gathering?.organizerId, Clock.System.now()) == ShareMode.PROMOTE

@Composable
private fun OrganizerPanel(
    event: Event,
    unread: Int,
    requests: List<JoinRequest>,
    declined: JoinRequest?,
    mutating: Boolean,
    onIntent: (MyEventsIntent) -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        HeroHead(event, {
            if (event.isCancelled) StatusBadge(
                stringResource(R.string.cancelled),
                BadgeTone.Danger
            ) else EventDescriptor(event)
        }) { onIntent(MyEventsIntent.OpenEvent(event.id)) }
        if (declined != null) DeclinedRow(declined, onIntent)
        else requests.firstOrNull()?.let { request ->
            RequestRow(event, request, requests.size - 1, mutating, onIntent)
        }
        val participants = stringResource(R.string.participants)
        val chat = if (unread > 0) stringResource(R.string.chat_short_unread, unread) else stringResource(R.string.chat_short)
        OrganizerActions(listOf(participants, chat), trailing = {
            RoundIcon(
                PoruchIcons.share, stringResource(if (event.promotes()) R.string.share_promote else R.string.share_friend)
            ) { onIntent(MyEventsIntent.Share(event)) }
            if (event.repeatable) Box {
                var more by remember { mutableStateOf(false) }
                RoundIcon(PoruchIcons.more, stringResource(R.string.more_actions)) { more = true }
                ActionsMenu(more, { more = false }, listOf(stringResource(R.string.repeat_event) to { onIntent(MyEventsIntent.Repeat(event)) }))
            }
        }) { weight ->
            // compact і без гліфів: поруч дві круглі, і на 360 dp «Учасники» не вміщались.
            SecondaryButton(participants, { onIntent(MyEventsIntent.OpenEvent(event.id)) }, weight, compact = true)
            SecondaryButton(chat, { onIntent(MyEventsIntent.OpenChat(event.id)) }, weight, compact = true)
        }
    }
}

// Спільнотна подія, а не пошук компанії на афішу.
private val Event.repeatable get() = gathering != null && gathering?.companionOf == null

@Composable
private fun RequestRow(
    event: Event,
    request: JoinRequest,
    more: Int,
    mutating: Boolean,
    onIntent: (MyEventsIntent) -> Unit
) {
    val colors = Poruch.colors
    val name = request.name.ifBlank { stringResource(R.string.chat_member) }
    val decline = stringResource(R.string.decline_request_a11y, name)
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.accentContainer, Radius.md)
            .padding(Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(name, request.avatarUrl, 36.dp)
        Column(Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.titleSmall,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (more > 0) stringResource(R.string.wants_to_join_more, more) else stringResource(
                    R.string.wants_to_join
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onAccentContainer,
                maxLines = 1
            )
        }
        Box(
            Modifier
                .size(40.dp)
                .background(colors.surface, CircleShape)
                .clip(CircleShape)
                .semantics { contentDescription = decline }
                .pressable(enabled = !mutating) { onIntent(MyEventsIntent.Decline(request)) },
            contentAlignment = Alignment.Center
        ) { Icon(PoruchIcons.close, null, Modifier.size(16.dp), tint = colors.ink) }
        val payOnline = event.gathering?.payOnline == true
        Text(
            stringResource(if (payOnline) R.string.request_chat else R.string.approve),
            style = MaterialTheme.typography.labelLarge,
            color = colors.onBrand,
            modifier = Modifier
                .height(40.dp)
                .background(colors.brand, ButtonShape)
                .clip(ButtonShape)
                .pressable(enabled = !mutating) {
                    onIntent(
                        if (payOnline) MyEventsIntent.OpenChat(event.id, request.userId)
                        else MyEventsIntent.Approve(event.id, request.userId)
                    )
                }
                .padding(horizontal = Spacing.lg)
                .wrapContentHeight(Alignment.CenterVertically)
        )
    }
}

// «Повернути» — зліва: справа на цьому місці стоїть «Прийняти» наступного запиту, і запізнілий дотик після відліку
// приймав чужу людину.
@Composable
private fun DeclinedRow(request: JoinRequest, onIntent: (MyEventsIntent) -> Unit) {
    val colors = Poruch.colors
    val name = request.name.ifBlank { stringResource(R.string.chat_member) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(colors.surfaceMuted, Radius.md)
            .padding(horizontal = Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GhostButton(stringResource(R.string.undo), { onIntent(MyEventsIntent.UndoDecline) })
        Text(
            stringResource(R.string.request_declined, name),
            Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// 1.3 — найбільший системний шрифт без «екстра».
private const val STACK_FONT_SCALE = 1.3f
