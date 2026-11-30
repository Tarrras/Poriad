import SwiftUI
import MapLibre
import Shared
import CoreLocation

struct MapRegion { var south: Double; var west: Double; var north: Double; var east: Double }

private let eventSourceID = "poruch-events"
private let pointSourceID = "poruch-point"
private let districtSourceID = "poruch-district"
private let districtCasingID = "poruch-district-casing"
private let districtLineID = "poruch-district-line"
private let districtDotName = "poruch-district-dot"
private let districtDot: CGFloat = 3.5
private let districtDotSpacing: CGFloat = 8
private let districtMargin: CGFloat = 24
private let clusterLayerID = "poruch-cluster"
private let clusterIconName = "poruch-cluster-ticket"
private let pinCountID = "poruch-pin-count"
private let clusterLeafLimit: UInt = 60
/// pt, той самий, що на Android: під ширину квитка-кластера (46 × до 1,3).
private let clusterRadius = 60
private let pinLayerID = "poruch-pin"
private let pointLayerID = "poruch-point-pin"
private let chosenIconName = "poruch-chosen"
@MainActor final class MapController: ObservableObject {
    fileprivate weak var map: MLNMapView?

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

/// Раз на категорію й тему: `UIGraphicsImageRenderer` з тінню не безплатний, а екран перемальовується часто.
@MainActor private var snapshotPins: [String: UIImage] = [:]
@MainActor private func snapshotPin(category: EventCategory, scheme: ColorScheme) -> UIImage {
    let key = "\(category.key)|\(scheme == .dark ? "dark" : "light")"
    if let cached = snapshotPins[key] { return cached }
    let pin = pinImage(glyph: categoryGlyph(category), hue: categoryUIColor(category), surface: resolvedUIColor(Palette.surface, scheme), selected: true)
    snapshotPins[key] = pin
    return pin
}

/// 46×28 pt вміщують «999»; число друкує шар поверх.
private func clusterTicketImage(fill: UIColor, edge: UIColor) -> UIImage {
    let ticket = CGSize(width: 46, height: 28)
    let pad: CGFloat = 5
    let size = CGSize(width: ticket.width + pad * 2, height: ticket.height + pad * 2)
    return UIGraphicsImageRenderer(size: size).image { context in
        let canvas = context.cgContext
        let rect = CGRect(origin: CGPoint(x: pad, y: pad), size: ticket)
        let notch: CGFloat = 4.5
        let shape = Path(roundedRect: rect, cornerRadius: 7, style: .continuous)
            .subtracting(Path(ellipseIn: CGRect(x: rect.minX - notch, y: rect.midY - notch, width: notch * 2, height: notch * 2)))
            .subtracting(Path(ellipseIn: CGRect(x: rect.maxX - notch, y: rect.midY - notch, width: notch * 2, height: notch * 2)))
        canvas.setShadow(offset: CGSize(width: 0, height: 2), blur: 5, color: UIColor.black.withAlphaComponent(0.25).cgColor)
        canvas.addPath(shape.cgPath)
        canvas.setFillColor(fill.cgColor)
        canvas.fillPath()
        canvas.setShadow(offset: .zero, blur: 0, color: nil)
        canvas.addPath(shape.cgPath)
        canvas.setStrokeColor(edge.cgColor)
        canvas.setLineWidth(2)
        canvas.strokePath()
    }
}

private func pinImage(glyph: PoruchGlyph, hue: UIColor, surface: UIColor, selected: Bool) -> UIImage {
    let disc: CGFloat = selected ? 46 : 38
    let pointer: CGFloat = 9
    let pad: CGFloat = 6
    let size = CGSize(width: disc + pad * 2, height: disc + pointer + pad * 2)
    return UIGraphicsImageRenderer(size: size).image { context in
        let canvas = context.cgContext
        let cx = size.width / 2
        let cy = pad + disc / 2
        let radius = disc / 2
        canvas.setShadow(offset: CGSize(width: 0, height: 2), blur: 5, color: UIColor.black.withAlphaComponent(0.25).cgColor)
        canvas.setFillColor((selected ? hue : surface).cgColor)
        let tail = UIBezierPath()
        tail.move(to: CGPoint(x: cx - pointer * 0.6, y: cy + radius - 1))
        tail.addLine(to: CGPoint(x: cx, y: cy + radius + pointer))
        tail.addLine(to: CGPoint(x: cx + pointer * 0.6, y: cy + radius - 1))
        tail.close()
        canvas.addPath(tail.cgPath)
        canvas.fillPath()
        canvas.fillEllipse(in: CGRect(x: cx - radius, y: cy - radius, width: disc, height: disc))
        canvas.setShadow(offset: .zero, blur: 0, color: nil)
        canvas.setStrokeColor((selected ? surface : hue).cgColor)
        canvas.setLineWidth(2.5)
        canvas.strokeEllipse(in: CGRect(x: cx - radius + 1.25, y: cy - radius + 1.25, width: disc - 2.5, height: disc - 2.5))
        let box: CGFloat = selected ? 22 : 18
        let scale = box / PoruchIconMetrics.grid
        canvas.saveGState()
        canvas.translateBy(x: cx - box / 2, y: cy - box / 2)
        let ink = (selected ? surface : hue).cgColor
        if let stroke = glyph.stroke {
            var path = Path()
            stroke(&path, scale)
            canvas.addPath(path.cgPath)
            canvas.setStrokeColor(ink)
            canvas.setLineWidth(PoruchIconMetrics.stroke * scale)
            canvas.setLineCap(.round)
            canvas.setLineJoin(.round)
            canvas.strokePath()
        }
        canvas.setFillColor(ink)
        // Без even-odd внутрішні контури заливаються і гліф стає диском.
        if let punch = glyph.punch {
            var path = Path()
            punch(&path, scale)
            canvas.addPath(path.cgPath)
            canvas.fillPath(using: .evenOdd)
        }
        if let fill = glyph.fill {
            var path = Path()
            fill(&path, scale)
            canvas.addPath(path.cgPath)
            canvas.fillPath()
        }
        canvas.restoreGState()
    }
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
                // Вістря — у центрі. 6 — відступ під тінь у `pinImage`.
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
        map.setVisibleCoordinateBounds(bounds, edgePadding: margin, animated: animated, completionHandler: nil)
    }

    final class Coordinator: NSObject, MLNMapViewDelegate {
        var parent: EventMap
        var centerKey = ""
        var featureKey = ""
        var chosenKey = ""
        var districtKey = ""
        var focusedID: String?
        var focusKey = ""
        var retryToken = 0
        var scheme: ColorScheme = .light
        private var styleReady = false

        init(_ parent: EventMap) { self.parent = parent }

        func mapView(_ mapView: MLNMapView, didFinishLoading style: MLNStyle) {
            install(style, on: mapView)
        }

        func installStyleIfReady(_ map: MLNMapView) {
            guard !styleReady, let style = map.style else { return }
            install(style, on: map)
        }

        /// Новий стиль стирає джерела й шари.
        func styleReplaced() { styleReady = false }

        private func install(_ style: MLNStyle, on mapView: MLNMapView) {
            // Повторний addSource з тим самим id — виняток.
            guard style.source(withIdentifier: eventSourceID) == nil else {
                styleReady = true
                featureKey = ""
                districtKey = ""
                updateFeatures(mapView)
                updateDistrict(mapView)
                return
            }
            registerImages(style)
            // Пін — це місце, тож point_count рахував би місця; кількість подій збирає власна властивість.
            let sumEvents = [
                NSExpression(format: "sum:({$featureAccumulated, events})"),
                NSExpression(forKeyPath: "count")
            ]
            let events = MLNShapeSource(identifier: eventSourceID, shape: nil, options: [
                .clustered: true, .clusterRadius: clusterRadius, .maximumZoomLevelForClustering: 15,
                .clusterProperties: ["events": sumEvents]
            ])
            let point = MLNShapeSource(identifier: pointSourceID, shape: nil, options: nil)
            style.addSource(events)
            style.addSource(point)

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

            let cluster = MLNSymbolStyleLayer(identifier: clusterLayerID, source: events)
            cluster.iconImageName = NSExpression(forConstantValue: clusterIconName)
            cluster.iconScale = NSExpression(
                format: "mgl_interpolate:withCurveType:parameters:stops:(CAST(events, 'NSNumber'), 'linear', nil, %@)",
                [2: 1.0, 60: 1.3]
            )
            cluster.iconAllowsOverlap = NSExpression(forConstantValue: true)
            cluster.iconIgnoresPlacement = NSExpression(forConstantValue: true)
            cluster.text = NSExpression(format: "CAST(events, 'NSString')")
            cluster.textFontNames = NSExpression(forConstantValue: ["Noto Sans Bold"])
            cluster.textFontSize = NSExpression(
                format: "mgl_interpolate:withCurveType:parameters:stops:(CAST(events, 'NSNumber'), 'linear', nil, %@)",
                [2: 13, 60: 16]
            )
            cluster.textColor = NSExpression(forConstantValue: resolvedUIColor(Palette.onBrand, scheme))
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
            perPin.textTranslation = NSExpression(forConstantValue: NSValue(cgVector: CGVector(dx: 12, dy: -22)))
            perPin.textAllowsOverlap = NSExpression(forConstantValue: true)
            perPin.textIgnoresPlacement = NSExpression(forConstantValue: true)
            perPin.predicate = NSPredicate(format: "cluster != YES AND count > 1")
            style.addLayer(perPin)

            let chosen = MLNSymbolStyleLayer(identifier: pointLayerID, source: point)
            chosen.iconImageName = NSExpression(forConstantValue: chosenIconName)
            chosen.iconAnchor = NSExpression(forConstantValue: "bottom")
            chosen.iconAllowsOverlap = NSExpression(forConstantValue: true)
            style.addLayer(chosen)

            styleReady = true
            featureKey = ""
            chosenKey = ""
            districtKey = ""
            updateFeatures(mapView)
            updateChosen(mapView)
            updateDistrict(mapView)
            DispatchQueue.main.async { self.parent.loadFailed(false) }
        }

        private func registerImages(_ style: MLNStyle) {
            // Під тему мапи, а не динамічним кольором: растр його не перечитує, і вночі брався денний.
            let surface = resolvedUIColor(Palette.surface, scheme)
            let brand = resolvedUIColor(Palette.brand, scheme)
            // З невідомою: пін новішої категорії бере нейтральний значок, а не зникає.
            for category in EventCategory.entries {
                let hue = categoryUIColor(category)
                style.setImage(
                    pinImage(glyph: categoryGlyph(category), hue: hue, surface: surface, selected: false),
                    forName: iconName(category, selected: false)
                )
                style.setImage(
                    pinImage(glyph: categoryGlyph(category), hue: hue, surface: surface, selected: true),
                    forName: iconName(category, selected: true)
                )
            }
            style.setImage(
                pinImage(glyph: PoruchIcons.pin, hue: brand, surface: surface, selected: true),
                forName: chosenIconName
            )
            style.setImage(clusterTicketImage(fill: brand, edge: surface), forName: clusterIconName)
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
            let features: [MLNPointFeature] = pins.map { pin in
                let feature = MLNPointFeature()
                feature.coordinate = CLLocationCoordinate2D(latitude: pin.latitude, longitude: pin.longitude)
                let isSelected = pin.contains(eventId: parent.selectedID)
                feature.attributes = [
                    "id": isSelected ? (parent.selectedID ?? pin.representative.id) : pin.representative.id,
                    "ids": pin.eventIds.joined(separator: ","),
                    "icon": iconName(pin.representative.category, selected: isSelected),
                    "count": pin.count,
                    "sort": isSelected ? 1 : 0
                ]
                return feature
            }
            source.shape = MLNShapeCollectionFeature(shapes: features)
        }

        private var pinCache: (key: String, pins: [VenuePin])?

        private func groupedPins(key: String, events: [EventIndexEntry]) -> [VenuePin] {
            if let cached = pinCache, cached.key == key { return cached.pins }
            let pins = MapPins.shared.group(events: events)
            pinCache = (key, pins)
            return pins
        }

        @objc func handleTap(_ gesture: UITapGestureRecognizer) {
            guard let map = gesture.view as? MLNMapView, map.style != nil else { return }
            let location = gesture.location(in: map)
            let target = CGRect(x: location.x - 26, y: location.y - 26, width: 52, height: 52)
            let pins = map.visibleFeatures(in: target, styleLayerIdentifiers: [pinLayerID])
            if !pins.isEmpty {
                let ids = pins.flatMap { eventIDs(of: $0) }
                if !ids.isEmpty { parent.selectedStack(ids); return }
            }
            let clusters = map.visibleFeatures(in: target, styleLayerIdentifiers: [clusterLayerID])
            guard let cluster = clusters.first as? MLNPointFeatureCluster,
                  let source = map.style?.source(withIdentifier: eventSourceID) as? MLNShapeSource else { return }
            let zoom = source.zoomLevel(forExpanding: cluster)

            if zoom <= map.zoomLevel + 0.1 || zoom > 19 {
                let ids = source.leaves(of: cluster, offset: 0, limit: clusterLeafLimit)
                    .flatMap { eventIDs(of: $0) }
                if !ids.isEmpty { parent.selectedStack(ids); return }
            }
            map.setCenter(cluster.coordinate, zoomLevel: min(19, zoom > 0 ? zoom : map.zoomLevel + 2), animated: true)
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
        }

        func mapView(_ mapView: MLNMapView, regionDidChangeWith reason: MLNCameraChangeReason, animated: Bool) {
            parent.scaleChanged?(mapView.metersPerPoint(atLatitude: mapView.centerCoordinate.latitude))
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
    var undecided: Bool { manager.authorizationStatus == .notDetermined }
    /// Місто, відмова чи збій. Його чекає `RootView.openFirstDeck`.
    private(set) var settled = false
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
