package app.poruch.android.feature.detail

import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.Popup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import app.poruch.android.platform.copyText
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.poruch.android.EventMap
import app.poruch.android.R
import app.poruch.shared.DetailAction
import app.poruch.shared.questionsWithoutRequests
import app.poruch.shared.unreadInThread
import app.poruch.shared.proofInThread
import app.poruch.android.ui.*
import androidx.compose.ui.text.font.FontWeight
import app.poruch.domain.SeatLayout
import app.poruch.android.feature.mine.countdownOverline
import app.poruch.android.feature.wallet.WalletTicketCard
import app.poruch.android.feature.wallet.WalletUi
import app.poruch.domain.WalletTicket
import app.poruch.domain.Attendee
import app.poruch.domain.Artist
import app.poruch.domain.ArtistRole
import app.poruch.domain.ContactRules
import app.poruch.domain.CheckedDay
import app.poruch.domain.CheckedLabel
import app.poruch.domain.CompanionParent
import app.poruch.domain.PendingMeet
import app.poruch.domain.Event
import app.poruch.domain.GatherState
import app.poruch.domain.Listing
import app.poruch.domain.ListingState
import app.poruch.domain.EventIndexEntry
import app.poruch.domain.TitleRules
import app.poruch.domain.FollowRules
import app.poruch.domain.CompanionRules
import app.poruch.domain.CompanionCard
import app.poruch.domain.CompanyPerson
import app.poruch.domain.CompanyTeaser
import app.poruch.domain.EventCategory
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import app.poruch.domain.Membership
import app.poruch.domain.EventSession
import app.poruch.domain.asIndexEntry
import app.poruch.domain.Gathering
import app.poruch.domain.EventRating
import app.poruch.domain.RatingRules
import app.poruch.domain.RatingTag
import app.poruch.domain.ReportReason
import app.poruch.domain.ShelterKind

@Composable
internal fun ContactSection(state: DetailState, event: Event, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(stringResource(R.string.contact_section))
        if (state.screen.hasChat) {
            SecondaryButton(
                stringResource(R.string.chat_open), { onIntent(DetailIntent.OpenChat) },
                Modifier.fillMaxWidth(), icon = PoruchIcons.chat
            )
            Text(stringResource(R.string.chat_open_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkTertiary)
        }
        if (event.gathering?.hasContact == true) {
            SecondaryButton(
                stringResource(R.string.contact_open), { onIntent(DetailIntent.ConfirmContact(true)) },
                Modifier.fillMaxWidth(), icon = PoruchIcons.link
            )
            Text(stringResource(R.string.contact_members_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkTertiary)
        }
    }
}

@Composable
internal fun Lineup(event: Event, onIntent: (DetailIntent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(stringResource(R.string.lineup_title))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            event.artists.forEach { artist ->
                val host = artist.role == ArtistRole.HOST
                PoruchChip(
                    if (host) stringResource(R.string.artist_line_host, artist.name).replaceFirstChar { it.uppercase() } else artist.name,
                    selected = false, onClick = { onIntent(DetailIntent.OpenArtist(artist)) }, maxLines = 2
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RadarHint(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val lineup = state.screen.radarLineup
    if (lineup.isEmpty()) return
    Column(
        Modifier.fillMaxWidth().cardSurface(Radius.md).padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        Text(stringResource(R.string.radar_hint), style = MaterialTheme.typography.bodyMedium, color = Poruch.colors.ink)
        // На картці чип тихою заливкою: білий на білому зник би.
        CompositionLocalProvider(LocalFieldSurface provides Poruch.colors.surfaceMuted) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                lineup.forEach { row ->
                    PoruchChip(
                        row.artist.name, row.following, { onIntent(DetailIntent.FollowArtist(row.artist, !row.following)) },
                        icon = if (row.following) PoruchIcons.check else PoruchIcons.bell, maxLines = 2
                    )
                }
            }
        }
    }
}

/** Поріг «Зберемо — проведемо» (docs/gathering.md). Ставить і міняє його лише кабінет; тут — стан і «Покликати друзів». */
@Composable
internal fun GatherBlock(state: DetailState, event: Event, onIntent: (DetailIntent) -> Unit) {
    val goal = state.screen.gather ?: return
    val room = state.screen.room ?: return
    val colors = Poruch.colors
    Column(Modifier.fillMaxWidth().cardSurface().padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        when (goal.state) {
            GatherState.GATHERED -> Text(stringResource(R.string.gather_done), style = MaterialTheme.typography.titleMedium, color = colors.success)
            GatherState.UNMET -> Text(stringResource(R.string.gather_unmet, goal.min), style = MaterialTheme.typography.titleMedium, color = colors.danger)
            GatherState.GATHERING -> {
                Text(stringResource(R.string.gather_goal, goal.min), style = MaterialTheme.typography.titleMedium, color = colors.ink)
                GatherMeter(room.attendeeCount, goal.min)
                val by = gatherWhen(goal.by, event.timeZone)
                Text(
                    room.gatheredSoFar?.let { stringResource(R.string.gather_progress, it, room.stillNeeded, by) }
                        ?: stringResource(R.string.gather_progress_empty, room.stillNeeded, by),
                    style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary
                )
                if (state.screen.callFriends) {
                    Text(stringResource(R.string.gather_joined, room.stillNeeded), style = MaterialTheme.typography.bodyLarge, color = colors.ink)
                    PrimaryButton(
                        stringResource(R.string.gather_invite), { onIntent(DetailIntent.Share) }, Modifier.fillMaxWidth(),
                        loading = state.inviting, icon = PoruchIcons.personAdd
                    )
                }
            }
        }
    }
}

/** Смуга «M з N»: зайве над порогом не малюємо. */
@Composable
private fun GatherMeter(count: Int, min: Int) {
    val colors = Poruch.colors
    val filled = if (min > 0) (count.toFloat() / min).coerceIn(0f, 1f) else 0f
    Box(Modifier.fillMaxWidth().height(Spacing.sm).clip(CircleShape).background(colors.surfaceMuted).clearAndSetSemantics {}) {
        Box(Modifier.fillMaxWidth(filled).fillMaxHeight().clip(CircleShape).background(colors.accent))
    }
}

@Composable
internal fun Restrictions(state: DetailState) {
    val room = state.screen.room ?: return
    if (!room.hasAgeLimit && !room.approvalRequired) return
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        if (room.hasAgeLimit) StatusBadge(ageLimitLabel(room), BadgeTone.Brand, PoruchIcons.person)
        if (room.approvalRequired) StatusBadge(stringResource(R.string.approval_badge), BadgeTone.Neutral, PoruchIcons.lock)
    }
}

@Composable
internal fun Sessions(state: DetailState, onIntent: (DetailIntent) -> Unit, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    val words = dateWords()
    val rail = rememberLazyListState()
    LaunchedEffect(Unit) {
        val at = state.screen.sessions.indexOfFirst { it.id == state.screen.sessionId }
        if (at > 0) rail.scrollToItem(at)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(stringResource(R.string.sessions_title), Modifier.padding(horizontal = Spacing.page))
        LazyRow(
            state = rail, modifier = Modifier.selectableGroup(),
            contentPadding = PaddingValues(horizontal = Spacing.page),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            items(state.screen.sessions, key = { it.id }) { session ->
                val selected = session.id == state.screen.sessionId
                val (day, hour) = sessionLabel(session, words)
                val started = session.startInstant?.let { it <= kotlin.time.Clock.System.now() } == true
                val status = when {
                    session.cancelled -> stringResource(R.string.cancelled)
                    started -> stringResource(R.string.session_started)
                    else -> null
                }
                val onInk = colors.canvas
                Column(
                    Modifier.widthIn(min = 96.dp).clip(Radius.sm)
                        .background(if (selected) colors.ink else colors.surface)
                        .selectable(selected, role = Role.RadioButton) { onIntent(DetailIntent.PickSession(session.id)) }
                        .alpha(if (session.cancelled && !selected) 0.6f else 1f)
                        .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        day, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        color = if (selected) onInk.copy(alpha = 0.8f) else colors.inkSecondary
                    )
                    Text(
                        hour, style = MaterialTheme.typography.titleSmall,
                        color = if (selected) onInk else colors.ink,
                        textDecoration = if (session.cancelled) TextDecoration.LineThrough else null
                    )
                    if (status != null) Text(
                        status, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                        color = when {
                            session.cancelled -> colors.danger
                            selected -> onInk.copy(alpha = 0.8f)
                            else -> colors.inkTertiary
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun ageLimitLabel(room: Gathering): String = room.maxAge?.let {
    stringResource(R.string.age_badge_range, room.minAge, it)
} ?: stringResource(R.string.age_badge_from, room.minAge)

@Composable
internal fun AskOrganizer(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    val mine = state.screen.myQuestion
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Box {
            SecondaryButton(
                stringResource(if (mine == null) R.string.ask_organizer else R.string.ask_organizer_mine),
                { onIntent(DetailIntent.OpenQuestion()) }, Modifier.fillMaxWidth(), icon = PoruchIcons.chat
            )
            if (mine != null && mine.unread > 0) CountBadge(mine.unread, Modifier.align(Alignment.CenterEnd).padding(end = Spacing.lg))
        }
        Text(
            stringResource(
                when {
                    mine == null -> R.string.ask_organizer_hint
                    mine.unread > 0 || !mine.lastMine -> R.string.ask_organizer_answered
                    else -> R.string.ask_organizer_waiting
                }
            ),
            style = MaterialTheme.typography.bodySmall, color = colors.inkTertiary
        )
    }
}

@Composable
internal fun Questions(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(stringResource(R.string.questions_section))
        Column(Modifier.fillMaxWidth().cardSurface()) {
            state.screen.questionsWithoutRequests.forEachIndexed { index, question ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = Spacing.lg + 40.dp + Spacing.md), color = colors.hairline)
                val name = question.askerName.ifBlank { stringResource(R.string.chat_member) }
                Row(
                    Modifier.fillMaxWidth().clickable { onIntent(DetailIntent.OpenQuestion(question.askerId)) }
                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    Avatar(name, question.askerAvatar, 40.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(name, style = MaterialTheme.typography.titleSmall, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (question.lastMine) stringResource(R.string.chat_you) + ": " + question.lastBody else question.lastBody,
                            style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (question.unread > 0) CountBadge(question.unread)
                    Icon(PoruchIcons.chevronRight, null, Modifier.size(16.dp), tint = colors.inkTertiary)
                }
            }
        }
        Text(stringResource(R.string.questions_section_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkTertiary)
    }
}

@Composable
internal fun JoinRequests(
    state: DetailState, onIntent: (DetailIntent) -> Unit, highlight: () -> Float = { 0f }, modifier: Modifier = Modifier
) {
    val colors = Poruch.colors
    Column(
        modifier.drawWithContent {
            drawContent()
            val alpha = highlight()
            if (alpha > 0f) drawRoundRect(
                colors.ink.copy(alpha = alpha), topLeft = Offset(-Spacing.sm.toPx(), -Spacing.sm.toPx()),
                size = Size(size.width + Spacing.sm.toPx() * 2, size.height + Spacing.sm.toPx() * 2),
                cornerRadius = CornerRadius(Corner.lg.toPx()), style = Stroke(2.dp.toPx())
            )
        },
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        SectionHeader(stringResource(R.string.requests_section))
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
        state.screen.requests.forEach { person ->
            // Дії під ім'ям: поруч із двома кнопками воно ламалось посеред слова.
            Column(Modifier.fillMaxWidth().cardSurface().padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Row(
                    Modifier.fillMaxWidth().clip(Radius.sm).clickable { onIntent(DetailIntent.OpenPerson(person.userId)) },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    Avatar(person.name, person.avatarUrl, 36.dp)
                    Column {
                        Text(person.name, style = MaterialTheme.typography.titleSmall, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (state.screen.payOnline && state.screen.proofInThread(person.userId)) {
                            Text(stringResource(R.string.pay_proof_sent), style = PoruchType.caption, color = colors.inkSecondary)
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.End)
                ) {
                    GhostButton(stringResource(R.string.decline), { declining = person }, tone = colors.inkSecondary)
                    if (state.screen.payOnline) {
                        val unread = state.screen.unreadInThread(person.userId)
                        // Лічильник TalkBack чує в назві кнопки разом з іменем.
                        val label = stringResource(R.string.thread_with, person.name) +
                            if (unread > 0) ", " + stringResource(R.string.unread_messages_a11y, unread) else ""
                        Box(Modifier.semantics(mergeDescendants = true) { contentDescription = label }) {
                            PrimaryButton(stringResource(R.string.request_chat), { onIntent(DetailIntent.OpenQuestion(person.userId)) })
                            if (unread > 0) CountBadge(unread, Modifier.align(Alignment.TopEnd))
                        }
                    } else {
                        PrimaryButton(stringResource(R.string.approve), { onIntent(DetailIntent.ApproveRequest(person.userId)) }, enabled = !state.screen.mutating)
                    }
                }
            }
        }
    }
}

@Composable
internal fun RateEvent(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val event = state.screen.event ?: return
    var open by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SectionHeader(stringResource(R.string.rate_title))
        val mine = state.screen.myRating
        if (mine == null) PrimaryButton(stringResource(R.string.rate_action), { open = true }, Modifier.fillMaxWidth())
        else SecondaryButton(
            stringResource(R.string.my_score, mine.score) + " · " + stringResource(R.string.rate_change),
            { open = true }, Modifier.fillMaxWidth()
        )
    }
    val follow = event.organizerId?.takeIf { !state.screen.organizer }
        ?.let { FollowRules.followOnRating(it in state.screen.followedOrganizers, state.screen.myRating != null) }
    if (open) RatingSheet(event, state.screen.myRating, state.screen.mutating, follow, { open = false }) { score, comment, tags, following ->
        onIntent(DetailIntent.Rate(score, comment, tags, following))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Ratings(state: DetailState) {
    val colors = Poruch.colors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SectionHeader(stringResource(R.string.ratings_title))
        val average = RatingRules.average(state.screen.ratings)
        if (average == null) {
            Text(stringResource(R.string.ratings_empty), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary)
            return@Column
        }
        Text(
            stringResource(R.string.ratings_summary, average.toString().replace('.', ','), state.screen.ratings.size),
            style = MaterialTheme.typography.titleMedium, color = colors.ink
        )
        val tags = RatingRules.tagCounts(state.screen.ratings)
        if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            tags.forEach { StatusBadge("${stringResource(it.tag.label)} · ${it.count}") }
        }
        state.screen.ratings.filter { !it.comment.isNullOrBlank() }.forEach { rating ->
            Column(Modifier.fillMaxWidth().cardSurface().padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Stars(rating.score, size = 16.dp)
                Text(rating.comment.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = colors.ink)
            }
        }
    }
}

@Composable
internal fun Stars(score: Int, size: androidx.compose.ui.unit.Dp) {
    val colors = Poruch.colors
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        (1..5).forEach { value ->
            Icon(
                if (value <= score) PoruchIcons.starFilled else PoruchIcons.star, null, Modifier.size(size),
                tint = if (value <= score) colors.brand else colors.inkTertiary
            )
        }
    }
}

@Composable
internal fun SafetyActions(event: Event, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    HairLine()
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        GhostButton(stringResource(R.string.report), { onIntent(DetailIntent.ShowReport(ReportTarget.EVENT)) }, tone = colors.inkSecondary)
        if (event.organizerId != null) GhostButton(
            stringResource(R.string.block_user), { onIntent(DetailIntent.ConfirmBlock(true)) }, tone = colors.inkSecondary
        )
    }
}

@Composable
internal fun Tickets(state: DetailState, listing: Listing, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    val event = state.screen.event ?: return
    val refund = listing.isWithdrawn
    val sellers = if (refund) listing.sellers else listing.sellers.filter { it.live }
    val stamp = if (state.screen.cancelled) stringResource(R.string.cancelled_short) to BadgeTone.Danger else listingStamp(listing)
    Column(
        Modifier.fillMaxWidth().cardSurface().padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        stamp?.let { (text, tone) ->
            TicketStamp(text, tone)
            stateHint(event, listing)?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = colors.ink) }
        }
        listing.sellerReport?.let { report ->
            Text(
                stringResource(
                    if (report.reported == ListingState.POSTPONED) R.string.seller_reported_postponed else R.string.seller_reported_cancelled,
                    report.sourceName
                ),
                style = MaterialTheme.typography.bodyLarge, color = colors.ink
            )
        }
        if (sellers.isNotEmpty()) {
            Text(
                stringResource(if (refund) R.string.sellers_refund_title else R.string.listing_price_label).uppercase(),
                style = MaterialTheme.typography.labelSmall, color = colors.inkTertiary
            )
            Column {
                sellers.forEachIndexed { index, offer ->
                    if (index > 0) HairLine()
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .pressable(pressedScale = 1f) { onIntent(DetailIntent.OpenSeller(offer, if (refund) "refund" else "sellers")) }
                            .semantics(mergeDescendants = true) {},
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                    ) {
                        Text(offer.sourceName, style = MaterialTheme.typography.titleMedium, color = colors.ink, modifier = Modifier.weight(1f))
                        if (!refund) Text(offerPrice(offer), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary)
                        Icon(PoruchIcons.chevronRight, null, Modifier.size(18.dp), tint = colors.inkTertiary)
                    }
                }
            }
        }
        state.screen.checked?.let {
            Text(checkedText(it), style = MaterialTheme.typography.bodySmall, color = colors.inkTertiary)
        }
        if (!refund && !state.screen.ended) {
            HairLine()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .pressable(pressedScale = 1f) { onIntent(DetailIntent.ToggleSaved) }
                    .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                Icon(if (state.screen.saved) PoruchIcons.bookmarkFilled else PoruchIcons.bookmark, null, Modifier.size(22.dp), tint = colors.ink)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(if (state.screen.saved) R.string.saved_short else R.string.save),
                        style = MaterialTheme.typography.titleMedium, color = colors.ink
                    )
                    Text(stringResource(R.string.save_promise), style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                }
            }
        }
    }
}

@Composable
internal fun MeetDecision(state: DetailState, event: Event, parent: CompanionParent, pending: PendingMeet, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    val zone = event.timeZone
    val newStart = parent.startsAt?.let { meetWhen(it, null, zone) }.orEmpty()
    val proposed = meetWhen(pending.proposedAt, event.startsAt, zone)
    val otherDay = !sameDay(pending.proposedAt, event.startsAt, zone)
    val mutating = state.screen.mutating
    Column(Modifier.fillMaxWidth().cardSurface().padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        TicketStamp(stringResource(R.string.state_moved), BadgeTone.Accent)
        if (state.screen.organizer) {
            Text(
                stringResource(R.string.meet_decision_ask, newStart, meetWhen(event.startsAt, event.startsAt, zone), proposed),
                style = MaterialTheme.typography.bodyLarge, color = colors.ink
            )
            PrimaryButton(
                stringResource(R.string.meet_move_to, proposed), { onIntent(DetailIntent.MoveMeet(pending.proposedAt)) },
                Modifier.fillMaxWidth(), enabled = !mutating, loading = mutating
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                SecondaryButton(
                    stringResource(R.string.meet_other_time), { onIntent(DetailIntent.ShowMeetTime(pending.proposedAt)) },
                    Modifier.weight(1f), enabled = !mutating
                )
                if (otherDay) SecondaryButton(
                    stringResource(R.string.meet_cancel), { onIntent(DetailIntent.ConfirmCancel(true)) },
                    Modifier.weight(1f), enabled = !mutating, tone = colors.danger
                )
            }
            if (!otherDay) GhostButton(stringResource(R.string.meet_cancel), { onIntent(DetailIntent.ConfirmCancel(true)) }, tone = colors.danger)
            Text(
                stringResource(R.string.meet_decision_deadline, meetWhen(pending.decideBy, kotlin.time.Clock.System.now().toString(), zone), proposed),
                style = MaterialTheme.typography.bodySmall, color = colors.inkTertiary
            )
        } else Text(stringResource(R.string.meet_decision_wait, newStart), style = MaterialTheme.typography.bodyLarge, color = colors.ink)
    }
}

@Composable
private fun stateHint(event: Event, listing: Listing): String? = when {
    event.isCancelled -> stringResource(R.string.state_cancelled_hint)
    listing.state == ListingState.POSTPONED -> stringResource(R.string.state_postponed_hint)
    listing.state == ListingState.UNKNOWN -> stringResource(R.string.state_unknown_hint)
    listing.isMoved -> stringResource(R.string.state_moved_hint, previousDate(event).orEmpty())
    else -> null
}

@Composable
private fun checkedText(checked: CheckedLabel): String = when (checked.day) {
    CheckedDay.TODAY -> stringResource(R.string.checked_today, checked.time)
    CheckedDay.YESTERDAY -> stringResource(R.string.checked_yesterday, checked.time)
    CheckedDay.EARLIER -> stringResource(R.string.checked_date, checked.date)
}

@Composable
internal fun TicketsBlock(state: DetailState, listing: Listing, onIntent: (DetailIntent) -> Unit, addTicket: (String) -> Unit) {
    if (state.screen.myTickets.isNotEmpty()) YourTickets(state.screen.myTickets)
    if (state.screen.hasTicketsCard) Tickets(state, listing, onIntent)
    if (state.screen.canAddTicket) HaveTicket { addTicket("detail") }
}

@Composable
internal fun YourTickets(tickets: List<WalletTicket>) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SectionHeader(stringResource(if (tickets.size == 1) R.string.wallet_yours_one else R.string.wallet_yours))
        tickets.forEach { ticket -> WalletTicketCard(ticket) { WalletUi.shown = ticket.id } }
    }
}

@Composable
internal fun HaveTicket(onAdd: () -> Unit) {
    Box(Modifier.cardSurface(Radius.md)) {
        LinkRow(PoruchIcons.ticket, stringResource(R.string.wallet_have), stringResource(R.string.wallet_have_hint), onClick = onAdd)
    }
}

// «Скопійовано» — рядком у квитку, а не тостом: з Android 13 про буфер каже система, і тост лягав би поверх її плашки.
@Composable
internal fun PromoRow(event: Event, code: String, onCopied: () -> Unit) {
    val colors = Poruch.colors
    val context = LocalContext.current
    var copied by rememberSaveable(event.id, code) { mutableStateOf(false) }
    val label = stringResource(R.string.promo_label)
    val hint = stringResource(R.string.promo_copied)
    val copyLabel = stringResource(R.string.chat_copy)
    val copy = { context.copyText(code); copied = true; onCopied() }
    Ticket(
        ticketStub(event),
        stub = {
            Column(
                Modifier.padding(horizontal = Spacing.sm),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.xs)
            ) {
                Icon(if (copied) PoruchIcons.check else PoruchIcons.copy, null, Modifier.size(22.dp), tint = ticketPrint(event))
                val style = PoruchType.stamp.copy(color = ticketPrint(event), letterSpacing = 0.6.sp)
                BasicText(
                    stringResource(if (copied) R.string.chat_copied else R.string.chat_copy).uppercase(), style = style, maxLines = 1,
                    autoSize = TextAutoSize.StepBased(style.fontSize * 0.6f, style.fontSize)
                )
            }
        },
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = listOfNotNull("$label $code", event.promoNote).joinToString(", ")
            role = Role.Button
            if (copied) stateDescription = hint
            onClick(copyLabel) { copy(); true }
        },
        onClick = copy
    ) {
        Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = colors.inkTertiary)
            // Одним рядком: розірваний код на великому шрифті читався б як два слова.
            val codeStyle = MaterialTheme.typography.titleLarge.copy(color = colors.ink, letterSpacing = 1.sp)
            BasicText(code, style = codeStyle, maxLines = 1, autoSize = TextAutoSize.StepBased(codeStyle.fontSize * 0.5f, codeStyle.fontSize))
            event.promoNote?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary) }
            if (copied) Text(hint, style = MaterialTheme.typography.bodySmall, color = colors.ink, modifier = Modifier.padding(top = Spacing.xs))
        }
    }
}

@Composable
internal fun BoughtCard(saved: Boolean, onIntent: (DetailIntent) -> Unit, onAddTicket: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    Column(
        modifier.fillMaxWidth().padding(horizontal = Spacing.md)
            .cardSurface(Radius.lg, Elevation.overlay)
            .padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.sm, bottom = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = Spacing.sm), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.bought_prompt), style = MaterialTheme.typography.titleSmall, color = colors.ink)
                Text(stringResource(R.string.bought_prompt_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
            }
            IconButton({ onIntent(DetailIntent.BoughtPromptAnswered(false)) }) {
                Icon(PoruchIcons.close, stringResource(R.string.close), Modifier.size(18.dp), tint = colors.inkSecondary)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            // Закладку ставить сам квиток: збереження тут покликало б питання про оцінку поверх вибору файлу.
            PrimaryButton(
                stringResource(R.string.wallet_add_title), { onIntent(DetailIntent.BoughtPromptAnswered(true, ticket = true)); onAddTicket() },
                tone = colors.ink, icon = PoruchIcons.ticket
            )
            if (!saved) GhostButton(stringResource(R.string.bought_prompt_save), { onIntent(DetailIntent.BoughtPromptAnswered(true)) }, tone = colors.ink)
        }
    }
}

@Composable
internal fun Facts(event: Event) {
    var payInfo: String? = null
    val priceLabel = stringResource(R.string.price_fact)
    val cells = buildList {
        add(Triple(stringResource(R.string.when_label), eventTime(event, dateWords()), null))
        val address = if (!event.addressLocked) event.address
            else stringResource(if (event.gathering?.approvalRequired == true) R.string.address_after_approval else R.string.address_after_join)
        add(Triple(stringResource(R.string.where), listOf(event.city, address).filter { it.isNotBlank() }.joinToString(" · "), null))
        event.gathering?.let { room ->
            add(Triple(stringResource(R.string.organizer_short), room.organizerName.ifBlank { stringResource(R.string.organizer_short) }, null))
            add(Triple(stringResource(R.string.capacity_label), stringResource(R.string.attendees_short, room.attendeeCount, room.capacity), null))
            payInfo = when {
                room.payOnline -> listOfNotNull(stringResource(R.string.price_pay_online_hint), refundText(room.refundPolicy)).joinToString(" ")
                room.prepay -> stringResource(R.string.price_prepay_hint)
                else -> stringResource(R.string.price_pay_hint)
            }
            val payWhen = payWhenText(room)
            peoplePrice(event)?.let { add(Triple(stringResource(R.string.price_fact), it, payWhen)) }
        }
    }
    Column(Modifier.fillMaxWidth().cardSurface().padding(Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.xl)) {
        cells.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                row.forEach { (label, value, caption) ->
                    FactCell(label, value, Modifier.weight(1f), caption, info = if (label == priceLabel) payInfo else null)
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun FactCell(label: String, value: String, modifier: Modifier, caption: String? = null, info: String? = null) {
    val colors = Poruch.colors
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = colors.inkTertiary)
        if (info == null) Text(value, style = MaterialTheme.typography.titleMedium, color = colors.ink)
        else Row(verticalAlignment = Alignment.CenterVertically) {
            Text(value, style = MaterialTheme.typography.titleMedium, color = colors.ink)
            InfoPopup(info)
        }
        caption?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary) }
    }
}

@Composable
private fun InfoPopup(text: String) {
    val colors = Poruch.colors
    var shown by remember { mutableStateOf(false) }
    Box {
        Icon(
            PoruchIcons.info, stringResource(R.string.pay_info_a11y),
            // Без minimumInteractiveComponentSize: 48 dp розсунули б рядок ціни; ціль дотику Compose і так розширює.
            Modifier.clip(CircleShape).clickable(role = Role.Button) { shown = true }.padding(Spacing.xs).size(18.dp),
            tint = colors.inkSecondary
        )
        if (shown) Popup(alignment = Alignment.TopStart, offset = IntOffset(0, with(LocalDensity.current) { 32.dp.roundToPx() }), onDismissRequest = { shown = false }, properties = PopupProperties(focusable = true)) {
            Text(
                text, style = MaterialTheme.typography.bodyMedium, color = colors.ink,
                modifier = Modifier.widthIn(max = 280.dp).shadow(12.dp, RoundedCornerShape(14.dp))
                    .background(colors.surface, RoundedCornerShape(14.dp)).padding(Spacing.lg)
            )
        }
    }
}

@Composable
internal fun People(state: DetailState, room: Gathering, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    var expanded by rememberSaveable { mutableStateOf(false) }
    val shown = if (expanded) state.screen.attendees else state.screen.attendees.take(ROSTER_COLLAPSED)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(stringResource(R.string.detail_who_goes))
        state.screen.seats?.let { layout ->
            SeatDots(
                layout, state.screen.event?.let { ticketStub(it) } ?: colors.ink, Modifier.padding(top = Spacing.xs),
                size = SeatSize.Large, mine = room.joined && !state.screen.organizer
            )
            val free = room.seatsLeft
            Text(
                "${room.attendeeCount.coerceAtMost(room.capacity)} " + stringResource(R.string.seats_of, room.capacity) + " · " +
                    if (free > 0) pluralStringResource(R.plurals.detail_seats_free, free, free) else stringResource(R.string.detail_seats_queue_next),
                style = PoruchType.brandTitle3.copy(fontSize = 19.sp, lineHeight = 21.sp, fontWeight = FontWeight.ExtraBold), color = colors.ink,
                modifier = Modifier.padding(bottom = if (room.outside > 0) 0.dp else Spacing.xs).decorative()
            )
            if (state.screen.organizer && room.outside > 0) Text(
                pluralStringResource(R.plurals.detail_seats_outside, room.outside, room.outside),
                style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary,
                modifier = Modifier.padding(bottom = Spacing.xs)
            )
        }
        GroupedRows {
            PersonRow(
                room.organizerName.ifBlank { stringResource(R.string.organizer_short) },
                state.screen.organizerAvatar,
                stringResource(R.string.organizer_short)
            ) { onIntent(DetailIntent.OpenPerson(room.organizerId)) }
            shown.forEach { person ->
                HairLine(Modifier.padding(start = Spacing.lg + 40.dp + Spacing.md))
                PersonRow(person.name.ifBlank { stringResource(R.string.chat_member) }, person.avatarUrl) {
                    onIntent(DetailIntent.OpenPerson(person.userId))
                }
            }
            if (!expanded && state.screen.attendees.size > ROSTER_COLLAPSED) {
                HairLine(Modifier.padding(start = Spacing.lg))
                Text(
                    stringResource(R.string.attendees_show_all) + " · " + state.screen.attendees.size,
                    style = MaterialTheme.typography.labelLarge, color = colors.ink,
                    modifier = Modifier.fillMaxWidth().clickable { expanded = true }.padding(Spacing.lg)
                )
            }
        }
    }
}

@Composable
internal fun PersonRow(name: String, avatarUrl: String?, caption: String? = null, onClick: () -> Unit) {
    val colors = Poruch.colors
    val description = stringResource(R.string.person_open, name)
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description }
            .clickable(onClick = onClick).padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        Avatar(name, avatarUrl, 40.dp)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            caption?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.inkTertiary) }
        }
        Icon(PoruchIcons.chevronRight, null, Modifier.size(20.dp), tint = colors.inkTertiary)
    }
}

@Composable
internal fun ExternalActions(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        RoundAction(PoruchIcons.calendar, stringResource(R.string.calendar_short), { onIntent(DetailIntent.AddToCalendar) }, Modifier.weight(1f), enabled = !state.screen.cancelled)
        if (state.screen.event?.addressLocked != true) RoundAction(
            PoruchIcons.directions, stringResource(R.string.open_in_maps), { onIntent(DetailIntent.OpenInMaps) }, Modifier.weight(1f)
        )
        when {
            state.screen.action == DetailAction.ORGANIZER -> {}
            state.screen.canInvite -> RoundAction(
                PoruchIcons.personAdd, stringResource(R.string.share_friend), { onIntent(DetailIntent.Share) },
                Modifier.weight(1f).coachTarget(CoachTip.INVITE.takeIf { state.screen.signedIn }), loading = state.inviting
            )
            else -> RoundAction(PoruchIcons.share, stringResource(R.string.share), { onIntent(DetailIntent.Share) }, Modifier.weight(1f))
        }
        if (state.screen.event?.addressLocked != true) RoundAction(PoruchIcons.map, stringResource(R.string.on_map), { onIntent(DetailIntent.OpenMap) }, Modifier.weight(1f))
    }
}

// Прозорий шар ловить дотик: MapView з вимкненими жестами все одно поглинає його.
@Composable
internal fun Venue(event: Event, following: Boolean, onIntent: (DetailIntent) -> Unit) {
    // Мапу вбудовуємо після другого кадру: MapView і стиль — найдорожче на екрані, і перехід чекав на них.
    var mapReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { withFrameNanos {}; withFrameNanos {}; mapReady = true }
    // Той самий список між перескладаннями: інакше міні-мапа переписувала GeoJSON на кожне.
    val pins = remember(event) { listOf(event.asIndexEntry()) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(stringResource(if (event.isCommunity) R.string.venue else R.string.venue_listing))
        Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(event.placeLabel, style = MaterialTheme.typography.titleMedium, color = Poruch.colors.ink)
            event.address.takeIf { it.isNotBlank() && it != event.placeLabel }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = Poruch.colors.inkSecondary)
            }
        }
        Box(Modifier.fillMaxWidth().height(150.dp).cardSurface(Radius.md).padding(Spacing.xs).clip(Radius.sm)) {
            if (mapReady) EventMap(pins, event.latitude, event.longitude, selectedId = event.id, interactive = false)
            else Box(Modifier.fillMaxSize().background(Poruch.colors.surfaceMuted))
            Box(
                Modifier.matchParentSize().pressable { onIntent(DetailIntent.OpenMap) },
                contentAlignment = Alignment.BottomEnd
            ) {
                Box(Modifier.padding(Spacing.sm)) {
                    StatusBadge(stringResource(R.string.show_map), BadgeTone.Neutral, PoruchIcons.map)
                }
            }
        }
        if (FollowRules.canFollowPlace(event)) Row(
            Modifier.fillMaxWidth().cardSurface(Radius.md).padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(event.placeLabel, style = MaterialTheme.typography.titleSmall, color = Poruch.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.follow_place_hint), style = MaterialTheme.typography.bodySmall, color = Poruch.colors.inkSecondary)
            }
            FollowPill(following, { onIntent(DetailIntent.ToggleFollowPlace) }, onCard = true)
        }
    }
}

// Правила Мінкульту з 11.09.2026 вимагають заздалегідь казати учасникам про найближче укриття.
@Composable
internal fun Safety(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val shelters = state.screen.safety?.shelters.orEmpty()
    val curfew = state.screen.curfew
    if (shelters.isEmpty() && curfew == null) return
    val colors = Poruch.colors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(stringResource(R.string.safety_title))
        Column(Modifier.cardSurface(Radius.md)) {
            if (curfew != null) Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically
            ) {
                val tight = curfew.minutesLeft <= 60
                Icon(PoruchIcons.moon, null, Modifier.size(20.dp), tint = if (tight) colors.danger else colors.inkTertiary)
                Text(
                    if (curfew.minutesLeft == 0) stringResource(R.string.curfew_during, curfew.endsAt, curfew.curfew.starts)
                    else stringResource(R.string.curfew_left, curfew.endsAt, curfew.curfew.starts, durationWords(curfew.minutesLeft)),
                    style = MaterialTheme.typography.bodyMedium, color = if (tight) colors.danger else colors.inkSecondary
                )
            }
            shelters.forEachIndexed { index, shelter ->
                if (index > 0 || curfew != null) HairLine()
                Row(
                    Modifier.fillMaxWidth().pressable { onIntent(DetailIntent.OpenShelter(shelter)) }
                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (shelter.kind == ShelterKind.METRO) PoruchIcons.subway else PoruchIcons.shield,
                        null, Modifier.size(20.dp), tint = colors.inkTertiary
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Text(
                            stringResource(R.string.shelter_kind_distance, stringResource(shelter.kind.label()), shelter.distanceMeters),
                            style = MaterialTheme.typography.labelSmall, color = colors.inkTertiary
                        )
                        Text(shelter.address, style = MaterialTheme.typography.titleSmall, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val extras = listOfNotNull(
                            shelter.hours,
                            stringResource(R.string.shelter_accessible).takeIf { shelter.accessible }
                        )
                        if (extras.isNotEmpty()) Text(extras.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                    }
                    Icon(PoruchIcons.chevronRight, null, Modifier.size(18.dp), tint = colors.inkTertiary)
                }
            }
        }
        // Ліцензія CC BY вимагає вказати джерело.
        if (shelters.isNotEmpty()) Text(stringResource(R.string.shelters_source), style = MaterialTheme.typography.labelSmall, color = colors.inkTertiary)
    }
}

internal fun ShelterKind.label() = when (this) {
    ShelterKind.METRO -> R.string.shelter_metro
    ShelterKind.UNDERPASS -> R.string.shelter_underpass
    ShelterKind.PARKING -> R.string.shelter_parking
    ShelterKind.BASEMENT -> R.string.shelter_basement
}

@Composable
internal fun durationWords(minutes: Int): String {
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0 -> stringResource(R.string.duration_minutes, rest)
        rest == 0 -> stringResource(R.string.duration_hours, hours)
        else -> stringResource(R.string.duration_hours_minutes, hours, rest)
    }
}

@Composable
internal fun OthersHere(others: List<EventIndexEntry>, placeName: String?, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    val words = dateWords()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val state = stringResource(if (expanded) R.string.expanded else R.string.collapsed)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button) { expanded = !expanded }
                .semantics(mergeDescendants = true) { stateDescription = state },
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (placeName != null) stringResource(R.string.others_here_at, placeName) else stringResource(R.string.others_here),
                style = PoruchType.brandTitle2, color = colors.ink, modifier = Modifier.weight(1f)
            )
            Text("${others.size}", style = MaterialTheme.typography.labelLarge, color = colors.inkSecondary)
            Icon(PoruchIcons.chevronRight, null, Modifier.size(18.dp).rotate(if (expanded) 270f else 90f), tint = colors.inkTertiary)
        }
        if (expanded) Column(Modifier.cardSurface(Radius.md)) {
            others.forEach { other ->
                val (day, hour) = sessionLabel(EventSession(other.id, other.startsAt, other.timeZone), words)
                UnfoldSource(other.id, "others", { onIntent(DetailIntent.OpenEvent(other.id)) }, bare = true) { source, open -> Row(
                    source.fillMaxWidth().pressable(onClick = open)
                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Text("$day · $hour", style = MaterialTheme.typography.labelSmall, color = colors.inkTertiary)
                        Text(
                            TitleRules.display(other.title), style = PoruchType.brandTitle3, color = colors.ink,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(PoruchIcons.chevronRight, null, Modifier.size(18.dp), tint = colors.inkTertiary)
                } }
            }
        }
    }
}

@Composable
internal fun Description(event: Event, onIntent: (DetailIntent) -> Unit) {
    val text = event.displayDescription.trim()
    if (text.isEmpty() && event.listing?.hasSource != true) return
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (text.isNotEmpty()) {
            SectionHeader(stringResource(R.string.description_title))
            DescriptionText(text, style = PoruchType.lead, color = Poruch.colors.inkSecondary)
        }
        if (event.listing?.hasSource == true) GhostButton(
            stringResource(R.string.listing_read_more), { onIntent(DetailIntent.OpenSource) },
            tone = Poruch.colors.brand
        )
    }
}

@Composable
internal fun OrganizerActions(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    HairLine()
    // Супутник редагує сервер, а після початку правок він не приймає: лишається скасувати.
    val editable = state.screen.companionOf == null && !state.screen.started
    state.screen.event?.takeIf { state.screen.canMoveMeet }?.let { event ->
        SecondaryButton(
            stringResource(R.string.meet_change), { onIntent(DetailIntent.ShowMeetTime(event.startsAt)) },
            Modifier.fillMaxWidth(), enabled = !state.screen.mutating, icon = PoruchIcons.clock
        )
    }
    // compact: на 360 dp з гліфом «Редагувати» рвалось посеред слова.
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        if (editable) SecondaryButton(
            stringResource(R.string.edit), { onIntent(DetailIntent.Edit) }, Modifier.weight(1f), enabled = state.detailed,
            icon = PoruchIcons.edit, compact = true
        )
        SecondaryButton(
            stringResource(R.string.cancel_event), { onIntent(DetailIntent.ConfirmCancel(true)) },
            Modifier.weight(1f), enabled = !state.screen.mutating, tone = colors.danger, compact = true
        )
    }
    if (state.confirmingCancel) PoruchConfirmSheet(
        title = stringResource(R.string.cancel_event),
        message = stringResource(R.string.cancel_explain),
        confirmLabel = stringResource(R.string.cancel_event),
        dismissLabel = stringResource(R.string.keep),
        onConfirm = { onIntent(DetailIntent.CancelEvent) },
        onDismiss = { onIntent(DetailIntent.ConfirmCancel(false)) },
        tone = colors.danger
    )
}

@Composable
internal fun Companions(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(stringResource(R.string.companions_title))
        CompanionRows(state, onIntent)
    }
}

@Composable
internal fun CompanySection(
    state: DetailState, onIntent: (DetailIntent) -> Unit,
    // Читається в малюванні, а не в композиції; 0 — нема підсвітки.
    highlight: () -> Float = { 0f },
    modifier: Modifier = Modifier
) {
    val colors = Poruch.colors
    val screen = state.screen
    val teaser = screen.companyTeaser
    val mine = teaser?.mine == true
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(stringResource(R.string.companions_title))
        val ring = colors.success
        Column(
            Modifier.fillMaxWidth().cardSurface(Radius.md)
                .drawWithContent {
                    drawContent()
                    val alpha = highlight()
                    if (alpha > 0f) drawRoundRect(
                        ring.copy(alpha = alpha), cornerRadius = CornerRadius(Corner.md.toPx()), style = Stroke(2.dp.toPx() * 2)
                    )
                }
                .padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            if (teaser != null && teaser.count > 0) CompanyTeaserLine(teaser)
            else if (!mine) CompanyLine(stringResource(R.string.company_none), stringResource(R.string.company_none_note), lonely = screen.event?.category)
            if (mine) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.company_searching), style = MaterialTheme.typography.titleSmall, color = colors.ink)
                        Text(stringResource(R.string.company_searching_note), style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                    }
                    // Що саме скасовуємо — у підписі дії для TalkBack.
                    GhostButton(
                        stringResource(R.string.cancel), { onIntent(DetailIntent.DropCompany) }, enabled = !screen.mutating,
                        onClickLabel = stringResource(R.string.company_cancel_a11y)
                    )
                }
                if (screen.companyPhotoHint && screen.companyPeople.isNotEmpty()) {
                    Text(stringResource(R.string.company_photo_hint), style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                }
            } else {
                Text(stringResource(R.string.company_privacy), style = MaterialTheme.typography.bodySmall, color = colors.inkTertiary)
            }
        }
        if (!mine && screen.canWantCompany) TicketButton(
            stringResource(R.string.company_want), { onIntent(DetailIntent.WantCompany) },
            Modifier.fillMaxWidth().coachTarget(CoachTip.COMPANION), outline = true, enabled = !screen.mutating
        )
        if (screen.companyPeople.isNotEmpty()) {
            Column(Modifier.cardSurface(Radius.md)) {
                screen.companyPeople.forEachIndexed { index, person ->
                    if (index > 0) HairLine()
                    CompanyPersonRow(person, state, onIntent)
                }
            }
        }
        if (screen.companions.isNotEmpty()) CompanionRows(state, onIntent)
        if (screen.canSeekCompany) Box(Modifier.cardSurface(Radius.md)) {
            LinkRow(
                PoruchIcons.edit, stringResource(R.string.company_by_yourself), stringResource(R.string.company_by_yourself_note),
                onClick = { onIntent(DetailIntent.SeekCompany(true)) }
            )
        }
    }
}

@Composable
private fun sharedLine(shared: List<EventCategory>): String? =
    if (shared.isEmpty()) null
    else stringResource(R.string.company_shared, shared.map { stringResource(categoryLabel(it)).lowercase() }.joinToString(", "))

@Composable
private fun CompanyTeaserLine(teaser: CompanyTeaser) =
    CompanyLine(pluralStringResource(R.plurals.company_count, teaser.count, teaser.count), sharedLine(teaser.shared))

@Composable
private fun CompanyLine(
    title: String, detail: String?,
    lonely: EventCategory? = null
) {
    val colors = Poruch.colors
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics(mergeDescendants = true) {}) {
        if (lonely != null) MiniTickets(MiniTicketsKind.Pair, listOf(lonely), side = 40.dp)
        else Box(Modifier.size(40.dp).background(colors.surfaceMuted, RoundedCornerShape(Corner.xs)), contentAlignment = Alignment.Center) {
            Icon(PoruchIcons.social, null, Modifier.size(20.dp), tint = colors.ink)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = colors.ink)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary) }
        }
    }
}

@Composable
private fun CompanyPersonRow(person: CompanyPerson, state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    val screen = state.screen
    val together = person.companionId?.let { id -> screen.companions.firstOrNull { it.id == id } }
    val joined = together != null && (together.mine || together.membership == Membership.APPROVED)
    val asked = person.theySaidYes && !joined
    val traits = sharedLine(person.shared).orEmpty()
    val row = Modifier.fillMaxWidth().background(if (asked) colors.accentContainer else Color.Transparent)
        .padding(horizontal = Spacing.lg, vertical = Spacing.md)
    if (LocalDensity.current.fontScale > STACK_FONT_SCALE) Column(row, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        CompanyPersonInfo(person, asked, traits, Modifier.fillMaxWidth(), onIntent)
        CompanyAction(person, together, joined, state, onIntent)
    } else Row(row, horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
        CompanyPersonInfo(person, asked, traits, Modifier.weight(1f), onIntent)
        CompanyAction(person, together, joined, state, onIntent)
    }
}

@Composable
private fun CompanyPersonInfo(person: CompanyPerson, asked: Boolean, traits: String, modifier: Modifier, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    Row(
        modifier.pressable { onIntent(DetailIntent.OpenPerson(person.userId)) }.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        Avatar(person.name, person.avatarUrl, 44.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(person.name, style = MaterialTheme.typography.titleSmall, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // `accentText` на `accentContainer` удень давав контраст 4,29:1.
            if (asked) Text(stringResource(R.string.company_wants_you), style = MaterialTheme.typography.bodySmall, color = colors.onAccentContainer)
            if (traits.isNotEmpty()) Text(traits, style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
            person.bio?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.inkTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            person.instagram?.let { Text("@$it", style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary) }
        }
    }
}

private const val STACK_FONT_SCALE = 1.3f

@Composable
private fun CompanyAction(person: CompanyPerson, together: CompanionCard?, joined: Boolean, state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val companionId = person.companionId
    when {
        // Бейдж — і перехід до компанії: ціль 48 dp і підпис дії для TalkBack.
        joined && together != null -> Box(
            Modifier.minimumInteractiveComponentSize().clip(Radius.pill)
                .clickable(onClickLabel = stringResource(R.string.company_open_a11y), role = Role.Button) { onIntent(DetailIntent.OpenEvent(together.id)) },
            contentAlignment = Alignment.Center
        ) {
            StatusBadge(stringResource(R.string.company_together), BadgeTone.Success, PoruchIcons.check)
        }
        companionId != null && together?.membership == Membership.REQUESTED ->
            StatusBadge(stringResource(R.string.request_pending), BadgeTone.Accent, PoruchIcons.clock)
        companionId != null && together?.isFull == true -> StatusBadge(stringResource(R.string.companion_full))
        companionId != null -> SecondaryButton(
            stringResource(R.string.company_ask_in), { onIntent(DetailIntent.JoinCompanion(companionId)) },
            enabled = !state.screen.mutating, compact = true
        )
        person.saidYes -> StatusBadge(stringResource(R.string.company_waiting))
        else -> SecondaryButton(
            stringResource(R.string.company_go_together), { onIntent(DetailIntent.SayCompanyYes(person.userId)) },
            enabled = !state.screen.mutating, compact = true
        )
    }
}

@Composable
private fun CompanionRows(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    val words = dateWords()
    run {
        Column(Modifier.cardSurface(Radius.md)) {
            state.screen.companions.forEachIndexed { index, card ->
                if (index > 0) HairLine()
                val (day, hour) = sessionLabel(EventSession(card.id, card.meetAt, card.timeZone), words)
                UnfoldSource(card.id, "companion", { onIntent(DetailIntent.OpenEvent(card.id)) }, bare = true) { source, open -> Row(
                    source.fillMaxWidth().pressable(onClick = open)
                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Text("$day · $hour", style = MaterialTheme.typography.labelSmall, color = colors.inkTertiary)
                        Text(
                            card.meetNote ?: stringResource(R.string.venue), style = MaterialTheme.typography.titleSmall,
                            color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            stringResource(R.string.attendees_short, card.attendeeCount, card.capacity),
                            style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary
                        )
                    }
                    when {
                        card.mine -> StatusBadge(stringResource(R.string.companion_mine), BadgeTone.Brand)
                        card.membership == Membership.APPROVED -> StatusBadge(stringResource(R.string.going), BadgeTone.Success, PoruchIcons.check)
                        card.membership == Membership.REQUESTED -> StatusBadge(stringResource(R.string.request_pending), BadgeTone.Accent, PoruchIcons.clock)
                        card.isFull -> StatusBadge(stringResource(R.string.companion_full))
                        else -> SecondaryButton(
                            stringResource(R.string.companion_join), { onIntent(DetailIntent.JoinCompanion(card.id)) },
                            enabled = !state.screen.mutating
                        )
                    }
                } }
            }
        }
    }
}

internal const val ROSTER_COLLAPSED = 3

@Preview(widthDp = 360)
@Composable
private fun PromoRowPreview() = PoruchTheme(dark = false) {
    val event = Event(
        id = "preview", title = "Музика при свічках", description = "", category = app.poruch.domain.EventCategory.MUSIC,
        city = "Київ", address = "вул. Хрещатик, 22", startsAt = "2030-11-13T18:00:00Z", endsAt = "2030-11-13T20:00:00Z",
        timeZone = "Europe/Kyiv", status = app.poruch.domain.EventStatus.PUBLISHED, latitude = 50.44, longitude = 30.52,
        listing = Listing("Internet-bilet"), promoCode = "PORIAD15", promoNote = "−15% на квитки", promoUntil = "2030-11-13T18:00:00Z"
    )
    Column(Modifier.background(Poruch.colors.canvas).padding(Spacing.page)) { PromoRow(event, "PORIAD15") {} }
}

@Preview(widthDp = 360)
@Composable
private fun PriceFactsPreview() = PoruchTheme(dark = false) {
    val event = Event(
        id = "preview", title = "Настолки в «Граніті»", description = "", category = app.poruch.domain.EventCategory.GAMES,
        city = "Київ", address = "вул. Велика Васильківська, 72", startsAt = "2026-11-07T17:00:00Z", endsAt = "2026-11-07T20:00:00Z",
        timeZone = "Europe/Kyiv", status = app.poruch.domain.EventStatus.PUBLISHED, latitude = 50.44, longitude = 30.52,
        gathering = Gathering("o", "Марта", capacity = 12, attendeeCount = 4, joined = false, price = 1500)
    )
    Column(Modifier.background(Poruch.colors.canvas).padding(Spacing.page)) { Facts(event) }
}

@Preview(widthDp = 360)
@Composable
private fun GatherBlockPreview() = PoruchTheme(dark = false) {
    fun event(joined: Boolean, state: GatherState) = Event(
        id = "preview", title = "Настолки в «Граніті»", description = "", category = app.poruch.domain.EventCategory.GAMES,
        city = "Київ", address = "вул. Велика Васильківська, 72", startsAt = "2030-11-07T17:00:00Z", endsAt = "2030-11-07T20:00:00Z",
        timeZone = "Europe/Kyiv", status = app.poruch.domain.EventStatus.PUBLISHED, latitude = 50.44, longitude = 30.52,
        gathering = Gathering(
            "o", "Марта", capacity = 12, attendeeCount = 5, joined = joined,
            goal = app.poruch.domain.GatherGoal(8, "2030-11-06T10:00:00Z", state)
        )
    )
    Column(Modifier.background(Poruch.colors.canvas).padding(Spacing.page), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        for ((joined, state) in listOf(false to GatherState.GATHERING, true to GatherState.GATHERING, true to GatherState.GATHERED, false to GatherState.UNMET)) {
            val e = event(joined, state)
            GatherBlock(DetailState(screen = app.poruch.shared.DetailScreenState(event = e)), e) {}
        }
    }
}
