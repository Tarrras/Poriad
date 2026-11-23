import SwiftUI
import Shared

/// Окреме подання, щоб `scrollPosition` перемальовував лише карусель, а не мапу з контролами.
/// Вибір спільний з мапою; обидва напрямки виходять, коли id вже збігається.
struct EventDeck: View {
    @ScaledMetric(relativeTo: .body) private var cardHeight = mapCardHeight
    let events: [Event]
    let selectedID: String?
    let savedIDs: Set<String>
    let select: (String) -> Void
    let open: (String) -> Void
    let toggleSaved: (String) -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var carouselID: String?
    @State private var settle: Task<Void, Never>?

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(spacing: Space.md) {
                    ForEach(events, id: \.id) { event in
                        EventMapCard(
                            event: event, focused: event.id == selectedID,
                            saved: savedIDs.contains(event.id),
                            onSave: { toggleSaved(event.id) }
                        ) { open(event.id) }
                        .morphSource("map_card/\(event.id)")
                        .containerRelativeFrame(.horizontal, count: 10, span: 9, spacing: Space.md)
                        .id(event.id)
                    }
                }.scrollTargetLayout()
            }
            // Висота від картки: смуга прокрутки без власної висоти забирає все, що дадуть.
            .frame(height: scaledMapCardHeight(cardHeight) + 2 * deckSpread)
            .railContentPadding(spread: deckSpread)
            .morphScrollable()
            .scrollTargetBehavior(.viewAligned)
            .scrollPosition(id: $carouselID)
            .onChange(of: carouselID) { _, value in
                guard let value else { return }
                // Вибір чекає зупинки: `scrollPosition` віддає id кожної картки під час інерції, а вибір рухає камеру.
                // На iOS 17 нема `onScrollPhaseChange`, тож чекаємо, поки id перестане мінятись.
                settle?.cancel()
                settle = Task { @MainActor in
                    try? await Task.sleep(nanoseconds: settleDelay)
                    guard !Task.isCancelled, value != selectedID else { return }
                    select(value)
                }
            }
            // Нова карусель стає на вибране: інакше перша позиція прокрутки обирала першу картку й перебивала вибір.
            // На появі — завжди: позиція могла вже дорівнювати вибору (задана, поки вкладка була прихована).
            .onAppear { align(proxy, animated: false) }
            .onChange(of: selectedID) { _, value in
                guard value != carouselID else { return }
                align(proxy, animated: true)
            }
            // Картка вибраної події доїхала пізніше за вибір або стала на інше місце у списку.
            .onChange(of: events.firstIndex { $0.id == selectedID }) { _, _ in align(proxy, animated: false) }
            .onDisappear { settle?.cancel(); settle = nil }
        }
    }

    /// `scrollTo`, а не лише `scrollPosition`: та не прокручує на id, що вже збігається, і ставить картку
    /// «аби видно», а не лівим краєм до поля. Позицію `scrollPosition` оновить сам.
    private func align(_ proxy: ScrollViewProxy, animated: Bool) {
        guard let selectedID, events.contains(where: { $0.id == selectedID }) else { return }
        // Відкладений вибір картки, повз яку карусель стояла до цього, — не вибір людини.
        settle?.cancel()
        // Наступний прохід: на появі й одразу після зміни списку картки ще не розкладені.
        DispatchQueue.main.async {
            if animated, !reduceMotion { withAnimation { proxy.scrollTo(selectedID, anchor: .leading) } }
            else { proxy.scrollTo(selectedID, anchor: .leading) }
        }
    }
}

private let deckSpread: CGFloat = Space.xl

private let settleDelay: UInt64 = 180_000_000
