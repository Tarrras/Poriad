package app.poruch.android.feature.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.EventMap
import app.poruch.android.MapZoom
import app.poruch.android.R
import app.poruch.android.feature.home.capped
import app.poruch.android.ui.*
import app.poruch.domain.Attendee
import app.poruch.domain.Event
import app.poruch.domain.ListingState
import app.poruch.domain.TitleRules
import app.poruch.domain.asIndexEntry
import app.poruch.shared.DetailBar
import app.poruch.shared.LineupFollow

/** Тіло картки гостя: речення «що це», початок опису, тихий список «з ким, де, що ще» і рейка. */
@Composable
internal fun CardSections(event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit, follow: (LineupFollow, String) -> Unit) {
    val screen = state.screen
    Column(
        Modifier.padding(horizontal = Spacing.page).padding(top = Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        if (screen.canRate) RateEvent(state, onIntent)
        screen.pendingMeet?.let { pending -> screen.companionOf?.let { MeetDecision(state, event, it, pending, onIntent) } }
        GatherBlock(state, event, onIntent)
        Column {
            CardLead(event, state, onIntent)
            CompositionLocalProvider(LocalCardCategory provides event.category) {
                CardRows {
                    if (screen.room != null) RoomRow(state, onIntent)
                    else if (screen.companyOnCard) CompanyRow(state, Modifier.coachTarget(CoachTip.COMPANION, cornerRadius = 20.dp)) {
                        onIntent(DetailIntent.ShowSheet(CardSheet.PEOPLE))
                    }
                    PlaceRow(event, state, onIntent)
                    CardAction(state, onIntent, follow)
                }
            }
        }
        event.activePromo(kotlin.time.Clock.System.now())?.let { PromoRow(event, it) { onIntent(DetailIntent.PromoCopied) } }
        if (screen.myTickets.isNotEmpty() && screen.guestBar != DetailBar.OwnTicket) YourTickets(screen.myTickets)
        screen.similar?.let {
            SimilarRail(event.id, it, onIntent, Modifier.padding(top = 18.dp).bleed(Spacing.page), instead = event.isCalledOff)
        }
        CardFooter(event, state, onIntent)
    }
}

@Composable
private fun CardLead(event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    val screen = state.screen
    val notice = screen.listing?.let { stateHint(event, it) }
    Column(Modifier.padding(horizontal = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Restrictions(state)
        screen.companionOf?.let { parent ->
            Row(
                Modifier.heightIn(min = 44.dp).pressable { onIntent(DetailIntent.OpenEvent(parent.id)) },
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(PoruchIcons.social, null, Modifier.size(18.dp), tint = colors.ink)
                Text(
                    stringResource(R.string.companion_parent, TitleRules.display(parent.title)), Modifier.weight(1f, fill = false),
                    style = PoruchType.title3, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Icon(PoruchIcons.chevronRight, null, Modifier.size(15.dp), tint = colors.inkTertiary)
            }
        }
        val lead = notice ?: screen.lead
        // Коли першим іде повідомлення про стан, речення про подію лишається поруч, а не зникає.
        val text = (if (notice == null) screen.snippet else listOfNotNull(screen.lead, screen.snippet).joinToString(" ").ifEmpty { null })
            ?: stringResource(R.string.card_no_about).takeIf { screen.lead == null }
        if (lead != null || text != null) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            lead?.let { Text(it, style = PoruchType.lead.copy(lineHeight = 24.sp, fontWeight = FontWeight.SemiBold), color = colors.ink) }
            text?.let {
                Text(
                    it, color = colors.inkSecondary, maxLines = if (lead == null) 5 else 3, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontSize = 16.sp, lineHeight = 23.sp)
                )
            }
        }
        screen.listing?.sellerReport?.let { report ->
            Text(
                stringResource(
                    if (report.reported == ListingState.POSTPONED) R.string.seller_reported_postponed else R.string.seller_reported_cancelled,
                    report.sourceName
                ),
                style = PoruchType.lead, color = colors.ink
            )
        }
        val about = stringResource(R.string.about_event)
        Row(
            Modifier.heightIn(min = 48.dp).semantics(mergeDescendants = true) { contentDescription = about }
                .pressable { onIntent(DetailIntent.ShowSheet(CardSheet.ABOUT)) }.padding(end = Spacing.md),
            horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.deck_more), Modifier.decorative(), color = colors.ink,
                style = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
            )
            Icon(PoruchIcons.chevronRight, null, Modifier.size(15.dp), tint = colors.ink)
        }
    }
}

/** Організатору — запитати, артисту — стежити. Нема ні того, ні того — рядка нема. */
@Composable
private fun CardAction(state: DetailState, onIntent: (DetailIntent) -> Unit, follow: (LineupFollow, String) -> Unit) {
    val screen = state.screen
    val main = screen.mainArtist
    if (screen.canAsk) {
        val mine = screen.myQuestion
        CardRow(
            PoruchIcons.chat, stringResource(if (mine == null) R.string.ask_organizer else R.string.ask_organizer_mine),
            onClick = { onIntent(DetailIntent.OpenQuestion()) }, end = { mine?.unread?.takeIf { it > 0 }?.let { CountBadge(it) }; RowArrow() }
        )
    } else if (main != null) {
        val name = main.artist.name
        val spoken = stringResource(if (main.following) R.string.a11y_unfollow_name else R.string.a11y_follow_name, name)
        CardRow(
            if (main.following) PoruchIcons.check else PoruchIcons.bell,
            when {
                main.following -> stringResource(R.string.following)
                screen.mainArtistTitled -> stringResource(R.string.card_follow)
                else -> stringResource(R.string.a11y_follow_name, name)
            },
            modifier = Modifier.semantics { contentDescription = spoken; selected = main.following }, onClick = { follow(main, "card") }
        )
    }
}

@Composable
internal fun CardChip(
    icon: ImageVector, title: String, modifier: Modifier = Modifier,
    /** Контур, а ввімкнений — чорнило. */
    on: Boolean, onClick: () -> Unit
) {
    val colors = Poruch.colors
    val ink = if (on) colors.canvas else colors.ink
    val face = if (on) Modifier.clip(Radius.md).background(colors.ink) else Modifier.clip(Radius.md).border(2.dp, colors.ink, Radius.md)
    Row(
        modifier.semantics(mergeDescendants = true) {}.heightIn(min = 44.dp).then(face)
            .clickable(role = Role.Button, onClick = onClick).padding(start = 13.dp, end = Spacing.lg),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(19.dp), tint = ink)
        Text(title, Modifier.weight(1f, fill = false), style = heavy(capped(17f, 1.6f), capped(20f, 1.6f)), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// Де

/** Укриття чи метро поруч; без даних міста — саме місто чи коли відкриється адреса. */
@Composable
private fun placeNote(event: Event, state: DetailState): String {
    if (event.addressLocked) return addressLockedText(event)
    return state.screen.nearestShelter?.let { stringResource(R.string.card_shelter, it.distanceMeters) }
        ?: state.screen.nearestMetro?.let { stringResource(R.string.card_metro, it.distanceMeters) } ?: event.city
}

@Composable
internal fun addressLockedText(event: Event): String =
    stringResource(if (event.gathering?.approvalRequired == true) R.string.address_after_approval else R.string.address_after_join)

/**
 * Мапа місця без жестів. Шпилька вища за пів мініатюри, тож мапа більша униз на [drop]; туди ж ховається підпис джерела:
 * цілим він — у шторці.
 */
@Composable
internal fun MiniMap(event: Event, onClick: () -> Unit, modifier: Modifier = Modifier, drop: Dp = 0.dp) {
    // Мапу вбудовуємо після другого кадру: MapView і стиль — найдорожче на екрані, і перехід чекав на них.
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { withFrameNanos {}; withFrameNanos {}; ready = true }
    // Той самий список між перескладаннями: інакше міні-мапа переписувала GeoJSON на кожне.
    val pins = remember(event) { listOf(event.asIndexEntry()) }
    Box(modifier.clipToBounds().background(Poruch.colors.surfaceMuted)) {
        if (ready) EventMap(
            pins, event.latitude, event.longitude,
            Modifier.fillMaxSize().layout { map, box ->
                val placed = map.measure(Constraints.fixed(box.maxWidth, box.maxHeight + drop.roundToPx()))
                layout(box.maxWidth, box.maxHeight) { placed.place(0, 0) }
            },
            centerZoom = MapZoom.street, interactive = false, hiddenFromAccessibility = true
        )
        // Прозорий шар ловить дотик: MapView з вимкненими жестами все одно поглинає його.
        Box(Modifier.matchParentSize().pointerInput(onClick) { detectTapGestures { onClick() } })
    }
}

@Composable
private fun PlaceRow(event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit) = CardRow(
    PoruchIcons.pin, if (event.addressLocked) event.city else state.screen.street ?: event.placeLabel, placeNote(event, state),
    { onIntent(DetailIntent.ShowSheet(CardSheet.PLACE)) }, end = { RowArrow() }
)

/** «З ким піти» — рядок над адресою: компанія важливіша, але не кричить. Той самий на картці й у «Про подію». */
@Composable
internal fun ColumnScope.CompanyRow(state: DetailState, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val count = state.screen.companyCount
    val mine = state.screen.companyTeaser?.mine == true
    CardRow(
        PoruchIcons.social,
        when {
            count > 0 -> pluralStringResource(R.plurals.company_reason, count, count)
            mine -> stringResource(R.string.company_searching)
            else -> stringResource(R.string.home_with_whom)
        },
        when {
            count > 0 -> stringResource(R.string.card_company_me_too).takeIf { mine }
            mine -> stringResource(R.string.company_searching_note)
            else -> stringResource(R.string.card_company_note)
        }, onClick, modifier, end = {
            // Обличчя бачать лише ті, хто теж шукає (`company_privacy`), тож решті — кола без імен.
            if (count > 0) RowFaces(state.screen.companyPeople.map { Attendee(it.userId, it.name, it.avatarUrl) }, count)
            RowArrow()
        }
    )
}

/** Зустріч: скільки місць зайнято й хто вже йде. */
@Composable
private fun RoomRow(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val room = state.screen.room ?: return
    val free = room.seatsLeft
    CardRow(
        PoruchIcons.social,
        if (room.capacity > 0) stringResource(R.string.detail_seats_line, room.attendeeCount, room.capacity) else room.organizerName,
        when {
            room.capacity <= 0 -> stringResource(R.string.organizer_short)
            free > 0 -> pluralStringResource(R.plurals.detail_seats_free, free, free)
            else -> stringResource(R.string.detail_seats_queue_next)
        },
        { onIntent(DetailIntent.ShowSheet(CardSheet.PEOPLE)) }, end = { RowFaces(state.screen.attendees, 0); RowArrow() }
    )
}

@Composable
private fun RowArrow() = Icon(PoruchIcons.chevronRight, null, Modifier.size(18.dp), tint = Poruch.colors.inkSecondary)

/** Без людей — [blank] кіл без імен. */
@Composable
private fun RowFaces(people: List<Attendee>, blank: Int) {
    val colors = Poruch.colors
    Row(Modifier.decorative(), horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
        if (people.isNotEmpty()) people.take(FACES).forEach { LiveFace(it.name, it.avatarUrl, it.userId, 34.dp, ring = colors.surface) }
        else repeat(blank.coerceAtMost(FACES)) {
            Box(
                Modifier.size(34.dp).background(colors.surface, CircleShape).padding(2.dp).background(colors.surfaceMuted, CircleShape),
                contentAlignment = Alignment.Center
            ) { Icon(PoruchIcons.person, null, Modifier.size(17.dp), tint = colors.ink) }
        }
    }
}

// Низ

@Composable
private fun CardFooter(event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        val listing = state.screen.listing
        if (event.organizerId != null) FooterLink(stringResource(R.string.block_user), Modifier.weight(1f)) { onIntent(DetailIntent.ConfirmBlock(true)) }
        // Афіша завжди підписана джерелом: атрибуція обов'язкова.
        else Text(
            listOfNotNull(listing?.badge(), state.screen.checked?.let { checkedText(it) }).joinToString("\n"), Modifier.weight(1f),
            style = PoruchType.caption, color = colors.inkSecondary
        )
        FooterLink(stringResource(R.string.chat_report)) { onIntent(DetailIntent.ShowReport(ReportTarget.EVENT)) }
    }
}

@Composable
private fun FooterLink(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(modifier) {
    Box(Modifier.heightIn(min = 48.dp).pressable(onClick = onClick), contentAlignment = Alignment.CenterStart) {
        Text(text, style = PoruchType.caption, color = Poruch.colors.inkSecondary)
    }
}

private const val FACES = 3
