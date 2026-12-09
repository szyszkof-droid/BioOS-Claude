package com.bioos.domain.hrv

import java.util.Locale
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class DfaStatus {
    /** Za mało poprawnych interwałów R-R (< 120). */
    INSUFFICIENT_DATA,
    /** Zbyt dużo artefaktów (> 5% R-R) — wynik DFA-α1 byłby niewiarygodny (Rogers et al. 2021). */
    TOO_NOISY,
    /** Poprawnie obliczona estymacja DFA-α1. */
    OK
}

enum class DfaZone(val label: String) {
    BELOW_VT1("Poniżej progu VT1 (spokojne tlenowe)"),
    NEAR_VT1("Okolice progu VT1 (górna Strefa 2 · estymacja)"),
    ABOVE_VT1("Powyżej progu VT1 (wysiłek umiarkowany/progowy)"),
    HIGH_INTENSITY("Wysoka intensywność / zmęczenie (α1 < 0,50)")
}

data class DfaResult(
    val status: DfaStatus,
    val alpha1: Double?,
    val meanBpm: Int?,
    val validBeats: Int,
    val artifactFraction: Double,
    val zone: DfaZone?,
    val summary: String
)

data class DfaWindowPoint(val meanBpm: Int, val alpha1: Double)

data class Vt1Estimate(
    val vt1Bpm: Int,
    val suggestedZone2: IntRange,
    val windowCount: Int,
    val note: String
)

/**
 * Estymacja progu tlenowego VT1 metodą DFA-α1 (Detrended Fluctuation Analysis, skale n = 4..16) z surowych interwałów R-R pasa Polar H9
 * (Rogers et al. 2021; sekcja 4 planu). Wynik ZAWSZE oznaczany jako „estymacja” i wymaga weryfikacji testem mowy.
 * Algorytm czysto deterministyczny, bez AI, ze ścisłą bramką artefaktów (≤ 5%).
 */
object DfaAlpha1 {
    const val MIN_VALID_BEATS = 120
    const val MAX_ARTIFACT_FRACTION = 0.05
    const val VT1_ALPHA1_TARGET = 0.75
    private val SCALES = (4..16).toList()
    private val PL = Locale.forLanguageTag("pl-PL")

    fun compute(rrMs: List<Double>, filterParams: RrFilterParams = RrFilterParams()): DfaResult {
        if (rrMs.isEmpty()) {
            return DfaResult(DfaStatus.INSUFFICIENT_DATA, null, null, 0, 0.0, null, "Brak zapisu R-R z pasa H9.")
        }
        val analysis = RrFilter.analyze(rrMs, filterParams)
        val clean = rrMs.filterIndexed { i, _ -> analysis.valid[i] }
        if (analysis.artifactFraction > MAX_ARTIFACT_FRACTION) {
            return DfaResult(
                status = DfaStatus.TOO_NOISY,
                alpha1 = null,
                meanBpm = Hrv.meanBpm(rrMs, analysis.valid)?.roundToInt(),
                validBeats = clean.size,
                artifactFraction = analysis.artifactFraction,
                zone = null,
                summary = "Za dużo artefaktów R-R (${(analysis.artifactFraction * 100).roundToInt()}% > 5%) — zwilż elektrody pasa H9 i powtórz pomiar."
            )
        }
        if (clean.size < MIN_VALID_BEATS) {
            return DfaResult(
                status = DfaStatus.INSUFFICIENT_DATA,
                alpha1 = null,
                meanBpm = Hrv.meanBpm(rrMs, analysis.valid)?.roundToInt(),
                validBeats = clean.size,
                artifactFraction = analysis.artifactFraction,
                zone = null,
                summary = "Zbieranie czystych R-R do DFA-α1: ${clean.size}/$MIN_VALID_BEATS uderzeń."
            )
        }

        val alpha = computeDfaSlope(clean)
        val meanBpm = (60_000.0 / clean.average()).roundToInt()
        if (alpha == null || !alpha.isFinite()) {
            return DfaResult(DfaStatus.INSUFFICIENT_DATA, null, meanBpm, clean.size, analysis.artifactFraction, null, "Zbyt płaski sygnał R-R do wyznaczenia DFA-α1.")
        }
        val rounded = (alpha * 100.0).roundToInt() / 100.0
        val zone = when {
            rounded > 0.80 -> DfaZone.BELOW_VT1
            rounded >= 0.70 -> DfaZone.NEAR_VT1
            rounded >= 0.50 -> DfaZone.ABOVE_VT1
            else -> DfaZone.HIGH_INTENSITY
        }
        val summary = "DFA-α1 ≈ ${String.format(PL, "%.2f", rounded)} przy $meanBpm bpm (estymacja: ${zone.label}; sprawdź testem mowy)."
        return DfaResult(DfaStatus.OK, rounded, meanBpm, clean.size, analysis.artifactFraction, zone, summary)
    }

    /**
     * Wyznacza szacowane tętno progu VT1 (α1 = 0,75) z serii okien pomiarowych podczas spokojnego cardio / rampy tlenowej.
     * Wymaga co najmniej 3 okien obejmujących zakres powyżej i poniżej α1 = 0,75 (lub bliskiego przedziału 0,55..1,05).
     */
    fun estimateVt1Bpm(windows: List<DfaWindowPoint>): Vt1Estimate? {
        if (windows.size < 3) return null
        val sorted = windows.sortedBy { it.meanBpm }
        val minAlpha = sorted.minOf { it.alpha1 }
        val maxAlpha = sorted.maxOf { it.alpha1 }
        // Wymagamy przekroczenia lub bardzo bliskiego otoczenia progu 0,75, aby nie ekstrapolować w ciemno
        if (minAlpha > 0.82 || maxAlpha < 0.68) return null

        // Regresja liniowa: alpha1 = a + b * bpm (oczekiwane b < 0: im wyższe tętno, tym niższe α1)
        val xs = sorted.map { it.meanBpm.toDouble() }
        val ys = sorted.map { it.alpha1 }
        val meanX = xs.average()
        val meanY = ys.average()
        var num = 0.0
        var den = 0.0
        for (i in xs.indices) {
            val dx = xs[i] - meanX
            num += dx * (ys[i] - meanY)
            den += dx * dx
        }
        if (den <= 1e-6) return null
        val slope = num / den
        if (slope >= -1e-4) return null // brak fizjologicznego spadku α1 wraz ze wzrostem tętna

        val intercept = meanY - slope * meanX
        val rawVt1 = (VT1_ALPHA1_TARGET - intercept) / slope
        val minObserved = sorted.first().meanBpm
        val maxObserved = sorted.last().meanBpm
        // Bez dalekiej ekstrapolacji poza zaobserwowane tętno (±10 bpm)
        if (rawVt1 < minObserved - 10 || rawVt1 > maxObserved + 10) return null
        val vt1 = rawVt1.roundToInt().coerceIn(95, 185)
        val z2Low = (vt1 - 15).coerceAtLeast(85)
        return Vt1Estimate(
            vt1Bpm = vt1,
            suggestedZone2 = z2Low..vt1,
            windowCount = sorted.size,
            note = "Estymacja progu VT1 z pasa H9 (DFA-α1 = 0,75): ok. $vt1 bpm → proponowana Strefa 2: $z2Low–$vt1 bpm. Potwierdź testem mowy."
        )
    }

    private fun computeDfaSlope(series: List<Double>): Double? {
        val n = series.size
        val mean = series.average()
        val y = DoubleArray(n)
        var acc = 0.0
        for (i in 0 until n) {
            acc += (series[i] - mean)
            y[i] = acc
        }

        val logN = ArrayList<Double>(SCALES.size)
        val logF = ArrayList<Double>(SCALES.size)

        for (scale in SCALES) {
            val segments = n / scale
            if (segments < 2) continue
            val meanX = (scale - 1) / 2.0
            var varX = 0.0
            for (k in 0 until scale) {
                val dx = k - meanX
                varX += dx * dx
            }
            if (varX <= 0.0) continue

            var sumSqErr = 0.0
            for (seg in 0 until segments) {
                val start = seg * scale
                var meanY = 0.0
                for (k in 0 until scale) meanY += y[start + k]
                meanY /= scale

                var covXY = 0.0
                for (k in 0 until scale) covXY += (k - meanX) * (y[start + k] - meanY)
                val slope = covXY / varX
                val intercept = meanY - slope * meanX

                for (k in 0 until scale) {
                    val fit = intercept + slope * k
                    val diff = y[start + k] - fit
                    sumSqErr += diff * diff
                }
            }
            val rms = sqrt(sumSqErr / (segments * scale))
            if (rms > 1e-9 && rms.isFinite()) {
                logN += ln(scale.toDouble())
                logF += ln(rms)
            }
        }
        if (logN.size < 4) return null

        val mX = logN.average()
        val mY = logF.average()
        var num = 0.0
        var den = 0.0
        for (i in logN.indices) {
            val dx = logN[i] - mX
            num += dx * (logF[i] - mY)
            den += dx * dx
        }
        return if (den > 1e-12) num / den else null
    }
}
