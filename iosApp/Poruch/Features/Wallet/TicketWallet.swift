import SwiftUI
import Shared
import PDFKit
import Vision
import PhotosUI
import UniformTypeIdentifiers
import CryptoKit

struct TicketImport: Identifiable {
    let id: String
    let file: String
    let kind: TicketKind
    let draft: TicketDraft
    let count: Int
    let preview: UIImage?
    /// `share` — прийшов з «Поділитися», `picker` — обрано в «Моїх подіях», `bought` — з «Купили квиток?».
    let source: String
    /// SHA-256 файлу: той самий квиток удруге не додається.
    let fingerprint: String
    var event: String? = nil
}

extension TicketImport {
    init(editing ticket: WalletTicket) {
        self.init(
            id: ticket.id, file: ticket.file, kind: ticket.kind,
            draft: ticket.draft(),
            count: Int(ticket.count), preview: nil, source: "edit", fingerprint: ticket.fingerprint ?? ""
        )
    }
}

struct TicketIntake: Identifiable {
    enum Stage { case reading, ready(TicketImport), duplicate(String), failed }
    let id = UUID()
    var stage = Stage.reading
    /// Шторку показує сторінка події, а не корінь: деталі з мапи — самі в шторці, і з кореня друга не відкрилась би.
    var local = false
}

struct TicketSlide: Hashable {
    let page: Int
    /// Код у частках сторінки (0…1, згори зліва); nil — показуємо сторінку.
    let code: CGRect?
}

/// Для `sheet(item:)`: у Kotlin-класу нема `Identifiable`.
struct TicketRoute: Identifiable, Hashable {
    let id: String
    var invite = false
    var morph: String? = nil
}

/// Файли квитків — лише на телефоні: копія в Application Support, текст — PDFKit чи Vision. Сервер їх не бачить.
enum TicketFiles {
    static var folder: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("tickets", isDirectory: true)
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        return base
    }

    static func url(_ file: String) -> URL { folder.appendingPathComponent(file) }

    static func remove(_ file: String) { try? FileManager.default.removeItem(at: url(file)) }

    @MainActor static func intake(_ model: AppModel, local: Bool = false, _ load: @escaping () async -> TicketImport?) {
        let intake = TicketIntake(local: local)
        model.root.ticketIntake = intake
        Task {
            let ticket = await load()
            guard model.root.ticketIntake?.id == intake.id else { if let ticket { remove(ticket.file) }; return }
            guard let ticket else { model.root.ticketIntake?.stage = .failed; return }
            if let existing = model.app.ticketWithFingerprint(fingerprint: ticket.fingerprint) {
                remove(ticket.file)
                model.root.ticketIntake?.stage = .duplicate(existing.id)
            } else {
                model.root.ticketIntake?.stage = .ready(ticket)
            }
        }
    }

    /// Nil — не PDF і не знімок або не відкрився.
    static func load(_ source: URL, app: PoruchApp, origin: String, event: String? = nil) async -> TicketImport? {
        let scoped = source.startAccessingSecurityScopedResource()
        defer { if scoped { source.stopAccessingSecurityScopedResource() } }
        let ext = source.pathExtension.lowercased()
        let pdf = ext == "pdf"
        let id = UUID().uuidString.lowercased()
        let file = id + "." + (pdf ? "pdf" : (ext.isEmpty ? "jpg" : ext))
        do { try FileManager.default.copyItem(at: source, to: url(file)) } catch { return nil }
        return await read(id: id, file: file, pdf: pdf, app: app, origin: origin, event: event)
    }

    static func load(image data: Data, app: PoruchApp, origin: String, event: String? = nil) async -> TicketImport? {
        let id = UUID().uuidString.lowercased()
        let file = id + ".jpg"
        do { try data.write(to: url(file)) } catch { return nil }
        return await read(id: id, file: file, pdf: false, app: app, origin: origin, event: event)
    }

    private static func read(id: String, file: String, pdf: Bool, app: PoruchApp, origin: String, event: String?) async -> TicketImport? {
        let target = url(file)
        let fingerprint = (try? Data(contentsOf: target)).map { SHA256.hash(data: $0).map { String(format: "%02x", $0) }.joined() } ?? id
        let (text, pages, preview) = await Task.detached(priority: .userInitiated) { () async -> (String, Int, UIImage?) in
            if pdf {
                guard let document = PDFDocument(url: target), document.pageCount > 0 else { return ("", 0, nil) }
                let first = document.page(at: 0).map { trimmed(image($0, width: 900)) }
                var text = document.string ?? ""
                if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, let cg = first?.cgImage { text = await recognize(cg) }
                return (text, document.pageCount, first)
            }
            guard let image = UIImage(contentsOfFile: target.path), let cg = image.cgImage else { return ("", 0, nil) }
            return (await recognize(cg), 1, image)
        }.value
        guard pages > 0 else { remove(file); return nil }
        let draft = app.readTicket(text: text)
        // Сторінка на квиток (Multiplex), а на одній сторінці буває кілька місць.
        let count = max(pdf ? pages : 1, draft.seats.count)
        return TicketImport(
            id: id, file: file, kind: pdf ? .pdf : .image, draft: draft, count: count, preview: preview, source: origin,
            fingerprint: fingerprint, event: event
        )
    }

    static func pageCount(_ ticket: WalletTicket) -> Int {
        ticket.kind == .pdf ? PDFDocument(url: url(ticket.file))?.pageCount ?? 0 : 1
    }

    /// Кожен код — окремим слайдом, сторінка без коду — цілою. Vision шукає коди на растрі 1600: QR у кутку A4 там ще читається. По сторінці, щоб переглядач показав першу, не чекаючи весь PDF.
    static func slides(_ ticket: WalletTicket, page index: Int) -> [TicketSlide] {
        func slides(_ cg: CGImage?) -> [TicketSlide] {
            let codes = cg.map(codeBoxes) ?? []
            return codes.isEmpty ? [TicketSlide(page: index, code: nil)] : codes.map { TicketSlide(page: index, code: $0) }
        }
        guard ticket.kind == .pdf else { return slides(upright(ticket)) }
        // Повернута сторінка — без вирізок: менше шансів помилитися з координатами.
        let page = PDFDocument(url: url(ticket.file))?.page(at: index).flatMap { $0.rotation == 0 ? $0 : nil }
        return slides(page.flatMap { image($0, width: 1600).cgImage })
    }

    /// ponytail: лише в пам'яті до перезапуску; у модель гаманця — коли перше відкриття після запуску стане проблемою.
    @MainActor static var slideCache: [String: [TicketSlide]] = [:]

    static func slideImage(_ ticket: WalletTicket, _ slide: TicketSlide, whole: Bool) -> UIImage? {
        guard ticket.kind == .pdf else {
            guard let cg = upright(ticket) else { return nil }
            guard let code = slide.code, !whole else { return UIImage(cgImage: cg) }
            let width = CGFloat(cg.width), height = CGFloat(cg.height)
            let rect = CGRect(x: code.minX * width, y: code.minY * height, width: code.width * width, height: code.height * height)
            return cg.cropping(to: rect.integral).map { quiet(UIImage(cgImage: $0)) }
        }
        guard let page = PDFDocument(url: url(ticket.file))?.page(at: slide.page) else { return nil }
        if let code = slide.code, !whole { return quiet(render(page, box: code, width: 1000)) }
        guard page.rotation == 0, let cg = image(page, width: 600).cgImage, let box = contentBox(cg) else { return image(page, width: 1600) }
        return render(page, box: box, width: 1600)
    }

    /// Тиха зона 12% ширини: вирізка щільна, тож сусідній текст у поле коду не лізе.
    private static func quiet(_ code: UIImage) -> UIImage {
        let margin = code.size.width * 0.12
        let size = CGSize(width: code.size.width + margin * 2, height: code.size.height + margin * 2)
        let format = UIGraphicsImageRendererFormat()
        format.scale = code.scale
        return UIGraphicsImageRenderer(size: size, format: format).image { context in
            UIColor.white.setFill()
            context.fill(CGRect(origin: .zero, size: size))
            context.cgContext.interpolationQuality = .none
            code.draw(at: CGPoint(x: margin, y: margin))
        }
    }

    /// Знімок прямо, як його бачить людина: Vision і вирізка рахують у пікселях без орієнтації з камери.
    private static func upright(_ ticket: WalletTicket) -> CGImage? {
        guard let image = UIImage(contentsOfFile: url(ticket.file).path) else { return nil }
        if image.imageOrientation == .up { return image.cgImage }
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: image.size, format: format).image { _ in image.draw(at: .zero) }.cgImage
    }

    /// У частках (0…1, згори зліва), згори вниз і зліва направо.
    private static func codeBoxes(_ cg: CGImage) -> [CGRect] {
        let request = VNDetectBarcodesRequest()
        request.symbologies = [.qr, .aztec, .dataMatrix, .pdf417]
        #if targetEnvironment(simulator)
        // Новіші ревізії йдуть через нейроядро, якого симулятор не має: там вони падають і не знаходять нічого.
        request.revision = VNDetectBarcodesRequestRevision1
        #endif
        do { try VNImageRequestHandler(cgImage: cg).perform([request]) } catch {
            PoruchLog.shared.w(tag: "wallet") { "barcodes failed: \(error)" }
        }
        var boxes: [CGRect] = []
        for result in request.results ?? [] {
            let b = result.boundingBox
            // 2% — запас на неточну рамку Vision, щоб не зрізати крайні модулі; тиху зону додає `quiet`.
            let box = CGRect(
                x: b.minX - b.width * 0.02, y: 1 - b.maxY - b.height * 0.02, width: b.width * 1.04, height: b.height * 1.04
            ).intersection(CGRect(x: 0, y: 0, width: 1, height: 1))
            // Той самий код Vision часом віддає двічі.
            if !boxes.contains(where: { $0.contains(CGPoint(x: box.midX, y: box.midY)) }) { boxes.append(box) }
        }
        return boxes.sorted { abs($0.minY - $1.minY) > 0.05 ? $0.minY < $1.minY : $0.minX < $1.minX }
    }

    /// [box] у частках (0…1, згори зліва); вектор PDF, а не збільшений растр, тож QR різкий.
    private static func render(_ page: PDFPage, box: CGRect, width: CGFloat) -> UIImage {
        let media = page.bounds(for: .mediaBox)
        // PDF рахує знизу, `box` — згори.
        let crop = CGRect(
            x: media.minX + box.minX * media.width, y: media.maxY - box.maxY * media.height,
            width: box.width * media.width, height: box.height * media.height
        )
        let scale = width / max(crop.width, 1)
        let size = CGSize(width: width, height: crop.height * scale)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: size, format: format).image { context in
            UIColor.white.setFill()
            context.fill(CGRect(origin: .zero, size: size))
            let cg = context.cgContext
            cg.translateBy(x: 0, y: size.height)
            cg.scaleBy(x: scale, y: -scale)
            cg.translateBy(x: -crop.minX, y: -crop.minY)
            page.draw(with: .mediaBox, to: cg)
        }
    }

    static func single(_ ticket: WalletTicket, page: Int) -> URL? {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("send", isDirectory: true)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let source = url(ticket.file)
        let out = folder.appendingPathComponent("Квиток \(page + 1)." + (ticket.kind == .pdf ? "pdf" : source.pathExtension))
        try? FileManager.default.removeItem(at: out)
        if ticket.kind == .pdf {
            guard let document = PDFDocument(url: source), let copy = document.page(at: page)?.copy() as? PDFPage else { return nil }
            let single = PDFDocument()
            single.insert(copy, at: 0)
            return single.write(to: out) ? out : nil
        }
        return (try? FileManager.default.copyItem(at: source, to: out)) != nil ? out : nil
    }

    private static func image(_ page: PDFPage, width: CGFloat) -> UIImage {
        let box = page.bounds(for: .mediaBox)
        return page.thumbnail(of: CGSize(width: width, height: width * box.height / max(box.width, 1)), for: .mediaBox)
    }

    private static func trimmed(_ image: UIImage) -> UIImage {
        guard let cg = image.cgImage, let box = contentBox(cg) else { return image }
        let rect = CGRect(
            x: box.minX * CGFloat(cg.width), y: box.minY * CGFloat(cg.height),
            width: box.width * CGFloat(cg.width), height: box.height * CGFloat(cg.height)
        ).integral
        return cg.cropping(to: rect).map { UIImage(cgImage: $0, scale: image.scale, orientation: image.imageOrientation) } ?? image
    }

    /// Прямокутник у частках (0…1, згори зліва) з полем 1/30 ширини. Nil — сторінка біла.
    private static func contentBox(_ cg: CGImage) -> CGRect? {
        let width = cg.width, height = cg.height
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        let drawn: Bool = pixels.withUnsafeMutableBytes { buffer in
            guard let context = CGContext(
                data: buffer.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ) else { return false }
            context.setFillColor(UIColor.white.cgColor)
            context.fill(CGRect(x: 0, y: 0, width: width, height: height))
            context.draw(cg, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        guard drawn else { return nil }
        var minX = width, minY = height, maxX = -1, maxY = -1
        for y in stride(from: 0, to: height, by: 2) {
            for x in stride(from: 0, to: width, by: 2) {
                let i = (y * width + x) * 4
                if pixels[i] < 235 || pixels[i + 1] < 235 || pixels[i + 2] < 235 {
                    minX = min(minX, x); maxX = max(maxX, x); minY = min(minY, y); maxY = max(maxY, y)
                }
            }
        }
        guard maxX >= 0 else { return nil }
        let pad = width / 30
        let x0 = max(minX - pad, 0), y0 = max(minY - pad, 0)
        let x1 = min(maxX + pad, width), y1 = min(maxY + pad, height)
        let w = CGFloat(width), h = CGFloat(height)
        return CGRect(x: CGFloat(x0) / w, y: CGFloat(y0) / h, width: CGFloat(x1 - x0) / w, height: CGFloat(y1 - y0) / h)
    }

    /// Текст зі знімка: Vision читає українську з iOS 16.
    private static func recognize(_ image: CGImage) async -> String {
        await withCheckedContinuation { continuation in
            let request = VNRecognizeTextRequest { request, _ in
                let lines = (request.results as? [VNRecognizedTextObservation])?.compactMap { $0.topCandidates(1).first?.string } ?? []
                continuation.resume(returning: lines.joined(separator: "\n"))
            }
            request.recognitionLevel = .accurate
            request.recognitionLanguages = ["uk-UA", "en-US"]
            do { try VNImageRequestHandler(cgImage: image).perform([request]) } catch { continuation.resume(returning: "") }
        }
    }
}

func ticketShareText(_ ticket: WalletTicket) -> String {
    let when = [ticketWhen(ticket), ticket.place].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
    let link = "\n" + (ticket.eventId.map { EventLinks.shared.url(eventId: $0) } ?? StoreLinks.shared.SHARE)
    return Copy.wallet_send_text(ticket.title, when) + link
}

struct TicketShare: Identifiable {
    let id = UUID()
    let items: [Any]
}

func ticketWhen(_ ticket: WalletTicket) -> String {
    guard let date = parseEventDate(ticket.startsAt) else { return "" }
    return formatter(zone: ticket.timeZone, "EE d.MM, HH:mm").string(from: date)
}

func ticketSeat(_ seat: TicketSeat) -> String { seat.row.map { Copy.wallet_seat($0, seat.seat) } ?? Copy.wallet_seat_only(seat.seat) }

func ticketSeats(_ ticket: WalletTicket) -> String? {
    ticket.seats.isEmpty ? nil : ticket.seats.map(ticketSeat).joined(separator: " · ")
}

/// Лише коли сторінок стільки ж, скільки місць (Multiplex: сторінка — квиток); інакше nil.
func pageSeat(_ ticket: WalletTicket, page: Int, pages: Int) -> TicketSeat? {
    ticket.seats.count == pages && page < pages ? ticket.seats[page] : nil
}

// MARK: - Підтвердження

struct TicketIntakeSheet: View {
    @EnvironmentObject private var model: AppModel
    let intake: TicketIntake

    var body: some View {
        switch intake.stage {
        case .ready(let ticket): TicketImportSheet(ticket: ticket)
        case .reading: note(Copy.wallet_import_title, short: false) { ProgressView(Copy.wallet_reading).tint(Palette.ink).frame(maxWidth: .infinity) }
        case .failed:
            note(Copy.wallet_import_title) {
                Text(Copy.wallet_failed).font(PoruchFont.bodyText).foregroundStyle(Palette.inkSecondary).fixedSize(horizontal: false, vertical: true)
                SecondaryButton(title: Copy.close) { model.root.ticketIntake = nil }
            }
        case .duplicate(let id):
            // Повноекранний квиток — коли шторка вже закрилась: два показу разом SwiftUI не тримає.
            let show = { model.root.ticketNext = TicketRoute(id: id); model.root.ticketIntake = nil }
            note(Copy.wallet_duplicate_title) {
                if let ticket = model.state?.tickets.first(where: { $0.id == id }) {
                    Button(action: show) { WalletTicketCard(ticket: ticket) }.buttonStyle(PressableStyle())
                }
                PrimaryButton(title: Copy.wallet_show, glyph: PoruchIcons.ticket, action: show)
            }
        }
    }

    private func note(_ title: String, short: Bool = true, @ViewBuilder content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            Text(title).font(PoruchFont.brandTitle1).kerning(-0.4).foregroundStyle(Palette.ink)
            content()
        }
        .padding(.horizontal, Space.page).padding(.top, Space.xl).padding(.bottom, Space.section)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(Palette.canvas)
        .presentationDetents(short ? [.medium] : [.large])
        .presentationDragIndicator(.visible)
    }
}

/// Закрили без «Додати» — файл стирається.
struct TicketImportSheet: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    let ticket: TicketImport
    /// Редагування: «Зберегти» замість «Додати», файл після закриття лишається.
    var editing: WalletTicket?
    @State private var title = ""
    @State private var place = ""
    @State private var start = Date()
    @State private var hasStart = false
    @State private var matchID: String?
    @State private var linked = true
    @State private var added = false
    /// Сповіщення не заборонено: iOS удруге не питає, тож інакше «нагадаємо» — порожня обіцянка.
    @State private var remindable = true

    private var matched: Event? { matchID.flatMap { model.cardsByID[$0] } }
    private var onListing: Bool { linked && matched != nil }
    private var canSave: Bool { onListing || (!title.trimmingCharacters(in: .whitespaces).isEmpty && hasStart) }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Space.lg) {
                VStack(alignment: .leading, spacing: Space.xs) {
                    Text(Copy.wallet_import_title).font(PoruchFont.brandTitle1).kerning(-0.4).foregroundStyle(Palette.ink)
                    Text(Copy.wallet_count(ticket.count)).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary)
                }
                if let preview = ticket.preview {
                    Image(uiImage: preview).resizable().scaledToFit().frame(maxWidth: .infinity, maxHeight: 220)
                        .clipShape(RoundedRectangle(cornerRadius: Corner.md, style: .continuous))
                        .accessibilityHidden(true)
                }
                if ticket.draft.parsed == "none" && !onListing {
                    Text(Copy.wallet_unreadable).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                if let matched {
                    Toggle(isOn: $linked) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(Copy.wallet_match).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                            Text(matched.displayTitle).font(PoruchFont.cardName).foregroundStyle(Palette.ink).lineLimit(2)
                            Text(eventDate(matched)).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        }
                    }
                    .tint(Palette.settingsOn).padding(Space.lg).cardSurface()
                }
                if !onListing {
                    LabelledField(label: Copy.wallet_name, text: $title, placeholder: Copy.wallet_name_hint)
                    LabelledField(label: Copy.wallet_place, text: $place, placeholder: Copy.wallet_place_hint)
                    VStack(alignment: .leading, spacing: Space.sm) {
                        Text(Copy.wallet_when.uppercased()).font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                        DatePicker(Copy.wallet_when, selection: Binding(get: { start }, set: { start = $0; hasStart = true }))
                            .labelsHidden().datePickerStyle(.compact).tint(Palette.ink)
                    }
                }
                PrimaryButton(title: editing == nil ? Copy.wallet_save : Copy.wallet_update, glyph: PoruchIcons.ticket, enabled: canSave) { add() }
                if editing == nil, remindable, model.state?.remindersEnabled == true {
                    Text(Copy.wallet_remind_hint).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        .multilineTextAlignment(.center).frame(maxWidth: .infinity)
                }
            }
            .padding(.horizontal, Space.page).padding(.top, Space.xl).padding(.bottom, Space.section)
        }
        .background(Palette.canvas)
        .presentationDragIndicator(.visible)
        .onAppear(perform: prefill)
        .task { remindable = await NotificationPermission.status() != .denied }
        .onDisappear { if !added && editing == nil { TicketFiles.remove(ticket.file) } }
    }

    private func prefill() {
        if let editing {
            title = editing.title
            place = editing.place ?? ""
            if let date = parseEventDate(editing.startsAt) { start = date; hasStart = true }
            matchID = editing.eventId
            if let matchID, model.cardsByID[matchID] == nil { model.app.loadCards(ids: [matchID]) }
            return
        }
        title = ticket.draft.title ?? ""
        place = ticket.draft.place ?? ""
        if let millis = model.app.ticketStartMillis(draft: ticket.draft) {
            start = Date(timeIntervalSince1970: TimeInterval(millis.int64Value) / 1000)
            hasStart = true
        }
        matchID = model.app.ticketMatch(draft: ticket.draft) ?? ticket.event
        if let matchID, model.cardsByID[matchID] == nil { model.app.loadCards(ids: [matchID]) }
    }

    private func add() {
        let event = onListing ? matched : nil
        let startDate = event.flatMap { parseEventDate($0.startsAt) } ?? start
        if editing != nil {
            model.app.updateTicket(
                id: ticket.id, title: event?.displayTitle ?? title, place: event?.placeLabel ?? place,
                startMillis: Int64(startDate.timeIntervalSince1970 * 1000), eventId: event?.id
            )
            added = true
            dismiss()
            return
        }
        model.app.addTicket(
            id: ticket.id, file: ticket.file, kind: ticket.kind,
            title: event?.displayTitle ?? title, place: event?.placeLabel ?? place,
            startMillis: Int64(startDate.timeIntervalSince1970 * 1000), count: Int32(ticket.count),
            seats: ticket.draft.seats, eventId: event?.id, source: ticket.source, parsed: ticket.draft.parsed,
            fingerprint: ticket.fingerprint
        )
        added = true
        if ticket.event == nil { model.root.ticketAdded = true } else { model.root.ticketNext = TicketRoute(id: ticket.id, invite: ticket.count > 1) }
        // Кіно без афіші закладки не ставить, тож питання після першої закладки могло й не прозвучати.
        ReminderPrompt.offer(model.app)
        if ticket.count > 1 { model.root.ticketNext = TicketRoute(id: ticket.id, invite: true) }
        dismiss()
    }
}

// MARK: - Показ

struct TicketViewer: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss
    let ticketID: String
    var invite = false
    @State private var slides: [TicketSlide] = []
    @State private var images: [String: UIImage] = [:]
    @State private var whole = false
    @State private var brightness: CGFloat?
    @State private var deleting = false
    @State private var page = 0
    @State private var sharing: TicketShare?
    @State private var editing = false
    @State private var sent = false
    @State private var finding = true
    @State private var unreadable: Set<String> = []
    @Environment(\.scenePhase) private var scenePhase

    private var ticket: WalletTicket? { model.state?.tickets.first { $0.id == ticketID } }
    private var count: Int { slides.count }

    /// Місце слайда — лише коли код на сторінці один: «Надіслати» віддає всю сторінку.
    private func alone(_ index: Int) -> Bool {
        index < count && slides.filter { $0.page == slides[index].page }.count == 1
    }

    private func pageLabel(_ ticket: WalletTicket, _ index: Int) -> String {
        let seat = pageSeat(ticket, page: index, pages: count).map { " · " + ticketSeat($0) } ?? ""
        return Copy.wallet_page("\(index + 1)", "\(count)") + seat
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Space.md) {
            HStack(alignment: .top, spacing: Space.md) {
                if let ticket {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(ticket.title).font(PoruchFont.brandTitle2).kerning(-0.2).foregroundStyle(Palette.ink).lineLimit(2)
                        Text([ticketWhen(ticket), ticket.place].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · "))
                            .font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary)
                        if count > 1 {
                            Text(pageLabel(ticket, page)).font(PoruchFont.caption.weight(.semibold)).foregroundStyle(Palette.ink)
                        } else if let seats = ticketSeats(ticket) {
                            Text(seats).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        }
                    }
                    // На AX5 рядки шапки обрізались: код ділить з ними висоту.
                    .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
                Button { dismiss() } label: {
                    PoruchIcon(glyph: PoruchIcons.close, size: 20).foregroundStyle(Palette.ink)
                        .frame(width: 40, height: 40).background(Palette.surface, in: Circle()).tapTarget()
                }
                .buttonStyle(.plain).accessibilityLabel(Copy.close)
            }
            if slides.isEmpty {
                VStack(spacing: Space.md) {
                    if finding {
                        ProgressView().tint(Palette.ink)
                        Text(Copy.wallet_finding_code).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary)
                    } else {
                        unreadableNote
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .accessibilityElement(children: .combine)
            } else {
                TabView(selection: $page) {
                    ForEach(0..<count, id: \.self) { index in
                        let code = slides[index].code != nil
                        Group {
                            if unreadable.contains("\(index)/\(whole)") {
                                unreadableNote.frame(maxWidth: .infinity, maxHeight: .infinity)
                            } else if let image = images["\(index)/\(whole)"] {
                                VStack(spacing: Space.sm) {
                                    // Білий під квитком і вночі: QR на темному тлі сканер не бере. Вирізку зі знімка збільшуємо без згладжування.
                                    ZoomableImage(image: image, crisp: code && ticket?.kind == .image).aspectRatio(image.size, contentMode: .fit)
                                        .clipShape(RoundedRectangle(cornerRadius: Corner.md, style: .continuous))
                                    if code {
                                        Button { whole.toggle() } label: {
                                            Text(whole ? Copy.wallet_code : Copy.wallet_whole).font(PoruchFont.button).foregroundStyle(Palette.ink).tapTarget()
                                        }
                                        .buttonStyle(.plain)
                                    }
                                }
                                .transition(.opacity)
                            } else {
                                ProgressView().tint(Palette.ink).frame(maxWidth: .infinity, maxHeight: .infinity)
                            }
                        }
                        .padding(.bottom, Space.xl)
                        .accessibilityElement(children: .contain)
                        .accessibilityLabel(ticket.map { pageLabel($0, index) } ?? "")
                        .tag(index)
                        // Слайд малюється, коли до нього догорнули: PDF на десять квитків не тримає десять растрів.
                        .task(id: whole) {
                            let key = "\(index)/\(whole)"
                            guard images[key] == nil, let ticket else { return }
                            let slide = slides[index], whole = whole
                            let image = await Task.detached { TicketFiles.slideImage(ticket, slide, whole: whole) }.value
                            withAnimation(.easeOut(duration: 0.25)) {
                                if let image { images[key] = image } else { unreadable.insert(key) }
                            }
                        }
                    }
                }
                .tabViewStyle(.page(indexDisplayMode: .never))
                // Свої крапки чорнилом: системні білі на денному полотні не видно. Номер сторінки VoiceOver читає з заголовка.
                .overlay(alignment: .bottom) {
                    if count > 1 {
                        HStack(spacing: Space.sm) {
                            ForEach(0..<count, id: \.self) { index in
                                Circle().fill(index == page ? Palette.ink : Palette.inkTertiary.opacity(0.5)).frame(width: 7, height: 7)
                            }
                        }
                        .padding(.bottom, Space.xs)
                        .accessibilityHidden(true)
                    }
                }
            }
            if let ticket {
                if invite && !sent && count > 1 {
                    Text(Copy.wallet_together).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                let seat = alone(page) ? pageSeat(ticket, page: page, pages: count) : nil
                SecondaryButton(title: seat.map { Copy.wallet_send_seat($0.seat) } ?? Copy.wallet_send, glyph: PoruchIcons.share, enabled: page < count) {
                    guard page < count, let file = TicketFiles.single(ticket, page: slides[page].page) else { return }
                    model.app.ticketSent(id: ticket.id)
                    sent = true
                    sharing = TicketShare(items: [ticketShareText(ticket), file])
                }
            }
            // Великий шрифт: кнопки одна під одною.
            ViewThatFits(in: .horizontal) {
                HStack(spacing: Space.xl) { editButton; deleteButton }
                VStack(spacing: 0) { editButton; deleteButton }
            }
            .buttonStyle(.plain).frame(maxWidth: .infinity)
        }
        .padding(.horizontal, Space.page).padding(.top, Space.lg).padding(.bottom, Space.md)
        // Код на касі — головне: на AX5 шапка й кнопки лишали йому 120 pt, тож текст росте лише до AX2.
        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
        .background(Palette.canvas.ignoresSafeArea())
        .task {
            guard let ticket else { return }
            model.app.ticketShown(id: ticket.id)
            let key = ticket.fingerprint ?? ticket.id
            if let cached = TicketFiles.slideCache[key] {
                slides = cached
            } else {
                let pages = await Task.detached { TicketFiles.pageCount(ticket) }.value
                for index in 0..<pages {
                    slides += await Task.detached { TicketFiles.slides(ticket, page: index) }.value
                }
                // Закрили посеред підрахунку — слайди неповні, у кеш їх не кладемо.
                if pages > 0 && !Task.isCancelled { TicketFiles.slideCache[key] = slides }
            }
            finding = false
        }
        // Яскравість — лише поки квиток на екрані: згорнули застосунок — повертаємо.
        .onAppear(perform: brighten)
        .onDisappear(perform: restoreBrightness)
        .onChange(of: scenePhase) { _, phase in if phase == .active { brighten() } else { restoreBrightness() } }
        .sheet(item: $sharing) { ActivitySheet(items: $0.items).presentationDetents([.medium, .large]) }
        .sheet(isPresented: $editing) {
            if let ticket { TicketImportSheet(ticket: TicketImport(editing: ticket), editing: ticket) }
        }
        .alert(Copy.wallet_delete_title, isPresented: $deleting) {
            Button(Copy.cancel, role: .cancel) {}
            Button(Copy.wallet_delete, role: .destructive) {
                if let ticket {
                    model.app.removeTicket(id: ticket.id)
                    TicketFiles.remove(ticket.file)
                }
                dismiss()
            }
        } message: {
            Text(Copy.wallet_delete_body)
        }
    }

    private func keyScreen() -> UIScreen? {
        UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.screen }.first
    }

    private var editButton: some View {
        Button { editing = true } label: {
            Text(Copy.edit).font(PoruchFont.button).foregroundStyle(Palette.ink).fixedSize().tapTarget()
        }
    }

    private var deleteButton: some View {
        Button { deleting = true } label: {
            Text(Copy.wallet_delete).font(PoruchFont.button).foregroundStyle(Palette.danger).fixedSize().tapTarget()
        }
    }

    private func brighten() {
        guard brightness == nil, let screen = keyScreen() else { return }
        brightness = screen.brightness
        screen.brightness = 1
    }

    private func restoreBrightness() {
        guard let brightness else { return }
        keyScreen()?.brightness = brightness
        self.brightness = nil
    }

    private var unreadableNote: some View {
        Text(Copy.wallet_failed).font(PoruchFont.bodyText).foregroundStyle(Palette.inkSecondary)
            .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, Space.xl)
    }
}

/// Без наближення внутрішній скрол не гортає, тож сторінки перемикаються як раніше.
private struct ZoomableImage: UIViewRepresentable {
    let image: UIImage
    var crisp = false

    func makeUIView(context: Context) -> UIScrollView {
        let scroll = UIScrollView()
        scroll.minimumZoomScale = 1
        scroll.maximumZoomScale = 5
        scroll.showsHorizontalScrollIndicator = false
        scroll.showsVerticalScrollIndicator = false
        scroll.delegate = context.coordinator
        let view = UIImageView(image: image)
        view.backgroundColor = .white
        view.contentMode = .scaleAspectFit
        view.frame = scroll.bounds
        view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.isAccessibilityElement = false
        view.layer.magnificationFilter = crisp ? .nearest : .linear
        scroll.addSubview(view)
        context.coordinator.view = view
        let tap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.doubleTap(_:)))
        tap.numberOfTapsRequired = 2
        scroll.addGestureRecognizer(tap)
        return scroll
    }

    func updateUIView(_ scroll: UIScrollView, context: Context) {
        if context.coordinator.view?.image !== image { context.coordinator.view?.image = image }
        context.coordinator.view?.layer.magnificationFilter = crisp ? .nearest : .linear
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    final class Coordinator: NSObject, UIScrollViewDelegate {
        weak var view: UIImageView?

        func viewForZooming(in scrollView: UIScrollView) -> UIView? { view }

        @objc func doubleTap(_ gesture: UITapGestureRecognizer) {
            guard let scroll = gesture.view as? UIScrollView, let view else { return }
            if scroll.zoomScale > 1 { return scroll.setZoomScale(1, animated: true) }
            let point = gesture.location(in: view)
            let size = CGSize(width: scroll.bounds.width / 2.5, height: scroll.bounds.height / 2.5)
            scroll.zoom(to: CGRect(origin: CGPoint(x: point.x - size.width / 2, y: point.y - size.height / 2), size: size), animated: true)
        }
    }
}

// MARK: - Головна

struct TodayTickets: View {
    @Environment(\.appModel) private var appModel
    let tickets: [WalletTicket]

    var body: some View {
        VStack(alignment: .leading, spacing: Space.md) {
            SectionHeader(title: Copy.wallet_today)
            ForEach(tickets, id: \.id) { ticket in
                let morph = "today/\(ticket.id)"
                Button { appModel?.root.shownTicket = TicketRoute(id: ticket.id, morph: morph) } label: {
                    WalletTicketCard(ticket: ticket).morphSource(morph)
                }
                .buttonStyle(PressableStyle())
            }
        }
        .padding(.horizontal, Space.page)
    }
}

// MARK: - «Мої події»

struct TicketsSection: View {
    @Environment(\.appModel) private var appModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    private var model: AppModel { appModel! }
    let tickets: [WalletTicket]
    var past: [WalletTicket] = []
    var category: (WalletTicket) -> EventCategory = { _ in .unknown }
    @State private var choosing = false
    @State private var showsPast = false
    /// Гаманець складений у стос; дотик розкладає квитки один під одним.
    @State private var spread = false
    @Namespace private var stack

    private func ticketButton(_ ticket: WalletTicket, punched: Bool = false) -> some View {
        let morph = "mine/\(ticket.id)"
        return Button { model.root.shownTicket = TicketRoute(id: ticket.id, morph: morph) } label: {
            WalletTicketCard(ticket: ticket, punched: punched, category: category(ticket)).morphSource(morph)
        }
        .buttonStyle(PressableStyle())
    }

    private func card(_ ticket: WalletTicket) -> some View {
        WalletTicketCard(ticket: ticket, category: category(ticket), drop: true)
            .matchedGeometryEffect(id: ticket.id, in: stack)
    }

    var body: some View {
        Group {
            if tickets.isEmpty, past.isEmpty {
                EmptyState(
                    glyph: PoruchIcons.ticket, title: Copy.wallet_empty_title, message: Copy.wallet_empty_text,
                    actionLabel: Copy.wallet_add_title
                ) { choosing = true }
            } else {
                VStack(alignment: .leading, spacing: 18) {
                    wallet
                    Button { choosing = true } label: {
                        Text(Copy.wallet_add_title).font(PoruchFont.ticket(18)).foregroundStyle(Palette.ink)
                            .frame(maxWidth: .infinity, minHeight: 52)
                            .background(Palette.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                            .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Palette.ink, lineWidth: 2))
                    }
                    .buttonStyle(PressableStyle())
                    if !past.isEmpty {
                        Button { withMotion { showsPast.toggle() } } label: {
                            HStack(spacing: Space.sm) {
                                Text(Copy.wallet_past("\(past.count)")).font(PoruchFont.subhead).foregroundStyle(Palette.inkSecondary)
                                Spacer(minLength: 0)
                                PoruchIcon(glyph: PoruchIcons.chevronDown, size: 16).foregroundStyle(Palette.inkTertiary)
                                    .rotationEffect(.degrees(showsPast ? 180 : 0))
                            }
                            .tapTarget()
                        }
                        .buttonStyle(.plain)
                        .accessibilityValue(showsPast ? Copy.expanded : Copy.collapsed)
                        if showsPast {
                            ForEach(past, id: \.id) { ticketButton($0, punched: true) }
                        }
                    }
                }
                .padding(.horizontal, Space.page).padding(.top, 20).padding(.bottom, Space.md)
            }
        }
        .ticketPicker($choosing)
    }

    /// Один квиток — одразу кнопка; кілька — стос із зсувом 14 pt, що розкладається пружиною 600 мс.
    @ViewBuilder private var wallet: some View {
        if tickets.count < 2 || spread {
            VStack(spacing: 14) {
                ForEach(tickets, id: \.id) { ticket in
                    Button { model.root.shownTicket = TicketRoute(id: ticket.id, morph: "mine/\(ticket.id)") } label: {
                        card(ticket).morphSource("mine/\(ticket.id)")
                    }
                    .buttonStyle(PressableStyle())
                }
            }
        } else if !tickets.isEmpty {
            Button {
                withAnimation(reduceMotion ? nil : .spring(duration: 0.6, bounce: 0.25)) { spread = true }
            } label: {
                ZStack(alignment: .top) {
                    ForEach(Array(tickets.prefix(3).enumerated().reversed()), id: \.element.id) { index, ticket in
                        card(ticket)
                            .scaleEffect(1 - CGFloat(index) * 0.05, anchor: .top)
                            .offset(y: CGFloat(index) * 14)
                    }
                }
                .padding(.bottom, CGFloat(min(tickets.count, 3) - 1) * 14)
            }
            .buttonStyle(PressableStyle())
            .accessibilityLabel(Copy.wallet_title)
            .accessibilityValue(Copy.collapsed)
        }
    }
}

extension View {
    func ticketPicker(_ choosing: Binding<Bool>, source: String = "picker", event: String? = nil) -> some View {
        modifier(TicketPicker(choosing: choosing, source: source, event: event))
    }
}

private struct TicketPicker: ViewModifier {
    @Environment(\.appModel) private var appModel
    @Binding var choosing: Bool
    let source: String
    let event: String?
    @State private var files = false
    @State private var photos = false
    @State private var photo: PhotosPickerItem?
    /// Показуємо, коли шторка закрилась: два показу разом SwiftUI не тримає.
    @State private var shown: TicketRoute?

    private var local: Bool { event != nil }

    func body(content: Content) -> some View {
        let intake = local ? appModel?.root.ticketIntake.flatMap { $0.local ? $0 : nil } : nil
        return content
            .confirmationDialog(Copy.wallet_add_title, isPresented: $choosing) {
                Button(Copy.wallet_from_files) { files = true }
                Button(Copy.wallet_from_photos) { photos = true }
            }
            .fileImporter(isPresented: $files, allowedContentTypes: [.pdf, .image]) { result in
                guard case .success(let url) = result, let model = appModel else { return }
                TicketFiles.intake(model, local: local) { await TicketFiles.load(url, app: model.app, origin: source, event: event) }
            }
            .photosPicker(isPresented: $photos, selection: $photo, matching: .images)
            .onChange(of: photo) { _, item in
                guard let item, let model = appModel else { return }
                photo = nil
                TicketFiles.intake(model, local: local) {
                    guard let data = try? await item.loadTransferable(type: Data.self) else { return nil }
                    return await TicketFiles.load(image: data, app: model.app, origin: source, event: event)
                }
            }
            .sheet(
                item: Binding(get: { intake }, set: { appModel?.root.ticketIntake = $0 }),
                onDismiss: { if let next = appModel?.root.ticketNext { appModel?.root.ticketNext = nil; shown = next } }
            ) { TicketIntakeSheet(intake: $0) }
            .fullScreenCover(item: $shown) { TicketViewer(ticketID: $0.id, invite: $0.invite) }
    }
}

struct WalletTicketCard: View {
    let ticket: WalletTicket
    var punched = false
    /// Фарба жанру події, до якої прив'язаний квиток; без події — «інше».
    var category: EventCategory = .unknown
    /// Колода гаманця: квитки їздять, тож тінь — зсунута підкладка.
    var drop = false
    @Environment(\.dynamicTypeSize) private var typeSize
    /// На великому шрифті корінець ширшає в півтора раза: два рядки обрізали б назву й місце.
    private var lines: Int? { typeSize.isAccessibilitySize ? nil : 2 }

    var body: some View {
        let date = parseEventDate(ticket.startsAt)
        StubTicket(paint: paint(category), stub: 76, radius: 18, drop: drop) {
            VStack(spacing: 5) {
                if let date {
                    Text(formatter(zone: ticket.timeZone, "HH:mm").string(from: date))
                        .font(PoruchFont.figure(30, .title)).monospacedDigit().minimumScaleFactor(0.6).lineLimit(1)
                    Text(formatter(zone: ticket.timeZone, "EE d.MM").string(from: date).uppercased())
                        .font(PoruchFont.ticket(10, .caption2)).kerning(0.5).lineLimit(1).minimumScaleFactor(0.7)
                }
            }
            .foregroundStyle(paintInk(category)).padding(.horizontal, Space.xs)
        } content: {
            VStack(alignment: .leading, spacing: 6) {
                Text(ticket.title).font(PoruchFont.ticket(22)).foregroundStyle(Palette.paperInk).lineLimit(lines)
                    .multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                if let place = ticket.place, !place.isEmpty {
                    Text(place).textFont(13, .medium).foregroundStyle(Palette.paperInkSoft).lineLimit(lines)
                }
                Text((ticketSeats(ticket) ?? Copy.wallet_count(Int(ticket.count))).uppercased())
                    .font(PoruchFont.ticket(13, .caption)).kerning(0.6).foregroundStyle(Palette.paperInk).lineLimit(lines)
            }
            .padding(.horizontal, 16).padding(.vertical, 14)
        }
        .frame(minHeight: 132)
        .overlay(alignment: .topTrailing) {
            if punched { Circle().fill(Palette.canvas).frame(width: 12, height: 12).padding(14).accessibilityHidden(true) }
        }
        .opacity(punched ? 0.7 : 1)
        .accessibilityElement(children: .combine)
        // Минулий — словами для VoiceOver: пробиття видно лише оком.
        .accessibilityLabel(
            [ticket.title, ticketWhen(ticket), ticket.place ?? "", ticketSeats(ticket) ?? Copy.wallet_count(Int(ticket.count)), punched ? Copy.event_ended : ""]
                .filter { !$0.isEmpty }.joined(separator: ", ")
        )
        .accessibilityAddTraits(.isButton)
    }
}
