import ARKit
import Combine
import CoreImage.CIFilterBuiltins
import CoreMotion
import RealityKit
import SwiftUI

/// Те, що треба знати наступному телефону, крім мапи простору: кладка й підлога відносно точки прив'язки.
private struct WallNote: Codable {
    let grid: WallGrid
    let floor: Float
    private static let prefix = "poriad-wall:"

    var anchorName: String? { (try? JSONEncoder().encode(self)).map { Self.prefix + $0.base64EncodedString() } }

    init(grid: WallGrid, floor: Float) { self.grid = grid; self.floor = floor }
    init?(anchorName: String?) {
        guard let anchorName, anchorName.hasPrefix(Self.prefix), let data = Data(base64Encoded: String(anchorName.dropFirst(Self.prefix.count))),
              let note = try? JSONDecoder().decode(Self.self, from: data) else { return nil }
        self = note
    }
}

/// Камера, стіна й кладка на ній. Екран каже, що показати; де саме стоїть стіна, знає лише ARKit.
@available(iOS 18.0, *)
@MainActor @Observable final class WallStage: NSObject {
    enum Phase: Equatable { case starting, looking, returning, ready, lost, denied }

    private(set) var phase: Phase = .starting
    private(set) var bricksFound = false
    /// Мапи простору вистачить, щоб інший телефон упізнав місце.
    private(set) var mapped = false
    private(set) var doorOpen = false
    /// Цеглини вже долетіли: лише тепер картка може стати поверх.
    private(set) var doorWide = false
    /// Один на впізнану стіну: повтор після збою не лишить другого напису.
    private(set) var scanID = UUID()

    /// Фото приміщення за стіною. Без нього прохід не відчиняється: за стіною має бути справжнє місце.
    @ObservationIgnored var interior: CGImage?
    /// Де стоїмо: від цього залежить, звідки світить сонце. Міста досить.
    @ObservationIgnored var spot = (latitude: 50.45, longitude: 30.52)

    @ObservationIgnored let view: ARView
    @ObservationIgnored private var masonry: WallMasonry?
    @ObservationIgnored private var root: AnchorEntity?
    @ObservationIgnored private var updates: (any Cancellable)?
    @ObservationIgnored private var steadySince: TimeInterval?
    @ObservationIgnored private var steadyPlane: UUID?
    /// Матеріал цегли: знімок стіни × колір вершини × поправка на живий кадр.
    @ObservationIgnored private var stone: ShaderGraphMaterial?
    @ObservationIgnored private var bricks: ModelEntity?
    @ObservationIgnored private let motion = CMMotionManager()
    /// Яскравість стіни в мить знімка й коли востаннє звіряли її з живим кадром.
    @ObservationIgnored private var baseline: [SIMD3<Float>?] = []
    @ObservationIgnored private var gain = SIMD3<Float>.one
    @ObservationIgnored private var compared: TimeInterval = 0
    @ObservationIgnored private var launches = 0
    @ObservationIgnored private var text = ""
    @ObservationIgnored private var wantsDoor = false
    @ObservationIgnored private var closing = false
    @ObservationIgnored private let context = CIContext()
    @ObservationIgnored private let tap = UIImpactFeedbackGenerator(style: .light)
    @ObservationIgnored private let thud = UIImpactFeedbackGenerator(style: .heavy)

    /// Стільки секунд телефон має дивитися на ту саму стіну.
    private static let steady: TimeInterval = 0.7
    private static let anchorSpan: Float = 1.7

    static var supported: Bool {
        #if targetEnvironment(simulator)
        true
        #else
        ARWorldTrackingConfiguration.isSupported
        #endif
    }

    override init() {
        #if targetEnvironment(simulator)
        view = ARView(frame: .zero, cameraMode: .nonAR, automaticallyConfigureSession: false)
        #else
        view = ARView(frame: .zero, cameraMode: .ar, automaticallyConfigureSession: false)
        #endif
        super.init()
        view.renderOptions.insert(.disableMotionBlur)
        updates = view.scene.subscribe(to: SceneEvents.Update.self) { [weak self] event in
            MainActor.assumeIsolated { self?.tick(Float(event.deltaTime)) }
        }
    }

    // MARK: - Сеанс

    /// `map` — мапа простору чужого напису: стіну вже обрано, її треба лише впізнати.
    func start(map: Data? = nil) {
        clear()
        launches += 1
        let launch = launches
        Task {
            if stone == nil { stone = try? await ShaderGraphMaterial(named: "/Root/Stone", from: Data(Self.graph.utf8)) }
            // Поки матеріал збирався, екран могли закрити або вибрати іншу стіну: камеру вже не вмикаємо.
            guard launch == launches else { return }
            guard stone != nil else { phase = .lost; return }
            run(map)
        }
    }

    private func run(_ map: Data?) {
        #if targetEnvironment(simulator)
        startStill()
        #else
        let configuration = ARWorldTrackingConfiguration()
        configuration.planeDetection = [.vertical, .horizontal]
        configuration.environmentTexturing = .none
        if let sharp = ARWorldTrackingConfiguration.recommendedVideoFormatForHighResolutionFrameCapturing { configuration.videoFormat = sharp }
        // Перехожі мають затуляти напис, а не йти під ним.
        if ARWorldTrackingConfiguration.supportsFrameSemantics(.personSegmentationWithDepth) {
            configuration.frameSemantics.insert(.personSegmentationWithDepth)
        }
        if let map {
            guard let world = Self.unpack(map) else { phase = .lost; return }
            configuration.initialWorldMap = world
            phase = .returning
        } else {
            phase = .looking
        }
        motion.startDeviceMotionUpdates(using: .xMagneticNorthZVertical)
        view.session.delegate = self
        view.session.run(configuration, options: [.resetTracking, .removeExistingAnchors])
        #endif
    }

    func pause() {
        launches += 1
        view.session.pause()
        motion.stopDeviceMotionUpdates()
    }

    private func clear() {
        if let root { view.scene.removeAnchor(root) }
        root = nil
        masonry = nil
        bricks = nil
        baseline = []
        gain = .one
        steadySince = nil
        mapped = false
        doorOpen = false
        doorWide = false
        closing = false
        wantsDoor = false
    }

    // MARK: - Що показати

    func spell(_ text: String) {
        self.text = text
        masonry?.spell(text)
    }

    func openDoor() {
        guard !doorOpen, let masonry, let root else { wantsDoor = true; return }
        doorOpen = true
        wantsDoor = false
        Task { await open(masonry, root) }
    }

    /// Дотик до відчиненої стіни вертає цеглини на місце: знову просто стіна.
    func toggleDoor() {
        guard doorOpen else { return openDoor() }
        guard doorWide, let masonry else { return }
        closing = true
        thud.impactOccurred()
        masonry.closeDoor()
    }

    private func open(_ masonry: WallMasonry, _ root: AnchorEntity) async {
        do {
            guard let interior else { throw CocoaError(.featureUnsupported) }
            let night = masonry.light.night
            masonry.glow = WallRoom.tone(interior)
            // Удень кімната темніша за вулицю, увечері — світліша. Фото знято під саму кімнату, тож різницю вертаємо самі.
            let room = try WallRoom.make(photo: interior, floor: masonry.floor, bright: 0.72 + 0.28 * night)
            room.name = "room"
            root.addChild(room)
            let light = try await Self.spill(floor: masonry.floor, color: masonry.glow * (0.02 + 0.30 * night))
            root.addChild(light)
            #if targetEnvironment(simulator)
            Self.sort(room, 2)
            Self.sort(light, 3)
            #endif
        } catch { doorOpen = false; return }
        thud.impactOccurred()
        masonry.openDoor()
    }

    private func tick(_ delta: Float) {
        guard let masonry else { return }
        masonry.advance(delta)
        if masonry.knocks > 0 { tap.impactOccurred(intensity: min(1, 0.3 + CGFloat(masonry.knocks) * 0.05)) }
        let wide = doorOpen && !closing && masonry.door > 2.3
        if doorWide != wide { doorWide = wide }
        if closing, masonry.doorShut {
            for name in ["room", "spill"] { root?.findEntity(named: name)?.removeFromParent() }
            closing = false
            doorOpen = false
        }
        root?.findEntity(named: "spill")?.components.set(OpacityComponent(opacity: min(1, max(0, (masonry.door - 0.3) / 1.4))))
    }

    /// Тепле світло з проходу на справжній підлозі: ARKit її не підсвітить, тож кладемо світлу пляму.
    private static func spill(floor: Float, color: SIMD3<Float>) async throws -> Entity {
        let size = 128
        let image = UIGraphicsImageRenderer(size: CGSize(width: size, height: size), format: .init(for: .init(displayScale: 1))).image { context in
            let stops = [UIColor.white.cgColor, UIColor.black.cgColor] as CFArray
            guard let gradient = CGGradient(colorsSpace: CGColorSpace(name: CGColorSpace.sRGB), colors: stops, locations: [0, 1]) else { return }
            let middle = CGPoint(x: size / 2, y: size / 2)
            context.cgContext.drawRadialGradient(gradient, startCenter: middle, startRadius: 0, endCenter: middle, endRadius: CGFloat(size) / 2, options: [])
        }
        guard let pixels = image.cgImage else { throw CocoaError(.featureUnsupported) }
        var program = UnlitMaterial.Program.Descriptor()
        program.applyPostProcessToneMap = false
        program.blendMode = .add
        var material = UnlitMaterial(program: await .init(descriptor: program))
        material.color = .init(tint: UIColor(red: CGFloat(color.x), green: CGFloat(color.y), blue: CGFloat(color.z), alpha: 1), texture: .init(try await TextureResource(image: pixels, options: .init(semantic: .color))))
        let light = ModelEntity(mesh: .generatePlane(width: 3.2, depth: 3.6), materials: [material])
        light.position = [0, floor + 0.004, 0.75]
        light.name = "spill"
        light.components.set(OpacityComponent(opacity: 0))
        return light
    }

    // MARK: - Прив'язка

    private func settle(transform: simd_float4x4, floor: Float, grid: WallGrid, light: WallLight, wall: CGImage, photo: (low: SIMD2<Float>, high: SIMD2<Float>)) {
        do {
            let masonry = try WallMasonry(grid: grid, floor: floor)
            masonry.light = light
            let model = ModelEntity(mesh: try MeshResource(from: masonry.mesh), materials: [OcclusionMaterial(), OcclusionMaterial()])
            let root = AnchorEntity(world: transform)
            root.addChild(model)
            root.addChild(masonry.shadow.entity)
            self.masonry = masonry
            self.bricks = model
            try dress(wall, photo)
            // Довкола кладки: без цих щитів кімнату було б видно повз її край.
            for (x, y) in [(-6, 0), (6, 0), (0, 6), (0, -6)] as [(Float, Float)] {
                let shield = ModelEntity(mesh: .generatePlane(width: 8.1, height: 9), materials: [OcclusionMaterial()])
                shield.position = [x, y == 0 ? 0 : (y > 0 ? 1.45 + 4.5 : floor - 4.5), -0.001]
                root.addChild(shield)
            }
            // Те, що нижче справжньої підлоги, вона й має закривати.
            let ground = ModelEntity(mesh: .generatePlane(width: 12, depth: 8), materials: [OcclusionMaterial()])
            ground.position = [0, floor, 4]
            root.addChild(ground)
            #if targetEnvironment(simulator)
            Self.sort(root, 1)
            Self.sort(ground, 0)
            #endif
            view.scene.addAnchor(root)
            self.root = root
        } catch {
            phase = .lost
            return
        }
        bricksFound = grid.found
        scanID = UUID()
        phase = .ready
        thud.impactOccurred()
        masonry?.greet()
        if !text.isEmpty { masonry?.spell(text) }
        if wantsDoor { openDoor() }
    }

    /// Вдягає цеглини в знімок стіни.
    private func dress(_ wall: CGImage, _ photo: (low: SIMD2<Float>, high: SIMD2<Float>)) throws {
        guard stone != nil, let masonry else { return }
        try stone?.setParameter(name: "photo", value: .textureResource(TextureResource(image: wall, options: .init(semantic: .color))))
        masonry.photo = photo
        masonry.lit = Self.spread(wall)
        paint()
    }

    private func paint() {
        try? stone?.setParameter(name: "gain", value: .simd3Float(gain))
        if let stone { bricks?.model?.materials = [stone, OcclusionMaterial()] }
    }

    /// Граф замість `CustomMaterial`: йому потрібен зібраний metallib, а отже й Metal Toolchain на кожній машині збірки.
    private static let graph = """
    #usda 1.0
    (
        defaultPrim = "Root"
        metersPerUnit = 1
        upAxis = "Y"
    )
    def Xform "Root"
    {
        def Material "Stone"
        {
            asset inputs:photo (
                colorSpace = "srgb_texture"
            )
            float3 inputs:gain = (1, 1, 1)
            token outputs:mtlx:surface.connect = </Root/Stone/Surface.outputs:out>
            def Shader "Surface"
            {
                uniform token info:id = "ND_realitykit_unlit_surfaceshader"
                bool inputs:applyPostProcessToneMap = 0
                color3f inputs:color.connect = </Root/Stone/Lit.outputs:out>
                token outputs:out
            }
            def Shader "Lit"
            {
                uniform token info:id = "ND_multiply_color3"
                color3f inputs:in1.connect = </Root/Stone/Picture.outputs:out>
                color3f inputs:in2.connect = </Root/Stone/Light.outputs:out>
                color3f outputs:out
            }
            def Shader "Light"
            {
                uniform token info:id = "ND_multiply_color3"
                color3f inputs:in1.connect = </Root/Stone/Shade.outputs:out>
                color3f inputs:in2.connect = </Root/Stone/Gain.outputs:out>
                color3f outputs:out
            }
            def Shader "Gain"
            {
                uniform token info:id = "ND_convert_vector3_color3"
                float3 inputs:in.connect = </Root/Stone.inputs:gain>
                color3f outputs:out
            }
            def Shader "Shade"
            {
                uniform token info:id = "ND_geomcolor_color3"
                color3f outputs:out
            }
            def Shader "Picture"
            {
                uniform token info:id = "ND_image_color3"
                asset inputs:file.connect = </Root/Stone.inputs:photo>
                float2 inputs:texcoord.connect = </Root/Stone/Place.outputs:out>
                color3f outputs:out
            }
            def Shader "Place"
            {
                uniform token info:id = "ND_texcoord_vector2"
                float2 outputs:out
            }
        }
    }
    """

    /// Стіна, зменшена до 9 × 9 точок: лишається тільки світло, без цеглин.
    private static func spread(_ image: CGImage) -> [SIMD3<Float>] {
        var bytes = [UInt8](repeating: 0, count: 81 * 4)
        bytes.withUnsafeMutableBytes { raw in
            guard let space = CGColorSpace(name: CGColorSpace.sRGB), let small = CIImage(cgImage: image).averaged(9, 9),
                  let output = CIContext().createCGImage(small, from: small.extent),
                  let context = CGContext(data: raw.baseAddress, width: 9, height: 9, bitsPerComponent: 8, bytesPerRow: 36, space: space, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return }
            context.draw(output, in: CGRect(x: 0, y: 0, width: 9, height: 9))
        }
        return (0..<81).map { k in
            let at = (8 - k / 9) * 36 + k % 9 * 4
            return SIMD3(powf(Float(bytes[at]) / 255, 2.2), powf(Float(bytes[at + 1]) / 255, 2.2), powf(Float(bytes[at + 2]) / 255, 2.2))
        }
    }

    /// Сіра зменшена копія для пошуку швів: 400 точок на метр вистачає, щоб побачити шов у сантиметр.
    fileprivate static func scan(_ image: CGImage, low: SIMD2<Float>, high: SIMD2<Float>) -> WallScan? {
        let scale: Float = 400, width = Int((high.x - low.x) * scale), height = Int((high.y - low.y) * scale)
        guard width > 200, height > 200 else { return nil }
        var bytes = [UInt8](repeating: 0, count: width * height)
        let drawn = bytes.withUnsafeMutableBytes { raw -> Bool in
            guard let context = CGContext(data: raw.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width, space: CGColorSpaceCreateDeviceGray(), bitmapInfo: 0) else { return false }
            context.interpolationQuality = .medium
            context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        return drawn ? WallScan(width: width, height: height, scale: scale, pixels: bytes.map { Float($0) / 255 }, origin: low) : nil
    }
}

private extension CIImage {
    /// Спершу розмиваємо на розмір клітинки: пряме зменшення взяло б випадкові точки — то шов, то цеглину.
    func averaged(_ columns: CGFloat, _ rows: CGFloat) -> CIImage? {
        let soft = clampedToExtent().applyingGaussianBlur(sigma: max(extent.width / columns, extent.height / rows) / 2).cropped(to: extent)
        return soft.transformed(by: .init(scaleX: columns / extent.width, y: rows / extent.height))
    }
}

// MARK: - ARKit

@available(iOS 18.0, *)
extension WallStage: ARSessionDelegate {
    nonisolated func session(_ session: ARSession, didUpdate frame: ARFrame) {
        // Делегатна черга не задана — ARKit кличе з головної. Кадр не тримаємо: інакше ARKit перестає їх давати.
        MainActor.assumeIsolated { look(frame) }
    }

    nonisolated func session(_ session: ARSession, didFailWithError error: any Error) {
        let denied = (error as? ARError)?.code == .cameraUnauthorized
        MainActor.assumeIsolated { phase = denied ? .denied : .lost }
    }

    private func look(_ frame: ARFrame) {
        let good = frame.worldMappingStatus == .mapped || frame.worldMappingStatus == .extending
        if mapped != good { mapped = good }
        guard case .normal = frame.camera.trackingState else { steadySince = nil; return }
        switch phase {
        case .returning:
            // Прив'язка з мапи з'являється, лише коли телефон упізнав місце.
            guard let anchor = frame.anchors.first(where: { WallNote(anchorName: $0.name) != nil }), let note = WallNote(anchorName: anchor.name),
                  let picture = picture(frame, wall: anchor.transform) else { return }
            settle(transform: anchor.transform, floor: note.floor, grid: note.grid, light: light(frame, wall: anchor.transform), wall: picture.image, photo: (picture.low, picture.high))
            sharpen(frame, wall: anchor.transform)
        case .looking:
            find(frame)
        case .ready:
            match(frame)
        default: break
        }
    }

    private func find(_ frame: ARFrame) {
        let middle = CGPoint(x: view.bounds.midX, y: view.bounds.midY)
        guard let hit = view.raycast(from: middle, allowing: .existingPlaneInfinite, alignment: .vertical).first, let plane = hit.anchor as? ARPlaneAnchor else {
            steadySince = nil
            return
        }
        if steadyPlane != plane.identifier || steadySince == nil { steadyPlane = plane.identifier; steadySince = frame.timestamp }
        guard frame.timestamp - (steadySince ?? frame.timestamp) > Self.steady else { return }

        let eye = SIMD3<Float>(frame.camera.transform.columns.3.x, frame.camera.transform.columns.3.y, frame.camera.transform.columns.3.z)
        let spot = SIMD3<Float>(hit.worldTransform.columns.3.x, hit.worldTransform.columns.3.y, hit.worldTransform.columns.3.z)
        var normal = SIMD3<Float>(hit.worldTransform.columns.1.x, 0, hit.worldTransform.columns.1.z)
        guard simd_length(normal) > 0.5 else { return }
        normal = simd_normalize(normal)
        if simd_dot(eye - spot, normal) < 0 { normal = -normal }
        let up = SIMD3<Float>(0, 1, 0), right = simd_cross(up, normal)
        let transform = simd_float4x4(SIMD4(right, 0), SIMD4(up, 0), SIMD4(normal, 0), SIMD4(spot, 1))
        guard let picture = picture(frame, wall: transform), let scan = Self.scan(picture.image, low: picture.low, high: picture.high) else { return }
        // Підлогу ще не видно — телефон тримають приблизно на цій висоті.
        let ground = frame.anchors.compactMap { $0 as? ARPlaneAnchor }.filter { $0.alignment == .horizontal && $0.transform.columns.3.y < eye.y - 0.8 }
            .max { $0.planeExtent.width * $0.planeExtent.height < $1.planeExtent.width * $1.planeExtent.height }
        let floor = max(-1.9, min(-0.9, (ground?.transform.columns.3.y ?? eye.y - 1.45) - spot.y))
        let note = WallNote(grid: WallReader.grid(scan), floor: floor)
        guard let name = note.anchorName else { return }
        view.session.add(anchor: ARAnchor(name: name, transform: transform))
        settle(transform: transform, floor: floor, grid: note.grid, light: light(frame, wall: transform), wall: picture.image, photo: (picture.low, picture.high))
        sharpen(frame, wall: transform)
    }

    // MARK: - Щоб цеглини не відрізнялись від стіни

    /// Відеокадр розмитий зблизька, тож услід беремо повний знімок камери. Не вийшло — лишається відеокадр.
    private func sharpen(_ frame: ARFrame, wall: simd_float4x4) {
        baseline = samples(frame, wall: wall)
        let scan = scanID
        view.session.captureHighResolutionFrame { [weak self] still, _ in
            Task { @MainActor in
                guard let self, let still, self.scanID == scan, self.phase == .ready, case .normal = still.camera.trackingState,
                      let picture = self.picture(still, wall: wall) else { return }
                self.baseline = self.samples(still, wall: wall)
                self.gain = .one
                try? self.dress(picture.image, (picture.low, picture.high))
            }
        }
    }

    /// Камера весь час міняє експозицію й баланс білого, а знімок на цеглинах сталий. Порівнюємо ті самі точки стіни тоді й
    /// зараз; медіана не зважає на перехожих і на те, що вийшло з кадру.
    private func match(_ frame: ARFrame) {
        guard frame.timestamp - compared > 0.12, let root, !baseline.isEmpty else { return }
        compared = frame.timestamp
        let now = samples(frame, wall: root.transformMatrix(relativeTo: nil))
        let ratios = zip(now, baseline).compactMap { now, then -> SIMD3<Float>? in
            guard let now, let then, then.min() > 0.004 else { return nil }
            return now / then
        }
        guard ratios.count >= 24 else { return }
        func middle(_ channel: Int) -> Float { ratios.map { $0[channel] }.sorted()[ratios.count / 2] }
        let aim = simd_clamp(SIMD3(middle(0), middle(1), middle(2)), .init(repeating: 0.2), .init(repeating: 5))
        guard simd_length(aim - gain) > 0.01 else { return }
        gain += (aim - gain) * 0.35
        paint()
    }

    /// Лінійний колір стіни у вузлах сітки 12 × 12; `nil` — вузла в кадрі нема.
    private func samples(_ frame: ARFrame, wall: simd_float4x4) -> [SIMD3<Float>?] {
        let image = frame.capturedImage, lens = frame.camera.intrinsics, toCamera = frame.camera.transform.inverse * wall
        guard CVPixelBufferGetPlaneCount(image) == 2, CVPixelBufferLockBaseAddress(image, .readOnly) == kCVReturnSuccess else { return [] }
        defer { CVPixelBufferUnlockBaseAddress(image, .readOnly) }
        guard let light = CVPixelBufferGetBaseAddressOfPlane(image, 0)?.assumingMemoryBound(to: UInt8.self),
              let color = CVPixelBufferGetBaseAddressOfPlane(image, 1)?.assumingMemoryBound(to: UInt8.self) else { return [] }
        let width = CVPixelBufferGetWidth(image), height = CVPixelBufferGetHeight(image)
        let line = CVPixelBufferGetBytesPerRowOfPlane(image, 0), half = CVPixelBufferGetBytesPerRowOfPlane(image, 1)
        return (0..<144).map { k in
            let p = toCamera * SIMD4<Float>((Float(k % 12) / 11 - 0.5) * 2.4, (Float(k / 12) / 11 - 0.5) * 2.0, 0, 1)
            guard p.z < -0.2 else { return nil }
            let x = Int(lens[0][0] * p.x / -p.z + lens[2][0]), y = Int(-lens[1][1] * p.y / -p.z + lens[2][1])
            guard x > 2, y > 2, x < width - 3, y < height - 3 else { return nil }
            var sum: Float = 0
            for dy in -2...2 { for dx in -2...2 { sum += Float(light[(y + dy) * line + x + dx]) } }
            let l = sum / 25 / 255, at = y / 2 * half + x / 2 * 2, cb = Float(color[at]) / 255 - 0.5, cr = Float(color[at + 1]) / 255 - 0.5
            let rgb = simd_clamp(SIMD3(l + 1.5748 * cr, l - 0.1873 * cb - 0.4681 * cr, l + 1.8556 * cb), .zero, .one)
            return SIMD3(powf(rgb.x, 2.2), powf(rgb.y, 2.2), powf(rgb.z, 2.2))
        }
    }

    /// Звідки світить сонце на цю стіну: компас дає північ, годинник і місце — сонце, експозиція — чи воно не за хмарою.
    private func light(_ frame: ARFrame, wall: simd_float4x4) -> WallLight {
        let exif = frame.exifData
        let iso = (exif["ISOSpeedRatings"] as? [NSNumber])?.first?.floatValue, lens = (exif["FNumber"] as? NSNumber)?.floatValue
        let time = Float(frame.camera.exposureDuration)
        // Без даних про експозицію — хмарний день.
        guard let iso, let lens, iso > 0, time > 0 else { return .cloudy }
        let exposure = log2f(lens * lens / time) - log2f(iso / 100)
        guard let turn = motion.deviceMotion?.attitude.rotationMatrix else { return WallLight(sun: .zero, exposure: exposure) }
        // Вісь погляду телефона в осях «північ, захід, верх» проти тієї самої осі в ARKit. Магнітне схилення в Україні — близько 8°.
        let north = atan2(turn.m32, -turn.m31) + 8 * .pi / 180, look = -frame.camera.transform.columns.2
        let sun = WallLight.sun(.now, latitude: spot.latitude, longitude: spot.longitude)
        let azimuth = Float(sun.azimuth - north) + atan2f(look.x, -look.z), height = Float(sun.height)
        let world = SIMD4<Float>(sinf(azimuth) * cosf(height), sinf(height), -cosf(azimuth) * cosf(height), 0)
        let there = wall.transpose * world
        return WallLight(sun: [there.x, there.y, there.z], exposure: exposure)
    }

    /// Стіна з кадру камери, розвернута в її площину. Береться найбільший прямокутник, який камера бачить цілим.
    private func picture(_ frame: ARFrame, wall: simd_float4x4) -> (image: CGImage, low: SIMD2<Float>, high: SIMD2<Float>)? {
        let size = frame.camera.imageResolution, toWall = wall.inverse, camera = frame.camera.transform, lens = frame.camera.intrinsics
        func onWall(_ x: CGFloat, _ y: CGFloat) -> SIMD2<Float>? {
            // Вісь y кадру дивиться вниз, а камери — вгору.
            let ray = SIMD4<Float>((Float(x) - lens[2][0]) / lens[0][0], -(Float(y) - lens[2][1]) / lens[1][1], -1, 0)
            let from = toWall * camera.columns.3, along = toWall * camera * ray
            guard abs(along.z) > 1e-4 else { return nil }
            let t = -from.z / along.z
            return t > 0 ? SIMD2(from.x + along.x * t, from.y + along.y * t) : nil
        }
        // Телефон тримають вертикально, а кадр лежить: кути стіни беремо за положенням, а не за порядком у кадрі.
        let corners = [(0, 0), (size.width, 0), (size.width, size.height), (0, size.height)].compactMap { onWall($0.0, $0.1) }
        guard corners.count == 4 else { return nil }
        let xs = corners.map(\.x).sorted(), ys = corners.map(\.y).sorted()
        let low = SIMD2(max(xs[1], -Self.anchorSpan), max(ys[1], -Self.anchorSpan)) + 0.02
        let high = SIMD2(min(xs[2], Self.anchorSpan), min(ys[2], Self.anchorSpan)) - 0.02
        guard high.x - low.x > 0.6, high.y - low.y > 0.6 else { return nil }
        func pixel(_ p: SIMD2<Float>) -> CGPoint {
            let world = wall * SIMD4<Float>(p.x, p.y, 0, 1), local = camera.inverse * world
            return CGPoint(
                x: CGFloat(lens[0][0] * local.x / -local.z + lens[2][0]),
                y: size.height - CGFloat(-lens[1][1] * local.y / -local.z + lens[2][1])
            )
        }
        let filter = CIFilter.perspectiveCorrection()
        filter.inputImage = CIImage(cvPixelBuffer: frame.capturedImage)
        filter.topLeft = pixel([low.x, high.y])
        filter.topRight = pixel(high)
        filter.bottomRight = pixel([high.x, low.y])
        filter.bottomLeft = pixel(low)
        guard let output = filter.outputImage, let image = context.createCGImage(output, from: output.extent) else { return nil }
        return (image, low, high)
    }

    // MARK: - Зберегти місце

    /// Мапа простору й фото-підказка без напису: читати його мають на місці. Мапа несе лише точки й прив'язку, без кадрів.
    func capture() async -> (map: Data, photo: Data)? {
        #if targetEnvironment(simulator)
        guard let image = await withCheckedContinuation({ done in view.snapshot(saveToHDR: false) { done.resume(returning: $0) } }),
              let photo = image.jpegData(compressionQuality: 0.4) else { return nil }
        return (Data("simulator".utf8), photo)
        #else
        guard let frame = view.session.currentFrame, let photo = photo(frame), let world = try? await view.session.currentWorldMap(),
              let raw = try? NSKeyedArchiver.archivedData(withRootObject: world, requiringSecureCoding: true),
              let packed = try? (raw as NSData).compressed(using: .lzfse) else { return nil }
        return (packed as Data, photo)
        #endif
    }

    /// Перехожих розмиваємо: підказка про стіну, а не про людей перед нею.
    private func photo(_ frame: ARFrame) -> Data? {
        let picture = CIImage(cvPixelBuffer: frame.capturedImage)
        var clean = picture
        if let people = frame.segmentationBuffer {
            let mask = CIImage(cvPixelBuffer: people)
            let blend = CIFilter.blendWithMask()
            blend.inputImage = picture.clampedToExtent().applyingGaussianBlur(sigma: 45).cropped(to: picture.extent)
            blend.backgroundImage = picture
            blend.maskImage = mask.transformed(by: .init(scaleX: picture.extent.width / mask.extent.width, y: picture.extent.height / mask.extent.height))
            clean = blend.outputImage ?? picture
        }
        let upright = clean.oriented(.right), scale = 1100 / upright.extent.height
        let small = upright.transformed(by: .init(scaleX: scale, y: scale))
        return context.jpegRepresentation(of: small, colorSpace: CGColorSpace(name: CGColorSpace.sRGB)!, options: [kCGImageDestinationLossyCompressionQuality as CIImageRepresentationOption: 0.7])
    }

    private static func unpack(_ data: Data) -> ARWorldMap? {
        guard let raw = try? (data as NSData).decompressed(using: .lzfse) as Data else { return nil }
        return try? NSKeyedUnarchiver.unarchivedObject(ofClass: ARWorldMap.self, from: raw)
    }
}

#if targetEnvironment(simulator)
/// У симуляторі камери нема: стоїть справжня за розміром стіна з картинки, решта шляху та сама, що на телефоні.
@available(iOS 18.0, *)
extension WallStage {
    private static let still = ModelSortGroup(depthPass: nil)

    fileprivate static func sort(_ entity: Entity, _ order: Int32) {
        if entity.components.has(ModelComponent.self) { entity.components.set(ModelSortGroupComponent(group: still, order: order)) }
        for child in entity.children { sort(child, order) }
    }

    private func startStill() {
        guard let path = ProcessInfo.processInfo.environment["WALL_IMAGE"], let image = UIImage(contentsOfFile: path)?.cgImage else { phase = .lost; return }
        let width: Float = 3.4, height = width * Float(image.height) / Float(image.width), floor: Float = -1.45
        let low = SIMD2<Float>(-width / 2, floor), high = SIMD2<Float>(width / 2, floor + height)
        let world = AnchorEntity(world: .zero)
        view.environment.background = .color(.black)
        do {
            var material = UnlitMaterial(applyPostProcessToneMap: false)
            material.color = .init(tint: .white, texture: .init(try TextureResource(image: image, options: .init(semantic: .color))))
            // Справжню стіну камера малює тлом: першою і без глибини. Тому й порядок малювання тут задано руками.
            material.writesDepth = false
            let wall = ModelEntity(mesh: .generatePlane(width: width, height: height), materials: [material])
            wall.position = [0, (low.y + high.y) / 2, -0.0002]
            wall.components.set(ModelSortGroupComponent(group: Self.still, order: 0))
            world.addChild(wall)
            var ground = UnlitMaterial(color: UIColor(white: 0.20, alpha: 1))
            ground.writesDepth = false
            let street = ModelEntity(mesh: .generatePlane(width: 12, depth: 8), materials: [ground])
            street.position = [0, floor, 4]
            street.components.set(ModelSortGroupComponent(group: Self.still, order: 0))
            world.addChild(street)
        } catch { phase = .lost; return }
        let camera = PerspectiveCamera()
        camera.camera.fieldOfViewInDegrees = 60
        let eye = SIMD3<Float>(0.35, 0.05, 3.5)
        camera.look(at: [0, -0.25, 0], from: eye, relativeTo: nil)
        world.addChild(camera)
        view.scene.addAnchor(world)
        guard let scan = Self.scan(image, low: low, high: high) else { phase = .lost; return }
        mapped = true
        // Світло на картинці знає лише той, хто її дав: «x,y,z,EV».
        let given = (ProcessInfo.processInfo.environment["WALL_LIGHT"] ?? "").split(separator: ",").compactMap { Float($0) }
        let light = given.count == 4 ? WallLight(sun: simd_normalize([given[0], given[1], given[2]]), exposure: given[3]) : .cloudy
        settle(transform: matrix_identity_float4x4, floor: floor, grid: WallReader.grid(scan), light: light, wall: image, photo: (low, high))
    }
}
#endif
