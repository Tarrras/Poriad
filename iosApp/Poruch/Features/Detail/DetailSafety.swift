import SwiftUI
import Shared

extension EventDetailView {
    /// Правила Мінкульту вимагають заздалегідь казати учасникам про найближче укриття. Нема даних міста — нема секції.
    @ViewBuilder
    func safety() -> some View {
        let shelters = screen.state.safety?.shelters ?? []
        let curfew = screen.state.curfew
        if !shelters.isEmpty || curfew != nil {
            VStack(alignment: .leading, spacing: Space.sm) {
                SectionHeader(title: Copy.safety_title)
                VStack(spacing: 0) {
                    if let curfew {
                        let tight = curfew.minutesLeft <= 60
                        HStack(spacing: Space.md) {
                            PoruchIcon(glyph: PoruchIcons.moon, size: 19)
                            Text(curfew.minutesLeft == 0
                                 ? Copy.curfew_during("\(curfew.endsAt)", "\(curfew.curfew.starts)")
                                 : Copy.curfew_left("\(curfew.endsAt)", "\(curfew.curfew.starts)", "\(durationWords(Int(curfew.minutesLeft)))"))
                                .font(PoruchFont.bodyText).multilineTextAlignment(.leading)
                            Spacer(minLength: 0)
                        }
                        .foregroundStyle(tight ? Palette.danger : Palette.inkSecondary)
                        .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
                    }
                    ForEach(Array(shelters.enumerated()), id: \.offset) { index, shelter in
                        if index > 0 || curfew != nil { Divider().overlay(Palette.hairline) }
                        Button { SystemActions.openInMaps(latitude: shelter.latitude, longitude: shelter.longitude, label: shelter.address) } label: {
                            HStack(spacing: Space.md) {
                                PoruchIcon(glyph: shelter.kind == .metro ? PoruchIcons.subway : PoruchIcons.shield, size: 20)
                                    .font(.system(size: 16, weight: .semibold)).foregroundStyle(Palette.inkTertiary)
                                VStack(alignment: .leading, spacing: Space.xs) {
                                    Text(Copy.shelter_kind_distance("\(shelterLabel(shelter.kind))", "\(shelter.distanceMeters)"))
                                        .font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                                    Text(shelter.address).font(PoruchFont.cardName).kerning(-0.2).foregroundStyle(Palette.ink)
                                        .multilineTextAlignment(.leading).lineLimit(2)
                                    let extras = [shelter.hours, shelter.accessible ? Copy.shelter_accessible : nil].compactMap { $0 }
                                    if !extras.isEmpty {
                                        Text(extras.joined(separator: " · ")).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                                    }
                                }
                                Spacer(minLength: 0)
                                PoruchIcon(glyph: PoruchIcons.chevronRight, size: 15).foregroundStyle(Palette.inkTertiary)
                            }
                            .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(PressableStyle())
                        .accessibilityElement(children: .combine)
                        .accessibilityHint(Copy.a11y_route_shelter)
                    }
                }
                .cardSurface()
                // Ліцензія CC BY вимагає вказати джерело.
                if !shelters.isEmpty {
                    Text(Copy.shelters_source)
                        .font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
                }
            }
        }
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

    func safetyActions(_ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.md) {
            Divider().overlay(Palette.hairline)
            HStack(spacing: Space.lg) {
                Button { if view.signedIn { reporting = .event } else { auth = .general } } label: { Text(Copy.chat_report).tapTarget() }
                if view.event?.organizerId != nil {
                    Button { if view.signedIn { blocking = true } else { auth = .general } } label: { Text(Copy.block_user).tapTarget() }
                }
                Spacer(minLength: 0)
            }.font(PoruchFont.button).foregroundStyle(Palette.inkSecondary)
        }
    }
}
