import Metal
import RealityKit
import UIKit

/// Тіні рухомих цеглин на справжній стіні й підлозі. RealityKit не вміє затінити саму картинку камери так, щоб це було
/// видно на стіні з отвором, тож рахуємо тінь самі: карта висот кладки, промінь до сонця й затемнення в кутках.
@available(iOS 18.0, *)
@MainActor final class WallShadow {
    /// Цеглина над підлогою: центр (x, z), нижній край над підлогою, половини сліду.
    typealias Drop = (SIMD4<Float>, SIMD4<Float>)

    let entity = Entity()
    private let wall: LowLevelTexture
    private let ground: LowLevelTexture
    private let queue: any MTLCommandQueue
    private let onWall: any MTLComputePipelineState
    private let onGround: any MTLComputePipelineState
    /// Три по колу: відеокарта ще читає попередню, коли пишемо наступну.
    private let fields: [any MTLTexture]
    private var turn = 0
    private let low: SIMD2<Float>
    private let size: SIMD2<Float>
    private let columns = 384
    private let rows: Int
    private var heights: [Float16]

    private static let span = SIMD2<Float>(3.6, 2.8)

    init(low: SIMD2<Float>, high: SIMD2<Float>) throws {
        guard let device = MTLCreateSystemDefaultDevice(), let queue = device.makeCommandQueue() else { throw CocoaError(.featureUnsupported) }
        self.queue = queue
        self.low = low
        size = high - low
        rows = Int(Float(columns) * size.y / size.x)
        heights = .init(repeating: 0, count: columns * rows)
        // Компілюємо на телефоні: збірка не залежить від окремого Metal Toolchain.
        let library = try device.makeLibrary(source: Self.source, options: nil)
        func pipeline(_ name: String) throws -> any MTLComputePipelineState {
            guard let function = library.makeFunction(name: name) else { throw CocoaError(.featureUnsupported) }
            return try device.makeComputePipelineState(function: function)
        }
        onWall = try pipeline("wallShadow")
        onGround = try pipeline("groundShadow")
        let field = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: .r16Float, width: columns, height: rows, mipmapped: false)
        field.usage = .shaderRead
        fields = (0..<3).compactMap { _ in device.makeTexture(descriptor: field) }
        guard fields.count == 3 else { throw CocoaError(.featureUnsupported) }
        func target(_ width: Int, _ height: Int) throws -> LowLevelTexture {
            try LowLevelTexture(descriptor: .init(pixelFormat: .rgba8Unorm, width: width, height: height, textureUsage: [.shaderRead, .shaderWrite]))
        }
        wall = try target(columns * 2, rows * 2)
        ground = try target(360, Int(360 * Self.span.y / Self.span.x))
        func material(_ texture: LowLevelTexture) throws -> UnlitMaterial {
            var material = UnlitMaterial(applyPostProcessToneMap: false)
            material.color = .init(tint: UIColor(red: 0.02, green: 0.025, blue: 0.035, alpha: 1))
            // Тінь накриває й сам прохід: з глибиною вона б його закрила.
            material.writesDepth = false
            material.blending = .transparent(opacity: .init(scale: 1, texture: .init(try TextureResource(from: texture))))
            return material
        }
        let flat = ModelEntity(mesh: .generatePlane(width: size.x, height: size.y), materials: [try material(wall)])
        flat.position = [low.x + size.x / 2, low.y + size.y / 2, 0.0003]
        let street = ModelEntity(mesh: .generatePlane(width: Self.span.x, depth: Self.span.y), materials: [try material(ground)])
        street.position = [0, low.y + 0.003, Self.span.y / 2]
        entity.addChild(flat)
        entity.addChild(street)
    }

    func clear() { for i in heights.indices { heights[i] = 0 } }

    /// Прямокутник кладки на висоті `height` над стіною; від'ємна — отвір, тіні в ньому нема.
    func raise(_ center: SIMD2<Float>, _ half: SIMD2<Float>, _ height: Float, along: SIMD2<Float> = [1, 0]) {
        let scale = Float(columns) / size.x, across = SIMD2(-along.y, along.x), reach = simd_abs(along) * half.x + simd_abs(across) * half.y
        let a = (center - reach - low) * scale, b = (center + reach - low) * scale
        let x0 = max(0, Int(a.x.rounded())), x1 = min(columns, Int(b.x.rounded()))
        let y0 = max(0, Int(a.y.rounded())), y1 = min(rows, Int(b.y.rounded()))
        guard x0 < x1, y0 < y1 else { return }
        for y in y0..<y1 {
            for x in x0..<x1 {
                let away = SIMD2(Float(x) + 0.5, Float(y) + 0.5) / scale + low - center
                if along.y != 0, abs(simd_dot(away, along)) > half.x || abs(simd_dot(away, across)) > half.y { continue }
                heights[y * columns + x] = Float16(height)
            }
        }
    }

    func draw(_ light: WallLight, drops: [Drop]) {
        guard let buffer = queue.makeCommandBuffer() else { return }
        turn = (turn + 1) % fields.count
        fields[turn].replace(region: MTLRegionMake2D(0, 0, columns, rows), mipmapLevel: 0, withBytes: heights, bytesPerRow: columns * 2)
        var sun = SIMD4<Float>(light.toSun, light.direct), more = SIMD4<Float>(size.x, size.y, light.soft, 0)
        func run(_ state: any MTLComputePipelineState, _ texture: LowLevelTexture, _ setup: (any MTLComputeCommandEncoder) -> Void) {
            let output = texture.replace(using: buffer)
            guard let encoder = buffer.makeComputeCommandEncoder() else { return }
            encoder.setComputePipelineState(state)
            encoder.setTexture(output, index: 0)
            encoder.setBytes(&sun, length: 16, index: 0)
            setup(encoder)
            let w = state.threadExecutionWidth
            encoder.dispatchThreads(.init(width: output.width, height: output.height, depth: 1), threadsPerThreadgroup: .init(width: w, height: state.maxTotalThreadsPerThreadgroup / w, depth: 1))
            encoder.endEncoding()
        }
        run(onWall, wall) {
            $0.setTexture(fields[turn], index: 1)
            $0.setBytes(&more, length: 16, index: 1)
        }
        var span = SIMD4<Float>(Self.span.x, Self.span.y, light.soft, Float(drops.count))
        run(onGround, ground) { encoder in
            encoder.setBytes(&span, length: 16, index: 1)
            let list = drops.isEmpty ? [Drop(.zero, .zero)] : drops
            guard let bytes = list.withUnsafeBytes({ raw in raw.baseAddress.flatMap { queue.device.makeBuffer(bytes: $0, length: raw.count) } }) else { return }
            encoder.setBuffer(bytes, offset: 0, index: 2)
        }
        buffer.commit()
    }

    private static let source = """
    #include <metal_stdlib>
    using namespace metal;
    constexpr sampler near(filter::linear, address::clamp_to_edge);

    kernel void wallShadow(texture2d<float, access::write> out [[texture(0)]], texture2d<float> field [[texture(1)]],
                           constant float4 &sun [[buffer(0)]], constant float4 &more [[buffer(1)]], uint2 id [[thread_position_in_grid]]) {
        float2 size = more.xy, here = (float2(id) + 0.5) / float2(out.get_width(), out.get_height()) * size;
        if (field.sample(near, here / size).r < -0.3) { out.write(float4(0), uint2(id.x, out.get_height() - 1 - id.y)); return; }
        float2 lean = sun.xy / max(sun.z, 0.2);
        float lit = 1;
        for (int i = 1; i <= 28; i++) {
            float z = 0.13 * float(i) / 28;
            float h = min(field.sample(near, (here + lean * z) / size).r, 0.11);
            lit = min(lit, saturate(0.5 + (z - h) / (0.004 + more.z * z)));
        }
        // Небо, яке закрили сусідні цеглини: темніше в кутку, де цеглина виходить зі стіни.
        float open = 0;
        for (int a = 0; a < 12; a++) {
            float angle = 6.2831853 * (float(a) + 0.5) / 12, rise = 0;
            for (int r = 1; r <= 5; r++) {
                float away = 0.012 * float(r * r) * 0.45 + 0.006;
                float h = min(field.sample(near, (here + float2(cos(angle), sin(angle)) * away) / size).r, 0.11);
                rise = max(rise, h / away);
            }
            open += 1 - rise / sqrt(1 + rise * rise);
        }
        float bright = sun.w * lit + (1 - sun.w) * open / 12;
        out.write(float4(saturate(1 - bright)), uint2(id.x, out.get_height() - 1 - id.y));
    }

    struct Drop { float4 place; float4 half_; };

    kernel void groundShadow(texture2d<float, access::write> out [[texture(0)]], constant float4 &sun [[buffer(0)]],
                             constant float4 &span [[buffer(1)]], device const Drop *drops [[buffer(2)]], uint2 id [[thread_position_in_grid]]) {
        float2 here = (float2(id) + 0.5) / float2(out.get_width(), out.get_height()) * span.xy - float2(span.x / 2, 0);
        float clear = 1;
        for (int i = 0; i < int(span.w); i++) {
            float up = max(drops[i].place.z, 0.0), sky = 0.010 + 0.42 * up;
            float2 half_ = drops[i].half_.xy, d = max(abs(here - drops[i].place.xy) - half_, 0.0);
            float area = half_.x * half_.y * 4;
            float a = (1 - sun.w) * 0.9 * exp(-dot(d, d) / (2 * sky * sky)) * area / (area + 6.28 * sky * sky);
            float edge = 0.006 + span.z * up * 0.5;
            float2 shift = drops[i].place.xy - sun.xz / max(sun.y, 0.25) * up;
            float2 e = max(abs(here - shift) - half_, 0.0);
            a += sun.w * exp(-dot(e, e) / (2 * edge * edge)) * area / (area + 6.28 * edge * edge);
            clear *= 1 - saturate(a);
        }
        out.write(float4(1 - clear), id);
    }
    """
}
