package app.poruch.android.feature.home

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.ui.*

/** «У місті»: до шести квитків без того, що вже на панелі дня (`screen.city`); решта — «Усі N» на мапі. */
internal fun LazyListScope.cityFeed(state: HomeState, onIntent: (HomeIntent) -> Unit, columns: Int) {
    val feed = state.screen.city
    when {
        feed.isNotEmpty() -> {
            item(key = "city") {
                Column(
                    Modifier.padding(top = 30.dp),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    if (state.screen.offline) OfflineNote(Modifier.padding(horizontal = Spacing.page))
                    SectionHeader(
                        stringResource(R.string.home_in_city),
                        Modifier.padding(horizontal = Spacing.page),
                        actionLabel = state.screen.totalFound.takeIf { it > 0 }
                            ?.let { stringResource(R.string.home_all_count, it) },
                        onAction = { onIntent(HomeIntent.ShowEverythingOnMap) }
                    )
                }
            }
            val rows = feed.chunked(columns)
            itemsIndexed(rows, key = { _, row -> row.first().event.id }, contentType = { _, _ -> "city-row" }) { _, row ->
                // Однакова висота (IntrinsicSize.Min): корінці сусідів на одній лінії.
                Row(
                    Modifier
                        .padding(horizontal = Spacing.page)
                        .padding(top = Spacing.md)
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md)
                ) {
                    row.forEach { entry ->
                        val id = entry.event.id
                        CityTicket(
                            entry.event, id in state.screen.savedIds, { onIntent(HomeIntent.ToggleSaved(id)) },
                            Modifier.weight(1f).fillMaxHeight(), wide = columns == 1
                        ) { onIntent(HomeIntent.OpenEvent(id, "home_poster")) }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        state.screen.loading -> item(key = "loading") {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(Spacing.section),
                contentAlignment = Alignment.Center
            ) { PoruchLoader() }
        }
        state.screen.offline -> item(key = "offline") {
            Box(Modifier.padding(top = Spacing.xxl)) {
                OfflineState(stringResource(R.string.offline_home_hint))
            }
        }

        state.screen.outage -> item(key = "outage") {
            OutageState(Modifier.padding(top = Spacing.xxl)) { onIntent(HomeIntent.Refresh) }
        }

        state.screen.isEmpty -> item(key = "empty") {
            Box(Modifier.padding(top = Spacing.xxl)) {
                EmptyState(
                    PoruchIcons.compass,
                    stringResource(R.string.nothing_here),
                    stringResource(R.string.nothing_here_hint),
                    actionLabel = stringResource(R.string.find_on_map),
                    onAction = { onIntent(HomeIntent.OpenMap) }
                )
            }
        }
    }
}
