import SwiftUI
import Shared

/// Квиток картки події: афіша, назва й корінець з часом. Висота стала: що коротша назва, то більше місця афіші.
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

    private var stub: CGFloat { 104 * min(max(textScale, 1), 1.4) }
    private var going: Bool { view.room?.joined == true && !view.ended && !view.cancelled }
    private var several: Bool { view.sessions.count > 1 }

    var body: some View {
        VStack(spacing: 0) {
            poster.frame(minHeight: 120, maxHeight: .infinity)
            face
            Button(action: when) { stubRow }
                .buttonStyle(PressableStyle(pressedScale: 1))
                .disabled(event.isCancelled && !several)
                .accessibilityElement(children: .combine)
                .accessibilityHint(several ? Copy.sessions_title : Copy.calendar_short)
        }
        .frame(minHeight: 376)
        .background(Palette.paper)
        .clipShape(TicketShape(vertical: true, stub: stub, radius: Corner.hero, notch: 11))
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
            GoingStamp(shown: going, hit: stampHit, fill: Palette.paper)
        } else if let state {
            GoingStamp(shown: true, hit: 0, text: state.0, color: state.1 == .danger ? Palette.dangerFill : Palette.paperInk, fill: Palette.paper)
        }
    }

    private var face: some View {
        let title = event.displayTitle
        return VStack(alignment: .leading, spacing: 9) {
            if let inviter = view.inviter {
                Text(Copy.invite_from(inviter.name)).font(PoruchFont.label).foregroundStyle(Palette.paperInkSoft)
            }
            Text(title)
                .font(PoruchFont.ticket(title.count > 26 ? 36 : 44, .largeTitle)).kerning(-0.8).lineSpacing(-5)
                .foregroundStyle(Palette.paperInk)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            if let byline {
                Text(byline).font(.system(.callout, weight: .semibold)).foregroundStyle(Palette.paperInkSoft)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(.horizontal, 20).padding(.top, 16).padding(.bottom, 20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
    }

    private var byline: String? {
        if let room = view.room, !room.organizerName.isEmpty { return Copy.hosted_by(room.organizerName) }
        return event.placeName?.isEmpty == false ? event.placeName : nil
    }

    private var stubRow: some View {
        let when = cardDay(event)
        let live = when.today && event.countdown(now: nowInstant(), withinDays: 1) != nil
        return HStack(spacing: 14) {
            Text(stubParts(event).big).font(PoruchFont.figure(72)).monospacedDigit()
                .strikethrough(event.isCalledOff, color: ticketStubInk(event))
                .lineLimit(1).minimumScaleFactor(0.5)
            Spacer(minLength: 0)
            VStack(alignment: .trailing, spacing: 3) {
                Text(when.day)
                if live { CountdownChip(event: event, withinDays: 1, plain: true) }
                else if let date = when.date { Text(date) }
                if let more = several ? view.series.flatMap(seriesNote) : cardUntil(event) {
                    Text(more).font(.system(.subheadline, weight: .semibold))
                }
            }
            .font(PoruchFont.ticket(19, .headline)).lineLimit(1).minimumScaleFactor(0.7)
            if several { PoruchIcon(glyph: PoruchIcons.chevronDown, size: 22) }
            else if !event.isCancelled { PoruchIcon(glyph: PoruchIcons.calendarAdd, size: 26) }
        }
        .foregroundStyle(ticketStubInk(event))
        .padding(.leading, 20).padding(.trailing, 18)
        .frame(maxWidth: .infinity).frame(height: stub)
        .background(ticketStub(event))
        .overlay(alignment: .top) { PaperPerforation().padding(.horizontal, 14) }
        .contentShape(Rectangle())
        .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
    }
}
