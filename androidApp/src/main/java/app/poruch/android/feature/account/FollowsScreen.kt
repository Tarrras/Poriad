package app.poruch.android.feature.account

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.feature.home.RadarPickerSheet
import app.poruch.android.feature.home.radarLine
import app.poruch.domain.ArtistRadar
import app.poruch.android.ui.*
import app.poruch.domain.Follow
import app.poruch.domain.FollowKind
import app.poruch.domain.RadarRules
import org.koin.compose.koinInject

@Composable
fun FollowsScreen(state: FollowsState, onIntent: (FollowsIntent) -> Unit) {
    val colors = Poruch.colors
    var picking by remember { mutableStateOf(false) }
    if (picking) RadarPickerSheet(koinInject()) { picking = false }
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding()) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Spacing.page, vertical = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                Box(
                    Modifier.minimumInteractiveComponentSize().size(40.dp).cardSurface(CircleShape, Elevation.card)
                        .pressable(onClick = { onIntent(FollowsIntent.Back) }),
                    contentAlignment = Alignment.Center
                ) { Icon(PoruchIcons.arrowLeft, stringResource(R.string.back), Modifier.size(18.dp), tint = colors.ink) }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.follows_title), style = MaterialTheme.typography.titleMedium, color = colors.ink)
                    Text(stringResource(R.string.follows_subtitle), style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                }
            }
            HorizontalDivider(color = colors.hairline)
        }
        if (state.follows.isEmpty()) EmptyState(
            PoruchIcons.bell, stringResource(R.string.follows_empty_title), stringResource(R.string.follows_empty_hint),
            Modifier.padding(top = Spacing.section), actionLabel = stringResource(R.string.radar_pick), onAction = { picking = true }
        ) else Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(horizontal = Spacing.page, vertical = Spacing.lg)
        ) {
            GroupedRows {
                state.follows.forEachIndexed { index, follow ->
                    if (index > 0) HairLine(Modifier.padding(start = Spacing.lg + 40.dp + Spacing.md))
                    FollowRow(
                        follow, state.fresh[follow.targetId] ?: 0, state.radar[follow.targetId],
                        { onIntent(FollowsIntent.Open(follow)) }, { onIntent(FollowsIntent.Unfollow(follow)) },
                        state.radar[follow.targetId]?.takeIf { state.tripHome != null }?.let(RadarRules::trip)
                            ?.let { trip -> { onIntent(FollowsIntent.Go(trip.eventId)) } }
                    )
                }
            }
            SecondaryButton(stringResource(R.string.radar_pick), { picking = true }, Modifier.fillMaxWidth().padding(top = Spacing.lg), icon = PoruchIcons.person)
        }
    }
    state.person?.let { person ->
        PersonSheet(
            person, isMe = false, onDismiss = { onIntent(FollowsIntent.ClosePerson) }, onBlock = null,
            follow = FollowAction(state.follows.any { it.kind == FollowKind.ORGANIZER && it.targetId == person.userId }) {
                onIntent(FollowsIntent.ToggleFollowPerson(person.userId, person.profile?.name.orEmpty()))
            }
        )
    }
}

/** [onGo] — «Поїхати». З нею чи з великим шрифтом дії стають окремим рядком під текстом: поруч із ним текст обрізався б. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FollowRow(follow: Follow, fresh: Int, radar: ArtistRadar?, onOpen: () -> Unit, onUnfollow: () -> Unit, onGo: (() -> Unit)?) {
    val colors = Poruch.colors
    val count = pluralStringResource(R.plurals.place_upcoming, follow.upcoming, follow.upcoming)
    val caption = when (follow.kind) {
        FollowKind.PLACE -> if (follow.city.isBlank()) count else stringResource(R.string.follows_place_caption, follow.city, count)
        FollowKind.ORGANIZER -> stringResource(R.string.follows_organizer_caption, count)
        FollowKind.ARTIST -> radar?.let { radarLine(it) } ?: stringResource(R.string.follows_artist_caption, count)
    }
    val largeText = LocalDensity.current.fontScale >= 1.5f
    val unfollowSpoken = stringResource(R.string.a11y_unfollow_name, follow.name)
    val unfollow = @Composable {
        GhostButton(stringResource(R.string.unfollow), onUnfollow, Modifier.semantics { contentDescription = unfollowSpoken }, tone = colors.inkSecondary)
    }
    BoxWithConstraints {
        // На вузькому рядку «Не стежити» поруч стискає назву й підпис.
        val stacked = onGo != null || largeText || maxWidth < 328.dp
        Column(
            Modifier.fillMaxWidth().clickable(onClick = onOpen)
                .padding(start = Spacing.lg, top = Spacing.md, bottom = Spacing.md, end = Spacing.sm)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                when (follow.kind) {
                    FollowKind.PLACE -> Box(Modifier.size(40.dp).background(colors.surfaceMuted, Radius.xs), contentAlignment = Alignment.Center) {
                        Icon(PoruchIcons.pin, null, Modifier.size(20.dp), tint = colors.ink)
                    }
                    FollowKind.ORGANIZER -> Avatar(follow.name, follow.avatarUrl, 40.dp)
                    FollowKind.ARTIST -> Box(Modifier.size(40.dp).background(colors.surfaceMuted, Radius.xs), contentAlignment = Alignment.Center) {
                        Icon(PoruchIcons.person, null, Modifier.size(20.dp), tint = colors.ink)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(follow.name, style = PoruchType.brandTitle3, color = colors.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(caption, style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
                    if (fresh > 0) Box(Modifier.padding(top = Spacing.xs)) {
                        StatusBadge(pluralStringResource(R.plurals.follows_new, fresh, fresh), BadgeTone.Accent)
                    }
                }
                if (!stacked) unfollow()
            }
            if (stacked) FlowRow(
                Modifier.padding(start = 40.dp + Spacing.md - if (onGo == null) Spacing.lg else 0.dp, top = Spacing.sm),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                onGo?.let { go ->
                    val spoken = stringResource(R.string.a11y_radar_go_name, follow.name)
                    SecondaryButton(stringResource(R.string.radar_go), go, Modifier.semantics { contentDescription = spoken }, compact = true)
                }
                unfollow()
            }
        }
    }
}
