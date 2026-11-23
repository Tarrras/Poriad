package app.poruch.account
import app.poruch.domain.*
class AccountActions(private val repository: AuthRepository) {
    suspend fun signIn(email: String, password: String) { validate(email,password); repository.signIn(email,password) }
    suspend fun sendCode(email: String) {
        if (!AccountRules.isEmail(email)) fail(AppError.InvalidEmail)
        repository.sendCode(email)
    }
    suspend fun verifyCode(email: String, code: String) {
        if (!AccountRules.isEmail(email)) fail(AppError.InvalidEmail)
        if (!AccountRules.isCode(code)) fail(AppError.InvalidCode)
        repository.verifyCode(email,code)
    }
    private fun validate(email: String, password: String) {
        if (!AccountRules.isEmail(email)) fail(AppError.InvalidEmail)
        if (!AccountRules.isPassword(password)) fail(AppError.WeakPassword)
    }
}
