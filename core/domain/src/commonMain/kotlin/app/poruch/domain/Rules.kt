package app.poruch.domain

import kotlinx.datetime.LocalDate
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Сервер перевіряє ті самі ліміти: міграція рухає число — рухається й константа. */
object EventRules {
    val titleLength = 3..120
    val descriptionLength = 10..5000
    val capacity = 1..10_000
    val price = 1..100_000

    fun formatPrice(price: Int): String = price.toString().reversed().chunked(3).joinToString("\u00A0").reversed()
}

object SafetyRules {
    /** Сервер тримає той самий мінімум. */
    const val MIN_SIGNUP_AGE = 18
    const val MAX_AGE_LIMIT = 120
    const val MAX_PLAUSIBLE_AGE = 120

    fun isAgeLimit(minAge: Int, maxAge: Int?) =
        minAge >= MIN_SIGNUP_AGE && minAge <= 100 && (maxAge == null || (maxAge in minAge..MAX_AGE_LIMIT))

    /** Повних років на [today]. Та сама арифметика, що `age()` у базі. */
    fun ageOn(birthDate: LocalDate, today: LocalDate): Int {
        val years = today.year - birthDate.year
        val hadBirthday = today.monthNumber > birthDate.monthNumber ||
            (today.monthNumber == birthDate.monthNumber && today.dayOfMonth >= birthDate.dayOfMonth)
        return if (hadBirthday) years else years - 1
    }

    fun isSignupAge(birthDate: LocalDate, today: LocalDate) =
        ageOn(birthDate, today).let { it >= MIN_SIGNUP_AGE && it <= MAX_PLAUSIBLE_AGE }
}

/** Перевіряємо лише форму; CHECK на сервері тримає те саме. */
object ContactRules {
    const val MAX_URL_LENGTH = 500
    private const val SCHEME = "https://"

    fun isContactUrl(value: String?): Boolean {
        val url = normalize(value) ?: return true
        return url.startsWith(SCHEME) && url.length > SCHEME.length && url.length <= MAX_URL_LENGTH &&
            url.none { it.isWhitespace() }
    }

    fun normalize(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }

    /** Без userinfo й порту: `https://t.me@evil.example` має показати `evil.example`, а не `t.me`. */
    fun host(url: String): String {
        val authority = url.removePrefix(SCHEME).substringBefore('/').substringBefore('?').substringBefore('#')
        return authority.substringAfterLast('@').substringBefore(':').ifEmpty { url }
    }
}

enum class ReportReason(val key: String) {
    MINORS("minors"), SAFETY("safety"), HARASSMENT("harassment"), SCAM("scam"), SPAM("spam"), OTHER("other")
}

/** Узгоджено з Supabase Auth. */
object AccountRules {
    val nameLength = 2..60
    const val MIN_PASSWORD = 8
    /**
     * Скільки клітинок коду малювати й на якій цифрі надсилати самим. Це налаштування Supabase Auth «Email OTP Length»:
     * dev — 8 (перевірено 16.12). Змінили в дашборді — змініть і тут, інакше автовідправка завжди дає «код не підійшов».
     */
    const val CODE_DIGITS = 8
    private val email = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
    private val code = Regex("^\\d{6,10}$")

    fun isEmail(value: String) = email.matches(value.trim())
    fun isPassword(value: String) = value.length >= MIN_PASSWORD
    fun isName(value: String) = value.trim().length in nameLength
    /** Код входу з листа: цифри, довжину задає Supabase Auth (6 за замовчуванням, до 10). */
    fun isCode(value: String) = code.matches(value.trim())
}

/** Політика бакета Storage перевіряє те саме. */
object ImageRules {
    const val MAX_BYTES = 5 * 1024 * 1024
    val extensions = mapOf("image/jpeg" to "jpg", "image/png" to "png", "image/webp" to "webp")
}

object DiscoveryRules {
    const val INDEX_CAP = 5000

    const val FIRST_CARDS = 24

    const val HOME_ROOM_CARDS = 12

    const val HOME_CARDS_WAIT_MS = 2_000L

    const val HOME_FIRST_LOAD_PATIENCE_MS = 5_000L

    /** Скільки чекаємо сервер, перш ніж показати збережену афішу; свіжа замінить її, щойно прийде. */
    const val CACHE_PATIENCE_MS = 2_000L

    const val CARD_BATCH = 100

    const val CACHE_ENTRIES = 12

    const val CACHE_TTL_HOURS = 24

    /** Знаків після коми в ключі кеша (3 ≈ 110 м): сирі Double робили кожен рух мапи унікальним ключем. */
    const val CACHE_KEY_PRECISION = 3

    const val SEARCH_TEXT_LIMIT = 120
    /** Сервер приймає 1–50. */
    const val PLACES_LIMIT = 20
    const val MIN_ARTIST_QUERY = 2
    const val ARTISTS_LIMIT = 5
    /** Стеля сервера. */
    const val ARTIST_EVENTS_LIMIT = 100
    const val CARD_ARTISTS = 3
    /** Стеля сервера за замовчуванням. */
    const val PLACE_EVENTS_LIMIT = 100
    const val SEARCH_DEBOUNCE_MS = 300L
    const val RESUME_FRESH_MS = 30_000L
    const val CITY_DEBOUNCE_MS = 400L
    const val MIN_CITY_QUERY = 2
}

data class HomeLocation(
    val city: String,
    val latitude: Double,
    val longitude: Double,
    /** Пів висоти й пів ширини першого вікна мапи, градуси. */
    val spanLatitude: Double = 0.15,
    val spanLongitude: Double = 0.25
) {
    val south get() = latitude - spanLatitude
    val north get() = latitude + spanLatitude
    val west get() = longitude - spanLongitude
    val east get() = longitude + spanLongitude

    fun contains(lat: Double, lon: Double) = lat in south..north && lon in west..east

    internal fun kmTo(lat: Double, lon: Double): Double {
        val dLat = (lat - latitude) * PI / 180
        val dLon = (lon - longitude) * PI / 180
        val a = sin(dLat / 2).pow(2) + cos(latitude * PI / 180) * cos(lat * PI / 180) * sin(dLon / 2).pow(2)
        return 2 * 6371 * asin(sqrt(a))
    }

    companion object {
        val Kyiv = HomeLocation("Київ", 50.4501, 30.5234)

        /** Той самий список і радіус — у базі, `private.covered_city` (20261209120000_event_city): нове місто — в обидва. */
        val covered = listOf(
            Kyiv,
            HomeLocation("Харків", 49.9935, 36.2304),
            HomeLocation("Одеса", 46.4825, 30.7233),
            HomeLocation("Дніпро", 48.4647, 35.0462),
            HomeLocation("Львів", 49.8397, 24.0297)
        )

        /**
         * Системний геокодер називає громаду, а не місто («Лиманка» замість Одеси), а події шукаються по місту.
         * ponytail: коло від центру, не межі міста; впритул до міста передмістя теж стане містом.
         */
        fun around(latitude: Double, longitude: Double): HomeLocation? =
            covered.map { it to it.kmTo(latitude, longitude) }.filter { it.second <= CITY_RADIUS_KM }.minByOrNull { it.second }?.first

        internal const val CITY_RADIUS_KM = 25.0

        /** «Нова дата в Одесі»: місто з [covered] з прийменником після голосного; інше місто — null, тоді текст без міста. */
        fun where(city: String): String? = WHERE[city]

        private val WHERE = mapOf("Київ" to "в Києві", "Харків" to "в Харкові", "Одеса" to "в Одесі", "Дніпро" to "в Дніпрі", "Львів" to "у Львові")

        /**
         * Інше місто з [covered], назване в пошуку («у харкові», «харк»).
         * ponytail: грубий збіг за основою, «Києві» не впізнає; потрібні всі відмінки — нехай геопошук.
         */
        fun mentioned(query: String, current: String): HomeLocation? {
            val words = query.lowercase().split(Regex("[^\\p{L}'’]+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return null
            return covered.firstOrNull { place ->
                val city = place.city.lowercase()
                val stem = city.take(maxOf(3, city.length - 2))
                place.city != current && words.any { it.startsWith(stem) || (it.length >= 3 && city.startsWith(it)) }
            }
        }
    }
}
