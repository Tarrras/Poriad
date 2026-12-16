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
    WELCOME("welcome"), PURPOSE("purpose"), CITY("city"),
    INTERESTS("interests"), TIMES("times"), FOLLOW("follow"),
    KIND("kind"), START_SMALL("start_small"), OFTEN("often"),
    TOOLS("tools"), PUSH("push")
}

/**
 * «Як часто збираєте?» Серія в кабінеті лише щотижнева, тож її пропонуємо тільки [WEEKLY]. Під вибором — [previewDates]
 * дат кожні [previewEveryDays] днів.
 */
enum class Frequency(val key: String, val previewDates: Int, val previewEveryDays: Int) {
    ONCE("once", 1, 7), MONTHLY("monthly", 3, 28), WEEKLY("weekly", 12, 7);

    val offersSeries get() = this == WEEKLY
}

/** Як людина відповіла на «Де шукаємо?»: [KEPT] — «Далі» без вибору, лишилось місто за замовчуванням. */
enum class CityChoice(val key: String) { LOCATED("located"), PICKED("picked"), SEARCHED("searched"), KEPT("kept") }

enum class OrganizerKind(val key: String) { VENUE("venue"), CLUB("club"), ARTIST("artist") }

/** З чого онбординг відкриває створення. [seats] null — місця шаблону. Повторів у чернетці нема: серія лише в кабінеті. */
data class CreateStart(
    val template: MeetupTemplate? = null,
    val seats: Int? = null,
    val addressHidden: Boolean = false,
    val approvalRequired: Boolean = false
) {
    /**
     * Нова чернетка з відповідей поверх відновленої. [DraftStart.template] редактор обирає одразу, як тапом (назва, жанр,
     * тривалість), і лише потім ставить решту. Онбординг лише вмикає приховану адресу й схвалення: не відкриває того, що
     * чернетка вже ховала.
     */
    fun applyTo(capacity: Int, addressHidden: Boolean, approvalRequired: Boolean): DraftStart = DraftStart(
        template, seats ?: template?.seats ?: capacity, addressHidden || this.addressHidden, approvalRequired || this.approvalRequired
    )
}

data class DraftStart(val template: MeetupTemplate?, val capacity: Int, val addressHidden: Boolean, val approvalRequired: Boolean)

/**
 * Відповіді онбордингу як є, без висновків: застосунки лише збирають їх і віддають у `finishOnboarding`. Що з них іде в
 * інтереси, стеження й редактор, вирішують [allInterests] і [start]. Значення за замовчуванням — ті, з яких починаються екрани.
 */
data class OnboardingAnswers(
    val purpose: Purpose? = null,
    val interests: List<EventCategory> = emptyList(),
    val times: List<TimeSlot> = emptyList(),
    val crowd: Crowd = Crowd.ANY,
    val templates: List<MeetupTemplate> = emptyList(),
    val seats: Int = OnboardingFlow.FIRST_DEFAULT_SEATS,
    val addressHidden: Boolean = true,
    val approve: Boolean = false,
    val often: Frequency = Frequency.WEEKLY,
    val organizer: OrganizerKind = OrganizerKind.CLUB,
    /** Обрані на кроці «Стежити». [artistsShown] — скільки артистів показали (для аналітики й чи був вибір узагалі). */
    val artists: List<PopularArtist> = emptyList(),
    val artistsShown: Int = 0,
    val districts: List<District> = emptyList(),
    val city: CityChoice? = null
) {
    val role: Purpose get() = purpose ?: Purpose.FIND

    /** Те, що людина збирає, їй і цікаве: стрічка одразу покаже схоже. */
    val allInterests: List<EventCategory> get() = interests + OnboardingFlow.interestsOf(templates).filter { it !in interests }

    /** З чого відкрити редактор; null — шукач, далі головна. Місця, адреса й схвалення — лише для першої зустрічі. */
    val start: CreateStart? get() {
        if (!role.endsInCreate) return null
        val first = role == Purpose.FIRST_MEETUP
        return CreateStart(templates.firstOrNull(), seats.takeIf { first }, first && addressHidden, first && approve)
    }

    /** Грубий вибір на кроці для аналітики, ніяких текстів. */
    fun detail(step: OnboardingStep): String? = when (step) {
        OnboardingStep.KIND -> templates.takeIf { it.isNotEmpty() }?.joinToString(",") { it.key }
        OnboardingStep.START_SMALL -> seats.toString()
        OnboardingStep.OFTEN -> often.key
        OnboardingStep.TOOLS -> organizer.key
        OnboardingStep.CITY -> city?.key
        else -> null
    }

    companion object {
        /** Те, з чого починаються екрани. Swift не бачить аргументів за замовчуванням, тож бере звідси. */
        val Initial = OnboardingAnswers()

        /**
         * Повторне проходження починається зі збереженого смаку. Кіно знімаємо, поки його плитка схована (прапорець
         * `cinema`): інакше його не прибрати. Повернути разом із плиткою.
         */
        fun from(taste: Taste) = OnboardingAnswers(
            purpose = taste.purpose, interests = taste.interests - EventCategory.CINEMA, times = taste.times, crowd = taste.crowd
        )
    }
}

object OnboardingFlow {
    /** Перша зустріч — одна; хто вже збирає, обирає кілька. */
    fun toggle(templates: List<MeetupTemplate>, template: MeetupTemplate, purpose: Purpose?): List<MeetupTemplate> = when {
        purpose == Purpose.FIRST_MEETUP -> if (templates == listOf(template)) emptyList() else listOf(template)
        template in templates -> templates - template
        else -> templates + template
    }

    /** Перша зустріч мала: 15 місць і один записаний виглядають провалом, 4 і один — початком. */
    val FIRST_SEATS = listOf(3, 4, 6, 8)
    const val FIRST_DEFAULT_SEATS = 4

    /**
     * Кроки дороги. До вибору ролі — дорога шукача, бо вона найчастіша. [canFollow] — є артисти чи райони;
     * [askPush] — сповіщення ще не дозволені. Місто — одразу після ролі: від нього райони й артисти на «Стежити».
     */
    fun steps(purpose: Purpose?, canFollow: Boolean, askPush: Boolean): List<OnboardingStep> = buildList {
        add(OnboardingStep.WELCOME)
        add(OnboardingStep.PURPOSE)
        add(OnboardingStep.CITY)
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

    /** Хто вже відповідав, починає з ролі, а не з вітання. */
    fun firstStep(taste: Taste): OnboardingStep =
        if (taste.purpose != null || !taste.isBlank) OnboardingStep.PURPOSE else OnboardingStep.WELCOME

    /** Райони на кроці «Стежити»: лише з межами, за абеткою. */
    fun districts(all: List<District>): List<District> = all.filter { !it.isLocality }.sortedBy { it.name }
}
