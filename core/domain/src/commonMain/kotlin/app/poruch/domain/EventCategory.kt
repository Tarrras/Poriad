package app.poruch.domain

/** [key] — `events.category`, словник тримає CHECK на сервері. `when` без `else` змушує нову категорію отримати колір, іконку й теги. */
enum class EventCategory(val key: String) {
    MUSIC("music"), SPORT("sport"), ART("art"), FOOD("food"), GAMES("games"), OUTDOORS("outdoors"),
    SOCIAL("social"), COMEDY("comedy"), KIDS("kids"),
    TOURS("tours"), CONFERENCE("conference"),
    CINEMA("cinema"),

    /** Категорія новішого сервера: показуємо загальним виглядом, у вибір і на сервер не йде. */
    UNKNOWN("");

    companion object {
        val selectable: List<EventCategory> = entries - UNKNOWN

        fun fromKey(key: String?): EventCategory = selectable.firstOrNull { it.key == key } ?: UNKNOWN
    }
}
