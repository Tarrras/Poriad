package app.poruch.domain

import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

data class ChatMessage(
    val id: String,
    val eventId: String,
    val authorId: String,
    val authorName: String,
    val avatarUrl: String?,
    val body: String,
    val createdAt: String,
    val paymentDetails: Boolean = false,
    val image: String? = null
)

/** Рядок стрічки чату. [newDay] — над ним заголовок дня; [first]/[last] — краї серії одного автора. */
data class ChatRow(val message: ChatMessage, val newDay: Boolean, val first: Boolean, val last: Boolean)

/** Сервер перевіряє ті самі ліміти. */
object ChatRules {
    /** Серія — той самий автор у межах [GROUP_MINUTES] хв того самого дня. */
    const val GROUP_MINUTES = 5

    /** Від старих до нових, як [messages]. День — за поясом [zone] телефона. */
    fun rows(messages: List<ChatMessage>, zone: TimeZone): List<ChatRow> {
        val at = messages.map { runCatching { Instant.parse(it.createdAt) }.getOrNull() }
        val day = at.map { it?.toLocalDateTime(zone)?.date }
        fun joined(a: Int, b: Int): Boolean {
            val x = at[a] ?: return false
            val y = at[b] ?: return false
            return day[a] == day[b] && messages[a].authorId == messages[b].authorId && y - x < GROUP_MINUTES.minutes
        }
        return messages.indices.map { i ->
            ChatRow(
                messages[i],
                newDay = i == 0 || day[i] == null || day[i] != day[i - 1],
                first = i == 0 || !joined(i - 1, i),
                last = i == messages.lastIndex || !joined(i, i + 1)
            )
        }
    }

    const val MAX_BODY = 2000

    const val PAGE = 100

    const val POLL_INTERVAL_MS = 5_000L

    /** Сервер вимагає текст, і старі збірки хоча б скажуть, що картинка була. */
    const val PROOF_BODY = "Скріншот оплати"

    const val PROOF_SIDE = 2048

    /** IBAN України чи картка (13–19 цифр, Луна), як розпізнає сервер (`private.has_payment_details`). Групами по чотири. */
    fun paymentNumber(text: String): String? {
        IBAN.find(text)?.let { return it.value.filterNot { c -> c.isWhitespace() }.uppercase().chunked(4).joinToString(" ") }
        return CARD.findAll(text).map { it.groupValues[1].filter(Char::isDigit) }
            .firstOrNull { digits -> digits.toSet().size > 1 && luhn(digits) }
            ?.chunked(4)?.joinToString(" ")
    }

    private val IBAN = Regex("UA\\s*\\d{2}(\\s*\\d){25}", RegexOption.IGNORE_CASE)
    private val CARD = Regex("(?:^|\\D)(\\d(?:[ -]?\\d){12,18})(?!\\d)")
    private fun luhn(digits: String) = digits.reversed().mapIndexed { i, c ->
        val d = c.digitToInt() * (if (i % 2 == 1) 2 else 1)
        if (d > 9) d - 9 else d
    }.sum() % 10 == 0

    fun normalize(text: String): String = text.trim()
    fun isBody(text: String) = normalize(text).length in 1..MAX_BODY

    /** За часом, потім за id, як на сервері. Видалені зникають лише при повному перечитуванні. */
    fun merge(known: List<ChatMessage>, fresh: List<ChatMessage>): List<ChatMessage> {
        if (fresh.isEmpty()) return known
        val byId = LinkedHashMap<String, ChatMessage>(known.size + fresh.size)
        known.forEach { byId[it.id] = it }
        fresh.forEach { byId[it.id] = it }
        return byId.values.sortedWith(compareBy({ it.createdAt }, { it.id }))
    }
}

data class ChatUnread(
    val eventId: String,
    val eventTitle: String,
    val unread: Int,
    val lastMessageId: String,
    val lastAuthorName: String,
    val lastBody: String,
    val lastAt: String
)

data class ChatAlert(val eventId: String, val eventTitle: String, val count: Int, val authorName: String, val preview: String)

interface ChatNotifier {
    /** Не `notify`: разом із [RequestNotifier] в одному класі Swift плутав би підписи. */
    fun notifyMessages(alerts: List<ChatAlert>)
}

/** [thread] — id того, хто питає: розмова «Запитати організатора» на двох. */
interface EventChat {
    suspend fun messages(eventId: String, after: String? = null, thread: String? = null): List<ChatMessage>
    suspend fun send(eventId: String, body: String, thread: String? = null, image: String? = null): String
    suspend fun delete(messageId: String)

    suspend fun uploadProof(eventId: String, jpeg: ByteArray): String

    suspend fun proof(path: String): ByteArray

    suspend fun unread(): List<ChatUnread>

    suspend fun markRead(eventId: String, thread: String? = null)

    suspend fun questions(eventId: String): List<QuestionThread>

    suspend fun myPaymentDetails(eventId: String): String?
}

data class QuestionThread(
    val askerId: String,
    val askerName: String,
    val askerAvatar: String?,
    val lastBody: String,
    val lastAt: String,
    val lastMine: Boolean,
    val unread: Int,
    val hasProof: Boolean = false
)

object ChatAlertRules {
    fun alerts(unread: List<ChatUnread>, seen: Set<String>, openEventId: String?, enabled: Boolean): List<ChatAlert> {
        if (!enabled) return emptyList()
        return unread.filter { it.eventId != openEventId && it.lastMessageId !in seen }
            .map { ChatAlert(it.eventId, it.eventTitle, it.unread, it.lastAuthorName, it.lastBody.take(PREVIEW)) }
    }

    const val PREVIEW = 120
}
