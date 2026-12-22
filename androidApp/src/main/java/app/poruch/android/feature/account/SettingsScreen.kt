package app.poruch.android.feature.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.feature.collection.BellPill
import app.poruch.android.feature.onboarding.InkButton
import app.poruch.android.feature.onboarding.QuietButton
import app.poruch.android.ui.*
import app.poruch.domain.LegalLinks

// Налаштування за шестірнею профілю (превʼю Settings): ті самі перемикачі, вихід тепер питає.

@Composable
fun SettingsScreen(state: ProfileState, onIntent: (ProfileIntent) -> Unit, onBell: () -> Unit, onBack: () -> Unit) {
    val colors = Poruch.colors
    Box(Modifier.fillMaxSize().background(colors.canvas)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(bottom = 48.dp)
        ) {
            Column(Modifier.statusBarsPadding().padding(horizontal = Spacing.page).padding(top = Spacing.md)) {
                ChromeButton(PoruchIcons.chevronLeft, stringResource(R.string.back), onBack)
                Text(
                    stringResource(R.string.settings_title), Modifier.padding(top = 14.dp).semantics { heading() },
                    style = heavy(40f, 40f, -0.8f), color = colors.ink
                )
            }
            Label(R.string.notifications_section)
            Column(Modifier.padding(horizontal = Spacing.page).liveGroup()) {
                Toggle(stringResource(R.string.digest), state.digest, { onIntent(ProfileIntent.SetDigest(it)) }) {
                    if (state.digestDenied) NotificationsDenied(onIntent) else Note(stringResource(R.string.digest_note))
                    if (state.digest) BellPill(state.bells, onBell, Modifier.padding(top = Spacing.sm), colors.surfaceMuted)
                }
                if (state.signedIn) {
                    HairLine()
                    Toggle(stringResource(R.string.reminders), state.reminders, { onIntent(ProfileIntent.SetReminders(it)) }) {
                        if (state.remindersDenied) NotificationsDenied(onIntent) else Note(stringResource(R.string.reminders_note))
                        if (state.reminders && !state.remindersExact) {
                            Note(stringResource(R.string.reminder_exact))
                            GhostButton(stringResource(R.string.reminder_exact_allow), { onIntent(ProfileIntent.OpenAlarmSettings) }, Modifier.offset(x = -Spacing.lg))
                        }
                    }
                }
            }
            Label(R.string.privacy_section)
            Column(Modifier.padding(horizontal = Spacing.page).liveGroup()) {
                Toggle(stringResource(R.string.analytics), state.analytics, { onIntent(ProfileIntent.SetAnalytics(it)) }) {
                    Note(stringResource(R.string.analytics_note))
                }
                if (state.signedIn && !state.passwordless) {
                    HairLine()
                    Link(stringResource(R.string.update_password)) { onIntent(ProfileIntent.ShowChangePassword(true)) }
                }
                if (state.blocked.isNotEmpty()) {
                    HairLine()
                    Link(
                        stringResource(R.string.blocked_section),
                        pluralStringResource(R.plurals.settings_blocked_count, state.blocked.size, state.blocked.size)
                    ) { onIntent(ProfileIntent.ShowBlocked(true)) }
                }
            }
            Label(R.string.about_app)
            Column(Modifier.padding(horizontal = Spacing.page).liveGroup()) {
                Link(stringResource(R.string.share_app), icon = PoruchIcons.share) { onIntent(ProfileIntent.ShareApp) }
                HairLine()
                Link(stringResource(R.string.rate_app), stringResource(R.string.rate_app_subtitle), PoruchIcons.star) { onIntent(ProfileIntent.RateApp) }
                HairLine()
                Link(stringResource(R.string.contact_support), LegalLinks.SUPPORT_EMAIL) { onIntent(ProfileIntent.ContactSupport) }
                HairLine()
                Link(stringResource(R.string.privacy_policy)) { onIntent(ProfileIntent.OpenPrivacy) }
                HairLine()
                Link(stringResource(R.string.terms_of_use)) { onIntent(ProfileIntent.OpenTerms) }
            }
            if (state.signedIn) Column(Modifier.padding(horizontal = Spacing.page).padding(top = 28.dp).liveGroup()) {
                Link(stringResource(R.string.logout), state.profile?.email, chevron = false) { onIntent(ProfileIntent.ShowSignOut(true)) }
                HairLine()
                Link(stringResource(R.string.delete_account), tone = colors.danger, chevron = false) { onIntent(ProfileIntent.ShowDeleteAccount(true)) }
            } else InkButton(
                stringResource(R.string.profile_guest_cta), { onIntent(ProfileIntent.SignIn) },
                Modifier.fillMaxWidth().padding(horizontal = Spacing.page).padding(top = 28.dp)
            )
            Column(
                Modifier.fillMaxWidth().padding(top = 34.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(PoruchIcons.ticket, null, Modifier.size(32.dp), tint = colors.inkTertiary)
                Text(stringResource(R.string.settings_version, state.version, state.build).uppercase(), style = stubWord(14f, colors.inkTertiary))
            }
        }
        StatusBarBand()
    }
    if (state.signingOut) SignOutSheet(onIntent)
    if (state.blockedOpen) BlockedSheet(state, onIntent)
    if (state.deleting) DeleteAccountSheet(state, onIntent)
    if (state.changingPassword) ChangePasswordSheet(state, onIntent)
}

@Composable
private fun Label(text: Int) = Text(
    stringResource(text).uppercase(), Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 10.dp).semantics { heading() },
    style = stubWord(14f, Poruch.colors.inkTertiary).copy(letterSpacing = 1.1.sp)
)

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = Poruch.colors.inkSecondary)

/** Рядок з перемикачем: назва Condensed 19, під нею пояснення. */
@Composable
private fun Toggle(title: String, checked: Boolean, onChange: (Boolean) -> Unit, below: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).padding(end = 12.dp), style = heavy(19f, 21f), color = Poruch.colors.ink)
            PoruchSwitch(checked, onChange)
        }
        Column(Modifier.padding(top = 3.dp, end = 66.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = below)
    }
}

@Composable
private fun Link(
    title: String, sub: String? = null, icon: ImageVector? = PoruchIcons.chevronRight, tone: Color? = null,
    chevron: Boolean = true, onClick: () -> Unit
) {
    val colors = Poruch.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 58.dp).pressable(onClick = onClick).padding(start = 16.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = heavy(19f, 21f), color = tone ?: colors.ink)
            sub?.let { Text(it, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary) }
        }
        if (chevron && icon != null) Icon(
            icon, null, Modifier.size(if (icon == PoruchIcons.chevronRight) 18.dp else 20.dp),
            tint = if (icon == PoruchIcons.chevronRight) colors.inkTertiary else colors.ink
        )
    }
}

@Composable
private fun SheetTitle(title: String, body: String?) {
    val colors = Poruch.colors
    Text(title, style = heavy(28f), color = colors.ink, modifier = Modifier.semantics { heading() })
    body?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = colors.inkSecondary) }
}

@Composable
private fun SignOutSheet(onIntent: (ProfileIntent) -> Unit) {
    PoruchSheet({ onIntent(ProfileIntent.ShowSignOut(false)) }) { sheet ->
        Column(
            Modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.section),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SheetTitle(stringResource(R.string.settings_signout_title), stringResource(R.string.settings_signout_body))
            Spacer(Modifier.height(10.dp))
            InkButton(stringResource(R.string.settings_signout_confirm), { onIntent(ProfileIntent.SignOut) }, Modifier.fillMaxWidth())
            QuietButton(stringResource(R.string.cancel), { sheet.close() })
        }
    }
}

@Composable
private fun BlockedSheet(state: ProfileState, onIntent: (ProfileIntent) -> Unit) {
    val colors = Poruch.colors
    PoruchSheet({ onIntent(ProfileIntent.ShowBlocked(false)) }) {
        Column(Modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.section)) {
            SheetTitle(stringResource(R.string.blocked_section), null)
            state.blocked.forEachIndexed { position, person ->
                if (position > 0) HairLine()
                Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        person.name.ifBlank { stringResource(R.string.chat_member) }, Modifier.weight(1f),
                        style = heavy(19f, 21f), color = colors.ink
                    )
                    GhostButton(stringResource(R.string.unblock), { onIntent(ProfileIntent.Unblock(person.userId)) })
                }
            }
        }
    }
}

@Composable
private fun NotificationsDenied(onIntent: (ProfileIntent) -> Unit) {
    Text(stringResource(R.string.reminder_permission), style = MaterialTheme.typography.bodyMedium, color = Poruch.colors.danger)
    GhostButton(
        stringResource(R.string.open_settings), { onIntent(ProfileIntent.OpenNotificationSettings) },
        Modifier.offset(x = -Spacing.lg)
    )
}

@Composable
private fun ChangePasswordSheet(state: ProfileState, onIntent: (ProfileIntent) -> Unit) {
    val colors = Poruch.colors
    PoruchSheet({ onIntent(ProfileIntent.ShowChangePassword(false)) }) { sheet ->
        Column(
            Modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.section).imePadding(),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            SheetTitle(stringResource(R.string.update_password), null)
            LabelledField(
                stringResource(R.string.current_password_label), state.currentPassword,
                { onIntent(ProfileIntent.SetCurrentPassword(it)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation()
            )
            LabelledField(
                stringResource(R.string.new_password), state.newPassword,
                { onIntent(ProfileIntent.SetNewPassword(it)) },
                hint = stringResource(R.string.password_hint),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation()
            )
            state.changeError?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = colors.danger) }
            PrimaryButton(
                stringResource(R.string.update_password), { onIntent(ProfileIntent.ConfirmChangePassword) },
                Modifier.fillMaxWidth(), enabled = state.canChangePassword, loading = state.mutating
            )
            QuietButton(stringResource(R.string.cancel), { sheet.close() })
        }
    }
}

@Composable
private fun DeleteAccountSheet(state: ProfileState, onIntent: (ProfileIntent) -> Unit) {
    val colors = Poruch.colors
    PoruchSheet({ onIntent(ProfileIntent.ShowDeleteAccount(false)) }) { sheet ->
        Column(
            Modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.section).imePadding(),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            SheetTitle(stringResource(R.string.delete_account_title), stringResource(R.string.delete_account_body))
            DeleteAccountWho(state)
            if (state.viaCode) {
                if (state.deleteCodeSent) {
                    state.profile?.email?.let {
                        Text(stringResource(R.string.auth_code_sent, it), style = MaterialTheme.typography.bodyMedium, color = colors.inkSecondary)
                    }
                    LabelledField(
                        stringResource(R.string.auth_code_field), state.deleteCode, { onIntent(ProfileIntent.SetDeleteCode(it)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                } else SecondaryButton(
                    stringResource(R.string.auth_code_send), { onIntent(ProfileIntent.SendDeletionCode) }, Modifier.fillMaxWidth(),
                    icon = PoruchIcons.mail, enabled = !state.mutating, container = colors.surface
                )
            }
            else if (!state.passwordless) LabelledField(
                stringResource(R.string.password_label), state.deletePassword,
                { onIntent(ProfileIntent.SetDeletePassword(it)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation()
            )
            state.deleteError?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = colors.danger) }
            PrimaryButton(
                stringResource(R.string.delete_account_confirm), { onIntent(ProfileIntent.ConfirmDeleteAccount) },
                Modifier.fillMaxWidth(), enabled = state.canDelete, loading = state.mutating,
                icon = PoruchIcons.trash, tone = colors.danger
            )
            QuietButton(stringResource(R.string.delete_account_cancel), { sheet.close() })
        }
    }
}

/** Чий профіль зникне: пошта й способи входу, коли їх кілька. */
@Composable
private fun DeleteAccountWho(state: ProfileState) {
    val colors = Poruch.colors
    val email = state.profile?.email ?: return
    val methods = state.providers.mapNotNull {
        when (it) { "email" -> stringResource(R.string.sign_in_method_email); "google" -> "Google"; "apple" -> "Apple"; else -> null }
    }
    Column(
        Modifier.fillMaxWidth().background(colors.canvas, Radius.sm).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(stringResource(R.string.settings_delete_box).uppercase(), style = stubWord(12f, colors.inkTertiary))
        Text(email, style = MaterialTheme.typography.titleSmall, color = colors.ink)
        if (methods.size > 1) Text(
            stringResource(R.string.delete_account_methods, methods.joinToString(" · ")),
            style = MaterialTheme.typography.bodySmall, color = colors.inkSecondary
        )
    }
}
