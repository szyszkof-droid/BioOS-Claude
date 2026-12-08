package com.bioos.domain.voice

import kotlin.math.sqrt

/** Parametry wykrywania mowy (VAD na telefonie). Domyślna cisza kończąca wypowiedź = 700 ms (ustawialna w Ustawieniach). */
data class VadParams(
    val sampleRate: Int = 16_000,
    /** Cisza kończąca wypowiedź. */
    val silenceMs: Int = DEFAULT_SILENCE_MS,
    /** Ile trwa mowa, zanim uznamy, że to początek wypowiedzi (odfiltrowuje stuknięcia i trzaski). */
    val minSpeechMs: Int = 150,
    /** Ile czekamy na początek mowy po dotknięciu mikrofonu. */
    val noSpeechTimeoutMs: Int = 7_000,
    /** Maksymalna długość jednej wypowiedzi (zabezpieczenie przed ciągłym hałasem i rozmiarem pliku). */
    val maxUtteranceMs: Int = 30_000,
    /** Próg bezwzględny RMS (skala 0–32767) — poniżej tego nigdy nie jest mową. Wartość bazowa dla czułości 1,0 (−46 dBFS); telefony z mocno przyciszonym wejściem (VOICE_RECOGNITION) dają mowę rzędu −45…−35 dBFS. */
    val minRms: Double = 160.0,
    /** Mowa = głośność co najmniej tyle razy większa od szumu tła. */
    val noiseFactor: Double = 2.8,
    /** Ile pierwszych milisekund służy do oszacowania szumu tła, zanim ocenimy mowę. */
    val calibrationMs: Int = 200,
    /** Górna granica szacowanego szumu tła (próg mowy nie rośnie bez końca w hałasie). */
    val maxNoiseRms: Double = 1_500.0,
    /** Który detektor kończy wypowiedź (domyślnie śledzący szum: [TrackedEndpointDetector]); [VadEngine.RMS] = poprzedni detektor. */
    val engine: VadEngine = VadEngine.TRACKED,
    /** Parametry [TrackedEndpointDetector] (RMS w paśmie 300–3400 Hz, skala jak [minRms]): próg bezwzględny, mnożniki szumu dla włączenia i podtrzymania (histereza). */
    val trackedMinRms: Double = 10.0,
    val trackedFactorOn: Double = 1.7,
    val trackedFactorOff: Double = 1.4,
    /** Okno szumu (liczba ramek 20 ms: 75 = 1,5 s) i percentyl uznany za poziom szumu. */
    val noiseWindowFrames: Int = 75,
    val noisePercentile: Double = 0.20,
    /** Start wypowiedzi: [startVotes] ramek z mową w ostatnich [voteWindow] ramkach. */
    val startVotes: Int = 5,
    val voteWindow: Int = 8,
    val bandLowHz: Double = 300.0,
    val bandHighHz: Double = 3_400.0,
    /** Ramka o głośności (pełne pasmo, RMS 0–32767) poniżej tego progu to „cyfrowe zero” (rozruch mikrofonu, bramka szumu systemu): nie liczy się do szumu ani do głosowania. */
    val zeroRms: Double = 3.0,
    /** Pierwsze ramki (niezerowe), z których szum = minimum (kalibracja): przed ich upływem mowa nie może się zacząć. */
    val seedFrames: Int = 5,
    /** Wygładzenie decyzji o podtrzymaniu (średnia z tylu ostatnich ramek): szum stacjonarny (okap, woda) wahał się wokół progu i nie pozwalał zakończyć wypowiedzi. */
    val smoothFrames: Int = 5,
    /** Dźwięczność: znormalizowana autokorelacja (lag 2,5–12,5 ms) co najmniej tyle = ramka z tonem krtaniowym (mowa); okap/woda ≈ 0,0–0,3, mowa ≈ 0,7–0,9. */
    val voicingThreshold: Double = 0.7,
    /** Start wypowiedzi wymaga co najmniej tylu ramek dźwięcznych (i głośnych) w oknie głosowania. */
    val voicedMin: Int = 4,
    /** Po tylu ms bez żadnej ramki dźwięcznej wypowiedź kończy się mimo głośnego tła (np. stukanie garnków). */
    val voicedLapseMs: Int = 1_500,
    /** Wyraźnie głośna ramka DŹWIĘCZNA (RMS w paśmie ≥ tyle, ≈ −33 dBFS) to mowa od początku, także przed końcem kalibracji szumu; nie wchodzi też do szacunku szumu (mowa zaraz po „Start” nie zawyża progu). */
    val speechAbsRms: Double = 700.0,
    /** Gotowość („Mów”): po tylu pierwszych ramkach niezerowych ([seedFrames]) albo po tylu ms nagrywania, jeśli ramki są zerami (rozruch mikrofonu). */
    val readyMs: Int = 400
) {
    companion object {
        /** Czułość (mnożnik): 0,25 = bardzo niska … 4 = bardzo wysoka; 1,0 = domyślna. Wyższa czułość obniża próg bezwzględny i wymagany stosunek do szumu. */
        const val MIN_SENSITIVITY = 0.25
        const val MAX_SENSITIVITY = 4.0
        fun clampSensitivity(v: Double): Double = if (v.isFinite()) v.coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY) else 1.0
        /** Parametry VAD dla wybranej ciszy kończącej i czułości (adaptacyjny próg względem szumu zostaje, czułość skaluje jego składniki). */
        fun forSettings(silenceMs: Int, sensitivity: Double): VadParams {
            val s = clampSensitivity(sensitivity)
            val on = (1.7 / Math.sqrt(s)).coerceAtLeast(1.2)
            return VadParams(
                silenceMs = clampSilence(silenceMs), minRms = 160.0 / s, noiseFactor = (2.8 / Math.sqrt(s)).coerceAtLeast(1.4),
                trackedMinRms = 10.0 / s, speechAbsRms = 700.0 / s, trackedFactorOn = on, trackedFactorOff = (1.4 / Math.sqrt(s)).coerceAtLeast(1.1).coerceAtMost(on - 0.1)
            )
        }
        const val FULL_SCALE = 32768.0
        /** Poziom w dBFS (0 = pełna skala; cisza → bardzo ujemne, ograniczone do −120). */
        fun dbfs(rms: Double): Double = if (rms <= 0.0) -120.0 else (20.0 * Math.log10(rms / FULL_SCALE)).coerceAtLeast(-120.0)
        const val DEFAULT_SILENCE_MS = 700
        const val MIN_SILENCE_MS = 300
        const val MAX_SILENCE_MS = 2_500
        fun clampSilence(ms: Int): Int = ms.coerceIn(MIN_SILENCE_MS, MAX_SILENCE_MS)
    }
}

sealed interface VadEvent {
    data object None : VadEvent
    data object SpeechStarted : VadEvent
    data class SpeechEnded(val reason: EndReason) : VadEvent
    data object NoSpeech : VadEvent
}

enum class EndReason { SILENCE, MAX_LENGTH }

/**
 * Detektor początku i końca wypowiedzi na podstawie głośności ramek (RMS) z adaptacyjnym progiem względem szumu tła.
 * Czas liczony z liczby próbek (nie z zegara), więc zachowanie jest powtarzalne i testowalne.
 */
class EndpointDetector(private val p: VadParams = VadParams()) : SpeechDetector {
    private var elapsedMs = 0.0
    private var calibratedMs = 0.0
    private var noiseRms = 0.0
    private var speechRunMs = 0.0
    private var silenceRunMs = 0.0
    private var speechStartedAtMs = -1.0
    private var inSpeech = false
    private var finished = false

    override val speaking: Boolean get() = inSpeech
    /** Bieżący próg mowy (do podglądu/diagnostyki). */
    override val threshold: Double get() = maxOf(p.minRms, noiseRms * p.noiseFactor)
    /** Aktualny szum tła (RMS) — do diagnostyki. */
    override val noise: Double get() = noiseRms
    override val levelRms: Double get() = lastRms
    private var lastRms = 0.0
    /** Największa głośność ramki (RMS) od początku nagrania — do komunikatu „VAD nie wykrył mowy”. */
    override var peakRms: Double = 0.0
        private set

    /** Podaj kolejną ramkę PCM 16-bit (mono). Po zdarzeniu końcowym ([VadEvent.SpeechEnded]/[VadEvent.NoSpeech]) kolejne ramki są ignorowane. */
    override fun feed(samples: ShortArray, count: Int): VadEvent {
        if (finished || count <= 0) return VadEvent.None
        val frameMs = count * 1000.0 / p.sampleRate
        val rms = rms(samples, count)
        lastRms = rms
        if (rms > peakRms) peakRms = rms
        elapsedMs += frameMs

        // krótka kalibracja szumu tła na początku; górny limit [VadParams.maxNoiseRms] chroni przed zawyżeniem progu, gdy mowa zaczyna się od razu
        if (calibratedMs < p.calibrationMs && !inSpeech) {
            calibratedMs += frameMs
            noiseRms = minOf(if (noiseRms == 0.0) rms else noiseRms * 0.7 + rms * 0.3, p.maxNoiseRms)
        }

        val voiced = rms >= threshold
        if (!inSpeech) {
            if (voiced) {
                speechRunMs += frameMs
                if (speechRunMs >= p.minSpeechMs) {
                    inSpeech = true; silenceRunMs = 0.0; speechStartedAtMs = elapsedMs
                    return VadEvent.SpeechStarted
                }
            } else {
                speechRunMs = 0.0
                // szum tła wolno się aktualizuje tylko w ciszy
                noiseRms = minOf(noiseRms * 0.95 + rms * 0.05, p.maxNoiseRms)
            }
            return noTimeoutOr(VadEvent.None)
        }

        // w trakcie wypowiedzi
        if (voiced) silenceRunMs = 0.0 else silenceRunMs += frameMs
        if (silenceRunMs >= p.silenceMs) { finished = true; return VadEvent.SpeechEnded(EndReason.SILENCE) }
        if (elapsedMs - speechStartedAtMs >= p.maxUtteranceMs) { finished = true; return VadEvent.SpeechEnded(EndReason.MAX_LENGTH) }
        return VadEvent.None
    }

    private fun noTimeoutOr(e: VadEvent): VadEvent {
        if (!inSpeech && elapsedMs >= p.noSpeechTimeoutMs) { finished = true; return VadEvent.NoSpeech }
        return e
    }

    companion object {
        fun rms(samples: ShortArray, count: Int = samples.size): Double {
            if (count <= 0) return 0.0
            var sum = 0.0
            for (i in 0 until count) { val s = samples[i].toDouble(); sum += s * s }
            return sqrt(sum / count)
        }
    }
}
