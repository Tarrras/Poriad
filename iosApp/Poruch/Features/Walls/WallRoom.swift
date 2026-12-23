import CoreImage.CIFilterBuiltins
import RealityKit
import UIKit

/// Приміщення закладу за кладкою: справжнє фото зсередини, розкладене на стіни, підлогу й стелю кімнати. З місця, де фото
/// «знято», воно виглядає рівно як фото, а з кроком убік кімната зсувається за проходом, як справжня.
@available(iOS 18.0, *)
@MainActor enum WallRoom {
    /// Висота очей над підлогою.
    private static let eye: Float = 1.45
    /// Частка кадру, яку займає дальня стіна.
    private static let far: Float = 0.42
    private static let steps = 24

    static func make(photo: CGImage, floor: Float, bright: Float) throws -> Entity {
        let wide = photo.width >= photo.height, aspect = Float(photo.height) / Float(photo.width)
        // Кут основної камери телефона: довга сторона кадру — близько 65°.
        let tx: Float = wide ? 0.64 : 0.64 / aspect, ty = tx * aspect
        // Нижній край фото лягає рівно на поріг.
        let from = min(3.4, eye / ty), x = max(tx * from, 0.9), top = eye, back = from - from / far

        var positions: [SIMD3<Float>] = [], uvs: [SIMD2<Float>] = [], indices: [UInt32] = []
        func side(_ a: SIMD3<Float>, _ b: SIMD3<Float>, _ c: SIMD3<Float>, _ d: SIMD3<Float>) {
            let o = UInt32(positions.count), n = UInt32(steps + 1)
            for i in 0...steps {
                for k in 0...steps {
                    let s = Float(k) / Float(steps), t = Float(i) / Float(steps)
                    let p = simd_mix(simd_mix(a, b, .init(repeating: s)), simd_mix(d, c, .init(repeating: s)), .init(repeating: t))
                    positions.append(p)
                    uvs.append([0.5 + p.x / (from - p.z) / (2 * tx), 0.5 + p.y / (from - p.z) / (2 * ty)])
                }
            }
            for i in 0..<UInt32(steps) {
                for k in 0..<UInt32(steps) {
                    let v = o + i * n + k
                    indices += [v, v + 1, v + n + 1, v, v + n + 1, v + n]
                }
            }
        }
        side([-x, -eye, back], [x, -eye, back], [x, top, back], [-x, top, back])
        side([-x, -eye, 0], [-x, -eye, back], [-x, top, back], [-x, top, 0])
        side([x, -eye, back], [x, -eye, 0], [x, top, 0], [x, top, back])
        side([-x, -eye, 0], [x, -eye, 0], [x, -eye, back], [-x, -eye, back])
        side([-x, top, back], [x, top, back], [x, top, 0], [-x, top, 0])
        var descriptor = MeshDescriptor()
        descriptor.positions = MeshBuffer(positions)
        descriptor.textureCoordinates = MeshBuffer(uvs)
        descriptor.primitives = .triangles(indices)

        var material = UnlitMaterial(applyPostProcessToneMap: false)
        material.color = .init(tint: UIColor(white: CGFloat(bright), alpha: 1), texture: .init(try TextureResource(image: photo, options: .init(semantic: .color))))
        material.faceCulling = .none
        let room = ModelEntity(mesh: try .generate(from: [descriptor]), materials: [material])
        // На волосину за стіною: спереду її закривають нерухомі цеглини.
        room.position = [0, floor + eye, -0.004]
        return room
    }

    /// Колір світла, яке кімната кидає на поріг: середній колір самого фото, найяскравіший канал — 1.
    static func tone(_ photo: CGImage) -> SIMD3<Float> {
        let filter = CIFilter.areaAverage()
        filter.inputImage = CIImage(cgImage: photo)
        filter.extent = CGRect(x: 0, y: 0, width: photo.width, height: photo.height)
        var pixel = [UInt8](repeating: 0, count: 4)
        guard let output = filter.outputImage else { return .one }
        CIContext().render(output, toBitmap: &pixel, rowBytes: 4, bounds: CGRect(x: 0, y: 0, width: 1, height: 1), format: .RGBA8, colorSpace: CGColorSpace(name: CGColorSpace.sRGB))
        let color = SIMD3<Float>(Float(pixel[0]), Float(pixel[1]), Float(pixel[2])) / 255
        return pow(color / max(color.max(), 0.05), SIMD3(repeating: 2.2))
    }

    private static func pow(_ a: SIMD3<Float>, _ b: SIMD3<Float>) -> SIMD3<Float> { simd_float3(powf(a.x, b.x), powf(a.y, b.y), powf(a.z, b.z)) }
}
