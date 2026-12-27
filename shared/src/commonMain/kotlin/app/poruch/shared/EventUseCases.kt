package app.poruch.shared

import app.poruch.domain.*
import app.poruch.events.EventActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.time.TimeSource
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

internal class EventUseCases(
    private val events: EventDiscovery,
    private val saved: SavedEvents,
    private val authoring: EventAuthoring,
    private val participation: EventParticipation,
    private val requests: EventRequests,
    private val actions: EventActions,
    private val creationIdentity: CreationIdentityStore?,
    private val store: AppStore,
    private val library: UserLibrary,
    private val reloader: Reloader,
    private val follows: FollowUseCases? = null,
    private val goodDays: SeenRequestStore? = null,
    private val compute: CoroutineContext = EmptyCoroutineContext
) {
    /** Повтор непевного створення має взяти той самий id, інакше опублікує другу подію. */
    private var pendingCreation: Pair<EventDraft, String>? = null

    /** Закладки — по черзі: швидкі «Зберегти» і «Прибрати» не мають розминутись на дорозі. */
    private val serial = Mutex()

    fun forgetPendingCreation() {
        pendingCreation = null
    }

    fun requestOnline(id: String) = store.mutate {
        participation.acceptPaymentTerms(id)
        joinNow(id)
    }

    fun join(id: String) = store.mutate { joinNow(id) }

    private suspend fun joinNow(id: String) {
        PoruchLog.i("action") { "joinEvent ${id.shortId()}" }
        val fromCard = store.value.detail.companions?.any { it.id == id } == true
        val companion = fromCard || store.value.detail.event?.takeIf { it.id == id }?.gathering?.companionOf != null
        val byRequest = fromCard || (store.value.detail.event?.takeIf { it.id == id }
            ?: store.value.map.events.firstOrNull { it.id == id })?.gathering?.approvalRequired == true
        actions.join(id); reloader.changed(id)
        if (fromCard) library.refreshCompanions()
        PoruchAnalytics.track("event_join", "by_request" to byRequest)
        if (companion) PoruchAnalytics.track("companion_join")
        store.tell(if (byRequest) AppMessage.REQUEST_SENT else AppMessage.JOINED_EVENT)
        goodMoment()
    }

    fun joinWaitlist(id: String) = store.mutate {
        PoruchLog.i("action") { "joinWaitlist ${id.shortId()}" }
        participation.joinWaitlist(id); reloader.changed(id); store.tell(AppMessage.JOINED_WAITLIST)
        PoruchAnalytics.track("waitlist_join")
    }

    fun leaveWaitlist(id: String) = store.mutate {
        PoruchLog.i("action") { "leaveWaitlist ${id.shortId()}" }
        participation.leaveWaitlist(id); reloader.changed(id)
    }

    fun leave(id: String) = store.mutate {
        PoruchLog.i("action") { "leaveEvent ${id.shortId()}" }
        actions.leave(id); reloader.changed(id)
    }

    fun rate(id: String, score: Int, comment: String?, tags: List<RatingTag>, follow: Boolean? = null) = store.mutate {
        PoruchLog.i("action") { "rateEvent ${id.shortId()} score=$score tags=${tags.size} follow=$follow" }
        // До запиту: після нього деталі перечитуються.
        val room = if (follow != null) ratedEvent(id)?.gathering else null
        participation.rate(id, score, comment?.trim()?.take(RatingRules.COMMENT_MAX)?.ifEmpty { null }, tags)
        reloader.changed(id)
        store.tell(AppMessage.RATING_SENT)
        if (score >= RatingRules.REVIEW_PROMPT_MIN) goodMoment(sure = true)
        if (room != null && follow != null) follows?.afterRating(room.organizerId, room.organizerName, follow)
    }

    private fun goodMoment(sure: Boolean = false) {
        goodDays?.markSeen(setOf(Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date.toString()))
        if (sure || (goodDays?.seen()?.size ?: 0) >= RatingRules.REVIEW_PROMPT_DAYS) store.update { it.copy(reviewMoment = true) }
    }

    private fun ratedEvent(id: String): Event? = store.value.let { state ->
        state.detail.event?.takeIf { it.id == id } ?: state.library.myEvents.firstOrNull { it.id == id } ?: state.cards[id]
    }

    fun cancel(id: String) = store.mutate {
        PoruchLog.i("action") { "cancelEvent ${id.shortId()}" }
        actions.cancel(id); reloader.changed(id, index = true)
    }

    fun toggleSaved(id: String, from: String? = null) {
        val wasSaved = store.value.isSaved(id)
        val guest = !store.value.signedIn
        PoruchLog.i("action") { "toggleSaved ${id.shortId()} saved=${!wasSaved} guest=$guest" }
        if (!wasSaved) {
            PoruchAnalytics.track("save", "guest" to guest, "from" to from)
            library.saveMade()
            goodMoment()
        }
        if (guest) return library.setGuestSaved(id, !wasSaved)
        library.setSaved(id, !wasSaved)
        store.scope.launch {
            try {
                serial.withLock { if (wasSaved) saved.unsave(id) else saved.save(id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = e.asAppError()
                PoruchLog.w("action") { "toggleSaved ${id.shortId()} failed: $error" }
                library.setSaved(id, wasSaved)
                store.failed(error, byPerson = true)
            }
        }
    }

    fun saveMade() = library.saveMade()

    private var awaitingSignIn: EventDraft? = null

    fun create(draft: EventDraft) = store.mutate {
        if (!store.value.signedIn) {
            actions.validate(draft)
            PoruchLog.i("action") { "createEvent waits for sign-in, media=${draft.media?.size}" }
            awaitingSignIn = draft
            PoruchAnalytics.track("auth_wall", "action" to "create")
            store.update { it.copy(publishAfterSignIn = true) }
            return@mutate
        }
        publish(draft)
    }

    fun publishPending() {
        if (awaitingSignIn == null || !store.value.signedIn) return
        store.mutate(queued = true) {
            val draft = awaitingSignIn ?: return@mutate
            if (!store.value.signedIn || store.value.session.finishing) return@mutate
            try {
                publish(draft, afterSignIn = true)
            } catch (e: AppFailure) {
                if (e.error == AppError.AgeRequired) {
                    store.update { it.copy(session = it.session.copy(askBirthDate = true)) }
                    return@mutate
                }
                dropPendingPublish()
                throw e
            }
        }
    }

    fun cancelPendingPublish() {
        if (store.value.signedIn && !store.value.session.askBirthDate) return
        dropPendingPublish()
    }

    fun dropPendingPublish() {
        awaitingSignIn = null
        store.update { it.copy(publishAfterSignIn = false) }
    }

    @OptIn(ExperimentalUuidApi::class)
    private suspend fun publish(draft: EventDraft, afterSignIn: Boolean = false) {
        val id = creationIdentity?.idFor(draft)
            ?: pendingCreation?.takeIf { it.first == draft }?.second
            ?: Uuid.random().toString().also { pendingCreation = draft to it }
        PoruchLog.i("action") { "createEvent ${id.shortId()} category=${draft.category?.key} capacity=${draft.capacity} media=${draft.media?.size}" }
        val created = try {
            actions.create(id, draft)
        } catch (e: Exception) {
            val error = (e as? AppFailure)?.error ?: AppError.ServiceUnavailable
            if (e !is CancellationException && !(afterSignIn && error == AppError.AgeRequired)) {
                PoruchAnalytics.track("create_failed", "reason" to error::class.simpleName)
            }
            throw e
        }
        PoruchAnalytics.track(
            "event_create",
            "category" to draft.category?.key,
            "approval" to draft.approvalRequired,
            "template" to (draft.template ?: "none"),
            "seats" to draft.capacity,
            "media" to (draft.media?.size ?: 0),
            "paid" to (draft.price != null),
            "age" to (draft.minAge != SafetyRules.MIN_SIGNUP_AGE || draft.maxAge != null),
            "chat" to (draft.contactUrl != null),
            "link_only" to draft.linkOnly,
            "address_hidden" to draft.addressHidden
        )
        // Ключ чернетки живе до кінця вивантаження: перезапуск посеред нього повторить `create_event` з тим самим id.
        val failed = attach(created, draft)?.let { attached ->
            if (attached.uploaded.isEmpty()) attached.failed
            else saveMedia(attached) { authoring.update(created, attached.draft) }
        } ?: 0
        pendingCreation = null; creationIdentity?.clear()
        awaitingSignIn = null
        reloader.changed(created, index = true); library.select(created)
        store.update {
            it.copy(
                notice = if (failed == 0) AppNotice.Told(AppMessage.EVENT_PUBLISHED) else AppNotice.MediaFailed(failed),
                completedEventId = created,
                published = published(created, draft).copy(
                    cabinet = it.library.myEvents.any { e -> e.id != created && it.organizes(e) && e.gathering?.companionOf == null }
                ),
                publishAfterSignIn = false
            )
        }
    }

    private fun published(id: String, draft: EventDraft): PublishedEvent {
        val place = listOf(draft.address.trim(), draft.city.trim()).filter { it.isNotEmpty() }.distinct()
            .let { parts -> if (parts.size == 2 && parts[1] in parts[0]) parts.take(1) else parts }.joinToString(", ")
        return PublishedEvent(
            id = id, link = EventLinks.url(id),
            post = ThreadsPost.text(id, TitleRules.display(draft.title.trim()), draft.startsAt, draft.timeZone,
                if (draft.addressHidden) draft.city.trim() else draft.address.trim(), null, draft.description, draft.price, prepay = draft.prepay),
            shareMode = if (draft.linkOnly) ShareMode.FRIEND else ShareMode.PROMOTE,
            title = draft.title.trim(),
            startMillis = Instant.parse(draft.startsAt).toEpochMilliseconds(),
            endMillis = Instant.parse(draft.endsAt).toEpochMilliseconds(),
            timeZone = draft.timeZone, location = place, small = QuickEvent.isSmall(draft.capacity) || draft.linkOnly
        )
    }

    /** Сервер відмовив — файли прибираємо; відповіді не дочекались (мережа, скасування) — лишаємо: сервер міг їх зберегти. */
    private suspend fun saveMedia(attached: Attached, save: suspend () -> Unit): Int = try {
        save(); attached.failed
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val error = e.asAppError()
        PoruchLog.w("action") { "media not saved: $error" }
        if (error != AppError.Network) discard(attached.uploaded)
        attached.total
    }

    suspend fun announce(text: String, city: String, timeZone: String): AnnouncementFill {
        // Межа не різатиме емодзі навпіл: непарний сурогат функція викинула б, а запасний опис — ні.
        val body = AnnouncementRules.clean(text).trim().take(AnnouncementRules.TEXT_MAX).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
        if (body.isEmpty()) return AnnouncementFill(null, null, failure = AnnounceFailure.ERROR)
        val zone = runCatching { TimeZone.of(timeZone) }.getOrDefault(TimeZone.currentSystemDefault())
        val started = TimeSource.Monotonic.markNow()
        return try {
            authoring.announcement(body, city.trim(), Clock.System.now().toLocalDateTime(zone).date.toString(), zone.id).also {
                PoruchAnalytics.track(
                    "announce_fill", "filled" to it.filled.joinToString(",") { field -> field.key },
                    "ms" to started.elapsedNow().inWholeMilliseconds
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val failure = when (e.asAppError()) {
                AppError.TooManyAttempts -> AnnounceFailure.LIMIT
                AppError.Network -> AnnounceFailure.NETWORK
                else -> AnnounceFailure.ERROR
            }
            PoruchLog.w("action") { "announcement not parsed: ${failure.key}" }
            PoruchAnalytics.track("announce_failed", "reason" to failure.key)
            AnnouncementRules.fallback(body, failure)
        }
    }

    private class Attached(val draft: EventDraft, val uploaded: List<String>, val failed: Int, val total: Int)

    private suspend fun attach(id: String, draft: EventDraft): Attached? {
        val items = draft.media ?: return null
        val total = items.count { it !is DraftMedia.Remote }
        if (total == 0) return null
        val uploaded = mutableListOf<String>()
        var current = 0
        var failed = 0
        val media = try {
            items.mapNotNull { item ->
                if (item is DraftMedia.Remote) return@mapNotNull item
                current++
                store.update { it.copy(mediaUpload = MediaUpload(current, total)) }
                try {
                    DraftMedia.Remote(upload(id, item).also { uploaded += listOfNotNull(it.url, it.poster) })
                } catch (e: CancellationException) {
                    discard(uploaded); throw e
                } catch (e: Exception) {
                    PoruchLog.w("action") { "media ${item.kind.key} $current/$total not added to ${id.shortId()}: ${e.asAppError()}" }
                    failed++
                    null
                }
            }
        } finally {
            store.update { it.copy(mediaUpload = null) }
        }
        return Attached(draft.copy(media = media), uploaded, failed, total)
    }

    /** Відео — спершу постер: без нього сервер відео не прийме. */
    private suspend fun upload(id: String, item: DraftMedia): EventMedia = when (item) {
        is DraftMedia.Remote -> item.media
        is DraftMedia.Copied -> {
            val poster = item.media.poster?.takeIf { item.kind == MediaKind.VIDEO }?.let { authoring.copyMedia(it, id) }
            EventMedia(item.kind, discardingOnFailure(poster) { authoring.copyMedia(item.media.url, id) }, poster)
        }
        is DraftMedia.Local -> when (item.kind) {
            MediaKind.PHOTO -> EventMedia(MediaKind.PHOTO, authoring.uploadImage(id, read(item.bytes), JPEG))
            MediaKind.VIDEO -> {
                val poster = authoring.uploadImage(id, read(item.poster ?: fail(AppError.InvalidDraft(listOf(DraftField.IMAGE_URL)))), JPEG)
                EventMedia(MediaKind.VIDEO, discardingOnFailure(poster) { authoring.uploadVideo(id, read(item.bytes)) }, poster)
            }
        }
    }

    /** Поза головним потоком: відео до 8 МБ, а на iOS ще й копія в `KotlinByteArray`. */
    private suspend fun read(bytes: MediaBytes): ByteArray = withContext(compute) { bytes.read() }

    /**
     * Медіа правки проти щойно прочитаних `event_details`. Видаляємо лише файли, з якими редактор відкрився
     * ([EventDraft.mediaBase]) і яких у чернетці вже нема; додане в кабінеті тим часом лишається (у кінець), а прибране
     * там — випадає з чернетки. Понад [MediaRules.MAX_ITEMS] — помилка до вивантаження.
     */
    private suspend fun reconcile(id: String, draft: EventDraft, media: List<DraftMedia>): Pair<EventDraft, List<String>> {
        val full = events.details(id) ?: fail(AppError.EventUnavailable)
        val server = full.media.takeIf { full.mediaLoaded }.orEmpty()
        fun files(m: EventMedia) = listOfNotNull(m.url, m.poster)
        val onServer = server.flatMap(::files).toSet() + listOfNotNull(full.imageUrl)
        val base = draft.mediaBase
        val alive = media.filter { it !is DraftMedia.Remote || it.media.url in onServer }
        val (merged, removed) = if (base == null) {
            val known = server.flatMap(::files).toSet()
            server.map { DraftMedia.Remote(it) } + alive.filterNot { it is DraftMedia.Remote && files(it.media).any { f -> f in known } } to emptyList()
        } else {
            val kept = alive.mapNotNull { (it as? DraftMedia.Remote)?.media }.flatMap(::files).toSet()
            val unseen = server.filter { m -> files(m).none { it in base || it in kept } }
            alive + unseen.map { DraftMedia.Remote(it) } to (onServer intersect base).filterNot { it in kept }
        }
        // До вивантаження: інакше файли лягли б у теку, а `update_event` відмовив би.
        if (merged.size > MediaRules.MAX_ITEMS) fail(AppError.InvalidDraft(listOf(DraftField.IMAGE_URL)))
        return draft.copy(media = merged, imageUrl = if (base == null) full.imageUrl else null) to removed
    }

    private suspend fun <T> discardingOnFailure(url: String?, block: suspend () -> T): T = try {
        block()
    } catch (e: Exception) {
        discard(listOfNotNull(url)); throw e
    }

    /** `NonCancellable`: прибирати треба й тоді, коли дію скасовано. */
    private suspend fun discard(urls: List<String>) = withContext(NonCancellable) {
        urls.forEach { url ->
            try { authoring.deleteImage(url) } catch (e: Exception) { PoruchLog.w("action") { "orphan file not removed: ${e.asAppError()}" } }
        }
    }

    fun createCompanion(parentId: String, meetAt: String, note: String?, capacity: Int) = store.mutate {
        val parent = store.value.detail.event?.takeIf { it.id == parentId } ?: fail(AppError.EventUnavailable)
        val invalid = CompanionRules.validate(parent.startsAt, meetAt, note, capacity, Clock.System.now())
        if (invalid.isNotEmpty()) fail(AppError.InvalidDraft(invalid))
        PoruchLog.i("action") { "createCompanion for ${parentId.shortId()} capacity=$capacity" }
        val id = authoring.createCompanion(parentId, meetAt, note?.trim()?.ifEmpty { null }, capacity)
        PoruchAnalytics.track("companion_create", "category" to parent.category.key, "capacity" to capacity)
        reloader.changed(id, index = true); library.refreshCompanions()
        store.update { it.copy(createdCompanion = id) }
    }

    fun wantCompany() {
        val event = store.value.detail.event ?: return
        if (!store.value.signedIn) return store.update { it.copy(pendingCompany = event.id) }
        setCompanyIntent(true)
    }

    fun setCompanyIntent(on: Boolean) = store.mutate {
        val event = store.value.detail.event ?: fail(AppError.EventUnavailable)
        if (on && !CompanyRules.canIntend(event, Clock.System.now())) fail(AppError.EventUnavailable)
        PoruchLog.i("action") { "companyIntent ${event.id.shortId()} on=$on" }
        val others = participation.setCompanyIntent(event.id, on)
        PoruchAnalytics.track("company_intent", "on" to on, "others" to others)
        library.refreshCompany()
    }

    fun sayCompanyYes(userId: String) = store.mutate {
        val event = store.value.detail.event ?: fail(AppError.EventUnavailable)
        PoruchLog.i("action") { "companyYes ${event.id.shortId()}" }
        val match = participation.companyYes(event.id, userId)
        PoruchAnalytics.track("company_yes", "matched" to match.matched)
        library.refreshCompany()
        val companion = match.companionId?.takeIf { match.matched } ?: return@mutate
        PoruchAnalytics.track("company_match")
        reloader.changed(companion, index = true); library.refreshCompanions()
        store.update { it.copy(matchedCompanion = companion) }
    }

    fun moveCompanion(id: String, meetAt: String) = store.mutate {
        val parent = store.value.detail.event?.takeIf { it.id == id }?.gathering?.companionOf ?: fail(AppError.EventUnavailable)
        val start = parent.startsAt ?: fail(AppError.EventUnavailable)
        if (!CompanionRules.canMoveTo(start, meetAt, Clock.System.now())) fail(AppError.InvalidDraft(listOf(DraftField.STARTS_AT)))
        PoruchLog.i("action") { "moveCompanion ${id.shortId()}" }
        authoring.moveCompanion(id, meetAt)
        reloader.changed(id, index = true); library.refreshCompanions()
        store.update { it.copy(notice = AppNotice.Told(AppMessage.CHANGES_SAVED)) }
    }

    fun update(id: String, draft: EventDraft) = store.mutate {
        PoruchLog.i("action") { "updateEvent ${id.shortId()} capacity=${draft.capacity} media=${draft.media?.size}" }
        // До файлів: відмова чернетки після завантаження лишила б їх сиротами.
        actions.validate(draft)
        val (reconciled, removed) = draft.media?.let { reconcile(id, draft, it) } ?: (draft to emptyList())
        val attached = attach(id, reconciled)
        try {
            actions.update(id, attached?.draft ?: reconciled)
        } catch (e: Exception) {
            // Відповіді не дочекались — сервер міг зберегти: тоді ці файли вже в події.
            if (e !is CancellationException && e.asAppError() != AppError.Network) discard(attached?.uploaded.orEmpty())
            throw e
        }
        discard(removed)
        reloader.changed(id, index = true)
        val failed = attached?.failed ?: 0
        store.update {
            it.copy(
                notice = if (failed == 0) AppNotice.Told(AppMessage.CHANGES_SAVED) else AppNotice.MediaFailed(failed),
                completedEventId = id
            )
        }
    }

    fun approveMember(eventId: String, userId: String) = store.mutate {
        PoruchLog.i("safety") { "approve ${userId.shortId()} for ${eventId.shortId()}" }
        requests.approveMember(eventId, userId); reloader.changed(eventId)
    }

    fun declineMember(eventId: String, userId: String) = store.mutate {
        PoruchLog.i("safety") { "decline ${userId.shortId()} for ${eventId.shortId()}" }
        requests.declineMember(eventId, userId); reloader.changed(eventId)
    }

    private companion object {
        /** Платформи вже перекодували фото й постери в JPEG без метаданих. */
        const val JPEG = "image/jpeg"
    }
}
