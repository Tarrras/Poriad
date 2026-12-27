import SwiftUI
import Shared

/// [remindsAt] — коли нагадаємо; nil — не обіцяємо.
struct MineTrip: Equatable {
    let saved: SavedTrip
    let remindsAt: Int64?
}

/// Збережена поїздка вгорі «Моїх». Поламана каже, що сталося, замість потяга й нагадування, а «не знайшли в продажу» — над ними.
struct SavedTripTicket: View {
    let trip: MineTrip
    let remindable: Bool
    let open: () -> Void
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let saved = trip.saved, plan = saved.trip
        let date = tripDate(saved.saturday ?? "").split(separator: "\u{a0}").map(String.init)
        let day = date.first ?? "", month = date.dropFirst().first ?? ""
        let title = "\(plan.city.city) · \(plan.event.title)"
        let broken = saved.stands ? nil : saved.broken?.brokenText(plan, backAt: saved.chosenBack?.run.departsAt)
        let offSale = saved.state == .offSale ? Copy.state_unknown : nil
        let reminds = remindable ? trip.remindsAt.map(tripRemind) : nil
        let note = broken ?? [Copy.trip_saved_train(tripMoment(plan.out.departsAt)), reminds].compactMap { $0 }.joined(separator: " ")
        let label = [title, "\(day) \(month)", offSale, note].compactMap { $0 }.joined(separator: ". ")
        TripTicket(category: plan.event.category, big: day, small: month, label: label, action: open) {
            Text(title).font(PoruchFont.button).foregroundStyle(Palette.paperInk).lineLimit(typeSize.isAccessibilitySize ? 4 : 2)
            if let offSale { TicketNote(text: offSale, color: Palette.paperInk) }
            TicketNote(text: note, color: broken == nil ? Palette.paperInkSoft : Palette.paperDanger)
        }
    }
}
