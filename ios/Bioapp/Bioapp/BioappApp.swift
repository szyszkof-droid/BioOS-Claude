import AppIntents
import SwiftUI

struct StartDictation: AppIntent {
    static var title: LocalizedStringResource = "Dyktuj produkty"
    static var openAppWhenRun: Bool = true

    @MainActor
    func perform() async throws -> some IntentResult {
        Notebook.shared.requestFromSiri()
        return .result()
    }
}

struct BioappShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: StartDictation(),
            phrases: ["Log food in \(.applicationName)", "Start dictation in \(.applicationName)"],
            shortTitle: "Dyktuj produkty",
            systemImageName: "waveform"
        )
    }
}

@main
struct BioappApp: App {
    @StateObject private var notebook = Notebook.shared

    init() {
        BioappShortcuts.updateAppShortcutParameters()
    }

    var body: some Scene {
        WindowGroup {
            JournalView(notebook: notebook)
                .environment(\.locale, Locale(identifier: "pl_PL"))
        }
    }
}
