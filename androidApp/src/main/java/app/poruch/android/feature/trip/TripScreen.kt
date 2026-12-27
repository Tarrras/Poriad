package app.poruch.android.feature.trip

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.feature.detail.CardRow
import app.poruch.android.feature.detail.CardRows
import app.poruch.android.feature.detail.durationWords
import app.poruch.android.feature.detail.rowTitle
import app.poruch.android.ui.*
import app.poruch.domain.EventCategory
import app.poruch.domain.Trip
import app.poruch.domain.TripEvent
import app.poruch.domain.TripOutWhen
import app.poruch.domain.TripRun
import app.poruch.domain.TripState
import app.poruch.shared.TripBackOption
import app.poruch.shared.TripScreenState
import coil3.compose.AsyncImage

/**
 * Поїздка: подія, лінія часу, сума й «Зберегти». [remindable] — чи можна обіцяти нагадування. [ticketsLoading] — продавців
 * ще завантажують. Коли заголовок проїхав, його слова — у шапці, як назва в картці події.
 */
@Composable
fun TripScreen(state: TripPageState, remindable: Boolean, ticketsLoading: Boolean, onIntent: (TripIntent) -> Unit) {
    val screen = state.screen
    val trip = screen.trip
    val scroll = rememberScrollState()
    var titleEnd by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    val passed by remember { derivedStateOf { scroll.value > titleEnd } }
    val title by animateFloatAsState(if (passed) 1f else 0f, Motion.quick(Poruch.reducedMotion), label = "trip_title")
    Column(Modifier.fillMaxSize().background(Poruch.colors.canvas).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.page, vertical = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.lg), verticalAlignment = Alignment.CenterVertically
        ) {
            ChromeButton(PoruchIcons.arrowLeft, stringResource(R.string.back), { onIntent(TripIntent.Back) })
            if (trip != null) Text(
                tripTitle(screen, trip), Modifier.weight(1f).decorative().graphicsLayer { alpha = title },
                style = PoruchType.brandTitle3, color = Poruch.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        HeaderLine(scroll.canScrollBackward)
        Column(Modifier.fillMaxSize().verticalScroll(scroll).navigationBarsPadding()) {
            when {
                trip != null -> Loaded(state, trip, remindable, ticketsLoading, { titleEnd = it }, onIntent)
                screen.loading -> Box(Modifier.fillMaxWidth().padding(Spacing.section), contentAlignment = Alignment.Center) { PoruchLoader() }
                screen.offline -> OfflineState(
                    stringResource(R.string.offline_trip_hint),
                    actionLabel = stringResource(R.string.try_again), onAction = { onIntent(TripIntent.Retry) }
                )
                else -> EmptyState(
                    PoruchIcons.train, stringResource(R.string.trip_gone), stringResource(R.string.trip_gone_hint), Modifier.padding(top = Spacing.xxl),
                    actionLabel = stringResource(R.string.trip_gone_action), onAction = { onIntent(TripIntent.OpenTrips) }
                )
            }
        }
    }
}

/** «Львів, 9–10 січня». */
private fun tripTitle(screen: TripScreenState, trip: Trip) =
    listOfNotNull(trip.city.city, screen.saturday?.let { tripWeekend(it) }).joinToString(", ")

@Composable
private fun Loaded(
    state: TripPageState, trip: Trip, remindable: Boolean, ticketsLoading: Boolean, onTitle: (Float) -> Unit, onIntent: (TripIntent) -> Unit
) {
    val colors = Poruch.colors
    val screen = state.screen
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.page).padding(bottom = Spacing.section),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        screen.broken?.let { Broken(brokenText(it, trip, screen.back?.run?.departsAt, screen.movedTo), soft = it == TripState.OFF_SALE) }
        Column(Modifier.onPlaced { onTitle(it.positionInParent().y + it.size.height) }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tripTitle(screen, trip), Modifier.semantics { heading() }, style = PoruchType.brandTitle1, color = colors.ink)
            Text(nights(screen), style = PoruchType.note, color = colors.inkSecondary)
        }
        if (screen.options.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            screen.options.forEachIndexed { i, option ->
                PoruchChip(optionText(option, first = i == 0), option.kind == screen.back?.kind, { onIntent(TripIntent.PickBack(option.kind)) })
            }
        }
        EventRow(trip.event) { onIntent(TripIntent.OpenEvent(trip.event.id)) }
        Timeline(screen, trip, ticketsLoading, onIntent)
        if (screen.canBuy) Sum(screen, trip.event)
        if (trip.spares.isNotEmpty()) Spares(trip, onIntent)
        Keep(state, remindable, onIntent)
        Text(stringResource(R.string.trip_timetable, tripDate(trip.timetable)), style = PoruchType.caption, color = colors.inkSecondary)
    }
}

/** «Без ночівлі: туди зранку, назад уночі». */
@Composable
private fun nights(screen: TripScreenState): String {
    val out = screen.outWhen
    val back = screen.backWhen
    if (screen.overnight || out == null || back == null) return stringResource(R.string.trip_overnight)
    val there = stringResource(
        when (out) {
            TripOutWhen.MORNING -> R.string.trip_out_morning
            TripOutWhen.DAY -> R.string.trip_out_day
            TripOutWhen.EVENING -> R.string.trip_out_evening
            TripOutWhen.NIGHT -> R.string.trip_out_night
        }
    )
    return stringResource(R.string.trip_no_overnight, there, back.word())
}

/** «Назад уночі» і поруч «У неділю». */
@Composable
private fun optionText(option: TripBackOption, first: Boolean): String {
    val word = option.label.word()
    return if (first) stringResource(R.string.trip_back, word) else word.replaceFirstChar { it.uppercase() }
}

/** [soft] — лише примітка, як нейтральний бейдж на картці події. */
@Composable
private fun Broken(text: String, soft: Boolean) {
    val colors = Poruch.colors
    Row(
        Modifier.fillMaxWidth().background(if (soft) colors.surfaceMuted else colors.dangerContainer, Radius.md).padding(Spacing.lg).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        LineIcon(PoruchIcons.alert, rowTitle, if (soft) colors.inkSecondary else colors.danger)
        Text(text, Modifier.weight(1f), style = rowTitle, color = colors.ink)
    }
}

/** Афіша події поїздки; без картинки — фарба й значок жанру. Спільна з карткою на «Афіші». */
@Composable
internal fun TripPoster(event: TripEvent) {
    val category = EventCategory.fromKey(event.category)
    Box(Modifier.size(76.dp, 100.dp).clip(RoundedCornerShape(Corner.sm)).background(categoryGradient(category)), contentAlignment = Alignment.Center) {
        Icon(categoryIcon(category), null, Modifier.size(28.dp), tint = categoryInk(category))
        event.imageUrl?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** Подія, заради якої їдемо: афіша, назва, коли й де, «чому варто». Тап — її картка. */
@Composable
private fun EventRow(event: TripEvent, onClick: () -> Unit) {
    val colors = Poruch.colors
    Row(
        Modifier.fillMaxWidth().cardSurface(Radius.lg).pressable(shape = Radius.lg, onClick = onClick)
            .semantics(mergeDescendants = true) {}.padding(Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        TripPoster(event)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(event.title, style = rowTitle, color = colors.ink)
            Text(listOfNotNull(tripMoment(event.startsAt), event.place).joinToString(" · "), style = PoruchType.caption, color = colors.inkSecondary)
            event.why?.let { Text(it, style = PoruchType.caption, color = colors.ink) }
        }
        Icon(PoruchIcons.chevronRight, null, Modifier.align(Alignment.CenterVertically).size(16.dp), tint = colors.inkTertiary)
    }
}

@Composable
private fun Timeline(screen: TripScreenState, trip: Trip, ticketsLoading: Boolean, onIntent: (TripIntent) -> Unit) = Column(
    Modifier.fillMaxWidth().cardSurface(Radius.lg).padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.lg)
) {
    val note = PoruchType.caption
    val soft = Poruch.colors.inkSecondary
    Train(trip.out, trip.home.city, trip.city.city, span(screen.outMinutes), screen.canBuy, screen.outSaleFrom) {
        onIntent(TripIntent.FindTrain(it, "out"))
    }
    Step(PoruchIcons.walk, note) { Text(stringResource(R.string.trip_city_time, span(screen.cityMinutes)), style = note, color = soft) }
    val buyable = !trip.event.free && screen.canBuy
    Step(PoruchIcons.ticket, action = if (buyable) ({
        Action(stringResource(R.string.listing_tickets), enabled = !ticketsLoading) { onIntent(TripIntent.Buy(true)) }
    }) else null) {
        Text("${tripEventTime(trip)} ${trip.event.title}", style = rowTitle, color = Poruch.colors.ink)
        trip.event.place?.let { Text(it, style = note, color = soft) }
    }
    screen.back?.let { back ->
        val way = if (screen.backSleeps) stringResource(R.string.trip_sleeps) else span(screen.backMinutes)
        Train(back.run, trip.city.city, trip.home.city, way, screen.canBuy, screen.backSaleFrom) { onIntent(TripIntent.FindTrain(it, "back")) }
    }
}

/** «6 год 58 хв» одним цілим. */
@Composable
private fun span(minutes: Int) = durationWords(minutes).replace(' ', NBSP)

@Composable
private fun Train(
    run: TripRun, from: String, to: String, way: String, findable: Boolean, saleFrom: String?, onFind: (String) -> Unit
) = Step(PoruchIcons.train, action = if (findable) ({
    if (saleFrom == null) Action(stringResource(R.string.trip_find), icon = PoruchIcons.external) { onFind(run.url) }
    // Заввишки як дія: ритм лінії однаковий, хоч що стоїть під потягом.
    else Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
        Text(stringResource(R.string.trip_sale_from, tripDate(saleFrom)), style = PoruchType.note, color = Poruch.colors.ink)
    }
}) else null) {
    val (departs, arrives) = tripTimes(run)
    val spoken = stringResource(R.string.trip_run, departs, arrives)
    Text("$departs →$NBSP$arrives", Modifier.semantics { contentDescription = spoken }, style = rowTitle, color = Poruch.colors.ink)
    val number = stringResource(if (run.fast) R.string.trip_train_fast else R.string.trip_train, run.number)
    Text("$from – $to · $number · $way", style = PoruchType.caption, color = Poruch.colors.inkSecondary)
}

/** Рядок лінії часу. Дія заввишки 48 dp уже має повітря над текстом і під ним; без неї той самий відступ — знизу. */
@Composable
private fun Step(
    icon: ImageVector, first: TextStyle = rowTitle, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit
) = Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
    LineIcon(icon, first, Poruch.colors.accentText)
    Column(Modifier.weight(1f).padding(bottom = if (action == null) Spacing.lg else 0.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        content()
        action?.invoke()
    }
}

/** Значок посередині першого рядка тексту, хоч який шрифт. */
@Composable
private fun LineIcon(icon: ImageVector, style: TextStyle, tint: Color) =
    Box(Modifier.height(with(LocalDensity.current) { style.lineHeight.toDp() }), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.requiredSize(20.dp), tint)
    }

/** Дія рядка: текст стоїть під рядками над ним, а ціль — 48 dp. */
@Composable
private fun Action(text: String, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) = GhostButton(
    text, onClick, Modifier.offset(x = -Spacing.lg), tone = Poruch.colors.accentText, enabled = enabled, trailingIcon = icon
)

@Composable
private fun Sum(screen: TripScreenState, event: TripEvent) = Column(
    Modifier.fillMaxWidth().cardSurface(Radius.lg).padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)
) {
    val body = PoruchType.subhead
    SumRow(
        stringResource(R.string.trip_sum_ticket),
        if (event.free) stringResource(R.string.listing_free) else event.priceFrom.from() ?: stringResource(R.string.trip_sum_ticket_unknown), body
    )
    SumRow(stringResource(R.string.trip_sum_trains), screen.trainsFare.from() ?: stringResource(R.string.trip_sum_trains_unknown), body)
    screen.total.from()?.let {
        SumRow(stringResource(R.string.trip_sum_total), if (screen.overnight) stringResource(R.string.trip_sum_no_stay, it) else it, rowTitle)
    }
    Text(stringResource(R.string.trip_sum_note), style = PoruchType.caption, color = Poruch.colors.inkSecondary)
}

@Composable
private fun Int?.from(): String? = this?.let { stringResource(R.string.listing_price_from, "$it") }

/** На великому шрифті сума переходить під підпис. */
@Composable
private fun SumRow(label: String, value: String, style: TextStyle) = FlowRow(
    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.SpaceBetween
) {
    Text(label, Modifier.padding(end = Spacing.md), style = style, color = Poruch.colors.ink)
    Text(value, style = style, color = Poruch.colors.ink)
}

@Composable
private fun Spares(trip: Trip, onIntent: (TripIntent) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
    Text(stringResource(R.string.trip_spares, trip.city.at), Modifier.semantics { heading() }, style = PoruchType.note, color = Poruch.colors.inkSecondary)
    CardRows {
        trip.spares.forEach { event ->
            CardRow(
                null, event.title, listOfNotNull(tripMoment(event.startsAt), event.place).joinToString(" · "), { onIntent(TripIntent.OpenEvent(event.id)) },
                end = { Icon(PoruchIcons.chevronRight, null, Modifier.size(16.dp), tint = Poruch.colors.inkTertiary) }
            )
        }
    }
}

/** «Зберегти поїздку», а після — що збережено, коли нагадаємо, і «Прибрати». */
@Composable
private fun Keep(state: TripPageState, remindable: Boolean, onIntent: (TripIntent) -> Unit) {
    val colors = Poruch.colors
    val screen = state.screen
    val saved = screen.saved
    if (saved == null) {
        PrimaryButton(stringResource(R.string.trip_save), { onIntent(TripIntent.Save) }, Modifier.fillMaxWidth())
        if (state.reminders && remindable && (screen.outSaleFrom ?: screen.backSaleFrom) != null)
            Text(stringResource(R.string.trip_save_sale), style = PoruchType.caption, color = colors.inkSecondary)
        return
    }
    if (saved.stands) Row(
        Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        LineIcon(PoruchIcons.check, PoruchType.subhead, colors.success)
        Text(
            listOfNotNull(stringResource(R.string.trip_saved), screen.remindsAt?.takeIf { remindable }?.let { remindText(it) }).joinToString(" "),
            Modifier.weight(1f), style = PoruchType.subhead, color = colors.ink
        )
    }
    SecondaryButton(stringResource(R.string.trip_remove), { onIntent(TripIntent.Remove) }, Modifier.fillMaxWidth())
}
