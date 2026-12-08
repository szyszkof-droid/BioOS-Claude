package com.bioos.spike.wake

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * SPIKE A „Hej Bajo” (decyzja użytkownika 2026-11-23): dopasowanie do SZABLONÓW nagranych przez użytkownika, czysty Kotlin, bez modeli zewnętrznych, bez kodu w aplikacji (ten pakiet jest tylko w testach).
 * Cechy: MFCC (c1..c12, ramki 25 ms / krok 10 ms, 26 filtrów mel 100–4000 Hz) + log-energia do przycinania ciszy. Dopasowanie: DTW „podciągowe” (początek wolny, koniec w bieżącej ramce).
 */
class Mfcc(private val sr: Int = 16_000, private val nMel: Int = 26, val nCep: Int = 12, private val fLow: Double = 100.0, private val fHigh: Double = 4000.0) {
    val frameLen = (0.025 * sr).toInt(); val hop = (0.010 * sr).toInt(); private val nfft = 512
    private val window = DoubleArray(frameLen) { 0.54 - 0.46 * cos(2 * PI * it / (frameLen - 1)) }
    private val filters: Array<DoubleArray> = melBank()
    private val dct: Array<DoubleArray> = Array(nCep) { k -> DoubleArray(nMel) { m -> cos(PI * (k + 1) * (m + 0.5) / nMel) } }

    private fun hz2mel(f: Double) = 2595.0 * log10(1 + f / 700.0)
    private fun mel2hz(m: Double) = 700.0 * (Math.pow(10.0, m / 2595.0) - 1)
    private fun melBank(): Array<DoubleArray> {
        val pts = DoubleArray(nMel + 2) { mel2hz(hz2mel(fLow) + (hz2mel(fHigh) - hz2mel(fLow)) * it / (nMel + 1)) }
        val bins = IntArray(pts.size) { (pts[it] / sr * nfft).toInt().coerceIn(0, nfft / 2) }
        return Array(nMel) { m ->
            DoubleArray(nfft / 2 + 1).also { f ->
                for (k in bins[m]..bins[m + 1]) if (bins[m + 1] > bins[m]) f[k] = (k - bins[m]).toDouble() / (bins[m + 1] - bins[m])
                for (k in bins[m + 1]..bins[m + 2]) if (bins[m + 2] > bins[m + 1]) f[k] = (bins[m + 2] - k).toDouble() / (bins[m + 2] - bins[m + 1])
            }
        }
    }

    /** Ramki cech i log-energia (dB) każdej ramki. */
    class Result(val cep: Array<DoubleArray>, val energyDb: DoubleArray)

    fun compute(x: DoubleArray): Result {
        val n = if (x.size < frameLen) 0 else 1 + (x.size - frameLen) / hop
        val cep = Array(n) { DoubleArray(nCep) }; val en = DoubleArray(n)
        val re = DoubleArray(nfft); val im = DoubleArray(nfft)
        for (t in 0 until n) {
            java.util.Arrays.fill(re, 0.0); java.util.Arrays.fill(im, 0.0)
            var e = 0.0; val o = t * hop
            for (i in 0 until frameLen) { val v = (x[o + i] - (if (i > 0) 0.97 * x[o + i - 1] else 0.0)) * window[i]; re[i] = v; e += v * v }
            en[t] = 10 * log10(e / frameLen + 1e-3)
            fft(re, im)
            val pow = DoubleArray(nfft / 2 + 1) { re[it] * re[it] + im[it] * im[it] }
            val mel = DoubleArray(nMel) { m -> var s = 0.0; for (k in pow.indices) s += pow[k] * filters[m][k]; ln(s + 1e-3) }
            for (k in 0 until nCep) { var s = 0.0; for (m in 0 until nMel) s += dct[k][m] * mel[m]; cep[t][k] = s }
        }
        return Result(cep, en)
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size; var j = 0
        for (i in 1 until n) { var bit = n shr 1; while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }; j = j xor bit; if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t } }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len; val wr = cos(ang); val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]; val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci; val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi; re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val ncr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
    }
}

/** Szablon: cechy z przyciętą ciszą i odjętą średnią (CMN). */
class Template(val frames: Array<DoubleArray>) { val length: Int get() = frames.size }

object Wake {
    /** Przycięcie ciszy: ramki o energii nie niższej niż (maks − [rangeDb]) dB, od pierwszej do ostatniej aktywnej, z marginesem 2 ramek. */
    fun trim(r: Mfcc.Result, rangeDb: Double = 30.0): Template {
        val mx = r.energyDb.maxOrNull() ?: return Template(emptyArray())
        val act = r.energyDb.indices.filter { r.energyDb[it] >= mx - rangeDb }
        if (act.isEmpty()) return Template(emptyArray())
        val a = max(0, act.first() - 2); val b = min(r.cep.size - 1, act.last() + 2)
        return Template(cmn(Array(b - a + 1) { r.cep[a + it] }))
    }

    fun cmn(f: Array<DoubleArray>): Array<DoubleArray> {
        if (f.isEmpty()) return f
        val d = f[0].size; val mean = DoubleArray(d)
        for (v in f) for (k in 0 until d) mean[k] += v[k] / f.size
        return Array(f.size) { t -> DoubleArray(d) { k -> f[t][k] - mean[k] } }
    }

    /**
     * DTW podciągowe: szablon (T ramek) dopasowywany do końcówki okna (W ramek); początek ścieżki w oknie dowolny, koniec = ostatnia ramka okna.
     * Koszt: suma odległości euklidesowych wzdłuż ścieżki + [penalty] za każdy ruch niediagonalny, podzielona przez T. Mniej = lepiej.
     */
    fun subsequenceDtw(t: Array<DoubleArray>, w: Array<DoubleArray>, penalty: Double): Double {
        val tn = t.size; val wn = w.size
        if (tn == 0 || wn < tn / 2) return Double.MAX_VALUE
        var prev = DoubleArray(wn) { j -> dist(t[0], w[j]) }
        for (i in 1 until tn) {
            val cur = DoubleArray(wn) { Double.MAX_VALUE }
            for (j in 0 until wn) {
                val d = dist(t[i], w[j])
                var best = prev[j] + penalty                                   // ruch w pionie (kolejna ramka szablonu na tej samej ramce okna)
                if (j > 0) { best = min(best, prev[j - 1]); best = min(best, cur[j - 1] + penalty) }   // przekątna / poziomo
                cur[j] = if (best == Double.MAX_VALUE) best else best + d
            }
            prev = cur
        }
        return prev[wn - 1] / tn
    }

    private fun dist(a: DoubleArray, b: DoubleArray): Double { var s = 0.0; for (k in a.indices) { val d = a[k] - b[k]; s += d * d }; return sqrt(s) }

    /** Okno bieżące: ostatnie [w] ramek z odjętą średnią okna. */
    fun windowFeatures(cep: List<DoubleArray>, w: Int): Array<DoubleArray> {
        val from = max(0, cep.size - w); return cmn(Array(cep.size - from) { cep[from + it] })
    }

    /** Resampling liniowy (zmiana tempa i wysokości o [factor]; >1 = szybciej) — augmentacja pozytywów w harnessie. */
    fun resample(x: DoubleArray, factor: Double): DoubleArray = DoubleArray((x.size / factor).toInt()) { i ->
        val p = i * factor; val a = p.toInt().coerceAtMost(x.size - 1); val b = (a + 1).coerceAtMost(x.size - 1); val f = p - a; x[a] * (1 - f) + x[b] * f
    }

    fun rms(x: DoubleArray): Double = sqrt(x.sumOf { it * it } / max(1, x.size))
    fun db(x: Double) = 20 * log10(abs(x) + 1e-9)
}

/**
 * Strumieniowy detektor szablonów: co [evalEvery] ramek (domyślnie 10 = 100 ms) liczy najlepszy koszt DTW względem wszystkich szablonów dla końcówki strumienia.
 * Zwraca koszt (mniej = lepiej); decyzję „aktywacja” podejmuje wywołujący (próg), z okresem refrakcji.
 */
class WakeMatcher(private val mfcc: Mfcc, private val templates: List<Template>, private val penalty: Double = 0.35, private val evalEvery: Int = 10, private val windowFactor: Double = 1.5) {
    private val cep = ArrayList<DoubleArray>(); private var energy = ArrayList<Double>(); private var carry = DoubleArray(0); private var framesDone = 0
    var evaluations = 0L; private set

    /** Dodaje próbki PCM (double, skala int16); zwraca listę (czas w s, koszt) dla wykonanych ocen. */
    fun push(samples: DoubleArray): List<Pair<Double, Double>> {
        val x = carry + samples; val out = ArrayList<Pair<Double, Double>>()
        val r = mfcc.compute(x); val n = r.cep.size
        for (t in 0 until n) {
            cep += r.cep[t]; energy += r.energyDb[t]; framesDone++
            if (framesDone % evalEvery == 0) {
                var best = Double.MAX_VALUE
                for (tp in templates) { val w = Wake.windowFeatures(cep, (tp.length * windowFactor).toInt()); best = min(best, Wake.subsequenceDtw(tp.frames, w, penalty)); evaluations++ }
                out += framesDone * 0.010 to best
            }
        }
        val consumed = n * mfcc.hop
        carry = if (consumed < x.size) x.copyOfRange(consumed, x.size) else DoubleArray(0)
        if (cep.size > 600) { cep.subList(0, cep.size - 300).clear(); energy = ArrayList(energy.subList(energy.size - 300, energy.size)) }   // pamięć stała: ostatnie ok. 3–6 s
        return out
    }
}
