import SwiftUI
import Shared

struct FollowsRoute: Hashable {}

struct FollowsView: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openMap) private var openMap
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var showingPerson = false
    /// Знімок на відкритті: `followsSeen` гасить лічильник, а тут він має лишитись до виходу.
    @State private var fresh: [String: Int]?
    @State private var radarPicker = false
    @State private var rowWidth: CGFloat = 0

    private var follows: [Follow] { model.state?.library.follows ?? [] }

    var body: some View {
        VStack(spacing: 0) {
            PageHeader(title: Copy.follows_title, back: { dismiss() })
            if follows.isEmpty {
                EmptyState(
                    glyph: PoruchIcons.bell, title: Copy.follows_empty_title,
                    message: Copy.follows_empty_hint, actionLabel: Copy.radar_pick, action: { radarPicker = true }
                ).padding(.top, Space.section)
                Spacer(minLength: 0)
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: Space.md) {
                        Text(Copy.follows_subtitle).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary)
                        GroupedRows {
                            ForEach(Array(follows.enumerated()), id: \.element.targetId) { position, follow in
                                if position > 0 { Divider().overlay(Palette.hairline).padding(.leading, Space.lg + 40 + Space.md) }
                                followRow(follow)
                            }
                        }
                        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { rowWidth = $0 }
                        SecondaryButton(title: Copy.radar_pick, glyph: PoruchIcons.person) { radarPicker = true }
                    }
                    .padding(.horizontal, Space.page).padding(.bottom, Space.section)
                }
            }
        }
        .background(Palette.canvas)
        .hidesTabBar()
        .toolbar(.hidden, for: .navigationBar)
        .sheet(isPresented: $radarPicker) { RadarPickerSheet() }
        .navigationBarBackButtonHidden()
        .personSheet(model, isPresented: $showingPerson)
        .onAppear {
            // Повернення з екрана артиста — той самий візит: знімок не перезнімаємо.
            if fresh == nil { fresh = Dictionary(follows.map { ($0.targetId, Int($0.fresh)) }, uniquingKeysWith: { a, _ in a }) }
            model.app.followsSeen()
        }
    }

    private func followRow(_ follow: Follow) -> some View {
        let organizer = follow.kind == .organizer
        let artist = follow.kind == .artist
        let upcoming = Int(follow.upcoming)
        let radar = artist ? model.state?.radar.first { $0.artistId == follow.targetId } : nil
        let caption = radar.map(radarLine) ?? [organizer ? Copy.organizer_short : artist ? "" : follow.city, Copy.place_upcoming(upcoming)]
            .filter { !$0.isEmpty }.joined(separator: " · ")
        // З «Поїхати», великим шрифтом чи на вузькому рядку дії стають окремим рядком під текстом: поруч із ним текст обрізався б.
        let home = model.state?.trips.home
        let go = home.flatMap { home in
            radar.flatMap { RadarRules.shared.trip(row: $0) }.map { TripRoute(home: home, eventId: $0.eventId, source: "artist") }
        }
        let stacked = go != nil || typeSize.isAccessibilitySize || (rowWidth > 0 && rowWidth < 328)
        let label = HStack(spacing: Space.md) {
            if organizer {
                Avatar(name: follow.name, url: follow.avatarUrl, size: 40)
            } else if artist {
                PoruchIcon(glyph: PoruchIcons.person, size: 20).foregroundStyle(Palette.ink)
                    .frame(width: 40, height: 40)
                    .background(Palette.surfaceMuted, in: RoundedRectangle(cornerRadius: Corner.xs, style: .continuous))
            } else {
                PoruchIcon(glyph: PoruchIcons.pin, size: 20).foregroundStyle(Palette.ink)
                    .frame(width: 40, height: 40)
                    .background(Palette.surfaceMuted, in: RoundedRectangle(cornerRadius: Corner.xs, style: .continuous))
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(follow.name).font(PoruchFont.brandTitle3).kerning(-0.1).foregroundStyle(Palette.ink)
                    .multilineTextAlignment(.leading).lineLimit(3)
                Text(caption).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                    .multilineTextAlignment(.leading)
                if let new = fresh?[follow.targetId], new > 0 {
                    StatusBadge(text: Copy.follows_new(new), tone: .accent).padding(.top, Space.xs)
                }
            }
            Spacer(minLength: 0)
        }.contentShape(Rectangle())
        let unfollow = Button {
            model.app.setFollowing(kind: follow.kind, targetId: follow.targetId, name: follow.name, following: false)
        } label: {
            Text(Copy.unfollow).font(PoruchFont.button).foregroundStyle(Palette.ink)
                .frame(minHeight: 44).contentShape(Rectangle())
        }
        .buttonStyle(.plain).fixedSize()
        .accessibilityLabel(Copy.a11y_unfollow_name("\(follow.name)"))
        let open = HStack(spacing: Space.md) {
            if artist {
                NavigationLink(value: ArtistRoute(id: follow.targetId, name: follow.name, kind: follow.artistKind)) { label }.buttonStyle(.plain)
            } else {
                Button {
                    if organizer {
                        showingPerson = true
                        model.app.openPerson(userId: follow.targetId)
                    } else {
                        model.app.openPlace(placeId: follow.targetId)
                        openMap()
                    }
                } label: { label }.buttonStyle(.plain)
            }
            if !stacked { unfollow }
        }
        return VStack(alignment: .leading, spacing: Space.sm) {
            open
            if stacked {
                FlowLayout(spacing: Space.md) {
                    if let go {
                        NavigationLink(value: go) {
                            Text(Copy.radar_go).font(PoruchFont.button).foregroundStyle(Palette.ink)
                                .padding(.horizontal, Space.lg).frame(minHeight: 44)
                                .background(Palette.brandContainer, in: buttonShape)
                        }
                        .buttonStyle(PressableStyle())
                        .accessibilityLabel(Copy.a11y_radar_go_name("\(follow.name)"))
                    }
                    unfollow
                }
                .padding(.leading, 40 + Space.md)
            }
        }
        .padding(.horizontal, Space.lg).padding(.vertical, Space.md)
    }
}
