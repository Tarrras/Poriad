import SwiftUI
import Shared

struct ProfileView: View {
    @Environment(\.appModel) private var appModel
    private var model: AppModel { appModel! }
    var openFollows: () -> Void
    var openPlaces: () -> Void
    var openInterests: () -> Void
    var openSettings: () -> Void
    var openEvent: (String) -> Void
    @State private var newPassword = ""
    @State private var revealed = false
    @State private var showAuth = false
    @State private var editingProfile = false
    @State private var adult = false
    @State private var filled = tapeFilled
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var screen: ProfileScreenState { model.profileScreen.state }
    private var signedIn: Bool { screen.signedIn }
    private var recovering: Bool { screen.passwordRecovery }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                header
                PassCard(pass: screen.pass, signedIn: signedIn, profile: screen.profile,
                         edit: { editingProfile = true }, signIn: { showAuth = true })
                    .padding(.horizontal, 12).padding(.top, 22)
                if recovering { recovery.padding(.horizontal, Space.page).padding(.top, 24) }
                if screen.needsAgeDeclaration { ageDeclaration.padding(.horizontal, Space.page).padding(.top, 24) }
                if signedIn {
                    PassTape(pass: screen.pass, filled: filled).padding(.horizontal, 16).padding(.top, 24)
                } else {
                    PassGhosts().padding(.horizontal, 16).padding(.top, 26)
                }
                if let panel = screen.organizer {
                    OrganizerPanelCard(panel: panel) { model.root.showOrganizing = true }
                        .padding(.horizontal, 12).padding(.top, 30)
                }
                if signedIn {
                    PassStubs(stubs: screen.pass.stubs, open: openStub).padding(.top, 34)
                    PassGenres(pass: screen.pass, next: screen.nextGenre) { openEvent($0.id) }
                        .padding(.horizontal, 16).padding(.top, 34)
                    PassStamps(stamps: screen.pass.stamps, earned: Int(screen.pass.stampsEarned))
                        .padding(.horizontal, 12).padding(.top, 34)
                }
                rows.padding(.horizontal, 16).padding(.top, 30)
            }
            .padding(.bottom, Space.section)
        }
        .background(Palette.canvas)
        .statusBarBand()
        .toolbar(.hidden, for: .navigationBar)
        .sheet(isPresented: $showAuth) { NavigationStack { AuthView() } }
        .sheet(isPresented: $editingProfile) {
            if let profile = screen.profile { EditProfileSheet(profile: profile).presentationDetents([.large]) }
        }
        .onChange(of: signedIn) { _, signedIn in if !signedIn { editingProfile = false } }
        .onAppear {
            guard !filled else { return }
            tapeFilled = true
            if reduceMotion { filled = true } else { withAnimation { filled = true } }
        }
    }

    private var header: some View {
        HStack(alignment: .center, spacing: Space.md) {
            Text(Copy.profile).font(PoruchFont.ticket(40, .largeTitle)).kerning(-0.8).foregroundStyle(Palette.ink)
                .accessibilityAddTraits(.isHeader)
            Spacer(minLength: 0)
            IconPill(glyph: PoruchIcons.filters, label: Copy.settings_title, size: 46, action: openSettings)
        }
        .padding(.horizontal, Space.page).padding(.top, Space.xl)
    }

    /// Корінець із гаманця без події відкриває сам квиток.
    private func openStub(_ stub: Stub) {
        if let id = stub.eventId { openEvent(id); return }
        if let ticket = stub.ticketId { model.root.shownTicket = TicketRoute(id: ticket) }
    }

    private var recovery: some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            SectionHeader(title: Copy.new_password)
            LabelledField(label: Copy.password_label, text: $newPassword, hint: Copy.password_hint, secure: !revealed) {
                PasswordRevealToggle(revealed: $revealed)
            }
            .textContentType(.newPassword)
            PrimaryButton(
                title: Copy.save_password,
                enabled: AccountRules.shared.isPassword(value: newPassword) && !screen.mutating
            ) { model.app.updatePassword(password: newPassword) }
        }
    }

    /// Акаунт без віку (старий чи пропустив крок після входу); відмовляє база.
    private var ageDeclaration: some View {
        VStack(alignment: .leading, spacing: Space.md) {
            Text(Copy.confirm_age_title).font(PoruchFont.cardName).foregroundStyle(Palette.ink)
            AdultCheckbox(checked: $adult)
            PrimaryButton(title: Copy.confirm_age_adult_action, loading: screen.mutating, enabled: adult) {
                model.app.confirmAdult()
            }
        }
        .padding(Space.lg).frame(maxWidth: .infinity, alignment: .leading).cardSurface()
    }

    /// «Мої місця» й «Інтереси» — і гостю: зони й відповіді належать телефону.
    private var rows: some View {
        let follows = signedIn ? screen.follows.count : 0
        let fresh = Int(screen.newFollowEvents)
        let interests = screen.interests.map { categoryName($0) }
        return VStack(spacing: 0) {
            if follows > 0 {
                PassRow(glyph: PoruchIcons.bell, title: Copy.follows_title, hint: Copy.follows_hint,
                        badge: fresh > 0 ? Copy.follows_new(fresh) : nil, action: openFollows)
                Divider().overlay(Palette.hairline)
            }
            PassRow(glyph: PoruchIcons.district, title: Copy.places_title, hint: Copy.places_hint, action: openPlaces)
            Divider().overlay(Palette.hairline)
            PassRow(glyph: PoruchIcons.games, title: Copy.pass_row_interests,
                    hint: interests.isEmpty ? nil : interests.joined(separator: ", "), action: openInterests)
        }
        .background(Palette.surface, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(Palette.edge, lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
    }
}

/// Пропуск наливає стрічку раз за запуск.
@MainActor private var tapeFilled = false

struct PassRow: View {
    let glyph: PoruchGlyph
    let title: String
    var hint: String? = nil
    var badge: String? = nil
    let action: () -> Void
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        Button(action: action) {
            HStack(spacing: 14) {
                PoruchIcon(glyph: glyph, size: 24).foregroundStyle(Palette.ink).decorative()
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(PoruchFont.ticket(19, .headline)).foregroundStyle(Palette.ink)
                    if let hint {
                        Text(hint).textFont(15, .medium).foregroundStyle(Palette.inkSecondary)
                            .lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if let badge {
                    Text(badge).font(PoruchFont.ticket(13, .caption)).foregroundStyle(Palette.paper)
                        .padding(.horizontal, 8).padding(.vertical, 4)
                        .background(Palette.hotFill, in: Capsule())
                }
                PoruchIcon(glyph: PoruchIcons.chevronRight, size: 18).foregroundStyle(Palette.inkTertiary).decorative()
            }
            .padding(.leading, 16).padding(.trailing, 14).padding(.vertical, 8)
            .frame(minHeight: 60)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

struct InterestsRoute: Hashable {}

/// Відповіді онбордингу належать пристрою, тож екран є і в гостя.
struct InterestsView: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.lg) {
                IconPill(glyph: PoruchIcons.chevronLeft, label: Copy.back, size: 46) { dismiss() }
                Text(Copy.interests).font(PoruchFont.ticket(40, .largeTitle)).kerning(-0.8).foregroundStyle(Palette.ink)
                    .accessibilityAddTraits(.isHeader)
                FlexibleChips(
                    items: categories.map { ($0.0.key, $0.1, $0.0) },
                    isSelected: { key in model.state?.interests.contains { $0.key == key } == true }
                ) { model.app.toggleInterest(category: EventCategory.companion.fromKey(key: $0)) }
                SecondaryButton(title: Copy.retake_quiz) { model.app.restartOnboarding() }
            }
            .padding(.horizontal, Space.page).padding(.top, Space.lg).padding(.bottom, Space.section)
        }
        .background(Palette.canvas)
        .statusBarBand()
        .toolbar(.hidden, for: .navigationBar).hidesTabBar()
    }
}

struct ChangePasswordSheet: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var current = ""
    @State private var newPassword = ""
    @State private var revealed = false

    private var mutating: Bool { model.state?.mutating == true }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.lg) {
                Text(Copy.update_password).font(PoruchFont.brandTitle1).kerning(-0.4).foregroundStyle(Palette.ink)
                LabelledField(label: Copy.current_password_label, text: $current, secure: !revealed) {
                    PasswordRevealToggle(revealed: $revealed)
                }
                .textContentType(.password)
                LabelledField(label: Copy.new_password, text: $newPassword, hint: Copy.password_hint, secure: !revealed)
                    .textContentType(.newPassword)
                PrimaryButton(
                    title: Copy.update_password, loading: mutating,
                    enabled: !current.isEmpty && AccountRules.shared.isPassword(value: newPassword)
                ) { model.app.changePassword(current: current, password: newPassword) }
                SecondaryButton(title: Copy.delete_account_cancel, enabled: !mutating) { dismiss() }
            }
            .padding(Space.page).padding(.top, Space.sm)
        }
        .background(Palette.canvas)
        .notice(model.state?.notice?.presented) { model.app.clearNotice() }
    }
}

/// Пароль перевіряє сервер (`deleteAccount`). Акаунт Apple підтверджує ще й через Apple: свіжий код дає серверу
/// відкликати токени Apple (App Store 5.1.1(v)). Вхід кодом з пошти — новим кодом: без нього сервер видаляє лише
/// перші ~10 хв після входу.
struct DeleteAccountSheet: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var password = ""
    @State private var revealed = false
    @State private var apple = AppleReauthorization()
    @State private var appleFailed = false
    @State private var code = ""
    @State private var codeSent = false

    private var mutating: Bool { model.state?.mutating == true }
    private var passwordless: Bool { model.state?.session.passwordless == true }
    private var viaApple: Bool { model.state?.session.viaApple == true }
    private var viaCode: Bool { model.state?.session.viaCode == true && !viaApple }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.lg) {
                Text(Copy.delete_account_title).font(PoruchFont.ticket(28, .title)).foregroundStyle(Palette.ink)
                Text(Copy.delete_account_body)
                    .font(PoruchFont.bodyText).foregroundStyle(Palette.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
                // Google чи Apple з тією ж поштою привʼязуються до наявного акаунта: показуємо, що саме видаляється.
                if let email = model.state?.library.profile?.email { who(email) }
                if !passwordless {
                    LabelledField(label: Copy.password_label, text: $password, hint: Copy.delete_account_password_hint, secure: !revealed) {
                        PasswordRevealToggle(revealed: $revealed)
                    }
                    .textContentType(.password)
                }
                if appleFailed {
                    Text(Copy.apple_sign_in_failed).font(PoruchFont.caption).foregroundStyle(Palette.danger)
                }
                if viaCode { codeConfirmation } else {
                    PrimaryButton(
                        title: viaApple ? Copy.delete_account_apple : Copy.delete_account_confirm, glyph: viaApple ? nil : PoruchIcons.trash, symbol: viaApple ? "apple.logo" : nil,
                        tone: Palette.danger, loading: mutating, enabled: passwordless || AccountRules.shared.isPassword(value: password)
                    ) { confirm() }
                }
                SecondaryButton(title: Copy.delete_account_cancel, enabled: !mutating) { dismiss() }
            }
            .padding(Space.page).padding(.top, Space.sm)
        }
        .background(Palette.canvas)
        // Банер кореня під шторкою: відмову показуємо тут.
        .notice(model.state?.notice?.presented) { model.app.clearNotice() }
    }

    private func who(_ email: String) -> some View {
        let methods = (model.state?.session.providers ?? []).sorted().compactMap { provider -> String? in
            switch provider { case "email": Copy.sign_in_method_email; case "google": "Google"; case "apple": "Apple"; default: nil }
        }
        return VStack(alignment: .leading, spacing: 6) {
            Text(Copy.settings_delete_box.uppercased()).font(PoruchFont.ticket(12, .caption)).kerning(0.96).foregroundStyle(Palette.inkTertiary)
            Text(email).textFont(16, .semibold).foregroundStyle(Palette.ink)
            if methods.count > 1 {
                Text(Copy.delete_account_methods(methods.joined(separator: " · ")))
                    .font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(.horizontal, 14).padding(.vertical, 12).frame(maxWidth: .infinity, alignment: .leading)
        .background(Palette.canvas, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Palette.hairline, lineWidth: 1))
    }

    @ViewBuilder private var codeConfirmation: some View {
        if codeSent {
            if let email = model.state?.library.profile?.email {
                Text(Copy.auth_code_sent(email)).font(PoruchFont.bodyText).foregroundStyle(Palette.ink)
                    .fixedSize(horizontal: false, vertical: true)
            }
            LabelledField(label: Copy.auth_code_field, text: $code, placeholder: "123456")
                .textContentType(.oneTimeCode).keyboardType(.numberPad)
            PrimaryButton(
                title: Copy.delete_account_confirm, glyph: PoruchIcons.trash, tone: Palette.danger, loading: mutating,
                enabled: AccountRules.shared.isCode(value: code)
            ) { model.app.deleteAccountWithCode(code: code.trimmingCharacters(in: .whitespaces)) }
            Button(Copy.auth_code_resend) { model.app.sendDeletionCode() }
                .font(PoruchFont.button).foregroundStyle(Palette.inkSecondary)
                .frame(maxWidth: .infinity).frame(minHeight: 44)
                .disabled(mutating)
        } else {
            PrimaryButton(title: Copy.auth_code_send, glyph: PoruchIcons.mail, tone: Palette.danger, loading: mutating) {
                codeSent = true
                model.app.sendDeletionCode()
            }
        }
    }

    private func confirm() {
        guard viaApple else {
            return model.app.deleteAccount(password: passwordless ? nil : password, appleAuthorizationCode: nil)
        }
        appleFailed = false
        Task {
            do {
                guard let code = try await apple.authorizationCode() else { return appleFailed = true }
                model.app.deleteAccount(password: passwordless ? nil : password, appleAuthorizationCode: code)
            } catch {
                if !SocialSignIn.isCancel(error) { appleFailed = true }
            }
        }
    }
}

/// За замовчуванням увімкнено, тож «увімкнено» показуємо лише разом із дозволом системи.
struct ReminderPreference: View {
    @EnvironmentObject var model: AppModel
    @State private var allowed = false
    @State private var denied = false

    private var enabled: Binding<Bool> {
        Binding(
            get: { allowed && (model.state?.remindersEnabled ?? true) },
            set: { isOn in
                guard isOn else { model.app.setRemindersEnabled(enabled: false); return }
                NotificationPermission.request { granted in
                    allowed = granted
                    denied = !granted
                    // Відмова — про систему, а не вибір людини: прапорець не скидаємо.
                    guard granted else { return }
                    model.app.setRemindersEnabled(enabled: true)
                    PushDelegate.registerIfAllowed()
                }
            }
        )
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            Toggle(isOn: enabled) {
                SettingLabel(title: Copy.reminders, note: denied ? nil : Copy.reminders_note)
            }
            .tint(Palette.settingsOn)
            if denied { NotificationsDenied() }
        }
        .settingRow()
        .notificationsDenied($denied, allowed: $allowed)
    }
}

/// Прапорець пристрою, за замовчуванням так; без дозволу системи «увімкнено» не показуємо.
struct DigestPreference: View {
    @EnvironmentObject var model: AppModel
    @State private var allowed = false
    @State private var denied = false
    @State private var belling = false

    private var enabled: Binding<Bool> {
        Binding(
            get: { allowed && (model.state?.digestEnabled ?? true) },
            set: { isOn in
                guard isOn else { model.app.setDigestEnabled(enabled: false); return }
                NotificationPermission.request { granted in
                    allowed = granted
                    denied = !granted
                    model.app.setDigestEnabled(enabled: granted)
                    if granted { PushDelegate.registerIfAllowed() }
                }
            }
        )
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            Toggle(isOn: enabled) {
                SettingLabel(title: Copy.digest, note: denied ? nil : Copy.digest_note)
            }
            .tint(Palette.settingsOn)
            if enabled.wrappedValue {
                BellPill(bells: model.state?.digestBells ?? [], fill: Palette.surfaceMuted) { belling = true }
            }
            if denied { NotificationsDenied() }
        }
        .settingRow()
        .sheet(isPresented: $belling) { BellSheet(app: model.app, period: nil, allowed: true) }
        .notificationsDenied($denied, allowed: $allowed)
    }
}

private struct NotificationsDenied: View {
    var body: some View {
        VStack(alignment: .leading, spacing: Space.xs) {
            Text(Copy.notifications_denied_ios).font(PoruchFont.caption).foregroundStyle(Palette.danger)
            Button {
                if let url = URL(string: UIApplication.openNotificationSettingsURLString) { UIApplication.shared.open(url) }
            } label: {
                Text(Copy.open_settings).font(PoruchFont.button).foregroundStyle(Palette.ink).tapTarget()
            }
            .buttonStyle(.plain)
        }
    }
}

private extension View {
    /// Перечитуємо й після кожного повернення: з Налаштувань чи з системного вікна сусіднього перемикача
    /// (дозвіл один на обидва).
    func notificationsDenied(_ denied: Binding<Bool>, allowed: Binding<Bool>? = nil) -> some View {
        func refresh() async {
            let status = await NotificationPermission.status()
            denied.wrappedValue = status == .denied
            allowed?.wrappedValue = status == .authorized || status == .provisional
        }
        return task { await refresh() }
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in Task { await refresh() } }
    }
}

/// Firebase вмикає й вимикає хук `PoruchAnalytics.collection` (`PoruchApplication.init`).
struct AnalyticsPreference: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        Toggle(isOn: Binding(
            get: { model.state?.analyticsEnabled ?? true },
            set: { model.app.setAnalyticsEnabled(enabled: $0) }
        )) {
            SettingLabel(title: Copy.analytics, note: Copy.analytics_note)
        }
        .tint(Palette.settingsOn)
        .settingRow()
    }
}
