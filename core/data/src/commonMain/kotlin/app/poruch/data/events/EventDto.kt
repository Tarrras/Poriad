package app.poruch.data.events

import app.poruch.domain.RefundPolicy
import app.poruch.domain.Artist
import app.poruch.domain.ArtistHit
import app.poruch.domain.ArtistRadar
import app.poruch.domain.PopularArtist
import app.poruch.domain.RadarCity
import app.poruch.domain.RadarEvent
import app.poruch.domain.ArtistKind
import app.poruch.domain.ArtistRole
import app.poruch.domain.EventCategory
import app.poruch.domain.EventMedia
import app.poruch.domain.MediaKind
import app.poruch.domain.CompanionCard
import app.poruch.domain.CompanionParent
import app.poruch.domain.CompanyPerson
import app.poruch.domain.CompanyTeaser
import app.poruch.domain.District
import app.poruch.domain.Event
import app.poruch.domain.EventOrigin
import app.poruch.domain.EventStatus
import app.poruch.domain.Follow
import app.poruch.domain.FollowKind
import app.poruch.domain.Gathering
import app.poruch.domain.GatherGoal
import app.poruch.domain.GatherState
import app.poruch.domain.ImportStatus
import app.poruch.domain.Listing
import app.poruch.domain.ListingState
import app.poruch.domain.Offer
import app.poruch.domain.Membership
import app.poruch.domain.PendingMeet
import app.poruch.domain.Place
import app.poruch.domain.PlaceCard
import app.poruch.domain.Curfew
import app.poruch.domain.EventSafety
import app.poruch.domain.Shelter
import app.poruch.domain.ShelterKind
import app.poruch.domain.SafetyRules
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

/**
 * Рядок `public.event_result`. Кожне нове поле — лише з дефолтом: `jsonb_strip_nulls` прибирає порожні поля, а старий
 * сервер і кеш у SQLite їх не знають; обов'язкове поле валило розбір усієї відповіді через один рядок.
 */
@Serializable
internal data class EventDto(
    val id: String, val title: String,
    val description: String = "",
    val blurb: String? = null,
    val pitch: String? = null,
    val category: String,
    val city: String, val address: String,
    @SerialName("organizer_id") val organizerId: String? = null,
    @SerialName("organizer_name") val organizerName: String = "",
    @SerialName("starts_at") val startsAt: String,
    @SerialName("ends_at") val endsAt: String,
    @SerialName("time_zone") val timeZone: String,
    val status: String, val latitude: Double, val longitude: Double,
    val capacity: Int? = null,
    @SerialName("attendee_count") val attendeeCount: Int = 0,
    val joined: Boolean = false,
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("min_age") val minAge: Int = SafetyRules.MIN_SIGNUP_AGE,
    @SerialName("max_age") val maxAge: Int? = null,
    @SerialName("approval_required") val approvalRequired: Boolean = false,
    val membership: String = Membership.NONE.key,
    val origin: String = EventOrigin.COMMUNITY.key,
    @SerialName("source_name") val sourceName: String? = null,
    @SerialName("canonical_url") val canonicalUrl: String? = null,
    @SerialName("import_status") val importStatus: String? = null,
    @SerialName("price_min") val priceMin: Double? = null,
    @SerialName("is_free") val isFree: Boolean? = null,
    @SerialName("contact_url") val contactUrl: String? = null,
    @SerialName("place_id") val placeId: String? = null,
    @SerialName("place_name") val placeName: String? = null,
    @SerialName("companion_of") val companionOf: String? = null,
    @SerialName("companion_of_title") val companionOfTitle: String? = null,
    @SerialName("companion_of_starts_at") val companionOfStartsAt: String? = null,
    @SerialName("meet_proposed") val meetProposed: String? = null,
    @SerialName("meet_decide_by") val meetDecideBy: String? = null,
    val artists: List<ArtistDto> = emptyList(),
    val state: String? = null,
    @SerialName("previous_starts_at") val previousStartsAt: String? = null,
    @SerialName("checked_at") val checkedAt: String? = null,
    val offers: List<OfferDto> = emptyList(),
    // Null — картка без медіа (`discover_events`, старий кеш), а не «медіа нема»: на цьому стоїть `mediaLoaded`.
    val media: List<MediaDto>? = null,
    @SerialName("pay_online") val payOnline: Boolean = false,
    @SerialName("refund_policy") val refundPolicy: String? = null,
    @SerialName("prepay") val prepay: Boolean? = null,
    @SerialName("link_only") val linkOnly: Boolean? = null,
    @SerialName("address_hidden") val addressHidden: Boolean? = null,
    @SerialName("promo_code") val promoCode: String? = null,
    @SerialName("promo_note") val promoNote: String? = null,
    @SerialName("promo_until") val promoUntil: String? = null,
    @SerialName("gather_min") val gatherMin: Int? = null,
    @SerialName("gather_by") val gatherBy: String? = null,
    @SerialName("gather_state") val gatherState: String? = null,
    /** Лише організатору (`20261211120000_offline_taken`). */
    @SerialName("offline_taken") val offlineTaken: Int? = null
) {
    fun domain() = Event(
        id = id, title = title, description = description, category = EventCategory.fromKey(category),
        city = city, address = address,
        startsAt = startsAt, endsAt = endsAt, timeZone = timeZone, status = EventStatus.fromKey(status),
        latitude = latitude, longitude = longitude, imageUrl = imageUrl,
        gathering = gathering(), listing = listing(),
        artists = artists.map { it.domain() }, blurb = blurb, pitch = pitch,
        media = media.orEmpty().mapNotNull { it.domain() }, mediaLoaded = media != null,
        promoCode = promoCode, promoNote = promoNote, promoUntil = promoUntil
    )

    /** Сервер гарантує організатора й місткість (`events_community_has_*_ck`); без них — подія без дій, місткість не вигадуємо. */
    private fun gathering(): Gathering? {
        if (EventOrigin.fromKey(origin) != EventOrigin.COMMUNITY) return null
        return Gathering(
            organizerId = organizerId ?: return null,
            organizerName = organizerName,
            capacity = capacity ?: return null,
            attendeeCount = attendeeCount,
            outside = offlineTaken ?: 0,
            joined = joined,
            membership = Membership.fromKey(membership),
            approvalRequired = approvalRequired,
            minAge = minAge,
            maxAge = maxAge,
            contactUrl = contactUrl,
            companionOf = companionOf?.let { CompanionParent(it, companionOfTitle.orEmpty(), companionOfStartsAt) },
            pendingMeet = meetProposed?.let { proposed -> meetDecideBy?.let { PendingMeet(proposed, it) } },
            // `price_min` спільний з афішею, але ціна людини — ціле.
            price = priceMin?.toInt()?.takeIf { it > 0 },
            payOnline = payOnline && (priceMin ?: 0.0) > 0,
            refundPolicy = RefundPolicy.of(refundPolicy),
            prepay = prepay == true && (priceMin ?: 0.0) > 0,
            linkOnly = linkOnly == true,
            addressHidden = addressHidden == true,
            goal = gatherMin?.let { min -> gatherBy?.let { by -> GatherState.fromKey(gatherState)?.let { GatherGoal(min, by, it) } } }
        )
    }

    /** Атрибуція обов'язкова (docs/event-ingestion.md §8); `organizer_name` — `coalesce(profile, source)` проєкції. */
    private fun listing(): Listing? {
        if (EventOrigin.fromKey(origin) == EventOrigin.COMMUNITY) return null
        val status = ImportStatus.fromKey(importStatus)
        val state = ListingState.fromKey(state) ?: ListingState.of(status)
        return Listing(
            sourceName = sourceName?.takeIf { it.isNotBlank() } ?: organizerName,
            canonicalUrl = canonicalUrl,
            priceMin = priceMin,
            isFree = isFree,
            status = status,
            placeId = placeId,
            placeName = placeName,
            state = state,
            previousStartsAt = previousStartsAt.takeIf { state == ListingState.SCHEDULED },
            checkedAt = checkedAt,
            offers = offers.mapNotNull { it.domain() },
            byOrganizer = EventOrigin.fromKey(origin) == EventOrigin.PARTNER
        )
    }
}

@Serializable
internal data class MediaDto(val kind: String? = null, val url: String? = null, val poster: String? = null) {
    fun domain(): EventMedia? {
        val kind = MediaKind.fromKey(kind) ?: return null
        val url = url?.takeIf { it.startsWith("https://") } ?: return null
        val poster = poster?.takeIf { it.startsWith("https://") }
        if (kind == MediaKind.VIDEO && poster == null) return null
        return EventMedia(kind, url, poster.takeIf { kind == MediaKind.VIDEO })
    }
}

/** Без назви продавця не показуємо: атрибуція обов'язкова (§8). */
@Serializable
internal data class OfferDto(
    val source: String? = null,
    val url: String? = null,
    @SerialName("price_min") val priceMin: Double? = null,
    @SerialName("is_free") val isFree: Boolean? = null,
    val live: Boolean = true,
    val says: String? = null
) {
    fun domain() = source?.takeIf { it.isNotBlank() }?.let {
        Offer(
            it, url?.takeIf { u -> u.startsWith("https://") }, priceMin, isFree, live,
            ListingState.fromKey(says)?.takeIf { s -> s == ListingState.CANCELLED || s == ListingState.POSTPONED }
        )
    }
}

@Serializable
internal data class SafetyDto(val shelters: List<ShelterDto> = emptyList(), val curfew: CurfewDto? = null) {
    fun domain() = EventSafety(shelters.map { it.domain() }, curfew?.let { Curfew(it.starts, it.ends) })
}

@Serializable
internal data class ShelterDto(
    val kind: String? = null,
    val address: String,
    @SerialName("distance_m") val distanceMeters: Int,
    val accessible: Boolean = false,
    val hours: String? = null,
    val latitude: Double,
    val longitude: Double
) {
    fun domain() = Shelter(ShelterKind.fromKey(kind), address, distanceMeters, accessible, hours, latitude, longitude)
}

@Serializable
internal data class CurfewDto(val starts: String, val ends: String)

@Serializable
internal data class CompanionDto(
    val id: String,
    @SerialName("starts_at") val startsAt: String,
    @SerialName("time_zone") val timeZone: String,
    @SerialName("meet_note") val meetNote: String? = null,
    val capacity: Int,
    @SerialName("attendee_count") val attendeeCount: Int = 0,
    val membership: String = Membership.NONE.key,
    val mine: Boolean = false
) {
    fun domain() = CompanionCard(id, startsAt, timeZone, meetNote, capacity, attendeeCount, Membership.fromKey(membership), mine)
}

@Serializable
internal data class CompanyTeaserDto(
    val count: Int = 0,
    val shared: List<String> = emptyList(),
    val mine: Boolean = false
) {
    fun domain() = CompanyTeaser(count, shared.categories(), mine)
}

@Serializable
internal data class CompanyPersonDto(
    @SerialName("user_id") val userId: String,
    val name: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    val bio: String? = null,
    val instagram: String? = null,
    val shared: List<String> = emptyList(),
    val attended: Int = 0,
    @SerialName("said_yes") val saidYes: Boolean = false,
    @SerialName("they_said_yes") val theySaidYes: Boolean = false,
    @SerialName("companion_id") val companionId: String? = null
) {
    fun domain() = CompanyPerson(userId, name, avatarUrl, bio, instagram, shared.categories(), attended,
        saidYes, theySaidYes, companionId)
}

private fun List<String>.categories() = map { EventCategory.fromKey(it) }.filter { it != EventCategory.UNKNOWN }

@Serializable
internal data class ArtistDto(
    val id: String,
    val name: String = "",
    val kind: String? = null,
    val role: String? = null
) {
    fun domain() = Artist(id, name, ArtistKind.fromKey(kind), ArtistRole.fromKey(role))
}

@Serializable
internal data class ArtistRadarDto(
    val id: String,
    val name: String = "",
    val kind: String? = null,
    val next: RadarEventDto? = null,
    @SerialName("in_city") val inCity: Int = 0,
    val elsewhere: List<RadarCityDto> = emptyList()
) {
    fun domain() = ArtistRadar(id, name, ArtistKind.fromKey(kind), next?.domain(), inCity, elsewhere.map { it.domain() })
}

@Serializable
internal data class RadarEventDto(
    val id: String,
    val title: String = "",
    @SerialName("starts_at") val startsAt: String,
    @SerialName("time_zone") val timeZone: String = "Europe/Kyiv",
    val category: String? = null
) {
    fun domain() = RadarEvent(id, title, startsAt, timeZone, EventCategory.fromKey(category))
}

@Serializable
internal data class RadarCityDto(val city: String, @SerialName("starts_at") val startsAt: String) {
    fun domain() = RadarCity(city, startsAt)
}

@Serializable
internal data class PopularArtistDto(
    val id: String,
    val name: String = "",
    val kind: String? = null,
    val upcoming: Int = 0,
    @SerialName("first_at") val firstAt: String? = null
) {
    fun domain() = PopularArtist(id, name, ArtistKind.fromKey(kind), upcoming, firstAt)
}

@Serializable
internal data class ArtistHitDto(
    val id: String,
    val name: String = "",
    val kind: String? = null,
    val upcoming: Int = 0
) {
    fun domain() = ArtistHit(id, name, ArtistKind.fromKey(kind), upcoming)
}

/** Кільця приходять `[[lon, lat], …]`, у домені — пласкі `lon, lat…`. */
@Serializable
internal data class DistrictDto(
    val id: Long,
    val name: String,
    val former: String? = null,
    val aliases: List<String> = emptyList(),
    val radius: Int? = null,
    val rings: List<List<List<Double>>> = emptyList()
) {
    fun domain(city: String) = District(
        id, city, name, former, aliases,
        rings.map { ring -> DoubleArray(ring.size * 2) { i -> ring[i / 2][i % 2] } },
        radiusM = radius
    )
}

@Serializable
internal data class PlaceDto(
    val id: String,
    val name: String,
    val city: String = "",
    val address: String = "",
    val latitude: Double,
    val longitude: Double,
    val upcoming: Int = 0
) {
    fun domain() = Place(id, name, city, address, latitude, longitude, upcoming)
}

@Serializable
internal data class PlaceCardDto(
    val id: String,
    val name: String,
    val address: String? = null,
    val latitude: Double,
    val longitude: Double,
    val upcoming: Int = 0,
    val genre: String,
    val kind: String,
    val about: String,
    val now: String? = null,
    val price: String? = null,
    val hours: String? = null,
    val link: String? = null,
    val phone: String? = null,
    @SerialName("checked_at") val checkedAt: String
) {
    fun domain(city: String) = PlaceCard(
        Place(id, name, city, address.orEmpty(), latitude, longitude, upcoming),
        EventCategory.fromKey(genre), kind, about, now, price, hours, link, phone, checkedAt
    )
}

@Serializable
internal data class FollowDto(
    val kind: String,
    val id: String,
    val name: String = "",
    val city: String? = null,
    val address: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("artist_kind") val artistKind: String? = null,
    val upcoming: Int = 0,
    val fresh: Int = 0
) {
    fun domain() = FollowKind.fromKey(kind)?.let {
        Follow(it, id, name, city.orEmpty(), address.orEmpty(), latitude, longitude, avatarUrl, upcoming, ArtistKind.fromKey(artistKind), fresh)
    }
}

@Serializable
internal data class ChatMessageDto(
    val id: String,
    @SerialName("event_id") val eventId: String,
    @SerialName("author_id") val authorId: String,
    @SerialName("author_name") val authorName: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    val body: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("payment_details") val paymentDetails: Boolean = false,
    val image: String? = null
) {
    fun domain() = app.poruch.domain.ChatMessage(id, eventId, authorId, authorName, avatarUrl, body, createdAt, paymentDetails, image)
}

@Serializable
internal data class ChatUnreadDto(
    @SerialName("event_id") val eventId: String,
    @SerialName("event_title") val eventTitle: String = "",
    val unread: Int = 0,
    @SerialName("last_message_id") val lastMessageId: String,
    @SerialName("last_author_name") val lastAuthorName: String = "",
    @SerialName("last_body") val lastBody: String = "",
    @SerialName("last_at") val lastAt: String = ""
) {
    fun domain() = app.poruch.domain.ChatUnread(eventId, eventTitle, unread, lastMessageId, lastAuthorName, lastBody, lastAt)
}

@Serializable
internal data class QuestionThreadDto(
    @SerialName("thread_user_id") val askerId: String,
    @SerialName("asker_name") val askerName: String = "",
    @SerialName("asker_avatar") val askerAvatar: String? = null,
    @SerialName("last_body") val lastBody: String? = null,
    @SerialName("last_at") val lastAt: String = "",
    @SerialName("last_mine") val lastMine: Boolean = false,
    val unread: Int = 0,
    @SerialName("has_proof") val hasProof: Boolean = false
) {
    fun domain() = app.poruch.domain.QuestionThread(askerId, askerName, askerAvatar, lastBody.orEmpty(), lastAt, lastMine, unread, hasProof)
}

@Serializable
internal data class JoinRequestDto(
    @SerialName("event_id") val eventId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("display_name") val displayName: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("requested_at") val requestedAt: String = ""
) {
    fun domain() = app.poruch.domain.JoinRequest(eventId, userId, displayName, avatarUrl, requestedAt)
}

@Serializable
internal data class AttendeeDto(
    @SerialName("user_id") val userId: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("avatar_url") val avatarUrl: String? = null
) {
    fun domain() = app.poruch.domain.Attendee(userId, displayName, avatarUrl)
}
