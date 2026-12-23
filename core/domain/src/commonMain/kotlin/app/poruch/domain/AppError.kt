package app.poruch.domain

sealed interface AppError {
    data object Network : AppError
    data object NotConfigured : AppError
    data object ServiceUnavailable : AppError
    data object Rejected : AppError
    data object TooManyAttempts : AppError

    data object SessionRequired : AppError
    data object InvalidCredentials : AppError
    data object EmailNotConfirmed : AppError
    data object LinkOnAnotherDevice : AppError
    data object LinkExpired : AppError
    data object InvalidCode : AppError
    data object NotOwner : AppError

    data object EventUnavailable : AppError
    data object EventCancelled : AppError
    data object EventFull : AppError
    data object AlreadyMember : AppError
    data object OrganizerCannotJoin : AppError
    data object EventHasSpace : AppError
    data object CapacityBelowAttendance : AppError
    data object ImageUploadFailed : AppError

    data object AgeRequired : AppError
    data object TooYoung : AppError
    data object TooOld : AppError
    /** Хто кого заблокував — навмисно не кажемо. */
    data object Blocked : AppError
    data object AccountRestricted : AppError
    data object AgeAlreadySet : AppError
    data object Underage : AppError
    data object TooManyReports : AppError
    data object TooManyEvents : AppError

    data object NotMember : AppError
    data object ChatClosed : AppError
    data object TooManyMessages : AppError
    data object InvalidMessage : AppError
    data object PaymentDetails : AppError
    data object PaymentTermsRequired : AppError
    data object PaidEventsActive : AppError
    data object ObjectionableContent : AppError

    data object WallGone : AppError
    data object DropGone : AppError
    data object TooManyWalls : AppError
    data object TooFarFromPlace : AppError

    data class InvalidDraft(val fields: List<DraftField>) : AppError
    data object InvalidEmail : AppError
    data object InvalidName : AppError
    data object WeakPassword : AppError
    data object SamePassword : AppError
}

enum class DraftField(val part: DraftPart) {
    TITLE(DraftPart.ABOUT), DESCRIPTION(DraftPart.ABOUT), CATEGORY(DraftPart.ABOUT), IMAGE_URL(DraftPart.ABOUT),
    ADDRESS(DraftPart.PLACE), LOCATION(DraftPart.PLACE),
    STARTS_AT(DraftPart.WHEN), ENDS_AT(DraftPart.WHEN), TIME_ZONE(DraftPart.WHEN),
    CAPACITY(DraftPart.SEATS), AGE_LIMITS(DraftPart.SEATS), CONTACT_URL(DraftPart.SEATS), PRICE(DraftPart.SEATS)
}

class AppFailure(
    val error: AppError,
    /** Людині не показується. `PGRST202` — функції нема: так відрізняємо стару базу від відмови. */
    val serverCode: String? = null
) : Exception(error.toString())

/** Чужий виняток — баг: іде в звіт про збій зі своїм стеком. Мережу й відмови сервера `ApiClient` уже переклав в [AppFailure]. */
fun Throwable.asAppError(): AppError = (this as? AppFailure)?.error ?: run {
    PoruchLog.report("unexpected", this::class.simpleName ?: "Throwable", this)
    AppError.ServiceUnavailable
}

fun fail(error: AppError): Nothing = throw AppFailure(error)
