package app.poruch.domain

import kotlinx.coroutines.flow.StateFlow

interface SecureSessionStore {
    fun read(): String?
    fun write(value: String)
    fun clear()
}
/** [providers] — `app_metadata.providers` токена доступу, [methods] — його `amr`. Порожньо — невідомо. */
data class UserSession(
    val userId: String, val accessToken: String, val refreshToken: String, val expiresAt: Long,
    val providers: Set<String> = emptySet(), val methods: Set<String> = emptySet()
)

enum class IdProvider(val key: String) { GOOGLE("google"), APPLE("apple") }
interface AuthRepository {
    val session: StateFlow<UserSession?>
    suspend fun signIn(email: String, password: String)
    suspend fun sendCode(email: String)
    suspend fun verifyCode(email: String, code: String)
    /** SHA-256 (hex) нового nonce: його платформа передає Google чи Apple, а сирий лишається тут для [signInWithIdToken]. */
    fun idTokenNonce(): String
    suspend fun signInWithIdToken(provider: IdProvider, idToken: String)
    suspend fun signOut()
    suspend fun accessToken(): String?
    suspend fun requestPasswordReset(email: String)
    /** [current] — поточний пароль: з ним сервер сам перевіряє власника. Null — після відновлення з листа. */
    suspend fun updatePassword(password: String, current: String? = null)
    suspend fun handleCallback(url: String): Boolean
    suspend fun verifyPassword(password: String)
    /** Локальну сесію чистить лише після успіху або 401: мережевий збій лишає людину в акаунті, щоб могла повторити. */
    suspend fun deleteAccount(password: String?, appleAuthorizationCode: String?)
}

/** [adultConfirmedAt] — галочка «Мені вже є 18»: її не досить для подій з віком від 19 чи верхньою межею (`AGE_REQUIRED`). */
data class AccountFacts(
    val birthDate: String? = null, val status: AccountStatus = AccountStatus.ACTIVE, val adultConfirmedAt: String? = null
) {
    val ageDeclared get() = birthDate != null || adultConfirmedAt != null
    val restricted get() = status != AccountStatus.ACTIVE
}

/** Невідомий стан — [UNKNOWN], і це вже обмеження. */
enum class AccountStatus(val key: String) {
    ACTIVE("active"), LIMITED("limited"), BANNED("banned"), UNKNOWN("");

    companion object {
        fun fromKey(key: String?): AccountStatus = entries.firstOrNull { it != UNKNOWN && it.key == key } ?: UNKNOWN
    }
}

interface SafetyRepository {
    suspend fun account(): AccountFacts
    suspend fun declareBirthDate(date: String)
    suspend fun confirmAdult()
    suspend fun reportEvent(eventId: String, reason: ReportReason, details: String?)
    suspend fun reportUser(userId: String, reason: ReportReason, details: String?)
    suspend fun reportMessage(messageId: String, reason: ReportReason, details: String?)
    suspend fun block(userId: String)
    suspend fun unblock(userId: String)
    suspend fun blocked(): List<Attendee>
}
interface GeoSearchRepository { suspend fun search(query: String): List<CityResult> }

data class PlaceResult(
    val label: String,
    val detail: String,
    val city: String,
    val latitude: Double,
    val longitude: Double
)

interface AddressSearch {
    /** [latitude], [longitude] — пріоритет, а не фільтр. */
    suspend fun places(query: String, latitude: Double, longitude: Double): List<PlaceResult>

    suspend fun placeAt(latitude: Double, longitude: Double): PlaceResult?
}

interface TimeZoneLocator {
    suspend fun zoneAt(latitude: Double, longitude: Double): String?
}
interface PreferencesRepository {
    suspend fun interests(): List<EventCategory>
    suspend fun setInterests(categories: List<EventCategory>)
}

interface CreationIdentityStore {
    fun idFor(draft: EventDraft): String
    fun clear()
}
