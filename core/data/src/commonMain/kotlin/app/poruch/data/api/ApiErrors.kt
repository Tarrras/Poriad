package app.poruch.data.api

import app.poruch.domain.*
import kotlinx.serialization.json.*

/**
 * Лише точні імена з `raise exception 'NAME'` (поле `message` PostgREST) і `error_code` GoTrue, не підрядки:
 * `"capacity" in body` колись робило з CAPACITY_BELOW_ATTENDANCE «Подія заповнена». [request] — «метод шлях» без id.
 */
internal fun apiFailure(status: Int, body: String, request: String): AppFailure {
    val parsed = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
    val name = parsed?.string("message")?.trim()?.uppercase()
    val authCode = parsed?.string("error_code")?.takeIf { it.isNotEmpty() } ?: parsed?.string("error")
    // Старі відповіді GoTrue без `error_code` несуть лише текст.
    val authText = (parsed?.string("msg")?.takeIf { it.isNotEmpty() } ?: parsed?.string("error_description")).orEmpty().lowercase()
    val named = SERVER_ERRORS[name] ?: AUTH_ERRORS[authCode] ?: when {
        "invalid login" in authText -> AppError.InvalidCredentials
        "email not confirmed" in authText -> AppError.EmailNotConfirmed
        "different from the old password" in authText -> AppError.SamePassword
        else -> null
    }
    val code = authCode?.takeIf { it.isNotEmpty() } ?: serverCode(parsed)
    // У звіт: ім'я з `raise exception` — константа, йому можна; вільний текст Postgres — ні, там значення.
    if (named == null && status != 401 && status != 429) {
        val constant = name?.takeIf { RAISED_NAME.matches(it) }
        PoruchLog.report("http", listOfNotNull(request, status.toString(), code, constant).joinToString(" "))
    }
    val error = named ?: when {
        status == 401 -> AppError.SessionRequired
        status == 403 -> AppError.NotOwner
        status == 429 -> AppError.TooManyAttempts
        status in 400..499 -> AppError.Rejected
        else -> AppError.ServiceUnavailable
    }
    return AppFailure(error, code)
}

private val RAISED_NAME = Regex("[A-Z][A-Z_]{2,40}")

private val SERVER_ERRORS: Map<String, AppError> = mapOf(
    "AUTH_REQUIRED" to AppError.SessionRequired,
    "AGE_REQUIRED" to AppError.AgeRequired,
    "TOO_YOUNG" to AppError.TooYoung,
    "TOO_OLD" to AppError.TooOld,
    "UNDERAGE" to AppError.Underage,
    "AGE_ALREADY_SET" to AppError.AgeAlreadySet,
    "ACCOUNT_RESTRICTED" to AppError.AccountRestricted,
    "BLOCKED" to AppError.Blocked,
    "TOO_MANY_REPORTS" to AppError.TooManyReports,
    "TOO_MANY_EVENTS" to AppError.TooManyEvents,
    "TOO_MANY_MESSAGES" to AppError.TooManyMessages,
    "TOO_MANY_JOINS" to AppError.TooManyAttempts,
    "TOO_MANY_MOVES" to AppError.TooManyAttempts,
    "INVALID_MESSAGE" to AppError.InvalidMessage,
    "PAYMENT_DETAILS" to AppError.PaymentDetails,
    "PAY_TERMS_REQUIRED" to AppError.PaymentTermsRequired,
    "INVALID_IMAGE" to AppError.ImageUploadFailed,
    "OBJECTIONABLE_CONTENT" to AppError.ObjectionableContent,
    "INVALID_IMAGE_URL" to AppError.ImageUploadFailed,
    "CHAT_CLOSED" to AppError.ChatClosed,
    "NOT_MEMBER" to AppError.NotMember,
    "INVALID_TITLE" to AppError.InvalidDraft(listOf(DraftField.TITLE)),
    "INVALID_DESCRIPTION" to AppError.InvalidDraft(listOf(DraftField.DESCRIPTION)),
    "INVALID_AGE_LIMIT" to AppError.InvalidDraft(listOf(DraftField.AGE_LIMITS)),
    "INVALID_CONTACT_URL" to AppError.InvalidDraft(listOf(DraftField.CONTACT_URL)),
    "INVALID_PRICE" to AppError.InvalidDraft(listOf(DraftField.PRICE)),
    "ORGANIZER_CANNOT_JOIN" to AppError.OrganizerCannotJoin,
    "ALREADY_MEMBER" to AppError.AlreadyMember,
    "EVENT_HAS_SPACE" to AppError.EventHasSpace,
    "EVENT_FULL" to AppError.EventFull,
    "CAPACITY_BELOW_ATTENDANCE" to AppError.CapacityBelowAttendance,
    "EVENT_CANCELLED" to AppError.EventCancelled,
    "EVENT_NOT_FOUND" to AppError.EventUnavailable,
    "NOT_ORGANIZER" to AppError.NotOwner,
    "COMPANION_UNAVAILABLE" to AppError.EventUnavailable,
    "COMPANION_LOCKED" to AppError.Rejected,
    "NOT_IN_COMPANY" to AppError.EventUnavailable,
    "TOO_MANY_INTENTS" to AppError.TooManyAttempts,
    "INVALID_INSTAGRAM" to AppError.Rejected,
    "INVALID_MEET_TIME" to AppError.InvalidDraft(listOf(DraftField.STARTS_AT)),
    "INVALID_CAPACITY" to AppError.InvalidDraft(listOf(DraftField.CAPACITY)),
    "INVALID_MEET_NOTE" to AppError.InvalidDraft(listOf(DraftField.DESCRIPTION)),
    "FOLLOW_UNAVAILABLE" to AppError.Rejected,
    "INVALID_FOLLOW" to AppError.Rejected,
    "TOO_MANY_FOLLOWS" to AppError.Rejected,
    "WALL_GONE" to AppError.WallGone,
    "DROP_GONE" to AppError.DropGone,
    "TOO_MANY_WALLS" to AppError.TooManyWalls,
    "WALL_TOO_FAR" to AppError.TooFarFromPlace,
    "NOT_PLACE_OWNER" to AppError.NotOwner,
    "WALL_INVALID" to AppError.Rejected
)

/** `error_code` GoTrue і `error` наших Edge Functions. */
private val AUTH_ERRORS: Map<String?, AppError> = mapOf(
    "invalid_credentials" to AppError.InvalidCredentials,
    // GoTrue з «Require current password when updating».
    "current_password_mismatch" to AppError.InvalidCredentials,
    "current_password_required" to AppError.InvalidCredentials,
    // Edge Function `delete-account`.
    "password" to AppError.InvalidCredentials,
    "paid_events" to AppError.PaidEventsActive,
    "email_not_confirmed" to AppError.EmailNotConfirmed,
    "same_password" to AppError.SamePassword,
    "over_request_rate_limit" to AppError.TooManyAttempts,
    "over_email_send_rate_limit" to AppError.TooManyAttempts,
    "flow_state_expired" to AppError.LinkExpired,
    "flow_state_not_found" to AppError.LinkExpired,
    "otp_expired" to AppError.LinkExpired
)

private fun serverCode(body: JsonObject?): String? = body?.get("code")?.jsonPrimitive?.contentOrNull

internal fun JsonObject.string(key: String) = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
