package com.bioos.domain.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ocena „cel spełniony” dla dnia: granice tolerancji ±15%, białko bez limitu górnego, brak danych ≠ 0, dzień niepełny (< 1000 kcal), kroki. */
class GoalEvaluatorTest {
    private val targets = DayTargets(kcal = 2000, proteinG = 150, fatG = 70, carbsG = 250)
    private fun food(kcal: Int, p: Int = 150, f: Int = 70, c: Int = 250, entries: Int = 3, est: Boolean = false) = DayNutrition(kcal, p, f, c, entries, est)
    private fun kcal(o: List<GoalOutcome>) = o.first { it.type == GoalType.KCAL }
    private fun of(o: List<GoalOutcome>, t: GoalType) = o.first { it.type == t }

    @Test fun `dokladnie w celu - spelniony, procent 100`() {
        val o = kcal(GoalEvaluator.evaluateNutrition(targets, food(2000)))
        assertEquals(GoalStatus.MET, o.status); assertEquals(100, o.percent); assertEquals(2000.0, o.target!!, 0.0)
    }

    @Test fun `granica tolerancji 15 procent kcal - 1700 i 2300 w celu, 1699 i 2301 wpadka z kierunkiem`() {
        assertEquals(GoalStatus.MET, kcal(GoalEvaluator.evaluateNutrition(targets, food(1700))).status)
        assertEquals(GoalStatus.MET, kcal(GoalEvaluator.evaluateNutrition(targets, food(2300))).status)
        val low = kcal(GoalEvaluator.evaluateNutrition(targets, food(1699)))
        assertEquals(GoalStatus.MISSED, low.status); assertTrue(low.note, low.note.startsWith("poniżej celu"))
        val high = kcal(GoalEvaluator.evaluateNutrition(targets, food(2301)))
        assertEquals(GoalStatus.MISSED, high.status); assertTrue(high.note, high.note.startsWith("ponad celem"))
    }

    @Test fun `bialko - od minus 15 procent w gore, powyzej plus 15 w celu z uwaga`() {
        assertEquals(GoalStatus.MET, of(GoalEvaluator.evaluateNutrition(targets, food(2000, p = 128)), GoalType.PROTEIN).status)       // 85,3%
        assertEquals(GoalStatus.MISSED, of(GoalEvaluator.evaluateNutrition(targets, food(2000, p = 127)), GoalType.PROTEIN).status)     // 84,7%
        val big = of(GoalEvaluator.evaluateNutrition(targets, food(2000, p = 200)), GoalType.PROTEIN)
        assertEquals(GoalStatus.MET_WITH_NOTE, big.status); assertTrue(big.note.contains("bez limitu górnego"))
    }

    @Test fun `tluszcz i weglowodany sa symetryczne`() {
        assertEquals(GoalStatus.MISSED, of(GoalEvaluator.evaluateNutrition(targets, food(2000, f = 90)), GoalType.FAT).status)
        assertEquals(GoalStatus.MISSED, of(GoalEvaluator.evaluateNutrition(targets, food(2000, c = 200)), GoalType.CARBS).status)
        assertEquals(GoalStatus.MET, of(GoalEvaluator.evaluateNutrition(targets, food(2000, f = 80, c = 270)), GoalType.FAT).status)
    }

    @Test fun `niepotwierdzone szacunki AI w tolerancji daja w celu z uwaga`() {
        val o = GoalEvaluator.evaluateNutrition(targets, food(2000, est = true))
        assertTrue(o.all { it.status == GoalStatus.MET_WITH_NOTE }); assertTrue(o.all { it.note.contains("szacunki AI") })
        assertEquals("poza tolerancja szacunek nie lagodzi wpadki", GoalStatus.MISSED, kcal(GoalEvaluator.evaluateNutrition(targets, food(1000, est = true))).status)
    }

    @Test fun `dzien bez wpisow, niepelny i bez celu to brak danych, nie zero`() {
        val none = GoalEvaluator.evaluateNutrition(targets, null)
        assertTrue(none.all { it.status == GoalStatus.NO_DATA && it.actual == null && it.percent == null }); assertTrue(none.first().note.contains("brak wpisów"))
        assertTrue(GoalEvaluator.evaluateNutrition(targets, food(2000, entries = 0)).all { it.status == GoalStatus.NO_DATA })
        val partial = GoalEvaluator.evaluateNutrition(targets, food(999))
        assertTrue(partial.all { it.status == GoalStatus.NO_DATA }); assertTrue(partial.first().note.contains("dzień niepełny"))
        assertEquals("dokladnie 1000 kcal to dzien kompletny", GoalStatus.MISSED, kcal(GoalEvaluator.evaluateNutrition(targets, food(1000))).status)
        val noTarget = GoalEvaluator.evaluateNutrition(null, food(2000))
        assertTrue(noTarget.all { it.status == GoalStatus.NO_DATA && it.target == null }); assertTrue(noTarget.first().note.contains("brak zapisanego celu"))
    }

    @Test fun `kroki - brak wiersza, brak celu, wpadka, w celu i szacunek`() {
        assertEquals(GoalStatus.NO_DATA, GoalEvaluator.evaluateSteps(null).status)
        val noGoal = GoalEvaluator.evaluateSteps(DaySteps(5000, null, false))
        assertEquals(GoalStatus.NO_DATA, noGoal.status); assertEquals(5000.0, noGoal.actual!!, 0.0); assertNull(noGoal.target); assertTrue(noGoal.note.contains("brak celu"))
        assertEquals(GoalStatus.MET, GoalEvaluator.evaluateSteps(DaySteps(8500, 10000, false)).status)       // 85%
        assertEquals(GoalStatus.MISSED, GoalEvaluator.evaluateSteps(DaySteps(8499, 10000, false)).status)
        assertEquals(GoalStatus.MET_WITH_NOTE, GoalEvaluator.evaluateSteps(DaySteps(10000, 10000, true)).status)
        assertEquals(GoalStatus.MISSED, GoalEvaluator.evaluateSteps(DaySteps(3000, 10000, true)).status)
    }

    @Test fun `ocena dnia zawiera cztery cele zywieniowe i kroki`() {
        val o = GoalEvaluator.evaluateDay(targets, food(2000), DaySteps(9000, 10000, false))
        assertEquals(listOf(GoalType.KCAL, GoalType.PROTEIN, GoalType.FAT, GoalType.CARBS, GoalType.STEPS), o.map { it.type })
        assertEquals(0, GoalEvaluator.deviationPercent(o.first())!!)
    }
}
