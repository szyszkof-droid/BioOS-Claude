import AVFoundation
import Foundation
import Speech

enum CaptureError: LocalizedError, Equatable {
    case microphone, speech, unavailable, noInput

    var errorDescription: String? {
        switch self {
        case .microphone: return "Włącz dostęp do mikrofonu w ustawieniach Bioapp."
        case .speech: return "Włącz rozpoznawanie mowy w ustawieniach prywatności iPhone’a."
        case .unavailable: return "Polskie dyktowanie jest teraz niedostępne. Sprawdź połączenie z internetem i spróbuj ponownie."
        case .noInput: return "iPhone nie udostępnił mikrofonu. Sprawdź wejście audio i spróbuj ponownie."
        }
    }
}

// One tap stays installed across recognition tasks. Keep the intervening audio
// until the previous request has delivered its final correction.
private final class AudioFeed: @unchecked Sendable {
    private let lock = NSLock()
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var pending: [AVAudioPCMBuffer] = []
    private var quietDuration: TimeInterval = 0
    private var closed = false

    func install(on input: AVAudioInputNode, format: AVAudioFormat) {
        input.installTap(onBus: 0, bufferSize: 1024, format: format) { [self] buffer, _ in
            append(buffer)
        }
    }

    func append(_ buffer: AVAudioPCMBuffer) {
        lock.lock()
        defer { lock.unlock() }
        guard !closed else { return }
        if let channel = buffer.floatChannelData?[0], buffer.frameLength > 0 {
            var peak: Float = 0
            for i in stride(from: 0, to: Int(buffer.frameLength), by: 8) {
                peak = max(peak, abs(channel[i]))
            }
            quietDuration = peak < 0.015 ? quietDuration + Double(buffer.frameLength) / buffer.format.sampleRate : 0
        }
        if let request {
            request.append(buffer)
        } else if let copy = AVAudioPCMBuffer(pcmFormat: buffer.format, frameCapacity: buffer.frameLength) {
            // Tap buffers are owned by the engine and may be reused.
            copy.frameLength = buffer.frameLength
            let source = UnsafeMutableAudioBufferListPointer(buffer.mutableAudioBufferList)
            let target = UnsafeMutableAudioBufferListPointer(copy.mutableAudioBufferList)
            for (src, dst) in zip(source, target) {
                if let a = src.mData, let b = dst.mData {
                    memcpy(b, a, Int(min(src.mDataByteSize, dst.mDataByteSize)))
                }
            }
            pending.append(copy)
        }
    }

    func attach(_ next: SFSpeechAudioBufferRecognitionRequest) {
        lock.lock()
        defer { lock.unlock() }
        for buffer in pending { next.append(buffer) }
        pending.removeAll(keepingCapacity: true)
        request = next
    }

    func detach() {
        lock.lock()
        let old = request
        request = nil
        lock.unlock()
        old?.endAudio()
    }

    var isQuiet: Bool {
        lock.lock()
        defer { lock.unlock() }
        return quietDuration >= 0.4
    }

    func close() {
        lock.lock()
        closed = true
        request = nil
        pending.removeAll()
        lock.unlock()
    }
}

@MainActor
final class SpeechInput {
    private let recognizer = SFSpeechRecognizer(locale: Locale(identifier: "pl-PL"))
    private var engine: AVAudioEngine?
    private var feed: AudioFeed?
    private var recognition: SFSpeechRecognitionTask?
    private var rotation: Task<Void, Never>?
    private var sessionID: UUID?
    private var requestID: UUID?
    private var committed = ""
    private var interim = ""
    private var interimEnd: TimeInterval = 0
    private var previousFirst: TimeInterval = 0
    private var sessionActive = false
    private var onText: ((String) -> Void)?
    private var onError: ((String) -> Void)?

    private var vocabulary: [String] = []

    func start(vocabulary: [String], onText: @escaping (String) -> Void, onError: @escaping (String) -> Void) async throws {
        stop()
        self.vocabulary = vocabulary
        let id = UUID()
        sessionID = id
        self.onText = onText
        self.onError = onError
        let mic = await AVAudioApplication.requestRecordPermission()
        guard sessionID == id else { throw CancellationError() }
        guard mic else { throw CaptureError.microphone }
        let permission = await withCheckedContinuation { continuation in
            SFSpeechRecognizer.requestAuthorization { continuation.resume(returning: $0) }
        }
        guard sessionID == id else { throw CancellationError() }
        guard permission == .authorized else { throw CaptureError.speech }
        guard let recognizer, recognizer.isAvailable else { throw CaptureError.unavailable }
        let audio = AVAudioSession.sharedInstance()
        try audio.setCategory(.record, mode: .measurement, options: [.allowBluetooth])
        try? audio.setAllowHapticsAndSystemSoundsDuringRecording(true)
        // Siri can still own the audio route as the app enters the foreground.
        for attempt in 0..<8 {
            guard sessionID == id else { throw CancellationError() }
            do {
                try audio.setActive(true)
                sessionActive = true
                let engine = AVAudioEngine()
                let input = engine.inputNode
                let format = input.outputFormat(forBus: 0)
                guard format.sampleRate > 0, format.channelCount > 0 else { throw CaptureError.noInput }
                let feed = AudioFeed()
                feed.install(on: input, format: format)
                self.engine = engine
                self.feed = feed
                engine.prepare()
                try engine.start()
                startRequest()
                return
            } catch {
                tearDownEngine()
                if attempt == 7 { throw error }
                try await Task.sleep(for: .milliseconds(350))
            }
        }
    }

    private func startRequest() {
        guard let recognizer, recognizer.isAvailable, let feed else {
            onError?(CaptureError.unavailable.localizedDescription)
            return
        }
        let id = UUID()
        requestID = id
        let request = SFSpeechAudioBufferRecognitionRequest()
        request.shouldReportPartialResults = true
        request.addsPunctuation = true
        request.taskHint = .dictation
        request.requiresOnDeviceRecognition = recognizer.supportsOnDeviceRecognition
        request.contextualStrings = vocabulary
        recognition = recognizer.recognitionTask(with: request) { [weak self] result, error in
            Task { @MainActor in self?.receive(result, error: error, id: id) }
        }
        feed.attach(request)
        rotation = Task { [weak self] in
            do {
                try await Task.sleep(for: .seconds(45))
                for _ in 0..<16 where !feed.isQuiet { try await Task.sleep(for: .milliseconds(500)) }
                guard self?.requestID == id else { return }
                feed.detach()
                // Some recognizers don't issue a final callback after endAudio.
                try await Task.sleep(for: .seconds(4))
                self?.nextRequest(after: id)
            } catch { }
        }
    }

    private func receive(_ result: SFSpeechRecognitionResult?, error: Error?, id: UUID) {
        guard requestID == id else { return }
        if let result {
            let transcription = result.bestTranscription
            if let first = transcription.segments.first, let last = transcription.segments.last {
                // Some OS versions start the partial transcript over after a pause
                // while the request itself is still running. Compare acoustic times.
                if !interim.isEmpty, first.timestamp > previousFirst + 0.4, first.timestamp >= interimEnd - 0.05 {
                    committed = joined(committed, interim) + " |"
                }
                previousFirst = first.timestamp
                interimEnd = last.timestamp + last.duration
                interim = Self.markPauses(in: transcription)
                onText?(joined(committed, interim))
            }
        }
        guard requestID == id else { return } // The command may already have stopped the mic.
        if result?.isFinal == true {
            nextRequest(after: id)
        } else if let error = error as NSError? {
            if error.domain == "kAFAssistantErrorDomain" && error.code == 1110 {
                nextRequest(after: id) // Silence is not an end-of-list command.
            } else {
                onError?("Przerwano dyktowanie. " + error.localizedDescription)
            }
        }
    }

    private static func markPauses(in text: SFTranscription) -> String {
        let output = NSMutableString(string: text.formattedString)
        for (left, right) in zip(text.segments, text.segments.dropFirst()).reversed() {
            let offset = right.substringRange.location
            if right.timestamp - left.timestamp - left.duration >= 0.85, offset <= output.length {
                output.insert(" | ", at: offset)
            }
        }
        return output as String
    }

    private func joined(_ left: String, _ right: String) -> String {
        [left, right].filter { !$0.isEmpty }.joined(separator: " ")
    }

    private func nextRequest(after id: UUID) {
        guard requestID == id else { return }
        requestID = nil
        rotation?.cancel()
        feed?.detach()
        recognition?.cancel()
        committed = joined(committed, interim)
        if !interim.isEmpty && feed?.isQuiet == true { committed += " |" }
        interim = ""
        interimEnd = 0
        previousFirst = 0
        startRequest()
    }

    private func tearDownEngine() {
        feed?.close()
        if let engine {
            engine.stop()
            engine.inputNode.removeTap(onBus: 0)
        }
        engine = nil
        feed = nil
    }

    func stop() {
        sessionID = nil
        requestID = nil
        rotation?.cancel()
        rotation = nil
        tearDownEngine()
        recognition?.cancel()
        recognition = nil
        if sessionActive {
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
            sessionActive = false
        }
        committed = ""
        interim = ""
        interimEnd = 0
        previousFirst = 0
        onText = nil
        onError = nil
    }
}
