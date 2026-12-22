package app.poruch.android.ui

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.domain.Event

@Composable
fun CreateEventCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector = PoruchIcons.edit,
    /** Вертикальний: висоту й ширину задає місце виклику. */
    vertical: Boolean = false
) {
    val colors = Poruch.colors
    Ticket(
        colors.brand,
        stub = { Icon(icon, null, Modifier.size(22.dp), tint = colors.onBrand) },
        modifier = if (vertical) modifier else modifier.fillMaxWidth(),
        vertical = vertical,
        stubLength = 64.dp, outline = colors.inkTertiary.copy(alpha = 0.7f), onClick = onClick
    ) {
        Column(
            Modifier.heightIn(min = 72.dp).padding(horizontal = Spacing.lg, vertical = if (vertical) Spacing.lg else Spacing.md),
            verticalArrangement = if (vertical) Arrangement.spacedBy(Spacing.xs) else Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
        ) {
            Text(title, style = if (vertical) PoruchType.brandTitle2 else PoruchType.brandTitle3, color = colors.ink)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary)
        }
    }
}

@Composable
fun EventHeroCard(
    event: Event, modifier: Modifier = Modifier, eyebrow: String? = null, height: Dp = 360.dp,
    saved: Boolean = false, onSave: (() -> Unit)? = null,
    /** Вміст під підписом джерела. */
    body: (@Composable ColumnScope.() -> Unit)? = null,
    onClick: () -> Unit
) {
    val colors = Poruch.colors
    val stamp: Triple<String, BadgeTone, ImageVector?>? = eventState(event)?.let { Triple(it.first, it.second, null) }
    val reason: Pair<String, ImageVector>? = eyebrow?.let { it to PoruchIcons.sparkle }
        ?: if (event.gathering != null) stringResource(R.string.from_people) to PoruchIcons.social else null
    // Великий шрифт (як accessibility-розміри iOS) — корінець знизу: праворуч він забирав третину ширини, і назва обрізалась.
    val upright = LocalDensity.current.fontScale >= 1.5f
    Ticket(
        ticketStub(event),
        stub = {
            if (upright) StubTime(event, row = true)
            else Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (onSave != null) SaveButton(saved, onSave, Modifier.padding(top = Spacing.md))
                Spacer(Modifier.weight(1f))
                StubTime(event, Modifier.padding(bottom = Spacing.xl))
            }
        },
        // Вертикальний квиток тягне поверхню вагою — висоту за вмістом дає сама картка: гортанка й стос її не задають.
        modifier = modifier.fillMaxWidth().then(if (upright) Modifier.height(IntrinsicSize.Min) else Modifier)
            .ticketSemantics(ticketA11yLabel(event, listOfNotNull(stamp?.first, reason?.first).joinToString(", ")), onClick, saved, onSave),
        vertical = upright, stubLength = if (upright) 64.dp else 84.dp,
        radius = Corner.lg, onClick = onClick
    ) {
        val printed = !event.hasCover
        // Висота — найменша, а не стала: з великим шрифтом назва, місце й підпис джерела не обрізаються.
        Box {
            Column(Modifier.heightIn(min = height)) {
                if (!printed) Box(Modifier.fillMaxWidth().height(height * 0.54f).clipToBounds()) {
                    EventArt(event, Modifier.fillMaxSize(), glyph = 160.dp)
                    stamp?.let { (text, tone, icon) -> TicketStamp(text, tone, icon, onFill = true, modifier = Modifier.padding(Spacing.md)) }
                } else stamp?.let { (text, tone, icon) ->
                    TicketStamp(text, tone, icon, modifier = Modifier.padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.lg))
                }
                Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(
                        event.cardTitle, style = if (printed) PoruchType.brandDisplay else PoruchType.brandTitle1, color = colors.ink,
                        // На вузькому екрані (до 375) — три рядки: у два «Вечір Імпровізації н…» губив, що це.
                        maxLines = if (printed || upright) 5 else if (LocalConfiguration.current.screenWidthDp <= 375) 3 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    HostLine(event)
                    EventDescriptor(event)
                    reason?.let { (text, icon) -> ReasonLine(text, icon) }
                    artistsLine(event)?.let { MetaLine(PoruchIcons.person, it) }
                    // Афіша підписана джерелом скрізь: так обіцяють Умови, розділ 7.
                    event.listing?.let {
                        Text(
                            it.badge(), style = MaterialTheme.typography.labelSmall,
                            color = colors.inkTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    body?.let { Column(Modifier.padding(top = Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs), content = it) }
                }
            }
            if (upright && onSave != null) SaveButton(saved, onSave, Modifier.align(Alignment.TopEnd).padding(Spacing.sm))
        }
    }
}

/** Без фото — градієнт категорії з великим прозорим гліфом розміру [glyph], опущеним на [glyphDrop]. */
@Composable
fun EventArt(
    event: Event,
    modifier: Modifier = Modifier,
    glyph: Dp = 220.dp,
    glyphDrop: Dp = 0.dp,
    focus: Alignment = Alignment.Center
) {
    if (event.imageUrl == null) Box(modifier.background(categoryHeroGradient(event.category))) {
        Icon(
            categoryIcon(event.category), null,
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = glyph * 0.25f, y = glyphDrop - glyph * 0.04f)
                .size(glyph),
            tint = Color.White.copy(alpha = 0.18f)
        )
    } else EventImage(event, modifier, glyphSize = 72.dp, focus = focus)
}
