package app.poruch.android.feature.trip

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.feature.detail.rowTitle
import app.poruch.android.feature.home.capped
import app.poruch.android.ui.*
import app.poruch.domain.EventCategory
import app.poruch.domain.TripBackWhen
import app.poruch.domain.TripCity
import app.poruch.domain.TripEvent
import app.poruch.shared.TripCard
import app.poruch.shared.TripsScreenState
import kotlinx.coroutines.launch

/** «Куди завгодно»: вихідні, мапа й по квитку на місто (docs/superpowers/specs/2026-12-24-kudy-zavhodno-design.md). */
@Composable
fun TripsScreen(state: TripsPageState, onIntent: (TripsIntent) -> Unit) {
    val colors = Poruch.colors
    val screen = state.screen
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.page).padding(top = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            ChromeButton(PoruchIcons.arrowLeft, stringResource(R.string.back), { onIntent(TripsIntent.Back) })
            Column(Modifier.weight(1f).padding(top = Spacing.xs)) {
                Text(stringResource(R.string.trips_title), Modifier.semantics { heading() }, style = PoruchType.brandTitle1, color = colors.ink)
                screen.home?.let { home ->
                    Row(
                        Modifier.clip(Radius.pill)
                            .clickable(onClickLabel = stringResource(R.string.trips_change_home), role = Role.Button) { onIntent(TripsIntent.ShowHomes(true)) }
                            .heightIn(min = 48.dp).padding(end = Spacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(home.from, style = PoruchType.note, color = colors.inkSecondary)
                        Icon(PoruchIcons.chevronDown, null, Modifier.size(16.dp), tint = colors.inkSecondary)
                    }
                }
            }
        }
        when {
            screen.needHome -> Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(top = Spacing.lg, bottom = Spacing.section)) {
                HomeCities(screen) { onIntent(TripsIntent.PickHome(it)) }
            }
            screen.loading -> Box(Modifier.fillMaxWidth().padding(Spacing.section), contentAlignment = Alignment.Center) { PoruchLoader() }
            screen.offline -> Column(Modifier.verticalScroll(rememberScrollState())) {
                OfflineState(
                    stringResource(R.string.offline_trips_hint),
                    actionLabel = stringResource(R.string.try_again), onAction = { onIntent(TripsIntent.Retry) }
                )
            }
            screen.chips.isEmpty() -> Column(Modifier.verticalScroll(rememberScrollState())) {
                EmptyState(PoruchIcons.train, stringResource(R.string.trips_none), stringResource(R.string.trips_none_hint), Modifier.padding(top = Spacing.xxl))
            }
            else -> Trips(screen, onIntent)
        }
    }
    if (state.pickingHome) PoruchSheet({ onIntent(TripsIntent.ShowHomes(false)) }) { sheet ->
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = Spacing.section)) {
            HomeCities(screen) { city -> sheet.close { onIntent(TripsIntent.PickHome(city)) } }
        }
    }
}

@Composable
private fun Trips(screen: TripsScreenState, onIntent: (TripsIntent) -> Unit) {
    val list = rememberLazyListState()
    HeaderLine(list.canScrollBackward)
    val scope = rememberCoroutineScope()
    val reduced = Poruch.reducedMotion
    LazyColumn(
        Modifier.fillMaxSize(), list,
        contentPadding = PaddingValues(
            start = Spacing.page, end = Spacing.page, bottom = Spacing.section + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "weekends") {
            // Чип і так займає 48 dp заввишки, тож між рядками проміжку не додаємо.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                screen.chips.forEachIndexed { i, saturday ->
                    PoruchChip(tripWeekend(saturday, short = true), i == screen.selected, { onIntent(TripsIntent.PickWeekend(i)) })
                }
                screen.dayTripsOnly?.let { on ->
                    PoruchChip(stringResource(R.string.trips_no_overnight), on, { onIntent(TripsIntent.ToggleDayTrips) })
                }
            }
        }
        if (screen.showMap) item(key = "map") {
            TripMapView(screen.trips, screen.city, screen.cities) { city ->
                onIntent(TripsIntent.PickCity(city))
                val key = ticketKey(screen.trips.first { it.trip.city.city == city })
                val seen = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
                // Квиток, що вже цілий на екрані, мапу не зсуває.
                if (seen != null && seen.offset >= 0 && seen.offset + seen.size <= list.layoutInfo.viewportEndOffset) return@TripMapView
                val index = screen.trips.indexOfFirst { it.trip.city.city == city } + 2
                scope.launch { if (reduced) list.scrollToItem(index) else list.animateScrollToItem(index) }
            }
        }
        if (screen.trips.isEmpty()) item(key = "empty") { EmptyWeekend(screen, onIntent) }
        items(screen.trips, key = ::ticketKey) { card ->
            CityTicket(card, chosen = screen.showMap && card.trip.city.city == screen.city) {
                onIntent(TripsIntent.OpenTrip(card.trip.home.city, card.trip.event.id))
            }
        }
    }
}

private fun ticketKey(card: TripCard) = "trip:" + card.trip.event.id

@Composable
private fun CityTicket(card: TripCard, chosen: Boolean, onClick: () -> Unit) {
    val trip = card.trip
    val where = listOfNotNull(trip.city.city, tripMoment(trip.event.startsAt), trip.event.place).joinToString(" · ")
    val trains = stringResource(R.string.trips_trains, tripMoment(trip.out.departsAt), card.back.word())
    val price = tripTicketPrice(trip.event)
    val label = listOfNotNull(trip.event.title, where, stringResource(R.string.duration_hours, card.hours), trains, price).joinToString(". ")
    TripTicket(trip.event.category, "${card.hours}", stringResource(R.string.trips_hours), label, onClick, edge = Poruch.colors.accentText.takeIf { chosen }) {
        Text(trip.event.title, style = rowTitle, color = Paper.print)
        TicketNote(where, maxLines = 2)
        TicketNote(trains)
        price?.let { TicketNote(it) }
    }
}

@Composable
private fun tripTicketPrice(event: TripEvent): String? = when {
    event.free -> stringResource(R.string.trips_ticket_free)
    else -> event.priceFrom?.let { stringResource(R.string.trips_ticket_from, "$it") }
}

/**
 * Квиток поїздки, одна кнопка [label] для TalkBack: на корінці фарбою жанру — число [big] і слово [small], [edge] обводить
 * обраний.
 */
@Composable
internal fun TripTicket(
    category: String, big: String, small: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    edge: Color? = null, main: @Composable ColumnScope.() -> Unit
) {
    val genre = EventCategory.fromKey(category)
    val print = genrePrint(genre)
    // Корінець не росте зі шрифтом, як у [LiveTicket]: слова на ньому короткі, а ширина потрібна тексту.
    val stub = 72.dp / LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    LiveTicket(
        categoryStub(genre), face = cardPaper(), edge = edge, stubLength = stub, radius = 18.dp, notch = 8.dp,
        modifier = modifier.fillMaxWidth().ticketSemantics(label, onClick, selected = edge != null)
            .pressable(shape = RoundedCornerShape(18.dp), onClick = onClick),
        stub = {
            Column(Modifier.padding(horizontal = Spacing.xs, vertical = Spacing.md).decorative(), horizontalAlignment = Alignment.CenterHorizontally) {
                val number = PoruchType.numeral.copy(color = print, fontSize = capped(32f, 1.4f).sp, lineHeight = capped(32f, 1.4f).sp)
                val word = stubWord(capped(15f, 1.4f), print).copy(letterSpacing = 0.sp)
                BasicText(big, style = number, maxLines = 1)
                BasicText(small, style = word, maxLines = 1, autoSize = TextAutoSize.StepBased(word.fontSize * 0.6f, word.fontSize))
            }
        }
    ) {
        Column(
            Modifier.fillMaxWidth().align(Alignment.CenterStart).heightIn(min = 72.dp).padding(horizontal = Spacing.lg, vertical = Spacing.md).decorative(),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically), content = main
        )
    }
}

@Composable
internal fun TicketNote(text: String, color: Color = Paper.printSoft, maxLines: Int = Int.MAX_VALUE) =
    Text(text, style = PoruchType.caption, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

/** Волосина під нерухомою шапкою, щойно вміст поїхав під неї, — як у картці події. */
@Composable
internal fun HeaderLine(scrolled: Boolean) {
    val shown by animateFloatAsState(if (scrolled) 1f else 0f, Motion.quick(Poruch.reducedMotion), label = "header_line")
    HairLine(Modifier.graphicsLayer { alpha = shown })
}

@Composable
internal fun TripBackWhen.word(): String = stringResource(
    when (this) {
        TripBackWhen.NIGHT -> R.string.trip_back_night
        TripBackWhen.SATURDAY -> R.string.trip_back_saturday
        TripBackWhen.SUNDAY -> R.string.trip_back_sunday
        TripBackWhen.MONDAY_NIGHT -> R.string.trip_back_monday
    }
)

@Composable
private fun EmptyWeekend(screen: TripsScreenState, onIntent: (TripsIntent) -> Unit) = Column(
    Modifier.fillMaxWidth().padding(top = Spacing.sm).cardSurface(Radius.lg).padding(Spacing.xl),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.md)
) {
    Text(stringResource(R.string.trips_empty), style = rowTitle, color = Poruch.colors.ink, textAlign = TextAlign.Center)
    screen.offer?.let { offer ->
        SecondaryButton(stringResource(R.string.trips_empty_show, tripWeekend(screen.chips[offer])), { onIntent(TripsIntent.PickWeekend(offer)) })
    }
}

/** «Звідки їдемо?»: на весь екран, поки місто невідоме, і в шторці — щоб змінити. */
@Composable
private fun HomeCities(screen: TripsScreenState, onPick: (String) -> Unit) {
    val colors = Poruch.colors
    Column(Modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(stringResource(R.string.trips_home_title), Modifier.semantics { heading() }, style = PoruchType.brandTitle2, color = colors.ink)
        if (screen.needHome) Text(stringResource(R.string.trips_home_hint), style = PoruchType.subhead, color = colors.inkSecondary)
    }
    screen.cities.forEach { city: TripCity ->
        val on = city.city == screen.home?.city
        Row(
            Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton) { onPick(city.city) }
                .heightIn(min = 52.dp).padding(horizontal = Spacing.page, vertical = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically
        ) {
            Text(city.city, Modifier.weight(1f), style = PoruchType.body, color = colors.ink)
            if (on) Icon(PoruchIcons.check, null, Modifier.size(20.dp), tint = colors.accentText)
        }
    }
}
