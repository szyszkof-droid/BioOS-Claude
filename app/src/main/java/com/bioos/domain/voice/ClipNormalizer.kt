package com.bioos.domain.voice

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Programowe wyrównanie głośności nagrania PRZED rozpoznawaniem mowy (cicha mowa z metra jest dla modeli trudniejsza niż ta sama mowa z bliska).
 * Wzmacniamy całe nagranie jednym stałym współczynnikiem tak, by szczyt (99,9. percentyl |próbki|, odporny na pojedyncze trzaski) wypadł na [TARGET_PEAK_DBFS];
 * nigdy nie ściszamy, wzmocnienie jest ograniczone ([MAX_GAIN_DB]), a sygnał jest obcinany do zakresu 16-bit. SNR się NIE poprawia (szum rośnie tak samo) — to nie jest odszumianie.
 * Czy wyrównanie pomaga rozpoznawaniu na telefonie, mierzy się A/B w trybie diagnostycznym; przełącznik w Ustawieniach → Głos.
 */
object ClipNormalizer {
    const val TARGET_PEAK_DBFS = -3.0
    const val MAX_GAIN_DB = 30.0
    /** Wzmocnienie poniżej tego progu jest pomijane (różnica nieistotna). */
    const val MIN_GAIN_DB = 1.0

    data class Result(val clip: AudioClip, val gainDb: Double, val peakBeforeDbfs: Double, val peakAfterDbfs: Double) {
        val applied: Boolean get() = gainDb > 0.0
        fun text(): String = "szczyt ${peakBeforeDbfs.toInt()} dBFS" + if (applied) " → ${peakAfterDbfs.toInt()} dBFS (wzmocniono o ${gainDb.roundToInt()} dB)" else " (bez zmiany)"
    }

    fun normalize(clip: AudioClip): Result {
        val n = clip.pcm.size / 2
        if (n == 0) return Result(clip, 0.0, -120.0, -120.0)
        val hist = IntArray(32769)
        for (i in 0 until n) hist[abs(sample(clip.pcm, i)).coerceAtMost(32768)]++
        val peak = percentile(hist, n, 0.999)
        if (peak < 1) return Result(clip, 0.0, -120.0, -120.0)
        val before = dbfs(peak)
        val gainDb = (TARGET_PEAK_DBFS - before).coerceAtMost(MAX_GAIN_DB)
        if (gainDb < MIN_GAIN_DB) return Result(clip, 0.0, before, before)
        val g = 10.0.pow(gainDb / 20.0)
        val out = ByteArray(clip.pcm.size)
        for (i in 0 until n) {
            val v = (sample(clip.pcm, i) * g).roundToInt().coerceIn(-32768, 32767)
            out[2 * i] = (v and 0xFF).toByte(); out[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return Result(AudioClip(out, clip.sampleRate), gainDb, before, before + gainDb)
    }

    private fun sample(pcm: ByteArray, i: Int): Int = ((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 0xFF)).toShort().toInt()

    private fun percentile(hist: IntArray, total: Int, q: Double): Int {
        val target = (total * q).toLong().coerceAtLeast(1)
        var acc = 0L
        for (v in hist.indices) { acc += hist[v]; if (acc >= target) return v }
        return hist.size - 1
    }

    private fun dbfs(peak: Int): Double = 20 * log10(peak / 32768.0)
}
