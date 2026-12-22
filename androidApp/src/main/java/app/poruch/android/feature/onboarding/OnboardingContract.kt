package app.poruch.android.feature.onboarding

import app.poruch.domain.CityChoice
import app.poruch.domain.CityResult
import app.poruch.domain.Crowd
import app.poruch.domain.District
import app.poruch.domain.EventCategory
import app.poruch.domain.Frequency
import app.poruch.domain.MeetupTemplate
import app.poruch.domain.OnboardingAnswers
import app.poruch.domain.OnboardingFlow
import app.poruch.domain.OnboardingStep
import app.poruch.domain.OrganizerKind
import app.poruch.domain.PopularArtist
import app.poruch.domain.Purpose
import app.poruch.domain.TimeSlot
import app.poruch.domain.WeekendDigest

data class OnboardingState(
    val step: OnboardingStep = OnboardingStep.WELCOME,
    val purpose: Purpose? = null,
    val askPush: Boolean = false,
    val interests: List<EventCategory> = emptyList(),
    val times: List<TimeSlot> = emptyList(),
    val crowd: Crowd = OnboardingAnswers.Initial.crowd,
    val artists: List<PopularArtist>? = null,
    val followed: Set<String> = emptySet(),
    val query: String = "",
    val matches: List<PopularArtist>? = null,
    val picked: Map<String, PopularArtist> = emptyMap(),
    val districts: List<District> = emptyList(),
    val followedDistricts: Set<Long> = emptySet(),
    val pickedDistricts: Set<Long> = emptySet(),
    val templates: List<MeetupTemplate> = emptyList(),
    val seats: Int = OnboardingAnswers.Initial.seats,
    val addressHidden: Boolean = OnboardingAnswers.Initial.addressHidden,
    val approve: Boolean = OnboardingAnswers.Initial.approve,
    val often: Frequency = OnboardingAnswers.Initial.often,
    val organizer: OrganizerKind = OnboardingAnswers.Initial.organizer,
    val city: CityStep = CityStep(),
    /** Найближчий дайджест обраного міста — перше сповіщення на кроці «Сповіщення». */
    val digest: WeekendDigest? = null
) {
    // null — артисти ще їдуть (індикатор); порожньо чи збій — секції нема.
    val hasArtists get() = artists?.isEmpty() != true
    val steps: List<OnboardingStep> get() = OnboardingFlow.steps(purpose, hasArtists || districts.isNotEmpty(), askPush)
    // Вітання — не крок: «Крок i з N» рахує від ролі.
    val position get() = steps.indexOf(step).coerceAtLeast(0)
    val total get() = steps.size - 1
    val isLast get() = step == steps.last()
    val next get() = steps.getOrNull(position + 1)
    val previous get() = steps.getOrNull(position - 1) ?: OnboardingStep.WELCOME
    val followCount get() = picked.size + pickedDistricts.count { it !in followedDistricts }
}

/** «Де шукаємо?»: питання (ASK), пошук положення (FINDING), знайдене місто (FOUND) чи вибір зі списку (PICK). */
enum class CityPhase { ASK, FINDING, FOUND, PICK }

/** Чому місто — зі списку: геолокацію не дозволили чи не вийшло визначити. */
enum class CityProblem { DENIED, FAILED }

data class CityStep(
    val phase: CityPhase = CityPhase.ASK,
    val problem: CityProblem? = null,
    val chosen: CityResult? = null,
    val choice: CityChoice? = null,
    val searchOpen: Boolean = false,
    val query: String = "",
    val suggestions: List<CityResult> = emptyList()
) {
    val asking get() = phase == CityPhase.ASK || phase == CityPhase.FINDING
}

sealed interface OnboardingIntent {
    data object Next : OnboardingIntent
    data object Back : OnboardingIntent
    data object Skip : OnboardingIntent
    data class AskPush(val ask: Boolean) : OnboardingIntent
    /** [delayMs] — квиток ролі встигає залитись фарбою до наступного кроку. */
    data class ChoosePurpose(val purpose: Purpose, val delayMs: Long) : OnboardingIntent
    data class ToggleInterest(val category: EventCategory) : OnboardingIntent
    data class ToggleTime(val slot: TimeSlot) : OnboardingIntent
    data class PickCrowd(val crowd: Crowd) : OnboardingIntent
    data class SearchArtists(val text: String) : OnboardingIntent
    data class ToggleArtist(val artist: PopularArtist) : OnboardingIntent
    data class ToggleDistrict(val id: Long) : OnboardingIntent
    data class ToggleTemplate(val template: MeetupTemplate) : OnboardingIntent
    data class PickSeats(val seats: Int) : OnboardingIntent
    data object ToggleAddressHidden : OnboardingIntent
    data object ToggleApprove : OnboardingIntent
    data class PickOften(val often: Frequency) : OnboardingIntent
    data class PickOrganizer(val kind: OrganizerKind) : OnboardingIntent
    /** [holdMs] — «Шукаємо…» на екрані не коротше, ніж стільки: інакше фаза блимає. */
    data class Locate(val holdMs: Long) : OnboardingIntent
    data class Located(val city: CityResult) : OnboardingIntent
    data class LocateFailed(val denied: Boolean) : OnboardingIntent
    data object PickCityMode : OnboardingIntent
    data class PickCity(val city: CityResult, val searched: Boolean) : OnboardingIntent
    data object ToggleCitySearch : OnboardingIntent
    data class SearchCity(val text: String) : OnboardingIntent
    /** Відповідь на системний дозвіл; null — «Не зараз». */
    data class PushAnswered(val granted: Boolean?) : OnboardingIntent
}
