package app.poruch.domain

import app.poruch.domain.RatingTag.*
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

data class EventRating(
    val score: Int, val comment: String?, val createdAt: String, val mine: Boolean,
    val tags: List<RatingTag> = emptyList()
)

/** [key] — `event_ratings.tags`, словник закритий на сервері. Один ключ — одне значення в усіх категоріях. */
enum class RatingTag(val key: String) {
    ATMOSPHERE("atmosphere"), ORGANIZATION("organization"), PLACE("place"), PEOPLE("people"), ON_TIME(
        "on_time"
    ),

    MUSIC("music"), SOUND("sound"), HUMOR("humor"), HOST("host"), PROGRAM("program"),
    COACH("coach"), WORKOUT("workout"), ROUTE("route"), VIEWS("views"), PACE("pace"),
    GUIDE("guide"), STORIES("stories"), FOOD("food"), DRINKS("drinks"),
    GAME_CHOICE("game_choice"), RULES("rules"), CONVERSATION("conversation"),
    KIDS_LIKED("kids_liked"), SAFETY("safety"), SPEAKERS("speakers"), USEFUL("useful"), NETWORKING("networking");

    companion object {
        fun fromKey(key: String): RatingTag? = entries.firstOrNull { it.key == key }
    }
}

data class TagCount(val tag: RatingTag, val count: Int)

/** Ті самі межі, що в `private.rate_event`. */
object RatingRules {
    const val COMMENT_MAX = 500
    const val REVIEW_PROMPT_MIN = 4
    const val REVIEW_PROMPT_DAYS = 2
    private val WINDOW = 14.days

    fun canRate(event: Event, now: Instant): Boolean {
        if (event.gathering?.joined != true || !event.isPublished) return false
        val end = event.endInstant ?: return false
        return end <= now && now < end + WINDOW
    }

    fun average(ratings: List<EventRating>): Double? =
        if (ratings.isEmpty()) null else kotlin.math.round(ratings.sumOf { it.score } * 10.0 / ratings.size) / 10

    fun tagsFor(category: EventCategory): List<RatingTag> = when (category) {
        EventCategory.MUSIC -> listOf(ATMOSPHERE, MUSIC, SOUND, ORGANIZATION, PLACE, ON_TIME)
        EventCategory.COMEDY -> listOf(HUMOR, HOST, ATMOSPHERE, PLACE, ORGANIZATION, ON_TIME)
        EventCategory.SPORT -> listOf(COACH, WORKOUT, PEOPLE, PLACE, ORGANIZATION, ON_TIME)
        EventCategory.OUTDOORS -> listOf(ROUTE, VIEWS, PACE, PEOPLE, ORGANIZATION, ON_TIME)
        EventCategory.TOURS -> listOf(GUIDE, STORIES, ROUTE, PACE, ORGANIZATION, ON_TIME)
        EventCategory.FOOD -> listOf(FOOD, DRINKS, ATMOSPHERE, PEOPLE, PLACE, ORGANIZATION)
        EventCategory.GAMES -> listOf(GAME_CHOICE, RULES, PEOPLE, ATMOSPHERE, PLACE, ORGANIZATION)
        EventCategory.ART -> listOf(HOST, PROGRAM, ATMOSPHERE, PEOPLE, PLACE, ORGANIZATION)
        EventCategory.SOCIAL -> listOf(PEOPLE, CONVERSATION, ATMOSPHERE, PLACE, ORGANIZATION, ON_TIME)
        EventCategory.KIDS -> listOf(KIDS_LIKED, HOST, SAFETY, PLACE, ORGANIZATION, ON_TIME)
        EventCategory.CONFERENCE -> listOf(SPEAKERS, USEFUL, NETWORKING, PLACE, ORGANIZATION, ON_TIME)
        EventCategory.CINEMA -> listOf(SOUND, PLACE, ATMOSPHERE, PEOPLE, ON_TIME, ORGANIZATION)
        EventCategory.UNKNOWN -> listOf(ATMOSPHERE, ORGANIZATION, PLACE, PEOPLE, ON_TIME)
    }

    fun tagCounts(ratings: List<EventRating>): List<TagCount> =
        ratings.flatMap { it.tags }.groupingBy { it }.eachCount()
            .map { (tag, count) -> TagCount(tag, count) }
            .sortedWith(compareByDescending<TagCount> { it.count }.thenBy { it.tag.ordinal })
}
