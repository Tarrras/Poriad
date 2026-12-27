package app.poruch.android.feature.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.feature.detail.rowTitle
import app.poruch.android.feature.trip.TripPoster
import app.poruch.android.feature.trip.word
import app.poruch.android.ui.*
import app.poruch.shared.HomeTripEntry

/** «Куди завгодно» на «Афіші»: найкраща поїздка й скільки міст на ті вихідні. Уся картка — одна кнопка. */
@Composable
internal fun HomeTrip(entry: HomeTripEntry, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = Poruch.colors
    val trip = entry.card.trip
    val title = "${trip.city.city} · ${trip.event.title}"
    val trains = stringResource(R.string.trips_trains, tripMoment(trip.out.departsAt), entry.card.back.word())
    Column(
        modifier.fillMaxWidth().cardSurface(Radius.lg).pressable(shape = Radius.lg, onClick = onClick)
            .semantics(mergeDescendants = true) {}.padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.trips_title), Modifier.weight(1f), style = PoruchType.brandTitle2, color = colors.ink)
            Icon(PoruchIcons.chevronRight, null, Modifier.size(18.dp), tint = colors.inkTertiary)
        }
        val words = @Composable { wide: Modifier ->
            Column(wide, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = rowTitle, color = colors.ink)
                Text(trains, style = PoruchType.caption, color = colors.inkSecondary)
            }
        }
        // Поруч з афішею на великому шрифті слова рвались би посередині.
        if (stackedHome()) {
            TripPoster(trip.event)
            words(Modifier)
        } else Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            TripPoster(trip.event)
            words(Modifier.weight(1f))
        }
        Text(
            pluralStringResource(R.plurals.trips_cities, entry.cities, entry.cities, tripWeekend(entry.saturday)),
            style = PoruchType.caption, color = colors.inkSecondary
        )
    }
}
