package app.poruch.shared

import app.poruch.account.AccountActions
import app.poruch.domain.*
import app.poruch.events.EventActions
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

class PoruchApp internal constructor(
    events: EventDiscovery,
    saved: SavedEvents,
    authoring: EventAuthoring,
    participation: EventParticipation,
    requests: EventRequests,
    chat: EventChat,
    push: PushTokens? = null,
    follows: Follows? = null,
    auth: AuthRepository,
    geo: GeoSearchRepository,
    eventActions: EventActions,
    accountActions: AccountActions,
    preferences: PreferencesRepository? = null,
    safety: SafetyRepository? = null,
    profiles: ProfileRepository? = null,
    tasteStore: TasteStore? = null,
    creationIdentity: CreationIdentityStore? = null,
    timeZones: TimeZoneLocator? = null,
    addresses: AddressSearch? = null,
    reminderStore: ReminderPreferenceStore? = null,
    private val cityStore: CityStore? = null,
    reminders: ReminderScheduler? = null,
    seenRequests: SeenRequestStore? = null,
    requestNotifier: RequestNotifier? = null,
    seenMessages: SeenRequestStore? = null,
    chatNotifier: ChatNotifier? = null,
    analyticsStore: AnalyticsPreferenceStore? = null,
    pendingPush: PendingUnregisterStore? = null,
    private val boughtAsked: SeenRequestStore? = null,
    deviceTouch: DeviceTouchStore? = null,
    guestSaves: GuestSavedStore? = null,
    private val tickets: TicketStore? = null,
    guestArtists: GuestArtistStore? = null,
    zoneStore: ZoneStore? = null,
    goodDays: SeenRequestStore? = null,
    tripRepository: TripRepository? = null,
    tripStore: TripStore? = null,
    tripNow: () -> Instant = { Clock.System.now() },
    config: AppConfig = AppConfig("", ""),
    /** Стан живе на головному потоці: його читають і Compose, і SwiftUI. */
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    private val compute: CoroutineContext = EmptyCoroutineContext
) {
    private val startCity = cityStore?.read()?.let { HomeLocation(it.name, it.latitude, it.longitude) } ?: config.home

    // Відповіді читаємо синхронно: від них залежить, чи перший кадр — онбординг чи застосунок.
    private val store = AppStore(
        AppState(
            session = SessionState(
                userId = auth.session.value?.userId, providers = auth.session.value?.providers.orEmpty(),
                methods = auth.session.value?.methods.orEmpty()
            ),
            taste = tasteStore?.read() ?: Taste(),
            remindersEnabled = reminderStore?.enabled() ?: false,
            digestEnabled = reminderStore?.digestEnabled() ?: true,
            chosenBells = reminderStore?.digestBells(),
            digestServed = deviceTouch?.last()?.served == true,
            analyticsEnabled = analyticsStore?.enabled() ?: true,
            city = CityState(startCity.city, startCity.latitude, startCity.longitude),
            library = if (auth.session.value == null) LibraryState(
                savedIds = guestSaves?.ids().orEmpty(),
                follows = guestArtists?.artists().orEmpty().map { Follow(FollowKind.ARTIST, it.id, it.name) }
            ) else LibraryState(),
            tickets = tickets?.all().orEmpty(),
            zones = zoneStore?.zones().orEmpty()
        ),
        scope
    )
    val state: StateFlow<AppState> get() = store.state

    private val discovery = DiscoveryEngine(events, geo, store, scope, startCity, compute, cityStore)
    private val library = UserLibrary(
        events, saved, participation, requests, chat, auth, preferences, safety, profiles, follows, tasteStore, store, scope,
        guestSaves, guestArtists, compute
    )
    private val chatEngine = ChatEngine(chat, store, scope, profiles)
    private val reloader = Reloader(discovery, library)
    private val pushSync = PushSync(push, seenRequests, seenMessages, store, pendingPush, deviceTouch)
    private val places = PlaceLookup(addresses, timeZones, scope)
    private val followUseCases = FollowUseCases(follows, events, store, library, discovery, guestArtists)
    private val zoneUseCases = ZoneUseCases(store, library, authoring, zoneStore)
    private val eventUseCases = EventUseCases(
        events, saved, authoring, participation, requests, eventActions, creationIdentity, store, library, reloader,
        followUseCases, goodDays, compute
    )
    private val tripUseCases = TripUseCases(tripRepository, tripStore, store, eventUseCases, tripNow)
    private val identity = IdentitySync(auth, store, discovery, library, chatEngine, pushSync, eventUseCases)
    private val sessionUseCases = SessionUseCases(auth, accountActions, store, identity, pushSync, safety, profiles)
    private val safetyUseCases = SafetyUseCases(safety, store, library, reloader)
    private val profileUseCases = ProfileUseCases(profiles, store, scope)
    private val tasteUseCases = TasteUseCases(tasteStore, preferences, reminderStore, store, analyticsStore)

    init {
        // Перемикач збору — до першої події: `first_open` не має піти, якщо людина відмовилась.
        PoruchAnalytics.enabled = state.value.analyticsEnabled
        discovery.onQueryChanged = library::dismiss
        library.afterAccountLoad = eventUseCases::publishPending
        safetyUseCases.onAgeDeclared = eventUseCases::publishPending
        profileUseCases.onNamed = eventUseCases::publishPending
        sessionUseCases.confirmAdult = { safetyUseCases.confirmed(tell = false) }
        identity.start()
        // Перед `pushSync`: дім поїздок наздоганяє місто афіші, а пристрій пишеться з обома — навпаки писався б двічі.
        tripUseCases.start()
        pushSync.retryPending()
        pushSync.start()
        followUseCases.startRadar()
        // Без диспетчера: інакше головний потік ставить запит видачі в чергу за першим кадром і сплеш чекає зайву секунду.
        discovery.refresh(start = CoroutineStart.UNDISPATCHED)
        loadMyEvents()
        if (reminders != null) ReminderSync(state, reminders, reminderStore, scope, compute).start()
        if (requestNotifier != null && seenRequests != null) RequestAlertSync(state, seenRequests, requestNotifier, scope).start()
        if (chatNotifier != null && seenMessages != null) ChatAlertSync(state, seenMessages, chatNotifier, scope).start()
    }

    fun observe(onChange: (AppState) -> Unit): Subscription {
        val job = scope.launch { state.collect { onChange(it) } }
        return Subscription { job.cancel() }
    }

    // Входи пушів і мережі платформа кличе з будь-якого потоку (FCM — з фонового), а стан і рушії живуть на головному:
    // тіло — завжди в [scope].

    fun pushTokenChanged(token: String, platform: PushPlatform) {
        scope.launch { pushSync.tokenChanged(token, platform) }
    }

    /** Кличеться на кожне відкриття: так сервер знає, коли пристрій відкривали (канал повернення). */
    fun notificationsAllowed(allowed: Boolean, quiet: Boolean = false) {
        scope.launch { pushSync.notificationsAllowed(allowed, quiet) }
    }

    /**
     * [eventId] пуша про зміну (`moved`/`cancelled`, зокрема поріг: `change` = `gathered`/`unmet`/`gather_short`) — картка
     * в стрічці й на мапі застаріла; відкриту подію оновлює [resume].
     */
    fun pushReceived(kind: String, key: String, eventId: String?) {
        scope.launch {
            pushSync.received(kind, key)
            if (kind == "question") library.refreshQuestions()
            if (kind in EVENT_CHANGE_KINDS && eventId != null && eventId in state.value.cards) discovery.reloadCard(eventId)
            resume()
        }
    }

    private var offline = false

    /** Росте з кожним поверненням мережі: екран поїздки перечитує себе. */
    internal val networkRestores = MutableStateFlow(0)

    fun networkChanged(available: Boolean) {
        scope.launch {
            val restored = available && offline
            offline = !available
            if (restored) {
                discovery.networkRestored(); library.retryDetail(); chatEngine.pollNow()
                if (state.value.library.offline) library.load()
                tripUseCases.networkRestored()
                networkRestores.value++
            }
        }
    }

    fun refresh() = discovery.refresh()

    fun loadMore(upTo: Int) = discovery.materialize(upTo)

    fun loadCards(ids: List<String>) = discovery.loadCards(ids)

    /** Як [loadCards], але не скасовує картки, що ще їдуть. */
    fun fetchCards(ids: List<String>) = discovery.fetchCards(ids)

    fun cardIdOf(id: String): String = state.value.cardIdOf(id)

    fun searchArea(south: Double, west: Double, north: Double, east: Double) =
        discovery.searchArea(south, west, north, east)

    fun setSearchText(query: String) = discovery.setSearchText(query)
    fun focusPlace(place: Place) = discovery.focusPlace(place)
    fun placeFocusShown() = discovery.placeFocusShown()
    fun selectDistrict(hit: DistrictHit, fromHome: Boolean) =
        discovery.selectDistrict(hit.district, if (fromHome) "home" else "map", hit.upcoming)
    fun pickDistrict(hit: DistrictHit) = discovery.selectDistrict(hit.district, "picker", hit.upcoming)
    fun clearDistrict(fromEmpty: Boolean) = discovery.clearDistrict(if (fromEmpty) "empty" else "chip")
    fun setHomeSearchText(query: String) = discovery.homeFeed.setSearchText(query)
    fun setHomeSearchEverywhere(everywhere: Boolean) = discovery.homeFeed.setSearchEverywhere(everywhere)
    fun cancelHomeSearch() = discovery.homeFeed.cancelSearch()
    internal fun setHomeTime(filter: FeedFilter) = discovery.homeFeed.setTime(filter)
    internal fun setHomeDay(filter: FeedFilter) = discovery.homeFeed.setDay(filter)
    fun setHomeSearchCategory(category: EventCategory?) = discovery.homeFeed.setSearchCategory(category)
    fun setHomeSearchDate(filter: DateFilter) = discovery.homeFeed.setSearchDate(filter)
    fun setOnlyAvailable(available: Boolean) = discovery.setOnlyAvailable(available)

    fun showPeopleOnMap() = discovery.showOnMap(available = true)

    fun showEverythingOnMap() = discovery.showOnMap(available = false)
    fun setCategory(category: EventCategory?) = discovery.setCategory(category)
    fun setDateFilter(filter: DateFilter) = discovery.setDateFilter(filter)

    /** «Усе на мапі» з панелі дня: мапа з тим самим днем. «Безкоштовних» на мапі нема — з них уся афіша дня. */
    fun showDayOnMap(day: FeedFilter?) {
        showEverythingOnMap()
        setDateFilter(
            when (day?.kind) {
                FeedFilterKind.TODAY, FeedFilterKind.FREE -> DateFilter.TODAY
                FeedFilterKind.TOMORROW -> DateFilter.TOMORROW
                FeedFilterKind.WEEKEND -> DateFilter.WEEKEND
                else -> DateFilter.ANY
            }
        )
    }

    /** «Усі N» з рейки «Схоже»: мапа міста з тим самим жанром. */
    fun showGenreOnMap(category: EventCategory) {
        showEverythingOnMap()
        setCategory(category)
    }
    fun searchCity(query: String) = discovery.searchCity(query)
    fun selectCity(city: CityResult) = discovery.selectCity(city, manual = true)
    fun locatedCity(city: CityResult) = discovery.locatedCity(city)
    fun followLocation(city: CityResult) = discovery.selectCity(city, manual = false)

    /**
     * Крок «Де шукаємо?». Визначене ([located]) не закріплюємо: наступне визначення на головній його оновить. Обране — ручне,
     * тож головна вже не питає про геолокацію ([cityChosen]). Артисти — з міста, якщо в ньому є афіша, інакше з усієї країни.
     */
    fun chooseCity(city: CityResult, located: Boolean) {
        discovery.selectCity(city, manual = !located)
        followUseCases.loadPopular(everywhere = radarCity(store.value) == null)
    }

    /** Місто обрано руками (в онбордингу чи на мапі): системне питання про геолокацію вже ні до чого. */
    fun cityChosen(): Boolean = cityStore?.manual() == true

    fun searchAddress(query: String, latitude: Double, longitude: Double, city: String, onFound: (List<PlaceResult>) -> Unit) =
        places.searchAddress(query, latitude, longitude, city, onFound)

    fun resolveAddress(latitude: Double, longitude: Double, onFound: (PlaceResult?) -> Unit) =
        places.resolveAddress(latitude, longitude, onFound)

    fun resolveTimeZone(latitude: Double, longitude: Double, onResolved: (String?) -> Unit) =
        places.resolveTimeZone(latitude, longitude, onResolved)

    fun selectEvent(id: String) = library.select(id)

    fun selectEvent(id: String, from: String) = library.select(id, from = from)

    /** Для екрана, що сам відкриває свою подію ([DetailPresenter]): назвати джерело, не чіпаючи відкритої. */
    internal fun openingFrom(id: String, from: String) = library.openingFrom(id, from)

    fun createStarted(from: String) = PoruchAnalytics.track("create_start", "from" to from, "guest" to !state.value.signedIn)

    fun createStep(step: String, draft: Boolean, mediaCount: Int) = PoruchAnalytics.track(
        "create_step", "step" to step, "draft" to draft, "guest" to !state.value.signedIn, "media_count" to mediaCount
    )

    fun createFromAfisha() {
        createStep("afisha", false, 0)
        store.tell(AppMessage.PICK_AFISHA_EVENT)
    }

    fun mediaAdded(kind: MediaKind) = PoruchAnalytics.track("media_add", "kind" to kind.key)

    fun createBlocked(step: String, field: DraftField) =
        PoruchAnalytics.track("create_blocked", "step" to step, "field" to field.name.lowercase())

    fun openEvent(id: String) = openEvent(id, view = true)

    internal fun openEvent(id: String, view: Boolean, held: DetailState? = null) {
        library.select(id, full = true, view = view, held = held)
        discovery.prefetch(state.value.sessionsOf(id).map { it.id }.filter { it != id })
    }

    fun dismissEvent() = library.dismiss()

    /** Лише цей екран звільняє слот відкритої події: екрани знімають запізно (iOS `deinit`, Android `onCleared`). */
    internal var detailScreen: DetailPresenter? = null
    internal val detailScreens = ArrayList<DetailPresenter>()
    fun loadMyEvents() = library.load()

    /** Для `init` презентерів: вкладка, відкрита одразу після запуску, не перечитує ще раз усю бібліотеку. */
    internal fun loadMyEventsIfStale() = library.loadIfStale()

    fun resume() {
        reloader.resumed(); pushSync.retryPending(); tripUseCases.resumed()
    }

    /** Повертається, коли відповіді приїхали. Збій не кидає: він уже в [AppState.notice]. */
    suspend fun reloadAll() {
        tripUseCases.reload()
        reloader.all(); reloader.awaitAll()
    }

    suspend fun reloadMyEvents() {
        loadMyEvents(); library.awaitList()
    }

    suspend fun reloadEvent(id: String) {
        openEvent(id); library.awaitDetail()
    }

    fun openChat(eventId: String) = chatEngine.open(eventId)
    fun openQuestion(eventId: String, askerId: String) = chatEngine.open(eventId, askerId)
    /** Чужий чат не чіпаємо: пуш з чату в чат відкриває новий раніше, ніж іде старий екран. */
    fun closeChat(eventId: String) {
        val thread = state.value.chat?.takeIf { it.eventId == eventId }?.thread
        if (chatEngine.openEventId == eventId) chatEngine.close()
        if (thread != null) library.refreshQuestions()
    }
    fun sendMessage(text: String) = chatEngine.send(text)

    /** [jpeg] — без метаданих: платформа вже їх зняла. */
    fun sendPaymentProof(jpeg: ByteArray, caption: String) = chatEngine.send(caption, proof = jpeg)

    fun consumeFailedDraft(): String? = chatEngine.consumeFailedDraft()
    fun deleteMessage(messageId: String) = chatEngine.delete(messageId)
    fun reportMessage(messageId: String, reason: ReportReason, details: String? = null) =
        safetyUseCases.reportMessage(messageId, reason, details)

    fun joinEvent(id: String) = eventUseCases.join(id)
    fun requestOnlineEvent(id: String) = eventUseCases.requestOnline(id)
    fun joinWaitlist(id: String) = eventUseCases.joinWaitlist(id)
    fun leaveWaitlist(id: String) = eventUseCases.leaveWaitlist(id)
    fun leaveEvent(id: String) = eventUseCases.leave(id)
    fun cancelEvent(id: String) = eventUseCases.cancel(id)
    fun rateEvent(
        id: String, score: Int, comment: String? = null, tags: List<RatingTag> = emptyList(), followOrganizer: Boolean? = null
    ) = eventUseCases.rate(id, score, comment, tags, followOrganizer)

    fun toggleSaved(id: String) = eventUseCases.toggleSaved(id)

    /** [from] — для `save`: звідки зберегли («collection»). */
    fun toggleSaved(id: String, from: String) = eventUseCases.toggleSaved(id, from)
    fun createEvent(draft: EventDraft) = eventUseCases.create(draft)

    fun cancelPendingPublish() = eventUseCases.cancelPendingPublish()

    suspend fun fillFromAnnouncement(text: String, city: String, timeZone: String): AnnouncementFill =
        eventUseCases.announce(text, city, timeZone)

    fun repeatDraft(event: Event): EventDraft? {
        if (!state.value.organizes(event)) return null
        return EventRepeat.draft(event, Clock.System.now())?.also {
            PoruchAnalytics.track("repeat_event", "media" to it.media?.size)
        }
    }

    fun threadsPost(event: Event): String {
        PoruchAnalytics.track("share", "kind" to "threads")
        return ThreadsPost.text(event)
    }

    fun moveCompanion(id: String, meetAt: String) = eventUseCases.moveCompanion(id, meetAt)

    fun createCompanion(parentId: String, meetAt: String, note: String?, capacity: Int) =
        eventUseCases.createCompanion(parentId, meetAt, note, capacity)

    fun wantCompany() = eventUseCases.wantCompany()
    fun dropCompany() = eventUseCases.setCompanyIntent(false)
    fun sayCompanyYes(userId: String) = eventUseCases.sayCompanyYes(userId)
    fun editDraft(event: Event): EventDraft? = if (state.value.organizes(event)) EventEdit.draft(event) else null

    /** [EventDraft.media] null — медіа не чіпаємо; список звіряється з сервером ([EventUseCases.update]). */
    fun updateEvent(id: String, draft: EventDraft) = eventUseCases.update(id, draft)

    fun approveMember(eventId: String, userId: String) =
        eventUseCases.approveMember(eventId, userId)

    fun declineMember(eventId: String, userId: String) =
        eventUseCases.declineMember(eventId, userId)

    fun setFollowing(kind: FollowKind, targetId: String, name: String, following: Boolean) =
        followUseCases.set(kind, targetId, name, following)

    /** Платформа спершу запам'ятовує [Follow.fresh] для бейджів на екрані: цей виклик їх обнуляє. */
    fun followsSeen() = followUseCases.seen()

    fun openPlace(placeId: String) = followUseCases.openPlace(placeId)

    fun openArtist(artistId: String, name: String? = null, kind: ArtistKind? = null) = followUseCases.openArtist(artistId, name, kind)
    fun closeArtist() = followUseCases.closeArtist()

    fun followArtist(artistId: String, name: String, from: String) =
        followUseCases.set(FollowKind.ARTIST, artistId, name, true, from)

    fun followArtists(picked: List<PopularArtist>, from: String) = picked.forEach { followArtist(it.artistId, it.name, from) }

    fun loadPopularArtists(everywhere: Boolean) = followUseCases.loadPopular(everywhere)

    fun toggleDistrictZone(district: District, from: String) = zoneUseCases.toggleDistrict(district, from)
    fun followCircle(latitude: Double, longitude: Double, radiusM: Int, from: String) = zoneUseCases.followCircle(latitude, longitude, radiusM, from)
    fun removeZone(key: String) = zoneUseCases.remove(key)
    fun zoneAudience(latitude: Double, longitude: Double, onCounted: (Int?) -> Unit) = zoneUseCases.audience(latitude, longitude, onCounted)

    fun searchArtists(text: String) = followUseCases.searchArtists(text)

    fun radarPickerClosed(shown: Int, picked: Int, from: String) = PoruchAnalytics.track(
        "radar_picker", "shown" to shown, "picked" to picked, "from" to from, "searched" to followUseCases.searched
    )

    fun pushOpened(reason: String) =
        PoruchAnalytics.track("push_open", "reason" to reason, "guest" to (!state.value.signedIn).takeIf { reason == "saved" })

    fun winbackOpened(step: Int) = PoruchAnalytics.track("push_open", "reason" to "winback", "step" to step)

    fun authWall(action: String) = PoruchAnalytics.track("auth_wall", "action" to action)

    fun saveTaste(interests: List<EventCategory>, times: List<TimeSlot>, crowd: Crowd) =
        tasteUseCases.save(interests, times, crowd)

    fun skipOnboarding() = tasteUseCases.skipOnboarding()

    /**
     * Кінець онбордингу: шукач стежить за обраними артистами й районами, інтереси доповнюють шаблони, а роль, що
     * закінчується створенням, просить відкрити редактор ([OnboardingAnswers.start]).
     */
    fun finishOnboarding(answers: OnboardingAnswers) {
        if (answers.role == Purpose.FIND) {
            if (answers.artistsShown > 0) {
                followArtists(answers.artists, ONBOARDING)
                radarPickerClosed(answers.artistsShown, answers.artists.size, ONBOARDING)
            }
            // `toggleDistrictZone` — перемикач: уже відстежені не чіпаємо, інакше він їх зняв би.
            val followed = state.value.zones.mapTo(HashSet()) { it.key }
            answers.districts.filter { Zone.Area(it.id, it.city, it.name).key !in followed }.forEach { toggleDistrictZone(it, ONBOARDING) }
        }
        finishOnboarding(answers.allInterests, answers.times, answers.crowd, answers.start)
    }

    /** Старий шлях: лишається, поки гілки застосунків не перейдуть на [finishOnboarding] з відповідями. */
    fun finishOnboarding(interests: List<EventCategory>, times: List<TimeSlot>, crowd: Crowd, start: CreateStart?) {
        tasteUseCases.save(interests, times, crowd)
        if (start != null) store.update { it.copy(createStart = start) }
    }

    fun createStartTaken() = store.update { it.copy(createStart = null) }

    /** Одразу на дотик: дорога далі залежить від відповіді ([OnboardingFlow.steps]). */
    fun choosePurpose(purpose: Purpose) = tasteUseCases.choosePurpose(purpose)

    /** [detail] — грубий вибір на кроці: `weekly`, `venue`, кількість місць. Ніяких текстів. */
    fun onboardingStep(step: OnboardingStep, detail: String?) = tasteUseCases.onboardingStep(step, detail)

    fun restartOnboarding() = tasteUseCases.restartOnboarding()
    fun toggleInterest(category: EventCategory) = tasteUseCases.toggleInterest(category)

    fun setRemindersEnabled(enabled: Boolean) = tasteUseCases.setRemindersEnabled(enabled)

    fun setDigestEnabled(enabled: Boolean) = tasteUseCases.setDigestEnabled(enabled)

    /** Порожньо — не надсилати. */
    fun setDigestBells(bells: List<DigestBell>) = tasteUseCases.setDigestBells(bells)

    /** Афіша для стрічки під дзвоником ([BellPresenter]); чекає першої видачі. */
    internal suspend fun digestPool(): DigestPool {
        val ready = state.first { it.home.loaded }
        return withContext(compute) { ready.digestPool() }
    }

    /** Найближчий дайджест, коли видача вибраного міста вже прийшла; null — слати нема про що. */
    suspend fun nextDigest(): WeekendDigest? {
        val ready = withTimeoutOrNull(NEXT_DIGEST_MS) { state.first { it.home.loaded && !it.home.loading } } ?: return null
        return withContext(compute) { ready.digests().minByOrNull { it.fireAtEpochMillis } }
    }

    /** Сповіщення, з яким питаємо про дайджест; null — питати не час ([DigestAsks]) або нема про що. */
    suspend fun digestAsk(): WeekendDigest? = if (tasteUseCases.digestAskDue(Clock.System.now())) nextDigest() else null

    fun digestPromptAnswered(granted: Boolean, from: String? = null) = tasteUseCases.digestPromptAnswered(granted, from, Clock.System.now())

    /** «Не зараз» чи змахнули: спитаємо ще. */
    fun digestPromptLater(from: String? = null) = tasteUseCases.digestPromptAnswered(null, from, Clock.System.now())

    fun deckCards(): List<Event> = DeckRules.pick(store.value.home.suggested, Clock.System.now(), DeckRules.FIRST)

    fun deckWeek(): String = DeckRules.week(Clock.System.now(), TimeZone.currentSystemDefault())

    fun deckAnswered(id: String, yes: Boolean, position: Int) {
        val category = store.value.home.let { it.suggested + it.events }.firstOrNull { it.id == id }?.category
        PoruchAnalytics.track("deck_answer", "yes" to yes, "position" to position, "category" to category?.key)
        if (yes && !store.value.isSaved(id)) toggleSaved(id)
    }

    fun deckDone(yesCount: Int, shown: Int, skipped: Boolean) =
        PoruchAnalytics.track("deck_done", "yes_count" to yesCount, "shown" to shown, "skipped" to skipped)

    fun tipAnswered(tip: String, action: String) = PoruchAnalytics.track("tip", "tip" to tip, "action" to action)

    fun digestOpened(id: Int, period: String) =
        PoruchAnalytics.track("digest_open", "week" to WeekendDigest.weekOf(id), "kind" to period)

    /** Тап по дайджесту сервера; [kind] — `DigestPeriod.key`, [angle] — `DigestAngle.key` з пуша. */
    fun digestPushOpened(kind: String, angle: String) =
        PoruchAnalytics.track("digest_open", "kind" to kind, "source" to "server", "angle" to angle)

    /** Поїздка з пуша «Підбірки» не відкриває, а відкриття сервер рахує за `digest_set`: питаємо набір [digest] лише для цього. */
    fun tripPushOpened(kind: String, digest: String) {
        digestPushOpened(kind, DigestAngle.TRIP.key)
        scope.launch { pushSync.digestSet(digest) }
    }

    internal suspend fun digestSet(id: String): DigestSet? = pushSync.digestSet(id)

    /** «Усе місто» з «Підбірки»: мапа з днями вікна; у будніх фільтра дати нема. */
    fun collectionMore(period: DigestPeriod, words: DigestWords) {
        PoruchAnalytics.track("collection_more", "kind" to period.key)
        showDayOnMap(FeedFilter(when (words) {
            DigestWords.WEEKEND, DigestWords.TWO_DAYS -> FeedFilterKind.WEEKEND
            DigestWords.TOMORROW -> FeedFilterKind.TOMORROW
            DigestWords.TODAY -> FeedFilterKind.TODAY
            else -> FeedFilterKind.ALL
        }))
    }

    fun eventShared() = PoruchAnalytics.track("share", "kind" to "event")

    suspend fun inviteLink(eventId: String): String = library.inviteLink(eventId)

    fun readTicket(text: String): TicketDraft =
        TicketReader.read(text, Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date)

    fun ticketMatch(draft: TicketDraft): String? =
        TicketMatch.match(draft, store.value.home.index, TimeZone.currentSystemDefault())

    fun ticketStartMillis(draft: TicketDraft): Long? =
        draft.start?.toInstant(TimeZone.currentSystemDefault())?.toEpochMilliseconds()

    /** [file] платформа вже скопіювала у сховище застосунку. */
    fun addTicket(
        id: String, file: String, kind: TicketKind, title: String, place: String?, startMillis: Long,
        count: Int, seats: List<TicketSeat>, eventId: String?, source: String, parsed: String, fingerprint: String?
    ) {
        val zone = TimeZone.currentSystemDefault()
        val ticket = WalletTicket(
            id = id, file = file, kind = kind, title = title.trim(), place = place?.trim()?.takeIf { it.isNotEmpty() },
            startsAt = Instant.fromEpochMilliseconds(startMillis).toString(), timeZone = zone.id,
            count = count.coerceAtLeast(1), seats = seats, eventId = eventId, addedAt = Clock.System.now().toString(),
            fingerprint = fingerprint
        )
        writeTickets(store.value.tickets.filterNot { it.id == id } + ticket)
        PoruchAnalytics.track(
            "wallet_import", "source" to source, "kind" to kind.name.lowercase(), "parsed" to parsed,
            "matched" to (eventId != null), "count" to ticket.count
        )
        if (eventId != null && !store.value.isSaved(eventId)) toggleSaved(eventId)
    }

    fun updateTicket(id: String, title: String, place: String?, startMillis: Long, eventId: String?) {
        val old = store.value.tickets.firstOrNull { it.id == id } ?: return
        val ticket = old.copy(
            title = title.trim(), place = place?.trim()?.takeIf { it.isNotEmpty() },
            startsAt = Instant.fromEpochMilliseconds(startMillis).toString(), timeZone = TimeZone.currentSystemDefault().id,
            eventId = eventId
        )
        writeTickets(store.value.tickets.filterNot { it.id == id } + ticket)
        PoruchAnalytics.track("wallet_edit", "matched" to (eventId != null), "relinked" to (eventId != old.eventId))
        if (eventId != null && !store.value.isSaved(eventId)) toggleSaved(eventId)
    }

    fun ticketWithFingerprint(fingerprint: String): WalletTicket? = store.value.tickets.firstOrNull { it.fingerprint == fingerprint }

    /** Файл стирає платформа; закладка лишається. */
    fun removeTicket(id: String) = writeTickets(store.value.tickets.filterNot { it.id == id })

    fun ticketShown(id: String) {
        val ticket = store.value.tickets.firstOrNull { it.id == id } ?: return
        val zone = TimeZone.currentSystemDefault()
        val dayOf = ticket.startInstant?.toLocalDateTime(zone)?.date == Clock.System.now().toLocalDateTime(zone).date
        PoruchAnalytics.track("wallet_open", "day_of" to dayOf)
    }

    fun ticketSent(id: String) {
        val ticket = store.value.tickets.firstOrNull { it.id == id } ?: return
        PoruchAnalytics.track("wallet_send", "count" to ticket.count)
    }

    /** Дошка поїздок: при першому показі й коли їй понад годину; [force] — перечитати зараз. */
    fun loadTrips(force: Boolean) = tripUseCases.load(force)

    fun setTripHome(city: String) = tripUseCases.setHome(city)

    /** Ставить і звичайну закладку на подію. */
    fun saveTrip(trip: Trip, back: TripBackKind) = tripUseCases.save(trip, back)

    /** Закладка на подію лишається. */
    fun removeTrip(eventId: String) = tripUseCases.remove(eventId)

    /** Відкривати треба повернуту адресу; null — не з `booking.uz.gov.ua`. [what] — `out` чи `back`. */
    fun tripLink(url: String, what: String): String? = tripUseCases.link(url, what)

    internal suspend fun tripFor(home: String, eventId: String): Trip? = tripUseCases.trip(home, eventId)

    internal fun refreshSavedTrip(fresh: Trip) = tripUseCases.refresh(fresh)

    private fun writeTickets(all: List<WalletTicket>) {
        val sorted = all.sortedBy { it.startsAt }
        tickets?.write(sorted)
        store.update { it.copy(tickets = sorted) }
    }

    private var leftForTickets: String? = null

    /** Відкривати треба повернутий URL: з `utm_source=poriad`. */
    fun ticketOpened(eventId: String, source: String, from: String, url: String): String {
        PoruchAnalytics.track("ticket_open", "source" to source, "from" to from)
        if (from == "trip") PoruchAnalytics.track("trip_buy", "what" to "event")
        leftForTickets = eventId.takeIf { from != "refund" }
        return EventLinks.ticket(url)
    }

    /** Питання вважається поставленим, щойно віддали `true`. */
    fun takeBoughtPrompt(eventId: String): Boolean {
        if (leftForTickets != eventId) return false
        leftForTickets = null
        val asked = boughtAsked ?: return false
        if (state.value.tickets.any { it.eventId == eventId } || eventId in asked.seen()) return false
        asked.markSeen(setOf(eventId))
        PoruchLog.i("action") { "boughtPrompt ${eventId.shortId()}" }
        return true
    }

    fun boughtPromptAnswered(saved: Boolean, ticket: Boolean = false) =
        PoruchAnalytics.track("bought_prompt", "saved" to saved, "ticket" to ticket)

    /** Id події — виняток зі словника аналітики: подія публічна, а звіт партнеру рахує саме його код. */
    fun promoCopied(eventId: String) = PoruchAnalytics.track("promo_copy", "event_id" to eventId)

    fun appShared() = PoruchAnalytics.track("share", "kind" to "app")

    fun rateAppOpened() = PoruchAnalytics.track("rate_app")

    /** Кликати до відкриття деталей. */
    fun eventLinkOpened(link: String) {
        val invite = EventLinks.invite(link)
        PoruchAnalytics.track("link_open", "kind" to if (invite != null) "invite" else "event")
        EventLinks.eventId(link)?.let { library.openedFromLink(it, invite) }
    }

    fun setAnalyticsEnabled(enabled: Boolean) = tasteUseCases.setAnalyticsEnabled(enabled)

    fun declareBirthDate(birthDate: String) = safetyUseCases.declareBirthDate(birthDate)

    fun confirmAdult() = safetyUseCases.confirmAdult()
    fun reportEvent(eventId: String, reason: ReportReason, details: String? = null) =
        safetyUseCases.reportEvent(eventId, reason, details)

    fun reportUser(userId: String, reason: ReportReason, details: String? = null) =
        safetyUseCases.reportUser(userId, reason, details)

    fun blockUser(userId: String) = safetyUseCases.blockUser(userId)
    fun unblockUser(userId: String) = safetyUseCases.unblockUser(userId)

    /** [photo] платформа вже перекодувала без EXIF (JPEG/PNG/WebP до 5 MiB). */
    fun saveProfile(name: String, bio: String?, photo: ByteArray? = null, photoType: String? = null, removePhoto: Boolean = false, instagram: String? = null) =
        profileUseCases.save(name, bio, photo, photoType, removePhoto, instagram)

    fun nameYourself(name: String) = profileUseCases.name(name)

    fun openPerson(userId: String) = profileUseCases.open(userId)
    fun closePerson() = profileUseCases.close()

    fun signIn(email: String, password: String) = sessionUseCases.signIn(email, password)

    fun idTokenNonce(): String = sessionUseCases.idTokenNonce()

    fun signInWithIdToken(provider: IdProvider, idToken: String, name: String? = null) =
        sessionUseCases.signInWithIdToken(provider, idToken, name)

    fun sendSignInCode(email: String) = sessionUseCases.sendSignInCode(email)

    fun verifySignInCode(email: String, code: String) = sessionUseCases.verifySignInCode(email, code)

    fun dismissConfirmationStep() {
        // Спершу публікація: вона дивиться, чи закрили саме крок галочки.
        eventUseCases.cancelPendingPublish()
        sessionUseCases.dismissConfirmationStep()
    }
    fun signOut() = sessionUseCases.signOut()

    /** [appleAuthorizationCode] — свіжий код Sign in with Apple: сервер відкликає ним токени Apple. */
    fun deleteAccount(password: String? = null, appleAuthorizationCode: String? = null) =
        sessionUseCases.deleteAccount(password, appleAuthorizationCode)
    /** Без пароля [deleteAccount] працює лише ~10 хв після входу; далі [AppError.InvalidCredentials], і тоді — код. */
    fun sendDeletionCode() = sessionUseCases.sendDeletionCode()
    fun deleteAccountWithCode(code: String) = sessionUseCases.deleteAccountWithCode(code)

    fun requestPasswordReset(email: String) = sessionUseCases.requestPasswordReset(email)
    fun updatePassword(password: String) = sessionUseCases.updatePassword(password)

    fun changePassword(current: String, password: String) =
        sessionUseCases.changePassword(current, password)

    fun handleAuthCallback(url: String) = sessionUseCases.handleAuthCallback(url)

    fun clearNotice() {
        store.update { it.copy(notice = null) }
    }

    fun clearCreatedCompanion() {
        store.update { it.copy(createdCompanion = null) }
    }

    fun clearMatchedCompanion() {
        store.update { it.copy(matchedCompanion = null) }
    }

    fun reviewMomentHandled(prompted: Boolean) {
        if (prompted) PoruchAnalytics.track("review_prompt")
        store.update { it.copy(reviewMoment = false) }
    }

    fun publishDone(action: PublishAction) {
        PoruchAnalytics.track("publish_done", "action" to action.key)
        if (action == PublishAction.SHARE) PoruchAnalytics.track("share", "kind" to "threads")
        if (action == PublishAction.DONE) store.update { it.copy(published = null) }
    }

    fun clearCompletedEvent() {
        store.update { it.copy(completedEventId = null) }
    }

    fun close() {
        scope.cancel()
    }
}

private const val NEXT_DIGEST_MS = 10_000L

/** `kind` пушів про зміну події; точна зміна — окремим полем `change` (supabase/functions/push). */
private val EVENT_CHANGE_KINDS = setOf("moved", "cancelled")
