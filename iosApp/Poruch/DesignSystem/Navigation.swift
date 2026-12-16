import SwiftUI
import Shared

struct TabItem: Identifiable {
    let id: Int
    let label: String
    let glyph: PoruchGlyph
    /// Залита іконка вибраної вкладки на кремовому міні-квитку.
    let selectedGlyph: PoruchGlyph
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

/// Таббар-квиток (docs/design-live.md): чотири вкладки й корінець «+» праворуч одним квитком; вибрану вкладку
/// позначає кремовий міні-квиток, що переїжджає під вкладками.
struct PoruchTabBar: View {
    let items: [TabItem]
    @Binding var selection: Int
    /// Тап по вже вибраній вкладці: як у системного таббара — на корінь стосу, далі вгору.
    var reselect: (Int) -> Void = { _ in }
    let createLabel: String
    let create: () -> Void
    @Environment(\.dynamicTypeSize) private var typeSize

    private static let height: CGFloat = 64
    private static let stub: CGFloat = 66
    private static let shape = TicketShape(stub: stub, radius: 22, notch: 8)

    var body: some View {
        // Підписи ростуть до xxLarge, далі лишаються самі іконки, а назва — у доступності й Large Content Viewer.
        let iconsOnly = typeSize > .xxLarge
        HStack(spacing: 0) {
            tabs(iconsOnly: iconsOnly)
            createStub
        }
        .frame(height: Self.height)
        // Корінець фарбуємо на всю площу квитка: окремий шар на ширину корінця обрізався б власним кутом.
        .background { ZStack { Palette.tabBar; TrailingStrip(width: Self.stub).fill(paint(.art)) } }
        .overlay(alignment: .trailing) {
            PaperPerforation(vertical: true, color: Palette.tabBar, gap: 6.9).padding(.vertical, 12).offset(x: 1.5 - Self.stub)
        }
        .clipShape(Self.shape)
        // Тінь — від нерухомої форми позаду, а не від вмісту: міні-квиток рухається, тінь не перераховується.
        .background { Self.shape.fill(Palette.tabBar).shadow(color: Palette.shadowTabBar, radius: 8, y: 10) }
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
        .padding(.horizontal, Space.lg)
    }

    private func tabs(iconsOnly: Bool) -> some View {
        HStack(spacing: 0) {
            ForEach(items) { item in
                let on = selection == item.id
                Button { if on { reselect(item.id) } else { selection = item.id } } label: {
                    VStack(spacing: 4) {
                        TabGlyph(item: item, on: on)
                        if !iconsOnly {
                            Text(item.label).font(PoruchFont.ticket(11, .caption2)).textCase(.uppercase).kerning(0.66)
                                .lineLimit(1).minimumScaleFactor(0.8)
                                // Не ширше за міні-квиток: великий шрифт стискає підпис, а не виходить за краї.
                                .padding(.horizontal, 6)
                                .foregroundStyle(on ? Palette.paperInk : Palette.tabOff)
                                .motion(.easeInOut(duration: 0.18), value: on)
                        }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity).contentShape(Rectangle())
                }
                .buttonStyle(TabPress())
                .accessibilityLabel(
                    item.badge > 0 ? Copy.a11y_unread_chats("\(item.label)", "\(item.badge)")
                        : item.dot ? Copy.a11y_tab_new_follows("\(item.label)") : item.label
                )
                .accessibilityAddTraits(on ? .isSelected : [])
                .accessibilityShowsLargeContentViewer {
                    PoruchIcon(glyph: on ? item.selectedGlyph : item.glyph, size: 24)
                    Text(item.label)
                }
            }
        }
        .padding(.horizontal, 6)
        .background(alignment: .topLeading) { SelectedChip(index: items.firstIndex { $0.id == selection } ?? 0, count: items.count) }
        // Переліт пружини ховається під корінець «+», як у превʼю, а не лягає на перфорацію.
        .clipped()
        // Для VoiceOver — «вкладка, 1 з 4», як у системного таббара.
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isTabBar)
    }

    private var createStub: some View {
        Button(action: create) {
            PoruchIcon(glyph: PoruchIcons.plusBold, size: 28).foregroundStyle(Palette.paperInk)
                .dynamicTypeSize(.large)
                .frame(width: Self.stub, height: Self.height).contentShape(Rectangle())
        }
        .buttonStyle(StubPress())
        .accessibilityLabel(createLabel)
        .coachTarget(.create)
    }
}

/// Кремовий міні-квиток під вибраною вкладкою: один шар, що переїжджає за індексом і сідає з нахилу.
private struct SelectedChip: View {
    let index: Int
    let count: Int
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private struct Landing { var angle = 0.0; var scale = 1.0 }
    private static let spring = Spring(response: 0.5, dampingRatio: 0.68)

    var body: some View {
        GeometryReader { geo in
            let column = (geo.size.width - 12) / CGFloat(max(count, 1))
            let size = CGSize(width: column - 6, height: geo.size.height - 12)
            chip(size)
                .offset(x: 6 + 3 + column * CGFloat(index), y: 6)
                .motion(.spring(response: 0.5, dampingFraction: 0.68), value: index)
        }
        .accessibilityHidden(true)
    }

    @ViewBuilder private func chip(_ size: CGSize) -> some View {
        let ticket = TicketShape(vertical: true, stub: size.height / 2, radius: 13, notch: 5).fill(Palette.paper)
            .frame(width: size.width, height: size.height)
        if reduceMotion {
            ticket
        } else {
            ticket.keyframeAnimator(initialValue: Landing(), trigger: index) { view, landing in
                view.rotationEffect(.degrees(landing.angle)).scaleEffect(landing.scale)
            } keyframes: { _ in
                KeyframeTrack(\.angle) { MoveKeyframe(-7); SpringKeyframe(0, duration: 0.5, spring: Self.spring) }
                KeyframeTrack(\.scale) { MoveKeyframe(0.92); SpringKeyframe(1, duration: 0.5, spring: Self.spring) }
            }
        }
    }
}

/// Контурна іконка невибраної вкладки й залита — вибраної; лічильник і крапка над іконкою.
private struct TabGlyph: View {
    let item: TabItem
    let on: Bool
    @Environment(\.tabPressed) private var pressed

    var body: some View {
        ZStack {
            PoruchIcon(glyph: item.glyph, size: 24).foregroundStyle(Palette.tabOff).opacity(on ? 0 : 1)
            // Залита — одним шаром: штрих і заливка накладаються, і з прозорістю переходу шов стало б видно.
            PoruchIcon(glyph: item.selectedGlyph, size: 24).foregroundStyle(Palette.paperInk).compositingGroup().opacity(on ? 1 : 0)
        }
        .motion(.easeInOut(duration: 0.14), value: on)
        .overlay(alignment: .topLeading) {
            if item.badge > 0 {
                Text("\(min(item.badge, 99))").font(PoruchFont.ticket(11, .caption2)).foregroundStyle(Palette.paperInk)
                    .padding(.horizontal, 5).frame(minWidth: 18, minHeight: 18)
                    .background(Palette.tabCount, in: Capsule())
                    .background { Capsule().fill(Palette.tabBar).padding(-2.5) }
                    .fixedSize()
                    .offset(x: 15, y: -7)
            } else if item.dot {
                Circle().fill(Palette.tabCount).frame(width: 8, height: 8)
                    .background { Circle().fill(Palette.tabBar).padding(-2.5) }
                    .offset(x: 18, y: -1)
            }
        }
        .dynamicTypeSize(.large)
        .scaleEffect(pressed ? 0.9 : 1)
        .motion(.easeOut(duration: 0.2), value: pressed)
    }
}

private struct TabPressedKey: EnvironmentKey {
    static let defaultValue = false
}

private extension EnvironmentValues {
    var tabPressed: Bool {
        get { self[TabPressedKey.self] }
        set { self[TabPressedKey.self] = newValue }
    }
}

/// Дотик до вкладки стискає лише іконку.
private struct TabPress: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.environment(\.tabPressed, configuration.isPressed)
    }
}

/// «+» стискається й повертається на чверть оберту; з «Менше руху» — без обертання.
private struct StubPress: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.86 : 1)
            .rotationEffect(.degrees(configuration.isPressed && !reduceMotion ? 90 : 0))
            .animation(Motion.bounce(0.25), value: configuration.isPressed)
    }
}

private struct TrailingStrip: Shape {
    let width: CGFloat
    func path(in rect: CGRect) -> Path { Path(CGRect(x: rect.maxX - width, y: rect.minY, width: width, height: rect.height)) }
}
