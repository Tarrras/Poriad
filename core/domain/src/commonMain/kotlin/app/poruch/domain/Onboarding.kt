package app.poruch.domain

/** Відповідь на «Що вас сюди привело?». Лишається на пристрої разом з рештою [Taste]. */
enum class Purpose(val key: String) {
    FIND("find"), FIRST_MEETUP("first_meetup"), HOST("host"), ORGANIZE("organize");

    /** Шукач закінчує онбординг на головній, решта — у створенні. */
    val endsInCreate get() = this != FIND

    companion object {
        fun fromKey(key: String?): Purpose? = entries.firstOrNull { it.key == key }
    }
}

enum class OnboardingStep(val key: String) {
    WELCOME("welcome"), PURPOSE("purpose"),
    INTERESTS("interests"), TIMES("times"), FOLLOW("follow"),
    KIND("kind"), START_SMALL("start_small"), OFTEN("often"),
    TOOLS("tools"), PUSH("push")
}

/** «Як часто збираєте?» Серія в кабінеті лише щотижнева, тож її пропонуємо тільки [WEEKLY]. */
enum class Frequency(val key: String) {
    ONCE("once"), MONTHLY("monthly"), WEEKLY("weekly");

    val offersSeries get() = this == WEEKLY
}

enum class OrganizerKind(val key: String) { VENUE("venue"), CLUB("club"), ARTIST("artist") }

/** З чого онбординг відкриває створення. [seats] null — місця шаблону. Повторів у чернетці нема: серія лише в кабінеті. */
data class CreateStart(
    val template: MeetupTemplate? = null,
    val seats: Int? = null,
    val addressHidden: Boolean = false,
    val approvalRequired: Boolean = false
)

object OnboardingFlow {
    /** Перша зустріч мала: 15 місць і один записаний виглядають провалом, 4 і один — початком. */
    val FIRST_SEATS = listOf(3, 4, 6, 8)
    const val FIRST_DEFAULT_SEATS = 4

    /**
     * Кроки дороги. До вибору ролі — дорога шукача, бо вона найчастіша. [canFollow] — є артисти чи райони;
     * [askPush] — сповіщення ще не дозволені.
     */
    fun steps(purpose: Purpose?, canFollow: Boolean, askPush: Boolean): List<OnboardingStep> = buildList {
        add(OnboardingStep.WELCOME)
        add(OnboardingStep.PURPOSE)
        when (purpose ?: Purpose.FIND) {
            Purpose.FIND -> {
                add(OnboardingStep.INTERESTS)
                add(OnboardingStep.TIMES)
                if (canFollow) add(OnboardingStep.FOLLOW)
            }
            Purpose.FIRST_MEETUP -> { add(OnboardingStep.KIND); add(OnboardingStep.START_SMALL) }
            Purpose.HOST -> { add(OnboardingStep.KIND); add(OnboardingStep.OFTEN) }
            Purpose.ORGANIZE -> add(OnboardingStep.TOOLS)
        }
        if (askPush) add(OnboardingStep.PUSH)
    }

    /** Те, що людина збирає, їй і цікаве: стрічка одразу покаже схоже. */
    fun interestsOf(templates: List<MeetupTemplate>): List<EventCategory> = templates.map { it.category }.distinct()
}
