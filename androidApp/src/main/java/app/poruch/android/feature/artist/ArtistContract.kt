package app.poruch.android.feature.artist

import app.poruch.domain.ArtistKind
import app.poruch.domain.Event

data class ArtistUiState(
    val id: String,
    val name: String = "",
    val kind: ArtistKind? = null,
    val events: List<Event> = emptyList(),
    val loading: Boolean = true,
    val following: Boolean = false,
    val waitlistedIds: List<String> = emptyList()
)

sealed interface ArtistIntent {
    data object Back : ArtistIntent
    data object ToggleFollow : ArtistIntent
    data class OpenEvent(val id: String) : ArtistIntent
    data object Reopen : ArtistIntent
}

sealed interface ArtistEffect {
    data object Back : ArtistEffect
    data class OpenEvent(val id: String) : ArtistEffect
}
