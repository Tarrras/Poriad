package app.poruch.android.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Корені вкладок. Стек тримає рівно один такий запис знизу. */
sealed interface Tab : NavKey

@Serializable data object Home : Tab
/** Не «Map» через `kotlin.collections.Map`. [focusId] наводить мапу на пін події. */
@Serializable data class Explore(val focusId: String = "") : Tab
@Serializable data object Mine : Tab
@Serializable data object Profile : Tab

/** [requests] — деталі одразу прокручуються до запитів на участь. [from] — для `event_view`, коли відкрито не з `selectEvent`. */
@Serializable data class Detail(val eventId: String, val requests: Boolean = false, val from: String? = null) : NavKey
/** Що показувати, тримає [app.poruch.shared.AppState.artist]: хто відкриває, кличе `openArtist` перед переходом. */
@Serializable data class ArtistPage(val artistId: String) : NavKey
/** «Підбірка» дайджесту: [kind] — `DigestPeriod.key`, [from] — для `collection_view` (`push`, `for_you`). */
@Serializable data class CollectionPage(val kind: String, val from: String, val digest: String? = null) : NavKey
/** «Куди завгодно»: [source] — для `trip_list`, [saturday] («2027-01-09») — які вихідні відкрити. */
@Serializable data class TripsPage(val source: String, val saturday: String? = null) : NavKey
/** Поїздка з міста [home] на подію. */
@Serializable data class TripPage(val home: String, val eventId: String, val source: String) : NavKey
/** Без [editingId] — нова подія; [repeatOf] — нова з полями, фото й відео власної події. */
@Serializable data class Editor(val editingId: String? = null, val repeatOf: String? = null) : NavKey
/** З [thread] (хто питає) — розмова «Запитати організатора». */
@Serializable data class Chat(val eventId: String, val thread: String? = null) : NavKey
@Serializable data class Auth(val reason: AuthReason = AuthReason.GENERAL) : NavKey

/** Двійник `AuthReason` на iOS. */
@Serializable enum class AuthReason(
    /** `action` для `auth_wall`; null — не стіна. `create` рахує сам `createEvent`. */
    val wall: String?
) { GENERAL(null), CREATE(null), JOIN("join"), FOLLOW("follow"), COMPANY("companion") }
@Serializable data object Follows : NavKey
@Serializable data object MyPlaces : NavKey
@Serializable data object Settings : NavKey
/** Що показати — у спільному стані, тож без аргументів. */
@Serializable data object Published : NavKey
@Serializable data object NewPassword : NavKey
