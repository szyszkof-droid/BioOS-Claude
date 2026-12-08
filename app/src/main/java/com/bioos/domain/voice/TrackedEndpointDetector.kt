package com.bioos.domain.voice

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** Wspólny interfejs detektorów początku/końca wypowiedzi (RMS [EndpointDetector] i [TrackedEndpointDetector]); reszta aplikacji zna tylko ten interfejs. */
interface SpeechDetector {
    val speaking: Boolean
    /** Bieżący próg MOWY (do diagnostyki; w detektorze śledzącym — w paśmie 300–3400 Hz). */
    val threshold: Double
    /** Szacowany szum tła (RMS; w detektorze śledzącym — w paśmie). */
    val noise: Double
    /** Największa głośność ramki (RMS) od początku nagrania. */
    val peakRms: Double
    /** Głośność ostatniej ocenionej ramki w tej samej skali co [threshold] i [noise] (miernik w UI porównuje ją z progiem). */
    val levelRms: Double
    /** Kalibracja szumu zakończona (od tej chwili nagrywanie jest „gotowe”: UI pokazuje „Mów”, krótka wibracja). */
    val ready: Boolean get() = true
    fun feed(samples: ShortArray, count: Int = samples.size): VadEvent
}

/** Który detektor kończy wypowiedź. [TRACKED] (domyślny od 2026-11-23) wygrał w laboratorium w szumie; [RMS] to poprzedni detektor (zostaje do porównań i powrotu). */
enum class VadEngine { TRACKED, RMS }

object SpeechDetectors {
    fun create(p: VadParams): SpeechDetector = when (p.engine) { VadEngine.TRACKED -> TrackedEndpointDetector(p); VadEngine.RMS -> EndpointDetector(p) }
}

/**
 * Detektor mowy odporny na szum (wersja 2, 2026-11-24; wersja 1 = port „detektora C” z laboratorium VAD, zła na NAGRANIACH Z TELEFONU: okap i woda nagrane od pierwszej ramki były uznawane za mowę
 * przez 13–23 s, bo szum liczył się z cyfrowych zer rozruchu mikrofonu i miał stały dolny próg −55 dBFS):
 *  1. filtr pasmowy 300–3400 Hz (dwa biquady Butterwortha 2. rzędu), ramki 20 ms;
 *  2. ramki „cyfrowego zera” (pełne pasmo < [VadParams.zeroRms]: rozruch mikrofonu, bramka szumu systemu) są pomijane — nie liczą się do szumu ani do głosowania;
 *  3. szum tła = 20. percentyl RMS z ostatnich ~1,5 s (tylko ramki niezerowe), pierwsze [VadParams.seedFrames] ramek: minimum (kalibracja); przed ich upływem mowa nie startuje; próg względem szumu (mały próg bezwzględny tylko przeciw zerom);
 *  4. start = [VadParams.startVotes] z [VadParams.voteWindow] ramek głośnych (≥ szum × [VadParams.trackedFactorOn]) ORAZ ≥ [VadParams.voicedMin] ramek DŹWIĘCZNYCH (autokorelacja w zakresie tonu krtaniowego 80–400 Hz ≥ [VadParams.voicingThreshold]):
 *     szum stacjonarny (okap, woda) i stuknięcia nie mają tonu, mowa ma;
 *  5. podtrzymanie: średnia z [VadParams.smoothFrames] ramek ≥ szum × [VadParams.trackedFactorOff]; dodatkowo brak ramki dźwięcznej przez [VadParams.voicedLapseMs] kończy wypowiedź (głośne tło bez głosu);
 *     wypowiedź kończy [VadParams.silenceMs] ciszy.
 * Czas liczony z liczby próbek (powtarzalne, testowalne); fragmenty krótsze niż ramka są buforowane, więc rozmiar paczek z AudioRecord nie ma znaczenia.
 */
class TrackedEndpointDetector(private val p: VadParams = VadParams()) : SpeechDetector {
    private val frameSize = (p.sampleRate / 50).coerceAtLeast(1)          // 20 ms
    private val frameMs = 1000.0 * frameSize / p.sampleRate
    private val hp = Biquad.highPass(p.bandLowHz, p.sampleRate); private val lp = Biquad.lowPass(p.bandHighHz, p.sampleRate)
    private var pending = ShortArray(0)
    private val window = ArrayDeque<Double>()                              // RMS ostatnich niezerowych ramek (szum = percentyl)
    private val recent = ArrayDeque<Double>()                              // ostatnie ramki (0 dla zer) — wygładzenie podtrzymania
    private val votes = ArrayDeque<Boolean>()
    private val voiced = ArrayDeque<Boolean>()
    private var prevPre = DoubleArray(frameSize)                           // poprzednia ramka po pre-emfazie (okno dźwięczności = 2 ramki, sygnał surowy bez pre-emfazy: pre-emfaza osłabiała dźwięczność mowy w szumie szerokopasmowym)
    private var frameIndex = 0
    private var validFrames = 0
    private var elapsedMs = 0.0
    private var silenceRunMs = 0.0
    private var lastVoicedMs = 0.0
    private var startedAtMs = -1.0
    private var on = false
    private var finished = false
    private var noiseRms = 0.0
    private var lastRms = 0.0
    /** Dźwięczność ostatniej ramki (0…1) — diagnostyka i testy. */
    var lastVoicing: Double = 0.0; private set

    override val speaking: Boolean get() = on
    override val threshold: Double get() = maxOf(p.trackedMinRms, noiseRms * p.trackedFactorOn)
    override val noise: Double get() = noiseRms
    override var peakRms: Double = 0.0; private set
    override val levelRms: Double get() = lastRms
    override val ready: Boolean get() = validFrames >= p.seedFrames || elapsedMs >= p.readyMs
    /** Początek wypowiedzi (ms od początku nagrania; wstecz o okno głosowania) albo -1. */
    val speechStartMs: Double get() = startedAtMs
    /** Czas końca ostatniej ramki z mową (ms) — koniec wypowiedzi bez doliczonej ciszy kończącej; -1, gdy nie było mowy. */
    var speechEndMs: Double = -1.0; private set

    override fun feed(samples: ShortArray, count: Int): VadEvent {
        if (finished) return VadEvent.None
        if (count > 0) pending += samples.copyOf(count)
        while (pending.size >= frameSize) {
            val ev = processFrame(pending, 0)
            pending = pending.copyOfRange(frameSize, pending.size)
            if (ev != VadEvent.None) { if (ev is VadEvent.SpeechEnded || ev == VadEvent.NoSpeech) { finished = true; pending = ShortArray(0) }; return ev }
        }
        return VadEvent.None
    }

    private fun processFrame(buf: ShortArray, off: Int): VadEvent {
        var sum = 0.0; var rawSum = 0.0
        val pre = DoubleArray(frameSize)
        for (i in 0 until frameSize) {
            val raw = buf[off + i].toDouble()
            pre[i] = raw; rawSum += raw * raw
            val y = lp.step(hp.step(raw)); sum += y * y
        }
        val rms = sqrt(sum / frameSize); val broad = sqrt(rawSum / frameSize)
        val zero = broad < p.zeroRms
        val voicing = if (zero || frameIndex == 0) 0.0 else periodicity(prevPre, pre)
        prevPre = pre; lastVoicing = voicing
        lastRms = rms; if (rms > peakRms) peakRms = rms
        elapsedMs += frameMs; frameIndex++
        recent.addLast(if (zero) 0.0 else rms); while (recent.size > p.smoothFrames.coerceAtLeast(1)) recent.removeFirst()
        if (!zero) {
            validFrames++
            // ramka dźwięczna to mowa (nie szum): nie zawyża szacunku szumu, gdy mówisz zaraz po „Start”
            // pierwsza ramka nie ma poprzedniej do oceny dźwięczności: gdy jest wyraźnie głośna, uznajemy ją za mowę (inaczej mowa od pierwszej ramki ustawiałaby szum na poziomie mowy)
            val loudVoiced = (voicing >= p.voicingThreshold && rms >= p.trackedMinRms * 3) || (frameIndex <= 1 && rms >= p.speechAbsRms)   // ramka z tonem krtaniowym to mowa, nie szum stacjonarny (okap, woda nie mają tonu)
            if (!loudVoiced) {
                window.addLast(rms); while (window.size > p.noiseWindowFrames + 1) window.removeFirst()
                noiseRms = if (window.size == 1) rms else maxOf(percentile(window, p.noisePercentile), 1.0)
                if (validFrames <= p.seedFrames) noiseRms = window.min()
            }
        }
        val smooth = recent.average()
        val thrOn = minOf(maxOf(p.trackedMinRms, noiseRms * p.trackedFactorOn), maxOf(p.speechAbsRms, p.trackedMinRms))   // próg względem szumu, ale nie wyżej niż „wyraźnie głośna mowa”
        val thrOff = maxOf(p.trackedMinRms * 0.7, noiseRms * p.trackedFactorOff)
        val isVoiced = voicing >= p.voicingThreshold
        if (!on) {
            val calibrated = !zero && (validFrames >= p.seedFrames || rms >= p.speechAbsRms)   // wyraźnie głośna mowa liczy się od pierwszej ramki
            votes.addLast(calibrated && rms >= thrOn); while (votes.size > p.voteWindow) votes.removeFirst()
            voiced.addLast(calibrated && rms >= thrOn && isVoiced); while (voiced.size > p.voteWindow) voiced.removeFirst()
            if (votes.size == p.voteWindow && votes.count { it } >= p.startVotes && voiced.count { it } >= p.voicedMin) {
                on = true; silenceRunMs = 0.0; lastVoicedMs = elapsedMs; startedAtMs = elapsedMs - votes.size * frameMs; speechEndMs = elapsedMs
                return VadEvent.SpeechStarted
            }
            return if (elapsedMs >= p.noSpeechTimeoutMs) VadEvent.NoSpeech else VadEvent.None
        }
        if (!zero && isVoiced && rms >= thrOff) lastVoicedMs = elapsedMs
        val lapsed = elapsedMs - lastVoicedMs >= p.voicedLapseMs
        if (!zero && smooth >= thrOff && !lapsed) { silenceRunMs = 0.0; speechEndMs = elapsedMs } else silenceRunMs += frameMs
        if (silenceRunMs >= p.silenceMs) return VadEvent.SpeechEnded(EndReason.SILENCE)
        if (elapsedMs - startedAtMs >= p.maxUtteranceMs) return VadEvent.SpeechEnded(EndReason.MAX_LENGTH)
        return VadEvent.None
    }

    /**
     * Dźwięczność okna 2 ramek (40 ms): maksimum znormalizowanej autokorelacji dla opóźnień 40–199 próbek (80–400 Hz przy 16 kHz), na sygnale surowym bez średniej.
     * Zwraca 0 dla zbyt cichego okna. Koszt ~100 tys. mnożeń na ramkę 20 ms.
     */
    private fun periodicity(a: DoubleArray, b: DoubleArray): Double {
        val n = a.size + b.size
        val w = DoubleArray(n) { if (it < a.size) a[it] else b[it - a.size] }
        var mx = 0.0; var mean = 0.0
        for (v in w) { mean += v; if (kotlin.math.abs(v) > mx) mx = kotlin.math.abs(v) }
        if (mx < 2.0) return 0.0
        mean /= n; for (i in 0 until n) w[i] -= mean
        val sq = DoubleArray(n + 1); for (i in 0 until n) sq[i + 1] = sq[i] + w[i] * w[i]
        val minLag = p.sampleRate / 400; val maxLag = (p.sampleRate / 80).coerceAtMost(n - 8)
        var best = 0.0
        for (lag in minLag until maxLag) {
            var dot = 0.0; for (i in 0 until n - lag) dot += w[i] * w[i + lag]
            val den = sqrt(sq[n - lag] * (sq[n] - sq[lag])) + 1e-9
            val r = dot / den; if (r > best) best = r
        }
        return best
    }

    private fun percentile(values: Collection<Double>, q: Double): Double {
        val s = values.sorted(); if (s.isEmpty()) return 0.0
        val pos = q * (s.size - 1); val lo = floor(pos).toInt(); val hi = minOf(lo + 1, s.size - 1)
        return s[lo] + (s[hi] - s[lo]) * (pos - lo)          // interpolacja liniowa jak w numpy.percentile
    }

    /** Biquad RBJ (forma II transponowana), Q = 0,7071 (Butterworth 2. rzędu); stan zachowany między ramkami. */
    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        private var z1 = 0.0; private var z2 = 0.0
        fun step(x: Double): Double { val o = b0 * x + z1; z1 = b1 * x - a1 * o + z2; z2 = b2 * x - a2 * o; return o }
        companion object {
            private fun make(hp: Boolean, fc: Double, fs: Int): Biquad {
                val w0 = 2 * PI * fc / fs; val al = sin(w0) / (2 * 0.7071); val c = cos(w0)
                val b = if (hp) doubleArrayOf((1 + c) / 2, -(1 + c), (1 + c) / 2) else doubleArrayOf((1 - c) / 2, 1 - c, (1 - c) / 2)
                val a0 = 1 + al
                return Biquad(b[0] / a0, b[1] / a0, b[2] / a0, -2 * c / a0, (1 - al) / a0)
            }
            fun highPass(fc: Double, fs: Int) = make(true, fc, fs)
            fun lowPass(fc: Double, fs: Int) = make(false, fc, fs)
        }
    }
}
