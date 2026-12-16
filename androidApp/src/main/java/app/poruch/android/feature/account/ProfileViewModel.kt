package app.poruch.android.feature.account

import androidx.lifecycle.viewModelScope
import app.poruch.android.BuildConfig
import app.poruch.android.mvi.MviViewModel
import app.poruch.android.platform.NotificationPermission
import app.poruch.domain.LegalLinks
import app.poruch.shared.AppMessage
import app.poruch.shared.AppNotice
import app.poruch.shared.AppState
import app.poruch.shared.PoruchApp
import app.poruch.shared.ProfilePresenter
import kotlinx.coroutines.launch

class ProfileViewModel(private val app: PoruchApp, private val notifications: NotificationPermission) :
    MviViewModel<ProfileState, ProfileIntent, ProfileEffect>(ProfileState(version = BuildConfig.VERSION_NAME, build = BuildConfig.VERSION_CODE.toString())) {
    // Один запит дозволу на два перемикачі: відповідь іде тому, хто питав.
    private var askingDigest = false

    private val presenter = ProfilePresenter(app, viewModelScope)

    init {
        viewModelScope.launch { presenter.state.collect { pass -> reduce { copy(pass = pass) } } }
        observe(app) { shared ->
            copy(
                signedIn = shared.signedIn,
                profile = shared.library.profile,
                signingOut = signingOut && shared.signedIn,
                blockedOpen = blockedOpen && shared.library.blocked.isNotEmpty(),
                editing = editing && shared.signedIn && shared.notice != AppNotice.Told(AppMessage.CHANGES_SAVED),
                editError = (shared.notice as? AppNotice.Failed)?.error?.takeIf { editing && shared.signedIn },
                interests = shared.interests,
                needsAge = shared.needsAgeDeclaration,
                blocked = shared.library.blocked,
                follows = shared.library.follows,
                newFollows = shared.library.newFollowEvents,
                zones = shared.zones.size,
                mutating = shared.mutating,
                passwordRecovery = shared.session.passwordRecovery,
                passwordless = shared.session.passwordless,
                viaCode = shared.session.viaCode,
                providers = shared.session.providers,
                // Пароль не висить у стані після відновлення чи зміни.
                newPassword = if (shared.session.passwordRecovery || changingPassword) newPassword else "",
                newPasswordConfirm = if (shared.session.passwordRecovery) newPasswordConfirm else "",
                changingPassword = changingPassword && shared.signedIn && shared.notice != AppNotice.Told(AppMessage.PASSWORD_CHANGED),
                currentPassword = if (changingPassword && shared.signedIn) currentPassword else "",
                changeError = (shared.notice as? AppNotice.Failed)?.error?.takeIf { changingPassword && shared.signedIn },
                analytics = shared.analyticsEnabled,
                deleting = deleting && shared.signedIn,
                deletePassword = if (shared.signedIn) deletePassword else "",
                deleteCode = if (shared.signedIn) deleteCode else "",
                deleteError = (shared.notice as? AppNotice.Failed)?.error?.takeIf { deleting && shared.signedIn }
            ).permissions(shared)
        }
    }

    // Дозволи міняють у налаштуваннях системи, і стор про це не знає: перечитуємо й на Resumed.
    private fun ProfileState.permissions(shared: AppState) = copy(
        reminders = shared.remindersEnabled && notifications.granted(),
        digest = shared.digestEnabled && notifications.granted(),
        remindersExact = notifications.exactAlarms()
    )

    override fun onIntent(intent: ProfileIntent) {
        when (intent) {
            ProfileIntent.SignIn -> send(ProfileEffect.SignIn)
            is ProfileIntent.ShowEdit -> {
                if (!intent.show) app.clearNotice()
                reduce { copy(editing = intent.show, editError = null) }
            }
            is ProfileIntent.SaveProfile -> app.saveProfile(intent.name, intent.bio, intent.photo, intent.photoType, intent.removePhoto, intent.instagram)
            is ProfileIntent.ShowSignOut -> reduce { copy(signingOut = intent.show) }
            ProfileIntent.SignOut -> { reduce { copy(signingOut = false) }; app.signOut() }
            ProfileIntent.OpenSettings -> send(ProfileEffect.OpenSettings)
            // Квиток без афіші відкривається в гаманці.
            is ProfileIntent.OpenStub -> send(
                intent.stub.eventId?.let { ProfileEffect.OpenDetail(it) } ?: ProfileEffect.OpenTicket(intent.stub.id.removePrefix(TICKET_STUB))
            )
            is ProfileIntent.OpenEvent -> send(ProfileEffect.OpenDetail(intent.id))
            ProfileIntent.OpenOrganizing -> send(ProfileEffect.OpenOrganizing)
            is ProfileIntent.ShowInterests -> reduce { copy(interestsOpen = intent.show) }
            is ProfileIntent.ShowBlocked -> reduce { copy(blockedOpen = intent.show) }
            is ProfileIntent.ToggleInterest -> app.toggleInterest(intent.category)
            ProfileIntent.TuneRecommendations -> app.restartOnboarding()
            ProfileIntent.CreateEvent -> { app.createStarted("profile"); send(ProfileEffect.CreateEvent) }
            is ProfileIntent.SetAdult -> reduce { copy(adult = intent.value) }
            ProfileIntent.ConfirmAdult -> app.confirmAdult()
            is ProfileIntent.Unblock -> app.unblockUser(intent.userId)
            ProfileIntent.OpenFollows -> send(ProfileEffect.OpenFollows)
            ProfileIntent.OpenPlaces -> send(ProfileEffect.OpenPlaces)
            is ProfileIntent.SetNewPassword -> reduce { copy(newPassword = intent.value) }
            ProfileIntent.SavePassword -> app.updatePassword(state.value.newPassword)
            is ProfileIntent.SetNewPasswordConfirm -> reduce { copy(newPasswordConfirm = intent.value) }
            ProfileIntent.ToggleNewPasswordReveal -> reduce { copy(newPasswordRevealed = !newPasswordRevealed) }
            is ProfileIntent.SetReminders ->
                if (intent.enabled && !notifications.granted()) send(ProfileEffect.AskNotificationPermission)
                else app.setRemindersEnabled(intent.enabled)
            is ProfileIntent.SetAnalytics -> app.setAnalyticsEnabled(intent.enabled)
            is ProfileIntent.SetDigest ->
                if (intent.enabled && !notifications.granted()) { askingDigest = true; send(ProfileEffect.AskNotificationPermission) }
                else app.setDigestEnabled(intent.enabled)
            is ProfileIntent.NotificationPermissionAnswered -> if (askingDigest) {
                askingDigest = false
                reduce { copy(digestDenied = !intent.granted) }
                app.setDigestEnabled(intent.granted)
            } else {
                // Прапорець у сторі вже міг бути «так»: тоді стор не змінився б, і перемикач не оновився б.
                reduce { copy(remindersDenied = !intent.granted, reminders = intent.granted) }
                // Відмову не пишемо в стор: дозволить у налаштуваннях — і нагадування підуть.
                if (intent.granted) app.setRemindersEnabled(true)
            }
            ProfileIntent.OpenNotificationSettings -> send(ProfileEffect.OpenNotificationSettings)
            ProfileIntent.OpenAlarmSettings -> send(ProfileEffect.OpenAlarmSettings)
            ProfileIntent.Resumed -> reduce { permissions(app.state.value) }
            ProfileIntent.OpenPrivacy -> send(ProfileEffect.OpenLink(LegalLinks.PRIVACY))
            ProfileIntent.OpenTerms -> send(ProfileEffect.OpenLink(LegalLinks.TERMS))
            ProfileIntent.ContactSupport -> send(ProfileEffect.WriteEmail(LegalLinks.SUPPORT_EMAIL))
            ProfileIntent.ShareApp -> { app.appShared(); send(ProfileEffect.ShareApp) }
            ProfileIntent.RateApp -> { app.rateAppOpened(); send(ProfileEffect.OpenStorePage) }
            is ProfileIntent.ShowDeleteAccount -> {
                if (!intent.show) app.clearNotice()
                reduce { copy(deleting = intent.show, deletePassword = "", deleteCode = "", deleteCodeSent = false, deleteError = null) }
            }
            is ProfileIntent.SetDeletePassword -> reduce { copy(deletePassword = intent.value, deleteError = null) }
            ProfileIntent.SendDeletionCode -> {
                app.sendDeletionCode()
                reduce { copy(deleteCodeSent = true, deleteError = null) }
            }
            is ProfileIntent.SetDeleteCode ->
                reduce { copy(deleteCode = intent.value.filter(Char::isDigit).take(AuthState.CODE_LENGTH.last), deleteError = null) }
            // null: свіжого коду Apple на Android не взяти, тож токени Apple не відкликаються.
            ProfileIntent.ConfirmDeleteAccount -> state.value.let {
                if (it.viaCode) app.deleteAccountWithCode(it.deleteCode)
                else app.deleteAccount(if (it.passwordless) null else it.deletePassword, null)
            }
            is ProfileIntent.ShowChangePassword -> {
                if (!intent.show) app.clearNotice()
                reduce { copy(changingPassword = intent.show, currentPassword = "", newPassword = "", changeError = null) }
            }
            is ProfileIntent.SetCurrentPassword -> reduce { copy(currentPassword = intent.value, changeError = null) }
            ProfileIntent.ConfirmChangePassword -> app.changePassword(state.value.currentPassword, state.value.newPassword)
        }
    }
}

/** Префікс id корінця з гаманця в `PassRules.stubs`. */
private const val TICKET_STUB = "ticket:"
