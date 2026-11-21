import SwiftUI
import UIKit

enum JournalStyle {
    static let paper = adaptive(light: 0xF7F6EF, dark: 0x101A15)
    static let surface = adaptive(light: 0xFFFEFA, dark: 0x19271F)
    static let tint = adaptive(light: 0x285B40, dark: 0xC4E6A2)
    static let line = adaptive(light: 0xDCDFD1, dark: 0x39483B)
    static let soft = adaptive(light: 0xE9EFDC, dark: 0x22372A)
    static let pine = Color(red: 0.065, green: 0.215, blue: 0.165)
    static let pistachio = Color(red: 0.855, green: 0.935, blue: 0.680)

    private static func adaptive(light: UInt32, dark: UInt32) -> Color {
        Color(uiColor: UIColor { traits in
            let rgb = traits.userInterfaceStyle == .dark ? dark : light
            return UIColor(red: CGFloat((rgb >> 16) & 255) / 255,
                           green: CGFloat((rgb >> 8) & 255) / 255,
                           blue: CGFloat(rgb & 255) / 255, alpha: 1)
        })
    }
}

extension View {
    func journalSurface() -> some View {
        let shape = RoundedRectangle(cornerRadius: 18, style: .continuous)
        return background(JournalStyle.surface, in: shape)
            .overlay { shape.strokeBorder(JournalStyle.line, lineWidth: 1).allowsHitTesting(false) }
    }
}

struct VoiceActionStyle: ButtonStyle {
    let primary: Bool

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.subheadline.weight(.semibold))
            .padding(.horizontal, 13).frame(minHeight: 44)
            .foregroundStyle(primary ? JournalStyle.pine : Color.white)
            .background(primary ? JournalStyle.pistachio : Color.white.opacity(0.09), in: Capsule())
            .overlay { Capsule().strokeBorder(.white.opacity(primary ? 0 : 0.32), lineWidth: 1) }
            .opacity(configuration.isPressed ? 0.75 : 1)
    }
}

// A printed waveform motif, independent of the microphone signal.
struct VoiceRibbon: View {
    var body: some View {
        Canvas { context, size in
            let heights: [CGFloat] = [0.15, 0.23, 0.36, 0.53, 0.71, 0.48, 0.32, 0.57, 0.88, 1, 0.75, 0.46, 0.30, 0.52, 0.62, 0.43, 0.24, 0.13]
            let step = size.width / CGFloat(heights.count)
            for (i, height) in heights.enumerated() {
                let h = size.height * height
                let rect = CGRect(x: CGFloat(i) * step, y: (size.height - h) / 2, width: step * 0.55, height: h)
                context.fill(Path(roundedRect: rect, cornerRadius: step / 2), with: .color(JournalStyle.pistachio.opacity(0.72)))
            }
        }
        .accessibilityHidden(true)
    }
}

struct WeekStrip: View {
    let selected: Date
    let days: [String: [ProductRow]]
    let select: (Date) -> Void
    private let locale = Locale(identifier: "pl_PL")

    var body: some View {
        var calendar = Calendar(identifier: .gregorian)
        calendar.firstWeekday = 2
        let start = calendar.dateInterval(of: .weekOfYear, for: selected)?.start ?? selected
        let week = (0..<7).compactMap { calendar.date(byAdding: .day, value: $0, to: start) }
        let today = calendar.startOfDay(for: Date())
        return HStack(spacing: 0) {
            ForEach(week, id: \.self) { day in
                let isSelected = calendar.isDate(day, inSameDayAs: selected)
                let hasEntries = !(days[JournalFile.dayKey(day)]?.isEmpty ?? true)
                Button { select(day) } label: {
                    VStack(spacing: 4) {
                        Text(day.formatted(.dateTime.weekday(.abbreviated).locale(locale)))
                            .font(.caption2.weight(.medium))
                        Text(day.formatted(.dateTime.day().locale(locale)))
                            .font(.body.weight(isSelected ? .bold : .medium)).monospacedDigit()
                        Circle().fill(hasEntries ? (isSelected ? JournalStyle.pistachio : JournalStyle.tint) : Color.clear)
                            .frame(width: 4, height: 4)
                    }
                    .frame(maxWidth: .infinity, minHeight: 58)
                    .foregroundStyle(isSelected ? Color.white : .primary)
                    .background(isSelected ? JournalStyle.pine : Color.clear, in: RoundedRectangle(cornerRadius: 12))
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain).disabled(day > today)
                .opacity(day > today ? 0.48 : 1)
                .accessibilityLabel(day.formatted(.dateTime.weekday(.wide).day().month(.wide).year().locale(locale)))
                .accessibilityValue(hasEntries ? "Są wpisy" : "Brak wpisów")
                .accessibilityAddTraits(isSelected ? .isSelected : [])
            }
        }
        .padding(4).journalSurface()
    }
}
