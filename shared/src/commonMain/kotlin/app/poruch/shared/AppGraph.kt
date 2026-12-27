package app.poruch.shared

import app.poruch.account.AccountActions
import app.poruch.data.account.SupabaseAuthRepository
import app.poruch.data.account.SupabasePreferencesRepository
import app.poruch.data.account.SupabaseProfileRepository
import app.poruch.data.api.ApiClient
import app.poruch.data.api.ImageStorage
import app.poruch.data.cache.PoruchDatabase
import app.poruch.data.events.EventData
import app.poruch.data.geo.PhotonGeoSearchRepository
import app.poruch.data.geo.PlatformTimeZoneLocator
import app.poruch.data.local.LocalAnalyticsPreference
import app.poruch.data.local.LocalCityStore
import app.poruch.data.local.LocalDeviceTouch
import app.poruch.data.local.LocalGuestArtists
import app.poruch.data.local.LocalGuestSaves
import app.poruch.data.local.LocalPendingUnregister
import app.poruch.data.local.LocalReminderPreference
import app.poruch.data.local.LocalSeenRequests
import app.poruch.data.local.LocalTasteStore
import app.poruch.data.local.LocalTicketStore
import app.poruch.data.local.LocalTrips
import app.poruch.data.local.LocalZones
import app.poruch.data.local.PersistentCreationIdentity
import app.poruch.data.platformDatabaseDriver
import app.poruch.data.platformHttpClient
import app.poruch.data.safety.SupabaseSafetyRepository
import app.poruch.domain.*
import app.poruch.events.EventActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppGraph(
    config: AppConfig,
    sessionStore: SecureSessionStore,
    reminders: ReminderScheduler? = null,
    requestNotifier: RequestNotifier? = null,
    chatNotifier: ChatNotifier? = null
) {
    private val http = platformHttpClient()
    private val driver = platformDatabaseDriver()
    val app: PoruchApp

    init {
        val api = ApiClient(http, config.supabaseUrl, config.publishableKey)
        val storage = ImageStorage(http, config.supabaseUrl, config.publishableKey)
        val database = PoruchDatabase(driver)
        val auth = SupabaseAuthRepository(api, sessionStore, config.authScheme)
        val data = EventData(api = api, auth = auth, database = database, storage = storage)
        val photon = PhotonGeoSearchRepository(http, config.geocoderUrl, config.userAgent)
        app = PoruchApp(
            events = data.discovery,
            saved = data.saved,
            authoring = data.authoring,
            participation = data.participation,
            requests = data.requests,
            chat = data.chat,
            push = data.push,
            follows = data.follows,
            auth = auth,
            geo = photon,
            eventActions = EventActions(authoring = data.authoring, participation = data.participation, auth = auth),
            accountActions = AccountActions(auth),
            preferences = SupabasePreferencesRepository(api, auth),
            safety = SupabaseSafetyRepository(api, auth),
            profiles = SupabaseProfileRepository(api, auth, storage),
            tasteStore = LocalTasteStore(database),
            creationIdentity = PersistentCreationIdentity(database, auth),
            timeZones = PlatformTimeZoneLocator(),
            addresses = photon,
            reminderStore = LocalReminderPreference(database),
            cityStore = LocalCityStore(database),
            reminders = reminders,
            seenRequests = LocalSeenRequests(database, auth),
            requestNotifier = requestNotifier,
            seenMessages = LocalSeenRequests(database, auth, "chat-seen"),
            chatNotifier = chatNotifier,
            analyticsStore = LocalAnalyticsPreference(database),
            pendingPush = LocalPendingUnregister(database),
            boughtAsked = LocalSeenRequests(database, auth, "bought-asked"),
            deviceTouch = LocalDeviceTouch(database),
            guestSaves = LocalGuestSaves(database),
            tickets = LocalTicketStore(database),
            guestArtists = LocalGuestArtists(database),
            zoneStore = LocalZones(database),
            goodDays = LocalSeenRequests(database, auth, "good-days"),
            tripRepository = data.trips,
            tripStore = LocalTrips(database),
            config = config,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
            compute = Dispatchers.Default
        )
    }

    fun close() {
        app.close(); http.close(); driver.close()
    }
}
