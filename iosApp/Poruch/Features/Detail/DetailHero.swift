import SwiftUI
import Shared

/// Великий квиток організатора (превʼю v3): кремове обличчя з жанром і назвою, корінець 118 у фарбі жанру з часом і
/// відліком. Штамп «Ви йдете» падає на квиток лише від власного дотику людини.
struct DetailTicket: View {
    let event: Event
    let view: DetailScreenState
    /// Штамп стану поверх обличчя, коли людина не йде (скасовано, «Ви організуєте», черга…).
    let state: (String, BadgeTone, PoruchGlyph?)?
    let stampHit: Int
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @ScaledMetric(relativeTo: .title) private var textScale: CGFloat = 1
    @State private var chipIn = false
    @State private var stamped = false

    private var stub: CGFloat { 118 * min(max(textScale, 1), 1.4) }
    private var going: Bool { view.room?.joined == true && !view.ended && !view.cancelled }
    /// «Ви організатор» і «За посиланням» — друк чорнилом, що ляскає на квиток.
    private var inked: Bool { view.heroStamp == .organizing || view.heroStamp == .linkOnly }

    var body: some View {
        let shape = TicketShape(vertical: true, stub: stub, radius: Corner.hero, notch: 13)
        VStack(spacing: 0) {
            face.frame(maxWidth: .infinity, alignment: .leading)
            stubRow.frame(maxWidth: .infinity).frame(height: stub).background(ticketStub(event))
                .overlay(alignment: .top) { PaperPerforation().padding(.horizontal, 14) }
        }
        .background(Palette.paper)
        .clipShape(shape)
        .overlay(alignment: .topTrailing) {
            Group {
                if going || stampHit > 0 {
                    GoingStamp(shown: going, hit: stampHit)
                } else if let state {
                    if inked { InkStamp(text: state.0, shown: stamped) } else { TicketStamp(text: state.0, tone: state.1, glyph: state.2) }
                }
            }
            .padding(.top, 20).padding(.trailing, 18)
        }
        .modifier(Thud(trigger: stampHit))
        .modifier(Thud(trigger: stamped ? 1 : 0))
        .accessibilityElement(children: .combine)
        .onAppear {
            guard !chipIn else { return }
            if reduceMotion { chipIn = true } else { withAnimation(Motion.bounce(0.55).delay(0.38)) { chipIn = true } }
        }
        // Роль організатора може прийти вже після появи квитка.
        .task(id: inked) {
            guard inked, !stamped else { return }
            if !reduceMotion { try? await Task.sleep(for: .milliseconds(620)) }
            stamped = true
        }
    }

    private var face: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let inviter = view.inviter {
                Text(Copy.invite_from(inviter.name)).font(PoruchFont.label).foregroundStyle(Palette.paperInkSoft)
            }
            GenreTag(category: event.category)
            Text(event.displayTitle)
                .font(PoruchFont.ticket(44, .largeTitle)).kerning(-0.9).lineSpacing(-4)
                .foregroundStyle(Palette.paperInk)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            byline.padding(.top, 2)
        }
        .padding(.horizontal, 20).padding(.top, 22).padding(.bottom, 24)
    }

    @ViewBuilder private var byline: some View {
        if view.organizer {
            Text([event.placeName, event.address].compactMap { $0?.isEmpty == false ? $0 : nil }.joined(separator: " · "))
                .font(.system(.subheadline, weight: .semibold)).foregroundStyle(Palette.paperInkSoft)
        } else if let room = view.room, !room.organizerName.isEmpty {
            HStack(spacing: 10) {
                Avatar(name: room.organizerName, url: view.organizerAvatar, size: 30)
                Text(Copy.hosted_by(room.organizerName))
            }
            .font(.system(.subheadline, weight: .semibold)).foregroundStyle(Palette.paperInkSoft)
        } else if let listing = view.listing {
            // Афіша завжди підписана джерелом.
            Text([event.placeName, listing.badge].compactMap { $0?.isEmpty == false ? $0 : nil }.joined(separator: " · "))
                .font(.system(.subheadline, weight: .semibold)).foregroundStyle(Palette.paperInkSoft)
        }
    }

    private var stubRow: some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 6) {
                Text(stubParts(event).big).font(PoruchFont.figure(76)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.5)
                Text(ticketDay(event)).font(PoruchFont.ticket(13, .caption)).kerning(0.8).lineLimit(1).minimumScaleFactor(0.7)
            }
            .foregroundStyle(ticketStubInk(event))
            Spacer(minLength: 0)
            CountdownChip(event: event, withinDays: CountdownCompanion.shared.TICKET_DAYS, size: .large)
                .scaleEffect(chipIn ? 1 : 0.3).opacity(chipIn ? 1 : 0)
        }
        .padding(.horizontal, 20)
        .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
    }
}

/// Пунктир перфорації в колір кремового обличчя: між обличчям і корінцем.
struct PaperPerforation: View {
    var vertical = false
    var color: Color = Palette.paper
    /// Проміжок між крапками; крок = 0,1 + gap.
    var gap: CGFloat = 6
    var dot: CGFloat = 3
    var body: some View {
        Group {
            if vertical {
                Line(vertical: true).stroke(color, style: StrokeStyle(lineWidth: dot, lineCap: .round, dash: [0.1, gap])).frame(width: dot)
            } else {
                Line(vertical: false).stroke(color, style: StrokeStyle(lineWidth: dot, lineCap: .round, dash: [0.1, gap])).frame(height: dot)
            }
        }
        .accessibilityHidden(true)
    }

    private struct Line: Shape {
        let vertical: Bool
        func path(in rect: CGRect) -> Path {
            var path = Path()
            path.move(to: CGPoint(x: vertical ? rect.midX : rect.minX, y: vertical ? rect.minY : rect.midY))
            path.addLine(to: CGPoint(x: vertical ? rect.midX : rect.maxX, y: vertical ? rect.maxY : rect.midY))
            return path
        }
    }
}

/// Кнопки над квитком; після квитка назва переїжджає в шапку й з'являється тло.
struct DetailTopBar: View {
    let scroll: DetailScroll
    let title: String
    let saved: Bool?
    let back: () -> Void
    let save: () -> Void
    /// Організатору замість закладки — «Редагувати».
    var edit: (() -> Void)?
    /// Гостю кнопки лежать на афіші квитка (`CardTicket`), тож відступають від його країв.
    var share: (() -> Void)?
    var sharing = false
    var invites = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var bumps = 0

    var body: some View {
        let compact = scroll.compact
        HStack(spacing: 10) {
            circle(PoruchIcons.chevronLeft, label: Copy.back, action: back)
            Spacer(minLength: 0)
            if let share {
                Button(action: share) {
                    Group { if sharing { ProgressView() } else { PoruchIcon(glyph: PoruchIcons.share, size: 20) } }.modifier(TopCircle())
                }
                .buttonStyle(.plain).disabled(sharing)
                .accessibilityLabel(invites ? Copy.share_friend : Copy.share)
                .coachTarget(invites ? .invite : nil)
            }
            if let edit {
                circle(PoruchIcons.edit, label: Copy.edit, action: edit)
            } else if let saved {
                Button {
                    bumps += 1
                    save()
                } label: {
                    PoruchIcon(glyph: saved ? PoruchIcons.bookmarkFilled : PoruchIcons.bookmark, size: 20)
                        .keyframeAnimator(initialValue: Bump(), trigger: bumps) { icon, bump in
                            icon.scaleEffect(reduceMotion ? 1 : bump.scale).rotationEffect(.degrees(reduceMotion ? 0 : bump.turn))
                        } keyframes: { _ in
                            KeyframeTrack(\.scale) { CubicKeyframe(1.25, duration: 0.2); CubicKeyframe(1, duration: 0.3) }
                            KeyframeTrack(\.turn) { CubicKeyframe(-8, duration: 0.2); CubicKeyframe(0, duration: 0.3) }
                        }
                        .modifier(TopCircle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(saved ? Copy.unsave : Copy.save)
                .accessibilityAddTraits(saved ? .isSelected : [])
                .sensoryFeedback(.selection, trigger: bumps)
            }
        }
        .overlay {
            Text(title).font(PoruchFont.ticket(19, .headline)).foregroundStyle(Palette.ink).lineLimit(1)
                .padding(.horizontal, share == nil ? 56 : 110)
                .opacity(compact ? 1 : 0).offset(y: compact || reduceMotion ? 0 : 10)
                .accessibilityHidden(true)
        }
        .padding(.horizontal, share == nil ? Space.page : 22).padding(.top, share == nil ? 0 : 12).padding(.bottom, 10)
        .background(alignment: .bottom) {
            Palette.canvas.overlay(alignment: .bottom) { Palette.hairline.frame(height: 1) }
                .ignoresSafeArea(edges: .top)
                .opacity(compact ? 1 : 0)
        }
        .animation(reduceMotion ? nil : Motion.ease(0.3), value: compact)
    }

    private func circle(_ glyph: PoruchGlyph, label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) { PoruchIcon(glyph: glyph, size: 22).modifier(TopCircle()) }
            .buttonStyle(.plain)
            .accessibilityLabel(label)
    }

    private struct Bump { var scale: CGFloat = 1; var turn: Double = 0 }
}

private struct TopCircle: ViewModifier {
    func body(content: Content) -> some View {
        content.foregroundStyle(Palette.ink)
            .frame(width: 44, height: 44)
            .background(Palette.surface, in: Circle())
            .shadow(color: .black.opacity(0.18), radius: 4, y: 3)
            .contentShape(Circle())
    }
}

/// «Іду» чорнилом → зелене «Ви йдете» з галочкою.
struct GoButton: View {
    let going: Bool
    var loading = false
    var enabled = true
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: Space.sm) {
                if loading { ProgressView().tint(going ? Palette.paper : Palette.onBrand) }
                else if going { PoruchIcon(glyph: PoruchIcons.check, size: 20) }
                Text(going ? Copy.going : Copy.tab_going).lineLimit(1).minimumScaleFactor(0.8)
            }
            .font(PoruchFont.ticket(20, .title3))
            .foregroundStyle(going ? Palette.paper : Palette.onBrand)
            .padding(.horizontal, 20).frame(minWidth: 132, minHeight: 52)
            .background(going ? Palette.stampGreen : Palette.ink, in: RoundedRectangle(cornerRadius: Corner.md, style: .continuous))
            .motion(.easeInOut(duration: 0.25), value: going)
        }
        .buttonStyle(PressableStyle())
        .disabled(!enabled || loading)
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
        .accessibilityAddTraits(going ? .isSelected : [])
    }
}
