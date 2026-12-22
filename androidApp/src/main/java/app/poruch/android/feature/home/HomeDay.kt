package app.poruch.android.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.ui.*
import app.poruch.domain.Event
import app.poruch.domain.FeedFilter
import app.poruch.domain.FeedFilterKind
import kotlinx.coroutines.delay

private const val DEAL_STEP_MS = 55L
private const val DEAL_MS = 550

/** Дні «Афіші»: ряд пігулок, обраний — чорнилом. Повторний тап нічого не скидає: день обрано завжди. */
@Composable
internal fun DayChips(chips: List<FeedFilter>, selected: FeedFilter, onSelect: (FeedFilter) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Spacing.page),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        chips.forEach { chip -> PoruchChip(dayChipLabel(chip), chip == selected, { if (chip != selected) onSelect(chip) }) }
    }
}

@Composable
private fun dayChipLabel(chip: FeedFilter): String = when (chip.kind) {
    FeedFilterKind.TOMORROW -> stringResource(R.string.tomorrow)
    FeedFilterKind.WEEKEND -> stringResource(R.string.weekend)
    FeedFilterKind.FREE -> stringResource(R.string.home_day_chip_free)
    else -> stringResource(R.string.today)
}

/**
 * Нічна панель дня: живе число подій, рейка квитків за часом і вихід на мапу дня. Новий день здає квитки справа з
 * кроком 55 мс; перший показ — без роздачі.
 */
@Composable
internal fun DayPanel(
    day: FeedFilter, count: Int, events: List<Event>, onOpen: (String) -> Unit, onAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tone = panelColors(PanelTone.Deep)
    val rail = rememberLazyListState()
    // Звичайні поля, не стан: покоління лише рахуємо в композиції, а записуємо після неї (SideEffect).
    val deals = remember { object { var day = day; var generation = 0 } }
    val generation = if (deals.day == day) deals.generation else deals.generation + 1
    SideEffect { if (deals.day != day) { deals.day = day; deals.generation = generation } }
    LaunchedEffect(day) { rail.scrollToItem(0) }
    val word = pluralStringResource(if (day.kind == FeedFilterKind.FREE) R.plurals.home_day_free else R.plurals.home_day_events, count)
    val whenText = when (day.kind) {
        FeedFilterKind.TOMORROW -> stringResource(R.string.home_day_when_tomorrow)
        FeedFilterKind.WEEKEND -> stringResource(R.string.home_day_when_weekend)
        else -> stringResource(R.string.home_day_when_today)
    }
    val all = when (day.kind) {
        FeedFilterKind.TOMORROW -> stringResource(R.string.home_day_all_tomorrow)
        FeedFilterKind.WEEKEND -> stringResource(R.string.home_day_all_weekend)
        // «Безкоштовних» на мапі нема: кнопка відкриває всю афішу дня, тож і обіцяє її.
        else -> stringResource(R.string.home_day_all_today)
    }
    Column(
        modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            .panel(tone)
            .padding(top = 24.dp, bottom = 8.dp)
    ) {
        Row(
            Modifier
                .padding(horizontal = 20.dp)
                .semantics(mergeDescendants = true) { heading() },
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val big = capped(104f, 1f)
            // За базовою лінією, а не за низом рамки: у рамці числа є місце під виносні, і підпис звисав нижче цифр.
            RollingNumber(
                count,
                PoruchType.numeral.copy(
                    color = tone.text, fontSize = big.sp, lineHeight = (big * 0.78f).sp, letterSpacing = (-0.03f * big).sp,
                    fontFeatureSettings = "tnum"
                ),
                Modifier.alignBy(LastBaseline)
            )
            val small = capped(27f)
            Text(
                "$word\n$whenText", Modifier.alignBy(LastBaseline), style = heavy(small, small * 0.98f, -0.01f * small),
                color = tone.text
            )
        }
        LazyRow(
            state = rail,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            flingBehavior = rememberSnapFlingBehavior(rail, SnapPosition.Start)
        ) {
            itemsIndexed(events, key = { _, event -> event.id }) { index, event ->
                DayTicket(event, Modifier.dealIn(generation, index)) { onOpen(event.id) }
            }
        }
        Row(
            Modifier
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp)
                .heightIn(min = 44.dp)
                .pressable(pressedScale = 1f, onClick = onAll),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(all, style = heavy(19f), color = tone.text)
            Icon(PoruchIcons.arrowRight, null, Modifier.size(18.dp), tint = tone.text)
        }
    }
}

/** Роздача: квиток заїжджає справа на 48 і проявляється. Раз на покоління — прокрутка назад його не перездає. */
@Composable
private fun Modifier.dealIn(generation: Int, index: Int): Modifier {
    if (generation == 0 || Poruch.reducedMotion) return this
    var played by rememberSaveable(generation) { mutableStateOf(false) }
    val progress = remember(generation) { Animatable(if (played) 1f else 0f) }
    LaunchedEffect(generation) {
        if (played) return@LaunchedEffect
        played = true
        delay(index * DEAL_STEP_MS)
        progress.animateTo(1f, tween(DEAL_MS, easing = Motion.springy))
    }
    val shift = with(LocalDensity.current) { 48.dp.toPx() }
    return graphicsLayer {
        translationX = (1f - progress.value) * shift
        alpha = (progress.value / 0.55f).coerceIn(0f, 1f)
    }
}

/**
 * Квиток «У місті»: афіша з обкладинкою — постер згори, зустріч людей — друкований з міткою жанру (рішення 1 плану).
 * Корінець знизу 62: година ліворуч, день праворуч. [wide] — одна колонка: постер смугою 180 замість 4:5.
 */
@Composable
internal fun CityTicket(
    event: Event, saved: Boolean, onSave: () -> Unit, modifier: Modifier = Modifier, wide: Boolean = false,
    onClick: () -> Unit
) {
    val colors = Poruch.colors
    val words = dateWords()
    val (time, day) = remember(event, words) { stubParts(event, words, medium = true) }
    val poster = event.hasCover && event.gathering == null
    val print = ticketPrint(event)
    val paint = ticketStub(event)
    LiveTicket(
        paint,
        stub = { CityStub(time, day, print) },
        modifier
            .heightIn(min = 220.dp)
            .ticketSemantics(ticketA11yLabel(event, event.listing?.let { placeAndSource(event) }), onClick, saved, onSave)
            .pressable(role = null, shape = RoundedCornerShape(Corner.ticket), onClick = onClick),
        vertical = true, stubLength = 62.dp, notch = 9.dp, face = colors.surface
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (poster) Box(
                Modifier
                    .fillMaxWidth()
                    .then(if (wide) Modifier.height(180.dp) else Modifier.aspectRatio(4f / 5f))
                    .clipToBounds()
            ) {
                EventArt(event, Modifier.fillMaxSize(), glyph = 130.dp)
                SaveButton(saved, onSave, Modifier.align(Alignment.TopEnd).padding(Spacing.xs))
            }
            Column(
                Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!poster) GenreTag(stringResource(categoryLabel(event.category)), paint, print, size = 12f)
                Text(
                    event.cardTitle, style = heavy(21f, 21.8f), color = colors.ink, maxLines = if (poster) 3 else 4,
                    overflow = TextOverflow.Ellipsis
                )
                event.placeLabel.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = PoruchType.descriptor, color = colors.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                event.listing?.let { listing ->
                    Text(
                        listingSource(listing),
                        style = MaterialTheme.typography.labelSmall, color = colors.inkTertiary, maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** Нижній корінець 62: година ліворуч, день (чи «того ж вечора») праворуч. */
@Composable
internal fun CityStub(time: String, day: String, print: Color) = Row(
    Modifier.fillMaxSize().padding(horizontal = 14.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically
) {
    val big = PoruchType.numeral.copy(color = print, fontSize = capped(34f, 1.5f).sp, lineHeight = capped(34f, 1.5f).sp)
    BasicText(
        time, Modifier.weight(1f), style = big, maxLines = 1,
        autoSize = TextAutoSize.StepBased(big.fontSize * 0.5f, big.fontSize)
    )
    BasicText(day.uppercase(), style = stubWord(capped(12f, 1.5f), print).copy(textAlign = TextAlign.End), maxLines = 2)
}
