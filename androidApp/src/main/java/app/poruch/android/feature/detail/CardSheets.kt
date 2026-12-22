package app.poruch.android.feature.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.feature.home.capped
import app.poruch.android.ui.*
import app.poruch.domain.ArtistRole
import app.poruch.domain.Event
import app.poruch.domain.EventCategory
import app.poruch.domain.EventSession
import app.poruch.domain.FollowRules
import app.poruch.domain.TitleRules
import app.poruch.shared.LineupFollow

/** Шторки картки події: на екрані — лише те, що вирішує «йти чи ні», решта тут. */
enum class CardSheet { ABOUT, PLACE, PEOPLE, DATES, TICKETS }

@Composable
internal fun CardSheets(
    sheet: CardSheet, event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit,
    follow: (LineupFollow, String) -> Unit, addTicket: (String) -> Unit
) = key(sheet) {
    val screen = state.screen
    val colors = Poruch.colors
    val paint = softPaint(ticketStub(event), colors.canvas, 0.2f)
    PoruchSheet({ onIntent(DetailIntent.ShowSheet(null)) }, container = colors.canvas, band = paint to colors.ink) { scope ->
        // Перехід — після закриття шторки: інакше вона лишалась би над новим екраном.
        val go: (DetailIntent) -> Unit = { scope.close { onIntent(it) } }
        // Гостя така дія веде на вхід.
        val act: (DetailIntent) -> Unit = { if (screen.signedIn) onIntent(it) else go(it) }
        CompositionLocalProvider(LocalCardCategory provides event.category) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                SheetStub(
                    when (sheet) {
                        CardSheet.ABOUT -> stringResource(R.string.about_event)
                        CardSheet.PLACE -> if (event.addressLocked) event.city else event.placeLabel
                        CardSheet.PEOPLE -> stringResource(if (screen.room == null) R.string.home_with_whom else R.string.detail_who_goes)
                        CardSheet.DATES -> stringResource(R.string.sessions_title)
                        CardSheet.TICKETS -> stringResource(R.string.listing_price_label)
                    },
                    if (sheet == CardSheet.PLACE) placeAddress(event) else null, paint
                )
                if (sheet == CardSheet.PLACE && !event.addressLocked)
                    MiniMap(event, { go(DetailIntent.OpenMap) }, Modifier.fillMaxWidth().height(164.dp))
                Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
                    when (sheet) {
                        CardSheet.ABOUT -> AboutSheet(event, state, onIntent, go, follow)
                        CardSheet.PLACE -> PlaceSheet(event, state, onIntent, go, act, scope)
                        CardSheet.PEOPLE -> screen.room?.let { People(state, it, act, go) } ?: CompanySection(state, onIntent, act, go)
                        CardSheet.DATES -> DatesSheet(event, state, go)
                        CardSheet.TICKETS -> TicketsSheet(event, state, onIntent) { source -> scope.close { addTicket(source) } }
                    }
                }
            }
        }
    }
}

/** Жанр події картки й її шторок: ним підтоновано гліфи рядків. */
internal val LocalCardCategory = staticCompositionLocalOf { EventCategory.SOCIAL }

/** Верх шторки — корінець у відтінку жанру з назвою; перфорація відділяє його від вмісту. */
@Composable
private fun SheetStub(title: String, note: String?, paint: Color) = Column(
    Modifier.fillMaxWidth().perforation(Poruch.colors.canvas, at = 0.dp, across = false, fromEnd = true, inset = Spacing.sm).background(paint)
        .padding(start = 20.dp, end = 20.dp, bottom = 18.dp),
    verticalArrangement = Arrangement.spacedBy(5.dp)
) {
    Text(title, style = heavy(capped(26f, 1.5f), capped(28f, 1.5f), -0.3f), color = Poruch.colors.ink, modifier = Modifier.semantics { heading() })
    note?.takeIf { it.isNotBlank() }?.let {
        Text(it, style = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium), color = Poruch.colors.inkSecondary)
    }
}

@Composable
private fun placeAddress(event: Event): String =
    if (event.addressLocked) addressLockedText(event)
    // Адреса афіші часто вже закінчується містом.
    else listOf(event.address, event.city).filter { it.isNotBlank() }
        .fold(emptyList<String>()) { parts, part -> if (parts.any { it.contains(part, ignoreCase = true) }) parts else parts + part }.joinToString(", ")

@Composable
private fun AboutSheet(
    event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit, go: (DetailIntent) -> Unit, follow: (LineupFollow, String) -> Unit
) {
    val screen = state.screen
    screen.about?.takeIf { it.lead != null || it.body.isNotEmpty() }?.let { about ->
        Column(Modifier.padding(horizontal = Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            about.lead?.let { Text(it, style = TextStyle(fontSize = 18.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold), color = Poruch.colors.ink) }
            if (about.body.isNotEmpty()) DescriptionText(about.body, style = TextStyle(fontSize = 16.sp, lineHeight = 24.sp), color = Poruch.colors.ink)
        }
    }
    if (screen.companyOffer) CardRows { CompanyRow(state) { go(DetailIntent.ShowSheet(CardSheet.PEOPLE)) } }
    CardRows {
        screen.lineup.forEach { row ->
            val artist = row.artist
            CardRow(
                PoruchIcons.person, if (artist.role == ArtistRole.HOST) stringResource(R.string.artist_host, artist.name) else artist.name,
                artistKindLabel(artist.kind), { go(DetailIntent.OpenArtist(artist)) }
            ) { FollowToggle(row.following) { follow(row, "lineup") } }
        }
        if (event.listing?.hasSource == true) CardRow(
            PoruchIcons.link, stringResource(R.string.listing_read_more), event.listing?.sourceName, { onIntent(DetailIntent.OpenSource) }
        )
        if (event.listing?.fromInstagram == true) CardRow(
            PoruchIcons.edit, stringResource(R.string.listing_claim_action), stringResource(R.string.listing_claim), { onIntent(DetailIntent.Claim) }
        )
    }
}

@Composable
private fun PlaceSheet(
    event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit, go: (DetailIntent) -> Unit, act: (DetailIntent) -> Unit,
    scope: PoruchSheetScope
) {
    val colors = Poruch.colors
    val screen = state.screen
    if (!event.addressLocked) {
        val map = { go(DetailIntent.OpenMap) }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            maxItemsInEachRow = if (LocalDensity.current.fontScale >= 1.3f) 1 else 2
        ) {
            TicketButton(stringResource(R.string.open_in_maps), { onIntent(DetailIntent.OpenInMaps) }, Modifier.weight(1f))
            TicketButton(stringResource(R.string.on_map), map, Modifier.weight(1f), outline = true)
        }
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(expanded) { if (expanded) scope.expand() }
    CardRows {
        Safety(event, state, onIntent)
        if (event.addressLocked) return@CardRows
        if (FollowRules.canFollowPlace(event)) CardRow(PoruchIcons.pin, stringResource(R.string.follow_place_hint)) {
            FollowToggle(screen.followingPlace) { act(DetailIntent.ToggleFollowPlace) }
        }
        if (screen.othersHere.isEmpty()) return@CardRows
        val folded = stringResource(if (expanded) R.string.expanded else R.string.collapsed)
        CardRow(
            PoruchIcons.calendar, pluralStringResource(R.plurals.card_others, screen.othersHere.size, screen.othersHere.size),
            onClick = { expanded = !expanded }, modifier = Modifier.semantics { stateDescription = folded }
        ) { Icon(PoruchIcons.chevronDown, null, Modifier.size(16.dp).rotate(if (expanded) 180f else 0f), tint = colors.inkTertiary) }
        if (expanded) {
            val words = dateWords()
            screen.othersHere.forEach { other ->
                val (day, hour) = sessionLabel(EventSession(other.id, other.startsAt, other.timeZone), words)
                CardRow(null, TitleRules.display(other.title), "$day · $hour", { go(DetailIntent.OpenEvent(other.id)) })
            }
        }
    }
    // Ліцензія CC BY вимагає вказати джерело.
    if (screen.safety?.shelters?.isNotEmpty() == true) {
        Text(stringResource(R.string.shelters_source), style = PoruchType.caption, color = colors.inkTertiary)
    }
}

@Composable
private fun DatesSheet(event: Event, state: DetailState, go: (DetailIntent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        state.screen.sessionDays.forEach { day ->
            SessionTicket(day, event) { go(if (it == event.id) DetailIntent.ShowSheet(null) else DetailIntent.PickSession(it)) }
        }
    }
    if (!event.isCancelled) TicketButton(
        stringResource(R.string.calendar_short), { go(DetailIntent.AddToCalendar) }, Modifier.fillMaxWidth(),
        icon = PoruchIcons.calendarAdd, outline = true
    )
}

@Composable
private fun TicketsSheet(event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit, addTicket: (String) -> Unit) {
    val screen = state.screen
    if (screen.myTickets.isNotEmpty()) YourTickets(screen.myTickets)
    screen.listing?.let { Sellers(state, it, onIntent) }
    if (screen.canAddTicket) CardRows {
        CardRow(PoruchIcons.ticket, stringResource(R.string.wallet_have), stringResource(R.string.wallet_have_hint), { addTicket("detail") })
    }
}

/** День у шторці дат: число на корінці, години — кнопки. */
@Composable
private fun SessionTicket(sessions: List<EventSession>, event: Event, pick: (String) -> Unit) {
    val words = dateWords()
    val (day, date) = sessionDay(sessions.first(), words)
    val print = Paper.print
    val paper = cardPaper()
    LiveTicket(
        softPaint(categoryStub(event.category), paper), face = paper, stubLength = 88.dp, radius = 18.dp, notch = 9.dp, modifier = Modifier.fillMaxWidth(),
        stub = {
            Column(Modifier.padding(vertical = Spacing.md).decorative(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(date.substringBefore(' '), style = PoruchType.numeral.copy(fontSize = capped(32f, 1.4f).sp, lineHeight = capped(32f, 1.4f).sp), color = print)
                Text(date.substringAfter(' ', "").uppercase(), style = stubWord(capped(13f, 1.3f), print), maxLines = 1)
            }
        }
    ) {
        FlowRow(
            Modifier.fillMaxWidth().align(Alignment.Center).padding(start = 18.dp, end = Spacing.md, top = Spacing.md, bottom = Spacing.md),
            horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text(day, Modifier.padding(end = Spacing.sm).decorative(), style = rowTitle, color = Paper.print)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                sessions.forEach { SessionHour(it, it.id == event.id, "$day, $date") { pick(it.id) } }
            }
        }
    }
}

@Composable
private fun SessionHour(session: EventSession, chosen: Boolean, day: String, onClick: () -> Unit) {
    val hour = sessionLabel(session, dateWords()).second
    val started = session.startInstant?.let { it <= kotlin.time.Clock.System.now() } == true
    val status = when {
        session.cancelled -> stringResource(R.string.cancelled_short)
        started -> stringResource(R.string.session_started)
        else -> null
    }
    val shape = RoundedCornerShape(Corner.sm)
    Box(
        Modifier.clip(shape)
            .then(if (chosen) Modifier.background(Paper.print) else Modifier.border(2.dp, Paper.print.copy(alpha = 0.25f), shape))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = listOfNotNull(day, hour, status).joinToString(", ")
                role = Role.RadioButton; selected = chosen
                onClick { onClick(); true }
            }
            .defaultMinSize(68.dp, 48.dp).padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            hour, style = heavy(capped(20f, 1.5f), capped(22f, 1.5f)),
            color = if (chosen) Paper.face else if (session.cancelled || started) Paper.printSoft else Paper.print,
            textDecoration = if (session.cancelled) TextDecoration.LineThrough else null
        )
    }
}

/** Рядки шторки: папір-картка, між рядками — волосина. */
@Composable
internal fun CardRows(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().background(Poruch.colors.surface, RoundedCornerShape(Corner.xl)).clip(RoundedCornerShape(Corner.xl)), content = content)

/** Волосина над рядком [CardRows]; над першим її ховає край картки. */
@Composable
internal fun Modifier.ruleTop(): Modifier {
    val color = Poruch.colors.hairline
    return drawBehind {
        val inset = 14.dp.toPx()
        val y = -0.5.dp.toPx()
        drawLine(color, Offset(inset, y), Offset(size.width - inset, y), 1.dp.toPx())
    }.padding(horizontal = 14.dp)
}

internal val rowTitle = TextStyle(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)

/** «Стежити» в рядку шторки. */
@Composable
private fun FollowToggle(on: Boolean, onClick: () -> Unit) = CardChip(
    if (on) PoruchIcons.check else PoruchIcons.bell, stringResource(if (on) R.string.following else R.string.follow),
    Modifier.semantics { selected = on }, on = on, onClick = onClick
)

@Composable
internal fun SheetTile(icon: ImageVector) {
    val colors = Poruch.colors
    val face = softPaint(categoryStub(LocalCardCategory.current), colors.surface, 0.18f)
    Box(Modifier.size(40.dp).background(face, RoundedCornerShape(Corner.sm)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(20.dp), tint = colors.ink)
    }
}

/** Рядок картки й шторки. [trailing] ([FollowToggle]) — окрема кнопка поза дотиком рядка, [end] — частина самого рядка. */
@Composable
internal fun CardRow(
    icon: ImageVector?, title: String, subtitle: String? = null, onClick: (() -> Unit)? = null, modifier: Modifier = Modifier,
    end: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null
) {
    val colors = Poruch.colors
    Row(
        Modifier.fillMaxWidth().ruleTop().heightIn(min = 62.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier.weight(1f).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .semantics(mergeDescendants = true) {}.heightIn(min = 62.dp).padding(vertical = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically
        ) {
            icon?.let { SheetTile(it) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = rowTitle, color = colors.ink)
                subtitle?.takeIf { it.isNotBlank() }?.let { Text(it, style = PoruchType.caption, color = colors.inkSecondary) }
            }
            end?.invoke()
        }
        trailing?.invoke()
    }
}
