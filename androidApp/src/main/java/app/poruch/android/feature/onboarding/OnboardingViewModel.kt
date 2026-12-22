package app.poruch.android.feature.onboarding

import androidx.lifecycle.viewModelScope
import app.poruch.android.feature.home.toggle
import app.poruch.android.mvi.MviViewModel
import app.poruch.domain.CityChoice
import app.poruch.domain.CityResult
import app.poruch.domain.Crowd
import app.poruch.domain.FollowKind
import app.poruch.domain.OnboardingAnswers
import app.poruch.domain.OnboardingFlow
import app.poruch.domain.OnboardingStep
import app.poruch.domain.Zone
import app.poruch.shared.PoruchApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

/** Відповіді пишуться в стор усі разом наприкінці; роль — одразу на дотик, бо від неї дорога (`OnboardingFlow.steps`). */
class OnboardingViewModel(private val app: PoruchApp) :
    MviViewModel<OnboardingState, OnboardingIntent, Nothing>(OnboardingState()) {

    private var choosing: Job? = null
    private var locating: Job? = null
    private var locateStarted = TimeSource.Monotonic.markNow()
    private var locateHold = 0L

    init {
        val taste = app.state.value.taste
        val answers = OnboardingAnswers.from(taste)
        reduce {
            copy(
                step = OnboardingFlow.firstStep(taste), purpose = answers.purpose,
                interests = answers.interests, times = answers.times, crowd = answers.crowd
            )
        }
        // Місто ще не обране (крок «Де шукаємо?» після ролі), тож артисти з усієї країни; chooseCity перезавантажить їх.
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
                OnboardingFlow.districts(shared.city.districts) to
                    shared.zones.mapNotNullTo(HashSet()) { (it as? Zone.Area)?.districtId }
            }.distinctUntilChanged().collect { (districts, followed) ->
                reduce { copy(districts = districts, followedDistricts = followed) }
            }
        }
        viewModelScope.launch {
            app.state.map { it.city.suggestions }.distinctUntilChanged().collect { reduce { copy(city = city.copy(suggestions = it)) } }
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
            is OnboardingIntent.ToggleTemplate -> reduce { copy(templates = OnboardingFlow.toggle(templates, intent.template, purpose)) }
            is OnboardingIntent.PickSeats -> reduce { copy(seats = intent.seats) }
            OnboardingIntent.ToggleAddressHidden -> reduce { copy(addressHidden = !addressHidden) }
            OnboardingIntent.ToggleApprove -> reduce { copy(approve = !approve) }
            is OnboardingIntent.PickOften -> reduce { copy(often = intent.often) }
            is OnboardingIntent.PickOrganizer -> reduce { copy(organizer = intent.kind) }
            is OnboardingIntent.Locate -> {
                locating?.cancel()
                locateStarted = TimeSource.Monotonic.markNow()
                locateHold = intent.holdMs
                updateCity { copy(phase = CityPhase.FINDING) }
            }
            is OnboardingIntent.Located -> {
                app.chooseCity(intent.city, located = true)
                settle { copy(phase = CityPhase.FOUND, problem = null, chosen = intent.city, choice = CityChoice.LOCATED) }
            }
            is OnboardingIntent.LocateFailed -> settle {
                copy(phase = CityPhase.PICK, problem = if (intent.denied) CityProblem.DENIED else CityProblem.FAILED)
            }
            OnboardingIntent.PickCityMode -> updateCity { copy(phase = CityPhase.PICK) }
            is OnboardingIntent.PickCity -> {
                app.chooseCity(intent.city, located = false)
                if (intent.searched) app.searchCity("")
                updateCity {
                    copy(
                        chosen = intent.city, choice = if (intent.searched) CityChoice.SEARCHED else CityChoice.PICKED,
                        searchOpen = searchOpen && !intent.searched, query = if (intent.searched) "" else query
                    )
                }
            }
            OnboardingIntent.ToggleCitySearch -> {
                app.searchCity("")
                updateCity { copy(searchOpen = !searchOpen, query = "") }
            }
            is OnboardingIntent.SearchCity -> {
                updateCity { copy(query = intent.text) }
                app.searchCity(intent.text)
            }
            is OnboardingIntent.PushAnswered -> {
                app.onboardingStep(OnboardingStep.PUSH, when (intent.granted) { true -> "on"; false -> "off"; null -> "later" })
                if (intent.granted != null) app.digestPromptAnswered(intent.granted, "onboarding") else app.digestPromptLater("onboarding")
                finish(state.value)
            }
        }
    }

    private fun updateCity(change: CityStep.() -> CityStep) = reduce { copy(city = city.change()) }

    private fun settle(change: CityStep.() -> CityStep) {
        locating?.cancel()
        locating = viewModelScope.launch {
            delay(locateHold - locateStarted.elapsedNow().inWholeMilliseconds)
            updateCity(change)
        }
    }

    private fun advance() {
        // «Далі» без вибору: лишається місто, яке вже стоїть, і стає ручним — головна вже не питатиме.
        if (state.value.step == OnboardingStep.CITY && state.value.city.chosen == null) {
            val kept = app.state.value.city.let { CityResult(it.name, it.latitude, it.longitude) }
            app.chooseCity(kept, located = false)
            updateCity { copy(chosen = kept, choice = CityChoice.KEPT) }
        }
        val current = state.value
        app.onboardingStep(current.step, current.answers().detail(current.step))
        val next = current.next
        if (next == null) return finish(current)
        reduce { copy(step = next) }
        if (next == OnboardingStep.PUSH) viewModelScope.launch {
            val digest = app.nextDigest()
            reduce { copy(digest = digest) }
        }
    }

    private fun finish(current: OnboardingState) = app.finishOnboarding(current.answers())

    // Артистів «показали» лише тоді, коли крок «Стежити» був на дорозі.
    private fun OnboardingState.answers() = OnboardingAnswers(
        purpose, interests, times, crowd, templates, seats, addressHidden, approve, often, organizer,
        artists = picked.values.toList(),
        artistsShown = if (OnboardingStep.FOLLOW in steps) artists.orEmpty().size.coerceAtMost(ONBOARDING_ARTISTS) else 0,
        districts = districts.filter { it.id in pickedDistricts },
        city = city.choice
    )

    private fun <T> List<T>.toggle(value: T) = if (value in this) this - value else this + value
}

/** Популярних артистів в онбордингу — стільки, щоб «Райони» вмістились на екран. */
internal const val ONBOARDING_ARTISTS = 8
