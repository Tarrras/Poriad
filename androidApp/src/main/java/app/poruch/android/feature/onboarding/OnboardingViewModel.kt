package app.poruch.android.feature.onboarding

import androidx.lifecycle.viewModelScope
import app.poruch.android.feature.home.toggle
import app.poruch.android.mvi.MviViewModel
import app.poruch.domain.CreateStart
import app.poruch.domain.Crowd
import app.poruch.domain.EventCategory
import app.poruch.domain.FollowKind
import app.poruch.domain.OnboardingFlow
import app.poruch.domain.OnboardingStep
import app.poruch.domain.Purpose
import app.poruch.domain.Zone
import app.poruch.shared.PoruchApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Відповіді пишуться в стор усі разом наприкінці; роль — одразу на дотик, бо від неї дорога (`OnboardingFlow.steps`). */
class OnboardingViewModel(private val app: PoruchApp) :
    MviViewModel<OnboardingState, OnboardingIntent, Nothing>(OnboardingState()) {

    private var choosing: Job? = null

    init {
        val taste = app.state.value.taste
        val answered = taste.purpose != null || taste.interests.isNotEmpty() || taste.times.isNotEmpty() || taste.crowd != Crowd.ANY
        reduce {
            copy(
                step = if (answered) OnboardingStep.PURPOSE else step, purpose = taste.purpose,
                // ponytail: кіно прибираємо з вибраного, поки прапорець `cinema` вимкнений: плитки нема, і зняти його людина
                // не могла б, а «Готово» зберегло б знову. Повернути разом із плиткою.
                interests = taste.interests - EventCategory.CINEMA, times = taste.times, crowd = taste.crowd
            )
        }
        // Місто ще не відоме (геолокація — після питань), тож артисти з усієї країни.
        app.loadPopularArtists(true)
        viewModelScope.launch {
            app.state.map { shared ->
                Triple(shared.popularArtists, shared.artistMatches, shared.library.follows.filter { it.kind == FollowKind.ARTIST }.map { it.targetId }.toSet())
            }.distinctUntilChanged().collect { (artists, matches, followed) ->
                reduce { copy(artists = artists, matches = matches, followed = followed) }
            }
        }
        viewModelScope.launch {
            app.state.map { shared ->
                shared.city.districts.filter { !it.isLocality }.sortedBy { it.name } to
                    shared.zones.mapNotNullTo(HashSet()) { (it as? Zone.Area)?.districtId }
            }.distinctUntilChanged().collect { (districts, followed) ->
                reduce { copy(districts = districts, followedDistricts = followed) }
            }
        }
    }

    override fun onIntent(intent: OnboardingIntent) {
        when (intent) {
            OnboardingIntent.Next -> advance()
            OnboardingIntent.Back -> { choosing?.cancel(); reduce { copy(step = previous) } }
            OnboardingIntent.Skip -> app.skipOnboarding()
            is OnboardingIntent.AskPush -> reduce { copy(askPush = intent.ask) }
            is OnboardingIntent.ChoosePurpose -> {
                // Інша роль — інші відповіді: шаблони першого разу не переходять у «вже збираю».
                reduce { if (purpose == intent.purpose) this else copy(purpose = intent.purpose, templates = emptyList()) }
                app.choosePurpose(intent.purpose)
                choosing?.cancel()
                choosing = viewModelScope.launch {
                    delay(intent.delayMs)
                    if (state.value.step == OnboardingStep.PURPOSE) advance()
                }
            }
            is OnboardingIntent.ToggleInterest -> reduce { copy(interests = interests.toggle(intent.category)) }
            is OnboardingIntent.ToggleTime -> reduce { copy(times = times.toggle(intent.slot)) }
            is OnboardingIntent.PickCrowd -> reduce { copy(crowd = intent.crowd) }
            is OnboardingIntent.SearchArtists -> {
                reduce { copy(query = intent.text) }
                app.searchArtists(intent.text)
            }
            is OnboardingIntent.ToggleArtist -> reduce { copy(picked = picked.toggle(intent.artist)) }
            is OnboardingIntent.ToggleDistrict -> reduce {
                copy(pickedDistricts = if (intent.id in pickedDistricts) pickedDistricts - intent.id else pickedDistricts + intent.id)
            }
            is OnboardingIntent.ToggleTemplate -> reduce {
                // Перша зустріч — одна; хто вже збирає, обирає кілька.
                copy(
                    templates = if (purpose == Purpose.FIRST_MEETUP) if (templates == listOf(intent.template)) emptyList() else listOf(intent.template)
                    else templates.toggle(intent.template)
                )
            }
            is OnboardingIntent.PickSeats -> reduce { copy(seats = intent.seats) }
            OnboardingIntent.ToggleAddressHidden -> reduce { copy(addressHidden = !addressHidden) }
            OnboardingIntent.ToggleApprove -> reduce { copy(approve = !approve) }
            is OnboardingIntent.PickOften -> reduce { copy(often = intent.often) }
            is OnboardingIntent.PickOrganizer -> reduce { copy(organizer = intent.kind) }
            is OnboardingIntent.PushAnswered -> {
                app.onboardingStep(OnboardingStep.PUSH, when (intent.granted) { true -> "on"; false -> "off"; null -> "later" })
                if (intent.granted != null) app.digestPromptAnswered(intent.granted, "onboarding")
                finish(state.value)
            }
        }
    }

    private fun advance() {
        val current = state.value
        app.onboardingStep(current.step, current.detail())
        val next = current.next
        if (next == null) finish(current) else reduce { copy(step = next) }
    }

    /** Грубий вибір для аналітики, ніяких текстів. */
    private fun OnboardingState.detail(): String? = when (step) {
        OnboardingStep.KIND -> templates.takeIf { it.isNotEmpty() }?.joinToString(",") { it.key }
        OnboardingStep.START_SMALL -> seats.toString()
        OnboardingStep.OFTEN -> often.key
        OnboardingStep.TOOLS -> organizer.key
        else -> null
    }

    private fun finish(current: OnboardingState) {
        val role = current.purpose ?: Purpose.FIND
        if (role == Purpose.FIND && OnboardingStep.FOLLOW in current.steps) {
            if (current.artists?.isNotEmpty() == true) {
                app.followArtists(current.picked.values.toList(), "onboarding")
                app.radarPickerClosed(current.artists.orEmpty().size.coerceAtMost(ONBOARDING_ARTISTS), current.picked.size, "onboarding")
            }
            // `toggleDistrictZone` — перемикач: уже відстежені сюди не пускаємо, інакше він їх зняв би.
            current.districts.filter { it.id in current.pickedDistricts && it.id !in current.followedDistricts }
                .forEach { app.toggleDistrictZone(it, "onboarding") }
        }
        val first = role == Purpose.FIRST_MEETUP
        val made = OnboardingFlow.interestsOf(current.templates).filter { it !in current.interests }
        val start = if (role.endsInCreate) CreateStart(
            current.templates.firstOrNull(), current.seats.takeIf { first }, first && current.addressHidden, first && current.approve
        ) else null
        app.finishOnboarding(current.interests + made, current.times, current.crowd, start)
    }

    private fun <T> List<T>.toggle(value: T) = if (value in this) this - value else this + value
}

/** Популярних артистів в онбордингу — стільки, щоб «Райони» вмістились на екран. */
internal const val ONBOARDING_ARTISTS = 8
