import SwiftUI
import Shared

struct TabItem: Identifiable {
    let id: Int
    let label: String
    let glyph: PoruchGlyph
    var badge: Int = 0
    var dot = false
}

private struct OpenMapKey: EnvironmentKey {
    static let defaultValue: () -> Void = {}
}

extension EnvironmentValues {
    var openMap: () -> Void {
        get { self[OpenMapKey.self] }
        set { self[OpenMapKey.self] = newValue }
    }
}

struct HidesTabBarKey: PreferenceKey {
    static let defaultValue = false
    static func reduce(value: inout Bool, nextValue: () -> Bool) { value = value || nextValue() }
}

extension View {
    /// Таббар плаває поверх застосунку: екран із власною нижньою панеллю ховає його сам. Preference, бо треба перетнути
    /// `NavigationStack`.
    func hidesTabBar() -> some View { preference(key: HidesTabBarKey.self, value: true) }
}

struct PoruchTabBar<Trailing: View>: View {
    let items: [TabItem]
    @Binding var selection: Int
    /// Тап по вже вибраній вкладці: як у системного таббара — на корінь стосу, далі вгору.
    var reselect: (Int) -> Void = { _ in }
    @ViewBuilder var trailing: Trailing
    var body: some View {
        HStack(spacing: Space.sm) {
            HStack(spacing: 0) {
                ForEach(items) { item in
                    Button { if selection == item.id { reselect(item.id) } else { selection = item.id } } label: {
                        VStack(spacing: 3) {
                            PoruchIcon(glyph: item.glyph, size: 22)
                                .overlay(alignment: .topTrailing) {
                                    if item.badge > 0 {
                                        CountBadge(count: item.badge).offset(x: 10, y: -6)
                                    } else if item.dot {
                                        Circle().fill(Palette.accent).frame(width: 8, height: 8).offset(x: 4, y: -2)
                                    }
                                }
                            Text(item.label).font(PoruchFont.overline).lineLimit(1)
                        }
                        .foregroundStyle(selection == item.id ? Palette.ink : Palette.inkTertiary)
                        .frame(maxWidth: .infinity).frame(height: 44)
                        .background {
                            if selection == item.id { Capsule().fill(Palette.ink.opacity(0.1)) }
                        }
                    }
                    .buttonStyle(PressableStyle(pressedScale: 0.94))
                    .accessibilityLabel(
                        item.badge > 0 ? Copy.a11y_unread_chats("\(item.label)", "\(item.badge)")
                            : item.dot ? Copy.a11y_tab_new_follows("\(item.label)") : item.label
                    )
                    .accessibilityAddTraits(selection == item.id ? .isSelected : [])
                    // Підписи не ростуть вище Large, тож довге натискання показує їх збільшено, як у системному таббарі.
                    .accessibilityShowsLargeContentViewer {
                        PoruchIcon(glyph: item.glyph, size: 22)
                        Text(item.label)
                    }
                }
            }
            // Для VoiceOver — «вкладка, 1 з 4», як у системного таббара.
            .accessibilityElement(children: .contain)
            .accessibilityAddTraits(.isTabBar)
            .padding(.horizontal, Space.xs).padding(.vertical, Space.sm)
            .glassSurface(radius: 32)
            trailing
        }.padding(.horizontal, Space.lg)
    }
}

struct CreateButton: View {
    var label = Copy.create
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            PoruchIcon(glyph: PoruchIcons.plus, size: 24).foregroundStyle(Palette.onBrand)
                .frame(width: 56, height: 56).background(brandGradient, in: Circle())
                .lifted(Elevation.overlay)
        }
        .buttonStyle(PressableStyle(pressedScale: 0.94))
        .accessibilityLabel(label)
    }
}
