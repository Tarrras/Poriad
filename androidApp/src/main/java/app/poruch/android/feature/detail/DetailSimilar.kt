package app.poruch.android.feature.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.feature.home.capped
import app.poruch.android.ui.*
import app.poruch.domain.Event
import app.poruch.domain.EventCategory
import app.poruch.domain.EventStatus
import app.poruch.domain.Listing
import app.poruch.domain.SimilarKind
import app.poruch.shared.SimilarCard
import app.poruch.shared.SimilarRail

/** «Схоже цими днями»: наступна картка стосом, «назад» повертає сюди. «Усі N» — мапа з тим самим жанром. */
@Composable
internal fun SimilarRail(
    openedId: String, rail: SimilarRail, onIntent: (DetailIntent) -> Unit, modifier: Modifier = Modifier,
    /** Подію скасовано чи відкладено: рейка — заміна, а не продовження. */
    instead: Boolean = false
) {
    val mixed = rail.kind != SimilarKind.GENRE
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        SectionHeader(
            if (instead) stringResource(R.string.card_instead) else if (mixed) similarWord(rail.kind) else stringResource(R.string.similar_title),
            Modifier.padding(horizontal = Spacing.page),
            actionLabel = rail.all.takeIf { it > 0 }?.let { stringResource(R.string.home_all_count, it) },
            onAction = { onIntent(DetailIntent.ShowAllSimilar) }, style = heavy(22f, 24f)
        )
        LazyRow(contentPadding = PaddingValues(horizontal = Spacing.page), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            items(rail.cards, key = { it.event.id }) { card ->
                // Та сама подія буває в рейках кількох карток стосу: квиток розгортається з рейки саме цієї.
                UnfoldSource(card.event.id, "similar/$openedId", { onIntent(DetailIntent.OpenSimilar(card.event.id)) }) { source, open ->
                    SimilarTicket(card, mixed, source, open)
                }
            }
        }
    }
}

@Composable
private fun similarWord(kind: SimilarKind) =
    stringResource(if (kind == SimilarKind.EVENING) R.string.similar_evening else R.string.similar_day)

/** Обличчя сталої висоти: заклад і ціна сусідів стоять на одній лінії, скільки б рядків не мала назва. */
@Composable
private fun SimilarTicket(card: SimilarCard, mixed: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = Poruch.colors
    val event = card.event
    val words = dateWords()
    val (time, day) = remember(event, words) { stubParts(event, words, medium = true) }
    val print = ticketPrint(event)
    val paint = ticketStub(event)
    val price = knownPrice(event)
    val grow = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    LiveTicket(
        softPaint(paint, colors.surface, 0.2f),
        // У два рядки: в один слова забирають місце в часу, і цифри сусідніх квитків різного розміру.
        stub = { SimilarStub(time, card.same?.takeIf { !mixed }?.let { similarWord(it).replace("ж ", "ж\n") } ?: day) },
        modifier.width(172.dp * grow)
            .ticketSemantics(ticketA11yLabel(event, listOfNotNull(event.placeLabel.ifBlank { null }, price).joinToString(", ")), onClick)
            .pressable(role = null, shape = RoundedCornerShape(Corner.ticket), onClick = onClick),
        vertical = true, stubLength = 50.dp, notch = 9.dp, face = colors.surface
    ) {
        Column(
            Modifier.height(152.dp * grow).padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (mixed) GenreTag(stringResource(categoryLabel(event.category)), paint, print, size = capped(12f, 1.5f))
            Text(
                event.cardTitle, style = heavy(capped(18f, 1.5f), capped(20f, 1.5f)), color = colors.ink,
                maxLines = 3, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.weight(1f))
            Text(
                event.placeLabel, color = colors.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = PoruchType.descriptor.copy(fontSize = capped(13f, 1.5f).sp, lineHeight = capped(17f, 1.5f).sp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (price != null) Text(price, Modifier.alignByBaseline(), color = colors.ink, maxLines = 1,
                    style = TextStyle(fontSize = capped(14f, 1.5f).sp, lineHeight = capped(18f, 1.5f).sp, fontWeight = FontWeight.SemiBold))
                // Джерело на кожній події обіцяють Умови (розділ 7).
                event.listing?.let {
                    Text(
                        if (it.fromInstagram) stringResource(R.string.from_people) else it.sourceLabel, Modifier.alignByBaseline(), color = colors.inkTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = PoruchType.descriptor.copy(fontSize = capped(12f, 1.5f).sp, lineHeight = capped(16f, 1.5f).sp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SimilarStub(time: String, day: String) = Row(
    Modifier.fillMaxSize().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
) {
    val ink = Poruch.colors.ink
    Text(time, style = heavy(capped(20f, 1.5f), capped(22f, 1.5f)), color = ink, maxLines = 1)
    Text(
        day.lowercase(), color = ink, maxLines = 2, textAlign = TextAlign.End,
        style = TextStyle(fontSize = capped(12f, 1.5f).sp, lineHeight = capped(15f, 1.5f).sp, fontWeight = FontWeight.Medium)
    )
}

private fun previewCard(id: String, title: String, category: EventCategory, day: Int, hour: Int, price: Double?, place: String, same: SimilarKind? = null) =
    SimilarCard(
        Event(
            id = id, title = title, description = "", category = category, city = "Київ", address = "", startsAt = "2027-01-${day}T$hour:00:00Z",
            endsAt = "2027-01-${day}T${hour + 1}:30:00Z", timeZone = "Europe/Kyiv", status = EventStatus.PUBLISHED, latitude = 50.44,
            longitude = 30.52, listing = Listing("Karabas", priceMin = price, placeName = place)
        ), same
    )

@Composable
private fun SimilarPreview(dark: Boolean, kind: SimilarKind) = PoruchTheme(dark = dark) {
    Column(Modifier.background(Poruch.colors.canvas).padding(vertical = Spacing.page)) {
        SimilarRail("open", SimilarRail(kind, listOf(
            previewCard("1", "Kyiv Jazz Quintet: різдвяна програма при свічках", EventCategory.MUSIC, 15, 18, 400.0, "Кооператив", SimilarKind.EVENING),
            previewCard("2", "Щедрик", if (kind == SimilarKind.GENRE) EventCategory.MUSIC else EventCategory.ART, 16, 17, null, "Національна філармонія України"),
            previewCard("3", "Симфоджаз", EventCategory.MUSIC, 17, 16, 250.0, "Caribbean Club")
        ), if (kind == SimilarKind.GENRE) 96 else 0), {})
    }
}

@Preview(widthDp = 390)
@Composable
private fun SimilarGenrePreview() = SimilarPreview(false, SimilarKind.GENRE)

@Preview(widthDp = 390)
@Composable
private fun SimilarEveningNightPreview() = SimilarPreview(true, SimilarKind.EVENING)

@Preview(widthDp = 390, fontScale = 2f)
@Composable
private fun SimilarLargeTextPreview() = SimilarPreview(false, SimilarKind.EVENING)
