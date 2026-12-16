package app.poruch.android.feature.editor

import android.net.Uri
import app.poruch.domain.CreateStart
import app.poruch.domain.AnnouncementFill
import app.poruch.domain.DraftMedia
import app.poruch.domain.EventCategory
import app.poruch.domain.AppError
import app.poruch.domain.ContactRules
import app.poruch.domain.DraftField
import app.poruch.domain.EventDraft
import app.poruch.domain.MeetupTemplate
import app.poruch.domain.PlaceResult
import app.poruch.domain.QuickDay
import app.poruch.domain.QuickEvent
import app.poruch.domain.SafetyRules
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Рядки, бо недонабране число — ще не число.
data class EditorForm(
    val title: String = "",
    val description: String = "",
    val category: EventCategory = DEFAULT_CATEGORY,
    val city: String = "",
    val address: String = "",
    val latitude: String = "",
    val longitude: String = "",
    val timeZone: String = ZoneId.systemDefault().id,
    val starts: String = "",
    val ends: String = "",
    val capacity: String = DEFAULT_CAPACITY,
    val minAge: String = DEFAULT_MIN_AGE,
    val maxAge: String = "",
    val approvalRequired: Boolean = false,
    val contactUrl: String = "",
    val media: List<DraftMedia> = emptyList(),
    val price: String = "",
    val prepay: Boolean = false,
    // Платно без ціни — помилка ціни, а не безкоштовна подія.
    val paid: Boolean = false,
    val template: MeetupTemplate? = null,
    val linkOnly: Boolean = false,
    val addressHidden: Boolean = false
) {
    // З самих координат, а не з прапорця: прапорець розходився з ними.
    val point: Pair<Double, Double>?
        get() = latitude.toDoubleOrNull()?.let { lat -> longitude.toDoubleOrNull()?.let { lon -> lat to lon } }

    // Null, поки не розбирається кожне поле. [media] null — медіа події не чіпати; [mediaBase] — з чернетки правки.
    fun toDraft(imageUrl: String?, media: List<DraftMedia>?, mediaBase: Set<String>? = null): EventDraft? = runCatching {
        val zone = ZoneId.of(timeZone)
        EventDraft(
            title = title.trim(), description = description.trim(), category = category,
            city = city.trim(), address = address.trim(),
            latitude = latitude.toDouble(), longitude = longitude.toDouble(),
            startsAt = LocalDateTime.parse(starts, LOCAL_FORMAT).atZone(zone).toInstant().toString(),
            endsAt = LocalDateTime.parse(ends, LOCAL_FORMAT).atZone(zone).toInstant().toString(),
            timeZone = timeZone, capacity = capacity.toInt(), imageUrl = imageUrl,
            minAge = minAge.toInt(), maxAge = maxAge.trim().takeIf { it.isNotEmpty() }?.toInt(),
            approvalRequired = approvalRequired, contactUrl = ContactRules.normalize(contactUrl), media = media,
            mediaBase = mediaBase, price = if (paid) price.trim().toInt() else null, prepay = paid && prepay,
            linkOnly = linkOnly, addressHidden = addressHidden, template = template?.key
        ).also {
            if (!SafetyRules.isAgeLimit(it.minAge, it.maxAge)) error("age limits")
            if (!ContactRules.isContactUrl(it.contactUrl)) error("contact url")
        }
    }.getOrNull()

    // Ті самі правила, що [EventDraft.validate]: недонабране число чи дата стають явно хибним значенням.
    fun problems(now: Instant = Instant.now()): List<DraftField> {
        val zone = runCatching { ZoneId.of(timeZone) }.getOrNull()
        fun instant(value: String) = runCatching { LocalDateTime.parse(value, LOCAL_FORMAT).atZone(zone).toInstant().toString() }
            .getOrDefault("")
        return EventDraft(
            title = title, description = description, category = category, city = city, address = address,
            latitude = latitude.toDoubleOrNull() ?: Double.NaN, longitude = longitude.toDoubleOrNull() ?: Double.NaN,
            startsAt = instant(starts), endsAt = instant(ends), timeZone = timeZone,
            capacity = capacity.toIntOrNull() ?: 0, minAge = minAge.toIntOrNull() ?: 0,
            maxAge = maxAge.trim().takeIf { it.isNotEmpty() }?.let { it.toIntOrNull() ?: -1 },
            approvalRequired = approvalRequired, contactUrl = ContactRules.normalize(contactUrl), media = media,
            price = if (paid) price.trim().toIntOrNull() ?: -1 else null
        ).validate(now.toString())
    }

    val startMillis: Long? get() = millis(starts)
    val endMillis: Long? get() = millis(ends)

    private fun millis(value: String) = runCatching {
        LocalDateTime.parse(value, LOCAL_FORMAT).atZone(ZoneId.of(timeZone)).toInstant().toEpochMilli()
    }.getOrNull()

    private fun local(millis: Long) = runCatching {
        Instant.ofEpochMilli(millis).atZone(ZoneId.of(timeZone)).toLocalDateTime().format(LOCAL_FORMAT)
    }.getOrDefault("")

    // Кінець їде за початком, зберігаючи тривалість (без неї — шаблону чи типову). Як `moveStart` на iOS.
    fun startingAt(start: Long) = copy(
        starts = local(start),
        ends = local(QuickEvent.end(start, startMillis, endMillis, template?.minutes ?: QuickEvent.DEFAULT_MINUTES))
    )

    fun with(template: MeetupTemplate, title: String) = copy(
        template = template, category = template.category, capacity = template.seats.toString(), title = title,
        ends = startMillis?.let { local(QuickEvent.end(it, minutes = template.minutes)) } ?: ends
    )

    fun scheduled(now: Long = System.currentTimeMillis()) =
        if (starts.isNotEmpty()) this else copy(ends = "").startingAt(QuickEvent.defaultStart(now, timeZone))

    // Сервер без опису подію не прийме: порожній замінюємо типовим за шаблоном.
    fun described(about: String) = if (description.isBlank()) copy(description = about) else this

    companion object {
        val DEFAULT_CATEGORY = EventCategory.SOCIAL
        val DEFAULT_CAPACITY = QuickEvent.DEFAULT_SEATS.toString()
        val DEFAULT_MIN_AGE = SafetyRules.MIN_SIGNUP_AGE.toString()
        // Локальний час, не UTC.
        val LOCAL_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    }
}

data class EditorState(
    val editing: Boolean = false,
    /** Шаблон з онбордингу: підпис назви має лише екран, тож він сам шле [EditorIntent.PickTemplate]. */
    val start: CreateStart? = null,
    val payOnline: Boolean = false,
    val cabinet: String? = null,
    val more: Boolean = false,
    val form: EditorForm = EditorForm(),
    val mutating: Boolean = false,
    val mapLatitude: Double = 0.0,
    val mapLongitude: Double = 0.0,
    val picker: PickerRequest? = null,
    val pickerTime: Boolean = false,
    val addressSuggestions: List<PlaceResult> = emptyList(),
    val pickingPoint: Boolean = false,
    val aimAddress: String = "",
    val showProblems: Boolean = false,
    // Росте з кожною відмовою «Опублікувати»: екран веде до першого поля з помилкою.
    val jump: Int = 0,
    val failure: AppError? = null,
    val discarding: Discard? = null,
    val host: String? = null,
    val taken: Int = 0,
    val audience: Int? = null,
    val announce: String = "",
    val announcing: Boolean = false,
    val announced: AnnouncementFill? = null,
    val clipboardEmpty: Boolean = false,
    val importing: Int = 0,
    val mediaFailed: Boolean = false,
    val trimmed: Set<String> = emptySet(),
    val upload: app.poruch.shared.MediaUpload? = null,
    val publishing: Boolean = false,
    val unedited: EditorForm? = null,
    // Лічильник-сигнал: шаблон, анонс чи жанр за назвою підкидають квиток чернетки.
    val bump: Int = 0
) {
    val changed get() = unedited != null && unedited != form
    val point get() = form.point
    val pointChosen get() = point != null

    val canStartOver get() = !editing &&
        (form.title.isNotBlank() || form.description.isNotBlank() || form.address.isNotBlank() || form.media.isNotEmpty())

    val mediaRoom get() = app.poruch.domain.MediaRules.MAX_ITEMS - form.media.size - importing

    // Порожній опис — не помилка: публікація ставить типовий ([EditorForm.described]).
    val problems: List<DraftField>
        get() = QuickEvent.placeProblems(form.problems().filter { it != DraftField.DESCRIPTION || form.description.isNotBlank() })
}

enum class Discard { CHANGES, DRAFT }

enum class PickerRequest { STARTS, ENDS }

sealed interface EditorIntent {
    data class Edit(val change: EditorForm.() -> EditorForm) : EditorIntent
    data class PickPoint(val latitude: Double, val longitude: Double) : EditorIntent
    data class ShowPointPicker(val open: Boolean) : EditorIntent
    data class AimAt(val latitude: Double, val longitude: Double) : EditorIntent
    data class PickAddress(val place: PlaceResult) : EditorIntent
    data class PickTemplate(val template: MeetupTemplate, val title: String) : EditorIntent
    data class PickDay(val day: QuickDay) : EditorIntent
    data class Seats(val delta: Int) : EditorIntent
    data object ToggleMore : EditorIntent
    data class OpenCabinet(val url: String) : EditorIntent
    data class Submit(val about: String) : EditorIntent
    data class ShowPicker(val request: PickerRequest?, val time: Boolean = false) : EditorIntent
    data class SetDateTime(val request: PickerRequest, val value: LocalDateTime) : EditorIntent
    data object Close : EditorIntent
    data class AskDiscard(val what: Discard?) : EditorIntent
    // Що саме відкинути — у самому намірі: шторка, закриваючись, спершу кличе `onDismiss`, і стан уже порожній.
    data class ConfirmDiscard(val what: Discard) : EditorIntent
    data class NotificationPermissionAnswered(val granted: Boolean) : EditorIntent
    // Буфер читаємо в самому кліку; null — порожній чи не текст.
    data class PasteAnnounce(val text: String?) : EditorIntent
    data object ReopenAnnounce : EditorIntent
    data class AddMedia(val uris: List<Uri>) : EditorIntent
    data class RemoveMedia(val index: Int) : EditorIntent
    data class MoveMedia(val from: Int, val to: Int) : EditorIntent
}

sealed interface EditorEffect {
    data object Close : EditorEffect
    data object SignIn : EditorEffect
    data object Published : EditorEffect
    data object AskNotificationPermission : EditorEffect
    data class Browse(val url: String) : EditorEffect
}
