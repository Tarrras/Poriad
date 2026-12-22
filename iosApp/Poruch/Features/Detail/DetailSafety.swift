import SwiftUI
import Shared

extension EventDetailView {
    /// Правила Мінкульту вимагають заздалегідь казати учасникам про найближче укриття. Нема даних міста — нема рядків.
    @ViewBuilder
    func safety(_ event: Event, _ view: DetailScreenState) -> some View {
        let live = !view.cancelled && !view.ended
        ForEach(Array((live ? view.safety?.shelters ?? [] : []).enumerated()), id: \.offset) { _, shelter in
            CardRow(
                glyph: shelter.kind == .metro ? PoruchIcons.subway : PoruchIcons.shield,
                title: Copy.shelter_kind_distance(shelterLabel(shelter.kind), "\(shelter.distanceMeters)"),
                subtitle: [shelter.address, shelter.hours, shelter.accessible ? Copy.shelter_accessible : nil].compactMap { $0 }.joined(separator: " · "),
                action: { SystemActions.openInMaps(latitude: shelter.latitude, longitude: shelter.longitude, label: shelter.address) }
            )
            .accessibilityHint(Copy.a11y_route_shelter)
        }
        if live, let curfew = view.curfew { CardRow(glyph: PoruchIcons.moon, title: curfewText(curfew, event)) }
    }

    /// Кінець імпортованої події вигаданий, тож скільки лишиться до комендантської, кажемо лише про справжній.
    private func curfewText(_ note: CurfewNote, _ event: Event) -> String {
        guard event.endKnown else { return Copy.card_curfew(note.curfew.starts) }
        return note.minutesLeft == 0
            ? Copy.curfew_during(note.endsAt, note.curfew.starts)
            : Copy.curfew_left(note.endsAt, note.curfew.starts, durationWords(Int(note.minutesLeft)))
    }

    func shelterLabel(_ kind: ShelterKind) -> String {
        switch kind {
        case .metro: Copy.shelter_metro
        case .underpass: Copy.shelter_underpass
        case .parking: Copy.shelter_parking
        default: Copy.shelter_basement
        }
    }

    func durationWords(_ minutes: Int) -> String {
        let hours = minutes / 60, rest = minutes % 60
        if hours == 0 { return Copy.duration_minutes("\(rest)") }
        return rest == 0 ? Copy.duration_hours("\(hours)") : Copy.duration_hours("\(hours)") + " " + Copy.duration_minutes("\(rest)")
    }

}
