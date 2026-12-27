import SwiftUI
import Shared

/// Токени дизайну; ті самі значення в androidApp/.../ui/Tokens.kt.

extension UIColor {
    convenience init(rgb: UInt32) {
        self.init(
            red: CGFloat((rgb >> 16) & 0xFF) / 255, green: CGFloat((rgb >> 8) & 0xFF) / 255,
            blue: CGFloat(rgb & 0xFF) / 255, alpha: 1
        )
    }
}

extension Color {
    init(light: UInt32, dark: UInt32, lightAlpha: CGFloat = 1, darkAlpha: CGFloat = 1) {
        self.init(UIColor {
            $0.userInterfaceStyle == .dark
                ? UIColor(rgb: dark).withAlphaComponent(darkAlpha)
                : UIColor(rgb: light).withAlphaComponent(lightAlpha)
        })
    }
}

private func blend(_ a: UInt32, _ b: UInt32, _ t: CGFloat) -> UIColor {
    func channel(_ value: UInt32, _ shift: UInt32) -> CGFloat { CGFloat((value >> shift) & 0xFF) / 255 }
    return UIColor(
        red: channel(a, 16) + (channel(b, 16) - channel(a, 16)) * t,
        green: channel(a, 8) + (channel(b, 8) - channel(a, 8)) * t,
        blue: channel(a, 0) + (channel(b, 0) - channel(a, 0)) * t,
        alpha: 1
    )
}

enum Palette {
    static let brand = Color(light: 0x1B1712, dark: 0xF6F0E4)
    static let brandPressed = Color(light: 0x35302A, dark: 0xDAD3C6)
    static let brandContainer = Color(light: 0xE8E1D4, dark: 0x302B24)
    static let onBrandContainer = Color(light: 0x1B1712, dark: 0xF6F0E4)
    static let onBrand = Color(light: 0xFFFFFF, dark: 0x1B1712)

    static let accent = Color(light: 0xE0582F, dark: 0xFF8A5B)
    /// `accent` для дрібного тексту: сам `accent` на квитку дає лише 3,7:1. Заливкам і крапкам — `accent`.
    static let accentText = Color(light: 0xB93F1C, dark: 0xFF8A5B)
    static let accentContainer = Color(light: 0xFDE7DF, dark: 0x3F2419)
    static let onAccentContainer = Color(light: 0x7A2E14, dark: 0xFFD9C8)

    static let success = Color(light: 0x2C794C, dark: 0x5DC389)
    static let successContainer = Color(light: 0xDFF3E6, dark: 0x16311F)
    static let onSuccessContainer = Color(light: 0x1B4C2F, dark: 0xBFEBD0)

    static let danger = Color(light: 0xC0392B, dark: 0xFF6B5B)
    /// Заливка руйнівної кнопки: однакова в обох темах, як `hotFill`.
    static let dangerFill = Color(light: 0xE5484D, dark: 0xE5484D)
    static let dangerContainer = Color(light: 0xFBE3E0, dark: 0x3C1A16)

    static let ink = Color(light: 0x1B1712, dark: 0xF6F0E4)
    static let inkSecondary = Color(light: 0x625B50, dark: 0xAEA698)
    /// Контраст ≥ 4.5:1 на полотні, картці й `surfaceMuted` в обох темах: цим кольором пишуть підписи, не лише гліфи.
    static let inkTertiary = Color(light: 0x6B6458, dark: 0x9E9688)

    static let surface = Color(light: 0xFFFDF8, dark: 0x221E19)
    static let surfaceRaised = Color(light: 0xFFFDF8, dark: 0x2C2721)
    static let surfaceMuted = Color(light: 0xEEE8DC, dark: 0x302B24)
    static let canvas = Color(light: 0xF3EEE4, dark: 0x14110D)
    static let canvasTint = Color(light: 0xE9E3D6, dark: 0x1B1712)
    /// Аркуш із квитками й дзвоником: уночі полотно злилося б із полотном екрана під ним.
    static let sheet = Color(light: 0xF3EEE4, dark: 0x1B1712)

    static let shadowSpot = Color(light: 0x000000, dark: 0x000000, lightAlpha: 0.10, darkAlpha: 0.40)
    static let shadowAmbient = Color(light: 0x000000, dark: 0x000000, lightAlpha: 0.06, darkAlpha: 0.30)
    /// Панель, що пливе над вмістом: липка панель, тост, готовність, картка мапи, квиток гаманця.
    static let shadowFloat = Color.black.opacity(0.3)
    /// Тонка панель над мапою («Встигнути з»).
    static let shadowBar = Color.black.opacity(0.18)
    /// Таббар-квиток: панель нерухома, тож розмита тінь під нею дозволена.
    static let shadowTabBar = Color.black.opacity(0.34)
    /// Таббар темний в обох темах.
    static let tabBar = Color(light: 0x1B1712, dark: 0x2A251F)
    /// Невибрані іконка й підпис таббара — папір крізь панель.
    static let tabOff = Color(light: 0xFFF8EE, dark: 0xFFF8EE, lightAlpha: 0.64, darkAlpha: 0.62)
    /// Лічильник і крапка таббара: панель завжди темна, тож один колір на обидві теми.
    static let tabCount = Color(light: 0xFF8A5B, dark: 0xFF8A5B)

    /// Білий друк на ньому тримає ≥ 5:1; прозорість замість сірого опускала текст нижче 3:1.
    static let voidStub = Color(light: 0x625B50, dark: 0x4F4A42)

    static let hairline = Color(light: 0xE2DACB, dark: 0x363029)
    /// Край поверхні на полотні: уночі лінія, удень нема (`--edge` превʼю).
    /// Будинки обʼємом у нахиленій мапі.
    static let mapBuilding = Color(light: 0xFFFDF8, dark: 0x3A332B)
    static let edge = Color(light: 0xE2DACB, dark: 0x363029, lightAlpha: 0, darkAlpha: 1)

    // Живий «Корінець» (docs/design-live.md): кремове обличчя квитка однакове в обох темах.
    static let paper = Color(light: 0xFFF8EE, dark: 0xFFF8EE)
    /// Папір картки події: вночі тепліший і темніший, бо велике кремове поле ріже очі.
    static let cardPaper = Color(light: 0xFFF8EE, dark: 0xEFE6D6)
    static let paperInk = Color(light: 0x140F1F, dark: 0x140F1F)
    /// Другорядний друк на кремовому обличчі (місце, «Ваша зустріч»).
    static let paperInkSoft = Color(light: 0x5A5248, dark: 0x5A5248)
    /// Відмова й скасування на папері: він світлий і вночі.
    static let paperDanger = Color(light: 0xC0392B, dark: 0xC0392B)
    /// Малярний скотч на оголошенні «Від людей»: напівпрозорий крафт, однаковий в обох темах.
    static let tape = Color(light: 0xDED0B4, dark: 0xDED0B4, lightAlpha: 0.82, darkAlpha: 0.82)
    /// Тиха кнопка на кремовому обличчі («Відхилити»).
    static let paperMuted = Color(light: 0xEFE6D6, dark: 0xEFE6D6)
    /// Папір під неактивним дзвоником.
    static let paperDim = Color(light: 0xF9F3E8, dark: 0x4A4238)
    /// Лінія-заглушка тексту на кремовому обличчі.
    static let paperRule = Color(light: 0xE6DDCB, dark: 0xE6DDCB)
    /// Чорнила зароблених штампів по черзі (`Stamp.inks` на Android).
    static let stampInks: [Color] = [
        paperInk, Color(light: 0xB3261E, dark: 0xB3261E), Color(light: 0x2747B0, dark: 0x2747B0), Color(light: 0x1F6B45, dark: 0x1F6B45)
    ]
    /// Увімкнений перемикач налаштувань (`.tg` превʼю).
    static var settingsOn: Color { paint(.sport) }
    /// Терміновість для тексту й крапок на полотні; заливка чипа — `hotFill` у будь-якій темі.
    static let hot = Color(light: 0xD41E6B, dark: 0xFF5C9F)
    static let hotFill = Color(light: 0xD41E6B, dark: 0xD41E6B)
    /// Черга після риски.
    static let queueSeat = Color(light: 0xF2C23A, dark: 0xF2C23A)
    /// Штамп «Ви йдете» й кнопка «Ви йдете»: зелений друк, як на сайті.
    static let stampGreen = Color(light: 0x2C794C, dark: 0x2C794C)
}

/// Тони панелей-квитків (docs/design-live.md, «Тони панелей»): 3–4 на екран, між ними папір.
enum PanelTone {
    case deep, orange, blue, yellow, violet

    var fill: Color {
        switch self {
        case .deep: Color(light: 0x14110D, dark: 0x221E19)
        case .orange: Color(light: 0xEE7440, dark: 0xEE7440)
        case .blue: Color(light: 0x3A60D6, dark: 0x3A60D6)
        case .yellow: Color(light: 0xF2C23A, dark: 0xF2C23A)
        case .violet: Color(light: 0x6A4FD8, dark: 0x6A4FD8)
        }
    }
    var text: Color {
        switch self {
        case .deep: Color(light: 0xF6F0E4, dark: 0xF6F0E4)
        case .orange, .yellow: Palette.paperInk
        case .blue, .violet: Palette.paper
        }
    }
    var accent: Color {
        switch self {
        case .deep: Color(light: 0xF2C23A, dark: 0xF2C23A)
        case .orange, .yellow: Palette.paper
        case .blue: Color(light: 0xC9E25A, dark: 0xC9E25A)
        case .violet: Color(light: 0xE5487E, dark: 0xE5487E)
        }
    }
    var line: Color {
        switch self {
        case .deep: text.opacity(0.22)
        case .orange, .yellow: text.opacity(0.28)
        case .blue, .violet: text.opacity(0.36)
        }
    }
}

/// Фарба жанру й друк на ній (рішення 5: кіно й «інше» дібрано за тим самим правилом). Однакові вдень і вночі.
private let paints: [String: (paint: UInt32, ink: UInt32)] = [
    "art": (0xE5487E, 0x140F1F), "music": (0x7656E0, 0xFFF8EE), "comedy": (0xF2C23A, 0x140F1F),
    "kids": (0x2BAFA3, 0x140F1F), "social": (0xEE7440, 0x140F1F), "games": (0x3A60D6, 0xFFF8EE),
    "food": (0xF0953A, 0x140F1F), "outdoors": (0x4FA85A, 0x140F1F), "sport": (0x2BAA8E, 0x140F1F),
    "tours": (0x9DBB3A, 0x140F1F), "conference": (0xA55AD6, 0x140F1F), "cinema": (0x36A9E1, 0x140F1F)
]
private let otherPaint: (paint: UInt32, ink: UInt32) = (0xB8AE9C, 0x140F1F)

func paintRGB(_ category: EventCategory) -> UInt32 { (paints[category.key] ?? otherPaint).paint }
func paint(_ category: EventCategory) -> Color { let rgb = paintRGB(category); return Color(light: rgb, dark: rgb) }
func paintInk(_ category: EventCategory) -> Color {
    let rgb = (paints[category.key] ?? otherPaint).ink
    return Color(light: rgb, dark: rgb)
}

private let categoryHues: [String: UInt32] = [
    "music": 0x6D4AC9, "sport": 0x0F7F73, "art": 0xC43B6B, "food": 0xC96A1E,
    "games": 0x2F63C4, "outdoors": 0x3E7D3A, "social": 0xB8562F,
    "comedy": 0xA07813,
    "kids": 0x1F8A8A,
    "tours": 0x5F7F1F,
    "conference": 0x933FA8,
    "cinema": 0xA6308A
]
private let categoryWashes: [String: UInt32] = [
    "music": 0xEBE4FB, "sport": 0xDDF0EC, "art": 0xFBE1EA, "food": 0xFBEBD9,
    "games": 0xE1EAFB, "outdoors": 0xE4F1E2, "social": 0xFAE5DA, "comedy": 0xF7ECD2, "kids": 0xD9EFEF,
    "tours": 0xECF0E4, "conference": 0xF2E8F5, "cinema": 0xF6E5F1
]

/// Таблиці за `EventCategory.key`, а не `switch`: Swift не бачить enum Kotlin вичерпним.
func categoryColor(_ category: EventCategory) -> Color {
    guard let hue = categoryHues[category.key] else { return Palette.inkSecondary }
    return Color(light: hue, dark: hue)
}

/// Hex для стилю MapLibre через `Color.resolve(in:)`: `UIColor(Color).resolvedColor(with:)` з голою trait collection
/// на iOS 18 віддає світлий варіант.
func mapTokens(_ scheme: ColorScheme) -> MapTokens {
    var environment = EnvironmentValues()
    environment.colorScheme = scheme
    func hex(_ color: Color) -> String {
        let resolved = color.resolve(in: environment)
        return String(
            format: "#%02X%02X%02X",
            Int((resolved.red * 255).rounded()), Int((resolved.green * 255).rounded()), Int((resolved.blue * 255).rounded())
        )
    }
    return MapTokens(
        canvas: hex(Palette.canvas), canvasTint: hex(Palette.canvasTint), surface: hex(Palette.surface),
        surfaceMuted: hex(Palette.surfaceMuted), hairline: hex(Palette.hairline), ink: hex(Palette.ink),
        inkSecondary: hex(Palette.inkSecondary), inkTertiary: hex(Palette.inkTertiary), dark: scheme == .dark
    )
}

/// Знімок токена під тему для растрів і шарів мапи, що не перечитують динамічний колір: з `UIColor(Color)` вони брали
/// денний варіант і вночі.
func resolvedUIColor(_ color: Color, _ scheme: ColorScheme) -> UIColor {
    var environment = EnvironmentValues()
    environment.colorScheme = scheme
    let resolved = color.resolve(in: environment)
    return UIColor(red: CGFloat(resolved.red), green: CGFloat(resolved.green), blue: CGFloat(resolved.blue), alpha: CGFloat(resolved.opacity))
}

/// Корінець усюди у фарбі жанру (рішення 2); друк на ньому — `paintInk`, не білий.
func categoryStub(_ category: EventCategory) -> Color { paint(category) }

/// Удень на 20 % темніший за сирий відтінок, уночі світліший — контраст тексту ≥ 4.5:1. Пінам і заливкам — `categoryColor`.
func categoryInk(_ category: EventCategory) -> Color {
    guard let hue = categoryHues[category.key] else { return Palette.inkSecondary }
    return Color(UIColor { $0.userInterfaceStyle == .dark ? blend(hue, 0xFFFFFF, 0.45) : blend(hue, 0x000000, 0.20) })
}

func ticketStub(_ event: Event) -> Color { event.isCalledOff ? Palette.voidStub : categoryStub(event.category) }
func ticketStubInk(_ event: Event) -> Color { event.isCalledOff ? .white : paintInk(event.category) }

/// Фарба жанру на картці події — відтінок `base`, а не заливка; суцільна лишається на дрібній мітці жанру.
func softPaint(_ paint: Color, _ base: Color, _ amount: CGFloat = 0.26) -> Color {
    Color(UIColor { traits in
        func parts(_ color: Color) -> [CGFloat] {
            var (r, g, b, a): (CGFloat, CGFloat, CGFloat, CGFloat) = (0, 0, 0, 0)
            UIColor(color).resolvedColor(with: traits).getRed(&r, green: &g, blue: &b, alpha: &a)
            return [r, g, b]
        }
        let mix = zip(parts(base), parts(paint)).map { $0 + ($1 - $0) * amount }
        return UIColor(red: mix[0], green: mix[1], blue: mix[2], alpha: 1)
    })
}

private let categoryPartners: [String: UInt32] = [
    "music": 0xC43B6B, "sport": 0x2F63C4, "art": 0x6D4AC9, "food": 0xC43B6B,
    "games": 0x0F7F73, "outdoors": 0x0F7F73, "social": 0xC96A1E, "comedy": 0xC43B6B, "kids": 0x2F63C4,
    "tours": 0x3E7D3A, "conference": 0x6D4AC9, "cinema": 0x2F63C4
]

func categoryGradient(_ category: EventCategory) -> LinearGradient {
    let hue = categoryHues[category.key] ?? 0x6B675E
    let partner = categoryPartners[category.key] ?? hue
    let wash = categoryWashes[category.key] ?? 0xEDEBE4
    let stops = [
        Color(UIColor { $0.userInterfaceStyle == .dark
            ? UIColor(rgb: hue).withAlphaComponent(0.30) : blend(wash, 0xFFFFFF, 0.55) }),
        Color(UIColor { $0.userInterfaceStyle == .dark
            ? UIColor(rgb: hue).withAlphaComponent(0.20) : UIColor(rgb: wash) }),
        Color(UIColor { $0.userInterfaceStyle == .dark
            ? UIColor(rgb: partner).withAlphaComponent(0.14) : blend(wash, partner, 0.22) })
    ]
    return LinearGradient(colors: stops, startPoint: .topLeading, endPoint: .bottomTrailing)
}

func categoryHeroGradient(_ category: EventCategory) -> LinearGradient {
    let hue = categoryHues[category.key] ?? 0x6B675E
    let partner = categoryPartners[category.key] ?? hue
    return LinearGradient(
        colors: [Color(UIColor(rgb: hue)), Color(UIColor(rgb: partner))], startPoint: .topLeading, endPoint: .bottomTrailing
    )
}

let brandGradient = LinearGradient(colors: [Palette.brand, Palette.brand], startPoint: .top, endPoint: .bottom)

func toneGradient(_ container: Color, _ tone: Color) -> LinearGradient {
    LinearGradient(colors: [container, container], startPoint: .top, endPoint: .bottom)
}

func categoryWash(_ category: EventCategory) -> Color {
    guard let wash = categoryWashes[category.key], let hue = categoryHues[category.key] else { return Palette.surfaceMuted }
    return Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(rgb: hue).withAlphaComponent(0.22) : UIColor(rgb: wash) })
}

/// Інтерфейс — текстові стилі системи з вагою, щоб кегль ріс із Dynamic Type.
enum PoruchFont {
    static let title1 = Font.system(.title, weight: .bold)
    static let title2 = Font.system(.title2, weight: .bold)
    static let title3 = Font.system(.headline, weight: .semibold)
    static let cardName = Font.system(.headline, weight: .semibold)
    static let bodyText = Font.system(.callout)
    static let subhead = Font.system(.subheadline)
    static let caption = Font.system(.footnote)
    static let label = Font.system(.subheadline, weight: .medium)
    static let button = Font.system(.callout, weight: .semibold)
    static let overline = Font.system(.caption2, weight: .semibold)
    static let descriptor = Font.system(.footnote, weight: .medium)
    static let lead = Font.system(.body)
}

/// Системний шрифт з точним кеглем превʼю, що росте з Dynamic Type (`relativeTo` найближчого стилю).
private struct TextFont: ViewModifier {
    @ScaledMetric private var size: CGFloat
    let weight: Font.Weight

    init(size: CGFloat, weight: Font.Weight) {
        let style: Font.TextStyle = size <= 12 ? .caption : size <= 13 ? .footnote : size <= 15 ? .subheadline : size <= 16 ? .callout : .body
        _size = ScaledMetric(wrappedValue: size, relativeTo: style)
        self.weight = weight
    }

    func body(content: Content) -> some View { content.font(.system(size: size, weight: weight)) }
}

extension View {
    func textFont(_ size: CGFloat, _ weight: Font.Weight = .regular) -> some View { modifier(TextFont(size: size, weight: weight)) }
}

/// Sofia Sans Condensed (`Fonts/`, SIL OFL) — лише назви подій, заголовки, час на корінці й штамп; решта — системний шрифт.
/// `relativeTo` тримає Dynamic Type.
extension PoruchFont {
    private static func condensed(_ size: CGFloat, _ style: Font.TextStyle, heavy: Bool = false) -> Font {
        .custom(heavy ? "SofiaSansCondensed-ExtraBold" : "SofiaSansCondensed-Bold", size: size, relativeTo: style)
    }
    static let brandDisplay = condensed(38, .largeTitle, heavy: true)
    static let brandTitle1 = condensed(30, .title)
    static let brandTitle2 = condensed(24, .title2)
    static let brandTitle3 = condensed(20, .headline)
    /// Табличні цифри — `.monospacedDigit()` на місці виклику.
    static let numeral = Font.custom("SofiaSansExtraCondensed-ExtraBold", size: 34, relativeTo: .title)
    static let numeralSmall = Font.custom("SofiaSansExtraCondensed-ExtraBold", size: 24, relativeTo: .title3)
    static let stamp = condensed(13, .caption, heavy: true)

    /// Живий «Корінець»: голос квитка (Condensed 800) і великі числа (Extra Condensed 800) з превʼю v3.
    static func ticket(_ size: CGFloat, _ style: Font.TextStyle = .headline) -> Font { condensed(size, style, heavy: true) }
    static func figure(_ size: CGFloat, _ style: Font.TextStyle = .largeTitle) -> Font {
        .custom("SofiaSansExtraCondensed-ExtraBold", size: size, relativeTo: style)
    }
}

enum Space {
    static let xs: CGFloat = 4
    static let sm: CGFloat = 8
    static let md: CGFloat = 12
    static let lg: CGFloat = 16
    static let xl: CGFloat = 20
    static let xxl: CGFloat = 24
    static let section: CGFloat = 32
    static let page: CGFloat = 16
}

enum Corner {
    static let xs: CGFloat = 10
    static let sm: CGFloat = 12
    static let md: CGFloat = 14
    static let lg: CGFloat = 18
    static let xl: CGFloat = 22
    /// Великий квиток угорі деталей.
    static let hero: CGFloat = 26
    /// Тонова панель (рішення плану: 28 у застосунку, 36 на сайті).
    static let panel: CGFloat = 28
    /// `RoundedRectangle` обрізає радіус до половини висоти, тож пігулка лишається пігулкою за будь-якої висоти.
    static let pill: CGFloat = 999
}

enum Elevation {
    static let flat: CGFloat = 0
    static let card: CGFloat = 0
    static let raised: CGFloat = 8
    static let overlay: CGFloat = 24
}

extension View {
    /// Тінь панелі, що пливе над вмістом.
    func floating(radius: CGFloat = 12, y: CGFloat = 10) -> some View { shadow(color: Palette.shadowFloat, radius: radius, y: y) }

    @ViewBuilder func lifted(_ elevation: CGFloat, tint: Color? = nil) -> some View {
        if elevation > 0 {
            shadow(color: tint ?? Palette.shadowSpot, radius: elevation, y: elevation / 3)
        } else { self }
    }
}

struct CardSurface: ViewModifier {
    var radius: CGFloat = Corner.lg
    var elevation: CGFloat = Elevation.card
    @Environment(\.colorScheme) private var scheme
    func body(content: Content) -> some View {
        content
            .background(
                elevation >= Elevation.raised ? Palette.surfaceRaised : Palette.surface,
                in: RoundedRectangle(cornerRadius: radius, style: .continuous)
            )
            .overlay(
                RoundedRectangle(cornerRadius: radius, style: .continuous)
                    .strokeBorder(Palette.hairline, lineWidth: scheme == .dark ? 1 : 0)
            )
            .lifted(elevation)
    }
}

private struct OuterShadow: View {
    let radius: CGFloat
    /// Маска має вміщати тінь, інакше обріже її.
    private let reach: CGFloat = 28
    var body: some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        shape.fill(Color.black)
            .shadow(color: Palette.shadowSpot, radius: 12, y: 4)
            .mask {
                Rectangle().padding(-reach)
                    .overlay { shape.blendMode(.destinationOut) }
                    .compositingGroup()
            }
            .allowsHitTesting(false)
    }
}

/// DS: ≤220 мс, easeInOut. Анімувати через `withMotion` і `.motion(value:)`: вони поважають «зменшити рух».
enum Motion {
    static let quick: Animation = .easeInOut(duration: 0.2)
    static let spring: Animation = .spring(response: 0.32, dampingFraction: 0.86)

    /// Основна крива сайту `cubic-bezier(.2, .8, .2, 1)`.
    static func ease(_ duration: Double) -> Animation { .timingCurve(0.2, 0.8, 0.2, 1, duration: duration) }
    /// Пружина сайту `cubic-bezier(.3, 1.4, .5, 1)`: перелітає й вертається.
    static func bounce(_ duration: Double) -> Animation { .timingCurve(0.3, 1.4, 0.5, 1, duration: duration) }
    /// Число, що рахується: 900 мс, ease-out-expo `1 − 2^(−10t)`.
    static let count: Animation = .timingCurve(0.16, 1, 0.3, 1, duration: 0.9)
}

/// `withAnimation`, що поважає системне «зменшити рух».
func withMotion<R>(_ animation: Animation = Motion.quick, _ body: () throws -> R) rethrows -> R {
    try withAnimation(UIAccessibility.isReduceMotionEnabled ? nil : animation, body)
}

private struct MotionModifier<V: Equatable>: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let animation: Animation
    let value: V
    func body(content: Content) -> some View { content.animation(reduceMotion ? nil : animation, value: value) }
}

extension View {
    /// `.animation(value:)`, що поважає системне «зменшити рух».
    func motion<V: Equatable>(_ animation: Animation = Motion.quick, value: V) -> some View {
        modifier(MotionModifier(animation: animation, value: value))
    }

    /// Джерело zoom-переходу (iOS 18; на iOS 17 — нічого). `id` унікальний на екрані («звідки/id»): та сама подія буває
    /// і в рейці, і в сітці.
    func morphSource(_ id: String?) -> some View { modifier(MorphSource(id: id)) }

    /// Ціль zoom-переходу з `morphSource` з тим самим `id`; на iOS 17 — звичайний перехід.
    @ViewBuilder func morphDestination(_ id: String?, in space: Namespace.ID?) -> some View {
        if #available(iOS 18, *), let id, let space {
            navigationTransition(.zoom(sourceID: id, in: space))
                .onAppear { MorphLanding.shared.opened(id) }
                .onDisappear { MorphLanding.shared.closed(id) }
        } else {
            self
        }
    }

    /// На список із `morphSource`: гортання, поки деталі згортаються, відчіпляє квиток від переходу (див. `MorphLanding`).
    @ViewBuilder func morphScrollable() -> some View {
        if #available(iOS 18, *) {
            onScrollPhaseChange { _, phase in if phase == .interacting { MorphLanding.shared.scrolled() } }
        } else {
            self
        }
    }
}

/// Обхід бага iOS (FB21961572): після «Назад» zoom ~1 с веде квиток за собою, і гортання лишало квиток на кадр-два
/// позаду сусідів. Тоді квиток відчіплюється від переходу до закриття екрана.
@MainActor @Observable final class MorphLanding {
    static let shared = MorphLanding()
    @ObservationIgnored private var open: Set<String> = []
    private(set) var detached: Set<String> = []

    func opened(_ id: String) { open.insert(id) }
    func closed(_ id: String) {
        open.remove(id)
        if detached.contains(id) { detached.remove(id) }
    }
    func scrolled() { if !open.isSubset(of: detached) { detached.formUnion(open) } }
}

private struct MorphSource: ViewModifier {
    @Environment(\.morphSpace) private var space
    let id: String?
    @ViewBuilder func body(content: Content) -> some View {
        if #available(iOS 18, *), let id, let space {
            // Інший id, а не без модифікатора: та сама структура, квиток не перестворюється.
            let source = MorphLanding.shared.detached.contains(id) ? "\(id)#landed" : id
            content.matchedTransitionSource(id: source, in: space) { $0.clipShape(RoundedRectangle(cornerRadius: Corner.md, style: .continuous)) }
        } else {
            content
        }
    }
}

private struct MorphSpaceKey: EnvironmentKey {
    static let defaultValue: Namespace.ID? = nil
}

extension EnvironmentValues {
    var morphSpace: Namespace.ID? {
        get { self[MorphSpaceKey.self] }
        set { self[MorphSpaceKey.self] = newValue }
    }
}

/// Замість `.plain` для натискних поверхонь. Reduce Motion прибирає просідання.
struct PressableStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var pressedScale: CGFloat = 0.98
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed && !reduceMotion ? pressedScale : 1)
            .animation(.spring(response: 0.28, dampingFraction: 0.7), value: configuration.isPressed)
    }
}

extension View {
    /// Ціль дотику ≥ 44 pt (HIG). Ставити всередині мітки кнопки: поле поза кнопкою SwiftUI до дотику не зараховує.
    func tapTarget(_ side: CGFloat = 44) -> some View {
        frame(minWidth: side, minHeight: side).contentShape(Rectangle())
    }

    func statusBarBand() -> some View {
        safeAreaInset(edge: .top, spacing: 0) {
            Color.clear.frame(height: 0)
                .background(Palette.canvas)
                .overlay(alignment: .top) {
                    LinearGradient(colors: [Palette.canvas, Palette.canvas.opacity(0)], startPoint: .top, endPoint: .bottom)
                        .frame(height: Space.md)
                        .allowsHitTesting(false)
                }
                .accessibilityHidden(true)
        }
    }

    func cardSurface(radius: CGFloat = Corner.lg, elevation: CGFloat = Elevation.card) -> some View {
        modifier(CardSurface(radius: radius, elevation: elevation))
    }
    func decorative() -> some View { accessibilityHidden(true) }
}

/// Як `contentPadding` у Compose `LazyRow`. Смуга має йти від краю до краю: поля сторінки знімає місце виклику
/// від'ємним відступом. `spread` — запас на тінь, щоб смуга її не обрізала.
extension View {
    func railContentPadding(_ inset: CGFloat = Space.page, spread: CGFloat = Space.sm) -> some View {
        contentMargins(.horizontal, inset, for: .scrollContent)
            .contentMargins(.vertical, spread, for: .scrollContent)
            .padding(.vertical, -spread)
    }

    /// Стрічка вбік усередині сторінки з `refreshable`: він дістається і їй, і без цього вона гойдалась би вертикально.
    func sideways() -> some View { scrollBounceBehavior(.basedOnSize, axes: .vertical) }
}

/// Не з `GeometryReader` (ламав горизонтальний скрол стрічок) і не з `body` («AttributeGraph: cycle detected»):
/// міряти через `tracksStatusBarInset` і тримати в стані екрана.
func measuredStatusBarInset() -> CGFloat {
    UIApplication.shared.connectedScenes
        .compactMap { ($0 as? UIWindowScene)?.keyWindow?.safeAreaInsets.top }.first ?? Space.xxl
}

extension View {
    /// Вішати на кореневий вміст `ScrollView` з `.coordinateSpace(name:)` того ж імені; > 0 — потяг вниз. Сама стрічка
    /// лишається в safe area, інакше SwiftUI не показує індикатор потягу вниз, тож тло під смугою статусу малюють окремо.
    func reportsScrollOffset(in space: String, to offset: Binding<CGFloat>) -> some View {
        onGeometryChange(for: CGFloat.self) { $0.frame(in: .named(space)).minY } action: { offset.wrappedValue = $0 }
    }

    func tracksStatusBarInset(_ inset: Binding<CGFloat>) -> some View {
        modifier(StatusBarInsetReader(inset: inset))
    }
}

private struct StatusBarInsetReader: ViewModifier {
    @Binding var inset: CGFloat
    @Environment(\.verticalSizeClass) private var verticalSizeClass
    func body(content: Content) -> some View {
        content
            .onAppear { inset = measuredStatusBarInset() }
            .onChange(of: verticalSizeClass) { _, _ in inset = measuredStatusBarInset() }
    }
}

/// Назви — з `Copy`, як `categoryLabel` на Android, щоб платформи не розходились.
let categories: [(EventCategory, String)] = [
    (.music, Copy.music), (.sport, Copy.sport), (.art, Copy.art), (.food, Copy.food), (.games, Copy.games), (.outdoors, Copy.outdoors),
    (.social, Copy.social), (.comedy, Copy.comedy), (.kids, Copy.kids), (.tours, Copy.tours), (.conference, Copy.conference),
    (.cinema, Copy.cinema)
]

func categoryName(_ category: EventCategory) -> String { categories.first { $0.0 == category }?.1 ?? Copy.category_other }

/// Двійник `categoryIcon` на Android.
func categoryGlyph(_ category: EventCategory) -> PoruchGlyph {
    switch category.key {
    case "music": PoruchIcons.music
    case "sport": PoruchIcons.sport
    case "art": PoruchIcons.art
    case "food": PoruchIcons.food
    case "games": PoruchIcons.games
    case "outdoors": PoruchIcons.outdoors
    case "comedy": PoruchIcons.comedy
    case "kids": PoruchIcons.kids
    case "tours": PoruchIcons.tours
    case "conference": PoruchIcons.conference
    case "cinema": PoruchIcons.cinema
    default: PoruchIcons.social
    }
}

/// Форматери кешуються: створення `DateFormatter` дороге, а рядки перебудовуються на кожен крок скролу. Дати розбирають
/// і поза головним потоком (`SystemActions`), тож словники — під замком.
private let isoParser: ISO8601DateFormatter = ISO8601DateFormatter()
private let isoParserWithFraction: ISO8601DateFormatter = {
    let parser = ISO8601DateFormatter()
    parser.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
    return parser
}()

func parseEventDate(_ value: String) -> Date? {
    if let date = isoParser.date(from: value) { return date }
    return isoParserWithFraction.date(from: value)
}

private let formatterLock = NSLock()
private var formatters: [String: DateFormatter] = [:]
private var calendars: [String: Calendar] = [:]

private func formatter(_ event: Event, _ pattern: String) -> DateFormatter {
    formatter(zone: event.timeZone, pattern)
}

func formatter(zone: String, _ pattern: String) -> DateFormatter {
    let key = zone + "|" + pattern
    formatterLock.lock()
    defer { formatterLock.unlock() }
    if let cached = formatters[key] { return cached }
    let formatter = DateFormatter()
    formatter.locale = ukrainian
    formatter.timeZone = TimeZone(identifier: zone)
    formatter.dateFormat = pattern
    formatters[key] = formatter
    return formatter
}

// Час повідомлень — у поясі телефона: це момент, коли людина писала, а не час події.

/// «14:05» у чаті.
func messageClock(_ iso: String) -> String {
    parseEventDate(iso).map { formatter(zone: TimeZone.current.identifier, "HH:mm").string(from: $0) } ?? ""
}

/// Розділювач дня в чаті: «Сьогодні», «Вчора», «5 грудня».
func messageDay(_ iso: String) -> String {
    guard let date = parseEventDate(iso) else { return "" }
    if Calendar.current.isDateInToday(date) { return Copy.chat_today }
    if Calendar.current.isDateInYesterday(date) { return Copy.chat_yesterday }
    return formatter(zone: TimeZone.current.identifier, "d MMMM").string(from: date)
}

/// Час останнього питання в списку розмов: сьогодні — годинник, вчора — «вчора», раніше — дата.
func threadTime(_ iso: String) -> String {
    guard let date = parseEventDate(iso) else { return "" }
    if Calendar.current.isDateInToday(date) { return messageClock(iso) }
    if Calendar.current.isDateInYesterday(date) { return Copy.chat_yesterday.lowercased() }
    return formatter(zone: TimeZone.current.identifier, "d.MM").string(from: date)
}

private func calendar(_ event: Event) -> Calendar { calendar(zone: event.timeZone) }

func calendar(zone: String) -> Calendar {
    formatterLock.lock()
    defer { formatterLock.unlock() }
    if let cached = calendars[zone] { return cached }
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = TimeZone(identifier: zone) ?? .current
    calendar.locale = ukrainian
    calendars[zone] = calendar
    return calendar
}

func nowInstant() -> KotlinInstant {
    KotlinInstant.companion.fromEpochMilliseconds(
        epochMilliseconds: Int64(Date().timeIntervalSince1970 * 1000))
}

private let ukrainian = Locale(identifier: "uk_UA")

private let weekdayOn = ["У неділю", "У понеділок", "У вівторок", "У середу",
                         "У четвер", "У п\u{2019}ятницю", "У суботу"]

private func dayLabel(_ event: Event, _ date: Date, short: Bool) -> String {
    dayLabel(zone: event.timeZone, date, short: short)
}

private func dayLabel(zone: String, _ date: Date, short: Bool) -> String {
    let calendar = calendar(zone: zone)
    let now = Date()

    if calendar.isDateInToday(date) { return "Сьогодні" }
    if calendar.isDateInTomorrow(date) { return "Завтра" }

    let days = calendar.dateComponents([.day],
                                       from: calendar.startOfDay(for: now),
                                       to: calendar.startOfDay(for: date)).day ?? 0
    if days >= 2, days <= 6 {
        return weekdayOn[calendar.component(.weekday, from: date) - 1]
    }
    let sameYear = calendar.component(.year, from: date) == calendar.component(.year, from: now)
    let pattern: String
    if short {
        pattern = sameYear ? "EEE, d MMM" : "EEE, d MMM yyyy"
    } else {
        pattern = sameYear ? "EEEE, d MMMM" : "d MMMM yyyy"
    }
    return formatter(zone: zone, pattern).string(from: date)
}

/// Не через `dayLabel`: «до у суботу» — не речення.
private func plainDate(_ event: Event, _ date: Date, withYear: Bool) -> String {
    formatter(event, withYear ? "d MMMM yyyy" : "d MMMM").string(from: date)
}

/// Слова ті самі, що в Android `Format.kt`.
private func untilLabel(_ event: Event) -> String? {
    guard let end = parseEventDate(event.endsAt) else { return nil }
    let calendar = calendar(event)
    let sameYear = calendar.component(.year, from: end) == calendar.component(.year, from: Date())
    return "до " + plainDate(event, end, withYear: !sameYear)
}

private func rangeLabel(_ event: Event, _ start: Date, _ end: Date) -> String {
    let calendar = calendar(event)
    let year = calendar.component(.year, from: Date())
    let withYear = calendar.component(.year, from: start) != year || calendar.component(.year, from: end) != year
    return plainDate(event, start, withYear: withYear) + " – " + plainDate(event, end, withYear: withYear)
}

/// Слова ті самі, що в Android `Format.kt`.
func eventOverline(_ event: Event) -> String {
    guard let date = parseEventDate(event.startsAt) else { return event.startsAt }
    if event.hasEnded(now: nowInstant()) {
        let calendar = calendar(event)
        let sameYear = calendar.component(.year, from: date) == calendar.component(.year, from: Date())
        let hour = formatter(event, "HH:mm").string(from: date)
        return "\(plainDate(event, date, withYear: !sameYear)) · \(hour)".uppercased(with: ukrainian)
    }
    if event.isUnderway(now: nowInstant()) {
        if event.isMultiDay, let until = untilLabel(event) {
            return until.uppercased(with: ukrainian)
        }
        return "ТРИВАЄ ЗАРАЗ"
    }
    let hour = formatter(event, "HH:mm").string(from: date)
    return "\(dayLabel(event, date, short: true)) · \(hour)".uppercased(with: ukrainian)
}

/// `compact` — малий корінець рядка (дата числом), `medium` — нижній корінець постера (день словом лише на тиждень).
/// Слова ті самі, що в Android `Format.kt`.
func stubParts(_ event: Event, compact: Bool = false, medium: Bool = false) -> (big: String, small: String) {
    guard let date = parseEventDate(event.startsAt) else { return ("—", "") }
    let now = nowInstant()
    if event.hasEnded(now: now) {
        return (formatter(event, "HH:mm").string(from: date), formatter(event, "dd.MM").string(from: date))
    }
    if event.isUnderway(now: now) {
        if event.isMultiDay, let end = parseEventDate(event.endsAt) {
            return ("ДО " + formatter(event, "dd.MM").string(from: end), "ТРИВАЄ")
        }
        return ("ЗАРАЗ", "ТРИВАЄ")
    }
    let calendar = calendar(event)
    let days = calendar.dateComponents([.day], from: calendar.startOfDay(for: Date()), to: calendar.startOfDay(for: date)).day ?? 0
    let day = compact ? formatter(event, "dd.MM").string(from: date)
        : medium && !(0...6).contains(days) ? formatter(event, "EEE dd.MM").string(from: date).uppercased(with: ukrainian)
        : dayLabel(event, date, short: true).uppercased(with: ukrainian)
    return (formatter(event, "HH:mm").string(from: date), day)
}

/// День на великому квитку: «СЬОГОДНІ», «П'ЯТНИЦЯ, 19 ГРУДНЯ».
func ticketDay(_ event: Event) -> String {
    guard let date = parseEventDate(event.startsAt) else { return "" }
    let now = nowInstant()
    if event.isUnderway(now: now) { return stubParts(event).small }
    let calendar = calendar(event)
    if !event.hasEnded(now: now), calendar.isDateInToday(date) || calendar.isDateInTomorrow(date) {
        return dayLabel(event, date, short: false).uppercased(with: ukrainian)
    }
    return formatter(event, "EEEE, d MMMM").string(from: date).uppercased(with: ukrainian)
}

/// Коли — одним рядком на корінці картки події: «Сьогодні, 19:00», «Сб, 26 грудня, 19:00»; що вже йде — «До 30 листопада».
/// `spoken` — те саме для VoiceOver з повним днем тижня.
func cardWhen(_ event: Event) -> (text: String, spoken: String, today: Bool) {
    guard let date = parseEventDate(event.startsAt) else { return ("", "", false) }
    let now = nowInstant()
    if event.isUnderway(now: now) {
        let end = event.isMultiDay ? parseEventDate(event.endsAt) : nil
        let text = end.map { capitalized(Copy.underway_until(dayAndDate(zone: event.timeZone, $0).date)) } ?? Copy.underway_now
        return (text, text, false)
    }
    let label = dayAndDate(zone: event.timeZone, date, ahead: !event.hasEnded(now: now)), hour = formatter(event, "HH:mm").string(from: date)
    if label.near { return ("\(capitalized(label.day)), \(hour)", "\(label.day), \(hour)", label.today) }
    return ("\(capitalized(formatter(event, "EEE").string(from: date))), \(label.date), \(hour)", "\(label.day), \(label.date), \(hour)", false)
}

private func capitalized(_ text: String) -> String { text.prefix(1).uppercased(with: ukrainian) + text.dropFirst() }

/// «пʼятниця» й «25 грудня»; попереду найближчі — «сьогодні» чи «завтра».
private func dayAndDate(zone: String, _ date: Date, ahead: Bool = true) -> (day: String, date: String, today: Bool, near: Bool) {
    let calendar = calendar(zone: zone)
    let today = ahead && calendar.isDateInToday(date), near = today || ahead && calendar.isDateInTomorrow(date)
    let sameYear = calendar.component(.year, from: date) == calendar.component(.year, from: Date())
    return (near ? dayLabel(zone: zone, date, short: false).lowercased(with: ukrainian) : formatter(zone: zone, "EEEE").string(from: date),
            formatter(zone: zone, sameYear ? "d MMMM" : "d MMMM yyyy").string(from: date), today, near)
}

/// Квиток у списку дат: «пʼятниця» і «25 грудня».
func sessionDay(_ session: EventSession) -> (day: String, date: String) {
    guard let date = parseEventDate(session.startsAt) else { return (session.startsAt, "") }
    let label = dayAndDate(zone: session.timeZone, date)
    return (label.day, label.date)
}

/// «до 18:30» — лише коли кінець справжній (`Event.endKnown`), а не вигаданий імпортом.
func cardUntil(_ event: Event) -> String? {
    guard event.endKnown, let end = parseEventDate(event.endsAt) else { return nil }
    if event.isMultiDay { return event.isUnderway(now: nowInstant()) ? nil : Copy.card_until(formatter(event, "d MMMM").string(from: end)) }
    return Copy.card_until(formatter(event, "HH:mm").string(from: end))
}

func draftStubParts(at date: Date, zone: String) -> (big: String, small: String) {
    let calendar = calendar(zone: zone)
    let days = calendar.dateComponents([.day], from: calendar.startOfDay(for: Date()), to: calendar.startOfDay(for: date)).day ?? 0
    let day = (0...6).contains(days) ? dayLabel(zone: zone, date, short: true) : formatter(zone: zone, "EEE dd.MM").string(from: date)
    return (formatter(zone: zone, "HH:mm").string(from: date), day.uppercased(with: ukrainian))
}

/// У поясі події, як на Android.
func fieldDateParts(_ date: Date, zone: String) -> (day: String, time: String) {
    let day = formatter(zone: zone, "EEE, d MMM").string(from: date)
    return (day.prefix(1).uppercased() + day.dropFirst(), formatter(zone: zone, "HH:mm").string(from: date))
}

func eventDate(_ event: Event) -> String {
    guard let date = parseEventDate(event.startsAt) else { return event.startsAt }
    let prefix = event.isUnderway(now: nowInstant()) ? "Триває зараз · " : ""
    if event.isMultiDay, let end = parseEventDate(event.endsAt) {
        return prefix + rangeLabel(event, date, end)
    }
    let hour = formatter(event, "HH:mm").string(from: date)
    let eventZone = TimeZone(identifier: event.timeZone) ?? .current
    let zoneSuffix = eventZone.secondsFromGMT(for: date) == TimeZone.current.secondsFromGMT(for: date)
        ? "" : " " + formatter(event, "z").string(from: date)
    return "\(prefix)\(dayLabel(event, date, short: false)) · \(hour)\(zoneSuffix)"
}

func movedLine(_ event: Event) -> Text? {
    guard let listing = event.listing, listing.isMoved, let raw = listing.previousStartsAt,
          let old = parseEventDate(raw), let new = parseEventDate(event.startsAt) else { return nil }
    let format = formatter(event, "EEE dd.MM, HH:mm")
    return Text(format.string(from: old)).strikethrough() + Text(" → " + format.string(from: new))
}

func meetWhen(_ raw: String, ref: String?, zone: String) -> String {
    guard let at = parseEventDate(raw) else { return raw }
    if let ref, sameDay(raw, ref, zone: zone) { return formatter(zone: zone, "HH:mm").string(from: at) }
    return formatter(zone: zone, "EEE, d MMMM 'о' HH:mm").string(from: at)
}

/// Дедлайн порога: «чт, 12:00»; від тижня — з датою. Той самий вигляд, що в Android `gatherWhen`.
func gatherWhen(_ raw: String, zone: String) -> String {
    guard let at = parseEventDate(raw) else { return raw }
    let soon = at.timeIntervalSinceNow < 6 * 24 * 3600
    return formatter(zone: zone, soon ? "EEE, HH:mm" : "EEE, d MMMM, HH:mm").string(from: at)
}

/// Смуга «M з N» порога: зайве над порогом не малюємо; число вже в рядку під нею.
struct GatherMeter: View {
    let count: Int
    let min: Int
    var body: some View {
        let filled = min > 0 ? Swift.min(Double(count) / Double(min), 1) : 0
        Capsule().fill(Palette.surfaceMuted)
            .overlay(alignment: .leading) {
                GeometryReader { proxy in Capsule().fill(Palette.accent).frame(width: proxy.size.width * filled) }
            }
            .frame(height: Space.sm)
            .accessibilityHidden(true)
    }
}

func sameDay(_ a: String, _ b: String, zone: String) -> Bool {
    guard let x = parseEventDate(a), let y = parseEventDate(b) else { return false }
    let day = formatter(zone: zone, "yyyy-MM-dd")
    return day.string(from: x) == day.string(from: y)
}

func previousDate(_ event: Event) -> String? {
    guard let raw = event.listing?.previousStartsAt, let old = parseEventDate(raw) else { return nil }
    return formatter(event, "EEE, d MMMM, HH:mm").string(from: old)
}

func cardOverline(_ event: Event) -> String {
    let base = eventOverline(event)
    guard let note = seriesNote(event) else { return base }
    return base + " · " + note.uppercased(with: ukrainian)
}

/// Слова ті самі, що в Android `Format.kt`.
func seriesNote(_ event: Event) -> String? {
    guard event.isSeries else { return nil }
    let days = Int(event.otherSessionDays)
    if days > 0 { return "ще \(days) \(ukrainianPlural(days, "дата", "дати", "дат"))" }
    let others = Int(event.otherSessionCount)
    if others == 1, let next = event.sessions.first(where: { $0.id != event.id }),
       let date = parseEventDate(next.startsAt) {
        return "і о " + formatter(zone: next.timeZone, "HH:mm").string(from: date)
    }
    return "ще \(others) \(ukrainianPlural(others, "сеанс", "сеанси", "сеансів"))"
}

func ukrainianPlural(_ count: Int, _ one: String, _ few: String, _ many: String) -> String {
    if (11...14).contains(count % 100) { return many }
    switch count % 10 {
    case 1: return one
    case 2...4: return few
    default: return many
    }
}

func sessionLabel(_ session: EventSession) -> (day: String, hour: String) {
    guard let date = parseEventDate(session.startsAt) else { return (session.startsAt, "") }
    return (dayLabel(zone: session.timeZone, date, short: true),
            formatter(zone: session.timeZone, "HH:mm").string(from: date))
}

/// Ціни нема — «Ціну вкаже джерело», а не нуль.
func listingPrice(_ listing: Listing) -> String { priceLabel(isFree: listing.isFree, price: listing.priceMin) }

/// Точна, без «від»; nil — безкоштовно.
func gatheringPrice(_ room: Gathering) -> String? {
    room.price.map { Copy.price_value(EventRules.shared.formatPrice(price: $0.int32Value)) }
}

/// Лише відома ціна: «Ціну вкаже джерело» на малому квитку — шум.
func knownPrice(_ event: Event) -> String? {
    if let room = event.gathering { return gatheringPrice(room) ?? Copy.listing_free }
    guard let listing = event.listing, listing.isFree?.boolValue == true || listing.priceMin != nil else { return nil }
    return listingPrice(listing)
}

/// Велике слово панелі гостя з ядра (`DetailScreenState.guestBar`).
func detailBarText(_ bar: DetailBar) -> String {
    switch bar {
    case is DetailBarCancelled: Copy.cancelled
    case is DetailBarYours: Copy.detail_bar_yours
    case is DetailBarOwnTicket: Copy.wallet_yours_one
    case is DetailBarFree: Copy.listing_free
    case let price as DetailBarPrice: Copy.price_value(EventRules.shared.formatPrice(price: price.amount))
    case let from as DetailBarPriceFrom: priceLabel(isFree: nil, price: KotlinDouble(value: from.amount))
    default: priceLabel(isFree: nil, price: nil)
    }
}

func offerPrice(_ offer: Offer) -> String { priceLabel(isFree: offer.isFree, price: offer.priceMin) }

/// Корінець продавця: «від» дрібно, «400 ₴» великим. nil — ціни продавець не сказав.
func offerStub(_ offer: Offer) -> (big: String, small: String?)? {
    if offer.isFree?.boolValue == true { return ("0 ₴", nil) }
    guard let price = offer.priceMin?.doubleValue else { return nil }
    return ("\(hryvnia(price)) ₴", Copy.listing_price_from("").split(separator: " ").first.map(String.init))
}

private func hryvnia(_ price: Double) -> String { price == price.rounded() ? String(Int(price)) : String(format: "%.2f", price) }

private func priceLabel(isFree: KotlinBoolean?, price priceMin: KotlinDouble?) -> String {
    if isFree?.boolValue == true { return "Безкоштовно" }
    guard let price = priceMin?.doubleValue else { return "Ціну вкаже джерело" }
    return "Від \(hryvnia(price)) ₴"
}
