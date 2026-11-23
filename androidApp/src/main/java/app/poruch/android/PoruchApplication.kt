package app.poruch.android

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import app.poruch.android.di.appModule
import app.poruch.android.navigation.navigationModule
import app.poruch.android.platform.Push
import app.poruch.android.feature.editor.DraftStore
import app.poruch.shared.PoruchApp
import app.poruch.domain.PoruchAnalytics
import app.poruch.domain.PoruchLog
import app.poruch.domain.summary
import com.amplitude.android.Amplitude
import com.amplitude.android.AutocaptureOption
import com.amplitude.android.Configuration
import com.amplitude.android.plugins.SessionReplayPlugin
import com.amplitude.android.sessionreplay.config.MaskLevel
import com.amplitude.android.sessionreplay.config.PrivacyConfig
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import app.poruch.shared.PlatformSetup
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin
import org.koin.core.logger.Level

class PoruchApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        PoruchLog.enabled = BuildConfig.DEBUG
        PlatformSetup.initialize(this)
        val firebase = FirebaseAnalytics.getInstance(this)
        PoruchAnalytics.sink = { name, params ->
            firebase.logEvent(name, Bundle().apply { params.forEach { (key, value) -> putString(key, value) } })
        }
        val crashlytics = FirebaseCrashlytics.getInstance()
        PoruchLog.breadcrumbs = crashlytics::log
        PoruchLog.reporter = { issue, error -> crashlytics.recordException(NonFatal(issue, error)) }
        startKoin {
            androidLogger(if (BuildConfig.DEBUG) Level.INFO else Level.NONE)
            androidContext(this@PoruchApplication)
            modules(appModule, navigationModule)
        }
        val app: PoruchApp = get(); val drafts: DraftStore = get()
        // Amplitude — після стора: збережена відмова від аналітики вже в PoruchAnalytics і діє з першої
        // події. Replay ховає весь текст — те саме правило «жодних імен і текстів», що й для подій.
        // Без DEEP_LINKS: SDK пише `intent.data` цілком, а це й колбек входу з кодом чи токенами.
        val amplitude = BuildConfig.AMPLITUDE_API_KEY.ifBlank { null }?.let { key ->
            Amplitude(Configuration(key, this, optOut = !PoruchAnalytics.enabled, autocapture = AutocaptureOption.ALL - AutocaptureOption.DEEP_LINKS)).apply {
                add(SessionReplayPlugin(this@PoruchApplication, sampleRate = 1.0, privacyConfig = PrivacyConfig(MaskLevel.CONSERVATIVE)))
            }
        }
        if (amplitude == null) PoruchLog.w("analytics") { "Amplitude API key missing — analytics disabled" }
        else {
            val firebaseSink = PoruchAnalytics.sink
            PoruchAnalytics.sink = { name, params -> firebaseSink?.invoke(name, params); amplitude.track(name, params) }
        }
        // Перемикач збору — після створення стора: хук одразу отримує збережений вибір людини, без
        // проміжного «увімкнено». Firebase сам пам'ятає його між запусками.
        PoruchAnalytics.collection = { enabled ->
            firebase.setAnalyticsCollectionEnabled(enabled)
            crashlytics.setCrashlyticsCollectionEnabled(enabled)
            amplitude?.optOut = !enabled
        }
        Push.start(this, app)
        // Колбек на весь процес, тому не знімається. Приходить з потоку ConnectivityManager: PoruchApp сам переходить на головний.
        val connectivity = getSystemService(ConnectivityManager::class.java)
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { app.networkChanged(true) }
            override fun onLost(network: Network) { app.networkChanged(false) }
        })
        // Без мережі на старті колбек мовчить (onLost — лише для мережі, що була): кажемо самі, інакше її повернення не впізнати.
        if (connectivity.activeNetwork == null) app.networkChanged(false)
        // Чернетка належить людині, а не телефону: після виходу наступний акаунт її не бачить.
        var lastUser: String? = app.state.value.session.userId
        app.observe { state ->
            if (lastUser != null && state.session.userId == null) drafts.clear()
            lastUser = state.session.userId
        }
    }
}

/**
 * Non-fatal без `message` чужого винятку (там бувають URL з id і шматки JSON): назва проблеми й безпечний підсумок. Без
 * винятку — один кадр із назвою проблеми: інакше всі відмови сервера злиплися б у Crashlytics в одну задачу на ApiClient.
 */
private class NonFatal(issue: String, error: Throwable?) : Exception(error?.let { "$issue · ${it.summary()}" } ?: issue) {
    init { stackTrace = error?.stackTrace ?: arrayOf(StackTraceElement("app.poruch.issue", issue, null, -1)) }
}
