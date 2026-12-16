package app.poruch.android.feature.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import app.poruch.android.platform.copyText
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.ui.*
import app.poruch.android.feature.wallet.WalletTicketCard
import app.poruch.android.feature.wallet.WalletUi
import app.poruch.domain.WalletTicket
import app.poruch.domain.CheckedDay
import app.poruch.domain.CheckedLabel
import app.poruch.domain.Event
import app.poruch.domain.Listing
import app.poruch.domain.ListingState
import app.poruch.domain.EventCategory
import androidx.compose.ui.platform.LocalContext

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
