import SwiftUI
import Shared

/// Відкривається, коли `passwordRecovery`; якщо змахнути, запасний шлях — профіль. Після збереження друкує «Готово».
struct NewPasswordView: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var password = ""
    @State private var confirm = ""
    @State private var revealed = false
    @State private var saving = false
    @State private var stamped = false

    private var mismatch: Bool { !confirm.isEmpty && confirm != password }
    private var canSave: Bool { AccountRules.shared.isPassword(value: password) && confirm == password }
    private var saved: Bool { saving && model.state?.session.passwordRecovery == false && model.state?.mutating == false }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if saved { done } else { form }
            }.padding(.bottom, Space.section)
        }
        .background(Palette.canvas)
        // Банер кореня лишається під шторкою: помилки показуємо тут.
        .notice(model.state?.notice?.presented) { model.app.clearNotice() }
        .onChange(of: saved) { _, saved in
            guard saved else { return }
            // «Готово» на квитку вже каже, що вийшло: банер «Пароль змінено» був би дублем.
            if (model.state?.notice as? AppNoticeTold)?.message == .passwordChanged { model.app.clearNotice() }
            guard !reduceMotion else { stamped = true; return }
            Task {
                try? await Task.sleep(for: .milliseconds(600))
                stamped = true
            }
        }
    }

    private var form: some View {
        VStack(alignment: .leading, spacing: 0) {
            AuthHeader(title: Copy.new_password, subtitle: Copy.new_password_subtitle)
                .padding(.horizontal, Space.page).padding(.top, 32)
            VStack(alignment: .leading, spacing: Space.lg) {
                LabelledField(label: Copy.password_label, text: $password, hint: Copy.password_hint, secure: !revealed) {
                    PasswordRevealToggle(revealed: $revealed)
                }
                .textContentType(.newPassword)
                LabelledField(label: Copy.password_confirm_label, text: $confirm, secure: !revealed)
                    .textContentType(.newPassword)
                if mismatch {
                    Text(Copy.err_passwords_mismatch).font(PoruchFont.caption).foregroundStyle(Palette.danger)
                }
                AuthMainButton(title: Copy.save_password, loading: model.state?.mutating == true, enabled: canSave) {
                    saving = true
                    model.app.updatePassword(password: password)
                }
            }
            .padding(.horizontal, Space.page).padding(.top, 22)
        }
    }

    private var done: some View {
        VStack(alignment: .leading, spacing: 0) {
            AuthTicket(kicker: Copy.onboarding_finish, title: Copy.msg_signed_in, subtitle: Copy.auth_done_body) {
                AuthStubLabel(glyph: PoruchIcons.check, text: Copy.account_title)
            }
            .overlay(alignment: .topTrailing) {
                if stamped || !reduceMotion { InkStamp(text: Copy.account_title, shown: stamped).padding(18) }
            }
            .padding(.horizontal, 12).padding(.top, 24)
            AuthMainButton(title: Copy.next) { dismiss() }
                .padding(.horizontal, Space.page).padding(.top, 22)
        }
    }
}
