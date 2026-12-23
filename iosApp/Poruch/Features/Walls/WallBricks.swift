import Foundation
import simd

/// Кладка стіни в її площині: x праворуч, y вгору, метри від точки прив'язки. Парні й непарні ряди мають свій зсув.
struct WallGrid: Codable, Equatable {
    var width: Float
    var height: Float
    var originY: Float
    var evenX: Float
    var oddX: Float
    /// Скільки клітинок напису в одній цеглині.
    var parts: Int
    /// Чи знайдено справжні шви. Ні — стіну ріжемо на звичайну цеглу самі (тиньк, бетон).
    var found: Bool

    static let plain = WallGrid(width: 0.0655, height: 0.077, originY: 0, evenX: 0, oddX: 0.131, parts: 4, found: false)

    func center(row: Int, column: Int) -> SIMD2<Float> {
        SIMD2((row & 1 == 0 ? evenX : oddX) + (Float(column) + 0.5) * width, originY + (Float(row) + 0.5) * height)
    }
}

/// Сірий знімок стіни, вирівняний за її площиною: рядок 0 — верх.
struct WallScan {
    let width: Int
    let height: Int
    let scale: Float
    let pixels: [Float]
    /// Лівий нижній кут знімка в площині стіни.
    let origin: SIMD2<Float>
}

enum WallReader {
    private static let courses: ClosedRange<Float> = 0.055...0.13
    private static let lengths: ClosedRange<Float> = 0.10...0.42
    /// Слабший період — візерунок тиньку, а не шви.
    private static let confidence: Float = 0.22

    static func grid(_ scan: WallScan) -> WallGrid {
        let sharp = highPass(scan, radius: max(2, Int(0.02 * scan.scale)))
        let rows = (0..<scan.height).map { y -> Float in
            var sum: Float = 0
            for x in 0..<scan.width { sum += sharp[y * scan.width + x] }
            return sum / Float(scan.width)
        }
        guard let course = period(rows, courses, scan.scale) else { return .plain }
        // Рядок 0 знімка вгорі, а ряди кладки рахуємо знизу.
        let seam = phase(rows, course.lag)
        let bottom = (Float(scan.height) - seam).truncatingRemainder(dividingBy: course.lag)
        let count = Int((Float(scan.height) - bottom) / course.lag)
        guard count >= 6 else { return .plain }
        let bands = (0..<count).map { row -> [Float] in
            let low = Float(scan.height) - bottom - Float(row + 1) * course.lag, inset = course.lag * 0.25
            let from = max(0, Int(low + inset)), to = min(scan.height, Int(low + course.lag - inset))
            return (0..<scan.width).map { x in
                var sum: Float = 0
                for y in from..<max(from + 1, to) { sum += sharp[min(y, scan.height - 1) * scan.width + x] }
                return sum / Float(max(1, to - from))
            }
        }
        var grid = WallGrid.plain
        grid.height = course.lag / scan.scale
        grid.originY = scan.origin.y + bottom / scan.scale
        grid.found = true
        // Ряди однієї парності мають спільні вертикальні шви: середнє гасить шум і плями на цеглі.
        let halves = (0...1).map { parity -> [Float] in
            let own = bands.enumerated().filter { $0.offset & 1 == parity }.map(\.element)
            return (0..<scan.width).map { x in own.reduce(Float(0)) { $0 + $1[x] } / Float(max(1, own.count)) }
        }
        guard let length = period(halves, lengths, scan.scale) else { return grid }
        let pitch = length.lag / scan.scale, parts = max(1, (pitch / 0.065).rounded())
        grid.width = pitch / parts
        grid.parts = Int(parts)
        grid.evenX = scan.origin.x + phase(halves[0], length.lag) / scan.scale
        grid.oddX = scan.origin.x + phase(halves[1], length.lag) / scan.scale
        return grid
    }

    /// Відхилення від середнього поруч, зі знаком: шов може бути і темніший, і світліший за цеглу.
    private static func highPass(_ scan: WallScan, radius: Int) -> [Float] {
        let w = scan.width, h = scan.height
        var table = [Double](repeating: 0, count: (w + 1) * (h + 1))
        for y in 0..<h {
            var line = 0.0
            for x in 0..<w {
                line += Double(scan.pixels[y * w + x])
                table[(y + 1) * (w + 1) + x + 1] = table[y * (w + 1) + x + 1] + line
            }
        }
        var mean: Float = 0
        var out = [Float](repeating: 0, count: w * h)
        for y in 0..<h {
            let y0 = max(0, y - radius), y1 = min(h, y + radius + 1)
            for x in 0..<w {
                let x0 = max(0, x - radius), x1 = min(w, x + radius + 1)
                let sum = table[y1 * (w + 1) + x1] - table[y0 * (w + 1) + x1] - table[y1 * (w + 1) + x0] + table[y0 * (w + 1) + x0]
                let around = Float(sum) / Float((y1 - y0) * (x1 - x0))
                // Відносно яскравості: край світла ліхтаря не має переважити шви в тіні.
                let value = max(-1, min(1, (scan.pixels[y * w + x] - around) / max(around, 0.02)))
                out[y * w + x] = value
                mean += value
            }
        }
        mean /= Float(w * h)
        return out.map { $0 - mean }
    }

    private static func period(_ line: [Float], _ range: ClosedRange<Float>, _ scale: Float) -> (lag: Float, strength: Float)? {
        period([line], range, scale)
    }

    /// Період за автокореляцією, усередненою по лініях; вершина уточнена параболою.
    private static func period(_ lines: [[Float]], _ range: ClosedRange<Float>, _ scale: Float) -> (lag: Float, strength: Float)? {
        let low = max(2, Int(range.lowerBound * scale)), high = Int(range.upperBound * scale)
        guard let size = lines.first?.count, high + 2 < size / 2 else { return nil }
        var score = [Float](repeating: 0, count: high + 2)
        var energy: Float = 1e-9
        for raw in lines {
            let mean = raw.reduce(0, +) / Float(size), line = raw.map { $0 - mean }
            energy += line.reduce(0) { $0 + $1 * $1 } / Float(size)
            for lag in (low - 1)...(high + 1) {
                var sum: Float = 0
                for i in 0..<(size - lag) { sum += line[i] * line[i + lag] }
                score[lag] += sum / Float(size - lag)
            }
        }
        let peaks = (low...high).filter { score[$0] > score[$0 - 1] && score[$0] >= score[$0 + 1] }
        guard let top = peaks.max(by: { score[$0] < score[$1] }), score[top] / energy > confidence else { return nil }
        // Подвоєний період такий самий гострий: беремо найменший із майже рівних.
        let best = peaks.first { score[$0] > score[top] * 0.8 } ?? top
        let a = score[best - 1], b = score[best], c = score[best + 1], bend = a - 2 * b + c
        var lag = Float(best) + (abs(bend) > 1e-9 ? 0.5 * (a - c) / bend : 0)
        // Довгий хід уточнює крок: похибка на одному періоді накопичилась би через усю стіну.
        let folds = min(12, size / 2 / max(1, best))
        if folds > 2 {
            let candidates = stride(from: lag - 0.6, through: lag + 0.6, by: 0.05)
            lag = candidates.max { fold(lines, $0) < fold(lines, $1) } ?? lag
        }
        return (lag, score[best] / energy)
    }

    /// Наскільки гостро лінії складаються з цим кроком.
    private static func fold(_ lines: [[Float]], _ lag: Float) -> Float {
        lines.reduce(0) { total, line in
            let bins = histogram(line, lag)
            return total + bins.reduce(0) { $0 + $1 * $1 }
        }
    }

    private static func histogram(_ line: [Float], _ lag: Float) -> [Float] {
        let size = 24
        var bins = [Float](repeating: 0, count: size), hits = [Float](repeating: 1e-6, count: size)
        for (i, value) in line.enumerated() {
            let place = (Float(i) + 0.5) / lag, bin = min(size - 1, Int((place - place.rounded(.down)) * Float(size)))
            bins[bin] += value
            hits[bin] += 1
        }
        return zip(bins, hits).map { $0 / $1 }
    }

    /// Де в межах кроку лежить шов. Він вужчий за цеглину, тож відхиляється від середнього сильніше за неї.
    private static func phase(_ line: [Float], _ lag: Float) -> Float {
        let bins = histogram(line, lag), size = bins.count
        let mean = bins.reduce(0, +) / Float(size)
        let smooth = (0..<size).map { (bins[($0 + size - 1) % size] + 2 * bins[$0] + bins[($0 + 1) % size]) / 4 - mean }
        let top = smooth.indices.max { abs(smooth[$0]) < abs(smooth[$1]) } ?? 0
        var weight: Float = 1e-9, shift: Float = 0
        for step in -3...3 {
            let value = max(0, smooth[(top + step + size) % size] * (smooth[top] < 0 ? -1 : 1))
            weight += value
            shift += value * Float(step)
        }
        return (Float(top) + 0.5 + shift / weight) / Float(size) * lag
    }
}

/// Літера з цеглин: 5 цеглин завширшки, 7 рядів заввишки.
enum WallFont {
    static let columns = 5, rows = 7
    private static let glyphs: [Character: [UInt8]] = [
        "А": [14, 17, 17, 31, 17, 17, 17], "Б": [31, 16, 16, 30, 17, 17, 30], "В": [30, 17, 17, 30, 17, 17, 30],
        "Г": [31, 16, 16, 16, 16, 16, 16], "Ґ": [1, 31, 16, 16, 16, 16, 16], "Д": [6, 10, 10, 10, 10, 31, 17],
        "Е": [31, 16, 16, 30, 16, 16, 31], "Є": [14, 17, 16, 28, 16, 17, 14], "Ж": [21, 21, 21, 14, 21, 21, 21],
        "З": [30, 1, 1, 14, 1, 1, 30], "И": [17, 17, 19, 21, 25, 17, 17], "І": [14, 4, 4, 4, 4, 4, 14],
        "Ї": [10, 0, 14, 4, 4, 4, 14], "Й": [14, 0, 17, 19, 21, 25, 17], "К": [17, 18, 20, 24, 20, 18, 17],
        "Л": [15, 9, 9, 9, 9, 9, 17], "М": [17, 27, 21, 21, 17, 17, 17], "Н": [17, 17, 17, 31, 17, 17, 17],
        "О": [14, 17, 17, 17, 17, 17, 14], "П": [31, 17, 17, 17, 17, 17, 17], "Р": [30, 17, 17, 30, 16, 16, 16],
        "С": [14, 17, 16, 16, 16, 17, 14], "Т": [31, 4, 4, 4, 4, 4, 4], "У": [17, 17, 17, 15, 1, 1, 14],
        "Ф": [4, 14, 21, 21, 21, 14, 4], "Х": [17, 17, 10, 4, 10, 17, 17], "Ц": [18, 18, 18, 18, 18, 31, 1],
        "Ч": [17, 17, 17, 15, 1, 1, 1], "Ш": [21, 21, 21, 21, 21, 21, 31], "Щ": [21, 21, 21, 21, 21, 31, 1],
        "Ь": [16, 16, 16, 30, 17, 17, 30], "Ю": [18, 21, 21, 29, 21, 21, 18], "Я": [15, 17, 17, 15, 5, 9, 17],
        "D": [30, 17, 17, 17, 17, 17, 30], "F": [31, 16, 16, 30, 16, 16, 16], "G": [14, 17, 16, 23, 17, 17, 14],
        "J": [7, 2, 2, 2, 2, 18, 12], "L": [16, 16, 16, 16, 16, 16, 31], "N": [17, 25, 21, 19, 17, 17, 17],
        "Q": [14, 17, 17, 17, 21, 18, 13], "R": [30, 17, 17, 30, 20, 18, 17], "S": [15, 16, 16, 14, 1, 1, 30],
        "U": [17, 17, 17, 17, 17, 17, 14], "V": [17, 17, 17, 17, 17, 10, 4], "W": [17, 17, 17, 21, 21, 27, 17],
        "Y": [17, 17, 10, 4, 4, 4, 4], "Z": [31, 1, 2, 4, 8, 16, 31],
        "0": [14, 17, 19, 21, 25, 17, 14], "1": [4, 12, 4, 4, 4, 4, 14], "2": [14, 17, 1, 6, 8, 16, 31],
        "3": [31, 2, 4, 2, 1, 17, 14], "4": [2, 6, 10, 18, 31, 2, 2], "5": [31, 16, 30, 1, 1, 17, 14],
        "6": [6, 8, 16, 30, 17, 17, 14], "7": [31, 1, 2, 4, 8, 8, 8], "8": [14, 17, 17, 14, 17, 17, 14],
        "9": [14, 17, 17, 15, 1, 2, 12],
        ".": [0, 0, 0, 0, 0, 12, 12], ",": [0, 0, 0, 0, 12, 4, 8], "!": [4, 4, 4, 4, 4, 0, 4], "?": [14, 17, 1, 2, 4, 0, 4],
        "+": [0, 4, 4, 31, 4, 4, 0], "-": [0, 0, 0, 31, 0, 0, 0], ":": [0, 12, 12, 0, 12, 12, 0]
    ]
    private static let twins: [Character: Character] = [
        "A": "А", "B": "В", "C": "С", "E": "Е", "H": "Н", "I": "І", "K": "К", "M": "М", "O": "О", "P": "Р", "T": "Т", "X": "Х"
    ]

    /// Літера без зайвої середини: «О» чи «Н» читаються й у чотири клітинки, а напис має влізти в екран зблизька.
    private static func columns(of letter: Character) -> [[Bool]] {
        guard letter != " ", let glyph = glyphs[twins[letter] ?? letter] else { return Array(repeating: Array(repeating: false, count: rows), count: 2) }
        var all = (0..<columns).map { x in glyph.map { $0 >> UInt8(columns - 1 - x) & 1 == 1 } }
        while let last = all.last, !last.contains(true) { all.removeLast() }
        while let first = all.first, !first.contains(true) { all.removeFirst() }
        if all.count == columns, all[2] == all[1] || all[2] == all[3] { all.remove(at: 2) }
        return all
    }

    /// Цеглини напису відносно його середини: стовпчик, ряд знизу і порядок появи 0…1.
    static func bricks(_ text: String) -> [(column: Int, row: Int, order: Float)] {
        let gap = [Bool](repeating: false, count: rows)
        let lines: [[[Bool]]] = text.split(separator: "\n", omittingEmptySubsequences: true).map { line in
            line.flatMap { columns(of: $0) + [gap] }
        }
        let tall = lines.count * (rows + 2) - 2, widest = Float(max(1, lines.map(\.count).max() ?? 1))
        let span = 1 + 0.45 * Float(lines.count - 1)
        var bricks: [(column: Int, row: Int, order: Float)] = []
        for (index, line) in lines.enumerated() {
            for (x, column) in line.enumerated() {
                for (down, filled) in column.enumerated() where filled {
                    let row = tall - 1 - index * (rows + 2) - down - tall / 2
                    bricks.append((x - (line.count - 1) / 2, row, (Float(x) / widest + Float(index) * 0.45) / span))
                }
            }
        }
        return bricks
    }
}
