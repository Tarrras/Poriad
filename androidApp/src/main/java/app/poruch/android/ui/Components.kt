package app.poruch.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.platform.toast
import app.poruch.domain.DescriptionLinks
import app.poruch.domain.EventCategory

/** У темряві — трохи світліша за полотно, з волосиною по краю. */
@Composable
fun Modifier.cardSurface(shape: Shape = Radius.lg, elevation: Dp = Elevation.card): Modifier {
    val colors = Poruch.colors
    val lifted = if (elevation > 0.dp) this
        .shadow(
            elevation,
            shape,
            clip = false,
            ambientColor = colors.shadowAmbient,
            spotColor = colors.shadowSpot
        )
    else this
    val fill =
        if (colors.dark && elevation >= Elevation.raised) colors.surfaceRaised else colors.surface
    val edged = if (colors.dark) lifted
        .background(fill, shape)
        .border(1.dp, colors.hairline, shape) else lifted.background(fill, shape)
    return edged.clip(shape)
}

/** Одне на всі обкладинки, щоб афіша не мінялась тоном між екранами. Від теми не залежить. */
val PhotoScrim: Brush = Brush.verticalGradient(
    0.3f to Color.Transparent,
    0.7f to Color.Black.copy(alpha = 0.55f),
    1f to Color.Black.copy(alpha = 0.85f)
)

private val ScrimInk = Color(0xFF1D1D1F)
private val ScrimSurface = Color.White.copy(alpha = 0.92f)

/** Фото довільне, тож кнопка на власному світлому скримі. */
@Composable
fun ScrimButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .size(40.dp)
            .background(ScrimSurface, CircleShape)
            .border(1.dp, Color.Black.copy(alpha = 0.06f), CircleShape)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, description, Modifier.size(18.dp), tint = ScrimInk) }
}

/** Натискні поверхні беруть це замість голого `clickable`. «Зменшити рух» лишає ripple і прибирає просідання. */
@Composable
fun Modifier.pressable(
    enabled: Boolean = true,
    pressedScale: Float = 0.98f,
    role: Role? = Role.Button,
    /** Форма, якою обрізано відгук: у квитка ripple не залазить у вирізи й кути. */
    shape: Shape? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val reducedMotion = Poruch.reducedMotion
    // Натиск не читається в композиції: масштаб іде з потоку взаємодій просто в шар малювання, і картка не перескладається.
    val scale = remember { Animatable(1f) }
    LaunchedEffect(interaction, reducedMotion, pressedScale) {
        var presses = 0
        interaction.interactions.collect { event ->
            when (event) {
                is PressInteraction.Press -> presses++
                is PressInteraction.Release, is PressInteraction.Cancel -> presses--
                else -> return@collect
            }
            val target = if (presses > 0 && !reducedMotion) pressedScale else 1f
            launch {
                scale.animateTo(
                    target,
                    spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }
    }
    return this
        .graphicsLayer {
            scaleX = scale.value; scaleY = scale.value
            if (shape != null) { this.shape = shape; clip = true }
        }
        .combinedClickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            enabled = enabled,
            role = role,
            onLongClick = onLongClick,
            onClick = onClick
        )
}

/** Під плаваючим таббаром (кнопка 56 dp і його відступ) і системною смугою навігації. */
fun Modifier.tabBarClearance(): Modifier = navigationBarsPadding().padding(bottom = TabBarClearance)

/** Те саме число для `contentPadding` лінивих списків: смугу навігації вони додають самі. */
val TabBarClearance = 56.dp + Spacing.md + Spacing.lg

@Composable
fun tabBarClearancePadding(top: Dp = 0.dp): PaddingValues =
    PaddingValues(
        top = top,
        // Широке вікно: таббар — рейка зліва, знизу під нього місця не треба.
        bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
            if (LocalWideLayout.current) Spacing.lg else 56.dp + Spacing.md + Spacing.lg
    )

/** Ставити останньою в `Box`: прокручений вміст не лягає під годинник. */
@Composable
fun StatusBarBand() =
    Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Poruch.colors.canvas.copy(alpha = 0.94f)))

@Composable
fun HairLine(modifier: Modifier = Modifier) =
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Poruch.colors.hairline)
    )

@Composable
fun CategoryDot(category: EventCategory, size: Dp = 8.dp) =
    Box(
        Modifier
            .size(size)
            .background(categoryInk(category), CircleShape)
    )

@Composable
fun Modifier.decorative(): Modifier = this.clearAndSetSemantics { }

/** Опис події: веб-адреси й `@нік` (Instagram) клікабельні, правило — `DescriptionLinks`. */
@Composable
fun DescriptionText(text: String, style: TextStyle, color: Color) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val linkStyle = TextLinkStyles(SpanStyle(color = Poruch.colors.brand, textDecoration = TextDecoration.Underline))
    val linked = remember(text, linkStyle) {
        buildAnnotatedString {
            DescriptionLinks.parts(text).forEach { part ->
                val url = part.url
                if (url == null) append(part.text)
                else withLink(LinkAnnotation.Url(url, linkStyle) {
                    // Без браузера openUri кидає виняток: підказка замість падіння.
                    try { uriHandler.openUri(url) } catch (_: IllegalArgumentException) { context.toast(R.string.link_unavailable) }
                }) { append(part.text) }
            }
        }
    }
    Text(linked, style = style, color = color)
}
