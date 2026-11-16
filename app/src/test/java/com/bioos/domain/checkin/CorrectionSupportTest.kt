package com.bioos.domain.checkin

import com.bioos.domain.nutrition.AdaptiveCalories
import com.bioos.domain.nutrition.CalorieTargetState
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.WeightEntry
import com.bioos.domain.profile.Experience
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.validProfile
import com.bioos.domain.strength.Mesocycle
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.PlanGenerator
import com.bioos.domain.strength.PlanInput
import com.bioos.domain.strength.PlanSets
import com.bioos.domain.strength.EquipmentTier
import com.bioos.domain.strength.TrainingBlock
import com.bioos.domain.strength.VolumeAdjustment
import com.bioos.domain.strength.VolumeAdjustments
import com.bioos.domain.strength.WeekInfo
import com.bioos.domain.strength.WeekPhase
import com.bioos.domain.strength.WorkoutBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CorrectionSupportTest {

    private val today = "2026-04-05"
    private fun day(offset: Int) = DayKeys.plusDays(today, offset.toLong())

    /** 3 wpisy wagi w każdym z 3 tygodni (dziś, −7, −14): średnie 82,0 / 81,5 / 81,5. */
    private fun weights(w0: Double, w1: Double, w2: Double?) = buildList {
        listOf(0, 2, 4).forEach { add(WeightEntry(day(-it), w0.toFloat())) }
        listOf(7, 9, 11).forEach { add(WeightEntry(day(-it), w1.toFloat())) }
        if (w2 != null) listOf(14, 16, 18).forEach { add(WeightEntry(day(-it), w2.toFloat())) }
    }

    // ---------- sygnały z surowych danych ----------

    @Test fun `trend wagi - srednia 7 dni vs poprzednie 7, zaokraglona do 0,01`() {
        val s = SignalsBuilder.build(today, weights(82.0, 81.5, 81.5), emptyList())
        assertEquals(0.5, s.weightRate!!, 1e-9)
        assertEquals(0.0, s.prevWeightRate!!, 1e-9)
        assertEquals(0.33, SignalsBuilder.build(today, weights(82.33, 82.0, null), emptyList()).weightRate!!, 1e-9)
    }

    @Test fun `trend wagi wymaga 3 pomiarow w kazdym tygodniu - dwa to za malo`() {
        val two = weights(82.0, 81.5, null).filterNot { it.dayKey == day(-4) } // tydzień bieżący: 2 wpisy
        assertNull(SignalsBuilder.build(today, two, emptyList()).weightRate)
        assertNull(SignalsBuilder.build(today, weights(82.0, 81.5, null).filter { it.dayKey >= day(-6) }, emptyList()).weightRate) // brak poprzedniego tygodnia
        assertNull(SignalsBuilder.build(today, weights(82.0, 81.5, null), emptyList()).prevWeightRate) // brak trzeciego tygodnia
    }

    @Test fun `waga z tego samego dnia liczona raz, wpisy spoza okna ignorowane`() {
        val w = weights(82.0, 81.5, null) + WeightEntry(day(-20), 70f) + WeightEntry(day(0), 82f)
        assertEquals(0.5, SignalsBuilder.build(today, w, emptyList()).weightRate!!, 1e-9)
    }

    // ---------- adherence ----------

    @Test fun `adherence bialka - dni z bialkiem co najmniej 90 procent celu, wszystkie dni okna w mianowniku`() {
        val window = (0..6).map { day(-it) }
        val protein = mapOf(day(0) to 160, day(-1) to 150, day(-2) to 144, day(-3) to 143, day(-4) to 0, day(-5) to 200)
        val a = AdherenceMath.protein(protein, window, targetProteinG = 160)
        assertEquals(Adherence(4, 7), a) // 160, 150, 144 (=90%), 200 | 143 < 144; dni bez logów nie liczą się
        assertEquals(4.0 / 7, a.ratio!!, 1e-9)
        assertNull(Adherence(0, 0).ratio)
        assertEquals(Adherence(3, 3), AdherenceMath.training(5, 3)) // nadwyżka nie zawyża
    }

    // ---------- objętość z korekty ----------

    @Test fun `dodatkowe serie - sumuja sie z limitem 4 na grupe, flaga na poczatek sesji jest lepka`() {
        var list = VolumeAdjustments.merge(emptyList(), MuscleGroup.BICEPS, 2, moveFirst = true)
        list = VolumeAdjustments.merge(list, MuscleGroup.BICEPS, 3, moveFirst = false)
        val b = list.single()
        assertEquals(4, b.extraSets); assertTrue(b.moveFirst)
        list = VolumeAdjustments.merge(list, MuscleGroup.CHEST, 2, false)
        assertEquals(mapOf(MuscleGroup.BICEPS to 4, MuscleGroup.CHEST to 2), VolumeAdjustments.extraByGroup(list))
    }

    private val plan = PlanGenerator.generate(PlanInput(4, EquipmentTier.GYM)).plan!!
    private val acc3 = WeekInfo(WeekPhase.ACCUMULATION, 3, 5, "")
    private val deload = WeekInfo(WeekPhase.DELOAD, 6, 5, "")

    @Test fun `serie z korekty dochodza do planu, ale nie w deloadzie i nie ponad 20 na grupe`() {
        val base = PlanSets.forWeek(plan, Experience.INTERMEDIATE, 3, acc3)
        val boosted = PlanSets.forWeek(plan, Experience.INTERMEDIATE, 3, acc3, mapOf(MuscleGroup.BICEPS to 3))
        fun sum(m: Map<com.bioos.domain.strength.ItemKey, Int>, g: MuscleGroup) = plan.days.indices.flatMap { d -> plan.days[d].items.indices.map { com.bioos.domain.strength.ItemKey(d, it) to plan.days[d].items[it].group } }
            .filter { it.second == g }.sumOf { m.getValue(it.first) }
        assertEquals(sum(base, MuscleGroup.BICEPS) + 3, sum(boosted, MuscleGroup.BICEPS))
        assertEquals(sum(base, MuscleGroup.CHEST), sum(boosted, MuscleGroup.CHEST)) // inne grupy bez zmian

        val dl = PlanSets.forWeek(plan, Experience.INTERMEDIATE, 3, deload)
        assertEquals(dl, PlanSets.forWeek(plan, Experience.INTERMEDIATE, 3, deload, mapOf(MuscleGroup.BICEPS to 4))) // deload ignoruje dodatki

        val huge = PlanSets.forWeek(plan, Experience.ADVANCED, 3, WeekInfo(WeekPhase.ACCUMULATION, 4, 4, ""), mapOf(MuscleGroup.CHEST to 4))
        assertTrue(sum(huge, MuscleGroup.CHEST) <= 20)
    }

    @Test fun `biceps na poczatku sesji - grupy z flaga moveFirst ida na poczatek, kolejnosc reszty zachowana`() {
        val normal = WorkoutBuilder.build(plan, 0, Experience.INTERMEDIATE, 3, acc3, 80f) { emptyList() }
        val moved = WorkoutBuilder.build(plan, 0, Experience.INTERMEDIATE, 3, acc3, 80f, listOf(VolumeAdjustment(MuscleGroup.BICEPS, 2, true))) { emptyList() }
        assertEquals(normal.size, moved.size)
        assertEquals(MuscleGroup.BICEPS, moved.first().group)
        assertEquals(normal.filter { it.group != MuscleGroup.BICEPS }.map { it.ref.id }, moved.filter { it.group != MuscleGroup.BICEPS }.map { it.ref.id })
        // numer pozycji w planie (do zamiennika) nie zmienia się przy przestawieniu
        assertEquals(normal.first { it.group == MuscleGroup.BICEPS }.position, moved.first().position)
    }

    // ---------- deload wymuszony ----------

    @Test fun `forceDeload - startuje tydzien deload od dzis, trwajacego nie zmienia, bez bloku tworzy blok`() {
        val block = TrainingBlock(day(-10), 5, null)
        val e = Mesocycle.forceDeload(today, block, Experience.INTERMEDIATE)
        assertTrue(e.week.isDeload); assertTrue(e.changed)
        assertEquals(today, e.block.deloadStartDayKey)
        val again = Mesocycle.forceDeload(day(2), e.block, Experience.INTERMEDIATE)
        assertTrue(again.week.isDeload); assertFalse(again.changed)
        assertEquals(today, again.block.deloadStartDayKey)
        val none = Mesocycle.forceDeload(today, null, Experience.ADVANCED)
        assertEquals(4, none.block.accumulationWeeks); assertTrue(none.week.isDeload)
        // po 7 dniach deload kończy się standardowo (nowy blok)
        assertFalse(Mesocycle.evaluate(day(7), e.block, false, Experience.INTERMEDIATE).week.isDeload)
    }

    // ---------- silnik kalorii: pomocnicze (jeden mechanizm zmiany kcal) ----------

    @Test fun `zmiana kcal dozwolona raz na 7 dni, a zmiana celu zdejmuje blokade`() {
        val st = CalorieTargetState(2900, day(-3), Goal.MASS, 2700)
        assertFalse(AdaptiveCalories.changeAllowed(st, today, Goal.MASS))
        assertTrue(AdaptiveCalories.changeAllowed(st.copy(changedOnDayKey = day(-7)), today, Goal.MASS))
        assertFalse(AdaptiveCalories.changeAllowed(st.copy(changedOnDayKey = day(-6)), today, Goal.MASS))
        assertTrue(AdaptiveCalories.changeAllowed(st, today, Goal.CUT))
        assertTrue(AdaptiveCalories.changeAllowed(null, today, Goal.MASS))
    }

    @Test fun `aktualny naddatek - nadpisanie ma pierwszenstwo, inaczej z celu i tempa (adaptacyjny) lub korekta wzoru`() {
        val p = validProfile()
        assertEquals(100, AdaptiveCalories.effectiveOffset(p, 100, adaptiveMode = true))
        assertEquals(275, AdaptiveCalories.effectiveOffset(p, null, adaptiveMode = true))   // 0,25 kg/tydz.
        assertEquals(300, AdaptiveCalories.effectiveOffset(p, null, adaptiveMode = false))  // korekta wzoru dla masy
        assertEquals(0, AdaptiveCalories.effectiveOffset(p, 0, adaptiveMode = true))        // 0 to wartość, nie „brak”
    }
}
