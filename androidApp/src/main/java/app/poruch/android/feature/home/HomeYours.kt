package app.poruch.android.feature.home

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import app.poruch.domain.Countdown
import app.poruch.domain.EventCategory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.Context
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit
import androidx.compose.ui.tooling.preview.Preview
import app.poruch.android.DECK_WEEK
import app.poruch.android.SAVE_ASKED
import app.poruch.android.PROMPTS
import app.poruch.android.R
import app.poruch.shared.PoruchApp
import org.koin.compose.koinInject
import app.poruch.android.platform.openInMaps
import app.poruch.android.ui.*
import app.poruch.domain.Event
import app.poruch.domain.HomeRules
import app.poruch.domain.RadarDate
import java.time.LocalDate
import java.time.ZoneId
import app.poruch.shared.PersonalRow
import androidx.compose.ui.platform.LocalResources

@Composable
internal fun GuestLoginRow(onIntent: (HomeIntent) -> Unit) {
    val colors = Poruch.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.page)
            .minimumInteractiveComponentSize()
            .pressable(pressedScale = 1f) { onIntent(HomeIntent.OpenProfile) }
            .padding(horizontal = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Icon(PoruchIcons.lock, null, Modifier.size(14.dp), tint = colors.inkSecondary)
        Text(
            stringResource(R.string.guest_home_slim),
            style = MaterialTheme.typography.labelMedium,
            color = colors.inkSecondary,
            modifier = Modifier.weight(1f)
        )
        Icon(PoruchIcons.chevronRight, null, Modifier.size(16.dp), tint = colors.inkSecondary)
    }
}

// Поріг accessibility-розмірів iOS: рейка стає стовпцем, сітка — на колонку менше, постер — на всю ширину.
@Composable
internal fun stackedHome() = LocalDensity.current.fontScale >= 1.5f

private val YourTile = 52.dp

@Composable
internal fun PersonalSection(state: HomeState, onIntent: (HomeIntent) -> Unit) {
    val app = koinInject<PoruchApp>()
    val context = LocalContext.current
    val prompts = remember { context.getSharedPreferences(PROMPTS, Context.MODE_PRIVATE) }
    var opened by remember { mutableStateOf(prompts.getString(DECK_WEEK, null)) }
    var deckOpen by rememberSaveable { mutableStateOf(false) }
    val screen = state.screen
    val slots = screen.yours(opened != screen.deckWeek)
    if (deckOpen && screen.deck.isNotEmpty()) Dialog({ deckOpen = false }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DeckScreen(app, screen.deck) { deckOpen = false }
    }
    if (slots.isEmpty) return
    val now = kotlin.time.Clock.System.now()
    val zoneId = ZoneId.systemDefault().id
    val personal = screen.personal.take(slots.plans)
    val lead = personal.firstOrNull { HomeRules.isLead(it.event, it.chat != null || it.requests > 0, now, zoneId) }
    val inset = Modifier.padding(start = Spacing.lg + YourTile + Spacing.md)
    val rows = buildList<@Composable () -> Unit> {
        personal.filter { it !== lead }.forEach { row -> add { PlanRow(row, onIntent) } }
        if (slots.waiting) add { WaitingRow(screen.moreWaiting, onIntent) }
        if (slots.deck) add {
            YourRow(
                null, stringResource(R.string.deck_title), stringResource(R.string.deck_row_subtitle),
                onClick = {
                    // SAVE_ASKED: про сповіщення питає кінець стосу, а не перша закладка в ньому.
                    prompts.edit { putString(DECK_WEEK, screen.deckWeek); putBoolean(SAVE_ASKED, true) }
                    opened = screen.deckWeek
                    deckOpen = true
                },
                tile = { MiniTickets(MiniTicketsKind.Deck, listOf(EventCategory.FOOD, EventCategory.ART, EventCategory.MUSIC), side = YourTile) }
            ) { Chevron() }
        }
        screen.radarDates.take(slots.dates).forEach { date -> add { DateRow(date, onIntent) } }
        if (slots.follows) add {
            FollowsRow(screen.followLine(slots.dates), screen.followed, screen.newFollowEvents, screen.followNames.isEmpty()) {
                onIntent(HomeIntent.OpenFollows)
            }
        }
    }
    Column(
        Modifier.padding(horizontal = Spacing.page).padding(top = Spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        SectionHeader(
            stringResource(R.string.home_yours),
            actionLabel = if (screen.personal.isEmpty()) null else stringResource(R.string.my_events),
            onAction = { onIntent(HomeIntent.OpenMyEvents) }
        )
        lead?.let { NextPlanCard(it, onIntent) }
        if (rows.isNotEmpty()) GroupedRows {
            rows.forEachIndexed { position, row ->
                if (position > 0) HairLine(inset)
                row()
            }
        }
    }
}

@Composable
private fun Chevron() = Icon(PoruchIcons.chevronRight, null, Modifier.size(18.dp), tint = Poruch.colors.inkTertiary)

private val RADAR_DAY = java.time.format.DateTimeFormatter.ofPattern("EE d.MM", java.util.Locale.forLanguageTag("uk"))

@Composable
private fun DateRow(date: RadarDate, onIntent: (HomeIntent) -> Unit) {
    val day = runCatching {
        java.time.OffsetDateTime.parse(date.event.startsAt).atZoneSameInstant(ZoneId.of(date.event.timeZone)).format(RADAR_DAY).uppercase()
    }.getOrNull()
    val id = date.event.eventId
    UnfoldSource(id, "radar", { onIntent(HomeIntent.OpenEvent(id, "radar")) }, bare = true) { source, open ->
        YourRow(
            day, date.event.displayTitle, date.artists.joinToString(", "),
            onClick = open,
            tile = {
                Box(
                    Modifier.size(YourTile).clip(Radius.sm).background(categoryGradient(date.event.category)),
                    contentAlignment = Alignment.Center
                ) { Icon(categoryIcon(date.event.category), null, Modifier.size(24.dp), tint = categoryInk(date.event.category)) }
            },
            modifier = source,
            brandTitle = true
        ) { Chevron() }
    }
}

@Composable
private fun YourTileIcon(icon: ImageVector) {
    val colors = Poruch.colors
    Box(
        Modifier
            .size(YourTile)
            .background(colors.surfaceMuted, Radius.sm),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = colors.ink)
    }
}

@Composable
private fun WaitingRow(count: Int, onIntent: (HomeIntent) -> Unit) {
    YourRow(
        overline = null,
        title = stringResource(R.string.home_waiting_more, count),
        subtitle = stringResource(R.string.home_waiting_more_hint),
        onClick = { onIntent(HomeIntent.OpenMyEvents) },
        tile = { YourTileIcon(PoruchIcons.chat) }
    ) {
        Icon(
            PoruchIcons.chevronRight,
            null,
            Modifier.size(18.dp),
            tint = Poruch.colors.inkTertiary
        )
    }
}

@Composable
private fun YourRow(
    overline: String?, title: String, subtitle: String?, onClick: () -> Unit,
    tile: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    chat: Pair<Int, () -> Unit>? = null,
    brandTitle: Boolean = false,
    trailing: @Composable () -> Unit = {}
) {
    val colors = Poruch.colors
    val stacked = stackedHome()
    val metaLines = if (stacked) 3 else 1
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) {}
                .pressable(pressedScale = 1f, onClick = onClick),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tile()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                overline?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkTertiary,
                        maxLines = metaLines,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    title,
                    style = if (brandTitle) PoruchType.brandTitle3 else MaterialTheme.typography.titleSmall,
                    color = colors.ink,
                    maxLines = if (stacked) 4 else 2,
                    overflow = TextOverflow.Ellipsis
                )
                subtitle?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = metaLines,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (chat == null) trailing()
        }
        chat?.let { (count, open) ->
            val label = stringResource(R.string.home_chat_a11y, count)
            Box(
                Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .pressable(onClick = open)
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center
            ) { CountBadge(count) }
        }
    }
}

@Composable
private fun PlanRow(row: PersonalRow, onIntent: (HomeIntent) -> Unit) {
    val event = row.event
    val role = when {
        event.isCancelled -> stringResource(R.string.cancelled_short)
        event.hasEnded(kotlin.time.Clock.System.now()) -> null
        else -> event.listing?.let { listingStamp(it)?.first }
            ?: stringResource(if (row.organizing) R.string.home_role_organizer else R.string.going)
    }
    val detail = row.requests.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.requests_count, it, it) }
        ?: row.chat?.let { chat ->
            val body = chat.lastBody.replace('\n', ' ')
            if (body.isBlank()) pluralStringResource(R.plurals.chat_unread_count, chat.unread, chat.unread)
            else stringResource(R.string.home_chat_preview, chat.lastAuthorName.ifBlank { stringResource(R.string.chat_member) }, body)
        } ?: event.placeLabel
    val subtitle = listOfNotNull(role, detail.takeIf { it.isNotBlank() }).joinToString(" · ")
    UnfoldSource(event.id, "home_your", { onIntent(HomeIntent.OpenEvent(event.id, "home_your")) }, bare = true) { source, open ->
        YourRow(
            cardOverline(event, dateWords()),
            event.cardTitle,
            subtitle,
            onClick = open,
            tile = { EventImage(event, Modifier
                .size(YourTile)
                .clip(Radius.sm), glyphSize = 24.dp) },
            modifier = source,
            chat = row.chat?.takeIf { row.requests == 0 }?.let { it.unread to { onIntent(HomeIntent.OpenChat(event.id)) } },
            brandTitle = true
        ) { Chevron() }
    }
}

@Composable
private fun PlanButton(
    text: String,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
    onClick: () -> Unit
) {
    val colors = Poruch.colors
    val content = if (highlight) colors.onBrand else colors.ink
    Row(
        modifier
            .heightIn(min = 48.dp)
            .background(if (highlight) colors.brand else colors.brandContainer, ButtonShape)
            .clip(ButtonShape)
            .pressable(onClick = onClick)
            .padding(horizontal = Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon?.let { Icon(it, null, Modifier.size(16.dp), tint = content) }
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Найближчий план — горизонтальний квиток «Ваше» (превʼю v3): назва, де й ваша роль, живий відлік; під ним — карта,
 * чат і заявки.
 */
@Composable
private fun NextPlanCard(row: PersonalRow, onIntent: (HomeIntent) -> Unit) {
    val colors = Poruch.colors
    val context = LocalContext.current
    val event = row.event
    val open = { onIntent(HomeIntent.OpenEvent(event.id, "home_your")) }
    val words = dateWords()
    val (time, day) = remember(event, words) { stubParts(event, words, medium = true) }
    val countdown = rememberCountdown(event, withinDays = Countdown.TICKET_DAYS)
    val today = runCatching {
        java.time.Instant.parse(event.startsAt).atZone(ZoneId.systemDefault())
            .toLocalDate() == LocalDate.now()
    }.getOrDefault(false)
    val chat = row.chat
    val preview = chat?.takeIf { it.lastBody.isNotBlank() }?.let {
        stringResource(
            R.string.home_chat_preview,
            it.lastAuthorName.ifBlank { stringResource(R.string.chat_member) },
            it.lastBody.replace('\n', ' ')
        )
    }
    val role = when {
        event.isCancelled -> stringResource(R.string.cancelled_short)
        event.listing != null -> event.listing?.let { listingStamp(it)?.first }
        row.requests > 0 -> stringResource(R.string.home_requests_short, row.requests)
        row.organizing -> stringResource(R.string.home_role_organizer)
        else -> stringResource(R.string.going)
    }
    val base = ticketA11yLabel(event)
    val res = LocalResources.current
    val upright = stackedHome()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        LiveTicket(
            ticketStub(event), stub = { StubClock(time, day, ticketPrint(event)) },
            Modifier
                .fillMaxWidth()
                .heightIn(min = 118.dp)
                .ticketSemantics({ a11yWith(base, role, countdown.value?.let { countdownText(res, it) }, preview) }, open)
                .pressable(role = null, shape = RoundedCornerShape(Corner.ticket), onClick = open),
            face = colors.surface
        ) {
            Column(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    event.cardTitle, style = PoruchType.section.copy(fontSize = 21.sp, lineHeight = 22.sp), color = colors.ink,
                    maxLines = if (upright) 4 else 2, overflow = TextOverflow.Ellipsis
                )
                val line = preview ?: listOfNotNull(
                    event.placeLabel.takeIf { it.isNotBlank() }, role?.replaceFirstChar { it.lowercase() }
                ).joinToString(" · ")
                if (line.isNotBlank()) Text(
                    line, style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary,
                    maxLines = if (upright) 3 else 2, overflow = TextOverflow.Ellipsis
                )
                Ticking(countdown) { c ->
                    c?.let {
                        Text(
                            countdownText(it).uppercase(), style = stubWord(14f, if (it.isHot) colors.hot else colors.inkSecondary),
                            maxLines = 1
                        )
                    }
                }
            }
        }
        // Три дії в ряд — без гліфів: на 360 dp з ними написи обрізались.
        val glyphs = row.requests == 0
        val buttons = @Composable { width: Modifier ->
            if (!event.addressLocked) PlanButton(
                stringResource(R.string.open_in_maps), PoruchIcons.directions.takeIf { glyphs }, width,
                highlight = today && !event.hasStarted(kotlin.time.Clock.System.now())
            ) { context.openInMaps(event) }
            PlanButton(
                if (chat != null) stringResource(
                    R.string.chat_short_unread,
                    chat.unread
                ) else stringResource(R.string.chat_short),
                PoruchIcons.chat.takeIf { glyphs }, width, highlight = chat != null
            ) { onIntent(HomeIntent.OpenChat(event.id)) }
            if (row.requests > 0) PlanButton(
                stringResource(R.string.home_requests_short, row.requests),
                null,
                width,
                highlight = true
            ) { onIntent(HomeIntent.OpenRequests(event.id)) }
        }
        if (LocalDensity.current.fontScale >= 1.3f) Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            buttons(Modifier.fillMaxWidth())
        } else Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) { buttons(Modifier.weight(1f)) }
    }
}

@Composable
private fun FollowsRow(names: List<String>, events: List<Event>, new: Int, artistsOnly: Boolean, onClick: () -> Unit) {
    val colors = Poruch.colors
    val lead = if (artistsOnly) 1 else 2
    val shown =
        if (names.isEmpty()) events.firstOrNull()?.displayTitle.orEmpty() else names.take(lead).joinToString(", ")
    YourRow(
        overline = null, title = stringResource(R.string.follows_title),
        subtitle = when {
            names.size <= lead -> shown
            artistsOnly -> "$shown " + pluralStringResource(R.plurals.home_follows_more_artists, names.size - lead, names.size - lead)
            else -> stringResource(R.string.home_follows_more, shown, names.size - lead)
        },
        onClick = onClick,
        tile = { YourTileIcon(PoruchIcons.bellActive) }
    ) {
        if (new > 0) StatusBadge(
            pluralStringResource(R.plurals.follows_new, new, new),
            BadgeTone.Accent
        )
        else Icon(PoruchIcons.chevronRight, null, Modifier.size(18.dp), tint = colors.inkTertiary)
    }
}

@Preview(widthDp = 360)
@Composable
private fun NextPlanPreview() = PoruchTheme(dark = false) {
    Column(Modifier.background(Poruch.colors.canvas).padding(Spacing.page), verticalArrangement = Arrangement.spacedBy(Spacing.xl)) {
        NextPlanCard(PersonalRow(PREVIEW_PLAN, null, 0, organizing = true)) {}
        NextPlanCard(PersonalRow(PREVIEW_PLAN.copy(id = "going", category = app.poruch.domain.EventCategory.MUSIC), null, 2, organizing = false)) {}
    }
}

@Preview(widthDp = 360)
@Composable
private fun NextPlanDarkPreview() = PoruchTheme(dark = true) {
    Column(Modifier.background(Poruch.colors.canvas).padding(Spacing.page), verticalArrangement = Arrangement.spacedBy(Spacing.xl)) {
        NextPlanCard(PersonalRow(PREVIEW_PLAN.copy(id = "cancelled", status = app.poruch.domain.EventStatus.CANCELLED), null, 0, organizing = false)) {}
        NextPlanCard(PersonalRow(PREVIEW_PLAN.copy(id = "requests"), null, 2, organizing = true)) {}
    }
}

@Preview(widthDp = 360, fontScale = 1.5f)
@Composable
private fun NextPlanLargeFontPreview() = PoruchTheme(dark = false) {
    Box(Modifier.background(Poruch.colors.canvas).padding(Spacing.page)) {
        NextPlanCard(PersonalRow(PREVIEW_PLAN, null, 0, organizing = false)) {}
    }
}

private val PREVIEW_PLAN = Event(
    id = "preview", title = "Вечір настільних ігор у «Протісто»", description = "", category = app.poruch.domain.EventCategory.GAMES,
    city = "Київ", address = "вул. Велика Васильківська, 5", startsAt = "2026-11-07T17:00:00Z", endsAt = "2026-11-07T20:00:00Z",
    timeZone = "Europe/Kyiv", status = app.poruch.domain.EventStatus.PUBLISHED, latitude = 50.44, longitude = 30.52
)
