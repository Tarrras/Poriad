package app.poruch.android.feature.onboarding

import app.poruch.domain.EventCategory
import app.poruch.domain.Crowd
import app.poruch.domain.District
import app.poruch.domain.PopularArtist
import app.poruch.domain.TimeSlot

enum class OnboardingStep { WELCOME, INTERESTS, TIMES, FOLLOW }

data class OnboardingState(
    val step: OnboardingStep = OnboardingStep.WELCOME,
    val interests: List<EventCategory> = emptyList(),
    val times: List<TimeSlot> = emptyList(),
    val crowd: Crowd = Crowd.ANY,
    val artists: List<PopularArtist>? = null,
    val followed: Set<String> = emptySet(),
    val query: String = "",
    val matches: List<PopularArtist>? = null,
    val picked: Map<String, PopularArtist> = emptyMap(),
    val districts: List<District> = emptyList(),
    val city: String = "",
    val followedDistricts: Set<Long> = emptySet(),
    val pickedDistricts: Set<Long> = emptySet()
) {
    // null — артисти ще їдуть (індикатор); порожньо чи збій — секції нема.
    val hasArtists get() = artists?.isEmpty() != true
    val steps: List<OnboardingStep>
        get() = OnboardingStep.entries.filter { it != OnboardingStep.FOLLOW || hasArtists || districts.isNotEmpty() }
    val followCount get() = picked.size + pickedDistricts.count { it !in followedDistricts }
    // Вітання — не питання, тому не рахується.
    val questionNumber get() = steps.count { it < step }
    val questionCount get() = steps.size - 1
    val isLast get() = steps.none { it > step }
    val next get() = steps.firstOrNull { it > step } ?: step
    val previous get() = steps.lastOrNull { it < step } ?: OnboardingStep.WELCOME
}

sealed interface OnboardingIntent {
    data object Next : OnboardingIntent
    data object Back : OnboardingIntent
    data object Skip : OnboardingIntent
    data class ToggleInterest(val category: EventCategory) : OnboardingIntent
    data class ToggleTime(val slot: TimeSlot) : OnboardingIntent
    data class PickCrowd(val crowd: Crowd) : OnboardingIntent
    data class SearchArtists(val text: String) : OnboardingIntent
    data class ToggleArtist(val artist: PopularArtist) : OnboardingIntent
    data class ToggleDistrict(val id: Long) : OnboardingIntent
}
