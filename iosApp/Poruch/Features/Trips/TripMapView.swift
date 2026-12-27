import SwiftUI
import Shared

/// Мапа без тайлів: контур і місця міст — `TripMap`, усі розміри — у його одиницях. VoiceOver її не читає: список квитків
/// під нею — повна заміна.
struct TripMapView: View {
    let trips: [TripCard]
    let city: String?
    let cities: [TripCity]
    let pick: (String) -> Void

    var body: some View {
        let chosen = trips.first { $0.trip.city.city == city } ?? trips[0]
        // Нове місто — новий вигляд: маршрут до нього малюється з початку. Саме місто — `id` квитка, до якого гортає `scrollTo`.
        DrawnMap(trips: trips, chosen: chosen, cities: cities, pick: pick).id("map \(chosen.trip.city.city)")
            .decorative()
    }
}

private struct DrawnMap: View {
    let trips: [TripCard]
    let chosen: TripCard
    let cities: [TripCity]
    let pick: (String) -> Void
    @State private var drawn: CGFloat = UIAccessibility.isReduceMotionEnabled ? 1 : 0

    var body: some View {
        TripCanvas(trips: trips, chosen: chosen, cities: cities, drawn: drawn)
            .aspectRatio((TripMap.shared.WIDTH + edge * 2) / TripMap.shared.HEIGHT, contentMode: .fit)
            .overlay {
                GeometryReader { box in
                    let scale = box.size.width / (TripMap.shared.WIDTH + edge * 2)
                    Color.clear.contentShape(Rectangle()).onTapGesture { tap in
                        let near = trips.map { card in
                            let at = TripMap.shared.place(city: card.trip.city).on(scale)
                            return (city: card.trip.city.city, away: hypot(at.x - tap.x, at.y - tap.y))
                        }.min { $0.away < $1.away }
                        // Зона дотику крапки — 44 pt.
                        if let near, near.away <= 22 { pick(near.city) }
                    }
                }
            }
            .onAppear { withMotion { drawn = 1 } }
    }
}

private let labels = 6
/// Поле мапи ліворуч і праворуч: крапка Ужгорода лежить на самому краю контуру.
private let edge = 8.0

private struct TripCanvas: View, Animatable {
    let trips: [TripCard]
    let chosen: TripCard
    let cities: [TripCity]
    var drawn: CGFloat
    @ScaledMetric(relativeTo: .caption) private var fontSize: CGFloat = 12

    var animatableData: CGFloat {
        get { drawn }
        set { drawn = newValue }
    }

    var body: some View {
        Canvas { context, size in
            let map = TripMap.shared
            let scale = size.width / (map.WIDTH + edge * 2)
            let home = chosen.trip.home, goal = chosen.trip.city
            // Обране — перше, далі дім: перші в списку мають перевагу за місце.
            let named = [goal, home] + trips.prefix(labels).map(\.trip.city).filter { $0.city != goal.city }
            let hours = Dictionary(trips.map { ($0.trip.city.city, Copy.trips_map_label($0.trip.city.city, "\($0.hours)")) }) { first, _ in first }
            func text(_ city: TripCity, _ color: Color) -> GraphicsContext.ResolvedText {
                context.resolve(Text(hours[city.city] ?? city.city)
                    .font(.system(size: min(fontSize, 18), weight: city.city == goal.city ? .bold : .medium)).foregroundStyle(color))
            }
            let texts = named.map { text($0, Palette.ink) }
            let measured = texts.map { $0.measure(in: CGSize(width: CGFloat.infinity, height: .infinity)) }
            let empty = cities.filter { $0.city != home.city && hours[$0.city] == nil }.map { map.place(city: $0) }
            let dots = named + trips.map(\.trip.city).filter { city in !named.contains { $0.city == city.city } }
            let way = map.way(from: map.place(city: home), to: map.place(city: goal))
            let boxes = map.captions(
                sizes: measured.map { TripPoint(x: $0.width / scale, y: $0.height / scale) },
                dots: dots.map { map.place(city: $0) }, empty: empty, way: way
            )

            var land = path(map.outline, scale)
            land.closeSubpath()
            context.fill(land, with: .color(Palette.brandContainer))
            context.stroke(land, with: .color(Palette.inkTertiary.opacity(0.4)), style: StrokeStyle(lineWidth: 1.5 * scale, lineJoin: .round))
            for ring in map.rings(empty: empty, boxes: boxes) {
                context.stroke(circle(ring.on(scale), 5 * scale), with: .color(Palette.inkTertiary.opacity(0.6)), lineWidth: 2 * scale)
            }
            context.stroke(
                path(way, scale).trimmedPath(from: 0, to: drawn), with: .color(Palette.accentText),
                style: StrokeStyle(lineWidth: 3 * scale, dash: [7 * scale, 7 * scale])
            )
            context.fill(circle(map.place(city: home).on(scale), 8 * scale), with: .color(Palette.ink))
            for card in trips.filter({ $0.trip.city.city != goal.city }) + [chosen] {
                let at = map.place(city: card.trip.city).on(scale)
                let radius = card.trip.city.city == goal.city ? 10 + 4 * drawn : 10
                context.fill(circle(at, (radius + 1.5) * scale), with: .color(Palette.surface))
                context.fill(circle(at, (radius - 1.5) * scale), with: .color(paint(EventCategory.companion.fromKey(key: card.trip.event.category))))
            }
            for (index, city) in named.enumerated() {
                guard let box = boxes[index] as? TripBox else { continue }
                let at = TripPoint(x: box.left, y: box.top).on(scale)
                // Обведення літер `Canvas` не вміє: ореол — той самий напис кольором землі по колу.
                let halo = text(city, Palette.brandContainer)
                context.drawLayer { layer in
                    layer.clip(to: land)
                    for step in 0..<12 {
                        let angle = Double(step) * .pi / 6
                        layer.draw(halo, at: CGPoint(x: at.x + cos(angle) * 3.5 * scale, y: at.y + sin(angle) * 3.5 * scale), anchor: .topLeading)
                    }
                }
                context.draw(texts[index], at: at, anchor: .topLeading)
            }
        }
    }
}

private func path(_ points: [TripPoint], _ scale: Double) -> Path { Path { $0.addLines(points.map { $0.on(scale) }) } }

private func circle(_ center: CGPoint, _ radius: Double) -> Path {
    Path(ellipseIn: CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2))
}

private extension TripPoint {
    func on(_ scale: Double) -> CGPoint { CGPoint(x: (x + edge) * scale, y: y * scale) }
}
