package app.poruch.domain

/** Настрій анонсу «Від людей»: людина, що сама не знає, чого хоче, обирає дієсловом, а не жанром. */
enum class PostMood {
    HANDS, LAUGH, LISTEN, TALK, PLAY, TASTE, PARTY, MOVE, WALK, LEARN, SEE, KIDS;

    companion object {
        fun of(entry: EventIndexEntry) = of(entry.category, entry.title)

        /** Спершу слова назви (ліпка в мистецтві — «зробити руками», лекція — «дізнатись»), потім жанр. Дитяче лишається дитячим. */
        fun of(category: EventCategory, title: String): PostMood {
            if (category == EventCategory.KIDS) return KIDS
            val text = title.lowercase()
            WORDS.firstOrNull { (words, _) -> words.containsMatchIn(text) }?.let { return it.second }
            return when (category) {
                EventCategory.COMEDY -> LAUGH
                EventCategory.MUSIC -> LISTEN
                EventCategory.SOCIAL -> TALK
                EventCategory.GAMES -> PLAY
                EventCategory.FOOD -> TASTE
                EventCategory.SPORT -> MOVE
                EventCategory.OUTDOORS, EventCategory.TOURS -> WALK
                EventCategory.CONFERENCE -> LEARN
                else -> SEE
            }
        }

        // Початок слова, як у QuickEvent.guessCategory: «малюк» — не малювання.
        private fun word(stems: String) = Regex("(^|[^а-яіїєґ'’])($stems)")

        private val WORDS = listOf(
            word("майстер|ліпк|розпис|колаж|керамі|малю(?!к)|скетч|акварел|гончар|вишив|workshop") to HANDS,
            word("вечірк|afterparty|бурлеск|burlesque|дискотек|рейв") to PARTY,
            word("лекці|доповід|семінар") to LEARN,
            word("трансляц|перегляд|ліг[аиі]") to SEE
        )
    }
}

/** Плитка настрою: анонси одного [PostMood], найближчі першими. */
data class PostMoodGroup(val mood: PostMood, val entries: List<EventIndexEntry>)
