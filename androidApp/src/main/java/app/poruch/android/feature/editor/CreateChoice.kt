package app.poruch.android.feature.editor

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.poruch.android.R
import app.poruch.android.ui.LiveTicket
import app.poruch.android.ui.Motion
import app.poruch.android.ui.Paper
import app.poruch.android.ui.Poruch
import app.poruch.android.ui.PoruchIcons
import app.poruch.android.ui.PoruchSheet
import app.poruch.android.ui.PoruchTheme
import app.poruch.android.ui.Spacing
import app.poruch.android.ui.categoryIcon
import app.poruch.android.ui.decorative
import app.poruch.android.ui.genrePaint
import app.poruch.android.ui.genrePrint
import app.poruch.android.ui.heavy
import app.poruch.android.ui.pressable
import app.poruch.android.ui.stubWord
import app.poruch.domain.EventCategory
import app.poruch.domain.MeetupTemplate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** [onChoice]: true — своя зустріч, false — компанія на подію з афіші, null — шторку закрили. */
@Composable
fun CreateChoiceSheet(onChoice: (Boolean?) -> Unit) = PoruchSheet({ onChoice(null) }, container = Poruch.colors.canvas) { sheet ->
    CreateChoice { own -> sheet.close { onChoice(own) } }
}

@Composable
private fun CreateChoice(onChoice: (Boolean) -> Unit) {
    val colors = Poruch.colors
    Column(Modifier.padding(horizontal = Spacing.page).padding(top = Spacing.sm, bottom = Spacing.section)) {
        Text(
            stringResource(R.string.create_choice_title), style = heavy(46f, 43f, -1.1f), color = colors.ink,
            modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() }
        )
        Spacer(Modifier.height(26.dp))
        OwnTicket(Modifier.dealtUp(60, -7f)) { onChoice(true) }
        Spacer(Modifier.height(14.dp))
        LiveTicket(
            genrePaint(EventCategory.MUSIC),
            stub = { Icon(PoruchIcons.ticket, null, Modifier.size(34.dp), tint = genrePrint(EventCategory.MUSIC)) },
            Modifier
                .dealtUp(160, 5f)
                .fillMaxWidth()
                .heightIn(min = CHOICE_HEIGHT)
                .pressable(shape = RoundedCornerShape(CHOICE_RADIUS)) { onChoice(false) },
            stubLength = 96.dp, radius = CHOICE_RADIUS, face = colors.surface
        ) {
            ChoiceFace(R.string.create_choice_afisha, R.string.create_choice_afisha_hint, colors.ink, colors.inkSecondary)
        }
    }
}

/** Своя зустріч: корінець гортає шаблони, а дотик відриває його — і лише тоді відкривається редактор. */
@Composable
private fun OwnTicket(modifier: Modifier, onTorn: () -> Unit) {
    val reduced = Poruch.reducedMotion
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var flip by remember { mutableIntStateOf(0) }
    var torn by remember { mutableStateOf(false) }
    val turn = remember { Animatable(0f) }
    val tear = remember { Animatable(0f) }
    // Гортає, лише поки шторка на екрані; дотик зупиняє назавжди.
    LaunchedEffect(torn, reduced) {
        if (torn || reduced) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(FLIP_MS)
                flip++
                turn.snapTo(-90f)
                turn.animateTo(0f, tween(500, easing = Motion.springy))
            }
        }
    }
    val template = MeetupTemplate.entries[flip % MeetupTemplate.entries.size]
    val paint by animateColorAsState(genrePaint(template.category), tween(300), label = "flip")
    val print by animateColorAsState(genrePrint(template.category), tween(300), label = "flip-print")
    val camera = LocalDensity.current.density * 8
    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .heightIn(min = CHOICE_HEIGHT)
            .pressable(enabled = !torn, shape = RoundedCornerShape(CHOICE_RADIUS)) {
                if (reduced) onTorn()
                else {
                    torn = true
                    scope.launch { tear.animateTo(1f, tween(TEAR_MS, easing = CubicBezierEasing(0.55f, 0f, 0.8f, 0.3f))); onTorn() }
                }
            }
    ) {
        Box(
            Modifier
                .width(96.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.5f))
                .fillMaxHeight()
                .graphicsLayer {
                    val t = tear.value
                    translationX = -10.dp.toPx() * t
                    translationY = 34.dp.toPx() * t
                    rotationZ = -18f * t
                    alpha = 1f - t
                }
                // Фарба гортається анімацією: читаємо її лише в малюванні, форма — одна на весь екран.
                .drawWithCache {
                    val outline = START_HALF.createOutline(size, layoutDirection, this)
                    onDrawBehind { drawOutline(outline, paint) }
                }
                .perforation()
                .decorative()
        ) {
            Icon(categoryIcon(template.category), null, Modifier.align(Alignment.Center).size(34.dp), tint = print)
            BasicText(
                stringResource(template.label).uppercase(), style = stubWord(12f, print), maxLines = 1,
                autoSize = TextAutoSize.StepBased(8.sp, 12.sp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 6.dp, end = 6.dp, bottom = 16.dp)
                    .graphicsLayer { rotationX = turn.value; cameraDistance = camera }
            )
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .graphicsLayer {
                    val t = tear.value
                    translationX = 8.dp.toPx() * t
                    rotationZ = 1.5f * t
                }
                .background(Paper.face, END_HALF)
        ) {
            ChoiceFace(R.string.create_choice_own, R.string.create_choice_own_hint, Paper.print, Paper.printSoft)
        }
    }
}

@Composable
private fun ChoiceFace(title: Int, hint: Int, ink: Color, soft: Color) =
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
    ) {
        Text(stringResource(title), style = heavy(32f, 30.4f), color = ink)
        Text(stringResource(hint), style = MaterialTheme.typography.bodyMedium, color = soft)
    }

/** Крапки паперу по правому краю корінця, як у [LiveTicket]. */
private fun Modifier.perforation(): Modifier = drawWithContent {
    drawContent()
    val dot = 3.dp.toPx()
    val from = 10.dp.toPx() + dot
    drawLine(
        Paper.face, Offset(size.width, from), Offset(size.width, size.height - from), strokeWidth = dot, cap = StrokeCap.Round,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, dot * 2))
    )
}

private val START_HALF = HalfTicket(start = true)
private val END_HALF = HalfTicket(start = false)

/** Половина квитка, що відривається: заокруглена з одного боку, з півкружком вирізу на краю відриву. */
private class HalfTicket(private val start: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val round = CornerRadius(CHOICE_RADIUS.toPx())
        val notch = 10.dp.toPx()
        val body = Path().apply {
            addRoundRect(
                if (start) RoundRect(size.toRect(), topLeft = round, bottomLeft = round)
                else RoundRect(size.toRect(), topRight = round, bottomRight = round)
            )
        }
        val x = if (start) size.width else 0f
        val cuts = Path().apply {
            addOval(Rect(Offset(x, 0f), notch))
            addOval(Rect(Offset(x, size.height), notch))
        }
        Outline.Generic(Path.combine(PathOperation.Difference, body, cuts))
    }
}

/** Квитки заходять знизу з нахилом, по черзі (`.dealA` превʼю): 110 вниз, пружина 0,7 с. */
@Composable
internal fun Modifier.dealtUp(delayMs: Int, tilt: Float): Modifier {
    if (Poruch.reducedMotion) return this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs.toLong())
        progress.animateTo(1f, tween(DEAL_MS, easing = Motion.springy))
    }
    return graphicsLayer {
        val p = progress.value
        translationY = (1f - p) * 110.dp.toPx()
        rotationZ = (1f - p) * tilt
        alpha = (p / 0.4f).coerceIn(0f, 1f)
    }
}

private val CHOICE_HEIGHT = 170.dp
private val CHOICE_RADIUS = 20.dp
private const val FLIP_MS = 1700L
private const val TEAR_MS = 380
private const val DEAL_MS = 700

@Preview(widthDp = 390)
@Composable
private fun CreateChoicePreview() = PoruchTheme(dark = true) { CreateChoice {} }

@Preview(widthDp = 390)
@Composable
private fun CreateChoiceDayPreview() = PoruchTheme(dark = false) { CreateChoice {} }
