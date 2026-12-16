package app.poruch.android.feature.account

import androidx.lifecycle.viewModelScope
import app.poruch.android.navigation.AuthReason
import app.poruch.android.mvi.MviViewModel
import app.poruch.android.platform.googleSignInAvailable
import app.poruch.domain.AppError
import app.poruch.domain.IdProvider
import app.poruch.domain.AccountRules
import app.poruch.domain.LegalLinks
import app.poruch.shared.AppMessage
import app.poruch.shared.AppNotice
import app.poruch.shared.PoruchApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class AuthViewModel(private val app: PoruchApp, reason: AuthReason = AuthReason.GENERAL) :
    MviViewModel<AuthState, AuthIntent, AuthEffect>(
        AuthState(reason = reason, googleAvailable = googleSignInAvailable)
    ) {
    // Покинутий крок «код з листа» ховаємо тут, а не `dismissConfirmationStep()`: той скасовує
    // й відкладену публікацію гостя, а людина ще входить.
    private var dismissedCode: String? = null
    private var countdown: Job? = null

    init {
        reason.wall?.let(app::authWall)
        observe(app) { shared ->
            // Після Google чи коду спільний шар ще питає вік та імʼя (і тримає `publishAfterSignIn`): до того «Готово» не показуємо.
            val session = shared.session
            val done = shared.signedIn && !shared.mutating && !session.askBirthDate && !session.askName && !session.passwordRecovery
            val recoverySent = resetting && shared.notice == AppNotice.Told(AppMessage.RECOVERY_SENT)
            copy(
                mutating = shared.mutating, finished = finished || done, askAdult = session.askBirthDate, askName = session.askName,
                // Вхід скидає сесію (forAccount) ще до кінця `mutating`: адресу тримаємо, щоб квиток коду не зник до штампа.
                awaitingCode = session.awaitingCode?.takeIf { it != dismissedCode }
                    ?: awaitingCode.takeIf { shared.signedIn && shared.mutating },
                resetting = resetting && !recoverySent, sent = sent || recoverySent,
                codeError = codeError || (shared.notice == WRONG_CODE && lastNotice != WRONG_CODE), lastNotice = shared.notice
            )
        }
        // Хибний код уже сказано на квитку: банер згори закрив би «Назад».
        viewModelScope.launch {
            state.map { it.codeError }.distinctUntilChanged().collect { if (it) app.clearNotice() }
        }
    }

    override fun onIntent(intent: AuthIntent) {
        when (intent) {
            is AuthIntent.SetEmail -> reduce { copy(email = intent.value, emailError = false) }
            is AuthIntent.SetPassword -> reduce { copy(password = intent.value) }
            is AuthIntent.SetAdult -> reduce { copy(adult = intent.value) }
            AuthIntent.TogglePasswordReveal -> reduce { copy(passwordRevealed = !passwordRevealed) }
            AuthIntent.Submit -> state.value.let { app.signIn(it.email.trim(), it.password) }
            AuthIntent.SignInWithGoogle -> send(AuthEffect.RequestGoogleToken(app.idTokenNonce()))
            is AuthIntent.GoogleToken -> app.signInWithIdToken(IdProvider.GOOGLE, intent.idToken)
            AuthIntent.ConfirmAdult -> app.confirmAdult()
            is AuthIntent.ShowPassword -> reduce { copy(passwordMode = intent.show, password = "") }
            // Вставлений з листа код буває з пробілами.
            is AuthIntent.SetCode -> {
                val code = intent.value.filter(Char::isDigit).take(AuthState.CODE_LENGTH.last)
                val typed = code.length > state.value.code.length
                reduce { copy(code = code, codeError = false) }
                if (typed && code.length == AccountRules.CODE_DIGITS && !state.value.mutating) onIntent(AuthIntent.VerifyCode)
            }
            AuthIntent.SendCode -> if (!state.value.emailValid) reduce { copy(emailError = true) } else {
                dismissedCode = null
                app.sendSignInCode(state.value.email.trim())
                startCountdown()
            }
            AuthIntent.VerifyCode -> state.value.let { app.verifySignInCode(it.awaitingCode ?: it.email.trim(), it.code) }
            AuthIntent.OtherEmail -> {
                dismissedCode = state.value.awaitingCode
                reduce { copy(awaitingCode = null, code = "") }
            }
            // «Назад до входу» з відновлення веде на перший крок, як у превʼю, а не до пароля.
            is AuthIntent.ShowReset -> reduce {
                if (intent.show) copy(resetting = true, sent = false) else copy(resetting = false, sent = false, passwordMode = false, password = "")
            }
            AuthIntent.ResetPassword -> app.requestPasswordReset(state.value.email.trim())
            is AuthIntent.SetName -> reduce { copy(name = intent.value.take(AccountRules.nameLength.last)) }
            AuthIntent.SaveName -> state.value.let { if (it.canName && !it.mutating) app.nameYourself(it.name.trim()) }
            AuthIntent.Continue -> send(AuthEffect.SignedIn)
            AuthIntent.OpenTerms -> send(AuthEffect.OpenLink(LegalLinks.TERMS))
            AuthIntent.OpenPrivacy -> send(AuthEffect.OpenLink(LegalLinks.PRIVACY))
            AuthIntent.Back -> state.value.let {
                when {
                    it.finished -> send(AuthEffect.SignedIn)
                    it.resetting || it.sent -> onIntent(AuthIntent.ShowReset(false))
                    it.passwordMode && !it.askAdult -> onIntent(AuthIntent.ShowPassword(false))
                    it.awaitingCode != null && !it.askAdult -> onIntent(AuthIntent.OtherEmail)
                    else -> { app.dismissConfirmationStep(); send(AuthEffect.Close) }
                }
            }
        }
    }

    private fun startCountdown() {
        countdown?.cancel()
        countdown = viewModelScope.launch {
            for (left in RESEND_SECONDS downTo 0) {
                reduce { copy(resendIn = left) }
                if (left > 0) delay(1_000)
            }
        }
    }

    private companion object {
        // Supabase шле код не частіше за раз на хвилину.
        const val RESEND_SECONDS = 60
        val WRONG_CODE = AppNotice.Failed(AppError.InvalidCode)
    }
}
