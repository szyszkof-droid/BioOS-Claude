package com.bioos.domain.hrv

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Parametry filtra artefaktów R-R (nie na sztywno).
 * @param maxJump największa dopuszczalna względna różnica od ostatniego przyjętego uderzenia (0,20 = 20%)
 * @param reseedAfter po tylu kolejnych odrzuceniach „w zakresie” uznajemy, że rytm naprawdę się zmienił, i przyjmujemy nowy punkt odniesienia
 */
data class RrFilterParams(
    val minMs: Double = 300.0,
    val maxMs: Double = 2000.0,
    val maxJump: Double = 0.20,
    val reseedAfter: Int = 3
)

/** [valid] ma tyle elementów co wejście; false = artefakt (poza zakresem albo skok > maxJump). */
data class RrAnalysis(val valid: List<Boolean>) {
    val total: Int get() = valid.size
    val artifactCount: Int get() = valid.count { !it }
    val validCount: Int get() = valid.count { it }
    val artifactFraction: Double get() = if (valid.isEmpty()) 0.0 else artifactCount.toDouble() / valid.size
}

object RrFilter {
    /**
     * Oznacza artefakty: uderzenie poza fizjologicznym zakresem albo różniące się o > [RrFilterParams.maxJump] od ostatniego przyjętego.
     * Po [RrFilterParams.reseedAfter] kolejnych odrzuceniach (w zakresie) przyjmuje bieżące jako nowy punkt odniesienia — filtr nie „zacina się”.
     */
    fun analyze(rrMs: List<Double>, p: RrFilterParams = RrFilterParams()): RrAnalysis {
        val valid = ArrayList<Boolean>(rrMs.size)
        var ref: Double? = null
        var streak = 0
        for (x in rrMs) {
            if (x < p.minMs || x > p.maxMs) { valid += false; continue }
            val r = ref
            if (r == null) { valid += true; ref = x; streak = 0; continue }
            if (abs(x - r) / r > p.maxJump) {
                streak++
                if (streak >= p.reseedAfter) { valid += true; ref = x; streak = 0 } else valid += false
            } else {
                valid += true; ref = x; streak = 0
            }
        }
        return RrAnalysis(valid)
    }
}

object Hrv {
    /**
     * RMSSD z oczyszczonych danych: liczą się tylko RÓŻNICE sąsiednich uderzeń, z których oba są poprawne
     * (różnica „przez dziurę” po usuniętym uderzeniu obejmuje dwa interwały i zawyżałaby wynik).
     * null = brak ani jednej poprawnej pary.
     */
    fun rmssd(rrMs: List<Double>, valid: List<Boolean>): Double? {
        require(rrMs.size == valid.size) { "Długość listy ważności musi równać się liczbie R-R" }
        var sum = 0.0
        var n = 0
        for (i in 1 until rrMs.size) {
            if (valid[i] && valid[i - 1]) { val d = rrMs[i] - rrMs[i - 1]; sum += d * d; n++ }
        }
        return if (n == 0) null else sqrt(sum / n)
    }

    /** Liczba par sąsiednich poprawnych uderzeń (podstawa RMSSD). */
    fun validPairs(valid: List<Boolean>): Int = (1 until valid.size).count { valid[it] && valid[it - 1] }

    /** Średnie tętno z poprawnych uderzeń: 60 000 / średni R-R (null = brak poprawnych). */
    fun meanBpm(rrMs: List<Double>, valid: List<Boolean>): Double? {
        val ok = rrMs.filterIndexed { i, _ -> valid[i] }
        return if (ok.isEmpty()) null else 60_000.0 / ok.average()
    }
}
