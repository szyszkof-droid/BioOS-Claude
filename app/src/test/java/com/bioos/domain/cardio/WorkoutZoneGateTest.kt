package com.bioos.domain.cardio

import org.junit.Assert.*
import org.junit.Test

class WorkoutZoneGateTest {
    @Test fun delayNeedsFreshSamplesForTheWholeSelectedInterval() {
        for (seconds in listOf(5, 10, 15)) {
            val gate = WorkoutZoneGate(seconds * 1000L, false)
            for (i in 0 until seconds) assertFalse(gate.sample(1000L + i * 1000, true))
            assertTrue(gate.sample(1000L + seconds * 1000, true))
            assertFalse(gate.sample(2000L + seconds * 1000, false))
        }
    }

    @Test fun cardioRequiresEntryAndRearmerAfterContactLoss() {
        val gate = WorkoutZoneGate(5000, true)
        assertFalse(gate.sample(1000, true))
        assertFalse(gate.sample(6000, true))
        assertFalse(gate.sample(7000, false))
        assertFalse(gate.sample(8000, true))
        assertFalse(gate.sample(8000, true))
        assertTrue(gate.sample(13000, true))
        assertFalse(gate.sample(19000, true))
        assertFalse(gate.sample(24000, true))
        assertFalse(gate.sample(25000, false))
        assertFalse(gate.sample(26000, true))
        assertTrue(gate.sample(31000, true))
    }
}
