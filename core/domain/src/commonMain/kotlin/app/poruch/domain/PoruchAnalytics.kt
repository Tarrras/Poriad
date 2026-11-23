package app.poruch.domain

/**
 * Сінк ставить платформа. Правило як у [PoruchLog]: жодних email, імен, текстів чи id людей і подій — лише факт дії та
 * грубі виміри (категорія, місто). Словник подій — docs/analytics.md.
 */
object PoruchAnalytics {
    var sink: ((name: String, params: Map<String, String>) -> Unit)? = null

    /** Кличеться одразу при встановленні з поточним [enabled] і далі на кожну зміну. */
    var collection: ((enabled: Boolean) -> Unit)? = null
        set(value) { field = value; value?.invoke(enabled) }

    var enabled: Boolean = true
        set(value) { if (field != value) { field = value; collection?.invoke(value) } }

    fun track(name: String, vararg params: Pair<String, Any?>) {
        if (!enabled) return
        sink?.invoke(name, params.mapNotNull { (key, value) -> value?.let { key to it.toString() } }.toMap())
    }
}

interface AnalyticsPreferenceStore {
    fun enabled(): Boolean
    fun setEnabled(enabled: Boolean)
}
