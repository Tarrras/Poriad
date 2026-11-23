package app.poruch.android.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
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
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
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
                            runCatching { app.inviteLink(published.id) }.getOrElse { if (it is CancellationException) throw it else published.link }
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
    val colors = Poruch.colors
    BackHandler { onIntent(PublishedIntent.Done) }
    val published = state.published ?: return
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding().navigationBarsPadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.page).padding(top = Spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.published))
            val reduced = Poruch.reducedMotion
            val progress by animateLottieCompositionAsState(composition, isPlaying = !reduced)
            LottieAnimation(composition, { if (reduced) 1f else progress }, Modifier.size(200.dp, 133.dp))
            Text(
                stringResource(R.string.published_title), style = PoruchType.brandDisplay, color = colors.ink, textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }
            )
            state.event?.let { PrintedTicket(it) { onIntent(PublishedIntent.Done) } } ?: Text(
                TitleRules.display(published.title), style = MaterialTheme.typography.bodyLarge, color = colors.inkSecondary,
                textAlign = TextAlign.Center
            )
            Text(
                stringResource(R.string.published_next), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(Spacing.sm))
            val share = stringResource(if (published.shareMode == ShareMode.PROMOTE) R.string.share_promote else R.string.share_friend)
            if (published.small) {
                PrimaryButton(stringResource(R.string.published_copy_link), { onIntent(PublishedIntent.Copy) }, Modifier.fillMaxWidth(), icon = PoruchIcons.link)
                SecondaryButton(share, { onIntent(PublishedIntent.Share) }, Modifier.fillMaxWidth(), enabled = !state.sharing, icon = PoruchIcons.share)
            } else {
                PrimaryButton(share, { onIntent(PublishedIntent.Share) }, Modifier.fillMaxWidth(), icon = PoruchIcons.share, loading = state.sharing)
                SecondaryButton(stringResource(R.string.published_copy_link), { onIntent(PublishedIntent.Copy) }, Modifier.fillMaxWidth(), icon = PoruchIcons.link)
            }
            GhostButton(
                stringResource(R.string.published_calendar), { onIntent(PublishedIntent.Calendar) },
                tone = colors.inkSecondary, icon = PoruchIcons.calendar
            )
            if (published.cabinet) GhostButton(
                stringResource(R.string.published_cabinet), { onIntent(PublishedIntent.Cabinet) },
                tone = colors.inkSecondary, icon = PoruchIcons.globe
            )
        }
        GhostButton(
            stringResource(R.string.published_done), { onIntent(PublishedIntent.Done) },
            Modifier.align(Alignment.CenterHorizontally).padding(vertical = Spacing.sm), tone = colors.ink
        )
    }
}

@Composable
private fun PrintedTicket(event: Event, onOpen: () -> Unit) {
    val reduced = Poruch.reducedMotion
    val printed = remember { MutableTransitionState(reduced) }.apply { targetState = true }
    Box(Modifier.fillMaxWidth().clipToBounds()) {
        AnimatedVisibility(
            printed,
            enter = slideInVertically(tween(1000, delayMillis = 350, easing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f))) { -it }
        ) {
            EventMapCard(event, Modifier.fillMaxWidth(), elevation = 0.dp, onClick = onOpen)
        }
    }
}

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
