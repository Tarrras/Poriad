import SwiftUI
import Shared

/// «Куди збираємо компанію?»: корінець своєї зустрічі гортає шаблони, а дотик відриває його.
struct CreateChoiceSheet: View {
    /// true — своя зустріч, false — афіша.
    let choose: (Bool) -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var height: CGFloat = 460
    @State private var flip = 0
    @State private var flipAngle: Double = 0
    @State private var torn = false
    @State private var dealt = false
    /// Будь-який дотик (прокрутка, вибір афіші) зупиняє перегортання назавжди.
    @State private var touched = false

    private var shown: (template: MeetupTemplate, label: String) { meetupTemplates[flip % meetupTemplates.count] }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(Copy.create_choice_title)
                .font(PoruchFont.ticket(46, .largeTitle)).kerning(-1.1).foregroundStyle(Palette.ink)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
                .padding(.horizontal, 4)
            VStack(spacing: 14) {
                own.dealt(dealt, tilt: -7, delay: 0.06)
                afisha.dealt(dealt, tilt: 5, delay: 0.16)
            }
            .padding(.top, 26)
        }
        .padding(.horizontal, Space.page).padding(.top, Space.xxl).padding(.bottom, Space.lg)
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
        .presentationBackground(Palette.canvas)
        .onAppear { withMotion(.spring(duration: 0.7, bounce: 0.3)) { dealt = true } }
        .simultaneousGesture(DragGesture(minimumDistance: 0).onChanged { _ in if !touched { touched = true } })
        .task(id: torn || touched) {
            guard !reduceMotion, !torn, !touched else { return }
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1.7))
                guard !Task.isCancelled else { return }
                flip += 1
                flipAngle = -90
                withAnimation(.spring(duration: 0.5, bounce: 0.3)) { flipAngle = 0 }
            }
        }
    }

    private var own: some View {
        let category = shown.template.category
        return Button(action: tear) {
            HStack(spacing: 0) {
                VStack {
                    Spacer(minLength: 0)
                    PoruchIcon(glyph: categoryGlyph(category), size: 34)
                    Spacer(minLength: 0)
                    Text(shown.label.uppercased())
                        .font(PoruchFont.ticket(12, .caption)).kerning(0.7).lineLimit(1).minimumScaleFactor(0.7)
                        .rotation3DEffect(.degrees(flipAngle), axis: (1, 0, 0), perspective: 0.6)
                        .padding(.bottom, 16)
                }
                .foregroundStyle(paintInk(category))
                .frame(width: 96).frame(maxHeight: .infinity)
                .background(paint(category), in: UnevenRoundedRectangle(topLeadingRadius: 20, bottomLeadingRadius: 20, style: .continuous))
                .overlay(alignment: .trailing) { PaperPerforation(vertical: true) }
                .motion(.easeInOut(duration: 0.3), value: flip)
                .offset(x: torn ? -10 : 0, y: torn ? 34 : 0).rotationEffect(.degrees(torn ? -18 : 0)).opacity(torn ? 0 : 1)
                .accessibilityHidden(true)
                choiceFace(Copy.create_choice_own, Copy.create_choice_own_hint, surface: Palette.paper, ink: Palette.paperInk, soft: Palette.paperInkSoft)
                    .clipShape(UnevenRoundedRectangle(bottomTrailingRadius: 20, topTrailingRadius: 20, style: .continuous))
                    .offset(x: torn ? 8 : 0).rotationEffect(.degrees(torn ? 1.5 : 0))
            }
            .frame(height: 170)
        }
        .buttonStyle(PressableStyle())
        .disabled(torn)
    }

    private var afisha: some View {
        Button { choose(false) } label: {
            StubTicket(paint: paint(.music), stub: 96, radius: 20, face: Palette.surface) {
                PoruchIcon(glyph: PoruchIcons.ticket, size: 34).foregroundStyle(paintInk(.music))
            } content: {
                choiceFace(Copy.create_choice_afisha, Copy.create_choice_afisha_hint, surface: .clear, ink: Palette.ink, soft: Palette.inkSecondary)
            }
            .frame(height: 170)
        }
        .buttonStyle(PressableStyle())
    }

    private func choiceFace(_ title: String, _ hint: String, surface: Color, ink: Color, soft: Color) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(PoruchFont.ticket(32, .title)).foregroundStyle(ink)
            Text(hint).font(PoruchFont.subhead).foregroundStyle(soft)
                .multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
        }
        .padding(.horizontal, 18)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .background(surface)
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
    }

    /// Корінець відлітає за 380 мс, і лише тоді відкривається редактор.
    private func tear() {
        guard !torn else { return }
        if reduceMotion { choose(true); return }
        withAnimation(.timingCurve(0.55, 0, 0.8, 0.3, duration: 0.38)) { torn = true }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.38) { choose(true) }
    }
}

private extension View {
    /// Квитки заходять знизу з нахилом, по черзі.
    func dealt(_ dealt: Bool, tilt: Double, delay: Double) -> some View {
        offset(y: dealt ? 0 : 110).rotationEffect(.degrees(dealt ? 0 : tilt)).opacity(dealt ? 1 : 0)
            .motion(.spring(duration: 0.7, bounce: 0.3).delay(delay), value: dealt)
    }
}

/// Квиток чернетки над формою: фарба жанру заливає корінець, шаблон чи анонс підкидає квиток.
/// Для VoiceOver — повтор форми, тож прихований.
struct DraftTicket: View {
    let form: EditorForm
    let taken: Int
    let bump: Int
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var under: EventCategory?
    @State private var wash: CGFloat = 1

    private var title: String { form.title.trimmingCharacters(in: .whitespacesAndNewlines) }
    private var place: String { form.address.trimmingCharacters(in: .whitespacesAndNewlines) }

    private var seatsLine: String {
        let seats = taken > 0 ? Copy.detail_seats_line("\(taken)", "\(form.capacity)") : Copy.create_ticket_seats(form.capacity)
        let entry = form.isPaid ? form.price.map { Copy.price_value("\($0)") } : Copy.create_ticket_free
        return [seats, entry].compactMap { $0 }.joined(separator: " · ")
    }

    var body: some View {
        let parts = draftStubParts(at: form.starts, zone: form.timeZone)
        let category = form.category
        StubTicket(paint: paint(under ?? category), stub: 100, radius: 20, edged: true) {
            VStack(spacing: 7) {
                Text(parts.big).font(PoruchFont.figure(42, .title)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6)
                Text(parts.small).font(PoruchFont.ticket(12, .caption)).kerning(0.6).lineLimit(1).minimumScaleFactor(0.7)
            }
            .foregroundStyle(paintInk(category))
            .padding(.horizontal, 6)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background { paint(category).clipShape(WashShape(progress: wash)) }
            .clipped()
        } content: {
            VStack(alignment: .leading, spacing: 6) {
                GenreTag(category: category, size: 11)
                Text(title.isEmpty ? Copy.create_ticket_title_blank : TitleRules.shared.display(title: title))
                    .font(PoruchFont.ticket(22, .headline)).lineLimit(2)
                    .foregroundStyle(title.isEmpty ? Palette.paperInkSoft.opacity(0.75) : Palette.paperInk)
                Text(place.isEmpty ? Copy.create_ticket_place_blank : place)
                    .font(PoruchFont.caption.weight(.medium)).foregroundStyle(Palette.paperInkSoft).lineLimit(1)
                Text(seatsLine).font(PoruchFont.ticket(15, .subheadline)).foregroundStyle(Palette.paperInk).lineLimit(1)
            }
            .padding(.horizontal, 16).padding(.vertical, 12)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .frame(height: 128)
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
        .keyframeAnimator(initialValue: CGFloat(0), trigger: reduceMotion ? 0 : bump) { ticket, lift in
            ticket.offset(y: -6 * lift).rotationEffect(.degrees(-1.5 * lift)).scaleEffect(1 + 0.02 * lift)
        } keyframes: { _ in
            SpringKeyframe(1, duration: 0.18)
            SpringKeyframe(0, duration: 0.42)
        }
        .onChange(of: category) { old, _ in
            guard !reduceMotion else { return }
            under = old
            wash = 0
            withAnimation(Motion.ease(0.6)) { wash = 1 } completion: { under = nil }
        }
        .accessibilityHidden(true)
    }
}

/// Коло з лівого краю корінця, що росте до повного покриття.
private struct WashShape: Shape {
    var progress: CGFloat
    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }
    func path(in rect: CGRect) -> Path {
        let r = progress * hypot(rect.width, rect.height) * 1.5
        return Path(ellipseIn: CGRect(x: rect.minX - r, y: rect.midY - r, width: r * 2, height: r * 2))
    }
}

/// Шаблони — маленькі квитки: зверху корінець зі знаком жанру, під ним назва й місця.
struct TemplateRail: View {
    let selected: MeetupTemplate?
    let ownSelected: Bool
    let pick: (MeetupTemplate, String) -> Void
    let own: () -> Void
    @State private var dealt = false

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(alignment: .top, spacing: 10) {
                MiniTicket(category: nil, glyph: PoruchIcons.plus, label: Copy.create_template_own, meta: Copy.create_template_own_meta, on: ownSelected, action: own)
                    .accessibilityLabel(Copy.create_template_own)
                    .dealt(dealt, tilt: 6, delay: 0.12)
                ForEach(Array(meetupTemplates.enumerated()), id: \.element.template) { index, item in
                    let template = item.template
                    MiniTicket(
                        category: template.category, glyph: categoryGlyph(template.category), label: item.label,
                        meta: Copy.create_template_meta("\(template.seats)", hours(template.minutes)), on: selected == template
                    ) { pick(template, item.label) }
                    .dealt(dealt, tilt: [-5.0, 7, -4, 5, -6, 4][index % 6], delay: 0.12 + Double(index + 1) * 0.055)
                }
            }
            .padding(.top, 16).padding(.bottom, 6)
        }
        .contentMargins(.horizontal, Space.page, for: .scrollContent)
        .padding(.horizontal, -Space.page)
        .onAppear { withMotion(.spring(duration: 0.7, bounce: 0.3)) { dealt = true } }
    }

    private func hours(_ minutes: Int32) -> String {
        minutes % 60 == 0 ? "\(minutes / 60)" : String(format: "%.1f", Double(minutes) / 60).replacingOccurrences(of: ".", with: ",")
    }
}

private struct MiniTicket: View {
    /// nil — «Своя»: фарба поточного жанру форми не потрібна, корінець нейтральний.
    let category: EventCategory?
    let glyph: PoruchGlyph
    let label: String
    let meta: String
    let on: Bool
    let action: () -> Void

    private var shape: TicketShape { TicketShape(vertical: true, stub: 70, radius: 14, notch: 7) }
    private var edge: Color { on ? (category.map(paint) ?? Palette.ink) : Palette.hairline }

    var body: some View {
        Button(action: action) {
            face
                .background(on ? Palette.paper : Palette.surface)
                .clipShape(shape)
                .overlay { shape.stroke(edge, lineWidth: on ? 2 : 1) }
                .shadow(color: .black.opacity(on ? 0.28 : 0), radius: 10, y: 10)
                .offset(y: on ? -10 : 0).rotationEffect(.degrees(on ? -3 : 0))
                .motion(.spring(duration: 0.45, bounce: 0.35), value: on)
                .dynamicTypeSize(...DynamicTypeSize.xLarge)
        }
        .buttonStyle(PressableStyle())
        .accessibilityLabel("\(label), \(meta)")
        .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
    }

    private var face: some View {
            VStack(alignment: .leading, spacing: 0) {
                PoruchIcon(glyph: glyph, size: 22)
                    .foregroundStyle(category.map(paintInk) ?? Palette.ink)
                    .frame(maxWidth: .infinity).frame(height: 50)
                    .background(category.map(paint) ?? Palette.hairline)
                    .overlay(alignment: .bottom) {
                        PaperPerforation(vertical: false, color: on ? Palette.paper : Palette.surface).frame(height: 3).offset(y: 1.5)
                    }
                VStack(alignment: .leading, spacing: 5) {
                    Text(label).font(PoruchFont.ticket(18, .headline)).lineLimit(1).minimumScaleFactor(0.7)
                    Text(meta).font(PoruchFont.caption).opacity(0.75).lineLimit(2)
                }
                .foregroundStyle(on ? Palette.paperInk : Palette.ink)
                .padding(.horizontal, 10)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
            }
            .frame(width: 96, height: 120)
    }
}

/// «Готовність квитка»: чотири позначки з правил чернетки (`EventDraft.validate`) і кнопка фарби жанру.
struct ReadyBar: View {
    let issues: [DraftField]
    let category: EventCategory
    let title: String
    let loading: Bool
    let enabled: Bool
    let publish: () -> Void

    private var marks: [(String, Bool)] {
        [
            (Copy.ready_title, !issues.contains(.title)),
            (Copy.when_label, !issues.contains { $0.part == .when }),
            (Copy.where, !issues.contains { $0.part == .place }),
            (Copy.ready_seats, !issues.contains(.capacity))
        ]
    }

    var body: some View {
        let ready = issues.isEmpty
        VStack(spacing: 12) {
            HStack {
                ForEach(marks, id: \.0) { label, ok in
                    HStack(spacing: 6) {
                        ZStack {
                            if ok {
                                Circle().fill(PanelTone.yellow.fill)
                                PoruchIcon(glyph: PoruchIcons.check, size: 13).foregroundStyle(Palette.paperInk)
                            } else {
                                Circle().strokeBorder(Palette.inkTertiary, style: StrokeStyle(lineWidth: 2, dash: [3, 2.5]))
                            }
                        }
                        .frame(width: 24, height: 24)
                        .rotationEffect(.degrees(ok ? -8 : 0))
                        .motion(.spring(duration: 0.4, bounce: 0.4), value: ok)
                        Text(label).font(PoruchFont.ticket(15, .subheadline))
                            .foregroundStyle(ok ? Palette.ink : Palette.inkTertiary)
                    }
                    .frame(maxWidth: .infinity)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(label)
                    .accessibilityValue(ok ? Copy.published_done : "")
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityLabel(Copy.ready_label)
            .dynamicTypeSize(...DynamicTypeSize.xxLarge)
            Button(action: publish) {
                HStack(spacing: Space.sm) {
                    if loading { ProgressView().tint(ready ? paintInk(category) : Palette.inkTertiary) }
                    Text(title).font(PoruchFont.ticket(21, .headline))
                }
                .foregroundStyle(ready ? paintInk(category) : Palette.inkTertiary)
                .frame(maxWidth: .infinity, minHeight: 56)
                .background(ready ? paint(category) : Palette.hairline, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                .motion(.easeInOut(duration: 0.35), value: ready)
                .motion(.easeInOut(duration: 0.35), value: category)
            }
            .buttonStyle(PressableStyle())
            // Не вимикати за незаповнену форму: натискання показує, що не так.
            .disabled(!enabled)
        }
        .padding(14)
        .background(Palette.surfaceRaised, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).strokeBorder(Palette.hairline))
        .shadow(color: .black.opacity(0.3), radius: 15, y: 10)
        .padding(.horizontal, 10).padding(.bottom, 4)
    }
}
