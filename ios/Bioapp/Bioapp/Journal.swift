import Foundation

struct ProductRow: Identifiable, Codable, Equatable {
    var id = UUID()
    let text: String
    var typed: Bool? = nil // Older journals have no provenance field.
}

struct JournalData: Codable {
    var days: [String: [ProductRow]] = [:]
    var draft: String = ""
}

struct JournalFile {
    let url: URL
    private(set) var data = JournalData()

    init(url: URL) { self.url = url }

    static func dayKey(_ date: Date, timeZone: TimeZone = .current) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        let parts = calendar.dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", parts.year!, parts.month!, parts.day!)
    }

    mutating func load() throws {
        do {
            data = try JSONDecoder().decode(JournalData.self, from: Data(contentsOf: url))
        } catch let error as CocoaError where error.code == .fileReadNoSuchFile {
            data = JournalData()
        }
    }

    mutating func saveDraft(_ text: String) throws {
        guard data.draft != text else { return }
        var next = data
        next.draft = text
        try write(next)
    }

    enum EntrySource { case dictation, keyboard }

    mutating func append(_ texts: [String], day: String, source: EntrySource = .dictation) throws {
        var next = data
        let rows = texts.map { ProductRow(text: $0, typed: source == .keyboard ? true : nil) }
        next.days[day, default: []].append(contentsOf: rows)
        if source == .dictation { next.draft = "" }
        try write(next)
    }

    mutating func edit(_ row: UUID, day: String, texts: [String]) throws {
        guard var rows = data.days[day], let index = rows.firstIndex(where: { $0.id == row }) else { return }
        var next = data
        let replacements = texts.enumerated().map { offset, text in
            ProductRow(id: offset == 0 ? row : UUID(), text: text, typed: true)
        }
        rows.replaceSubrange(index...index, with: replacements)
        next.days[day] = rows
        try write(next)
    }

    private mutating func write(_ next: JournalData) throws {
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        var options: Data.WritingOptions = .atomic
        #if os(iOS)
        options.insert(.completeFileProtectionUntilFirstUserAuthentication)
        #endif
        try JSONEncoder().encode(next).write(to: url, options: options)
        data = next
    }
}
