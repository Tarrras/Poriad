package app.poruch.android.feature.detail

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.poruch.android.R
import app.poruch.android.ui.*
import app.poruch.domain.FollowRules

@Composable
internal fun ContactSection(onIntent: (DetailIntent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionHeader(stringResource(R.string.contact_section))
        SecondaryButton(
            stringResource(R.string.contact_open), { onIntent(DetailIntent.ConfirmContact(true)) },
            Modifier.fillMaxWidth(), icon = PoruchIcons.link
        )
        Text(stringResource(R.string.contact_members_hint), style = MaterialTheme.typography.bodySmall, color = Poruch.colors.inkTertiary)
    }
}

@Composable
internal fun Restrictions(state: DetailState) {
    val room = state.screen.room ?: return
    if (!room.hasAgeLimit && !room.approvalRequired) return
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        if (room.hasAgeLimit) StatusBadge(ageLimitLabel(room), BadgeTone.Brand, PoruchIcons.person)
        if (room.approvalRequired) StatusBadge(stringResource(R.string.approval_badge), BadgeTone.Neutral, PoruchIcons.lock)
    }
}

@Composable
internal fun RateEvent(state: DetailState, onIntent: (DetailIntent) -> Unit) {
    val event = state.screen.event ?: return
    var open by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SectionHeader(stringResource(R.string.rate_title))
        val mine = state.screen.myRating
        if (mine == null) PrimaryButton(stringResource(R.string.rate_action), { open = true }, Modifier.fillMaxWidth())
        else SecondaryButton(
            stringResource(R.string.my_score, mine.score) + " · " + stringResource(R.string.rate_change),
            { open = true }, Modifier.fillMaxWidth()
        )
    }
    val follow = event.organizerId?.takeIf { !state.screen.organizer }
        ?.let { FollowRules.followOnRating(it in state.screen.followedOrganizers, state.screen.myRating != null) }
    if (open) RatingSheet(event, state.screen.myRating, state.screen.mutating, follow, { open = false }) { score, comment, tags, following ->
        onIntent(DetailIntent.Rate(score, comment, tags, following))
    }
}
