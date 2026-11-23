package app.poruch.domain

/** Назви повторюються між містами, тож район шукають у своєму місті. Рівність — за [id] (OSM), межі не порівнюємо. */
class District(
    val id: Long,
    val city: String,
    val name: String,
    val formerName: String? = null,
    val aliases: List<String> = emptyList(),
    /**
     * Кільця `lon, lat, lon, lat…`, перша точка повторена в кінці. Зовнішні й дірки разом: [contains] рахує парність
     * перетинів, тож ні порядок, ні напрям не важать.
     */
    val rings: List<DoubleArray>,
    /** Місцевість: в OSM лише точка, тож [rings] — коло цього радіуса. Null — район зі справжньою межею. */
    val radiusM: Int? = null
) {
    val isLocality: Boolean get() = radiusM != null

    val radiusKm: String?
        get() = radiusM?.let { meters ->
            val tenths = (meters + 50) / 100
            if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10},${tenths % 10}"
        }

    val south: Double
    val west: Double
    val north: Double
    val east: Double

    init {
        var s = 90.0; var w = 180.0; var n = -90.0; var e = -180.0
        for (ring in rings) for (i in ring.indices step 2) {
            w = minOf(w, ring[i]); e = maxOf(e, ring[i])
            s = minOf(s, ring[i + 1]); n = maxOf(n, ring[i + 1])
        }
        south = s; west = w; north = n; east = e
    }

    private val terms: List<List<String>> by lazy {
        (listOf(name) + listOfNotNull(formerName) + aliases).map { words(it).let { cyrillic -> cyrillic + cyrillic.map(::latin) } }
    }

    /** Промінь на схід: непарна кількість перетинів — всередині. */
    fun contains(latitude: Double, longitude: Double): Boolean {
        if (latitude !in south..north || longitude !in west..east) return false
        var inside = false
        for (ring in rings) {
            var j = ring.size - 2
            for (i in ring.indices step 2) {
                val x1 = ring[i]; val y1 = ring[i + 1]
                val x2 = ring[j]; val y2 = ring[j + 1]
                if ((y1 > latitude) != (y2 > latitude) && longitude < (x2 - x1) * (latitude - y1) / (y2 - y1) + x1) inside = !inside
                j = i
            }
        }
        return inside
    }

    /** Кожне слово запиту — початок слова однієї з назв, кирилицею чи латиницею. Не підрядок: «ський» знайшов би всі. */
    fun matches(query: String): Boolean {
        val asked = words(query)
        if (asked.sumOf { it.length } < MIN_QUERY) return false
        return terms.any { term -> asked.all { word -> term.any { it.startsWith(word) } } }
    }

    /** Усі райони п'яти міст — прикметник на «-ий» + «район»; інша назва — «районі «…»». */
    val locative: String
        get() = if (name.endsWith("ий район")) name.removeSuffix("ий район") + "ому районі" else "районі «$name»"

    val shortName: String get() = name.removeSuffix(" район")

    val formerShort: String? get() = formerName?.removeSuffix(" район")

    fun countIn(index: List<EventIndexEntry>) = index.count { contains(it.latitude, it.longitude) }

    override fun equals(other: Any?) = other is District && other.id == id
    override fun hashCode() = id.hashCode()
    override fun toString() = "District($id, $city, $name)"

    companion object {
        fun search(districts: List<District>, query: String, index: List<EventIndexEntry>): List<DistrictHit> =
            ranked(districts.filter { it.matches(query) }, index)

        fun ranked(districts: List<District>, index: List<EventIndexEntry>): List<DistrictHit> =
            districts.map { DistrictHit(it, it.countIn(index)) }
                .sortedWith(compareByDescending<DistrictHit> { it.upcoming }.thenBy { it.district.name })

        const val MIN_QUERY = 2

        private const val APOSTROPHES = "'’ʼ`‘"

        /** Слова в нижньому регістрі. Апострофи всіх видів — один, і лише всередині слова; «р-н» — «район». */
        private fun words(text: String): List<String> = buildList {
            val word = StringBuilder()
            for (c in text.lowercase() + ' ') when {
                // Спершу апостроф: «ʼ» (U+02BC) для isLetterOrDigit — літера.
                c in APOSTROPHES -> if (word.isNotEmpty()) word.append('\'')
                c.isLetterOrDigit() -> word.append(c)
                word.isNotEmpty() -> {
                    // Словами, а не в рядку: заміна в рядку з'їла б «Амур-Нижньодніпровський».
                    if (word.toString() == "н" && lastOrNull() == "р") set(lastIndex, "район") else add(word.toString())
                    word.clear()
                }
            }
        }

        /** Та сама таблиця, що `private.search_translit` на сервері. */
        internal fun latin(text: String): String = buildString { for (c in text) append(LATIN[c] ?: c) }

        private val LATIN: Map<Char, String> = buildMap {
            "абвгґдезиіїйклмнопрстуфыэё".zip("abvhgdezyiiiklmnoprstufyee").forEach { (from, to) -> put(from, to.toString()) }
            putAll(mapOf('щ' to "shch", 'ж' to "zh", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'є' to "ie", 'ю' to "iu", 'я' to "ia"))
            "ьъ$APOSTROPHES".forEach { put(it, "") }
        }
    }
}

data class DistrictHit(val district: District, val upcoming: Int)
