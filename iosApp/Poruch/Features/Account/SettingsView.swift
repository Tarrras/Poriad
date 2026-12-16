import SwiftUI
import Shared

struct SettingsRoute: Hashable {}
struct BlockedRoute: Hashable {}

/// Зелений перемикач налаштувань (`.tg` превʼю).
let settingsOn = paint(.sport)

/// Назва рядка вузьким шрифтом і пояснення під нею.
struct SettingLabel: View {
    let title: String
    var note: String? = nil
    var tone: Color = Palette.ink
    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(title).font(PoruchFont.ticket(19, .headline)).foregroundStyle(tone)
            if let note {
                Text(note).font(.subheadline.weight(.medium)).foregroundStyle(Palette.inkSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

extension View {
    func settingRow() -> some View {
        padding(.leading, 16).padding(.trailing, 14).padding(.vertical, 10).frame(minHeight: 58)
    }
}

/// Тексти ті самі, що були в профілі; вихід тепер питає.
struct SettingsView: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var showAuth = false
    @State private var deleting = false
    @State private var changingPassword = false
    @State private var signingOut = false
    @State private var sharingApp: ShareText?

    private var signedIn: Bool { model.state?.signedIn == true }
    private var blocked: Int { model.state?.library.blocked.count ?? 0 }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                IconPill(glyph: PoruchIcons.chevronLeft, label: Copy.back, size: 46) { dismiss() }
                    .padding(.horizontal, Space.page).padding(.top, Space.sm)
                Text(Copy.settings_title).font(PoruchFont.ticket(40, .largeTitle)).kerning(-0.8).foregroundStyle(Palette.ink)
                    .accessibilityAddTraits(.isHeader)
                    .padding(.horizontal, Space.page).padding(.top, 14)

                label(Copy.notifications_section)
                group {
                    DigestPreference()
                    if signedIn { line; ReminderPreference() }
                }

                label(Copy.privacy_section)
                group {
                    AnalyticsPreference()
                    if signedIn && model.state?.session.passwordless != true {
                        line
                        row(Copy.update_password) { changingPassword = true }
                    }
                    if signedIn && blocked > 0 {
                        line
                        NavigationLink(value: BlockedRoute()) {
                            HStack(spacing: 14) {
                                SettingLabel(title: Copy.blocked_section)
                                Text("\(blocked)").font(PoruchFont.ticket(19, .headline)).foregroundStyle(Palette.inkSecondary)
                                chevron
                            }
                            .settingRow().contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }

                label(Copy.about_app)
                group {
                    row(Copy.share_app, glyph: PoruchIcons.share) {
                        model.app.appShared()
                        sharingApp = ShareText(text: Copy.share_app_text("\(StoreLinks.shared.SHARE)"))
                    }
                    line
                    row(Copy.rate_app, note: Copy.rate_app_subtitle_ios, glyph: PoruchIcons.star) {
                        model.app.rateAppOpened()
                        open(StoreLinks.shared.APP_STORE_REVIEW)
                    }
                    line
                    row(Copy.contact_support, note: LegalLinks.shared.SUPPORT_EMAIL) { open("mailto:" + LegalLinks.shared.SUPPORT_EMAIL) }
                    line
                    row(Copy.privacy_policy) { open(LegalLinks.shared.PRIVACY) }
                    line
                    row(Copy.terms_of_use) { open(LegalLinks.shared.TERMS) }
                }

                if signedIn {
                    group {
                        row(Copy.logout, note: model.state?.library.profile?.email, glyph: nil, chevron: false) { signingOut = true }
                        line
                        row(Copy.delete_account, tone: Palette.danger, glyph: nil, chevron: false) { deleting = true }
                    }
                    .padding(.top, 18)
                } else {
                    Button { showAuth = true } label: {
                        Text(Copy.login).font(PoruchFont.ticket(20, .headline)).foregroundStyle(Palette.onBrand)
                            .frame(maxWidth: .infinity).frame(minHeight: 54)
                            .background(Palette.ink, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .buttonStyle(PressableStyle())
                    .padding(.horizontal, Space.page).padding(.top, 28)
                }

                version.padding(.top, 34)
            }
            .padding(.bottom, Space.section)
        }
        .background(Palette.canvas)
        .statusBarBand()
        .toolbar(.hidden, for: .navigationBar).hidesTabBar()
        .sheet(isPresented: $showAuth) { NavigationStack { AuthView() } }
        // Лише `.large`: на `.medium` з клавіатурою пароля ховалась головна дія.
        .sheet(isPresented: $deleting) { DeleteAccountSheet().presentationDetents([.large]) }
        .sheet(isPresented: $changingPassword) { ChangePasswordSheet().presentationDetents([.large]) }
        .sheet(isPresented: $signingOut) { SignOutSheet().presentationDetents([.medium]) }
        .sheet(item: $sharingApp) { share in ActivitySheet(items: [share.text]).presentationDetents([.medium, .large]) }
        .onChange(of: (model.state?.notice as? AppNoticeTold)?.message) { _, message in
            if message == .passwordChanged { changingPassword = false }
        }
        .onChange(of: signedIn) { _, signedIn in if !signedIn { deleting = false; signingOut = false } }
    }

    private func label(_ text: String) -> some View {
        Text(text.uppercased()).font(PoruchFont.ticket(14, .caption)).kerning(1.12).foregroundStyle(Palette.inkTertiary)
            .accessibilityAddTraits(.isHeader)
            .padding(.horizontal, 20).padding(.top, 28).padding(.bottom, 10)
    }

    private func group<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        VStack(spacing: 0) { content() }
            .background(Palette.surface, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(Palette.edge, lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
            .padding(.horizontal, 16)
    }

    private var line: some View { Divider().overlay(Palette.hairline) }

    private var chevron: some View {
        PoruchIcon(glyph: PoruchIcons.chevronRight, size: 18).foregroundStyle(Palette.inkTertiary).decorative()
    }

    private func row(_ title: String, note: String? = nil, tone: Color = Palette.ink, glyph: PoruchGlyph? = nil,
                     chevron: Bool = true, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 14) {
                SettingLabel(title: title, note: note, tone: tone)
                if let glyph {
                    PoruchIcon(glyph: glyph, size: 20).foregroundStyle(Palette.ink).decorative()
                } else if chevron {
                    self.chevron
                }
            }
            .settingRow().contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private var version: some View {
        let info = Bundle.main.infoDictionary
        return VStack(spacing: 8) {
            PoruchIcon(glyph: PoruchIcons.ticket, size: 28).decorative()
            Text(Copy.settings_version(info?["CFBundleShortVersionString"] as? String ?? "—", info?["CFBundleVersion"] as? String ?? "—")
                .uppercased())
                .font(PoruchFont.ticket(14, .caption)).kerning(0.84)
        }
        .foregroundStyle(Palette.inkTertiary)
        .frame(maxWidth: .infinity)
    }

    private func open(_ url: String) { if let url = URL(string: url) { UIApplication.shared.open(url) } }
}

private struct SignOutSheet: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(Copy.settings_signout_title).font(PoruchFont.ticket(28, .title)).foregroundStyle(Palette.ink)
                .accessibilityAddTraits(.isHeader)
            Text(Copy.settings_signout_body).font(.callout.weight(.medium)).foregroundStyle(Palette.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 10)
            Button { dismiss(); model.app.signOut() } label: {
                Text(Copy.settings_signout_confirm).font(PoruchFont.ticket(19, .headline)).foregroundStyle(Palette.onBrand)
                    .frame(maxWidth: .infinity).frame(minHeight: 52)
                    .background(Palette.ink, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
            .buttonStyle(PressableStyle())
            .padding(.top, 20)
            Button { dismiss() } label: {
                Text(Copy.cancel).font(PoruchFont.ticket(18, .headline)).foregroundStyle(Palette.ink)
                    .frame(maxWidth: .infinity).frame(minHeight: 48)
            }
            .buttonStyle(.plain)
            .padding(.top, 10)
        }
        .padding(.horizontal, 20).padding(.top, 22).padding(.bottom, 30)
        .frame(maxHeight: .infinity, alignment: .top)
        .background(Palette.surfaceRaised)
    }
}

struct BlockedView: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                IconPill(glyph: PoruchIcons.chevronLeft, label: Copy.back, size: 46) { dismiss() }
                Text(Copy.blocked_section).font(PoruchFont.ticket(40, .largeTitle)).kerning(-0.8).foregroundStyle(Palette.ink)
                    .accessibilityAddTraits(.isHeader)
                    .padding(.top, 14).padding(.bottom, 20)
                VStack(spacing: 0) {
                    ForEach(Array((model.state?.library.blocked ?? []).enumerated()), id: \.element.userId) { position, person in
                        if position > 0 { Divider().overlay(Palette.hairline) }
                        HStack(spacing: Space.md) {
                            SettingLabel(title: person.name.isEmpty ? Copy.chat_member : person.name)
                            Button { model.app.unblockUser(userId: person.userId) } label: {
                                Text(Copy.unblock).font(PoruchFont.ticket(17, .headline)).foregroundStyle(Palette.ink).tapTarget()
                            }
                            .buttonStyle(.plain)
                        }
                        .settingRow()
                    }
                }
                .background(Palette.surface, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(Palette.edge, lineWidth: 1))
            }
            .padding(.horizontal, Space.page).padding(.top, Space.sm).padding(.bottom, Space.section)
        }
        .background(Palette.canvas)
        .statusBarBand()
        .toolbar(.hidden, for: .navigationBar).hidesTabBar()
        .onChange(of: model.state?.library.blocked.isEmpty) { _, empty in if empty == true { dismiss() } }
    }
}
