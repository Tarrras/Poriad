package app.poruch.android.feature.account

import app.poruch.domain.ArtistRadar
import app.poruch.domain.Follow
import app.poruch.shared.PersonState

data class FollowsState(
    val follows: List<Follow> = emptyList(),
    val fresh: Map<String, Int> = emptyMap(),
    val person: PersonState? = null,
    val radar: Map<String, ArtistRadar> = emptyMap(),
    val tripHome: String? = null
)

sealed interface FollowsIntent {
    data object Back : FollowsIntent
    data class Open(val follow: Follow) : FollowsIntent
    data class Unfollow(val follow: Follow) : FollowsIntent
    data class Go(val eventId: String) : FollowsIntent
    data object ClosePerson : FollowsIntent
    data class ToggleFollowPerson(val userId: String, val name: String) : FollowsIntent
}

sealed interface FollowsEffect {
    data object Back : FollowsEffect
    data object OpenMap : FollowsEffect
    data class OpenArtist(val id: String) : FollowsEffect
    data class OpenTrip(val home: String, val eventId: String) : FollowsEffect
}
