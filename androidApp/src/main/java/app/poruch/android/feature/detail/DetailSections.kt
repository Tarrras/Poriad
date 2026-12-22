package app.poruch.android.feature.detail

import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.Popup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.shared.DetailAction
import app.poruch.android.ui.*
import app.poruch.domain.ArtistRole
import app.poruch.domain.Event
import app.poruch.domain.FollowRules
import app.poruch.domain.EventCategory
import app.poruch.domain.Gathering

@Composable
internal fun ContactSection(state: DetailState, event: Event, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(stringResource(R.string.contact_section))
        if (state.screen.hasChat && !state.screen.organizer) {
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
        if (event.listing?.fromInstagram == true) {
            Text(stringResource(R.string.listing_claim), style = PoruchType.caption, color = Poruch.colors.inkSecondary)
            GhostButton(stringResource(R.string.listing_claim_action), { onIntent(DetailIntent.Claim) }, tone = Poruch.colors.brand)
        }
    }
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
