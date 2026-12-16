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

/// Квиток друкується лише там, де в нього є що вписати: код, вік, ім'я, «Готово». Пошта й пароль — звичайний заголовок.
struct AuthView: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Висота кнопок Apple і Google росте з Dynamic Type, але не вище 72.
    @ScaledMetric(relativeTo: .body) private var scaledProviderHeight: CGFloat = 54
    private var providerHeight: CGFloat { min(scaledProviderHeight, 72) }
    var reason: AuthReason
    @StateObject private var form: AuthFormModel

    init(reason: AuthReason = .general) {
        self.reason = reason
        _form = StateObject(wrappedValue: AuthFormModel())
    }
    @State private var resetting = false
    @State private var recoverySent = false
    /// Збій Google чи Apple до сервера: банера спільного шару тут не буде.
    @State private var providerError: String?
    /// Окремо від `awaitingCode`: «Інша пошта» повертає до поля пошти, хоч той ще стоїть.
    @State private var codeMode = false
    @State private var passwordMode = false
    @State private var code = ""
    @State private var codeError = false
    @State private var shakes = 0
    @FocusState private var codeFocused: Bool
    @State private var resendAt = Date.distantPast
    /// Корінець відривається після вірного коду; крок лишається на коді, поки падає штамп.
    @State private var tearing: String?
    @State private var torn = false
    @State private var stamped = false
    @State private var name = ""
    /// Ім'я, яке людина щойно вписала: «Вітаємо, …» лише тоді.
    @State private var namedAs: String?
    /// `auth_wall` — раз на показ екрана, а не на кожну появу.
    @State private var walled = false

    private enum Step: Equatable {
        case email, code(String), password, reset, sent, age, name, done

        var hasTicket: Bool {
            switch self {
            case .code, .age, .name, .done: true
            default: false
            }
        }
    }

    private var session: SessionState? { model.state?.session }
    private var mutating: Bool { model.state?.mutating == true }
    private var signedIn: Bool { session?.userId != nil }
    private var askingBirthDate: Bool { session?.askBirthDate == true }
    private var askingName: Bool { session?.askName == true }
    private var finished: Bool {
        guard let state = model.state, state.session.userId != nil else { return false }
        return !state.mutating && !state.session.askBirthDate && !state.session.askName && !state.session.passwordRecovery
    }

    private var step: Step {
        if let tearing { return .code(tearing) }
        if signedIn && !mutating {
            if askingBirthDate { return .age }
            if askingName { return .name }
            if finished { return .done }
        }
        if recoverySent { return .sent }
        if resetting { return .reset }
        if passwordMode { return .password }
        if codeMode, let sent = session?.awaitingCode { return .code(sent) }
        return .email
    }

    var body: some View {
        let step = step
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                backButton(step).padding(.horizontal, Space.page).padding(.top, Space.lg)
                if step.hasTicket {
                    ticket(step).padding(.horizontal, 12).padding(.top, 14)
                } else {
                    let head = heading(step)
                    AuthHeader(title: head.title, subtitle: head.subtitle).padding(.horizontal, Space.page).padding(.top, 16)
                }
                controls(step).padding(.horizontal, Space.page).padding(.top, 22)
            }
            .padding(.bottom, Space.section)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(Palette.canvas)
        .toolbar(.hidden, for: .navigationBar)
        // У шиті банер кореня під ним не видно: помилки й відповіді показуємо тут.
        .notice(model.state?.notice?.presented) { model.app.clearNotice() }
        .onAppear {
            guard !walled, let action = reason.wall else { return }
            walled = true
            model.app.authWall(action: action)
        }
        .onDisappear { model.app.dismissConfirmationStep() }
        .onChange(of: model.state?.notice.map { $0 as AnyObject }.map(ObjectIdentifier.init)) { _, _ in noticed() }
        .onChange(of: session?.awaitingCode) { _, email in
            guard email != nil else { return }
            codeMode = true
            code = ""
        }
        .onChange(of: signedIn) { _, signedIn in
            guard signedIn, case .code(let email) = step else { return }
            tear(email)
        }
        // Apple, Google і пароль: квиток друкується одразу на наступному кроці, штамп падає слідом.
        .onChange(of: signedIn && step.hasTicket, initial: true) { _, on in
            guard on, !stamped else { return }
            guard !reduceMotion else { stamped = true; return }
            Task {
                try? await Task.sleep(for: .milliseconds(600))
                stamped = true
            }
        }
    }

    private func noticed() {
        guard let notice = model.state?.notice else { return }
        if (notice as? AppNoticeTold)?.message == .recoverySent {
            resetting = false
            recoverySent = true
            model.app.clearNotice()
        } else if (notice as? AppNoticeFailed)?.error is AppErrorInvalidCode, codeMode {
            codeError = true
            if !reduceMotion { shakes += 1 }
            model.app.clearNotice()
        }
    }

    private func tear(_ email: String) {
        codeFocused = false
        guard !reduceMotion else { torn = true; stamped = true; return }
        tearing = email
        withAnimation(.timingCurve(0.5, 0, 0.9, 0.4, duration: 0.5)) { torn = true }
        Task {
            try? await Task.sleep(for: .milliseconds(380))
            stamped = true
            try? await Task.sleep(for: .milliseconds(920))
            tearing = nil
        }
    }

    // MARK: Квиток

    private func backButton(_ step: Step) -> some View {
        let back: Bool = switch step { case .code, .password, .reset, .sent: true; default: false }
        return IconPill(glyph: back ? PoruchIcons.chevronLeft : PoruchIcons.close, label: back ? Copy.back : Copy.close, size: 46) {
            guard back else { return dismiss() }
            resetting = false; recoverySent = false; passwordMode = false; codeMode = false; codeError = false
        }
    }

    private func ticket(_ step: Step) -> some View {
        let head = heading(step)
        return AuthTicket(kicker: head.kicker, title: head.title, pale: head.pale, subtitle: head.subtitle,
                          torn: torn && tearing != nil, shakes: shakes) {
            stub(step)
        }
        .overlay(alignment: .topTrailing) {
            // InkStamp без руху видно завжди: до входу його тут не має бути.
            if stamped || !reduceMotion { InkStamp(text: Copy.account_title, shown: stamped).padding(18) }
        }
    }

    private func heading(_ step: Step) -> (kicker: String, title: String, pale: Bool, subtitle: String) {
        switch step {
        case .email: ("", Copy.auth_welcome, false, reasonNote)
        case .code(let email): (Copy.auth_code_field, Copy.auth_check_mail, false, Copy.auth_code_sent(email))
        case .password: ("", Copy.auth_password_link, false, Copy.auth_password_note)
        case .reset: ("", Copy.auth_reset_title, false, Copy.auth_reset_body)
        case .sent: ("", Copy.auth_sent_title, false, Copy.msg_recovery_sent)
        case .age: (Copy.auth_birth_date_title, Copy.auth_birth_date_title, false, Copy.auth_adult_subtitle)
        case .name:
            (Copy.auth_name_kicker, trimmedName.isEmpty ? Copy.auth_name_title : trimmedName, trimmedName.isEmpty, Copy.auth_name_body)
        case .done: (Copy.onboarding_finish, namedAs.map { Copy.auth_done_title($0) } ?? Copy.msg_signed_in, false, Copy.auth_done_body)
        }
    }

    @ViewBuilder private func stub(_ step: Step) -> some View {
        switch step {
        case .email, .password, .reset, .sent: EmptyView()
        case .code: codeStub
        case .age: AuthStubLabel(glyph: PoruchIcons.person, text: "18+")
        case .name: AuthStubLabel(glyph: PoruchIcons.person, text: Copy.auth_name_stub)
        case .done: AuthStubLabel(glyph: PoruchIcons.check, text: Copy.account_title)
        }
    }

    /// Поле коду невидиме на весь корінець: клітинки лише показують цифри; iOS підставляє код з листа (`.oneTimeCode`).
    private var codeStub: some View {
        CodeCells(code: code)
            .overlay {
                TextField("", text: $code)
                    .keyboardType(.numberPad).textContentType(.oneTimeCode)
                    .foregroundStyle(.clear).tint(.clear)
                    .focused($codeFocused)
                    .accessibilityLabel(Copy.auth_code_field)
                    .accessibilityValue(code)
            }
            .onAppear { codeFocused = true }
            .onChange(of: code) { old, value in
                let digits = String(value.filter(\.isNumber).prefix(10))
                if digits != value { code = digits; return }
                if !digits.isEmpty { codeError = false }
                let length = Int(AccountRules.shared.CODE_DIGITS)
                if digits.count == length, old.count < length, !mutating { submitCode() }
            }
    }

    private var trimmedName: String { name.trimmingCharacters(in: .whitespaces) }

    private var reasonNote: String {
        switch reason {
        case .general: Copy.auth_guest_note
        case .create: Copy.auth_subtitle_publish
        case .join: Copy.auth_reason_join
        case .follow: Copy.auth_reason_follow
        case .company: Copy.auth_reason_company
        }
    }

    // MARK: Дії під квитком

    @ViewBuilder private func controls(_ step: Step) -> some View {
        switch step {
        case .email: start
        case .code(let email): codeControls(email)
        case .password: passwordForm
        case .reset: reset
        case .sent: AuthMainButton(title: Copy.auth_reset_back) { recoverySent = false }
        case .age: adultStep
        case .name: nameStep
        case .done: AuthMainButton(title: Copy.next) { dismiss() }
        }
    }

    private func submitCode() {
        guard case .code(let email) = step else { return }
        model.app.verifySignInCode(email: email, code: code.trimmingCharacters(in: .whitespaces))
    }

    private func codeControls(_ sent: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            if codeError {
                Text(Copy.err_invalid_code).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.danger)
                    .padding(.horizontal, 2).padding(.bottom, 8)
                    .accessibilityAddTraits(.updatesFrequently)
            }
            AuthMainButton(title: Copy.login, loading: mutating, enabled: AccountRules.shared.isCode(value: code) && tearing == nil) { submitCode() }
            // TimelineView лише на цьому рядку, щоб щосекунди не перемальовувати весь екран.
            TimelineView(.periodic(from: .now, by: 1)) { context in
                let left = Int(resendAt.timeIntervalSince(context.date).rounded(.up))
                AuthLinkButton(title: left > 0 ? Copy.auth_code_resend_in("\(left)") : Copy.auth_code_resend,
                               muted: left > 0) { send(sent) }
                    .monospacedDigit()
                    .disabled(left > 0 || mutating)
            }
            AuthLinkButton(title: Copy.auth_code_other_email) { codeMode = false; codeError = false }.disabled(mutating)
        }
    }

    private var reset: some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            LabelledField(label: Copy.email, text: $form.email, placeholder: "you@example.com")
                .textContentType(.emailAddress).keyboardType(.emailAddress)
                .textInputAutocapitalization(.never).autocorrectionDisabled()
            VStack(spacing: 4) {
                AuthMainButton(title: Copy.auth_reset_send, loading: mutating, enabled: form.emailValid) {
                    model.app.requestPasswordReset(email: form.email)
                }
                AuthLinkButton(title: Copy.auth_reset_back) { resetting = false }
            }
        }
    }

    private var providers: some View {
        VStack(spacing: 10) {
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
            .frame(height: providerHeight).clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .disabled(mutating)
            if SocialSignIn.googleAvailable {
                Button { signInWithGoogle() } label: {
                    HStack(spacing: Space.md) {
                        Image("GoogleG").resizable().frame(width: 20, height: 20).decorative()
                        Text(Copy.continue_with_google).font(PoruchFont.button).foregroundStyle(Palette.ink)
                            .lineLimit(2).multilineTextAlignment(.center)
                    }
                    .padding(.horizontal, Space.lg).padding(.vertical, Space.sm)
                    .frame(maxWidth: .infinity).frame(minHeight: providerHeight)
                    .background(Palette.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Palette.hairline, lineWidth: 1))
                }
                .buttonStyle(PressableStyle())
                .disabled(mutating)
            }
            if let providerError {
                Text(providerError).font(PoruchFont.caption).foregroundStyle(Palette.danger)
                    .frame(maxWidth: .infinity, alignment: .leading)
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
        codeError = false
        if session?.awaitingCode == email { codeMode = true; code = "" }
        model.app.sendSignInCode(email: email)
    }

    private func failed(_ provider: String) {
        providerError = Copy.provider_sign_in_failed("\(provider)")
    }

    /// Провайдер вік не каже, а «Поряд» — для повнолітніх; «назад» лишає людину в акаунті.
    private var adultStep: some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            AdultCheckbox(checked: $form.adult)
            AuthMainButton(title: Copy.auth_birth_date_continue, loading: mutating, enabled: form.adult) {
                model.app.confirmAdult()
            }
        }
    }

    /// «Як вас підписувати?»: код і Apple без імені лишають «Учасник».
    private var nameStep: some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            LabelledField(label: Copy.auth_name_label, text: $name, hint: Copy.auth_name_hint)
                .textContentType(.givenName)
                .submitLabel(.done).onSubmit(saveName)
                .onChange(of: name) { _, value in
                    let limit = Int(AccountRules.shared.nameLength.last)
                    if value.count > limit { name = String(value.prefix(limit)) }
                }
            AuthMainButton(title: Copy.onboarding_finish, loading: mutating, enabled: AccountRules.shared.isName(value: name), action: saveName)
        }
    }

    private func saveName() {
        guard AccountRules.shared.isName(value: name) else { return }
        namedAs = trimmedName
        model.app.nameYourself(name: trimmedName)
    }

    /// Код — ті самі `/auth/v1/otp` і `/verify`, що на сайті. Згода видна до дотику до Apple й Google (він уже створює
    /// профіль), і весь крок вміщається без прокрутки.
    private var start: some View {
        VStack(spacing: 0) {
            providers
            HStack(spacing: 12) {
                PaperPerforation(color: Palette.hairline)
                Text(Copy.auth_or_email.uppercased()).font(PoruchFont.ticket(14, .caption)).kerning(0.84)
                    .foregroundStyle(Palette.inkTertiary).fixedSize()
                PaperPerforation(color: Palette.hairline)
            }
            .accessibilityHidden(true)
            .padding(.top, 20).padding(.bottom, 16)
            LabelledField(label: Copy.email, text: $form.email, placeholder: "you@example.com")
                .textContentType(.emailAddress).keyboardType(.emailAddress)
                .textInputAutocapitalization(.never).autocorrectionDisabled()
                .submitLabel(.send).onSubmit { if form.emailValid { send(form.email) } }
            AuthMainButton(title: Copy.auth_code_send, loading: mutating, enabled: form.emailValid) { send(form.email) }
                .padding(.top, 12)
            AuthLinkButton(title: Copy.auth_password_link) { providerError = nil; passwordMode = true }.disabled(mutating)
                .padding(.top, 4)
            consent.multilineTextAlignment(.center).padding(.horizontal, 4).padding(.top, 6)
        }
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
            VStack(spacing: 4) {
                AuthMainButton(title: Copy.login, loading: mutating, enabled: form.canSubmit) {
                    model.app.signIn(email: form.email, password: form.password)
                }
                AuthLinkButton(title: Copy.forgot_password) { resetting = true }.disabled(mutating)
            }
        }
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

// MARK: - Квиток входу

/// Заголовок кроків без квитка: пошта, пароль, відновлення, новий пароль.
struct AuthHeader: View {
    let title: String
    let subtitle: String
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(title).font(PoruchFont.ticket(40, .largeTitle)).kerning(-0.8).foregroundStyle(Palette.ink)
                .accessibilityAddTraits(.isHeader)
            Text(subtitle).font(.callout.weight(.medium)).foregroundStyle(Palette.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Друк зверху вниз. Ширший і довший за квиток: корінець, що відривається, падає за його межі.
private struct PrintReveal: Shape {
    var progress: CGFloat
    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    func path(in rect: CGRect) -> Path {
        Path(CGRect(x: rect.minX - 60, y: rect.minY, width: rect.width + 120, height: (rect.height + 160) * progress))
    }
}

/// Фіолетовий квиток (фарба музики): кремовий верх і корінець, що відривається.
struct AuthTicket<Stub: View>: View {
    let kicker: String
    let title: String
    var pale = false
    let subtitle: String
    var torn = false
    var shakes = 0
    @ViewBuilder let stub: () -> Stub
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Друкується зверху вниз, щойно з'являється; далі ті самі кроки йдуть на тому самому квитку.
    @State private var printed = false

    private let genre = EventCategory.music

    var body: some View {
        VStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 0) {
                Text(kicker.uppercased()).font(PoruchFont.ticket(13, .caption)).kerning(0.78)
                    .foregroundStyle(paintInk(genre))
                    .padding(.horizontal, 8).padding(.top, 5).padding(.bottom, 4)
                    .background(paint(genre), in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                Text(title).font(PoruchFont.ticket(40, .largeTitle)).kerning(-0.8)
                    .foregroundStyle(pale ? Palette.paperInkSoft.opacity(0.5) : Palette.paperInk)
                    .padding(.top, 12)
                    .accessibilityAddTraits(.isHeader)
                Text(subtitle).font(.callout.weight(.medium)).foregroundStyle(Palette.paperInkSoft)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 10)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 20).padding(.top, 20).padding(.bottom, 22)
            .background(Palette.paper, in: HalfTicket(upper: true))
            .zIndex(1)
            stub()
                .frame(maxWidth: .infinity).frame(minHeight: 118)
                .padding(.horizontal, 18)
                .foregroundStyle(paintInk(genre))
                .background(paint(genre))
                .overlay(alignment: .top) { PaperPerforation().padding(.horizontal, 16).offset(y: -1.5) }
                .clipShape(HalfTicket(upper: false))
                .rotationEffect(.degrees(torn ? 9 : 0), anchor: .topTrailing)
                .offset(x: torn ? 18 : 0, y: torn ? 90 : 0)
                .opacity(torn ? 0 : 1)
        }
        // Обрізка, а не `.mask`: під маскою цифри коду з п'ятої переставали малюватися.
        .clipShape(PrintReveal(progress: printed || reduceMotion ? 1 : 0))
        .offset(y: printed || reduceMotion ? 0 : -14)
        .opacity(printed || reduceMotion ? 1 : 0.5)
        .onAppear {
            guard !reduceMotion else { return }
            withAnimation(.timingCurve(0.16, 1, 0.3, 1, duration: 0.55)) { printed = true }
        }
        .keyframeAnimator(initialValue: CGFloat(0), trigger: shakes) { view, x in
            view.offset(x: x)
        } keyframes: { _ in
            KeyframeTrack {
                LinearKeyframe(-6, duration: 0.08)
                LinearKeyframe(6, duration: 0.08)
                LinearKeyframe(-6, duration: 0.08)
                LinearKeyframe(6, duration: 0.08)
                LinearKeyframe(0, duration: 0.08)
            }
        }
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
    }
}

/// Половина квитка з вирізами на лінії відриву.
private struct HalfTicket: Shape {
    let upper: Bool
    func path(in rect: CGRect) -> Path {
        let radius: CGFloat = 26
        let base = UnevenRoundedRectangle(
            topLeadingRadius: upper ? radius : 0, bottomLeadingRadius: upper ? 0 : radius,
            bottomTrailingRadius: upper ? 0 : radius, topTrailingRadius: upper ? radius : 0, style: .continuous
        ).path(in: rect)
        var notches = Path()
        let y = upper ? rect.maxY : rect.minY
        notches.addEllipse(in: CGRect(x: rect.minX - 13, y: y - 13, width: 26, height: 26))
        notches.addEllipse(in: CGRect(x: rect.maxX - 13, y: y - 13, width: 26, height: 26))
        return base.subtracting(notches)
    }
}

/// «№» і клітинки за довжиною коду з ядра; більше, якщо код довший. Вісім — до 10 — вміщаються й на 320 pt.
private struct CodeCells: View {
    let code: String
    @ScaledMetric(relativeTo: .largeTitle) private var digit: CGFloat = 40

    var body: some View {
        let digits = Array(code)
        let count = max(Int(AccountRules.shared.CODE_DIGITS), digits.count)
        HStack(spacing: count > 6 ? 4 : 6) {
            Text("№").font(PoruchFont.figure(22, .title2)).opacity(0.8).padding(.trailing, 2)
            ForEach(0..<count, id: \.self) { index in
                let filled = index < digits.count
                let current = index == digits.count
                Text(filled ? String(digits[index]) : " ")
                    .font(.custom("SofiaSansExtraCondensed-ExtraBold", size: min(digit, 48))).monospacedDigit()
                    .foregroundStyle(Palette.paperInk)
                    .frame(maxWidth: 40).frame(height: 58)
                    .background(filled ? Palette.paper : Palette.paper.opacity(current ? 0.35 : 0.18),
                                in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                    .overlay {
                        if !filled {
                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                .strokeBorder(Palette.paper.opacity(current ? 1 : 0.45), lineWidth: 2)
                        }
                    }
                    .offset(y: current ? -3 : 0)
                    .motion(Motion.bounce(0.3), value: current)
            }
        }
        .accessibilityHidden(true)
    }
}

struct AuthStubLabel: View {
    let glyph: PoruchGlyph
    let text: String
    var body: some View {
        HStack(spacing: 8) {
            PoruchIcon(glyph: glyph, size: 40).decorative()
            Text(text).font(PoruchFont.ticket(24, .title3)).kerning(0.48)
        }
    }
}

/// Головна дія входу: чорнило на полотні (`.main` превʼю).
struct AuthMainButton: View {
    let title: String
    var loading = false
    var enabled = true
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 10) {
                if loading { ProgressView().tint(Palette.onBrand) }
                Text(title).font(PoruchFont.ticket(21, .headline)).lineLimit(2).multilineTextAlignment(.center)
            }
            .foregroundStyle(Palette.onBrand)
            .frame(maxWidth: .infinity).frame(minHeight: 56)
            .background(Palette.ink, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .opacity(enabled ? 1 : 0.35)
        }
        .buttonStyle(PressableStyle())
        .disabled(!enabled || loading)
    }
}

private struct AuthLinkButton: View {
    let title: String
    var muted = false
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(title).font(PoruchFont.ticket(18, .headline)).foregroundStyle(muted ? Palette.inkTertiary : Palette.ink)
                .frame(maxWidth: .infinity).frame(minHeight: 46)
        }
        .buttonStyle(.plain)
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
