package app.poruch.domain

object TitleRules {
    private const val SHOUT_MIN_LETTERS = 5

    private val SMALL_WORDS = setOf("і", "й", "та", "а", "але", "або", "чи", "в", "у", "на", "з", "зі", "із", "до", "від", "по", "за", "про", "при", "під", "над", "без", "для", "між", "через")

    fun display(title: String): String = apostrophes(quotes(if (isShouting(title)) capitalized(title) else title))

    private fun isShouting(title: String): Boolean {
        var letters = 0
        for (c in title) if (c.isLetter()) { if (c.isLowerCase()) return false; letters++ }
        return letters >= SHOUT_MIN_LETTERS
    }

    private fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '\'' || c == '’' || c == 'ʼ' || c == '-'

    private fun capitalized(title: String): String {
        val out = StringBuilder(title.length)
        var i = 0
        while (i < title.length) {
            if (!isWordChar(title[i])) { out.append(title[i]); i++; continue }
            var j = i
            while (j < title.length && isWordChar(title[j])) j++
            out.append(caseWord(title.substring(i, j), midPhrase = isMidPhrase(title, i)))
            i = j
        }
        return out.toString()
    }

    private fun isMidPhrase(title: String, at: Int): Boolean {
        if (at == 0 || !title[at - 1].isWhitespace()) return false
        var k = at - 1
        while (k >= 0 && title[k].isWhitespace()) k--
        return k >= 0 && (title[k].isLetterOrDigit() || title[k] == '’' || title[k] == '\'')
    }

    private fun caseWord(word: String, midPhrase: Boolean): String {
        // «3D», «2026», «1-й»: цифри мають свій вигляд. «DJ», «VR»: латинська абревіатура до трьох літер.
        if (word.any { it.isDigit() } || (word.length <= 3 && word.all { it in 'A'..'Z' || it == '-' })) return word
        val lower = word.lowercase()
        return if (midPhrase && lower in SMALL_WORDS) lower else lower.replaceFirstChar { it.uppercase() }
    }

    private fun quotes(title: String): String {
        if (title.none { it == '"' || it == '“' || it == '”' || it == '„' }) return title
        val out = StringBuilder(title.length)
        for ((i, c) in title.withIndex()) {
            val before = if (i == 0) ' ' else title[i - 1]
            out.append(
                when (c) {
                    '“', '„' -> '«'
                    '”' -> '»'
                    // 5" — дюйм, а не лапка.
                    '"' -> if (before.isDigit()) c else if (before.isWhitespace() || before in "([—–-:«") '«' else '»'
                    else -> c
                }
            )
        }
        return out.toString()
    }

    private const val APOSTROPHE_LIKE = "'`´‘"

    /** Одинарні лапки навколо слова лишаються. */
    private fun apostrophes(title: String): String {
        if (title.none { it in APOSTROPHE_LIKE }) return title
        val out = StringBuilder(title.length)
        for ((i, c) in title.withIndex()) {
            val inWord = c in APOSTROPHE_LIKE && i > 0 && i < title.lastIndex && title[i - 1].isLetter() && title[i + 1].isLetter()
            out.append(if (inWord) '’' else c)
        }
        return out.toString()
    }
}
