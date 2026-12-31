package com.bioos.audit

import com.bioos.domain.hrv.HrvAttempt
import com.bioos.domain.hrv.HrvAttempts
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class HrvAttemptsTest {
    private val morning = HrvAttempt(1, Instant.parse("2026-04-01T06:35:10Z").toEpochMilli(), true, 250, 230)
    private val evening = HrvAttempt(2, Instant.parse("2026-04-01T21:15:11Z").toEpochMilli(), false, 150, 73)
    private fun show(id: Long?, vararg rows: HrvAttempt) = HrvAttempts.describe(rows.toList(), id, ZoneOffset.UTC)

    @Test fun failedRepeatExplainsWhichMeasurementWasRetained() {
        val summary = show(1, evening, morning)
        assertTrue(summary.title.orEmpty().contains("06:35"))
        val details = requireNotNull(summary.details)
        assertTrue("230/250" in details && "21:15" in details && "bez zmiany" in details)
        assertEquals(summary, show(1, morning, evening))
    }

    @Test fun rejectedAloneIsNotAValidDailyReading() {
        val summary = show(2, evening)
        assertNull(summary.title)
        assertTrue("niewystarczająca" in requireNotNull(summary.details))
        assertNull(show(null).details)
    }

    @Test fun acceptedEveningIsNotLabelledMorning() {
        val valid = evening.copy(accepted = true, validBeatCount = 148)
        val later = show(2, morning, valid)
        assertTrue("21:15" in requireNotNull(later.title))
        assertTrue("148/150" in requireNotNull(later.details))
        assertFalse("bez zmiany" in later.details.orEmpty())
        assertNull(show(77, morning, valid).title)
    }

    @Test fun tiedTimesAndLocalTimezoneAreDeterministic() {
        val tie = evening.copy(startedAtMs = morning.startedAtMs)
        val first = HrvAttempts.describe(listOf(morning, tie), 1, ZoneOffset.ofHours(2))
        assertTrue("08:35" in requireNotNull(first.title))
        assertTrue("bez zmiany" in requireNotNull(first.details))
        assertEquals(first, HrvAttempts.describe(listOf(tie, morning), 1, ZoneOffset.ofHours(2)))
    }
}
