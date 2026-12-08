package com.bioos.data.voice

import com.bioos.domain.voice.AudioClip
import com.bioos.domain.voice.CaptureEvent
import com.bioos.domain.voice.ClipNormalizer
import com.bioos.domain.voice.DiagItem
import com.bioos.domain.voice.MicCapture
import com.bioos.domain.voice.VadParams
import com.bioos.domain.voice.VoiceSettings
import com.bioos.domain.voice.Wav
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/** Magazyn nagrań testowych (pamięć aplikacji, dostępna dla `adb pull`; nigdzie nie jest wysyłana). */
interface DiagStore {
    /** Katalog z plikami (do pokazania użytkownikowi). */
    val path: String
    fun save(name: String, raw: AudioClip, processed: AudioClip, info: String)
    /** Nazwy, dla których istnieje komplet plików. */
    fun saved(): Set<String>
    fun delete(name: String)
    fun deleteAll(): Int
}

/** Pliki: `<nazwa>_surowy.wav` (to, co daje źródło audio — wejście detektora VAD), `<nazwa>_przetworzony.wav` (po programowym wyrównaniu głośności — to, co idzie do rozpoznawania) i `<nazwa>_opis.txt`. */
class DiagFiles(private val dir: File) : DiagStore {
    init { dir.mkdirs() }
    override val path: String get() = dir.path
    private fun f(name: String, suffix: String) = File(dir, "${name}_$suffix")

    override fun save(name: String, raw: AudioClip, processed: AudioClip, info: String) {
        dir.mkdirs()
        // zapis przez plik tymczasowy: przerwany zapis nie zostawia połowicznego nagrania
        fun write(target: File, bytes: ByteArray) { val tmp = File(dir, target.name + ".tmp"); tmp.writeBytes(bytes); if (!tmp.renameTo(target)) { target.delete(); check(tmp.renameTo(target)) { "Nie udało się zapisać ${target.name}" } } }
        write(f(name, "surowy.wav"), Wav.encode(raw.pcm, raw.sampleRate))
        write(f(name, "przetworzony.wav"), Wav.encode(processed.pcm, processed.sampleRate))
        write(f(name, "opis.txt"), info.toByteArray(Charsets.UTF_8))
    }

    override fun saved(): Set<String> = (dir.listFiles() ?: emptyArray()).map { it.name }.filter { it.endsWith("_surowy.wav") }.map { it.removeSuffix("_surowy.wav") }
        .filter { f(it, "przetworzony.wav").exists() && f(it, "opis.txt").exists() }.toSet()

    override fun delete(name: String) { listOf("surowy.wav", "przetworzony.wav", "opis.txt").forEach { runCatching { f(name, it).delete() } } }

    override fun deleteAll(): Int {
        val files = dir.listFiles() ?: return 0
        val names = saved().size
        files.forEach { runCatching { it.delete() } }
        return names
    }
}

data class DiagState(
    /** Nazwa nagrywanego pliku (L01…) albo null. */
    val recording: String? = null,
    val startedAtMs: Long = 0L,
    /** Poziom na żywo w dBFS (z miernika przechwytywania; ta sama skala co w czacie). */
    val levelDb: Double? = null,
    val saved: Set<String> = emptySet(),
    val message: String? = null,
    val messageIsError: Boolean = false,
    /** Wykryto początek / koniec mowy w bieżącym nagraniu (sesja nagrań: pozycje W i WK kończą się po końcu mowy). */
    val speechStarted: Boolean = false,
    val speechEnded: Boolean = false,
    /** Wynik ostatniego zapisu: nazwa, czy zapisano, czy wykryto mowę (pozycje z tekstem do powiedzenia). */
    val lastResult: DiagResult? = null
)

data class DiagResult(val name: String, val saved: Boolean, val speechDetected: Boolean, val durationMs: Long, val message: String)

/**
 * Nagrywanie testowe przez TĘ SAMĄ ścieżkę audio, która zasila VAD i rozpoznawanie: ta sama implementacja [MicCapture], to samo źródło dźwięku, te same parametry VAD
 * ([VadParams.forSettings] z ustawień) i ten sam detektor (w trybie ciągłym tylko zapisuje znaczniki początku/końca mowy do opisu, niczego nie kończy).
 * Dwa warianty pliku: surowy (po źródle systemowym) i przetworzony ([ClipNormalizer], to, co poszłoby do rozpoznawania). Nic nie jest wysyłane do sieci.
 */
class DiagRecorder(
    private val capture: MicCapture,
    private val store: DiagStore,
    private val settings: () -> VoiceSettings,
    private val nowMs: () -> Long,
    private val wallClockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val _state = MutableStateFlow(DiagState(saved = runCatching { store.saved() }.getOrDefault(emptySet())))
    val state: StateFlow<DiagState> = _state.asStateFlow()
    private var current: DiagItem? = null
    private var lastName = ""

    val path: String get() = store.path

    /** @return komunikat błędu albo null, gdy nagrywanie ruszyło. */
    fun start(item: DiagItem): String? {
        if (current != null) return "Trwa już nagrywanie ${current!!.name} — zatrzymaj je najpierw."
        val s = settings()
        val vad = VadParams.forSettings(item.silenceMsOverride ?: s.silenceMs, s.sensitivity)
        val refused = capture.start(vad, s.audioSource, continuous = true) { ev ->
            if (ev is CaptureEvent.Meter) _state.update { it.copy(levelDb = ev.levelDb) }
            if (ev is CaptureEvent.SpeechStarted) _state.update { it.copy(speechStarted = true) }
            if (ev is CaptureEvent.SpeechEnded) _state.update { it.copy(speechEnded = true) }
            if (ev is CaptureEvent.Lost) _state.update { it.copy(message = "Nagrywanie przerwane: ${ev.reason.message} Dotknij Stop, żeby zapisać to, co jest.", messageIsError = true) }
        }
        if (refused != null) { _state.update { it.copy(message = refused.message, messageIsError = true) }; return refused.message }
        current = item
        _state.update { it.copy(recording = item.name, startedAtMs = nowMs(), levelDb = null, message = null, messageIsError = false, speechStarted = false, speechEnded = false, lastResult = null) }
        return null
    }

    /** Zatrzymuje i zapisuje (surowy + przetworzony + opis). @return komunikat dla użytkownika. */
    fun stop(): String {
        val item = current ?: return "Nic nie jest nagrywane."
        lastName = item.name
        current = null
        val raw = capture.stopAndTake()
        val timeline = capture.takeTimeline()
        if (raw == null || raw.pcm.size < 2) return fail("Nie nagrano dźwięku (${item.name}) — nic nie zapisano.")
        val s = settings()
        val norm = ClipNormalizer.normalize(raw)
        val info = buildString {
            appendLine("nazwa: ${item.name}")
            appendLine("opis: ${item.instruction}")
            appendLine("czas: ${java.time.Instant.ofEpochMilli(wallClockMs())}")
            appendLine("czas trwania: ${raw.durationMs} ms (${raw.sampleRate} Hz, mono, 16-bit)")
            appendLine("źródło dźwięku: ${s.audioSource.name}")
            appendLine("czułość: x${"%.2f".format(java.util.Locale.US, s.sensitivity)}; cisza kończąca: ${s.silenceMs} ms; silnik VAD: ${VadParams.forSettings(s.silenceMs, s.sensitivity).engine}")
            appendLine("wyrównanie głośności w ustawieniach: ${if (s.normalizeLevel) "włączone" else "wyłączone"}")
            appendLine("poziom: ${norm.text()}")
            appendLine("znaczniki VAD (ms od początku nagrania):")
            if (timeline.isEmpty()) appendLine("  (brak wykrytej mowy)") else timeline.forEach { appendLine("  $it") }
        }
        val saveError = runCatching { store.save(item.name, raw, norm.clip, info) }.exceptionOrNull()
        if (saveError != null) return fail("Nie udało się zapisać ${item.name}: ${saveError.message}")
        val speech = timeline.any { it.contains("POCZĄTEK MOWY") }
        val needsSpeech = item.say != null
        val msg = "Zapisano ${item.name}: ${raw.durationMs / 1000.0} s, ${norm.text()}." + if (needsSpeech && !speech) " NIE wykryto mowy — powtórz tę pozycję." else ""
        _state.update {
            it.copy(recording = null, levelDb = null, saved = store.saved(), message = msg, messageIsError = needsSpeech && !speech,
                lastResult = DiagResult(item.name, true, speech, raw.durationMs, msg))
        }
        return msg
    }

    private fun fail(message: String): String {
        _state.update { it.copy(recording = null, levelDb = null, message = message, messageIsError = true, lastResult = DiagResult(lastName, false, false, 0, message)) }
        return message
    }

    /** Odrzuca bieżące nagrywanie bez zapisu. */
    fun cancel() {
        if (current == null) return
        current = null
        capture.stopAndTake(); capture.takeTimeline()
        _state.update { it.copy(recording = null, levelDb = null, message = "Nagrywanie anulowane — nic nie zapisano.", messageIsError = false) }
    }

    fun delete(name: String) { store.delete(name); _state.update { it.copy(saved = store.saved(), message = "Usunięto $name.", messageIsError = false) } }

    /** Kasowanie wszystkich nagrań testowych (po teście). */
    fun deleteAll(): Int { val n = store.deleteAll(); _state.update { it.copy(saved = store.saved(), message = "Usunięto nagrania testowe: $n.", messageIsError = false) }; return n }

    /** Zamknięcie ekranu w trakcie nagrywania: zwolnienie mikrofonu, bez zapisu (użytkownik zatrzymuje jawnie). */
    fun release() { if (current != null) cancel() }
}
