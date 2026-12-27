package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.*
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class PushSyncTest {
    private class Tokens : PushTokens {
        val registered = mutableListOf<Pair<String, PushPlatform>>()
        val unregistered = mutableListOf<String>()
        val keys = mutableListOf<String?>()
        var fail = false
        var failUnregister: AppError? = null
        override suspend fun register(token: String, platform: PushPlatform) { delay(50); if (fail) fail(AppError.Network); registered += token to platform }
        override suspend fun unregister(token: String, accessToken: String?) { failUnregister?.let { fail(it) }; unregistered += token; keys += accessToken }
        val released = mutableListOf<Pair<String, String>>()
        override suspend fun release(token: String, userId: String) { failUnregister?.let { fail(it) }; released += token to userId }
        val touched = mutableListOf<Triple<String, String?, List<String>>>()
        val forgotten = mutableListOf<String>()
        /** (слоти, тихий дозвіл) кожного дотику. */
        val told = mutableListOf<Pair<List<String>, Boolean>>()
        val bells = mutableListOf<List<Int>>()
        val trips = mutableListOf<Boolean>()
        var stores = true
        override suspend fun touchDevice(
            token: String, platform: PushPlatform, city: String?, interests: List<String>, slots: List<String>, bells: List<Int>, quiet: Boolean,
            trips: Boolean
        ): Boolean { if (fail) fail(AppError.Network); this.bells += bells; this.trips += trips; touched += Triple(token, city, interests); told += slots to quiet; return stores }
        override suspend fun forgetDevice(token: String) { forgotten += token }
        val zoned = mutableListOf<List<String>>()
        val forgottenRadar = mutableListOf<String>()
        override suspend fun setZones(token: String, platform: PushPlatform, city: String?, zones: List<Zone>) { zoned += zones.map { it.key } }
        override suspend fun forgetRadar(token: String) { forgottenRadar += token }
    }
    private class Devices : DeviceTouchStore {
        var value: DeviceTouch? = null
        override fun last() = value
        override fun save(touch: DeviceTouch?) { value = touch }
    }
    private class Pending : PendingUnregisterStore {
        var value: PendingUnregister? = null
        override fun read() = value
        override fun write(value: PendingUnregister?) { this.value = value }
    }
    private val sessionA = UserSession("a", "access-a", "refresh-a", 9999999999)

    /** Годинник тестів каналу повернення: `runTest` віртуалізує корутини, а не `Clock.System`. */
    private var seconds = 1_800_000_000L
    private fun device(tokens: Tokens, store: AppStore, devices: Devices = Devices()) =
        PushSync(tokens, null, null, store, devices = devices, now = { Instant.fromEpochSeconds(seconds) })

    @Test fun aGuestDeviceIsTouchedAtMostEveryTwelveHours() = runTest {
        val tokens = Tokens(); val store = AppStore(AppState(), backgroundScope)
        val sync = device(tokens, store)
        sync.tokenChanged("t1", PushPlatform.IOS); sync.notificationsAllowed(true); runCurrent()
        assertEquals(listOf(Triple<String, String?, List<String>>("t1", "Київ", emptyList())), tokens.touched, "гість без акаунта — теж")

        sync.notificationsAllowed(true); runCurrent()
        seconds += 11.hours.inWholeSeconds; sync.notificationsAllowed(true); runCurrent()
        assertEquals(1, tokens.touched.size, "друге відкриття за 11 годин — без запиту")
        seconds += 1.hours.inWholeSeconds; sync.notificationsAllowed(true); runCurrent()
        assertEquals(2, tokens.touched.size, "минуло 12 годин — знову")
    }

    /** Інакше перший пуш про поїздку чекав би, доки мине пів доби від останнього дотику старої збірки. */
    @Test fun anUpdatedAppIsRecordedAgainAtOnce() = runTest {
        val tokens = Tokens(); val devices = Devices()
        val app = testApp(Events(), backgroundScope, push = tokens, devices = devices, trips = TripsFake(), tripStore = TripStoreFake())
        app.pushTokenChanged("t1", PushPlatform.IOS); app.notificationsAllowed(true); runCurrent()
        assertTrue(devices.value!!.trips, "ця збірка вміє відкрити поїздку")
        devices.value = devices.value!!.copy(trips = false)
        app.notificationsAllowed(true); runCurrent()
        assertEquals(2, tokens.touched.size, "запис старої збірки — одразу знову")
        app.notificationsAllowed(true); runCurrent()
        assertEquals(2, tokens.touched.size, "але лише раз")
        app.close()
    }

    /** Дім поїздок сервер не знає: з іншим домом він кликав би в потяги не звідти. */
    @Test fun tripsArePushedOnlyFromTheCityOfTheListings() = runTest {
        val tokens = Tokens()
        fun app(home: String?, devices: Devices = Devices()) = testApp(
            Events(), backgroundScope, push = tokens, devices = devices, trips = TripsFake(), tripStore = TripStoreFake(home = home)
        ).also { it.pushTokenChanged("t1", PushPlatform.ANDROID); it.notificationsAllowed(true); runCurrent() }

        val devices = Devices(); val app = app(home = "Полтава", devices)
        assertEquals(listOf(false), tokens.trips, "потяги з Полтави, а афіша Києва")
        app.setTripHome("Київ"); runCurrent()
        assertEquals(listOf(false, true), tokens.trips, "дім став містом афіші — одразу, хоч 12 годин не минуло")
        app.locatedCity(CityResult("Львів", 49.8, 24.0)); runCurrent()
        assertEquals(listOf(false, true, false), tokens.trips, "афіша поїхала, дім лишився")
        app.setTripHome("Одеса"); runCurrent()
        assertEquals(3, tokens.trips.size, "і так не звідти — писати нічого")
        app.close()

        app(home = "Полтава", devices.apply { value = value!!.copy(city = "Київ") }).close()
        assertEquals(3, tokens.trips.size, "перезапуск із тим самим — без запиту")
    }

    @Test fun aHomeThatFollowsTheListingsIsWrittenOnce() = runTest {
        val tokens = Tokens()
        val cities = listOf("Київ", "Львів").map { TripCity(it, "до $it", "у $it", "зі $it", 50.0, 30.0) }
        val fake = TripsFake().apply { boards = cities.associate { it.city to TripBoard(it, cities, emptyList()) }; delays = mapOf("Київ" to 5_000L) }
        val app = testApp(Events(), backgroundScope, push = tokens, devices = Devices(), trips = fake, tripStore = TripStoreFake())
        app.pushTokenChanged("t1", PushPlatform.ANDROID); app.notificationsAllowed(true); app.loadTrips(false); runCurrent()
        assertEquals(listOf(true), tokens.trips, "дошка ще в дорозі, а дім уже відомий")
        advanceTimeBy(10_000); runCurrent()
        assertEquals(1, tokens.trips.size)
        app.locatedCity(CityResult("Львів", 49.8, 24.0)); app.notificationsAllowed(true); runCurrent()
        assertEquals(listOf(true, true), tokens.trips, "дім їде за афішею разом із нею")
        assertEquals("Львів", tokens.touched.last().second)
        app.locatedCity(CityResult("Бровари", 50.5, 30.8)); runCurrent()
        assertNull(app.state.value.trips.home)
        assertFalse(tokens.trips.last(), "нема ні дому, ні міста — це не «той самий дім»")
        app.close()
    }

    @Test fun aCityOrInterestChangeIsSentAtOnce() = runTest {
        val tokens = Tokens(); val store = AppStore(AppState(), backgroundScope)
        val sync = device(tokens, store).also { it.start() }
        sync.tokenChanged("t1", PushPlatform.ANDROID); sync.notificationsAllowed(true); runCurrent()

        store.update { it.copy(taste = Taste(interests = listOf(EventCategory.MUSIC, EventCategory.COMEDY, EventCategory.UNKNOWN))) }; runCurrent()
        assertEquals(Triple<String, String?, List<String>>("t1", "Київ", listOf("comedy", "music")), tokens.touched.last(), "інтереси — ключами, без невідомих")
        store.update { it.copy(city = CityState("Львів", 49.8, 24.0)) }; runCurrent()
        assertEquals("Львів", tokens.touched.last().second)
        store.update { it.copy(city = CityState("Біла Церква", 49.8, 30.1)) }; runCurrent()
        assertNull(tokens.touched.last().second, "місто поза п'ятьма сервер не прийме")
        store.update { it.copy(city = CityState()) }; runCurrent()
        store.update { it.copy(city = it.city.copy(custom = true)) }; runCurrent()
        assertNull(tokens.touched.last().second, "«Шукати тут» — свого міста нема")
        assertEquals(6, tokens.touched.size)
        store.update { it.copy(city = it.city.copy(suggestions = listOf(CityResult("Київ", 50.4, 30.5)))) }; runCurrent()
        assertEquals(6, tokens.touched.size, "підказки пошуку міста — не зміна")
    }

    @Test fun noPermissionOrDigestForgetsTheDevice() = runTest {
        val tokens = Tokens(); val store = AppStore(AppState(), backgroundScope); val devices = Devices()
        val sync = device(tokens, store, devices).also { it.start() }
        sync.tokenChanged("t1", PushPlatform.IOS); sync.notificationsAllowed(true); runCurrent()

        store.update { it.copy(digestEnabled = false) }; runCurrent()
        assertEquals(listOf("t1"), tokens.forgotten, "дайджест вимкнено — забути")
        assertNull(devices.value)
        store.update { it.copy(digestEnabled = true) }; runCurrent()
        assertEquals(2, tokens.touched.size, "увімкнено знову — одразу, хоч 12 годин не минуло")

        val again = device(tokens, AppStore(AppState(), backgroundScope), devices)
        again.notificationsAllowed(false); runCurrent()
        assertEquals(listOf("t1", "t1"), tokens.forgotten)
        assertNull(devices.value)
        again.notificationsAllowed(false); runCurrent()
        assertEquals(2, tokens.forgotten.size, "забувати вже нічого")
    }

    @Test fun theServerTakesTheDigestOnlyWhenItStoredTheDevice() = runTest {
        val tokens = Tokens().apply { stores = false }; val store = AppStore(AppState(), backgroundScope); val devices = Devices()
        val sync = device(tokens, store, devices).also { it.start() }
        sync.tokenChanged("t1", PushPlatform.IOS); sync.notificationsAllowed(true, quiet = true); runCurrent()
        assertEquals(listOf(emptyList<String>() to true), tokens.told)
        assertFalse(store.value.digestServed, "старий сервер чи відмова — дайджест лишається за телефоном")

        tokens.stores = true
        store.update { it.copy(taste = Taste(times = listOf(TimeSlot.WEEKEND_DAY, TimeSlot.WEEKDAY_EVENING))) }; runCurrent()
        assertEquals(listOf("weekday_evening", "weekend_day") to true, tokens.told.last(), "вільний час — одразу")
        assertTrue(store.value.digestServed)
        assertTrue(devices.value!!.served)
        sync.notificationsAllowed(true, quiet = false); runCurrent()
        assertFalse(tokens.told.last().second, "згода замість тихого дозволу — теж одразу")
        assertEquals(3, tokens.touched.size)

        tokens.fail = true
        store.update { it.copy(city = CityState("Біла Церква", 49.8, 30.1)) }; runCurrent()
        assertTrue(store.value.digestServed, "збій мережі нічого не міняє: сервер і далі шле")
        tokens.fail = false
        sync.touch(); runCurrent()
        assertFalse(store.value.digestServed, "для міста поза п'ятьма сервер набору не складе")

        store.update { it.copy(city = CityState()) }; runCurrent()
        assertTrue(store.value.digestServed)
        store.update { it.copy(chosenBells = listOf(DigestBell(4))) }; runCurrent()
        assertEquals(listOf(4), tokens.bells.last(), "пересунутий дзвоник — одразу")
        store.update { it.copy(digestEnabled = false) }; runCurrent()
        assertFalse(store.value.digestServed)
    }

    @Test fun aBackgroundProcessDoesNotTouch() = runTest {
        val tokens = Tokens(); val store = AppStore(AppState(), backgroundScope)
        device(tokens, store).also { it.start() }.tokenChanged("t1", PushPlatform.ANDROID); runCurrent()
        store.update { it.copy(city = CityState("Одеса", 46.5, 30.7)) }; runCurrent()
        assertTrue(tokens.touched.isEmpty())
    }

    @Test fun aNewTokenReplacesTheOldDevice() = runTest {
        val tokens = Tokens(); val store = AppStore(AppState(), backgroundScope)
        val sync = device(tokens, store)
        sync.tokenChanged("t1", PushPlatform.ANDROID); sync.notificationsAllowed(true); runCurrent()
        sync.tokenChanged("t2", PushPlatform.ANDROID); runCurrent()
        assertEquals(listOf("t1"), tokens.forgotten)
        assertEquals("t2", tokens.touched.last().first)
    }

    @Test fun aTokenWaitsForAnAccountAndRegistersOnce() = runTest {
        val tokens = Tokens(); val store = AppStore(AppState(), backgroundScope)
        val sync = PushSync(tokens, null, null, store)
        sync.tokenChanged("t1", PushPlatform.ANDROID); runCurrent(); advanceTimeBy(100)
        assertTrue(tokens.registered.isEmpty(), "без акаунта нема кого реєструвати")

        store.update { it.copy(session = SessionState(userId = "user")) }
        sync.register(); sync.tokenChanged("t1", PushPlatform.ANDROID); runCurrent(); advanceTimeBy(100); runCurrent()
        assertEquals(listOf("t1" to PushPlatform.ANDROID), tokens.registered)
        assertTrue(store.value.session.pushRegistered)

        sync.tokenChanged("t1", PushPlatform.ANDROID); advanceTimeBy(100); runCurrent()
        assertEquals(1, tokens.registered.size, "той самий зареєстрований токен не реєструємо вдруге")
    }

    @Test fun anotherAccountRegistersTheSameTokenAgain() = runTest {
        val tokens = Tokens(); val store = AppStore(AppState(session = SessionState(userId = "a")), backgroundScope)
        val sync = PushSync(tokens, null, null, store)
        sync.tokenChanged("t1", PushPlatform.IOS); advanceTimeBy(100); runCurrent()
        store.update { it.copy(session = SessionState(userId = "b")) }
        sync.register(); advanceTimeBy(100); runCurrent()
        assertEquals(2, tokens.registered.size)
        sync.unregister(UserSession("b", "access-b", "refresh-b", 9999999999))
        assertEquals(listOf("t1"), tokens.unregistered)
    }

    @Test fun aRefusedRegistrationCanBeRetried() = runTest {
        val tokens = Tokens().apply { fail = true }; val store = AppStore(AppState(session = SessionState(userId = "a")), backgroundScope)
        val sync = PushSync(tokens, null, null, store)
        sync.tokenChanged("t1", PushPlatform.IOS); advanceTimeBy(100); runCurrent()
        assertFalse(store.value.session.pushRegistered)
        tokens.fail = false
        sync.register(); advanceTimeBy(100); runCurrent()
        assertTrue(store.value.session.pushRegistered)
    }

    @Test fun aReceivedPushMarksItsOwnSeenList() = runTest {
        class Seen : SeenRequestStore { val keys = mutableSetOf<String>(); override fun seen() = keys.toSet(); override fun markSeen(keys: Set<String>) { this.keys += keys } }
        val requests = Seen(); val messages = Seen()
        val sync = PushSync(null, requests, messages, AppStore(AppState(), backgroundScope))
        sync.received("chat", "m1"); sync.received("request", "r1"); sync.received("unknown", "x")
        assertEquals(setOf("m1"), messages.keys)
        assertEquals(setOf("r1"), requests.keys)
    }

    @Test fun anUnregisterThatFailedOfflineIsReleasedLaterWithoutAKey() = runTest {
        val tokens = Tokens(); val pending = Pending()
        val store = AppStore(AppState(session = SessionState(userId = "a")), backgroundScope)
        val sync = PushSync(tokens, null, null, store, pending)
        sync.tokenChanged("t1", PushPlatform.ANDROID); advanceTimeBy(100); runCurrent()

        tokens.failUnregister = AppError.Network
        sync.unregister(sessionA)
        assertEquals(PendingUnregister("t1", "a"), pending.value)
        store.update { it.forAccount(null) }

        tokens.failUnregister = null
        sync.retryPending(); runCurrent()
        assertEquals(listOf("t1" to "a"), tokens.released, "знімаємо токен акаунта, що вийшов, а не поточного")
        assertTrue(tokens.keys.isEmpty(), "жодного ключа доступу")
        assertNull(pending.value)

        pending.value = PendingUnregister("t1", "a"); tokens.failUnregister = AppError.Rejected
        sync.retryPending(); runCurrent()
        assertNull(pending.value)
    }

    @Test fun aPendingUnregisterIsDroppedWhenTheSameAccountIsBack() = runTest {
        val tokens = Tokens(); val pending = Pending().apply { value = PendingUnregister("t1", "a") }
        val sync = PushSync(tokens, null, null, AppStore(AppState(session = SessionState(userId = "a")), backgroundScope), pending)
        sync.retryPending(); runCurrent()
        assertTrue(tokens.unregistered.isEmpty() && tokens.released.isEmpty())
        assertNull(pending.value)
    }

    @Test fun aDroppedSessionReleasesItsTokenWithTheLastKey() = runTest {
        val tokens = Tokens(); val pending = Pending()
        val store = AppStore(AppState(session = SessionState(userId = "a")), backgroundScope)
        val sync = PushSync(tokens, null, null, store, pending)
        sync.tokenChanged("t1", PushPlatform.IOS); advanceTimeBy(100); runCurrent()
        sync.accountLeft(sessionA); runCurrent()
        assertEquals(listOf<String?>("access-a"), tokens.keys)

        sync.tokenChanged("t2", PushPlatform.IOS); advanceTimeBy(100); runCurrent()
        tokens.failUnregister = AppError.SessionRequired
        sync.accountLeft(sessionA); runCurrent()
        assertEquals(PendingUnregister("t2", "a"), pending.value, "мертвий ключ не причина лишити токен акаунту")

        store.update { it.forAccount(null) }; tokens.failUnregister = null
        sync.retryPending(); runCurrent()
        assertEquals(listOf("t2" to "a"), tokens.released)
        assertNull(pending.value)
    }

    @Test fun zonesFollowTheRadar() = runTest {
        val tokens = Tokens(); val store = AppStore(AppState(), backgroundScope)
        val sync = device(tokens, store).also { it.start() }
        val area = Zone.Area(7, "Київ", "Подільський район")
        store.update { it.copy(zones = listOf(area)) }; runCurrent()
        assertTrue(tokens.zoned.isEmpty(), "без токена й дозволу — нічого")

        sync.tokenChanged("t1", PushPlatform.IOS); sync.notificationsAllowed(true); runCurrent()
        assertEquals(listOf(listOf("d:7")), tokens.zoned)
        val circle = ZoneRules.circle(50.45, 30.52, 2000, emptyList())
        store.update { it.copy(zones = listOf(area, circle)) }; runCurrent()
        assertEquals(listOf("d:7", "c:50.450,30.520,2000"), tokens.zoned.last())
        sync.notificationsAllowed(true); runCurrent()
        assertEquals(2, tokens.zoned.size, "те саме вдруге не шлемо")

        sync.notificationsAllowed(false); runCurrent()
        assertEquals(listOf("t1"), tokens.forgottenRadar)
    }
}
