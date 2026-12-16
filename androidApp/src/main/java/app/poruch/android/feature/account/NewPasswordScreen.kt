package app.poruch.android.feature.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.ui.*
import kotlinx.coroutines.delay

/** Новий пароль після листа відновлення; [saved] — збережено, і на місці полів друкується квиток «Готово». */
@Composable
fun NewPasswordScreen(state: ProfileState, onIntent: (ProfileIntent) -> Unit, saved: Boolean = false, onContinue: () -> Unit = {}) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    var stamped by remember { mutableStateOf(false) }
    LaunchedEffect(saved) { if (saved) { if (!reduced) delay(600); stamped = true } }
    Box(Modifier.fillMaxSize().background(colors.canvas)) {
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 40.dp)) {
            if (saved) {
                AuthTicket(
                    stringResource(R.string.apply), stringResource(R.string.msg_signed_in), stringResource(R.string.auth_done_body),
                    Modifier.statusBarsPadding().padding(top = Spacing.md + 60.dp), stamp = stamped
                ) { StubGlyph(PoruchIcons.check, stringResource(R.string.account_title)) }
                PrimaryButton(
                    stringResource(R.string.next), onContinue,
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 22.dp), tone = colors.ink
                )
                return@Column
            }
            AuthHeader(
                stringResource(R.string.new_password), stringResource(R.string.new_password_subtitle),
                Modifier.statusBarsPadding().padding(top = Spacing.md + 62.dp)
            )
            val transformation = if (state.newPasswordRevealed) VisualTransformation.None else PasswordVisualTransformation()
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                LabelledField(
                    stringResource(R.string.password_label), state.newPassword,
                    { onIntent(ProfileIntent.SetNewPassword(it)) },
                    focusRequester = field,
                    hint = stringResource(R.string.password_hint),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = transformation,
                    trailing = { PasswordRevealIcon(state.newPasswordRevealed) { onIntent(ProfileIntent.ToggleNewPasswordReveal) } }
                )
                LabelledField(
                    stringResource(R.string.password_confirm_label), state.newPasswordConfirm,
                    { onIntent(ProfileIntent.SetNewPasswordConfirm(it)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = transformation
                )
                if (state.passwordsMismatch) Text(
                    stringResource(R.string.err_passwords_mismatch),
                    style = MaterialTheme.typography.bodySmall, color = colors.danger
                )
                PrimaryButton(
                    stringResource(R.string.save_password), { onIntent(ProfileIntent.SavePassword) },
                    Modifier.fillMaxWidth().padding(top = 2.dp), enabled = state.canSetNewPassword, loading = state.mutating, tone = colors.ink
                )
            }
        }
        StatusBarBand()
    }
}
