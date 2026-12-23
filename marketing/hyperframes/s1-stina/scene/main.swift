// «Стіна»: офлайн-рендер кадрів ролика s1. Збірка й запуск — у README.md поруч.
import Foundation
import Metal
import MetalPerformanceShaders
import simd
import CoreGraphics
import CoreText
import ImageIO
import UniformTypeIdentifiers

typealias V2 = SIMD2<Float>; typealias V3 = SIMD3<Float>; typealias V4 = SIMD4<Float>

// MARK: - Аргументи
var args: [String: String] = [:]
do { var i = 1; let a = CommandLine.arguments; while i < a.count { if a[i].hasPrefix("--") { let v = i + 1 < a.count && !a[i + 1].hasPrefix("--") ? a[i + 1] : "1"; args[String(a[i].dropFirst(2))] = v; i += v == "1" && !(i + 1 < a.count && a[i + 1] == "1") ? 1 : 2 } else { i += 1 } } }
func arg(_ k: String, _ d: Float) -> Float { args[k].flatMap(Float.init) ?? d }
let here = URL(fileURLWithPath: args["dir"] ?? ".")
let outDir = URL(fileURLWithPath: args["out"] ?? "frames"); try? FileManager.default.createDirectory(at: outDir, withIntermediateDirectories: true)
let W = Int(arg("w", 1080)), Ht = W * 16 / 9, SPP = Int(arg("spp", 64)), SUB = Int(arg("sub", 4)), FPS: Float = 30
let frames: [Int] = args["frames"].map { $0.split(separator: ",").flatMap { p -> [Int] in let q = p.split(separator: "-").compactMap { Int($0) }; return q.count == 2 ? Array(q[0]...q[1]) : q } } ?? [0]

// MARK: - Дрібна математика
func clamp01(_ x: Float) -> Float { min(1, max(0, x)) }
func ss(_ a: Float, _ b: Float, _ x: Float) -> Float { let t = clamp01((x - a) / (b - a)); return t * t * (3 - 2 * t) }
func sm(_ a: Float, _ b: Float, _ x: Float) -> Float { let t = clamp01((x - a) / (b - a)); return t * t * t * (t * (t * 6 - 15) + 10) }
func outBack(_ t: Float, _ k: Float = 1.3) -> Float { let u = clamp01(t) - 1; return 1 + (k + 1) * u * u * u + k * u * u }
func lerp(_ a: Float, _ b: Float, _ t: Float) -> Float { a + (b - a) * t }
func mix3(_ a: V3, _ b: V3, _ t: Float) -> V3 { a + (b - a) * t }
struct Rand { var s: UInt64; mutating func next() -> Float { s = s &* 6364136223846793005 &+ 1442695040888963407; let x = UInt32(truncatingIfNeeded: (s >> 33) ^ (s >> 18)); return Float(x) / Float(UInt32.max) } }
/// Ключі з плавним (minimum-jerk) ходом між сусідніми.
func key(_ t: Float, _ k: [(Float, V3)]) -> V3 { if t <= k[0].0 { return k[0].1 }; for i in 1..<k.count where t <= k[i].0 { return mix3(k[i - 1].1, k[i].1, sm(k[i - 1].0, k[i].0, t)) }; return k.last!.1 }
func key(_ t: Float, _ k: [(Float, Float)]) -> Float { key(t, k.map { ($0.0, V3($0.1, 0, 0)) }).x }
func wob(_ t: Float, _ s: Float) -> Float { sin(t * 1.13 + s) * 0.5 + sin(t * 2.37 + s * 2.1) * 0.28 + sin(t * 4.9 + s * 3.7) * 0.08 }

// MARK: - Меші
struct Vtx { var x, y, z, nx, ny, nz, mat, pad: Float }
struct Mesh { var v: [Vtx] = []; var i: [UInt32] = [] }
enum Mt { static let brick: Float = 0, plaster: Float = 3, wood: Float = 4, ceramic: Float = 5, metal: Float = 6, bread: Float = 7, glass: Float = 8, pane: Float = 9, dark: Float = 13 }
extension Mesh {
  mutating func quad(_ a: V3, _ b: V3, _ c: V3, _ d: V3, _ n: V3, _ m: Float) { let o = UInt32(v.count); for p in [a, b, c, d] { v.append(Vtx(x: p.x, y: p.y, z: p.z, nx: n.x, ny: n.y, nz: n.z, mat: m, pad: 0)) }; i += [o, o + 1, o + 2, o, o + 2, o + 3] }
  mutating func box(_ lo: V3, _ hi: V3, _ m: Float) {
    let a = lo, b = hi
    quad(V3(a.x, a.y, b.z), V3(b.x, a.y, b.z), V3(b.x, b.y, b.z), V3(a.x, b.y, b.z), V3(0, 0, 1), m); quad(V3(b.x, a.y, a.z), V3(a.x, a.y, a.z), V3(a.x, b.y, a.z), V3(b.x, b.y, a.z), V3(0, 0, -1), m)
    quad(V3(b.x, a.y, b.z), V3(b.x, a.y, a.z), V3(b.x, b.y, a.z), V3(b.x, b.y, b.z), V3(1, 0, 0), m); quad(V3(a.x, a.y, a.z), V3(a.x, a.y, b.z), V3(a.x, b.y, b.z), V3(a.x, b.y, a.z), V3(-1, 0, 0), m)
    quad(V3(a.x, b.y, b.z), V3(b.x, b.y, b.z), V3(b.x, b.y, a.z), V3(a.x, b.y, a.z), V3(0, 1, 0), m); quad(V3(a.x, a.y, a.z), V3(b.x, a.y, a.z), V3(b.x, a.y, b.z), V3(a.x, a.y, b.z), V3(0, -1, 0), m)
  }
  /// Тіло обертання навколо Y: профіль (радіус, висота).
  mutating func lathe(_ prof: [V2], _ at: V3, _ m: Float, seg: Int = 28, scale: V3 = V3(1, 1, 1)) {
    let o = UInt32(v.count), n = prof.count
    for s in 0...seg { let a = Float(s) / Float(seg) * 2 * .pi; for k in 0..<n {
      let p0 = prof[max(0, k - 1)], p1 = prof[min(n - 1, k + 1)], d = p1 - p0; let nr = simd_normalize(V2(d.y, -d.x) + V2(1e-6, 0)); let p = V3(cos(a) * prof[k].x, prof[k].y, sin(a) * prof[k].x) * scale + at; let q = simd_normalize(V3(cos(a) * nr.x, nr.y, sin(a) * nr.x) / scale)
      v.append(Vtx(x: p.x, y: p.y, z: p.z, nx: q.x, ny: q.y, nz: q.z, mat: m, pad: 0)) } }
    for s in 0..<seg { for k in 0..<(n - 1) { let a = o + UInt32(s * n + k), b = a + UInt32(n); i += [a, b, a + 1, a + 1, b, b + 1] } }
  }
  mutating func cyl(_ a: V3, _ b: V3, _ r: Float, _ m: Float, seg: Int = 20) {
    let ax = simd_normalize(b - a), t = abs(ax.y) < 0.9 ? V3(0, 1, 0) : V3(1, 0, 0), u = simd_normalize(simd_cross(ax, t)), w = simd_cross(ax, u); let o = UInt32(v.count)
    for s in 0...seg { let g = Float(s) / Float(seg) * 2 * .pi, n = u * cos(g) + w * sin(g); for p in [a + n * r, b + n * r] { v.append(Vtx(x: p.x, y: p.y, z: p.z, nx: n.x, ny: n.y, nz: n.z, mat: m, pad: 0)) } }
    for s in 0..<seg { let k = o + UInt32(s * 2); i += [k, k + 2, k + 1, k + 1, k + 2, k + 3] }
  }
}
let BW: Float = 0.119, BH: Float = 0.065, BD: Float = 0.12, CW: Float = 0.131, CH: Float = 0.077
func h3(_ p: V3, _ s: Float) -> Float { let q = sin(simd_dot(p, V3(127.1, 311.7, 74.7)) + s * 19.19) * 43758.5453; return q - floor(q) }
func vnoise(_ p: V3, _ s: Float) -> Float { let i = V3(floor(p.x), floor(p.y), floor(p.z)), f = p - i, u = f * f * (V3(3, 3, 3) - 2 * f); func c(_ a: Float, _ b: Float, _ d: Float) -> Float { h3(i + V3(a, b, d), s) }
  return lerp(lerp(lerp(c(0, 0, 0), c(1, 0, 0), u.x), lerp(c(0, 1, 0), c(1, 1, 0), u.x), u.y), lerp(lerp(c(0, 0, 1), c(1, 0, 1), u.x), lerp(c(0, 1, 1), c(1, 1, 1), u.x), u.y), u.z) }
/// Цеглина: заокруглена коробка, краї побиті шумом. Центр — на лицьовій площині (z = 0), тіло йде вглиб.
func brickMesh(_ seed: Float, _ BW: Float = BW) -> Mesh {
  var m = Mesh(); let hs = V3(BW, BH, BD) / 2, r: Float = 0.0045
  func skin(_ c: V3) -> V3 { // c на кубі [-1,1]
    let p = c * hs, inner = simd_clamp(p, -(hs - V3(r, r, r)), hs - V3(r, r, r)); var d = p - inner; if simd_length(d) < 1e-7 { d = c }
    var q = inner + simd_normalize(d) * r; let e = (abs(c.x) > 0.93 ? 1 : 0) + (abs(c.y) > 0.88 ? 1 : 0) + (abs(c.z) > 0.96 ? 1 : 0) as Float
    let n1 = vnoise(q * 42, seed), n2 = vnoise(q * 120, seed + 3); let chip = e >= 2 ? max(0, n1 - 0.52) * 0.020 + max(0, n2 - 0.5) * 0.005 : 0
    q -= simd_normalize(inner + V3(1e-5, 1e-5, 1e-5)) * 0 + simd_normalize(d) * (chip + (n1 - 0.5) * 0.0016 + (n2 - 0.5) * 0.0009); return q }
  func face(_ o: V3, _ u: V3, _ v: V3, _ nu: Int, _ nv: Int) { let b = UInt32(m.v.count)
    func warp(_ t: Float) -> Float { let s = t * 2 - 1; return s == 0 ? 0 : (s > 0 ? 1 : -1) * (1 - pow(1 - abs(s), 1.7)) }
    for j in 0...nv { for i in 0...nu { let p = skin(o + u * warp(Float(i) / Float(nu)) + v * warp(Float(j) / Float(nv))); m.v.append(Vtx(x: p.x, y: p.y, z: p.z - BD / 2, nx: 0, ny: 0, nz: 0, mat: 0, pad: 0)) } }
    for j in 0..<nv { for i in 0..<nu { let a = b + UInt32(j * (nu + 1) + i), c = a + UInt32(nu + 1); m.i += [a, a + 1, c, c, a + 1, c + 1] } } }
  face(V3(0, 0, 1), V3(1, 0, 0), V3(0, 1, 0), 14, 9); face(V3(0, 0, -1), V3(-1, 0, 0), V3(0, 1, 0), 6, 4); face(V3(1, 0, 0), V3(0, 0, -1), V3(0, 1, 0), 10, 7); face(V3(-1, 0, 0), V3(0, 0, 1), V3(0, 1, 0), 10, 7); face(V3(0, 1, 0), V3(1, 0, 0), V3(0, 0, -1), 10, 10); face(V3(0, -1, 0), V3(1, 0, 0), V3(0, 0, 1), 10, 10)
  // нормалі зі зварених за позицією вершин
  var acc: [SIMD3<Int32>: V3] = [:]; func k(_ a: Vtx) -> SIMD3<Int32> { SIMD3(Int32((a.x * 1e5).rounded()), Int32((a.y * 1e5).rounded()), Int32((a.z * 1e5).rounded())) }
  for t in stride(from: 0, to: m.i.count, by: 3) { let a = m.v[Int(m.i[t])], b = m.v[Int(m.i[t + 1])], c = m.v[Int(m.i[t + 2])]; let n = simd_cross(V3(b.x - a.x, b.y - a.y, b.z - a.z), V3(c.x - a.x, c.y - a.y, c.z - a.z)); for q in [a, b, c] { acc[k(q), default: .zero] += n } }
  for i in m.v.indices { let n = simd_normalize(acc[k(m.v[i])] ?? V3(0, 0, 1)); m.v[i].nx = n.x; m.v[i].ny = n.y; m.v[i].nz = n.z }
  return m
}
func roomMesh() -> Mesh {
  var m = Mesh(); let x: Float = 1.75, h: Float = 2.95, zb: Float = -3.3, zf: Float = -0.10
  m.quad(V3(-x, 0, zb), V3(x, 0, zb), V3(x, h, zb), V3(-x, h, zb), V3(0, 0, 1), Mt.plaster); m.quad(V3(-x, 0, zf), V3(-x, 0, zb), V3(-x, h, zb), V3(-x, h, zf), V3(1, 0, 0), Mt.plaster); m.quad(V3(x, 0, zb), V3(x, 0, zf), V3(x, h, zf), V3(x, h, zb), V3(-1, 0, 0), Mt.plaster)
  m.quad(V3(-x, h, zb), V3(x, h, zb), V3(x, h, zf), V3(-x, h, zf), V3(0, -1, 0), Mt.wood); m.quad(V3(-x, 0.004, zf + 0.02), V3(x, 0.004, zf + 0.02), V3(x, 0.004, zb), V3(-x, 0.004, zb), V3(0, 1, 0), Mt.wood)
  // прилавок
  m.box(V3(-1.25, 0, -1.72), V3(1.25, 0.90, -1.22), Mt.wood); m.box(V3(-1.32, 0.90, -1.78), V3(1.32, 0.945, -1.15), Mt.ceramic)
  for k in 0..<9 { let a = -1.2 + Float(k) * 0.3; m.box(V3(a - 0.012, 0.05, -1.222), V3(a + 0.012, 0.86, -1.205), Mt.dark) }
  let cup: [V2] = [V2(0, 0.004), V2(0.024, 0.004), V2(0.026, 0), V2(0.030, 0.012), V2(0.040, 0.045), V2(0.043, 0.072), V2(0.040, 0.072), V2(0.036, 0.045), V2(0.027, 0.014), V2(0, 0.012)], saucer: [V2] = [V2(0, 0.004), V2(0.04, 0.002), V2(0.072, 0.012), V2(0.074, 0.014), V2(0.04, 0.007), V2(0, 0.007)]
  for (a, b) in [(-0.10 as Float, -1.32 as Float), (0.62, -1.34), (0.79, -1.40)] { m.lathe(saucer, V3(a, 0.945, b), Mt.ceramic); m.lathe(cup, V3(a, 0.952, b), Mt.ceramic); m.lathe([V2(0, 0.058), V2(0.0395, 0.058)], V3(a, 0.952, b), Mt.dark); m.lathe([V2(0.010, -0.006), V2(0.016, 0), V2(0.010, 0.006), V2(0.004, 0), V2(0.010, -0.006)], V3(a + 0.047, 0.99, b), Mt.ceramic, seg: 14, scale: V3(1, 2.2, 0.7)) }
  // хліб і дошки
  let loaf: [V2] = (0...12).map { let g = Float($0) / 12 * .pi; return V2(max(0.0005, sin(g)), -cos(g)) }
  m.box(V3(-1.02, 0.945, -1.60), V3(-0.40, 0.965, -1.26), Mt.wood)
  for (a, b, s) in [(-0.86 as Float, -1.42 as Float, 1.0 as Float), (-0.68, -1.46, 0.9), (-0.52, -1.40, 1.0)] { m.lathe(loaf, V3(a, 1.01, b), Mt.bread, seg: 22, scale: V3(0.072, 0.052, 0.125) * s) }
  for (k, y) in [1.28 as Float, 1.70, 2.12].enumerated() {
    m.box(V3(-1.35, y, -3.28), V3(1.35, y + 0.035, -2.98), Mt.wood); var g = Rand(s: UInt64(11 + k)); var a: Float = -1.24
    while a < 1.22 { let r = g.next(); if r < 0.55 { let s = 0.8 + 0.35 * g.next(); m.lathe(loaf, V3(a + 0.09, y + 0.035 + 0.062 * s, -3.12), Mt.bread, seg: 18, scale: V3(0.09, 0.064, 0.085) * s); a += 0.21 } else { let q: Float = 0.05, hh = 0.13 + 0.08 * g.next(); m.lathe([V2(0, 0), V2(q, 0), V2(q, hh * 0.8), V2(q * 0.72, hh * 0.92), V2(q * 0.72, hh), V2(0, hh)], V3(a + 0.06, y + 0.036, -3.12), r < 0.8 ? Mt.glass : Mt.ceramic, seg: 18); a += 0.135 } }
  }
  // лампи над прилавком
  for a in bulbX { m.cyl(V3(a, 2.10, -1.45), V3(a, h, -1.45), 0.006, Mt.dark, seg: 8); m.lathe([V2(0.018, 0.20), V2(0.03, 0.18), V2(0.05, 0.13), V2(0.125, 0.02), V2(0.13, 0), V2(0.122, 0.02), V2(0.045, 0.13)], V3(a, 1.93, -1.45), Mt.metal) }
  return m
}
let bulbX: [Float] = [-0.82, 0, 0.82]
let lampPos = V3(-1.72, 3.98, 0.62), lamp2Pos = V3(6.05, 3.98, 0.62)
let windows: [(V2, V2, Float)] = [(V2(4.15, 4.25), V2(0.46, 0.72), 1.0), (V2(-4.7, 13.2), V2(0.46, 0.72), 0.55), (V2(-3.4, 4.1), V2(0.40, 0.62), 0.0), (V2(4.6, 13.7), V2(0.46, 0.72), 1.15)]
func streetMesh() -> Mesh {
  var m = Mesh()
  // ліхтарі на кронштейнах
  for l in [lampPos, lamp2Pos] { m.lathe([V2(0.014, 0.17), V2(0.04, 0.155), V2(0.07, 0.11), V2(0.19, 0.035), V2(0.20, 0.02), V2(0.185, 0.03), V2(0.06, 0.10)], l, Mt.metal); m.cyl(l + V3(0, 0.16, 0), l + V3(0, 0.30, 0), 0.013, Mt.metal); m.cyl(l + V3(0, 0.30, 0), V3(l.x, l.y + 0.30, 0), 0.015, Mt.metal); m.cyl(l + V3(0, 0.30, -0.18), V3(l.x, l.y - 0.02, 0), 0.010, Mt.metal); m.box(V3(l.x - 0.05, l.y - 0.10, -0.002), V3(l.x + 0.05, l.y + 0.38, 0.016), Mt.metal) }
  // водостічна труба
  let px: Float = 2.62; m.cyl(V3(px, 0.28, 0.105), V3(px, 17, 0.105), 0.052, Mt.metal, seg: 26); m.cyl(V3(px, 0.30, 0.105), V3(px, 0.10, 0.24), 0.052, Mt.metal, seg: 26)
  for k in 0..<9 { let y = 0.9 + Float(k) * 1.9; m.cyl(V3(px, y - 0.018, 0.105), V3(px, y + 0.018, 0.105), 0.060, Mt.metal, seg: 26); m.box(V3(px - 0.012, y - 0.012, 0), V3(px + 0.012, y + 0.012, 0.06), Mt.metal) }
  for (c, h, _) in windows { // рама й відлив
    let z: Float = -0.16; m.box(V3(c.x - h.x - 0.06, c.y - h.y - 0.07, -0.02), V3(c.x + h.x + 0.06, c.y - h.y - 0.02, 0.07), Mt.metal)
    for s in [-1 as Float, 0, 1] { m.box(V3(c.x + s * h.x - 0.028, c.y - h.y - 0.05, z), V3(c.x + s * h.x + 0.028, c.y + h.y + 0.05, z + 0.05), Mt.ceramic) }
    for s in [-1 as Float, 0.42, 1] { m.box(V3(c.x - h.x, c.y + s * h.y - 0.028, z), V3(c.x + h.x, c.y + s * h.y + 0.028, z + 0.048), Mt.ceramic) } }
  m.box(V3(-9.2, Float(ROWS) * CH, -0.4), V3(9.2, Float(ROWS) * CH + 0.09, 0.09), Mt.metal)
  return m
}

let DUR: Float = 21.4
// MARK: - Сітка стіни
let COLS = 138, ROWS = 218, X0 = -Float(COLS) * CW / 2, N = COLS * ROWS
func cellPos(_ c: Int) -> V2 { let j = c / COLS, i = c % COLS; return V2(X0 + (Float(i) + 0.5 - (j & 1 == 1 ? 0.5 : 0)) * CW, (Float(j) + 0.5) * CH) }
let pos = (0..<N).map(cellPos)
var g0 = Rand(s: 77); let seeds = (0..<N).map { _ in g0.next() }, jit = (0..<N).map { _ in V3(g0.next(), g0.next(), g0.next()) - V3(0.5, 0.5, 0.5) }
let winOpen = pos.map { p in windows.contains { abs(p.x - $0.0.x) < $0.1.x + 0.02 && abs(p.y - $0.0.y) < $0.1.y + 0.02 } }
let fontDir = here.appendingPathComponent("../../../../site/fonts").path
func font(_ name: String, _ size: CGFloat) -> CTFont { let base = here.appendingPathComponent("../../_material").path; let map = ["cond8": "korinets/fonts/SofiaSansCondensed-ExtraBold.ttf", "cond7": "korinets/fonts/SofiaSansCondensed-Bold.ttf", "extra": "korinets/fonts/SofiaSansExtraCondensed-ExtraBold.ttf"]
  if let f = map[name], let d = CTFontManagerCreateFontDescriptorsFromURL(URL(fileURLWithPath: base + "/" + f) as CFURL) as? [CTFontDescriptor], let q = d.first { return CTFontCreateWithFontDescriptor(q, size, nil) }
  if let f = map[name] { fatalError("нема шрифту \(f)") }
  return CTFontCreateUIFontForLanguage(name == "ui6" ? .emphasizedSystem : .system, size, "uk" as CFString)! }
func bitmap(_ w: Int, _ h: Int, _ draw: (CGContext) -> Void) -> [UInt8] { var d = [UInt8](repeating: 0, count: w * h * 4); d.withUnsafeMutableBytes { let c = CGContext(data: $0.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!; draw(c) }; return d }
func rgb(_ h: UInt32, _ a: CGFloat = 1) -> CGColor { CGColor(srgbRed: CGFloat(h >> 16 & 255) / 255, green: CGFloat(h >> 8 & 255) / 255, blue: CGFloat(h & 255) / 255, alpha: a) }
@discardableResult func text(_ c: CGContext, _ s: String, _ f: CTFont, _ col: CGColor, _ x: CGFloat, _ y: CGFloat, kern: CGFloat = 0, align: CGFloat = 0) -> CGFloat {
  let l = CTLineCreateWithAttributedString(NSAttributedString(string: s, attributes: [NSAttributedString.Key(kCTFontAttributeName as String): f, NSAttributedString.Key(kCTForegroundColorAttributeName as String): col, NSAttributedString.Key(kCTKernAttributeName as String): kern])); let w = CGFloat(CTLineGetTypographicBounds(l, nil, nil, nil)); c.textPosition = CGPoint(x: x - w * align, y: y); CTLineDraw(l, c); return w }
// MARK: - Напис і прохід: літери з WallBricks.swift застосунку, числа з WallMasonry.swift
struct Half: Hashable { let c: Int, h: Int }
func ease(_ low: Float, _ high: Float, _ x: Float) -> Float { ss(low, high, x) }
let doorX: Float = 4.15, anchorY: Float = 1.45
let halves: [Half] = (0..<N).flatMap { [Half(c: $0, h: 0), Half(c: $0, h: 1)] }
func halfX(_ q: Half) -> Float { pos[q.c].x + (q.h == 0 ? -0.25 : 0.25) * CW }
func cells(_ text: String, _ at: Float) -> [Half: Float] {
  let wanted = Dictionary(WallFont.bricks(text).map { (SIMD2(Int32($0.column), Int32($0.row)), $0.order) }, uniquingKeysWith: min), middle = Int(((anchorY + 0.5) / CH).rounded()); var out: [Half: Float] = [:]
  for q in halves where abs(halfX(q) - at) < 1.9 && pos[q.c].y < 3.2 { let column = Int(((halfX(q) - at) / (CW / 2)).rounded(.down)) + 1; if let o = wanted[SIMD2(Int32(column), Int32(q.c / COLS - middle))] { out[q] = o } }
  return out }
/// Що і коли набрано: літера за літерою, як у полі застосунку.
let typing: [(Float, String)] = [(2.30, "З"), (2.52, "ЗН"), (2.72, "ЗНО"), (2.94, "ЗНОВ"), (3.30, "ЗНОВ\nП"), (3.50, "ЗНОВ\nПО"), (3.70, "ЗНОВ\nПОВ"), (3.90, "ЗНОВ\nПОВЗ"), (4.20, "ЗНОВ\nПОВЗ?")]
let tKnock: Float = 12.35, tDoor: Float = tKnock + 0.45, tShut: Float = 17.55, HZ: Float = 240
/// Пружина й затримки ті самі, що в `WallMasonry.advance`: рахуємо наперед, бо кадр має бути чистою функцією часу.
let tracks: [Half: [V2]] = {
  var plan: [(Float, [Half: Float], Float)] = typing.map { ($0.0, cells($0.1, 0), 0) }; plan.append((-1, cells("СТУК\nСТУК", doorX), doorX)); plan.append((tKnock, [:], doorX))
  var all = Set<Half>(); for p in plan { all.formUnion(p.1.keys) }; var res: [Half: [V2]] = [:]; let steps = Int(DUR * HZ) + 1
  for q in all { let n = jit[q.c] * (q.h == 0 ? 1 : -1), mine = plan.filter { ($0.2 == 0) == (halfX(q) < 2) }.sorted { $0.0 < $1.0 }; var target: Float = 0, delay: Float = -9, out: Float = 0, speed: Float = 0, glow: Float = 0, next = 0; var tr = [V2](); tr.reserveCapacity(steps)
    for k in -480..<steps { let t = Float(k) / HZ
      while next < mine.count, mine[next].0 <= t { let o = mine[next].1[q], goal: Float = o == nil ? 0 : 0.095 + n.y * 0.008; if (target > 0) != (goal > 0) { target = goal; delay = t + (o.map { min($0, 1) * 0.55 } ?? 0) + abs(n.x) * 0.10 }; next += 1 }
      let aim = t >= delay ? target : (target > 0 ? 0 : out), light: Float = target > 0 && t >= delay ? 0.45 : 0
      speed += ((aim - out) * 210 - speed * 17) / HZ; out += speed / HZ; glow += (light - glow) * 9 / HZ; if k >= 0 { tr.append(V2(max(0, out), glow)) } }
    res[q] = tr }
  return res }()
let doorW: Float = 0.62, doorS: Float = 1.45
let doorCells = (0..<N).filter { let p = pos[$0] - V2(doorX, 0); return (abs(p.x) < doorW && p.y < doorS) || simd_length(V2(p.x, p.y - doorS)) < doorW }
struct Fly { var delay: Float, dur: Float, target: V3, q: simd_quatf, spin: V3, arc: V3 }
var fly: [Int: Fly] = [:]
do {
  let mid = V2(doorX, anchorY), face = V3(0, 0, 1), order = doorCells.sorted { simd_distance(pos[$0], mid) < simd_distance(pos[$1], mid) }
  var frame: [(V3, simd_quatf)] = []
  for ring in 0..<2 { let r = doorW + CH * (0.6 + Float(ring)), round = Int(Float.pi * r / (CW + 0.004))
    for k in 0..<round { let a = Float.pi * (Float(k) + 0.5) / Float(round); frame.append((V3(cos(a) * r, doorS + sin(a) * r, 0.07), simd_quatf(angle: a - .pi / 2, axis: face))) }
    for s in [-1 as Float, 1] { for k in 0..<Int((doorS / CH).rounded(.up)) { frame.append((V3(s * r, (Float(k) + 0.5) * CH, 0.07), simd_quatf(angle: 0, axis: face))) } } }
  frame.sort { $0.0.y < $1.0.y }
  let paving = max(0, order.count - frame.count), across = max(1, Int(doorW * 2 / (CW + 0.004))), flat = simd_quatf(angle: -.pi / 2, axis: V3(1, 0, 0))
  for (k, c) in order.enumerated() { let n = jit[c], d = simd_distance(pos[c], mid)
    if k < paving { let row = k / across, col = k % across, shift: Float = row & 1 == 0 ? 0 : CW / 2
      fly[c] = Fly(delay: 0.05 + d * 0.55 + Float(row) * 0.02 + abs(n.x) * 0.12, dur: 1.05 + n.y * 0.3, target: V3(doorX + (Float(col) - Float(across - 1) / 2) * (CW + 0.004) + shift - CW / 4, 0.022 + n.y * 0.004, 0.06 + (Float(row) + 0.5) * (CH + 0.004)), q: simd_quatf(angle: n.z * 0.06, axis: V3(0, 1, 0)) * flat, spin: simd_normalize(n + V3(0.4, 0.1, 0)), arc: V3(n.x * 0.7, 0.35 + abs(n.y) * 0.4, 0.55 + n.z * 0.4))
    } else { let a = frame[k - paving]; fly[c] = Fly(delay: 0.25 + d * 0.55 + Float(k - paving) * 0.008, dur: 0.9 + n.y * 0.2, target: a.0 + V3(doorX, 0, 0) + n * 0.004, q: a.1, spin: simd_normalize(n + V3(0, 0, 0.6)), arc: V3(a.0.x * 0.3, 0.12, 0.5 + n.x * 0.3)) } }
}

// MARK: - Розкадровка (усе — чиста функція часу)
let flatView = args["flat"] != nil
struct Pose { var camPos = V3(), camTgt = V3(), mode: Float = 0, ph = V3(0, 0, 1), tilt = V3(), cells: [V2] = [], plain: [V2] = [], out: [Float] = [], door: Float = -1, ui = V4(0, 0, 0, 0), press = V4(0, 0, -1, 0), focus: Float = 5, last: Float = 0, room = false }
let tDive: Float = 12.75, tPull: Float = 18.35, tDrop: Float = 19.45
/// Екрани застосунку (assets/ui/NN.png) за часом появи.
let screens: [(Float, Int)] = [(0, 0)] + typing.enumerated().map { ($0.element.0 - 0.02, $0.offset + 1) } + [(4.95, 10), (6.15, 11), (10.15, 12)]
let presses: [(Float, V2)] = [(1.75, V2(0.50, 0.764)), (4.80, V2(0.88, 0.555)), (5.95, V2(0.50, 0.895)), (tKnock - 0.12, V2(0.50, 0.909))]
/// `--events 1`: коли що рухається (для звуку): вид, секунда, x, сила.
if args["events"] != nil {
  for (q, tr) in tracks { var was = false; for (k, v) in tr.enumerated() { let on = v.x > 0.05; if on != was, k > 0 { print(on ? "out" : "in", Float(k) / HZ, halfX(q), 1) }; was = on } }
  for (c, f) in fly { print("fly", tDoor + f.delay, pos[c].x, 1); print("land", tDoor + f.delay + f.dur, f.target.x, f.target.y < 0.05 ? 1 : 0.5)
    print("lift", tShut + (3 - f.delay - f.dur) / 2.2, f.target.x, 0.5); print("home", tShut + (3 - f.delay) / 2.2, pos[c].x, 1) }
  for c in 0..<N where !winOpen[c] && abs(pos[c].x) < 1.1 && pos[c].y < 2.9 { print("wave", 0.1 + simd_distance(pos[c], V2(0, anchorY)) / 1.9, pos[c].x, 1) }
  exit(0)
}
func pose(_ t: Float) -> Pose {
  var p = Pose()
  p.camPos = key(t, [(0, V3(0.55, 1.60, 5.15)), (2.2, V3(0.04, 1.60, 4.50)), (7.2, V3(0, 1.60, 4.32)), (9.2, V3(-0.25, 1.60, 4.42)), (11.3, V3(doorX, 1.60, 4.45)), (12.6, V3(doorX, 1.58, 4.35)), (15.6, V3(doorX + 0.02, 1.40, 3.35)), (17.5, V3(doorX, 1.40, 3.25)), (19.3, V3(doorX, 1.58, 4.45)), (21.4, V3(doorX, 1.80, 3.05))])
  p.camTgt = key(t, [(0, V3(0.10, 1.86, 0)), (2.2, V3(0, 1.80, 0)), (7.2, V3(0, 1.80, 0)), (9.2, V3(-0.30, 1.80, 0)), (11.3, V3(doorX, 1.78, 0)), (12.6, V3(doorX, 1.70, 0)), (15.6, V3(doorX, 1.18, -0.6)), (17.5, V3(doorX, 1.18, -0.6)), (19.3, V3(doorX, 1.78, 0)), (21.4, V3(doorX, 1.92, 0))])
  let amp: Float = 0.013 * key(t, [(0, 1), (14, 0.6), (18, 1), (21.4, 0.4)])
  p.camPos += V3(wob(t, 0), wob(t, 2.2), wob(t, 4.1)) * amp; p.camTgt += V3(wob(t, 1.3), wob(t, 3.2), 0) * amp * 1.4
  p.focus = simd_distance(p.camPos, V3(p.camPos.x, 1.9, 0))
  let down: Float = -0.135
  if t < tDive + 1 { let rise = 1 - sm(-0.75, 0.95, t), z = lerp(1, 0.33, pow(clamp01((t - tDive) / 0.95), 2.2)); p.mode = z < 0.40 ? 2 : 1
    p.ph = V3(key(t, [(0, 0.05), (2.0, 0), (7.3, 0), (8.5, 0.215), (9.3, 0.215), (11.0, 0)]) + wob(t, 7) * 0.006, down - rise * 0.55 + wob(t, 9) * 0.006 - down * sm(tDive, tDive + 0.8, t), z)
    p.tilt = V3(-0.10 * rise - 0.03 + wob(t, 5) * 0.022, key(t, [(0, 0.12), (2.0, 0.02), (7.3, 0.02), (8.5, -0.16), (9.3, -0.16), (11.0, 0)]) + wob(t, 6) * 0.022, key(t, [(0, 0.06), (2.0, 0), (7.3, 0), (8.5, 0.035), (9.3, 0.035), (11.0, 0)]) + wob(t, 8) * 0.009) * (1 - sm(tDive - 0.2, tDive + 0.5, t))
  } else if t < tPull { p.mode = 2 } else { let u = t - tPull, z = lerp(1, 0.33, pow(clamp01(1 - u / 0.8), 2.2)); p.mode = z < 0.40 ? 2 : 1; let drop = pow(clamp01((t - tDrop) / 0.75), 2.2); if drop >= 1 { p.mode = 0 }
    p.ph = V3(0, down * sm(tPull + 0.1, tPull + 0.9, t) - drop * 1.45, z); p.tilt = V3(-0.03 - drop * 0.5, 0.05 * drop, 0.10 * drop) }
  // екран застосунку: сусідні стани міняються коротким напливом
  let k = screens.lastIndex { $0.0 <= t } ?? 0, a = Float(screens[max(0, k - 1)].1), b = Float(screens[k].1), fade: Float = b >= 1 && b <= 9 && a >= 1 ? 0.04 : 0.22
  p.ui = V4(a, b, ss(0, fade, t - screens[k].0), ss(0.9, 1.3, t) * (1 - ss(tKnock, tKnock + 0.25, t)))
  if let q = presses.last(where: { t >= $0.0 && t < $0.0 + 0.5 }) { p.press = V4(q.1.x, q.1.y, (t - q.0) / 0.5, 0) }
  // стіна
  let wave = t - 0.1, scale = HZ, at = min(Int(DUR * HZ), Int(t * scale)), clock: Float = t < tShut ? min(5, t - tDoor) : max(0, 3.0 - (t - tShut) * 2.2); p.door = clock; p.room = clock > 0
  p.cells = [V2](repeating: .zero, count: N); p.out = [Float](repeating: 0, count: 2 * N)
  for c in 0..<N { let q = pos[c]; var g: Float = 0; if winOpen[c] { p.cells[c].y = 1; continue }
    if wave > 0, wave < 2.4, abs(q.x) < 4 { let away = simd_distance(q, V2(0, anchorY)) - wave * 1.9, crest = exp(-away * away / 0.035) * (1 - ease(1.4, 2.4, wave)); p.out[2 * c] = crest * 0.05; p.out[2 * c + 1] = crest * 0.05; g = crest }
    for h in 0..<2 { if let tr = tracks[Half(c: c, h: h)] { let v = tr[max(0, at)]; p.out[2 * c + h] += v.x } }
    p.cells[c].x = min(g, 1) }
  if clock > 0 { for c in doorCells { let f = fly[c]!; if clock > f.delay + 0.08 { p.cells[c].y = 1 } else { p.cells[c].x = max(p.cells[c].x, ss(0, 0.25, clock)) } } }
  // остання цеглина: вже без телефона
  p.plain = winOpen.map { V2(0, $0 ? 1 : 0) }; p.last = 0.075 * ss(20.45, 21.15, t) + 0.0014 * (t > 20.45 && t < 21.15 ? sin(t * 90) : 0); if p.last > 0 { p.plain[lastBrick].x = 1.1 * ss(20.5, 21.0, t) }
  return p
}
let lastBrick = (0..<N).min { simd_distance(pos[$0], V2(doorX, 1.93)) < simd_distance(pos[$1], V2(doorX, 1.93)) }!

// MARK: - Інтерфейс: справжні екрани застосунку на прозорому тлі
let UIW = 1206, UIH = 2622
func uiTexture() -> MTLTexture { let files = (0...12).map { here.appendingPathComponent(String(format: "../assets/ui/%02d.png", $0)) }
  let d = MTLTextureDescriptor(); d.textureType = .type2DArray; d.pixelFormat = .rgba8Unorm; d.width = UIW; d.height = UIH; d.arrayLength = files.count; d.usage = .shaderRead; d.storageMode = .shared; let t = dev.makeTexture(descriptor: d)!
  for (k, f) in files.enumerated() { guard let q = CGImageSourceCreateWithURL(f as CFURL, nil), let i = CGImageSourceCreateImageAtIndex(q, 0, nil) else { fatalError("нема екрана \(f.path)") }; let b = bitmap(UIW, UIH) { $0.draw(i, in: CGRect(x: 0, y: 0, width: UIW, height: UIH)) }; t.replace(region: MTLRegionMake2D(0, 0, UIW, UIH), mipmapLevel: 0, slice: k, withBytes: b, bytesPerRow: UIW * 4, bytesPerImage: 0) }
  return t }

// MARK: - Metal
let dev = MTLCreateSystemDefaultDevice()!, queue = dev.makeCommandQueue()!
let lib = try! dev.makeLibrary(source: String(contentsOf: here.appendingPathComponent("scene.metal"), encoding: .utf8), options: nil)
func pipe(_ n: String) -> MTLComputePipelineState { try! dev.makeComputePipelineState(function: lib.makeFunction(name: n)!) }
let pRender = pipe("render"), pResolve = pipe("resolve"), pAtrous = pipe("atrous"), pRemod = pipe("remod"), pFinish = pipe("finish")
let NB = 10; var meshes = (0..<NB).map { brickMesh(Float($0) * 1.37 + 0.2) } + (0..<NB).map { brickMesh(Float($0) * 1.37 + 0.2, (BW - 0.012) / 2) }; meshes.append(roomMesh()); meshes.append(streetMesh())
do { var m = Mesh(); for (c, h, _) in windows { m.quad(V3(c.x - h.x, c.y - h.y, -0.17), V3(c.x + h.x, c.y - h.y, -0.17), V3(c.x + h.x, c.y + h.y, -0.17), V3(c.x - h.x, c.y + h.y, -0.17), V3(0, 0, 1), Mt.pane) }; meshes.append(m) }
var allV: [Vtx] = [], allI: [UInt32] = [], info: [SIMD2<UInt32>] = []
for m in meshes { info.append(SIMD2(UInt32(allI.count), UInt32(allV.count))); allV += m.v; allI += m.i }
func buf<T>(_ a: [T]) -> MTLBuffer { dev.makeBuffer(bytes: a, length: max(16, MemoryLayout<T>.stride * a.count), options: .storageModeShared)! }
let vB = buf(allV), iB = buf(allI), mB = buf(info)
func build(_ d: MTLAccelerationStructureDescriptor) -> MTLAccelerationStructure { let s = dev.accelerationStructureSizes(descriptor: d), a = dev.makeAccelerationStructure(size: s.accelerationStructureSize)!, sc = dev.makeBuffer(length: max(16, s.buildScratchBufferSize), options: .storageModePrivate)!; let cb = queue.makeCommandBuffer()!, e = cb.makeAccelerationStructureCommandEncoder()!; e.build(accelerationStructure: a, descriptor: d, scratchBuffer: sc, scratchBufferOffset: 0); e.endEncoding(); cb.commit(); cb.waitUntilCompleted(); return a }
let blas: [MTLAccelerationStructure] = meshes.indices.map { k in let g = MTLAccelerationStructureTriangleGeometryDescriptor(); g.vertexBuffer = vB; g.vertexBufferOffset = Int(info[k].y) * MemoryLayout<Vtx>.stride; g.vertexStride = MemoryLayout<Vtx>.stride; g.vertexFormat = .float3; g.indexBuffer = iB; g.indexBufferOffset = Int(info[k].x) * 4; g.indexType = .uint32; g.triangleCount = meshes[k].i.count / 3; g.opaque = true; let d = MTLPrimitiveAccelerationStructureDescriptor(); d.geometryDescriptors = [g]; return build(d) }
struct Inst { var c0: V4, c1: V4, c2: V4, c3: V4; var mesh: UInt32, mat: UInt32; var seed: Float, wet: Float }
final class TLAS { let cap = N + 4096; let desc: MTLBuffer, inst: MTLBuffer; var count = 0; var a: MTLAccelerationStructure?; var scratch: MTLBuffer?; let d = MTLInstanceAccelerationStructureDescriptor()
  init() { desc = dev.makeBuffer(length: cap * MemoryLayout<MTLAccelerationStructureInstanceDescriptor>.stride, options: .storageModeShared)!; inst = dev.makeBuffer(length: cap * MemoryLayout<Inst>.stride, options: .storageModeShared)! }
  func add(_ m: simd_float4x4, _ mesh: Int, _ mat: UInt32, _ seed: Float, _ gain: Float = 0) { let q = desc.contents().assumingMemoryBound(to: MTLAccelerationStructureInstanceDescriptor.self), i = inst.contents().assumingMemoryBound(to: Inst.self); var e = MTLAccelerationStructureInstanceDescriptor(); func pk(_ v: V4) -> MTLPackedFloat3 { MTLPackedFloat3Make(v.x, v.y, v.z) }; e.transformationMatrix = MTLPackedFloat4x3(columns: (pk(m[0]), pk(m[1]), pk(m[2]), pk(m[3]))); e.options = .opaque; e.mask = 0xFF; e.accelerationStructureIndex = UInt32(mesh); q[count] = e; i[count] = Inst(c0: m[0], c1: m[1], c2: m[2], c3: m[3], mesh: UInt32(mesh), mat: mat, seed: seed, wet: gain); count += 1 }
  func commit() { d.instancedAccelerationStructures = blas; d.instanceCount = count; d.instanceDescriptorBuffer = desc; let s = dev.accelerationStructureSizes(descriptor: d); if a == nil || a!.size < s.accelerationStructureSize { a = dev.makeAccelerationStructure(size: s.accelerationStructureSize + 65536)! }; if scratch == nil || scratch!.length < s.buildScratchBufferSize { scratch = dev.makeBuffer(length: s.buildScratchBufferSize + 65536, options: .storageModePrivate)! }; let cb = queue.makeCommandBuffer()!, e = cb.makeAccelerationStructureCommandEncoder()!; e.useResources(blas, usage: .read); e.build(accelerationStructure: a!, descriptor: d, scratchBuffer: scratch!, scratchBufferOffset: 0); e.endEncoding(); cb.commit(); cb.waitUntilCompleted(); if let er = cb.error { fatalError("\(er)") } } }
let id4 = matrix_identity_float4x4
func place(_ c: Int, _ z: Float) -> simd_float4x4 { let j = jit[c]; let q = simd_quatf(angle: j.x * 0.022, axis: V3(0, 0, 1)) * simd_quatf(angle: j.y * 0.018, axis: V3(0, 1, 0)); var m = simd_float4x4(q); m[3] = V4(pos[c].x + j.x * 0.003, pos[c].y + j.z * 0.002, z + j.z * 0.006, 1); return m }
func fill(_ T: TLAS, _ p: Pose, alive: Bool) { T.count = 0
  for c in 0..<N where !winOpen[c] {
    if alive, p.door > 0, let f = fly[c], p.door > f.delay { let u = min(1, (p.door - f.delay) / f.dur), e = ease(0.08, 1, u); var q3 = mix3(V3(pos[c].x, pos[c].y, 0.24 * ease(0, 0.22, u)), f.target, e) + f.arc * sin(e * .pi) * 0.8; q3.y = max(q3.y, 0.02)
      var m = simd_float4x4(simd_slerp(simd_quatf(angle: 0, axis: V3(0, 0, 1)), f.q, e) * simd_quatf(angle: 2 * .pi * e, axis: f.spin)); m[3] = V4(q3, 1); T.add(m, c % NB, 0, seeds[c]); continue }
    // Літера бере півцеглини: тоді цеглину малюємо двома половинками, кожна зі своїм висувом.
    if alive, abs(p.out[2 * c] - p.out[2 * c + 1]) > 0.0008 || p.out[2 * c] > 0.06 { for h in 0..<2 { var m = place(c, p.out[2 * c + h]); m[3] += m[0] * (h == 0 ? -0.25 : 0.25) * CW; T.add(m, NB + (c + h * 3) % NB, 0, seeds[c] + Float(h) * 0.13, ss(0.01, 0.07, p.out[2 * c + h]) * arg("gain", 0.62)) }; continue }
    T.add(place(c, alive ? p.out[2 * c] : (c == lastBrick ? p.last : 0)), c % NB, 0, seeds[c]) }
  T.add(id4, 2 * NB + 1, 99, 0.5); T.add(id4, 2 * NB + 2, 99, 0.9); if alive && p.room { var m = id4; m[3].x = doorX; T.add(m, 2 * NB, 99, 0.4) }; T.commit() }
func tex(_ f: MTLPixelFormat, _ w: Int, _ h: Int, _ u: MTLTextureUsage = [.shaderRead, .shaderWrite], shared: Bool = false) -> MTLTexture { let d = MTLTextureDescriptor.texture2DDescriptor(pixelFormat: f, width: w, height: h, mipmapped: false); d.usage = u; d.storageMode = shared ? .shared : .private; return dev.makeTexture(descriptor: d)! }
func upload(_ b: [UInt8], _ w: Int, _ h: Int) -> MTLTexture { let t = tex(.rgba8Unorm, w, h, .shaderRead, shared: true); t.replace(region: MTLRegionMake2D(0, 0, w, h), mipmapLevel: 0, withBytes: b, bytesPerRow: w * 4); return t }
let noiseT: MTLTexture = { let d = MTLTextureDescriptor(); d.textureType = .type3D; d.pixelFormat = .r16Unorm; d.width = 64; d.height = 64; d.depth = 64; d.usage = .shaderRead; d.storageMode = .shared; let t = dev.makeTexture(descriptor: d)!; var g = Rand(s: 5); let b = (0..<262144).map { _ in UInt16(g.next() * 65535) }; t.replace(region: MTLRegionMake3D(0, 0, 0, 64, 64, 64), mipmapLevel: 0, slice: 0, withBytes: b, bytesPerRow: 128, bytesPerImage: 8192); return t }()
let tk1 = upload([0, 0, 0, 0], 1, 1), tk2 = tk1, chipT = uiTexture()
let F32 = MTLPixelFormat.rgba32Float; let acc = tex(F32, W, Ht), alb = tex(F32, W, Ht), nrm = tex(F32, W, Ht), dirT = tex(F32, W, Ht), ping = tex(F32, W, Ht), pong = tex(F32, W, Ht), hdr = tex(.rgba16Float, W, Ht), b1 = tex(.rgba16Float, W, Ht), b2 = tex(.rgba16Float, W, Ht), b3 = tex(.rgba16Float, W, Ht), ldr = tex(.rgba8Unorm, W, Ht, [.shaderWrite, .shaderRead], shared: true)
let sc = Float(W) / 1080, bl1 = MPSImageGaussianBlur(device: dev, sigma: 5 * sc), bl2 = MPSImageGaussianBlur(device: dev, sigma: 22 * sc), bl3 = MPSImageGaussianBlur(device: dev, sigma: 80 * sc); for b in [bl1, bl2, bl3] { b.edgeMode = .clamp }
let A = TLAS(), B = TLAS(); var aStamp: Float = -1

func uniforms(_ p: Pose, _ t: Float, _ f: Int, _ base: Int, _ spp: Int, _ gA: Int, _ gB: Int) -> [V4] {
  let fw = simd_normalize(p.camTgt - p.camPos), r = simd_normalize(simd_cross(fw, V3(0, 1, 0))), up = simd_cross(r, fw); let tw = tan(Float(21) * .pi / 180), th = tw * 16 / 9
  if flatView { return uniforms0(p, t, f, base, spp, gA, gB) }
  return uniforms1(p, t, f, base, spp, gA, gB, fw, r, up, tw, th)
}
func uniforms1(_ p: Pose, _ t: Float, _ f: Int, _ base: Int, _ spp: Int, _ gA: Int, _ gB: Int, _ fw: V3, _ r: V3, _ up: V3, _ tw: Float, _ th: Float) -> [V4] {
  let q = simd_quatf(angle: p.tilt.z, axis: V3(0, 0, 1)) * simd_quatf(angle: p.tilt.y, axis: V3(0, 1, 0)) * simd_quatf(angle: p.tilt.x, axis: V3(1, 0, 0)); let hw: Float = 0.236, hh = hw * 2.174
  var u: [V4] = [V4(p.camPos, tw), V4(r, th), V4(up, 0.0016), V4(fw, p.focus)]
  u += [V4(p.ph, p.mode), V4(q.act(V3(1, 0, 0)), hw), V4(q.act(V3(0, 1, 0)), hh), V4(q.act(V3(0, 0, 1)), hw * 0.30)]
  u += [V4(lampPos + V3(0, 0.055, 0), 0.055), V4(V3(1.0, 0.64, 0.34) * arg("lamp", 2600), 0), V4(X0, CW, CH, Float(COLS)), V4(Float(ROWS), arg("glow", 1.2), Float(gA), Float(gB))]
  for x in bulbX { u.append(V4(x + doorX, 1.955, -1.45, 0.038)) }; let on = p.room ? 1 as Float : 0; u.append(V4(V3(1.0, 0.72, 0.44) * arg("bulb", 1900), on))
  u += [V4(0, 0, 0, 0), V4(1, 0, 0, 1), V4(0, 1, 0, 1)]; let sky = arg("sky", 2.6)
  u += [V4(t, Float(f), Float(spp), Float(base)), V4(Float(W), Float(Ht), 0.5 / FPS / Float(SUB), 0), V4(p.press.x, p.press.y, p.press.z, arg("exp", 1.9)), V4(0.15, 0.27, 0.56, 0) * sky, V4(0.44, 0.47, 0.62, 0) * sky]
  u += [V4(lamp2Pos + V3(0, 0.055, 0), 0.055), p.ui]
  return u
}
func uniforms0(_ p: Pose, _ t: Float, _ f: Int, _ base: Int, _ spp: Int, _ gA: Int, _ gB: Int) -> [V4] { var q = p; q.mode = 0; q.camPos = V3(0, 3.02, 80); q.focus = 80; let tw: Float = 1.7 / 80; return uniforms1(q, t, f, base, spp, gA, gB, V3(0, 0, -1), V3(1, 0, 0), V3(0, 1, 0), tw, tw * 16 / 9) }
func run(_ body: (MTLCommandBuffer) -> Void) { let cb = queue.makeCommandBuffer()!; body(cb); cb.commit(); cb.waitUntilCompleted(); if let e = cb.error { fatalError("GPU: \(e)") } }
func pass(_ cb: MTLCommandBuffer, _ p: MTLComputePipelineState, _ tx: [MTLTexture], _ k: V4 = .zero, _ u: [V4]? = nil) { let e = cb.makeComputeCommandEncoder()!; e.setComputePipelineState(p); for (i, t) in tx.enumerated() { e.setTexture(t, index: i) }; if let u { e.setBytes(u, length: u.count * 16, index: 0) } else { var kk = k; e.setBytes(&kk, length: 16, index: 0) }; e.dispatchThreads(MTLSize(width: W, height: Ht, depth: 1), threadsPerThreadgroup: MTLSize(width: 8, height: 8, depth: 1)); e.endEncoding() }
let clr: MTLRenderPassDescriptor = { let d = MTLRenderPassDescriptor(); return d }(); _ = clr
let zero = dev.makeBuffer(length: W * Ht * 16, options: .storageModePrivate)!
run { cb in let e = cb.makeBlitCommandEncoder()!; e.fill(buffer: zero, range: 0..<zero.length, value: 0); e.endEncoding() }

for f in frames { autoreleasepool {
  let url = outDir.appendingPathComponent(String(format: "f%04d.png", f)); if args["skip"] != nil, FileManager.default.fileExists(atPath: url.path) { return }
  let t0 = Date(); run { cb in let e = cb.makeBlitCommandEncoder()!; for t in [acc, alb, nrm, dirT] { e.copy(from: zero, sourceOffset: 0, sourceBytesPerRow: W * 16, sourceBytesPerImage: W * Ht * 16, sourceSize: MTLSize(width: W, height: Ht, depth: 1), to: t, destinationSlice: 0, destinationLevel: 0, destinationOrigin: MTLOrigin(x: 0, y: 0, z: 0)) }; e.endEncoding() }
  var last: [V4] = []; let per = max(1, SPP / SUB)
  for s in 0..<SUB { let t = (Float(f) + (Float(s) + 0.5) / Float(SUB) * 0.5) / FPS, p = pose(t); fill(B, p, alive: true); if aStamp != p.last { fill(A, p, alive: false); aStamp = p.last }
    let lA = (0..<N).filter { p.plain[$0].x > 0.01 && p.plain[$0].y < 0.5 }.map(UInt32.init), lB = (0..<N).filter { p.cells[$0].x > 0.01 && p.cells[$0].y < 0.5 }.map(UInt32.init); let cA = buf(p.plain), cB = buf(p.cells), bA = buf(lA + [0]), bB = buf(lB + [0]); var done = 0
    while done < per { let n = min(4, per - done); let u = uniforms(p, t, f, s * per + done, n, lA.count, lB.count); last = u
      run { cb in let e = cb.makeComputeCommandEncoder()!; e.setComputePipelineState(pRender); e.setBytes(u, length: u.count * 16, index: 0); for (i, b) in [cA, cB, bA, bB, A.inst, B.inst, vB, iB, mB].enumerated() { e.setBuffer(b, offset: 0, index: i + 1) }; e.setAccelerationStructure(A.a!, bufferIndex: 10); e.setAccelerationStructure(B.a!, bufferIndex: 11); e.useResources(blas, usage: .read); for (i, x) in [noiseT, tk1, tk2, acc, alb, nrm, dirT].enumerated() { e.setTexture(x, index: i) }; e.dispatchThreads(MTLSize(width: W, height: Ht, depth: 1), threadsPerThreadgroup: MTLSize(width: 8, height: 8, depth: 1)); e.endEncoding() }; done += n } }
  let n = Float(per * SUB); run { cb in pass(cb, pResolve, [acc, alb, nrm, ping], V4(n, 0, 0, 0)); let it = Int(arg("den", 3)); for k in 0..<it { pass(cb, pAtrous, k % 2 == 0 ? [ping, alb, nrm, pong] : [pong, alb, nrm, ping], V4(Float(1 << k), arg("sig", 3.0), 0, 0)) }; pass(cb, pRemod, [it % 2 == 1 ? pong : ping, alb, dirT, hdr], V4(n, 0, 0, 0)); bl1.encode(commandBuffer: cb, sourceTexture: hdr, destinationTexture: b1); bl2.encode(commandBuffer: cb, sourceTexture: hdr, destinationTexture: b2); bl3.encode(commandBuffer: cb, sourceTexture: hdr, destinationTexture: b3); pass(cb, pFinish, [hdr, b1, b2, b3, chipT, ldr], .zero, last) }
  var px = [UInt8](repeating: 255, count: W * Ht * 4); ldr.getBytes(&px, bytesPerRow: W * 4, from: MTLRegionMake2D(0, 0, W, Ht), mipmapLevel: 0); for i in stride(from: 3, to: px.count, by: 4) { px[i] = 255 }
  let img = px.withUnsafeMutableBytes { CGContext(data: $0.baseAddress, width: W, height: Ht, bitsPerComponent: 8, bytesPerRow: W * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!.makeImage()! }; let d = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil)!; CGImageDestinationAddImage(d, img, nil); CGImageDestinationFinalize(d)
  print(String(format: "f%04d %.2fs", f, Date().timeIntervalSince(t0))); fflush(stdout) } }
