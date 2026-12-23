import Foundation
import RealityKit
import simd

private func ease(_ low: Float, _ high: Float, _ x: Float) -> Float {
    let t = simd_clamp((x - low) / (high - low), 0, 1)
    return t * t * (3 - 2 * t)
}

/// Кладка, що рухається: одна сітка на всі цеглини, вершини рахуємо щокадру самі. Нерухома цеглина в сітку не
/// потрапляє — там видно справжню стіну з камери.
@available(iOS 18.0, *)
@MainActor final class WallMasonry {
    /// Матеріали сітки. Цегла — знімок стіни, помножений на колір вершини: його рахуємо щокадру з нахилу грані, бо в
    /// польоті «верх» цеглини верхом не лишається. `cover` невидимий: лишає на місці справжню стіну з камери.
    private static let stone = 0, cover = 1

    private struct Brick {
        let center: SIMD2<Float>
        /// Центр цілої цеглини, якщо `center` — лише її частина.
        let parent: SIMD2<Float>
        /// Відступи ліворуч і праворуч: посеред цеглини шва нема, тож і щілини бути не може.
        let joints: SIMD2<Float>
        let row: Int
        let noise: SIMD3<Float>
        var out: Float = 0
        var speed: Float = 0
        var glow: Float = 0
        var target: Float = 0
        var delay: Float = 0
        var flight: Flight?
    }

    private struct Vertex {
        let x, y, z, u, v, r, g, b, a: Float
        init(_ p: SIMD3<Float>, _ t: SIMD2<Float>, _ c: SIMD3<Float>) {
            x = p.x; y = p.y; z = p.z; u = t.x; v = t.y; r = c.x; g = c.y; b = c.z; a = 1
        }
    }

    private struct Flight {
        let delay: Float
        let duration: Float
        let target: SIMD3<Float>
        let turn: simd_quatf
        let axis: SIMD3<Float>
        let arc: SIMD3<Float>
    }

    static let doorHalf: Float = 0.62
    static let doorSpring: Float = 1.45
    private static let depth: Float = 0.12
    private static let joint: Float = 0.010
    private static let quadCount = 9
    /// Товщина стіни, яку видно збоку проходу.
    private static let thick: Float = 0.26

    let mesh: LowLevelMesh
    let shadow: WallShadow
    var light = WallLight.cloudy { didSet { settled = false } }
    /// Колір світла з кімнати за стіною.
    var glow = SIMD3<Float>(1, 0.62, 0.32)
    private(set) var grid: WallGrid
    private var bricks: [Brick] = []
    private var buckets: [[UInt32]] = []
    private var vertices: [Vertex] = []
    let floor: Float
    /// Прямокутник стіни, який накриває знімок камери.
    var photo = (low: SIMD2<Float>(-1, -1), high: SIMD2<Float>(1, 1))

    /// Як освітлено саму стіну: середній колір знімка у вузлах 9 × 9, рядок 0 — низ. Цеглина з темного низу, ставши вгорі
    /// арки, має посвітлішати.
    var lit: [SIMD3<Float>] = []

    private func lit(_ p: SIMD2<Float>) -> SIMD3<Float> {
        guard lit.count == 81 else { return .one }
        let at = simd_clamp((p - photo.low) / (photo.high - photo.low), .zero, .one) * 7.999, x = Int(at.x), y = Int(at.y)
        let f = at - SIMD2(Float(x), Float(y))
        let below = simd_mix(lit[y * 9 + x], lit[y * 9 + x + 1], .init(repeating: f.x))
        return simd_mix(below, simd_mix(lit[y * 9 + x + 9], lit[y * 9 + x + 10], .init(repeating: f.x)), .init(repeating: f.y))
    }

    private var bounds: BoundingBox { BoundingBox(min: [-4, floor - 1, -4], max: [4, 4, 6]) }
    var doorShut: Bool { doorAt == nil && !doorClosing }

    private var clock: Float = 0
    private var greeting: Float?
    private var doorAt: Float?
    private var doorClosing = false
    private var whole = false
    private(set) var door: Float = 0
    private(set) var settled = true
    /// Удари для тактильного відгуку: скільки цеглин стало на місце за кадр.
    private(set) var knocks = 0

    init(grid: WallGrid, floor: Float) throws {
        self.grid = grid
        self.floor = floor
        shadow = try WallShadow(low: [-1.95, floor], high: [1.95, 1.45])
        bricks = Self.lay(grid, floor: floor)
        var descriptor = LowLevelMesh.Descriptor()
        descriptor.vertexAttributes = [
            .init(semantic: .position, format: .float3, offset: 0), .init(semantic: .uv0, format: .float2, offset: 12),
            .init(semantic: .color, format: .float4, offset: 20)
        ]
        descriptor.vertexLayouts = [.init(bufferIndex: 0, bufferStride: MemoryLayout<Vertex>.stride)]
        descriptor.vertexCapacity = bricks.count * Self.quadCount * 4
        descriptor.indexCapacity = bricks.count * Self.quadCount * 6
        descriptor.indexType = .uint32
        mesh = try LowLevelMesh(descriptor: descriptor)
        buckets = [[], []]
        write()
    }

    private static func lay(_ grid: WallGrid, floor: Float) -> [Brick] {
        let low = SIMD2<Float>(-1.95, floor), high = SIMD2<Float>(1.95, 1.45)
        var random = SystemRandomNumberGenerator(), bricks: [Brick] = []
        for row in Int((low.y - grid.originY) / grid.height) - 1...Int((high.y - grid.originY) / grid.height) + 1 {
            let from = Int((low.x - grid.center(row: row, column: 0).x) / grid.width) - 1
            for column in from...(from + Int((high.x - low.x) / grid.width) + 2) {
                let center = grid.center(row: row, column: column)
                guard center.x > low.x, center.x < high.x, center.y > low.y + grid.height * 0.4, center.y < high.y else { continue }
                let part = ((column % grid.parts) + grid.parts) % grid.parts, last = grid.parts - 1
                let parent = center + SIMD2((Float(last) / 2 - Float(part)) * grid.width, 0)
                let joints = SIMD2(part == 0 ? joint / 2 : 0, part == last ? joint / 2 : 0)
                bricks.append(Brick(center: center, parent: parent, joints: joints, row: row, noise: .random(in: -0.5...0.5, using: &random)))
            }
        }
        return bricks
    }

    // MARK: - Що показати

    /// Хвиля від точки дотику: стіна впізнана.
    func greet() { greeting = clock; settled = false }

    func spell(_ text: String) {
        let wanted = Dictionary(WallFont.bricks(text).map { (SIMD2(Int32($0.column), Int32($0.row)), $0.order) }, uniquingKeysWith: min)
        let middleRow = Int(((0.5 - grid.originY) / grid.height).rounded())
        guard !whole else { return }
        for i in bricks.indices {
            // Зсув перев'язки ділимо порівну, щоб вертикаль літери не йшла сходами вбік.
            let column = Int(((bricks[i].center.x) / grid.width).rounded(.down)) + 1
            let order = wanted[SIMD2(Int32(column), Int32(bricks[i].row - middleRow))]
            let target: Float = order == nil ? 0 : 0.095 + bricks[i].noise.y * 0.008
            guard (bricks[i].target > 0) != (target > 0) else { continue }
            bricks[i].target = target
            bricks[i].delay = clock + (order.map { min($0, 1) * 0.55 } ?? 0) + abs(bricks[i].noise.x) * 0.10
        }
        settled = false
    }

    func openDoor() { spell(""); doorAt = clock + 0.45; doorClosing = false; settled = false }
    func closeDoor() { doorClosing = true; settled = false }

    // MARK: - Кадр

    func advance(_ delta: Float) {
        knocks = 0
        guard !settled else { return }
        // Довга пауза (згорнутий застосунок) не має вистрелити пружиною.
        let step = min(delta, 1 / 20)
        clock += step
        if !whole, let doorAt, clock > doorAt { layWhole() }
        if let doorAt { door = doorClosing ? max(0, door - step * 2.2) : max(0, min(5, clock - doorAt)) }
        if doorClosing, door <= 0 { doorAt = nil; doorClosing = false }
        let wave = greeting.map { clock - $0 }
        var moving = doorAt != nil && (doorClosing || door < 5)
        for i in bricks.indices {
            var aim = clock >= bricks[i].delay ? bricks[i].target : (bricks[i].target > 0 ? 0 : bricks[i].out)
            var leak: Float = 0
            if let wave, wave < 2.4 {
                let away = simd_length(bricks[i].parent) - wave * 1.9
                let crest = exp(-away * away / 0.035) * (1 - ease(1.4, 2.4, wave))
                aim += crest * 0.035
                moving = true
            }
            if door > 0, let flight = bricks[i].flight, door < flight.delay { leak = ease(0, 0.25, door) }
            let pull = (aim - bricks[i].out) * 210 - bricks[i].speed * 17
            let before = bricks[i].speed
            bricks[i].speed += pull * step
            bricks[i].out += bricks[i].speed * step
            bricks[i].glow += (leak - bricks[i].glow) * min(1, step * 9)
            if before > 0.05, bricks[i].speed <= 0.05, bricks[i].target > 0 { knocks += 1 }
            if abs(bricks[i].speed) > 0.0005 || abs(aim - bricks[i].out) > 0.0004 || abs(leak - bricks[i].glow) > 0.01 { moving = true }
            if clock < bricks[i].delay { moving = true }
        }
        write()
        settled = !moving
    }

    /// Напис складено з клітинок, а літати мають цілі цеглини. Міняємо, коли все на місці: на око нічого не стається.
    private func layWhole() {
        whole = true
        grid.width *= Float(grid.parts)
        grid.parts = 1
        bricks = Self.lay(grid, floor: floor)
        planDoor()
    }

    private func isOpen(_ brick: Brick) -> Bool { brick.flight.map { door > $0.delay + 0.08 } ?? false }

    /// Доріжка лягає на підлогу перед стіною, решта цеглин стає аркою.
    private func planDoor() {
        let half = Self.doorHalf, spring = floor + Self.doorSpring
        let inside = bricks.indices.filter {
            let p = bricks[$0].center
            return (abs(p.x) < half && p.y < spring) || simd_length(SIMD2(p.x, p.y - spring)) < half
        }.sorted { simd_length(bricks[$0].center) < simd_length(bricks[$1].center) }
        let width = grid.width, height = grid.height, face = SIMD3<Float>(0, 0, 1)
        var frame: [(SIMD3<Float>, simd_quatf)] = []
        for ring in 0..<2 {
            let radius = half + height * (0.6 + Float(ring)), round = Int(Float.pi * radius / (width + 0.004))
            for k in 0..<round {
                let angle = Float.pi * (Float(k) + 0.5) / Float(round)
                frame.append(([cos(angle) * radius, spring + sin(angle) * radius, 0.07], simd_quatf(angle: angle - .pi / 2, axis: face)))
            }
            for side in [Float(-1), 1] {
                for k in 0..<Int((Self.doorSpring / height).rounded(.up)) {
                    frame.append(([side * radius, floor + (Float(k) + 0.5) * height, 0.07], simd_quatf(angle: 0, axis: face)))
                }
            }
        }
        frame.sort { $0.0.y < $1.0.y }
        let paving = max(0, inside.count - frame.count)
        let across = max(1, Int(half * 2 / (width + 0.004)))
        let flat = simd_quatf(angle: -.pi / 2, axis: [1, 0, 0])
        for (k, i) in inside.enumerated() {
            let noise = bricks[i].noise, away = simd_length(bricks[i].center)
            if k < paving {
                let row = k / across, column = k % across, shift: Float = row & 1 == 0 ? 0 : width / 2
                let x = (Float(column) - Float(across - 1) / 2) * (width + 0.004) + shift - width / 4
                let z = 0.06 + (Float(row) + 0.5) * (height + 0.004)
                bricks[i].flight = Flight(
                    delay: 0.05 + away * 0.55 + Float(row) * 0.02 + abs(noise.x) * 0.12, duration: 1.05 + noise.y * 0.3,
                    target: [x, floor + 0.022, z], turn: simd_quatf(angle: noise.z * 0.06, axis: [0, 1, 0]) * flat,
                    axis: simd_normalize(noise + [0.4, 0.1, 0]), arc: [noise.x * 0.7, 0.35 + abs(noise.y) * 0.4, 0.55 + noise.z * 0.4]
                )
            } else {
                let spot = frame[k - paving]
                bricks[i].flight = Flight(
                    delay: 0.25 + away * 0.55 + Float(k - paving) * 0.008, duration: 0.9 + noise.y * 0.2, target: spot.0,
                    turn: spot.1, axis: simd_normalize(noise + [0, 0, 0.6]), arc: [spot.0.x * 0.3, 0.12, 0.5 + noise.x * 0.3]
                )
            }
        }
    }

    /// Поза цеглини: центр лицьової грані й поворот.
    private func pose(_ brick: Brick) -> (SIMD3<Float>, simd_quatf) {
        let rest = SIMD3<Float>(brick.center.x, brick.center.y, max(brick.out, 0.0012))
        guard door > 0, let flight = brick.flight, door > flight.delay else { return (rest, simd_quatf(angle: 0, axis: [0, 0, 1])) }
        let u = min(1, (door - flight.delay) / flight.duration), e = ease(0.08, 1, u), lift = sin(e * .pi)
        let start = SIMD3<Float>(brick.center.x, brick.center.y, 0.24 * ease(0, 0.22, u))
        var place = simd_mix(start, flight.target, SIMD3(repeating: e)) + flight.arc * lift * 0.8
        place.y = max(place.y, floor + 0.02)
        let turn = simd_slerp(simd_quatf(angle: 0, axis: [0, 0, 1]), flight.turn, e) * simd_quatf(angle: 2 * .pi * e, axis: flight.axis)
        return (place, turn)
    }

    /// Поза стіною пікселів нема: знімок віддзеркалюємо, щоб край не розтягнувся смугами.
    private func texture(_ p: SIMD2<Float>) -> SIMD2<Float> {
        let raw = (p - photo.low) / (photo.high - photo.low)
        func fold(_ x: Float) -> Float { let r = abs(x).truncatingRemainder(dividingBy: 2); return r > 1 ? 2 - r : r }
        return [fold(raw.x), fold(raw.y)]
    }

    /// У скільки разів грань яскравіша за свій знімок. Лице нерухомої цеглини — рівно 1: воно має зливатися з камерою.
    private func shade(_ normal: SIMD3<Float>, at place: SIMD3<Float>) -> SIMD3<Float> {
        let street = SIMD3<Float>(repeating: light.on(normal))
        guard door > 0.1 else { return street }
        let inside = simd_normalize(SIMD3(0, floor + 1.3, -1.1) - place)
        return street + glow * (max(0, simd_dot(normal, inside)) * min(1, door) * (0.12 + 1.3 * light.night))
    }

    private func write() {
        for i in buckets.indices { buckets[i].removeAll(keepingCapacity: true) }
        shadow.clear()
        var drops: [WallShadow.Drop] = []
        let hh = (grid.height - Self.joint) / 2, cw = grid.width / 2, ch = grid.height / 2
        vertices.removeAll(keepingCapacity: true)
        func quad(_ surface: Int, _ p: [SIMD3<Float>], _ t: [SIMD2<Float>], _ c: [SIMD3<Float>]) {
            buckets[surface].append(UInt32(vertices.count))
            for k in 0..<4 { vertices.append(.init(p[k], t[k], c[k])) }
        }
        func cell(_ surface: Int, _ c: SIMD2<Float>, _ z: Float, _ color: SIMD3<Float>) {
            quad(surface, [[c.x - cw, c.y - ch, z], [c.x + cw, c.y - ch, z], [c.x + cw, c.y + ch, z], [c.x - cw, c.y + ch, z]],
                 .init(repeating: texture(c), count: 4), .init(repeating: color, count: 4))
        }
        let reach = simd_length(SIMD2(Self.doorHalf, Self.doorSpring)) + grid.width
        for brick in bricks {
            let c = brick.center, open = isOpen(brick)
            let l = brick.joints.x - cw, k = cw - brick.joints.y
            let a = texture([c.x + l, c.y - hh]), b = texture([c.x + k, c.y - hh]), e = texture([c.x + k, c.y + hh]), f = texture([c.x + l, c.y + hh])
            let face = [a, b, e, f]
            /// Чотири бічні грані бруса від `front` углиб до `back`: біля стіни (або в глибині проходу) вони темніші.
            func sides(_ l: Float, _ w: Float, _ h: Float, _ front: Float, _ back: Float, _ deep: Float, _ v: (Float, Float, Float) -> SIMD3<Float>, _ tone: (SIMD3<Float>) -> SIMD3<Float>) {
                let up = tone([0, 1, 0]), down = tone([0, -1, 0]), right = tone([1, 0, 0]), left = tone([-1, 0, 0])
                quad(Self.stone, [v(l, h, front), v(w, h, front), v(w, h, back), v(l, h, back)], face, [up, up, up * deep, up * deep])
                quad(Self.stone, [v(l, -h, back), v(w, -h, back), v(w, -h, front), v(l, -h, front)], face, [down * deep, down * deep, down, down])
                quad(Self.stone, [v(w, -h, front), v(w, -h, back), v(w, h, back), v(w, h, front)], face, [right, right * deep, right * deep, right])
                quad(Self.stone, [v(l, -h, back), v(l, -h, front), v(l, h, front), v(l, h, back)], face, [left * deep, left, left, left * deep])
            }
            if !open {
                cell(Self.cover, c, -0.001, .one)
                // Стіна має товщину: збоку проходу видно зріз кладки, а не край аркуша.
                if door > 0, brick.flight == nil, abs(c.x) < reach, c.y < floor + Self.doorSpring + reach {
                    sides(-cw, cw, ch, -0.001, -Self.thick, 0.45, { [c.x + $0, c.y + $1, $2] }, { shade($0, at: [c.x, c.y, -Self.thick / 2]) * 0.8 })
                }
            } else {
                shadow.raise(c, [cw, ch], -1)
            }
            guard brick.out > 0.0015 || brick.glow > 0.015 || (door > 0 && brick.flight != nil) else { continue }
            let (place, turn) = pose(brick)
            func v(_ x: Float, _ y: Float, _ z: Float) -> SIMD3<Float> { place + turn.act([x, y, z]) }
            let moved = open ? simd_clamp(lit([place.x, place.y]) / simd_max(lit(c), .init(repeating: 0.01)), .init(repeating: 0.4), .init(repeating: 2.5)) : .one
            func tone(_ n: SIMD3<Float>) -> SIMD3<Float> { shade(turn.act(n), at: place) * moved }
            quad(Self.stone, [v(l, -hh, 0), v(k, -hh, 0), v(k, hh, 0), v(l, hh, 0)], face, .init(repeating: open ? tone([0, 0, 1]) : .one, count: 4))
            sides(l, k, hh, 0, open ? -Self.depth : -min(Self.depth, place.z + 0.003), open ? 1 : 0.35, v, tone)
            if open {
                let d = -Self.depth
                quad(Self.stone, [v(k, -hh, d), v(l, -hh, d), v(l, hh, d), v(k, hh, d)], face, .init(repeating: tone([0, 0, -1]), count: 4))
                let half = simd_abs(turn.act([cw, 0, 0])) + simd_abs(turn.act([0, hh, 0])) + simd_abs(turn.act([0, 0, Self.depth / 2]))
                let middle = place + turn.act([0, 0, d / 2])
                if place.z > 0.3 || place.y < floor + 0.3 { drops.append(([middle.x, middle.z, middle.y - half.y - floor, 0], [half.x, half.z, 0, 0])) }
                // Арка лежить на стіні й теж відкидає тінь.
                if place.z < 0.12, simd_length(SIMD2(place.x, max(0, place.y - floor - Self.doorSpring))) > Self.doorHalf {
                    let along = turn.act([1, 0, 0])
                    shadow.raise([place.x, place.y], [cw, hh], place.z, along: simd_normalize([along.x, along.y]))
                    // Розчин довкола цеглини — з того самого знімка, трохи глибше за лице: без нього крізь шви чорніє тінь.
                    let set = min(1, max(0, (door - (brick.flight.map { $0.delay + $0.duration } ?? 0)) / 0.15 + 1)), w = cw + 0.006, h = hh + (ch - hh + 0.001) * set
                    let around = [texture([c.x - cw, c.y - ch]), texture([c.x + cw, c.y - ch]), texture([c.x + cw, c.y + ch]), texture([c.x - cw, c.y + ch])]
                    if set > 0 {
                        quad(Self.stone, [v(-w, -h, -0.010), v(w, -h, -0.010), v(w, h, -0.010), v(-w, h, -0.010)], around, .init(repeating: tone([0, 0, 1]) * 0.8, count: 4))
                        let edge = [SIMD2<Float>](repeating: around[0], count: 4)
                        quad(Self.stone, [v(w, -h, -0.010), v(w, -h, d), v(w, h, d), v(w, h, -0.010)], edge, .init(repeating: tone([1, 0, 0]) * 0.8, count: 4))
                        quad(Self.stone, [v(-w, -h, d), v(-w, -h, -0.010), v(-w, h, -0.010), v(-w, h, d)], edge, .init(repeating: tone([-1, 0, 0]) * 0.8, count: 4))
                    }
                }
            } else {
                // Розчин лишається в стіні, його показує камера; світло пробивається крізь шви лише перед самим проходом.
                if brick.glow * light.night > 0.02 { cell(Self.stone, c, 0.0006, .one + glow * (brick.glow * light.night * 0.9)) }
                shadow.raise(c + SIMD2((l + k) / 2, 0), [(k - l) / 2, hh], brick.out)
            }
        }
        shadow.draw(light, drops: drops)
        let points = vertices, lists = buckets, bounds = bounds
        mesh.replaceUnsafeMutableBytes(bufferIndex: 0) { raw in points.withUnsafeBytes { raw.copyMemory(from: $0) } }
        var parts: [LowLevelMesh.Part] = []
        mesh.replaceUnsafeMutableIndices { raw in
            let index = raw.bindMemory(to: UInt32.self)
            var at = 0
            for (material, quads) in lists.enumerated() where !quads.isEmpty {
                let from = at
                for v in quads {
                    index[at] = v; index[at + 1] = v + 1; index[at + 2] = v + 2; index[at + 3] = v; index[at + 4] = v + 2; index[at + 5] = v + 3
                    at += 6
                }
                parts.append(.init(indexOffset: from * 4, indexCount: at - from, topology: .triangle, materialIndex: material, bounds: bounds))
            }
        }
        mesh.parts.replaceAll(parts)
    }
}
