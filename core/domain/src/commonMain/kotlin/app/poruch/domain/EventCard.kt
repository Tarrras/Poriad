package app.poruch.domain

import kotlinx.datetime.toLocalDateTime

/** Опис у шторці: [lead] — коротке перше речення великим, [body] — решта. */
data class AboutText(val lead: String?, val body: String)

/** Що картка події каже одразу, без шторок ([docs/code/domain.md]). */
object EventCardRules {
    private const val MIN_LEAD = 24
    const val MAX_LEAD = 140
    private const val MAX_ABOUT_LEAD = 160

    /** Речення «що це» великим: наше ([Event.blurb]), інакше перше з опису. Довге великим не читається — воно йде в [snippet]. */
    fun lead(event: Event): String? = event.about.line ?: own(event)?.let { it.take(firstSentence(it)).removeSuffix(".") }?.takeIf { it.length in 1..MAX_LEAD }

    /** Початок опису під [lead], без повтору. Опис, що лише повторює назву, показуємо тільки тоді, коли іншого тексту нема. */
    fun snippet(event: Event): String? {
        val own = own(event)
        return when {
            event.about.line != null -> own
            lead(event) != null -> own?.let { it.drop(firstSentence(it)).trim() }?.ifEmpty { null }
            else -> own ?: event.displayDescription.replace(SPACES, " ").trim().ifEmpty { null }
        }
    }

    /** Довге перше речення чи речення з посиланням лишається в [AboutText.body]: великим воно не читається. */
    fun about(event: Event): AboutText {
        val text = event.displayDescription.trim()
        val first = text.substringBefore('\n').trim()
        val lead = first.takeIf { it.length in 1..MAX_ABOUT_LEAD && DescriptionLinks.parts(it).all { part -> part.url == null } }
        return if (lead == null) AboutText(null, text) else AboutText(lead, text.substringAfter('\n', "").trim())
    }

    /** Сеанси днями: у шторці дат день — квиток, а години — кнопки на ньому. */
    fun days(sessions: List<EventSession>): List<List<EventSession>> =
        sessions.groupBy { it.startInstant?.toLocalDateTime(zoneOf(it.timeZone))?.date ?: it.id }.values.toList()

    /** «Саксаганського, 6» без закладу, міста й «вул.»: вони вже є на квитку. Null — вулиці в адресі нема. */
    fun street(event: Event): String? {
        val parts = event.address.split(',').map { it.trim() }.filter { it.isNotEmpty() && !it.equals(event.city, ignoreCase = true) }
        val house = parts.indexOfFirst { it.first().isDigit() }
        val at = if (house > 0) house - 1 else parts.indexOfFirst { STREET.containsMatchIn(it) }
        if (at < 0) return null
        return listOfNotNull(parts[at].replace(STREET_WORD, ""), parts.getOrNull(house).takeIf { house > 0 }).joinToString(", ")
    }

    /** Опис без тих, де імпорт лише повторив назву: «Open Mic — стендап, 22 грудня о 19:00, Київ.» */
    private fun own(event: Event): String? = event.about.excerpt?.takeIf {
        !event.pitch.isNullOrBlank() || !plain(event.description).startsWith(plain(event.title))
    }

    private fun firstSentence(text: String): Int =
        // «ім.», «вул.», «р.» речення не закінчують.
        SENTENCE_END.findAll(text).map { it.range.first }
            .firstOrNull { it >= MIN_LEAD && text.take(it).takeLastWhile(Char::isLetter).length !in 1..3 }?.plus(1) ?: text.length

    private fun plain(text: String) = text.lowercase().filter { it.isLetterOrDigit() }

    private val SPACES = Regex("\\s+")
    private val SENTENCE_END = Regex("[.!?…](?=\\s|$)")
    private val STREET_WORD = Regex("^(вулиця\\s+|вул\\.?\\s*)", RegexOption.IGNORE_CASE)
    private val STREET = Regex("^(вул|пр\\.|пр-т|просп|пл\\.|площа|майдан|бул|бульв|пров|наб)|узвіз|шосе|дорога", RegexOption.IGNORE_CASE)
}
