package app.poruch.android.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.domain.EventCategory
import kotlinx.coroutines.launch

/** [icon] — контурна для невибраної вкладки, [iconOn] — залита для вибраної. */
data class TabItem(
    val key: String, val label: String, val icon: ImageVector, val iconOn: ImageVector,
    val badge: Int = 0,
    /** Крапка замість числа. */
    val dot: Boolean = false,
    val tip: CoachTip? = null
)

/** Висота таббара-квитка: з неї рахується місце під ним на екранах. */
val TabBarHeight = 64.dp
private val STUB = 66.dp
private val RAIL_WIDTH = 76.dp
private val RAIL_CELL = 58.dp
private val RAIL_GAP = 4.dp
private val BAR_SHAPE = TicketShape(STUB, radius = 22.dp, notch = 8.dp)
private val RAIL_SHAPE = TicketShape(STUB, vertical = true, radius = 22.dp, notch = 8.dp, fromStart = true)
// Міні-квиток завжди 52 заввишки: вирізи посередині бічних країв.
private val CHIP_SHAPE = TicketShape(26.dp, vertical = true, radius = 13.dp, notch = 5.dp)
private val CHIP_SPRING = spring<Float>(dampingRatio = 0.68f, stiffness = 300f)

/**
 * Таббар-квиток (превʼю `Tabs.dc.html`): темна панель із чотирма вкладками й корінцем «+» праворуч. Вибрана вкладка —
 * кремовий міні-квиток, що переїжджає пружиною. Панель нерухома, тож розмита тінь під нею дозволена.
 */
@Composable
fun PoruchTabBar(
    items: List<TabItem>,
    selected: String,
    createLabel: String,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit
) {
    val colors = Poruch.colors
    val index = items.indexOfFirst { it.key == selected }.coerceAtLeast(0)
    Row(
        modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .height(TabBarHeight)
            .ticketPanel(BAR_SHAPE, vertical = false, colors.tabBar, genrePaint(EventCategory.ART), colors.tabShadow)
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 6.dp)) {
            val column = maxWidth / items.size
            val labelStyle = fittedLabelStyle(items, column - 14.dp)
            SelectedChip(index, vertical = false, Modifier.width(column).fillMaxHeight(), PaddingValues(horizontal = 3.dp, vertical = 6.dp))
            Row(Modifier.fillMaxSize().selectableGroup()) {
                items.forEach { item -> TabCell(item, item.key == selected, labelStyle, onSelect, Modifier.weight(1f).fillMaxHeight()) }
            }
        }
        PlusStub(createLabel, onCreate, Modifier.width(STUB).fillMaxHeight())
    }
}

/** Вікно від 600 dp: той самий квиток стоїть рейкою зліва, «+» угорі, вкладки під ним. */
@Composable
fun PoruchNavRail(
    items: List<TabItem>,
    selected: String,
    createLabel: String,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit
) {
    val colors = Poruch.colors
    val index = items.indexOfFirst { it.key == selected }.coerceAtLeast(0)
    Column(
        modifier
            .padding(horizontal = Spacing.md)
            .width(RAIL_WIDTH)
            .ticketPanel(RAIL_SHAPE, vertical = true, colors.tabBar, genrePaint(EventCategory.ART), colors.tabShadow)
    ) {
        PlusStub(createLabel, onCreate, Modifier.fillMaxWidth().height(STUB))
        Box(Modifier.padding(6.dp)) {
            val labelStyle = fittedLabelStyle(items, RAIL_WIDTH - 12.dp - 8.dp)
            SelectedChip(index, vertical = true, Modifier.fillMaxWidth().height(RAIL_CELL), PaddingValues(vertical = 3.dp))
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(RAIL_GAP)) {
                items.forEach { item -> TabCell(item, item.key == selected, labelStyle, onSelect, Modifier.fillMaxWidth().height(RAIL_CELL)) }
            }
        }
    }
}

/** Темна панель квитка з корінцем «+» і перфорацією на межі; одна тінь під усім квитком. */
private fun Modifier.ticketPanel(shape: Shape, vertical: Boolean, bar: Color, stub: Color, shadow: Color): Modifier = this
    .dropShadow(shape, Shadow(radius = 16.dp, color = shadow, offset = DpOffset(0.dp, 10.dp)))
    .clip(shape)
    .drawWithCache {
        val line = STUB.toPx()
        val dot = 1.5.dp.toPx()
        val step = 7.dp.toPx()
        val edge = 12.dp.toPx()
        val end = (if (vertical) size.width else size.height) - edge
        val dots = generateSequence(edge + step / 2) { it + step }.takeWhile { it + dot <= end }.toList()
        onDrawBehind {
            drawRect(bar)
            if (vertical) drawRect(stub, size = Size(size.width, line))
            else drawRect(stub, Offset(size.width - line, 0f), Size(line, size.height))
            dots.forEach { t -> drawCircle(bar, dot, if (vertical) Offset(t, line) else Offset(size.width - line, t)) }
        }
    }

/** Кремовий міні-квиток під вибраною вкладкою: переїжджає й сідає з нахилу; зсув, поворот і масштаб — у шарі малювання. */
@Composable
private fun SelectedChip(index: Int, vertical: Boolean, modifier: Modifier, inset: PaddingValues) {
    val reduced = Poruch.reducedMotion
    val at = remember { Animatable(index.toFloat()) }
    val land = remember { Animatable(1f) }
    LaunchedEffect(index, reduced) {
        if (reduced || at.value == index.toFloat()) {
            at.snapTo(index.toFloat()); land.snapTo(1f); return@LaunchedEffect
        }
        land.snapTo(0f)
        launch { land.animateTo(1f, CHIP_SPRING) }
        at.animateTo(index.toFloat(), CHIP_SPRING)
    }
    Box(
        modifier
            .graphicsLayer {
                if (vertical) translationY = at.value * (size.height + RAIL_GAP.toPx())
                else translationX = at.value * size.width
            }
            .padding(inset)
            .graphicsLayer {
                rotationZ = -7f * (1f - land.value)
                scaleX = 0.92f + 0.08f * land.value
                scaleY = scaleX
            }
            .background(Paper.face, CHIP_SHAPE)
    )
}

/**
 * Великий системний шрифт: підписи ростуть разом із ним, поки найдовший влазить у вкладку, далі стискаються до 85 %
 * звичайного кегля. Не влазить і так — null: лише гліфи, назву скрінрідер бере з contentDescription.
 */
@Composable
private fun fittedLabelStyle(items: List<TabItem>, room: Dp): TextStyle? {
    val base = PoruchType.tab
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labels = items.map { it.label.uppercase() }
    // Ширина тексту не пропорційна кеглю (хінтинг), тож міряємо: крок 2 % униз, поки найдовший не влізе.
    // Стискаємо в пікселях — sp з Android 14 масштабується нелінійно.
    return remember(labels, room, density) {
        with(density) {
            val width = room.toPx()
            generateSequence(1f) { it - 0.02f }
                .takeWhile { base.fontSize.toPx() * it >= base.fontSize.value.dp.toPx() * 0.85f }
                .map {
                    base.copy(
                        fontSize = (base.fontSize.toPx() * it).toSp(),
                        lineHeight = (base.lineHeight.toPx() * it).toSp()
                    )
                }
                .firstOrNull { style -> labels.all { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= width } }
        }
    }
}

/** [labelStyle] null — лише гліф. */
@Composable
private fun TabCell(item: TabItem, active: Boolean, labelStyle: TextStyle?, onSelect: (String) -> Unit, modifier: Modifier) {
    val colors = Poruch.colors
    // Скрінрідер чує вкладку, її стан і бейдж одним рядком.
    val description = when {
        item.badge > 0 -> stringResource(R.string.tab_badge_a11y, item.label, item.badge)
        item.dot -> stringResource(R.string.a11y_tab_new_follows, item.label)
        else -> item.label
    }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.9f else 1f, tween(200), label = "tab-press")
    val on by animateFloatAsState(if (active) 1f else 0f, tween(140), label = "tab-icon")
    val ink by animateColorAsState(if (active) Paper.print else colors.tabOff, tween(180), label = "tab-ink")
    val off = colors.tabOff
    Column(
        modifier
            .coachTarget(item.tip)
            .selectable(active, source, indication = null, role = Role.Tab) { onSelect(item.key) }
            .semantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
    ) {
        Box(Modifier.size(24.dp).graphicsLayer { scaleX = press; scaleY = press }) {
            // Прозорість — шаром, а не тінтом: напівпрозорий тінт показує шов там, де лінії накладаються.
            Icon(item.icon, null, Modifier.matchParentSize().graphicsLayer { alpha = off.alpha * (1f - on) }, tint = off.copy(alpha = 1f))
            Icon(item.iconOn, null, Modifier.matchParentSize().graphicsLayer { alpha = on }, tint = Paper.print)
            if (item.badge > 0) TabBadge(item.badge, colors.tabBadge, colors.tabBar, Modifier.offset(15.dp, (-7).dp))
            else if (item.dot) Box(
                Modifier
                    .offset(18.dp, (-1).dp)
                    .size(8.dp)
                    .drawBehind {
                        drawCircle(colors.tabBar, size.minDimension / 2 + 2.5.dp.toPx())
                        drawCircle(colors.tabBadge)
                    }
            )
        }
        // Назву, стан і число скрінрідер бере з опису вкладки: підпис великими літерами не дублює її.
        if (labelStyle != null) BasicText(
            item.label.uppercase(), Modifier.clearAndSetSemantics { }, style = labelStyle, color = { ink }, maxLines = 1, softWrap = false
        )
    }
}

/** Число «Чекають відповіді» з обводкою кольору панелі; кегль не росте з системним шрифтом — число є в описі вкладки. */
@Composable
private fun TabBadge(count: Int, fill: Color, ring: Color, modifier: Modifier) {
    val scale = LocalDensity.current.fontScale
    BasicText(
        count.coerceAtMost(99).toString(),
        modifier
            .clearAndSetSemantics { }
            .drawBehind {
                val r = 2.5.dp.toPx()
                drawRoundRect(ring, Offset(-r, -r), Size(size.width + 2 * r, size.height + 2 * r), CornerRadius(size.height / 2 + r))
                drawRoundRect(fill, cornerRadius = CornerRadius(size.height / 2))
            }
            .defaultMinSize(minWidth = 18.dp)
            .height(18.dp)
            .padding(horizontal = 5.dp)
            .wrapContentHeight(Alignment.CenterVertically),
        style = heavy(11f / scale, 11f / scale).copy(color = Paper.print, textAlign = TextAlign.Center)
    )
}

/** Корінець «+»: фарба «Мистецтва», при натиску «+» стискається й обертається (без повороту при «менше руху»). */
@Composable
private fun PlusStub(label: String, onCreate: () -> Unit, modifier: Modifier) {
    val reduced = Poruch.reducedMotion
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, tween(250, easing = Motion.springy), label = "plus")
    Box(
        modifier
            .coachTarget(CoachTip.CREATE)
            .clickable(source, indication = null, role = Role.Button, onClick = onCreate)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            PoruchIcons.plusBold, null,
            Modifier.size(28.dp).graphicsLayer {
                scaleX = 1f - 0.14f * press
                scaleY = scaleX
                if (!reduced) rotationZ = 90f * press
            },
            tint = Paper.print
        )
    }
}

/** Ширина вікна від 600 dp: вкладки — рейкою зліва, вміст — колонкою по центру. */
val LocalWideLayout = staticCompositionLocalOf { false }

val ContentMaxWidth = 720.dp

val NavRailClearance = RAIL_WIDTH + Spacing.md * 2

@Composable
fun ContentColumn(content: @Composable () -> Unit) {
    if (!LocalWideLayout.current) return content()
    Box(Modifier.fillMaxSize().background(Poruch.colors.canvas), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = ContentMaxWidth).fillMaxHeight()) { content() }
    }
}

@Preview(widthDp = 380, heightDp = 260)
@Composable
private fun TicketTabBarPreview() = Column(Modifier.background(Color(0xFFF3EEE4)).padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(32.dp)) {
    val items = listOf(
        TabItem("home", "Головна", PoruchIcons.tabHome, PoruchIcons.tabHomeOn),
        TabItem("map", "Мапа", PoruchIcons.tabMap, PoruchIcons.tabMapOn),
        TabItem("mine", "Мої події", PoruchIcons.tabMine, PoruchIcons.tabMineOn, badge = 3),
        TabItem("profile", "Профіль", PoruchIcons.tabProfile, PoruchIcons.tabProfileOn, dot = true)
    )
    PoruchTheme(dark = false) { PoruchTabBar(items, "home", "Створити зустріч", {}) {} }
    PoruchTheme(dark = true) { PoruchTabBar(items, "mine", "Створити зустріч", {}) {} }
}
