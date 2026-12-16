package app.poruch.shared

import app.poruch.account.AccountActions
import app.poruch.domain.*
import kotlinx.coroutines.CancellationException

internal class SessionUseCases(
    private val auth: AuthRepository,
    private val account: AccountActions,
    private val store: AppStore,
    private val identity: IdentitySync,
    private val push: PushSync,
    private val safety: SafetyRepository?,
    private val profiles: ProfileRepository?
) {
    fun signIn(email: String, password: String) = store.mutate {
        PoruchLog.i("auth") { "sign in requested" }
        account.signIn(email, password)
        PoruchAnalytics.track("login", "method" to "email")
        // Одразу, не чекаючи слухача сесії: тоді він побачить той самий акаунт і нічого не повторить.
        identity.synchronize(auth.session.value?.userId)
        store.tell(AppMessage.SIGNED_IN)
    }

    fun idTokenNonce() = auth.idTokenNonce()

    fun signInWithIdToken(provider: IdProvider, idToken: String, name: String?) = store.mutate {
        PoruchLog.i("auth") { "sign in with ${provider.key} requested" }
        auth.signInWithIdToken(provider, idToken)
        PoruchAnalytics.track("login", "method" to provider.key)
        identity.synchronize(auth.session.value?.userId)
        // Apple дає ім'я лише при першому вході й не в токені. Лише замість імені за замовчуванням: Apple з тією ж поштою
        // GoTrue прив'язує до наявного акаунта, і обране людиною ім'я не має мінятися.
        val uid = auth.session.value?.userId
        name?.trim()?.takeIf(AccountRules::isName)?.let { name ->
            try {
                if (uid != null && profiles?.profile(uid)?.name == ProfileRules.DEFAULT_NAME) profiles.rename(name)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                PoruchLog.w("auth") { "provider name not saved: ${e.asAppError()}" }
            }
        }
        askAgeIfMissing()
        askNameIfMissing()
        store.tell(AppMessage.SIGNED_IN)
    }

    var confirmAdult: (suspend () -> Unit)? = null

    private suspend fun askAgeIfMissing() {
        val ageDeclared = optional { safety?.account()?.ageDeclared } ?: true
        if (!ageDeclared) {
            try {
                confirmAdult?.let { return it() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PoruchLog.w("auth") { "age from consent not saved: ${e.asAppError()}" }
            }
        }
        store.update { it.copy(session = it.session.copy(askBirthDate = !ageDeclared)) }
    }

    /** Код і Apple без імені лишають «Учасник»: платформа питає «Як вас підписувати?» після віку. */
    private suspend fun askNameIfMissing() {
        val uid = auth.session.value?.userId ?: return
        val unnamed = optional { profiles?.profile(uid)?.name } == ProfileRules.DEFAULT_NAME
        store.update { it.copy(session = it.session.copy(askName = unnamed)) }
    }

    fun sendSignInCode(email: String) = store.mutate {
        PoruchLog.i("auth") { "sign-in code requested" }
        account.sendCode(email)
        store.update { it.copy(session = it.session.copy(awaitingCode = email.trim())) }
    }

    fun verifySignInCode(email: String, code: String) = store.mutate {
        PoruchLog.i("auth") { "sign-in code entered" }
        account.verifyCode(email, code)
        PoruchAnalytics.track("login", "method" to "code")
        identity.synchronize(auth.session.value?.userId)
        askAgeIfMissing()
        askNameIfMissing()
        store.tell(AppMessage.SIGNED_IN)
    }

    fun dismissConfirmationStep() = store.update {
        it.copy(session = it.session.copy(awaitingCode = null, askBirthDate = false, askName = false))
    }

    fun signOut() = store.mutate {
        PoruchLog.i("auth") { "sign out" }
        push.unregister(auth.session.value)
        try {
            auth.signOut()
        } catch (e: AppFailure) {
            // Сесію сервер уже не впізнав, а локально вихід відбувся: банер збрехав би.
            if (e.error != AppError.SessionRequired) throw e
        } finally {
            identity.synchronize(null)
        }
    }

    /**
     * Пароль перевіряється тут і ще раз на сервері: чужий токен без пароля акаунт не видалить. Мережевий збій лишає
     * людину в акаунті, і видалення можна повторити.
     */
    fun deleteAccount(password: String?, appleAuthorizationCode: String?) = store.mutate {
        PoruchLog.i("auth") { "account deletion requested" }
        val passwordless = store.value.session.passwordless
        if (!passwordless) {
            if (password == null || !AccountRules.isPassword(password)) fail(AppError.InvalidCredentials)
            auth.verifyPassword(password)
        }
        delete(password.takeUnless { passwordless }, appleAuthorizationCode)
    }

    /** Пошта — з профілю, тож код підтвердить саме цей акаунт. */
    fun sendDeletionCode() = store.mutate {
        PoruchLog.i("auth") { "deletion code requested" }
        account.sendCode(accountEmail())
    }

    fun deleteAccountWithCode(code: String) = store.mutate {
        PoruchLog.i("auth") { "account deletion with a code requested" }
        val uid = auth.session.value?.userId ?: fail(AppError.SessionRequired)
        account.verifyCode(accountEmail(), code)
        // Інший акаунт тут означав би, що профіль показував чужу пошту.
        if (auth.session.value?.userId != uid) fail(AppError.Rejected)
        delete(null, null)
    }

    private suspend fun accountEmail(): String {
        val uid = auth.session.value?.userId ?: fail(AppError.SessionRequired)
        return (store.value.library.profile ?: profiles?.profile(uid))?.email?.takeIf { it.isNotBlank() } ?: fail(AppError.ServiceUnavailable)
    }

    private suspend fun delete(password: String?, appleAuthorizationCode: String?) {
        push.unregister(auth.session.value)
        try {
            auth.deleteAccount(password, appleAuthorizationCode)
        } catch (e: Exception) {
            // 401 — сесії вже нема, акаунт вийшов разом з нею. Інакше повертаємо пуші, які щойно зняли.
            if (e.asAppError() == AppError.SessionRequired) identity.synchronize(null) else push.register()
            throw e
        }
        identity.synchronize(null)
        store.tell(AppMessage.ACCOUNT_DELETED)
    }

    fun requestPasswordReset(email: String) = store.mutate {
        if (!AccountRules.isEmail(email)) fail(AppError.InvalidEmail)
        auth.requestPasswordReset(email)
        store.tell(AppMessage.RECOVERY_SENT)
    }

    fun updatePassword(password: String) = store.mutate {
        if (!AccountRules.isPassword(password)) fail(AppError.WeakPassword)
        auth.updatePassword(password)
        store.update { it.copy(session = it.session.copy(passwordRecovery = false), notice = AppNotice.Told(AppMessage.PASSWORD_CHANGED)) }
    }

    fun changePassword(current: String, password: String) = store.mutate {
        if (!AccountRules.isPassword(password)) fail(AppError.WeakPassword)
        auth.verifyPassword(current)
        auth.updatePassword(password, current)
        store.tell(AppMessage.PASSWORD_CHANGED)
    }

    fun handleAuthCallback(url: String) = store.mutate(queued = true) {
        PoruchLog.i("auth") { "handling auth callback" }
        val recovery = auth.handleCallback(url)
        identity.synchronize(auth.session.value?.userId)
        store.update {
            it.copy(
                session = it.session.copy(passwordRecovery = recovery),
                notice = AppNotice.Told(if (recovery) AppMessage.SET_NEW_PASSWORD else AppMessage.EMAIL_CONFIRMED)
            )
        }
    }
}
