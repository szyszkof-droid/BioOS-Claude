package com.bioos.audit

import com.bioos.domain.body.BodyMeasurement
import com.bioos.domain.body.Reading
import com.bioos.domain.body.Site
import com.bioos.domain.checkin.SignalsBuilder
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class SiteFreshnessTest {
    private val now = LocalDate.of(2026, 9, 24)
    private fun sample(daysAgo: Long, site: Site, value: Double) = BodyMeasurement(
        now.minusDays(daysAgo).toString(), now.minusDays(daysAgo).toEpochDay() * 86400000L,
        mapOf(site to Reading(value, null))
    )

    private fun readings(age: Long, more: List<BodyMeasurement>) =
        listOf(sample(age + 14, Site.WAIST, 89.8), sample(age, Site.WAIST, 88.4)) + more

    private fun build(age: Long) = SignalsBuilder.build(now.toString(), emptyList(),
        readings(age, listOf(sample(0, Site.CHEST, 94.0))), heightCm = 180)

    @Test fun chestTodayCannotRefreshWaistFromTwelveWeeksAgo() {
        val signals = build(84)
        assertNull(signals.currentWaistCm)
        assertNull(signals.waist2w)
    }
    @Test fun dayFifteenIsExpiredEvenWithinHistoryWindow() {
        assertNull(build(15).currentWaistCm)
        assertNull(build(15).waist2w)
    }
    @Test fun currentCircumferenceHasAuditableDates() {
        val points = listOf(sample(0, Site.THIGH, 52.3), sample(24, Site.THIGH, 51.2))
        val lines = SignalsBuilder.measurementDates(now.toString(), points)
        assertTrue(lines.single().contains(now.minusDays(24).toString()))
        assertTrue(lines.single().contains(now.toString()))
        assertTrue(lines.single().contains(Site.THIGH.label))
    }

    @Test fun expiredSiteIsAbsentFromDatesEvenWithAFreshChest() {
        val chest = listOf(sample(0, Site.CHEST, 94.0), sample(17, Site.CHEST, 93.0))
        val lines = SignalsBuilder.measurementDates(now.toString(), readings(15, chest))
        assertTrue(lines.any { it.contains(Site.CHEST.label) })
        assertFalse(lines.any { it.contains(Site.WAIST.label) })
    }

    @Test fun dayFourteenIsStillUsable() {
        assertEquals(88.4, requireNotNull(build(14).currentWaistCm), 0.0001)
        assertEquals(-1.4, requireNotNull(build(14).waist2w), 0.0001)
    }
    @Test fun laterObservationCannotChangeEarlierDecision() {
        val observations = readings(1, emptyList())
        val baseline = SignalsBuilder.build(now.toString(), emptyList(), observations)
        assertEquals(baseline, SignalsBuilder.build(now.toString(), emptyList(),
            observations + sample(-1, Site.WAIST, 101.0)))
        assertEquals(-1.4, requireNotNull(baseline.waist2w), 0.0001)
    }
}
