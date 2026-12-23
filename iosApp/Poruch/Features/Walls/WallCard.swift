import CoreLocation
import Shared
import SwiftUI

struct WallPick: Identifiable {
    let mark: WallMark
    var id: String { mark.id }
}

/// Картка стіни на мапі (docs/walls.md): чия, де й чи встигну. Самих слів тут нема навмисно: їх читають на місці.
struct WallCard: View {
    /// Лишається, поки шторка їде вниз: `picked` на той час уже порожній.
    let first: WallMark
    let openCamera: () -> Void
    @EnvironmentObject private var model: AppModel
    @State private var here: CLLocation?
    @State private var auth = false
    @State private var reporting = false
    @State private var sharing = false
    @State private var height: CGFloat = 520

    private var mark: WallMark { model.wallPins.picked.flatMap { $0.id == first.id ? $0 : nil } ?? first }
    private var gift: Bool { mark.kind == .drop }
    private var meters: CLLocationDistance? {
        here?.distance(from: CLLocation(latitude: mark.latitude, longitude: mark.longitude))
    }
    /// Без положення не гадаємо: головною лишається камера.
    private var near: Bool {
        guard let here, let meters else { return true }
        return WallRules.shared.isNear(meters: meters, accuracy: here.horizontalAccuracy)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.lg) {
                photo
                VStack(alignment: .leading, spacing: Space.xs) {
                    Text(gift ? mark.authorName : Copy.wall_card_note).font(PoruchFont.label).foregroundStyle(Palette.inkSecondary)
                    Text(gift ? mark.detail ?? "" : mark.authorName).font(PoruchFont.ticket(30, .title)).foregroundStyle(Palette.ink)
                    Text(facts).font(PoruchFont.label).foregroundStyle(Palette.ink)
                }
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityElement(children: .combine)
                Text(hint).font(PoruchFont.bodyText).foregroundStyle(Palette.inkSecondary).fixedSize(horizontal: false, vertical: true)
                actions
            }
            .padding(.horizontal, Space.page).padding(.top, Space.xl).padding(.bottom, Space.lg)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
        .presentationBackground(Palette.canvas)
        .task { here = await model.wallPins.spot.known() }
        .sheet(isPresented: $auth) { NavigationStack { AuthView(reason: .wall) } }
        .sheet(isPresented: $reporting) { ReportSheet(target: .wall) { model.app.walls.report(id: mark.id, reason: $0, details: $1) } }
        .sheet(isPresented: $sharing) {
            ActivitySheet(items: [SystemActions.shareText(for: mark)]).presentationDetents([.medium, .large])
        }
    }

    private var photo: some View {
        Color.clear.frame(height: 200)
            .overlay {
                GeometryReader { frame in
                    if let url = URL(string: mark.photoUrl) {
                        CachedImage(url: url, maxDimension: frame.size.width, fill: true).frame(width: frame.size.width, height: frame.size.height)
                    }
                }
            }
            .background(Palette.surfaceMuted)
            .clipShape(RoundedRectangle(cornerRadius: Corner.lg, style: .continuous))
            .decorative()
            .overlay(alignment: .topTrailing) {
                IconPill(glyph: mark.mine ? PoruchIcons.trash : PoruchIcons.flag, label: mark.mine ? Copy.wall_erase : Copy.wall_report_title, size: 44) {
                    if mark.mine { model.app.walls.remove(mark: mark) }
                    else if model.state?.signedIn == true { reporting = true } else { auth = true }
                }
                .padding(Space.sm)
            }
    }

    private var facts: String {
        let hours = WallRules.shared.hoursLeft(expiresAt: mark.expiresAt, nowMillis: Int64(Date.now.timeIntervalSince1970 * 1000))
        // Відстань, меншу за похибку, не показуємо: «ще 40 м» збило б з пантелику.
        let far = here.flatMap { spot in meters.flatMap { $0 > spot.horizontalAccuracy ? $0 : nil } }.map {
            Measurement(value: $0, unit: UnitLength.meters)
                .formatted(.measurement(width: .abbreviated, usage: .road).locale(Locale(identifier: "uk_UA")))
        }
        return [mark.left.map { Copy.wall_left("\($0.intValue)") }, Copy.wall_hours("\(hours)"), far].compactMap { $0 }.joined(separator: " · ")
    }

    private var hint: String {
        if !wallsAvailable { return Copy.wall_needs_ios }
        if gift { return Copy.wall_card_drop_hint }
        return mark.mine && mark.linkOnly ? Copy.wall_card_private : Copy.wall_card_hint
    }

    @ViewBuilder private var actions: some View {
        let route = { SystemActions.openInMaps(latitude: mark.latitude, longitude: mark.longitude, label: Copy.wall_title) }
        VStack(spacing: Space.sm) {
            if mark.mine {
                PrimaryButton(title: Copy.wall_send_link, glyph: PoruchIcons.share) { model.app.wallShared(); sharing = true }
                if wallsAvailable { SecondaryButton(title: Copy.wall_open_camera, glyph: PoruchIcons.camera, action: openCamera) }
            } else if wallsAvailable && near {
                PrimaryButton(title: Copy.wall_open_camera, glyph: PoruchIcons.camera, action: openCamera)
                SecondaryButton(title: Copy.open_in_maps, glyph: PoruchIcons.pin, action: route)
            } else {
                PrimaryButton(title: Copy.open_in_maps, glyph: PoruchIcons.pin, action: route)
                if wallsAvailable { SecondaryButton(title: Copy.wall_open_camera, glyph: PoruchIcons.camera, action: openCamera) }
            }
        }
    }
}
