package com.bioos.domain.readiness

import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.Reading
import com.bioos.domain.body.Site
import com.bioos.domain.nutrition.WeightEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasurementGuideTest {
    private val today = "2026-12-08"

    @Test fun `brak danych zwraca niegotowy status i komunikaty prowadzace`() {
        val status = MeasurementGuide.evaluate(
            todayKey = today,
            weights = emptyList(),
            morningRecords = emptyList(),
            measurements = emptyList()
        )
        assertEquals(0, status.weightDaysLast7)
        assertFalse(status.weightReady)
        assertEquals(0, status.hrvDaysLast7)
        assertFalse(status.hrvReady)
        assertNull(status.waistDaysAgo)
        assertFalse(status.waistReady)
        assertNull(status.fullBodyDaysAgo)
        assertFalse(status.fullBodyReady)
        assertFalse(status.checkInReady)
        assertFalse(status.allOptimal)
        assertEquals(4, status.items.size)
    }

    @Test fun `komplet 3 wazen, 3 pomiarow H9 oraz aktualna talia i obwody daje allOptimal`() {
        val weights = listOf(
            WeightEntry("2026-12-03", 81.4f),
            WeightEntry("2026-12-06", 81.2f),
            WeightEntry("2026-12-08", 81.1f)
        )
        val records = listOf(
            MorningRecord("2026-12-04", 100L, rmssdMs = 42.0, restingBpm = 56, hrvSessionId = 1L),
            MorningRecord("2026-12-06", 200L, rmssdMs = 44.0, restingBpm = 55, hrvSessionId = 2L),
            MorningRecord("2026-12-08", 300L, rmssdMs = 45.0, restingBpm = 55, hrvSessionId = 3L)
        )
        val measurements = listOf(
            BodyMeasurement(
                dayKey = "2026-12-07",
                timestampMs = 500L,
                readings = mapOf(
                    Site.WAIST to Reading(82.0, 82.2),
                    Site.CHEST to Reading(104.0, 104.0),
                    Site.BICEPS to Reading(38.5, 38.5)
                )
            )
        )
        val status = MeasurementGuide.evaluate(
            todayKey = today,
            weights = weights,
            morningRecords = records,
            measurements = measurements
        )
        assertEquals(3, status.weightDaysLast7)
        assertTrue(status.weightReady)
        assertEquals(3, status.hrvDaysLast7)
        assertTrue(status.hrvReady)
        assertEquals(1, status.waistDaysAgo)
        assertTrue(status.waistReady)
        assertEquals(1, status.fullBodyDaysAgo)
        assertTrue(status.fullBodyReady)
        assertTrue(status.checkInReady)
        assertTrue(status.allOptimal)
        assertEquals("Dane do Check-inu kompletne ✓", status.headline)
        assertTrue(status.items[2].contains("1 dzień temu"))
        assertTrue(status.items[3].contains("1 dzień temu"))
    }

    @Test fun `przeterminowana talia starsza niz 7 dni blokuje checkInReady`() {
        val weights = listOf(
            WeightEntry("2026-12-04", 81.4f),
            WeightEntry("2026-12-06", 81.2f),
            WeightEntry("2026-12-08", 81.1f)
        )
        val measurements = listOf(
            BodyMeasurement(
                dayKey = "2026-11-25",
                timestampMs = 500L,
                readings = mapOf(Site.WAIST to Reading(83.0, 83.0))
            )
        )
        val status = MeasurementGuide.evaluate(
            todayKey = today,
            weights = weights,
            morningRecords = emptyList(),
            measurements = measurements
        )
        assertTrue(status.weightReady)
        assertEquals(13, status.waistDaysAgo)
        assertFalse(status.waistReady)
        assertFalse(status.checkInReady)
        assertTrue(status.items[2].contains("13 dni temu"))
    }
}
