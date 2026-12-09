package com.bioos.domain.nutrition

import com.bioos.domain.profile.Diet
import com.bioos.domain.profile.Equipment
import com.bioos.domain.profile.Experience
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.Sex
import com.bioos.domain.profile.TrainingPriorities
import com.bioos.domain.profile.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleDietAdvisorTest {

    private fun profile(goal: Goal, weightKg: Float = 80f) = UserProfile(
        ageYears = 30,
        heightCm = 180,
        weightKg = weightKg,
        targetWeightKg = null,
        goal = goal,
        paceKgPerWeek = 0.25f,
        experience = Experience.INTERMEDIATE,
        trainingDays = 4,
        priorities = TrainingPriorities(3, 2, 1),
        equipment = Equipment.GYM,
        injuries = "",
        diet = Diet.MEAT,
        lactoseFree = false,
        maxCookMinutes = 30,
        hrMaxBpm = null,
        allergies = emptyList(),
        wontEat = emptyList(),
        dislikes = emptyList(),
        sex = Sex.MALE,
        safetyAcknowledged = true
    )

    private fun twoWeeksWeights(prevAvg: Float, recentAvg: Float): List<WeightEntry> = listOf(
        WeightEntry("2026-11-30", prevAvg),
        WeightEntry("2026-12-01", prevAvg),
        WeightEntry("2026-12-02", prevAvg),
        WeightEntry("2026-12-03", prevAvg),
        WeightEntry("2026-12-07", recentAvg),
        WeightEntry("2026-12-08", recentAvg),
        WeightEntry("2026-12-09", recentAvg),
        WeightEntry("2026-12-10", recentAvg)
    )

    @Test fun `proteinRangeFor stosuje przedzial 1,6-2,0 g na kg dla masy i 1,8-2,2 dla redukcji`() {
        val mass = SimpleDietAdvisor.proteinRangeFor(80f, Goal.MASS)
        assertEquals(128, mass.minG)
        assertEquals(160, mass.maxG)
        assertEquals(1.6, mass.minPerKg, 0.001)
        assertEquals(2.0, mass.maxPerKg, 0.001)

        val cut = SimpleDietAdvisor.proteinRangeFor(80f, Goal.CUT)
        assertEquals(144, cut.minG)
        assertEquals(176, cut.maxG)
        assertEquals(1.8, cut.minPerKg, 0.001)
        assertEquals(2.2, cut.maxPerKg, 0.001)
    }

    @Test fun `brak wystarczajacych wazen zwraca COLLECT_DATA z uwaga o przejedzeniu`() {
        val advice = SimpleDietAdvisor.evaluate(
            SimpleDietAdvisor.Input(
                profile = profile(Goal.MASS),
                todayKey = "2026-12-10",
                weights = listOf(WeightEntry("2026-12-09", 80f), WeightEntry("2026-12-10", 80.1f)),
                satietyEntries = listOf(
                    SatietyEntry("2026-12-08", 5),
                    SatietyEntry("2026-12-09", 5),
                    SatietyEntry("2026-12-10", 4)
                )
            )
        )
        assertEquals(SimpleDietAction.COLLECT_DATA, advice.action)
        assertNull(advice.weeklyRatePct)
        assertTrue(advice.foodAction.contains("przejedzenie"))
    }

    @Test fun `masa za szybka lub skok talii proponuje zmniejszenie porcji`() {
        val advice = SimpleDietAdvisor.evaluate(
            SimpleDietAdvisor.Input(
                profile = profile(Goal.MASS),
                todayKey = "2026-12-10",
                weights = twoWeeksWeights(80.0f, 80.65f) // +0.81%/wk
            )
        )
        assertEquals(SimpleDietAction.REDUCE_FOOD, advice.action)
        assertNotNull(advice.weeklyRatePct)
        assertTrue(advice.weeklyRatePct!! > 0.50)

        val waistJump = SimpleDietAdvisor.evaluate(
            SimpleDietAdvisor.Input(
                profile = profile(Goal.MASS),
                todayKey = "2026-12-10",
                weights = twoWeeksWeights(80.0f, 80.28f), // +0.35%/wk
                waistDeltaCm = 0.8
            )
        )
        assertEquals(SimpleDietAction.REDUCE_FOOD, waistJump.action)
    }

    @Test fun `masa w dobrym tempie ale przejedzenie kieruje do REDISTRIBUTE_OVERFULL`() {
        val advice = SimpleDietAdvisor.evaluate(
            SimpleDietAdvisor.Input(
                profile = profile(Goal.MASS),
                todayKey = "2026-12-10",
                weights = twoWeeksWeights(80.0f, 80.24f), // +0.30%/wk
                satietyEntries = listOf(
                    SatietyEntry("2026-12-08", 5),
                    SatietyEntry("2026-12-09", 4),
                    SatietyEntry("2026-12-10", 5)
                )
            )
        )
        assertEquals(SimpleDietAction.REDISTRIBUTE_OVERFULL, advice.action)
        assertTrue(advice.foodAction.contains("nie dokładaj kalorii"))
    }

    @Test fun `masa stojaca w miejscu proponuje dolozenie jedzenia a w celu utrzymanie`() {
        val stalled = SimpleDietAdvisor.evaluate(
            SimpleDietAdvisor.Input(
                profile = profile(Goal.MASS),
                todayKey = "2026-12-10",
                weights = twoWeeksWeights(80.0f, 80.04f) // +0.05%/wk
            )
        )
        assertEquals(SimpleDietAction.ADD_FOOD, stalled.action)

        val onTrack = SimpleDietAdvisor.evaluate(
            SimpleDietAdvisor.Input(
                profile = profile(Goal.MASS),
                todayKey = "2026-12-10",
                weights = twoWeeksWeights(80.0f, 80.28f), // +0.35%/wk
                satietyEntries = listOf(
                    SatietyEntry("2026-12-08", 3),
                    SatietyEntry("2026-12-09", 3),
                    SatietyEntry("2026-12-10", 3)
                )
            )
        )
        assertEquals(SimpleDietAction.KEEP_CURRENT, onTrack.action)
    }

    @Test fun `redukcja i utrzymanie zwracaja odpowiednie akcje z uwzglednieniem glodu`() {
        val cutOk = SimpleDietAdvisor.evaluate(
            SimpleDietAdvisor.Input(profile(Goal.CUT), "2026-12-10", twoWeeksWeights(80.0f, 79.44f)) // -0.70%/wk
        )
        assertEquals(SimpleDietAction.KEEP_CURRENT, cutOk.action)

        val cutHungry = SimpleDietAdvisor.evaluate(
            SimpleDietAdvisor.Input(
                profile = profile(Goal.CUT),
                todayKey = "2026-12-10",
                weights = twoWeeksWeights(80.0f, 79.44f),
                satietyEntries = listOf(
                    SatietyEntry("2026-12-08", 1),
                    SatietyEntry("2026-12-09", 2),
                    SatietyEntry("2026-12-10", 1)
                )
            )
        )
        assertEquals(SimpleDietAction.ADD_FOOD, cutHungry.action)

        val cutStalled = SimpleDietAdvisor.evaluate(
            SimpleDietAdvisor.Input(profile(Goal.CUT), "2026-12-10", twoWeeksWeights(80.0f, 79.92f)) // -0.10%/wk
        )
        assertEquals(SimpleDietAction.REDUCE_FOOD, cutStalled.action)

        val maintainOk = SimpleDietAdvisor.evaluate(
            SimpleDietAdvisor.Input(profile(Goal.MAINTAIN), "2026-12-10", twoWeeksWeights(80.0f, 80.05f))
        )
        assertEquals(SimpleDietAction.KEEP_CURRENT, maintainOk.action)
    }

    @Test fun `encodeSatiety i decodeSatiety zachowuja unikalne 14 dni i ignoruja bledy`() {
        val entries = (1..18).map { d ->
            SatietyEntry(String.format("2026-12-%02d", d), ((d - 1) % 5) + 1)
        } + listOf(SatietyEntry("2026-12-18", 4), SatietyEntry("2026-12-19", 9))

        val encoded = SimpleDietAdvisor.encodeSatiety(entries)
        val decoded = SimpleDietAdvisor.decodeSatiety(encoded)
        assertEquals(14, decoded.size)
        assertEquals("2026-12-18", decoded.first().dayKey)
        assertEquals(4, decoded.first().score)
        assertTrue(SimpleDietAdvisor.decodeSatiety("bad;2026-12-01=0;2026-12-02=6;short=3").isEmpty())
    }
}
