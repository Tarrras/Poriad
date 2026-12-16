package app.poruch.android.feature.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.ui.*
import androidx.compose.ui.text.font.FontWeight
import app.poruch.domain.CompanionParent
import app.poruch.domain.PendingMeet
import app.poruch.domain.Event
import app.poruch.domain.GatherState
import app.poruch.domain.CompanionCard
import app.poruch.domain.CompanyPerson
import app.poruch.domain.CompanyTeaser
import app.poruch.domain.EventCategory
import androidx.compose.ui.res.pluralStringResource
import app.poruch.domain.Membership
import app.poruch.domain.EventSession
import app.poruch.domain.Gathering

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
internal fun ageLimitLabel(room: Gathering): String = room.maxAge?.let {
    stringResource(R.string.age_badge_range, room.minAge, it)
} ?: stringResource(R.string.age_badge_from, room.minAge)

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
