import SwiftUI
import MapLibre
import Shared
import CoreLocation

struct MapRegion { var south: Double; var west: Double; var north: Double; var east: Double }

private let eventSourceID = "poruch-events"
private let pointSourceID = "poruch-point"
private let ringSourceID = "poruch-places"
private let ringLayerID = "poruch-places"
/// Кільце місця, pt від центра до зовнішнього краю: усе місто, рівень вулиці, обвід і збільшення відкритого. Те саме в `MapPaint` на Android.
private let ringFar: Double = 4
private let ringNear: Double = 9
private let ringStroke: Double = 2
private let ringOpen: Double = 1.6
/// Наскільки палець може схибити.
private let tapReach: CGFloat = 26
private let districtSourceID = "poruch-district"
private let districtCasingID = "poruch-district-casing"
private let districtLineID = "poruch-district-line"
private let districtDotName = "poruch-district-dot"
private let districtDot: CGFloat = 3.5
private let districtDotSpacing: CGFloat = 8
private let districtMargin: CGFloat = 24
private let clusterLayerID = "poruch-cluster"
private let pinCountID = "poruch-pin-count"
private let clusterLeafLimit: UInt = 60
/// pt, той самий, що на Android: під ширину квитка-кластера (46 × до 1,3).
private let clusterRadius = 60
private let pinLayerID = "poruch-pin"
private let pointLayerID = "poruch-point-pin"
private let chosenIconName = "poruch-chosen"
private let glowLayerID = "poruch-glow"
private let buildingsLayerID = "poruch-buildings-3d"
private let beamsSourceID = "poruch-beams"
private let beamsLayerID = "poruch-beams"
private let selectedPinName = "poruch-pin-selected"
private let clusterStackPrefix = "poruch-stack-"
/// Нахил «поруч» з превʼю: 58°, 900 мс.
private let nearPitch: CGFloat = 58
private let tiltDuration: TimeInterval = 0.9
private let buildingsZoom: Double = 14
/// Порядок бітів у назві стосу кластера; жанр без біта лишається поза стосом.
private let stackCategories: [EventCategory] = EventCategory.companion.selectable

@MainActor final class MapController: ObservableObject {
    fileprivate weak var map: MLNMapView? {
        // Присвоюється з makeUIView: публікувати можна лише після оновлення подання.
        didSet {
            guard let map else { return }
            let pitch = map.camera.pitch
            DispatchQueue.main.async { self.pitched = pitch > 1 }
        }
    }
    @Published fileprivate(set) var pitched = false

    /// Без жесту нахилу: лише кнопка «3D» і нахил біля району.
    func toggle3D(animated: Bool) {
        guard let map else { return }
        let tilt = { [weak map] in
            guard let map else { return }
            let camera = map.camera
            camera.pitch = self.pitched ? 0 : nearPitch
            map.setCamera(camera, withDuration: animated ? tiltDuration : 0, animationTimingFunction: CAMediaTimingFunction(name: .easeOut))
        }
        // Обʼєм видно лише між будинками: з міста спершу ближче, як у превʼю.
        if !pitched, map.zoomLevel < buildingsZoom {
            map.setCenter(map.centerCoordinate, zoomLevel: buildingsZoom + 0.5, direction: map.direction, animated: animated) { tilt() }
        } else {
            tilt()
        }
    }

    func zoomIn() { zoom(by: 1) }
    func zoomOut() { zoom(by: -1) }

    func zoom(by delta: Double) {
        guard let map else { return }
        let target = min(map.maximumZoomLevel, max(map.minimumZoomLevel, map.zoomLevel + delta))
        map.setZoomLevel(target, animated: true)
    }
}

enum MapZoom {
    static let city: Double = 12
    static let street: Double = 15
}

private let cityZoom = MapZoom.city
private let focusZoom = MapZoom.street

private func iconName(_ category: EventCategory, selected: Bool) -> String {
    "poruch-pin-\(category.key)" + (selected ? "-on" : "")
}

/// «19:00 · Назва» вибраного піна, у виставки лише назва; назва коротшає до 20 знаків.
private func pinLabel(_ entry: EventIndexEntry) -> String {
    let time = entry.isMultiDay ? nil : parseEventDate(entry.startsAt).map { formatter(zone: entry.timeZone, "HH:mm").string(from: $0) }
    let title = entry.title.count > 20 ? entry.title.prefix(19).trimmingCharacters(in: .whitespaces) + "…" : entry.title
    return [time, title].compactMap { $0 }.joined(separator: " · ")
}

private func mapStyleJSON(_ scheme: ColorScheme) -> String {
    func endpoint(_ key: String, _ fallback: String) -> String {
        let value = Bundle.main.object(forInfoDictionaryKey: key) as? String ?? ""
        return value.isEmpty ? fallback : value
    }
    return MapStyleKt.poruchMapStyle(
        tokens: mapTokens(scheme),
        tilesUrl: endpoint("MAP_TILES_URL", MapEndpoints.shared.TILES),
        glyphsUrl: endpoint("MAP_GLYPHS_URL", MapEndpoints.shared.GLYPHS)
    )
}

/// Знімок, а не живий `MLNMapView`: без GL-контексту й тайлів у памʼяті, поки людина читає опис.
struct EventMapSnapshot: View {
    let latitude: Double
    let longitude: Double
    let category: EventCategory
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var displayScale
    @State private var image: UIImage?
    /// Тримаємо до кінця знімка: звільнений, він його скасовує.
    @State private var snapshotter: MLNMapSnapshotter?

    var body: some View {
        let pin = snapshotPin(category: category, scheme: scheme)
        GeometryReader { geometry in
            ZStack {
                Palette.canvasTint
                if let image { Image(uiImage: image).resizable().scaledToFill() }
                // Слід ніжки — у центрі: він на 6 вище низу картинки `stubPinImage`.
                Image(uiImage: pin).offset(y: -(pin.size.height / 2 - 6))
            }
            .frame(width: geometry.size.width, height: geometry.size.height)
            .task(id: "\(latitude),\(longitude),\(scheme),\(Int(geometry.size.width))x\(Int(geometry.size.height))") {
                await render(geometry.size)
            }
        }
    }

    private func render(_ size: CGSize) async {
        guard size.width > 0, size.height > 0 else { return }
        // Знімку потрібен URL стилю, а стиль у нас рядок.
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("poruch-style-\(scheme == .dark ? "dark" : "light").json")
        guard (try? mapStyleJSON(scheme).write(to: file, atomically: true, encoding: .utf8)) != nil else { return }
        let camera = MLNMapCamera()
        camera.centerCoordinate = CLLocationCoordinate2D(latitude: latitude, longitude: longitude)
        let options = MLNMapSnapshotOptions(styleURL: file, camera: camera, size: size)
        options.zoomLevel = MapZoom.street
        options.scale = displayScale
        // Атрибуція даних лишається.
        options.showsLogo = false
        let snapshotter = MLNMapSnapshotter(options: options)
        self.snapshotter = snapshotter
        let rendered: UIImage? = await withCheckedContinuation { continuation in
            snapshotter.start { snapshot, _ in continuation.resume(returning: snapshot?.image) }
        }
        if self.snapshotter === snapshotter { self.snapshotter = nil }
        if let rendered, !Task.isCancelled { image = rendered }
    }
}

struct EventMap: UIViewRepresentable {
    let events: [EventIndexEntry]
    let latitude: Double
    let longitude: Double
    var selectedID: String? = nil
    var eventsRevision: Int = 0
    /// Ревізія з `AppModel` не знає про локальний фільтр екрана.
    var filterKey: String = ""
    var retryToken: Int = 0
    var centerToken: Int = 0
    var district: District? = nil
    var centerZoom: Double = MapZoom.city
    var chosenPoint: (latitude: Double, longitude: Double)?
    var topInset: CGFloat = 0
    var bottomInset: CGFloat = 0
    var interactive: Bool = true
    /// Кільця місць без події, разом із `openPlace`: лише велика «Мапа».
    var places: [PlaceCard] = []
    var openPlace: PlaceCard?
    /// Інкремент везе камеру до `openPlace`.
    var placeFocus = 0
    var selectedPlace: (String) -> Void = { _ in }
    var loadFailed: (Bool) -> Void = { _ in }
    var selected: (Event) -> Void
    var selectedStack: ([String]) -> Void = { _ in }
    var moved: (MapRegion) -> Void
    /// Центр камери, а не середина видимих меж: у Меркаторі це різні числа.
    var centerChanged: (Double, Double) -> Void = { _, _ in }
    /// Після кожної зупинки камери; `moved` — лише від жесту.
    var visibleChanged: (MapRegion) -> Void = { _ in }
    var scaleChanged: ((Double) -> Void)?
    var controller: MapController?

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIView(context: Context) -> MLNMapView {
        let map = MLNMapView(frame: .zero, styleJSON: styleJSON(context.environment.colorScheme))
        // Без району: мапа, відкрита вже в районі, стане на його межі в першому `updateUIView`.
        context.coordinator.centerKey = cameraKey(districtID: 0)
        context.coordinator.scheme = context.environment.colorScheme
        map.delegate = context.coordinator
        map.setCenter(CLLocationCoordinate2D(latitude: latitude, longitude: longitude), zoomLevel: centerZoom, animated: false)
        map.allowsRotating = false
        map.allowsTilting = false
        map.allowsScrolling = interactive
        map.allowsZooming = interactive
        // Атрибуцію даних лишаємо.
        map.logoView.isHidden = true
        map.attributionButtonPosition = .bottomLeft
        map.attributionButton.tintColor = UIColor(Palette.inkTertiary)
        map.attributionButton.alpha = 0.7
        map.compassViewPosition = .topRight
        if interactive {
            let tap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.handleTap(_:)))
            map.addGestureRecognizer(tap)
        }
        // Локальний стиль MapLibre розбирає ще до призначення делегата, і didFinishLoading не лунає.
        context.coordinator.installStyleIfReady(map)
        if let scaleChanged {
            let scale = map.metersPerPoint(atLatitude: latitude)
            DispatchQueue.main.async { scaleChanged(scale) }
        }
        return map
    }

    func updateUIView(_ map: MLNMapView, context: Context) {
        context.coordinator.parent = self
        let animated = !context.environment.accessibilityReduceMotion
        map.contentInset = UIEdgeInsets(top: topInset, left: 0, bottom: bottomInset, right: 0)
        map.attributionButtonMargins = CGPoint(x: 12, y: 12)
        map.compassViewMargins = CGPoint(x: 12, y: 12)

        if context.coordinator.scheme != context.environment.colorScheme {
            context.coordinator.scheme = context.environment.colorScheme
            context.coordinator.styleReplaced()
            map.styleJSON = styleJSON(context.environment.colorScheme)
        }
        if context.coordinator.retryToken != retryToken {
            context.coordinator.retryToken = retryToken
            // Перевстановлення стилю змушує перепитати тайли.
            context.coordinator.styleReplaced()
            map.styleJSON = styleJSON(context.environment.colorScheme)
        }
        controller?.map = map
        context.coordinator.installStyleIfReady(map)
        let centerKey = cameraKey(districtID: district?.id ?? 0)
        if context.coordinator.centerKey != centerKey {
            context.coordinator.centerKey = centerKey
            if let district {
                // Ще без розміру: межі підганяємо після розкладки.
                if map.bounds.isEmpty {
                    DispatchQueue.main.async { [weak map] in if let map { fit(district, on: map, animated: false) } }
                } else {
                    fit(district, on: map, animated: animated)
                }
            } else {
                map.setCenter(CLLocationCoordinate2D(latitude: latitude, longitude: longitude), zoomLevel: centerZoom, animated: animated)
            }
        }
        context.coordinator.updateFeatures(map)
        context.coordinator.updatePlaces(map)
        context.coordinator.updateDistrict(map)
        context.coordinator.updateChosen(map)
        // Вибір, якого ще нема серед подій (індекс у дорозі), не вважаємо наведеним: шукаємо знову зі зміною складу.
        let focusKey = "\(selectedID ?? "")#\(eventsRevision)#\(filterKey)"
        if context.coordinator.focusedID != selectedID, context.coordinator.focusKey != focusKey {
            context.coordinator.focusKey = focusKey
            if let id = selectedID, let event = events.first(where: { $0.id == id }),
               let latitude = event.latitude?.doubleValue, let longitude = event.longitude?.doubleValue {
                context.coordinator.focusedID = id
                map.setCenter(
                    CLLocationCoordinate2D(latitude: latitude, longitude: longitude),
                    zoomLevel: max(map.zoomLevel, focusZoom), animated: animated
                )
            } else {
                context.coordinator.focusedID = nil
            }
        }
        // Після міста й вибраної події: картка з «Ви стежите» могла щойно змінити місто, і останнє слово за нею.
        if context.coordinator.placeFocus != placeFocus {
            context.coordinator.placeFocus = placeFocus
            if let place = openPlace?.place {
                let zoom = max(map.zoomLevel, focusZoom)
                let latitude = PlaceCardsKt.latitudeUnderCard(latitude: place.latitude, height: map.bounds.height, zoom: zoom)
                map.setCenter(CLLocationCoordinate2D(latitude: latitude, longitude: place.longitude), zoomLevel: zoom, animated: animated)
            }
        }
    }

    static func dismantleUIView(_ map: MLNMapView, coordinator: Coordinator) {
        coordinator.parent.controller?.map = nil
        map.delegate = nil
    }

    private func styleJSON(_ scheme: ColorScheme) -> String { mapStyleJSON(scheme) }

    private func cameraKey(districtID: Int64) -> String { "\(latitude),\(longitude),\(centerToken),\(districtID)" }

    private func fit(_ district: District, on map: MLNMapView, animated: Bool) {
        let bounds = MLNCoordinateBounds(
            sw: CLLocationCoordinate2D(latitude: district.south, longitude: district.west),
            ne: CLLocationCoordinate2D(latitude: district.north, longitude: district.east)
        )
        // Зверху вдвічі: ряд чипів сягає нижче за `topInset`.
        let margin = UIEdgeInsets(top: districtMargin * 2, left: districtMargin, bottom: districtMargin, right: districtMargin)
        // Район — «поруч»: нахиляємо, як у превʼю.
        let camera = map.cameraThatFitsCoordinateBounds(bounds, edgePadding: margin)
        camera.pitch = nearPitch
        map.setCamera(camera, withDuration: animated ? tiltDuration : 0, animationTimingFunction: CAMediaTimingFunction(name: .easeOut))
    }

    final class Coordinator: NSObject, MLNMapViewDelegate {
        var parent: EventMap
        var centerKey = ""
        var featureKey = ""
        var placesKey = ""
        var placeFocus = 0
        var chosenKey = ""
        var districtKey = ""
        var focusedID: String?
        var focusKey = ""
        var retryToken = 0
        var scheme: ColorScheme = .light
        private var styleReady = false
        /// Шари нахилу: `syncPitch` іде на кожен кадр руху камери, тож без пошуку за id.
        private var tiltLayers: [MLNStyleLayer] = []
        private var beamsSource: MLNShapeSource?

        init(_ parent: EventMap) { self.parent = parent }

        func mapView(_ mapView: MLNMapView, didFinishLoading style: MLNStyle) {
            install(style, on: mapView)
        }

        func installStyleIfReady(_ map: MLNMapView) {
            guard !styleReady, let style = map.style else { return }
            install(style, on: map)
        }

        /// Новий стиль стирає джерела й шари.
        func styleReplaced() {
            styleReady = false
            tiltLayers = []
            beamsSource = nil
        }

        private func cacheTiltLayers(_ style: MLNStyle) {
            tiltLayers = [buildingsLayerID, beamsLayerID].compactMap { style.layer(withIdentifier: $0) }
            beamsSource = style.source(withIdentifier: beamsSourceID) as? MLNShapeSource
        }

        private func install(_ style: MLNStyle, on mapView: MLNMapView) {
            // Повторний addSource з тим самим id — виняток.
            guard style.source(withIdentifier: eventSourceID) == nil else {
                cacheTiltLayers(style)
                styleReady = true
                featureKey = ""
                placesKey = ""
                districtKey = ""
                updateFeatures(mapView)
                updatePlaces(mapView)
                updateDistrict(mapView)
                return
            }
            registerImages(style)
            // Пін — це місце, тож point_count рахував би місця; кількість подій збирає власна властивість.
            let sumEvents = [
                NSExpression(format: "sum:({$featureAccumulated, events})"),
                NSExpression(forKeyPath: "count")
            ]
            // Прапорець жанру на кластер: з них складається назва картинки стосу (`clusterStackPrefix`).
            var properties: [String: [NSExpression]] = ["events": sumEvents]
            for category in stackCategories {
                properties["f_\(category.key)"] = [
                    NSExpression(format: "max:({$featureAccumulated, f_\(category.key)})"),
                    NSExpression(format: "TERNARY(cat == %@, 1, 0)", category.key)
                ]
            }
            let events = MLNShapeSource(identifier: eventSourceID, shape: nil, options: [
                .clustered: true, .clusterRadius: clusterRadius, .maximumZoomLevelForClustering: 15,
                .clusterProperties: properties
            ])
            let point = MLNShapeSource(identifier: pointSourceID, shape: nil, options: nil)
            style.addSource(events)
            style.addSource(point)

            // Будинки обʼємом лише в нахилі; світло жанру лежить на землі під ними.
            if let tiles = style.source(withIdentifier: "openmaptiles") {
                let buildings = MLNFillExtrusionStyleLayer(identifier: buildingsLayerID, source: tiles)
                buildings.sourceLayerIdentifier = "building"
                buildings.minimumZoomLevel = Float(buildingsZoom)
                buildings.fillExtrusionHeight = NSExpression(forKeyPath: "render_height")
                buildings.fillExtrusionBase = NSExpression(forKeyPath: "render_min_height")
                buildings.fillExtrusionColor = NSExpression(forConstantValue: resolvedUIColor(Palette.mapBuilding, scheme))
                buildings.fillExtrusionOpacity = NSExpression(forConstantValue: 0.92)
                buildings.isVisible = mapView.camera.pitch > 1
                if let labels = style.layer(withIdentifier: "label-road-major") { style.insertLayer(buildings, below: labels) }
                else { style.addLayer(buildings) }
                let glow = MLNCircleStyleLayer(identifier: glowLayerID, source: events)
                glow.predicate = NSPredicate(format: "cluster != YES")
                glow.circleColor = paintByCategory()
                glow.circleRadius = NSExpression(
                    format: "mgl_interpolate:withCurveType:parameters:stops:($zoomLevel, 'linear', nil, %@)", [11: 10, 14: 34, 17: 90]
                )
                glow.circleBlur = NSExpression(forConstantValue: 1)
                glow.circleOpacity = NSExpression(forConstantValue: scheme == .dark ? 0.7 : 0.45)
                glow.circlePitchAlignment = NSExpression(forConstantValue: "map")
                glow.circleScaleAlignment = NSExpression(forConstantValue: "map")
                style.insertLayer(glow, below: buildings)
                // Стовп світла над подією, що йде зараз, — лише в нахилі, як будинки.
                let beamSource = MLNShapeSource(identifier: beamsSourceID, shape: nil)
                style.addSource(beamSource)
                let beams = MLNFillExtrusionStyleLayer(identifier: beamsLayerID, source: beamSource)
                beams.fillExtrusionColor = glow.circleColor
                beams.fillExtrusionHeight = NSExpression(forConstantValue: 160)
                beams.fillExtrusionBase = NSExpression(forConstantValue: 0)
                beams.fillExtrusionOpacity = NSExpression(forConstantValue: scheme == .dark ? 0.55 : 0.4)
                beams.fillExtrusionHasVerticalGradient = NSExpression(forConstantValue: true)
                beams.isVisible = buildings.isVisible
                style.insertLayer(beams, above: buildings)
            }
            cacheTiltLayers(style)

            // Крапки — символами, а не пунктиром: на Android пунктирний шар часом не малювався, а вигляд має бути один.
            // Шари межі — під пінами.
            let district = MLNShapeSource(identifier: districtSourceID, shape: nil, options: nil)
            style.addSource(district)
            let casing = MLNLineStyleLayer(identifier: districtCasingID, source: district)
            casing.lineColor = NSExpression(forConstantValue: resolvedUIColor(Palette.surface, scheme))
            casing.lineOpacity = NSExpression(forConstantValue: 0.7)
            casing.lineWidth = NSExpression(forConstantValue: 7)
            casing.lineJoin = NSExpression(forConstantValue: "round")
            style.addLayer(casing)
            let border = MLNSymbolStyleLayer(identifier: districtLineID, source: district)
            border.symbolPlacement = NSExpression(forConstantValue: "line")
            border.symbolSpacing = NSExpression(forConstantValue: districtDotSpacing)
            border.iconImageName = NSExpression(forConstantValue: districtDotName)
            border.iconAllowsOverlap = NSExpression(forConstantValue: true)
            border.iconIgnoresPlacement = NSExpression(forConstantValue: true)
            style.addLayer(border)

            let ringSource = MLNShapeSource(identifier: ringSourceID, shape: nil, options: nil)
            style.addSource(ringSource)
            let rings = MLNCircleStyleLayer(identifier: ringLayerID, source: ringSource)
            rings.circleColor = NSExpression(forConstantValue: resolvedUIColor(Palette.surface, scheme))
            // Обвід MapLibre малює назовні від радіуса, тож віднімаємо його: розміри вгорі — по зовнішньому краю.
            func radius(_ size: Double) -> NSExpression {
                NSExpression(format: "TERNARY(open == YES, %@, %@)", NSNumber(value: size * ringOpen - ringStroke), NSNumber(value: size - ringStroke))
            }
            rings.circleRadius = NSExpression(
                format: "mgl_interpolate:withCurveType:parameters:stops:($zoomLevel, 'linear', nil, %@)",
                [11: radius(ringFar), 15: radius(ringNear)]
            )
            rings.circleStrokeColor = paintByCategory()
            rings.circleStrokeWidth = NSExpression(forConstantValue: ringStroke)
            style.addLayer(rings)

            let cluster = MLNSymbolStyleLayer(identifier: clusterLayerID, source: events)
            let bits = stackCategories.map { "CAST(f_\($0.key), 'NSString')" }.joined(separator: ", ")
            cluster.iconImageName = NSExpression(format: "mgl_join({'\(clusterStackPrefix)', \(bits)})")
            cluster.iconAllowsOverlap = NSExpression(forConstantValue: true)
            cluster.iconIgnoresPlacement = NSExpression(forConstantValue: true)
            cluster.text = NSExpression(format: "CAST(events, 'NSString')")
            cluster.textFontNames = NSExpression(forConstantValue: ["Noto Sans Bold"])
            cluster.textFontSize = NSExpression(forConstantValue: 15)
            cluster.textColor = NSExpression(forConstantValue: resolvedUIColor(Palette.canvas, scheme))
            cluster.textAllowsOverlap = NSExpression(forConstantValue: true)
            cluster.textIgnoresPlacement = NSExpression(forConstantValue: true)
            cluster.predicate = NSPredicate(format: "cluster == YES")
            style.addLayer(cluster)

            let pins = MLNSymbolStyleLayer(identifier: pinLayerID, source: events)
            pins.iconImageName = NSExpression(forKeyPath: "icon")
            pins.iconAnchor = NSExpression(forConstantValue: "bottom")
            pins.iconAllowsOverlap = NSExpression(forConstantValue: true)
            pins.iconIgnoresPlacement = NSExpression(forConstantValue: true)
            pins.symbolSortKey = NSExpression(forKeyPath: "sort")
            pins.predicate = NSPredicate(format: "cluster != YES")
            style.addLayer(pins)

            let perPin = MLNSymbolStyleLayer(identifier: pinCountID, source: events)
            perPin.text = NSExpression(format: "CAST(count, 'NSString')")
            perPin.textFontNames = NSExpression(forConstantValue: ["Noto Sans Bold"])
            perPin.textFontSize = NSExpression(forConstantValue: 11)
            perPin.textColor = NSExpression(forConstantValue: resolvedUIColor(Palette.onBrand, scheme))
            perPin.textHaloColor = NSExpression(forConstantValue: resolvedUIColor(Palette.brand, scheme))
            perPin.textHaloWidth = NSExpression(forConstantValue: 9)
            perPin.textTranslation = NSExpression(forConstantValue: NSValue(cgVector: CGVector(dx: 17, dy: -56)))
            perPin.textAllowsOverlap = NSExpression(forConstantValue: true)
            perPin.textIgnoresPlacement = NSExpression(forConstantValue: true)
            perPin.predicate = NSPredicate(format: "cluster != YES AND count > 1 AND icon != %@", selectedPinName)
            style.addLayer(perPin)

            let chosen = MLNSymbolStyleLayer(identifier: pointLayerID, source: point)
            chosen.iconImageName = NSExpression(forConstantValue: chosenIconName)
            chosen.iconAnchor = NSExpression(forConstantValue: "bottom")
            chosen.iconAllowsOverlap = NSExpression(forConstantValue: true)
            style.addLayer(chosen)

            styleReady = true
            featureKey = ""
            placesKey = ""
            chosenKey = ""
            districtKey = ""
            updateFeatures(mapView)
            updatePlaces(mapView)
            updateChosen(mapView)
            updateDistrict(mapView)
            DispatchQueue.main.async { self.parent.loadFailed(false) }
        }

        private func paintByCategory() -> NSExpression {
            NSExpression(
                forMLNMatchingKey: NSExpression(forKeyPath: "cat"),
                in: Dictionary(uniqueKeysWithValues: stackCategories.map {
                    (NSExpression(forConstantValue: $0.key), NSExpression(forConstantValue: UIColor(paint($0))))
                }),
                default: NSExpression(forConstantValue: UIColor(paint(.unknown)))
            )
        }

        private func registerImages(_ style: MLNStyle) {
            // Під тему мапи, а не динамічним кольором: растр його не перечитує, і вночі брався денний.
            let surface = resolvedUIColor(Palette.surface, scheme)
            let brand = resolvedUIColor(Palette.brand, scheme)
            // З невідомою: пін новішої категорії бере нейтральний значок, а не зникає.
            for category in EventCategory.entries {
                style.setImage(stubPinImage(category), forName: iconName(category, selected: false))
            }
            style.setImage(
                pinImage(glyph: PoruchIcons.pin, hue: brand, surface: surface, selected: true),
                forName: chosenIconName
            )
            let ink = resolvedUIColor(Palette.ink, scheme)
            style.setImage(UIGraphicsImageRenderer(size: CGSize(width: districtDot, height: districtDot)).image { context in
                ink.setFill()
                context.cgContext.fillEllipse(in: CGRect(x: 0, y: 0, width: districtDot, height: districtDot))
            }, forName: districtDotName)
        }

        func updateDistrict(_ map: MLNMapView) {
            guard styleReady, let source = map.style?.source(withIdentifier: districtSourceID) as? MLNShapeSource else { return }
            let key = parent.district.map { "\($0.id)" } ?? ""
            guard key != districtKey else { return }
            districtKey = key
            guard let district = parent.district else { return source.shape = nil }
            var lines: [MLNPolylineFeature] = []
            for ring in district.rings {
                // Кільце — пласке `lon, lat, lon, lat…`.
                var coordinates: [CLLocationCoordinate2D] = []
                var i: Int32 = 0
                while i + 1 < ring.size {
                    coordinates.append(CLLocationCoordinate2D(latitude: ring.get(index: i + 1), longitude: ring.get(index: i)))
                    i += 2
                }
                lines.append(MLNPolylineFeature(coordinates: &coordinates, count: UInt(coordinates.count)))
            }
            source.shape = MLNShapeCollectionFeature(shapes: lines)
        }

        /// Окреме джерело: крапка зустрічі в кластери не рахується.
        func updateChosen(_ map: MLNMapView) {
            guard styleReady, let source = map.style?.source(withIdentifier: pointSourceID) as? MLNShapeSource else { return }
            let key = parent.chosenPoint.map { "\($0.latitude),\($0.longitude)" } ?? ""
            guard key != chosenKey else { return }
            chosenKey = key
            guard let point = parent.chosenPoint else { return source.shape = nil }
            let feature = MLNPointFeature()
            feature.coordinate = CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
            source.shape = feature
        }

        func updateFeatures(_ map: MLNMapView) {
            guard styleReady, let source = map.style?.source(withIdentifier: eventSourceID) as? MLNShapeSource else { return }
            // Ключ має бути дешевим: updateUIView кличуть на кожне перемальовування.
            let key = "\(parent.eventsRevision)#\(parent.filterKey)#" + (parent.selectedID ?? "")
            guard key != featureKey else { return }
            featureKey = key
            // Групування спільне з Android.
            let pins = groupedPins(key: key, events: parent.events)
            if let id = parent.selectedID, let chosen = parent.events.first(where: { $0.id == id }) {
                map.style?.setImage(stubPinImage(chosen.category, label: pinLabel(chosen)), forName: selectedPinName)
            }
            let features: [MLNPointFeature] = pins.map { pin in
                let feature = MLNPointFeature()
                feature.coordinate = CLLocationCoordinate2D(latitude: pin.latitude, longitude: pin.longitude)
                let isSelected = pin.contains(eventId: parent.selectedID)
                feature.attributes = [
                    "id": isSelected ? (parent.selectedID ?? pin.representative.id) : pin.representative.id,
                    "ids": pin.eventIds.joined(separator: ","),
                    "icon": isSelected ? selectedPinName : iconName(pin.representative.category, selected: false),
                    "cat": pin.representative.category.key,
                    "count": pin.count,
                    "sort": isSelected ? 1 : 0
                ]
                return feature
            }
            source.shape = MLNShapeCollectionFeature(shapes: features)
            updateBeams(map)
        }

        func updatePlaces(_ map: MLNMapView) {
            guard styleReady, let source = map.style?.source(withIdentifier: ringSourceID) as? MLNShapeSource else { return }
            let open = parent.openPlace?.id
            let key = "\(open ?? "")#" + parent.places.map(\.id).joined(separator: ",")
            guard key != placesKey else { return }
            placesKey = key
            source.shape = MLNShapeCollectionFeature(shapes: parent.places.map { card in
                let feature = MLNPointFeature()
                feature.coordinate = CLLocationCoordinate2D(latitude: card.place.latitude, longitude: card.place.longitude)
                feature.attributes = ["id": card.id, "cat": card.genre.key, "open": card.id == open]
                return feature
            })
        }

        /// Квадрат 16 м навколо мітки: оновлюється разом з мітками, тож «йде зараз» свіже на кожне оновлення мапи.
        /// Стовпи видно лише в нахилі: пласка мапа подій не перебирає, а нахил перераховує їх сам (`syncPitch`).
        private func updateBeams(_ map: MLNMapView) {
            guard map.camera.pitch > 1, let source = beamsSource else { return }
            let now = instant(.now)
            let half = 8.0 / 111_320
            let beams: [MLNPolygonFeature] = parent.events.compactMap { entry in
                guard entry.isUnderway(now: now), let lat = entry.latitude?.doubleValue, let lon = entry.longitude?.doubleValue else { return nil }
                let dLon = half / max(cos(lat * .pi / 180), 0.1)
                var corners = [
                    CLLocationCoordinate2D(latitude: lat - half, longitude: lon - dLon),
                    CLLocationCoordinate2D(latitude: lat - half, longitude: lon + dLon),
                    CLLocationCoordinate2D(latitude: lat + half, longitude: lon + dLon),
                    CLLocationCoordinate2D(latitude: lat + half, longitude: lon - dLon)
                ]
                let feature = MLNPolygonFeature(coordinates: &corners, count: 4)
                feature.attributes = ["cat": entry.category.key]
                return feature
            }
            source.shape = MLNShapeCollectionFeature(shapes: beams)
        }

        private var pinCache: (key: String, pins: [VenuePin])?

        private func groupedPins(key: String, events: [EventIndexEntry]) -> [VenuePin] {
            if let cached = pinCache, cached.key == key { return cached.pins }
            let pins = MapPins.shared.group(events: events)
            pinCache = (key, pins)
            return pins
        }

        /// Спершу точно під пальцем, потім довкола: інакше мітка перехоплювала б дотик до кільця поруч із нею.
        @objc func handleTap(_ gesture: UITapGestureRecognizer) {
            guard let map = gesture.view as? MLNMapView, map.style != nil else { return }
            let point = gesture.location(in: map)
            let around = CGRect(x: point.x, y: point.y, width: 0, height: 0).insetBy(dx: -tapReach, dy: -tapReach)
            if hit(map, point, { map.visibleFeatures(at: point, styleLayerIdentifiers: [$0]) }) { return }
            _ = hit(map, point) { map.visibleFeatures(in: around, styleLayerIdentifiers: [$0]) }
        }

        /// Пін, потім кластер, потім кільце місця.
        private func hit(_ map: MLNMapView, _ point: CGPoint, _ find: (String) -> [any MLNFeature]) -> Bool {
            let ids = find(pinLayerID).flatMap { eventIDs(of: $0) }
            if !ids.isEmpty { parent.selectedStack(ids); return true }
            guard let cluster = find(clusterLayerID).first as? MLNPointFeatureCluster,
                  let source = map.style?.source(withIdentifier: eventSourceID) as? MLNShapeSource else {
                func distance(_ ring: any MLNFeature) -> CGFloat {
                    let at = map.convert(ring.coordinate, toPointTo: map)
                    return hypot(at.x - point.x, at.y - point.y)
                }
                guard let ring = find(ringLayerID).min(by: { distance($0) < distance($1) }),
                      let id = ring.attribute(forKey: "id") as? String else { return false }
                parent.selectedPlace(id)
                return true
            }
            let zoom = source.zoomLevel(forExpanding: cluster)

            if zoom <= map.zoomLevel + 0.1 || zoom > 19 {
                let ids = source.leaves(of: cluster, offset: 0, limit: clusterLeafLimit)
                    .flatMap { eventIDs(of: $0) }
                if !ids.isEmpty { parent.selectedStack(ids); return true }
            }
            map.setCenter(cluster.coordinate, zoomLevel: min(19, zoom > 0 ? zoom : map.zoomLevel + 2), animated: true)
            return true
        }

        private func eventIDs(of feature: MLNFeature) -> [String] {
            if let joined = feature.attribute(forKey: "ids") as? String, !joined.isEmpty {
                return joined.components(separatedBy: ",").filter { !$0.isEmpty }
            }
            return (feature.attribute(forKey: "id") as? String).map { [$0] } ?? []
        }

        func mapViewDidFailLoadingMap(_ mapView: MLNMapView, withError error: Error) {
            styleReady = false
            DispatchQueue.main.async { self.parent.loadFailed(true) }
        }

        func mapViewRegionIsChanging(_ mapView: MLNMapView) {
            parent.scaleChanged?(mapView.metersPerPoint(atLatitude: mapView.centerCoordinate.latitude))
            syncPitch(mapView)
        }

        private func syncPitch(_ map: MLNMapView) {
            let pitched = map.camera.pitch > 1
            var tilted = false
            for layer in tiltLayers where layer.isVisible != pitched {
                layer.isVisible = pitched
                tilted = pitched
            }
            if tilted { updateBeams(map) }
            MainActor.assumeIsolated {
                if let controller = parent.controller, controller.pitched != pitched { controller.pitched = pitched }
            }
        }

        /// Стоси кластерів малюємо, коли мапа вперше їх просить: жанрових поєднань забагато, щоб готувати всі.
        func mapView(_ mapView: MLNMapView, didFailToLoadImage imageName: String) -> UIImage? {
            guard imageName.hasPrefix(clusterStackPrefix) else { return nil }
            let bits = Array(imageName.dropFirst(clusterStackPrefix.count))
            let present = zip(stackCategories, bits).filter { $0.1 == "1" }.map(\.0)
            return clusterStackImage(present, canvasColor: resolvedUIColor(Palette.canvas, scheme), inkColor: resolvedUIColor(Palette.ink, scheme))
        }

        func mapView(_ mapView: MLNMapView, regionDidChangeWith reason: MLNCameraChangeReason, animated: Bool) {
            parent.scaleChanged?(mapView.metersPerPoint(atLatitude: mapView.centerCoordinate.latitude))
            syncPitch(mapView)
            let center = mapView.centerCoordinate
            parent.centerChanged(center.latitude, center.longitude)
            let bounds = mapView.visibleCoordinateBounds
            let region = MapRegion(south: bounds.sw.latitude, west: bounds.sw.longitude, north: bounds.ne.latitude, east: bounds.ne.longitude)
            parent.visibleChanged(region)
            let gestures: MLNCameraChangeReason = [.gesturePan, .gesturePinch, .gestureZoomIn, .gestureZoomOut, .gestureOneFingerZoom]
            guard !reason.intersection(gestures).isEmpty else { return }
            parent.moved(region)
        }
    }
}

/// Як на Android: спершу останнє відоме положення, свіже лише уточнює. Те саме місто вдруге не оголошуємо.
@MainActor final class LocationFinder: NSObject, ObservableObject, @preconcurrency CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private let geocoder = CLGeocoder()
    @Published var city: CityResult?
    @Published var point: CLLocationCoordinate2D?
    /// Метри; зі зменшеною точністю (`NSLocationDefaultAccuracyReduced`) це кілометри.
    private(set) var accuracy: CLLocationAccuracy = 0
    @Published var message: String?
    /// False — лише положення: «Ближче до мене» не перемикає місто.
    private let resolvesCity: Bool
    private var announced: String?
    /// Система кличе `locationManagerDidChangeAuthorization` і при створенні менеджера: без прапорця кожен
    /// екземпляр сам визначав місто.
    private var wanted = false
    init(resolvesCity: Bool = true) {
        self.resolvesCity = resolvesCity
        super.init(); manager.delegate = self; manager.desiredAccuracy = kCLLocationAccuracyKilometer
    }
    var undecided: Bool { !skipped && manager.authorizationStatus == .notDetermined }
    var denied: Bool { [.denied, .restricted].contains(manager.authorizationStatus) }
    /// Місто, відмова чи збій. Його чекають `RootView.openFirstDeck` і крок онбордингу «Де шукаємо?».
    @Published private(set) var settled = false
    private var skipped = false
    /// Місто обрали руками: системне питання ні до чого, а стос і підказки не чекають на відповідь.
    func skip() {
        skipped = true
        settled = true
    }
    func request() {
        announced = nil
        point = nil
        wanted = true
        settled = false
        switch manager.authorizationStatus {
        case .notDetermined: manager.requestWhenInUseAuthorization()
        case .denied, .restricted: message = Copy.location_denied_hint; settled = true
        default: locate()
        }
    }
    private func locate() {
        // Для відстаней — лише недавній: «Ближче до мене» бере перший вимір.
        if let known = manager.location, resolvesCity || -known.timestamp.timeIntervalSinceNow < 120 { resolve(known) }
        manager.requestLocation()
    }
    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        guard wanted else { return }
        switch manager.authorizationStatus {
        case .authorizedWhenInUse, .authorizedAlways: locate()
        case .denied, .restricted:
            settled = true
            if !resolvesCity { message = Copy.location_denied_hint }
        default: break
        }
    }
    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        if let last = locations.last { resolve(last) }
    }
    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        if announced == nil && point == nil { message = Copy.location_failed_hint }
        settled = true
    }

    private func resolve(_ location: CLLocation) {
        accuracy = location.horizontalAccuracy
        point = location.coordinate
        guard resolvesCity else { return }
        geocoder.cancelGeocode()
        // У місті з подіями назва — його, а не громади від геокодера.
        let point = location.coordinate
        if let place = HomeLocation.companion.around(latitude: point.latitude, longitude: point.longitude) {
            guard place.city != announced else { return }
            announced = place.city
            city = CityResult(name: place.city, latitude: place.latitude, longitude: place.longitude)
            settled = true
            return
        }
        geocoder.reverseGeocodeLocation(location, preferredLocale: Locale(identifier: "uk_UA")) { [weak self] places, error in
            Task { @MainActor in
                guard let self else { return }
                // Скасоване наступним виміром — не відповідь.
                if (error as? CLError)?.code == .geocodeCanceled { return }
                defer { self.settled = true }
                let locality = places?.first?.locality.flatMap { $0.isEmpty ? nil : $0 }
                // Геокодер змовчав, а місто вже є: заглушка його не перебиває.
                if locality == nil && self.announced != nil { return }
                let name = locality ?? Copy.nearby
                guard name != self.announced else { return }
                self.announced = name
                self.city = CityResult(name: name, latitude: location.coordinate.latitude, longitude: location.coordinate.longitude)
            }
        }
    }
}
