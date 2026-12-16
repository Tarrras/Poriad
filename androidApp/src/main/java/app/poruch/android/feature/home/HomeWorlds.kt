package app.poruch.android.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import app.poruch.android.R
import app.poruch.android.feature.editor.label
import app.poruch.android.ui.*
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Два світи головної з превʼю v3 (.impeccable/mocks/live-app/Main): «Афіша» з днем і «Від людей» з віялом.

internal const val AFISHA = 0
internal const val PEOPLE = 1

private const val TAB_MS = 500

/** Кегель, вище якого великі слова й числа світу не ростуть: перемикач і число дня вже великі. */
private const val WORLD_FONT_CAP = 1.3f

// Через перетворювач шрифту щільності, а не ділення на fontScale: з Android 14 великі кеглі ростуть нелінійно, і ділення
// робило число дня тим меншим, чим більший системний шрифт.
@Composable
internal fun capped(size: Float, cap: Float = WORLD_FONT_CAP): Float = with(LocalDensity.current) {
    minOf(size.sp.toDp(), (size * cap).dp).toSp().value
}


/**
 * «Афіша» і «Від людей» словами 40, під обраним — смуга. Змах сторінок веде смугу за пальцем; тап везе її пружиною 500
 * мс, а сторінки — кривою `nav`. «Зменшити рух» перемикає одразу.
 */
@Composable
internal fun WorldTabs(pager: PagerState, rooms: Int, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    val scope = rememberCoroutineScope()
    val orange = panelColors(PanelTone.Orange).fill
    val bar = remember { Animatable(pager.currentPage.toFloat()) }
    var tapping by remember { mutableStateOf(false) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }
            .collect { if (!tapping) bar.snapTo(it.coerceIn(0f, 1f)) }
    }
    // Смуга під словом, без числа: x і ширина кожного слова в рядку.
    val xs = remember { mutableStateListOf(0, 0) }
    val widths = remember { mutableStateListOf(0, 0) }
    val select: (Int) -> Unit = { page ->
        if (page != pager.targetPage) scope.launch {
            if (reduced) {
                bar.snapTo(page.toFloat()); pager.scrollToPage(page); return@launch
            }
            tapping = true
            try {
                coroutineScope {
                    launch { bar.animateTo(page.toFloat(), tween(TAB_MS, easing = Motion.springy)) }
                    pager.animateScrollToPage(page, animationSpec = tween(TAB_MS, easing = Motion.nav))
                }
            } finally {
                tapping = false
            }
        }
    }
    val people = stringResource(R.string.from_people)
    val peopleLabel = if (rooms > 0) "$people, $rooms " + pluralStringResource(R.plurals.home_people_count, rooms, rooms).replace('\n', ' ')
    else people
    Box(modifier.fillMaxWidth().padding(horizontal = Spacing.page).padding(top = 6.dp).selectableGroup()) {
        Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(26.dp)) {
            WorldTab(
                stringResource(R.string.home_world_afisha), stringResource(R.string.home_world_afisha), pager.targetPage == AFISHA,
                null, { if (xs[AFISHA] != it) xs[AFISHA] = it }, { if (widths[AFISHA] != it) widths[AFISHA] = it }
            ) { select(AFISHA) }
            WorldTab(
                people, peopleLabel, pager.targetPage == PEOPLE, rooms.takeIf { it > 0 }, { if (xs[PEOPLE] != it) xs[PEOPLE] = it },
                { if (widths[PEOPLE] != it) widths[PEOPLE] = it }
            ) { select(PEOPLE) }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = 8.dp)
                .layout { measurable, _ ->
                    val f = bar.value
                    val width = lerp(widths[0].toFloat(), widths[1].toFloat(), f).roundToInt().coerceAtLeast(0)
                    val height = 5.dp.roundToPx()
                    val placeable = measurable.measure(Constraints.fixed(width, height))
                    layout(width, height) { placeable.place(lerp(xs[0].toFloat(), xs[1].toFloat(), f).roundToInt(), 0) }
                }
                .drawBehind { drawRoundRect(lerp(colors.ink, orange, bar.value), cornerRadius = CornerRadius(3.dp.toPx())) }
        )
    }
}

@Composable
private fun WorldTab(
    text: String, label: String, selected: Boolean, badge: Int?, onX: (Int) -> Unit, onWidth: (Int) -> Unit,
    onClick: () -> Unit
) {
    val colors = Poruch.colors
    val ink by animateColorAsState(if (selected) colors.ink else colors.inkTertiary, tween(300), label = "world-tab")
    val size = capped(40f)
    Row(
        Modifier
            .onPlaced { onX(it.positionInParent().x.roundToInt()) }
            .heightIn(min = 52.dp)
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Tab
                this.selected = selected
                onClick { onClick(); true }
            }
            .pressable(pressedScale = 1f, role = null, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Top
    ) {
        BasicText(
            text, Modifier.onSizeChanged { onWidth(it.width) }, style = heavy(size, size, -0.02f * size), color = { ink },
            maxLines = 1
        )
        badge?.let {
            Box(
                Modifier
                    .padding(top = 2.dp)
                    .heightIn(min = 24.dp)
                    .widthIn(min = 24.dp)
                    .background(panelColors(PanelTone.Orange).fill, RoundedCornerShape(12.dp))
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center
            ) { BasicText(groupedNumber(it), style = heavy(capped(15f)).copy(color = Paper.print), maxLines = 1) }
        }
    }
}
