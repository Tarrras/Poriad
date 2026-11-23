package app.poruch.android.feature.account

import app.poruch.android.navigation.AuthReason
import app.poruch.domain.AccountRules

data class AuthState(
    val reason: AuthReason = AuthReason.GENERAL,
    val email: String = "",
    val password: String = "",
    val passwordRevealed: Boolean = false,
    val mutating: Boolean = false,
    val finished: Boolean = false,
    val googleAvailable: Boolean = false,
    val askAdult: Boolean = false,
    val adult: Boolean = false,
    val resetting: Boolean = false,
    val passwordMode: Boolean = false,
    val awaitingCode: String? = null,
    val code: String = "",
    val resendIn: Int = 0
) {
    val emailValid get() = AccountRules.isEmail(email)
    // Без `mutating`: під час запиту кнопка кольорова зі спінером, а не сіра.
    val canSubmit get() = emailValid && AccountRules.isPassword(password)
    // Довжину коду задає проєкт Supabase (6 за замовчуванням), тож не прибиваємо її.
    val canVerify get() = code.length in CODE_LENGTH && code.all(Char::isDigit)

    companion object {
        val CODE_LENGTH = 6..10
    }
}

sealed interface AuthIntent {
    data class SetEmail(val value: String) : AuthIntent
    data class SetPassword(val value: String) : AuthIntent
    data class SetAdult(val value: Boolean) : AuthIntent
    data object TogglePasswordReveal : AuthIntent
    data object Submit : AuthIntent
    data object SignInWithGoogle : AuthIntent
    data class GoogleToken(val idToken: String) : AuthIntent
    data object ConfirmAdult : AuthIntent
    data class ShowPassword(val show: Boolean) : AuthIntent
    data class SetCode(val value: String) : AuthIntent
    data object SendCode : AuthIntent
    data object VerifyCode : AuthIntent
    data object OtherEmail : AuthIntent
    data class ShowReset(val show: Boolean) : AuthIntent
    data object ResetPassword : AuthIntent
    data object OpenTerms : AuthIntent
    data object OpenPrivacy : AuthIntent
    data object Back : AuthIntent
}

sealed interface AuthEffect {
    data object Close : AuthEffect
    data object SignedIn : AuthEffect
    /** [nonce] — SHA-256 для токена, сирий чекає в спільному шарі. */
    data class RequestGoogleToken(val nonce: String) : AuthEffect
    data class OpenLink(val url: String) : AuthEffect
}
