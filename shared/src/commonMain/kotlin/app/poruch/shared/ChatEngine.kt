package app.poruch.shared

import app.poruch.domain.*
import kotlinx.coroutines.*
import kotlinx.datetime.TimeZone

internal class ChatEngine(
    private val chat: EventChat,
    private val store: AppStore,
    private val scope: CoroutineScope,
    private val profiles: ProfileRepository? = null
) {
    private var polling: Job? = null
    private var sending: Job? = null
    private var polls = 0
    /** Новий набір на кожен відкритий чат: завантаження старого чату прибирають за собою у своєму. */
    private var loadingProofs = mutableSetOf<String>()

    val openEventId: String? get() = store.value.chat?.eventId

    fun open(eventId: String, thread: String? = null) {
        if (store.value.chat?.isFor(eventId, thread) == true && polling?.isActive == true) return
        close()
        PoruchLog.i("chat") { "open ${eventId.shortId()}${if (thread != null) " thread" else ""}" }
        store.update { s ->
            val opened = s.copy(chat = ChatState(eventId, thread = thread))
            if (thread == null) opened.withoutUnread(eventId) else opened.withQuestionRead(eventId, thread)
        }
        polls = 0
        polling = scope.launch {
            launch { offerSavedPaymentDetails(eventId, thread) }
            launch { showOrganizer(eventId, thread) }
            while (isActive) {
                poll(eventId, thread)
                delay(ChatRules.POLL_INTERVAL_MS)
            }
        }
    }

    /** Картка в [ChatState], а не в `person`: ту закривають інші екрани. */
    private suspend fun showOrganizer(eventId: String, thread: String?) {
        val event = store.value.knownEvent(eventId) ?: return
        val organizerId = event.organizerId ?: return
        if (thread == null || thread != store.value.session.userId || event.gathering?.payOnline != true) return
        val card = optional { profiles?.profile(organizerId) } ?: return
        update(eventId) { if (this.thread == thread) copy(organizer = card) else this }
    }

    private suspend fun offerSavedPaymentDetails(eventId: String, thread: String?) {
        val event = store.value.knownEvent(eventId) ?: return
        if (thread == null || event.gathering?.payOnline != true || !store.value.organizes(event)) return
        val saved = optional { chat.myPaymentDetails(eventId) } ?: return
        update(eventId) { if (this.thread == thread) copy(savedPaymentDetails = saved) else this }
    }

    /** Відправлення в дорозі не скасовуємо: закрити екран — не передумати. */
    fun close() {
        polling?.cancel(); polling = null
        loadingProofs = mutableSetOf()
        if (store.value.chat != null) store.update { it.copy(chat = null) }
    }

    fun send(text: String, proof: ByteArray? = null) {
        val eventId = openEventId ?: return
        if (proof != null && !store.value.canSendPaymentProof()) return
        val thread = store.value.chat?.thread
        val body = ChatRules.normalize(text).ifEmpty { if (proof != null) ChatRules.PROOF_BODY else "" }
        if (!ChatRules.isBody(body)) {
            store.failed(AppError.InvalidMessage)
            return
        }
        if (sending?.isActive == true) return
        sending = scope.launch {
            update(eventId) { copy(sending = true) }
            try {
                val image = proof?.let { bytes ->
                    chat.uploadProof(eventId, bytes).also { path -> update(eventId) { copy(proofs = proofs + (path to bytes)) } }
                }
                chat.send(eventId, body, thread, image)
                poll(eventId, thread)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (text.isNotBlank()) update(eventId) { copy(failedDraft = text) }
                store.failed(e.asAppError(), byPerson = true)
            } finally {
                update(eventId) { copy(sending = false) }
            }
        }
    }

    private suspend fun loadProofs(eventId: String) = coroutineScope {
        val open = store.value.chat?.takeIf { it.eventId == eventId } ?: return@coroutineScope
        val loading = loadingProofs
        for (path in open.messages.mapNotNull { it.image }.distinct()) {
            if (path in open.proofs || path in open.missingProofs || !loading.add(path)) continue
            launch {
                try {
                    val bytes = chat.proof(path)
                    update(eventId) { copy(proofs = proofs + (path to bytes)) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e.asAppError() !is AppError.Network) update(eventId) { copy(missingProofs = missingProofs + path) }
                } finally {
                    loading.remove(path)
                }
            }
        }
    }

    fun consumeFailedDraft(): String? {
        val draft = store.value.chat?.failedDraft ?: return null
        store.update { s -> s.copy(chat = s.chat?.copy(failedDraft = null)) }
        return draft
    }

    fun delete(messageId: String) {
        val eventId = openEventId ?: return
        scope.launch {
            try {
                chat.delete(messageId)
                update(eventId) { copy(messages = messages.filterNot { it.id == messageId }) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store.failed(e.asAppError())
            }
        }
    }

    private suspend fun poll(eventId: String, thread: String?) {
        val current = store.value.chat?.takeIf { it.isFor(eventId, thread) } ?: return
        val full = current.messages.isEmpty() || polls++ % FULL_EVERY == 0
        val after = if (full) null else current.messages.last().createdAt
        try {
            val fresh = chat.messages(eventId, after, thread)
            update(eventId) {
                if (this.thread != thread) this
                else copy(messages = if (full) ChatRules.merge(emptyList(), fresh) else ChatRules.merge(messages, fresh), loading = false, available = true, offline = false)
            }
            val me = store.value.session.userId
            if (current.loading || fresh.any { it.authorId != me }) {
                optional { chat.markRead(eventId, thread) }
            }
            loadProofs(eventId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AppFailure) {
            // PGRST202 — сервер без міграції чату: кажемо раз і зупиняємо опитування.
            if (e.serverCode == "PGRST202") update(eventId) { copy(loading = false, available = false) }
            else if (e.error is AppError.Network) offline(eventId)
            else if (current.loading) store.failed(e.error)
            if (e.serverCode == "PGRST202") polling?.cancel()
        } catch (e: Exception) {
            if (e.asAppError() is AppError.Network) offline(eventId) else if (current.loading) store.failed(e.asAppError())
        }
    }

    private fun offline(eventId: String) = update(eventId) { copy(loading = false, offline = true) }

    fun pollNow() {
        val open = store.value.chat ?: return
        scope.launch { poll(open.eventId, open.thread) }
    }

    private companion object {
        const val FULL_EVERY = 6
    }

    private fun update(eventId: String, change: ChatState.() -> ChatState) {
        store.update { s -> if (s.chat?.eventId == eventId) s.copy(chat = s.chat.change()) else s }
    }
}

data class ChatState(
    val eventId: String,
    val messages: List<ChatMessage> = emptyList(),
    val thread: String? = null,
    val loading: Boolean = true,
    val sending: Boolean = false,
    val available: Boolean = true,
    val offline: Boolean = false,
    val failedDraft: String? = null,
    val proofs: Map<String, ByteArray> = emptyMap(),
    val missingProofs: Set<String> = emptySet(),
    val savedPaymentDetails: String? = null,
    val organizer: Profile? = null
) {
    /** Рядки стрічки з днями й серіями — раз на знімок, не в кожному кадрі. */
    val rows: List<ChatRow> by lazy { ChatRules.rows(messages, TimeZone.currentSystemDefault()) }
}

internal fun ChatState.isFor(eventId: String, thread: String?) = this.eventId == eventId && this.thread == thread

internal fun AppState.withQuestionRead(eventId: String, thread: String): AppState =
    if (detail.event?.id != eventId || detail.questions.none { it.askerId == thread && it.unread > 0 }) this
    else copy(detail = detail.copy(questions = detail.questions.map { if (it.askerId == thread) it.copy(unread = 0) else it }))

internal fun AppState.withoutUnread(eventId: String): AppState =
    if (chatUnread.none { it.eventId == eventId }) this else copy(chatUnread = chatUnread.filterNot { it.eventId == eventId })
