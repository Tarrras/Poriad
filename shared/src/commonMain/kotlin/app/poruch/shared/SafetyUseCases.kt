package app.poruch.shared

import app.poruch.domain.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

internal class SafetyUseCases(
    private val safety: SafetyRepository?,
    private val store: AppStore,
    private val library: UserLibrary,
    private val reloader: Reloader
) {
    private fun repository() = safety ?: fail(AppError.ServiceUnavailable)
    private fun signedInRepository() = repository().also { if (!store.value.signedIn) fail(AppError.SessionRequired) }

    fun declareBirthDate(birthDate: String) = store.mutate {
        val repository = repository()
        val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
        val declared = runCatching { LocalDate.parse(birthDate) }.getOrElse { fail(AppError.Rejected) }
        if (!SafetyRules.isSignupAge(declared, today)) fail(AppError.Underage)
        repository.declareBirthDate(declared.toString())
        store.update {
            it.copy(
                library = it.library.copy(account = it.library.account.copy(birthDate = declared.toString())),
                session = it.session.copy(askBirthDate = false)
            )
        }
        store.tell(AppMessage.AGE_CONFIRMED)
        ageDeclared()
    }

    private fun ageDeclared() {
        library.consumePendingCompany()
        onAgeDeclared?.invoke()
    }

    var onAgeDeclared: (() -> Unit)? = null

    fun confirmAdult() = store.mutate { confirmed(tell = true) }

    suspend fun confirmed(tell: Boolean) {
        repository().confirmAdult()
        store.update {
            val account = it.library.account
            it.copy(
                library = it.library.copy(account = account.copy(adultConfirmedAt = account.adultConfirmedAt ?: Clock.System.now().toString())),
                session = it.session.copy(askBirthDate = false)
            )
        }
        if (tell) store.tell(AppMessage.AGE_CONFIRMED)
        ageDeclared()
    }

    fun reportEvent(eventId: String, reason: ReportReason, details: String?) = store.mutate {
        val repository = signedInRepository()
        PoruchLog.i("safety") { "report event ${eventId.shortId()} reason=${reason.key}" }
        repository.reportEvent(eventId, reason, details)
        store.tell(AppMessage.REPORT_SENT)
    }

    fun reportUser(userId: String, reason: ReportReason, details: String?) = store.mutate {
        val repository = signedInRepository()
        PoruchLog.i("safety") { "report user ${userId.shortId()} reason=${reason.key}" }
        repository.reportUser(userId, reason, details)
        store.tell(AppMessage.REPORT_SENT)
    }

    fun reportMessage(messageId: String, reason: ReportReason, details: String?) = store.mutate {
        val repository = signedInRepository()
        PoruchLog.i("safety") { "report message ${messageId.shortId()} reason=${reason.key}" }
        repository.reportMessage(messageId, reason, details)
        store.tell(AppMessage.REPORT_SENT)
    }

    fun blockUser(userId: String) = store.mutate {
        val repository = signedInRepository()
        PoruchLog.i("safety") { "block ${userId.shortId()}" }
        repository.block(userId)
        store.update { it.copy(person = null) }
        if (store.value.detail.event?.organizerId == userId) { library.dismiss(); reloader.lists() } else reloader.all()
        store.tell(AppMessage.USER_BLOCKED)
    }

    fun unblockUser(userId: String) = store.mutate {
        repository().unblock(userId)
        store.update { it.copy(library = it.library.copy(blocked = it.library.blocked.filterNot { person -> person.userId == userId })) }
        reloader.lists()
    }
}
