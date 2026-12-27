import SwiftUI
import Shared

/// Місце картки «Куди завгодно» після «Вашого». Дошка приходить пізніше за стрічку, а `ScrollView` не тримає позицію:
/// картка зʼявляється лише коли сторінка на самому верху або її місце нижче видимого, інакше зсуне те, на що людина
/// дивиться. Показана вже не ховається від прокрутки.
struct HomeTripSlot: View {
    let entry: HomeTripEntry?
    let open: (String) -> Void
    @State private var shown = false
    /// Чи можна показати, нічого не зсунувши. Nil — геометрії ще нема.
    @State private var safe: Bool?

    var body: some View {
        VStack(spacing: 0) {
            if shown, let entry {
                HomeTripCard(entry: entry) { open(entry.saturday) }.padding(.horizontal, Space.page).padding(.top, 30)
            }
        }
        .frame(maxWidth: .infinity)
        .onGeometryChange(for: Bool.self) { proxy in
            let top = proxy.frame(in: .scrollView).minY
            let atTop = proxy.frame(in: .named(homeContent)).minY - top < 1
            return atTop || proxy.bounds(of: .scrollView).map { top >= $0.height } == true
        } action: { safe = $0; reveal() }
        .onChange(of: entry == nil, initial: true) { _, gone in
            if gone { shown = false } else { reveal() }
        }
    }

    private func reveal() {
        if entry != nil, safe == true { shown = true }
    }
}

/// Найкраща поїздка й скільки міст на ті вихідні. Уся картка — одна кнопка.
private struct HomeTripCard: View {
    let entry: HomeTripEntry
    let action: () -> Void
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let trip = entry.card.trip
        let title = "\(trip.city.city) · \(trip.event.title)"
        let trains = Copy.trips_trains(tripMoment(trip.out.departsAt), entry.card.back.word)
        let cities = Copy.trips_cities(Int(entry.cities), tripWeekend(entry.saturday))
        // Поруч з афішею на найбільших шрифтах слова рвались би посередині.
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.md)) : AnyLayout(HStackLayout(alignment: .top, spacing: Space.md))
        Button(action: action) {
            VStack(alignment: .leading, spacing: Space.md) {
                HStack(spacing: Space.sm) {
                    Text(Copy.trips_title).font(PoruchFont.brandTitle2).kerning(-0.2).foregroundStyle(Palette.ink)
                    Spacer(minLength: 0)
                    PoruchIcon(glyph: PoruchIcons.chevronRight, size: 18).foregroundStyle(Palette.inkTertiary)
                }
                layout {
                    TripPoster(event: trip.event)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(title).font(PoruchFont.button).foregroundStyle(Palette.ink)
                        Text(trains).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                Text(cities).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
            }
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(Space.lg).cardSurface()
            // Широка афіша ширша за свою рамку: без цього зона дотику вилазить за картку.
            .contentShape([.interaction, .accessibility], Rectangle())
            .accessibilityElement(children: .ignore)
            .accessibilityLabel([Copy.trips_title, title, trains, cities].joined(separator: ". "))
            .accessibilityAddTraits(.isButton)
        }
        .buttonStyle(PressableStyle())
    }
}
