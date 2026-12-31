package com.bioos.domain.strength

import org.junit.Assert.*
import org.junit.Test

class StationContextRegressionTest {
    @Test fun nextRepresentableFloatAboveTwentyPercentIsNotAllowed() {
        val above = Math.nextUp(2.4f)
        val options = LoadOptions("Test", LoadUnit.TOTAL, listOf(2f, above), 0.6f)
        assertNull(options.increase(2f, 1f, false))
        val twice = LoadOptions.ladder("Test", LoadUnit.TOTAL, 2f, .21f, 2.42f)
        assertEquals(2.21f, twice.increase(2f, 1f, true))
    }

    private val range = RepRange(6, 12)
    private val history = listOf(SessionSets(1, 1000, listOf(LoggedSet(45f, 12, 1, SetRole.WORK))))

    @Test fun safetyIsNotReplacedByALightDay() {
        val spec = ProgressionSpec(range, 2f, 10f, readiness = ReturnState.STOP)
        val decision = DoubleProgression.next(spec, history)
        assertTrue(decision.selectionMessage(true).contains("STOP"))
        assertTrue(decision.selectionMessage(false).contains("STOP"))
        assertNull(decision.displayedLoad(true, null))
        assertEquals(45f, decision.weightKg)
        assertTrue(decision.stoppedHistory().orEmpty().contains("Historia"))
        assertNull(DoubleProgression.next(spec, emptyList()).stoppedHistory())
        assertNull(DoubleProgression.next(spec.copy(readiness = ReturnState.NORMAL), history).stoppedHistory())
        assertEquals(45f, DoubleProgression.next(spec.copy(readiness = ReturnState.CONFIRMED), history)
            .displayedLoad(false, null))
    }

    @Test fun lighterDeloadPreservesReasonAndHistoryButNotTheHeavyInstruction() {
        val spec = ProgressionSpec(range, 2f, 10f)
        val explanation = DoubleProgression.next(spec, history, true)
            .withHistoryAge(history, 35L * 86400000L).displayedReason(true)
        assertTrue(explanation.contains("sprzed przerwy"))
        assertTrue(explanation.contains("deload"))
        assertTrue(explanation.contains("45%"))
        assertFalse(explanation.contains("45 kg"))
    }

    @Test fun sideAndFlaggedSetsCannotChooseTheReferenceMachine() {
        val row = SetRecord("bench_bb", 1, 1, 60f, 10, 2, SetRole.WORK, "A/TOTAL")
        val other = row.copy(timestampMs = 2, loadIdentity = "B/TOTAL")
        val noise = listOf(other.copy(stopped = true), other.copy(techniqueIssue = true)) +
            SetRole.entries.filterNot { it.isBase }.map { other.copy(role = it) }
        for (latest in noise) assertEquals(listOf(row), listOf(row, latest).comparableSets())
    }
}
