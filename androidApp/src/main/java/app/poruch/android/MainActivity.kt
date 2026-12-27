@file:OptIn(KoinExperimentalAPI::class)

package app.poruch.android

import app.poruch.android.platform.rememberNotificationAsk
import app.poruch.android.feature.onboarding.digestNote
import app.poruch.android.feature.onboarding.PushCard
import androidx.compose.runtime.mutableLongStateOf
import android.os.SystemClock
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.withTimeoutOrNull
import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import com.google.android.play.core.review.ReviewManagerFactory
import com.google.android.play.core.ktx.launchReview
import com.google.android.play.core.ktx.requestReview
import kotlinx.coroutines.CancellationException
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.layout.layout
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.airbnb.lottie.compose.*
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.poruch.android.feature.editor.CreateChoiceSheet
import app.poruch.android.feature.OnboardingRoute
import app.poruch.android.feature.cityAt
import app.poruch.android.feature.lastKnownPosition
import app.poruch.android.navigation.*
import app.poruch.android.platform.NotificationPermission
import app.poruch.android.ui.*
import app.poruch.android.feature.home.HomeScrollToTop
import app.poruch.android.feature.home.DeckScreen
import app.poruch.android.feature.wallet.TicketIntakeSheet
import app.poruch.android.feature.wallet.TicketOverlay
import app.poruch.android.feature.wallet.WalletUi
import app.poruch.android.platform.TicketFiles
import app.poruch.domain.ReminderRules
import app.poruch.domain.DeckRules
import app.poruch.domain.DigestAngle
import app.poruch.domain.DigestPeriod
import app.poruch.domain.WeekendDigest
import app.poruch.domain.Event
import app.poruch.domain.EventLinks
import app.poruch.domain.PoruchLog
import app.poruch.shared.AppNotice
import app.poruch.shared.AppState
import app.poruch.shared.PoruchApp
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import org.koin.android.ext.android.inject
import org.koin.androidx.compose.KoinAndroidContext
import org.koin.androidx.compose.navigation3.getEntryProvider
import org.koin.android.scope.AndroidScopeComponent
import org.koin.androidx.scope.activityRetainedScope
import org.koin.compose.koinInject
import org.koin.compose.navigation3.EntryProvider
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.core.scope.Scope
import java.util.Locale
import java.util.UUID

class MainActivity : ComponentActivity(), AndroidScopeComponent {
    /** Retained-скоуп: [Navigator] і записи стека переживають поворот. */
    override val scope: Scope by activityRetainedScope()
    private val app: PoruchApp by inject()

    /** Застосунок одномовний: без цього системні пікери й `java.time` виходили б мовою телефону. */
    override fun attachBaseContext(base: Context) {
        val locale = Locale.forLanguageTag(APP_LANGUAGE)
        Locale.setDefault(locale)
        val configuration = Configuration(base.resources.configuration).apply { setLocale(locale) }
        super.attachBaseContext(base.createConfigurationContext(configuration))
    }

    override fun onStart() {
        super.onStart()
        app.resume()
        app.notificationsAllowed(getSystemService(NotificationManager::class.java).areNotificationsEnabled())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        val entryProvider = getEntryProvider<NavKey>()
        val navigator = scope.get<Navigator>()
        setContent {
            KoinAndroidContext {
                PoruchTheme {
                    PoruchRoot(navigator, entryProvider)
                    Splash(app.state)
                }
            }
        }
        // Черга вікна виконується після першого кадру.
        window.decorView.post { (application as PoruchApplication).startAnalytics() }
    }

    private fun handle(intent: Intent) {
        // Запуск з «Недавніх» несе старий intent: колбек уже використано, сповіщення вже відкривали.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        TicketFiles.uriOf(intent)?.let { uri ->
            WalletUi.intake(this, app) { TicketFiles.load(it, uri, app, "share") }
            return
        }
        val data = intent.data
        if (intent.action == Intent.ACTION_VIEW && data?.scheme == BuildConfig.AUTH_SCHEME && data.host == "auth") {
            app.handleAuthCallback(data.toString())
        }
        // Extras читаємо лише з наших сповіщень: Activity експортована, і чужа апка інакше підкинула б
        // причину в метрики чи змусила перехід. Посилання нижче публічні й так.
        val ours = intent.takeIf { it.getStringExtra(EXTRA_KEY) == launchKey(this) }
        // Дайджест і `winback` відкривають «Підбірку» поверх головної: «Назад» веде туди.
        if (ours?.action == ACTION_DIGEST) {
            val navigator = scope.get<Navigator>()
            navigator.reset(Home)
            val digest = intent.getStringExtra(EXTRA_DIGEST)
            if (digest != null) {
                val kind = intent.getStringExtra(EXTRA_PERIOD).orEmpty()
                val home = intent.getStringExtra(EXTRA_HOME)
                val trip = intent.getStringExtra(EXTRA_EVENT_ID)
                if (home != null && trip != null) {
                    app.tripPushOpened(kind, digest)
                    navigator.open(TripsPage("push", intent.getStringExtra(EXTRA_SATURDAY)))
                    navigator.open(TripPage(home, trip, "push"))
                    return
                }
                app.digestPushOpened(kind, intent.getStringExtra(EXTRA_ANGLE).orEmpty())
                navigator.open(CollectionPage(kind, "push", digest))
                return
            }
            val period = if (intent.hasExtra(EXTRA_STEP)) {
                app.winbackOpened(intent.getIntExtra(EXTRA_STEP, 1))
                DigestPeriod.WEEKEND.key
            } else {
                val id = intent.getIntExtra(EXTRA_WEEK, 1)
                (intent.getStringExtra(EXTRA_PERIOD) ?: WeekendDigest.periodOf(id).key).also { app.digestOpened(id, it) }
            }
            navigator.open(CollectionPage(period, "push"))
            return
        }
        ours?.getStringExtra(EXTRA_REASON)?.let(app::pushOpened)
        ours?.getStringExtra(EXTRA_PLACE_ID)?.let { placeId ->
            val navigator = scope.get<Navigator>()
            navigator.reset(Home)
            app.openPlace(placeId)
            navigator.open(Explore())
            return
        }
        ours?.getStringExtra(EXTRA_ARTIST_ID)?.let { artistId ->
            val navigator = scope.get<Navigator>()
            navigator.reset(Home)
            app.openArtist(artistId)
            navigator.open(ArtistPage(artistId))
            return
        }
        // Подія (чи її чат) лягає поверх головної: «Назад» веде туди, а не з застосунку.
        val linked = data?.takeIf { intent.action == Intent.ACTION_VIEW }?.let { EventLinks.eventId(it.toString()) }
        if (linked != null) app.eventLinkOpened(data.toString())
        val eventId = linked ?: ours?.getStringExtra(EXTRA_EVENT_ID) ?: return
        if (eventId.startsWith(ReminderRules.TICKET_PREFIX)) {
            WalletUi.shown = eventId.removePrefix(ReminderRules.TICKET_PREFIX)
            return
        }
        val navigator = scope.get<Navigator>()
        val trip = listOf(ReminderRules.TRIP_PREFIX, ReminderRules.TRIP_SALE_PREFIX).firstOrNull(eventId::startsWith)?.let(eventId::removePrefix)
        if (trip != null) {
            // Поїздку вже прибрали — лишається подія.
            val home = app.state.value.trips.saved.firstOrNull { it.trip.event.id == trip }?.trip?.home?.city
            navigator.reset(Home)
            navigator.open(if (home != null) TripPage(home, trip, "reminder") else Detail(trip))
            return
        }
        val target = if (ours?.getStringExtra(EXTRA_TARGET) == TARGET_CHAT) Chat(eventId, ours.getStringExtra(EXTRA_THREAD)) else Detail(eventId)
        // Та сама подія вже зверху: запис стека й модель лишаються, тож деталі перепитуємо самі — пуш
        // про зміну саме цієї події інакше показував би старі дату й стан.
        val reopened = navigator.current == target
        navigator.reset(Home)
        navigator.open(target)
        if (reopened && target is Detail) app.openEvent(eventId)
    }

    companion object {
        const val EXTRA_EVENT_ID = "eventId"
        private const val EXTRA_PLACE_ID = "placeId"
        private const val EXTRA_ARTIST_ID = "artistId"
        private const val EXTRA_REASON = "reason"
        private const val EXTRA_TARGET = "target"
        private const val EXTRA_WEEK = "week"
        private const val EXTRA_STEP = "step"
        private const val EXTRA_DIGEST = "digest"
        private const val EXTRA_PERIOD = "period"
        private const val EXTRA_ANGLE = "angle"
        private const val EXTRA_HOME = "home"
        private const val EXTRA_SATURDAY = "saturday"
        private const val EXTRA_KEY = "key"
        private const val TARGET_CHAT = "chat"
        private const val EXTRA_THREAD = "thread"
        private const val APP_LANGUAGE = "uk"
        private const val ACTION_DIGEST = "app.poruch.OPEN_DIGEST"
        private const val LAUNCH_PREFS = "launch"

        /**
         * Випадковий ключ цієї установки в extras наших сповіщень (аудит L15). Своя дія не захистила б: її видно з APK,
         * а ключ лежить у приватних налаштуваннях. Сповіщення, показані до появи ключа, просто відкривають застосунок.
         */
        @Synchronized
        private fun launchKey(context: Context): String {
            val prefs = context.getSharedPreferences(LAUNCH_PREFS, Context.MODE_PRIVATE)
            return prefs.getString(EXTRA_KEY, null) ?: UUID.randomUUID().toString().also { prefs.edit { putString(EXTRA_KEY, it) } }
        }

        /** Наявний екземпляр отримує цей intent в `onNewIntent`. */
        fun open(context: Context, eventId: String, chat: Boolean = false, reason: String? = null, thread: String? = null): Intent =
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_KEY, launchKey(context))
                .putExtra(EXTRA_EVENT_ID, eventId)
                .apply {
                    if (chat) putExtra(EXTRA_TARGET, TARGET_CHAT)
                    thread?.let { putExtra(EXTRA_THREAD, it) }
                    reason?.let { putExtra(EXTRA_REASON, it) }
                }

        fun openPlace(context: Context, placeId: String, reason: String): Intent =
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_KEY, launchKey(context))
                .putExtra(EXTRA_PLACE_ID, placeId)
                .putExtra(EXTRA_REASON, reason)

        fun openArtist(context: Context, artistId: String, reason: String): Intent =
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_KEY, launchKey(context))
                .putExtra(EXTRA_ARTIST_ID, artistId)
                .putExtra(EXTRA_REASON, reason)

        /** Своя дія: PendingIntent не порівнює extras і інакше сплутав би дайджест з intent-ом події. */
        fun openDigest(context: Context, week: Int, period: String): Intent =
            Intent(context, MainActivity::class.java).setAction(ACTION_DIGEST).putExtra(EXTRA_WEEK, week).putExtra(EXTRA_PERIOD, period)
                .putExtra(EXTRA_KEY, launchKey(context))
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        /** Та сама дія, що в дайджесту; [step] замість тижня. */
        fun openWinback(context: Context, step: Int): Intent =
            Intent(context, MainActivity::class.java).setAction(ACTION_DIGEST).putExtra(EXTRA_STEP, step)
                .putExtra(EXTRA_KEY, launchKey(context))
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun openServerDigest(context: Context, digest: String, period: String, angle: String): Intent =
            Intent(context, MainActivity::class.java).setAction(ACTION_DIGEST)
                .putExtra(EXTRA_DIGEST, digest).putExtra(EXTRA_PERIOD, period).putExtra(EXTRA_ANGLE, angle)
                .putExtra(EXTRA_KEY, launchKey(context))
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        /** Привід `trip`: на поїздку [trip] з міста [home], під нею — список тих самих вихідних. */
        fun openTripDigest(context: Context, digest: String, period: String, home: String, trip: String, saturday: String): Intent =
            openServerDigest(context, digest, period, DigestAngle.TRIP.key)
                .putExtra(EXTRA_HOME, home).putExtra(EXTRA_EVENT_ID, trip).putExtra(EXTRA_SATURDAY, saturday)
    }
}

/** Стос першої сесії: на процес, а не на активність — поворот і зміна вікна його не гублять. */
private object FirstDeck {
    var cards by mutableStateOf<List<Event>?>(null)
}

@Composable
fun PoruchRoot(navigator: Navigator, entryProvider: EntryProvider<NavKey>) {
    val context = LocalContext.current
    val app = koinInject<PoruchApp>()
    val appState = app.state.collectAsStateWithLifecycle()
    val sharedMap = remember { SharedMapView(context) }
    DisposableEffect(sharedMap) { onDispose { sharedMap.destroy() } }

    // Читаємо до того, як ефект дайджесту нижче порахує цей запуск, тож на першому тут 0.
    val newcomer = remember { context.getSharedPreferences(PROMPTS, Context.MODE_PRIVATE).getInt(LAUNCHES, 0) < 2 }
    // [answeredAt] — коли людина відповіла про дозвіл (чи питати вже не треба), [located] — місто з відповіді вже
    // поставлено (чи його не буде). Saveable: інакше після повороту стос і тур губились до кінця сесії.
    var answeredAt by rememberSaveable { mutableLongStateOf(0L) }
    var located by rememberSaveable { mutableStateOf(false) }
    LocationPrompt(app, appState, onAnswered = { if (answeredAt == 0L) answeredAt = SystemClock.elapsedRealtime() }) { located = true }
    var digestAsk by remember { mutableStateOf<WeekendDigest?>(null) }
    DigestPrompt(app, appState, navigator, digestAsk) { digestAsk = it }
    NotificationPromptAfter(appState, FOLLOW_ASKED) { it.library.followsMade }
    NotificationPromptAfter(appState, SAVE_ASKED) { if (it.remindersEnabled) it.library.savesMade else 0 }
    NotificationPromptAfter(appState, TICKET_ASKED) { if (it.remindersEnabled) it.tickets.size else 0 }
    ReviewPrompt(app, appState)
    PasswordRecoveryEffect(navigator, appState)
    // Стос першої сесії: після відповіді про геолокацію й першої видачі для визначеного міста, не довше [DECK_PATIENCE_MS]
    // від відповіді, і лише якщо людина ще на головній. Картки — у [FirstDeck], а не в `remember`: поворот перестворює
    // активність. [deckDecided] — стос показали й закрили чи його не буде: лише тоді тур.
    val deck = FirstDeck.cards
    val onboarding by remember { derivedStateOf { appState.value.needsOnboarding } }
    var deckDecided by rememberSaveable { mutableStateOf(!newcomer) }
    LaunchedEffect(onboarding, answeredAt) {
        val prompts = context.getSharedPreferences(PROMPTS, Context.MODE_PRIVATE)
        if (!newcomer || onboarding || FirstDeck.cards != null) return@LaunchedEffect
        if (prompts.getBoolean(DECK_DONE, false)) return@LaunchedEffect run { deckDecided = true }
        if (answeredAt == 0L) return@LaunchedEffect
        val left = DECK_PATIENCE_MS - (SystemClock.elapsedRealtime() - answeredAt)
        val cards = withTimeoutOrNull(left.coerceAtLeast(1)) {
            snapshotFlow { located }.first { it }
            // Зі спільного стану, а не з `appState`: та копія збирається з життєвим циклом і на кадр відстає зі старим
            // «завантажено» попереднього міста.
            app.state.first { it.home.loaded && !it.home.loading }
            app.deckCards()
        }
        if (cards == null || cards.size < DeckRules.MIN || navigator.current != Home) {
            prompts.edit { putBoolean(DECK_DONE, true) }
            deckDecided = true
            return@LaunchedEffect
        }
        // Про сповіщення питає кінець стосу, а не перша закладка в ньому.
        prompts.edit { putString(DECK_WEEK, app.deckWeek()); putBoolean(SAVE_ASKED, true) }
        FirstDeck.cards = cards
    }
    val closeDeck = {
        context.getSharedPreferences(PROMPTS, Context.MODE_PRIVATE).edit { putBoolean(DECK_DONE, true) }
        FirstDeck.cards = null
        deckDecided = true
    }

    CompositionLocalProvider(LocalSharedMapView provides sharedMap) {
        Box(Modifier.fillMaxSize()) {
            // Під квитком на весь екран застосунок для TalkBack мовчить, як було під окремим вікном.
            val covered = WalletUi.shown != null
            Box(Modifier.fillMaxSize().then(if (covered) Modifier.clearAndSetSemantics { } else Modifier)) {
                RootLayout(navigator, entryProvider, app, appState, tourAllowed = newcomer && deckDecided && digestAsk == null && deck == null && !covered)
            }
            // Окреме вікно: шаром у Box TalkBack гортав головну під стосом.
            deck?.let { cards ->
                Dialog(closeDeck, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
                    DeckScreen(app, cards, closeDeck)
                }
            }
            TicketOverlay(app)
            UnfoldLayer()
            WalletUi.intake?.let { TicketIntakeSheet(app, it, onAdded = { navigator.reset(Mine) }) { WalletUi.intake = null } }
        }
    }
}

/**
 * Стартове місто з приблизного положення, раз після онбордингу, якщо місто не обрали руками (крок «Де шукаємо?» чи мапа):
 * лишилось для тих, хто пропустив онбординг. Відмову мовчки приймаємо. [onSettled] — місто з відповіді поставлено, або його
 * не буде.
 */
@Composable
private fun LocationPrompt(app: PoruchApp, appState: State<AppState>, onAnswered: () -> Unit, onSettled: () -> Unit) {
    val context = LocalContext.current
    val state by appState
    val nearby = stringResource(R.string.nearby)
    val answered by rememberUpdatedState(onAnswered)
    val settled by rememberUpdatedState(onSettled)
    val locate = {
        context.lastKnownPosition({ lat, lon, _ ->
            context.cityAt(lat, lon, nearby) { city -> app.locatedCity(city); settled() }
        }, { settled() })
    }
    val locationPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { answered(); if (it) locate() else settled() }
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.needsOnboarding) {
        if (state.needsOnboarding || asked) return@LaunchedEffect
        asked = true
        if (app.cityChosen()) return@LaunchedEffect run { answered(); settled() }
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            answered()
            return@LaunchedEffect locate()
        }
        // Системне питання — раз на установку; далі лише кнопкою «Поруч» на мапі.
        val prompts = context.getSharedPreferences(PROMPTS, Context.MODE_PRIVATE)
        if (prompts.getBoolean(LOCATION_ASKED, false)) return@LaunchedEffect run { answered(); settled() }
        prompts.edit { putBoolean(LOCATION_ASKED, true) }
        locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}

/**
 * Питання про дайджест — зі справжнім найближчим сповіщенням: після першої закритої картки події або з другого запуску.
 * Скільки разів і як часто — [app.poruch.domain.DigestAsks].
 */
@Composable
private fun DigestPrompt(app: PoruchApp, appState: State<AppState>, navigator: Navigator, digest: WeekendDigest?, onDigest: (WeekendDigest?) -> Unit) {
    val context = LocalContext.current
    val state by appState
    val allow = rememberNotificationAsk { app.digestPromptAnswered(it) }
    val prompts = remember { context.getSharedPreferences(PROMPTS, Context.MODE_PRIVATE) }
    suspend fun ask() {
        if (NotificationPermission(context).granted()) return
        val next = app.digestAsk() ?: return
        // Видачу могли чекати кілька секунд: поверх іншого екрана чи стосу не питаємо, спитає наступний запуск.
        if (navigator.stack.size == 1 && FirstDeck.cards == null) onDigest(next)
    }
    var counted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.needsOnboarding) {
        if (state.needsOnboarding || counted) return@LaunchedEffect
        counted = true
        val launches = prompts.getInt(LAUNCHES, 0) + 1
        prompts.edit { putInt(LAUNCHES, launches) }
        if (launches >= 2) ask()
    }
    // Картку закрито: у стеку була подія, а тепер нема. Чат з картки чи перехід на іншу подію — ще не закрито.
    LaunchedEffect(Unit) {
        snapshotFlow { navigator.stack.any { it is Detail } }.dropWhile { !it }.first { !it }
        // Лист не накладається на анімацію «назад».
        delay(400)
        ask()
    }
    if (digest == null) return
    var yes by remember { mutableStateOf(false) }
    PoruchSheet({ if (!yes) app.digestPromptLater(); onDigest(null) }) { sheet ->
        Column(
            Modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.section),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Text(stringResource(R.string.digest_prompt_title), style = PoruchType.brandTitle2, color = Poruch.colors.ink)
            PushCard(digestNote(context, digest, timed = true), 0, Modifier.padding(vertical = Spacing.sm))
            Text(
                stringResource(R.string.digest_prompt_body), style = MaterialTheme.typography.bodyLarge,
                color = Poruch.colors.inkSecondary, modifier = Modifier.padding(bottom = Spacing.sm)
            )
            PrimaryButton(stringResource(R.string.digest_prompt_yes), { yes = true; sheet.close(allow) }, Modifier.fillMaxWidth())
            SecondaryButton(stringResource(R.string.digest_prompt_no), { sheet.close() }, Modifier.fillMaxWidth())
        }
    }
}

/** Дозвіл на сповіщення раз на причину ([flag]), одразу після першої такої дії ([made] > 0). */
@SuppressLint("InlinedApi") // POST_NOTIFICATIONS питаємо лише коли NotificationPermission.required (API 33+).
@Composable
private fun NotificationPromptAfter(appState: State<AppState>, flag: String, made: (AppState) -> Int) {
    val context = LocalContext.current
    val count = made(appState.value)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(count) {
        if (count == 0) return@LaunchedEffect
        val prompts = context.getSharedPreferences(PROMPTS, Context.MODE_PRIVATE)
        if (prompts.getBoolean(flag, false) || NotificationPermission(context).granted()) return@LaunchedEffect
        prompts.edit { putBoolean(flag, true) }
        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/**
 * Відгук у Play раз на версію. Чи показати вікно, вирішує сам Play, і чи людина відповіла, він не каже — тож жодних
 * «дякуємо» після.
 */
@Composable
private fun ReviewPrompt(app: PoruchApp, appState: State<AppState>) {
    val context = LocalContext.current
    val state by appState
    val activity = LocalActivity.current
    LaunchedEffect(state.reviewMoment) {
        if (!state.reviewMoment) return@LaunchedEffect
        val prompts = context.getSharedPreferences(PROMPTS, Context.MODE_PRIVATE)
        if (activity == null || prompts.getString(REVIEW_ASKED_VERSION, null) == BuildConfig.VERSION_NAME) {
            return@LaunchedEffect app.reviewMomentHandled(prompted = false)
        }
        prompts.edit { putString(REVIEW_ASKED_VERSION, BuildConfig.VERSION_NAME) }
        val reviews = ReviewManagerFactory.create(activity)
        val prompted = try {
            reviews.launchReview(activity, reviews.requestReview()); true
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            PoruchLog.w("review") { "in-app review unavailable: ${e.message}" }; false
        }
        app.reviewMomentHandled(prompted)
    }
}

@Composable
private fun PasswordRecoveryEffect(navigator: Navigator, appState: State<AppState>) {
    val state by appState
    LaunchedEffect(state.session.passwordRecovery) {
        if (state.session.passwordRecovery && navigator.current != NewPassword) navigator.open(
            NewPassword
        )
    }
}

/** Від 600 dp ширини вікна (не моделі пристрою) вкладки стають рейкою зліва, а вміст — колонкою по центру. */
@Composable
private fun RootLayout(
    navigator: Navigator,
    entryProvider: EntryProvider<NavKey>,
    app: PoruchApp,
    appState: State<AppState>,
    tourAllowed: Boolean
) {
    val state by appState
    val current = navigator.current
    BoxWithConstraints(Modifier
        .fillMaxSize()
        .background(Poruch.colors.canvas)
        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
        val wide = maxWidth >= 600.dp
        if (state.needsOnboarding) OnboardingRoute() else {
            // Кожен запис стека має власне сховище моделей; вкладки беруть моделі зі сховища Activity
            // (`activityStoreOwner`). Список декораторів — один на композицію: новий екземпляр на кожну емісію стану
            // перескладав би `NavDisplay` з усім екраном під ним.
            val saveable = rememberSaveableStateHolderNavEntryDecorator<NavKey>()
            val stores = rememberViewModelStoreNavEntryDecorator<NavKey>()
            val decorators = remember(saveable, stores) { listOf(saveable, stores) }
            // Квиток на весь екран — над навігацією: «Назад» закриває його, а не вкладку під ним. Обробник самого квитка
            // зазвичай перший, але після перестворення активності порядок реєстрації не гарантований.
            val back = { if (WalletUi.shown != null) WalletUi.fold() else navigator.back() }
            // Онбординг скінчився роллю, що веде до створення: редактор сам забирає шаблон і місця.
            val starting = state.createStart != null
            LaunchedEffect(starting) {
                if (!starting) return@LaunchedEffect
                app.createStarted("onboarding")
                navigator.open(Editor())
            }
            BackHandler(navigator.handlesRootBack || WalletUi.shown != null, back)
            CompositionLocalProvider(LocalWideLayout provides wide) {
                NavDisplay(
                    backStack = navigator.stack,
                    modifier = Modifier.padding(start = if (wide && current is Tab) NavRailClearance else 0.dp),
                    onBack = back,
                    entryDecorators = decorators,
                    entryProvider = entryProvider
                )
            }
            TabBar(
                current,
                navigator,
                Modifier.align(if (wide) Alignment.CenterStart else Alignment.BottomCenter),
                wide = wide,
                waiting = state.waitingEvents,
                newFollows = state.library.newFollowEvents > 0,
                onCreate = {
                    app.createStarted("fab")
                    navigator.createEvent()
                }
            )
            CoachMarks(listOf(CoachTip.CREATE), enabled = tourAllowed && current == Home)
        }
        if (navigator.choosingCreate) CreateChoiceSheet(navigator::chooseCreate)
        NoticeHost(state.notice, app::clearNotice, Modifier.align(Alignment.TopCenter))
        if (state.mutating) LinearProgressIndicator(
            Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            color = Poruch.colors.brand, trackColor = Poruch.colors.brandContainer
        )
    }
}

@Composable
private fun TabBar(
    current: NavKey,
    navigator: Navigator,
    modifier: Modifier,
    wide: Boolean = false,
    waiting: Int = 0,
    newFollows: Boolean = false,
    onCreate: () -> Unit
) {
    val reducedMotion = Poruch.reducedMotion
    val tabs = listOf(
        TabItem(Home.tabKey(), stringResource(R.string.home), PoruchIcons.tabHome, PoruchIcons.tabHomeOn),
        TabItem(Explore().tabKey(), stringResource(R.string.map), PoruchIcons.tabMap, PoruchIcons.tabMapOn, tip = CoachTip.MAP),
        TabItem(Mine.tabKey(), stringResource(R.string.my_events), PoruchIcons.tabMine, PoruchIcons.tabMineOn, badge = waiting),
        TabItem(Profile.tabKey(), stringResource(R.string.profile), PoruchIcons.tabProfile, PoruchIcons.tabProfileOn, dot = newFollows)
    )
    // На «Профілі» «+» веде до події, деінде — до зустрічі (превʼю Tabs).
    val createLabel = stringResource(if (current == Profile) R.string.create else R.string.pass_org_create)
    AnimatedVisibility(
        visible = current is Tab,
        enter = when {
            reducedMotion -> fadeIn()
            wide -> fadeIn() + slideInHorizontally { -it }
            else -> fadeIn() + slideInVertically { it }
        },
        exit = when {
            reducedMotion -> fadeOut()
            wide -> fadeOut() + slideOutHorizontally { -it }
            else -> fadeOut() + slideOutVertically { it }
        },
        modifier = modifier
    ) {
        // Повторний тап «Головна» — вгору: свій таббар системного «вгору» не має.
        val select = { key: String -> if (key == current.tabKey() && current == Home) HomeScrollToTop.request() else navigator.open(tabFor(key)) }
        if (wide) PoruchNavRail(tabs, current.tabKey(), createLabel, onCreate, Modifier.navigationBarsPadding(), onSelect = select)
        else PoruchTabBar(
            tabs, current.tabKey(), createLabel, onCreate,
            Modifier
                .navigationBarsPadding()
                .padding(bottom = Spacing.md),
            onSelect = select
        )
    }
}

/** Таббар розрізняє вкладки за класом: `Explore` з будь-яким `focusId` — та сама вкладка. */
private fun NavKey.tabKey(): String = this::class.simpleName.orEmpty()
private fun tabFor(key: String): Tab = when (key) {
    Explore().tabKey() -> Explore()
    Mine.tabKey() -> Mine
    Profile.tabKey() -> Profile
    else -> Home
}

/** Останній текст тримаємо до кінця анімації виходу. */
@Composable
private fun NoticeHost(notice: AppNotice?, dismiss: () -> Unit, modifier: Modifier) {
    val reducedMotion = Poruch.reducedMotion
    var shown by remember { mutableStateOf<AppNotice?>(null) }
    LaunchedEffect(notice) {
        val current = notice ?: return@LaunchedEffect
        shown = current
        delay(if (current.isError) ERROR_NOTICE_MS else INFO_NOTICE_MS)
        dismiss()
    }
    AnimatedVisibility(
        visible = notice != null,
        enter = if (reducedMotion) fadeIn() else fadeIn() + slideInVertically { -it },
        exit = if (reducedMotion) fadeOut() else fadeOut() + slideOutVertically { -it },
        modifier = modifier
    ) {
        shown?.let {
            NoticeBanner(
                it.text(), it.isError, dismiss,
                Modifier
                    .statusBarsPadding()
                    .padding(horizontal = Spacing.page, vertical = Spacing.sm)
            )
        }
    }
}

/**
 * Сплеш поверх застосунку, що вже вантажиться під ним. Системний сплеш — те саме полотно без іконки (styles.xml), тож шва
 * нема. Анімація — tools/generate_lottie.py: `intro` грає раз, `idle` крутиться, поки головна чекає першу видачу.
 */
@Composable
private fun Splash(state: StateFlow<AppState>) {
    val colors = Poruch.colors
    val reducedMotion = Poruch.reducedMotion
    var done by rememberSaveable { mutableStateOf(reducedMotion) }
    var titled by remember { mutableStateOf(false) }
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.splash))
    val animatable = rememberLottieAnimatable()
    // Ключ `done`: після виходу петля idle не крутить кадри під головною.
    LaunchedEffect(composition, done) {
        val lottie = composition?.takeUnless { done } ?: return@LaunchedEffect
        animatable.animate(lottie, iterations = 1, clipSpec = LottieClipSpec.Marker("intro"))
        if (!state.value.launchReady) coroutineScope {
            val idle = launch { animatable.animate(lottie, iterations = LottieConstants.IterateForever, clipSpec = LottieClipSpec.Marker("idle")) }
            state.first { it.launchReady }
            idle.cancel()
        }
        done = true
    }
    LaunchedEffect(Unit) { delay(750); titled = true }
    // Страховка: мережа висить чи анімація не завантажилась — не тримаємо людину на сплеші.
    LaunchedEffect(Unit) { delay(3_500); done = true }
    val title by animateFloatAsState(if (titled) 1f else 0f, tween(400), label = "title")
    val exit = tween<Float>(450, easing = FastOutLinearInEasing)
    AnimatedVisibility(
        !done,
        enter = EnterTransition.None,
        exit = fadeOut(exit) + scaleOut(exit, targetScale = 2.4f)
    ) {
        Box(Modifier
            .fillMaxSize()
            .background(colors.canvas), contentAlignment = Alignment.Center) {
            // Прогрес — у лямбді: інакше сплеш перескладався б на кожен кадр холодного старту.
            LottieAnimation(composition, { animatable.progress }, Modifier.size(280.dp))
            // Назва висить під мапою, а не стоїть з нею в стовпці: так мапа точно в центрі екрана.
            Column(
                Modifier
                    .layout { measurable, constraints ->
                        val text = measurable.measure(constraints)
                        layout(text.width, text.height) {
                            text.place(
                                0,
                                text.height / 2 + (140.dp + Spacing.xs).roundToPx()
                            )
                        }
                    }
                    .graphicsLayer { alpha = title; translationY = (1 - title) * 8.dp.toPx() },
                Arrangement.spacedBy(Spacing.xs), Alignment.CenterHorizontally
            ) {
                Text(
                    stringResource(R.string.brand_name),
                    style = PoruchType.brandDisplay,
                    color = colors.ink
                )
            }
        }
    }
}

internal const val PROMPTS = "prompts"
private const val LOCATION_ASKED = "location_asked"
private const val LAUNCHES = "launches"
private const val FOLLOW_ASKED = "follow_asked"
internal const val SAVE_ASKED = "save_asked"
internal const val TICKET_ASKED = "ticket_asked"
private const val DECK_DONE = "deck_done"
private const val DECK_PATIENCE_MS = 5_000L
internal const val DECK_WEEK = "deck_week"
private const val REVIEW_ASKED_VERSION = "review_asked_version"
private const val INFO_NOTICE_MS = 3_000L
private const val ERROR_NOTICE_MS = 5_000L
