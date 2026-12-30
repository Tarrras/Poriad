package app.poruch.data.events

import app.poruch.domain.AppFailure
import app.poruch.domain.DigestAngle
import app.poruch.domain.DigestPeriod
import app.poruch.domain.DigestSet
import app.poruch.domain.EventCategory
import app.poruch.domain.PushPlatform
import app.poruch.domain.PushTokens
import app.poruch.domain.Zone
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Сервер без міграції пушів — тиша ([quiet]): застосунок і так працює на локальних сповіщеннях. */
internal class SupabasePushTokens(private val rpc: EventRpc) : PushTokens {
    /** `p_features` — які пуші ця збірка вміє показати; сервер шле лише їх. Старий сервер параметра не знає — без нього. */
    override suspend fun register(token: String, platform: PushPlatform) = quiet {
        try {
            rpc.call("register_push_token", buildJsonObject {
                put("p_token", token); put("p_platform", platform.key)
                putJsonArray("p_features") { add(COMPANION_DECISION); add(COMPANION); add(COMPANY); add(QUESTIONS); add(DECISION) }
            })
        } catch (e: AppFailure) {
            if (!e.isMissingFunction()) throw e
            rpc.call("register_push_token", buildJsonObject { put("p_token", token); put("p_platform", platform.key) })
        }
    }

    override suspend fun unregister(token: String, accessToken: String?) = quiet {
        rpc.call("unregister_push_token", buildJsonObject { put("p_token", token) }, accessToken)
    }

    override suspend fun release(token: String, userId: String) = quiet {
        rpc.anonymous("release_push_token", buildJsonObject { put("p_token", token); put("p_user_id", userId) })
    }

    /**
     * `p_trips` — цьому пристрою можна слати поїздку; сервер до `20261230120000_trip_digest` його не знає й шле дайджест
     * без поїздок. Ще старіший, до `20261222180000_digest_bells`, не знає й дзвоників: пристрій записуємо по-старому,
     * дайджест лишається локальним.
     */
    override suspend fun touchDevice(
        token: String, platform: PushPlatform, city: String?, interests: List<String>, slots: List<String>, bells: List<Int>, quiet: Boolean,
        trips: Boolean
    ): Boolean {
        suspend fun touch(extra: JsonObjectBuilder.() -> Unit) = rpc.call("touch_device", buildJsonObject {
            put("p_token", token); put("p_platform", platform.key); put("p_city", city)
            putJsonArray("p_interests") { interests.forEach { add(it) } }
            extra()
        })
        for (known in setOf(trips, false)) {
            try {
                val stored = touch {
                    putJsonArray("p_slots") { slots.forEach { add(it) } }
                    putJsonArray("p_bells") { bells.forEach { add(it) } }
                    put("p_quiet", quiet)
                    if (known) put("p_trips", true)
                }
                return (stored as? JsonPrimitive)?.booleanOrNull == true
            } catch (e: AppFailure) {
                if (!e.isMissingFunction()) throw e
            }
        }
        quiet { touch {} }
        return false
    }

    override suspend fun digestSet(id: String): DigestSet? {
        val json = try {
            rpc.anonymous("digest_set", buildJsonObject { put("p_id", id) }) as? JsonObject ?: return null
        } catch (e: AppFailure) {
            if (e.isMissingFunction()) return null else throw e
        }
        fun text(key: String) = (json[key] as? JsonPrimitive)?.contentOrNull
        return DigestSet(
            text("kind")?.let(DigestPeriod::parse) ?: return null,
            DigestAngle.entries.firstOrNull { it.key == text("angle") } ?: return null,
            text("genre")?.let(EventCategory::fromKey), text("lead"),
            (json["event_ids"] as? JsonArray)?.map { it.jsonPrimitive.content } ?: return null
        )
    }

    override suspend fun forgetDevice(token: String) = quiet {
        rpc.call("forget_device", buildJsonObject { put("p_token", token) })
    }

    override suspend fun setRadar(token: String, platform: PushPlatform, city: String?, artists: List<String>) = quiet {
        rpc.call("set_radar", buildJsonObject {
            put("p_token", token); put("p_platform", platform.key); put("p_city", city)
            putJsonArray("p_artists") { artists.forEach { add(it) } }
        })
    }

    override suspend fun forgetRadar(token: String) = quiet {
        rpc.call("forget_radar", buildJsonObject { put("p_token", token) })
    }

    override suspend fun setZones(token: String, platform: PushPlatform, city: String?, zones: List<Zone>) = quiet {
        rpc.call("set_zones", buildJsonObject {
            put("p_token", token); put("p_platform", platform.key); put("p_city", city)
            putJsonArray("p_districts") { zones.filterIsInstance<Zone.Area>().forEach { add(it.districtId) } }
            putJsonArray("p_circles") {
                zones.filterIsInstance<Zone.Circle>().forEach { addJsonObject { put("lat", it.latitude); put("lon", it.longitude); put("r", it.radiusM) } }
            }
        })
    }

    private companion object {
        const val COMPANION_DECISION = "companion_decision"
        const val COMPANION = "companion"
        const val COMPANY = "company"
        const val QUESTIONS = "questions"
        const val DECISION = "decision"
    }

    private suspend inline fun quiet(block: () -> Unit) {
        try { block() } catch (e: AppFailure) { if (!e.isMissingFunction()) throw e }
    }
}
