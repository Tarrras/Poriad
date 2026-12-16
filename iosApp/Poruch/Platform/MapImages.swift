import SwiftUI
import UIKit
import Shared

/// Раз на категорію й тему: `UIGraphicsImageRenderer` з тінню не безплатний, а екран перемальовується часто.
@MainActor var snapshotPins: [String: UIImage] = [:]
@MainActor func snapshotPin(category: EventCategory, scheme: ColorScheme) -> UIImage {
    let key = "\(category.key)|\(scheme == .dark ? "dark" : "light")"
    if let cached = snapshotPins[key] { return cached }
    let pin = stubPinImage(category)
    snapshotPins[key] = pin
    return pin
}

func pinImage(glyph: PoruchGlyph, hue: UIColor, surface: UIColor, selected: Bool) -> UIImage {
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
        drawGlyph(glyph, in: canvas, rect: CGRect(x: cx - box / 2, y: cy - box / 2, width: box, height: box), ink: (selected ? surface : hue).cgColor)
    }
}

func drawGlyph(_ glyph: PoruchGlyph, in canvas: CGContext, rect: CGRect, ink: CGColor) {
    let scale = rect.width / PoruchIconMetrics.grid
    canvas.saveGState()
    canvas.translateBy(x: rect.minX, y: rect.minY)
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

/// Пін-корінець з превʼю: квадрат 38 жанрової фарби зі значком, ніжка й слід. З `label` — вибраний, ширший, з часом і назвою.
func stubPinImage(_ category: EventCategory, label: String? = nil) -> UIImage {
    let paintColor = UIColor(paint(category)), inkColor = UIColor(paintInk(category))
    let side: CGFloat = label == nil ? 38 : 42
    let font = UIFont(name: "SofiaSansCondensed-ExtraBold", size: 15) ?? .boldSystemFont(ofSize: 15)
    let text = label.map { NSAttributedString(string: $0, attributes: [.font: font, .foregroundColor: inkColor]) }
    let textWidth = text.map { min(ceil($0.size().width), 180) + 12 } ?? 0
    let stub = CGSize(width: side + textWidth, height: side)
    let stem: CGFloat = 14, foot: CGFloat = 8, pad: CGFloat = 8
    // Ніжка — посередині картинки, бо мапа ставить її центром низу на точку події.
    let size = CGSize(width: (stub.width - side / 2 + pad) * 2, height: pad + stub.height + stem + foot / 2 + 3)
    return UIGraphicsImageRenderer(size: size).image { context in
        let canvas = context.cgContext
        let rect = CGRect(origin: CGPoint(x: size.width / 2 - side / 2, y: pad), size: stub)
        let axis = rect.minX + side / 2
        canvas.setFillColor(paintColor.cgColor)
        canvas.fill(CGRect(x: axis - 1, y: rect.maxY - 1, width: 2, height: stem + 1))
        canvas.setShadow(offset: .zero, blur: 0, color: nil)
        canvas.setFillColor(UIColor.black.withAlphaComponent(0.25).cgColor)
        canvas.fillEllipse(in: CGRect(x: axis - foot / 2 - 3, y: rect.maxY + stem - 3 - 3, width: foot + 6, height: foot + 6))
        canvas.setFillColor(paintColor.cgColor)
        canvas.fillEllipse(in: CGRect(x: axis - foot / 2, y: rect.maxY + stem - 3, width: foot, height: foot))
        let shape = UIBezierPath(roundedRect: rect, cornerRadius: 11)
        canvas.setShadow(offset: CGSize(width: 0, height: 6), blur: 14, color: UIColor.black.withAlphaComponent(0.35).cgColor)
        canvas.addPath(shape.cgPath)
        canvas.fillPath()
        canvas.setShadow(offset: .zero, blur: 0, color: nil)
        canvas.addPath(UIBezierPath(roundedRect: rect.insetBy(dx: 1, dy: 1), cornerRadius: 10).cgPath)
        canvas.setStrokeColor(UIColor(Palette.paper).withAlphaComponent(label == nil ? 0.5 : 1).cgColor)
        canvas.setLineWidth(2)
        canvas.strokePath()
        drawGlyph(categoryGlyph(category), in: canvas, rect: CGRect(x: rect.minX + (side - 20) / 2, y: rect.midY - 10, width: 20, height: 20), ink: inkColor.cgColor)
        if let text {
            let height = text.size().height
            text.draw(with: CGRect(x: rect.minX + side, y: rect.midY - height / 2, width: textWidth - 12, height: height),
                      options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine], context: nil)
        }
    }
}

/// Стос до трьох квитків жанрів кластера з гніздом під число.
func clusterStackImage(_ categories: [EventCategory], canvasColor: UIColor, inkColor: UIColor) -> UIImage {
    let size = CGSize(width: 88, height: 88)
    let shown = Array((categories.isEmpty ? [EventCategory.unknown] : categories).prefix(3))
    let tilts: [CGFloat] = [-14, 0, 14], shifts: [CGFloat] = [-10, 0, 10]
    return UIGraphicsImageRenderer(size: size).image { context in
        let canvas = context.cgContext
        for (index, category) in shown.enumerated() {
            let slot = index + (3 - shown.count) % 3
            canvas.saveGState()
            canvas.translateBy(x: size.width / 2 + shifts[index], y: size.height / 2)
            canvas.rotate(by: tilts[min(slot, 2)] * .pi / 180)
            let rect = CGRect(x: -22, y: -28, width: 44, height: 56)
            canvas.setShadow(offset: CGSize(width: 0, height: 6), blur: 14, color: UIColor.black.withAlphaComponent(0.35).cgColor)
            canvas.setFillColor(UIColor(paint(category)).cgColor)
            canvas.addPath(UIBezierPath(roundedRect: rect, cornerRadius: 10).cgPath)
            canvas.fillPath()
            canvas.setShadow(offset: .zero, blur: 0, color: nil)
            canvas.setStrokeColor(UIColor(Palette.paper).withAlphaComponent(0.5).cgColor)
            canvas.setLineWidth(2)
            canvas.addPath(UIBezierPath(roundedRect: rect.insetBy(dx: 1, dy: 1), cornerRadius: 9).cgPath)
            canvas.strokePath()
            canvas.restoreGState()
        }
        let badge = CGRect(x: size.width / 2 - 17, y: size.height / 2 - 17, width: 34, height: 34)
        canvas.setFillColor(canvasColor.cgColor)
        canvas.fillEllipse(in: badge.insetBy(dx: -3, dy: -3))
        canvas.setFillColor(inkColor.cgColor)
        canvas.fillEllipse(in: badge)
    }
}
