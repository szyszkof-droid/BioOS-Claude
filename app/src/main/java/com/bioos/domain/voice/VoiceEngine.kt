package com.bioos.domain.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Silnik rozmowy głosowej widziany z UI. Implementacja 1 ([PushToTalkEngine]): AudioRecord + VAD + wymienne rozpoznawanie mowy + TTS telefonu.
 * Implementacja 2 (V2-4b): Gemini Live / OpenAI Realtime — ten sam interfejs, ta sama maszyna stanów i ten sam port do KitchenBrain ([VoiceBrainPort]).
 */
interface VoiceEngine {
    val state: StateFlow<VoiceUiState>
    /** Dotknięcie przycisku mikrofonu: start / anulowanie / przerwanie odpowiedzi — zależnie od fazy. */
    fun onMicTap()
    /** Zatrzymanie z zewnątrz (np. aplikacja znika z ekranu). W trakcie nagrywania dotychczasowe nagranie jest wysyłane (flush), nie odrzucane. */
    fun stop(reason: AudioLossReason)
    /** Jawne odrzucenie bieżącego nagrywania/rozpoznawania („Anuluj”). Potwierdzenie przy dłuższym nagraniu robi UI. */
    fun onDiscard()
    /** „Ponów” dla nagrań w kolejce, które czekają na decyzję (po wyczerpaniu prób, błędzie konfiguracji albo po odzyskaniu z poprzedniej rozmowy). */
    fun onRetryQueued()
    /** „Usuń nagranie”: jawne odrzucenie pierwszego nagrania w kolejce (potwierdzenie robi UI). */
    fun onDiscardQueued()
    fun prepareDiscardQueued(): () -> Unit = ::onDiscardQueued
    /** Zamknięcie ekranu: dotychczasowe nagranie i kolejka zostają w pamięci podręcznej (odzyskanie przy następnym otwarciu), niczego nie kasujemy. */
    fun release()
}

data class VoiceNotice(val text: String, val isError: Boolean)

/** Pomiar opóźnienia (tryb diagnostyczny): czasy w ms liczone od wykrytego końca wypowiedzi. */
data class LatencyReport(
    val silenceConfiguredMs: Int,
    val transcribeMs: Long,
    val brainMs: Long,
    /** Od końca rozpoznawania i odpowiedzi do pierwszego dźwięku TTS. */
    val speechStartMs: Long?,
    /** Od wykrytego końca wypowiedzi do pierwszego dźwięku odpowiedzi (null = odpowiedź bez głosu). */
    val totalToFirstAudioMs: Long?,
    val source: SttSource?
) {
    fun text(): String = buildString {
        append("Pomiar (od końca wypowiedzi): rozpoznanie ${transcribeMs} ms • asystent ${brainMs} ms")
        if (speechStartMs != null) append(" • start głosu ${speechStartMs} ms")
        append(" • razem do pierwszego dźwięku ")
        append(totalToFirstAudioMs?.let { "$it ms" } ?: "— (bez głosu)")
        append(" • cisza kończąca: ${silenceConfiguredMs} ms")
        source?.let { append(" • rozpoznawanie: ${it.label}") }
    }
}

data class VoiceUiState(
    val phase: VoicePhase = VoicePhase.IDLE,
    val notice: VoiceNotice? = null,
    val lastTranscript: String? = null,
    val latency: LatencyReport? = null,
    /** Jak głośno jest teraz (0–1) — do wskaźnika na ekranie. */
    val level: Float = 0f,
    /** Tryb diagnostyczny: poziom, próg VAD i szum w dBFS na żywo; null poza trybem diagnostycznym albo bez nagrywania. */
    val meter: LiveMeter? = null,
    /** Ostatnie nagranie jest zapisane do odsłuchu (tryb diagnostyczny). */
    val clipSaved: Boolean = false,
    /** Ile trwa bieżące nagrywanie (ms) — UI pyta o potwierdzenie „Anuluj”, gdy nagranie jest dłuższe niż kilka sekund. */
    val recordedMs: Long = 0L,
    /** Kolejka nieudanych/oczekujących nagrań („Nagrania czekają: N”). */
    val queue: QueueSnapshot = QueueSnapshot.EMPTY,
    /** Poziom ostatniego nagrania wysłanego do rozpoznawania: szczyt przed i po programowym wyrównaniu głośności (tryb diagnostyczny); null = jeszcze nie było. */
    val lastLevels: ClipNormalizer.Result? = null
)

// ---------- porty (implementacje Androida/sieci wstrzykiwane; w testach atrapy) ----------

sealed interface CaptureEvent {
    data object SpeechStarted : CaptureEvent
    data class SpeechEnded(val reason: EndReason) : CaptureEvent
    /** Nie wykryto mowy: [peakDb] = najgłośniejsza ramka, [thresholdDb] = próg VAD, [noiseDb] = szum tła (wszystko w dBFS). */
    data class NoSpeech(val peakDb: Double, val thresholdDb: Double, val noiseDb: Double) : CaptureEvent
    data class Lost(val reason: AudioLossReason) : CaptureEvent
    data class Level(val level: Float) : CaptureEvent
    /** Tryb segmentów (sesja kuchenna): gotowa wypowiedź (z zapasem przed początkiem mowy); mikrofon dalej nagrywa i czeka na następną. Poprzedza [SpeechEnded]. */
    data class Segment(val clip: AudioClip) : CaptureEvent
    /** Kalibracja szumu zakończona: od teraz pierwsze słowa nie giną (UI: „Mów”, krótka wibracja). Wysyłane raz po otwarciu mikrofonu. */
    data object Ready : CaptureEvent
    /** Pomiar na żywo (tryb diagnostyczny): poziom bieżącej ramki, próg VAD i szum tła w dBFS. */
    data class Meter(val levelDb: Double, val thresholdDb: Double, val noiseDb: Double) : CaptureEvent
}

interface MicCapture {
    /** Włącza mikrofon i nagrywa do końca wypowiedzi; zdarzenia z dowolnego wątku. @return null = start OK, inaczej powód odmowy (mikrofon zajęty, brak zgody, trwa rozmowa). */
    fun start(vad: VadParams, source: CaptureSource, continuous: Boolean = false, onEvent: (CaptureEvent) -> Unit): AudioLossReason?
    /** Sesja kuchenna: mikrofon zostaje włączony i po każdej wypowiedzi oddaje [CaptureEvent.Segment]; kończy [stop]. Domyślnie to samo co nagranie ciągłe (atrapy testowe nadpisują). */
    fun startSegments(vad: VadParams, source: CaptureSource, onEvent: (CaptureEvent) -> Unit): AudioLossReason? = start(vad, source, true, onEvent)
    /** Znaczniki VAD z ostatniego nagrania ciągłego (tylko `continuous = true`): „ms \t ZDARZENIE \t poziomy”; czyści listę. */
    fun takeTimeline(): List<String> = emptyList()
    /** Wyłącza mikrofon i zwalnia zasoby (idempotentne). */
    fun stop()
    /** Zatrzymuje mikrofon i oddaje WSZYSTKO, co dotąd nagrano (flush po „Stop” w trakcie mowy albo po utracie dźwięku); null = nic nie nagrano. */
    fun stopAndTake(): AudioClip?
    /** Nagranie ostatniej wypowiedzi (po [CaptureEvent.SpeechEnded] albo [CaptureEvent.NoSpeech] — wtedy całe nagranie, do diagnozy) albo null. Dźwięk żyje tylko w pamięci. */
    fun takeClip(): AudioClip?
}

interface SpeechOutput {
    fun speak(text: String, onStart: () -> Unit, onDone: () -> Unit)
    fun stop()
}

interface Haptics { fun tick() }

/** Zapis ostatniego nagrania do pliku w pamięci podręcznej (tylko w trybie diagnostycznym; do odsłuchu, kasowane po zamknięciu). */
interface ClipSink {
    fun save(clip: AudioClip)
    fun clear()
}

/** Pomiar na żywo (dBFS) pokazywany w trybie diagnostycznym. */
data class LiveMeter(val levelDb: Double, val thresholdDb: Double, val noiseDb: Double) {
    val aboveThreshold: Boolean get() = levelDb >= thresholdDb
    fun text(): String = "poziom ${levelDb.toInt()} dBFS • próg VAD ${thresholdDb.toInt()} dBFS • szum tła ${noiseDb.toInt()} dBFS"
}

/** Przekazuje transkrypt do KitchenBrain (te same narzędzia i to samo potwierdzenie zapisu) i zwraca krótki tekst do przeczytania. */
interface VoiceBrainPort {
    /** Stały identyfikator szkicu. Porty bez rozmowy służą wyłącznie do obsługi bezstanowej. */
    val conversationId: Long? get() = null
    fun sessionStarted(sessionId: Any) {}
    fun sessionDiscarded(sessionId: Any) {}
    suspend fun handle(transcript: String): BrainReply
    /** Wypowiedź z mowy z czasem jej wypowiedzenia ([spokenAtMs], zegar ścienny; null = teraz): odpowiedź na OTWARTE pytanie może pochodzić tylko z wypowiedzi po zadaniu pytania — stary zapisany fragment nie zamyka go sam. Domyślnie jak [handle]. */
    suspend fun handleSpoken(transcript: String, spokenAtMs: Long?): BrainReply = handle(transcript)
    /** Krótkie odpowiedzi mają sens w kontekście otwartego pytania, także przed bramką mowy. */
    suspend fun answerIfPending(transcript: String, spokenAtMs: Long?): BrainReply? = null
    suspend fun handleSession(transcript: String, spokenAtMs: Long?, chatAllowed: () -> Boolean): BrainReply =
        handleSpoken(transcript, spokenAtMs)
    /** Cofa dodania z mowy (sesja kuchenna): przywraca stan sprzed wskazanych operacji; zwraca liczbę usuniętych. Domyślnie nic (silniki bez szkicu). */
    suspend fun undo(refs: List<AddedRef>): Int = 0
}

/** Pozycja szkicu dodana z mowy (do cofnięcia i oznaczenia „z mowy”): wersja wiąże ją z konkretnym dodaniem. */
data class AddedRef(val name: String, val grams: Double, val version: Long? = null)

/** [added] = pozycje dodane do szkicu tą wypowiedzią; [ignored] = fragmenty uznane przez asystenta za nieadresowane do niego (UI pokazuje „Pominięte”). */
data class BrainReply(val spoken: String, val error: String? = null, val added: List<AddedRef> = emptyList(), val ignored: List<String> = emptyList())

/** Rozpoznawanie mowy: wybór źródła wg ustawień, słownik nazw produktów, wynik z oczyszczeniem. */
class SttRouter(
    private val settings: () -> VoiceSettings,
    private val availability: () -> SttAvailability,
    private val sources: Map<SttSource, SpeechToText>,
    private val vocabulary: suspend () -> List<String> = { emptyList() },
    private val permitted: ((SttSource) -> Boolean)? = null
) {
    data class Routed(val result: SttResult, val source: SttSource?, val note: String?)

    suspend fun transcribe(clip: AudioClip): Routed {
        val choice = if (permitted == null) SttSelection.choose(settings().sttSource, availability())
            else SttSelection.selected(settings().sttSource, availability())
        val ready = when (choice) {
            is SttChoice.Unavailable -> return Routed(SttResult.Failed(SttFailure.CONFIG, choice.message), null, null)
            is SttChoice.Ready -> choice
        }
        val stt = sources[ready.source] ?: return Routed(SttResult.Failed(SttFailure.CONFIG, "Brak implementacji rozpoznawania: ${ready.source.label}."), ready.source, ready.note)
        fun denied() = Routed(SttResult.Failed(SttFailure.CONFIG,
            "Brak aktualnej zgody na przekazanie nagrania do tego dostawcy."), null, null)
        if (permitted?.invoke(ready.source) == false) return denied()
        val words = SttVocabulary.build(vocabulary())
        if (permitted?.invoke(ready.source) == false) return denied()
        val raw = stt.transcribe(clip, words)
        if (permitted?.invoke(ready.source) == false) return denied()
        val result = when (raw) {
            is SttResult.Ok -> TranscriptCleanup.clean(raw.text)?.let { SttResult.Ok(it) } ?: SttResult.Empty
            else -> raw
        }
        return Routed(result, ready.source, ready.note)
    }
}

/** Silnik 1: push-to-talk. Wszystkie zdarzenia przechodzą przez [VoiceMachine]; efekty wykonuje ta klasa. Nieudane rozpoznawanie → [RecordingQueue] (mikrofon wolny, ponawianie samo). */
class PushToTalkEngine(
    private val scope: CoroutineScope,
    private val capture: MicCapture,
    private val speech: SpeechOutput,
    private val haptics: Haptics,
    private val router: SttRouter,
    private val brain: VoiceBrainPort,
    private val settings: () -> VoiceSettings,
    private val nowMs: () -> Long,
    private val clips: ClipSink? = null,
    private val queueStore: ClipQueueStore? = null,
    private val queueParams: QueueParams = QueueParams()
) : VoiceEngine {
    private val _state = MutableStateFlow(VoiceUiState())
    override val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private var work: Job? = null
    private var generation = 0
    private val queue = ArrayDeque<VoiceEvent>()
    private var draining = false
    private var captureStartMs = 0L
    /** Nagranie w żywej próbie rozpoznawania (jest już w kolejce ze stanem LIVE); null = brak. */
    private var liveId: Long? = null

    /** Jedna tura asystenta naraz: żywa wypowiedź i nagrania z kolejki nie mieszają się w szkicu (kolejność nagrań zachowana). */
    private val brainLock = Mutex()

    private val recordings = RecordingQueue(
        scope = scope, store = queueStore, params = queueParams, nowMs = nowMs, conversationId = brain.conversationId,
        transcribe = { clip -> router.transcribe(clip).result },
        deliver = { text ->
            val r = brainLock.withLock { brain.handle(text) }
            if (r.error != null) _state.update { it.copy(notice = VoiceNotice(r.error, true)) }
        },
        onChange = { snap -> _state.update { it.copy(queue = snap) } },
        onNote = { msg, err -> _state.update { it.copy(notice = VoiceNotice(msg, err)) } }
    )

    // pomiar
    private var tEnd = 0L; private var tBrain = 0L
    private var sttMs = 0L; private var brainMs = 0L
    private var lastSource: SttSource? = null

    init {
        // porządki i odzyskanie: zbyt stare nagrania znikają z komunikatem, reszta czeka na DECYZJĘ użytkownika (nic nie idzie do dostawcy bez jego wiedzy)
        val purged = runCatching { queueStore?.purgeStale(queueParams.maxAgeMs) }.getOrNull() ?: 0
        val restored = recordings.restore()
        val msg = buildList {
            if (purged > 0) add("Usunięto $purged nieprzetworzonych nagrań starszych niż ${queueParams.maxAgeMs / 3_600_000L} h.")
            if (restored > 0) add("Masz $restored nieprzetworzonych nagrań z poprzedniej rozmowy — dotknij „Ponów” albo „Usuń nagranie”.")
        }.joinToString(" ")
        if (msg.isNotEmpty()) _state.update { it.copy(notice = VoiceNotice(msg, restored > 0)) }
    }

    override fun onMicTap() {
        // pełna kolejka: nowe nagrywanie nie startuje (inaczej nagranie nie miałoby gdzie czekać) — komunikat zamiast cichej utraty
        if (_state.value.phase == VoicePhase.IDLE && recordings.isFull) {
            _state.update { it.copy(notice = VoiceNotice("Kolejka nagrań jest pełna (${queueParams.capacity}). Dotknij „Ponów” albo „Usuń nagranie”, zanim nagrasz kolejne.", true)) }
            return
        }
        post(VoiceEvent.Tap)
    }
    override fun stop(reason: AudioLossReason) = post(VoiceEvent.AudioLost(reason))
    override fun onDiscard() = post(VoiceEvent.Discard)
    override fun onRetryQueued() { scope.launch { recordings.retryAll() } }
    override fun onDiscardQueued() = prepareDiscardQueued().invoke()
    override fun prepareDiscardQueued(): () -> Unit {
        val discard = recordings.discardRequest()
        return { scope.launch { discard() } }
    }
    override fun release() {
        // zamknięcie ekranu: scope ekranu zaraz zostanie anulowany, więc zachowanie nagrania robimy SYNCHRONICZNIE, bez sieci (nic nie kasujemy)
        val ph = _state.value.phase
        if (ph == VoicePhase.LISTENING || ph == VoicePhase.CAPTURING) {
            val clip = runCatching { capture.stopAndTake() }.getOrNull()
            if (ClipCheck.problem(clip) == null) recordings.persistOnly(clip!!)
        } else capture.stop()
        generation++; work?.cancel(); recordings.close(); clips?.clear()
    }

    private fun post(e: VoiceEvent) { scope.launch { enqueue(e) } }

    private fun enqueue(e: VoiceEvent) {
        queue.addLast(e)
        if (draining) return
        draining = true
        try { while (queue.isNotEmpty()) apply(queue.removeFirst()) } finally { draining = false }
    }

    private fun apply(e: VoiceEvent) {
        val before = _state.value.phase
        val step = VoiceMachine.reduce(before, e)
        if (e is VoiceEvent.SpeechEnded) tEnd = nowMs()
        _state.update {
            var s = it.copy(phase = step.phase)
            if (e is VoiceEvent.Transcript) s = s.copy(lastTranscript = e.text)
            // kolejna próba: komunikat o poprzednim błędzie znika
            if (step.phase == VoicePhase.LISTENING && before == VoicePhase.IDLE) s = s.copy(notice = null, latency = null, lastTranscript = null, meter = null, clipSaved = false)
            if (step.phase == VoicePhase.IDLE) s = s.copy(level = 0f, meter = null, recordedMs = 0L)
            if (step.phase != VoicePhase.LISTENING && step.phase != VoicePhase.CAPTURING) s = s.copy(recordedMs = 0L)
            s
        }
        step.effects.forEach { run(it) }
    }

    private fun run(f: VoiceEffect) {
        when (f) {
            VoiceEffect.StartCapture -> {
                generation++
                val gen = generation
                captureStartMs = nowMs()
                _state.update { it.copy(notice = null) }   // nowa próba kasuje stary komunikat także, gdy start zostanie odrzucony
                val vad = VadParams.forSettings(settings().silenceMs, settings().sensitivity)
                val refused = capture.start(vad, settings().audioSource) { ev -> scope.launch { if (gen == generation) onCapture(ev) } }
                if (refused != null) enqueue(VoiceEvent.StartRefused(refused))
            }
            VoiceEffect.StopCapture -> capture.stop()
            VoiceEffect.Vibrate -> haptics.tick()
            VoiceEffect.Transcribe -> {
                val clip = capture.takeClip()
                if (clip != null && settings().diagnostics) saveClip(clip)
                dispatchClip(clip, note = null)
            }
            is VoiceEffect.StopAndTranscribe -> {
                // flush: zatrzymaj mikrofon i weź to, co jest; za krótkie/cisza → komunikat, nic nie idzie do dostawcy
                val clip = capture.stopAndTake()
                if (clip != null && settings().diagnostics) saveClip(clip)
                val problem = ClipCheck.problem(clip)
                if (problem != null) {
                    enqueue(VoiceEvent.ClipRejected(if (f.note != null) "${f.note} $problem" else problem))
                    return
                }
                dispatchClip(clip, note = f.note)
            }
            VoiceEffect.DiscardLive -> { liveId?.let { recordings.liveDiscarded(it) }; liveId = null }
            is VoiceEffect.SendToBrain -> {
                val gen = generation
                work?.cancel()
                work = scope.launch {
                    val t0 = nowMs()
                    val r = brainLock.withLock { brain.handle(f.text) }
                    brainMs = nowMs() - t0; tBrain = nowMs()
                    if (gen != generation) return@launch
                    enqueue(if (r.error != null) VoiceEvent.ReplyFailed(r.error) else VoiceEvent.ReplyReady(r.spoken))
                }
            }
            is VoiceEffect.Speak -> {
                val gen = generation
                if (!settings().speakReplies) { finishLatency(null); enqueue(VoiceEvent.SpeechOutputDone); return }
                speech.speak(
                    f.text,
                    onStart = { scope.launch { if (gen == generation) finishLatency(nowMs()) } },
                    onDone = { scope.launch { if (gen == generation) enqueue(VoiceEvent.SpeechOutputDone) } }
                )
            }
            VoiceEffect.StopSpeaking -> speech.stop()
            VoiceEffect.CancelWork -> { generation++; work?.cancel(); work = null }
            is VoiceEffect.Notify -> _state.update { it.copy(notice = VoiceNotice(f.message, f.isError)) }
        }
    }

    /**
     * Nagranie gotowe: gdy w kolejce są starsze nagrania, ono dołącza na koniec (kolejność wyników = kolejność nagrań); w przeciwnym razie idzie od razu do żywej próby.
     * W obu przypadkach plik jest zapisany ZANIM pójdzie do sieci.
     */
    private fun dispatchClip(rawClip: AudioClip?, note: String?) {
        if (rawClip == null) { enqueue(VoiceEvent.TranscriptFailed("Nie udało się odczytać nagrania. Spróbuj jeszcze raz.")); return }
        // programowe wyrównanie głośności (przełącznik w Ustawieniach → Głos): do kolejki, do rozpoznawania i do bufora idzie to samo nagranie
        val norm = if (settings().normalizeLevel) ClipNormalizer.normalize(rawClip) else ClipNormalizer.Result(rawClip, 0.0, ClipCheck.peakDbfs(rawClip), ClipCheck.peakDbfs(rawClip))
        val prepared = norm.clip
        _state.update { it.copy(lastLevels = norm) }
        val clip = prepared
        if (!recordings.isIdle) {
            recordings.addWaiting(clip)
            enqueue(VoiceEvent.ClipQueued("Nagrania czekają: ${recordings.size}. Przetworzę je po kolei — mikrofon możesz używać dalej."))
            return
        }
        if (note != null) _state.update { it.copy(notice = VoiceNotice("$note Wysyłam dotychczasowe nagranie.", false)) }
        val id = recordings.addLive(prepared)
        liveId = id
        val gen = generation
        work?.cancel()
        work = scope.launch {
            val t0 = nowMs()
            val routed = router.transcribe(clip)
            sttMs = nowMs() - t0; lastSource = routed.source
            if (gen != generation) return@launch
            routed.note?.let { n -> _state.update { it.copy(notice = VoiceNotice(n, false)) } }
            when (val r = routed.result) {
                is SttResult.Ok -> { recordings.liveSucceeded(id); liveId = null; enqueue(VoiceEvent.Transcript(r.text)) }
                SttResult.Empty -> { recordings.liveSucceeded(id); liveId = null; enqueue(VoiceEvent.TranscriptEmpty) }
                is SttResult.Failed -> {
                    recordings.liveFailed(id, r); liveId = null
                    val snap = recordings.snapshot()
                    val tail = if (snap.needsDecision) "Dotknij „Ponów” albo „Usuń nagranie”." else "Nagranie czeka w kolejce — ponowię automatycznie (za ${(snap.nextRetryInMs ?: 0L) / 1000} s)."
                    enqueue(VoiceEvent.TranscriptFailed("${snap.headError ?: r.message} $tail"))
                }
            }
        }
    }

    private fun onCapture(ev: CaptureEvent) {
        when (ev) {
            CaptureEvent.SpeechStarted -> enqueue(VoiceEvent.SpeechStarted)
            is CaptureEvent.SpeechEnded -> enqueue(VoiceEvent.SpeechEnded)
            is CaptureEvent.NoSpeech -> {
                if (settings().diagnostics) capture.takeClip()?.let { saveClip(it) }
                enqueue(VoiceEvent.NoSpeech(" (najgłośniej ${ev.peakDb.toInt()} dBFS, próg VAD ${ev.thresholdDb.toInt()} dBFS, szum tła ${ev.noiseDb.toInt()} dBFS)"))
            }
            is CaptureEvent.Meter -> if (settings().diagnostics) _state.update { it.copy(meter = LiveMeter(ev.levelDb, ev.thresholdDb, ev.noiseDb)) }
            is CaptureEvent.Lost -> enqueue(VoiceEvent.AudioLost(ev.reason))
            is CaptureEvent.Segment -> Unit   // tylko sesja kuchenna
            CaptureEvent.Ready -> Unit        // gotowość pokazuje sesja kuchenna
            is CaptureEvent.Level -> _state.update { it.copy(level = ev.level, recordedMs = (nowMs() - captureStartMs).coerceAtLeast(0L)) }
        }
    }

    private fun saveClip(clip: AudioClip) {
        val sink = clips ?: return
        runCatching { sink.save(clip) }.onSuccess { _state.update { it.copy(clipSaved = true) } }
    }

    private fun finishLatency(firstAudioAt: Long?) {
        if (!settings().diagnostics) return
        _state.update {
            it.copy(
                latency = LatencyReport(
                    silenceConfiguredMs = VadParams.clampSilence(settings().silenceMs),
                    transcribeMs = sttMs, brainMs = brainMs,
                    speechStartMs = firstAudioAt?.let { t -> t - tBrain },
                    totalToFirstAudioMs = firstAudioAt?.let { t -> t - tEnd },
                    source = lastSource
                )
            )
        }
    }
}
