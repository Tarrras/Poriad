package app.poruch.android.feature

import android.os.SystemClock
import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.location.Geocoder
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import app.poruch.android.ui.Poruch
import app.poruch.android.ui.Unfold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.poruch.android.R
import app.poruch.android.feature.account.*
import app.poruch.android.feature.artist.*
import app.poruch.android.feature.collection.BellIntent
import app.poruch.android.feature.collection.BellSheet
import app.poruch.android.feature.collection.BellViewModel
import app.poruch.android.feature.collection.*
import app.poruch.android.feature.chat.*
import app.poruch.android.feature.detail.*
import app.poruch.android.feature.editor.*
import app.poruch.android.feature.explore.*
import app.poruch.android.feature.home.*
import app.poruch.android.feature.mine.*
import app.poruch.android.feature.trip.*
import app.poruch.android.feature.wallet.WalletUi
import app.poruch.android.feature.onboarding.*
import app.poruch.android.PROMPTS
import app.poruch.android.SAVE_ASKED
import app.poruch.android.mvi.activityStoreOwner
import app.poruch.android.navigation.*
import app.poruch.android.platform.*
import android.net.Uri
import app.poruch.domain.DigestPeriod
import app.poruch.domain.CityResult
import app.poruch.domain.EventLinks
import app.poruch.domain.LegalLinks
import app.poruch.domain.HomeLocation
import app.poruch.domain.MyEventsTab
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import app.poruch.domain.PoruchLog
import android.widget.Toast
import app.poruch.android.ui.text
import app.poruch.domain.AppError
import app.poruch.shared.AppNotice
import app.poruch.shared.PoruchApp
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf
import java.util.Locale
import kotlin.concurrent.thread

private fun Navigator.openDetail(id: String, requests: Boolean = false, from: String? = null) {
    val ticket = Unfold.pending?.takeIf { it.id == id }
    val detail = Detail(id, requests, from)
    if (ticket != null) Unfold.open(ticket) { open(detail) } else { Unfold.forget(id); open(detail) }
}

@Composable
private fun <E> Flow<E>.handle(onEffect: (E) -> Unit) {
    val current by rememberUpdatedState(onEffect)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(this, lifecycle) {
        // Main.immediate: ефект, уже взятий з каналу, не губиться, якщо збір скасовують на ON_STOP.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { withContext(Dispatchers.Main.immediate) { collect { current(it) } } }
    }
}

@Composable
fun OnboardingRoute() {
    val model = koinViewModel<OnboardingViewModel>(viewModelStoreOwner = activityStoreOwner())
    val context = LocalContext.current
    // До Android 13 дозвіл не питають, а вже даний не питаємо вдруге: тоді кроку «Сповіщення» нема.
    LaunchedEffect(Unit) { model.dispatch(OnboardingIntent.AskPush(!NotificationPermission(context).granted())) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        model.dispatch(OnboardingIntent.PushAnswered(granted))
    }
    @SuppressLint("InlinedApi")
    val enable = { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
    // «Де шукаємо?»: лише приблизна геолокація, як на мапі; місто — тим самим геокодером, що й на головній.
    val nearby = stringResource(R.string.nearby)
    val hold = if (Poruch.reducedMotion) 0L else LOCATING_MS
    val location = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) return@rememberLauncherForActivityResult model.dispatch(OnboardingIntent.LocateFailed(denied = true))
        // Під системним питанням «Шукаємо…» не видно: відлік — від відповіді, а не від дотику.
        model.dispatch(OnboardingIntent.Locate(hold))
        context.lastKnownPosition(
            onFound = { latitude, longitude, _ -> context.cityAt(latitude, longitude, nearby) { model.dispatch(OnboardingIntent.Located(it)) } },
            onUnavailable = { model.dispatch(OnboardingIntent.LocateFailed(denied = false)) }
        )
    }
    OnboardingScreen(model.state.collectAsStateWithLifecycle().value, model::dispatch, enable) {
        location.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}

@Composable
fun HomeRoute(navigator: Navigator) {
    val model = koinViewModel<HomeViewModel>(viewModelStoreOwner = activityStoreOwner())
    model.effects.handle { effect ->
        when (effect) {
            is HomeEffect.Navigate -> when (effect.destination) {
                HomeDestination.DETAIL -> navigator.openDetail(effect.id)
                HomeDestination.REQUESTS -> navigator.openDetail(effect.id, requests = true)
                HomeDestination.CHAT -> navigator.open(Chat(effect.id))
                HomeDestination.MAP -> navigator.open(Explore())
                HomeDestination.PROFILE -> navigator.open(Profile)
                HomeDestination.FOLLOWS -> navigator.open(Follows)
                HomeDestination.ARTIST -> navigator.open(ArtistPage(effect.id))
                HomeDestination.MINE -> navigator.open(Mine)
                HomeDestination.EDITOR -> navigator.createEvent()
                HomeDestination.COLLECTION -> navigator.open(CollectionPage(effect.id, "home"))
                HomeDestination.TRIPS -> navigator.open(TripsPage("home", effect.id))
            }
        }
    }
    HomeScreen(model.state.collectAsStateWithLifecycle().value, model::dispatch)
}

@SuppressLint("MissingPermission")
@Composable
fun ExploreRoute(focusId: String, navigator: Navigator) {
    val context = LocalContext.current
    val nearbyLabel = stringResource(R.string.nearby)
    val model = koinViewModel<ExploreViewModel>(viewModelStoreOwner = activityStoreOwner())
    // Наводимось один раз на запис стека, а не на кожне повернення в композицію (predictive back): інакше мапа стрибала.
    var focusedOn by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(focusId) {
        if (focusId.isNotEmpty() && focusedOn != focusId) { focusedOn = focusId; model.dispatch(ExploreIntent.FocusEvent(focusId)) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results.values.none { it }) {
            model.dispatch(ExploreIntent.LocationDenied)
            return@rememberLauncherForActivityResult
        }
        context.lastKnownPosition(
            onFound = { latitude, longitude, _ ->
                context.cityAt(latitude, longitude, nearbyLabel) { model.dispatch(ExploreIntent.LocatedAt(it.name, it.latitude, it.longitude)) }
            },
            onUnavailable = { model.dispatch(ExploreIntent.LocationDenied) }
        )
    }
    val nearPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results.values.none { it }) return@rememberLauncherForActivityResult model.dispatch(ExploreIntent.NearUnavailable)
        context.lastKnownPosition(
            onFound = { latitude, longitude, accuracy -> model.dispatch(ExploreIntent.NearAt(latitude, longitude, accuracy)) },
            onUnavailable = { model.dispatch(ExploreIntent.NearUnavailable) }
        )
    }
    model.effects.handle { effect ->
        when (effect) {
            is ExploreEffect.OpenDetail -> navigator.openDetail(effect.id)
            is ExploreEffect.OpenArtist -> navigator.open(ArtistPage(effect.id))
            ExploreEffect.CreateEvent -> navigator.createEvent()
            ExploreEffect.SignIn -> navigator.open(Auth(AuthReason.FOLLOW))
            ExploreEffect.AskLocationPermission -> permission.launch(
                // Лише приблизна: точна не потрібна, і Play тоді не питає, навіщо вона.
                arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)
            )
            ExploreEffect.LocateNear -> nearPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION))
            ExploreEffect.OpenLocationSettings -> if (!context.openAppSettings()) context.toast(R.string.link_unavailable)
        }
    }
    ExploreScreen(model.state.collectAsStateWithLifecycle().value, model::dispatch)
}

@Composable
fun MyEventsRoute(navigator: Navigator) {
    val model = koinViewModel<MyEventsViewModel>(viewModelStoreOwner = activityStoreOwner())
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    model.effects.handle { effect ->
        when (effect) {
            is MyEventsEffect.OpenDetail -> navigator.openDetail(effect.id)
            is MyEventsEffect.OpenTrip -> navigator.open(TripPage(effect.home, effect.id, "mine"))
            is MyEventsEffect.OpenChat -> navigator.open(Chat(effect.id, effect.thread))
            MyEventsEffect.OpenMap -> navigator.open(Explore())
            MyEventsEffect.SignIn -> navigator.open(Auth())
            MyEventsEffect.CreateEvent -> navigator.createEvent()
            is MyEventsEffect.Repeat -> navigator.open(Editor(repeatOf = effect.id))
            is MyEventsEffect.ThreadsPost -> scope.launch { context.shareThreadsPost(effect.event.shareMedia, effect.text) }
            is MyEventsEffect.Invite -> context.inviteEvent(effect.event, effect.link)
        }
    }
    LaunchedEffect(MinePick.tab) {
        MinePick.tab?.let { model.dispatch(MyEventsIntent.PickTab(it)) }
        MinePick.tab = null
    }
    LaunchedEffect(WalletUi.added) {
        if (!WalletUi.added) return@LaunchedEffect
        WalletUi.added = false
        model.dispatch(MyEventsIntent.PickTab(MyEventsTab.TICKETS))
    }
    MyEventsScreen(model.state.collectAsStateWithLifecycle().value, rememberRemindable(), model::dispatch)
}

// Запит дозволу шле модель лише коли NotificationPermission.required (API 33+).
@SuppressLint("InlinedApi")
@Composable
fun DetailRoute(route: Detail, navigator: Navigator) {
    val context = LocalContext.current
    val model = koinViewModel<DetailViewModel> { parametersOf(route) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        model.dispatch(DetailIntent.NotificationPermissionAnswered(granted))
    }
    val folds = navigator.current == route && Unfold.canFold(route.eventId)
    val back = { if (!(folds && Unfold.fold(route.eventId, navigator::back))) navigator.back() }
    val scope = rememberCoroutineScope()
    PredictiveBackHandler(enabled = folds) { events ->
        try {
            events.collect { Unfold.preview(route.eventId, it.progress) }
            back()
        } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
            scope.launch { Unfold.cancelPreview() }
            throw cancelled
        }
    }
    model.effects.handle { effect ->
        when (effect) {
            DetailEffect.Back -> back()
            DetailEffect.AskNotificationPermission -> notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            is DetailEffect.Edit -> navigator.open(Editor(effect.id))
            is DetailEffect.Repeat -> navigator.open(Editor(repeatOf = effect.id))
            is DetailEffect.RequireSignIn -> navigator.open(Auth(effect.reason))
            is DetailEffect.ShareEvent -> context.shareEvent(effect.event)
            is DetailEffect.Invite -> context.inviteEvent(effect.event, effect.link)
            is DetailEffect.ShareCompanion -> context.shareCompanion(effect.parent, effect.companionId)
            is DetailEffect.OpenCalendar -> if (!context.addToCalendar(effect.event)) context.toast(R.string.calendar_unavailable)
            is DetailEffect.OpenMaps -> if (!context.openInMaps(effect.event)) context.toast(R.string.maps_unavailable)
            is DetailEffect.OpenShelter -> with(effect.shelter) {
                if (!context.openInMaps(latitude, longitude, address)) context.toast(R.string.maps_unavailable)
            }
            is DetailEffect.OpenLink -> if (!context.openLink(effect.url)) context.toast(R.string.link_unavailable)
            is DetailEffect.Claim -> {
                val subject = context.getString(R.string.listing_claim_subject, EventLinks.url(effect.id))
                if (!context.writeEmail("${LegalLinks.SUPPORT_EMAIL}?subject=${Uri.encode(subject)}")) context.toast(R.string.link_unavailable)
            }
            is DetailEffect.OpenMap -> navigator.open(Explore(effect.id))
            is DetailEffect.OpenChat -> navigator.open(Chat(effect.id, effect.thread))
            is DetailEffect.OpenEvent -> navigator.openDetail(effect.id, from = effect.from)
            DetailEffect.ShowMap -> navigator.open(Explore())
            is DetailEffect.OpenArtist -> navigator.open(ArtistPage(effect.id))
            is DetailEffect.ThreadsPost -> scope.launch { context.shareThreadsPost(effect.event.shareMedia, effect.text) }
        }
    }
    // Забираємо спільний слот деталей назад на ON_RESUME, не на першу композицію: під predictive back попередній
    // екран лише STARTED і не має красти слот у того, що ще під пальцем.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.dispatch(DetailIntent.Reopen) }
    DetailScreen(model.state.collectAsStateWithLifecycle().value, model::dispatch, focusRequests = route.requests)
}

@Composable
fun ArtistRoute(route: ArtistPage, navigator: Navigator) {
    val model = koinViewModel<ArtistViewModel> { parametersOf(route) }
    model.effects.handle { effect ->
        when (effect) {
            ArtistEffect.Back -> navigator.back()
            is ArtistEffect.OpenEvent -> navigator.openDetail(effect.id)
        }
    }
    // На ON_RESUME, як у деталях.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.dispatch(ArtistIntent.Reopen) }
    ArtistScreen(model.state.collectAsStateWithLifecycle().value, model::dispatch)
}

@Composable
fun CollectionRoute(route: CollectionPage, navigator: Navigator) {
    val model = koinViewModel<CollectionViewModel> { parametersOf(route) }
    model.effects.handle { effect ->
        when (effect) {
            CollectionEffect.Back -> navigator.back()
            is CollectionEffect.OpenDetail -> navigator.openDetail(effect.id)
            CollectionEffect.OpenMap -> navigator.open(Explore())
        }
    }
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(NotificationPermission(context).granted()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = NotificationPermission(context).granted() }
    var bell by rememberSaveable { mutableStateOf(false) }
    val state = model.state.collectAsStateWithLifecycle().value
    CollectionScreen(state, allowed, { bell = true }, model::dispatch)
    if (bell) BellRoute(state.period) { bell = false }
}

/** Аркуш «Дзвоник на тижні»: [period] — «Підбірка», з якої відкрили; null — налаштування. */
@Composable
private fun BellRoute(period: DigestPeriod?, onClose: () -> Unit) {
    val context = LocalContext.current
    // Модель живе в записі навігації довше за аркуш: свій ключ на кожне відкриття, той самий після повороту.
    val key = rememberSaveable { "bell-${SystemClock.elapsedRealtime()}" }
    val model = koinViewModel<BellViewModel>(key = key) { parametersOf(period, NotificationPermission(context).granted()) }
    var close by remember { mutableStateOf<(() -> Unit)?>(null) }
    val allow = rememberNotificationAsk { model.dispatch(BellIntent.Answered(it)); if (it) close?.invoke() ?: onClose() }
    BellSheet(model.state.collectAsStateWithLifecycle().value, model::dispatch, { done ->
        if (NotificationPermission(context).granted()) { model.dispatch(BellIntent.Save); done() } else { close = done; allow() }
    }, onClose)
}

@Composable
fun TripsRoute(route: TripsPage, navigator: Navigator) {
    val model = koinViewModel<TripsViewModel> { parametersOf(route) }
    model.effects.handle { effect ->
        when (effect) {
            TripsEffect.Back -> navigator.back()
            is TripsEffect.OpenTrip -> navigator.open(TripPage(effect.home, effect.eventId, "list"))
        }
    }
    TripsScreen(model.state.collectAsStateWithLifecycle().value, model::dispatch)
}

@Composable
fun TripRoute(route: TripPage, navigator: Navigator) {
    val context = LocalContext.current
    val model = koinViewModel<TripViewModel> { parametersOf(route) }
    model.effects.handle { effect ->
        when (effect) {
            TripEffect.Back -> navigator.back()
            is TripEffect.OpenEvent -> navigator.openDetail(effect.id, from = "trip")
            // Прийшли зі списку — назад до нього, а не друга копія в стосі.
            TripEffect.OpenTrips -> if (navigator.stack.getOrNull(navigator.stack.lastIndex - 1) is TripsPage) navigator.back() else navigator.open(TripsPage("trip"))
            is TripEffect.OpenLink -> if (effect.url?.let(context::openLink) != true) context.toast(R.string.link_unavailable)
        }
    }
    val state = model.state.collectAsStateWithLifecycle().value
    var ready by remember { mutableStateOf(false) }
    TripScreen(state, rememberRemindable(offer = state.screen.saved == null), ticketsLoading = state.buying && !ready, model::dispatch)
    val eventId = state.screen.trip?.event?.id
    // Тут, а не в [TripTickets]: файл обирають, коли шторка вже закрита.
    val app = koinInject<PoruchApp>()
    var source by rememberSaveable { mutableStateOf("bought") }
    val pickTicket = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { WalletUi.intake(context, app) { TicketFiles.load(it, uri, app, source, eventId) } }
    }
    if (state.buying && eventId != null) TripTickets(
        eventId, navigator, { ready = true }, addTicket = { source = it; pickTicket.launch(arrayOf("application/pdf", "image/*")) }
    ) { ready = false; model.dispatch(TripIntent.Buy(false)) }
}

/**
 * Продавці квитка — та сама шторка «Квитки», що в картці події, лише `from=trip`. Модель картки живе рівно стільки,
 * скільки вибір: спільний слот деталей не можна тримати під карткою події, яку відкриють звідси далі. Поворот вибору не
 * закриває: нова модель порахувала б другий `event_view`.
 */
@Composable
private fun TripTickets(eventId: String, navigator: Navigator, onReady: () -> Unit, addTicket: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val owner = viewModel { TripTicketsStore() }
    DisposableEffect(owner) {
        onDispose { if (activity?.isChangingConfigurations != true) { owner.viewModelStore.clear(); onClose() } }
    }
    val model = koinViewModel<DetailViewModel>(viewModelStoreOwner = owner) { parametersOf(Detail(eventId, from = "trip")) }
    model.effects.handle { if (it is DetailEffect.OpenLink && !context.openLink(it.url)) context.toast(R.string.link_unavailable) }
    val state = model.state.collectAsStateWithLifecycle().value
    val event = state.screen.event
    val app = koinInject<PoruchApp>()
    val failure = app.state.value.detail.failure ?: AppError.EventUnavailable
    val reason = failure.text()
    val sellers = event?.listing?.sellers.orEmpty().any { it.live }
    LaunchedEffect(state.detailed, state.screen.loading) {
        when {
            state.detailed && sellers -> onReady()
            // Продавців уже нема: картка події скаже, чому.
            state.detailed -> { onClose(); navigator.openDetail(eventId, from = "trip") }
            // Здебільшого про збій уже каже банер кореня: друге повідомлення поверх нього зайве.
            !state.screen.loading -> {
                onClose()
                if (app.state.value.notice != AppNotice.Failed(failure)) Toast.makeText(context, reason, Toast.LENGTH_LONG).show()
            }
        }
    }
    if (event != null && state.detailed && sellers) CardSheets(
        CardSheet.TICKETS, event, state,
        onIntent = { intent ->
            when (intent) {
                is DetailIntent.ShowSheet -> onClose()
                is DetailIntent.OpenSeller -> model.dispatch(if (intent.from == "refund") intent else intent.copy(from = "trip"))
                else -> model.dispatch(intent)
            }
        },
        follow = { _, _ -> }, addTicket = addTicket
    )
}

/** Модель карток продавців: живе із записом поїздки, а не з композицією. */
private class TripTicketsStore : ViewModel(), ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
    override fun onCleared() = viewModelStore.clear()
}

/**
 * Чи можна обіцяти нагадування: лише коли сповіщення дозволені. [offer] — поїздку ще не збережено, і про дозвіл спитають
 * одразу після збереження.
 */
@Composable
private fun rememberRemindable(offer: Boolean = false): Boolean {
    val context = LocalContext.current
    fun check() = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled() ||
        offer && !NotificationPermission(context).granted() && !context.getSharedPreferences(PROMPTS, Context.MODE_PRIVATE).getBoolean(SAVE_ASKED, false)
    var allowed by remember(offer) { mutableStateOf(check()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = check() }
    return allowed
}

@Composable
fun ChatRoute(route: Chat, navigator: Navigator) {
    val model = koinViewModel<ChatViewModel> { parametersOf(route) }
    val context = LocalContext.current
    model.effects.handle { effect ->
        when (effect) {
            ChatEffect.Back -> navigator.back()
            // Прийшли з деталей цієї події — назад до них, а не друга копія в стосі.
            is ChatEffect.OpenEvent -> if ((navigator.stack.getOrNull(navigator.stack.lastIndex - 1) as? Detail)?.eventId == effect.id) navigator.back()
                else navigator.openDetail(effect.id)
            is ChatEffect.Copy -> { context.copyText(effect.text); context.toast(R.string.chat_copied) }
        }
    }
    ChatScreen(model.state.collectAsStateWithLifecycle().value, model::dispatch)
}

// Запит дозволу шле модель лише коли NotificationPermission.required (API 33+).
@SuppressLint("InlinedApi")
@Composable
fun EditorRoute(route: Editor, navigator: Navigator) {
    val model = koinViewModel<EditorViewModel> { parametersOf(route) }
    val context = LocalContext.current
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        model.dispatch(EditorIntent.NotificationPermissionAnswered(granted))
    }
    model.effects.handle { effect ->
        when (effect) {
            EditorEffect.Close -> navigator.back()
            EditorEffect.SignIn -> navigator.open(Auth(AuthReason.CREATE))
            EditorEffect.Published -> { navigator.back(); navigator.open(Published) }
            EditorEffect.AskNotificationPermission -> notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            is EditorEffect.Browse -> if (!context.openLink(effect.url)) context.toast(R.string.link_unavailable)
        }
    }
    EditorScreen(model.state.collectAsStateWithLifecycle().value, model::dispatch)
}

@Composable
fun AuthRoute(route: Auth, navigator: Navigator) {
    val model = koinViewModel<AuthViewModel> { parametersOf(route) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    model.effects.handle { effect ->
        when (effect) {
            is AuthEffect.RequestGoogleToken -> scope.launch {
                try {
                    googleIdToken(context, effect.nonce)?.let { model.dispatch(AuthIntent.GoogleToken(it)) }
                } catch (e: GetCredentialException) {
                    // До спільного шару (і його банера) справа не дійшла — кажемо тут.
                    PoruchLog.w("auth") { "google credential failed: ${e.type}" }
                    context.toast(if (e is NoCredentialException) R.string.google_no_account else R.string.google_sign_in_failed)
                }
            }
            AuthEffect.Close -> navigator.back()
            // Під входом з «Опублікувати» лежить редактор: він публікує подію сам.
            AuthEffect.SignedIn -> navigator.back()
            is AuthEffect.OpenLink -> if (!context.openLink(effect.url)) context.toast(R.string.link_unavailable)
        }
    }
    AuthScreen(model.state.collectAsStateWithLifecycle().value, model::dispatch)
}

// Профіль і налаштування — одна модель (скоуп Activity) і ті самі ефекти.
// Запит дозволу шле модель лише коли NotificationPermission.required (API 33+).
@SuppressLint("InlinedApi")
@Composable
private fun profileModel(navigator: Navigator): ProfileViewModel {
    val model = koinViewModel<ProfileViewModel>(viewModelStoreOwner = activityStoreOwner())
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        model.dispatch(ProfileIntent.NotificationPermissionAnswered(granted))
    }
    model.effects.handle { effect ->
        when (effect) {
            ProfileEffect.SignIn -> navigator.open(Auth())
            ProfileEffect.OpenSettings -> navigator.open(Settings)
            is ProfileEffect.OpenDetail -> navigator.openDetail(effect.id)
            is ProfileEffect.OpenTicket -> WalletUi.shown = effect.id
            ProfileEffect.OpenOrganizing -> { MinePick.tab = MyEventsTab.ORGANIZING; navigator.open(Mine) }
            ProfileEffect.AskNotificationPermission -> permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            ProfileEffect.OpenNotificationSettings -> if (!context.openNotificationSettings()) context.toast(R.string.link_unavailable)
            ProfileEffect.OpenAlarmSettings -> if (!context.openAlarmSettings()) context.toast(R.string.link_unavailable)
            ProfileEffect.OpenFollows -> navigator.open(Follows)
            ProfileEffect.OpenPlaces -> navigator.open(MyPlaces)
            ProfileEffect.CreateEvent -> navigator.createEvent()
            is ProfileEffect.OpenLink -> if (!context.openLink(effect.url)) context.toast(R.string.link_unavailable)
            is ProfileEffect.WriteEmail -> if (!context.writeEmail(effect.address)) context.toast(R.string.mail_unavailable)
            ProfileEffect.ShareApp -> context.shareApp()
            ProfileEffect.OpenStorePage -> if (!context.openStorePage()) context.toast(R.string.link_unavailable)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.dispatch(ProfileIntent.Resumed) }
    return model
}

@Composable
fun ProfileRoute(navigator: Navigator) {
    val model = profileModel(navigator)
    ProfileScreen(model.state.collectAsStateWithLifecycle().value, model::dispatch)
}

@Composable
fun SettingsRoute(navigator: Navigator) {
    val model = profileModel(navigator)
    var bell by rememberSaveable { mutableStateOf(false) }
    SettingsScreen(model.state.collectAsStateWithLifecycle().value, model::dispatch, { bell = true }, navigator::back)
    if (bell) BellRoute(null) { bell = false }
}

/** Сегмент «Моїх подій», який відкрити наступним переходом на вкладку. */
private object MinePick {
    var tab by mutableStateOf<MyEventsTab?>(null)
}

@Composable
fun FollowsRoute(navigator: Navigator) {
    val model = koinViewModel<FollowsViewModel>()
    model.effects.handle { effect ->
        when (effect) {
            FollowsEffect.Back -> navigator.back()
            FollowsEffect.OpenMap -> navigator.open(Explore())
            is FollowsEffect.OpenArtist -> navigator.open(ArtistPage(effect.id))
            is FollowsEffect.OpenTrip -> navigator.open(TripPage(effect.home, effect.eventId, "artist"))
        }
    }
    FollowsScreen(model.state.collectAsStateWithLifecycle().value, model::dispatch)
}

@Composable
fun MyPlacesRoute(navigator: Navigator) {
    val model = koinViewModel<MyPlacesViewModel>()
    model.effects.handle { effect ->
        when (effect) {
            MyPlacesEffect.Back -> navigator.back()
        }
    }
    MyPlacesScreen(model.state.collectAsStateWithLifecycle().value, model::dispatch)
}

@Composable
fun PublishedRoute(navigator: Navigator) {
    val model = koinViewModel<PublishedViewModel>()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    model.effects.handle { effect ->
        when (effect) {
            is PublishedEffect.Promote -> scope.launch { context.shareThreadsPost(effect.media, effect.post) }
            is PublishedEffect.Friend -> context.shareLink(effect.link)
            is PublishedEffect.Copy -> {
                context.copyText(effect.link)
                // З Android 13 про копіювання каже система; наш тост закривав її плашку й «Готово».
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) context.toast(R.string.published_link_copied)
            }
            is PublishedEffect.Calendar -> with(effect.event) {
                if (!context.addToCalendar(title, null, location, timeZone, startMillis, endMillis)) context.toast(R.string.calendar_unavailable)
            }
            is PublishedEffect.Browse -> if (!context.openLink(effect.url)) context.toast(R.string.link_unavailable)
            is PublishedEffect.OpenDetail -> { navigator.back(); navigator.openDetail(effect.id) }
            PublishedEffect.Close -> navigator.back()
        }
    }
    PublishedScreen(model.state.collectAsStateWithLifecycle().value, model::dispatch)
}

// Модель профілю: поле нового пароля й прапорець відновлення живуть у ній.
@Composable
fun NewPasswordRoute(navigator: Navigator) {
    val model = koinViewModel<ProfileViewModel>(viewModelStoreOwner = activityStoreOwner())
    val state = model.state.collectAsStateWithLifecycle().value
    // Відновлення скінчилось збереженням (сесія лишилась) — «Готово» з квитком; інакше просто закриваємо.
    var recovering by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(state.passwordRecovery) {
        when {
            state.passwordRecovery -> recovering = true
            recovering && state.signedIn -> saved = true
            else -> navigator.back()
        }
    }
    NewPasswordScreen(state, model::dispatch, saved) { navigator.back() }
}

internal fun Context.cityAt(latitude: Double, longitude: Double, fallback: String, onCity: (CityResult) -> Unit) {
    val done = { places: List<android.location.Address> ->
        onCity(CityResult(places.firstOrNull()?.locality?.takeIf { it.isNotBlank() } ?: fallback, latitude, longitude))
    }
    // Спершу наше місто з подіями: геокодер дав би назву громади.
    HomeLocation.around(latitude, longitude)?.let { return onCity(CityResult(it.city, it.latitude, it.longitude)) }
    if (!Geocoder.isPresent()) return done(emptyList())
    // Як на iOS: назва українською, а не мовою телефона («Poltava»).
    val geocoder = Geocoder(this, Locale.forLanguageTag("uk-UA"))
    if (Build.VERSION.SDK_INT >= 33) {
        geocoder.getFromLocation(latitude, longitude, 1, object : Geocoder.GeocodeListener {
            override fun onGeocode(addresses: MutableList<android.location.Address>) = mainExecutor.execute { done(addresses) }
            override fun onError(errorMessage: String?) = mainExecutor.execute { done(emptyList()) }
        })
    } else thread(name = "geocoder") {
        // До API 33 виклик синхронний і ходить у мережу: не на головному.
        @Suppress("DEPRECATION")
        val found = runCatching { geocoder.getFromLocation(latitude, longitude, 1) }.getOrNull().orEmpty()
        Handler(Looper.getMainLooper()).post { done(found) }
    }
}

@SuppressLint("MissingPermission")
internal fun Context.lastKnownPosition(onFound: (latitude: Double, longitude: Double, accuracy: Double) -> Unit, onUnavailable: () -> Unit) {
    val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val known = manager.getProviders(true)
        .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time }
    if (known != null) {
        onFound(known.latitude, known.longitude, known.accuracy.toDouble())
        return
    }
    // Лише мережевий провайдер: GPS з одним COARSE на Android 11 кидає SecurityException.
    val provider = LocationManager.NETWORK_PROVIDER
    val asked = Build.VERSION.SDK_INT >= 30 && manager.isProviderEnabled(provider) && runCatching {
        manager.getCurrentLocation(provider, null, mainExecutor) { fresh ->
            if (fresh != null) onFound(fresh.latitude, fresh.longitude, fresh.accuracy.toDouble()) else onUnavailable()
        }
    }.isSuccess
    if (!asked) onUnavailable()
}
