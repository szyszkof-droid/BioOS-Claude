package com.bioos.audit

import com.bioos.domain.checkin.*
import com.bioos.domain.profile.Goal
import org.junit.Assert.*
import org.junit.Test

class ProteinWindowTest {
    private val days = (10..16).map { "2026-03-$it" }
    private val base = days.take(4).associateWith { 120 }
    private fun coverage(m: Map<String, Int>) = AdherenceMath.proteinWindow(m, days, 110, 0.9)

    @Test fun missingIsNotAnExplicitZeroOrAMiss() {
        val missing = coverage(base)
        val below = coverage(base + days.takeLast(3).associateWith { 80 })
        val zero = coverage(base + days.takeLast(3).associateWith { 0 })
        assertEquals(4, missing.known)
        assertEquals(3, missing.unknown)
        assertEquals(7, below.known)
        assertEquals(3, zero.zeros)
        assertEquals(0, missing.zeros)
        assertEquals(3, setOf(missing.summary, below.summary, zero.summary).size)
        for (window in listOf(missing, below, zero)) assertEquals(Adherence(4, 7), window.weekly)
    }

    @Test fun oldAndFutureValuesAreNotEvidence() {
        val out = coverage(base + ("2026-03-17" to 125) + ("2026-03-09" to 100))
        assertEquals(4, out.weekly.done)
        assertEquals(3, out.samples.count { it == null })
    }

    @Test fun windowRoundTripKeepsUnknownExplicitZeroAndOldReports() {
        val data = listOf(112, 82, null, 0, 100, null, 100)
        val report = CorrectionReport(Goal.MAINTAIN, VerdictKind.NO_CHANGE, "QA", emptyList(), emptyList(),
            emptyList(), emptyList(), emptyList(), emptyList())
        assertNull(ReportCodec.decodeReport(ReportCodec.encodeReport(report)).proteinWindow)
        val original = report.copy(proteinWindow = data, proteinWindowEnd = "2026-03-16")
        assertEquals(original, ReportCodec.decodeReport(ReportCodec.encodeReport(original)))
        assertEquals(data, ReportCodec.decodeReport(ReportCodec.encodeReport(report.copy(proteinWindow = data))).proteinWindow)
    }
}
