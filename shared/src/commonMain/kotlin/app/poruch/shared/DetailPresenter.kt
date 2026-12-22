package app.poruch.shared

import app.poruch.domain.AboutText
import app.poruch.domain.WalletTicket
import app.poruch.domain.ChatUnread
import app.poruch.domain.SeatLayout
import app.poruch.domain.ShareMode
import app.poruch.domain.ShareRules
import app.poruch.domain.AppError
import app.poruch.domain.Artist
import app.poruch.domain.ArtistKind
import app.poruch.domain.ArtistRole
import app.poruch.domain.Attendee
import app.poruch.domain.CompanionCard
import app.poruch.domain.CheckedLabel
import app.poruch.domain.CompanionParent
import app.poruch.domain.CompanyPerson
import app.poruch.domain.CompanyRules
import app.poruch.domain.CompanyTeaser
import app.poruch.domain.CurfewNote
import app.poruch.domain.Event
import app.poruch.domain.EventCardRules
import app.poruch.domain.EventCategory
import app.poruch.domain.EventIndexEntry
import app.poruch.domain.EventRating
import app.poruch.domain.EventSafety
import app.poruch.domain.EventSession
import app.poruch.domain.FollowKind
import app.poruch.domain.Gathering
import app.poruch.domain.GatherGoal
import app.poruch.domain.GatherState
import app.poruch.domain.HomeLocation
import app.poruch.domain.Inviter
import app.poruch.domain.Listing
import app.poruch.domain.ListingState
import app.poruch.domain.PendingMeet
import app.poruch.domain.PoruchLog
import app.poruch.domain.shortId
import app.poruch.domain.QuestionThread
import app.poruch.domain.RatingRules
import app.poruch.domain.Shelter
import app.poruch.domain.ShelterKind
import app.poruch.domain.Similar
import app.poruch.domain.SimilarKind
import app.poruch.domain.SimilarRules
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone

enum class DetailAction {
    NONE,
    JOIN, LEAVE, JOIN_WAITLIST, LEAVE_WAITLIST,
    TICKETS,
    REQUEST,
    REQUESTED,
    ORGANIZER,
    CANCELLED;

    val isEnabled: Boolean get() = this == JOIN || this == LEAVE || this == JOIN_WAITLIST ||
        this == LEAVE_WAITLIST || this == REQUEST || this == TICKETS
}

data class LineupFollow(val artist: Artist, val following: Boolean)

/** Квиток рейки «Схоже»: [same] — того ж вечора чи дня, що й відкрита подія. */
data class SimilarCard(val event: Event, val same: SimilarKind?)

/** Рейка під описом: [all] — число для «Усі N» ([PoruchApp.showGenreOnMap]), 0 — кнопки нема. */
data class SimilarRail(val kind: SimilarKind, val cards: List<SimilarCard>, val all: Int)

/** [SCARCE] — «Лишилось N місць» ([Gathering.seatsLeft]), коли місць мало й людина ще не записана. */
enum class HeroStamp { CANCELLED, LISTING, LINK_ONLY, ORGANIZING, WENT, GOING, QUEUE, PAY, REQUESTED, SCARCE }

/** Велике слово панелі гостя (превʼю Detail). Текст складає застосунок. */
sealed interface DetailBar {
    data object Cancelled : DetailBar
    /** «Місце ваше». */
    data object Yours : DetailBar
    /** Квиток уже в гаманці: головна дія — показати його. */
    data object OwnTicket : DetailBar
    data object Free : DetailBar
    /** Ціна зустрічі, точна. */
    data class Price(val amount: Int) : DetailBar
    /** Афіша: «Від N ₴». */
    data class PriceFrom(val amount: Double) : DetailBar
    /** Афіша з джерелом, але без ціни: «Ціну вкаже джерело». */
    data object PriceAtSource : DetailBar
}

/** Підпис панелі організатора (превʼю OrgDetail). */
sealed interface OrgBar {
    data object Cancelled : OrgBar
    data object Ended : OrgBar
    /** Без місць: «Ви організовуєте». */
    data object Organize : OrgBar
    data class SeatsLeft(val count: Int) : OrgBar
    /** Місць нема, у черзі [count]. */
    data class Queue(val count: Int) : OrgBar
    data object Full : OrgBar
}

data class DetailScreenState(
    val event: Event? = null,
    val sessions: List<EventSession> = emptyList(),
    val sessionId: String = "",
    val sessionStarted: Boolean = false,
    val othersHere: List<EventIndexEntry> = emptyList(),
    val attendees: List<Attendee> = emptyList(),
    val loading: Boolean = true,
    val offline: Boolean = false,
    val mutating: Boolean = false,
    val signedIn: Boolean = false,
    val saved: Boolean = false,
    val waitlisted: Boolean = false,
    val organizer: Boolean = false,
    val requests: List<Attendee> = emptyList(),
    val ended: Boolean = false,
    val started: Boolean = false,
    val canRate: Boolean = false,
    val ratings: List<EventRating> = emptyList(),
    val person: PersonState? = null,
    val userId: String? = null,
    val organizerAvatar: String? = null,
    val safety: EventSafety? = null,
    val curfew: CurfewNote? = null,
    val companions: List<CompanionCard> = emptyList(),
    val canSeekCompany: Boolean = false,
    val canWantCompany: Boolean = false,
    val companyTeaser: CompanyTeaser? = null,
    val companyPeople: List<CompanyPerson> = emptyList(),
    val questions: List<QuestionThread> = emptyList(),
    val companyPhotoHint: Boolean = false,
    val matchedCompanion: String? = null,
    val followingPlace: Boolean = false,
    val followedOrganizers: Set<String> = emptySet(),
    val createdCompanion: String? = null,
    val inviter: Inviter? = null,
    val checked: CheckedLabel? = null,
    /** Усі артисти події, ведучі останні. */
    val lineup: List<LineupFollow> = emptyList(),
    val myTickets: List<WalletTicket> = emptyList(),
    /** Лише організатору: скільки людей у черзі, коли місць нема. */
    val queue: Int = 0,
    /** Непрочитане в загальному чаті події: лічильник і останнє повідомлення. */
    val chatUnread: ChatUnread? = null,
    val similar: SimilarRail? = null,
    internal val similarMissing: List<String> = emptyList()
) {
    /** Подія з усіма датами: «ще 2 дати» рахується з них, а сама повна подія їх не несе. */
    val series: Event? get() = event?.copy(sessions = sessions)
    val lead: String? get() = event?.let(EventCardRules::lead)
    val about: AboutText? get() = event?.let(EventCardRules::about)
    val sessionDays: List<List<EventSession>> get() = EventCardRules.days(sessions)
    val snippet: String? get() = event?.let(EventCardRules::snippet)
    val street: String? get() = event?.takeUnless { it.addressLocked }?.let(EventCardRules::street)
    /** Кого пропонує кнопка «Стежити»: головний артист афіші. Ведучого не пропонуємо. */
    val mainArtist: LineupFollow? get() = lineup.firstOrNull { it.artist.role != ArtistRole.HOST }
    /** Імʼя вже велике на квитку, тож кнопці досить «Стежити за артистом»; колектив чи імʼя не з назви пишемо повністю. */
    val mainArtistTitled: Boolean get() = mainArtist?.artist?.let {
        it.kind != ArtistKind.COMPANY && it.kind != ArtistKind.SHOW && event?.title?.contains(it.name, ignoreCase = true) == true
    } == true
    val nearestShelter: Shelter? get() = safety?.shelters?.filter { it.kind != ShelterKind.METRO }?.minByOrNull { it.distanceMeters }
    val nearestMetro: Shelter? get() = safety?.shelters?.filter { it.kind == ShelterKind.METRO }?.minByOrNull { it.distanceMeters }
    /** Скільки людей шукають компанію на афішу: намірами чи вже зібраними супутниками. */
    val companyCount: Int get() = maxOf(companyTeaser?.count ?: 0, companions.size)
    val companyOffer: Boolean get() = canWantCompany && !cancelled
    /** На дитячій події, поки ніхто не шукає, «З ким піти» живе в «Про подію»: батьки йдуть із дитиною. */
    val companyOnCard: Boolean get() = !cancelled &&
        (companyCount > 0 || canWantCompany && (event?.category != EventCategory.KIDS || companyTeaser?.mine == true))
    val seats: SeatLayout? get() = room?.let { SeatLayout.of(it.attendeeCount, it.outside, it.capacity, queue) }
    /** На плитці «Хто» — два ряди місць; більший зал — смужкою. */
    val tileSeats: SeatLayout? get() = room?.let { if (it.capacity > TILE_SEATS) SeatLayout.Meter(it.attendeeCount.coerceIn(0, it.capacity), it.capacity) else seats }
    val canRepeat: Boolean get() = organizer && ended
    /** Організатор правит лише свою зустріч до початку: супутник і почату подію сервер правити не дає. */
    val canEdit: Boolean get() = organizer && companionOf == null && !started && !ended && !cancelled
    /** Загальний чат уже лише для читання: скасовано чи минув тиждень після кінця (як `send_message`). */
    val chatClosed: Boolean get() = event?.chatReadOnly(false) != false
    /** Штамп на обличчі деталей, від найважливішого. [HeroStamp.LISTING] — штамп стану афіші, якщо він є. */
    val heroStamp: HeroStamp? get() {
        val room = room
        return when {
            cancelled -> HeroStamp.CANCELLED
            listing != null -> HeroStamp.LISTING
            organizer && room?.linkOnly == true -> HeroStamp.LINK_ONLY
            organizer -> HeroStamp.ORGANIZING
            ended -> if (room?.joined == true) HeroStamp.WENT else null
            room?.joined == true -> HeroStamp.GOING
            waitlisted -> HeroStamp.QUEUE
            room?.awaitingApproval == true -> if (room.payOnline) HeroStamp.PAY else HeroStamp.REQUESTED
            room?.isScarce == true -> HeroStamp.SCARCE
            else -> null
        }
    }
    /** Null — без великого слова, лише пояснення: минула зустріч чи афіша без джерела й ціни. */
    val guestBar: DetailBar? get() {
        if (cancelled) return DetailBar.Cancelled
        listing?.let {
            return when {
                myTickets.isNotEmpty() && !ended -> DetailBar.OwnTicket
                !it.hasSource && it.priceMin == null -> null
                it.isFree == true -> DetailBar.Free
                else -> it.priceMin?.let { price -> DetailBar.PriceFrom(price) } ?: DetailBar.PriceAtSource
            }
        }
        val room = room ?: return null
        return when {
            ended -> null
            room.joined && !organizer -> DetailBar.Yours
            else -> room.price?.let { DetailBar.Price(it) } ?: DetailBar.Free
        }
    }
    val orgBar: OrgBar get() {
        val room = room
        return when {
            cancelled -> OrgBar.Cancelled
            ended -> OrgBar.Ended
            room == null || room.capacity <= 0 -> OrgBar.Organize
            room.seatsLeft > 0 -> OrgBar.SeatsLeft(room.seatsLeft)
            queue > 0 -> OrgBar.Queue(queue)
            else -> OrgBar.Full
        }
    }
    val companionOf: CompanionParent? get() = room?.companionOf
    val pendingMeet: PendingMeet? get() = room?.pendingMeet?.takeIf { !cancelled }
    val canMoveMeet: Boolean get() = organizer && companionOf?.startsAt != null && !cancelled && !started
    val myRating: EventRating? get() = ratings.firstOrNull { it.mine }
    val cancelled: Boolean get() = event?.isCancelled == true
    val payOnline: Boolean get() = room?.payOnline == true
    fun canWriteTo(userId: String): Boolean =
        organizer && userId != this.userId && (requests.any { it.userId == userId } || attendees.any { it.userId == userId })
    /** Минулу подію не зберегти: закладки гостя й «Мої події» її однаково прибирають. Збережену можна прибрати. */
    val canSave: Boolean get() = saved || !ended
    /** Скасована чи відкладена афіша: головна дія — повернути квиток там, де купували. */
    val refundable: Boolean get() = listing?.let { (cancelled || it.state == ListingState.POSTPONED) && it.sellers.isNotEmpty() } == true
    val canAddTicket: Boolean get() = event?.listing != null && myTickets.isEmpty() && !ended && !cancelled
    /** Картці квитків є що показати: штамп стану, продавця, час перевірки чи «Зберегти» (до кінця). Минула подія без них — без порожньої картки. */
    val hasTicketsCard: Boolean get() = listing?.let {
        !ended || cancelled || it.isWithdrawn || it.isMoved || it.sellerReport != null || it.sellers.any { s -> s.live } || checked != null
    } == true
    val canInvite: Boolean get() = event?.isCalledOff == false && !ended
    val shareMode: ShareMode get() = event?.takeIf { !ended }?.let { ShareRules.mode(it, userId, Clock.System.now()) } ?: ShareMode.FRIEND
    val room: Gathering? get() = event?.gathering
    val listing: Listing? get() = event?.listing
    val full: Boolean get() = room?.isFull == true
    /** Блок порога «Зберемо — проведемо» (docs/gathering.md): до кінця події, після рішення — що вирішилось. */
    val gather: GatherGoal? get() = room?.goal?.takeIf { !ended }
    /** «Ви в списку. Бракує ще k — покличте друзів»: записаному, поки подія збирається. */
    val callFriends: Boolean get() = gather?.state == GatherState.GATHERING && room?.joined == true && canInvite
    val hasChat: Boolean get() = room != null && (organizer || room!!.joined)
    val canAsk: Boolean get() = room != null && !organizer && event?.organizerId != null && event.isCalledOff == false && !ended
    val myQuestion: QuestionThread? get() = if (organizer) null else questions.firstOrNull { it.askerId == userId }
    /** Лише https: інше посилання з сервера не відкриваємо. */
    val contactUrl: String? get() = room?.contactUrl?.takeIf { it.startsWith("https://") }

    /** Афіша — першою: кнопка, що гарантовано отримає відмову, гірша за відсутність кнопки. */
    val action: DetailAction
        get() = when {
            event == null -> DetailAction.NONE
            listing != null ->
                if (listing!!.isWithdrawn || !listing!!.hasSource || sessionStarted) DetailAction.NONE
                else DetailAction.TICKETS
            cancelled -> DetailAction.CANCELLED
            organizer -> DetailAction.ORGANIZER
            ended -> DetailAction.NONE
            room == null -> DetailAction.NONE
            room!!.awaitingApproval -> DetailAction.REQUESTED
            room!!.joined -> DetailAction.LEAVE
            waitlisted -> DetailAction.LEAVE_WAITLIST
            room!!.approvalRequired -> DetailAction.REQUEST
            full -> DetailAction.JOIN_WAITLIST
            else -> DetailAction.JOIN
        }

    companion object {
        val Empty = DetailScreenState()
        private const val TILE_SEATS = 14
    }
}

/** [from] — звідки відкрили, для `event_view`; null — сказав [PoruchApp.selectEvent] або невідомо. */
class DetailPresenter(
    private val app: PoruchApp,
    private val openedId: String,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    compute: CoroutineDispatcher = Dispatchers.Default,
    private val clock: Clock = Clock.System,
    from: String? = null
) {
    constructor(app: PoruchApp, openedId: String, from: String?) :
        this(app, openedId, CoroutineScope(SupervisorJob() + Dispatchers.Main), from = from)

    @Volatile var sessionId: String = openedId
        private set

    @Volatile private var pendingId: String? = null
    /** Повернення на екран забирає слот знову, але це не новий перегляд. */
    @Volatile private var viewed: String? = null
    /**
     * Останні деталі цього екрана й чиї вони (акаунт). Слот відкритої події один: без них картка під стосом гасла б у
     * завантаження, і «назад» вертав би на її початок, а не туди, звідки пішли.
     */
    @Volatile private var held: Pair<String?, DetailState>? = null
    private var anchor: Event? = null
    private var carousel: List<EventSession> = emptyList()
    private var nearby: List<EventIndexEntry> = emptyList()
    @Volatile private var shown = false
    private var carouselFrom: Triple<Event, List<EventIndexEntry>, List<EventIndexEntry>>? = null
    private var nearbyFrom: PlaceEvents? = null
    private var similar: Similar? = null
    private var similarFrom: List<Any?> = emptyList()

    init {
        // Тут, а не з view: презентер переживає перестворення view, і запит іде один раз.
        app.detailScreens.add(this)
        if (from != null) app.openingFrom(openedId, from)
        claim(openedId)
        // Зміна акаунта чистить слот відкритої події й скасовує її запит: екран зверху просить свою знову, навіть ще не
        // показану (посилання, а сеанс злетів), інакше крутив би завантаження без кінця чи писав «недоступна».
        scope.launch {
            app.state.map { it.session.userId }.distinctUntilChanged().drop(1).collect {
                if (app.detailScreen === this@DetailPresenter) claim(sessionId)
            }
        }
    }

    private fun claim(id: String) {
        PoruchLog.d("detail") { "claim ${id.shortId()}" }
        app.detailScreen = this
        app.openEvent(id, view = id != viewed, held = heldFor(id, app.state.value))
        viewed = id
    }

    /** Початкове значення — згортка поточного стану, а не `Empty`: перший кадр уже з карткою, з якої тапнули. */
    val state: StateFlow<DetailScreenState> = app.state
        .distinctUntilChanged { old, new -> sameInputs(old, new) }
        .map { derive(it) }
        .flowOn(compute)
        .stateIn(scope, SharingStarted.Eagerly, derive(app.state.value))

    init {
        scope.launch { state.map { it.similarMissing }.distinctUntilChanged().collect { if (it.isNotEmpty()) app.fetchCards(it) } }
    }

    /** Спершу [pendingId], потім запит: згортка має впізнати картку нового вечора. */
    fun pickSession(id: String) {
        if (id == sessionId) return
        pendingId = id
        claim(id)
    }

    fun reopen() {
        if (shown && app.state.value.detail.event?.id != sessionId) claim(sessionId)
    }

    suspend fun refresh() = app.reloadEvent(sessionId)

    fun cardId(): String = app.cardIdOf(sessionId)

    /** [keepSlot] — «На мапі»: слот відкритої події переходить мапі як фокус. */
    fun release(keepSlot: Boolean = false) {
        val screens = app.detailScreens
        val newer = screens.indexOf(this).takeIf { it >= 0 }?.let { screens.drop(it + 1).lastOrNull() }
        screens.remove(this)
        if (app.detailScreen === this) {
            app.detailScreen = null
            app.closePerson()
            // Старий екран може відпустити слот уже після нового (iOS: посилання з розмови замінює стос) — слот повертається новішому.
            if (!keepSlot && newer != null) newer.claim(newer.sessionId)
            else if (!keepSlot && app.state.value.detail.event?.id == sessionId) app.dismissEvent()
        }
        scope.cancel()
    }

    fun observe(onChange: (DetailScreenState) -> Unit): Subscription {
        val job = scope.launch { state.collect { onChange(it) } }
        return Subscription { job.cancel() }
    }

    private fun sameInputs(old: AppState, new: AppState): Boolean =
        old.detail === new.detail && old.library === new.library && old.session === new.session &&
            old.person === new.person && old.map.index === new.map.index && old.home.index === new.home.index &&
            old.mutating == new.mutating && old.createdCompanion == new.createdCompanion && old.invite === new.invite &&
            old.matchedCompanion == new.matchedCompanion && old.tickets === new.tickets && old.chatUnread === new.chatUnread &&
            old.cards === new.cards && old.cardsMissing === new.cardsMissing && old.city === new.city && old.taste === new.taste

    /** Поки слот тримає інший екран, рейка лишається від своєї події. */
    private fun similarTo(event: Event?, shared: AppState): Similar? {
        if (event == null) return similar
        val from = listOf(event, shared.home.index, shared.map.index, shared.city, shared.taste)
        if (from.indices.any { from[it] !== similarFrom.getOrNull(it) }) {
            val city = shared.city.let { HomeLocation(it.name, it.latitude, it.longitude) }
            similar = if (shared.organizes(event)) null
                else SimilarRules.pick(event, city, shared.home.index, shared.map.index, shared.taste, clock.now())
            similarFrom = from
        }
        return similar
    }

    /** До першої картки, що ще їде: решта дописується в кінець, і рейка під пальцем не міняється. */
    private fun railOf(similar: Similar?, shared: AppState): SimilarRail? {
        val cards = similar?.picks.orEmpty().filter { it.id !in shared.cardsMissing }.takeWhile { it.id in shared.cards }
            .map { SimilarCard(shared.cards.getValue(it.id), it.same) }
        return if (similar != null && cards.size >= SimilarRules.MIN) SimilarRail(similar.kind, cards, similar.all) else null
    }

    private fun heldFor(id: String, now: AppState): DetailState? =
        held?.takeIf { it.first == now.session.userId }?.second?.takeIf { it.event?.id == id }

    private fun derive(live: AppState): DetailScreenState {
        pendingId?.let { pending ->
            if (live.detail.event?.id == pending) { sessionId = pending; pendingId = null }
        }
        // Подію злили в живу, поки ми тримали старий id: дії йдуть уже на живу.
        val merged = live.detail.event?.takeIf { live.detail.mergedFrom == sessionId }
        if (merged != null) { sessionId = merged.id; viewed = merged.id }
        val eventId = sessionId
        val owns = live.detail.event?.id == eventId
        if (owns) held = live.session.userId to live.detail
        // Слот порожній, а екран той самий — подію закрили (заблокований організатор, вихід), тримати нічого.
        val taken = !owns && (live.detail.event != null || live.detail.loading || app.detailScreen !== this)
        val shared = heldFor(eventId, live)?.takeIf { taken }?.let { live.copy(detail = it) } ?: live
        val event = shared.detail.event?.takeIf { it.id == eventId }
        if (event != null && (event.id == openedId || event === merged)) anchor = event
        // Перебудова лише при зміні картки або індексу: пошук прокату проходить увесь індекс.
        val source = anchor
        val from = carouselFrom
        if (source != null && (from == null || from.first !== source || from.second !== shared.map.index || from.third !== shared.home.index)) {
            carousel = shared.sessionsOf(source)
            nearby = shared.othersAt(source)
            carouselFrom = Triple(source, shared.map.index, shared.home.index)
            nearbyFrom = shared.detail.placeEvents
        } else if (source != null && nearbyFrom !== shared.detail.placeEvents) {
            nearby = shared.othersAt(source)
            nearbyFrom = shared.detail.placeEvents
        }
        if (event != null) shown = true
        val now = clock.now()
        val similar = similarTo(event, shared)
        return DetailScreenState(
            event = event,
            sessionId = eventId,
            sessions = if (event?.isCancelled == true) carousel.map { if (it.id == event.id) it.copy(cancelled = true) else it } else carousel,
            sessionStarted = event != null && carousel.size > 1 && !event.isMultiDay && event.hasStarted(now),
            othersHere = nearby,
            attendees = shared.detail.attendees,
            // Слот порожній після показу: його забрав інший екран деталей, `reopen` попросить назад. Це завантаження, не «недоступна».
            loading = shared.detail.loading || (shown && event == null),
            offline = event == null && !shown && !shared.detail.loading && shared.detail.failure is AppError.Network,
            mutating = shared.mutating,
            signedIn = shared.signedIn,
            saved = shared.isSaved(eventId),
            waitlisted = shared.isWaitlisted(eventId),
            organizer = event != null && shared.organizes(event),
            requests = shared.detail.joinRequests,
            ended = event?.hasEnded(now) == true,
            started = event?.hasStarted(now) == true,
            canRate = event != null && RatingRules.canRate(event, now),
            ratings = shared.detail.ratings,
            person = shared.person,
            userId = shared.session.userId,
            organizerAvatar = shared.detail.organizerAvatar,
            safety = shared.detail.safety,
            curfew = shared.detail.curfewNote(now),
            companions = if (event != null) shared.detail.companions.orEmpty() else emptyList(),
            canSeekCompany = event != null && shared.detail.canSeekCompany(now),
            canWantCompany = event != null && CompanyRules.canIntend(event, now),
            companyTeaser = shared.detail.company?.takeIf { event != null },
            companyPeople = if (event != null) shared.detail.companyPeople else emptyList(),
            questions = if (event != null) shared.detail.questions else emptyList(),
            companyPhotoHint = shared.detail.company?.mine == true && shared.library.profile?.let { it.avatarUrl == null } == true,
            matchedCompanion = shared.matchedCompanion?.takeIf { owns },
            followingPlace = event?.placeId?.let { shared.isFollowing(FollowKind.PLACE, it) } == true,
            followedOrganizers = shared.library.follows.filter { it.kind == FollowKind.ORGANIZER }.mapTo(HashSet()) { it.targetId },
            createdCompanion = shared.createdCompanion?.takeIf { owns },
            // Запрошення могло лишитись під старим id злитої події.
            inviter = shared.invite?.takeIf { event != null && (it.first == eventId || it.first == shared.detail.mergedFrom) }?.second,
            checked = CheckedLabel.of(event?.listing?.checkedAt, now, TimeZone.currentSystemDefault()),
            myTickets = if (event != null) shared.tickets.filter { it.eventId == eventId } else emptyList(),
            queue = if (event != null && shared.organizes(event)) shared.library.queues[eventId] ?: 0 else 0,
            chatUnread = shared.chatUnread.firstOrNull { it.eventId == eventId }?.takeIf { event != null },
            similar = railOf(similar, shared),
            similarMissing = similar?.picks.orEmpty().map { it.id }.filter { it !in shared.cards && it !in shared.cardsMissing },
            lineup = event?.artists.orEmpty().distinctBy { it.id }.sortedBy { it.role == ArtistRole.HOST }
                .map { LineupFollow(it, shared.isFollowing(FollowKind.ARTIST, it.id)) }
        )
    }
}
