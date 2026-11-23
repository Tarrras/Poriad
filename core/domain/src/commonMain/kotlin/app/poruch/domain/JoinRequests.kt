package app.poruch.domain

data class JoinRequest(
    val eventId: String,
    val userId: String,
    val name: String,
    val avatarUrl: String?,
    val requestedAt: String
) {
    /** З часом запиту: відхилений і надісланий знову — новий запит. */
    val key get() = "$eventId:$userId:$requestedAt"
}

data class RequestAlert(val eventId: String, val eventTitle: String, val count: Int)

interface RequestNotifier {
    fun notify(alerts: List<RequestAlert>)
}

interface SeenRequestStore {
    fun seen(): Set<String>
    fun markSeen(keys: Set<String>)
}

object RequestRules {
    const val SEEN_CAPACITY = 500

    /** Запит без назви в [events] чекає наступного перечитування. Вимкнені — порожньо, але ключі варто позначити баченими. */
    fun alerts(requests: List<JoinRequest>, seen: Set<String>, events: List<Event>, enabled: Boolean): List<RequestAlert> {
        if (!enabled) return emptyList()
        val titles = events.associate { it.id to it.title }
        return requests.asSequence()
            .filter { it.key !in seen }
            .groupBy { it.eventId }
            .mapNotNull { (eventId, fresh) ->
                val title = titles[eventId] ?: return@mapNotNull null
                RequestAlert(eventId, title, fresh.size)
            }
    }

    fun pendingByEvent(requests: List<JoinRequest>): Map<String, Int> =
        requests.groupingBy { it.eventId }.eachCount()
}
