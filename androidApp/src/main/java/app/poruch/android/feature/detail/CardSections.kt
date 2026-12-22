package app.poruch.android.feature.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalDensity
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
import app.poruch.domain.Event
import app.poruch.domain.EventCategory
import app.poruch.domain.ListingState
import app.poruch.domain.TitleRules
import app.poruch.domain.asIndexEntry
import app.poruch.shared.DetailBar
import app.poruch.shared.LineupFollow

/** Тіло картки гостя: речення «що це», одна кнопка поруч із «Детальніше», місце з компанією і рейка. */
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
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardLead(event, state, onIntent, follow)
            if (screen.room != null) CardTiles(event, state, onIntent) else {
                if (screen.companyOnCard) CompanyPanel(event, state, Modifier.coachTarget(CoachTip.COMPANION, cornerRadius = 20.dp)) {
                    onIntent(DetailIntent.ShowSheet(CardSheet.PEOPLE))
                }
                CardPlaceBlock(event, state, onIntent)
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
private fun CardLead(event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit, follow: (LineupFollow, String) -> Unit) {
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
        (notice ?: screen.lead)?.let {
            Text(it, style = if (it.length > LONG_LEAD) PoruchType.brandTitle3 else PoruchType.brandTitle2, color = colors.ink)
        }
        if (notice == null) screen.snippet?.let {
            Text(
                it, color = colors.inkSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
            )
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
        val more = @Composable {
            Row(
                Modifier.heightIn(min = 44.dp).semantics(mergeDescendants = true) { contentDescription = about }
                    .pressable { onIntent(DetailIntent.ShowSheet(CardSheet.ABOUT)) }.padding(end = Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.deck_more), Modifier.decorative(), color = colors.inkSecondary,
                    style = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                )
                Icon(PoruchIcons.chevronRight, null, Modifier.size(15.dp), tint = colors.inkSecondary)
            }
        }
        if (LocalDensity.current.fontScale >= STACKED) Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            more(); CardAction(state, onIntent, follow)
        } else Row(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
        ) {
            more(); CardAction(state, onIntent, follow)
        }
    }
}

/** Організатору — запитати, артисту — стежити. Нема ні того, ні того — праворуч порожньо. */
@Composable
private fun CardAction(state: DetailState, onIntent: (DetailIntent) -> Unit, follow: (LineupFollow, String) -> Unit) {
    val screen = state.screen
    val main = screen.mainArtist
    if (screen.canAsk) {
        val mine = screen.myQuestion
        CardChip(
            PoruchIcons.chat, stringResource(if (mine == null) R.string.ask_organizer else R.string.ask_organizer_mine), badge = mine?.unread ?: 0
        ) { onIntent(DetailIntent.OpenQuestion()) }
    } else if (main != null) {
        val name = main.artist.name
        val spoken = stringResource(if (main.following) R.string.a11y_unfollow_name else R.string.a11y_follow_name, name)
        CardChip(
            if (main.following) PoruchIcons.check else PoruchIcons.bell,
            when {
                main.following -> stringResource(R.string.following)
                screen.mainArtistTitled -> stringResource(R.string.card_follow)
                else -> stringResource(R.string.a11y_follow_name, name)
            },
            Modifier.semantics { contentDescription = spoken; selected = main.following }
        ) { follow(main, "card") }
    }
}

@Composable
internal fun CardChip(
    icon: ImageVector, title: String, modifier: Modifier = Modifier, badge: Int = 0,
    /** Перемикач на білому рядку шторки: контур, а ввімкнений — чорнило. null — біла кнопка на полотні картки. */
    on: Boolean? = null, onClick: () -> Unit
) {
    val colors = Poruch.colors
    val ink = if (on == true) colors.canvas else colors.ink
    val face = when (on) {
        null -> Modifier.cardSurface(Radius.md)
        true -> Modifier.clip(Radius.md).background(colors.ink)
        false -> Modifier.clip(Radius.md).border(2.dp, colors.ink, Radius.md)
    }
    Row(
        modifier.semantics(mergeDescendants = true) {}.heightIn(min = 44.dp).then(face)
            .clickable(role = Role.Button, onClick = onClick).padding(start = 13.dp, end = Spacing.lg),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(19.dp), tint = ink)
        Text(title, Modifier.weight(1f, fill = false), style = heavy(capped(17f, 1.6f), capped(20f, 1.6f)), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (badge > 0) CountBadge(badge)
    }
}

// Де

/** Укриття й метро поруч; без даних міста — саме місто чи коли відкриється адреса. */
@Composable
private fun placeNotes(event: Event, state: DetailState): List<String> {
    if (event.addressLocked) return listOf(addressLockedText(event))
    return listOfNotNull(
        state.screen.nearestShelter?.let { stringResource(R.string.card_shelter, it.distanceMeters) },
        state.screen.nearestMetro?.let { stringResource(R.string.card_metro, it.distanceMeters) }
    ).ifEmpty { listOf(event.city) }
}

@Composable
internal fun addressLockedText(event: Event): String =
    stringResource(if (event.gathering?.approvalRequired == true) R.string.address_after_approval else R.string.address_after_join)

@Composable
private fun TileText(title: String, note: String?, modifier: Modifier = Modifier, size: Float = 21f) {
    val colors = Poruch.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, style = heavy(capped(size, 1.6f), capped(size + 2f, 1.6f)), color = colors.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
        note?.takeIf { it.isNotBlank() }?.let { Text(it, style = PoruchType.caption, color = colors.inkSecondary) }
    }
}

@Composable
private fun PlaceText(event: Event, state: DetailState, notes: Int, modifier: Modifier = Modifier, size: Float = 21f) = TileText(
    if (event.addressLocked) event.city else state.screen.street ?: event.placeLabel,
    placeNotes(event, state).take(notes).joinToString("\n"), modifier, size
)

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
private fun CardPlaceBlock(event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val open = remember(onIntent) { { onIntent(DetailIntent.ShowSheet(CardSheet.PLACE)) } }
    Box(
        Modifier.fillMaxWidth().cardSurface(TILE).clickable(role = Role.Button, onClick = open).semantics(mergeDescendants = true) {},
        contentAlignment = Alignment.CenterStart
    ) {
        PlaceText(
            event, state, notes = 1, size = 19f,
            modifier = Modifier.fillMaxWidth().heightIn(min = 66.dp).wrapContentHeight()
                .padding(start = Spacing.lg, end = if (event.addressLocked) Spacing.lg else 126.dp, top = 10.dp, bottom = 10.dp)
        )
        if (!event.addressLocked) MiniMap(event, open, Modifier.matchParentSize().wrapContentWidth(Alignment.End).width(118.dp), drop = 44.dp)
    }
}

/**
 * «З ким піти» — головне після «коли», тож плашка кольору жанру, а адреса під нею тихіша. Та сама на картці й у
 * «Про подію».
 */
@Composable
internal fun CompanyPanel(event: Event, state: DetailState, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val print = genrePrint(event.category)
    val count = state.screen.companyCount
    val mine = state.screen.companyTeaser?.mine == true
    val big = LocalDensity.current.fontScale >= STACKED
    Row(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.pressable(shape = TILE, onClick = onClick)
            .background(categoryStub(event.category), TILE).heightIn(min = 92.dp)
            .padding(start = if (count > 0 || big) 18.dp else 10.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically
    ) {
        if (count == 0 && !big) MiniTickets(MiniTicketsKind.Pair, listOf(event.category), Modifier.size(86.dp, 64.dp), side = 88.dp, print = print)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                when {
                    count > 0 -> pluralStringResource(R.plurals.company_reason, count, count)
                    mine -> stringResource(R.string.company_searching)
                    else -> stringResource(R.string.home_with_whom)
                },
                style = heavy(capped(28f, 1.4f), capped(29f, 1.4f)), color = print
            )
            when {
                count > 0 -> stringResource(R.string.card_company_me_too).takeIf { mine }
                mine -> stringResource(R.string.company_searching_note)
                else -> stringResource(R.string.card_company_note)
            }?.let { Text(it, style = TextStyle(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold), color = print) }
            if (count > 0) CompanyFaces(event, state, Modifier.padding(top = Spacing.xs).decorative())
        }
        Box(Modifier.size(44.dp).background(Paper.print, RoundedCornerShape(Corner.sm)), contentAlignment = Alignment.Center) {
            Icon(PoruchIcons.arrowRight, null, Modifier.size(20.dp), tint = Paper.face)
        }
    }
}

@Composable
private fun CompanyFaces(event: Event, state: DetailState, modifier: Modifier) {
    val screen = state.screen
    val ring = categoryStub(event.category)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy((-9).dp)) {
        if (screen.companyPeople.isNotEmpty()) screen.companyPeople.take(FACES).forEach {
            LiveFace(it.name, it.avatarUrl, it.userId, 42.dp, ring = ring)
        } else {
            // Обличчя бачать лише ті, хто теж шукає (`company_privacy`), тож решті — кола без імен.
            repeat(screen.companyCount.coerceAtMost(FACES)) {
                Box(
                    Modifier.size(42.dp).background(ring, CircleShape).padding(3.dp).background(Paper.face, CircleShape),
                    contentAlignment = Alignment.Center
                ) { Icon(PoruchIcons.person, null, Modifier.size(20.dp), tint = Paper.print) }
            }
        }
    }
}

@Composable
private fun CardTiles(event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val place = remember(onIntent) { { onIntent(DetailIntent.ShowSheet(CardSheet.PLACE)) } }
    val people = { onIntent(DetailIntent.ShowSheet(CardSheet.PEOPLE)) }
    val where = @Composable { modifier: Modifier ->
        CardTile(place, modifier) {
            PlaceText(event, state, notes = 1, Modifier.padding(start = Spacing.lg, end = Spacing.lg, top = 14.dp, bottom = 10.dp))
            if (!event.addressLocked) MiniMap(event, place, Modifier.fillMaxWidth().height(62.dp), drop = 56.dp)
        }
    }
    val who = @Composable { modifier: Modifier ->
        CardTile(people, modifier) {
            WhoText(state, Modifier.padding(start = Spacing.lg, end = Spacing.lg, top = 14.dp, bottom = 10.dp))
            WhoPicture(event, state, Modifier.padding(start = Spacing.lg, end = Spacing.lg, bottom = 14.dp).decorative())
        }
    }
    if (LocalDensity.current.fontScale >= STACKED) Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        where(Modifier.fillMaxWidth()); who(Modifier.fillMaxWidth())
    } else Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        where(Modifier.weight(1f).fillMaxHeight()); who(Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun CardTile(onClick: () -> Unit, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.heightIn(min = 134.dp).cardSurface(TILE).clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) {},
    verticalArrangement = Arrangement.SpaceBetween, content = content
)

@Composable
private fun WhoText(state: DetailState, modifier: Modifier) {
    val room = state.screen.room ?: return
    val free = room.seatsLeft
    TileText(
        if (room.capacity > 0) stringResource(R.string.detail_seats_line, room.attendeeCount, room.capacity) else room.organizerName,
        when {
            room.capacity <= 0 -> stringResource(R.string.organizer_short)
            free > 0 -> pluralStringResource(R.plurals.detail_seats_free, free, free)
            else -> stringResource(R.string.detail_seats_queue_next)
        }, modifier
    )
}

@Composable
private fun WhoPicture(event: Event, state: DetailState, modifier: Modifier) {
    val screen = state.screen
    val seats = screen.tileSeats
    val room = screen.room
    val ring = Poruch.colors.surface
    if (screen.attendees.isNotEmpty()) Row(modifier, horizontalArrangement = Arrangement.spacedBy((-10).dp)) {
        screen.attendees.take(FACES).forEach { LiveFace(it.name, it.avatarUrl, it.userId, 46.dp, ring = ring) }
    } else if (seats != null) SeatDots(seats, ticketStub(event), modifier, size = SeatSize.Small)
    else if (room != null) LiveFace(room.organizerName, screen.organizerAvatar, room.organizerId, 46.dp, modifier)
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

private val TILE = RoundedCornerShape(20.dp)
private const val FACES = 3
private const val LONG_LEAD = 140
private const val STACKED = 1.3f
