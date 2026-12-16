package app.poruch.data.events

import app.poruch.domain.AppFailure
import app.poruch.domain.Attendee
import app.poruch.domain.EventRequests
import app.poruch.domain.JoinRequest
import app.poruch.domain.OrganizerStats
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal class SupabaseEventRequests(private val rpc: EventRpc) : EventRequests {

    override suspend fun joinRequests(id: String): List<Attendee> =
        rpc.people("event_requests", buildJsonObject { put("p_event_id", id); put("p_limit", QUEUE_LIMIT) })

    override suspend fun pendingRequests(): List<JoinRequest> = try {
        rpc.json.decodeFromJsonElement(
            kotlinx.serialization.builtins.ListSerializer(JoinRequestDto.serializer()),
            rpc.read("my_join_requests", buildJsonObject { put("p_limit", FEED_LIMIT) })
        ).map { it.domain() }
    } catch (e: AppFailure) {
        if (e.isMissingFunction()) emptyList() else throw e
    }

    override suspend fun organizerStats(): OrganizerStats = try {
        val stats = rpc.read("organizer_stats") as? JsonObject
        val queues = (stats?.get("events") as? JsonArray).orEmpty().mapNotNull { row ->
            val event = row as? JsonObject ?: return@mapNotNull null
            val queue = event["waitlist"]?.jsonPrimitive?.intOrNull ?: 0
            event["id"]?.jsonPrimitive?.contentOrNull?.takeIf { queue > 0 }?.let { it to queue }
        }.toMap()
        OrganizerStats(queues, stats?.get("followers")?.jsonPrimitive?.intOrNull ?: 0)
    } catch (e: AppFailure) {
        if (e.isMissingFunction()) OrganizerStats() else throw e
    }

    override suspend fun approveMember(eventId: String, userId: String) {
        rpc.call("approve_member", memberParams(eventId, userId))
    }

    override suspend fun declineMember(eventId: String, userId: String) {
        rpc.call("decline_member", memberParams(eventId, userId))
    }

    private fun memberParams(eventId: String, userId: String) =
        buildJsonObject { put("p_event_id", eventId); put("p_user_id", userId) }

    private companion object {
        const val QUEUE_LIMIT = 50
        const val FEED_LIMIT = 100
    }
}
