package app.poruch.data.events

import app.poruch.data.api.ApiClient
import app.poruch.domain.*
import io.ktor.http.HttpMethod
import kotlinx.serialization.json.*

internal class EventRpc(private val api: ApiClient, private val auth: AuthRepository) {
    val json get() = api.json

    /** PostgREST чекає тіло навіть у функції без аргументів. */
    private val noParams = JsonObject(emptyMap())

    /** [token] — ключ акаунта, якого вже нема в сесії; такий на 401 не оновлюємо: оновився б чужий. */
    suspend fun call(name: String, params: JsonObject = noParams, token: String? = null): JsonElement =
        if (token != null) api.request("/rest/v1/rpc/$name", HttpMethod.Post, params, token, reauthorizable = false)
        else api.request("/rest/v1/rpc/$name", HttpMethod.Post, params, auth.accessToken())

    suspend fun anonymous(name: String, params: JsonObject): JsonElement =
        api.request("/rest/v1/rpc/$name", HttpMethod.Post, params)

    suspend fun function(name: String, payload: JsonObject): JsonElement =
        api.request("/functions/v1/$name", HttpMethod.Post, payload)

    /** RPC — завжди POST, тож повтор після збою шлюзу дозволяємо явно лише читанню. */
    suspend fun read(name: String, params: JsonObject = noParams): JsonElement =
        api.request("/rest/v1/rpc/$name", HttpMethod.Post, params, auth.accessToken(), idempotent = true)

    suspend fun readText(name: String, params: JsonObject = noParams): String =
        api.requestText("/rest/v1/rpc/$name", HttpMethod.Post, params, auth.accessToken(), idempotent = true)

    suspend fun events(name: String, params: JsonObject = noParams): List<Event> =
        json.decodeFromString<List<EventDto>>(readText(name, params)).map { it.domain() }

    /** Гостю сервер відмовив би, тож не питаємо. */
    suspend fun people(name: String, params: JsonObject): List<Attendee> {
        if (auth.session.value == null) return emptyList()
        return json.decodeFromJsonElement<List<AttendeeDto>>(read(name, params)).map { it.domain() }
    }

    fun eventParams(id: String) = buildJsonObject { put("p_event_id", id) }
}

/** PostgREST: функції з такою сигнатурою нема — стара база (чи новий параметр до міграції), а не відмова. */
internal fun Throwable.isMissingFunction() = (this as? AppFailure)?.serverCode == "PGRST202"
