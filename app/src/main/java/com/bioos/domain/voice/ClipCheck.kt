package com.bioos.domain.voice

import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Kontrola nagrania po „Stop”/utracie dźwięku, ZANIM pójdzie do rozpoznawania: bardzo krótkie (< [MIN_MS]) albo sama cisza dają komunikat
 * z liczbami (zamiast pustego wyniku i zbędnego zapytania do dostawcy). Parametry w jednym miejscu.
 */
object ClipCheck {
    const val MIN_MS = 500L
    /** Najgłośniejsza ramka 20 ms poniżej tego poziomu = cisza (szum własny mikrofonu bywa ok. −70 dBFS). */
    const val SILENCE_DBFS = -66.0

    /** Komunikat o problemie albo null, gdy nagranie nadaje się do wysłania. */
    fun problem(clip: AudioClip?): String? {
        if (clip == null || clip.pcm.size < 2) return "Nie ma nagrania — nic nie wysłano. Dotknij mikrofon i powiedz polecenie."
        if (clip.durationMs < MIN_MS) return "Nagranie jest zbyt krótkie (${clip.durationMs} ms, minimum $MIN_MS ms) — nic nie wysłano. Mów dłużej, potem dotknij Stop."
        val peak = peakDbfs(clip)
        if (peak < SILENCE_DBFS) return "W nagraniu była tylko cisza (najgłośniej ${peak.toInt()} dBFS) — nic nie wysłano. Sprawdź mikrofon w Ustawieniach → Głos (tryb diagnostyczny)."
        return null
    }

    /** Poziom najgłośniejszej ramki 20 ms w dBFS (−120 = zero). */
    fun peakDbfs(clip: AudioClip): Double {
        val frame = clip.sampleRate / 50
        val n = clip.pcm.size / 2
        var best = 0.0
        var i = 0
        while (i < n) {
            val end = minOf(n, i + frame)
            var sum = 0.0
            for (k in i until end) {
                val s = ((clip.pcm[2 * k + 1].toInt() shl 8) or (clip.pcm[2 * k].toInt() and 0xFF)).toShort().toInt()
                sum += s.toDouble() * s
            }
            val rms = sqrt(sum / (end - i))
            if (rms > best) best = rms
            i = end
        }
        return if (best < 1.0) -120.0 else 20 * log10(best / 32768.0)
    }
}
