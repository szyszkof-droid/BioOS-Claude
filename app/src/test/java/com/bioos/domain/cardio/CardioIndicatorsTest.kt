package com.bioos.domain.cardio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardioIndicatorsTest {
    private val zone2 = 123..137

    @Test fun `brak probek z tetnem zwraca puste metryki i INSUFFICIENT_DATA`() {
        val m = CardioIndicators.analyze(emptyList(), 0L, 1200_000L, 3000.0, zone2)
        assertNull(m.avgBpm)
        assertNull(m.zone2Pct)
        assertNull(m.hrDriftPct)
        assertEquals(DriftKind.NONE, m.driftKind)
        assertEquals(DriftStatus.INSUFFICIENT_DATA, m.driftStatus)
        assertNull(m.metersPerBeat)
    }

    @Test fun `czas w strefie 2 i wydajnosc tlenowa m na uderzenie serca`() {
        val start = 1_000_000L
        // 20 próbek co 15 s (= 300 s = 5 min): 15 w Z2 (130 bpm), 3 poniżej (115 bpm), 2 powyżej (145 bpm)
        // Średnia: (3*115 + 15*130 + 2*145) / 20 = 2585 / 20 = 129,25 -> 129 bpm
        val samples = (0 until 20).map { i ->
            val bpm = when {
                i < 3 -> 115
                i < 18 -> 130
                else -> 145
            }
            CardioSample(timestampMs = start + i * 15_000L, bpm = bpm)
        }
        val end = start + 20 * 15_000L
        val m = CardioIndicators.analyze(samples, start, end, totalDistanceMeters = 1000.0, zone2 = zone2)
        assertEquals(129, m.avgBpm)
        assertEquals(145, m.maxBpm)
        assertEquals(75, m.zone2Pct)
        assertEquals(225_000L, m.timeInZone2Ms)
        assertEquals(45_000L, m.timeBelowZone2Ms)
        assertEquals(30_000L, m.timeAboveZone2Ms)
        // 5 min przy śr. 129 bpm = 645 uderzeń; 1000 m / 645 = 1,55 m/skurcz
        assertEquals(1.55, m.metersPerBeat!!, 0.01)
        // < 10 min → za mało danych na dryf Pa:HR
        assertNull(m.hrDriftPct)
        assertEquals(DriftStatus.INSUFFICIENT_DATA, m.driftStatus)
    }

    @Test fun `dryf tetna ponizej 5 procent daje STABLE_UNDER_5 a powyzej 10 procent daje HIGH_OVER_10`() {
        val start = 0L
        // 30 minut co 30 s (61 próbek). Po 2 min rozgrzewki (próbki 4..60):
        // Pierwsza połowa: 128 bpm, druga połowa: 131 bpm (+2,3% dryfu HR_ONLY)
        val stableSamples = (0..60).map { i ->
            val ts = start + i * 30_000L
            val bpm = if (i <= 32) 128 else 131
            CardioSample(ts, bpm)
        }
        val stable = CardioIndicators.analyze(stableSamples, start, start + 60 * 30_000L, 5000.0, zone2)
        assertNotNull(stable.hrDriftPct)
        assertTrue("Oczekiwano dryfu < 5%, było ${stable.hrDriftPct}", stable.hrDriftPct!! in 1.5..3.5)
        assertEquals(DriftKind.HR_ONLY, stable.driftKind)
        assertEquals(DriftStatus.STABLE_UNDER_5, stable.driftStatus)

        // Wysoki dryf: pierwsza połowa 125 bpm, druga połowa 142 bpm (+13,6% dryfu)
        val highDriftSamples = (0..60).map { i ->
            val ts = start + i * 30_000L
            val bpm = if (i <= 32) 125 else 142
            CardioSample(ts, bpm)
        }
        val high = CardioIndicators.analyze(highDriftSamples, start, start + 60 * 30_000L, 5000.0, zone2)
        assertTrue("Oczekiwano dryfu > 10%, było ${high.hrDriftPct}", high.hrDriftPct!! > 10.0)
        assertEquals(DriftStatus.HIGH_OVER_10, high.driftStatus)
    }

    @Test fun `dryf Pa_HR uwzglednia predkosc GPS i ignoruje postoje ponizej 0,5 m na s`() {
        val start = 0L
        // Stałe tętno 130 bpm, prędkość spada z 3,0 m/s w 1. połowie do 2,76 m/s w 2. połowie → spadek EF o 8%
        // W środku pojedyncza próbka postoju (0,1 m/s na światłach) jest pomijana.
        val samples = (0..60).map { i ->
            val ts = start + i * 30_000L
            val speed = when {
                i == 20 -> 0.1f
                i <= 32 -> 3.0f
                else -> 2.76f
            }
            CardioSample(ts, bpm = 130, speedMps = speed)
        }
        val m = CardioIndicators.analyze(samples, start, start + 60 * 30_000L, 5200.0, zone2)
        assertEquals(8.0, m.hrDriftPct!!, 0.2)
        assertEquals(DriftKind.PA_HR, m.driftKind)
        assertEquals(DriftStatus.MODERATE_5_TO_10, m.driftStatus)
    }

    @Test fun `computeHrr60 liczy spadek tetna w 60 sekund po zakonczeniu wysilku i nie zaburza sredniego tetna sesji`() {
        val startMs = 0L
        val endMs = 600_000L
        val samples = listOf(
            CardioSample(endMs - 10_000L, 130),
            CardioSample(endMs, 134),
            CardioSample(endMs + 30_000L, 118),
            CardioSample(endMs + 60_000L, 106)
        )
        assertEquals(28, CardioIndicators.computeHrr60(samples, endMs))
        val m = CardioIndicators.analyze(samples, startMs, endMs, 1500.0, zone2)
        assertEquals(28, m.hrr60DropBpm)
        // Próbki schłodzenia po endMs (+30s, +60s) nie zaniżają średniego tętna ani % w Strefie 2 z samego wysiłku (130 i 134 bpm -> śr. 132 bpm, 100% w Z2)
        assertEquals(132, m.avgBpm)
        assertEquals(100, m.zone2Pct)
    }
}
