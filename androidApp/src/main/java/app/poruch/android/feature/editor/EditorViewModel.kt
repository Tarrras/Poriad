package app.poruch.android.feature.editor

import androidx.lifecycle.viewModelScope
import app.poruch.android.mvi.MviViewModel
import app.poruch.android.platform.NotificationPermission
import app.poruch.android.feature.known
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import app.poruch.domain.AnnouncementFill
import app.poruch.domain.AnnouncementRules
import app.poruch.domain.DraftField
import app.poruch.domain.DraftMedia
import app.poruch.domain.Event
import app.poruch.domain.EventCategory
import app.poruch.domain.EventDraft
import app.poruch.domain.EventRules
import app.poruch.domain.LegalLinks
import app.poruch.domain.PlaceResult
import app.poruch.domain.QuickEvent
import app.poruch.shared.AppNotice
import app.poruch.shared.PoruchApp
import java.time.Instant
import java.time.ZoneId

class EditorViewModel(
    private val app: PoruchApp,
    private val drafts: DraftStore,
    private val files: DraftMediaFiles,
    private val notifications: NotificationPermission,
    private val editingId: String?,
    repeatOf: String? = null
) : MviViewModel<EditorState, EditorIntent, EditorEffect>(
    EditorState(editing = editingId != null, cabinet = editingId?.let(LegalLinks::cabinetEvent))
) {

    private var original: Event? = null
    private var submitted = false
    private var awaitingSignIn = false
    // `mediaBase` — файли, з якими правка відкрилась: медіа шлемо лише змінені, а що видаляти, звіряє спільний шар.
    private var editDraft: EventDraft? = null
    private var originalForm: EditorForm? = null
    // Дочірній до viewModelScope: «Стерти» скасовує стиснення файлів разом, а з екраном воно йде саме.
    private var imports = Job(viewModelScope.coroutineContext.job)
    private var resumed = false

    // Пізня відповідь адреси не має затирати те, що набрали після неї.
    private var addressToken = 0

    private var aimed: Pair<Pair<Double, Double>, PlaceResult>? = null
    private var aimJob: Job? = null

    init {
        val shared = app.state.value
        // Повні медіа (`mediaLoaded`) — з деталей чи «Моїх подій»; картка мапи — запасна: тоді `mediaBase` нема, і правка медіа
        // лише додає до серверних.
        val event = editingId?.let { id ->
            val known = listOfNotNull(shared.detail.event) + shared.library.myEvents + shared.map.events
            known.firstOrNull { it.id == id && it.mediaLoaded } ?: known.firstOrNull { it.id == id }
        }
        original = event
        editDraft = event?.let(app::editDraft)
        originalForm = editDraft?.toForm()
        // Повтор не пишемо в чернетку, поки людина нічого не змінила: незакінчена нова лишається, якщо просто закрити.
        val repeated = repeatOf?.let { id -> app.known(id) ?: shared.library.myEvents.firstOrNull { it.id == id } }
            ?.let(app::repeatDraft)?.toForm()
        val start = shared.createStart?.takeIf { editingId == null && repeatOf == null }
        if (start != null) app.createStartTaken()
        reduce {
            val form = originalForm ?: repeated ?: drafts.load(shared.city.name).scheduled()
            val draft = start?.applyTo(form.capacity.toIntOrNull() ?: QuickEvent.DEFAULT_SEATS, form.addressHidden, form.approvalRequired)
            // З шаблоном місця ставить PickTemplate: тап шаблону переписує їх.
            val restored = if (draft == null) form else form.copy(
                addressHidden = draft.addressHidden, approvalRequired = draft.approvalRequired,
                capacity = if (draft.template == null) draft.capacity.toString() else form.capacity
            )
            val (latitude, longitude) = restored.point ?: (shared.city.latitude to shared.city.longitude)
            copy(
                form = restored, unedited = originalForm, start = draft?.takeIf { it.template != null }, mapLatitude = latitude, mapLongitude = longitude,
                host = (event?.gathering?.organizerName ?: shared.library.profile?.name)?.takeIf { it.isNotBlank() },
                taken = event?.gathering?.attendeeCount ?: 0,
                payOnline = event?.gathering?.payOnline == true
            )
        }
        resumed = repeated == null && state.value.canStartOver
        // Лише для нової зустрічі: про правки сервер нікому не пише.
        if (editingId == null) viewModelScope.launch {
            state.map { it.point }.distinctUntilChanged().collectLatest { point ->
                reduce { copy(audience = null) }
                if (point == null) return@collectLatest
                delay(AUDIENCE_DEBOUNCE_MS)
                // Пізня відповідь для старої крапки не затирає нову.
                app.zoneAudience(point.first, point.second) { count -> reduce { if (this.point == point) copy(audience = count) else this } }
            }
        }
        track("quick")
        observe(app) { latest ->
            // Редагування з deep link: запис може приїхати після екрана.
            val loaded = editingId?.let { id -> latest.detail.event?.takeIf { it.id == id } }
            if (loaded != null && original == null) {
                original = loaded
                editDraft = app.editDraft(loaded)
                val form = editDraft?.toForm() ?: return@observe copy(mutating = latest.mutating)
                originalForm = form
                return@observe copy(
                    form = form, unedited = form, mapLatitude = loaded.latitude, mapLongitude = loaded.longitude, mutating = latest.mutating,
                    host = loaded.gathering?.organizerName?.takeIf { it.isNotBlank() } ?: host,
                    taken = loaded.gathering?.attendeeCount ?: 0
                )
            }
            // Відмову показуємо над кнопкою, а не банером. Поки зверху вхід, помилки — його (хибний код, забагато спроб).
            val failed = (latest.notice as? AppNotice.Failed)?.error
            if (submitted && failed != null && !awaitingSignIn) {
                submitted = false; awaitingSignIn = false
                app.clearNotice()
                return@observe copy(mutating = latest.mutating, upload = null, failure = failed)
            }
            if (submitted && latest.completedEventId != null) {
                submitted = false; awaitingSignIn = false
                unsaved = false; saveJob?.cancel(); app.clearCompletedEvent()
                // Файли вже в події: чернетка нової йде разом зі своїми, правка — лише зі своїми новими.
                if (editingId == null) drafts.clear() else dropLocalFiles()
                // Закриваємось лише після відповіді на дозвіл: запит живе в маршруті редактора.
                if (editingId == null && latest.remindersEnabled && !notifications.granted()) send(EditorEffect.AskNotificationPermission)
                else finish()
            }
            // Гість: спільний шар чекає на вхід, а то й на галочку віку — її сервер може попросити вже після входу
            // (`AGE_REQUIRED` на публікації). Тоді вхід відкриваємо знову, на кроці галочки.
            val needsSignIn = latest.publishAfterSignIn && (!latest.signedIn || latest.session.askBirthDate)
            if (submitted && needsSignIn && !awaitingSignIn) {
                awaitingSignIn = true
                send(EditorEffect.SignIn)
            } else if (awaitingSignIn && !needsSignIn) {
                awaitingSignIn = false
                // Закрили вхід без входу: лишаємось тут з чернеткою, публікація скасована.
                if (!latest.publishAfterSignIn) submitted = false
            }
            copy(mutating = latest.mutating, upload = latest.mediaUpload, publishing = editingId == null && submitted && latest.mutating && !awaitingSignIn)
        }
    }

    private fun finish() =
        send(if (editingId == null && app.state.value.published != null) EditorEffect.Published else EditorEffect.Close)

    override fun onIntent(intent: EditorIntent) {
        when (intent) {
            is EditorIntent.Edit -> {
                val before = state.value.form
                reduce {
                    val next = intent.change(form)
                    // Жанр за назвою, поки назва своя, а не з шаблону: квиток перефарбовується сам.
                    val guess = if (editing || next.template != null || next.title == before.title) null
                    else QuickEvent.guessCategory(next.title)?.takeIf { it != next.category }
                    if (guess == null) copy(form = next) else copy(form = next.copy(category = guess), bump = bump + 1)
                }
                persist()
                if (state.value.form.address != before.address) suggestAddresses(state.value.form.address)
            }
            is EditorIntent.PickAddress -> {
                reduce {
                    copy(
                        form = form.copy(
                            address = intent.place.label,
                            city = intent.place.city.ifBlank { form.city },
                            latitude = intent.place.latitude.format(),
                            longitude = intent.place.longitude.format()
                        ),
                        mapLatitude = intent.place.latitude,
                        mapLongitude = intent.place.longitude,
                        addressSuggestions = emptyList(),
                        pickingPoint = false
                    )
                }
                persist()
                resolveZone(intent.place.latitude, intent.place.longitude)
            }
            is EditorIntent.ShowPointPicker -> {
                aimed = null
                reduce { copy(pickingPoint = intent.open, aimAddress = "") }
            }
            is EditorIntent.AimAt -> describeAim(intent.latitude, intent.longitude)
            is EditorIntent.PickPoint -> {
                val known = aimed?.takeIf { it.first == (intent.latitude to intent.longitude) }?.second
                reduce {
                    copy(
                        form = form.copy(
                            latitude = intent.latitude.format(), longitude = intent.longitude.format(),
                            address = known?.label ?: form.address,
                            city = known?.city?.ifBlank { form.city } ?: form.city
                        ),
                        addressSuggestions = emptyList(),
                        pickingPoint = false
                    )
                }
                persist()
                resolveZone(intent.latitude, intent.longitude)
                // Екран вибору вже спитав про цю крапку.
                if (known == null) describePoint(intent.latitude, intent.longitude)
            }
            is EditorIntent.PickTemplate -> {
                reduce {
                    val picked = form.with(intent.template, intent.title.take(EventRules.titleLength.last))
                    copy(form = start?.let { picked.copy(capacity = it.capacity.toString()) } ?: picked, start = null, bump = bump + 1)
                }
                persist()
            }
            is EditorIntent.PickDay -> {
                reduce { copy(form = form.startingAt(QuickEvent.startOn(intent.day, form.startMillis, System.currentTimeMillis(), form.timeZone))) }
                persist()
            }
            is EditorIntent.Seats -> {
                reduce { copy(form = form.copy(capacity = ((form.capacity.toIntOrNull() ?: 0) + intent.delta).coerceIn(EventRules.capacity).toString())) }
                persist()
            }
            EditorIntent.ToggleMore -> {
                reduce { copy(more = !more) }
                if (state.value.more) track("more")
            }
            is EditorIntent.OpenCabinet -> send(EditorEffect.Browse(intent.url))
            is EditorIntent.ShowPicker -> reduce { copy(picker = intent.request, pickerTime = intent.time) }
            is EditorIntent.SetDateTime -> {
                val text = intent.value.format(EditorForm.LOCAL_FORMAT)
                reduce {
                    copy(
                        picker = null,
                        form = when (intent.request) {
                            PickerRequest.STARTS -> form.copy(starts = text).startMillis?.let(form::startingAt) ?: form.copy(starts = text)
                            PickerRequest.ENDS -> form.copy(ends = text)
                        }
                    )
                }
                persist()
            }
            is EditorIntent.Submit -> submit(intent.about)
            EditorIntent.Close -> when {
                // Під час публікації не закриваємось: чернетка лишалась би, і наступне «+» публікувало б ту саму подію вдруге.
                state.value.mutating -> Unit
                editingId != null && edited() -> reduce { copy(discarding = Discard.CHANGES) }
                else -> send(EditorEffect.Close)
            }
            is EditorIntent.AskDiscard -> reduce { copy(discarding = intent.what) }
            is EditorIntent.ConfirmDiscard -> when (intent.what) {
                Discard.CHANGES -> send(EditorEffect.Close)
                Discard.DRAFT -> {
                    imports.cancel(); imports = Job(viewModelScope.coroutineContext.job)
                    unsaved = false; saveJob?.cancel(); drafts.clear(); resumed = false
                    val city = app.state.value.city
                    reduce {
                        EditorState(form = drafts.load(city.name).scheduled(), mapLatitude = city.latitude, mapLongitude = city.longitude, host = host)
                    }
                }
            }
            is EditorIntent.NotificationPermissionAnswered -> {
                if (intent.granted) app.setRemindersEnabled(true)
                finish()
            }
            is EditorIntent.PasteAnnounce -> {
                val text = intent.text?.trim().orEmpty()
                if (text.isEmpty()) reduce { copy(clipboardEmpty = true) }
                else { reduce { copy(announce = text.take(AnnouncementRules.TEXT_MAX), clipboardEmpty = false) }; fillFromAnnounce() }
            }
            EditorIntent.ReopenAnnounce -> reduce { copy(announced = null) }
            is EditorIntent.AddMedia -> addMedia(intent.uris)
            is EditorIntent.RemoveMedia -> {
                val removed = state.value.form.media.getOrNull(intent.index) ?: return
                reduce { copy(form = form.copy(media = form.media - removed), trimmed = trimmed - (removed as? DraftMedia.Local)?.key.orEmpty()) }
                (removed as? DraftMedia.Local)?.let { files.delete(it.key) }
                persist()
            }
            is EditorIntent.MoveMedia -> {
                val media = state.value.form.media.toMutableList()
                if (intent.from !in media.indices || intent.to !in media.indices) return
                media.add(intent.to, media.removeAt(intent.from))
                reduce { copy(form = form.copy(media = media)) }
                persist()
            }
        }
    }

    private fun fillFromAnnounce() {
        val text = state.value.announce.trim()
        if (text.isEmpty() || state.value.announcing) return
        reduce { copy(announcing = true) }
        val before = state.value.form
        viewModelScope.launch {
            val fill = app.fillFromAnnouncement(text, before.city, before.timeZone)
            // Пізня відповідь не затирає набране й не пише опубліковану подію знову в чернетку. Файли, що дотиснулись
            // тим часом, — не правка.
            if (submitted || state.value.form.copy(media = before.media) != before) {
                reduce { copy(announcing = false) }
                return@launch
            }
            reduce { copy(announcing = false, announced = fill, form = form.filledFrom(fill), bump = bump + 1) }
            persist()
            // Крапку ставить людина з підказок адрес, як і для набраної.
            fill.address?.let(::suggestAddresses)
        }
    }

    private fun EditorForm.filledFrom(fill: AnnouncementFill): EditorForm {
        val address = fill.address?.trim()?.takeIf { it.isNotEmpty() && it != address }
        return copy(
            title = fill.title?.take(EventRules.titleLength.last) ?: title,
            description = fill.description?.take(EventRules.descriptionLength.last) ?: description,
            category = fill.category?.takeIf { it != EventCategory.UNKNOWN } ?: category,
            starts = fill.startsAt?.toLocal(timeZone)?.takeIf { it.isNotEmpty() } ?: starts,
            ends = fill.endsAt?.toLocal(timeZone)?.takeIf { it.isNotEmpty() } ?: ends,
            address = address ?: this.address,
            // Стара крапка стояла біля іншої адреси.
            latitude = if (address != null) "" else latitude, longitude = if (address != null) "" else longitude,
            capacity = fill.capacity?.toString() ?: capacity,
            minAge = fill.minAge?.toString() ?: minAge,
            contactUrl = fill.contactUrl ?: contactUrl
        )
    }

    // По одному: відео стискається довго, і два кодеки разом — забагато для телефона.
    private fun addMedia(uris: List<android.net.Uri>) {
        val picked = uris.take(state.value.mediaRoom)
        if (picked.isEmpty()) return
        reduce { copy(importing = importing + picked.size, mediaFailed = false) }
        viewModelScope.launch(imports) {
            picked.forEach { uri ->
                val imported = files.import(uri)
                reduce {
                    val left = (importing - 1).coerceAtLeast(0)
                    if (imported == null) copy(importing = left, mediaFailed = true)
                    else copy(
                        importing = left, form = form.copy(media = form.media + imported.media),
                        trimmed = if (imported.trimmed) trimmed + imported.media.key else trimmed
                    )
                }
                imported?.let { app.mediaAdded(it.media.kind); persist() }
            }
        }
    }

    // Чернетки в правки нема: її нові файли потрібні лише до збереження.
    private fun dropLocalFiles() = state.value.form.media.filterIsInstance<DraftMedia.Local>().forEach { files.delete(it.key) }

    private fun submit(about: String) {
        // Файл ще стискається: без нього подія вийшла б не з тими медіа, а він лишився б у закритому редакторі.
        if (state.value.importing > 0) return
        // Свіжа перевірка: початок міг уже стати минулим. Помилка під «Ще» розгортає його.
        state.value.problems.firstOrNull()?.let { field ->
            blocked(field)
            return reduce { copy(more = more || QuickEvent.isMore(field), showProblems = true, jump = jump + 1) }
        }
        val form = state.value.form.described(about)
        // Правка без змін у медіа — null, сервер лишає як є; інакше список разом з базою, з якою редактор відкрився.
        val base = editDraft
        val media = if (base == null) form.media else form.media.takeIf { it != originalForm?.media }
        val draft = form.toDraft(base?.imageUrl, media, base?.mediaBase) ?: return
        reduce { copy(failure = null, showProblems = false) }
        app.clearCompletedEvent()
        submitted = true
        val id = editingId
        if (id != null) app.updateEvent(id, draft) else app.createEvent(draft)
    }

    private fun track(reached: String) {
        if (editingId == null) app.createStep(reached, resumed, state.value.form.media.size)
    }

    private fun blocked(field: DraftField) {
        if (editingId == null) app.createBlocked(if (QuickEvent.isMore(field)) "more" else "quick", field)
    }

    // Після паузи: п'ятнадцять ключів на кожну літеру — зайве для диска.
    private var saveJob: Job? = null
    // Не `saveJob.isActive`: `viewModelScope` скасовується раніше за [onCleared].
    private var unsaved = false

    private fun persist() {
        if (editingId != null) return
        unsaved = true
        saveJob?.cancel()
        saveJob = viewModelScope.launch { delay(SAVE_SETTLE_MS); drafts.save(state.value.form); unsaved = false }
    }

    // Екран закрили посеред паузи: недописане зберігаємо зараз.
    override fun onCleared() {
        if (unsaved) drafts.save(state.value.form)
        if (editingId != null) dropLocalFiles()
        super.onCleared()
    }

    private var zoneJob: Job? = null
    private var addressJob: Job? = null

    private fun suggestAddresses(query: String) {
        addressJob?.cancel()
        if (query.trim().length < MIN_ADDRESS_QUERY) {
            addressToken++
            reduce { copy(addressSuggestions = emptyList()) }
            return
        }
        val token = ++addressToken
        addressJob = viewModelScope.launch {
            delay(ADDRESS_SETTLE_MS)
            val near = state.value
            app.searchAddress(query, near.mapLatitude, near.mapLongitude, near.form.city) { found ->
                if (token != addressToken) return@searchAddress
                reduce { copy(addressSuggestions = found) }
            }
        }
    }

    private fun describePoint(latitude: Double, longitude: Double) {
        addressJob?.cancel()
        val token = ++addressToken
        addressJob = viewModelScope.launch {
            delay(ADDRESS_SETTLE_MS)
            app.resolveAddress(latitude, longitude) { place ->
                if (place == null || token != addressToken) return@resolveAddress
                reduce {
                    copy(
                        form = form.copy(address = place.label, city = place.city.ifBlank { form.city }),
                        addressSuggestions = emptyList()
                    )
                }
                persist()
            }
        }
    }

    private fun describeAim(latitude: Double, longitude: Double) {
        aimJob?.cancel()
        reduce { copy(aimAddress = "") }
        aimJob = viewModelScope.launch {
            delay(AIM_SETTLE_MS)
            app.resolveAddress(latitude, longitude) { place ->
                if (place == null || !state.value.pickingPoint) return@resolveAddress
                aimed = (latitude to longitude) to place
                reduce { copy(aimAddress = place.label) }
            }
        }
    }

    private fun resolveZone(latitude: Double, longitude: Double) {
        zoneJob?.cancel()
        zoneJob = viewModelScope.launch {
            delay(ZONE_SETTLE_MS)
            app.resolveTimeZone(latitude, longitude) { zone ->
                if (zone == null) return@resolveTimeZone
                reduce { copy(form = form.copy(timeZone = zone)) }
                persist()
            }
        }
    }

    private fun edited() = state.value.changed

    private fun EventDraft.toForm() = EditorForm(
        title = title, description = description, category = category ?: EditorForm.DEFAULT_CATEGORY, city = city,
        address = address, latitude = latitude.format(), longitude = longitude.format(), timeZone = timeZone,
        starts = startsAt.toLocal(timeZone), ends = endsAt.toLocal(timeZone), capacity = capacity.toString(),
        minAge = minAge.toString(), maxAge = maxAge?.toString().orEmpty(), approvalRequired = approvalRequired,
        contactUrl = contactUrl.orEmpty(), media = media.orEmpty(), price = price?.toString().orEmpty(), prepay = prepay,
        paid = price != null, linkOnly = linkOnly, addressHidden = addressHidden
    )

    private fun String.toLocal(zone: String) = runCatching {
        Instant.parse(this).atZone(ZoneId.of(zone)).toLocalDateTime().format(EditorForm.LOCAL_FORMAT)
    }.getOrDefault("")

    // Шість знаків — близько 10 см, більше на екрані шум.
    private fun Double.format() = "%.6f".format(java.util.Locale.ROOT, this).trimEnd('0').trimEnd('.')

    private companion object {
        const val ZONE_SETTLE_MS = 500L
        const val SAVE_SETTLE_MS = 400L
        const val ADDRESS_SETTLE_MS = 350L
        const val MIN_ADDRESS_QUERY = 3
        const val AIM_SETTLE_MS = 200L
        const val AUDIENCE_DEBOUNCE_MS = 400L
    }
}
