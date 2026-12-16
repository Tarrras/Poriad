package app.poruch.data.events

import app.poruch.domain.EventCategory
import app.poruch.domain.DiscoveryPage
import app.poruch.domain.EventIndexEntry
import app.poruch.domain.EventOrigin
import app.poruch.domain.EventSession
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/** Відповідь `public.discover_events`. Індекс — масив кортежів: назви полів важили більше за значення. */
@Serializable
internal data class DiscoveryEnvelope(
    val total: Int = 0,
    val truncated: Boolean = false,
    val index: List<JsonArray> = emptyList(),
    val cards: List<EventDto> = emptyList()
) {
    fun domain() = DiscoveryPage(
        index = index.mapNotNull { it.indexEntry() },
        total = total,
        truncated = truncated,
        cards = cards.map { it.domain() }
    )
}

/** Мусить збігатися з порядком `jsonb_build_array` у `discover_events` (з міграції `20260911070031`). */
private object Column {
    const val ID = 0
    const val LATITUDE = 1
    const val LONGITUDE = 2
    const val CATEGORY = 3
    const val STARTS_AT = 4
    const val TIME_ZONE = 5
    const val TITLE = 6
    const val ORIGIN = 7
    const val SOURCE = 8
    const val CAPACITY = 9
    const val ATTENDEE_COUNT = 10
    const val COMPANY_COUNT = 11
    const val PLACE = 12
    /** `[[id, starts_at], …]` за часом, включно з власним. */
    const val SESSIONS = 13
    /** `1` — закріплена. */
    const val PINNED = 14
    /** Щабель видачі: 0 — закріплена, 1 — від організатора, 2 — афіша (`20261205120000_feed_tiers`). */
    const val TIER = 15
    /** Тривалість у хвилинах (`20261216120000_index_minutes`): кінець для «Встигнути з» на мапі. */
    const val MINUTES = 16
    /** 1 — вільний вхід (`20261216130000_index_free`); null — ні або старий сервер. */
    const val FREE = 17
    /** Обов'язкові позиції; новіших (з 11) старий сервер не шле. */
    const val WIDTH = 11
}

private fun JsonArray.indexEntry(): EventIndexEntry? {
    if (size < Column.WIDTH) return null
    val id = text(Column.ID) ?: return null
    // Обидві або жодної: без координат подія лишається в стрічці, але не на мапі.
    val latitude = number(Column.LATITUDE)
    val longitude = number(Column.LONGITUDE)?.takeIf { latitude != null }
    val pinned = int(Column.PINNED) == 1
    return EventIndexEntry(
        id = id,
        latitude = latitude?.takeIf { longitude != null },
        longitude = longitude,
        category = EventCategory.fromKey(text(Column.CATEGORY)),
        startsAt = text(Column.STARTS_AT).orEmpty(),
        timeZone = text(Column.TIME_ZONE).orEmpty(),
        title = text(Column.TITLE).orEmpty(),
        origin = EventOrigin.fromKey(text(Column.ORIGIN)),
        source = text(Column.SOURCE),
        capacity = int(Column.CAPACITY),
        attendeeCount = int(Column.ATTENDEE_COUNT) ?: 0,
        companyCount = int(Column.COMPANY_COUNT) ?: 0,
        place = text(Column.PLACE),
        sessions = sessions(text(Column.TIME_ZONE).orEmpty()),
        pinned = pinned,
        tier = int(Column.TIER) ?: if (pinned) 0 else EventIndexEntry.LISTING_TIER,
        minutes = int(Column.MINUTES),
        free = int(Column.FREE) == 1
    )
}

/** Один сеанс — прокату нема, як після `EventSeries.fold`. */
private fun JsonArray.sessions(timeZone: String): List<EventSession> {
    val runs = getOrNull(Column.SESSIONS) as? JsonArray ?: return emptyList()
    val sessions = runs.mapNotNull { pair ->
        val session = pair as? JsonArray ?: return@mapNotNull null
        val id = session.text(0) ?: return@mapNotNull null
        EventSession(id, session.text(1) ?: return@mapNotNull null, timeZone)
    }
    return sessions.takeIf { it.size > 1 }.orEmpty()
}

private fun JsonArray.at(position: Int) =
    getOrNull(position)?.takeIf { it != JsonNull } as? JsonPrimitive

private fun JsonArray.text(position: Int) = at(position)?.contentOrNull
private fun JsonArray.number(position: Int) = at(position)?.doubleOrNull
private fun JsonArray.int(position: Int) = at(position)?.intOrNull
