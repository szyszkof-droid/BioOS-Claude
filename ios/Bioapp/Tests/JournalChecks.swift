import Foundation

// Compile with the real Journal.swift. No microphone, test host or account required.
@main
struct JournalChecks {
    static func main() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("bioapp-tests-" + UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: dir) }
        let file = dir.appendingPathComponent("journal.json")
        var book = JournalFile(url: file)
        try book.load()
        precondition(book.data.days.isEmpty)

        let warsaw = TimeZone(identifier: "Europe/Warsaw")!
        let midnight = ISO8601DateFormatter().date(from: "2026-11-21T23:00:00Z")!
        let yesterday = JournalFile.dayKey(midnight.addingTimeInterval(-1), timeZone: warsaw)
        let today = JournalFile.dayKey(midnight, timeZone: warsaw)
        precondition(yesterday == "2026-11-21" && today == "2026-11-22")

        try book.append(["200 g ryżu", "2 jajka"], day: yesterday)
        try book.saveDraft("szklanka wody")
        var reopened = JournalFile(url: file)
        try reopened.load()
        precondition(reopened.data.draft == "szklanka wody")
        try reopened.append(["szklanka wody"], day: yesterday)
        try reopened.append(["2 jajka"], day: today)
        try book.load()
        precondition(book.data.draft.isEmpty)
        precondition(book.data.days[yesterday]?.map(\.text) == ["200 g ryżu", "2 jajka", "szklanka wody"])
        precondition(book.data.days[today]?.map(\.text) == ["2 jajka"])
        let first = book.data.days[yesterday]!.first!.id
        try book.edit(first, day: yesterday, texts: ["100 g ryżu", "100 g kaszy"])
        precondition(book.data.days[yesterday]?.first?.id == first)
        precondition(book.data.days[yesterday]?.map(\.text).joined(separator: "\n") == "100 g ryżu\n100 g kaszy\n2 jajka\nszklanka wody")

        // Adding to a selected day by keyboard keeps an interrupted voice session.
        try book.saveDraft("1 jabłko")
        try book.append(["1 Milky Way", "200 g cordon bleu"], day: yesterday, source: .keyboard)
        try reopened.load()
        let rows = reopened.data.days[yesterday]!
        precondition(rows.suffix(2).map(\.text).joined(separator: "\n") == "1 Milky Way\n200 g cordon bleu")
        precondition(rows.last?.text == "200 g cordon bleu")
        precondition(rows.last?.typed == true && rows.first?.typed == true)
        precondition(reopened.data.draft == "1 jabłko")
        precondition(reopened.data.days[today]?.map(\.text) == ["2 jajka"])
        let legacy = Data(#"{"days":{"2026-11-21":[{"id":"5BBC13E6-0866-40D5-9C57-B9B0D49E4913","text":"ryż"}]},"draft":""}"#.utf8)
        let earlier = try JSONDecoder().decode(JournalData.self, from: legacy)
        precondition(earlier.days[yesterday]?.first?.text == "ryż" && earlier.days[yesterday]?.first?.typed == nil)

        // A failed write must leave the last in-memory snapshot intact.
        var invalid = JournalFile(url: file.appendingPathComponent("invalid"))
        do {
            try invalid.append(["masło"], day: today)
            preconditionFailure("Expected a write error")
        } catch { precondition(invalid.data.days.isEmpty) }
        print("Journal checks passed")
    }
}
