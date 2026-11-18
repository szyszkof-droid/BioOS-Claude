package com.bioos.domain.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Silnik rozmowy głosowej widziany z UI. Implementacja 1 ([PushToTalkEngine]): AudioRecord + VAD + wymienne rozpoznawanie mowy + TTS telefonu.
 * Implementacja 2 (V2-4b): Gemini Live / OpenAI Realtime — ten sam interfejs, ta sama maszyna stanów i ten sam port do KitchenBrain ([VoiceBrainPort]).
 */
interface VoiceEngine {
    val state: StateFlow<VoiceUiState>
    /** Dotknięcie przycisku mikrofonu: start / anulowanie / przerwanie odpowiedzi — zależnie od fazy. */
    fun onMicTap()
    /** Zatrzymanie z zewnątrz (np. aplikacja znika z ekranu). */
    fun stop(reason: AudioLossReason)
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
    val level: Float = 0f
)

// ---------- porty (implementacje Androida/sieci wstrzykiwane; w testach atrapy) ----------

sealed interface CaptureEvent {
    data object SpeechStarted : CaptureEvent
    data class SpeechEnded(val reason: EndReason) : CaptureEvent
    data object NoSpeech : CaptureEvent
    data class Lost(val reason: AudioLossReason) : CaptureEvent
    data class Level(val level: Float) : CaptureEvent
}

interface MicCapture {
    /** Włącza mikrofon i nagrywa do końca wypowiedzi; zdarzenia z dowolnego wątku. @return null = start OK, inaczej powód odmowy (mikrofon zajęty, brak zgody, trwa rozmowa). */
    fun start(vad: VadParams, onEvent: (CaptureEvent) -> Unit): AudioLossReason?
    /** Wyłącza mikrofon i zwalnia zasoby (idempotentne). */
    fun stop()
    /** Nagranie ostatniej wypowiedzi (po [CaptureEvent.SpeechEnded]) albo null. Dźwięk żyje tylko w pamięci. */
    fun takeClip(): AudioClip?
}

interface SpeechOutput {
    fun speak(text: String, onStart: () -> Unit, onDone: () -> Unit)
    fun stop()
}

interface Haptics { fun tick() }

/** Przekazuje transkrypt do KitchenBrain (te same narzędzia i to samo potwierdzenie zapisu) i zwraca krótki tekst do przeczytania. */
interface VoiceBrainPort {
    suspend fun handle(transcript: String): BrainReply
}

data class BrainReply(val spoken: String, val error: String? = null)

/** Rozpoznawanie mowy: wybór źródła wg ustawień, słownik nazw produktów, wynik z oczyszczeniem. */
class SttRouter(
    private val settings: () -> VoiceSettings,
    private val availability: () -> SttAvailability,
    private val sources: Map<SttSource, SpeechToText>,
    private val vocabulary: suspend () -> List<String> = { emptyList() }
) {
    data class Routed(val result: SttResult, val source: SttSource?, val note: String?)

    suspend fun transcribe(clip: AudioClip): Routed {
        val choice = SttSelection.choose(settings().sttSource, availability())
        val ready = when (choice) {
            is SttChoice.Unavailable -> return Routed(SttResult.Failed(SttFailure.CONFIG, choice.message), null, null)
            is SttChoice.Ready -> choice
        }
        val stt = sources[ready.source] ?: return Routed(SttResult.Failed(SttFailure.CONFIG, "Brak implementacji rozpoznawania: ${ready.source.label}."), ready.source, ready.note)
        val raw = stt.transcribe(clip, SttVocabulary.build(vocabulary()))
        val result = when (raw) {
            is SttResult.Ok -> TranscriptCleanup.clean(raw.text)?.let { SttResult.Ok(it) } ?: SttResult.Empty
            else -> raw
        }
        return Routed(result, ready.source, ready.note)
    }
}

/** Silnik 1: push-to-talk. Wszystkie zdarzenia przechodzą przez [VoiceMachine]; efekty wykonuje ta klasa. */
class PushToTalkEngine(
    private val scope: CoroutineScope,
    private val capture: MicCapture,
    private val speech: SpeechOutput,
    private val haptics: Haptics,
    private val router: SttRouter,
    private val brain: VoiceBrainPort,
    private val settings: () -> VoiceSettings,
    private val nowMs: () -> Long
) : VoiceEngine {
    private val _state = MutableStateFlow(VoiceUiState())
    override val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private var work: Job? = null
    private var generation = 0
    private val queue = ArrayDeque<VoiceEvent>()
    private var draining = false

    // pomiar
    private var tEnd = 0L; private var tBrain = 0L
    private var sttMs = 0L; private var brainMs = 0L
    private var lastSource: SttSource? = null

    override fun onMicTap() = post(VoiceEvent.Tap)
    override fun stop(reason: AudioLossReason) = post(VoiceEvent.AudioLost(reason))
    override fun release() { post(VoiceEvent.Cancel); work?.cancel() }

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
            if (step.phase == VoicePhase.LISTENING && before == VoicePhase.IDLE) s = s.copy(notice = null, latency = null, lastTranscript = null)
            if (step.phase == VoicePhase.IDLE) s = s.copy(level = 0f)
            s
        }
        step.effects.forEach { run(it) }
    }

    private fun run(f: VoiceEffect) {
        when (f) {
            VoiceEffect.StartCapture -> {
                generation++
                val gen = generation
                val vad = VadParams(silenceMs = VadParams.clampSilence(settings().silenceMs))
                val refused = capture.start(vad) { ev -> scope.launch { if (gen == generation) onCapture(ev) } }
                if (refused != null) enqueue(VoiceEvent.AudioLost(refused))
            }
            VoiceEffect.StopCapture -> capture.stop()
            VoiceEffect.Vibrate -> haptics.tick()
            VoiceEffect.Transcribe -> {
                val gen = generation
                work?.cancel()
                work = scope.launch {
                    val clip = capture.takeClip()
                    if (clip == null) { if (gen == generation) enqueue(VoiceEvent.TranscriptFailed("Nie udało się odczytać nagrania. Spróbuj jeszcze raz.")); return@launch }
                    val t0 = nowMs()
                    val routed = router.transcribe(clip)
                    sttMs = nowMs() - t0; lastSource = routed.source
                    if (gen != generation) return@launch
                    routed.note?.let { n -> _state.update { it.copy(notice = VoiceNotice(n, false)) } }
                    enqueue(
                        when (val r = routed.result) {
                            is SttResult.Ok -> VoiceEvent.Transcript(r.text)
                            SttResult.Empty -> VoiceEvent.TranscriptEmpty
                            is SttResult.Failed -> VoiceEvent.TranscriptFailed(r.message)
                        }
                    )
                }
            }
            is VoiceEffect.SendToBrain -> {
                val gen = generation
                work?.cancel()
                work = scope.launch {
                    val t0 = nowMs()
                    val r = brain.handle(f.text)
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

    private fun onCapture(ev: CaptureEvent) {
        when (ev) {
            CaptureEvent.SpeechStarted -> enqueue(VoiceEvent.SpeechStarted)
            is CaptureEvent.SpeechEnded -> enqueue(VoiceEvent.SpeechEnded)
            CaptureEvent.NoSpeech -> enqueue(VoiceEvent.NoSpeech)
            is CaptureEvent.Lost -> enqueue(VoiceEvent.AudioLost(ev.reason))
            is CaptureEvent.Level -> _state.update { it.copy(level = ev.level) }
        }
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
