package app.poruch.domain

/** Заклад, куди можна прийти без події. Чи картку видно, вирішує сервер (`public.place_card`): тут її не перевіряємо. */
data class PlaceCard(
    val place: Place,
    val genre: EventCategory,
    val kind: String,
    val about: String,
    /** Що там зараз і не є подією: набір у групу, святковий розклад, зачинені дні. */
    val now: String?,
    val price: String?,
    val hours: String?,
    val link: String?,
    val phone: String?,
    /** День останнього доказу, що місце працює: `рррр-мм-дд`. */
    val checkedAt: String
) {
    val id: String get() = place.id

    val isInstagram: Boolean get() = link != null && INSTAGRAM.containsMatchIn(link)

    /** Довгий опис картка згортає: ціна, події й кнопки мають лишитись на першому екрані. */
    val folds: Boolean get() = about.length > PlaceCardRules.ABOUT_OPEN

    /** Згорнутий опис — одним абзацом: порожні рядки забрали б ті кілька, що видно. */
    val aboutBrief: String get() = about.replace("\n\n", " ")

    fun matches(text: String): Boolean = listOfNotNull(place.name, kind, about, now).any { it.contains(text.trim(), ignoreCase = true) }
}

object PlaceCardRules {
    /** Прибраний заклад має зникнути, щойно людина повернеться в застосунок, а не після перезапуску. */
    const val FRESH_MS = 3_600_000L
    /** Стільки чекаємо на картки, відкриваючи заклад з «Ви стежите»: мертва мережа не має тримати мапу. */
    const val WAIT_MS = 2_000L
    const val EVENTS_SHOWN = 8
    /** Довжина опису, яку показуємо цілою. */
    const val ABOUT_OPEN = 260
    /** Рядків довгого опису до «Читати далі». */
    const val ABOUT_LINES = 4
}
