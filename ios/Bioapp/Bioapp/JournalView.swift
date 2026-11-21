import AVFoundation
import SwiftUI
import UIKit

private let polish = Locale(identifier: "pl_PL")

private enum Panel: Identifiable {
    case calendar, settings, help, write(Date, ProductRow?)

    var id: String {
        switch self {
        case .calendar: return "calendar"
        case .settings: return "settings"
        case .help: return "help"
        case let .write(_, row): return row?.id.uuidString ?? "add"
        }
    }
}

struct JournalView: View {
    @ObservedObject var notebook: Notebook
    @Environment(\.scenePhase) private var phase
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var panel: Panel?
    @State private var copied: String?
    @State private var clearCopy: Task<Void, Never>?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    dateHeader
                    captureCard
                    if let problem = notebook.problem {
                        VStack(alignment: .leading, spacing: 6) {
                            Label(problem, systemImage: "exclamationmark.circle").font(.callout)
                            if notebook.needsSettings, let url = URL(string: UIApplication.openSettingsURLString) {
                                Link("Otwórz ustawienia", destination: url)
                            }
                        }
                        .accessibilityElement(children: .combine)
                    } else if let note = notebook.note {
                        Label(note, systemImage: "checkmark.circle.fill").font(.callout).foregroundStyle(JournalStyle.tint)
                    }
                    if notebook.hasDraft { draftSection }
                    dayTable
                }
                .padding(.horizontal, 20).padding(.vertical, 16)
                .frame(maxWidth: 620)
                .frame(maxWidth: .infinity)
            }
            .background(JournalStyle.paper)
            .navigationTitle("Bioapp")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button { show(.settings) } label: { Image(systemName: "gearshape") }
                        .accessibilityLabel("Ustawienia")
                }
                ToolbarItem(placement: .principal) {
                    HStack(spacing: 7) {
                        Image("BioappMark").resizable().frame(width: 26, height: 26)
                            .clipShape(RoundedRectangle(cornerRadius: 7)).accessibilityHidden(true)
                        Text("Bioapp").font(.headline.weight(.semibold))
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button { show(.help) } label: {
                        Image(systemName: "questionmark.circle").font(.title3.weight(.medium))
                            .frame(minWidth: 44, minHeight: 44)
                    }
                    .accessibilityLabel("Pomoc").accessibilityHint("Jak korzystać z Bioapp")
                }
            }
            .sheet(item: $panel, onDismiss: { notebook.endRowEditing() }) { panel in
                switch panel {
                case .calendar:
                    NavigationStack {
                        CalendarSheet(selected: notebook.selectedDate, marked: Set(notebook.days.keys)) { date in
                            notebook.selectedDate = date
                            self.panel = nil
                        }
                        .padding(.horizontal)
                        .navigationTitle("Wybierz dzień")
                        .navigationBarTitleDisplayMode(.inline)
                        .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Gotowe") { self.panel = nil } } }
                    }
                    .presentationDetents([.height(500), .large])
                case .settings: SettingsSheet()
                case .help: HelpView()
                case let .write(date, row):
                    RowEditor(row: row, date: date) { notebook.saveTypedRows(for: date, text: $0, replacing: row) }
                }
            }
        }
        .tint(JournalStyle.tint)
        .onChange(of: phase, initial: true) { _, next in
            if next == .active { notebook.arrive(allowAutomaticStart: panel == nil) }
            if next == .inactive { notebook.resignActive() }
            if next == .background { notebook.leave() }
        }
        .onChange(of: notebook.mode) { _, next in if next == .preparing { panel = nil } }
        .onReceive(NotificationCenter.default.publisher(for: .NSCalendarDayChanged)) { _ in notebook.clockChanged() }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.significantTimeChangeNotification)) { _ in notebook.clockChanged() }
        .onReceive(NotificationCenter.default.publisher(for: AVAudioSession.interruptionNotification)) { notification in
            guard notebook.mode == .listening,
                  let type = notification.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
                  type == AVAudioSession.InterruptionType.began.rawValue else { return }
            notebook.pause("Mikrofon został zajęty. Możesz wznowić dyktowanie.")
        }
        .onReceive(NotificationCenter.default.publisher(for: AVAudioSession.routeChangeNotification)) { notification in
            guard notebook.mode == .listening,
                  let reason = notification.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt,
                  reason == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue else { return }
            notebook.pause("Odłączono wejście audio. Możesz wznowić dyktowanie.")
        }
    }

    private var dateHeader: some View {
        let date = notebook.selectedDate
        let weekday = date.formatted(.dateTime.weekday(.wide).locale(polish)).capitalized(with: polish)
        let year = date.formatted(.dateTime.year().locale(polish))
        return VStack(spacing: 12) {
            Button { show(.calendar) } label: {
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(weekday + ", " + year).font(.subheadline.weight(.medium)).foregroundStyle(JournalStyle.tint)
                        Text(date.formatted(.dateTime.day().month(.wide).locale(polish)))
                            .font(.system(.largeTitle, design: .serif, weight: .medium)).foregroundStyle(.primary)
                    }
                    Spacer()
                    Image(systemName: "calendar").frame(width: 46, height: 46)
                        .background(JournalStyle.soft, in: Circle())
                }
            }
            .accessibilityHint("Wybierz dzień w kalendarzu")
            if !typeSize.isAccessibilitySize {
                WeekStrip(selected: date, days: notebook.days) { day in
                    guard !Calendar.current.isDate(day, inSameDayAs: date) else { return }
                    if notebook.mode != .idle { notebook.pause() }
                    notebook.selectedDate = day
                    copied = nil
                }
            }
        }
    }

    private var captureCard: some View {
        VStack(alignment: .leading, spacing: 11) {
            HStack(spacing: 8) {
                Text(captureTitle).font(.system(.title, design: .rounded, weight: .semibold))
                Spacer(minLength: 0)
                if !typeSize.isAccessibilitySize { VoiceRibbon().frame(width: 65, height: 32) }
            }
            Text(captureHint).font(.subheadline).foregroundStyle(.white.opacity(0.88))
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 6) { inputButtons }
                VStack(alignment: .leading, spacing: 6) { inputButtons }
            }
            .padding(.top, 4)
            if notebook.mode == .idle && notebook.hasDraft {
                Button("Zapisz dyktowaną listę") { notebook.finish() }
                    .buttonStyle(VoiceActionStyle(primary: false))
            }
        }
        .foregroundStyle(.white)
        .padding(19).frame(maxWidth: .infinity, alignment: .leading)
        .background(LinearGradient(colors: [JournalStyle.pine, Color(red: 0.14, green: 0.31, blue: 0.22)], startPoint: .topLeading, endPoint: .bottomTrailing),
                    in: RoundedRectangle(cornerRadius: 24, style: .continuous))
    }

    @ViewBuilder private var inputButtons: some View {
        if notebook.mode == .idle {
            Button { notebook.start() } label: {
                Label(notebook.hasDraft ? "Wznów" : "Dyktuj produkty", systemImage: "mic.fill")
            }.buttonStyle(VoiceActionStyle(primary: true))
        } else {
            Button { notebook.pause() } label: {
                Label("Wyłącz mikrofon", systemImage: "stop.fill")
            }.buttonStyle(VoiceActionStyle(primary: true))
        }
        Button { show(.write(notebook.selectedDate, nil)) } label: {
            Label("Wpisz ręcznie", systemImage: "pencil")
        }.buttonStyle(VoiceActionStyle(primary: false))
    }

    private var captureTitle: String {
        switch notebook.mode {
        case .preparing: return "Włączam mikrofon…"
        case .listening: return "Słucham"
        case .idle: return notebook.hasDraft ? "Szkic listy" : "Dyktowanie"
        }
    }

    private var captureHint: String {
        switch notebook.mode {
        case .preparing: return "Zacznij mówić, gdy zobaczysz „Słucham”."
        case .listening: return "Wymień produkty. Powiedz „to wszystko”, aby zapisać."
        case .idle: return notebook.hasDraft ? "Mikrofon wyłączony. Możesz dokończyć listę lub ją zapisać." : "Mikrofon wyłączony."
        }
    }

    private var draftSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Dyktowana lista").font(.headline)
            ForEach(Array(notebook.preview.enumerated()), id: \.offset) { entry in
                Text(entry.element)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.leading, 12)
                    .overlay(alignment: .leading) { Capsule().fill(JournalStyle.tint).frame(width: 2) }
            }
        }
        .padding(16).background(JournalStyle.soft, in: RoundedRectangle(cornerRadius: 16))
    }

    private var dayTable: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Tabela dnia").font(.system(.title2, design: .serif, weight: .semibold))
                Spacer()
                if !notebook.selectedRows.isEmpty {
                    Button {
                        copy(notebook.selectedRows.map(\.text).joined(separator: "\n"), key: JournalFile.dayKey(notebook.selectedDate))
                    } label: {
                        let done = copied == JournalFile.dayKey(notebook.selectedDate)
                        Label(done ? "Skopiowano" : "Kopiuj dzień", systemImage: done ? "checkmark" : "doc.on.doc")
                            .font(.subheadline.weight(.medium))
                    }.frame(minHeight: 44)
                }
            }
            if notebook.selectedRows.isEmpty {
                Label("Brak zapisanych produktów.", systemImage: "list.bullet")
                    .font(.callout).foregroundStyle(.secondary).padding(20)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .journalSurface()
            } else {
                LazyVStack(spacing: 0) {
                    ForEach(notebook.selectedRows) { row in
                        HStack(spacing: 4) {
                            Button { show(.write(notebook.selectedDate, row)) } label: {
                                Text(row.text).foregroundStyle(.primary)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .padding(.vertical, 13).contentShape(Rectangle())
                            }
                            .accessibilityHint("Popraw treść wiersza")
                            Button { copy(row.text, key: row.id.uuidString) } label: {
                                Label("Kopiuj", systemImage: copied == row.id.uuidString ? "checkmark" : "doc.on.doc")
                                    .font(.caption.weight(.medium)).padding(.horizontal, 6).frame(minHeight: 44)
                            }.accessibilityLabel("Kopiuj " + row.text)
                        }
                        if row.id != notebook.selectedRows.last?.id { Divider() }
                    }
                }
                .padding(.leading, 16).padding(.trailing, 4)
                .journalSurface()
            }
        }
    }

    private func show(_ destination: Panel) {
        if case .write = destination {
            notebook.beginRowEditing()
        } else if notebook.mode != .idle {
            notebook.pause()
        }
        panel = destination
    }

    private func copy(_ text: String, key: String) {
        UIPasteboard.general.string = text
        copied = key
        UIAccessibility.post(notification: .announcement, argument: "Skopiowano")
        clearCopy?.cancel()
        clearCopy = Task {
            try? await Task.sleep(for: .seconds(2))
            if !Task.isCancelled { copied = nil }
        }
    }
}

private struct CalendarSheet: UIViewRepresentable {
    let selected: Date
    let marked: Set<String>
    let pick: (Date) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIView(context: Context) -> UICalendarView {
        let view = UICalendarView()
        var calendar = Calendar(identifier: .gregorian)
        calendar.locale = polish
        calendar.firstWeekday = 2
        view.calendar = calendar
        view.locale = polish
        view.delegate = context.coordinator
        let selection = UICalendarSelectionSingleDate(delegate: context.coordinator)
        view.selectionBehavior = selection
        let components = calendar.dateComponents([.year, .month, .day], from: selected)
        selection.setSelected(components, animated: false)
        view.setVisibleDateComponents(components, animated: false)
        return view
    }

    func updateUIView(_ view: UICalendarView, context: Context) { }

    final class Coordinator: NSObject, UICalendarViewDelegate, UICalendarSelectionSingleDateDelegate {
        let sheet: CalendarSheet
        init(_ sheet: CalendarSheet) { self.sheet = sheet }
        private func date(_ components: DateComponents) -> Date? {
            var parts = components
            parts.hour = 12
            return Calendar(identifier: .gregorian).date(from: parts)
        }
        func dateSelection(_ selection: UICalendarSelectionSingleDate, didSelectDate components: DateComponents?) {
            if let components, let date = date(components) { sheet.pick(date) }
        }
        func dateSelection(_ selection: UICalendarSelectionSingleDate, canSelectDate components: DateComponents?) -> Bool {
            guard let components, let date = date(components) else { return false }
            return JournalFile.dayKey(date) <= JournalFile.dayKey(Date())
        }
        func calendarView(_ calendarView: UICalendarView, decorationFor components: DateComponents) -> UICalendarView.Decoration? {
            guard let date = date(components), sheet.marked.contains(JournalFile.dayKey(date)) else { return nil }
            return .default(color: .systemGreen, size: .small)
        }
    }
}

private struct RowEditor: View {
    @Environment(\.dismiss) private var dismiss
    @State private var text: String
    @State private var failed = false
    @FocusState private var typing: Bool
    let title: String
    let date: Date
    let save: (String) -> Bool

    init(row: ProductRow?, date: Date, save: @escaping (String) -> Bool) {
        _text = State(initialValue: row?.text ?? "")
        self.title = row == nil ? "Wpisz ręcznie" : "Popraw produkt"
        self.date = date
        self.save = save
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextEditor(text: $text)
                        .frame(minHeight: 110).focused($typing)
                        .autocorrectionDisabled()
                        .accessibilityLabel("Produkty, po jednym w wierszu")
                } header: {
                    Text(date.formatted(.dateTime.day().month(.wide).year().locale(polish)))
                } footer: { Text("Wpisz lub wklej po jednym produkcie w każdej linii.") }
                if failed { Text("Zapis się nie powiódł. Spróbuj ponownie.") }
            }
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .onAppear { typing = true }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Anuluj") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Zapisz") { if save(text) { dismiss() } else { failed = true } }
                        .disabled(text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }.presentationDetents([.medium, .large])
    }
}

private struct SettingsSheet: View {
    @Environment(\.dismiss) private var dismiss
    @AppStorage(Notebook.homePreference) private var returnHome = false
    @AppStorage(Notebook.autoListenPreference) private var autoListen = true
    @AppStorage(Notebook.backgroundDictationPreference) private var backgroundDictation = false
    var body: some View {
        NavigationStack {
            Form {
                Section("Uruchamianie głosem") {
                    Text("Na iOS 18 lub nowszym utwórz skrót z czynnością Bioapp „Dyktuj produkty”. W Ustawienia → Dostępność → Skróty głosowe przypisz do niego frazę „hej bajo”.")
                    Text("Powiedz „hej bajo”, poczekaj na wibrację lub przyciemnienie ekranu i dopiero wtedy wymień produkty. Możesz też użyć angielskiej komendy „Hey Siri, open Bioapp”.")
                }
                Section("Po zapisaniu listy") {
                    Toggle("Wróć na ekran początkowy", isOn: $returnHome)
                    Text("W aplikacji Skróty utwórz skrót „Powrót Bioapp”. Dodaj do niego jedną czynność przejścia do ekranu początkowego (Go to Home Screen), a następnie włącz powrót powyżej.")
                        .font(.footnote).foregroundStyle(.secondary)
                }
                Section("Dyktowanie") {
                    Toggle("Włączaj mikrofon po otwarciu", isOn: $autoListen)
                    Text("Zacznij następny produkt od ilości lub zrób krótką przerwę. Słowo „dalej” wymusza nowy wiersz. „To wszystko” zapisuje listę i wyłącza mikrofon.")
                }
                Section {
                    Toggle("Dyktuj po zablokowaniu ekranu", isOn: $backgroundDictation)
                } header: { Text("Ekran podczas dyktowania") } footer: {
                    Text("Po włączeniu mikrofonu jasność spada do minimum. Z tą opcją możesz zablokować telefon przyciskiem bocznym lub poczekać na automatyczną blokadę. Rozpoczęta sesja słucha także po przełączeniu aplikacji, aż powiesz „to wszystko”.")
                }
            }
            .navigationTitle("Ustawienia").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Gotowe") { dismiss() } } }
        }
    }
}
