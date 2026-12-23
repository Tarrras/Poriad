import CoreGraphics
import Foundation
import simd

/// Світло на справжній стіні. Осі — стіни: x праворуч, y вгору, z до людини.
struct WallLight {
    var toSun: SIMD3<Float>
    /// Яка частка світла на стіні пряма. Решта розсіяна.
    var direct: Float
    /// Наскільки розпливається край тіні на метр відстані.
    var soft: Float
    /// 1 — ніч, 0 — день: удень світла з кімнати на вулиці не видно.
    var night: Float

    static let cloudy = WallLight(toSun: simd_normalize([-0.15, 0.80, 0.58]), direct: 0.35, soft: 0.9, night: 0)

    /// `exposure` — EV100 кадру. Сонце на стіні лише тоді, коли воно перед нею і камера справді бачить сонячну яскравість.
    init(sun: SIMD3<Float>, exposure: Float) {
        self = .cloudy
        night = 1 - simd_smoothstep(4.5, 9, exposure)
        if night > 0.5 { direct = 0.5; soft = 0.45 }
        guard sun.z > 0.08, sun.y > 0.03, exposure > 13.2 else { return }
        toSun = sun
        direct = sun.z / (sun.z + 0.25)
        soft = 0.03
    }

    private init(toSun: SIMD3<Float>, direct: Float, soft: Float, night: Float) {
        self.toSun = toSun
        self.direct = direct
        self.soft = soft
        self.night = night
    }

    /// Яскравість грані проти самої стіни: лице цеглини, що стоїть на місці, — рівно 1.
    func on(_ normal: SIMD3<Float>) -> Float {
        let straight = min(2.2, max(0, simd_dot(normal, toSun)) / max(toSun.z, 0.2))
        return direct * straight + (1 - direct) * (0.85 + 0.40 * normal.y + 0.15 * normal.z)
    }

    /// Азимут від півночі за годинниковою й висота сонця, радіани. Точність — частки градуса.
    static func sun(_ date: Date, latitude: Double, longitude: Double) -> (azimuth: Double, height: Double) {
        let rad = Double.pi / 180, days = date.timeIntervalSince1970 / 86400 + 2440587.5 - 2451545
        let g = (357.529 + 0.98560028 * days) * rad, tilt = 23.439 * rad
        let l = (280.459 + 0.98564736 * days + 1.915 * sin(g) + 0.020 * sin(2 * g)) * rad
        let ascension = atan2(cos(tilt) * sin(l), cos(l)), declination = asin(sin(tilt) * sin(l))
        let hour = ((18.697374558 + 24.06570982441908 * days) * 15 + longitude) * rad - ascension, lat = latitude * rad
        return (
            atan2(-sin(hour), tan(declination) * cos(lat) - sin(lat) * cos(hour)),
            asin(sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(hour))
        )
    }
}
