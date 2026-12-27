package app.poruch.android.feature.trip

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import app.poruch.android.R
import app.poruch.android.feature.detail.rowTitle
import app.poruch.android.ui.NBSP
import app.poruch.android.ui.Paper
import app.poruch.android.ui.tripClock
import app.poruch.android.ui.tripDate
import app.poruch.android.ui.tripEve
import app.poruch.android.ui.tripMoment
import app.poruch.android.ui.tripWhen
import app.poruch.domain.SavedTrip
import app.poruch.domain.Trip
import app.poruch.domain.TripState
import java.time.DayOfWeek

/** Збережена поїздка вгорі «Моїх». Поламана каже, що сталося, замість потяга й нагадування, а «не знайшли в продажу» — над ними. */
@Composable
fun SavedTripTicket(saved: SavedTrip, remindsAt: Long?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val trip = saved.trip
    val (day, month) = tripDate(saved.saturday.orEmpty()).let { it.substringBefore(NBSP) to it.substringAfter(NBSP, "") }
    val title = "${trip.city.city} · ${trip.event.title}"
    val broken = saved.broken?.takeIf { !saved.stands }?.let { brokenText(it, trip, saved.chosenBack?.run?.departsAt) }
    val offSale = if (saved.state == TripState.OFF_SALE) stringResource(R.string.state_unknown) else null
    val note = broken ?: listOfNotNull(
        stringResource(R.string.trip_saved_train, tripMoment(trip.out.departsAt)), remindsAt?.let { remindText(it) }
    ).joinToString(" ")
    val spoken = listOfNotNull(title, "$day $month", offSale, note).joinToString(". ")
    TripTicket(trip.event.category, day, month, spoken, onClick, modifier) {
        Text(title, style = rowTitle, color = Paper.print, maxLines = 2, overflow = TextOverflow.Ellipsis)
        offSale?.let { TicketNote(it, Paper.print) }
        TicketNote(note, if (broken != null) Paper.danger else Paper.printSoft)
    }
}

/** «Нагадаємо в пʼятницю о 18:00.» */
@Composable
internal fun remindText(at: Long): String {
    val (day, clock) = tripEve(at)
    val word = when (day) {
        DayOfWeek.THURSDAY -> R.string.trip_remind_thursday
        DayOfWeek.FRIDAY -> R.string.trip_remind_friday
        // Напередодні буває лише чт–сб: виїзд — з пʼятниці по неділю.
        else -> R.string.trip_remind_saturday
    }
    return stringResource(R.string.trip_remind, stringResource(word), clock)
}

/** [movedTo] — новий час перенесеної, якщо сервер його щойно сказав. */
@Composable
internal fun brokenText(state: TripState, trip: Trip, backAt: String?, movedTo: String? = null): String = when (state) {
    TripState.CANCELLED -> stringResource(R.string.trip_broken_cancelled)
    TripState.POSTPONED -> stringResource(R.string.trip_broken_postponed)
    TripState.OFF_SALE -> stringResource(R.string.trip_broken_off_sale)
    TripState.OUT_GONE -> stringResource(R.string.trip_broken_out, tripClock(trip.out.departsAt))
    TripState.BACK_GONE -> stringResource(R.string.trip_broken_back, tripClock(backAt.orEmpty()))
    TripState.MOVED, TripState.OK, TripState.UNKNOWN ->
        movedTo?.let { stringResource(R.string.trip_broken_moved_to, tripWhen(it)) } ?: stringResource(R.string.trip_broken_moved)
}
