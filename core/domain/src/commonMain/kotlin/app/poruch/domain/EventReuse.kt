package app.poruch.domain

import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

object EventEdit {
    /**
     * Стара обкладинка без медіа — першим фото. [EventDraft.mediaBase] — лише з повних медіа ([Event.mediaLoaded]).
     * [EventDraft.imageUrl] потрібна, коли платформа шле правку без медіа (`media = null`).
     */
    fun draft(event: Event): EventDraft? {
        val room = event.gathering ?: return null
        val media = event.media.ifEmpty { listOfNotNull(event.imageUrl?.let { EventMedia(MediaKind.PHOTO, it) }) }
            .take(MediaRules.MAX_ITEMS)
        return EventDraft(
            title = event.title, description = event.description, category = event.category, city = event.city,
            address = event.address, latitude = event.latitude, longitude = event.longitude,
            startsAt = event.startsAt, endsAt = event.endsAt, timeZone = event.timeZone, capacity = room.capacity,
            imageUrl = event.imageUrl, minAge = room.minAge, maxAge = room.maxAge, approvalRequired = room.approvalRequired,
            contactUrl = room.contactUrl, media = media.map { DraftMedia.Remote(it) },
            mediaBase = if (event.mediaLoaded) media.flatMap { listOfNotNull(it.url, it.poster) }.toSet() else null,
            price = room.price, prepay = room.prepay, linkOnly = room.linkOnly,
            addressHidden = room.addressHidden
        )
    }
}

object EventRepeat {
    /** Тиждень за тижнем, поки не в майбутньому, у поясі події: перехід на зимовий час не зсуває годину. */
    fun draft(event: Event, now: Instant): EventDraft? {
        val edit = EventEdit.draft(event) ?: return null
        val zone = runCatching { TimeZone.of(event.timeZone) }.getOrNull() ?: return null
        var start = event.startInstant ?: return null
        var end = event.endInstant ?: return null
        do {
            start = start.plus(1, DateTimeUnit.WEEK, zone)
            end = end.plus(1, DateTimeUnit.WEEK, zone)
        } while (start <= now)
        return edit.copy(
            startsAt = start.toString(), endsAt = end.toString(),
            // Обкладинка — з медіа: адреса з теки іншої події не пройшла б перевірку сервера.
            imageUrl = null, media = edit.media?.map { DraftMedia.Copied((it as DraftMedia.Remote).media) }, mediaBase = null
        )
    }
}

enum class ShareMode { PROMOTE, FRIEND }

object ShareRules {
    /** Анонс — лише організатор своєї звичайної спільнотної події, що попереду й не «лише за посиланням». Сайт повторює ту саму умову. */
    fun mode(event: Event, me: String?, now: Instant): ShareMode {
        val room = event.gathering
        val live = !event.isCalledOff && !event.hasEnded(now)
        return if (me != null && room != null && room.companionOf == null && !room.linkOnly && room.organizerId == me && live) ShareMode.PROMOTE else ShareMode.FRIEND
    }
}

/** Той самий текст, що в кабінеті на вебі (`threadsPost` у site/js/poriad.js). */
object ThreadsPost {
    const val ABOUT_MAX = 200

    fun text(event: Event): String = text(
        event.id, event.displayTitle, event.startsAt, event.timeZone,
        if (event.gathering?.addressHidden == true) event.city else event.placeLabel, event.blurb, event.description,
        event.gathering?.price, event.gathering?.payOnline == true, event.gathering?.prepay == true
    )

    fun text(
        id: String, title: String, startsAt: String, timeZone: String, place: String, blurb: String?, description: String, price: Int?,
        payOnline: Boolean = false, prepay: Boolean = false
    ): String {
        val zone = runCatching { TimeZone.of(timeZone) }.getOrDefault(TimeZone.UTC)
        val start = runCatching { Instant.parse(startsAt) }.getOrNull()?.toLocalDateTime(zone)
        val date = start?.let {
            "${WEEKDAYS[it.dayOfWeek.isoDayNumber - 1]}, ${it.dayOfMonth} ${MONTHS[it.monthNumber - 1]}, " +
                "${it.hour.toString().padStart(2, '0')}:${it.minute.toString().padStart(2, '0')}"
        }
        val text = description.trim()
        val about = blurb?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (text.length <= ABOUT_MAX) text else text.take(ABOUT_MAX).trimEnd() + "…"
        return listOfNotNull(
            listOfNotNull(
                title, listOfNotNull(date, place.takeIf { it.isNotBlank() }).joinToString(" · "),
                price?.let {
                    "Вхід — " + EventRules.formatPrice(it) + " ₴, " +
                        if (payOnline) "оплата онлайн" else if (prepay) "передоплата" else "оплата на зустрічі"
                }
            ).joinToString("\n"),
            about.takeIf { it.isNotEmpty() },
            "Запис: " + EventLinks.url(id).removePrefix("https://")
        ).joinToString("\n\n")
    }

    private val WEEKDAYS = listOf("пн", "вт", "ср", "чт", "пт", "сб", "нд")
    private val MONTHS = listOf(
        "січня", "лютого", "березня", "квітня", "травня", "червня",
        "липня", "серпня", "вересня", "жовтня", "листопада", "грудня"
    )
}
