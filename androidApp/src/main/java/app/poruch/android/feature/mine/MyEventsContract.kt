package app.poruch.android.feature.mine

import app.poruch.domain.Event
import app.poruch.domain.JoinRequest
import app.poruch.domain.MyEventsTab
import app.poruch.domain.RatingTag
import app.poruch.domain.SavedTrip
import app.poruch.shared.MyEventsScreenState

data class MyEventsState(
    val screen: MyEventsScreenState = MyEventsScreenState.Empty,
    val tab: MyEventsTab = MyEventsTab.GOING,
    val refreshing: Boolean = false,
    val allPast: Boolean = false,
    val rating: Event? = null,
    // Розріз уже обрано — людиною чи першою дошкою: далі дошка його не перемикає.
    val tabChosen: Boolean = false,
    val beforeTickets: MyEventsTab = MyEventsTab.GOING,
    val declining: JoinRequest? = null,
    val trips: List<MineTrip> = emptyList()
)

/** [remindsAt] — коли нагадаємо; null — не обіцяємо. */
data class MineTrip(val saved: SavedTrip, val remindsAt: Long?)

sealed interface MyEventsIntent {
    data class PickTab(val tab: MyEventsTab) : MyEventsIntent
    data object ToggleTickets : MyEventsIntent
    data object Refresh : MyEventsIntent
    data class OpenEvent(val id: String) : MyEventsIntent
    data class OpenTrip(val trip: SavedTrip) : MyEventsIntent
    data class OpenChat(val id: String, val thread: String? = null) : MyEventsIntent
    data object FindNearby : MyEventsIntent
    data object ShowAllPast : MyEventsIntent
    data class StartRating(val event: Event) : MyEventsIntent
    data object DismissRating : MyEventsIntent
    data class Rate(val id: String, val score: Int, val comment: String, val tags: List<RatingTag>, val follow: Boolean?) : MyEventsIntent
    data class Approve(val eventId: String, val userId: String) : MyEventsIntent
    data class Decline(val request: JoinRequest) : MyEventsIntent
    data object UndoDecline : MyEventsIntent
    data class Unsave(val id: String) : MyEventsIntent
    data object SignIn : MyEventsIntent
    data object CreateEvent : MyEventsIntent
    data class Repeat(val event: Event) : MyEventsIntent
    data class ThreadsPost(val event: Event) : MyEventsIntent
    data class Share(val event: Event) : MyEventsIntent
}

sealed interface MyEventsEffect {
    data class OpenDetail(val id: String) : MyEventsEffect
    data class OpenTrip(val home: String, val id: String) : MyEventsEffect
    data class OpenChat(val id: String, val thread: String? = null) : MyEventsEffect
    data object OpenMap : MyEventsEffect
    data object SignIn : MyEventsEffect
    data object CreateEvent : MyEventsEffect
    data class Repeat(val id: String) : MyEventsEffect
    data class ThreadsPost(val event: Event, val text: String) : MyEventsEffect
    data class Invite(val event: Event, val link: String) : MyEventsEffect
}
