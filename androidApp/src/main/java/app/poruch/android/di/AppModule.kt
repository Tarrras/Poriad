package app.poruch.android.di

import app.poruch.android.BuildConfig
import app.poruch.android.SessionStore
import app.poruch.android.feature.account.AuthViewModel
import app.poruch.android.feature.artist.ArtistViewModel
import app.poruch.android.feature.collection.BellViewModel
import app.poruch.android.feature.collection.CollectionViewModel
import app.poruch.android.feature.account.FollowsViewModel
import app.poruch.android.feature.account.MyPlacesViewModel
import app.poruch.android.feature.account.ProfileViewModel
import app.poruch.android.feature.detail.DetailViewModel
import app.poruch.android.feature.editor.DraftMediaFiles
import app.poruch.android.feature.editor.DraftStore
import app.poruch.android.feature.editor.EditorViewModel
import app.poruch.android.feature.editor.PublishedViewModel
import app.poruch.android.feature.explore.ExploreViewModel
import app.poruch.android.feature.home.HomeViewModel
import app.poruch.android.feature.mine.MyEventsViewModel
import app.poruch.android.feature.onboarding.OnboardingViewModel
import app.poruch.android.feature.chat.ChatViewModel
import app.poruch.android.navigation.ArtistPage
import app.poruch.android.navigation.Auth
import app.poruch.android.navigation.Chat
import app.poruch.android.navigation.CollectionPage
import app.poruch.android.navigation.TripPage
import app.poruch.android.navigation.TripsPage
import app.poruch.android.feature.trip.TripViewModel
import app.poruch.android.feature.trip.TripsViewModel
import app.poruch.domain.DigestPeriod
import app.poruch.android.navigation.Detail
import app.poruch.android.navigation.Editor
import app.poruch.android.platform.AlarmReminderScheduler
import app.poruch.android.platform.ChatNotificationCenter
import app.poruch.android.platform.NotificationPermission
import app.poruch.android.platform.RequestNotificationCenter
import app.poruch.domain.PoruchLog
import app.poruch.shared.AppConfig
import app.poruch.shared.AppGraph
import app.poruch.shared.PoruchApp
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import org.koin.dsl.onClose

/**
 * Android-контейнер бачить із [AppGraph] лише [PoruchApp]. Платформні сервіси отримують `androidContext()` — Application, не
 * Activity. Моделі з параметрами беруть сам маршрут, а не його поля, щоб nullable id не проходив через `parametersOf(null)`.
 */
val appModule = module {
    single {
        PoruchLog.i("app") { "graph created" }
        AppGraph(
            appConfig(), SessionStore(androidContext()),
            AlarmReminderScheduler(androidContext()), RequestNotificationCenter(androidContext()),
            ChatNotificationCenter(androidContext())
        )
    } onClose { it?.close() }
    single { get<AppGraph>().app }
    single { DraftMediaFiles(androidContext()) }
    single { DraftStore(androidContext(), get()) }
    single { NotificationPermission(androidContext()) }

    viewModelOf(::HomeViewModel)
    viewModelOf(::ExploreViewModel)
    viewModelOf(::MyEventsViewModel)
    viewModelOf(::ProfileViewModel)
    viewModelOf(::FollowsViewModel)
    viewModelOf(::MyPlacesViewModel)
    viewModelOf(::OnboardingViewModel)
    viewModelOf(::PublishedViewModel)
    viewModel { (route: Auth) -> AuthViewModel(get(), route.reason) }
    viewModel { (route: Detail) -> DetailViewModel(get(), get(), route.eventId, route.from) }
    viewModel { (route: Editor) -> EditorViewModel(get(), get(), get(), get(), route.editingId, route.repeatOf) }
    viewModel { (route: Chat) -> ChatViewModel(get(), route.eventId, route.thread) }
    viewModel { (route: ArtistPage) -> ArtistViewModel(get(), route.artistId) }
    viewModel { (route: CollectionPage) ->
        CollectionViewModel(get(), DigestPeriod.parse(route.kind) ?: DigestPeriod.WEEKEND, route.from, route.digest)
    }
    viewModel { (route: TripsPage) -> TripsViewModel(get(), route.source, route.saturday) }
    viewModel { (route: TripPage) -> TripViewModel(get(), route.home, route.eventId, route.source) }
    viewModel { (period: DigestPeriod?, allowed: Boolean) -> BellViewModel(get(), period, allowed) }
}

private fun appConfig() = AppConfig(
    BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY,
    authScheme = BuildConfig.AUTH_SCHEME, appVersion = BuildConfig.VERSION_NAME
)
