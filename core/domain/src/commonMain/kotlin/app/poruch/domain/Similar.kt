package app.poruch.domain

import kotlin.math.abs
import kotlin.time.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.toLocalDateTime

/** Заголовок рейки: той самий жанр цими днями чи все підряд того ж вечора (дня). */
enum class SimilarKind { GENRE, EVENING, DAY }

/** [id] — сеанс, найближчий до відкритої події, а не представник прокату. [same] — коли він збігається з нею вечором чи днем. */
data class SimilarPick(val id: String, val same: SimilarKind? = null)

/** [all] — скільки подій цього жанру на мапі міста; 0 — вести нікуди (мішаний вечір, інше місто, все вже на рейці). */
data class Similar(val kind: SimilarKind, val picks: List<SimilarPick>, val all: Int = 0)

/** Рейка «Схоже цими днями» на картці події ([docs/code/domain.md]). */
object SimilarRules {
    const val LIMIT = 8
    const val MIN = 2
    const val WINDOW_DAYS = 3

    /**
     * [home] — індекс міста [city]; подію з іншого міста (мапа, посилання) міряємо лише індексом [map] довкола неї, бо
     * чужі міста на картці не «схоже». Минула, скасована чи подія, що вже йде, рахує дні від [now].
     */
    fun pick(
        event: Event, city: HomeLocation, home: List<EventIndexEntry>, map: List<EventIndexEntry>, taste: Taste, now: Instant
    ): Similar? {
        val start = event.startInstant ?: return null
        val local = if (event.addressLocked) event.city == city.city else city.near(event.latitude, event.longitude)
        val pool = when {
            local -> home
            event.addressLocked -> return null
            else -> HomeLocation(event.city, event.latitude, event.longitude).let { here ->
                map.filter { it.located { latitude, longitude -> here.near(latitude, longitude) } == true }
            }
        }
        val zone = zoneOf(event.timeZone)
        val opened = start.toLocalDateTime(zone)
        val anchor = maxOf(start, now)
        val from = anchor.toLocalDateTime(zone)

        val near = pool.mapNotNull { entry ->
            if (event.id in entry.representedIds || entry.sessions.any { it.id == event.id }) return@mapNotNull null
            val sessions = entry.sessions.ifEmpty { listOf(EventSession(entry.id, entry.startsAt, entry.timeZone)) }
            sessions.mapNotNull { session ->
                val at = session.startInstant?.takeIf { it > now } ?: return@mapNotNull null
                val time = at.toLocalDateTime(zone)
                Candidate(session.id, entry.category, time, abs(from.date.daysUntil(time.date)), (at - anchor).absoluteValue.inWholeMinutes)
            }.filter { it.days <= WINDOW_DAYS }.minWithOrNull(Candidate.Nearest)
        }.sortedWith(Candidate.Nearest)

        val genre = near.filter { it.category == event.category }
        if (genre.size >= MIN) {
            val all = if (local && genre.size > LIMIT) pool.count { it.category == event.category } else 0
            return Similar(SimilarKind.GENRE, genre.take(LIMIT).map { SimilarPick(it.id, same(opened, it.at)) }, all)
        }
        // «Того ж вечора» — лише про день самої події: у минулої чи виставки, що триває, його вже нема.
        val kind = if (opened.evening) SimilarKind.EVENING else SimilarKind.DAY
        val same = near.filter { same(opened, it.at) == kind && (it.category == event.category || taste.curates(it.category)) }
        return if (same.size >= MIN) Similar(kind, same.take(LIMIT).map { SimilarPick(it.id, kind) }) else null
    }

    private fun same(opened: LocalDateTime, other: LocalDateTime): SimilarKind? = when {
        opened.date != other.date -> null
        opened.evening && other.evening -> SimilarKind.EVENING
        else -> SimilarKind.DAY
    }

    private val LocalDateTime.evening get() = hour >= TimeSlot.EVENING_FROM_HOUR

    private fun HomeLocation.near(latitude: Double, longitude: Double) = kmTo(latitude, longitude) <= HomeLocation.CITY_RADIUS_KM

    private class Candidate(val id: String, val category: EventCategory, val at: LocalDateTime, val days: Int, val minutes: Long) {
        companion object {
            val Nearest = compareBy<Candidate>({ it.days }, { it.minutes }, { it.id })
        }
    }
}
