import SwiftUI
import Shared

/// Квиток картки події: афіша, назва — найбільше слово екрана — і тихий корінець з датою.
struct CardTicket: View {
    let event: Event
    let view: DetailScreenState
    /// Штамп стану на афіші, коли людина не йде (скасовано, перенесено, черга…).
    let state: (String, BadgeTone, PoruchGlyph?)?
    let stampHit: Int
    let scroll: DetailScroll
    /// Тап по корінцю: кілька дат — усі дати, одна — свій календар.
    let when: () -> Void
    @ScaledMetric(relativeTo: .title) private var textScale: CGFloat = 1

    private var stub: CGFloat { 60 * min(max(textScale, 1), 1.4) }
    private var going: Bool { view.room?.joined == true && !view.ended && !view.cancelled }
    private var several: Bool { view.sessions.count > 1 }

    var body: some View {
        VStack(spacing: 0) {
            poster.frame(height: 172)
            face
            Button(action: when) { stubRow }
                .buttonStyle(PressableStyle(pressedScale: 1))
                .disabled(event.isCancelled && !several)
                .accessibilityElement(children: .combine)
                .accessibilityHint(several ? Copy.sessions_title : Copy.calendar_short)
        }
        .background(Palette.cardPaper)
        .clipShape(TicketShape(vertical: true, stub: stub, radius: Corner.hero, notch: 9))
        .modifier(Thud(trigger: stampHit))
    }

    private var poster: some View {
        Color.clear
            .overlay {
                if event.media.isEmpty {
                    EventArt(event: event, maxDimension: 420, glyphSize: 170, glyphDrop: 24, fill: true, focus: .poster).decorative()
                } else {
                    GeometryReader { MediaCarousel(media: event.media, scroll: scroll, height: $0.size.height) }
                }
            }
            .saturation(event.isCalledOff ? 0 : 1)
            .clipped()
            .contentShape(Rectangle())
            .overlay(alignment: .bottom) {
                if event.media.count > 1 { MediaDots(count: event.media.count, scroll: scroll).padding(.bottom, 14) }
            }
            .overlay(alignment: .bottomLeading) {
                GenreTag(category: event.category)
                    .overlay(RoundedRectangle(cornerRadius: 8, style: .continuous).inset(by: -2).stroke(Palette.paper, lineWidth: 2))
                    .padding(.leading, 20).padding(.bottom, 14)
            }
            .overlay(alignment: .bottomTrailing) { stamp.padding(.trailing, 20).padding(.bottom, 18) }
    }

    @ViewBuilder private var stamp: some View {
        if going || stampHit > 0 {
            GoingStamp(shown: going, hit: stampHit, fill: Palette.cardPaper)
        } else if let state {
            GoingStamp(shown: true, hit: 0, text: state.0, color: state.1 == .danger ? Palette.dangerFill : Palette.paperInk, fill: Palette.cardPaper)
        }
    }

    private var face: some View {
        let title = event.displayTitle
        return VStack(alignment: .leading, spacing: 7) {
            if let inviter = view.inviter {
                Text(Copy.invite_from(inviter.name)).font(PoruchFont.label).foregroundStyle(Palette.paperInkSoft)
            }
            Text(title)
                .font(PoruchFont.ticket(title.count > 26 ? 30 : 36, .largeTitle)).kerning(-0.6).lineSpacing(-3)
                .foregroundStyle(Palette.paperInk)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            if let byline {
                Text(byline).font(.system(.subheadline, weight: .medium)).foregroundStyle(Palette.paperInkSoft)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(.horizontal, 20).padding(.top, 16).padding(.bottom, 18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
    }

    private var byline: String? {
        if let room = view.room, !room.organizerName.isEmpty { return Copy.hosted_by(room.organizerName) }
        return event.placeName?.isEmpty == false ? event.placeName : nil
    }

    /// Коли — одним рядком, праворуч тихо: відлік, скільки ще дат чи до котрої.
    private var stubRow: some View {
        let when = cardWhen(event)
        let live = when.today && event.countdown(now: nowInstant(), withinDays: 1) != nil
        return HStack(spacing: Space.md) {
            Text(when.text).font(PoruchFont.ticket(20, .headline)).monospacedDigit()
                .strikethrough(event.isCalledOff, color: Palette.paperInk)
                .minimumScaleFactor(0.6)
                .accessibilityLabel(when.spoken)
            Spacer(minLength: 0)
            Group {
                if live { CountdownChip(event: event, withinDays: 1, plain: true) }
                else if let more = several ? view.series.flatMap(seriesNote) : cardUntil(event) { Text(more) }
            }
            .font(.system(.footnote, weight: .medium)).layoutPriority(1)
            if several { PoruchIcon(glyph: PoruchIcons.chevronDown, size: 20) }
            else if !event.isCancelled { PoruchIcon(glyph: PoruchIcons.calendarAdd, size: 22) }
        }
        .lineLimit(1)
        .foregroundStyle(Palette.paperInk)
        .padding(.leading, 20).padding(.trailing, 18)
        .frame(maxWidth: .infinity).frame(height: stub)
        .background(softPaint(ticketStub(event), Palette.cardPaper))
        .overlay(alignment: .top) { PaperPerforation(color: Palette.canvas).padding(.horizontal, 14) }
        .contentShape(Rectangle())
        .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
    }
}
