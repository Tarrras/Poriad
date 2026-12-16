import SwiftUI
import Shared

/// Шторка живе, поки `passwordRecovery`; якщо її змахнути, запасний шлях — профіль.
struct NewPasswordView: View {
    @EnvironmentObject var model: AppModel
    @State private var password = ""
    @State private var confirm = ""
    @State private var revealed = false

    private var mismatch: Bool { !confirm.isEmpty && confirm != password }
    private var canSave: Bool { AccountRules.shared.isPassword(value: password) && confirm == password }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                AuthTicket(kicker: Copy.password_label, title: Copy.new_password, subtitle: Copy.new_password_subtitle) {
                    AuthStubLabel(glyph: PoruchIcons.lock, text: Copy.auth_kicker_new)
                }
                .padding(.horizontal, 12).padding(.top, 24)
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
                        model.app.updatePassword(password: password)
                    }
                }
                .padding(.horizontal, Space.page).padding(.top, 22)
            }.padding(.bottom, Space.section)
        }
        .background(Palette.canvas)
        // Банер кореня лишається під шторкою: помилки показуємо тут.
        .notice(model.state?.notice?.presented) { model.app.clearNotice() }
    }
}
