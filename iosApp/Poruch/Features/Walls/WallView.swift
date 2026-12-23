import PhotosUI
import RealityKit
import Shared
import SwiftUI

/// Ціль для `fullScreenCover`: без `id` — своя стіна, з `id` — чужа, вибрана на мапі.
struct WallTarget: Identifiable {
    var markID: String?
    var id: String { markID ?? "" }
}

@available(iOS 18.0, *)
private struct WallScene: UIViewRepresentable {
    let view: ARView
    func makeUIView(context: Context) -> ARView { view }
    func updateUIView(_ view: ARView, context: Context) {}
}

/// Живі стіни (docs/walls.md): камера на весь екран, унизу одна картка з тим, що зараз можна зробити.
@available(iOS 18.0, *)
struct WallView: View {
    let target: WallTarget
    @EnvironmentObject private var model: AppModel
    /// Не в `init`: мапа під екраном перемальовується й створювала б нову `ARView` щоразу.
    @State private var walls: WallModel?

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let walls { WallScreen(target: target, walls: walls) }
        }
        .onAppear { if walls == nil { walls = WallModel(app: model.app) } }
    }
}

@available(iOS 18.0, *)
private struct WallScreen: View {
    let target: WallTarget
    let walls: WallModel
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var auth = false
    @State private var reporting = false
    @State private var sharing = false
    @State private var roomItem: PhotosPickerItem?
    @FocusState private var typing: Bool

    private var mark: WallMark? { walls.mark }

    var body: some View {
        ZStack {
            WallScene(view: walls.stage.view).ignoresSafeArea()
                .onTapGesture { if mark?.kind == .drop { walls.stage.toggleDoor() } else { typing = false } }
                .accessibilityHidden(true)
            VStack(spacing: Space.md) {
                top
                Spacer(minLength: 0)
                card.frame(maxWidth: 520)
            }
            .padding(Space.page)
        }
        .background(.black)
        .environment(\.colorScheme, .light)
        .statusBarHidden()
        .persistentSystemOverlays(.hidden)
        .animation(reduceMotion ? nil : .snappy, value: walls.stage.phase)
        .animation(reduceMotion ? nil : .snappy, value: walls.stage.doorWide)
        .animation(reduceMotion ? nil : .snappy, value: walls.state.sent?.id)
        .onAppear {
            UIApplication.shared.isIdleTimerDisabled = true
            walls.appear(target.markID, city: model.state?.city)
        }
        .onDisappear {
            UIApplication.shared.isIdleTimerDisabled = false
            walls.disappear()
        }
        .sheet(isPresented: $auth) { NavigationStack { AuthView(reason: .wall) } }
        .sheet(isPresented: $reporting) { ReportSheet(target: .wall) { walls.report($0, $1) } }
        .notice(notice) { if walls.trouble != nil { walls.trouble = nil } else { model.app.clearNotice() } }
    }

    private var notice: Notice? {
        walls.trouble.map { Notice(text: $0, isError: true) } ?? model.state?.notice?.presented
    }

    // MARK: - Верх

    private var top: some View {
        HStack(spacing: Space.sm) {
            IconPill(glyph: PoruchIcons.close, label: Copy.close) { dismiss() }
            Spacer(minLength: 0)
            if let mark {
                // Довга назва поступається місцем годинам, а не навпаки.
                HStack(spacing: 0) {
                    Text(mark.authorName).truncationMode(.tail)
                    Text(Copy.wall_author("", "\(hoursLeft(mark))")).fixedSize()
                }
                    .font(PoruchFont.label).foregroundStyle(Palette.ink).lineLimit(1)
                    .accessibilityElement(children: .combine)
                    .padding(.horizontal, Space.lg).frame(minHeight: 40)
                    .cardSurface(radius: Corner.pill, elevation: Elevation.raised)
                Spacer(minLength: 0)
                IconPill(glyph: mark.mine ? PoruchIcons.trash : PoruchIcons.flag, label: mark.mine ? Copy.wall_erase : Copy.wall_report_title) {
                    if mark.mine { walls.remove() } else { gated { reporting = true } }
                }
            }
        }
    }

    // MARK: - Картка

    @ViewBuilder private var card: some View {
        switch walls.stage.phase {
        case .denied:
            panel(Copy.wall_camera_denied) {
                PrimaryButton(title: Copy.open_settings) {
                    if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
                }
            }
        case .lost:
            panel(Copy.wall_lost) { PrimaryButton(title: Copy.wall_retry) { walls.retry() } }
        case .ready:
            if let mark { visit(mark) } else if let sent = walls.state.sent { left(sent) } else { compose }
        case .starting, .looking, .returning:
            if let mark { hint(mark) } else {
                VStack(spacing: Space.md) {
                    nearby
                    panel(Copy.wall_aim, Copy.wall_aim_hint) {}
                }
            }
        }
    }

    private func panel(_ title: String, _ text: String? = nil, @ViewBuilder content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: Space.md) {
            VStack(alignment: .leading, spacing: Space.xs) {
                Text(title).font(PoruchFont.ticket(24, .title2)).foregroundStyle(Palette.ink)
                if let text { Text(text).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary) }
            }
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityElement(children: .combine)
            content()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(Space.lg)
        .cardSurface(radius: Corner.xl, elevation: Elevation.raised)
    }

    // MARK: - Лишити своє

    private var compose: some View {
        @Bindable var walls = walls
        return VStack(alignment: .leading, spacing: Space.md) {
            if !walls.stage.bricksFound, walls.text.isEmpty, !typing {
                Text(Copy.wall_plain).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
            }
            HStack(spacing: Space.sm) {
                TextField(Copy.wall_field, text: $walls.text, prompt: Text(Copy.wall_field_hint).foregroundStyle(Palette.inkTertiary), axis: .vertical)
                    .lineLimit(1...2).focused($typing)
                    .font(PoruchFont.ticket(typing ? 24 : 30, .title)).foregroundStyle(Palette.ink).tint(Palette.brand)
                    .multilineTextAlignment(.center).textInputAutocapitalization(.characters).autocorrectionDisabled()
                    .padding(.horizontal, Space.lg).padding(.vertical, Space.sm).frame(minHeight: 56)
                    .background(Palette.surfaceMuted, in: RoundedRectangle(cornerRadius: Corner.sm, style: .continuous))
                    .onChange(of: walls.text) { walls.retype() }
                if typing { IconPill(glyph: PoruchIcons.check, label: Copy.apply) { typing = false } }
            }
            // Поки людина друкує, картка — саме поле: літери висуваються просто над ним.
            if !typing { terms }
        }
        .padding(typing ? Space.sm : Space.lg)
        .cardSurface(radius: Corner.xl, elevation: Elevation.raised)
        .animation(reduceMotion ? nil : .snappy, value: typing)
        .sensoryFeedback(.success, trigger: walls.state.sent?.id)
    }

    @ViewBuilder private var terms: some View {
        @Bindable var walls = walls
        if let mine = walls.state.places.first {
            Toggle(isOn: Binding(get: { walls.place != nil }, set: { walls.place = $0 ? mine : nil })) {
                Text(Copy.wall_drop_toggle(mine.name)).font(PoruchFont.label).foregroundStyle(Palette.ink)
            }
            .tint(Palette.brand)
            if walls.place != nil {
                LabelledField(label: Copy.wall_drop_what, text: $walls.gift, placeholder: Copy.wall_drop_example)
                    .onChange(of: walls.gift) { _, text in
                        if text.count > Int(WallRules.shared.MAX_DETAIL) { walls.gift = String(text.prefix(Int(WallRules.shared.MAX_DETAIL))) }
                    }
                interior
                Stepper(value: $walls.stock, in: 1...Int(WallRules.shared.MAX_STOCK)) {
                    Text(Copy.wall_drop_stock("\(walls.stock)")).font(PoruchFont.label).foregroundStyle(Palette.ink)
                }
            }
        }
        if walls.place == nil {
            Toggle(isOn: $walls.linkOnly) { Text(Copy.wall_link_only).font(PoruchFont.label).foregroundStyle(Palette.ink) }
                .tint(Palette.brand)
        }
        Text(!walls.stage.mapped ? Copy.wall_learning : walls.place == nil && walls.linkOnly ? Copy.wall_link_hint : Copy.wall_public)
            .font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).fixedSize(horizontal: false, vertical: true)
        PrimaryButton(title: Copy.wall_leave, loading: walls.busy, enabled: walls.ready) {
            typing = false
            gated { Task { await walls.leave() } }
        }
    }

    private var interior: some View {
        let room = walls.room, reading = walls.readingRoom
        return PhotosPicker(selection: $roomItem, matching: .images) {
            HStack(spacing: Space.md) {
                Group {
                    if reading { ProgressView().tint(Palette.ink) }
                    else if let room { Image(uiImage: room).resizable().scaledToFill() }
                    else { PoruchIcon(glyph: PoruchIcons.camera, size: 22) }
                }
                .frame(width: 56, height: 56).background(Palette.surfaceMuted)
                .clipShape(RoundedRectangle(cornerRadius: Corner.sm, style: .continuous))
                VStack(alignment: .leading, spacing: Space.xs) {
                    Text(room == nil ? Copy.wall_drop_room : Copy.wall_drop_room_change).font(PoruchFont.label).foregroundStyle(Palette.ink)
                    Text(Copy.wall_drop_room_hint).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary).multilineTextAlignment(.leading)
                }
                .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
            }
            .foregroundStyle(Palette.ink).contentShape(Rectangle())
        }
        .buttonStyle(.plain).disabled(walls.busy || walls.readingRoom)
        .onChange(of: roomItem) { _, item in
            guard let item else { return }
            Task { await walls.pick(item); roomItem = nil }
        }
    }

    private func left(_ mark: WallMark) -> some View {
        panel(Copy.wall_sent, mark.linkOnly ? Copy.wall_sent_link_hint(time(mark)) : Copy.wall_sent_hint(time(mark))) {
            PrimaryButton(title: Copy.wall_send_link, glyph: PoruchIcons.share) { model.app.wallShared(); sharing = true }
        }
        .sheet(isPresented: $sharing) {
            ActivitySheet(items: [SystemActions.shareText(for: mark)]).presentationDetents([.medium, .large])
        }
    }

    // MARK: - Знайти чуже

    @ViewBuilder private var nearby: some View {
        let marks = walls.state.marks
        if !marks.isEmpty {
            VStack(alignment: .leading, spacing: Space.sm) {
                Text(Copy.wall_near).font(PoruchFont.label).foregroundStyle(.white).shadow(radius: 4)
                ScrollView(.horizontal) {
                    HStack(spacing: Space.sm) {
                        ForEach(marks, id: \.id) { mark in
                            Button { walls.open(mark) } label: { thumb(mark) }.buttonStyle(PressableStyle())
                                .accessibilityLabel(Copy.wall_author(mark.authorName, "\(hoursLeft(mark))"))
                        }
                    }
                }
                .scrollIndicators(.hidden)
            }
        }
    }

    private func thumb(_ mark: WallMark) -> some View {
        photo(mark, side: 96)
            .overlay(alignment: .bottomLeading) {
                Text(mark.authorName).font(PoruchFont.caption).foregroundStyle(.white).lineLimit(1).shadow(radius: 3).padding(Space.sm)
            }
            .overlay(alignment: .topTrailing) {
                if mark.kind == .drop {
                    PoruchIcon(glyph: PoruchIcons.ticket, size: 16).foregroundStyle(.white)
                        .padding(6).background(Palette.brand, in: Circle()).padding(6)
                }
            }
    }

    private func photo(_ mark: WallMark, side: CGFloat) -> some View {
        Group {
            if let url = URL(string: mark.photoUrl) { CachedImage(url: url, maxDimension: side, fill: true) } else { Palette.surfaceMuted }
        }
        .frame(width: side, height: side)
        .background(Palette.inkTertiary)
        .clipShape(RoundedRectangle(cornerRadius: Corner.md, style: .continuous))
        .decorative()
    }

    private func hint(_ mark: WallMark) -> some View {
        HStack(alignment: .top, spacing: Space.md) {
            photo(mark, side: 128)
            VStack(alignment: .leading, spacing: Space.xs) {
                Text(Copy.wall_find).font(PoruchFont.ticket(22, .title3)).foregroundStyle(Palette.ink)
                Text(Copy.wall_find_hint).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                if walls.state.openedMap == nil { ProgressView().padding(.top, Space.xs) }
            }
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityElement(children: .combine)
            Spacer(minLength: 0)
        }
        .padding(Space.lg)
        .cardSurface(radius: Corner.xl, elevation: Elevation.raised)
    }

    @ViewBuilder private func visit(_ mark: WallMark) -> some View {
        if mark.kind == .drop {
            if !walls.stage.doorOpen {
                InkButton(title: Copy.wall_knock, wide: true) { walls.stage.openDoor() }
            } else if walls.stage.doorWide {
                panel(mark.detail ?? "", mark.taken ? Copy.wall_taken_hint(time(mark)) : Copy.wall_left("\(mark.left?.intValue ?? 0)")) {
                    if !mark.taken {
                        PrimaryButton(title: Copy.wall_take, loading: model.state?.mutating == true, enabled: mark.mine || (mark.left?.intValue ?? 0) > 0) {
                            gated { walls.take() }
                        }
                    }
                }
                .overlay(alignment: .topTrailing) {
                    if mark.taken {
                        StampDrop(stamp: TicketStamp(text: Copy.wall_taken, tone: .success), hit: walls.state.takenMark == nil ? 0 : 1)
                            .scaleEffect(1.6).padding(Space.xl)
                    }
                }
            }
        }
    }

    // MARK: - Дрібне

    private func gated(_ action: () -> Void) {
        if model.state?.signedIn == true { action() } else { auth = true }
    }

    private func hoursLeft(_ mark: WallMark) -> Int32 {
        WallRules.shared.hoursLeft(expiresAt: mark.expiresAt, nowMillis: Int64(Date.now.timeIntervalSince1970 * 1000))
    }

    private func time(_ mark: WallMark) -> String { wallTime(mark.expiresAt) }
}

private func wallTime(_ iso: String) -> String {
    let parser = ISO8601DateFormatter()
    parser.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
    let date = parser.date(from: iso) ?? ISO8601DateFormatter().date(from: iso)
    return date?.formatted(.dateTime.hour(.twoDigits(amPM: .omitted)).minute(.twoDigits).locale(Locale(identifier: "uk_UA"))) ?? ""
}
