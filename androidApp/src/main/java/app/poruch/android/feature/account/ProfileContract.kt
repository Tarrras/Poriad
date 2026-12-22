package app.poruch.android.feature.account

import app.poruch.domain.DigestBell
import app.poruch.domain.EventCategory
import app.poruch.domain.AccountRules
import app.poruch.domain.AppError
import app.poruch.domain.Attendee
import app.poruch.domain.Follow
import app.poruch.domain.Profile
import app.poruch.domain.Stub
import app.poruch.shared.ProfileScreenState

data class ProfileState(
    val signedIn: Boolean = false,
    val profile: Profile? = null,
    val editing: Boolean = false,
    val editError: AppError? = null,
    val interests: List<EventCategory> = emptyList(),
    val needsAge: Boolean = false,
    val adult: Boolean = false,
    val blocked: List<Attendee> = emptyList(),
    val mutating: Boolean = false,
    val passwordRecovery: Boolean = false,
    val newPassword: String = "",
    val reminders: Boolean = false,
    val remindersDenied: Boolean = false,
    val remindersExact: Boolean = true,
    val digest: Boolean = true,
    val bells: List<DigestBell> = emptyList(),
    val digestDenied: Boolean = false,
    val analytics: Boolean = true,
    val deleting: Boolean = false,
    val passwordless: Boolean = false,
    val providers: Set<String> = emptySet(),
    val deletePassword: String = "",
    val viaCode: Boolean = false,
    val deleteCodeSent: Boolean = false,
    val deleteCode: String = "",
    val deleteError: AppError? = null,
    val changingPassword: Boolean = false,
    val currentPassword: String = "",
    val changeError: AppError? = null,
    val newPasswordConfirm: String = "",
    val newPasswordRevealed: Boolean = false,
    val version: String = "",
    val build: String = "",
    /** Гра пропуску з ядра (ProfilePresenter). */
    val pass: ProfileScreenState = ProfileScreenState.Empty,
    val interestsOpen: Boolean = false,
    val signingOut: Boolean = false,
    val blockedOpen: Boolean = false,
    val follows: List<Follow> = emptyList(),
    val newFollows: Int = 0,
    val zones: Int = 0
) {
    val canSavePassword get() = !mutating && AccountRules.isPassword(newPassword)
    val passwordsMismatch get() = newPasswordConfirm.isNotEmpty() && newPasswordConfirm != newPassword
    val canSetNewPassword get() = canSavePassword && newPasswordConfirm == newPassword
    val canChangePassword get() = canSavePassword && currentPassword.isNotEmpty()
    val canDelete get() = when {
        viaCode -> deleteCodeSent && deleteCode.length in AuthState.CODE_LENGTH
        else -> passwordless || AccountRules.isPassword(deletePassword)
    }
}

sealed interface ProfileIntent {
    data object SignIn : ProfileIntent
    data class ShowEdit(val show: Boolean) : ProfileIntent
    class SaveProfile(val name: String, val bio: String, val photo: ByteArray?, val photoType: String?, val removePhoto: Boolean, val instagram: String) : ProfileIntent
    data class ShowSignOut(val show: Boolean) : ProfileIntent
    data object SignOut : ProfileIntent
    data object OpenSettings : ProfileIntent
    data class OpenStub(val stub: Stub) : ProfileIntent
    data class OpenEvent(val id: String) : ProfileIntent
    data object OpenOrganizing : ProfileIntent
    data class ShowInterests(val show: Boolean) : ProfileIntent
    data class ShowBlocked(val show: Boolean) : ProfileIntent
    data class ToggleInterest(val category: EventCategory) : ProfileIntent
    data object TuneRecommendations : ProfileIntent
    data object CreateEvent : ProfileIntent
    data class SetAdult(val value: Boolean) : ProfileIntent
    data object ConfirmAdult : ProfileIntent
    data class Unblock(val userId: String) : ProfileIntent
    data class SetNewPassword(val value: String) : ProfileIntent
    data object SavePassword : ProfileIntent
    data class SetNewPasswordConfirm(val value: String) : ProfileIntent
    data object ToggleNewPasswordReveal : ProfileIntent
    data class SetReminders(val enabled: Boolean) : ProfileIntent
    data class SetAnalytics(val enabled: Boolean) : ProfileIntent
    data class SetDigest(val enabled: Boolean) : ProfileIntent
    data object OpenFollows : ProfileIntent
    data object OpenPlaces : ProfileIntent
    data class NotificationPermissionAnswered(val granted: Boolean) : ProfileIntent
    data object OpenNotificationSettings : ProfileIntent
    data object OpenAlarmSettings : ProfileIntent
    data object Resumed : ProfileIntent
    data object OpenPrivacy : ProfileIntent
    data object OpenTerms : ProfileIntent
    data object ContactSupport : ProfileIntent
    data object ShareApp : ProfileIntent
    data object RateApp : ProfileIntent
    data class ShowDeleteAccount(val show: Boolean) : ProfileIntent
    data class SetDeletePassword(val value: String) : ProfileIntent
    data object SendDeletionCode : ProfileIntent
    data class SetDeleteCode(val value: String) : ProfileIntent
    data object ConfirmDeleteAccount : ProfileIntent
    data class ShowChangePassword(val show: Boolean) : ProfileIntent
    data class SetCurrentPassword(val value: String) : ProfileIntent
    data object ConfirmChangePassword : ProfileIntent
}

sealed interface ProfileEffect {
    data object SignIn : ProfileEffect
    data object OpenSettings : ProfileEffect
    data class OpenDetail(val id: String) : ProfileEffect
    data class OpenTicket(val id: String) : ProfileEffect
    data object OpenOrganizing : ProfileEffect
    data object AskNotificationPermission : ProfileEffect
    data object OpenNotificationSettings : ProfileEffect
    data object OpenAlarmSettings : ProfileEffect
    data object OpenFollows : ProfileEffect
    data object OpenPlaces : ProfileEffect
    data object CreateEvent : ProfileEffect
    data class OpenLink(val url: String) : ProfileEffect
    data class WriteEmail(val address: String) : ProfileEffect
    data object ShareApp : ProfileEffect
    data object OpenStorePage : ProfileEffect
}
