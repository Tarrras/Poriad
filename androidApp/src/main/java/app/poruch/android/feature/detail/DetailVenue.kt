package app.poruch.android.feature.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.poruch.android.EventMap
import app.poruch.android.R
import app.poruch.android.ui.*
import app.poruch.domain.Event
import app.poruch.domain.EventIndexEntry
import app.poruch.domain.TitleRules
import app.poruch.domain.FollowRules
import app.poruch.domain.EventSession
import app.poruch.domain.asIndexEntry
import app.poruch.domain.ShelterKind

@Composable
internal fun SafetyActions(event: Event, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    HairLine()
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        GhostButton(stringResource(R.string.report), { onIntent(DetailIntent.ShowReport(ReportTarget.EVENT)) }, tone = colors.inkSecondary)
        if (event.organizerId != null) GhostButton(
            stringResource(R.string.block_user), { onIntent(DetailIntent.ConfirmBlock(true)) }, tone = colors.inkSecondary
        )
    }
}

// Прозорий шар ловить дотик: MapView з вимкненими жестами все одно поглинає його.
@Composable
internal fun Venue(event: Event, following: Boolean, onIntent: (DetailIntent) -> Unit) {
    // Мапу вбудовуємо після другого кадру: MapView і стиль — найдорожче на екрані, і перехід чекав на них.
    var mapReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { withFrameNanos {}; withFrameNanos {}; mapReady = true }
    // Той самий список між перескладаннями: інакше міні-мапа переписувала GeoJSON на кожне.
    val pins = remember(event) { listOf(event.asIndexEntry()) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(stringResource(if (event.isCommunity) R.string.venue else R.string.venue_listing))
        Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(event.placeLabel, style = MaterialTheme.typography.titleMedium, color = Poruch.colors.ink)
            event.address.takeIf { it.isNotBlank() && it != event.placeLabel }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = Poruch.colors.inkSecondary)
            }
        }
        Box(Modifier.fillMaxWidth().height(150.dp).cardSurface(Radius.md).padding(Spacing.xs).clip(Radius.sm)) {
            if (mapReady) EventMap(pins, event.latitude, event.longitude, selectedId = event.id, interactive = false)
            else Box(Modifier.fillMaxSize().background(Poruch.colors.surfaceMuted))
            Box(
                Modifier.matchParentSize().pressable { onIntent(DetailIntent.OpenMap) },
                contentAlignment = Alignment.BottomEnd
            ) {
                Box(Modifier.padding(Spacing.sm)) {
                    StatusBadge(stringResource(R.string.show_map), BadgeTone.Neutral, PoruchIcons.map)
                }
            }
        }
        if (FollowRules.canFollowPlace(event)) Row(
            Modifier.fillMaxWidth().cardSurface(Radius.md).padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(event.placeLabel, style = MaterialTheme.typography.titleSmall, color = Poruch.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.follow_place_hint), style = MaterialTheme.typography.bodySmall, color = Poruch.colors.inkSecondary)
            }
            FollowPill(following, { onIntent(DetailIntent.ToggleFollowPlace) }, onCard = true)
        }
    }
}

// Правила Мінкульту з 11.09.2026 вимагають заздалегідь казати учасникам про найближче укриття.
@Composable
internal fun Safety(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val shelters = state.screen.safety?.shelters.orEmpty()
    val curfew = state.screen.curfew
    if (shelters.isEmpty() && curfew == null) return
    val colors = Poruch.colors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(stringResource(R.string.safety_title))
        Column(Modifier.cardSurface(Radius.md)) {
            if (curfew != null) Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically
            ) {
                val tight = curfew.minutesLeft <= 60
                Icon(PoruchIcons.moon, null, Modifier.size(20.dp), tint = if (tight) colors.danger else colors.inkTertiary)
                Text(
                    if (curfew.minutesLeft == 0) stringResource(R.string.curfew_during, curfew.endsAt, curfew.curfew.starts)
                    else stringResource(R.string.curfew_left, curfew.endsAt, curfew.curfew.starts, durationWords(curfew.minutesLeft)),
                    style = MaterialTheme.typography.bodyMedium, color = if (tight) colors.danger else colors.inkSecondary
                )
            }
            shelters.forEachIndexed { index, shelter ->
                if (index > 0 || curfew != null) HairLine()
                Row(
                    Modifier.fillMaxWidth().pressable { onIntent(DetailIntent.OpenShelter(shelter)) }
                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (shelter.kind == ShelterKind.METRO) PoruchIcons.subway else PoruchIcons.shield,
                        null, Modifier.size(20.dp), tint = colors.inkTertiary
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Text(
                            stringResource(R.string.shelter_kind_distance, stringResource(shelter.kind.label()), shelter.distanceMeters),
                            style = MaterialTheme.typography.labelSmall, color = colors.inkTertiary
                        )
                        Text(shelter.address, style = MaterialTheme.typography.titleSmall, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val extras = listOfNotNull(
                            shelter.hours,
                            stringResource(R.string.shelter_accessible).takeIf { shelter.accessible }
                        )
                        if (extras.isNotEmpty()) Text(extras.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                    }
                    Icon(PoruchIcons.chevronRight, null, Modifier.size(18.dp), tint = colors.inkTertiary)
                }
            }
        }
        // Ліцензія CC BY вимагає вказати джерело.
        if (shelters.isNotEmpty()) Text(stringResource(R.string.shelters_source), style = MaterialTheme.typography.labelSmall, color = colors.inkTertiary)
    }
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

@Composable
internal fun OthersHere(others: List<EventIndexEntry>, placeName: String?, onIntent: (DetailIntent) -> Unit) {
    val colors = Poruch.colors
    val words = dateWords()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val state = stringResource(if (expanded) R.string.expanded else R.string.collapsed)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button) { expanded = !expanded }
                .semantics(mergeDescendants = true) { stateDescription = state },
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (placeName != null) stringResource(R.string.others_here_at, placeName) else stringResource(R.string.others_here),
                style = PoruchType.brandTitle2, color = colors.ink, modifier = Modifier.weight(1f)
            )
            Text("${others.size}", style = MaterialTheme.typography.labelLarge, color = colors.inkSecondary)
            Icon(PoruchIcons.chevronRight, null, Modifier.size(18.dp).rotate(if (expanded) 270f else 90f), tint = colors.inkTertiary)
        }
        if (expanded) Column(Modifier.cardSurface(Radius.md)) {
            others.forEach { other ->
                val (day, hour) = sessionLabel(EventSession(other.id, other.startsAt, other.timeZone), words)
                UnfoldSource(other.id, "others", { onIntent(DetailIntent.OpenEvent(other.id)) }, bare = true) { source, open -> Row(
                    source.fillMaxWidth().pressable(onClick = open)
                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Text("$day · $hour", style = MaterialTheme.typography.labelSmall, color = colors.inkTertiary)
                        Text(
                            TitleRules.display(other.title), style = PoruchType.brandTitle3, color = colors.ink,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(PoruchIcons.chevronRight, null, Modifier.size(18.dp), tint = colors.inkTertiary)
                } }
            }
        }
    }
}
