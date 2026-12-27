package app.poruch.shared

import app.poruch.domain.*
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

data class AppState(
    val map: MapFeed = MapFeed(),
    val home: HomeFeed = HomeFeed(),
    val city: CityState = CityState(),
    val cards: Map<String, Event> = emptyMap(),
    /** Картки, яких сервер не віддав (`event_cards` фільтрує доступ): панель дня їх пропускає, а не чекає вічно. */
    val cardsMissing: Set<String> = emptySet(),
    val feedVersion: Int = 0,
    val detail: DetailState = DetailState(),
    val library: LibraryState = LibraryState(),
    val tickets: List<WalletTicket> = emptyList(),
    /** Живе на телефоні, тож [forAccount] не чистить. */
    val trips: TripsState = TripsState(),
    val radar: List<ArtistRadar> = emptyList(),
    val popularArtists: List<PopularArtist>? = null,
    val artistMatches: List<PopularArtist>? = null,
    val zones: List<Zone> = emptyList(),
    val session: SessionState = SessionState(),
    val taste: Taste = Taste(),
    val remindersEnabled: Boolean = false,
    val digestEnabled: Boolean = true,
    /** Куди людина поставила дзвоники; null — ще не рухала. Для показу й розсилки — [digestBells]. */
    val chosenBells: List<DigestBell>? = null,
    /** Дайджест шле сервер ([DeviceTouch.served]): локального не плануємо, інакше їх було б два. */
    val digestServed: Boolean = false,
    val analyticsEnabled: Boolean = true,
    val mutating: Boolean = false,
    val mediaUpload: MediaUpload? = null,
    val notice: AppNotice? = null,
    val completedEventId: String? = null,
    val published: PublishedEvent? = null,
    val createdCompanion: String? = null,
    val matchedCompanion: String? = null,
    /** Переживає зміну акаунта ([forAccount] не чистить): намір ставиться сам після входу. */
    val pendingCompany: String? = null,
    /** Платформа тримає вхід з причиною `create` відкритим, поки `publishAfterSignIn && (!signedIn || session.finishing)`. */
    val publishAfterSignIn: Boolean = false,
    /** Окремо від [detail]: деталі тієї ж події перевідкриваються по-різному, а «… кличе тебе» має лишатись. */
    val invite: Pair<String, Inviter>? = null,
    val reviewMoment: Boolean = false,
    /** Платформа відкриває редактор з цим і кличе `createStartTaken`. */
    val createStart: CreateStart? = null,
    val chat: ChatState? = null,
    val chatUnread: List<ChatUnread> = emptyList(),
    val person: PersonState? = null,
    val artist: ArtistState? = null
) {
    val waitingEvents get() = (chatUnread.map { it.eventId } + library.pendingRequests.map { it.eventId }).toSet().size
    val signedIn get() = session.userId != null
    fun isSaved(id: String) = id in library.savedIds
    fun isWaitlisted(id: String) = id in library.waitlistedIds
    fun organizes(event: Event) = session.userId != null && event.organizerId == session.userId

    fun knownEvent(id: String): Event? = detail.event?.takeIf { it.id == id } ?: library.myEvents.firstOrNull { it.id == id }

    fun concerns(event: Event) = event.gathering?.joined == true || organizes(event)

    fun myEventsBoard(now: Instant): MyEventsBoard = MyEventsRules.board(
        library.myEvents, session.userId, library.savedIds, library.waitlistedIds, library.pendingRequests,
        chatUnread.map { it.eventId }, now, TimeZone.currentSystemDefault(), tickets
    )

    /** Для квитка збереженої в «Моїх»: коли нагадаємо; null — не обіцяємо. */
    fun tripReminderAt(saved: SavedTrip): Long? = ReminderRules.tripEve(saved, remindersEnabled, Clock.System.now())

    fun myScore(eventId: String): Int? = library.myRatings[eventId]

    val interests: List<EventCategory> get() = taste.interests

    /** Дайджести, які йдуть: вибір людини, а доти — здогад із вільного часу. Порожньо — вимкнено. */
    val digestBells: List<DigestBell> get() = if (digestEnabled) chosenBells ?: DigestRules.bells(taste.times) else emptyList()

    val needsOnboarding get() = !taste.answered

    /**
     * Сплеш може йти: головна вже з першою видачею (чи з офлайном), а новачок однаково йде в онбординг, якому
     * видача не потрібна. Поки false, сплеш тримає петлю очікування, але не довше за свою страховку.
     */
    val launchReady: Boolean get() = needsOnboarding || home.loaded

    val needsAgeDeclaration get() = signedIn && !library.account.ageDeclared

    fun isFollowing(kind: FollowKind, targetId: String) = library.follows.any { it.kind == kind && it.targetId == targetId }

    fun placeOfStack(ids: List<String>): PlaceRef? = ids.firstNotNullOfOrNull { id ->
        cards[id]?.let { card -> card.placeId?.let { PlaceRef(it, card.placeName ?: card.placeLabel) } }
    }

    fun sessionsOf(id: String): List<EventSession> = runOf(id)?.sessions ?: emptyList()

    fun cardIdOf(id: String): String = runOf(id)?.id ?: id

    internal fun sessionsOf(event: Event): List<EventSession> =
        EventSeries.sessionsOf(event, map.index).ifEmpty { EventSeries.sessionsOf(event, home.index) }

    internal fun othersAt(event: Event): List<EventIndexEntry> {
        val atPlace = detail.placeEvents?.takeIf { it.placeId == event.placeId }
        val others = if (atPlace != null) othersAmong(event, atPlace.events)
        else MapPins.othersAt(event, (map.index + home.index).distinctBy { it.id })
        PoruchLog.d("detail") {
            "others at ${event.id.shortId()}: ${others.size} of " +
                if (atPlace != null) "place=${atPlace.events.size}" else "map=${map.index.size} home=${home.index.size}"
        }
        return others
    }

    private fun othersAmong(event: Event, events: List<Event>): List<EventIndexEntry> =
        EventSeries.fold(DuplicateEvents.fold(events.map { it.asIndexEntry() }))
            .filter { it.id != event.id && event.id !in it.mergedWith && it.sessions.none { s -> s.id == event.id } }
            .sortedBy { it.startsAt }

    private fun runOf(id: String) = map.index.firstOrNull { run -> run.sessions.any { it.id == id } }
        ?: home.index.firstOrNull { run -> run.sessions.any { it.id == id } }
}

/** [startMillis] і [endMillis] — epoch ms: так їх беруть EventKit і `CalendarContract`. */
data class PublishedEvent(
    val id: String,
    val link: String,
    val post: String,
    val shareMode: ShareMode,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val timeZone: String,
    val location: String,
    val cabinet: Boolean = false,
    val small: Boolean = false
)

enum class PublishAction(val key: String) { SHARE("share"), COPY("copy"), CALENDAR("calendar"), CABINET("cabinet"), DONE("done") }

data class MediaUpload(val current: Int, val total: Int)

/**
 * «Куди завгодно». [board] — поїздки з [home]; null без [loading] і [failed] — сервер їх не вміє (чи ще не питали), і входів
 * нема. [home] null — спитати «Звідки їдемо?». [cities] — міста з сервера. [saved] — живі збережені, за часом виїзду.
 */
data class TripsState(
    val board: TripBoard? = null,
    val home: String? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val saved: List<SavedTrip> = emptyList(),
    val cities: List<TripCity> = emptyList()
)

data class DetailState(
    val event: Event? = null,
    val mergedFrom: String? = null,
    val failure: AppError? = null,
    val attendees: List<Attendee> = emptyList(),
    val ratings: List<EventRating> = emptyList(),
    val joinRequests: List<Attendee> = emptyList(),
    val organizerAvatar: String? = null,
    val placeEvents: PlaceEvents? = null,
    val safety: EventSafety? = null,
    val companions: List<CompanionCard>? = null,
    val company: CompanyTeaser? = null,
    val companyPeople: List<CompanyPerson> = emptyList(),
    val questions: List<QuestionThread> = emptyList(),
    val loading: Boolean = false
) {
    fun curfewNote(now: Instant): CurfewNote? = event?.let { CurfewRules.note(it, safety?.curfew, now) }

    fun canSeekCompany(now: Instant): Boolean =
        event?.let { CompanionRules.canOffer(it, now) } == true && companions.orEmpty().none { it.mine }
}

data class PlaceEvents(val placeId: String, val events: List<Event>)

data class PlaceRef(val id: String, val name: String)

data class LibraryState(
    val myEvents: List<Event> = emptyList(),
    val savedIds: List<String> = emptyList(),
    val waitlistedIds: List<String> = emptyList(),
    val pendingRequests: List<JoinRequest> = emptyList(),
    /** Черга на події, які людина організовує: id → скільки чекає. */
    val queues: Map<String, Int> = emptyMap(),
    /** Скільки людей стежать за організатором; приходить разом з [queues]. */
    val followers: Int = 0,
    val myRatings: Map<String, Int> = emptyMap(),
    val account: AccountFacts = AccountFacts(),
    val profile: Profile? = null,
    val blocked: List<Attendee> = emptyList(),
    val follows: List<Follow> = emptyList(),
    val followEvents: List<Event> = emptyList(),
    val followsMade: Int = 0,
    val savesMade: Int = 0,
    val loading: Boolean = false,
    val offline: Boolean = false
) {
    /** ponytail: сума по підписках, тож подія при двох підписках рахується двічі; точно — лічильник з сервера. */
    val newFollowEvents: Int get() = follows.sumOf { it.fresh }
}

data class ArtistState(
    val id: String,
    val name: String = "",
    val kind: ArtistKind? = null,
    val events: List<Event> = emptyList(),
    val loading: Boolean = true
)

data class PersonState(val userId: String, val profile: Profile? = null, val loading: Boolean = true)

data class SessionState(
    val userId: String? = null,
    val passwordRecovery: Boolean = false,
    val awaitingCode: String? = null,
    val pushRegistered: Boolean = false,
    val providers: Set<String> = emptySet(),
    val methods: Set<String> = emptySet(),
    val askBirthDate: Boolean = false,
    val askName: Boolean = false
) {
    /** Вхід ще показує свій крок: вік, ім'я чи новий пароль. Вхід не закривають і публікацію гостя не роблять, поки так. */
    val finishing: Boolean get() = askBirthDate || askName || passwordRecovery

    val passwordless get() = (providers.isNotEmpty() && "email" !in providers) || viaCode

    /** ponytail: назви методів — з `amr` GoTrue (`otp`, `magiclink`); з новою назвою акаунт знову проситиме пароль, якого нема. */
    val viaCode get() = methods.any { it == "otp" || it == "magiclink" }
    val viaApple get() = IdProvider.APPLE.key in providers
}

/** Єдиний перелік стану акаунта: вхід, вихід і зміна акаунта скидають саме його. Картки теж — у них членство. */
internal fun AppState.forAccount(uid: String?, providers: Set<String> = emptySet(), methods: Set<String> = emptySet()): AppState = copy(
    session = SessionState(userId = uid, providers = providers, methods = methods),
    cards = emptyMap(),
    cardsMissing = emptySet(),
    detail = DetailState(),
    library = LibraryState(),
    chatUnread = emptyList(),
    person = null,
    completedEventId = null,
    published = null,
    createdCompanion = null,
    matchedCompanion = null,
    publishAfterSignIn = publishAfterSignIn && uid != null
).materialized()
