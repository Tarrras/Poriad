import EventKit
import SwiftUI
import Shared

struct PublishedView: View {
    let published: PublishedEvent
    let done: () -> Void
    @EnvironmentObject var model: AppModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.openURL) private var openURL
    @State private var notice: Notice?
    @State private var share: ShareItems?
    @State private var folder: URL?
    @State private var preparing = false
    @State private var calendar: CalendarSession?
    @State private var ticketOut = false
    @State private var stamped = false
    /// Та сама, що в `EventMapCard`: на цю висоту квиток сховано стоїть над прорізом.
    @ScaledMetric(relativeTo: .body) private var cardHeight = mapCardHeight

    private var event: Event? {
        let state = model.state
        return state?.detail.event.flatMap { $0.id == published.id ? $0 : nil }
            ?? state?.library.myEvents.first { $0.id == published.id }
    }

    private var shareTitle: String { published.shareMode == .promote ? Copy.share_promote : Copy.share_friend }

    private let tone = PanelTone.violet

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text(Copy.create_published_title).font(PoruchFont.ticket(50, .largeTitle)).kerning(-1.2)
                    .accessibilityAddTraits(.isHeader)
                Text(Copy.published_next).font(PoruchFont.ticket(19, .headline))
                    .fixedSize(horizontal: false, vertical: true).padding(.top, 12)
                if let event { slot(event).padding(.top, 30) } else {
                    Text(TitleRules.shared.display(title: published.title)).font(PoruchFont.ticket(25, .title2)).padding(.top, 30)
                }
                VStack(spacing: 10) {
                    paperButton(shareTitle, glyph: PoruchIcons.share, filled: !published.small, loading: preparing) { shareTapped() }
                    paperButton(Copy.published_copy_link, glyph: PoruchIcons.link, filled: published.small) { copyLink() }
                    textLink(Copy.published_calendar, glyph: PoruchIcons.calendar) { addToCalendar() }
                    if published.cabinet { textLink(Copy.published_cabinet, glyph: PoruchIcons.globe) { openCabinet() } }
                }
                .padding(.top, 34)
            }
            .foregroundStyle(tone.text)
            .padding(.horizontal, Space.page).padding(.top, Space.xl).padding(.bottom, Space.page)
            .animation(reduceMotion ? nil : .easeOut(duration: 0.25), value: event == nil)
        }
        .safeAreaInset(edge: .top, spacing: 0) {
            HStack {
                Spacer()
                Button(Copy.published_done, action: done)
                    .font(PoruchFont.ticket(19, .headline)).foregroundStyle(tone.text).tapTarget()
            }
            .padding(.horizontal, Space.page).padding(.top, Space.sm)
            // Хром: не росте далі xxLarge.
            .dynamicTypeSize(...DynamicTypeSize.xxLarge)
        }
        .background(tone.fill.ignoresSafeArea())
        .notice(notice) { notice = nil }
        // Квиток виїжджає, щойно подія є: часто вона доїжджає в стан уже після появи екрана.
        .onAppear { if event != nil { printTicket() } }
        .onChange(of: event == nil) { _, missing in if !missing { printTicket() } }
        .sheet(item: $share, onDismiss: {
            if let folder { try? FileManager.default.removeItem(at: folder) }
            folder = nil
        }) { ActivitySheet(items: $0.items).presentationDetents([.medium, .large]) }
        .sheet(item: $calendar) { session in
            CalendarEditor(
                title: published.title, notes: event?.description_, location: published.location, timeZone: published.timeZone,
                start: Date(timeIntervalSince1970: TimeInterval(published.startMillis) / 1000),
                end: Date(timeIntervalSince1970: TimeInterval(published.endMillis) / 1000), store: session.store
            )
        }
    }

    /// Квиток друкується з прорізу, потім падає штамп «Опубліковано».
    private func slot(_ event: Event) -> some View {
        VStack(spacing: 0) {
            Capsule().fill(Palette.paperInk).frame(height: 14)
                .overlay(Capsule().stroke(.black.opacity(0.6), lineWidth: 3).blur(radius: 3).clipShape(Capsule()))
                .zIndex(1)
            EventMapCard(event: event, elevation: Elevation.flat, action: done)
                .overlay(alignment: .bottomTrailing) {
                    GoingStamp(shown: stamped, hit: stamped ? 1 : 0, text: Copy.create_published_stamp).padding(14)
                }
                .offset(y: ticketOut ? 0 : -(scaledMapCardHeight(cardHeight) + 6))
                .padding(.horizontal, 8).padding(.bottom, 22)
                .clipped()
                .padding(.top, -7)
        }
        .padding(.horizontal, -6)
    }

    private func paperButton(_ title: String, glyph: PoruchGlyph, filled: Bool, loading: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: Space.sm) {
                if loading { ProgressView().tint(Palette.paperInk) } else { PoruchIcon(glyph: glyph, size: 18) }
                Text(title).font(PoruchFont.ticket(21, .headline))
            }
            .foregroundStyle(filled ? Palette.paperInk : tone.text)
            .frame(maxWidth: .infinity, minHeight: 56)
            .background(filled ? Palette.paper : .clear, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(filled ? .clear : tone.text.opacity(0.55), lineWidth: 2))
        }
        .buttonStyle(PressableStyle())
        .disabled(loading)
    }

    private func textLink(_ title: String, glyph: PoruchGlyph, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: Space.sm) {
                PoruchIcon(glyph: glyph, size: 18)
                Text(title).multilineTextAlignment(.center)
            }
            .font(PoruchFont.button).foregroundStyle(tone.text.opacity(0.85))
            .frame(maxWidth: .infinity).tapTarget()
        }
        .buttonStyle(.plain)
    }

    /// Як на сайті (`.kab-done-ticket`): 1,1 с після затримки 0,25 с; штамп — на 1,45 с.
    private func printTicket() {
        guard !ticketOut else { return }
        if reduceMotion { ticketOut = true; stamped = true; return }
        withAnimation(.timingCurve(0.45, 0.05, 0.3, 1, duration: 1.1).delay(0.25)) { ticketOut = true }
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.45) { stamped = true }
    }

    private func shareTapped() {
        guard !preparing else { return }
        model.app.publishDone(action: .share)
        preparing = true
        let known = event
        Task {
            if published.shareMode == .promote {
                // Threads з меню бере лише медіа, тож текст — ще й у буфер.
                UIPasteboard.general.string = published.post
                notice = Notice(text: Copy.threads_copied, isError: false)
                // Медіа — з повних деталей: щойно опублікована подія може ще не мати картки.
                var full = known?.mediaLoaded == true ? known : nil
                if full == nil {
                    await model.reloadEvent(id: published.id)
                    full = model.state?.detail.event.flatMap { $0.id == published.id && $0.mediaLoaded ? $0 : nil }
                }
                let files = FileManager.default.temporaryDirectory.appendingPathComponent("threads-\(UUID().uuidString)", isDirectory: true)
                let downloaded = await SystemActions.download(full.map { $0.media.isEmpty ? $0.imageUrl.map { [$0] } ?? [] : $0.media.map(\.url) } ?? [], into: files)
                folder = files
                share = ShareItems(items: [published.post] + downloaded)
            } else {
                let link = (try? await model.app.inviteLink(eventId: published.id)) ?? published.link
                share = ShareItems(items: [known.map { SystemActions.inviteText(for: $0, link: link) } ?? "\(published.title)\n\(link)"])
            }
            preparing = false
        }
    }

    private func copyLink() {
        model.app.publishDone(action: .theCopy)
        UIPasteboard.general.string = published.link
        notice = Notice(text: Copy.published_link_copied, isError: false)
    }

    private func openCabinet() {
        model.app.publishDone(action: .cabinet)
        if let url = URL(string: LegalLinks.shared.CABINET) { openURL(url) }
    }

    /// Системний редактор календаря: зберігає людина, доступу до календаря не питаємо.
    private func addToCalendar() {
        model.app.publishDone(action: .calendar)
        calendar = CalendarSession(store: EKEventStore())
    }
}
