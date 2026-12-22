package app.poruch.android.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.ui.*
import app.poruch.domain.EventCategory
import app.poruch.shared.GenreShare

private const val GENRE_COLUMNS = 3

/** «Що вам цікаво?»: жанри міста на тиждень з числами. Тап додає чи знімає інтерес, і афіша з підбірками міняються одразу. */
@Composable
internal fun GenreSection(
    genres: List<GenreShare>, picked: List<EventCategory>, onToggle: (EventCategory) -> Unit, modifier: Modifier = Modifier
) {
    Column(modifier.padding(horizontal = Spacing.page), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.onboarding_interests_title), Modifier.padding(bottom = 2.dp).semantics { heading() },
            style = heavy(24f, 25.2f, -0.24f), color = Poruch.colors.ink
        )
        genres.chunked(GENRE_COLUMNS).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { share ->
                    GenreTile(share, share.category in picked, Modifier.weight(1f)) { onToggle(share.category) }
                }
                repeat(GENRE_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun GenreTile(share: GenreShare, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val print = genrePrint(share.category)
    val shape = RoundedCornerShape(14.dp)
    val name = stringResource(categoryLabel(share.category))
    Column(
        modifier
            .heightIn(min = 84.dp)
            .then(if (on) Modifier.border(3.dp, Poruch.colors.ink, shape) else Modifier)
            .background(genrePaint(share.category), shape)
            .clearAndSetSemantics {
                contentDescription = "$name ${share.count}"
                role = Role.Checkbox
                toggleableState = ToggleableState(on)
                onClick { onClick(); true }
            }
            .pressable(role = null, shape = shape, pressedScale = 0.96f, onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        BasicText(name.uppercase(), style = stubWord(13f, print), maxLines = 1)
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                groupedNumber(share.count), Modifier.weight(1f),
                style = PoruchType.numeral.copy(color = print, fontSize = capped(30f).sp, lineHeight = capped(30f).sp), maxLines = 1
            )
            if (on) Icon(PoruchIcons.check, null, Modifier.size(20.dp), tint = print)
        }
    }
}
