package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

internal class PushSync(
    private val push: PushTokens?,
    private val seenRequests: SeenRequestStore?,
    private val seenMessages: SeenRequestStore?,
    private val store: AppStore,
    private val pending: PendingUnregisterStore? = null,
    private val devices: DeviceTouchStore? = null,
    private val now: () -> Instant = { Clock.System.now() }
) {
    private var token: Pair<String, PushPlatform>? = null
    /** Реєстрація в дорозі: токен і вхід часто приходять одночасно. */
    private var registering: Pair<String, String?>? = null
    private var registeredFor: String? = null
    private var retrying: Job? = null
    /** Null — платформа ще не казала (фоновий процес): `last_seen` від нього зсуватись не має. */
    private var allowed: Boolean? = null
    private var quiet = false
    private var touching: Job? = null

    fun start() {
        store.scope.launch {
            store.state.map { listOf(it.city.name, it.city.custom, it.taste.interests, it.taste.times, it.digestBells, it.trips.home) }.distinctUntilChanged().collect { touch() }
        }
        store.scope.launch { store.state.map { Triple(radarCity(it), radarArtists(it), it.zones) }.distinctUntilChanged().collect { radar() } }
    }

    /** Пам'ять, а не диск: на старті шлемо знову, і так `updated_at` живий. */
    private var radarSent: RadarSent? = null

    private data class RadarSent(val token: String, val city: String?, val artists: List<String>, val zones: List<Zone>)
    private var radaring: Job? = null

    private fun radarArtists(state: AppState): List<String> =
        if (state.signedIn) emptyList() else state.library.follows.filter { it.kind == FollowKind.ARTIST }.map { it.targetId }.sorted()

    fun radar() {
        val allowed = allowed ?: return
        val tokens = push ?: return
        val (token, platform) = this.token ?: return
        if (radaring?.isActive == true) return
        if (!allowed) {
            if (radarSent == null) return
            radaring = store.scope.launch {
                if (attempt("radar forget") { tokens.forgetRadar(token) }) radarSent = null
                radaring = null
            }
            return
        }
        val state = store.value
        val next = RadarSent(token, radarCity(state), radarArtists(state), state.zones)
        if (next == radarSent) return
        radaring = store.scope.launch {
            val done = attempt("radar") {
                tokens.setRadar(token, platform, next.city, next.artists)
                tokens.setZones(token, platform, next.city, next.zones)
                radarSent = next
            }
            radaring = null
            if (done) radar()
        }
    }

    /** [quiet] — тихий дозвіл iOS: сповіщення лягає в Центр без банера. */
    fun notificationsAllowed(allowed: Boolean, quiet: Boolean = false) {
        this.allowed = allowed
        this.quiet = quiet
        touch()
        radar()
    }

    fun touch() {
        val allowed = allowed ?: return
        val tokens = push ?: return
        val devices = devices ?: return
        if (touching?.isActive == true) return
        val state = store.value
        val last = devices.last()
        if (!allowed || !state.digestEnabled) {
            last ?: return
            touching = store.scope.launch {
                attempt("forget") { tokens.forgetDevice(last.token); save(devices, null) }
            }
            return
        }
        // Дозвіл є, а токен ще їде: iOS реєструється в APNs уже після дозволу, і [tokenChanged] покличе знову.
        val (token, platform) = this.token ?: return
        val city = state.city.name.takeIf { name -> !state.city.custom && HomeLocation.covered.any { it.city == name } }
        val interests = state.taste.interests.filter { it != EventCategory.UNKNOWN }.map { it.key }.distinct().sorted()
        val slots = state.taste.times.map { it.key }.distinct().sorted()
        val bells = state.digestBells.map { it.stop }
        val next = DeviceTouch(token, city, interests, now().epochSeconds, slots, quiet, bells = bells, trips = city != null && state.trips.home == city)
        if (last != null && last.copy(at = next.at, served = false) == next && next.at - last.at < TOUCH_EVERY.inWholeSeconds) return
        touching = store.scope.launch {
            val done = attempt("touch") {
                // Новий токен (перевстановлення, ротація FCM): інакше старий рядок отримав би ще й свій пуш.
                if (last != null && last.token != token) tokens.forgetDevice(last.token)
                val stored = tokens.touchDevice(token, platform, city, interests, slots, bells, next.quiet, next.trips)
                // Без міста з п'яти сервер набору не складе.
                save(devices, next.copy(served = stored && city != null))
            }
            touching = null
            if (done) touch()
        }
    }

    private fun save(devices: DeviceTouchStore, touch: DeviceTouch?) {
        devices.save(touch)
        store.update { it.copy(digestServed = touch?.served == true) }
    }

    /** Null — набору нема чи не дочекались: «Підбірка» відкриється звичайною. */
    suspend fun digestSet(id: String): DigestSet? = try {
        withTimeoutOrNull(DIGEST_SET) { push?.digestSet(id) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        PoruchLog.w("push") { "digest set failed: ${e.asAppError()}" }; null
    }

    private suspend inline fun attempt(what: String, block: () -> Unit): Boolean = try {
        block(); PoruchLog.i("push") { "device $what" }; true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        PoruchLog.w("push") { "device $what failed: ${e.asAppError()}" }; false
    }

    fun tokenChanged(token: String, platform: PushPlatform) {
        if (this.token?.first == token && store.value.session.pushRegistered) return
        this.token = token to platform
        register()
        touch()
        radar()
    }

    fun register() {
        val (token, platform) = this.token ?: return
        val tokens = push ?: return
        val uid = store.value.session.userId ?: return
        if (registering == token to uid) return
        registering = token to uid
        store.scope.launch {
            try {
                tokens.register(token, platform)
                PoruchLog.i("push") { "registered ${platform.key} token" }
                registeredFor = uid
                // Сервер переписав власника токена: попередній акаунт його вже не тримає.
                if (pending?.read()?.token == token) pending.write(null)
                store.update { it.copy(session = it.session.copy(pushRegistered = true)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PoruchLog.w("push") { "register failed: ${e.asAppError()}" }
            } finally {
                if (registering == token to uid) registering = null
            }
        }
    }

    /** До виходу сесії: після нього RPC уже не знає, чий токен. Збій лишає токен у [pending]. */
    suspend fun unregister(session: UserSession?) {
        val (token, _) = this.token ?: return
        val tokens = push ?: return
        session ?: return
        registeredFor = null
        store.update { it.copy(session = it.session.copy(pushRegistered = false)) }
        try {
            tokens.unregister(token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            remember(token, session, e)
        }
    }

    /** Сесію відкликав сервер: пробуємо останнім ключем (він живий ще хвилину); не вийшло — [pending]. */
    fun accountLeft(session: UserSession) {
        val (token, _) = this.token ?: return
        val tokens = push ?: return
        if (registeredFor != session.userId) return
        registeredFor = null
        store.scope.launch {
            try {
                tokens.unregister(token, session.accessToken)
                PoruchLog.i("push") { "token released after the session was dropped" }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                remember(token, session, e)
            }
        }
    }

    /** Будь-який збій, і 401 теж: повтор іде без ключа сесії. */
    private fun remember(token: String, session: UserSession, e: Exception) {
        PoruchLog.w("push") { "unregister failed: ${e.asAppError()}, will retry" }
        pending?.write(PendingUnregister(token, session.userId))
    }

    fun retryPending() {
        val stored = pending ?: return
        val left = stored.read() ?: return
        val tokens = push ?: return
        if (retrying?.isActive == true) return
        // Той самий акаунт знову тут — токен знову його, знімати не можна.
        if (left.userId == store.value.session.userId) { stored.write(null); return }
        retrying = store.scope.launch {
            try {
                tokens.release(left.token, left.userId)
                PoruchLog.i("push") { "pending token released" }
                stored.write(null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = e.asAppError()
                PoruchLog.w("push") { "pending unregister failed: $error" }
                if (error == AppError.SessionRequired || error == AppError.Rejected) stored.write(null)
            }
        }
    }

    fun received(kind: String, key: String) {
        PoruchLog.i("push") { "received $kind" }
        when (kind) {
            "chat" -> seenMessages?.markSeen(setOf(key))
            "request" -> seenRequests?.markSeen(setOf(key))
        }
    }

    companion object {
        val TOUCH_EVERY = 12.hours
        val DIGEST_SET = 6.seconds
    }
}
