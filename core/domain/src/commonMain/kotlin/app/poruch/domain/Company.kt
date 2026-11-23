package app.poruch.domain

import kotlin.time.Instant

data class CompanyTeaser(
    val count: Int,
    val shared: List<EventCategory>,
    val mine: Boolean
) {
    companion object {
        val Empty = CompanyTeaser(0, emptyList(), false)
    }
}

data class CompanyPerson(
    val userId: String,
    val name: String,
    val avatarUrl: String?,
    val bio: String?,
    val instagram: String?,
    val shared: List<EventCategory>,
    val attended: Int,
    val saidYes: Boolean,
    val theySaidYes: Boolean,
    val companionId: String?
) {
    val asAttendee get() = Attendee(userId, name, avatarUrl)
}

data class CompanyMatch(val matched: Boolean, val companionId: String?)

/** Сервер (`set_company_intent`, `set_instagram`) тримає ті самі правила. */
object CompanyRules {
    const val INSTAGRAM_MAX = 30
    private val HANDLE = Regex("^[a-z0-9._]{1,$INSTAGRAM_MAX}$")
    private val PROFILE_LINK = Regex("^(?:https?://)?(?:www\\.)?instagram\\.com/", RegexOption.IGNORE_CASE)

    fun canIntend(event: Event, now: Instant): Boolean = CompanionRules.canOffer(event, now)

    fun normalizeInstagram(raw: String): String =
        raw.trim().replace(PROFILE_LINK, "").substringBefore('?').trimEnd('/').removePrefix("@").lowercase()

    /** Порожнє — «прибрати». */
    fun isValidInstagram(handle: String): Boolean = handle.isEmpty() || HANDLE.matches(handle)
}
