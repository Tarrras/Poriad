package app.poruch.domain

data class Profile(
    val userId: String,
    val name: String,
    val avatarUrl: String?,
    val bio: String?,
    val memberSince: String?,
    val organized: Int,
    val attended: Int,
    val email: String? = null,
    val instagram: String? = null
) {
    val asAttendee get() = Attendee(userId, name, avatarUrl)
}

/** Сервер перевіряє ті самі межі (CHECK на bio, стоп-словник у тригері). */
object ProfileRules {
    const val BIO_MAX = 300
    /** Імʼя, яке тригер `handle_new_user` дає акаунту без імені (Apple не кладе його в токен). */
    const val DEFAULT_NAME = "Учасник"

    const val AVATAR_SIDE = 512

    /** CHECK не пускає порожнє «Про себе». */
    fun normalizeBio(value: String?): String? = value?.trim()?.take(BIO_MAX)?.ifEmpty { null }
}

interface ProfileRepository {
    suspend fun profile(userId: String): Profile?
    suspend fun update(name: String, bio: String?)
    suspend fun rename(name: String)

    suspend fun setAvatar(bytes: ByteArray, contentType: String): String
    suspend fun removeAvatar()

    suspend fun setInstagram(handle: String) {}

    suspend fun deleteImage(url: String)
}

/** Обличчя людини без фото: фарба й ініціали. Те саме в залі, запиті, питанні й чаті — і на обох платформах. */
object Faces {
    val PAINTS = listOf(
        EventCategory.MUSIC, EventCategory.SPORT, EventCategory.COMEDY, EventCategory.ART, EventCategory.FOOD,
        EventCategory.CINEMA, EventCategory.OUTDOORS
    )

    /** Від id, а не від імені: двоє «Олегів» різні. Сума кодів, бо `hashCode` рядка в Swift інший. */
    fun paint(id: String): EventCategory = PAINTS[id.sumOf { it.code } % PAINTS.size]

    /** «Христина Соловій» → «ХС», «Kalush» → «KA»; слова без літери на початку («+1», «—») пропускаємо. */
    fun initials(name: String): String {
        val words = name.split(' ', '-', '\t', '\n').filter { it.firstOrNull()?.isLetter() == true }
        val first = words.firstOrNull() ?: return ""
        return (if (words.size > 1) "${first.first()}${words.last().first()}" else first.take(2)).uppercase()
    }
}
