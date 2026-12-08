package com.bioos.domain.voice

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** Parametry detektora w wersji 1 (przed poprawką z 2026-11-24): stały dolny próg 60 RMS, mnożnik 2,0, 6 z 8 ramek. */
val LEGACY_PARAMS = VadParams(trackedMinRms = 60.0, trackedFactorOn = 2.0, startVotes = 6)

/** Poprzedni detektor śledzący (wersja 1) — KOPIA TYLKO DO PORÓWNAŃ w teście odtwarzania nagrań z telefonu; nie jest używana w aplikacji. */
class LegacyTrackedDetector(private val p: VadParams = LEGACY_PARAMS) : SpeechDetector {
    private val frameSize = (p.sampleRate / 50).coerceAtLeast(1)          // 20 ms
    private val frameMs = 1000.0 * frameSize / p.sampleRate
    private val hp = Biquad.highPass(p.bandLowHz, p.sampleRate); private val lp = Biquad.lowPass(p.bandHighHz, p.sampleRate)
    private var pending = ShortArray(0)
    private val window = ArrayDeque<Double>()                              // RMS ostatnich ramek (szum = percentyl)
    private val votes = ArrayDeque<Boolean>()
    private var frameIndex = 0
    private var elapsedMs = 0.0
    private var silenceRunMs = 0.0
    private var startedAtMs = -1.0
    private var on = false
    private var finished = false
    private var noiseRms = 0.0
    private var lastRms = 0.0

    override val speaking: Boolean get() = on
    override val threshold: Double get() = maxOf(p.trackedMinRms, noiseRms * p.trackedFactorOn)
    override val noise: Double get() = noiseRms
    override var peakRms: Double = 0.0; private set
    override val levelRms: Double get() = lastRms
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
        var sum = 0.0
        for (i in 0 until frameSize) { val y = lp.step(hp.step(buf[off + i].toDouble())); sum += y * y }
        val rms = sqrt(sum / frameSize)
        lastRms = rms; if (rms > peakRms) peakRms = rms
        elapsedMs += frameMs
        window.addLast(rms); while (window.size > p.noiseWindowFrames + 1) window.removeFirst()
        noiseRms = if (frameIndex == 0) rms else maxOf(percentile(window, p.noisePercentile), 1.0)
        frameIndex++
        val thrOn = maxOf(p.trackedMinRms, noiseRms * p.trackedFactorOn)
        val thrOff = maxOf(p.trackedMinRms * 0.7, noiseRms * p.trackedFactorOff)
        if (!on) {
            votes.addLast(rms >= thrOn); while (votes.size > p.voteWindow) votes.removeFirst()
            if (votes.size == p.voteWindow && votes.count { it } >= p.startVotes) {
                on = true; silenceRunMs = 0.0; startedAtMs = elapsedMs - votes.size * frameMs; speechEndMs = elapsedMs
                return VadEvent.SpeechStarted
            }
            return if (elapsedMs >= p.noSpeechTimeoutMs) VadEvent.NoSpeech else VadEvent.None
        }
        if (rms >= thrOff) { silenceRunMs = 0.0; speechEndMs = elapsedMs } else silenceRunMs += frameMs
        if (silenceRunMs >= p.silenceMs) return VadEvent.SpeechEnded(EndReason.SILENCE)
        if (elapsedMs - startedAtMs >= p.maxUtteranceMs) return VadEvent.SpeechEnded(EndReason.MAX_LENGTH)
        return VadEvent.None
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
