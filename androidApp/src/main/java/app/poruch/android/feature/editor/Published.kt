package app.poruch.android.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import app.poruch.android.R
import app.poruch.android.mvi.MviViewModel
import app.poruch.android.ui.*
import app.poruch.domain.Event
import app.poruch.domain.EventMedia
import app.poruch.domain.LegalLinks
import app.poruch.domain.MediaKind
import app.poruch.domain.ShareMode
import app.poruch.domain.TitleRules
import app.poruch.android.feature.known
import app.poruch.shared.PoruchApp
import app.poruch.shared.PublishAction
import app.poruch.shared.PublishedEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class PublishedState(
    val published: PublishedEvent? = null,
    val event: Event? = null,
    val sharing: Boolean = false
)

sealed interface PublishedIntent {
    data object Share : PublishedIntent
    data object Copy : PublishedIntent
    data object Calendar : PublishedIntent
    data object Cabinet : PublishedIntent
    data object Done : PublishedIntent
}

sealed interface PublishedEffect {
    data class Promote(val media: List<EventMedia>, val post: String) : PublishedEffect
    data class Friend(val link: String) : PublishedEffect
    data class Copy(val link: String) : PublishedEffect
    data class Calendar(val event: PublishedEvent) : PublishedEffect
    data class Browse(val url: String) : PublishedEffect
    data class OpenDetail(val id: String) : PublishedEffect
    // Стану нема: процес відновився з цим екраном.
    data object Close : PublishedEffect
}

class PublishedViewModel(private val app: PoruchApp) : MviViewModel<PublishedState, PublishedIntent, PublishedEffect>(PublishedState()) {
    private var closed = false

    init {
        observe(app) { shared ->
            if (shared.published == null && !closed) { closed = true; send(PublishedEffect.Close) }
            val id = (shared.published ?: published)?.id
            copy(
                published = shared.published ?: published,
                event = event ?: id?.let { id ->
                    (shared.library.myEvents + listOfNotNull(shared.detail.event)).firstOrNull { it.id == id } ?: shared.cards[id]
                }
            )
        }
    }

    override fun onIntent(intent: PublishedIntent) {
        val published = state.value.published ?: return
        when (intent) {
            PublishedIntent.Share -> if (!state.value.sharing) {
                app.publishDone(PublishAction.SHARE)
                viewModelScope.launch {
                    reduce { copy(sharing = true) }
                    val effect = try {
                        if (published.shareMode == ShareMode.PROMOTE) PublishedEffect.Promote(media(published.id), published.post)
                        // Без мережі — звичайне посилання, а не падіння; скасування не ковтаємо.
                        else PublishedEffect.Friend(
                            try { app.inviteLink(published.id) } catch (e: CancellationException) { throw e } catch (e: Exception) { published.link }
                        )
                    } finally { reduce { copy(sharing = false) } }
                    send(effect)
                }
            }
            PublishedIntent.Copy -> { app.publishDone(PublishAction.COPY); send(PublishedEffect.Copy(published.link)) }
            PublishedIntent.Calendar -> { app.publishDone(PublishAction.CALENDAR); send(PublishedEffect.Calendar(published)) }
            PublishedIntent.Cabinet -> { app.publishDone(PublishAction.CABINET); send(PublishedEffect.Browse(LegalLinks.CABINET)) }
            PublishedIntent.Done -> {
                closed = true
                app.publishDone(PublishAction.DONE)
                send(PublishedEffect.OpenDetail(published.id))
            }
        }
    }

    // Медіа — лише з повних деталей ([known]), інакше дочитуємо. Не вдалось — пост без файлів, а збій каже банер.
    private suspend fun media(id: String): List<EventMedia> {
        val event = app.known(id) ?: run { app.reloadEvent(id); app.known(id) }
        return event?.let { it.media.ifEmpty { listOfNotNull(it.imageUrl?.let { url -> EventMedia(MediaKind.PHOTO, url) }) } }.orEmpty()
    }
}

@Composable
fun PublishedScreen(state: PublishedState, onIntent: (PublishedIntent) -> Unit) {
    BackHandler { onIntent(PublishedIntent.Done) }
    val published = state.published ?: return
    val tone = panelColors(PanelTone.Violet)
    Column(Modifier.fillMaxSize().background(tone.fill).statusBarsPadding().navigationBarsPadding()) {
        Text(
            stringResource(R.string.published_done), style = heavy(19f), color = tone.text,
            modifier = Modifier
                .align(Alignment.End)
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
                .heightIn(min = 48.dp)
                .clip(Radius.sm)
                .clickable(role = Role.Button) { onIntent(PublishedIntent.Done) }
                .padding(horizontal = Spacing.sm, vertical = Spacing.md)
        )
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.page).padding(bottom = Spacing.page)
        ) {
            Text(
                stringResource(R.string.create_published_title), style = heavy(50f, 46f, -1.2f), color = tone.text,
                modifier = Modifier.semantics { heading() }
            )
            Text(stringResource(R.string.published_next), Modifier.padding(top = 12.dp), style = heavy(19f, 24f), color = tone.text)
            Spacer(Modifier.height(30.dp))
            state.event?.let { PrintSlot(it) { onIntent(PublishedIntent.Done) } }
                ?: Text(TitleRules.display(published.title), style = heavy(25f), color = tone.text)
            Spacer(Modifier.height(34.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val share = stringResource(if (published.shareMode == ShareMode.PROMOTE) R.string.share_promote else R.string.share_friend)
                PaperButton(share, PoruchIcons.share, filled = !published.small, tone, loading = state.sharing) { onIntent(PublishedIntent.Share) }
                PaperButton(stringResource(R.string.published_copy_link), PoruchIcons.link, filled = published.small, tone) {
                    onIntent(PublishedIntent.Copy)
                }
                TextLink(stringResource(R.string.published_calendar), PoruchIcons.calendar, tone) { onIntent(PublishedIntent.Calendar) }
                if (published.cabinet) TextLink(stringResource(R.string.published_cabinet), PoruchIcons.globe, tone) {
                    onIntent(PublishedIntent.Cabinet)
                }
            }
        }
    }
}

/** Як на сайті (`.kab-done-ticket`): квиток виїжджає з прорізу за 1,1 с після 0,25 с, штамп — на 1,45 с. */
@Composable
private fun PrintSlot(event: Event, onOpen: () -> Unit) {
    val reduced = Poruch.reducedMotion
    val out = remember { Animatable(if (reduced) 1f else 0f) }
    var stamped by remember { mutableStateOf(reduced) }
    LaunchedEffect(Unit) {
        if (reduced) return@LaunchedEffect
        launch { delay(STAMP_AT_MS); stamped = true }
        delay(PRINT_DELAY_MS)
        out.animateTo(1f, tween(PRINT_MS, easing = CubicBezierEasing(0.45f, 0.05f, 0.3f, 1f)))
    }
    Column(Modifier.bleed(6.dp)) {
        Box(Modifier.fillMaxWidth().height(14.dp).zIndex(1f).background(Paper.print, CircleShape).decorative())
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .offset(y = (-7).dp)
                .clipToBounds()
                .padding(bottom = 22.dp)
        ) {
            Box(Modifier.graphicsLayer { translationY = -(1f - out.value) * (size.height + 6.dp.toPx()) }) {
                DayTicket(event, Modifier.fillMaxWidth(), onClick = onOpen)
                if (stamped) PaperStamp(
                    stringResource(R.string.create_published_stamp), key = Unit, play = !reduced,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp)
                )
            }
        }
    }
}

@Composable
private fun PaperButton(
    text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, filled: Boolean, tone: PanelColors, loading: Boolean = false,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val ink = if (filled) Paper.print else tone.text
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (filled) Modifier.background(Paper.face, shape) else Modifier.border(2.dp, tone.text.copy(alpha = 0.55f), shape))
            .pressable(enabled = !loading, shape = shape, onClick = onClick)
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = ink, strokeWidth = 2.dp)
        else Icon(icon, null, Modifier.size(18.dp), tint = ink)
        Text(text, style = heavy(21f), color = ink, textAlign = TextAlign.Center)
    }
}

@Composable
private fun TextLink(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tone: PanelColors, onClick: () -> Unit) {
    val ink = tone.text.copy(alpha = 0.85f)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Radius.sm).clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = ink)
        Text(text, style = MaterialTheme.typography.labelLarge, color = ink, textAlign = TextAlign.Center)
    }
}

private const val PRINT_DELAY_MS = 250L
private const val PRINT_MS = 1100
private const val STAMP_AT_MS = 1450L

@Preview(heightDp = 760)
@Composable
private fun PublishedPreview() = PoruchTheme(dark = false) {
    PublishedScreen(PublishedState(PREVIEW_PUBLISHED.copy(cabinet = true, small = true), PREVIEW_EVENT)) {}
}

@Preview(heightDp = 760)
@Composable
private fun PublishedFriendDarkPreview() = PoruchTheme(dark = true) {
    PublishedScreen(PublishedState(PREVIEW_PUBLISHED.copy(shareMode = ShareMode.FRIEND), sharing = true)) {}
}

private val PREVIEW_PUBLISHED = PublishedEvent(
    id = "preview", link = "https://poriad.app/e/preview", post = "", shareMode = ShareMode.PROMOTE,
    title = "Вечір настільних ігор у «Протісто»", startMillis = 0, endMillis = 0, timeZone = "Europe/Kyiv", location = "Київ"
)

private val PREVIEW_EVENT = Event(
    id = "preview", title = PREVIEW_PUBLISHED.title, description = "", category = app.poruch.domain.EventCategory.GAMES,
    city = "Київ", address = "вул. Велика Васильківська, 5", startsAt = "2026-11-07T19:00:00+02:00",
    endsAt = "2026-11-07T22:00:00+02:00", timeZone = "Europe/Kyiv", status = app.poruch.domain.EventStatus.PUBLISHED,
    latitude = 50.44, longitude = 30.52
)
