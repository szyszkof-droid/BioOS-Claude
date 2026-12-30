package com.bioos.domain.strength

import com.bioos.domain.profile.Experience
import org.junit.Assert.*
import org.junit.Test

class Etap14EquipmentTest {
    private val range = RepRange(6, 12)
    private fun next(gear: LoadOptions, last: Float, begin: Boolean = false): ProgressionDecision =
        DoubleProgression.next(ProgressionSpec(range, 2.5f, 20f, gear),
            listOf(SessionSets(1, 200, List(3) { LoggedSet(last, 15, 5) })),
            experience = if (begin) Experience.BEGINNER else Experience.INTERMEDIATE)

    private fun gear(vararg kg: Float) = LoadOptions("Atlas A", LoadUnit.TOTAL, kg.toList())

    @Test fun noLargerOrMissingInterval() {
        for (limit in listOf(100f, 105f, 107.5f)) {
            val p = next(gear(100f, limit), 100f)
            assertEquals(ProgressionKind.HOLD, p.kind)
            assertEquals(100f, p.weightKg)
        }
    }

    @Test fun beginnerUsesOneOrTwoRealSteps() {
        assertEquals(65f, next(gear(65f, 60f, 62.5f, 60f), 60f, true).weightKg)
        assertEquals(62.5f, next(gear(60f, 62.5f), 60f, true).weightKg)
        assertEquals(62.5f, next(gear(65f, 62.5f, 60f), 60f).weightKg)
    }

    @Test fun smallLoadsCanUseMicroplatesButNeedConsentForLargeJumps() {
        assertEquals(10f, next(gear(10f, 12.5f), 10f).weightKg)
        assertEquals(11f, next(gear(10f, 12.5f, 11f), 10f).weightKg)
        assertEquals(19.25f, next(gear(19f, 19.25f), 19f).weightKg)
    }

    @Test fun incompletePairsDoNotMakeLoadsAvailable() {
        val plates = listOf(1.25f, 2.5f, 2.5f, 10f, 10f)
        assertEquals(listOf(20f, 25f, 40f, 45f), LoadOptions.barbell("X", 20f, plates).levels)
        assertEquals(listOf(20f, 22.5f, 25f, 27.5f, 40f, 42.5f, 45f, 47.5f),
            LoadOptions.barbell("X", 20f, plates + 1.25f).levels)
    }

    @Test fun finiteLadderNeverRoundsUpToInventedLimit() {
        val options = LoadOptions.ladder("B", LoadUnit.PER_HAND, 1.25f, 1.25f, 4.9f)
        assertEquals(listOf(1.25f, 2.5f, 3.75f), options.levels)
        assertNotEquals(options.identity, options.copy(unit = LoadUnit.TOTAL).identity)
        for (step in listOf(-1f, 0f, .000001f, Float.NaN)) {
            assertTrue(runCatching { LoadOptions.ladder("C", LoadUnit.TOTAL, 1f, step, 10f) }.isFailure)
        }
    }

    @Test fun smallestLoadNeverTurnsIntoBodyWeight() {
        val only = gear(1.25f, 2.5f)
        for (rir in listOf(0, 3, null)) for (drop in listOf(8, 11, 12, null)) {
            assertNull(LiveCoach.suggestedWeight(1.25f, drop, rir, only))
        }
        assertEquals(1.25f, LiveCoach.suggestedWeight(2.5f, 10, 0, only))
        assertEquals(46f, LiveCoach.suggestedWeight(50f, 11, 3, gear(46f, 50f)))
        assertNull(LiveCoach.suggestedWeight(50f, 12, 3, gear(46f, 50f)))
        assertNull(LiveCoach.suggestedWeight(50f, 11, 3, gear()))
    }
}
