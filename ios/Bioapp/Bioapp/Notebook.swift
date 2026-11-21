import Foundation
import JavaScriptCore
import SwiftUI
import UIKit

@MainActor
final class Notebook: ObservableObject {
    static let shared = Notebook()
    static let homePreference = "returnHomeAfterSaving"
    static let autoListenPreference = "listenWhenOpened"
    static let backgroundDictationPreference = "continueActiveDictationInBackground"
    static let homeShortcut = "Powrót Bioapp"

    enum Mode { case idle, preparing, listening }
    @Published private(set) var mode = Mode.idle
    @Published private(set) var days: [String: [ProductRow]] = [:]
    @Published private(set) var preview: [String] = []
    @Published var selectedDate = Date()
    @Published var note: String?
    @Published private(set) var problem: String?
    @Published private(set) var needsSettings = false

    private let input = SpeechInput()
    private let parse: JSValue
    private let makeHints: JSValue
    private var file: JournalFile
    private var canWrite = false
    private var foreground = false
    private var continueInBackground = false
    private var dimmedDisplay: (screen: UIScreen, brightness: CGFloat)?
    private var shouldStartOnArrival = true
    private var finishedWhileAway = false
    private var intentRequestedStart = false
    private var editingRows = false
    private var sessionID: UUID?
    private var base = ""
    private var transcript = ""
    private var today = JournalFile.dayKey(Date())
    private var pendingDay: (key: String, date: Date)?

    init() {
        guard let context = JSContext(), let path = Bundle.main.url(forResource: "ProductParser", withExtension: "js"),
              let source = try? String(contentsOf: path, encoding: .utf8) else {
            preconditionFailure("ProductParser.js missing from the app bundle")
        }
        context.evaluateScript(source)
        parse = context.objectForKeyedSubscript("parseProducts")
        makeHints = context.objectForKeyedSubscript("speechHints")
        let directory = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        file = JournalFile(url: directory.appendingPathComponent("Bioapp/journal.json"))
        reload()
    }

    var selectedRows: [ProductRow] { days[JournalFile.dayKey(selectedDate)] ?? [] }
    var hasDraft: Bool { !preview.isEmpty }

    private func speechVocabulary() -> [String] {
        var typedRows: [String] = []
        for key in days.keys.sorted(by: >) {
            for row in (days[key] ?? []).reversed() where row.typed == true {
                typedRows.append(row.text)
                if typedRows.count == 200 { break }
            }
            if typedRows.count == 200 { break }
        }
        return makeHints.call(withArguments: [typedRows])?.toArray() as? [String] ?? []
    }

    private func reload() {
        do {
            try file.load()
            canWrite = true
            days = file.data.days
            if transcript.isEmpty {
                transcript = file.data.draft
                updatePreview()
            }
        } catch {
            canWrite = false
            problem = "Nie można odczytać dziennika. Odblokuj iPhone’a i spróbuj ponownie. " + error.localizedDescription
        }
    }

    func arrive(allowAutomaticStart: Bool) {
        foreground = true
        clockChanged()
        dimDisplayIfListening()
        if shouldStartOnArrival {
            shouldStartOnArrival = false
            let autoListen = UserDefaults.standard.object(forKey: Self.autoListenPreference) as? Bool ?? true
            if !editingRows && ((autoListen && allowAutomaticStart) || intentRequestedStart) { start() }
            intentRequestedStart = false
        }
        finishedWhileAway = false
    }

    func resignActive() {
        foreground = false
        restoreDisplay()
    }

    func leave() {
        resignActive()
        if mode == .listening && continueInBackground {
            // Unlocking must not start a second session if the first one finished while locked.
            shouldStartOnArrival = false
            saveDraft()
            return
        }
        shouldStartOnArrival = intentRequestedStart || !finishedWhileAway
        pause()
    }

    func requestFromSiri() {
        guard !editingRows else { return }
        if foreground {
            shouldStartOnArrival = false
            start()
        } else {
            intentRequestedStart = true
            shouldStartOnArrival = true
        }
    }

    func clockChanged() {
        let now = Date()
        let key = JournalFile.dayKey(now)
        if today != key {
            if JournalFile.dayKey(selectedDate) == today || mode != .idle { selectedDate = now }
            today = key
        }
    }

    func start() {
        guard mode == .idle, !editingRows else { return }
        problem = nil
        needsSettings = false
        if !canWrite { reload() }
        guard canWrite else { return }
        if pendingDay != nil { finish(); return }
        selectedDate = Date()
        note = nil
        base = transcript
        let id = UUID()
        sessionID = id
        continueInBackground = UserDefaults.standard.bool(forKey: Self.backgroundDictationPreference)
        mode = .preparing
        Task {
            guard sessionID == id else { return }
            do {
                try await input.start(vocabulary: speechVocabulary(), onText: { [weak self] text in
                    guard let self, self.sessionID == id else { return }
                    self.transcript = [self.base, text].filter { !$0.isEmpty }.joined(separator: " ")
                    if self.updatePreview() { self.finish() }
                }, onError: { [weak self] message in
                    guard let self, self.sessionID == id else { return }
                    self.pause(message)
                })
                guard sessionID == id else { return }
                mode = .listening
                dimDisplayIfListening()
                if foreground { UIImpactFeedbackGenerator(style: .medium).impactOccurred() }
            } catch {
                guard sessionID == id else { return }
                if let reason = error as? CaptureError {
                    needsSettings = reason == .microphone || reason == .speech
                }
                pause(error.localizedDescription)
            }
        }
    }

    @discardableResult private func updatePreview() -> Bool {
        guard let value = parse.call(withArguments: [transcript]),
              let texts = value.forProperty("rows")?.toArray() as? [String] else {
            pause("Nie udało się podzielić dyktowanego tekstu. Zachowano go do ponownej próby.")
            return false
        }
        preview = texts
        return value.forProperty("finished")?.toBool() ?? false
    }

    private func dimDisplayIfListening() {
        guard foreground, mode == .listening else { return }
        UIApplication.shared.isIdleTimerDisabled = !continueInBackground
        guard dimmedDisplay == nil,
              let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene })
                .first(where: { $0.activationState == .foregroundActive }) else { return }
        let screen = scene.screen
        dimmedDisplay = (screen, screen.brightness)
        screen.brightness = 0
    }

    private func restoreDisplay() {
        UIApplication.shared.isIdleTimerDisabled = false
        if let display = dimmedDisplay {
            // An explicit adjustment by the user takes precedence over the old value.
            if display.screen.brightness <= 0.01 { display.screen.brightness = display.brightness }
            dimmedDisplay = nil
        }
    }

    private func releaseMicrophone() {
        sessionID = nil
        input.stop()
        restoreDisplay()
        continueInBackground = false
        mode = .idle
    }

    func pause(_ message: String? = nil) {
        releaseMicrophone()
        if let message { problem = message }
        saveDraft()
    }

    private func saveDraft() {
        guard canWrite else { return }
        do { try file.saveDraft(transcript) }
        catch { problem = "Szkic jest w pamięci aplikacji. Zapis na iPhonie nie powiódł się. " + error.localizedDescription }
    }

    func finish() {
        guard canWrite, sessionID != nil || !transcript.isEmpty else { return }
        // Give the final atomic write time after deactivating background audio.
        let app = UIApplication.shared
        let saveTask = foreground ? UIBackgroundTaskIdentifier.invalid : app.beginBackgroundTask(withName: "Bioapp.save", expirationHandler: nil)
        defer { if saveTask != .invalid { app.endBackgroundTask(saveTask) } }
        let now = Date()
        let target = pendingDay ?? (key: JournalFile.dayKey(now), date: now)
        releaseMicrophone()
        do {
            if preview.isEmpty {
                try file.saveDraft("")
                note = "Zakończono bez produktów."
            } else {
                try file.append(preview, day: target.key)
                days = file.data.days
                selectedDate = target.date
                note = "Produkty zapisane w tabeli dnia."
            }
        } catch {
            pendingDay = target
            problem = "Nie udało się zapisać listy. Stuknij „Zapisz”, aby ponowić. " + error.localizedDescription
            return
        }
        pendingDay = nil
        problem = nil
        transcript = ""
        base = ""
        preview = []
        guard foreground else {
            finishedWhileAway = true
            shouldStartOnArrival = intentRequestedStart
            return
        }
        UINotificationFeedbackGenerator().notificationOccurred(.success)
        if UserDefaults.standard.bool(forKey: Self.homePreference) {
            var url = URLComponents()
            url.scheme = "shortcuts"
            url.host = "run-shortcut"
            url.queryItems = [URLQueryItem(name: "name", value: Self.homeShortcut)]
            if let target = url.url {
                UIApplication.shared.open(target) { [weak self] opened in
                    if !opened { Task { @MainActor in self?.problem = "Nie udało się otworzyć aplikacji Skróty." } }
                }
            }
        }
    }

    func beginRowEditing() {
        editingRows = true
        pause()
    }

    func endRowEditing() { editingRows = false }

    func saveTypedRows(for date: Date, text: String, replacing row: ProductRow? = nil) -> Bool {
        if !canWrite { reload() }
        guard canWrite else { return false }
        let lines = text.components(separatedBy: .newlines).map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        guard !lines.isEmpty else { return false }
        do {
            let day = JournalFile.dayKey(date)
            if let row {
                try file.edit(row.id, day: day, texts: lines)
            } else {
                try file.append(lines, day: day, source: .keyboard)
            }
            days = file.data.days
            selectedDate = date
            note = "Zapisano zmiany w tabeli."
            problem = nil
            needsSettings = false
            return true
        } catch {
            problem = "Nie udało się zapisać wpisu. " + error.localizedDescription
            return false
        }
    }
}
