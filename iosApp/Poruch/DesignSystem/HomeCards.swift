import SwiftUI
import Shared

struct CreateEventCard: View {
    let title: String
    let subtitle: String
    var glyph: PoruchGlyph = PoruchIcons.edit
    var vertical = false
    let action: () -> Void
    /// На accessibility-розмірах — завжди вертикальний: поруч із корінцем текст рвався по складах.
    @Environment(\.dynamicTypeSize) private var typeSize
    private var upright: Bool { vertical || typeSize.isAccessibilitySize }
    var body: some View {
        Button(action: action) {
            Ticket(
                vertical: upright, stubColor: Palette.brand, stubLength: 64,
                outline: (Palette.inkTertiary.opacity(0.7), StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
            ) {
                VStack(alignment: .leading, spacing: upright ? Space.xs : 2) {
                    // Без `fixedSize` у рейці назва лишалась в один рядок і обрізалась.
                    Text(title).font(upright ? PoruchFont.brandTitle2 : PoruchFont.brandTitle3).foregroundStyle(Palette.ink)
                        .fixedSize(horizontal: false, vertical: true)
                    Text(subtitle).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        .multilineTextAlignment(.leading)
                }
                .padding(.horizontal, Space.lg).padding(.vertical, upright ? Space.lg : Space.md)
                .frame(minHeight: 72, alignment: .leading)
            } stub: {
                PoruchIcon(glyph: glyph, size: 22).foregroundStyle(Palette.onBrand)
            }
        }
        .buttonStyle(PressableStyle())
        .accessibilityElement(children: .combine)
    }
}

/// Спільне для великої картки головної й обкладинки деталей, щоб афіша не мінялась тоном між екранами; від теми не залежить.
let photoScrim = LinearGradient(
    stops: [.init(color: .clear, location: 0.3), .init(color: .black.opacity(0.55), location: 0.7), .init(color: .black.opacity(0.85), location: 1)],
    startPoint: .top, endPoint: .bottom
)

struct EventHeroCard: View {
    @Environment(\.dynamicTypeSize) private var typeSize
    let event: Event
    var eyebrow: String?
    var titleLines = 2
    var height: CGFloat = 360
    var saved: Bool = false
    var onSave: (() -> Void)?
    /// VoiceOver цього не читає (квиток — одне речення): місце виклику повторює його в `accessibilityValue`.
    var extra: AnyView? = nil
    let action: () -> Void
    private var place: String { event.placeLabel }
    private var stamp: (String, BadgeTone, PoruchGlyph?)? { eventState(event) }
    private var reason: (String, PoruchGlyph)? {
        if let eyebrow { return (eyebrow, PoruchIcons.sparkle) }
        return event.gathering == nil ? nil : (Copy.from_people, PoruchIcons.social)
    }
    /// На accessibility-розмірах корінець знизу: праворуч назва рвалась по літерах.
    private var upright: Bool { typeSize.isAccessibilitySize }
    var body: some View {
        Button(action: action) {
            Ticket(vertical: upright, stubColor: ticketStub(event), stubLength: upright ? 64 : 84, radius: Corner.lg) {
                VStack(alignment: .leading, spacing: 0) {
                    // Розмір картки, а не типовий 800: інакше hero декодувались у 2400 px і витісняли з кеша постери.
                    if event.hasCover {
                        EventArt(event: event, maxDimension: height, glyphSize: 160)
                            .frame(height: height * 0.54).frame(maxWidth: .infinity).clipped()
                            .overlay(alignment: .topLeading) {
                                if let stamp { TicketStamp(text: stamp.0, tone: stamp.1, glyph: stamp.2, onFill: true).padding(Space.md) }
                            }
                    } else if let stamp {
                        TicketStamp(text: stamp.0, tone: stamp.1, glyph: stamp.2).padding([.top, .horizontal], Space.lg)
                    }
                    VStack(alignment: .leading, spacing: Space.sm) {
                        Text(event.cardTitle).font(event.hasCover ? PoruchFont.brandTitle1 : PoruchFont.brandDisplay)
                            .foregroundStyle(Palette.ink)
                            .multilineTextAlignment(.leading).lineLimit(!event.hasCover || upright ? 5 : titleLines)
                            .fixedSize(horizontal: false, vertical: true)
                        HostLine(event: event)
                        if let extra { extra.padding(.vertical, Space.xs) }
                        EventDescriptor(event: event)
                        if let price = event.gathering.flatMap(gatheringPrice) { MetaLine(glyph: PoruchIcons.ticket, text: price) }
                        if let reason { ReasonLine(text: reason.0, glyph: reason.1) }
                        if let artists = artistsLine(event) { MetaLine(glyph: PoruchIcons.person, text: artists) }
                        // Афіша підписана джерелом скрізь: так обіцяють Умови, розділ 7.
                        if let listing = event.listing {
                            Text(Copy.listing_badge(listing.sellerNames)).font(PoruchFont.overline).foregroundStyle(Palette.inkTertiary)
                                .lineLimit(1)
                        }
                    }
                    .padding(Space.lg)
                    Spacer(minLength: 0)
                }
                // Найменша, а не стала висота: з великим текстом вміст не обрізається.
                .frame(minHeight: height)
                .overlay(alignment: .topTrailing) {
                    if upright, let onSave { SaveButton(saved: saved, action: onSave).padding(Space.sm) }
                }
            } stub: {
                if upright {
                    StubTime(event: event, row: true)
                } else {
                    VStack(spacing: 0) {
                        if let onSave { SaveButton(saved: saved, action: onSave).padding(.top, Space.md) }
                        Spacer(minLength: 0)
                        StubTime(event: event).padding(.bottom, Space.xl)
                    }
                }
            }
        }
        .buttonStyle(PressableStyle())
        .ticketAccessibility(event, state: [stamp?.0, reason?.0].compactMap { $0 }.joined(separator: ", "), saved: saved, onSave: onSave)
    }
}

struct EventArt: View {
    let event: Event
    /// У pt: `CachedImage` зменшує зображення ще при розпакуванні.
    var maxDimension: CGFloat = 800
    var glyphSize: CGFloat = 220
    var glyphDrop: CGFloat = 0
    /// Див. `EventThumbnail.fill`.
    var fill = false
    var body: some View {
        if event.imageUrl == nil {
            ZStack(alignment: .topTrailing) {
                categoryHeroGradient(event.category)
                PoruchIcon(glyph: categoryGlyph(event.category), size: glyphSize)
                    .foregroundStyle(.white.opacity(0.18)).offset(x: glyphSize * 0.25, y: glyphDrop - glyphSize * 0.04)
            }
        } else {
            EventThumbnail(event: event, glyphSize: 72, maxDimension: maxDimension, fill: fill)
        }
    }
}

struct LinkRow: View {
    let glyph: PoruchGlyph
    let title: String
    var subtitle: String? = nil
    var value: String?
    var badge: String? = nil
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: Space.md) {
                PoruchIcon(glyph: glyph, size: 20).foregroundStyle(Palette.ink)
                    .frame(width: 40, height: 40).background(Palette.surfaceMuted, in: RoundedRectangle(cornerRadius: Corner.xs, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(PoruchFont.cardName).kerning(-0.2).foregroundStyle(Palette.ink).multilineTextAlignment(.leading)
                    if let subtitle {
                        Text(subtitle).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).multilineTextAlignment(.leading)
                    }
                    if let badge { StatusBadge(text: badge, tone: .accent).padding(.top, Space.xs) }
                }
                Spacer(minLength: Space.sm)
                if let value {
                    Text(value).font(PoruchFont.title2).foregroundStyle(Palette.ink).monospacedDigit()
                }
                PoruchIcon(glyph: PoruchIcons.chevronRight, size: 16).foregroundStyle(Palette.inkTertiary)
            }
            .padding(Space.lg).contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(pressedScale: 1))
        .accessibilityElement(children: .combine)
    }
}

struct GroupedRows<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        VStack(spacing: 0) { content }
            .cardSurface()
    }
}

struct RoundAction<Label: View>: View {
    let title: String
    var enabled = true
    @ViewBuilder var label: Label
    var body: some View {
        VStack(spacing: Space.sm) {
            label.font(.system(size: 19, weight: .semibold)).foregroundStyle(enabled ? Palette.ink : Palette.inkTertiary)
                .frame(width: 56, height: 56).background(Palette.surface, in: Circle())
            // Одне слово стискається, а не переноситься з дефісом («Поділити-ся»); кілька слів — до двох рядків.
            Text(title).font(PoruchFont.label).foregroundStyle(enabled ? Palette.ink : Palette.inkTertiary)
                .multilineTextAlignment(.center).lineLimit(title.contains(" ") ? 2 : 1).minimumScaleFactor(0.75)
        }.frame(maxWidth: .infinity)
    }
}
