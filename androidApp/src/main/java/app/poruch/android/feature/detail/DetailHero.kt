package app.poruch.android.feature.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.ui.*
import app.poruch.domain.Countdown
import app.poruch.domain.Event
import app.poruch.domain.Inviter
import app.poruch.shared.HeroStamp
import app.poruch.shared.DetailAction
import kotlinx.coroutines.delay
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources

/**
 * Великий квиток деталей (превʼю v3): кремове обличчя з фото, жанром, назвою й тим, хто збирає; корінець фарбою жанру з
 * годиною й живим відліком; штамп «Ви йдете» б'є після «Іду», і квиток здригається.
 */
@Composable
internal fun LiveHero(event: Event, state: DetailState, onIntent: (DetailIntent) -> Unit, modifier: Modifier = Modifier) {
    val room = state.screen.room
    val paint = ticketStub(event)
    val print = ticketPrint(event)
    val words = dateWords()
    val time = remember(event, words) { stubParts(event, words, medium = true).first }
    val day = remember(event, words) { stubDayLong(event, words) }
    var seen by remember { mutableStateOf(false) }
    val cancelled = state.screen.cancelled
    val countdown = rememberCountdown(event, withinDays = Countdown.TICKET_DAYS, visible = seen && !cancelled)
    val res = LocalResources.current
    val stamp = heroStamp(state)
    val play = state.stampPending && state.screen.action in STAMPED
    LaunchedEffect(state.screen.action) { if (state.stampPending && state.screen.action in STAMPED) onIntent(DetailIntent.StampShown) }
    val reduced = Poruch.reducedMotion
    val thud = remember { Animatable(0f) }
    LaunchedEffect(state.screen.action) {
        if (!play || reduced) return@LaunchedEffect
        delay(GOING_STAMP_MS - 30L)
        thud.animateTo(0f, keyframes { durationMillis = 340; 1f at 120 })
    }
    Box(
        modifier
            .padding(horizontal = 12.dp)
            .onVisibilityChanged(minFractionVisible = 0f) { seen = it }
            .graphicsLayer {
                translationY = 4.dp.toPx() * thud.value
                scaleX = 1f - 0.008f * thud.value; scaleY = scaleX
            }
    ) {
        LiveTicket(
            paint,
            stub = {
                // Час, день і відлік — одне речення для TalkBack: сам чип декоративний.
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 20.dp).clearAndSetSemantics {
                        val until = countdown.value?.takeUnless { cancelled }?.let { countdownText(res, it) }
                        contentDescription = listOfNotNull(time, day, until).filter { it.isNotBlank() }.joinToString(", ")
                    },
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                ) {
                    StubClock(time, day, print, Modifier.weight(1f, fill = false), timeSize = 76f, daySize = 13f, align = Alignment.Start)
                    Ticking(countdown) { c -> c?.takeUnless { cancelled }?.let { Box(Modifier.padding(start = 12.dp)) { PoppingChip(it) } } }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            vertical = true, stubLength = 118.dp, radius = 26.dp, notch = 13.dp
        ) {
            HeroFace(event, state, paint, print)
        }
        stamp?.let { (text, color) ->
            PaperStamp(text, key = state.screen.action, play = play, color = color,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 20.dp, end = 18.dp))
        }
    }
}

@Composable
private fun HeroFace(event: Event, state: DetailState, paint: Color, print: Color) {
    val media = event.media
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (media.isNotEmpty()) {
            val pager = rememberPagerState { media.size }
            var onScreen by remember { mutableStateOf(false) }
            Box(
                Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(16.dp))
                    .onVisibilityChanged(minFractionVisible = 0.2f) { onScreen = it }
            ) {
                MediaCarousel(media, pager, Modifier.fillMaxSize(), onScreen)
                if (media.size > 1) PagerDots(pager, Modifier.align(Alignment.BottomCenter).padding(10.dp))
            }
        } else event.imageUrl?.let { poster ->
            // Постер афіші — зверху обличчя, як у стрічці (рішення 1 плану).
            AsyncImage(
                poster, null, Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(16.dp)),
                contentScale = ContentScale.Crop
            )
        }
        val genre = stringResource(categoryLabel(event.category))
        // Друге поле справа лишаємо під штамп.
        if (genre.isNotBlank()) GenreTag(genre, paint, print, Modifier.padding(end = 120.dp))
        Text(
            event.displayTitle,
            style = PoruchType.brandDisplay.copy(fontSize = 44.sp, lineHeight = 41.sp, letterSpacing = (-0.97).sp),
            color = Paper.print, modifier = Modifier.semantics { heading() }
        )
        val reduced = Poruch.reducedMotion
        AnimatedVisibility(
            state.screen.inviter != null,
            enter = fadeIn(Motion.quick(reduced)) + expandVertically(if (reduced) snap() else Motion.spring()),
            exit = fadeOut(Motion.quick(reduced)) + shrinkVertically(if (reduced) snap() else Motion.spring())
        ) { state.screen.inviter?.let { InviterLine(it) } }
        val line = TextStyle(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = HOST_INK)
        val listing = state.screen.listing
        if (listing != null) {
            // Афіша завжди підписана джерелом — атрибуція обов'язкова.
            Text(listOf(event.placeLabel, listing.badge()).filter { it.isNotBlank() }.joinToString(" · "), style = line)
        } else hostLine(event)?.let { host ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(event.gathering?.organizerName.orEmpty(), state.screen.organizerAvatar, 30.dp)
                Text(host, style = line, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Чип відліку вискакує пружиною, щойно квиток з'явився. */
@Composable
private fun PoppingChip(countdown: app.poruch.domain.Countdown) {
    val reduced = Poruch.reducedMotion
    val pop = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (reduced) return@LaunchedEffect
        delay(380)
        pop.animateTo(1f, tween(550, easing = Motion.springy))
    }
    CountdownChip(countdown, Modifier.graphicsLayer {
        val k = pop.value
        alpha = (k * 3f).coerceIn(0f, 1f); scaleX = 0.3f + 0.7f * k; scaleY = scaleX
    }, big = true)
}

@Composable
internal fun InviterLine(inviter: Inviter) {
    Row(
        Modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically
    ) {
        val avatar = 28.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
        Avatar(inviter.name, inviter.avatarUrl, avatar)
        Text(
            stringResource(R.string.invite_from, inviter.name), color = Paper.print, maxLines = 2,
            style = TextStyle(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
        )
    }
}

/** Штамп на обличчі (`screen.heroStamp`): «Ви йдете» зеленим, черга, запит і мало місць — рожевим, скасування — червоним. */
@Composable
internal fun heroStamp(state: DetailState): Pair<String, Color>? = when (state.screen.heroStamp) {
    HeroStamp.CANCELLED -> stringResource(R.string.cancelled_short) to Paper.danger
    HeroStamp.LISTING -> state.screen.listing?.let { listingStamp(it) }?.let { (text, tone) -> text to tone.onPaper() }
    HeroStamp.LINK_ONLY -> stringResource(R.string.link_only_stamp) to Paper.printSoft
    HeroStamp.ORGANIZING -> stringResource(R.string.you_organize) to Paper.printSoft
    HeroStamp.WENT -> stringResource(R.string.went) to Paper.printSoft
    HeroStamp.GOING -> stringResource(R.string.going) to Paper.going
    HeroStamp.QUEUE -> stringResource(R.string.in_queue) to Paper.hot
    HeroStamp.PAY -> stringResource(R.string.stamp_pay) to Paper.hot
    HeroStamp.REQUESTED -> stringResource(R.string.request_pending) to Paper.hot
    HeroStamp.SCARCE -> state.screen.room?.let { stringResource(R.string.seats_left, it.seatsLeft) to BadgeTone.Accent.onPaper() }
    null -> null
}

private fun BadgeTone.onPaper(): Color = when (this) {
    BadgeTone.Success -> Paper.going
    BadgeTone.Accent -> Paper.hot
    BadgeTone.Danger -> Paper.danger
    BadgeTone.Brand, BadgeTone.Neutral -> Paper.printSoft
}

internal val STAMPED = setOf(DetailAction.LEAVE, DetailAction.REQUESTED, DetailAction.LEAVE_WAITLIST)

/**
 * Шапка поверх сторінки: «Назад», «Поділитися», «Зберегти». Коли великий квиток проїхав, з'являється тло полотна з
 * волосиною й назва, що під'їжджає знизу.
 */
@Composable
internal fun DetailTopBar(event: Event, state: DetailState, scroll: ScrollState, onIntent: (DetailIntent) -> Unit, saves: Int, onSave: () -> Unit) {
    val colors = Poruch.colors
    val threshold = with(LocalDensity.current) { COMPACT_AFTER.toPx() }
    val compact by remember(threshold) { derivedStateOf { scroll.value > threshold } }
    val reduced = Poruch.reducedMotion
    val shown = remember { Animatable(0f) }
    LaunchedEffect(compact) {
        val to = if (compact) 1f else 0f
        if (reduced) shown.snapTo(to) else shown.animateTo(to, tween(300, easing = Motion.ease))
    }
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier.matchParentSize().graphicsLayer { alpha = shown.value }.background(colors.canvas)
                .drawBehind { drawLine(colors.hairline, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
        )
        Row(
            Modifier.fillMaxWidth().statusBarsPadding()
                // У гостя кнопки лежать на афіші, на рівному відступі від країв квитка.
                .padding(horizontal = if (state.screen.organizer) Spacing.lg else 22.dp, vertical = if (state.screen.organizer) 10.dp else 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            ChromeButton(PoruchIcons.arrowLeft, stringResource(R.string.back), { onIntent(DetailIntent.Back) })
            Text(
                event.displayTitle, style = PoruchType.brandTitle3.copy(fontSize = 19.sp, fontWeight = FontWeight.ExtraBold),
                color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp).decorative().graphicsLayer {
                    alpha = shown.value; translationY = 10.dp.toPx() * (1f - shown.value)
                }
            )
            if (!state.screen.organizer) ChromeButton(
                PoruchIcons.share, stringResource(R.string.share), { onIntent(DetailIntent.Share) },
                Modifier.coachTarget(CoachTip.INVITE.takeIf { state.screen.canInvite && state.screen.signedIn }), loading = state.inviting
            )
            // Організатор править звідси, поки подія не почалась (макет OrgDetail); зберігати свою нема чого.
            if (state.screen.organizer) {
                if (state.screen.canEdit) ChromeButton(
                    PoruchIcons.edit, stringResource(R.string.edit), { if (state.detailed) onIntent(DetailIntent.Edit) }
                )
            } else if (state.screen.canSave) ChromeButton(
                if (state.screen.saved) PoruchIcons.bookmarkFilled else PoruchIcons.bookmark,
                stringResource(if (state.screen.saved) R.string.unsave else R.string.save), onSave, bump = saves
            )
        }
    }
}

/** Назва переїжджає в шапку, коли великий квиток проїхав. */
private val COMPACT_AFTER = 240.dp
/** Висота шапки без смуги статусу: кнопка 44 і поля 10. */
internal val TOP_BAR = 64.dp
private val HOST_INK = Paper.note
