package com.bioos.domain.strength

import com.bioos.domain.profile.Experience
import org.junit.Assert.*
import org.junit.Test

/** Testy niezależne od Androida. Na bazie 7b730ea dwie próby małych ciężarów
 * powinny ujawnić wzrost zamiast redukcji. Potwierdź to w obu wariantach.
 * N17, N19 i N20 wymagają osobnych testów nowych danych i całego przepływu UI.
 */
class Etap14TrainingBaselineTest {
    private val range = RepRange(8, 12)
    private val spec = ProgressionSpec(range, 2.5f, 20f)

    private fun session(day: Long, vararg sets: LoggedSet) =
        SessionSets(day, 1_798_000_000_000L + day * 86_400_000L, sets.toList())

    private fun reductionOrNone(weight: Float, hrr: Int?, rir: Int?) {
        val proposed = LiveCoach.suggestedWeight(weight, hrr, rir)
        assertTrue("Ciężar $weight kg, HRR $hrr, RIR $rir, propozycja $proposed kg",
            proposed == null || (proposed.isFinite() && proposed >= 0f && proposed < weight))
    }

    @Test fun zeroReserveCannotIncreaseSmallDumbbellWeight() {
        assertTrue(SetEntry.validate("Unoszenie ramion", "1,25", "10", "0") is SetEntryResult.Ok)
        reductionOrNone(1.25f, null, 0)
    }

    @Test fun liveRoundingCannotIncreaseTheWeight() {
        reductionOrNone(1.4f, 8, 3)
    }

    @Test fun liveCorrectionStillWorksWhenAFullStepFits() {
        assertEquals(22.5f, checkNotNull(LiveCoach.suggestedWeight(25f, null, 0)), 0.0001f)
        assertEquals(46f, checkNotNull(LiveCoach.suggestedWeight(50f, 8, 3)), 0.0001f)
    }

    @Test fun noAddedLoadOrNoSignalDoesNotInventACorrection() {
        assertNull(LiveCoach.suggestedWeight(0f, 8, 0))
        assertNull(LiveCoach.suggestedWeight(22.5f, null, null))
        assertNull(LiveCoach.suggestedWeight(22.5f, 22, 3))
    }

    @Test fun reachingUpperBoundRequiresAllWorkingSets() {
        val h = listOf(session(2, LoggedSet(42.5f, 12, 3), LoggedSet(42.5f, 11, 2)))
        val p = DoubleProgression.next(spec, h)
        assertEquals(ProgressionKind.ADD_REPS, p.kind)
        assertEquals(42.5f, p.weightKg, 0.0001f)
        assertEquals(12, p.targetReps)
    }

    @Test fun lastHardSetBlocksLoadIncreaseDespiteEasyFirstSet() {
        val h = listOf(session(2, LoggedSet(42.5f, 12, 5), LoggedSet(42.5f, 12, 1)))
        val p = DoubleProgression.next(spec, h)
        assertEquals(ProgressionKind.HOLD_HARD, p.kind)
        assertEquals(42.5f, p.weightKg, 0.0001f)
    }

    @Test fun availableFractionalStepIsUsedForAnIntermediateLifter() {
        val h = listOf(session(2, LoggedSet(17.5f, 12, 5), LoggedSet(17.5f, 12, 4)))
        val p = DoubleProgression.next(spec.copy(loadStepKg = 1.25f), h, experience = Experience.INTERMEDIATE)
        assertEquals(ProgressionKind.ADD_LOAD, p.kind)
        assertEquals(18.75f, p.weightKg, 0.0001f)
        assertEquals(range.min, p.targetReps)
    }

    @Test fun deliberateDeloadCannotTurnIntoADoubleStep() {
        val h = listOf(session(1, LoggedSet(32.5f, 16, 5), LoggedSet(32.5f, 15, 5)))
        val p = DoubleProgression.next(spec, h, deload = true, experience = Experience.BEGINNER)
        assertEquals(ProgressionKind.DELOAD, p.kind)
        assertEquals(32.5f, p.weightKg, 0.0001f)
    }

    @Test fun lightDayPreservesEarlierBaseWithoutGrantingAnIncrease() {
        val base = session(1, LoggedSet(50f, 12, 2))
        val light = session(5, LoggedSet(45f, 9, 4))
        val p = DoubleProgression.next(spec, listOf(light, base))
        assertEquals(ProgressionKind.HOLD, p.kind)
        assertEquals(50f, p.weightKg, 0.0001f)
    }

    @Test fun warmupAtSameLoadDoesNotHideACompletedWorkSet() {
        val work = LoggedSet(40f, 12, 2)
        val current = session(3, LoggedSet(40f, 3, 5), work)
        assertEquals(listOf(work), DoubleProgression.workingSets(current, range))
        assertEquals(ProgressionKind.ADD_LOAD, DoubleProgression.next(spec, listOf(current)).kind)
    }

    @Test fun successfulLoadIncreaseBreaksStagnationEvenIfTonnageDrops() {
        val current = session(4, LoggedSet(45f, 8, 2), LoggedSet(45f, 8, 2))
        val prior = session(1, LoggedSet(42.5f, 12, 2), LoggedSet(42.5f, 12, 2))
        assertTrue(DoubleProgression.isProgress(current, prior, range))
        assertEquals(0, DoubleProgression.stalledSessions(listOf(current, prior), range))
    }

    @Test fun barbellAndDumbbellWithSharedSessionHaveSeparateTrends() {
        val rows = listOf(
            SetRecord("bench_bb", 1L, 1000L, 70f, 12, 2),
            SetRecord("bench_bb", 2L, 2000L, 72.5f, 8, 2),
            SetRecord("bench_db", 2L, 2100L, 20f, 10, 2)
        )
        val trends = StrengthTrend.analyzeExercises(rows.reversed()).associateBy { it.exerciseKey }
        assertEquals(2, trends.size)
        assertEquals(ExerciseTrendKind.PROGRESSING, trends.getValue("bench_bb").kind)
        assertEquals(ExerciseTrendKind.INSUFFICIENT_DATA, trends.getValue("bench_db").kind)
    }
}
