import CoreLocation
import PhotosUI
import Shared
import SwiftUI

/// Разове положення. Точне просимо лише тоді, коли людина лишає напис: застосунок за замовчуванням знає місце приблизно.
@MainActor final class WallSpot: NSObject, @preconcurrency CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var allowed: CheckedContinuation<Void, Never>?
    private var found: CheckedContinuation<CLLocation?, Never>?

    override init() {
        super.init()
        manager.delegate = self
    }

    /// Для картки: якщо дозволу ще нема, відстань просто не показуємо.
    func known() async -> CLLocation? {
        [.authorizedWhenInUse, .authorizedAlways].contains(manager.authorizationStatus) ? await locate(exact: false) : nil
    }

    func locate(exact: Bool) async -> CLLocation? {
        guard found == nil, allowed == nil else { return nil }
        if manager.authorizationStatus == .notDetermined {
            await withCheckedContinuation { allowed = $0; manager.requestWhenInUseAuthorization() }
        }
        guard [.authorizedWhenInUse, .authorizedAlways].contains(manager.authorizationStatus) else { return nil }
        if exact, manager.accuracyAuthorization == .reducedAccuracy {
            try? await manager.requestTemporaryFullAccuracyAuthorization(withPurposeKey: "Wall")
            guard manager.accuracyAuthorization == .fullAccuracy else { return nil }
        }
        manager.desiredAccuracy = exact ? kCLLocationAccuracyBest : kCLLocationAccuracyHundredMeters
        return await withCheckedContinuation { found = $0; manager.requestLocation() }
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        guard manager.authorizationStatus != .notDetermined else { return }
        allowed?.resume()
        allowed = nil
    }
    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) { finish(locations.last) }
    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) { finish(nil) }
    private func finish(_ location: CLLocation?) {
        found?.resume(returning: location)
        found = nil
    }
}

/// Чи може цей телефон оживляти стіни. Сітку, яку рухаємо щокадру, RealityKit вміє з iOS 18.
@MainActor var wallsAvailable: Bool {
    if #available(iOS 18.0, *) { WallStage.supported } else { false }
}

/// Стіни на мапі. Підвантажуємо довкола видимого центру, коли мапу посунули відчутно.
@MainActor @Observable final class WallPins {
    private(set) var marks: [WallMark] = []
    /// Стіна, чия картка відкрита.
    private(set) var picked: WallMark?
    @ObservationIgnored let spot = WallSpot()
    @ObservationIgnored private let app: PoruchApp
    @ObservationIgnored private var subscription: Subscription?
    @ObservationIgnored private var asked: CLLocation?

    init(app: PoruchApp) {
        self.app = app
        subscription = app.walls.observe { [weak self] state in
            guard let self else { return }
            // Напису за посиланням серед сусідніх нема: його пін стоїть, поки відкрита картка.
            let hidden = state.picked.flatMap { mark in state.marks.contains { $0.id == mark.id } ? nil : mark }
            let marks = state.marks + (hidden.map { [$0] } ?? [])
            if self.marks != marks { self.marks = marks }
            if self.picked != state.picked { self.picked = state.picked }
        }
    }
    // Без `deinit`: модель живе стільки, скільки `AppModel`.

    func around(latitude: Double, longitude: Double) {
        let here = CLLocation(latitude: latitude, longitude: longitude)
        guard wallsAvailable, asked.map({ $0.distance(from: here) > 1500 }) ?? true else { return }
        asked = here
        app.walls.load(latitude: latitude, longitude: longitude, quiet: true)
    }
}

/// Екран стін: спільний стан `app.walls`, сцена й те, що людина зараз набирає.
@available(iOS 18.0, *)
@MainActor @Observable final class WallModel {
    private(set) var state: WallState
    private(set) var preparing = false
    var trouble: String?
    var text = ""
    var gift = ""
    var stock = 10
    /// Напис для когось: на мапі його нема.
    var linkOnly = false
    var place: WallPlace?
    /// Фото закладу зсередини: його побачать за стіною.
    private(set) var room: UIImage?
    private(set) var readingRoom = false
    @ObservationIgnored private var roomFile: Data?

    let stage = WallStage()
    @ObservationIgnored private let app: PoruchApp
    @ObservationIgnored private let spot = WallSpot()
    @ObservationIgnored private var subscription: Subscription?
    /// Мапу вже віддано сцені: наступні оновлення стану не мають починати пошук наново.
    @ObservationIgnored private var searching: String?

    init(app: PoruchApp) {
        self.app = app
        state = app.walls.state.value as? WallState ?? WallState(
            marks: [], loading: false, sending: false, opened: nil, openedMap: nil, openedRoom: nil, sent: nil, takenMark: nil, places: [], opening: false, picked: nil
        )
    }

    var mark: WallMark? { state.opened }
    var busy: Bool { preparing || state.sending }
    var ready: Bool {
        stage.mapped && WallRules.shared.isReady(text: text) && (place == nil || (roomFile != nil && !gift.trimmingCharacters(in: .whitespaces).isEmpty))
    }

    func appear(_ id: String?, city: CityState?) {
        subscription = app.walls.observe { [weak self] in self?.received($0) }
        if let id { app.walls.open(id: id) } else { stage.start() }
        Task {
            let here = await spot.locate(exact: false)?.coordinate
            // Без дозволу на місце шукаємо навколо центру міста, яке людина обрала сама.
            if let latitude = here?.latitude ?? city?.latitude, let longitude = here?.longitude ?? city?.longitude {
                stage.spot = (latitude, longitude)
                app.walls.load(latitude: latitude, longitude: longitude, quiet: false)
            }
        }
    }

    func disappear() {
        subscription?.close()
        subscription = nil
        app.walls.close()
        stage.pause()
    }

    func open(_ mark: WallMark) {
        searching = nil
        app.walls.open(id: mark.id)
    }

    /// Назад до своєї чистої стіни.
    func startOver() {
        searching = nil
        text = ""
        gift = ""
        place = nil
        linkOnly = false
        room = nil
        roomFile = nil
        stage.spell("")
        app.walls.close()
        stage.start()
    }

    func retry() {
        if let mark { open(mark) } else { stage.start() }
    }

    func leave() async {
        guard ready, !busy else { return }
        preparing = true
        defer { preparing = false }
        async let files = stage.capture()
        guard let here = await spot.locate(exact: true)?.coordinate else {
            _ = await files
            trouble = Copy.wall_exact_needed
            return
        }
        guard let files = await files else { trouble = Copy.wall_learning; return }
        let draft = WallMarkDraft(
            id: stage.scanID.uuidString.lowercased(), kind: place == nil ? .note : .drop, text: text,
            detail: place == nil ? nil : gift, latitude: here.latitude, longitude: here.longitude,
            stock: place == nil ? nil : KotlinInt(int: Int32(stock)), placeId: place?.id,
            linkOnly: place == nil && linkOnly
        )
        let photo = await Task.detached { kotlinBytes(files.photo) }.value, map = await Task.detached { kotlinBytes(files.map) }.value
        let inside = place == nil ? nil : roomFile.map(kotlinBytes)
        app.walls.leave(draft: draft, photo: photo, worldMap: map, room: inside)
    }

    func pick(_ item: PhotosPickerItem) async {
        readingRoom = true
        defer { readingRoom = false }
        switch await pickedJPEGData(item, maxPixel: 1600) {
        case .success(let jpeg):
            roomFile = jpeg
            room = UIImage(data: jpeg)
        case .failure(let problem): trouble = problem.message
        }
    }

    func take() { if let mark { app.walls.take(id: mark.id) } }
    func remove() { if let mark { app.walls.remove(mark: mark); startOver() } }
    func report(_ reason: ReportReason, _ details: String) { if let mark { app.walls.report(id: mark.id, reason: reason, details: details) } }

    /// Кличе поле після зміни, а не `didSet`: правку в самому сеттері `TextField` не показує.
    func retype() {
        let clean = WallRules.shared.normalize(raw: text)
        if clean != text { text = clean } else if mark == nil { stage.spell(clean) }
    }

    private func received(_ next: WallState) {
        let before = state
        state = next
        if let mark = next.opened, let map = next.openedMap, searching != mark.id {
            searching = mark.id
            stage.spell(mark.text)
            stage.spot = (mark.latitude, mark.longitude)
            stage.interior = next.openedRoom.flatMap { UIImage(data: Bytes_iosKt.dataOf(bytes: $0))?.cgImage }
            stage.start(map: Bytes_iosKt.dataOf(bytes: map))
        }
        // Напису вже нема або він не відкрився: повертаємось до чистої стіни, причину показує банер.
        let missed = before.opening && !next.opening && next.openedMap == nil
        let gone = before.opened != nil && next.opened == nil && searching != nil
        if missed || gone { searching = nil; stage.spell(text); stage.start() }
    }
}
