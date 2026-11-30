package app.poruch.domain

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Викликати після [DuplicateEvents.fold], інакше той самий сеанс від двох продавців стане двома сеансами прокату. */
object EventSeries {

    /** Представник — найраніший сеанс, а закріплений ([EventIndexEntry.pinned]) — сам: пін і промокод стоять на конкретному вечорі. */
    fun fold(events: List<EventIndexEntry>): List<EventIndexEntry> {
        if (events.size < 2) return events

        val groups = LinkedHashMap<Long, MutableList<EventIndexEntry>>()
        for (event in events) {
            val place = event.seriesPlace() ?: continue
            groups.getOrPut(place) { mutableListOf() } += event
        }
        if (groups.values.none { it.size > 1 }) return events

        val primaries = HashMap<String, EventIndexEntry>()
        val absorbed = HashSet<String>()
        for (bucket in groups.values) {
            if (bucket.size == 1) continue
            for (run in bucket.runs()) {
                if (run.size == 1) continue
                val ordered = run.sortedWith(compareBy({ it.startsAtInstant() }, { it.id }))
                val primary = ordered.firstOrNull { it.pinned } ?: ordered.first()
                // Кінопрокат сервер віддає вже зібраним (`sessions`), тож сеанси не губимо, а зводимо.
                primaries[primary.id] = primary.copy(
                    sessions = ordered.flatMap { it.sessions.ifEmpty { listOf(EventSession(it.id, it.startsAt, it.timeZone)) } }
                        .distinctBy { it.id }
                        .sortedWith(compareBy({ it.startInstant?.epochSeconds ?: Long.MAX_VALUE }, { it.id })))
                ordered.forEach { if (it.id != primary.id) absorbed += it.id }
            }
        }
        if (primaries.isEmpty()) return events
        return events.mapNotNull { event ->
            when {
                event.id in absorbed -> null
                else -> primaries[event.id] ?: event
            }
        }
    }

    /**
     * Скасованого сеансу в індексі нема, тож його прокат шукаємо за ключем [fold]. Лише з поточного індексу: під фільтром
     * «Сьогодні» — сьогоднішні сеанси.
     */
    fun sessionsOf(event: Event, index: List<EventIndexEntry>): List<EventSession> {
        val own = EventSession(event.id, event.startsAt, event.timeZone, cancelled = event.isCancelled)
        index.firstOrNull { run -> run.sessions.any { it.id == event.id } }?.let { run ->
            return run.sessions.map { if (it.id == event.id) own else it }
        }
        val target = event.asIndexEntry()
        if (target.isCommunity || target.startsAtInstant() == null) return emptyList()
        val tokens = with(DuplicateEvents) { target.title.tokens() }
        if (tokens.isEmpty()) return emptyList()
        val place = MapPins.placeOf(target) ?: return emptyList()
        val siblings = index.filter { entry ->
            entry.id != event.id && !entry.isCommunity && MapPins.placeOf(entry) == place &&
                with(DuplicateEvents) { entry.title.tokens() } == tokens
        }.flatMap { entry ->
            entry.sessions.ifEmpty { listOf(EventSession(entry.id, entry.startsAt, entry.timeZone)) }
        }
        if (siblings.isEmpty()) return emptyList()
        return (siblings + own).distinctBy { it.id }
            .sortedWith(compareBy({ it.startInstant?.epochSeconds ?: Long.MAX_VALUE }, { it.id }))
    }

    /** День у поясі сеансу, а не в UTC. */
    fun otherDays(sessions: List<EventSession>): Int {
        if (sessions.size < 2) return 0
        val days = sessions.mapNotNullTo(HashSet()) { session ->
            runCatching {
                Instant.parse(session.startsAt).toLocalDateTime(TimeZone.of(session.timeZone)).date
            }.getOrNull()
        }
        return maxOf(days.size - 1, 0)
    }

    private fun EventIndexEntry.seriesPlace(): Long? {
        if (isCommunity) return null
        if (startsAtInstant() == null) return null
        val place = MapPins.placeOf(this) ?: return null
        return place.latitude * 1_000_003L + place.longitude
    }

    private fun EventIndexEntry.startsAtInstant(): Long? =
        runCatching { Instant.parse(startsAt) }.getOrNull()?.epochSeconds

    /**
     * За точним збігом зведеної назви. Порога схожості навмисно нема: вкладеність зліпила б «Feels Garden Beer #9» і
     * «O.Torvald на Feels Garden Beer #9».
     */
    private fun List<EventIndexEntry>.runs(): List<List<EventIndexEntry>> {
        val runs = LinkedHashMap<Set<String>, MutableList<EventIndexEntry>>()
        val alone = mutableListOf<List<EventIndexEntry>>()
        for (event in sortedBy { it.id }) {
            val tokens = with(DuplicateEvents) { event.title.tokens() }
            if (tokens.isEmpty()) alone += listOf(event)
            else runs.getOrPut(tokens) { mutableListOf() } += event
        }
        return runs.values.toList() + alone
    }
}
