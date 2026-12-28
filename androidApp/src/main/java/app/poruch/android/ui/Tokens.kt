package app.poruch.android.ui

import app.poruch.android.R
import app.poruch.domain.Event
import app.poruch.domain.EventCategory
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.pow

/** Токени дизайну. Джерело правди — docs/design-system.md; екрани беруть кольори, відступи й радіуси звідси. */
@Immutable
data class PoruchColors(
    val brand: Color,
    val brandPressed: Color,
    val brandContainer: Color,
    val onBrandContainer: Color,
    val accent: Color,
    /** `accent` як колір дрібного тексту на білому: сам `accent` там дає 3,75:1, цей — 5,1:1. Заливкам і крапкам лишається `accent`. */
    val accentText: Color,
    val accentContainer: Color,
    val onAccentContainer: Color,
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val ink: Color,
    val inkSecondary: Color,
    val inkTertiary: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val surfaceMuted: Color,
    val canvas: Color,
    val canvasTint: Color,
    val heroTop: Color,
    val heroBottom: Color,
    val shadowAmbient: Color,
    val shadowSpot: Color,
    val hairline: Color,
    /** Корінець скасованої події — погашений сірий: білий друк на ньому тримає ≥ 5:1, а подія не блідне прозорістю. */
    val voidStub: Color,
    /** Терміновість живого «Корінця» на полотні (docs/design-live.md); на папері квитка — [Paper.hot]. */
    val hot: Color,
    val onBrand: Color,
    /** Таббар-квиток: панель темна в обох темах (удень #1B1712, уночі #2A251F). */
    val tabBar: Color,
    /** Невибрані іконка й підпис таббара: папір з непрозорістю 64 % удень і 62 % уночі. */
    val tabOff: Color,
    /** Лічильник і крапка на таббарі: однакові в обох темах, бо панель завжди темна. */
    val tabBadge: Color,
    /** Одна тінь під таббаром: чорний 34 %. */
    val tabShadow: Color,
    val dark: Boolean
)

val LightPoruchColors = PoruchColors(
    brand = Color(0xFF1B1712),
    brandPressed = Color(0xFF35302A),
    brandContainer = Color(0xFFE8E1D4),
    onBrandContainer = Color(0xFF1B1712),
    accent = Color(0xFFE0582F),
    accentText = Color(0xFFB93F1C),
    accentContainer = Color(0xFFFDE7DF),
    onAccentContainer = Color(0xFF7A2E14),
    success = Color(0xFF2C794C),
    successContainer = Color(0xFFDFF3E6),
    onSuccessContainer = Color(0xFF1B4C2F),
    danger = Color(0xFFC0392B),
    dangerContainer = Color(0xFFFBE3E0),
    ink = Color(0xFF1B1712),
    inkSecondary = Color(0xFF625B50),
    inkTertiary = Color(0xFF6B6458),
    surface = Color(0xFFFFFDF8),
    surfaceRaised = Color(0xFFFFFDF8),
    surfaceMuted = Color(0xFFEEE8DC),
    canvas = Color(0xFFF3EEE4),
    canvasTint = Color(0xFFE9E3D6),
    heroTop = Color(0xFFF3EEE4),
    heroBottom = Color(0xFFF3EEE4),
    shadowAmbient = Color(0x0F000000),
    shadowSpot = Color(0x1A000000),
    hairline = Color(0xFFE2DACB),
    voidStub = Color(0xFF625B50),
    hot = Color(0xFFD41E6B),
    onBrand = Color(0xFFFFFFFF),
    tabBar = Color(0xFF1B1712),
    tabOff = Color(0xA3FFF8EE),
    tabBadge = Color(0xFFFF8A5B),
    tabShadow = Color(0x57000000),
    dark = false
)

val DarkPoruchColors = PoruchColors(
    brand = Color(0xFFF6F0E4),
    brandPressed = Color(0xFFDAD3C6),
    brandContainer = Color(0xFF302B24),
    onBrandContainer = Color(0xFFF6F0E4),
    accent = Color(0xFFFF8A5B),
    accentText = Color(0xFFFF8A5B),
    accentContainer = Color(0xFF3F2419),
    onAccentContainer = Color(0xFFFFD9C8),
    success = Color(0xFF5DC389),
    successContainer = Color(0xFF16311F),
    onSuccessContainer = Color(0xFFBFEBD0),
    danger = Color(0xFFFF6B5B),
    dangerContainer = Color(0xFF3C1A16),
    ink = Color(0xFFF6F0E4),
    inkSecondary = Color(0xFFAEA698),
    inkTertiary = Color(0xFF9E9688),
    surface = Color(0xFF221E19),
    surfaceRaised = Color(0xFF2C2721),
    surfaceMuted = Color(0xFF302B24),
    canvas = Color(0xFF14110D),
    canvasTint = Color(0xFF1B1712),
    heroTop = Color(0xFF14110D),
    heroBottom = Color(0xFF14110D),
    shadowAmbient = Color(0x4D000000),
    shadowSpot = Color(0x66000000),
    hairline = Color(0xFF363029),
    voidStub = Color(0xFF4F4A42),
    hot = Color(0xFFFF5C9F),
    onBrand = Color(0xFF1B1712),
    tabBar = Color(0xFF2A251F),
    tabOff = Color(0x9EF6F0E4),
    tabBadge = Color(0xFFFF8A5B),
    tabShadow = Color(0x57000000),
    dark = true
)

/** [hue] — гліфи й текст, [wash] — пастель плиток, [partner] — другий відтінок градієнта обкладинки. */
private class CategoryPalette(val hue: Color, val wash: Color, val partner: Color)

private fun palette(category: EventCategory) = when (category) {
    EventCategory.MUSIC -> CategoryPalette(Color(0xFF6D4AC9), Color(0xFFEBE4FB), Color(0xFFC43B6B))
    EventCategory.SPORT -> CategoryPalette(Color(0xFF0F7F73), Color(0xFFDDF0EC), Color(0xFF2F63C4))
    EventCategory.ART -> CategoryPalette(Color(0xFFC43B6B), Color(0xFFFBE1EA), Color(0xFF6D4AC9))
    EventCategory.FOOD -> CategoryPalette(Color(0xFFC96A1E), Color(0xFFFBEBD9), Color(0xFFC43B6B))
    EventCategory.GAMES -> CategoryPalette(Color(0xFF2F63C4), Color(0xFFE1EAFB), Color(0xFF0F7F73))
    EventCategory.OUTDOORS -> CategoryPalette(Color(0xFF3E7D3A), Color(0xFFE4F1E2), Color(0xFF0F7F73))
    EventCategory.SOCIAL -> CategoryPalette(Color(0xFFB8562F), Color(0xFFFAE5DA), Color(0xFFC96A1E))
    EventCategory.COMEDY -> CategoryPalette(Color(0xFFA07813), Color(0xFFF7ECD2), Color(0xFFC43B6B))
    EventCategory.KIDS -> CategoryPalette(Color(0xFF1F8A8A), Color(0xFFD9EFEF), Color(0xFF2F63C4))
    EventCategory.TOURS -> CategoryPalette(Color(0xFF5F7F1F), Color(0xFFECF0E4), Color(0xFF3E7D3A))
    EventCategory.CONFERENCE -> CategoryPalette(Color(0xFF933FA8), Color(0xFFF2E8F5), Color(0xFF6D4AC9))
    EventCategory.CINEMA -> CategoryPalette(Color(0xFFA6308A), Color(0xFFF6E5F1), Color(0xFF2F63C4))
    EventCategory.UNKNOWN -> CategoryPalette(Color(0xFF6B675E), Color(0xFFEDEBE4), Color(0xFF6B675E))
}

fun categoryColor(category: EventCategory): Color = palette(category).hue

/**
 * Фарба жанру живого «Корінця» (docs/design-live.md) і друк на ній: білий на жовтій чи зеленій фарбі не тримає 4,5:1, тож у
 * кожної своя пара. Однакові вдень і вночі. Кіно й «інше» — рішення 5 плану.
 */
private fun paint(category: EventCategory): Pair<Long, Long> = when (category) {
    EventCategory.ART -> 0xFFE5487E to PRINT_DARK
    EventCategory.MUSIC -> 0xFF7656E0 to PRINT_LIGHT
    EventCategory.COMEDY -> 0xFFF2C23A to PRINT_DARK
    EventCategory.KIDS -> 0xFF2BAFA3 to PRINT_DARK
    EventCategory.SOCIAL -> 0xFFEE7440 to PRINT_DARK
    EventCategory.GAMES -> 0xFF3A60D6 to PRINT_LIGHT
    EventCategory.FOOD -> 0xFFF0953A to PRINT_DARK
    EventCategory.OUTDOORS -> 0xFF4FA85A to PRINT_DARK
    EventCategory.SPORT -> 0xFF2BAA8E to PRINT_DARK
    EventCategory.TOURS -> 0xFF9DBB3A to PRINT_DARK
    EventCategory.CONFERENCE -> 0xFFA55AD6 to PRINT_DARK
    EventCategory.CINEMA -> 0xFF36A9E1 to PRINT_DARK
    EventCategory.UNKNOWN -> 0xFFB8AE9C to PRINT_DARK
}

private const val PRINT_DARK = 0xFF140F1F
private const val PRINT_LIGHT = 0xFFFFF8EE

fun genrePaint(category: EventCategory): Color = Color(paint(category).first)

/** Друк на [genrePaint]. */
fun genrePrint(category: EventCategory): Color = Color(paint(category).second)

/** Корінці квитків — фарба жанру (рішення 2 плану); друк на них — [genrePrint]. */
fun categoryStub(category: EventCategory): Color = genrePaint(category)

/** Папір квитка живого «Корінця»: кремове обличчя й чорнильний друк, однакові в обох темах. */
object Paper {
    val face = Color(0xFFFFF8EE)
    val print = Color(PRINT_DARK)
    val printSoft = Color(0xFF5A5248)
    /** Малярний скотч на оголошенні «Від людей»: напівпрозорий крафт. */
    val tape = Color(0xD1DED0B4)
    /** Остання година відліку й «почалось» на папері (рішення 4 плану). */
    val hot = Color(0xFFD41E6B)
    /** Черга за рискою. */
    val queue = Color(0xFFF2C23A)
    /** Штамп «Ви йдете» і «Ви йдете» на кнопці. */
    val going = Color(0xFF2C794C)
    /** Олівець на пропуску. */
    val pencil = Color(0xFFEFE6D6)
    /** Порожнє місце під штамп: пунктир і напис. */
    val blankLine = Color(0xFFCFC4B1)
    val blankInk = Color(0xFFA89D8B)
    /** Тихий друк: «ще ні», хвіст лічильника. */
    val faint = Color(0xFF8A8070)
    /** Примітка на папері: місце, дата, підпис. */
    val note = Color(0xFF4A4339)
    /** Пласка тінь під квитком замість розмиття. */
    val drop = Color(0x2E000000)
    /** Скасування й відмова на папері: штамп «Скасовано». */
    val danger = Color(0xFFC0392B)
    /** Рядки-заглушки тексту на віялах онбордингу. */
    val line = Color(0xFFE6DDCB)
    /** Крапки відриву друком по паперу. */
    val perforation = Color(0x47140F1F)
    /** Блідий друк: заголовок квитка, поки поле під ним порожнє. */
    val pale = Color(0xFFB5AA97)
    /** Увімкнений перемикач на папері: зелений «Природи». */
    val switchOn = Color(0xFF4FA85A)
}

/** Чорнила штампів пропуску, по черзі. */
object Stamp {
    val inks = listOf(Paper.print, Color(0xFFB3261E), Color(0xFF2747B0), Color(0xFF1F6B45))
}

/** Обʼєм мапи в нахилі (превʼю Map): дахи будинків удень і вночі, прозорість світла жанру й стовпів. */
object MapPaint {
    val roofDay = Color(0xFFFFFDF8)
    val roofNight = Color(0xFF3A332B)
    const val glowDay = 0.45f
    const val glowNight = 0.7f
    const val beam = 0.5f
    /** Кільце місця, dp від центра до зовнішнього краю: усе місто, рівень вулиці, обвід і збільшення відкритого. */
    const val ringFar = 4f
    const val ringNear = 9f
    const val ringStroke = 2f
    const val ringOpen = 1.6f
}

/** Тони панелей (docs/design-live.md): кольорові однакові вдень і вночі, глибокий уночі світліший за полотно. */
enum class PanelTone { Deep, Orange, Blue, Yellow, Violet }

@Immutable
data class PanelColors(val fill: Color, val text: Color, val accent: Color, val line: Color)

@Composable
@ReadOnlyComposable
fun panelColors(tone: PanelTone): PanelColors {
    val ink = Paper.print
    val cream = Paper.face
    return when (tone) {
        PanelTone.Deep -> PanelColors(
            if (Poruch.colors.dark) Color(0xFF221E19) else Color(0xFF14110D), Color(0xFFF6F0E4), Color(0xFFF2C23A),
            Color(0xFFF6F0E4).copy(alpha = 0.22f)
        )
        PanelTone.Orange -> PanelColors(Color(0xFFEE7440), ink, cream, ink.copy(alpha = 0.28f))
        PanelTone.Blue -> PanelColors(Color(0xFF3A60D6), cream, Color(0xFFC9E25A), cream.copy(alpha = 0.36f))
        PanelTone.Yellow -> PanelColors(Color(0xFFF2C23A), ink, cream, ink.copy(alpha = 0.28f))
        PanelTone.Violet -> PanelColors(Color(0xFF6A4FD8), cream, Color(0xFFE5487E), cream.copy(alpha = 0.36f))
    }
}

/** Для тексту й гліфів; `categoryColor` — сирий відтінок для пінів і заливок. Уночі освітлюється до контрасту 4,5:1. */
@Composable
fun categoryInk(category: EventCategory): Color =
    // Удень — на 20 % темніший: з ним найслабша (їжа) тримає 4,51:1 на тихій поверхні.
    if (Poruch.colors.dark) lerp(categoryColor(category), Color.White, 0.45f)
    else palette(category).hue.let { Color(it.red * 0.80f, it.green * 0.80f, it.blue * 0.80f) }

@Composable
fun ticketStub(event: Event): Color = if (event.isCalledOff) Poruch.colors.voidStub else categoryStub(event.category)

/** Друк на [ticketStub]. */
fun ticketPrint(event: Event): Color = if (event.isCalledOff) Color.White else genrePrint(event.category)

/** Папір картки події: вночі тепліший і темніший за [Paper.face], бо велике кремове поле ріже очі. */
@Composable
fun cardPaper(): Color = if (Poruch.colors.dark) Color(0xFFEFE6D6) else Paper.face

/** Фарба жанру на картці події — відтінок [base], а не заливка; суцільна лишається на дрібній мітці жанру. */
fun softPaint(paint: Color, base: Color, amount: Float = 0.26f): Color = lerp(base, paint, amount)

@Composable
fun categoryGradient(category: EventCategory): Brush {
    val p = palette(category)
    return if (Poruch.colors.dark) Brush.linearGradient(
        listOf(p.hue.copy(alpha = 0.30f), p.partner.copy(alpha = 0.14f))
    ) else Brush.linearGradient(
        listOf(lerp(p.wash, Color.White, 0.55f), p.wash, lerp(p.wash, p.partner, 0.22f))
    )
}

fun categoryHeroGradient(category: EventCategory): Brush {
    val p = palette(category)
    return Brush.linearGradient(listOf(p.hue, p.partner))
}

/** [Brush], а не колір: місця виклику передають його в `background(brush)`. */
@Composable
fun brandGradient(): Brush = SolidColor(Poruch.colors.brand)

object Spacing {
    val xs = 4.dp;
    val sm = 8.dp;
    val md = 12.dp;
    val lg = 16.dp
    val xl = 20.dp;
    val xxl = 24.dp;
    val section = 32.dp;
    val page = 16.dp
}

object Corner {
    val xs = 10.dp
    val sm = 12.dp
    val md = 14.dp
    val lg = 18.dp
    val xl = 22.dp
    /** Квиток живого «Корінця» і корінець-панель. */
    val ticket = 16.dp
    /** Великий квиток на всю ширину чи на пів екрана: віяла, гаманець, чернетка, пропуск. */
    val ticketLarge = 20.dp
    /** Тонова панель (план: радіус 28). */
    val panel = 28.dp
}

object Radius {
    val xs = RoundedCornerShape(Corner.xs)
    val sm = RoundedCornerShape(Corner.sm)
    val md = RoundedCornerShape(Corner.md)
    val lg = RoundedCornerShape(Corner.lg)
    val xl = RoundedCornerShape(Corner.xl)
    /** Як шторка мапи на iOS. */
    val sheet: Shape = RoundedCornerShape(topStart = Corner.xl, topEnd = Corner.xl)
    val pill: Shape = CircleShape
}

object Elevation {
    val flat = 0.dp;
    val card = 0.dp;
    val raised = 8.dp;
    val overlay = 24.dp
}

private val PoruchTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.8).sp
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp
    ),
    titleLarge = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    ),
    titleSmall = TextStyle(
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    ),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    // 15/20, як у DESIGN.md і на iOS.
    labelMedium = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.0.sp
    )
)

/**
 * Sofia Sans Condensed (SIL OFL, статичні накреслення в `res/font/`): назви подій, заголовки, час на корінці й штамп. Решта —
 * системний шрифт. Цифри корінця — Extra Condensed, табличні.
 */
private val SofiaCondensed = FontFamily(
    Font(R.font.sofia_sans_condensed_bold, FontWeight.Bold),
    Font(R.font.sofia_sans_condensed_extrabold, FontWeight.ExtraBold)
)
private val SofiaExtraCondensed = FontFamily(Font(R.font.sofia_sans_extra_condensed_extrabold, FontWeight.ExtraBold))

private fun condensed(size: TextUnit, lineHeight: TextUnit, tracking: TextUnit = 0.sp, heavy: Boolean = false) = TextStyle(
    fontFamily = SofiaCondensed, fontWeight = if (heavy) FontWeight.ExtraBold else FontWeight.Bold,
    fontSize = size, lineHeight = lineHeight, letterSpacing = tracking
)

private fun numeral(size: TextUnit, lineHeight: TextUnit) = TextStyle(
    fontFamily = SofiaExtraCondensed, fontWeight = FontWeight.ExtraBold, fontSize = size, lineHeight = lineHeight,
    fontFeatureSettings = "tnum"
)

object PoruchType {
    val brandDisplay = condensed(38.sp, 42.sp, (-0.5).sp, heavy = true)
    val brandTitle1 = condensed(30.sp, 33.sp, (-0.2).sp)
    val brandTitle2 = condensed(24.sp, 28.sp, (-0.1).sp)
    val brandTitle3 = condensed(20.sp, 23.sp)
    /** Заголовок розділу живого «Корінця»: Condensed 800, 26. */
    val section = condensed(26.sp, 28.sp, heavy = true)
    val numeral = numeral(34.sp, 36.sp)
    val numeralSmall = numeral(24.sp, 26.sp)
    val stamp = condensed(13.sp, 15.sp, 0.8.sp, heavy = true)
    /** Підпис вкладки таббара: 11, найжирніший, великими літерами (рядок робить uppercase сам), трекінг 0,06 em. */
    val tab = condensed(11.sp, 11.sp, 0.06.em, heavy = true)

    val descriptor = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    /** Примітка під полем і на папері: 14/18. */
    val note = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    val lead = TextStyle(fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.Normal)

    // Ролі з docs/design-system.md — ті самі стилі, що й шкала Material вище, як `PoruchFont` на iOS.
    val title1 get() = PoruchTypography.headlineMedium
    val title2 get() = PoruchTypography.titleLarge
    val title3 get() = PoruchTypography.titleMedium
    val cardName get() = PoruchTypography.titleSmall
    val body get() = PoruchTypography.bodyLarge
    val subhead get() = PoruchTypography.bodyMedium
    val caption get() = PoruchTypography.bodySmall
    val label get() = PoruchTypography.labelMedium
    val button get() = PoruchTypography.labelLarge
    val overline get() = PoruchTypography.labelSmall
}

val LocalPoruchColors = staticCompositionLocalOf { LightPoruchColors }
val LocalReducedMotion = staticCompositionLocalOf { false }

/** Один швидкий крок і одна пружина на весь застосунок (DS: ≤220 мс). При «зменшити рух» крок миттєвий. */
object Motion {
    const val QUICK_MS = 200
    fun <T> quick(reducedMotion: Boolean): FiniteAnimationSpec<T> = if (reducedMotion) snap() else tween(QUICK_MS)
    fun <T> spring(): SpringSpec<T> = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)

    // Криві живого «Корінця» з сайту (docs/design-live.md «Рух»).
    /** `cubic-bezier(.2,.8,.2,1)`. */
    val ease = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    /** `cubic-bezier(.3,1.4,.5,1)`: пружина з перельотом. */
    val springy = CubicBezierEasing(0.3f, 1.4f, 0.5f, 1f)
    /** `cubic-bezier(.32,.72,0,1)`: сторінки світів головної їдуть за смугою. */
    val nav = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
    /** Число рахується: `1 − 2^(−10t)`. */
    val expoOut = Easing { if (it >= 1f) 1f else 1f - 2f.pow(-10f * it) }
    const val ROLL_MS = 900
    /** Поява сцени: стільки її має бути видно. */
    const val SCENE_VISIBLE = 0.35f
}

object Poruch {
    val colors: PoruchColors
        @Composable @ReadOnlyComposable get() = LocalPoruchColors.current

    val reducedMotion: Boolean
        @Composable @ReadOnlyComposable get() = LocalReducedMotion.current
}

@Composable
fun PoruchTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val palette = if (dark) DarkPoruchColors else LightPoruchColors
    // «Вимкнути анімації» в налаштуваннях доступності обнуляє масштаб аніматора.
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) == 0f
    }
    val scheme = if (dark) darkColorScheme(
        primary = palette.brand,
        onPrimary = palette.onBrand,
        primaryContainer = palette.brandContainer,
        onPrimaryContainer = palette.onBrandContainer,
        secondaryContainer = palette.brandContainer,
        onSecondaryContainer = palette.onBrandContainer,
        background = palette.canvas,
        onBackground = palette.ink,
        surface = palette.surface,
        onSurface = palette.ink,
        surfaceVariant = palette.surfaceMuted,
        onSurfaceVariant = palette.inkSecondary,
        outline = palette.hairline,
        outlineVariant = palette.hairline,
        error = palette.danger,
        errorContainer = palette.dangerContainer
    ) else lightColorScheme(
        primary = palette.brand,
        onPrimary = palette.onBrand,
        primaryContainer = palette.brandContainer,
        onPrimaryContainer = palette.onBrandContainer,
        secondaryContainer = palette.brandContainer,
        onSecondaryContainer = palette.onBrandContainer,
        background = palette.canvas,
        onBackground = palette.ink,
        surface = palette.surface,
        onSurface = palette.ink,
        surfaceVariant = palette.surfaceMuted,
        onSurfaceVariant = palette.inkSecondary,
        outline = palette.hairline,
        outlineVariant = palette.hairline,
        error = palette.danger,
        errorContainer = palette.dangerContainer
    )
    CompositionLocalProvider(
        LocalPoruchColors provides palette,
        LocalReducedMotion provides reducedMotion
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = PoruchTypography,
            shapes = Shapes(
                extraSmall = Radius.xs,
                small = Radius.sm,
                medium = Radius.md,
                large = Radius.lg,
                extraLarge = Radius.xl
            ),
            content = content
        )
    }
}
