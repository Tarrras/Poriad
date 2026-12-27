package app.poruch.data.events

import app.poruch.domain.*
import kotlinx.serialization.json.*

/** Старий сервер без поїздок — не помилка: null і порожня звірка. */
internal class SupabaseTrips(private val rpc: EventRpc) : TripRepository {
    override suspend fun trips(home: String, interests: List<String>): TripBoard? = optional {
        val params = buildJsonObject { put("p_home", home); put("p_interests", JsonArray(interests.map(::JsonPrimitive))) }
        rpc.json.decodeFromString<TripBoardDto>(rpc.readText("trips", params)).domain(rpc.json)
    }

    override suspend fun trip(home: String, eventId: String): Trip? = optional {
        val params = buildJsonObject { put("p_home", home); put("p_event_id", eventId) }
        rpc.json.decodeFromJsonElement<TripDto?>(rpc.read("trip", params))?.domain()
    }

    override suspend fun check(trips: List<SavedTrip>): Map<String, TripState> = optional {
        // Сервер приймає не більше CHECK_LIMIT і вимагає всі поля.
        trips.mapNotNull(::question).chunked(CHECK_LIMIT).flatMap { chunk ->
            val answer = rpc.read("check_trips", buildJsonObject { put("p_trips", JsonArray(chunk)) })
            rpc.json.decodeFromJsonElement<List<TripStateDto>>(answer)
        }.associate { answer ->
            answer.id to (TripState.entries.firstOrNull { it.name.equals(answer.state, ignoreCase = true) } ?: TripState.UNKNOWN)
        }
    } ?: emptyMap()

    private fun question(saved: SavedTrip): JsonObject? {
        val back = saved.chosenBack?.run ?: return null
        val trip = saved.trip
        return buildJsonObject {
            put("id", trip.event.id); put("starts_at", trip.event.startsAt)
            put("home", trip.home.city); put("city", trip.city.city)
            put("out_departs", trip.out.departsAt); put("out_arrives", trip.out.arrivesAt)
            put("back_departs", back.departsAt); put("back_arrives", back.arrivesAt)
        }
    }

    private inline fun <T> optional(block: () -> T): T? = try {
        block()
    } catch (e: AppFailure) {
        if (!e.isMissingFunction()) throw e
        null
    }

    private companion object {
        const val CHECK_LIMIT = 20
    }
}
