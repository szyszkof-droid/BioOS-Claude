package com.bioos.domain.strength

import com.bioos.domain.profile.Experience
import com.bioos.domain.profile.TrainingPriorities
import com.bioos.domain.profile.validProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanGeneratorTest {

    private fun gen(days: Int, tier: EquipmentTier = EquipmentTier.GYM, joints: Set<Joint> = emptySet(), terms: Set<String> = emptySet()) =
        PlanGenerator.generate(PlanInput(days, tier, joints, terms))

    private fun plan(days: Int, tier: EquipmentTier = EquipmentTier.GYM, joints: Set<Joint> = emptySet(), terms: Set<String> = emptySet()) =
        gen(days, tier, joints, terms).plan!!

    private fun ids(p: TrainingPlan) = p.exercises().map { it.exerciseId }

    // ---------- split zależny od dni ----------

    @Test fun `split zalezy od liczby dni silowych`() {
        assertEquals(SplitType.FULL_BODY, plan(2).split)
        assertEquals(SplitType.FULL_BODY, plan(3).split)
        assertEquals(SplitType.UPPER_LOWER, plan(4).split)
        assertEquals(SplitType.PUSH_PULL_LEGS, plan(5).split)
        for (d in 2..5) assertEquals(d, plan(d).days.size)
        assertEquals(listOf("Push", "Pull", "Nogi", "Góra", "Dół"), plan(5).days.map { it.name })
    }

    @Test fun `mniej niz 2 dni silowe - brak planu i jawny komunikat`() {
        val r = gen(1)
        assertNull(r.plan)
        assertTrue(r.notes.single(), "min. 2 dni" in r.notes.single())
        assertNull(gen(0).plan)
    }

    @Test fun `kazda grupa miesniowa trafia na min 2 rozne dni - kazdy split i kazdy sprzet`() {
        for (tier in EquipmentTier.entries) for (d in 2..5) {
            val p = plan(d, tier)
            for (g in MuscleGroup.entries) {
                val daysWithGroup = p.days.count { day -> day.items.any { it.group == g } }
                assertTrue("$tier/$d dni: $g tylko na $daysWithGroup dniu", daysWithGroup >= 2)
            }
        }
    }

    @Test fun `w jednym dniu nie powtarza sie to samo cwiczenie`() {
        for (tier in EquipmentTier.entries) for (d in 2..5) for (day in plan(d, tier).days) {
            assertEquals("$tier/$d/${day.name}", day.items.size, day.items.map { it.exerciseId }.toSet().size)
        }
    }

    @Test fun `wszystkie cwiczenia istnieja w katalogu i pasuja do swojej grupy`() {
        for (d in 2..5) for (item in plan(d).exercises()) {
            val e = ExerciseCatalog.get(item.exerciseId)
            assertNotNull(item.exerciseId, e)
            assertEquals(item.exerciseId, item.group, e!!.group)
        }
    }

    // ---------- sprzęt ----------

    @Test fun `sprzet ogranicza wybor - dom i hantle nie dostaja sztang ani maszyn`() {
        for (d in 2..5) {
            assertTrue(plan(d, EquipmentTier.HOME).exercises().all { ExerciseCatalog.get(it.exerciseId)!!.tier == EquipmentTier.HOME })
            assertTrue(plan(d, EquipmentTier.DUMBBELLS).exercises().all { ExerciseCatalog.get(it.exerciseId)!!.tier <= EquipmentTier.DUMBBELLS })
        }
        assertTrue("bench_bb" in ids(plan(4, EquipmentTier.GYM)))
        assertFalse("bench_bb" in ids(plan(4, EquipmentTier.DUMBBELLS)))
    }

    @Test fun `silownia - w tygodniu wiecej roznych cwiczen niz powtorzen (zmiennosc)`() {
        val p = plan(3)
        val chest = p.exercises().filter { it.group == MuscleGroup.CHEST }.map { it.exerciseId }
        assertEquals(chest.size, chest.toSet().size) // 3 dni, 3 różne ćwiczenia na klatkę
    }

    // ---------- ograniczenia i wykluczenia ----------

    @Test fun `ograniczenie kolan - zadne cwiczenie obciazajace kolana, jawna notatka i brak quadow`() {
        val r = gen(4, joints = setOf(Joint.KNEE))
        val p = r.plan!!
        assertTrue(p.exercises().none { Joint.KNEE in ExerciseCatalog.get(it.exerciseId)!!.jointStress })
        assertTrue(r.notes.joinToString(), r.notes.any { "kolana" in it && "fizjoterapeut" in it })
        assertTrue(r.notes.joinToString(), r.notes.any { "Czworogłowe uda" in it }) // grupa bez dostępnych ćwiczeń — jawna informacja
        assertTrue(p.exercises().none { it.group == MuscleGroup.QUADS })
        assertTrue(p.exercises().any { it.group == MuscleGroup.GLUTES }) // reszta planu działa
    }

    @Test fun `ograniczenie barkow i plecow lednzwiowych`() {
        val shoulder = plan(4, joints = setOf(Joint.SHOULDER))
        assertTrue(shoulder.exercises().none { Joint.SHOULDER in ExerciseCatalog.get(it.exerciseId)!!.jointStress })
        val back = plan(4, joints = setOf(Joint.LOWER_BACK))
        assertTrue(back.exercises().none { Joint.LOWER_BACK in ExerciseCatalog.get(it.exerciseId)!!.jointStress })
    }

    @Test fun `wykluczenie z profilu - wyraz pasujacy do poczatku slowa w nazwie cwiczenia`() {
        val p = plan(4, terms = setOf("przysiad"))
        assertTrue(p.exercises().none { ExerciseCatalog.get(it.exerciseId)!!.namePl.startsWith("Przysiad") })
        assertTrue("leg_press" in ids(p)) // czworogłowe nadal są (suwnica)
        for (g in MuscleGroup.entries) assertTrue(g.name, p.days.count { d -> d.items.any { it.group == g } } >= 2)
    }

    @Test fun `excludedByTerms - granice dopasowania`() {
        val rdl = ExerciseCatalog.get("rdl_bb")!!
        assertTrue(PlanGenerator.excludedByTerms(rdl, setOf("martwy")))
        assertTrue(PlanGenerator.excludedByTerms(rdl, setOf("  MARTWY ")))
        assertFalse(PlanGenerator.excludedByTerms(rdl, setOf("ryby")))          // jedzeniowe wykluczenia nie dotykają ćwiczeń
        assertFalse(PlanGenerator.excludedByTerms(rdl, setOf("ser")))           // < 4 znaki ignorowane
        assertFalse(PlanGenerator.excludedByTerms(ExerciseCatalog.get("squat_bb")!!, setOf("siad"))) // środek słowa to nie początek
        assertFalse(PlanGenerator.excludedByTerms(rdl, emptySet()))
    }

    @Test fun `ten sam wejscie daje ten sam plan (determinizm) a podpis zalezy od ustawien`() {
        assertEquals(plan(4), plan(4))
        val base = PlanInput(4, EquipmentTier.GYM)
        assertEquals(PlanGenerator.signature(base), PlanGenerator.signature(base.copy()))
        assertTrue(PlanGenerator.signature(base) != PlanGenerator.signature(base.copy(strengthDays = 3)))
        assertTrue(PlanGenerator.signature(base) != PlanGenerator.signature(base.copy(tier = EquipmentTier.HOME)))
        assertTrue(PlanGenerator.signature(base) != PlanGenerator.signature(base.copy(blockedJoints = setOf(Joint.KNEE))))
        assertTrue(PlanGenerator.signature(base) != PlanGenerator.signature(base.copy(excludedTerms = setOf("przysiad"))))
    }

    @Test fun `z profilu - dni silowe z podzialu tygodnia, sprzet i kontuzje`() {
        val p = validProfile().copy(trainingDays = 4, priorities = TrainingPriorities(3, 1, 0), injuries = "bolą kolana")
        val input = PlanInputs.from(p)
        assertEquals(3, input.strengthDays) // z WeeklySplitCalculator
        assertEquals(setOf(Joint.KNEE), input.blockedJoints)
        assertEquals(0, PlanInputs.strengthDaysOf(p.copy(priorities = TrainingPriorities(0, 3, 3))))
    }

    // ---------- edycja planu ----------

    @Test fun `zamiennik jednym tapnieciem - z listy zamiennikow, nie z tego samego dnia`() {
        val p = plan(2) // dzień A: bench_bb na pozycji 1
        val pos = p.days[0].items.indexOfFirst { it.exerciseId == "bench_bb" }
        val next = PlanEditor.nextAlternative(p, 0, pos, PlanInput(2, EquipmentTier.GYM))
        assertEquals("bench_db", next)
        val swapped = PlanEditor.swap(p, 0, pos, next!!)
        assertEquals("bench_db", swapped.days[0].items[pos].exerciseId)
        assertEquals(p.days[0].items.size, swapped.days[0].items.size)
        // druga zmiana wraca do innego ćwiczenia, nie do tego samego dnia
        assertEquals(p.days[1], swapped.days[1])
    }

    @Test fun `zamiennik respektuje sprzet, ograniczenia i wykluczenia`() {
        val p = plan(2, EquipmentTier.HOME)
        val pos = p.days[0].items.indexOfFirst { it.group == MuscleGroup.CHEST }
        // bench_db jest „hantlowe” — na poziomie dom nie wolno; zostaje coś z domowych albo null
        val alt = PlanEditor.nextAlternative(p, 0, pos, PlanInput(2, EquipmentTier.HOME))
        assertTrue(alt == null || ExerciseCatalog.get(alt)!!.tier == EquipmentTier.HOME)

        val g = plan(2)
        val bpos = g.days[0].items.indexOfFirst { it.exerciseId == "bench_bb" }
        val noShoulder = PlanEditor.nextAlternative(g, 0, bpos, PlanInput(2, EquipmentTier.GYM, setOf(Joint.SHOULDER)))
        assertTrue(noShoulder == null || Joint.SHOULDER !in ExerciseCatalog.get(noShoulder)!!.jointStress)
        val noDb = PlanEditor.nextAlternative(g, 0, bpos, PlanInput(2, EquipmentTier.GYM, excludedTerms = setOf("hantli")))
        assertTrue(noDb == null || "hantl" !in ExerciseCatalog.get(noDb)!!.namePl.lowercase())
    }

    @Test fun `zamiennik dla nieistniejacej pozycji to null`() {
        val p = plan(2)
        assertNull(PlanEditor.nextAlternative(p, 9, 0, PlanInput(2, EquipmentTier.GYM)))
        assertNull(PlanEditor.nextAlternative(p, 0, 99, PlanInput(2, EquipmentTier.GYM)))
    }

    // ---------- serie na tydzień i trening dnia ----------

    private val acc3 = WeekInfo(WeekPhase.ACCUMULATION, 3, 5, "")
    private val deload = WeekInfo(WeekPhase.DELOAD, 6, 5, "")

    @Test fun `serie na pozycje sumuja sie do tygodniowego celu grupy i kazda pozycja ma min 1`() {
        val p = plan(4)
        val sets = PlanSets.forWeek(p, Experience.INTERMEDIATE, 3, acc3)
        assertEquals(p.exercises().size, sets.size)
        assertTrue(sets.values.all { it >= 1 })
        for (g in MuscleGroup.entries) {
            val appearances = p.days.indices.flatMap { d -> p.days[d].items.indices.map { ItemKey(d, it) to p.days[d].items[it].group } }.filter { it.second == g }.map { it.first }
            val total = VolumePlanner.weeklySets(g, Experience.INTERMEDIATE, 3, acc3)
            assertEquals(g.name, maxOf(total, appearances.size), appearances.sumOf { sets.getValue(it) })
        }
    }

    @Test fun `deload zmniejsza serie, nie strukture planu`() {
        val p = plan(3)
        val normal = PlanSets.forWeek(p, Experience.INTERMEDIATE, 3, acc3)
        val light = PlanSets.forWeek(p, Experience.INTERMEDIATE, 3, deload)
        assertEquals(normal.keys, light.keys)
        assertTrue(light.values.sum() < normal.values.sum() * 0.6)
    }

    @Test fun `trening dnia - serie, ciezar z progresji, uzasadnienie i przerwy z katalogu`() {
        val p = plan(2)
        val history = mapOf(
            "bench_bb" to listOf(SessionSets(2, 2000, listOf(LoggedSet(60f, 12, 2), LoggedSet(60f, 12, 2), LoggedSet(60f, 12, 2))))
        )
        val w = WorkoutBuilder.build(p, 0, Experience.INTERMEDIATE, 3, acc3, 80f) { history[it].orEmpty() }
        assertEquals(p.days[0].items.size, w.size)
        val bench = w.first { it.ref.id == "bench_bb" }
        assertEquals(62.5f, bench.decision.weightKg)                     // double progression: górna granica przy RPE ≤ 8
        assertEquals(ProgressionKind.ADD_LOAD, bench.decision.kind)
        assertTrue(bench.sets >= 1)
        assertEquals(120..180, bench.restSeconds)
        val squat = w.first { it.ref.id == "squat_bb" }
        assertEquals(ProgressionKind.START, squat.decision.kind)         // brak historii → ciężar startowy
        assertEquals(47.5f, squat.decision.weightKg)                     // 0,6 × 80 kg = 48 → krok 2,5 kg
        assertEquals(60..90, w.first { it.ref.id == "curl_db" }.restSeconds)
    }

    @Test fun `trening dnia w deloadzie - ciezar bez progresji i mniej serii`() {
        val p = plan(2)
        val history = mapOf("bench_bb" to listOf(SessionSets(2, 2000, listOf(LoggedSet(60f, 12, 2), LoggedSet(60f, 12, 2)))))
        val normal = WorkoutBuilder.build(p, 0, Experience.INTERMEDIATE, 3, acc3, 80f) { history[it].orEmpty() }
        val light = WorkoutBuilder.build(p, 0, Experience.INTERMEDIATE, 3, deload, 80f) { history[it].orEmpty() }
        assertEquals(60f, light.first { it.ref.id == "bench_bb" }.decision.weightKg)
        assertEquals(ProgressionKind.DELOAD, light.first { it.ref.id == "bench_bb" }.decision.kind)
        assertTrue(light.sumOf { it.sets } < normal.sumOf { it.sets })
    }

    @Test fun `nieistniejacy dzien planu daje pusty trening`() {
        assertEquals(emptyList<PlannedExercise>(), WorkoutBuilder.build(plan(2), 7, Experience.BEGINNER, 3, acc3, 80f) { emptyList() })
    }
}
