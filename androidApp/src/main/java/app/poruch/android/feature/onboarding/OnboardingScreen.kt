package app.poruch.android.feature.onboarding

import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.feature.editor.label
import app.poruch.android.ui.*
import app.poruch.domain.Faces
import app.poruch.domain.Crowd
import app.poruch.domain.DiscoveryRules
import app.poruch.domain.EventCategory
import app.poruch.domain.Frequency
import app.poruch.domain.HomeLocation
import app.poruch.domain.MeetupTemplate
import app.poruch.domain.OnboardingFlow
import app.poruch.domain.OnboardingStep
import app.poruch.domain.OrganizerKind
import app.poruch.domain.Purpose
import app.poruch.domain.TimeSlot
import kotlinx.coroutines.delay

@Composable
fun OnboardingScreen(state: OnboardingState, onIntent: (OnboardingIntent) -> Unit, onEnablePush: () -> Unit = {}, onLocate: () -> Unit = {}) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    val shift = with(LocalDensity.current) { STEP_SHIFT.roundToPx() }
    BackHandler(state.step != OnboardingStep.WELCOME) { onIntent(OnboardingIntent.Back) }
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding().navigationBarsPadding().imePadding()) {
        AnimatedVisibility(state.step != OnboardingStep.WELCOME, enter = stepIn(reduced), exit = stepOut(reduced)) { TopRow(state, onIntent) }
        AnimatedContent(
            targetState = state.step,
            transitionSpec = {
                // Порядок кроків у дорозі збігається з порядком переліку, тож напрямок — за ним.
                val sign = if (targetState.ordinal > initialState.ordinal) 1 else -1
                // Спільна вісь, а не наїзд сторінки: однакове тло без тіні різало сторінки по шву, а різка крива
                // перетворювала пропущений перший кадр на стрибок.
                (stepIn(reduced) + slideInHorizontally(stepSlide(reduced)) { sign * shift }) togetherWith
                    (stepOut(reduced) + slideOutHorizontally(stepSlide(reduced)) { -sign * shift })
            },
            modifier = Modifier.weight(1f),
            label = "onboarding-step"
        ) { step -> Page(step, state, onIntent) }
        AnimatedContent(
            targetState = state,
            contentKey = { it.bar },
            transitionSpec = { stepIn(reduced) togetherWith stepOut(reduced) },
            label = "onboarding-bar"
        ) { BottomBar(it, onIntent, onEnablePush, onLocate) }
    }
}

private val STEP_SHIFT = 32.dp
// Поява трохи накладається на зникнення: інакше між сторінками блимав порожній екран.
private fun stepIn(reduced: Boolean) = if (reduced) EnterTransition.None else fadeIn(tween(240, delayMillis = 50))
private fun stepOut(reduced: Boolean) = if (reduced) ExitTransition.None else fadeOut(tween(90))
private fun stepSlide(reduced: Boolean) = tween<IntOffset>(if (reduced) 0 else 320, easing = Motion.ease)

/** Яка нижня панель на кроці: міняється лише між цими, а не з кожним кроком. */
private val OnboardingState.bar get() = when (step) {
    OnboardingStep.WELCOME, OnboardingStep.PURPOSE, OnboardingStep.PUSH -> step
    OnboardingStep.CITY -> step.takeIf { city.asking }
    else -> null
}

@Composable
private fun TopRow(state: OnboardingState, onIntent: (OnboardingIntent) -> Unit) {
    val colors = Poruch.colors
    val stepLabel = stringResource(R.string.onboarding_step, state.position, state.total)
    val push = state.step == OnboardingStep.PUSH
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.page).padding(top = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(colors.surface).pressable(shape = CircleShape) { onIntent(OnboardingIntent.Back) },
            contentAlignment = Alignment.Center
        ) { Icon(PoruchIcons.chevronLeft, stringResource(R.string.back), Modifier.size(22.dp), tint = colors.ink) }
        Row(
            Modifier.weight(1f).clearAndSetSemantics { contentDescription = stepLabel },
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            (1..state.total).forEach { index ->
                val filled by animateFloatAsState(
                    if (index <= state.position) 1f else 0f,
                    if (Poruch.reducedMotion) snap() else tween(500, easing = Motion.ease), label = "onboarding-bar"
                )
                val paint = if (index == state.total && state.position == state.total) panelColors(PanelTone.Yellow).fill else colors.ink
                Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(colors.hairline)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(filled).background(paint))
                }
            }
        }
        // На сповіщеннях вихід — «Не зараз» унизу; місце лишаємо, щоб смуга не стрибала.
        Box(
            Modifier.heightIn(min = 44.dp).then(if (push) Modifier.clearAndSetSemantics { } else Modifier.pressable { onIntent(OnboardingIntent.Skip) }),
            contentAlignment = Alignment.Center
        ) {
            Text(stringResource(R.string.onboarding_skip), style = heavy(17f), color = if (push) Color.Transparent else colors.inkSecondary)
        }
    }
}

@Composable
private fun Page(step: OnboardingStep, state: OnboardingState, onIntent: (OnboardingIntent) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Poruch.colors.canvas)) {
        val height = maxHeight
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = height)
                .padding(horizontal = if (step == OnboardingStep.WELCOME) 0.dp else Spacing.page)
        ) {
            when (step) {
                OnboardingStep.WELCOME -> Welcome(height)
                OnboardingStep.PURPOSE -> PurposeStep(state, onIntent)
                OnboardingStep.CITY -> CityPage(state, onIntent, height)
                OnboardingStep.INTERESTS -> Interests(state, onIntent)
                OnboardingStep.TIMES -> Times(state, onIntent)
                OnboardingStep.FOLLOW -> FollowStep(state, onIntent)
                OnboardingStep.KIND -> KindStep(state, onIntent)
                OnboardingStep.START_SMALL -> SmallStep(state, onIntent)
                OnboardingStep.OFTEN -> OftenStep(state, onIntent)
                OnboardingStep.TOOLS -> ToolsStep(state, onIntent)
                OnboardingStep.PUSH -> PushStep(state)
            }
        }
    }
}

@Composable
private fun BottomBar(state: OnboardingState, onIntent: (OnboardingIntent) -> Unit, onEnablePush: () -> Unit, onLocate: () -> Unit) {
    val modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.page).padding(bottom = Spacing.sm)
    when {
        state.step == OnboardingStep.PURPOSE -> Spacer(Modifier.height(Spacing.sm))
        state.step == OnboardingStep.WELCOME -> Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            InkButton(stringResource(R.string.onboarding_start), { onIntent(OnboardingIntent.Next) }, Modifier.fillMaxWidth())
            QuietButton(stringResource(R.string.onboarding_skip), { onIntent(OnboardingIntent.Skip) })
        }
        state.step == OnboardingStep.PUSH -> Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            InkButton(stringResource(R.string.onboarding_push_enable), onEnablePush, Modifier.fillMaxWidth())
            QuietButton(stringResource(R.string.digest_prompt_no), { onIntent(OnboardingIntent.PushAnswered(null)) })
        }
        state.step == OnboardingStep.CITY && state.city.asking -> Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            val finding = state.city.phase == CityPhase.FINDING
            val dim by animateFloatAsState(if (finding) 0.6f else 1f, live(tween(300)), label = "city-locating")
            val hold = if (Poruch.reducedMotion) 0L else LOCATING_MS
            InkButton(
                stringResource(if (finding) R.string.onboarding_city_locating else R.string.onboarding_city_locate),
                { if (!finding) { onIntent(OnboardingIntent.Locate(hold)); onLocate() } },
                Modifier.fillMaxWidth().graphicsLayer { alpha = dim }, PoruchIcons.myLocation
            )
            QuietButton(stringResource(R.string.onboarding_city_pick), { onIntent(OnboardingIntent.PickCityMode) })
        }
        else -> Row(modifier.padding(top = Spacing.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val (paints, text) = picked(state)
            PickedStack(paints, text, Modifier.weight(1f))
            InkButton(
                stringResource(if (state.isLast) R.string.onboarding_finish else R.string.next),
                { onIntent(OnboardingIntent.Next) }, Modifier.fillMaxWidth(0.52f / 0.98f)
            )
        }
    }
}

@Composable
private fun picked(state: OnboardingState): Pair<List<Color>, String> {
    val day = panelColors(PanelTone.Yellow).fill
    val evening = panelColors(PanelTone.Violet).fill
    val paints = when (state.step) {
        OnboardingStep.INTERESTS -> state.interests.map(::genrePaint)
        OnboardingStep.TIMES -> state.times.map { if (it.evening) evening else day }
        OnboardingStep.FOLLOW -> List(state.picked.size) { genrePaint(EventCategory.MUSIC) } +
            List(state.pickedDistricts.count { it !in state.followedDistricts }) { genrePaint(EventCategory.SOCIAL) }
        OnboardingStep.KIND -> state.templates.map { genrePaint(it.category) }
        OnboardingStep.CITY -> listOfNotNull(state.city.chosen?.let { genrePaint(cityGenre(it.name)) })
        else -> emptyList()
    }
    val text = when {
        paints.isEmpty() -> ""
        state.step == OnboardingStep.CITY -> state.city.chosen?.name.orEmpty()
        state.step == OnboardingStep.FOLLOW -> stringResource(R.string.onboarding_following, paints.size)
        state.step == OnboardingStep.KIND && state.purpose == Purpose.FIRST_MEETUP -> stringResource(state.templates.first().label)
        else -> stringResource(R.string.onboarding_picked, paints.size)
    }
    return paints to text
}

private val TimeSlot.evening get() = this == TimeSlot.WEEKDAY_EVENING || this == TimeSlot.WEEKEND_EVENING

@Composable
private fun Question(title: String, hint: String?, content: @Composable ColumnScope.() -> Unit) {
    val colors = Poruch.colors
    Column(Modifier.padding(top = 22.dp, bottom = Spacing.lg)) {
        Text(title, style = heavy(46f, 42.3f, -1.15f), color = colors.ink, modifier = Modifier.semantics { heading() })
        if (hint != null) Text(
            hint, style = PoruchType.label, color = colors.inkSecondary,
            modifier = Modifier.padding(top = 10.dp)
        )
        Column(Modifier.padding(top = 18.dp)) { content() }
    }
}

@Composable
private fun Welcome(page: Dp) {
    val colors = Poruch.colors
    val cards = listOf(
        EventCategory.MUSIC to stringResource(R.string.onboarding_fan_concert),
        EventCategory.ART to stringResource(R.string.onboarding_fan_exhibition),
        EventCategory.GAMES to stringResource(R.string.template_board_games),
        EventCategory.SPORT to stringResource(R.string.home_fan_kind_run),
        EventCategory.COMEDY to stringResource(R.string.comedy)
    )
    Row(
        Modifier.padding(start = 20.dp, top = 14.dp).semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        BrandMark(28.dp)
        Text(stringResource(R.string.brand_name), style = heavy(22f), color = colors.ink)
    }
    // Віяло зменшується на нижчих телефонах, щоб текст вітання вміщався над кнопками; на великому шрифті — прокрутка.
    WelcomeFan(
        cards, stringResource(R.string.onboarding_live_slogan), Modifier.padding(start = 12.dp, end = 12.dp, top = Spacing.lg),
        height = (page - 290.dp).coerceIn(180.dp, 396.dp)
    )
    Text(
        stringResource(R.string.onboarding_welcome_title), style = heavy(40f, 36.8f, -1f), color = colors.ink,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp).semantics { heading() }
    )
    Text(
        stringResource(R.string.onboarding_live_body), fontSize = 16.sp, lineHeight = 22.7.sp, fontWeight = FontWeight.Medium,
        color = colors.inkSecondary, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = Spacing.lg)
    )
}

private data class Role(val purpose: Purpose, val category: EventCategory, val icon: ImageVector, val title: Int, val hint: Int)

private val roles = listOf(
    Role(Purpose.FIND, EventCategory.MUSIC, PoruchIcons.pin, R.string.onboarding_purpose_find, R.string.onboarding_purpose_find_hint),
    Role(Purpose.FIRST_MEETUP, EventCategory.SOCIAL, PoruchIcons.plus, R.string.onboarding_purpose_first, R.string.onboarding_purpose_first_hint),
    Role(Purpose.HOST, EventCategory.GAMES, PoruchIcons.social, R.string.onboarding_purpose_host, R.string.onboarding_purpose_host_hint),
    Role(Purpose.ORGANIZE, EventCategory.CONFERENCE, PoruchIcons.ticket, R.string.onboarding_purpose_organize, R.string.onboarding_purpose_organize_hint)
)

@Composable
private fun PurposeStep(state: OnboardingState, onIntent: (OnboardingIntent) -> Unit) {
    val reduced = Poruch.reducedMotion
    Question(stringResource(R.string.onboarding_purpose_title), stringResource(R.string.onboarding_purpose_hint)) {
        Column(Modifier.padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            roles.forEach { role ->
                RoleCard(role.category, role.icon, stringResource(role.title), stringResource(role.hint), state.purpose == role.purpose) {
                    onIntent(OnboardingIntent.ChoosePurpose(role.purpose, if (reduced) 0 else ROLE_FILL_MS))
                }
            }
        }
    }
}

private const val ROLE_FILL_MS = 380L

@Composable
internal fun <T> Grid(items: List<T>, cell: @Composable (T, Modifier) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        items.chunked(2).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                row.forEach { cell(it, Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

// Порядок плиток з превʼю: по рядках Музика, Мистецтво / Стендап, Ігри / …
// ponytail: «Кіно» сховане, поки прапорець `cinema` вимкнений (1.5 без кіно): вибір нічого не дав би. Повернути з прапорцем.
private val interestOrder = listOf(
    EventCategory.MUSIC, EventCategory.ART, EventCategory.COMEDY, EventCategory.GAMES, EventCategory.FOOD, EventCategory.OUTDOORS,
    EventCategory.SPORT, EventCategory.SOCIAL, EventCategory.KIDS, EventCategory.TOURS, EventCategory.CONFERENCE
)

@Composable
private fun Interests(state: OnboardingState, onIntent: (OnboardingIntent) -> Unit) {
    Question(stringResource(R.string.onboarding_interests_title), stringResource(R.string.onboarding_interests_hint)) {
        Grid(interestOrder) { category, modifier ->
            GenreTile(category, stringResource(categoryLabel(category)), category in state.interests, modifier) {
                onIntent(OnboardingIntent.ToggleInterest(category))
            }
        }
    }
}

private val timeSlots = listOf(
    TimeSlot.WEEKDAY_DAY to (R.string.slot_weekday_day to R.string.slot_weekday_day_hint),
    TimeSlot.WEEKDAY_EVENING to (R.string.slot_weekday_evening to R.string.slot_weekday_evening_hint),
    TimeSlot.WEEKEND_DAY to (R.string.slot_weekend_day to R.string.slot_weekend_day_hint),
    TimeSlot.WEEKEND_EVENING to (R.string.slot_weekend_evening to R.string.slot_weekend_evening_hint)
)

private val crowds = listOf(
    Triple(Crowd.INTIMATE, R.string.crowd_intimate to R.string.crowd_intimate_hint, 12),
    Triple(Crowd.MEDIUM, R.string.crowd_medium to R.string.crowd_medium_hint, 40),
    Triple(Crowd.ANY, R.string.crowd_any to R.string.crowd_any_hint, CROWD_MAX)
)

@Composable
private fun Times(state: OnboardingState, onIntent: (OnboardingIntent) -> Unit) {
    Question(stringResource(R.string.onboarding_times_title), stringResource(R.string.onboarding_times_hint)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            timeSlots.chunked(2).forEach { row ->
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (slot, labels) ->
                        SlotCard(
                            stringResource(labels.first), stringResource(labels.second), slot.evening, slot in state.times,
                            Modifier.weight(1f).fillMaxHeight()
                        ) { onIntent(OnboardingIntent.ToggleTime(slot)) }
                    }
                }
            }
        }
        Text(
            stringResource(R.string.onboarding_crowd_title), style = heavy(26f), color = Poruch.colors.ink,
            modifier = Modifier.padding(top = 26.dp, bottom = 12.dp).semantics { heading() }
        )
        PillPicker(crowds.map { it.first to stringResource(it.second.first) }, state.crowd) { onIntent(OnboardingIntent.PickCrowd(it)) }
        val crowd = crowds.first { it.first == state.crowd }
        CrowdSeats(crowd.third, stringResource(crowd.second.second))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FollowStep(state: OnboardingState, onIntent: (OnboardingIntent) -> Unit) {
    val colors = Poruch.colors
    Question(stringResource(R.string.onboarding_follow_title), stringResource(R.string.onboarding_follow_hint)) {
        if (state.hasArtists) {
            Text(
                stringResource(R.string.onboarding_follow_artists), style = heavy(24f), color = colors.ink,
                modifier = Modifier.padding(top = 4.dp).semantics { heading() }
            )
            PoruchSearchField(
                state.query, { onIntent(OnboardingIntent.SearchArtists(it)) }, stringResource(R.string.radar_search),
                Modifier.fillMaxWidth().padding(top = 10.dp)
            )
            val searching = state.query.trim().length >= DiscoveryRules.MIN_ARTIST_QUERY
            // Обрані пошуком стоять першими: інакше вони зникали б, лишаючись у «Стежите: N».
            val shown = if (searching) state.matches else state.artists?.take(ONBOARDING_ARTISTS)?.let { popular ->
                val ids = popular.mapTo(HashSet()) { it.artistId }
                state.picked.values.filter { it.artistId !in ids }.sortedBy { it.name } + popular
            }
            when {
                shown == null -> Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = colors.ink, strokeWidth = 2.dp)
                }
                shown.isEmpty() -> Text(
                    if (searching) stringResource(R.string.radar_search_empty, state.query.trim()) else stringResource(R.string.radar_picker_empty),
                    style = MaterialTheme.typography.bodyLarge, color = colors.inkSecondary, modifier = Modifier.padding(top = 12.dp)
                )
                else -> FlowRow(
                    Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm)
                ) {
                    shown.forEach { artist ->
                        val already = artist.artistId in state.followed
                        FollowChip(
                            artist.name, already || artist.artistId in state.picked, !already, colors.ink, colors.canvas,
                            Faces.initials(artist.name) to genrePaint(Faces.paint(artist.artistId))
                        ) { onIntent(OnboardingIntent.ToggleArtist(artist)) }
                    }
                }
            }
        }
        if (state.districts.isNotEmpty()) {
            Text(
                stringResource(R.string.onboarding_follow_places), style = heavy(24f), color = colors.ink,
                modifier = Modifier.padding(top = if (state.hasArtists) 24.dp else 4.dp).semantics { heading() }
            )
            FlowRow(
                Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                state.districts.forEach { district ->
                    val already = district.id in state.followedDistricts
                    FollowChip(
                        district.shortName, already || district.id in state.pickedDistricts, !already,
                        panelColors(PanelTone.Orange).fill, Paper.print
                    ) { onIntent(OnboardingIntent.ToggleDistrict(district.id)) }
                }
            }
        }
    }
}

@Composable
private fun KindStep(state: OnboardingState, onIntent: (OnboardingIntent) -> Unit) {
    val first = state.purpose == Purpose.FIRST_MEETUP
    Question(
        stringResource(if (first) R.string.onboarding_kind_first_title else R.string.onboarding_kind_host_title),
        stringResource(if (first) R.string.onboarding_kind_first_hint else R.string.onboarding_kind_host_hint)
    ) {
        Grid(MeetupTemplate.entries) { template, modifier ->
            GenreTile(template.category, stringResource(template.label), template in state.templates, modifier) {
                onIntent(OnboardingIntent.ToggleTemplate(template))
            }
        }
    }
}

@Composable
private fun SmallStep(state: OnboardingState, onIntent: (OnboardingIntent) -> Unit) {
    val colors = Poruch.colors
    val template = state.templates.firstOrNull() ?: MeetupTemplate.BOARD_GAMES
    Question(stringResource(R.string.onboarding_small_title), stringResource(R.string.onboarding_small_hint)) {
        FirstMeetTicket(
            template.category, stringResource(template.label), stringResource(categoryLabel(template.category)),
            state.seats, state.addressHidden, state.approve
        )
        Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.onboarding_small_seats), style = heavy(22f), color = colors.ink, modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OnboardingFlow.FIRST_SEATS.forEach { count ->
                    val on = count == state.seats
                    val shape = RoundedCornerShape(12.dp)
                    val a11y = pluralStringResource(R.plurals.create_ticket_seats, count, count)
                    Box(
                        Modifier.size(48.dp, 44.dp).clip(shape).background(if (on) colors.ink else colors.surface)
                            .then(if (on) Modifier else Modifier.border(1.dp, colors.hairline, shape))
                            .semantics { selected = on; contentDescription = a11y }
                            .pressable(role = Role.RadioButton, shape = shape, pressedScale = 0.95f) { onIntent(OnboardingIntent.PickSeats(count)) },
                        contentAlignment = Alignment.Center
                    ) { Text("$count", style = heavy(19f), color = if (on) colors.canvas else colors.ink) }
                }
            }
        }
        LineSwitch(stringResource(R.string.onboarding_small_hidden), state.addressHidden) { onIntent(OnboardingIntent.ToggleAddressHidden) }
        LineSwitch(stringResource(R.string.onboarding_small_approve), state.approve) { onIntent(OnboardingIntent.ToggleApprove) }
        Text(
            stringResource(R.string.onboarding_small_cancel), style = PoruchType.note,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 10.dp).fillMaxWidth()
                .drawWithContent { drawContent(); drawLine(colors.hairline, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
                .padding(top = 12.dp)
        )
    }
}

@Composable
private fun OftenStep(state: OnboardingState, onIntent: (OnboardingIntent) -> Unit) {
    val orange = panelColors(PanelTone.Orange).fill
    Question(stringResource(R.string.onboarding_often_title), stringResource(R.string.onboarding_often_hint)) {
        PillPicker(
            listOf(
                Frequency.ONCE to stringResource(R.string.onboarding_often_once),
                Frequency.MONTHLY to stringResource(R.string.onboarding_often_monthly),
                Frequency.WEEKLY to stringResource(R.string.onboarding_often_weekly)
            ),
            state.often
        ) { onIntent(OnboardingIntent.PickOften(it)) }
        SeriesDates(state.templates.firstOrNull()?.category ?: EventCategory.GAMES, state.often.previewDates, state.often.previewEveryDays)
        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            AnimatedVisibility(
                state.often.offersSeries,
                enter = if (Poruch.reducedMotion) EnterTransition.None else fadeIn() + slideInVertically { -it / 4 },
                exit = if (Poruch.reducedMotion) ExitTransition.None else fadeOut()
            ) { ToolRow(PoruchIcons.calendar, stringResource(R.string.onboarding_tool_series), orange) }
            ToolRow(PoruchIcons.queue, stringResource(R.string.onboarding_tool_queue), orange)
            ToolRow(PoruchIcons.link, stringResource(R.string.onboarding_tool_link), orange)
            ToolRow(PoruchIcons.chat, stringResource(R.string.onboarding_tool_chat), orange)
        }
    }
}

private data class OrganizerDemo(
    val category: EventCategory, val post: Int, val title: Int, val time: Int, val place: Int, val tools: List<Pair<ImageVector, Int>>
)

private fun demo(kind: OrganizerKind): OrganizerDemo {
    val announce = PoruchIcons.camera to R.string.onboarding_tool_announce
    return when (kind) {
        OrganizerKind.VENUE -> OrganizerDemo(
            EventCategory.MUSIC, R.string.onboarding_demo_venue_post, R.string.onboarding_demo_venue_title, R.string.onboarding_demo_venue_when,
            R.string.onboarding_demo_venue_place,
            listOf(announce, PoruchIcons.home to R.string.onboarding_tool_scenes, PoruchIcons.bell to R.string.onboarding_tool_venue_followers)
        )
        OrganizerKind.CLUB -> OrganizerDemo(
            EventCategory.GAMES, R.string.onboarding_demo_club_post, R.string.onboarding_demo_club_title, R.string.onboarding_demo_club_when,
            R.string.onboarding_demo_club_place,
            listOf(announce, PoruchIcons.calendar to R.string.onboarding_tool_club_series, PoruchIcons.queue to R.string.onboarding_tool_club_list)
        )
        OrganizerKind.ARTIST -> OrganizerDemo(
            EventCategory.ART, R.string.onboarding_demo_artist_post, R.string.onboarding_demo_artist_title, R.string.onboarding_demo_artist_when,
            R.string.onboarding_demo_artist_place,
            listOf(announce, PoruchIcons.bell to R.string.onboarding_tool_artist_followers, PoruchIcons.link to R.string.onboarding_tool_link)
        )
    }
}

@Composable
private fun ToolsStep(state: OnboardingState, onIntent: (OnboardingIntent) -> Unit) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    val demo = demo(state.organizer)
    var replay by remember { mutableIntStateOf(0) }
    var printed by remember { mutableStateOf(reduced) }
    var entered by remember { mutableStateOf(false) }
    // Анонс друкується квитком: 700 мс після входу, 500 після зміни «хто ви» чи дотику.
    LaunchedEffect(state.organizer, replay) {
        if (reduced) return@LaunchedEffect
        printed = false
        delay(if (entered) 500 else 700)
        entered = true
        printed = true
    }
    Column(Modifier.padding(top = 22.dp, bottom = Spacing.lg)) {
        Text(stringResource(R.string.onboarding_tools_title), style = heavy(46f, 42.3f, -1.15f), color = colors.ink, modifier = Modifier.semantics { heading() })
        PillPicker(
            listOf(
                OrganizerKind.VENUE to stringResource(R.string.onboarding_who_venue),
                OrganizerKind.CLUB to stringResource(R.string.onboarding_who_club),
                OrganizerKind.ARTIST to stringResource(R.string.onboarding_who_artist)
            ),
            state.organizer, Modifier.padding(top = 18.dp)
        ) { onIntent(OnboardingIntent.PickOrganizer(it)) }
        AnnouncePrint(
            demo.category, stringResource(demo.post), stringResource(demo.title), stringResource(demo.time), stringResource(demo.place), printed
        ) { replay++ }
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            demo.tools.forEach { (icon, text) -> ToolRow(icon, stringResource(text), panelColors(PanelTone.Violet).fill) }
        }
        Text(
            stringResource(R.string.onboarding_tools_cabinet), style = PoruchType.note,
            color = colors.inkSecondary, modifier = Modifier.padding(top = 12.dp)
        )
    }
}

@Composable
private fun ColumnScope.PushStep(state: OnboardingState) {
    val tone = panelColors(PanelTone.Yellow)
    val role = state.purpose ?: Purpose.FIND
    Column(
        Modifier.weight(1f).padding(top = Spacing.lg, bottom = Spacing.sm).bleed(4.dp).clip(RoundedCornerShape(Corner.panel))
            .background(tone.fill).padding(start = 20.dp, end = 20.dp, top = 26.dp)
    ) {
        Text(stringResource(R.string.onboarding_push_title), style = heavy(50f, 45f, -1.25f), color = tone.text, modifier = Modifier.semantics { heading() })
        Text(
            stringResource(
                when (role) {
                    Purpose.FIND -> R.string.onboarding_push_find
                    Purpose.ORGANIZE -> R.string.onboarding_push_organize
                    else -> R.string.onboarding_push_host
                }
            ),
            style = heavy(19f, 24.7f), color = tone.text, modifier = Modifier.padding(top = 14.dp)
        )
        PushStack(pushNotes(state, role), Modifier.padding(top = 24.dp).bleed(4.dp))
    }
}

@Composable
private fun pushNotes(state: OnboardingState, role: Purpose): List<PushNote> {
    if (role == Purpose.FIND) {
        val artist = state.picked.values.firstOrNull()?.name ?: state.artists?.firstOrNull()?.name
        val where = state.city.chosen?.name?.let(HomeLocation::where)
        // Район, який людина обрала на «Стежити»; перший за абеткою — лише якщо не обрала жодного.
        val district = (state.districts.firstOrNull { it.id in state.pickedDistricts || it.id in state.followedDistricts } ?: state.districts.firstOrNull())?.shortName
        val context = LocalContext.current
        return listOfNotNull(
            state.digest?.let { digestNote(context, it) },
            PushNote(EventCategory.COMEDY, stringResource(R.string.onboarding_push_tag_soon), stringResource(R.string.comedy), stringResource(R.string.onboarding_push_soon)),
            PushNote(EventCategory.ART, stringResource(R.string.onboarding_push_tag_change), stringResource(R.string.onboarding_push_moved_title), stringResource(R.string.onboarding_push_moved)),
            artist?.let {
                PushNote(
                    EventCategory.MUSIC, stringResource(R.string.onboarding_push_tag_follow),
                    if (where != null) stringResource(R.string.onboarding_push_artist, it, where) else stringResource(R.string.onboarding_push_artist_near, it),
                    stringResource(R.string.onboarding_push_artist_when)
                )
            },
            PushNote(
                EventCategory.SOCIAL, stringResource(R.string.onboarding_push_tag_near), stringResource(R.string.onboarding_push_near_title),
                district?.let { stringResource(R.string.onboarding_push_near_in, it) } ?: stringResource(R.string.onboarding_push_near)
            )
        )
    }
    val (category, title) = if (role == Purpose.ORGANIZE) demo(state.organizer).let { it.category to stringResource(it.title) }
    else (state.templates.firstOrNull() ?: MeetupTemplate.BOARD_GAMES).let { it.category to stringResource(it.label) }
    return listOf(
        PushNote(category, stringResource(R.string.onboarding_push_tag_join), title, stringResource(R.string.onboarding_push_joined, stringResource(R.string.onboarding_demo_name_joined))),
        PushNote(category, stringResource(R.string.onboarding_push_tag_request), title, stringResource(R.string.onboarding_push_asks, stringResource(R.string.onboarding_demo_name_asks))),
        PushNote(
            category, stringResource(R.string.onboarding_push_tag_chat), title,
            stringResource(R.string.onboarding_push_chat, stringResource(R.string.onboarding_demo_name_chat), stringResource(R.string.onboarding_demo_chat))
        ),
        PushNote(category, stringResource(R.string.onboarding_push_tag_soon), title, stringResource(R.string.onboarding_push_soon))
    )
}

@Preview(heightDp = 844, widthDp = 390)
@Composable
private fun OnboardingWelcomePreview() = PoruchTheme(dark = true) { OnboardingScreen(OnboardingState(), {}) }

@Preview(heightDp = 844, widthDp = 390)
@Composable
private fun OnboardingSmallPreview() = PoruchTheme(dark = true) {
    OnboardingScreen(
        OnboardingState(step = OnboardingStep.START_SMALL, purpose = Purpose.FIRST_MEETUP, askPush = true, templates = listOf(MeetupTemplate.BOARD_GAMES)), {}
    )
}

@Preview(heightDp = 844, widthDp = 390)
@Composable
private fun OnboardingTimesDayPreview() = PoruchTheme(dark = false) {
    OnboardingScreen(
        OnboardingState(step = OnboardingStep.TIMES, purpose = Purpose.FIND, askPush = true, artists = emptyList(), times = listOf(TimeSlot.WEEKDAY_EVENING, TimeSlot.WEEKEND_EVENING)), {}
    )
}
