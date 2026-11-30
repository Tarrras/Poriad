package app.poruch.domain

import kotlin.time.Instant

/** Друга сітка після `drop_cross_source_duplicates` в імпорті. У базі обидва рядки лишаються, склеюємо лише показ. */
object DuplicateEvents {

    /** Навмисно консервативно: пропущене злиття — дві картки, хибне — схована реальна подія. */
    const val TITLE_SIMILARITY = 0.55

    /** Жанрові слова, які джерела ставлять по-різному: «Балет "Баядерка"» і «Баядерка (ОНАТОБ)». */
    private val GENRE = setOf(
        "вистава", "опера", "балет", "мюзикл", "концерт", "стендап", "шоу", "кантата",
        "сценічна", "музична", "музичне", "комедія", "комедійне", "гумористичне", "денна",
        "чарівна", "рок", "премєра", "премʼєра", "прем'єра", "трибют", "триб'ют", "трибʼют",
        "дитячий", "дитяча", "інтерактивний", "інтерактивна", "інтерактивне", "сольний",
        "неймовірне", "циркове", "фестиваль", "фестивалі"
    )

    /** Довжина основи слова: «Богдана Боярина» і «Богдан Боярин» — одна людина. */
    private const val STEM = 5

    /** Кандидати — та сама точка й хвилина. Решта проходить тим самим об'єктом: платформи порівнюють списки за посиланням. */
    fun fold(events: List<EventIndexEntry>): List<EventIndexEntry> {
        if (events.size < 2) return events
        val groups = LinkedHashMap<Key, MutableList<EventIndexEntry>>()
        for (event in events) {
            val key = event.key() ?: continue
            groups.getOrPut(key) { mutableListOf() } += event
        }
        if (groups.values.none { it.size > 1 }) return events

        val merged = HashMap<String, EventIndexEntry>()
        val absorbed = HashSet<String>()
        for (bucket in groups.values) {
            if (bucket.size == 1) continue
            for (cluster in bucket.cluster()) {
                if (cluster.size == 1) continue
                // Закріплений дубль лишається представником: інакше пін зник би разом з ним. Далі — анонс самого організатора.
                val primary = cluster.firstOrNull { it.pinned } ?: cluster.firstOrNull { it.firsthand } ?: cluster.minBy { it.id }
                merged[primary.id] = primary.copy(mergedWith = cluster.map { it.id }.filter { it != primary.id })
                cluster.forEach { if (it.id != primary.id) absorbed += it.id }
            }
        }
        if (merged.isEmpty() && absorbed.isEmpty()) return events
        return events.mapNotNull { event ->
            when {
                event.id in absorbed -> null
                else -> merged[event.id] ?: event
            }
        }
    }

    /** Момент, а не рядок: `+00:00` і `Z` — один час. */
    private fun EventIndexEntry.key(): Key? {
        if (isCommunity) return null
        val minute = runCatching { Instant.parse(startsAt) }.getOrNull()?.epochSeconds?.div(60) ?: return null
        val place = MapPins.placeOf(this) ?: return null
        return Key(place.latitude, place.longitude, minute)
    }

    private data class Key(val latitude: Long, val longitude: Long, val minute: Long)

    /** Події одного джерела не зливаємо: це різні зали, а не дубль. */
    private fun List<EventIndexEntry>.cluster(): List<List<EventIndexEntry>> {
        val ordered = sortedBy { it.id }
        val tokens = ordered.map { it.title.tokens() }
        val clusters = mutableListOf<MutableList<Int>>()
        for (index in ordered.indices) {
            val joined = clusters.firstOrNull { cluster ->
                cluster.any { other ->
                    ordered[other].source != ordered[index].source &&
                        similarity(tokens[other], tokens[index]) >= TITLE_SIMILARITY
                }
            }
            if (joined == null) clusters += mutableListOf(index) else joined += index
        }
        return clusters.map { cluster -> cluster.map { ordered[it] } }
    }

    internal fun String.tokens(): Set<String> = lowercase()
        .replace(PARENTHETICAL, " ")
        .map { if (it.isLetterOrDigit()) it else ' ' }
        .joinToString("")
        .split(' ')
        .filter { it.length > 2 && it !in GENRE }
        .map { it.take(STEM) }
        .toSet()

    private val PARENTHETICAL = Regex("\\([^)]*\\)")

    /** Максимум із Дайса й вкладеності: вкладеність ловить пари, де одне джерело пише коротко, а друге — півафіші. */
    internal fun similarity(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val shared = a.count { it in b }
        if (shared == 0) return 0.0
        val dice = 2.0 * shared / (a.size + b.size)
        val containment = shared.toDouble() / minOf(a.size, b.size)
        return maxOf(dice, containment)
    }
}
