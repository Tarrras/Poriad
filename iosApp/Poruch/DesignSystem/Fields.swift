import SwiftUI
import Shared

struct LabelledField<Trailing: View>: View {
    let label: String
    @Binding var text: String
    var placeholder: String = ""
    var hint: String?
    var secure: Bool = false
    var multiline: Bool = false
    /// `.focused` на всьому `LabelledField` не діяв — прив'язка йде на саме поле.
    var focus: FocusState<Bool>.Binding? = nil
    @ViewBuilder var trailing: Trailing
    var body: some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            // Підпис — назва поля для VoiceOver, а не окрема зупинка: інакше заповнене поле озвучувало лише значення.
            Text(label.uppercased()).font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                .accessibilityHidden(true)
            HStack(spacing: Space.sm) {
                Group {
                    if secure {
                        SecureField(label, text: $text, prompt: Text(placeholder).foregroundStyle(Palette.inkTertiary))
                    } else if multiline {
                        TextField(label, text: $text, prompt: Text(placeholder).foregroundStyle(Palette.inkTertiary), axis: .vertical)
                            .lineLimit(4...10)
                    } else {
                        TextField(label, text: $text, prompt: Text(placeholder).foregroundStyle(Palette.inkTertiary))
                    }
                }
                .font(PoruchFont.bodyText).foregroundStyle(Palette.ink).tint(Palette.ink).textFieldStyle(.plain)
                .accessibilityHint(hint ?? "")
                .modifier(FocusIf(focus: focus))
                trailing
            }
            // 56 вміщує 44 pt ціль кінцевого контролу.
            .padding(.horizontal, Space.lg)
            .padding(.vertical, multiline ? Space.md : 0)
            .frame(minHeight: 56, alignment: multiline ? .top : .center)
            .background(Palette.surface, in: RoundedRectangle(cornerRadius: Corner.sm, style: .continuous))
            if let hint {
                // Читається підказкою поля, а не окремою зупинкою.
                Text(hint).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary).accessibilityHidden(true)
            }
        }
    }
}

/// Не компактний `DatePicker`: без мітки він висів з порожнім відступом і писав рік двома цифрами. `nil`, доки дату
/// не обрано, щоб 18+ не проходило саме; барабан — на найпізнішій дозволеній даті, як на Android.
struct BirthDateField: View {
    @Binding var date: Date?
    let range: ClosedRange<Date>
    @State private var open = false

    var body: some View {
        VStack(spacing: 0) {
            Button {
                if date == nil { date = range.upperBound }
                withMotion { open.toggle() }
            } label: {
                HStack(spacing: Space.sm) {
                    Text(date?.formatted(.dateTime.day().month(.wide).year().locale(Locale(identifier: "uk_UA"))) ?? Copy.birth_date_placeholder)
                        .font(PoruchFont.bodyText).foregroundStyle(date == nil ? Palette.inkTertiary : Palette.ink)
                    Spacer(minLength: 0)
                    PoruchIcon(glyph: PoruchIcons.calendar, size: 18)
                        .foregroundStyle(open ? Palette.brand : Palette.inkSecondary)
                }
                .padding(.horizontal, Space.lg).frame(minHeight: 56).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityHint(open ? Copy.a11y_collapse_dates : Copy.a11y_change_date)
            if open {
                DatePicker("", selection: Binding(get: { date ?? range.upperBound }, set: { date = $0 }), in: range, displayedComponents: .date)
                    .datePickerStyle(.wheel).labelsHidden()
                    .environment(\.locale, Locale(identifier: "uk_UA"))
                    .frame(maxWidth: .infinity)
                    .transition(.opacity)
            }
        }
        .background(Palette.surface, in: RoundedRectangle(cornerRadius: Corner.sm, style: .continuous))
        .clipShape(RoundedRectangle(cornerRadius: Corner.sm, style: .continuous))
    }
}

struct AdultCheckbox: View {
    @Binding var checked: Bool
    var body: some View {
        Button { checked.toggle() } label: {
            HStack(alignment: .top, spacing: Space.md) {
                ZStack {
                    RoundedRectangle(cornerRadius: 6, style: .continuous).fill(checked ? Palette.brand : Palette.surface)
                    RoundedRectangle(cornerRadius: 6, style: .continuous).strokeBorder(checked ? Palette.brand : Palette.inkTertiary, lineWidth: 2)
                    if checked { PoruchIcon(glyph: PoruchIcons.check, size: 16).foregroundStyle(Palette.onBrand) }
                }
                .frame(width: 24, height: 24)
                VStack(alignment: .leading, spacing: 2) {
                    Text(Copy.adult_confirm).font(PoruchFont.bodyText).foregroundStyle(Palette.ink)
                    Text(Copy.adult_confirm_hint).font(PoruchFont.caption).foregroundStyle(Palette.inkTertiary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .frame(minHeight: 44).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(checked ? [.isToggle, .isSelected] : .isToggle)
        .motion(value: checked)
    }
}

/// Частина години сталої ширини, щоб поля початку й кінця стояли колонками. Те саме, що `DateTimeField` на Android.
struct DateTimeField: View {
    let label: String
    let date: String
    let time: String
    let onDate: () -> Void
    let onTime: () -> Void

    @ScaledMetric(relativeTo: .body) private var timeWidth: CGFloat = 112
    @Environment(\.dynamicTypeSize) private var typeSize
    private var stacked: Bool { typeSize.isAccessibilitySize }

    var body: some View {
        let row = stacked ? AnyLayout(VStackLayout(spacing: 0)) : AnyLayout(HStackLayout(spacing: 0))
        VStack(alignment: .leading, spacing: Space.sm) {
            Text(label.uppercased()).font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary)
                .accessibilityHidden(true)
            row {
                part(PoruchIcons.calendar, date.isEmpty ? Copy.pick_date : date, blank: date.isEmpty,
                     label: "\(label): \(date.isEmpty ? Copy.pick_date : date)", action: onDate)
                part(PoruchIcons.clock, time.isEmpty ? Copy.time : time, blank: time.isEmpty,
                     label: "\(label), \(Copy.time.lowercased()): \(time.isEmpty ? Copy.pick_time : time)", action: onTime)
                    .frame(width: stacked ? nil : min(timeWidth, 168))
                    // Накладкою, а не в ряду: у `fixedSize` фігура брала свої 10 pt висоти, і лінії не було.
                    .overlay(alignment: stacked ? .top : .leading) { TearLine(across: stacked) }
            }
            .fixedSize(horizontal: false, vertical: true)
            .background(Palette.surface)
            .clipShape(RoundedRectangle(cornerRadius: Corner.sm, style: .continuous))
        }
    }

    private func part(_ glyph: PoruchGlyph, _ text: String, blank: Bool, label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: Space.md) {
                PoruchIcon(glyph: glyph, size: 20).foregroundStyle(Palette.inkSecondary)
                Text(text).font(PoruchFont.bodyText).monospacedDigit().lineLimit(1).minimumScaleFactor(0.7)
                    .foregroundStyle(blank ? Palette.inkTertiary : Palette.ink)
            }
            .padding(.horizontal, Space.lg)
            .frame(maxWidth: .infinity, minHeight: 56, maxHeight: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(FieldPartStyle())
        .accessibilityLabel(label)
    }
}

/// Тьмяніє, а не просідає: просіла б лише половина поля, і перфорація роз'їхалась би.
private struct FieldPartStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.overlay { if configuration.isPressed { Palette.brand.opacity(0.08) } }
    }
}

/// Тиждень з понеділка, дні — у поясі події; сітка міняє лише день, година лишається. Двійник `DatePicker` у кольорах
/// токенів на Android.
struct CalendarGrid: View {
    @Binding var selection: Date
    let minimum: Date
    let zone: String
    /// Перший день показаного місяця.
    @State private var month: Date
    @ScaledMetric(relativeTo: .body) private var dot: CGFloat = 40

    init(selection: Binding<Date>, minimum: Date, zone: String) {
        _selection = selection
        self.minimum = minimum
        self.zone = zone
        _month = State(initialValue: Self.weekCalendar(zone).dateInterval(of: .month, for: selection.wrappedValue)?.start ?? selection.wrappedValue)
    }

    private static func weekCalendar(_ zone: String) -> Calendar {
        var week = calendar(zone: zone)
        week.firstWeekday = 2
        return week
    }
    private var cal: Calendar { Self.weekCalendar(zone) }

    var body: some View {
        VStack(spacing: Space.sm) {
            header
            HStack(spacing: 0) {
                ForEach(weekdays, id: \.self) { name in
                    Text(name).font(PoruchFont.overline).kerning(1.0).foregroundStyle(Palette.inkTertiary).frame(maxWidth: .infinity)
                }
            }
            .accessibilityHidden(true)
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 0), count: 7), spacing: Space.xs) {
                ForEach(Array(days.enumerated()), id: \.offset) { _, day in
                    if let day { cell(day) } else { Color.clear.frame(height: 44) }
                }
            }
        }
    }

    private var header: some View {
        HStack(spacing: 0) {
            Text(title(month)).font(PoruchFont.brandTitle3).foregroundStyle(Palette.ink).accessibilityAddTraits(.isHeader)
            Spacer(minLength: Space.sm)
            turn(-1, glyph: PoruchIcons.chevronLeft, label: Copy.previous_month,
                 enabled: month > (cal.dateInterval(of: .month, for: minimum)?.start ?? minimum))
            turn(1, glyph: PoruchIcons.chevronRight, label: Copy.next_month, enabled: true)
        }
    }

    private func turn(_ delta: Int, glyph: PoruchGlyph, label: String, enabled: Bool) -> some View {
        Button {
            if let next = cal.date(byAdding: .month, value: delta, to: month) { withMotion { month = next } }
        } label: {
            PoruchIcon(glyph: glyph, size: 20).tapTarget()
        }
        .buttonStyle(PressableStyle(pressedScale: 0.9))
        .foregroundStyle(enabled ? Palette.ink : Palette.inkTertiary.opacity(0.5))
        .disabled(!enabled)
        .accessibilityLabel(label)
    }

    private var days: [Date?] {
        guard let range = cal.range(of: .day, in: .month, for: month) else { return [] }
        let lead = (cal.component(.weekday, from: month) - cal.firstWeekday + 7) % 7
        return Array(repeating: nil, count: lead) + range.map { cal.date(byAdding: .day, value: $0 - 1, to: month) }
    }

    private var weekdays: [String] {
        let names = cal.shortStandaloneWeekdaySymbols
        return (0..<7).map { names[($0 + cal.firstWeekday - 1) % 7].uppercased() }
    }

    private func cell(_ day: Date) -> some View {
        let chosen = cal.isDate(day, inSameDayAs: selection)
        let open = day >= cal.startOfDay(for: minimum)
        let side = min(dot, 44)
        return Button { pick(day) } label: {
            Text("\(cal.component(.day, from: day))")
                .font(PoruchFont.bodyText).fontWeight(chosen ? .semibold : .regular).monospacedDigit()
                .lineLimit(1).minimumScaleFactor(0.7)
                .foregroundStyle(chosen ? Palette.onBrand : open ? Palette.ink : Palette.inkTertiary.opacity(0.5))
                .frame(width: side, height: side)
                .background { if chosen { Circle().fill(Palette.brand) } }
                .overlay { if cal.isDateInToday(day) && !chosen { Circle().strokeBorder(Palette.brand, lineWidth: 1.5) } }
                .frame(maxWidth: .infinity, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle(pressedScale: 0.9))
        .disabled(!open)
        .accessibilityLabel(formatter(zone: zone, "d MMMM, EEEE").string(from: day))
        .accessibilityAddTraits(chosen ? .isSelected : [])
    }

    private func pick(_ day: Date) {
        var parts = cal.dateComponents([.year, .month, .day], from: day)
        let time = cal.dateComponents([.hour, .minute], from: selection)
        parts.hour = time.hour
        parts.minute = time.minute
        guard let date = cal.date(from: parts) else { return }
        withMotion { selection = max(date, minimum) }
    }

    private func title(_ date: Date) -> String {
        let text = formatter(zone: zone, "LLLL yyyy").string(from: date)
        return text.prefix(1).uppercased() + text.dropFirst()
    }
}

extension LabelledField where Trailing == EmptyView {
    init(
        label: String, text: Binding<String>, placeholder: String = "",
        hint: String? = nil, secure: Bool = false, multiline: Bool = false, focus: FocusState<Bool>.Binding? = nil
    ) {
        self.init(label: label, text: text, placeholder: placeholder, hint: hint, secure: secure, multiline: multiline, focus: focus) {
            EmptyView()
        }
    }
}

private struct FocusIf: ViewModifier {
    let focus: FocusState<Bool>.Binding?
    @ViewBuilder func body(content: Content) -> some View {
        if let focus { content.focused(focus) } else { content }
    }
}
