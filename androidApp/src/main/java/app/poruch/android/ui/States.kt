package app.poruch.android.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import app.poruch.domain.EventCategory
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import androidx.annotation.RawRes
import androidx.compose.ui.graphics.toArgb
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition

/** Вміст має вміти прокручуватись, інакше жест нікуди не дійде. [underStatusBar] — індикатор відступає від смуги статусу. */
@Composable
fun PullToRefresh(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    underStatusBar: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = Poruch.colors
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = refreshing, onRefresh = onRefresh, modifier = modifier, state = state,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = state, isRefreshing = refreshing,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .then(if (underStatusBar) Modifier.statusBarsPadding() else Modifier),
                containerColor = colors.surface, color = colors.ink
            )
        },
        content = content
    )
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    style: TextStyle = PoruchType.section
) {
    val colors = Poruch.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = style,
            color = colors.ink,
            // Заголовок і для TalkBack: перехід заголовками, як `.isHeader` на iOS.
            modifier = Modifier.weight(1f).semantics { heading() }
        )
        if (actionLabel != null && onAction != null) Text(
            actionLabel, style = MaterialTheme.typography.labelMedium, color = colors.ink,
            // «Усі 6», «Додати» — ключові переходи: ціль 48 dp, текст по центру, як у GhostButton.
            modifier = Modifier
                .clip(Radius.pill)
                .clickable(onClick = onAction)
                .heightIn(min = 48.dp)
                .padding(horizontal = Spacing.sm)
                .wrapContentHeight(Alignment.CenterVertically)
        )
    }
}

@Composable
fun PageHeader(
    title: String,
    modifier: Modifier = Modifier,
    back: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    val colors = Poruch.colors
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.page, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        if (back != null) Box(
            Modifier
                .minimumInteractiveComponentSize()
                .size(40.dp)
                .cardSurface(CircleShape, Elevation.card)
                .pressable(onClick = back),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                PoruchIcons.arrowLeft,
                stringResource(R.string.back),
                Modifier.size(18.dp),
                tint = colors.ink
            )
        }
        Text(
            title,
            style = PoruchType.brandTitle1,
            color = colors.ink,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

/**
 * Темний варіант лежить у raw-night. Малюнки — tools/generate_lottie.py. `loop = false` — раз і стоїть на останньому кадрі;
 * `still` — стоп-кадр `stillAt` для «меншого руху»; `stub` перефарбовує шар `Stub`.
 */
@Composable
fun BrandAnimation(
    @RawRes res: Int, modifier: Modifier = Modifier, still: Boolean = false,
    loop: Boolean = true, stillAt: Float = 0f, stub: Color? = null
) {
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(res))
    val progress by animateLottieCompositionAsState(
        composition, isPlaying = !still, iterations = if (loop) LottieConstants.IterateForever else 1
    )
    val tint = stub?.let { rememberLottieDynamicProperties(rememberLottieDynamicProperty(LottieProperty.COLOR, it.toArgb(), "Stub", "**")) }
    LottieAnimation(composition, { if (still) stillAt else progress }, modifier, dynamicProperties = tint)
}

@Composable
fun PoruchLoader(modifier: Modifier = Modifier) {
    if (Poruch.reducedMotion) CircularProgressIndicator(modifier, color = Poruch.colors.ink)
    else BrandAnimation(R.raw.loader, modifier.size(56.dp))
}

@Composable
fun EmptyState(
    icon: ImageVector, title: String, message: String, modifier: Modifier = Modifier,
    actionLabel: String? = null, onAction: (() -> Unit)? = null,
    /** Lottie 240×140 замість віяла квитків. */
    @RawRes animation: Int? = null
) {
    val colors = Poruch.colors
    Column(
        modifier
            .fillMaxWidth()
            .padding(Spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        if (animation != null) BrandAnimation(
            animation, Modifier.size(240.dp, 140.dp).clearAndSetSemantics {},
            still = Poruch.reducedMotion, loop = false, stillAt = 1f
        )
        else TicketFan(icon, Modifier.padding(bottom = Spacing.sm))
        Text(
            title,
            style = PoruchType.brandTitle2,
            color = colors.ink,
            textAlign = TextAlign.Center
        )
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.inkSecondary,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) PrimaryButton(
            actionLabel,
            onAction,
            Modifier.padding(top = Spacing.sm)
        )
    }
}

/** Екран оновлюється сам, щойно мережа повернеться (`PoruchApp.networkChanged`). Збій сервера — [OutageState]. */
@Composable
fun OfflineState(message: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) =
    EmptyState(PoruchIcons.wifiOff, stringResource(R.string.offline_title), message, modifier, actionLabel, onAction, animation = R.raw.offline)

/** Збій сервера, коли показати нічого. Зі збереженим — банер. */
@Composable
fun OutageState(modifier: Modifier = Modifier, onRetry: () -> Unit) = EmptyState(
    PoruchIcons.alert, stringResource(R.string.outage_title), stringResource(R.string.outage_hint), modifier,
    stringResource(R.string.outage_retry), onRetry
)

@Composable
fun OfflineNote(modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    Row(modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Icon(PoruchIcons.wifiOff, null, Modifier.size(15.dp), tint = colors.accent)
        Text(stringResource(R.string.offline_cached), style = PoruchType.caption, color = colors.inkSecondary)
    }
}

@Composable
fun BannerCard(
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector = PoruchIcons.sparkle
) {
    val colors = Poruch.colors
    val slim = subtitle == null
    Row(
        modifier
            .fillMaxWidth()
            .pressable(onClick = onClick)
            .cardSurface()
            .padding(horizontal = Spacing.lg, vertical = if (slim) Spacing.md else Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        Box(
            Modifier
                .size(if (slim) 36.dp else 44.dp)
                .background(colors.surfaceMuted, Radius.xs),
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, Modifier.size(20.dp), tint = colors.ink) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = colors.ink)
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary
                )
            }
        }
        Box(
            Modifier
                .size(if (slim) 28.dp else 32.dp)
                .background(colors.brand, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                PoruchIcons.arrowRight,
                null,
                Modifier.size(16.dp),
                tint = colors.onBrand
            )
        }
    }
}

/** Віяло з трьох квитків; лише прикраса. З вимкненими анімаціями стоїть розкрите. */
@Composable
fun TicketFan(
    icon: ImageVector, modifier: Modifier = Modifier,
    /** Задній, середній і передній квиток. */
    genres: Triple<EventCategory, EventCategory, EventCategory> = Triple(EventCategory.FOOD, EventCategory.SPORT, EventCategory.MUSIC)
) {
    val colors = Poruch.colors
    val reducedMotion = Poruch.reducedMotion
    var open by remember { mutableStateOf(reducedMotion) }
    LaunchedEffect(Unit) { open = true }
    val spread by animateFloatAsState(
        if (open) 1f else 0f,
        if (reducedMotion) snap() else spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
        label = "fan"
    )
    @Composable
    fun ticket(category: EventCategory, turn: Float, x: Dp, y: Dp, glyph: ImageVector? = null) {
        Ticket(
            categoryStub(category),
            stub = { if (glyph != null) Icon(glyph, null, Modifier.size(22.dp), tint = genrePrint(category)) },
            modifier = Modifier
                .graphicsLayer {
                    rotationZ = turn * spread
                    translationX = x.toPx() * spread
                    translationY = y.toPx() * spread
                }
                .width(184.dp),
            stubLength = 56.dp, radius = Corner.sm, elevation = Elevation.raised
        ) {
            Column(
                Modifier.heightIn(min = 72.dp).padding(horizontal = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
            ) {
                Box(Modifier.size(72.dp, 6.dp).background(colors.hairline, Radius.pill))
                Box(Modifier.size(44.dp, 6.dp).background(colors.hairline, Radius.pill))
            }
        }
    }
    Box(modifier.padding(top = 32.dp, bottom = 12.dp).decorative(), contentAlignment = Alignment.Center) {
        ticket(genres.first, -11f, 8.dp, (-26).dp)
        ticket(genres.second, 7f, 34.dp, (-4).dp)
        ticket(genres.third, -2f, (-14).dp, 14.dp, icon)
    }
}

@Composable
fun NoticeBanner(
    text: String,
    error: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = Poruch.colors
    val wash = if (error) colors.dangerContainer else colors.successContainer
    val mark = if (error) colors.danger else colors.success
    Row(
        modifier
            .fillMaxWidth()
            .pressable(onClick = onDismiss)
            .cardSurface(Radius.md, Elevation.overlay)
            .padding(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md)
    ) {
        Box(
            Modifier
                .size(36.dp)
                .background(wash, Radius.xs),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (error) PoruchIcons.alert else PoruchIcons.checkCircle, null,
                Modifier.size(20.dp), tint = mark
            )
        }
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.ink,
            modifier = Modifier.weight(1f)
        )
        Icon(
            PoruchIcons.close,
            stringResource(R.string.close),
            Modifier.size(18.dp),
            tint = colors.inkTertiary
        )
    }
}
