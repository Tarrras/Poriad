import SwiftUI
import Shared

struct SearchField: View {
    @Environment(\.colorScheme) private var scheme
    private var darkStroke: Double { scheme == .dark ? 1 : 0 }
    @Binding var text: String
    var placeholder: String
    var label = Copy.a11y_search_events
    var activeFilters: Int = 0
    var onFilters: (() -> Void)?
    var body: some View {
        HStack(spacing: Space.sm) {
            HStack(spacing: Space.md) {
                PoruchIcon(glyph: PoruchIcons.search, size: 18).foregroundStyle(Palette.inkSecondary)
                TextField("", text: $text, prompt: Text(placeholder).foregroundStyle(Palette.inkTertiary))
                    .font(PoruchFont.bodyText).foregroundStyle(Palette.ink).tint(Palette.ink)
                    .submitLabel(.search).accessibilityLabel(label)
                if !text.isEmpty {
                    Button { text = "" } label: { PoruchIcon(glyph: PoruchIcons.closeCircle, size: 20).foregroundStyle(Palette.inkTertiary).tapTarget() }
                        .accessibilityLabel(Copy.clear_search)
                }
            }
            .padding(.horizontal, Space.lg).frame(height: 50)
            .background(Palette.surface, in: Capsule())
            .overlay(Capsule().strokeBorder(Palette.hairline, lineWidth: 1).opacity(darkStroke))
            if let onFilters {
                IconPill(glyph: PoruchIcons.filters, label: Copy.filters, action: onFilters)
                    .overlay(alignment: .topTrailing) {
                        if activeFilters > 0 {
                            Text("\(activeFilters)").font(PoruchFont.overline).foregroundStyle(Palette.onBrand)
                                .frame(width: 18, height: 18).background(Palette.accentText, in: Circle()).offset(x: 2, y: -2)
                        }
                    }
            }
        }
    }
}

/// Власний текст поля, нагору — лише після паузи: інакше кожна літера перемальовувала весь екран разом із мапою.
struct SearchBar: View {
    let placeholder: String
    let initial: String
    var activeFilters: Int = 0
    var onFilters: (() -> Void)?
    let onSettled: (String) -> Void

    @State private var text: String
    /// Що поле саме віддало нагору: повернення цього ж значення — луна, а не зміна ззовні.
    @State private var sent: String

    init(
        placeholder: String,
        initial: String,
        activeFilters: Int = 0,
        onFilters: (() -> Void)? = nil,
        onSettled: @escaping (String) -> Void
    ) {
        self.placeholder = placeholder
        self.initial = initial
        self.activeFilters = activeFilters
        self.onFilters = onFilters
        self.onSettled = onSettled
        _text = State(initialValue: initial)
        _sent = State(initialValue: initial)
    }

    var body: some View {
        SearchField(text: $text, placeholder: placeholder, activeFilters: activeFilters, onFilters: onFilters)
            .onSettled(text, after: .milliseconds(searchSettle)) { sent = $0; onSettled($0) }
            // Текст ззовні поле мусить показати, інакше фільтр діє невидимо. Власну луну пропускаємо: вона затерла б літери,
            // набрані поки йшла.
            .onChange(of: initial) { _, value in
                guard value != sent else { return }
                sent = value; text = value
            }
    }
}

private let searchSettle = 250

struct IconPill: View {
    @Environment(\.colorScheme) private var scheme
    let glyph: PoruchGlyph
    let label: String
    var selected: Bool = false
    var size: CGFloat = 48
    var offFill: Color = Palette.surface
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            PoruchIcon(glyph: glyph, size: 20)
                .foregroundStyle(selected ? Palette.onBrand : Palette.ink)
                .frame(width: size, height: size)
                .background {
                    if selected { Circle().fill(brandGradient) } else { Circle().fill(offFill) }
                }
                .overlay(Circle().strokeBorder(Palette.hairline, lineWidth: selected || scheme == .light ? 0 : 1))
                .tapTarget()
        }
        .buttonStyle(PressableStyle())
        .accessibilityLabel(label)
    }
}

struct CategoryDot: View {
    let category: EventCategory
    var size: CGFloat = 8
    var body: some View { Circle().fill(categoryInk(category)).frame(width: size, height: size) }
}

struct Chip: View {
    @Environment(\.colorScheme) private var scheme
    let label: String
    var glyph: PoruchGlyph?
    var dot: EventCategory?
    var trailingGlyph: PoruchGlyph?
    var badge: Int = 0
    let selected: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: Space.sm) {
                if let dot {
                    Circle().fill(selected ? Palette.onBrand : categoryInk(dot)).frame(width: 8, height: 8)
                } else if let glyph {
                    PoruchIcon(glyph: glyph, size: 15)
                        .foregroundStyle(selected ? Palette.onBrand : Palette.inkSecondary)
                }
                Text(label).font(PoruchFont.label)
                if let trailingGlyph {
                    PoruchIcon(glyph: trailingGlyph, size: 13)
                        .foregroundStyle(selected ? Palette.onBrand : Palette.inkSecondary)
                }
                if badge > 0 { CountBadge(count: badge) }
            }
            .foregroundStyle(selected ? Palette.onBrand : Palette.ink)
            // Найменша, а не стала висота: з великим текстом чип росте, а не випускає підпис за капсулу.
            .padding(.horizontal, Space.lg).padding(.vertical, Space.xs).frame(minHeight: 38)
            .background {
                if selected { Capsule().fill(brandGradient) } else { Capsule().fill(Palette.surface) }
            }
            .overlay(Capsule().strokeBorder(Palette.hairline, lineWidth: selected || scheme == .light ? 0 : 1))
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityValue(badge > 0 ? Copy.unread_messages_a11y("\(badge)") : "")
    }
}

/// Стан приходить зі спільного шару; тап лише просить його змінити.
struct FollowPill: View {
    let following: Bool
    /// Лише дзвінок; підпис читає VoiceOver.
    var iconOnly = false
    let action: () -> Void
    private var label: String { following ? Copy.following : Copy.follow }
    private var glyph: PoruchGlyph { following ? PoruchIcons.bellActive : PoruchIcons.bell }
    var body: some View {
        if iconOnly {
            IconPill(glyph: glyph, label: label, selected: following, size: 40, action: action)
                .accessibilityAddTraits(following ? .isSelected : [])
        } else {
            Chip(label: label, glyph: glyph, selected: following, action: action)
        }
    }
}

struct SegmentedPill: View {
    let items: [String]
    let selection: Int
    let select: (Int) -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize
    @Namespace private var thumb
    var body: some View {
        let stacked = typeSize.isAccessibilitySize
        let row = stacked ? AnyLayout(VStackLayout(spacing: 0)) : AnyLayout(HStackLayout(spacing: 0))
        row {
            ForEach(Array(items.enumerated()), id: \.offset) { index, title in
                Button { if index != selection { select(index) } } label: {
                    Text(title).font(PoruchFont.button).lineLimit(1).minimumScaleFactor(0.7)
                        .foregroundStyle(index == selection ? Palette.ink : Palette.inkSecondary)
                        .padding(.horizontal, Space.sm)
                        .frame(maxWidth: .infinity).frame(minHeight: 40)
                        .background {
                            if index == selection {
                                Capsule().fill(Palette.surface).matchedGeometryEffect(id: "thumb", in: thumb)
                            }
                        }
                        // Ціль 44 pt: 2 pt відступу контейнера належать кнопці, а не порожнечі.
                        .padding(.vertical, 2)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(index == selection ? .isSelected : [])
            }
        }
        .padding(.horizontal, 4).padding(.vertical, stacked ? 4 : 2)
        .background(Palette.brandContainer, in: RoundedRectangle(cornerRadius: stacked ? Corner.md : 999, style: .continuous))
        .motion(Motion.spring, value: selection)
    }
}

struct CategoryTile: View {
    let category: EventCategory
    let selected: Bool
    var counted = false
    /// Nil — видача ще їде: рядок порожній, а не старе число.
    var count: Int?
    let action: () -> Void
    /// Нуль — тиха плитка, але натискна: вибрана мусить зніматись.
    private var empty: Bool { count == 0 }
    var body: some View {
        Button(action: action) {
            VStack(spacing: Space.sm) {
                PoruchIcon(glyph: categoryGlyph(category), size: 24)
                    .foregroundStyle(empty ? Palette.inkTertiary : categoryInk(category))
                    .frame(width: 60, height: 60)
                    .background {
                        let shape = RoundedRectangle(cornerRadius: Corner.md, style: .continuous)
                        if empty { shape.fill(Palette.surfaceMuted) } else { shape.fill(categoryGradient(category)) }
                    }
                    .overlay(
                        RoundedRectangle(cornerRadius: Corner.md, style: .continuous)
                            .strokeBorder(Palette.ink, lineWidth: selected ? 2 : 0)
                    )
                // Вище xLarge стиснення не рятує («Конфере…»), тож підпис далі не росте; VoiceOver читає назву повністю.
                VStack(spacing: 0) {
                    Text(categoryName(category)).font(PoruchFont.label).lineLimit(1).minimumScaleFactor(0.7)
                    // Пробіл, поки числа нема: плитки не підскакують, коли воно приходить.
                    if counted { Text(count.map { "\($0)" } ?? " ").font(PoruchFont.caption.monospacedDigit()).lineLimit(1) }
                }
                .dynamicTypeSize(...DynamicTypeSize.xLarge)
                .foregroundStyle(selected ? Palette.ink : empty ? Palette.inkTertiary : Palette.inkSecondary)
            }.frame(width: 76)
        }
        .buttonStyle(PressableStyle())
        .accessibilityLabel(count.map { "\(categoryName(category)), \(Copy.category_events($0))" } ?? categoryName(category))
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}
