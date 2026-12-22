package app.poruch.android.feature.detail

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import app.poruch.android.R
import app.poruch.android.ui.*
import app.poruch.domain.CurfewNote
import app.poruch.domain.Event
import app.poruch.domain.ShelterKind

// Правила Мінкульту з 11.09.2026 вимагають заздалегідь казати учасникам про найближче укриття.
@Composable
internal fun Safety(event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit) {
    if (state.screen.cancelled || state.screen.ended) return
    val route = stringResource(R.string.a11y_route_shelter)
    state.screen.safety?.shelters.orEmpty().forEach { shelter ->
        CardRow(
            if (shelter.kind == ShelterKind.METRO) PoruchIcons.subway else PoruchIcons.shield,
            stringResource(R.string.shelter_kind_distance, stringResource(shelter.kind.label()), shelter.distanceMeters),
            listOfNotNull(shelter.address, shelter.hours, stringResource(R.string.shelter_accessible).takeIf { shelter.accessible }).joinToString(" · "),
            { onIntent(DetailIntent.OpenShelter(shelter)) }, Modifier.semantics { onClick(route, null) }
        )
    }
    state.screen.curfew?.let { CardRow(PoruchIcons.moon, curfewText(it, event)) }
}

/** Кінець імпортованої події вигаданий, тож скільки лишиться до комендантської, кажемо лише про справжній. */
@Composable
private fun curfewText(note: CurfewNote, event: Event): String = when {
    !event.endKnown -> stringResource(R.string.card_curfew, note.curfew.starts)
    note.minutesLeft == 0 -> stringResource(R.string.curfew_during, note.endsAt, note.curfew.starts)
    else -> stringResource(R.string.curfew_left, note.endsAt, note.curfew.starts, durationWords(note.minutesLeft))
}

internal fun ShelterKind.label() = when (this) {
    ShelterKind.METRO -> R.string.shelter_metro
    ShelterKind.UNDERPASS -> R.string.shelter_underpass
    ShelterKind.PARKING -> R.string.shelter_parking
    ShelterKind.BASEMENT -> R.string.shelter_basement
}

@Composable
internal fun durationWords(minutes: Int): String {
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0 -> stringResource(R.string.duration_minutes, rest)
        rest == 0 -> stringResource(R.string.duration_hours, hours)
        else -> stringResource(R.string.duration_hours_minutes, hours, rest)
    }
}
