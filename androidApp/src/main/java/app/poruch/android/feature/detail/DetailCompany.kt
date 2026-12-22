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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.ui.*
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

/** Хто йде: місця, організатор і ростер. Гостю дія [act] веде на вхід, [go] спершу закриває шторку. */
@Composable
internal fun People(state: DetailState, room: Gathering, act: (DetailIntent) -> Unit, go: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    var expanded by rememberSaveable { mutableStateOf(false) }
    val shown = if (expanded) state.screen.attendees else state.screen.attendees.take(ROSTER_COLLAPSED)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        state.screen.seats?.let { layout ->
            HallSeats(layout, state.screen.attendees, state.screen.event?.let { ticketStub(it) } ?: colors.ink)
            val free = room.seatsLeft
            Text(
                stringResource(R.string.detail_seats_line, room.attendeeCount.coerceAtMost(room.capacity), room.capacity) + " · " +
                    if (free > 0) pluralStringResource(R.plurals.detail_seats_free, free, free) else stringResource(R.string.detail_seats_queue_next),
                style = heavy(19f, 21f), color = colors.ink, modifier = Modifier.decorative()
            )
            // Імена й фото сервер дає лише тим, хто йде, й організатору.
            if (!room.joined && !state.screen.organizer && room.attendeeCount > 0) Text(
                stringResource(R.string.people_names_private), style = PoruchType.caption, color = colors.inkSecondary
            )
            Spacer(Modifier.height(Spacing.xs))
        }
        CardRows {
            PersonRow(
                room.organizerName.ifBlank { stringResource(R.string.organizer_short) }, state.screen.organizerAvatar,
                room.organizerId, stringResource(R.string.organizer_short), lined = true
            ) { act(DetailIntent.OpenPerson(room.organizerId)) }
            shown.forEach { person ->
                PersonRow(person.name.ifBlank { stringResource(R.string.chat_member) }, person.avatarUrl, person.userId, lined = true) {
                    act(DetailIntent.OpenPerson(person.userId))
                }
            }
            if (!expanded && state.screen.attendees.size > ROSTER_COLLAPSED) CardRow(
                null, stringResource(R.string.attendees_show_all) + " · " + state.screen.attendees.size, onClick = { expanded = true }
            )
            if (state.screen.hasChat) CardRow(
                PoruchIcons.chat, stringResource(R.string.contact_label), stringResource(R.string.chat_open_hint), { go(DetailIntent.OpenChat) }
            )
            if (state.screen.contactUrl != null) CardRow(
                PoruchIcons.link, stringResource(R.string.contact_open), stringResource(R.string.contact_members_hint), { go(DetailIntent.ConfirmContact(true)) }
            )
        }
    }
}

@Composable
internal fun PersonRow(name: String, avatarUrl: String?, userId: String, caption: String? = null, lined: Boolean = false, onClick: () -> Unit) {
    val colors = Poruch.colors
    val description = stringResource(R.string.person_open, name)
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description }.clickable(onClick = onClick)
            .then(if (lined) Modifier.ruleTop() else Modifier.padding(horizontal = Spacing.lg)).padding(vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        LiveFace(name, avatarUrl, userId, 40.dp)
        Column(Modifier.weight(1f)) {
            Text(name, style = heavy(19f, 22f), color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            caption?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.inkTertiary) }
        }
        Icon(PoruchIcons.chevronRight, null, Modifier.size(20.dp), tint = colors.inkTertiary)
    }
}

/** «З ким піти»: хто шукає, своє «хочу» й зустрічі, які вже зібрали. */
@Composable
internal fun CompanySection(state: DetailState, onIntent: (DetailIntent) -> Unit, act: (DetailIntent) -> Unit, go: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    val screen = state.screen
    val teaser = screen.companyTeaser
    val mine = teaser?.mine == true
    if (screen.companyOffer) {
        if (teaser != null && teaser.count > 0) CompanyTeaserLine(teaser)
        else if (!mine) CompanyLine(stringResource(R.string.company_none), stringResource(R.string.company_none_note), lonely = screen.event?.category)
        if (mine) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.company_searching), style = heavy(19f, 22f), color = colors.ink)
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
        } else Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            TicketButton(
                stringResource(R.string.company_want), { act(DetailIntent.WantCompany) }, Modifier.fillMaxWidth(), enabled = !screen.mutating
            )
            Text(stringResource(R.string.company_privacy), style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
        }
    }
    if (screen.companyPeople.isNotEmpty()) CardRows { screen.companyPeople.forEach { CompanyPersonRow(it, state, act, go) } }
    if (screen.companions.isNotEmpty()) CompanionRows(state, act, go)
    CardRows {
        if (screen.canInvite) CardRow(PoruchIcons.personAdd, stringResource(R.string.share_friend), onClick = { go(DetailIntent.Share) })
        if (screen.canSeekCompany) CardRow(
            PoruchIcons.social, stringResource(R.string.company_by_yourself), stringResource(R.string.company_by_yourself_note),
            { go(DetailIntent.SeekCompany(true)) }
        )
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
        else SheetTile(PoruchIcons.social)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = heavy(19f, 22f), color = colors.ink)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary) }
        }
    }
}

@Composable
private fun CompanyPersonRow(person: CompanyPerson, state: DetailState, act: (DetailIntent) -> Unit, go: (DetailIntent) -> Unit) {
    val screen = state.screen
    val together = person.companionId?.let { id -> screen.companions.firstOrNull { it.id == id } }
    val joined = together != null && (together.mine || together.membership == Membership.APPROVED)
    val asked = person.theySaidYes && !joined
    val traits = sharedLine(person.shared).orEmpty()
    val row = Modifier.fillMaxWidth().ruleTop().padding(vertical = Spacing.md)
    if (LocalDensity.current.fontScale > STACK_FONT_SCALE) Column(row, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        CompanyPersonInfo(person, asked, traits, Modifier.fillMaxWidth(), act)
        CompanyAction(person, together, joined, state, act, go)
    } else Row(row, horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
        CompanyPersonInfo(person, asked, traits, Modifier.weight(1f), act)
        CompanyAction(person, together, joined, state, act, go)
    }
}

@Composable
private fun CompanyPersonInfo(person: CompanyPerson, asked: Boolean, traits: String, modifier: Modifier, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    Row(
        modifier.pressable { onIntent(DetailIntent.OpenPerson(person.userId)) }.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        LiveFace(person.name, person.avatarUrl, person.userId, 44.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(person.name, style = heavy(19f, 22f), color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (asked) Text(stringResource(R.string.company_wants_you), style = MaterialTheme.typography.bodySmall, color = colors.accentText)
            if (traits.isNotEmpty()) Text(traits, style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
            person.bio?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.inkTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            person.instagram?.let { Text("@$it", style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary) }
        }
    }
}

private const val STACK_FONT_SCALE = 1.3f

@Composable
private fun CompanyAction(person: CompanyPerson, together: CompanionCard?, joined: Boolean, state: DetailState, act: (DetailIntent) -> Unit, go: (DetailIntent) -> Unit) {
    val companionId = person.companionId
    when {
        // Бейдж — і перехід до компанії: ціль 48 dp і підпис дії для TalkBack.
        joined && together != null -> Box(
            Modifier.minimumInteractiveComponentSize().clip(Radius.pill)
                .clickable(onClickLabel = stringResource(R.string.company_open_a11y), role = Role.Button) { go(DetailIntent.OpenEvent(together.id)) },
            contentAlignment = Alignment.Center
        ) {
            StatusBadge(stringResource(R.string.company_together), BadgeTone.Success, PoruchIcons.check)
        }
        companionId != null && together?.membership == Membership.REQUESTED ->
            StatusBadge(stringResource(R.string.request_pending), BadgeTone.Accent, PoruchIcons.clock)
        companionId != null && together?.isFull == true -> StatusBadge(stringResource(R.string.companion_full))
        companionId != null -> InkAction(stringResource(R.string.company_ask_in), !state.screen.mutating) { act(DetailIntent.JoinCompanion(companionId)) }
        person.saidYes -> StatusBadge(stringResource(R.string.company_waiting))
        else -> InkAction(stringResource(R.string.company_go_together), !state.screen.mutating) { act(DetailIntent.SayCompanyYes(person.userId)) }
    }
}

/** Дія в рядку людини чи на квитку зустрічі. */
@Composable
private fun InkAction(
    text: String, enabled: Boolean, face: Color = Poruch.colors.ink, print: Color = Poruch.colors.canvas, onClick: () -> Unit
) = Box(
    Modifier.clip(RoundedCornerShape(Corner.sm)).background(face).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = 48.dp).padding(horizontal = 14.dp),
    contentAlignment = Alignment.Center
) { Text(text, style = heavy(17f, 19f), color = print) }

/** Зустріч на цю подію — теж подія: час на корінці. */
@Composable
private fun CompanionRows(state: DetailState, act: (DetailIntent) -> Unit, go: (DetailIntent) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val words = dateWords()
        val category = state.screen.event?.category ?: EventCategory.SOCIAL
        val paper = cardPaper()
        state.screen.companions.forEach { card ->
            val (day, hour) = sessionLabel(EventSession(card.id, card.meetAt, card.timeZone), words)
            LiveTicket(
                softPaint(categoryStub(category), paper), face = paper, stubLength = 88.dp, radius = 18.dp, notch = 9.dp, modifier = Modifier.fillMaxWidth(),
                stub = { StubClock(hour, day, Paper.print, Modifier.padding(horizontal = Spacing.xs, vertical = Spacing.md), timeSize = 26f, daySize = 12f) }
            ) {
                val info = @Composable { modifier: Modifier ->
                    Column(
                        modifier.pressable(pressedScale = 1f) { go(DetailIntent.OpenEvent(card.id)) },
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
                    ) {
                        Text(
                            card.meetNote ?: stringResource(R.string.venue), style = rowTitle, color = Paper.print,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            stringResource(R.string.attendees_short, card.attendeeCount, card.capacity),
                            style = PoruchType.caption, color = Paper.printSoft
                        )
                    }
                }
                val action = @Composable {
                    when {
                        card.mine -> StatusBadge(stringResource(R.string.companion_mine), BadgeTone.Brand)
                        card.membership == Membership.APPROVED -> StatusBadge(stringResource(R.string.going), BadgeTone.Success, PoruchIcons.check)
                        card.membership == Membership.REQUESTED -> StatusBadge(stringResource(R.string.request_pending), BadgeTone.Accent, PoruchIcons.clock)
                        card.isFull -> StatusBadge(stringResource(R.string.companion_full))
                        else -> InkAction(stringResource(R.string.companion_join), !state.screen.mutating, Paper.print, Paper.face) {
                            act(DetailIntent.JoinCompanion(card.id))
                        }
                    }
                }
                val inner = Modifier.fillMaxWidth().align(Alignment.Center).padding(start = 18.dp, end = Spacing.md, top = Spacing.md, bottom = Spacing.md)
                if (LocalDensity.current.fontScale > STACK_FONT_SCALE) Column(inner, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    info(Modifier.fillMaxWidth()); action()
                } else Row(inner, horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                    info(Modifier.weight(1f)); action()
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
