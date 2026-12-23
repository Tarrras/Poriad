package app.poruch.domain

import kotlin.time.Instant

/** «Живі стіни» (docs/walls.md). [NOTE] — слово від людини, [DROP] — заклад віддає щось своє, поки є [WallMark.left]. */
enum class WallMarkKind(val key: String) { NOTE("note"), DROP("drop") }

/** [left], [taken] і [roomUrl] — лише для [WallMarkKind.DROP]: скільки ще лишилось, чи я вже взяв і фото закладу зсередини. */
data class WallMark(
    val id: String,
    val kind: WallMarkKind,
    val text: String,
    val detail: String?,
    val authorId: String,
    val authorName: String,
    val mine: Boolean,
    val latitude: Double,
    val longitude: Double,
    val photoUrl: String,
    val mapUrl: String,
    val createdAt: String,
    val expiresAt: String,
    val left: Int?,
    val taken: Boolean,
    val roomUrl: String? = null,
    /** Напис для когось: на мапі його бачить лише автор, решта — за посиланням ([WallLinks]). */
    val linkOnly: Boolean = false
)

/** [id] — UUID малими літерами, один на скан стіни: повтор після збою з тим самим [id] другого напису не створить. */
data class WallMarkDraft(
    val id: String,
    val kind: WallMarkKind,
    val text: String,
    val detail: String?,
    val latitude: Double,
    val longitude: Double,
    val stock: Int?,
    val placeId: String?,
    val linkOnly: Boolean = false
)

/** Свій заклад біля стіни: лише в ньому людина може лишити [WallMarkKind.DROP]. */
data class WallPlace(val id: String, val name: String)

/** Межі ті самі, що в `private.create_wall_mark`: сервер перевіряє ще раз. */
object WallRules {
    const val MAX_LINE = 6
    const val MAX_LINES = 2
    const val MAX_DETAIL = 40
    const val MAX_STOCK = 50

    private const val ALLOWED = "АБВГҐДЕЄЖЗИІЇЙКЛМНОПРСТУФХЦЧШЩЬЮЯABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789 .,!?+-:"

    /** Для поля вводу: пробіл у кінці й порожній другий рядок лишаються, інакше «Я ТУТ» не набрати. Зайве знімає сервер. */
    fun normalize(raw: String): String {
        val clean = raw.uppercase().filter { it == '\n' || it in ALLOWED }
        return wrap(clean).split('\n').take(MAX_LINES).mapIndexed { i, line -> if (i == 0) line else line.trimStart(' ', ',', '.') }
            .joinToString("\n") { it.take(MAX_LINE) }
    }

    /** Довгий рядок переносимо самі: по останньому пробілу, а нема його — по краю. Свій перенос людини не чіпаємо. */
    private fun wrap(line: String): String {
        if ('\n' in line || line.length <= MAX_LINE) return line
        val space = line.lastIndexOf(' ', MAX_LINE)
        return if (space > 0) line.replaceRange(space, space + 1, "\n") else line.replaceRange(MAX_LINE, MAX_LINE, "\n")
    }

    fun isReady(text: String): Boolean = text.isNotBlank() && normalize(text) == text

    fun hoursLeft(expiresAt: String, nowMillis: Long): Int {
        val end = runCatching { Instant.parse(expiresAt) }.getOrNull() ?: return 0
        val left = (end.toEpochMilliseconds() - nowMillis).coerceAtLeast(0)
        return ((left + HOUR_MS - 1) / HOUR_MS).toInt()
    }

    /**
     * Чи людина вже біля стіни. Метри — до точки, яку записав телефон автора, [accuracy] — похибка власної: сумнів
     * тлумачимо на користь людини, бо стіну впізнає камера, а не GPS.
     */
    fun isNear(meters: Double, accuracy: Double): Boolean = meters - accuracy <= NEAR_M

    private const val NEAR_M = 150.0
    private const val HOUR_MS = 3_600_000L
}

/** Напис за посиланням: сторінка `/w/<id>` воркера (worker/index.mjs) і картка в застосунку. */
object WallLinks {
    fun url(id: String) = "${LegalLinks.SITE}/w/$id"

    fun wallId(link: String): String? = PATTERN.matchEntire(link)?.groupValues?.get(1)?.lowercase()

    private val PATTERN =
        Regex("""(?:https://(?:www\.)?poriad\.app/w/|[a-z][a-z0-9+.-]*://wall/)([0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12})/?(?:[?#].*)?""")
}

interface WallRepository {
    suspend fun near(latitude: Double, longitude: Double): List<WallMark>
    /** Порожньо — своїх закладів поруч нема. Гостю сервер відмовить. */
    suspend fun places(latitude: Double, longitude: Double): List<WallPlace>
    suspend fun one(id: String): WallMark
    suspend fun worldMap(mark: WallMark): ByteArray
    /** Приміщення за стіною; `null` — за нею нічого нема. */
    suspend fun room(mark: WallMark): ByteArray?
    /** [room] — обовʼязково для [WallMarkKind.DROP]. */
    suspend fun leave(draft: WallMarkDraft, photo: ByteArray, worldMap: ByteArray, room: ByteArray?): WallMark
    suspend fun take(id: String): WallMark
    suspend fun remove(mark: WallMark)
    suspend fun report(id: String, reason: ReportReason, details: String?)
}
