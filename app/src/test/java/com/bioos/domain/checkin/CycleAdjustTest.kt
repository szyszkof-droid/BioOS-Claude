package com.bioos.domain.checkin

import com.bioos.domain.cycle.UncertainWeightPolicy
import com.bioos.domain.nutrition.AdaptiveCalories
import com.bioos.domain.nutrition.CalorieMode
import com.bioos.domain.nutrition.DailyTargets
import com.bioos.domain.nutrition.DayIntake
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.WeightEntry
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.validProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CycleAdjustTest {
    private val kcalDown = Change.KcalOffset(2, -300, -150, "Obniżam naddatek o 150 kcal.")
    private val steps = Change.StepsAdvice(8, 2000, "Dodaj 2000 kroków.")
    private val volume = Change.Volume(5, com.bioos.domain.strength.MuscleGroup.BICEPS, 2, true, "+2 serie bicepsa")
    private fun report(vararg ch: Change, kind: VerdictKind = VerdictKind.CHANGES) =
        CorrectionReport(Goal.CUT, kind, "Werdykt bazowy.", ch.toList(), emptyList(), emptyList(), emptyList(), listOf("trend"), emptyList())
    private val signals = Signals(weightRate = -0.2)
    private fun ctx(offset: Int = -400) = CorrectionContext(Goal.CUT, offset)

    // ---------- Przerwa: najwyższy priorytet ----------
    @Test fun `Przerwa przy deficycie wstrzymuje obnizanie kalorii i kroki, zostawia reszte`() {
        val r = CycleAdjust.apply(report(kcalDown, steps, volume), signals, ctx(-400), CycleCorrectionInput(gapHold = true))
        assertEquals(VerdictKind.SAFETY_HOLD, r.verdictKind)
        assertEquals(listOf(volume), r.changes)
        assertEquals(2, r.deferred.size); assertTrue(r.deferred.all { "bezpieczeństwa" in it.reason })
        assertTrue(r.advice.first().contains("lekarzem")); assertTrue(r.verdict.contains("wstrzymane"))
    }

    @Test fun `Przerwa ma pierwszenstwo przed niepewna waga`() {
        val r = CycleAdjust.apply(report(kcalDown), signals, ctx(-400), CycleCorrectionInput(gapHold = true, weightPhasesDiffer = true))
        assertEquals(VerdictKind.SAFETY_HOLD, r.verdictKind)
    }

    @Test fun `Przerwa bez deficytu nie blokuje (nie ma czego dalej obnizac)`() {
        val r = CycleAdjust.apply(report(kcalDown), signals, ctx(+200), CycleCorrectionInput(gapHold = true))
        assertEquals(VerdictKind.CHANGES, r.verdictKind); assertEquals(1, r.changes.size)
    }

    @Test fun `podwyzszenie kalorii nie jest wstrzymywane przy Przerwie`() {
        val up = Change.KcalOffset(7, -250, +150, "Podnoszę kalorie o 150.")
        val r = CycleAdjust.apply(report(up), signals, ctx(-400), CycleCorrectionInput(gapHold = true))
        assertEquals(listOf<Change>(up), r.changes)
    }

    // ---------- niepewna waga ----------
    @Test fun `waga z roznych faz - zmiana kalorii czeka tydzien, reszta zmian zostaje`() {
        val r = CycleAdjust.apply(report(kcalDown, volume), signals, ctx(), CycleCorrectionInput(weightPhasesDiffer = true))
        assertEquals(listOf<Change>(volume), r.changes)
        assertTrue(r.deferred.single().reason.contains("niepewny")); assertTrue(r.trends.any { "niepewny" in it })
        assertTrue(r.verdict.contains("wstrzymana"))
    }

    @Test fun `niepewna waga - podwyzszenie kalorii NIE czeka, obnizenie czeka (oba kierunki, rowniez kroki)`() {
        val up = Change.KcalOffset(7, -250, +150, "Podnoszę kalorie o 150.")
        val inp = CycleCorrectionInput(weightPhasesDiffer = true)
        val raise = CycleAdjust.apply(report(up), signals, ctx(), inp)
        assertEquals(listOf<Change>(up), raise.changes); assertTrue(raise.deferred.isEmpty()); assertEquals(VerdictKind.CHANGES, raise.verdictKind)
        val lower = CycleAdjust.apply(report(kcalDown), signals, ctx(), inp)
        assertTrue(lower.changes.isEmpty()); assertEquals(1, lower.deferred.size)
        val mixed = CycleAdjust.apply(report(up, steps), signals, ctx(), inp)
        assertEquals(listOf<Change>(up), mixed.changes); assertEquals(listOf(steps.text), mixed.deferred.map { it.text })
        for (policy in listOf(UncertainWeightPolicy.WAIT_WEEK, UncertainWeightPolicy.TREND_4_WEEKS)) {
            val r = CycleAdjust.apply(report(up), signals, ctx(), inp.copy(policy = policy, weight4wRate = null))
            assertEquals("$policy", listOf<Change>(up), r.changes)
        }
    }

    @Test fun `jedyna zmiana kalorii wstrzymana - werdykt Bez zmian`() {
        val r = CycleAdjust.apply(report(kcalDown), signals, ctx(), CycleCorrectionInput(weightPhasesDiffer = true))
        assertEquals(VerdictKind.NO_CHANGE, r.verdictKind); assertTrue(r.changes.isEmpty())
    }

    @Test fun `trend 4 tygodni potwierdza sygnal gdy rozni sie o najwyzej 0,15 kg na tydzien`() {
        val inp = { w4: Double? -> CycleCorrectionInput(weightPhasesDiffer = true, policy = UncertainWeightPolicy.TREND_4_WEEKS, weight4wRate = w4) }
        assertEquals(1, CycleAdjust.apply(report(kcalDown), signals, ctx(), inp(-0.2)).changes.size)
        assertEquals(1, CycleAdjust.apply(report(kcalDown), signals, ctx(), inp(-0.35)).changes.size)   // granica 0,15
        assertTrue(CycleAdjust.apply(report(kcalDown), signals, ctx(), inp(-0.36)).changes.isEmpty())
        assertTrue(CycleAdjust.apply(report(kcalDown), signals, ctx(), inp(null)).changes.isEmpty())
    }

    @Test fun `parametr mozna wylaczyc - bez zmian wzgledem bazowego raportu`() {
        val base = report(kcalDown)
        assertEquals(base, CycleAdjust.apply(base, signals, ctx(), CycleCorrectionInput(weightPhasesDiffer = true, policy = UncertainWeightPolicy.OFF)))
    }

    @Test fun `faza zgodna i brak Przerwy - raport bez zmian`() {
        val base = report(kcalDown)
        assertEquals(base, CycleAdjust.apply(base, signals, ctx(), CycleCorrectionInput()))
    }

    @Test fun `WeeklyCorrection - bez danych cyklu dziala jak dotad, a z cyklem wola korekte`() {
        val c = ctx()
        assertEquals(WeeklyCorrection.decide(signals, c), WeeklyCorrection.decide(signals, c.copy(cycle = null)))
        assertEquals(WeeklyCorrection.decide(signals, c), WeeklyCorrection.decide(signals, c.copy(cycle = CycleCorrectionInput())))
    }

    // ---------- teksty raportu bez danych cyklu ----------
    @Test fun `teksty zapisywane w raporcie nie ujawniaja cyklu (daty, statusy, prognozy)`() {
        val forbidden = Regex("cykl|miesi[aą]czk|faz[ayę]|prognoz|\\d{4}-\\d{2}-\\d{2}", RegexOption.IGNORE_CASE)
        val texts = listOf(CycleAdjust.SAFETY_VERDICT, CycleAdjust.SAFETY_ADVICE, CycleAdjust.UNCERTAIN_REASON, CycleAdjust.UNCERTAIN_TREND)
        texts.forEach { assertFalse(it, forbidden.containsMatchIn(it)) }
        val r = CycleAdjust.apply(report(kcalDown), signals, ctx(), CycleCorrectionInput(weightPhasesDiffer = true))
        (listOf(r.verdict) + r.advice + r.trends + r.deferred.flatMap { listOf(it.text, it.reason) }).forEach { assertFalse(it, forbidden.containsMatchIn(it)) }
    }

    // ---------- AdaptiveCalories ----------
    private fun day(off: Int) = DayKeys.plusDays("2026-11-17", off.toLong())
    private fun decide(hold: Boolean, offsetOverride: Int?): com.bioos.domain.nutrition.CalorieDecision {
        val p = validProfile().copy(goal = Goal.CUT, weightKg = 80f, targetWeightKg = 75f, paceKgPerWeek = 0.5f)
        val weights = (0 until 21).map { WeightEntry(day(-it), 80f) }
        val intake = (1..14).map { DayIntake(day(-it), 2400) }
        val state = com.bioos.domain.nutrition.CalorieTargetState(2500, day(-30), Goal.CUT, 2600)
        return AdaptiveCalories.evaluate(AdaptiveCalories.Input(p, "2026-11-17", weights, intake, state, offsetOverride, holdLowering = hold))
    }

    @Test fun `AdaptiveCalories - reguła bezpieczenstwa wstrzymuje dalsze obnizanie celu przy deficycie`() {
        val free = decide(hold = false, offsetOverride = null)
        assertEquals(CalorieMode.ADAPTIVE, free.mode)
        assertTrue("bez reguły cel spada", free.targetKcal!! < 2500)
        val held = decide(hold = true, offsetOverride = null)
        assertEquals(2500, held.targetKcal)
        assertTrue(held.explanation.any { "wstrzymane" in it && "lekarzem" in it })
        assertFalse(held.explanation.any { Regex("cykl|miesi[aą]czk", RegexOption.IGNORE_CASE).containsMatchIn(it) })
    }

    @Test fun `AdaptiveCalories - bez deficytu reguła nie dziala`() {
        val d = decide(hold = true, offsetOverride = +200)
        assertFalse(d.explanation.any { "wstrzymane" in it })
    }
}
