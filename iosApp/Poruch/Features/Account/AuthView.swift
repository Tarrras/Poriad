import AuthenticationServices
import SwiftUI
import Shared

enum AuthReason: Identifiable {
    case general
    /// Після входу подія публікується сама (`AppState.publishAfterSignIn`).
    case create
    case join, follow, company

    var id: Self { self }

    /// `action` для аналітики `auth_wall`; nil — не стіна.
    var wall: String? {
        switch self {
        // `create` рахує сам спільний шар, коли гість тисне «Опублікувати».
        case .general, .create: nil
        case .join: "join"
        case .follow: "follow"
        case .company: "companion"
        }
    }
}

struct AuthView: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    /// Висота кнопок Apple і Google росте з Dynamic Type, але не вище 72.
    @ScaledMetric(relativeTo: .body) private var scaledProviderHeight: CGFloat = 52
    private var providerHeight: CGFloat { min(scaledProviderHeight, 72) }
    var reason: AuthReason
    @StateObject private var form: AuthFormModel

    init(reason: AuthReason = .general) {
        self.reason = reason
        _form = StateObject(wrappedValue: AuthFormModel())
    }
    @State private var resetting = false
    /// Збій Google чи Apple до сервера: банера спільного шару тут не буде.
    @State private var providerError: String?
    /// Окремо від `awaitingCode`: «Інша пошта» повертає до поля пошти, хоч той ще стоїть.
    @State private var codeMode = false
    @State private var passwordMode = false
    @State private var code = ""
    @State private var resendAt = Date.distantPast
    /// `auth_wall` — раз на показ екрана, а не на кожну появу.
    @State private var walled = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.xxl) {
                header
                if resetting { reset }
                else if askingBirthDate { adultStep }
                else if passwordMode { passwordForm }
                else if let sent = sentCode { codeEntry(sent) }
                else { start }
            }.padding(.bottom, Space.section)
        }
        .background(Palette.canvas)
        .toolbar(.hidden, for: .navigationBar)
        // У шиті банер кореня під ним не видно: помилки й відповіді показуємо тут.
        .notice(model.state?.notice?.presented) { model.app.clearNotice() }
        // Лише коли вхід доїхав до кінця: після Google чи Apple ще може бути крок віку, а лист відновлення веде на профіль.
        .onChange(of: finished) { _, finished in if finished { dismiss() } }
        .onAppear {
            guard !walled, let action = reason.wall else { return }
            walled = true
            model.app.authWall(action: action)
        }
        .onDisappear { model.app.dismissConfirmationStep() }
        .onChange(of: (model.state?.notice as? AppNoticeTold)?.message) { _, message in
            if message == .recoverySent { resetting = false }
        }
        .onChange(of: model.state?.session.awaitingCode) { _, email in
            guard email != nil else { return }
            codeMode = true
            code = ""
        }
    }

    private var sentCode: String? { codeMode ? model.state?.session.awaitingCode : nil }
    private var subtitle: String {
        switch reason {
        case .general: Copy.auth_guest_note
        case .create: Copy.auth_subtitle_publish
        case .join: Copy.auth_reason_join
        case .follow: Copy.auth_reason_follow
        case .company: Copy.auth_reason_company
        }
    }
    private var askingBirthDate: Bool { model.state?.session.askBirthDate == true }
    private var finished: Bool {
        guard let state = model.state, state.session.userId != nil else { return false }
        return !state.mutating && !state.session.askBirthDate && !state.session.passwordRecovery
    }

    private var inSubstep: Bool { (resetting || passwordMode || sentCode != nil) && !askingBirthDate }

    private var header: some View {
        let coding = sentCode.flatMap { askingBirthDate || passwordMode ? nil : $0 }
        return VStack(spacing: Space.md) {
            IconPill(glyph: inSubstep ? PoruchIcons.chevronLeft : PoruchIcons.close, label: inSubstep ? Copy.back : Copy.close, size: 40) {
                if resetting { resetting = false } else if passwordMode { passwordMode = false }
                else if coding != nil { codeMode = false } else { dismiss() }
            }
                .frame(maxWidth: .infinity, alignment: .leading)
            // 64: на першому екрані SE над поштою мають уміститись Apple й Google.
            PoruchIcon(glyph: resetting ? PoruchIcons.lock : askingBirthDate ? PoruchIcons.person
                       : coding != nil ? PoruchIcons.mail : PoruchIcons.pin, size: 28)
                .foregroundStyle(Palette.onBrand)
                .frame(width: 64, height: 64).background(Palette.brand, in: Circle())
                .decorative()
            Text(resetting ? Copy.auth_reset_title : askingBirthDate ? Copy.auth_birth_date_title
                 : coding != nil ? Copy.auth_code_field : Copy.auth_welcome)
                .font(PoruchFont.brandTitle1).kerning(-0.4).foregroundStyle(Palette.ink).multilineTextAlignment(.center)
            Text(resetting ? Copy.auth_reset_subtitle
                 : askingBirthDate ? Copy.auth_adult_subtitle : coding.map { Copy.auth_code_sent($0) } ?? subtitle)
                .font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary).multilineTextAlignment(.center)
                .padding(.horizontal, Space.lg)
        }
        .padding(.horizontal, Space.page).padding(.top, Space.lg)
        .frame(maxWidth: .infinity)
    }

    private var reset: some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            LabelledField(label: Copy.email, text: $form.email, placeholder: "you@example.com")
                .textContentType(.emailAddress).keyboardType(.emailAddress)
                .textInputAutocapitalization(.never).autocorrectionDisabled()
            PrimaryButton(title: Copy.auth_reset_send, glyph: PoruchIcons.mail, loading: model.state?.mutating == true, enabled: form.emailValid) {
                model.app.requestPasswordReset(email: form.email)
            }
            SecondaryButton(title: Copy.auth_reset_back) { resetting = false }.frame(maxWidth: .infinity)
        }.padding(.horizontal, Space.page)
    }

    private var providers: some View {
        VStack(spacing: Space.md) {
            SignInWithAppleButton(.continue) { request in
                providerError = nil
                request.requestedScopes = [.fullName, .email]
                request.nonce = model.app.idTokenNonce()
            } onCompletion: { result in
                switch result {
                case .success(let authorization):
                    guard let credential = authorization.credential as? ASAuthorizationAppleIDCredential,
                          let apple = SocialSignIn.appleToken(credential) else { return failed("Apple") }
                    model.app.signInWithIdToken(provider: .apple, idToken: apple.token, name: apple.name)
                case .failure(let error):
                    if !SocialSignIn.isCancel(error) { failed("Apple") }
                }
            }
            .signInWithAppleButtonStyle(colorScheme == .dark ? .white : .black)
            // Напис Apple росте лише з висотою кнопки.
            .frame(height: providerHeight).clipShape(buttonShape)
            .disabled(model.state?.mutating == true)
            if SocialSignIn.googleAvailable {
                Button { signInWithGoogle() } label: {
                    HStack(spacing: Space.md) {
                        Image("GoogleG").resizable().frame(width: 20, height: 20).decorative()
                        Text(Copy.continue_with_google).font(PoruchFont.button).foregroundStyle(Palette.ink)
                            .lineLimit(2).multilineTextAlignment(.center)
                    }
                    .padding(.horizontal, Space.lg).padding(.vertical, Space.sm)
                    .frame(maxWidth: .infinity).frame(minHeight: providerHeight)
                    .background(Palette.surface, in: buttonShape)
                    .overlay(buttonShape.stroke(Palette.hairline, lineWidth: 1))
                }
                .buttonStyle(PressableStyle())
                .disabled(model.state?.mutating == true)
            }
            if let providerError {
                Text(providerError).font(PoruchFont.caption).foregroundStyle(Palette.danger)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            // Згода видна до дотику до Apple й Google (він уже створює профіль), і на SE теж.
            consent.frame(maxWidth: .infinity, alignment: .leading)
            HStack(spacing: Space.md) {
                Rectangle().fill(Palette.hairline).frame(height: 1)
                Text(Copy.auth_or_email).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary).fixedSize()
                Rectangle().fill(Palette.hairline).frame(height: 1)
            }
        }
    }

    private func signInWithGoogle() {
        providerError = nil
        let nonce = model.app.idTokenNonce()
        Task {
            do {
                guard let token = try await SocialSignIn.googleIdToken(nonce: nonce) else { return }
                model.app.signInWithIdToken(provider: .google, idToken: token, name: nil)
            } catch {
                PoruchLog.shared.w(tag: "auth") { "google sign-in failed: \((error as NSError).domain) \((error as NSError).code)" }
                failed("Google")
            }
        }
    }

    /// Повтор на ту саму пошту `awaitingCode` не міняє, тож поле коду відкриваємо самі. Пошту обрізаємо, як спільний
    /// шар: QuickType лишає пробіл у кінці, і тоді поле коду після «Інша пошта» не з'являлось.
    private func send(_ email: String) {
        let email = email.trimmingCharacters(in: .whitespacesAndNewlines)
        resendAt = Date().addingTimeInterval(codeResendDelay)
        providerError = nil
        if model.state?.session.awaitingCode == email { codeMode = true; code = "" }
        model.app.sendSignInCode(email: email)
    }

    private func failed(_ provider: String) {
        providerError = Copy.provider_sign_in_failed("\(provider)")
    }

    /// Провайдер вік не каже, а «Поряд» — для повнолітніх; «назад» лишає людину в акаунті.
    private var adultStep: some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            AdultCheckbox(checked: $form.adult)
            PrimaryButton(title: Copy.auth_birth_date_continue, loading: model.state?.mutating == true, enabled: form.adult) {
                model.app.confirmAdult()
            }
        }.padding(.horizontal, Space.page)
    }

    /// Код — ті самі `/auth/v1/otp` і `/verify`, що на сайті.
    private var start: some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            providers
            LabelledField(label: Copy.email, text: $form.email, placeholder: "you@example.com")
                .textContentType(.emailAddress).keyboardType(.emailAddress)
                .textInputAutocapitalization(.never).autocorrectionDisabled()
                .submitLabel(.send).onSubmit { if form.emailValid { send(form.email) } }
            PrimaryButton(title: Copy.auth_code_send, glyph: PoruchIcons.mail, loading: model.state?.mutating == true, enabled: form.emailValid) {
                send(form.email)
            }
            Button(Copy.auth_password_link) { providerError = nil; passwordMode = true }
                .font(PoruchFont.button).foregroundStyle(Palette.inkSecondary)
                .frame(maxWidth: .infinity).frame(minHeight: 44)
                .disabled(model.state?.mutating == true)
        }.padding(.horizontal, Space.page)
    }

    private func codeEntry(_ sent: String) -> some View {
        let mutating = model.state?.mutating == true
        let submit = { model.app.verifySignInCode(email: sent, code: code.trimmingCharacters(in: .whitespaces)) }
        return VStack(alignment: .leading, spacing: Space.lg) {
            TextField(Copy.auth_code_field, text: $code, prompt: Text("000000").foregroundStyle(Palette.inkTertiary))
                .font(.custom("SofiaSansExtraCondensed-ExtraBold", size: 28, relativeTo: .title2)).kerning(6).monospacedDigit()
                .foregroundStyle(Palette.ink).tint(Palette.ink).textFieldStyle(.plain)
                .multilineTextAlignment(.center)
                .textContentType(.oneTimeCode).keyboardType(.numberPad)
                .padding(.horizontal, Space.lg).frame(minHeight: 64)
                .background(Palette.surface, in: RoundedRectangle(cornerRadius: Corner.md, style: .continuous))
            PrimaryButton(title: Copy.login, loading: mutating, enabled: AccountRules.shared.isCode(value: code)) { submit() }
            // TimelineView лише на цьому рядку, щоб щосекунди не перемальовувати весь екран.
            TimelineView(.periodic(from: .now, by: 1)) { context in
                let left = Int(resendAt.timeIntervalSince(context.date).rounded(.up))
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: Space.lg) { resend(left, sent, mutating); Spacer(minLength: 0); otherEmail(mutating) }
                    VStack(alignment: .leading, spacing: 0) { resend(left, sent, mutating); otherEmail(mutating) }
                }
            }
        }.padding(.horizontal, Space.page)
    }

    private func resend(_ left: Int, _ sent: String, _ mutating: Bool) -> some View {
        Button(left > 0 ? Copy.auth_code_resend_in("\(left)") : Copy.auth_code_resend) { send(sent) }
            .font(PoruchFont.button).foregroundStyle(left > 0 ? Palette.inkTertiary : Palette.inkSecondary)
            .monospacedDigit().fixedSize().frame(minHeight: 44)
            .disabled(left > 0 || mutating)
    }

    private func otherEmail(_ mutating: Bool) -> some View {
        Button(Copy.auth_code_other_email) { codeMode = false }
            .font(PoruchFont.button).foregroundStyle(Palette.inkSecondary)
            .fixedSize().frame(minHeight: 44)
            .disabled(mutating)
    }

    private var passwordForm: some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            LabelledField(label: Copy.email, text: $form.email, placeholder: "you@example.com")
                .textContentType(.emailAddress).keyboardType(.emailAddress)
                .textInputAutocapitalization(.never).autocorrectionDisabled()
            LabelledField(label: Copy.password_label, text: $form.password, secure: !form.revealed) {
                PasswordRevealToggle(revealed: $form.revealed)
            }
            .textContentType(.password)
            // `PrimaryButton` сам блокує дотик, поки `loading`.
            PrimaryButton(title: Copy.login, loading: model.state?.mutating == true, enabled: form.canSubmit) {
                model.app.signIn(email: form.email, password: form.password)
            }
            Button(Copy.forgot_password) { resetting = true }
                .font(PoruchFont.button).foregroundStyle(Palette.inkSecondary)
                .frame(maxWidth: .infinity).frame(minHeight: 44)
                .disabled(model.state?.mutating == true)
        }.padding(.horizontal, Space.page)
    }

    /// Адреси спільні з Android (`LegalLinks`).
    private var consent: some View {
        var text = AttributedString(Copy.auth_consent_prefix)
        text.append(legalLink(Copy.auth_consent_terms, LegalLinks.shared.TERMS))
        text.append(AttributedString(Copy.auth_consent_and))
        text.append(legalLink(Copy.auth_consent_privacy, LegalLinks.shared.PRIVACY))
        return Text(text)
            .font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
            .tint(Palette.ink)
            .fixedSize(horizontal: false, vertical: true)
    }

    private func legalLink(_ title: String, _ url: String) -> AttributedString {
        var link = AttributedString(title)
        link.link = URL(string: url)
        link.underlineStyle = .single
        link.foregroundColor = Palette.ink
        return link
    }
}

@MainActor final class AuthFormModel: ObservableObject {
    @Published var email = ""
    @Published var password = ""
    @Published var revealed = false
    /// «Мені вже є 18»: знята, доки людина не поставить сама.
    @Published var adult = false

    var emailValid: Bool { AccountRules.shared.isEmail(value: email) }
    var canSubmit: Bool { emailValid && AccountRules.shared.isPassword(value: password) }
}

struct PasswordRevealToggle: View {
    @Binding var revealed: Bool
    var body: some View {
        Button { revealed.toggle() } label: {
            PoruchIcon(glyph: revealed ? PoruchIcons.eyeOff : PoruchIcons.eye, size: 20)
                .font(.system(size: 15)).foregroundStyle(Palette.inkSecondary)
                .frame(width: 44, height: 44).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(revealed ? Copy.hide_password : Copy.show_password)
    }
}

/// Supabase Auth шле код не частіше за раз на хвилину.
private let codeResendDelay: TimeInterval = 60

/// Календарний день у поясі пристрою, як у пікері: у UTC локальна північ Києва — ще вчора.
func isoDay(_ date: Date) -> String {
    let formatter = DateFormatter()
    formatter.calendar = Calendar(identifier: .gregorian)
    formatter.locale = Locale(identifier: "en_US_POSIX")
    formatter.timeZone = .current
    formatter.dateFormat = "yyyy-MM-dd"
    return formatter.string(from: date)
}
