package app.poruch.android.feature.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.ui.*
import app.poruch.domain.Event
import app.poruch.domain.PlaceCard
import app.poruch.domain.PlaceCardRules
import app.poruch.shared.OpenCard

/** «Куди прийти без події»: перемикач кілець і ті самі місця списком — повна заміна мапи для TalkBack. */
@Composable
internal fun PlacesSheet(state: ExploreState, onIntent: (ExploreIntent) -> Unit, onOpen: (PlaceCard) -> Unit) {
    val colors = Poruch.colors
    val screen = state.screen
    Column(Modifier.padding(bottom = Spacing.section)) {
        Column(Modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.lg)) {
            Text(
                stringResource(R.string.place_cards_title), style = PoruchType.brandTitle2, color = colors.ink,
                modifier = Modifier.semantics { heading() }
            )
            Text(screen.cityName, style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
        }
        Row(
            Modifier.toggleable(screen.placesOnMap, role = Role.Switch) { onIntent(ExploreIntent.ShowPlaces(it)) }
                .heightIn(min = 48.dp).padding(horizontal = Spacing.page),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Text(
                stringResource(R.string.place_cards_on_map), Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge, color = colors.ink
            )
            PoruchSwitch(screen.placesOnMap, null)
        }
        if (screen.placeCards.isEmpty()) Column(
            Modifier.padding(horizontal = Spacing.page).padding(top = Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.lg)
        ) {
            Text(
                stringResource(R.string.place_cards_filtered_out),
                style = MaterialTheme.typography.bodyLarge, color = colors.inkSecondary
            )
            SecondaryButton(stringResource(R.string.reset_filters_action), {
                if (screen.activeFilters > 0) onIntent(ExploreIntent.ResetFilters)
                if (screen.district != null) onIntent(ExploreIntent.WholeCity)
                if (screen.searchText.isNotBlank()) onIntent(ExploreIntent.Search(""))
            }, Modifier.fillMaxWidth())
        } else Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.page).padding(top = Spacing.md)
        ) {
            GroupedRows {
                screen.placeCards.forEachIndexed { position, card ->
                    if (position > 0) HairLine(Modifier.padding(start = Spacing.lg + 40.dp + Spacing.md))
                    PlaceCardRow(card, distance = screen.kmTo(card)?.let { distanceLabel(it, screen.nearWithinKm) }) { onOpen(card) }
                }
            }
        }
    }
}

@Composable
internal fun PlaceCardSheet(open: OpenCard, following: Boolean, onIntent: (ExploreIntent) -> Unit, onEvent: (Event) -> Unit) {
    val colors = Poruch.colors
    val card = open.card
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.page).padding(bottom = Spacing.section),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Box(Modifier.size(10.dp).background(genrePaint(card.genre), CircleShape))
                Text(card.kind, style = MaterialTheme.typography.labelMedium, color = colors.inkSecondary)
            }
            Text(
                card.place.name, style = PoruchType.brandTitle2, color = colors.ink, modifier = Modifier.semantics { heading() }
            )
        }
        About(card)
        if (open.events.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            GroupLabel(stringResource(R.string.place_card_events))
            open.events.forEach { event -> EventResultRow(event, Modifier.background(colors.surfaceMuted, Radius.md)) { onEvent(event) } }
        }
        card.now?.let {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                GroupLabel(stringResource(R.string.place_card_now))
                Text(it, style = MaterialTheme.typography.bodyLarge, color = colors.ink)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Fact(PoruchIcons.ticket, card.price ?: stringResource(R.string.place_card_price_unknown))
            card.hours?.let { Fact(PoruchIcons.clock, it) }
            if (card.place.address.isNotBlank()) Fact(PoruchIcons.pin, card.place.address)
        }
        CardActions(card, following, onIntent)
        Column {
            Text(
                stringResource(R.string.place_card_checked, dayMonth(card.checkedAt)),
                style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary
            )
            Text(
                stringResource(R.string.place_card_closed), style = MaterialTheme.typography.labelLarge, color = colors.ink,
                modifier = Modifier.pressable { onIntent(ExploreIntent.CardClosed) }.heightIn(min = 48.dp).wrapContentHeight()
            )
        }
    }
}

@Composable
private fun About(card: PlaceCard) {
    var open by rememberSaveable(card.id) { mutableStateOf(!card.folds) }
    Column(
        Modifier.fillMaxWidth().background(Poruch.colors.surfaceMuted, Radius.md).padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs)
    ) {
        Text(stringResource(R.string.place_card_about), style = MaterialTheme.typography.labelMedium, color = Poruch.colors.inkSecondary)
        Text(
            if (open) card.about else card.aboutBrief, style = MaterialTheme.typography.bodyLarge, color = Poruch.colors.ink,
            maxLines = if (open) Int.MAX_VALUE else PlaceCardRules.ABOUT_LINES, overflow = TextOverflow.Ellipsis
        )
        if (!open) Text(
            stringResource(R.string.place_card_about_more), style = MaterialTheme.typography.labelLarge, color = Poruch.colors.ink,
            modifier = Modifier.pressable { open = true }.heightIn(min = 48.dp).wrapContentHeight()
        )
    }
}

@Composable
private fun Fact(icon: ImageVector, text: String) =
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Icon(icon, null, Modifier.padding(top = 2.dp).size(18.dp), tint = Poruch.colors.inkSecondary)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Poruch.colors.ink)
    }

/** Головна — перша, що є: сайт, дзвінок, маршрут. Решта по дві в ряд, а з великим шрифтом одна під одною. */
@Composable
private fun CardActions(card: PlaceCard, following: Boolean, onIntent: (ExploreIntent) -> Unit) {
    val actions = listOfNotNull(
        if (card.link != null) (if (card.isInstagram) R.string.place_card_instagram else R.string.place_card_site) to ExploreIntent.CardSite else null,
        if (card.phone != null) R.string.place_card_call to ExploreIntent.CardCall else null,
        R.string.open_in_maps to ExploreIntent.CardRoute,
        (if (following) R.string.following else R.string.follow) to ExploreIntent.ToggleFollowCard
    )
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        PrimaryButton(stringResource(actions[0].first), { onIntent(actions[0].second) }, Modifier.fillMaxWidth())
        actions.drop(1).chunked(if (LocalDensity.current.fontScale > 1.3f) 1 else 2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                row.forEach { (label, intent) ->
                    SecondaryButton(stringResource(label), { onIntent(intent) }, Modifier.weight(1f), compact = true)
                }
            }
        }
    }
}
