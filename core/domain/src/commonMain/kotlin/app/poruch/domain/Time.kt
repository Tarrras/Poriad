package app.poruch.domain

import kotlinx.datetime.TimeZone

// Останній пояс: в Україні він один, а TimeZone.of — найдорожче в правилах дат. Гонка лише перерахує пояс.
private var lastZone: Pair<String, TimeZone>? = null

internal fun zoneOf(id: String): TimeZone {
    lastZone?.let { (known, zone) -> if (known == id) return zone }
    val zone = runCatching { TimeZone.of(id) }.getOrElse { TimeZone.currentSystemDefault() }
    lastZone = id to zone
    return zone
}
