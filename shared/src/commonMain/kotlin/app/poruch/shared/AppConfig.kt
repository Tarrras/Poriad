package app.poruch.shared

import app.poruch.domain.HomeLocation

typealias SecureSessionStore = app.poruch.domain.SecureSessionStore

data class AppConfig(
    val supabaseUrl: String,
    val publishableKey: String,
    val home: HomeLocation = HomeLocation.Kyiv,
    /** Має збігатися зі схемою, зареєстрованою платформою: `<scheme>://auth/callback`. */
    val authScheme: String = "poriad",
    val appVersion: String = "dev",
    val geocoderUrl: String = "https://photon.komoot.io/api/"
) {
    /** Політика публічного Photon (komoot): застосунок називає себе і дає контакт. */
    val userAgent: String get() = "Poriad/$appVersion (+https://poriad.app; hello@poriad.app)"
}

class Subscription(private val cancel: () -> Unit) {
    fun close() = cancel()
}
