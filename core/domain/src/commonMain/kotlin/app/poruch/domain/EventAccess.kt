package app.poruch.domain

data class EventQuery(
    val south: Double, val west: Double, val north: Double, val east: Double,
    val category: EventCategory? = null, val from: String? = null, val to: String? = null,
    val text: String? = null, val available: Boolean = false
)

interface EventDiscovery {
    suspend fun discover(query: EventQuery): DiscoveryPage

    fun cached(query: EventQuery): DiscoveryPage

    suspend fun cards(ids: List<String>): List<Event>

    suspend fun details(id: String): Event?

    /** Перегляд картки для статистики організатора: лише лічильник, сервер рахує тільки події від людей. */
    suspend fun noteView(id: String) {}

    suspend fun myEvents(): List<Event>

    fun cachedMine(): CachedMine? = null

    suspend fun attendees(id: String): List<Attendee>

    suspend fun searchPlaces(text: String, city: String? = null, bounds: EventQuery? = null): List<Place>

    suspend fun placeEvents(placeId: String): List<Event>

    suspend fun searchArtists(text: String, city: String? = null): List<ArtistHit>

    suspend fun artistEvents(artistId: String): List<Event>

    suspend fun artistRadar(ids: List<String>, city: String?): List<ArtistRadar> = emptyList()

    suspend fun popularArtists(city: String?): List<PopularArtist> = emptyList()

    suspend fun safety(id: String): EventSafety?

    suspend fun companions(parentId: String): List<CompanionCard>

    suspend fun companyTeaser(eventId: String): CompanyTeaser? = null

    suspend fun companyPeople(eventId: String): List<CompanyPerson> = emptyList()

    suspend fun inviter(token: String, eventId: String): Inviter?

    suspend fun districts(city: String): List<District>

    suspend fun placeCards(city: String): List<PlaceCard> = emptyList()

    /** Викликати при зміні користувача. */
    fun clearPrivateCache()
}

data class CachedMine(val events: List<Event>, val savedIds: List<String>, val waitlistedIds: List<String>)

interface SavedEvents {
    suspend fun savedIds(): List<String>
    suspend fun save(id: String)
    suspend fun unsave(id: String)

    /** Повтор уже збереженої — не помилка. */
    suspend fun saveAll(ids: List<String>) = ids.forEach { save(it) }
}

interface GuestSavedStore {
    fun ids(): List<String>
    fun write(ids: List<String>)
}

interface EventAuthoring {
    suspend fun create(id: String, draft: EventDraft): String
    suspend fun update(id: String, draft: EventDraft): String
    suspend fun cancel(id: String)
    /** Повтор повертає вже створений. */
    suspend fun createCompanion(parentId: String, meetAt: String, note: String?, capacity: Int): String
    suspend fun moveCompanion(id: String, meetAt: String)
    suspend fun uploadImage(eventId: String, bytes: ByteArray, contentType: String): String
    suspend fun uploadVideo(eventId: String, bytes: ByteArray): String
    suspend fun copyMedia(url: String, eventId: String): String
    suspend fun deleteImage(url: String) {}
    /** [today] — `YYYY-MM-DD` у [timeZone] форми. Ліміт викликів — [AppError.TooManyAttempts]. */
    suspend fun announcement(text: String, city: String, today: String, timeZone: String): AnnouncementFill =
        fail(AppError.ServiceUnavailable)
    suspend fun zoneAudience(latitude: Double, longitude: Double): Int? = null
}

interface EventParticipation {
    suspend fun join(id: String)

    suspend fun acceptPaymentTerms(id: String) {}
    suspend fun leave(id: String)

    suspend fun waitlistIds(): List<String>
    suspend fun joinWaitlist(id: String)
    suspend fun leaveWaitlist(id: String)

    suspend fun invite(id: String): String

    /** Повертає, скільки інших уже хоче піти. */
    suspend fun setCompanyIntent(id: String, on: Boolean): Int = 0

    suspend fun companyYes(id: String, userId: String): CompanyMatch = CompanyMatch(matched = false, companionId = null)

    suspend fun ratings(id: String): List<EventRating>
    suspend fun rate(id: String, score: Int, comment: String?, tags: List<RatingTag>)

    suspend fun myRatings(): Map<String, Int> = emptyMap()
}

data class OrganizerStats(val queues: Map<String, Int> = emptyMap(), val followers: Int = 0)

interface EventRequests {
    suspend fun joinRequests(id: String): List<Attendee>

    suspend fun pendingRequests(): List<JoinRequest>

    /** `organizer_stats`: черги на події організатора (події без черги не входять) і скільки людей стежать. */
    suspend fun organizerStats(): OrganizerStats = OrganizerStats()
    suspend fun approveMember(eventId: String, userId: String)
    suspend fun declineMember(eventId: String, userId: String)
}
