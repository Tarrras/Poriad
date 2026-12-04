package app.poruch.android.feature.home

import android.Manifest
import android.annotation.SuppressLint
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.Context
import app.poruch.android.DIGEST_ASKED
import app.poruch.android.PROMPTS
import app.poruch.android.R
import app.poruch.android.platform.NotificationPermission
import app.poruch.android.platform.openLink
import app.poruch.android.platform.toast
import app.poruch.android.ui.*
import app.poruch.domain.Event
import app.poruch.shared.PoruchApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

@SuppressLint("InlinedApi") // POST_NOTIFICATIONS питаємо лише коли NotificationPermission.required (API 33+).
@Composable
fun DeckScreen(app: PoruchApp, cards: List<Event>, onDone: () -> Unit) {
    val colors = Poruch.colors
    val context = LocalContext.current
    val reducedMotion = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    // Збережені: поворот перестворює активність, і стос почався б з картки 1.
    var index by rememberSaveable { mutableIntStateOf(0) }
    var keptIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val kept = remember(cards, keptIds) { cards.filter { it.id in keptIds } }
    val drag = remember { Animatable(0f) }
    // Поки картка летить, другий тап — подвійний тап, а не відповідь на наступну.
    var flying by remember { mutableStateOf(false) }
    val stamp = remember { Animatable(0f) }
    var reading by rememberSaveable { mutableStateOf(false) }
    val finished = index >= cards.size
    val askable = remember { NotificationPermission(context).let { it.required && !it.granted() } }

    fun close(skipped: Boolean) {
        app.deckDone(kept.size, minOf(index + if (skipped) 1 else 0, cards.size), skipped)
        onDone()
    }

    fun answer(yes: Boolean) {
        if (flying || index >= cards.size) return
        val event = cards[index]
        app.deckAnswered(event.id, yes, index)
        if (yes) keptIds = keptIds + event.id
        flying = true
        scope.launch {
            if (yes) {
                if (reducedMotion) stamp.snapTo(1f) else stamp.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 900f))
                delay(if (reducedMotion) 350 else 200)
            }
            if (!reducedMotion) drag.animateTo(if (yes) 1400f else -1400f, tween(180))
            drag.snapTo(0f)
            stamp.snapTo(0f)
            index++
            flying = false
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        app.digestPromptAnswered(granted, "deck")
        close(skipped = false)
    }
    BackHandler { close(skipped = !finished) }
    if (reading && !finished) DeckDescriptionSheet(cards[index]) { reading = false }

    Box(Modifier.fillMaxSize().background(colors.canvas), contentAlignment = Alignment.TopCenter) { Column(
        Modifier.widthIn(max = ContentMaxWidth).fillMaxSize().systemBarsPadding()
            .padding(horizontal = Spacing.page, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            // Живий регіон: фокус TalkBack лишається на «Так»/«Ні», і без нього не чути, що картка вже інша.
            val announce = if (finished) stringResource(R.string.deck_a11y_done)
            else stringResource(R.string.deck_a11y_card, index + 1, cards.size, cards[index].displayTitle)
            // Наприкінці лічильник лишається: вузол без тексту TalkBack не бачить і не озвучує.
            Text(
                stringResource(R.string.deck_progress, minOf(index + 1, cards.size), cards.size),
                style = MaterialTheme.typography.bodyMedium, color = colors.inkTertiary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite; contentDescription = announce }
            )
            Spacer(Modifier.weight(1f))
            if (!finished) GhostButton(stringResource(R.string.onboarding_skip), { close(skipped = true) }, tone = colors.inkSecondary)
        }
        if (!finished) {
            // Прокрутка над кнопками: коли квиток не вміщається, без неї Column віддавав «Так» і «Ні» нуль висоти.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val fill = maxHeight
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = fill),
                    verticalArrangement = Arrangement.spacedBy(Spacing.lg)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                        Text(stringResource(R.string.deck_title), style = PoruchType.brandTitle1, color = colors.ink)
                        Text(stringResource(R.string.deck_subtitle), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary)
                    }
                    Spacer(Modifier.weight(1f))
                    key(cards[index].id) {
                        Column(
                            Modifier.fillMaxWidth()
                                .graphicsLayer { translationX = drag.value; rotationZ = if (reducedMotion) 0f else drag.value / 60f }
                                .pointerInput(index) {
                                    detectHorizontalDragGestures(
                                        onDragEnd = {
                                            if (abs(drag.value) > 280f) answer(drag.value > 0) else scope.launch { drag.animateTo(0f) }
                                        },
                                        onHorizontalDrag = { _, delta -> scope.launch { drag.snapTo(drag.value + delta) } }
                                    )
                                },
                            verticalArrangement = Arrangement.spacedBy(Spacing.md)
                        ) {
                            // Квиток тут не кнопка, а один вузол TalkBack: без фото опис надруковано на ньому, тож він і в підписі.
                            val event = cards[index]
                            val printed = !event.hasCover
                            val label = ticketA11yLabel(event).let { base ->
                                if (!printed) base else listOfNotNull(base, event.about.line, event.about.excerpt, deckPrice(event)).joinToString(". ")
                            }
                            Box {
                                // height 0 — за вмістом: без фото опис друкується на квитку.
                                EventHeroCard(
                                    event, Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = label },
                                    height = if (printed) 0.dp else 300.dp,
                                    body = if (printed) ({ AboutText(event) }) else null
                                ) {}
                                if (stamp.value > 0f) TicketStamp(
                                    stringResource(R.string.deck_saved), BadgeTone.Success, PoruchIcons.bookmarkFilled,
                                    onFill = cards[index].hasCover,
                                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp).offset(x = (-42).dp)
                                        .graphicsLayer {
                                            val scale = 2.4f - 0.9f * stamp.value
                                            scaleX = scale; scaleY = scale; alpha = stamp.value.coerceIn(0f, 1f)
                                        }
                                )
                            }
                            if (!printed) AboutText(event)
                            MoreButton(event) { reading = true }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                SecondaryButton(stringResource(R.string.deck_no), { answer(false) }, Modifier.weight(1f))
                PrimaryButton(stringResource(R.string.deck_yes), { answer(true) }, Modifier.weight(1f), icon = PoruchIcons.bookmark)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(
                    stringResource(if (kept.isEmpty()) R.string.deck_empty_title else R.string.deck_done_title),
                    style = PoruchType.brandTitle1, color = colors.ink
                )
                Text(
                    stringResource(if (kept.isEmpty()) R.string.deck_empty_body else R.string.deck_done_body),
                    style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary
                )
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (kept.isNotEmpty()) Column(Modifier.cardSurface(Radius.md)) {
                    kept.forEachIndexed { i, event ->
                        if (i > 0) HairLine()
                        Text(
                            event.displayTitle, style = MaterialTheme.typography.titleSmall, color = colors.ink,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(Spacing.lg)
                        )
                    }
                }
            }
            if (kept.isNotEmpty() && askable) {
                fun asked() = context.getSharedPreferences(PROMPTS, Context.MODE_PRIVATE).edit().putBoolean(DIGEST_ASKED, true).apply()
                PrimaryButton(stringResource(R.string.deck_remind), {
                    asked()
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }, Modifier.fillMaxWidth(), icon = PoruchIcons.bell)
                // «Не зараз» — теж відповідь: без позначки наступний запуск питав про дайджест удруге.
                GhostButton(
                    stringResource(R.string.digest_prompt_no), { asked(); app.digestPromptAnswered(false, "deck"); close(skipped = false) },
                    Modifier.align(Alignment.CenterHorizontally), tone = colors.inkSecondary
                )
            } else {
                PrimaryButton(stringResource(R.string.deck_finish), { close(skipped = false) }, Modifier.fillMaxWidth())
            }
        }
    } }
}

@Composable
private fun AboutText(event: Event) {
    val colors = Poruch.colors
    val about = event.about
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        about.line?.let {
            Text(it, style = MaterialTheme.typography.titleSmall, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        about.excerpt?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        deckPrice(event)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.inkTertiary) }
    }
}

@Composable
private fun deckPrice(event: Event): String? =
    event.listing?.takeIf { it.isFree == true || it.priceMin != null }?.let { listingPrice(it) }

@Composable
private fun MoreButton(event: Event, onMore: () -> Unit) {
    if (event.displayDescription.isNotBlank()) {
        GhostButton(stringResource(R.string.deck_more), onMore, Modifier.offset(x = -Spacing.lg), trailingIcon = PoruchIcons.chevronRight)
    }
}

@Composable
private fun DeckDescriptionSheet(event: Event, onDismiss: () -> Unit) {
    val colors = Poruch.colors
    val context = LocalContext.current
    val pitch = event.pitch?.trim().orEmpty()
    val description = event.displayDescription.trim()
    PoruchSheet(onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.page).padding(bottom = Spacing.section),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Text(event.displayTitle, style = PoruchType.brandTitle2, color = colors.ink)
            event.about.line?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = colors.ink) }
            if (pitch.isNotEmpty()) Text(pitch, style = MaterialTheme.typography.bodyLarge, color = colors.ink)
            if (description.isNotEmpty()) DescriptionText(description, style = PoruchType.lead, color = colors.inkSecondary)
            event.listing?.canonicalUrl?.takeIf { it.startsWith("https://") }?.let { url ->
                GhostButton(stringResource(R.string.listing_read_more), {
                    if (!context.openLink(url)) context.toast(R.string.link_unavailable)
                }, tone = colors.brand)
            }
        }
    }
}
