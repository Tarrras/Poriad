import SwiftUI
import Shared

/// Обгортка над спільним `ProfilePresenter`: корінці, рівень, жанри, штампи й панель організатора рахує ядро.
@MainActor @Observable final class ProfileScreenModel {
    private(set) var state = ProfileScreenState.companion.Empty
    private let presenter: ProfilePresenter
    private var subscription: Subscription?

    init(app: PoruchApp) {
        presenter = ProfilePresenter(app: app)
        subscription = presenter.observe { [weak self] state in self?.state = state }
    }
    // Без `deinit`: модель живе стільки, скільки `AppModel`.
}

func passLevelName(_ level: PassLevel) -> String {
    switch level {
    case .first: Copy.pass_level_first
    case .regular: Copy.pass_level_regular
    case .soul: Copy.pass_level_soul
    default: Copy.pass_level_legend
    }
}

// MARK: - Пропуск

/// Кремовий пропуск з корінцем фарби улюбленого жанру; гість бачить порожній «№».
struct PassCard: View {
    let pass: ProfilePass
    let signedIn: Bool
    let profile: Profile?
    var edit: () -> Void = {}
    var signIn: () -> Void = {}

    private let stub: CGFloat = 104

    var body: some View {
        let shape = TicketShape(stub: stub, radius: 26, notch: 12)
        HStack(spacing: 0) {
            Group {
                if !signedIn { guestFace } else if let profile { signedFace(profile) } else { ProgressView().frame(minHeight: 160) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.leading, 20).padding(.trailing, 18).padding(.top, 20).padding(.bottom, 22)
            stubFace.frame(width: stub).frame(maxHeight: .infinity).background(paint(pass.color))
        }
        .background(Palette.paper)
        .overlay(alignment: .trailing) { PaperPerforation(vertical: true).padding(.vertical, 16).offset(x: 1.5 - stub) }
        .clipShape(shape)
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
    }

    private func signedFace(_ profile: Profile) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top) {
                InitialAvatar(name: profile.name, id: profile.userId, url: profile.avatarUrl, size: 64)
                    .background(Circle().fill(Palette.paper).padding(-3))
                    .background(Circle().fill(Palette.paperInk).padding(-5))
                    .padding(5)
                    .accessibilityHidden(true)
                Spacer(minLength: Space.sm)
                Button(action: edit) {
                    PoruchIcon(glyph: PoruchIcons.edit, size: 18).foregroundStyle(Palette.paperInk)
                        .frame(width: 40, height: 40).background(Palette.paperMuted, in: Circle())
                        .tapTarget()
                }
                .buttonStyle(PressableStyle())
                .accessibilityLabel(Copy.profile_edit)
            }
            .padding(-5)
            Text(profile.name)
                .font(PoruchFont.figure(38, .largeTitle)).foregroundStyle(Palette.paperInk)
                .lineLimit(3).minimumScaleFactor(0.7)
                .padding(.top, 14)
                .accessibilityAddTraits(.isHeader)
            if let line = subline(profile) {
                Text(line).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.paperInkSoft)
                    .padding(.top, 8)
            }
        }
    }

    private func subline(_ profile: Profile) -> String? {
        let insta = profile.instagram.flatMap { $0.isEmpty ? nil : ($0.hasPrefix("@") ? $0 : "@" + $0) }
        let since = memberSince(profile.memberSince).map { Copy.profile_member_since($0) }
        let parts = [insta, since].compactMap { $0 }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

    private var guestFace: some View {
        VStack(alignment: .leading, spacing: 0) {
            PoruchIcon(glyph: PoruchIcons.person, size: 28).foregroundStyle(Palette.paperInkSoft)
                .frame(width: 64, height: 64)
                .overlay(Circle().strokeBorder(Palette.paperInkSoft.opacity(0.45), style: StrokeStyle(lineWidth: 2.5, dash: [6, 5])))
                .accessibilityHidden(true)
            Text(Copy.pass_guest_title)
                .font(PoruchFont.figure(38, .largeTitle)).foregroundStyle(Palette.paperInk)
                .padding(.top, 14)
                .accessibilityAddTraits(.isHeader)
            Text(Copy.pass_guest_body).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.paperInkSoft)
                .padding(.top, 8)
            Button(action: signIn) {
                Text(Copy.login).font(PoruchFont.ticket(20, .headline)).foregroundStyle(Palette.paper)
                    .frame(maxWidth: .infinity).frame(minHeight: 52)
                    .background(Palette.paperInk, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
            .buttonStyle(PressableStyle())
            .padding(.top, 16)
        }
    }

    @ViewBuilder private var stubFace: some View {
        let ink = paintInk(pass.color)
        if signedIn {
            VStack(spacing: 6) {
                Text(Copy.pass_level.uppercased()).font(PoruchFont.ticket(12, .caption)).kerning(0.96).opacity(0.85)
                Text("\(pass.level?.number ?? 0)")
                    .font(PoruchFont.figure(78, .largeTitle)).monospacedDigit()
                    .lineLimit(1).minimumScaleFactor(0.5)
                if let level = pass.level {
                    Text(passLevelName(level)).font(PoruchFont.ticket(14, .caption))
                        .multilineTextAlignment(.center).padding(.horizontal, 8)
                }
            }
            .foregroundStyle(ink)
            .accessibilityElement(children: .combine)
        } else {
            VStack(spacing: 6) {
                Text("№").font(PoruchFont.figure(44, .title))
                PaperPerforation(color: ink.opacity(0.7)).frame(width: 56)
            }
            .foregroundStyle(ink)
            .accessibilityHidden(true)
        }
    }
}

// MARK: - Стрічка до наступного рівня

struct PassTape: View {
    let pass: ProfilePass
    /// Насічки наливаються раз, коли пропуск уперше з'являється.
    let filled: Bool

    private var line: String {
        guard let next = pass.next else { return Copy.pass_tape_top }
        guard pass.level != nil else { return Copy.pass_tape_first }
        return Copy.pass_tape_next(Int(pass.toNext), passLevelName(next))
    }

    var body: some View {
        let total = Int(pass.tapeTotal), done = Int(pass.tapeFilled)
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 4) {
                ForEach(0..<max(total, 1), id: \.self) { index in
                    let on = index < done
                    RoundedRectangle(cornerRadius: 4, style: .continuous)
                        .fill(on ? PanelTone.blue.fill : Palette.hairline)
                        .scaleEffect(x: 1, y: on && !filled ? 0.2 : 1, anchor: .bottom)
                        .motion(Motion.bounce(0.4).delay(0.3 + Double(index) * 0.06), value: filled)
                }
            }
            .frame(height: 22)
            .accessibilityHidden(true)
            Text(line).font(PoruchFont.ticket(19, .headline)).foregroundStyle(Palette.ink)
        }
    }
}

/// Привиди корінців під гостьовим пропуском.
struct PassGhosts: View {
    var body: some View {
        ZStack {
            ForEach([(-12.0, -70.0), (10.0, 70.0), (-2.0, 0.0)], id: \.0) { angle, x in
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .strokeBorder(Palette.hairline, style: StrokeStyle(lineWidth: 2.5, dash: [7, 5]))
                    .frame(width: 110, height: 140)
                    .offset(x: x).rotationEffect(.degrees(angle))
            }
        }
        .frame(maxWidth: .infinity).frame(height: 150)
        .accessibilityHidden(true)
    }
}

// MARK: - Панель організатора

struct OrganizerPanelCard: View {
    let panel: OrganizerPanel
    let open: () -> Void

    var body: some View {
        let tone = PanelTone.blue
        VStack(alignment: .leading, spacing: 0) {
            Text(Copy.pass_org_kicker.uppercased()).font(PoruchFont.ticket(13, .caption)).kerning(0.78)
                .foregroundStyle(Palette.paperInk)
                .padding(.horizontal, 8).padding(.top, 5).padding(.bottom, 4)
                .background(Palette.paper, in: RoundedRectangle(cornerRadius: 6, style: .continuous))
            HStack(alignment: .top, spacing: 10) {
                stat(Int(panel.came), Copy.pass_org_came(Int(panel.came)))
                stat(Int(panel.held), Copy.pass_org_held(Int(panel.held)))
                stat(Int(panel.followers), Copy.pass_org_followers(Int(panel.followers)))
            }
            .padding(.top, 16)
            Button(action: open) {
                Text(Copy.pass_org_events).font(PoruchFont.ticket(18, .headline)).foregroundStyle(Palette.paperInk)
                    .frame(maxWidth: .infinity).frame(minHeight: 48)
                    .background(Palette.paper, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
            .buttonStyle(PressableStyle())
            .padding(.top, 18)
        }
        .foregroundStyle(tone.text)
        .padding(.horizontal, 20).padding(.top, 22).padding(.bottom, 20)
        .background(tone.fill, in: RoundedRectangle(cornerRadius: Corner.panel, style: .continuous))
    }

    private func stat(_ value: Int, _ label: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("\(value)").font(PoruchFont.figure(52, .largeTitle)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6)
            Text(label).font(.subheadline.weight(.semibold)).fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }
}
