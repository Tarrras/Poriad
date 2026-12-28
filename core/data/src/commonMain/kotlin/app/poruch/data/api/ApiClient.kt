package app.poruch.data.api

import app.poruch.domain.*
import io.ktor.client.HttpClient
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

class ApiClient(private val client: HttpClient, private val baseUrl: String, private val key: String) {
    // `coerceInputValues`: null чи невідоме значення enum у полі з дефолтом бере дефолт, а не валить увесь список.
    val json = Json { ignoreUnknownKeys = true; isLenient = false; explicitNulls = false; coerceInputValues = true }

    var reauthorize: (suspend (rejected: String) -> String?)? = null

    suspend fun request(
        path: String,
        method: HttpMethod = HttpMethod.Get,
        payload: JsonElement? = null,
        token: String? = null,
        query: Map<String, String> = emptyMap(),
        prefer: String = "return=representation",
        idempotent: Boolean = method == HttpMethod.Get,
        reauthorizable: Boolean = true
    ): JsonElement {
        val text = requestText(path, method, payload, token, query, prefer, idempotent, reauthorizable)
        return try {
            if (text.isBlank()) JsonNull else json.parseToJsonElement(text)
        } catch (e: Exception) {
            PoruchLog.report("http", "${method.value} $path unreadable body", e)
            fail(AppError.Network)
        }
    }

    /** Без дерева: великі відповіді розбирають одразу в DTO (дерево плюс `toString()` для кешу коштували секунди). */
    suspend fun requestText(
        path: String,
        method: HttpMethod = HttpMethod.Get,
        payload: JsonElement? = null,
        token: String? = null,
        query: Map<String, String> = emptyMap(),
        prefer: String = "return=representation",
        // Запис не повторюємо: `join_event` із загубленою відповіддю вдруге дав би дубль.
        idempotent: Boolean = method == HttpMethod.Get,
        // false для чужого токена (акаунт уже вийшов) і для запитів зсередини м'ютекса сесії: refresh там — дедлок.
        reauthorizable: Boolean = true
    ): String {
        if (key.isBlank()) fail(AppError.NotConfigured)
        var retriesLeft = if (idempotent) RETRIES else 0
        var token = token
        var reauthorized = !reauthorizable
        while (true) {
            // У лог — лише шлях і статус: у тілі може бути пароль або токен.
            val started = TimeSource.Monotonic.markNow()
            val (status, text) = try {
                client.request(baseUrl.trimEnd('/') + path) {
                    this.method = method
                    header("apikey", key)
                    if (token != null) bearerAuth(token)
                    header("Prefer", prefer)
                    contentType(ContentType.Application.Json)
                    query.forEach { (k, v) -> parameter(k, v) }
                    if (payload != null) setBody(payload.toString())
                }.let { it.status to it.bodyAsText() }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                PoruchLog.e("http", e) { "${method.value} $path unreachable after ${started.elapsedNow().inWholeMilliseconds}ms" }
                if (retriesLeft-- > 0) { delay(RETRY_DELAY); continue }
                fail(AppError.Network)
            }
            PoruchLog.d("http") { "${method.value} $path → ${status.value} in ${started.elapsedNow().inWholeMilliseconds}ms" }
            if (status.value in TRANSIENT && retriesLeft-- > 0) {
                PoruchLog.w("http") { "${method.value} $path → ${status.value}, retrying once" }
                delay(RETRY_DELAY)
                continue
            }
            // Запис теж можна: 401 означає, що база його не бачила.
            if (status.value == 401 && token != null && !reauthorized) {
                reauthorized = true
                val fresh = try { reauthorize?.invoke(token) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                if (fresh != null && fresh != token) {
                    PoruchLog.w("http") { "${method.value} $path → 401, retrying with a refreshed token" }
                    token = fresh
                    continue
                }
            }
            if (!status.isSuccess()) {
                val failure = apiFailure(status.value, text, "${method.value} $path")
                PoruchLog.w("http") { "${method.value} $path failed: ${failure.error}" }
                throw failure
            }
            return text
        }
    }

    fun close() = client.close()

    private companion object {
        // Шлюз Supabase часом віддає 504 на щойно закрите з'єднання PostgREST. 500 — відповідь самої бази: не повторюємо.
        val TRANSIENT = setOf(502, 503, 504)
        const val RETRIES = 1
        // Розкид: після збою сервера телефони не мають повторити всі разом і покласти його знову.
        val RETRY_DELAY get() = Random.nextLong(200, 1000).milliseconds
    }
}
