package com.bioos.domain.cardio

import com.bioos.domain.profile.Sex
import com.bioos.domain.profile.validProfile
import org.junit.Assert.*
import org.junit.Test

class HrMaxFormulaTest {
    @Test fun age38MatchesFourCardsAndKeepsManualReading() {
        val profile = validProfile().copy(ageYears = 38, hrMaxBpm = 189)
        assertEquals(listOf(181, 180, 182, 187), HrMaxFormula.entries.map { profile.effectiveMaxHr(it) })
        assertEquals(189, profile.effectiveMaxHr(null))
        assertEquals(154, profile.copy(hrMaxBpm = null, ageYears = 59, sex = Sex.FEMALE).effectiveMaxHr(null))
    }

    @Test fun referenceBandsCoverEachBeatOnce() {
        assertEquals(listOf(120..132, 133..146, 147..159, 160..173, 174..187), referenceZones(187, 52, true))
        assertEquals(94..111, referenceZones(187, null, false).first())
        assertTrue(referenceZones(187, 187, true).isEmpty())
    }
}
