import SwiftUI
import Shared

enum BadgeTone { case brand, success, accent, danger, neutral }

struct StatusBadge: View {
    let text: String
    var tone: BadgeTone = .neutral
    var glyph: PoruchGlyph?
    var onPhoto: Bool = false
    private var colors: (Color, Color) {
        switch tone {
        case .brand: return (Palette.brandContainer, Palette.onBrandContainer)
        case .success: return (Palette.successContainer, Palette.onSuccessContainer)
        case .accent: return (Palette.accentContainer, Palette.onAccentContainer)
        case .danger: return (Palette.dangerContainer, Palette.danger)
        case .neutral: return (Palette.surfaceMuted, Palette.inkSecondary)
        }
    }
    var body: some View {
        HStack(spacing: Space.xs) {
            if let glyph { PoruchIcon(glyph: glyph, size: 13) }
            Text(text.uppercased()).font(PoruchFont.overline).kerning(1.0)
        }
        .foregroundStyle(onPhoto && (tone == .neutral || tone == .brand) ? Palette.ink : colors.1)
        // Не вище Accessibility 1: на фото плашка інакше закривала пів постера.
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        .padding(.horizontal, Space.md).padding(.vertical, 5)
        .background {
            if onPhoto {
                Capsule().fill(Palette.surface.opacity(0.92))
                    .overlay(Capsule().strokeBorder(.black.opacity(0.06), lineWidth: 1))
                    .shadow(color: .black.opacity(0.22), radius: 6, y: 2)
            } else {
                Capsule().fill(toneGradient(colors.0, colors.1))
            }
        }
    }
}

/// Двійник `PoruchSheet` на Android. Змах униз = другорядна дія: `onDismiss` у `.sheet` має викликати її, якщо кнопку
/// не натиснули.
struct PromptSheet: View {
    let title: String
    let message: String
    /// Зразок сповіщення, про яке питаємо.
    var note: PushNote?
    let primary: String
    var secondary: String?
    let onPrimary: () -> Void
    var onSecondary: () -> Void = {}
    @Environment(\.dismiss) private var dismiss
    @State private var height: CGFloat = 320
    var body: some View {
        // Прокрутка дає вмісту повну висоту: без неї тексти стискались до стартових 320, і замір лишався малим.
        ScrollView {
            VStack(alignment: .leading, spacing: Space.md) {
                Text(title).font(PoruchFont.brandTitle2).kerning(-0.2).foregroundStyle(Palette.ink)
                if let note { PushCard(note: note).padding(.top, Space.sm).padding(.bottom, Space.lg) }
                Text(message).font(PoruchFont.bodyText).foregroundStyle(Palette.inkSecondary).padding(.bottom, Space.sm)
                PrimaryButton(title: primary) { dismiss(); onPrimary() }
                if let secondary { SecondaryButton(title: secondary) { dismiss(); onSecondary() } }
            }
            .padding(.horizontal, Space.page).padding(.top, Space.xl).padding(.bottom, Space.section)
            .frame(maxWidth: .infinity, alignment: .leading)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
        .presentationBackground(Palette.canvas)
    }
}

let buttonShape = RoundedRectangle(cornerRadius: Corner.md, style: .continuous)

struct PrimaryButton: View {
    let title: String
    var glyph: PoruchGlyph?
    /// SF Symbol лише для чужих знаків, яких у наборі бути не може (логотип Apple).
    var symbol: String?
    var tone: Color?
    var loading: Bool = false
    var enabled: Bool = true
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: Space.sm) {
                if loading { ProgressView().tint(enabled ? Palette.onBrand : Palette.inkTertiary) }
                else if let glyph { PoruchIcon(glyph: glyph, size: 18) }
                else if let symbol { Image(systemName: symbol).font(.system(size: 15, weight: .semibold)) }
                Text(title).font(PoruchFont.button).lineLimit(2).multilineTextAlignment(.center)
            }
            .foregroundStyle(enabled ? Palette.onBrand : Palette.inkTertiary)
            .padding(.horizontal, Space.xxl).padding(.vertical, Space.sm).frame(minHeight: 52).frame(maxWidth: .infinity)
            .background {
                switch (enabled, tone) {
                case (false, _): buttonShape.fill(Palette.brandContainer.opacity(0.55))
                case (true, .some(let tone)): buttonShape.fill(tone)
                case (true, .none): buttonShape.fill(brandGradient)
                }
            }
        }
        .buttonStyle(PressableStyle())
        .disabled(!enabled || loading)
    }
}

struct SecondaryButton: View {
    let title: String
    var glyph: PoruchGlyph?
    /// SF Symbol лише для чужих знаків, яких у наборі бути не може (логотип Apple).
    var symbol: String?
    var tone: Color?
    var enabled: Bool = true
    var lines = 2
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: Space.sm) {
                if let glyph { PoruchIcon(glyph: glyph, size: 18) }
                else if let symbol { Image(systemName: symbol).font(.system(size: 15, weight: .semibold)) }
                Text(title).font(PoruchFont.button).lineLimit(lines).multilineTextAlignment(.center)
            }
            .foregroundStyle(enabled ? tone ?? Palette.ink : Palette.inkTertiary)
            .padding(.horizontal, Space.xxl).padding(.vertical, Space.sm).frame(minHeight: 52).frame(maxWidth: .infinity)
            .background(Palette.brandContainer, in: buttonShape)
        }
        .buttonStyle(PressableStyle())
        .disabled(!enabled)
    }
}

/// Головна дія живого «Корінця»: чорнило з полотняним друком, голос квитка.
struct InkButton: View {
    let title: String
    var enabled = true
    /// На всю ширину й 58 pt — кнопки онбордингу.
    var wide = false
    var glyph: PoruchGlyph?
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 10) {
                if let glyph { PoruchIcon(glyph: glyph, size: 20) }
                Text(title).font(PoruchFont.ticket(20, .title3)).lineLimit(2).multilineTextAlignment(.center)
            }
            .foregroundStyle(enabled ? Palette.onBrand : Palette.inkTertiary)
            .padding(.horizontal, 22).frame(maxWidth: wide ? .infinity : nil, minHeight: wide ? 58 : 52)
            .background(enabled ? Palette.ink : Palette.brandContainer, in: buttonShape)
        }
        .buttonStyle(PressableStyle())
        .disabled(!enabled)
    }
}

/// Друга дія: поверхня з обведенням чорнилом 2 pt.
struct OutlineButton: View {
    let title: String
    var glyph: PoruchGlyph?
    var enabled = true
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: Space.sm) {
                if let glyph { PoruchIcon(glyph: glyph, size: 18) }
                Text(title).font(PoruchFont.ticket(18, .headline)).lineLimit(2).multilineTextAlignment(.center)
            }
            .foregroundStyle(enabled ? Palette.ink : Palette.inkTertiary)
            .padding(.horizontal, Space.xxl).frame(minHeight: 52).frame(maxWidth: .infinity)
            .background(Palette.surface, in: buttonShape)
            .overlay(buttonShape.strokeBorder(enabled ? Palette.ink : Palette.hairline, lineWidth: 2))
        }
        .buttonStyle(PressableStyle())
        .disabled(!enabled)
    }
}
