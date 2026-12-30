package com.bioos.domain.strength

import org.junit.Assert.*
import org.junit.Test

/** Testy niezależne od fizjologicznej zasadności limitu. Sprawdzają obecną umowę >20%. */
class Etap141BoundariesTest {
    private val range = RepRange(6, 12)
    private fun next(reps: Int = 12, rir: Int = 2, state: ReturnState = ReturnState.NORMAL,
                     deload: Boolean = false): ProgressionDecision {
        val work = List(3) { LoggedSet(60f, reps, rir, SetRole.WORK) }
        return DoubleProgression.next(ProgressionSpec(range, 2.5f, 20f, readiness = state),
            listOf(SessionSets(3L, 300L, work)), deload = deload)
    }

    @Test fun exactDecimalAtBoundaryIsNotAboveLimit() {
        val station = LoadOptions.ladder("A", LoadUnit.TOTAL, 2f, .4f, 2.4f)
        assertEquals(2.4f, station.increase(2f, 2.5f, false) ?: -1f, 0f)
    }

    @Test fun everyIntegerBaseInRangeHasTheSamePercentageRule() {
        val rejected = (1..416).filter { n ->
            val w = n.toFloat()
            val target = (n * 6) / 5f
            val station = LoadOptions("A", LoadUnit.TOTAL, listOf(w, target), n / 5f)
            station.increase(w, 2.5f, false) != target
        }
        assertTrue("Odrzucone podstawy: $rejected", rejected.isEmpty())
    }

    @Test fun limitIsNotRelaxedByAWideTolerance() {
        fun candidate(w: Float) = LoadOptions("A", LoadUnit.TOTAL, listOf(2f, w), .5f)
            .increase(2f, 2.5f, false)
        assertEquals(2.39f, candidate(2.39f) ?: -1f, 0f)
        assertNull(candidate(2.401f))
        assertNull(candidate(2.41f))
    }

    @Test fun secondRealStepHonorsTheSameBoundary() {
        val station = LoadOptions.ladder("A", LoadUnit.PER_HAND, 2f, .2f, 2.4f)
        assertEquals(2.2f, station.increase(2f, 2.5f, false) ?: -1f, 0f)
        assertEquals(2.4f, station.increase(2f, 2.5f, true) ?: -1f, 0f)
    }

    @Test fun stoppedTrainingHasNoActiveWeightTarget() {
        val d = next(state = ReturnState.STOP)
        assertTrue(d.reason.contains("STOP", ignoreCase = true))
        assertNull(d.displayedLoad(false, null))
        assertNull(d.displayedLoad(true, null))
    }

    @Test fun ordinaryTopSetStillProducesTheUsualTarget() {
        val d = next()
        assertEquals(ProgressionKind.ADD_LOAD, d.kind)
        assertEquals(62.5f, d.displayedLoad(false, null) ?: -1f, 0f)
        assertEquals(56.5f, d.displayedLoad(true, null) ?: -1f, 0f)
    }

    private fun checkWeak(d: ProgressionDecision, kind: ProgressionKind) {
        assertEquals(kind, d.kind)
        assertEquals(60f, d.displayedLoad(false, null) ?: -1f, 0f)
        assertEquals(54f, d.displayedLoad(true, null) ?: -1f, 0f)
        assertTrue(d.displayedReason(true).isNotBlank())
        assertFalse(d.displayedReason(true).contains("ciężar bez zmian", ignoreCase = true))
        assertEquals(d.reason, d.displayedReason(false))
    }

    @Test fun weakDayDoesNotKeepHardSessionInstruction() {
        checkWeak(next(rir = 1), ProgressionKind.HOLD_HARD)
    }

    @Test fun weakDayDoesNotKeepFailedSessionInstruction() {
        checkWeak(next(reps = 5), ProgressionKind.HOLD_FAILED)
    }

    @Test fun weakDayDoesNotKeepDeloadInstructionToUseUnchangedWeight() {
        checkWeak(next(deload = true), ProgressionKind.DELOAD)
    }

    @Test fun warmupOnAnotherMachineDoesNotEraseCompletedTrend() {
        fun row(id: Long, station: String, reps: Int, role: SetRole) =
            SetRecord("bench_bb", id, 1000L * id, if (station == "A") 60f else 10f,
                reps, 2, role, "$station/TOTAL")
        val a = listOf(row(1L, "A", 10, SetRole.WORK), row(2L, "A", 11, SetRole.WORK))
        val before = StrengthTrend.analyzeExercises(a).single()
        assertEquals(2, before.sessionsCount)
        val mixed = a + row(3L, "B", 3, SetRole.WARMUP)
        assertEquals(before, StrengthTrend.analyzeExercises(mixed).singleOrNull())
    }
}
