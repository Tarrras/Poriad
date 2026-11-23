package app.poruch.data.account
import app.poruch.data.api.string
import app.poruch.data.api.ApiClient

import app.poruch.domain.*
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.parseQueryString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import kotlin.concurrent.Volatile
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.Clock

/**
 * У сховищі один JSON: поля сесії плюс verifier кожного PKCE-потоку (`pkce_signup`, `pkce_recovery`) — листи реєстрації
 * й відновлення можуть чекати одночасно. Перехопити `poriad://` може інший застосунок, але без verifier код не обміняти;
 * колбек із токенами у фрагменті не приймаємо (session fixation).
 */
class SupabaseAuthRepository(
    private val api: ApiClient,
    private val store: SecureSessionStore,
    private val scheme: String = "poriad"
): AuthRepository {
    private val callback = "$scheme://auth/callback"
    private val mutable = MutableStateFlow(readStored())
    override val session = mutable.asStateFlow()
    private val mutex = Mutex()

    init {
        api.reauthorize = ::refreshRejected
    }

    private fun stored(): JsonObject? = store.read()?.let { raw ->
        runCatching { api.json.parseToJsonElement(raw).jsonObject }.getOrElse { store.clear(); null }
    }
    private fun readStored(): UserSession? = stored()?.takeIf { it.string("access_token").isNotBlank() }?.let { value ->
        runCatching { decode(value) }.getOrElse { store.clear(); null }
    }
    private fun decode(value: JsonObject): UserSession {
        val uid = value["user"]?.jsonObject?.string("id") ?: value.string("user_id")
        require(uid.isNotBlank() && value.string("access_token").isNotBlank())
        // Строк — за годинником пристрою (`expires_in`), не серверний `expires_at`: годинник, що відстає чи спішить,
        // давав вічно «свіжий» мертвий токен або refresh на кожен запит. Збережена сесія вже несе наш `expires_at`.
        val expiresAt = value["expires_in"]?.jsonPrimitive?.longOrNull?.let { Clock.System.now().epochSeconds + it }
            ?: value["expires_at"]?.jsonPrimitive?.longOrNull ?: (Clock.System.now().epochSeconds + 3600)
        val token = value.string("access_token")
        val claims = claims(token)
        return UserSession(uid, token, value.string("refresh_token"), expiresAt, providers(claims), methods(claims))
    }
    @OptIn(ExperimentalEncodingApi::class)
    private fun claims(token: String): JsonObject? = runCatching {
        val payload = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(token.split('.')[1])
        api.json.parseToJsonElement(payload.decodeToString()).jsonObject
    }.getOrNull()
    private fun providers(claims: JsonObject?): Set<String> = runCatching {
        claims!!["app_metadata"]!!.jsonObject["providers"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet()
    }.getOrDefault(emptySet())
    private fun methods(claims: JsonObject?): Set<String> = runCatching {
        claims!!["amr"]!!.jsonArray.map { it.jsonObject.string("method") }.filter { it.isNotEmpty() }.toSet()
    }.getOrDefault(emptySet())
    /** Verifier-и інших потоків лишаються; [dropVerifier] — щойно обміняний. */
    private fun persist(value: JsonObject, dropVerifier: String? = null) {
        val session = decode(value)
        val pending = stored().orEmpty().filterKeys { it.startsWith(PKCE_PREFIX) && it != dropVerifier }
            .let { if (LEGACY_VERIFIER in it) it else it - LEGACY_FLOW }
        store.write(JsonObject(pending + buildJsonObject {
            put("user_id", session.userId); put("access_token", session.accessToken)
            put("refresh_token", session.refreshToken); put("expires_at", session.expiresAt)
        }).toString())
        mutable.value = session
    }
    private fun clearSession() { store.clear(); mutable.value = null }
    private fun rememberVerifier(verifier: String, flow: String) {
        val current = stored() ?: JsonObject(emptyMap())
        store.write(JsonObject(current + (PKCE_PREFIX + flow to JsonPrimitive(verifier))).toString())
    }
    private fun pkceParams(verifier: String) = buildJsonObject {
        put("code_challenge", Pkce.challenge(verifier)); put("code_challenge_method", "s256")
    }

    override suspend fun signIn(email: String, password: String) = mutex.withLock {
        val result = api.request("/auth/v1/token", HttpMethod.Post, buildJsonObject {
            put("email", email.trim()); put("password", password)
        }, query=mapOf("grant_type" to "password"))
        persist(result.jsonObject)
    }
    /** Сирий nonce, одноразовий: платформі йде лише його SHA-256. */
    @Volatile private var pendingNonce: String? = null

    override fun idTokenNonce(): String {
        val nonce = Pkce.newVerifier().also { pendingNonce = it }
        return Pkce.sha256(nonce.encodeToByteArray()).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
    override suspend fun signInWithIdToken(provider: IdProvider, idToken: String) = mutex.withLock {
        val nonce = pendingNonce ?: fail(AppError.Rejected)
        pendingNonce = null
        val result = api.request("/auth/v1/token", HttpMethod.Post, buildJsonObject {
            put("provider", provider.key); put("id_token", idToken); put("nonce", nonce)
        }, query=mapOf("grant_type" to "id_token"))
        persist(result.jsonObject)
    }
    override suspend fun sendCode(email: String) {
        // Як на сайті (`site/js/auth.js`): лист з кодом, без посилання й PKCE.
        api.request("/auth/v1/otp", HttpMethod.Post, buildJsonObject { put("email", email.trim()); put("create_user", true) })
    }
    override suspend fun verifyCode(email: String, code: String) = mutex.withLock {
        val result = try {
            api.request("/auth/v1/verify", HttpMethod.Post, buildJsonObject {
                put("type", "email"); put("email", email.trim()); put("token", code.trim())
            })
        } catch (e: AppFailure) {
            // GoTrue каже про хибний код так само, як про прострочене посилання (`otp_expired`).
            if (e.error is AppError.LinkExpired || e.error is AppError.NotOwner) fail(AppError.InvalidCode)
            throw e
        }
        persist(result.jsonObject)
    }
    override suspend fun signOut() {
        // Токен — до м'ютекса: з простроченим сервер відмовив би, і refresh-токен лишився б живим.
        val token = try { accessToken() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        mutex.withLock {
            try { if (token != null) api.request("/auth/v1/logout", HttpMethod.Post, token=token, query=mapOf("scope" to "local"), reauthorizable=false) }
            finally { clearSession() }
        }
    }
    override suspend fun accessToken(): String? = mutex.withLock {
        val session = mutable.value ?: return@withLock null
        if (session.expiresAt > Clock.System.now().epochSeconds + 60) return@withLock session.accessToken
        refresh(session)
    }
    /** Конкурентні 401 оновлюють сесію раз: уже замінений [rejected] — віддаємо новий токен. */
    private suspend fun refreshRejected(rejected: String): String? = mutex.withLock {
        val session = mutable.value ?: return@withLock null
        if (session.accessToken != rejected) return@withLock session.accessToken
        refresh(session)
    }
    /** Лише під [mutex]. */
    private suspend fun refresh(session: UserSession): String? = try {
        val result = api.request("/auth/v1/token", HttpMethod.Post, buildJsonObject { put("refresh_token", session.refreshToken) }, query=mapOf("grant_type" to "refresh_token"))
        persist(result.jsonObject)
        mutable.value?.accessToken
    } catch (e: AppFailure) {
        // Решта помилок може бути тимчасовою. Пуш-токен акаунта знімає shared: сесія зникла не через вихід.
        if (e.error is AppError.SessionRequired || e.error is AppError.InvalidCredentials || e.error is AppError.Rejected) {
            PoruchLog.w("auth") { "refresh refused (${e.error}), session dropped" }
            clearSession()
        }
        throw e
    }
    override suspend fun requestPasswordReset(email: String) = mutex.withLock {
        val verifier = Pkce.newVerifier()
        api.request("/auth/v1/recover", HttpMethod.Post, buildJsonObject {
            put("email", email.trim())
            pkceParams(verifier).forEach { (k, v) -> put(k, v) }
        }, query=mapOf("redirect_to" to callback))
        rememberVerifier(verifier, FLOW_RECOVERY)
    }
    override suspend fun updatePassword(password: String, current: String?) {
        api.request("/auth/v1/user", HttpMethod.Put, buildJsonObject {
            put("password",password); current?.let { put("current_password", it) }
        }, token=accessToken())
    }
    override suspend fun verifyPassword(password: String) {
        val token = accessToken() ?: fail(AppError.SessionRequired)
        val email = api.request("/auth/v1/user", token=token).jsonObject.string("email")
        if (email.isBlank()) fail(AppError.SessionRequired)
        // Окремий grant без persist.
        val proof = api.request("/auth/v1/token", HttpMethod.Post, buildJsonObject {
            put("email", email); put("password", password)
        }, query=mapOf("grant_type" to "password")).jsonObject.string("access_token")
        // Grant створив ще одну сесію: закриваємо лише її (`scope=local`; за замовчуванням logout глобальний).
        if (proof.isNotBlank()) try {
            api.request("/auth/v1/logout", HttpMethod.Post, token=proof, query=mapOf("scope" to "local"), reauthorizable=false)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { PoruchLog.w("auth") { "verification session not closed: ${e.asAppError()}" } }
    }
    override suspend fun deleteAccount(password: String?, appleAuthorizationCode: String?) {
        val token = accessToken() ?: fail(AppError.SessionRequired)
        try {
            api.request("/functions/v1/delete-account", HttpMethod.Post, buildJsonObject {
                password?.let { put("password", it) }
                appleAuthorizationCode?.let { put("apple_authorization_code", it) }
            }, token=token)
        } catch (e: AppFailure) {
            // Лише 401 чистить сесію: мережа чи 5xx лишають людину в акаунті, бо акаунт ще живий.
            if (e.error is AppError.SessionRequired) mutex.withLock { clearSession() }
            throw e
        }
        mutex.withLock { clearSession() }
    }
    /**
     * Лист не каже, якого він потоку, тож пробуємо verifier-и по черзі: чужий GoTrue відхиляє як `bad_code_verifier`,
     * не спалюючи код. Verifier-а нема — [AppError.LinkExpired]; жоден не підійшов — [AppError.LinkOnAnotherDevice].
     */
    override suspend fun handleCallback(url: String): Boolean = mutex.withLock {
        val parsed = Url(url)
        require(parsed.protocol.name == scheme && parsed.host == "auth" && parsed.encodedPath == "/callback")
        val code = parsed.parameters["code"] ?: run {
            // Implicit-колбек з токенами у фрагменті: чужий застосунок міг би підсунути свою сесію.
            if (parseQueryString(parsed.fragment)["access_token"] != null) fail(AppError.SessionRequired)
            parsed.parameters["error_description"]?.let {
                fail(if (parsed.parameters["error_code"]?.endsWith("_expired") == true) AppError.LinkExpired else AppError.Rejected)
            }
            fail(AppError.SessionRequired)
        }
        val pending = stored() ?: JsonObject(emptyMap())
        // Ключ verifier-а → чи це відновлення. `pkce_verifier` — однопотоковий формат старих збірок.
        val candidates = buildList {
            listOf(FLOW_RECOVERY, FLOW_SIGNUP).forEach { flow -> add(PKCE_PREFIX + flow to (flow == FLOW_RECOVERY)) }
            add(LEGACY_VERIFIER to (pending.string(LEGACY_FLOW) == FLOW_RECOVERY))
        }.filter { (key, _) -> pending.string(key).isNotBlank() }
        if (candidates.isEmpty()) fail(AppError.LinkExpired)
        for ((key, recovery) in candidates) {
            val result = try {
                api.request("/auth/v1/token", HttpMethod.Post, buildJsonObject {
                    put("auth_code", code); put("code_verifier", pending.string(key))
                }, query=mapOf("grant_type" to "pkce")).jsonObject
            } catch (e: AppFailure) {
                if (e.error is AppError.LinkExpired) throw e
                if (e.error is AppError.Rejected || e.error is AppError.NotOwner) continue
                throw e
            }
            persist(result, dropVerifier = key)
            return@withLock recovery
        }
        fail(AppError.LinkOnAnotherDevice)
    }

    private companion object {
        const val FLOW_SIGNUP = "signup"
        const val FLOW_RECOVERY = "recovery"
        const val PKCE_PREFIX = "pkce_"
        /** Однопотоковий формат. Ключі з [PKCE_PREFIX], тож [persist] їх теж переносить. */
        const val LEGACY_VERIFIER = "pkce_verifier"
        const val LEGACY_FLOW = "pkce_flow"
    }
}
