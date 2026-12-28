package app.poruch.domain

object LegalLinks {
    const val SITE = "https://poriad.app"
    const val TERMS = "$SITE/terms.html"
    const val PRIVACY = "$SITE/privacy.html"
    const val SUPPORT_EMAIL = "hello@poriad.app"
    const val CABINET = "$SITE/kabinet?from=app"
    fun cabinetEvent(id: String) = "$CABINET#/e/$id"
}

object StoreLinks {
    const val ANDROID_PACKAGE = "app.poriad.android"
    const val PLAY = "https://play.google.com/store/apps/details?id=$ANDROID_PACKAGE"
    const val APP_STORE = "https://apps.apple.com/app/id6813543772"
    const val APP_STORE_REVIEW = "$APP_STORE?action=write-review"
    const val SHARE = LegalLinks.SITE
}

/** «Відкрити в застосунку» веде на `{схема}://event/{id}`: з того самого домену iOS універсальне посилання не перехоплює. */
object EventLinks {
    fun url(eventId: String) = "${LegalLinks.SITE}/e/$eventId"

    fun place(placeId: String) = "${LegalLinks.SITE}/p/$placeId"

    fun url(eventId: String, invite: String?) = url(eventId) + if (invite != null) "?by=$invite" else ""

    fun eventId(link: String): String? = PATTERN.matchEntire(link)?.groupValues?.get(1)?.lowercase()

    fun invite(link: String): String? = PATTERN.matchEntire(link)?.groupValues?.get(2)?.takeIf { it.isNotEmpty() }

    /** Свій `utm_source` продавця не перебиваємо. Те саме на сайті — `ticketHref` у site/js/poriad.js. */
    fun ticket(url: String): String {
        val cut = url.indexOf('#').takeIf { it >= 0 } ?: url.length
        val base = url.take(cut)
        if (UTM.containsMatchIn(base)) return url
        val glue = if ('?' !in base) "?" else if (base.endsWith('?') || base.endsWith('&')) "" else "&"
        return "$base${glue}utm_source=poriad${url.drop(cut)}"
    }

    private val UTM = Regex("[?&]utm_source=")

    private val PATTERN =
        Regex("""(?:https://(?:www\.)?poriad\.app/e/|[a-z][a-z0-9+.-]*://event/)([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})/?(?:\?(?:[^#]*&)?by=([A-Za-z0-9_-]{22})(?=[&#]|$))?(?:[?&#].*)?""")
}
