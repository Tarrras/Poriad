package app.poruch.domain

import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

enum class FollowKind(val key: String) {
    PLACE("place"), ORGANIZER("organizer"), ARTIST("artist");

    companion object {
        fun fromKey(key: String?): FollowKind? = entries.firstOrNull { it.key == key }
    }
}

data class Follow(
    val kind: FollowKind,
    val targetId: String,
    val name: String,
    val city: String = "",
    val address: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val avatarUrl: String? = null,
    val upcoming: Int = 0,
    val artistKind: ArtistKind? = null,
    val fresh: Int = 0
) {
    val place: Place?
        get() = if (kind == FollowKind.PLACE && latitude != null && longitude != null) {
            Place(targetId, name, city, address, latitude, longitude, upcoming)
        } else null
}

interface Follows {
    suspend fun mine(): List<Follow>
    suspend fun follow(kind: FollowKind, targetId: String)
    suspend fun unfollow(kind: FollowKind, targetId: String)

    suspend fun upcoming(): List<Event>

    suspend fun seen()
}

data class PlaceListing(
    val eventId: String,
    val placeId: String,
    val title: String,
    val startsAt: Instant,
    val endsAt: Instant,
    /** Коли рядок з'явився в базі (`events.created_at`), а не коли починається подія. */
    val createdAt: Instant
)

data class PlacePush(
    val total: Int,
    val placeCount: Int,
    val places: List<PlaceShare>,
    val eventIds: List<String>,
    val announced: Set<String>
)

data class PlaceShare(val placeId: String, val count: Int)

/**
 * `placePush`, `isNew` і `mayPushPlaces` застосунок не викликає: це виконуваний опис серверних
 * `private.notify_place_follows` і `private.followed_events`. Розбіжність ловлять [FollowRulesTest] і `supabase/tests/follows.sql`.
 */
object FollowRules {
    val PLACE_PUSH_INTERVAL = 24.hours

    const val PUSH_EVENTS = 3
    const val PUSH_PLACES = 5

    /** Ті самі зв'язки, що в `private.followed_events`. Збіглось кілька — найконкретніший: артист, організатор, заклад. */
    fun via(event: Event, follows: List<Follow>): Follow? = follows.filter {
        when (it.kind) {
            FollowKind.ARTIST -> event.artists.any { a -> a.id == it.targetId }
            FollowKind.ORGANIZER -> event.gathering?.organizerId == it.targetId
            FollowKind.PLACE -> event.listing?.placeId == it.targetId
        }
    }.minByOrNull { PRECEDENCE.indexOf(it.kind) }

    private val PRECEDENCE = listOf(FollowKind.ARTIST, FollowKind.ORGANIZER, FollowKind.PLACE)

    fun mayPushPlaces(lastPush: Instant?, now: Instant) = lastPush == null || now - lastPush >= PLACE_PUSH_INTERVAL

    fun isNew(listing: PlaceListing, followedAt: Instant, announced: Set<String>, now: Instant): Boolean =
        Event.isListed(listing.startsAt, listing.endsAt, listing.title, now) && listing.createdAt > followedAt && listing.eventId !in announced

    fun placePush(
        listings: List<PlaceListing>,
        followedAt: Map<String, Instant>,
        announced: Set<String>,
        lastPush: Instant?,
        hasDevice: Boolean,
        now: Instant
    ): PlacePush? {
        if (!hasDevice || !mayPushPlaces(lastPush, now)) return null
        val due = listings.filter { l -> followedAt[l.placeId]?.let { isNew(l, it, announced, now) } == true }
        val runs = due
            .groupBy { it.placeId to it.title.trim(' ').lowercase() }
            .map { (_, sessions) -> sessions.minWith(compareBy({ it.startsAt }, { it.eventId })) }
        if (runs.isEmpty()) return null
        val byPlace = runs.groupBy { it.placeId }.map { (id, list) -> Triple(id, list.size, list.minOf { it.startsAt }) }
            .sortedWith(compareBy({ -it.second }, { it.third }, { it.first }))
        return PlacePush(
            total = runs.size,
            placeCount = byPlace.size,
            places = byPlace.take(PUSH_PLACES).map { PlaceShare(it.first, it.second) },
            eventIds = runs.sortedWith(compareBy({ it.startsAt }, { it.eventId })).take(PUSH_EVENTS).map { it.eventId },
            announced = due.mapTo(mutableSetOf()) { it.eventId }
        )
    }

    /** Новини закладу беруться з афіші, а вона є лише в [HomeLocation.covered]: деінде «Стежити» обіцяло б те, чого не буде. */
    fun canFollowPlace(event: Event) = event.placeId != null && HomeLocation.covered.any { it.city == event.city }

    fun canFollowOrganizer(profile: Profile, isMe: Boolean) = !isMe && profile.organized > 0

    fun followOnRating(alreadyFollowing: Boolean, alreadyRated: Boolean) = alreadyFollowing || !alreadyRated
}
