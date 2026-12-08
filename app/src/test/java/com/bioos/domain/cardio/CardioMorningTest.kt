package com.bioos.domain.cardio

import com.bioos.domain.readiness.MorningRecord
import com.bioos.domain.readiness.ReadinessMath
import org.junit.Assert.assertEquals
import org.junit.Test

class CardioMorningTest {
    private fun reading(day: Int, bpm: Int, session: Long? = 1L) =
        MorningRecord("2026-12-%02d".format(java.util.Locale.ROOT, day), 0L, restingBpm = bpm, hrvSessionId = session)

    @Test fun medianIncludesTodayAndOnlyValidSavedMeasurementsFromSevenDays() {
        val records = listOf(reading(1, 80), reading(2, 60), reading(4, 49), reading(5, 65, null), reading(6, 190), reading(9, 70))
        assertEquals(2 to null, ReadinessMath.cardioResting(records, "2026-12-08", 187))
        assertEquals(3 to 52, ReadinessMath.cardioResting(records + reading(8, 52), "2026-12-08", 187))
    }
}
