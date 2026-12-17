package app.poruch.android.feature.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import app.poruch.android.R
import app.poruch.android.ui.Corner
import app.poruch.android.ui.Motion
import app.poruch.android.ui.Paper
import app.poruch.android.ui.Poruch
import app.poruch.android.ui.PoruchIcons
import app.poruch.android.ui.PoruchSearchField
import app.poruch.android.ui.PoruchTheme
import app.poruch.android.ui.Spacing
import app.poruch.android.ui.TicketShape
import app.poruch.android.ui.bleed
import app.poruch.android.ui.genrePaint
import app.poruch.android.ui.genrePrint
import app.poruch.android.ui.heavy
import app.poruch.android.ui.paperDrop
import app.poruch.android.ui.perforation
import app.poruch.android.ui.pressable
import app.poruch.domain.CityChoice
import app.poruch.domain.CityResult
import app.poruch.domain.EventCategory
import app.poruch.domain.HomeLocation
import app.poruch.domain.OnboardingStep
import app.poruch.domain.Purpose
import kotlin.math.max

// Крок «Де шукаємо?» з превʼю Onboarding (екран hCity, стани — OnboardingCity): бірюзова мапа-папір, шпилька й квитки
// подій навколо неї, штамп «Ваше місто», у виборі — плитки міст.

/** «Шукаємо…» тримається на екрані хоча б стільки, щоб фаза не блимнула. */
internal const val LOCATING_MS = 800L

private val CITY_PAINTS = listOf(EventCategory.COMEDY, EventCategory.GAMES, EventCategory.SOCIAL, EventCategory.MUSIC, EventCategory.ART)

/** Фарба міста — за порядком [HomeLocation.covered]; місто без афіші — зелене «Природи», як плитка «Інше місто». */
internal fun cityGenre(name: String): EventCategory =
    CITY_PAINTS.getOrNull(HomeLocation.covered.indexOfFirst { it.city == name }) ?: EventCategory.OUTDOORS

private val PICK_HEIGHT = 214.dp

@Composable
internal fun CityPage(state: OnboardingState, onIntent: (OnboardingIntent) -> Unit, available: Dp) {
    val step = state.city
    val pick = step.phase == CityPhase.PICK
    val found = step.phase == CityPhase.FOUND
    val print = genrePrint(EventCategory.KIDS)
    val toPick by animateFloatAsState(if (pick) 1f else 0f, live(tween(550, easing = Motion.ease)), label = "city-pick")
    // Великий шрифт не обрізаємо: згорнута картка не нижча за свій текст.
    var textHeight by remember { mutableIntStateOf(0) }
    val small = (with(LocalDensity.current) { textHeight.toDp() } + Spacing.lg).coerceAtLeast(PICK_HEIGHT)
    val full = (available - Spacing.lg - Spacing.sm).coerceAtLeast(small)
    Box(
        Modifier.padding(top = Spacing.lg, bottom = Spacing.sm).bleed(4.dp).fillMaxWidth().height(lerp(full, small, toPick))
            .clip(RoundedCornerShape(Corner.panel)).background(genrePaint(EventCategory.KIDS))
    ) {
        // Окремі шари: шпилька малюється щокадру, а мапа з шаром вулиць — лише коли міняється розмір.
        Spacer(Modifier.matchParentSize().graphicsLayer().drawBehind { cityMap() })
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 26.dp).onSizeChanged { textHeight = it.height }) {
            Text(stringResource(R.string.onboarding_city_title), style = heavy(50f, 45f, -1.25f), color = print, modifier = Modifier.semantics { heading() })
            val problem = step.problem.takeIf { pick && step.chosen == null }
            Text(
                stringResource(
                    when (problem) {
                        CityProblem.DENIED -> R.string.onboarding_city_denied
                        CityProblem.FAILED -> R.string.onboarding_city_failed
                        null -> R.string.onboarding_city_body
                    }
                ),
                style = heavy(19f, 24.7f), color = print,
                modifier = Modifier.padding(top = 14.dp, end = if (pick) 84.dp else 0.dp).semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        // Шпилька й квитки не залазять на текст: на низьких екранах і великому шрифті картка коротша за дошку.
        CityPin(step, { toPick }, { textHeight }, Modifier.matchParentSize())
        CityStamp(step.chosen?.name.orEmpty(), found, Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp))
        if (found) Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp).heightIn(min = 44.dp)
                .pressable { onIntent(OnboardingIntent.PickCityMode) }.padding(horizontal = Spacing.lg),
            contentAlignment = Alignment.Center
        ) { Text(stringResource(R.string.onboarding_city_other), style = heavy(18f).copy(textDecoration = TextDecoration.Underline), color = print) }
    }
    AnimatedVisibility(
        pick, enter = if (Poruch.reducedMotion) EnterTransition.None else fadeIn(tween(350, delayMillis = 150)), exit = ExitTransition.None
    ) { CityTiles(step, onIntent) }
}

/** Мапа з превʼю (viewBox 366×578): річка, вулиці, квартали; як `xMidYMax slice` — покриває картку й тримається низу. */
private fun DrawScope.cityMap() {
    val k = max(size.width / MAP_W, size.height / MAP_H)
    withTransform({ translate((size.width - MAP_W * k) / 2, size.height - MAP_H * k); scale(k, k, Offset.Zero) }) {
        drawPath(RIVER, Paper.print, alpha = 0.12f, style = Stroke(44f, cap = StrokeCap.Round))
        // Вулиці — одним шаром: перехрестя не світлішають від подвійної прозорості.
        drawIntoCanvas { it.saveLayer(Rect(-20f, 0f, MAP_W + 20f, MAP_H + 30f), Paint().apply { alpha = 0.22f }) }
        STREETS.forEach { (x1, y1, x2, y2, width) -> drawLine(Paper.face, Offset(x1, y1), Offset(x2, y2), width, StrokeCap.Round) }
        drawIntoCanvas { it.restore() }
        BLOCKS.forEach { (x, y, w, h) -> drawRoundRect(Paper.face, Offset(x, y), Size(w, h), CornerRadius(8f), alpha = 0.1f) }
    }
}

/** Шпилька, хвилі пошуку й квитки подій навколо неї: лише прикраса, малюється без перекомпозиції. */
@Composable
private fun CityPin(step: CityStep, toPick: () -> Float, textHeight: () -> Int, modifier: Modifier) {
    val reduced = Poruch.reducedMotion
    val phase = step.phase
    val found = phase == CityPhase.FOUND
    val landed = found || (phase == CityPhase.PICK && step.chosen != null)
    val lift by animateFloatAsState(if (found) 1f else 0f, live(tween(550, easing = Motion.ease)), label = "city-lift")
    val dot by animateColorAsState(step.chosen?.let { genrePaint(cityGenre(it.name)) } ?: Paper.face, live(tween(300)), label = "city-dot")
    // Шпилька падає, коли місто міняється; повернення на крок падіння не повторює.
    val land = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(step.chosen) }
    LaunchedEffect(step.chosen) {
        if (step.chosen == seen) return@LaunchedEffect
        seen = step.chosen
        if (step.chosen != null && !reduced) {
            land.snapTo(0f)
            land.animateTo(1f, tween(700, easing = LinearEasing))
        }
    }
    val bob = if (!reduced && !landed) rememberInfiniteTransition("city-bob")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(BOB_MS, easing = EaseInOut), RepeatMode.Reverse), "bob") else null
    val ripple = if (!reduced && phase == CityPhase.FINDING) rememberInfiniteTransition("city-ripple")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(RIPPLE_MS, easing = LinearEasing)), "ripple") else null
    val near = if (!reduced && phase == CityPhase.ASK) rememberInfiniteTransition("city-near")
        .animateFloat(0f, NEAR_LOOP_MS.toFloat(), infiniteRepeatable(tween(NEAR_LOOP_MS, easing = LinearEasing)), "near") else null
    val pops = NEAR.indices.map { i ->
        animateFloatAsState(
            if (found) 1f else 0f, if (found && !reduced) tween(500, delayMillis = 250 + i * 70, easing = Motion.springy) else snap(), label = "near-pop"
        )
    }
    Spacer(modifier.clearAndSetSemantics { }.graphicsLayer().drawBehind {
        val u = 1.dp.toPx()
        val k = max(size.width / MAP_W, size.height / MAP_H)
        val mapY = ASK_Y + (FOUND_Y - ASK_Y) * lift
        // Низ тексту (відступ колонки 26 dp): шпилька з підскоком на ~80 dp вище вістря, квитки вище за текст не малюємо.
        val clear = 26 * u + textHeight()
        val center = Offset(size.width / 2, max(size.height - (MAP_H - mapY) * k, clear + 84 * u))
        val corner = Offset(size.width - 50 * u, size.height - 92 * u)
        val at = lerp(center, corner, toPick())

        NEAR.forEachIndexed { i, (x, y, turn, genre) ->
            val (scale, alpha) = when (phase) {
                CityPhase.ASK -> near?.let { nearFrame((it.value - i * NEAR_STEP_MS).mod(NEAR_LOOP_MS.toFloat()) / NEAR_LOOP_MS) } ?: (1f to 1f)
                CityPhase.FOUND -> pops[i].value.let { (0.3f + 0.7f * it) to it.coerceIn(0f, 1f) }
                else -> return@forEachIndexed
            }
            if (at.y + (y - 17) * u < clear) return@forEachIndexed
            withTransform({ translate(at.x + x * u, at.y + y * u); rotate(turn, Offset.Zero); scale(scale * u, scale * u, Offset.Zero) }) {
                val corner6 = CornerRadius(6f)
                val topLeft = Offset(-20f, -13f)
                val ticket = Size(40f, 26f)
                drawRoundRect(Paper.drop, topLeft + Offset(0f, 4f), ticket, corner6, alpha = alpha)
                drawRoundRect(Paper.face, topLeft, ticket, corner6, alpha = alpha)
                clipRect(-20f, -13f, -20f + 40f * 0.68f, 13f) { drawRoundRect(genrePaint(genre), topLeft, ticket, corner6, alpha = alpha) }
            }
        }

        if (phase == CityPhase.FINDING) {
            val rings = ripple?.value?.let { listOf(it, (it + 0.5f) % 1f) } ?: listOf(null)
            rings.forEach { t ->
                val e = t?.let { Motion.ease.transform(it) }
                val s = e?.let { 0.3f + 2.3f * it } ?: 1f
                val ring = Size((60 - 3) * s * u, (28 - 3) * s * u)
                drawOval(
                    Paper.face, at - Offset(ring.width / 2, ring.height / 2), ring,
                    alpha = e?.let { 0.9f * (1f - it) } ?: 0.9f, style = Stroke(3 * s * u)
                )
            }
        }

        val b = bob?.value ?: 0f
        val shadow = Size(32 * u * (1f - 0.3f * b), 10 * u * (1f - 0.3f * b))
        drawOval(Paper.print, at - Offset(shadow.width / 2, shadow.height / 2), shadow, alpha = 0.3f * (1f - 0.6f * b))

        val (drop, squashX, squashY) = if (landed) landFrame(land.value) else Triple(-10f * b, 1f, 1f)
        withTransform({ translate(at.x, at.y + drop * u); scale(squashX * u, squashY * u, Offset.Zero); translate(-27f, -68f) }) {
            drawPath(PIN, Paper.print)
            drawCircle(dot, 9f, Offset(27f, 26f))
        }
    })
}

/** `@keyframes near`: 0–12 % вискакує, до 62 % тримається, до 74 % ховається. */
private fun nearFrame(p: Float): Pair<Float, Float> = when {
    p < 0.12f -> Motion.ease.transform(p / 0.12f).let { (0.3f + 0.7f * it) to it }
    p < 0.62f -> 1f to 1f
    p < 0.74f -> Motion.ease.transform((p - 0.62f) / 0.12f).let { (1f - 0.7f * it) to (1f - it) }
    else -> 0.3f to 0f
}

/** `@keyframes land`: падає з 70 dp і сплющується (1.08, .9) на 55 %, далі розпрямляється. */
private fun landFrame(t: Float): Triple<Float, Float, Float> =
    if (t < 0.55f) Motion.springy.transform(t / 0.55f).let { Triple(-70f * (1f - it), 1f + 0.08f * it, 1f - 0.1f * it) }
    else Motion.springy.transform((t - 0.55f) / 0.45f).let { Triple(0f, 1.08f - 0.08f * it, 0.9f + 0.1f * it) }

/** Квиток-штамп «Ваше місто» фарбою міста: падає з поворотом, коли місто знайдено. */
@Composable
private fun CityStamp(name: String, shown: Boolean, modifier: Modifier) {
    val t by animateFloatAsState(
        if (shown) 1f else 0f, live(if (shown) tween(600, delayMillis = 350, easing = Motion.springy) else tween(200)), label = "city-stamp"
    )
    if (!shown && t <= 0f) return
    val genre = cityGenre(name)
    val shape = TicketShape(70.dp, radius = Corner.lg, notch = 9.dp)
    Row(
        modifier.size(248.dp, 96.dp).graphicsLayer {
            translationY = (1f - t) * 40.dp.toPx()
            rotationZ = -10f + 7f * t
            scaleX = 0.8f + 0.2f * t; scaleY = scaleX
            alpha = t.coerceIn(0f, 1f)
        }.paperDrop(shape, 8.dp).clip(shape).background(Paper.face)
    ) {
        Column(
            Modifier.weight(1f).fillMaxHeight().padding(horizontal = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically)
        ) {
            Text(stringResource(R.string.onboarding_city_yours).uppercase(), style = heavy(12f, 12f, 0.96f), color = Paper.printSoft, maxLines = 1)
            Text(name, style = heavy(38f, 34.2f, -0.76f), color = Paper.print, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.width(70.dp).fillMaxHeight().background(genrePaint(genre)).perforation(Paper.face, 0.dp, across = true),
            contentAlignment = Alignment.Center
        ) { Icon(PoruchIcons.pin, null, Modifier.size(30.dp), tint = genrePrint(genre)) }
    }
}

/** Плитки міст з афішею і «Інше місто» з пошуком; обране пошуком місто стає написом на плитці. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CityTiles(step: CityStep, onIntent: (OnboardingIntent) -> Unit) {
    val chosen = step.chosen?.name
    val other = chosen?.takeIf { name -> HomeLocation.covered.none { it.city == name } }
    Column(Modifier.padding(top = 6.dp, bottom = Spacing.lg)) {
        Grid(HomeLocation.covered + null) { place, modifier ->
            if (place != null) GenreTile(cityGenre(place.city), place.city, chosen == place.city, modifier, PoruchIcons.pin, Role.RadioButton) {
                onIntent(OnboardingIntent.PickCity(CityResult(place.city, place.latitude, place.longitude), searched = false))
            } else GenreTile(
                EventCategory.OUTDOORS, other ?: stringResource(R.string.onboarding_city_other), other != null, modifier, PoruchIcons.search, Role.RadioButton
            ) { onIntent(OnboardingIntent.ToggleCitySearch) }
        }
        if (step.searchOpen) {
            PoruchSearchField(
                step.query, { onIntent(OnboardingIntent.SearchCity(it)) }, stringResource(R.string.onboarding_city_search),
                Modifier.fillMaxWidth().padding(top = 12.dp), autoFocus = true
            )
            // Підказки приходять під клавіатуру: підтягуємо їх у видиму частину.
            val suggestions = remember { BringIntoViewRequester() }
            LaunchedEffect(step.suggestions) { if (step.suggestions.isNotEmpty()) suggestions.bringIntoView() }
            FlowRow(
                Modifier.padding(top = 10.dp).bringIntoViewRequester(suggestions), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                step.suggestions.forEach { city ->
                    FollowChip(city.name, on = false, enabled = true, Poruch.colors.ink, Poruch.colors.canvas) {
                        onIntent(OnboardingIntent.PickCity(city, searched = true))
                    }
                }
            }
        }
    }
}

private const val MAP_W = 366f
private const val MAP_H = 578f
/** Вістря шпильки на мапі превʼю: питання й пошук — нижче, знайдене місто — вище. */
private const val ASK_Y = 372f
private const val FOUND_Y = 318f
private const val BOB_MS = 900
private const val RIPPLE_MS = 1300
private const val NEAR_LOOP_MS = 4200
private const val NEAR_STEP_MS = 840

private val RIVER by lazy { PathParser().parsePathString("M-30 452C40 410 96 500 176 470S300 392 400 420").toPath() }
private val PIN by lazy { PathParser().parsePathString("M27 66C27 66 4 43 4 26a23 23 0 0 1 46 0c0 17-23 40-23 40z").toPath() }

/** x1, y1, x2, y2, товщина. */
private val STREETS = listOf(
    floatArrayOf(-10f, 262f, 380f, 318f, 9f), floatArrayOf(52f, 150f, 132f, 600f, 7f), floatArrayOf(262f, 120f, 308f, 600f, 9f),
    floatArrayOf(-10f, 540f, 380f, 496f, 7f), floatArrayOf(170f, 210f, 380f, 238f, 5f), floatArrayOf(-10f, 356f, 200f, 386f, 5f),
    floatArrayOf(196f, 300f, 214f, 600f, 5f)
)
private val BLOCKS = listOf(
    floatArrayOf(150f, 318f, 42f, 40f), floatArrayOf(72f, 282f, 40f, 52f), floatArrayOf(226f, 330f, 58f, 36f),
    floatArrayOf(304f, 250f, 44f, 56f), floatArrayOf(16f, 380f, 52f, 40f)
)

private data class Near(val x: Float, val y: Float, val turn: Float, val genre: EventCategory)

/** Події, що спалахують навколо шпильки: зсув від вістря в dp, нахил, жанр. */
private val NEAR = listOf(
    Near(-118f, -46f, -12f, EventCategory.MUSIC), Near(104f, -88f, 10f, EventCategory.COMEDY), Near(-96f, 58f, 8f, EventCategory.ART),
    Near(112f, 30f, -8f, EventCategory.GAMES), Near(-6f, -142f, 4f, EventCategory.SOCIAL)
)

private fun cityPreview(city: CityStep) = OnboardingState(step = OnboardingStep.CITY, purpose = Purpose.FIND, askPush = true, city = city)

@Preview(heightDp = 844, widthDp = 390)
@Composable
private fun CityAskPreview() = PoruchTheme(dark = true) { OnboardingScreen(cityPreview(CityStep()), {}) }

@Preview(heightDp = 844, widthDp = 390)
@Composable
private fun CityFindingPreview() = PoruchTheme(dark = true) { OnboardingScreen(cityPreview(CityStep(phase = CityPhase.FINDING)), {}) }

@Preview(heightDp = 844, widthDp = 390)
@Composable
private fun CityFoundPreview() = PoruchTheme(dark = true) {
    OnboardingScreen(cityPreview(CityStep(CityPhase.FOUND, chosen = CityResult("Одеса", 46.4825, 30.7233), choice = CityChoice.LOCATED)), {})
}

@Preview(heightDp = 844, widthDp = 390)
@Composable
private fun CityPickPreview() = PoruchTheme(dark = false) {
    OnboardingScreen(
        cityPreview(
            CityStep(
                CityPhase.PICK, CityProblem.DENIED, searchOpen = true, query = "Ужг",
                suggestions = listOf(CityResult("Ужгород", 48.6208, 22.2879), CityResult("Ужгородський район", 48.6, 22.3))
            )
        ), {}
    )
}
