package app.poruch.domain

/** Шматок опису події: звичайний текст або посилання (`url`). */
data class DescriptionPart(val text: String, val url: String? = null)

/**
 * Посилання в описі: веб-адреси http(s) і `@нік` → Instagram. Те саме правило на сайті й на сторінці `/e/` —
 * `linkify` у site/js/poriad.js: міняєте одне — міняйте й друге.
 */
object DescriptionLinks {
    fun parts(text: String): List<DescriptionPart> {
        val out = mutableListOf<DescriptionPart>()
        var at = 0
        for (match in CANDIDATE.findAll(text)) {
            val start = match.range.first
            val link = link(text, start, match.value) ?: continue
            if (start > at) out += DescriptionPart(text.substring(at, start))
            out += link
            at = start + link.text.length
        }
        if (at < text.length) out += DescriptionPart(text.substring(at))
        return out
    }

    private fun link(text: String, start: Int, raw: String): DescriptionPart? {
        if (raw[0] != '@') {
            val shown = raw.trimEnd { it in URL_TAIL }
            // Android шукає браузер за схемою з урахуванням регістру: «Https://» з клавіатури телефона не відкрився б.
            return DescriptionPart(shown, shown.substringBefore("://").lowercase() + "://" + shown.substringAfter("://"))
        }
        val before = text.getOrNull(start - 1)
        if (before != null && (before.isLetterOrDigit() || before == '_' || before == '.')) return null
        val nick = raw.drop(1).trimEnd('.')
        if (nick.isEmpty() || nick.length > NICK_MAX) return null
        return DescriptionPart("@$nick", "https://instagram.com/$nick")
    }

    private val CANDIDATE = Regex("""https?://[^\s  <>"]+|@[A-Za-z0-9._]+""", RegexOption.IGNORE_CASE)
    private const val URL_TAIL = ".,:;!?…)]}'»"
    private const val NICK_MAX = 30
}
