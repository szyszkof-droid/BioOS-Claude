package com.bioos.domain.cardio

import kotlin.math.roundToInt

/** Pojedyncza próbka telemetrii sesji cardio (tętno i opcjonalna prędkość GPS). */
data class CardioSample(
    val timestampMs: Long,
    val bpm: Int?,
    val speedMps: Float? = null
)

/** Klasyfikacja dryfu tętna (Pa:HR / dryf tętna między pierwszą a drugą połową sesji). */
enum class DriftStatus {
    /** Za krótka sesja (< 10 min) lub za mało próbek z tętnem. */
    INSUFFICIENT_DATA,
    /** Dryf < 5% — stabilna baza tlenowa, gotowość do wydłużenia sesji. */
    STABLE_UNDER_5,
    /** Dryf 5–10% — umiarkowany dryf tętna. */
    MODERATE_5_TO_10,
    /** Dryf > 10% — wysoki dryf tętna, nie wydłużać czasu sesji. */
    HIGH_OVER_10
}

/** Wskaźniki jakości sesji cardio (Etap 1: czas w Z2, dryf Pa:HR, wydajność tlenowa, HRR60). */
data class CardioSessionMetrics(
    val avgBpm: Int?,
    val maxBpm: Int?,
    val timeInZone2Ms: Long,
    val timeBelowZone2Ms: Long,
    val timeAboveZone2Ms: Long,
    val timeTrackedHrMs: Long,
    /** Odsetek czasu z pomiarem HR spędzony w Strefie 2 (0..100). */
    val zone2Pct: Int?,
    /** Dryf tętna / Pa:HR w procentach (dodatni = wzrost kosztu tętna w drugiej połowie sesji). */
    val hrDriftPct: Double?,
    val driftStatus: DriftStatus,
    /** Wydajność tlenowa: pokonane metry na jedno uderzenie serca (m/skurcz). */
    val metersPerBeat: Double?,
    /** Spadek tętna w 60 s po szczycie / zakończeniu wysiłku (bpm), jeśli próbki obejmują fazę schłodzenia. */
    val hrr60DropBpm: Int? = null
)

object CardioIndicators {
    const val DEFAULT_MIN_DRIFT_SAMPLES = 6
    const val DEFAULT_MIN_DRIFT_DURATION_MS = 10 * 60_000L
    private const val WARMUP_SKIP_MS = 2 * 60_000L
    private const val MAX_SAMPLE_GAP_MS = 30_000L
    private const val MIN_VALID_SPEED_MPS = 0.3f

    /**
     * Oblicza wskaźniki sesji cardio z próbek telemetrii:
     * - czas i % w Strefie 2 ([zone2]),
     * - dryf tętna / Pa:HR (pierwsza połowa vs druga połowa po odrzuceniu pierwszych 2 min rozgrzewki, jeśli sesja trwa ≥ 10 min),
     * - wydajność tlenową (`metry / uderzenie serca`).
     */
    fun analyze(
        samples: List<CardioSample>,
        startedAtMs: Long,
        endedAtMs: Long?,
        totalDistanceMeters: Double,
        zone2: IntRange,
        minSamplesForDrift: Int = DEFAULT_MIN_DRIFT_SAMPLES,
        minDurationForDriftMs: Long = DEFAULT_MIN_DRIFT_DURATION_MS
    ): CardioSessionMetrics {
        val validHr = samples
            .filter { it.bpm != null && it.bpm > 0 }
            .sortedBy { it.timestampMs }

        if (validHr.isEmpty()) {
            return CardioSessionMetrics(
                avgBpm = null,
                maxBpm = null,
                timeInZone2Ms = 0L,
                timeBelowZone2Ms = 0L,
                timeAboveZone2Ms = 0L,
                timeTrackedHrMs = 0L,
                zone2Pct = null,
                hrDriftPct = null,
                driftStatus = DriftStatus.INSUFFICIENT_DATA,
                metersPerBeat = null,
                hrr60DropBpm = null
            )
        }

        val avgBpm = validHr.map { it.bpm!! }.average().roundToInt()
        val maxBpm = validHr.maxOf { it.bpm!! }

        // 1. Czas w Strefie 2 (ważony odstępami czasu między kolejnymi odczytami z limitem luki 30 s)
        var inZ2Ms = 0L
        var belowZ2Ms = 0L
        var aboveZ2Ms = 0L
        for (i in validHr.indices) {
            val current = validHr[i]
            val nextTs = validHr.getOrNull(i + 1)?.timestampMs ?: endedAtMs ?: current.timestampMs
            val dt = (nextTs - current.timestampMs).coerceIn(0L, MAX_SAMPLE_GAP_MS)
            val bpm = current.bpm!!
            when {
                bpm < zone2.first -> belowZ2Ms += dt
                bpm > zone2.last -> aboveZ2Ms += dt
                else -> inZ2Ms += dt
            }
        }
        val trackedMs = inZ2Ms + belowZ2Ms + aboveZ2Ms
        val zone2Pct = if (trackedMs > 0L) {
            ((inZ2Ms * 100.0) / trackedMs).roundToInt().coerceIn(0, 100)
        } else {
            val countInZ2 = validHr.count { it.bpm!! in zone2 }
            ((countInZ2 * 100.0) / validHr.size).roundToInt().coerceIn(0, 100)
        }

        // 2. Dryf tętna / Pa:HR (pierwsza połowa vs druga połowa po rozgrzewce)
        val hrDriftPct = computeDriftPct(validHr, minSamplesForDrift, minDurationForDriftMs)
        val driftStatus = when {
            hrDriftPct == null -> DriftStatus.INSUFFICIENT_DATA
            hrDriftPct < 5.0 -> DriftStatus.STABLE_UNDER_5
            hrDriftPct <= 10.0 -> DriftStatus.MODERATE_5_TO_10
            else -> DriftStatus.HIGH_OVER_10
        }

        // 3. Wydajność tlenowa (metry na uderzenie serca)
        val endMs = endedAtMs ?: validHr.last().timestampMs
        val sessionDurationMs = (endMs - startedAtMs).coerceAtLeast(0L)
        val metersPerBeat = if (totalDistanceMeters >= 100.0 && sessionDurationMs >= 60_000L && avgBpm > 0) {
            val totalBeats = avgBpm * (sessionDurationMs / 60_000.0)
            if (totalBeats > 0.0) Math.round((totalDistanceMeters / totalBeats) * 100.0) / 100.0 else null
        } else null

        return CardioSessionMetrics(
            avgBpm = avgBpm,
            maxBpm = maxBpm,
            timeInZone2Ms = inZ2Ms,
            timeBelowZone2Ms = belowZ2Ms,
            timeAboveZone2Ms = aboveZ2Ms,
            timeTrackedHrMs = trackedMs,
            zone2Pct = zone2Pct,
            hrDriftPct = hrDriftPct,
            driftStatus = driftStatus,
            metersPerBeat = metersPerBeat
        )
    }

    private fun computeDriftPct(
        validHr: List<CardioSample>,
        minSamples: Int,
        minDurationMs: Long
    ): Double? {
        if (validHr.size < minSamples) return null
        val firstTs = validHr.first().timestampMs
        val lastTs = validHr.last().timestampMs
        if (lastTs - firstTs < minDurationMs) return null

        val afterWarmup = validHr.filter { it.timestampMs >= firstTs + WARMUP_SKIP_MS }
        val steady = if (afterWarmup.size >= minSamples &&
            afterWarmup.last().timestampMs - afterWarmup.first().timestampMs >= minDurationMs / 2
        ) {
            afterWarmup
        } else {
            validHr
        }

        val midTs = (steady.first().timestampMs + steady.last().timestampMs) / 2L
        val firstHalf = steady.filter { it.timestampMs <= midTs }
        val secondHalf = steady.filter { it.timestampMs > midTs }
        if (firstHalf.size < 2 || secondHalf.size < 2) return null

        val avgBpm1 = firstHalf.map { it.bpm!!.toDouble() }.average()
        val avgBpm2 = secondHalf.map { it.bpm!!.toDouble() }.average()
        if (avgBpm1 <= 0.0 || avgBpm2 <= 0.0) return null

        val speed1 = firstHalf.mapNotNull { it.speedMps?.takeIf { s -> s >= MIN_VALID_SPEED_MPS }?.toDouble() }
        val speed2 = secondHalf.mapNotNull { it.speedMps?.takeIf { s -> s >= MIN_VALID_SPEED_MPS }?.toDouble() }
        val hasSpeed = speed1.size * 2 >= firstHalf.size && speed2.size * 2 >= secondHalf.size

        val rawDriftPct = if (hasSpeed) {
            val ef1 = speed1.average() / avgBpm1
            val ef2 = speed2.average() / avgBpm2
            if (ef1 <= 0.0) return null
            ((ef1 - ef2) / ef1) * 100.0
        } else {
            ((avgBpm2 - avgBpm1) / avgBpm1) * 100.0
        }
        return Math.round(rawDriftPct * 10.0) / 10.0
    }

    /**
     * Oblicza HRR60 (spadek tętna w 60 sekund po zakończeniu wysiłku), jeśli dostępne są próbki z okna
     * [effortEndedAtMs] oraz [effortEndedAtMs + 45s .. effortEndedAtMs + 75s].
     */
    fun computeHrr60(samples: List<CardioSample>, effortEndedAtMs: Long): Int? {
        val valid = samples.filter { it.bpm != null && it.bpm > 0 }
        val endPeak = valid
            .filter { it.timestampMs in (effortEndedAtMs - 30_000L)..(effortEndedAtMs + 5_000L) }
            .maxOfOrNull { it.bpm!! } ?: return null
        val after60 = valid
            .filter { it.timestampMs in (effortEndedAtMs + 45_000L)..(effortEndedAtMs + 75_000L) }
            .minOfOrNull { it.bpm!! } ?: return null
        return (endPeak - after60).coerceAtLeast(0)
    }
}
