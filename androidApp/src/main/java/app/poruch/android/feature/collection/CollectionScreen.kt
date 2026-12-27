package app.poruch.android.feature.collection

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.feature.home.capped
import app.poruch.android.ui.*
import app.poruch.domain.DigestAngle
import app.poruch.shared.CollectionDayTab
import app.poruch.shared.CollectionScreenState
import app.poruch.shared.GenreShare

/** «Підбірка» з дайджесту (docs/digest-screen.md, варіант А «Табло днів»). */
@Composable
fun CollectionScreen(state: CollectionScreenState, allowed: Boolean, onBell: () -> Unit, onIntent: (CollectionIntent) -> Unit) {
    val colors = Poruch.colors
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.page, vertical = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically
        ) {
            ChromeButton(PoruchIcons.arrowLeft, stringResource(R.string.back), { onIntent(CollectionIntent.Back) })
            Spacer(Modifier.weight(1f))
            if (state.saved > 0) SavedPill(state.saved)
            if (state.ready) BellPill(if (allowed) state.bells else emptyList(), onBell)
        }
        when {
            !state.ready -> Box(Modifier.fillMaxWidth().padding(Spacing.section), contentAlignment = Alignment.Center) { PoruchLoader() }
            state.count == 0 -> EmptyState(
                PoruchIcons.compass, stringResource(R.string.nothing_here), stringResource(R.string.nothing_here_hint),
                Modifier.padding(top = Spacing.xxl), actionLabel = stringResource(R.string.find_on_map),
                onAction = { onIntent(CollectionIntent.ShowCity) }
            )
            else -> Collection(state, onIntent)
        }
    }
}

@Composable
private fun Collection(state: CollectionScreenState, onIntent: (CollectionIntent) -> Unit) {
    val words = dateWords()
    LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(bottom = Spacing.section)) {
        item(key = "head") { Header(state) }
        if (state.mix.isNotEmpty()) item(key = "mix") { Mix(state.mix) }
        state.lead?.let { lead ->
            item(key = "lead") {
                val id = lead.event.id
                WantTicket(
                    lead.event, collectionTime(lead.at), collectionStubDay(lead.at, words), state.isSaved(id),
                    { onIntent(CollectionIntent.ToggleSaved(id)) }, Modifier.padding(horizontal = Spacing.page).padding(top = 24.dp),
                    lead = true, reason = reasonsLine(state.reasons, state.followName)
                ) { onIntent(CollectionIntent.OpenEvent(id)) }
            }
        }
        if (state.days.size > 1) item(key = "strip") {
            DayStrip(state.days, state.day, state.compact, Modifier.padding(top = 28.dp)) { onIntent(CollectionIntent.SelectDay(it)) }
        }
        state.day?.let { day ->
            item(key = "day") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Spacing.page).padding(top = 26.dp, bottom = 12.dp).semantics(mergeDescendants = true) { heading() },
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(collectionDayTitle(day.start), Modifier.alignBy(LastBaseline), style = heavy(26f, 26f, -0.26f), color = Poruch.colors.ink)
                    Text(
                        collectionDaySub(day.start, day.offset, words), Modifier.alignBy(LastBaseline), style = PoruchType.note,
                        color = Poruch.colors.inkSecondary
                    )
                }
            }
        }
        if (state.dated) item(key = "gap") { Spacer(Modifier.height(10.dp)) }
        items(state.rows, key = { "row:" + it.event.id }) { row ->
            val id = row.event.id
            WantTicket(
                row.event, collectionTime(row.at),
                if (state.dated) collectionStubDay(row.at, words)
                else row.more.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.collection_more, collectionMore(row.at, it)) }.orEmpty(),
                state.isSaved(id), { onIntent(CollectionIntent.ToggleSaved(id)) },
                Modifier.padding(horizontal = Spacing.page).padding(bottom = 10.dp).animateItem()
            ) { onIntent(CollectionIntent.OpenEvent(id)) }
        }
        item(key = "city") { CityLink(periodWords(state.words, state.period.untilDay), state.city, Modifier.padding(top = 18.dp)) { onIntent(CollectionIntent.ShowCity) } }
    }
}

/** Одне речення, як у пуші: число і «для вас / в Одесі / на вихідних»; набір сервера — словами свого приводу. */
@Composable
private fun Header(state: CollectionScreenState) {
    val colors = Poruch.colors
    val events = pluralStringResource(R.plurals.collection_events, state.count)
    val genre = state.genre?.let { state.placed(stringResource(categoryLabel(it))) }
    val lines = when (state.angle) {
        DigestAngle.RARE -> listOfNotNull(events, genre)
        DigestAngle.GENRE -> listOfNotNull(events, genre, periodWords(state.words, state.period.untilDay))
        DigestAngle.NEAR -> listOf(events, stringResource(R.string.digest_reason_near), periodWords(state.words, state.period.untilDay))
        DigestAngle.FRESH -> listOfNotNull(pluralStringResource(R.plurals.collection_fresh, state.count), stringResource(R.string.collection_for_you), state.where)
        DigestAngle.CITY, DigestAngle.TRIP, null -> listOfNotNull(
            when {
                !state.personal -> events
                state.later -> stringResource(R.string.collection_later)
                else -> stringResource(R.string.collection_for_you)
            },
            state.where, periodWords(state.words, state.period.untilDay)
        )
    }
    val sentence = "${state.count} ${lines.joinToString(" ")}"
    Row(
        Modifier.padding(horizontal = Spacing.page).padding(top = 14.dp).clearAndSetSemantics { heading(); contentDescription = sentence },
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val big = capped(104f, 1f)
        // За базовою лінією: у рамці числа є місце під виносні, і підпис звисав би нижче цифр.
        RollingNumber(
            state.count,
            PoruchType.numeral.copy(
                color = colors.ink, fontSize = big.sp, lineHeight = (big * 0.78f).sp, letterSpacing = (-0.03f * big).sp,
                fontFeatureSettings = "tnum"
            ),
            Modifier.alignBy(LastBaseline)
        )
        val small = capped(28f)
        Text(lines.joinToString("\n"), Modifier.alignBy(LastBaseline), style = heavy(small, small * 0.98f, -0.01f * small), color = colors.ink)
    }
}

@Composable
private fun Mix(mix: List<GenreShare>) {
    val colors = Poruch.colors
    val names = mix.map { stringResource(categoryLabel(it.category)) }
    Column(
        Modifier.padding(horizontal = Spacing.page).padding(top = 18.dp)
            .clearAndSetSemantics { contentDescription = mix.zip(names).joinToString(", ") { (share, name) -> "$name ${share.count}" } }
    ) {
        MixBar(mix, 8.dp)
        FlowRow(
            Modifier.padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            mix.zip(names).forEach { (share, name) ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(genrePaint(share.category), CircleShape))
                    Text("$name ${share.count}", style = PoruchType.descriptor, color = colors.inkSecondary, maxLines = 1)
                }
            }
        }
    }
}

/** 2–4 дні — повні плитки «Сьогодні / Завтра / Сб 26», 5–7 — стислі «Пн … Нд». Порожній день — рисочка, не натискається. */
@Composable
private fun DayStrip(days: List<CollectionDayTab>, selected: CollectionDayTab?, compact: Boolean, modifier: Modifier, onPick: (Long) -> Unit) {
    val colors = Poruch.colors
    val words = dateWords()
    Row(
        modifier.fillMaxWidth().padding(horizontal = Spacing.page).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
    ) {
        days.forEach { day ->
            val on = day == selected
            val off = day.count == 0
            val fill by animateColorAsState(if (on) colors.ink else colors.surface, tween(250), label = "day")
            val text by animateColorAsState(if (on) colors.canvas else colors.ink, tween(250), label = "day-text")
            val label = collectionDayLabel(day.start, day.offset, compact, words)
            val a11y = "${collectionDayTitle(day.start)}, ${collectionDaySub(day.start, day.offset, words)}: ${if (off) "—" else day.count}"
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = 76.dp)
                    .alpha(if (off) 0.42f else 1f)
                    .then(if (colors.dark && !on) Modifier.border(1.dp, colors.hairline, RoundedCornerShape(if (compact) 12.dp else 14.dp)) else Modifier)
                    .background(fill, RoundedCornerShape(if (compact) 12.dp else 14.dp))
                    .clearAndSetSemantics {
                        contentDescription = a11y; role = Role.Tab; this.selected = on
                        if (!off) onClick { onPick(day.start); true }
                    }
                    .pressable(enabled = !off, pressedScale = 0.96f, role = null) { onPick(day.start) }
                    .padding(horizontal = if (compact) 0.dp else 14.dp, vertical = 12.dp),
                horizontalAlignment = if (compact) Alignment.CenterHorizontally else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BasicText(label.uppercase(), style = stubWord(if (compact) 13f else 14f, text), maxLines = 1)
                BasicText(
                    if (off) "—" else day.count.toString(), maxLines = 1,
                    style = PoruchType.numeral.copy(color = text, fontSize = (if (compact) 31 else 36).sp, lineHeight = (if (compact) 26 else 30).sp)
                )
            }
        }
    }
}

@Composable
private fun SavedPill(count: Int) {
    val orange = panelColors(PanelTone.Orange)
    Row(
        Modifier.height(30.dp).background(orange.fill, RoundedCornerShape(15.dp)).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(count.toString(), style = PoruchType.numeral.copy(color = orange.text, fontSize = 19.sp, lineHeight = 19.sp))
        Text(stringResource(R.string.collection_saved), style = heavy(15f), color = orange.text)
    }
}

/** «Усе місто на вихідних · 57»: мапа з днями вікна. */
@Composable
private fun CityLink(period: String, count: Int, modifier: Modifier, onClick: () -> Unit) {
    val colors = Poruch.colors
    val text = stringResource(R.string.collection_all, period)
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.page)
            .heightIn(min = 60.dp)
            .then(if (colors.dark) Modifier.border(1.dp, colors.hairline, RoundedCornerShape(14.dp)) else Modifier)
            .background(colors.surface, RoundedCornerShape(14.dp))
            .pressable(onClick = onClick)
            .semantics(mergeDescendants = true) { }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, Modifier.weight(1f), style = heavy(19f), color = colors.ink)
        BasicText(groupedNumber(count), style = PoruchType.numeral.copy(color = colors.ink, fontSize = 24.sp, lineHeight = 24.sp))
        Icon(PoruchIcons.arrowRight, null, Modifier.padding(start = 8.dp).size(18.dp), tint = colors.ink)
    }
}

@Preview(widthDp = 390, heightDp = 844)
@Composable
private fun CollectionScreenPreview() = PoruchTheme(dark = true) {
    CollectionScreen(CollectionScreenState(ready = true, count = 0), false, {}, {})
}
