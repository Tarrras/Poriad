import SwiftUI
import Shared
import Lottie
import AmplitudeSessionReplay

struct SectionHeader: View {
    let title: String
    var actionLabel: String?
    var action: (() -> Void)?
    var size: CGFloat = 26
    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack {
                heading
                Spacer(minLength: Space.sm)
                actionButton(stacked: false)
            }
            VStack(alignment: .leading, spacing: Space.xs) {
                heading
                actionButton(stacked: true)
            }
        }
    }

    private var heading: some View {
        Text(title).font(PoruchFont.ticket(size, .title2)).foregroundStyle(Palette.ink).accessibilityAddTraits(.isHeader)
    }

    @ViewBuilder private func actionButton(stacked: Bool) -> some View {
        if let actionLabel, let action {
            Button(action: action) {
                HStack(spacing: Space.xs) {
                    Text(actionLabel)
                    if stacked { PoruchIcon(glyph: PoruchIcons.chevronRight, size: 13) }
                }
                // Ключові переходи: ціль 44 pt, а не висота рядка тексту.
                .tapTarget()
            }
            .font(PoruchFont.label).foregroundStyle(Palette.ink)
        }
    }
}

struct PageHeader<Trailing: View>: View {
    let title: String
    var back: (() -> Void)?
    @ViewBuilder var trailing: Trailing
    var body: some View {
        HStack(spacing: Space.md) {
            if let back {
                Button(action: back) {
                    PoruchIcon(glyph: PoruchIcons.chevronLeft, size: 19).foregroundStyle(Palette.ink)
                        .frame(width: 40, height: 40).background(Palette.surface, in: Circle()).tapTarget()
                }.buttonStyle(PressableStyle()).accessibilityLabel(Copy.back)
            }
            Text(title).font(PoruchFont.brandTitle1).kerning(-0.4).foregroundStyle(Palette.ink)
            Spacer(minLength: 0)
            trailing
        }.padding(.horizontal, Space.page).padding(.vertical, Space.md)
    }
}

extension PageHeader where Trailing == EmptyView {
    init(title: String, back: (() -> Void)? = nil) { self.init(title: title, back: back) { EmptyView() } }
}

/// Lottie з Assets: `<name>Light` або `<name>Dark` за темою; малюнки генерує tools/generate_lottie.py.
struct BrandAnimation: View {
    let name: String
    /// Відрізок за маркером Lottie; nil — уся анімація.
    var marker: String?
    var loop = true
    /// Стоп-кадр для «зменшити рух».
    var still = false
    var stillAt: AnimationProgressTime = 0
    /// Перефарбовує шар `Stub` (запечений кольором музики); nil — як запечено.
    var stub: Color?
    var onFinish: (() -> Void)?
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        var lottie = LottieView(animation: .asset(name + (scheme == .dark ? "Dark" : "Light")))
        if let stub {
            lottie = lottie.valueProvider(ColorValueProvider(UIColor(stub).lottieColorValue), for: AnimationKeypath(keypath: "**.Stub.**.Color"))
        }
        if still {
            return AnyView(lottie.paused(at: .progress(stillAt)))
        } else {
            let mode: LottieLoopMode = loop ? .loop : .playOnce
            let playing = marker.map { lottie.playing(.marker($0, loopMode: mode)) } ?? lottie.playing(loopMode: mode)
            return AnyView(playing.animationDidFinish { completed in if completed { onFinish?() } })
        }
    }
}

struct PoruchLoader: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var body: some View {
        if reduceMotion { ProgressView() } else { BrandAnimation(name: "Loader").frame(width: 56, height: 56) }
    }
}

struct EmptyState: View {
    let glyph: PoruchGlyph
    let title: String
    let message: String
    var compact: Bool = false
    var animation: String?
    var actionLabel: String?
    var action: (() -> Void)?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    var body: some View {
        VStack(spacing: compact ? Space.sm : Space.md) {
            if let animation {
                BrandAnimation(name: animation, loop: false, still: reduceMotion, stillAt: 1).frame(width: 240, height: 140).decorative()
            } else {
                TicketFan(glyph: glyph, compact: compact).padding(.bottom, compact ? 0 : Space.sm)
            }
            Text(title).font(compact ? PoruchFont.brandTitle3 : PoruchFont.brandTitle2).foregroundStyle(Palette.ink).multilineTextAlignment(.center)
            Text(message).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary).multilineTextAlignment(.center)
            if let actionLabel, let action {
                PrimaryButton(title: actionLabel, action: action).fixedSize(horizontal: true, vertical: false).padding(.top, Space.sm)
            }
        }.padding(compact ? Space.md : Space.xxl).frame(maxWidth: .infinity)
    }
}

/// Лише без мережі (збій сервера — `OutageState`); екран оновлюється сам через `PoruchApp.networkChanged`.
struct OfflineState: View {
    let message: String
    var actionLabel: String?
    var action: (() -> Void)?
    var body: some View {
        EmptyState(glyph: PoruchIcons.wifiOff, title: Copy.offline_title, message: message, animation: "Offline",
                   actionLabel: actionLabel, action: action)
    }
}

/// Збій сервера, коли показати нічого. Зі збереженим — банер.
struct OutageState: View {
    let retry: () -> Void
    var body: some View {
        EmptyState(glyph: PoruchIcons.alert, title: Copy.outage_title, message: Copy.outage_hint, actionLabel: Copy.outage_retry, action: retry)
    }
}

struct OfflineNote: View {
    var body: some View {
        HStack(spacing: Space.sm) {
            PoruchIcon(glyph: PoruchIcons.wifiOff, size: 15).foregroundStyle(Palette.accent)
            Text(Copy.offline_cached).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
        }
        .accessibilityElement(children: .combine)
    }
}

struct TicketFan: View {
    let glyph: PoruchGlyph
    var compact = false
    var genres: (EventCategory, EventCategory, EventCategory) = (.food, .sport, .music)
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var open = false
    private var scale: CGFloat { compact ? 0.7 : 1 }

    private func ticket(_ category: EventCategory, glyph: PoruchGlyph? = nil, turn: Double, x: CGFloat, y: CGFloat) -> some View {
        Ticket(stubColor: categoryStub(category), stubLength: compact ? 44 : 56, radius: Corner.sm) {
            VStack(alignment: .leading, spacing: 6) {
                Capsule().fill(Palette.hairline).frame(width: compact ? 48 : 72, height: 6)
                Capsule().fill(Palette.hairline).frame(width: compact ? 32 : 44, height: 6)
            }
            .padding(.horizontal, Space.md)
            .frame(maxWidth: .infinity, minHeight: compact ? 52 : 72, alignment: .leading)
        } stub: {
            // Порожній корінець теж має тіло: без нього рамка не малює заливки.
            if let glyph { PoruchIcon(glyph: glyph, size: compact ? 18 : 22).foregroundStyle(paintInk(category)) } else { Color.clear }
        }
        .frame(width: compact ? 132 : 184)
        .shadow(color: Palette.shadowSpot, radius: 5, y: 2)
        .rotationEffect(.degrees(open ? turn : 0))
        .offset(x: open ? x * scale : 0, y: open ? y * scale : 0)
    }

    var body: some View {
        ZStack {
            ticket(genres.0, turn: -11, x: 8, y: -26)
            ticket(genres.1, turn: 7, x: 34, y: -4)
            ticket(genres.2, glyph: glyph, turn: -2, x: -14, y: 14)
        }
        .padding(.top, 32 * scale).padding(.bottom, 12 * scale)
        .decorative()
        .onAppear {
            guard !open else { return }
            if reduceMotion { open = true } else { withAnimation(Motion.spring.delay(0.12)) { open = true } }
        }
    }
}

struct BannerCard: View {
    let title: String
    var subtitle: String?
    var glyph: PoruchGlyph = PoruchIcons.sparkle
    let action: () -> Void
    private var slim: Bool { subtitle == nil }
    var body: some View {
        Button(action: action) {
            HStack(spacing: Space.md) {
                PoruchIcon(glyph: glyph, size: 20).foregroundStyle(Palette.ink)
                    .frame(width: slim ? 36 : 44, height: slim ? 36 : 44)
                    .background(Palette.surfaceMuted, in: RoundedRectangle(cornerRadius: Corner.xs, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(PoruchFont.cardName).foregroundStyle(Palette.ink).multilineTextAlignment(.leading)
                    if let subtitle {
                        Text(subtitle).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).multilineTextAlignment(.leading)
                    }
                }
                Spacer(minLength: 0)
                PoruchIcon(glyph: PoruchIcons.arrowRight, size: 16).foregroundStyle(Palette.onBrand)
                    .frame(width: slim ? 28 : 32, height: slim ? 28 : 32).background(Palette.brand, in: Circle())
            }
            .padding(.horizontal, Space.lg).padding(.vertical, slim ? Space.md : Space.lg)
            .cardSurface()
        }.buttonStyle(PressableStyle())
    }
}

struct Avatar: View {
    let name: String
    let url: String?
    var size: CGFloat = 32
    /// Ініціали в кружку фарби палітри за цим id (`Faces.paint`), голосом квитка; без нього — приглушений кружок.
    var paintId: String?
    var body: some View {
        let tone = paintId.map { Faces.shared.paint(id: $0) }
        ZStack {
            Circle().fill(tone.map { paint($0) } ?? Palette.surfaceMuted)
            Text(Faces.shared.initials(name: name))
                .font(tone != nil ? PoruchFont.ticket(size * 0.4, .headline) : size >= 56 ? PoruchFont.title1 : PoruchFont.label)
                .foregroundStyle(tone.map { paintInk($0) } ?? Palette.inkSecondary)
            if let url, let source = URL(string: url), source.scheme == "https" {
                // Не `AsyncImage`: той нічого не кешує.
                CachedImage(url: source, maxDimension: size).clipShape(Circle())
            }
        }
        .frame(width: size, height: size)
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
        .accessibilityHidden(paintId != nil)
        // Обличчя людей не йдуть у Session Replay: маска `conservative` ховає лише текст.
        .amp_setBlocked(true)
    }
}

struct AvatarStack: View {
    let attendees: [Attendee]
    var total: Int
    var size: CGFloat = 32
    private var shown: [Attendee] { Array(attendees.prefix(5)) }
    var body: some View {
        HStack(spacing: 0) {
            ForEach(Array(shown.enumerated()), id: \.element.userId) { index, attendee in
                Avatar(name: attendee.name, url: attendee.avatarUrl, size: size)
                .overlay(Circle().strokeBorder(Palette.surface, lineWidth: 2))
                .offset(x: CGFloat(-index * 10))
                .zIndex(Double(shown.count - index))
            }
            if total > shown.count {
                Text("+\(total - shown.count)").font(PoruchFont.label).foregroundStyle(Palette.inkSecondary)
                    .offset(x: CGFloat(-shown.count * 10 + 4))
            }
        }.accessibilityElement(children: .ignore).accessibilityLabel(Copy.a11y_attendees_count("\(total)"))
    }
}

struct MetaLine: View {
    let glyph: PoruchGlyph
    let text: String
    var tone: Color?
    @Environment(\.dynamicTypeSize) private var typeSize
    var body: some View {
        HStack(alignment: typeSize.isAccessibilitySize ? .firstTextBaseline : .center, spacing: Space.sm) {
            PoruchIcon(glyph: glyph, size: 15).foregroundStyle(tone ?? Palette.inkTertiary).frame(width: 15)
            Text(text).font(PoruchFont.caption).foregroundStyle(tone ?? Palette.inkSecondary)
                .lineLimit(typeSize.isAccessibilitySize ? nil : 1)
                .fixedSize(horizontal: false, vertical: typeSize.isAccessibilitySize)
        }
    }
}

struct InfoRow: View {
    let glyph: PoruchGlyph
    let label: String
    let value: String
    var body: some View {
        HStack(alignment: .top, spacing: Space.md) {
            PoruchIcon(glyph: glyph, size: 18).foregroundStyle(Palette.inkSecondary)
                .frame(width: 34, height: 34)
                .background(Palette.surfaceMuted, in: RoundedRectangle(cornerRadius: Corner.xs, style: .continuous))
            VStack(alignment: .leading, spacing: 2) {
                Text(label.uppercased()).font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                Text(value).font(PoruchFont.bodyText).foregroundStyle(Palette.ink).fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 0)
        }.accessibilityElement(children: .combine)
    }
}
