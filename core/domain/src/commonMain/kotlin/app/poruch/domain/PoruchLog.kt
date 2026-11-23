package app.poruch.domain

import kotlinx.serialization.SerializationException

enum class LogLevel { DEBUG, INFO, WARN, ERROR }

/** Вимкнено поза debug. Паролі, токени й email сюди не потрапляють, тіла запитів не логуються, id — лише [shortId]. */
object PoruchLog {
    var enabled: Boolean = false

    /** Хлібні крихти Crashlytics у будь-якій збірці: правило приватності те саме. */
    var breadcrumbs: ((String) -> Unit)? = null

    /** [issue] — стабільна назва без id і текстів: за нею звіти групуються. Текст — лише [summary]. */
    var reporter: ((issue: String, error: Throwable?) -> Unit)? = null

    inline fun d(tag: String, message: () -> String) { if (enabled) platformLog(LogLevel.DEBUG, tag, message()) }
    inline fun i(tag: String, message: () -> String) { if (enabled || breadcrumbs != null) write(LogLevel.INFO, tag, message()) }
    inline fun w(tag: String, message: () -> String) { if (enabled || breadcrumbs != null) write(LogLevel.WARN, tag, message()) }
    inline fun e(tag: String, error: Throwable? = null, message: () -> String) {
        // Лише клас: `message` винятків Ktor несе повний URL з uuid і адресами.
        if (enabled || breadcrumbs != null) write(LogLevel.ERROR, tag, message() + (error?.let { " · ${it::class.simpleName}" } ?: ""))
    }

    /** Лише збої, яких не мало бути; очікувані відмови (нема мережі, подія заповнена) сюди не йдуть. */
    fun report(tag: String, issue: String, error: Throwable? = null) {
        e(tag, error) { issue }
        reporter?.invoke("$tag: $issue", error)
    }

    @PublishedApi internal fun write(level: LogLevel, tag: String, message: String) {
        if (enabled) platformLog(level, tag, message)
        breadcrumbs?.invoke("${level.name.first()}/$tag $message")
    }
}

expect fun platformLog(level: LogLevel, tag: String, message: String)

/** Досить, щоб простежити подію в трейсі, замало, щоб перелічити користувачів. */
fun String?.shortId(): String = when {
    this == null -> "none"
    length <= 8 -> this
    else -> take(8)
}

/** Для розбору JSON — ще й суть, але без самого JSON із чужими даними. Решта `message` не йде: у Ktor там URL з id. */
fun Throwable.summary(): String {
    val name = this::class.simpleName ?: "Throwable"
    val detail = (this as? SerializationException)?.message?.substringBefore("JSON input")?.trim()?.take(300)
    return if (detail.isNullOrEmpty()) name else "$name: $detail"
}
