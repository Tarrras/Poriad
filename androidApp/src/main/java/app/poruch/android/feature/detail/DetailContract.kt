package app.poruch.android.feature.detail

import app.poruch.android.navigation.AuthReason
import app.poruch.domain.Artist
import app.poruch.domain.Shelter
import app.poruch.domain.Event
import app.poruch.domain.Offer
import app.poruch.domain.RatingTag
import app.poruch.domain.ReportReason
import app.poruch.shared.DetailScreenState

data class DetailState(
    val screen: DetailScreenState = DetailScreenState.Empty,
    val refreshing: Boolean = false,
    val confirmingCancel: Boolean = false,
    val confirmingPayTerms: Boolean = false,
    val reporting: ReportTarget? = null,
    val confirmingBlock: Boolean = false,
    val confirmingContact: Boolean = false,
    val seekingCompany: Boolean = false,
    val boughtPrompt: Boolean = false,
    val movingMeet: String? = null,
    val inviting: Boolean = false,
    val askingBirthDate: Boolean = false,
    // До повних деталей на екрані картка без медіа, і «Редагувати» з неї затерла б фото й відео події.
    val detailed: Boolean = false,
    // Штамп запису падає лише після тапу, а не коли картка з кешу змінюється повною подією. Гасить [DetailIntent.StampShown].
    val stampPending: Boolean = false,
    val sheet: CardSheet? = null
)

enum class ReportTarget { EVENT, ORGANIZER, PERSON }

sealed interface DetailIntent {
    data object Back : DetailIntent
    data object StampShown : DetailIntent
    data class PayTermsAnswered(val agreed: Boolean) : DetailIntent
    data class NotificationPermissionAnswered(val granted: Boolean) : DetailIntent
    data object Refresh : DetailIntent
    data class PickSession(val id: String) : DetailIntent
    data class OpenEvent(val id: String) : DetailIntent
    data class OpenSimilar(val id: String) : DetailIntent
    data object ShowAllSimilar : DetailIntent
    data class OpenArtist(val artist: Artist) : DetailIntent
    data class OpenShelter(val shelter: Shelter) : DetailIntent
    data class SeekCompany(val open: Boolean) : DetailIntent
    data class CreateCompanion(val meetAt: String, val note: String, val capacity: Int) : DetailIntent
    data class JoinCompanion(val id: String) : DetailIntent
    data object WantCompany : DetailIntent
    data object DropCompany : DetailIntent
    data class SayCompanyYes(val userId: String) : DetailIntent
    data object Reopen : DetailIntent
    data object ToggleFollowPlace : DetailIntent
    /** [from] — звідки стежать, для аналітики: "card" чи "lineup". */
    data class FollowArtist(val artist: Artist, val following: Boolean, val from: String) : DetailIntent
    data class ShowSheet(val sheet: CardSheet?) : DetailIntent
    data class ToggleFollowPerson(val userId: String, val name: String) : DetailIntent
    data object PrimaryAction : DetailIntent
    data object ToggleSaved : DetailIntent
    data object Share : DetailIntent
    data object AddToCalendar : DetailIntent
    data object OpenInMaps : DetailIntent
    data object OpenMap : DetailIntent
    data object OpenSource : DetailIntent
    data object Claim : DetailIntent
    data class OpenSeller(val offer: Offer, val from: String) : DetailIntent
    data object PromoCopied : DetailIntent
    data class BoughtPromptAnswered(val saved: Boolean, val ticket: Boolean = false) : DetailIntent
    data class ShowMeetTime(val from: String?) : DetailIntent
    data class MoveMeet(val meetAt: String) : DetailIntent
    data object Edit : DetailIntent
    data object Repeat : DetailIntent
    data class ConfirmCancel(val open: Boolean) : DetailIntent
    data class ShowReport(val target: ReportTarget?) : DetailIntent
    // Ціль їде всередині: шторка спершу закривається (і скидає [DetailState.reporting]), а вже потім шле це.
    data class SendReport(val target: ReportTarget, val reason: ReportReason, val details: String) : DetailIntent
    data class ConfirmBlock(val open: Boolean) : DetailIntent
    data object BlockOrganizer : DetailIntent
    data class ConfirmContact(val open: Boolean) : DetailIntent
    data object OpenContact : DetailIntent
    data object OpenChat : DetailIntent
    data class OpenQuestion(val askerId: String? = null) : DetailIntent
    data class OpenPerson(val userId: String) : DetailIntent
    data object ClosePerson : DetailIntent
    data class BlockPerson(val userId: String) : DetailIntent
    data class ReportPerson(val userId: String) : DetailIntent
    data class ApproveRequest(val userId: String) : DetailIntent
    data class DeclineRequest(val userId: String) : DetailIntent
    data object CancelEvent : DetailIntent
    data class Rate(val score: Int, val comment: String, val tags: List<RatingTag>, val follow: Boolean? = null) : DetailIntent
    data class DeclareBirthDate(val date: java.time.LocalDate?) : DetailIntent
    data object ThreadsPost : DetailIntent
}

sealed interface DetailEffect {
    data object Back : DetailEffect
    data class Edit(val id: String) : DetailEffect
    data class Repeat(val id: String) : DetailEffect
    data class RequireSignIn(val reason: AuthReason = AuthReason.GENERAL) : DetailEffect
    data object AskNotificationPermission : DetailEffect
    data class ShareEvent(val event: Event) : DetailEffect
    data class Invite(val event: Event, val link: String) : DetailEffect
    data class OpenCalendar(val event: Event) : DetailEffect
    data class OpenMaps(val event: Event) : DetailEffect
    data class OpenShelter(val shelter: Shelter) : DetailEffect
    data class ShareCompanion(val parent: Event, val companionId: String) : DetailEffect
    data class OpenLink(val url: String) : DetailEffect
    data class Claim(val id: String) : DetailEffect
    data class OpenMap(val id: String) : DetailEffect
    data class OpenChat(val id: String, val thread: String? = null) : DetailEffect
    data class OpenEvent(val id: String, val from: String? = null) : DetailEffect
    data object ShowMap : DetailEffect
    data class OpenArtist(val id: String) : DetailEffect
    data class ThreadsPost(val event: Event, val text: String) : DetailEffect
}
