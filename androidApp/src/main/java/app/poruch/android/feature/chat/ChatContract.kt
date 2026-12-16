package app.poruch.android.feature.chat

import app.poruch.domain.ChatRow
import app.poruch.domain.ChatMessage
import app.poruch.domain.Event
import app.poruch.domain.ReportReason
import app.poruch.shared.PersonState
import app.poruch.domain.Profile
import app.poruch.shared.PaymentStatus

data class ChatState(
    val eventId: String,
    val thread: String? = null,
    val askerName: String? = null,
    val title: String = "",
    /** Для корінця в шапці (день, година, фарба) і бейджа «Організатор». */
    val event: Event? = null,
    val members: Int = 0,
    val messages: List<ChatMessage> = emptyList(),
    /** Дні й серії від ядра (`ChatRules.rows`), від старих до нових. */
    val rows: List<ChatRow> = emptyList(),
    val loading: Boolean = true,
    val sending: Boolean = false,
    val available: Boolean = true,
    val offline: Boolean = false,
    val userId: String? = null,
    val organizer: Boolean = false,
    val readOnly: Boolean = false,
    val draft: String = "",
    val selected: ChatMessage? = null,
    val reporting: ChatMessage? = null,
    val deleting: ChatMessage? = null,
    val blocking: ChatMessage? = null,
    val person: PersonState? = null,
    val followedOrganizers: Set<String> = emptySet(),
    val canSendPaymentProof: Boolean = false,
    val proofs: Map<String, ByteArray> = emptyMap(),
    val missingProofs: Set<String> = emptySet(),
    val viewing: String? = null,
    val paymentStatus: PaymentStatus? = null,
    val price: Int? = null,
    val organizerProfile: Profile? = null,
    val repeatableDetails: String? = null,
    val mutating: Boolean = false
) {
    val personHasWritten get() = thread != null && messages.any { it.authorId == thread }
    val lastProofId get() = if (organizer && paymentStatus == PaymentStatus.PROOF_SENT) messages.lastOrNull { it.image != null && it.authorId == thread }?.id else null
    val showsPaymentBar get() = paymentStatus != null && (organizer || paymentStatus == PaymentStatus.PAID || messages.isNotEmpty())
    fun isMine(message: ChatMessage) = message.authorId == userId
    fun canDelete(message: ChatMessage) = organizer || isMine(message)
}

sealed interface ChatIntent {
    data object Back : ChatIntent
    data object OpenEvent : ChatIntent
    data class EditDraft(val text: String) : ChatIntent
    data object Send : ChatIntent
    data class Select(val message: ChatMessage?) : ChatIntent
    data class Copy(val message: ChatMessage) : ChatIntent
    data class ConfirmDelete(val message: ChatMessage?) : ChatIntent
    data class Delete(val id: String) : ChatIntent
    data class ShowReport(val message: ChatMessage?) : ChatIntent
    data class ConfirmBlock(val message: ChatMessage?) : ChatIntent
    data class Block(val userId: String) : ChatIntent
    data class OpenPerson(val userId: String) : ChatIntent
    data object ClosePerson : ChatIntent
    data class ToggleFollowPerson(val userId: String, val name: String) : ChatIntent
    // Ціль їде всередині: шторка спершу закривається (і скидає [ChatState.reporting]), а вже потім шле це.
    data class SendReport(val message: ChatMessage, val reason: ReportReason, val details: String) : ChatIntent
    // Уже JPEG без метаданих (Photo Picker).
    class SendProof(val jpeg: ByteArray) : ChatIntent
    data class ViewProof(val path: String?) : ChatIntent
    data object ConfirmPayment : ChatIntent
    data object DeclineRequest : ChatIntent
}

sealed interface ChatEffect {
    data object Back : ChatEffect
    data class OpenEvent(val id: String) : ChatEffect
    data class Copy(val text: String) : ChatEffect
}
