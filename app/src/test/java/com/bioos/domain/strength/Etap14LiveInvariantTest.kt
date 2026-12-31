package com.bioos.domain.strength

import com.bioos.domain.profile.Experience
import org.junit.Assert.*
import org.junit.Test

class Etap14LiveInvariantTest {
    @Test fun microplatesRoundTripWithoutChangingTheLoggedLoad() {
        for (kg in listOf(1.25f, 18.75f, 35.625f, 499.975f)) {
            val value = SetEntry.validate("Wiosłowanie", StrengthFormat.kg(kg), "7", "3")
            assertEquals(kg, (value as SetEntryResult.Ok).weightKg, 0f)
        }
    }

    @Test fun invalidInputAndTinyLoadsDoNotYieldANumericInstruction() {
        for (kg in listOf(1.25f, 1.4f, 0f, .1f, 501f, Float.NaN)) {
            for ((drop, rir) in listOf(null to 0, 7 to 3, 10 to 0)) {
                val next = LiveCoach.suggestedWeight(kg, drop, rir)
                val message = LiveCoach.advice(0, drop, kg, rir, 100)
                if (next == null) {
                    assertFalse(message, Regex("""\d kg""").containsMatchIn(message))
                } else {
                    assertTrue(next > 0 && next < kg)
                }
            }
        }
    }

    @Test fun textMatchesTheExactCorrectionForBothSignals() {
        for ((kg, drop, rir) in listOf(Triple(52.5f, null, 0), Triple(75f, 11, 2), Triple(42.5f, 8, 0))) {
            val next = requireNotNull(LiveCoach.suggestedWeight(kg, drop, rir))
            val msg = LiveCoach.advice(0, drop, kg, rir, 105).replace(',', '.')
            assertTrue(msg, msg.contains(StrengthFormat.kg(next) + " kg"))
        }
        assertNull(LiveCoach.suggestedWeight(60f, 12, 3))
    }

    @Test fun noFalseIncreaseFromZeroNegativeOrNonFiniteStep() {
        val history = listOf(SessionSets(3, 100, List(3) { LoggedSet(22f, 14, 3) }))
        for (step in listOf(0f, -1.5f, Float.NaN, Float.POSITIVE_INFINITY, .000000001f)) {
            val next = DoubleProgression.next(ProgressionSpec(RepRange(8, 12), step, 10f), history)
            assertNotEquals(ProgressionKind.ADD_LOAD, next.kind)
            assertEquals(22f, next.weightKg, 0f)
        }
    }

    @Test fun editorLimitIsNotAnInventedIntermediateStep() {
        for (kg in listOf(497f, 498f, 498.75f, 499.875f, 500f)) {
            val history = listOf(SessionSets(3, 100, List(3) { LoggedSet(kg, 16, 5) }))
            for (step in listOf(1.25f, 2.5f, 5f)) {
                val next = DoubleProgression.next(ProgressionSpec(RepRange(8, 12), step, 10f), history,
                    experience = Experience.BEGINNER)
                assertTrue(next.weightKg <= 500f)
                when (next.kind) {
                    ProgressionKind.ADD_LOAD -> assertTrue(next.weightKg - kg in listOf(step, step * 2))
                    else -> assertEquals(kg, next.weightKg, 0f)
                }
            }
        }
    }
}
