package com.bioos.domain.strength

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressionTest {

    private val bench = ExerciseCatalog.get("bench_bb")!!      // złożone 6–12, +2,5 kg
    private val squat = ExerciseCatalog.get("squat_bb")!!      // złożone 6–12, dolne: +5 kg
    private val curl = ExerciseCatalog.get("curl_db")!!        // izolowane 8–15
    private val pushup = ExerciseCatalog.get("pushup")!!       // masa ciała

    private var ts = 1_000L
    private fun session(id: Long, vararg sets: LoggedSet) = SessionSets(id, ts++ * 1000, sets.toList())
    private fun set(kg: Float, reps: Int, rir: Int) = LoggedSet(kg, reps, rir)

    private fun next(e: Exercise, vararg history: SessionSets, bw: Float = 80f, deload: Boolean = false) =
        DoubleProgression.next(e, history.toList(), bw, deload)

    // ---------- pierwsze podejście ----------

    @Test fun `start - konserwatywny ciezar z masy ciala i srodek zakresu powtorzen`() {
        val d = next(bench)
        assertEquals(ProgressionKind.START, d.kind)
        assertEquals(40f, d.weightKg)            // 0,5 × 80 kg
        assertEquals(9, d.targetReps)            // środek 6–12
        assertEquals(RepRange(6, 12), d.repRange)
        assertEquals(17.5f, next(ExerciseCatalog.get("bench_db")!!).weightKg) // 0,22 × 80 = 17,6 → 17,5
        assertEquals(11, next(curl).targetReps)  // środek 8–15
    }

    @Test fun `start ruchu z masa ciala - 0 kg dodatkowego ciezaru`() {
        val d = next(pushup)
        assertEquals(0f, d.weightKg)
        assertTrue(d.reason, "masa ciała" in d.reason)
    }

    // ---------- double progression ----------

    @Test fun `gorna granica przy RPE do 8 - najpierw ciezar +2,5 kg gora i powrot do dolnej granicy`() {
        val d = next(bench, session(1, set(60f, 12, 2), set(60f, 12, 2), set(60f, 12, 3)))
        assertEquals(ProgressionKind.ADD_LOAD, d.kind)
        assertEquals(62.5f, d.weightKg)
        assertEquals(6, d.targetReps)
        assertTrue(d.reason, "+2.5 kg = 62.5 kg" in d.reason && "RPE ≤ 8" in d.reason)
    }

    @Test fun `ćwiczenia dolne dokladaja 5 kg`() {
        val d = next(squat, session(1, set(100f, 12, 2), set(100f, 12, 2), set(100f, 12, 2)))
        assertEquals(105f, d.weightKg)
        assertEquals(ProgressionKind.ADD_LOAD, d.kind)
    }

    @Test fun `granica RPE - 8 dokłada ciezar, 9 nie`() {
        val rpe8 = next(bench, session(1, set(60f, 12, 2), set(60f, 12, 2)))
        assertEquals(ProgressionKind.ADD_LOAD, rpe8.kind)
        val rpe9 = next(bench, session(1, set(60f, 12, 2), set(60f, 12, 1)))
        assertEquals(ProgressionKind.HOLD_HARD, rpe9.kind)
        assertEquals(60f, rpe9.weightKg)
        assertEquals(12, rpe9.targetReps)
    }

    @Test fun `w srodku zakresu przy RPE do 8 - ten sam ciezar i o 1 powtorzenie wiecej (liczy najslabsza seria)`() {
        val d = next(bench, session(1, set(60f, 9, 2), set(60f, 8, 2), set(60f, 8, 2)))
        assertEquals(ProgressionKind.ADD_REPS, d.kind)
        assertEquals(60f, d.weightKg)
        assertEquals(9, d.targetReps) // najsłabsza seria 8 + 1
    }

    @Test fun `powtorzenia nie przekraczaja gornej granicy`() {
        val d = next(bench, session(1, set(60f, 12, 2), set(60f, 11, 2)))
        assertEquals(12, d.targetReps)
        assertEquals(60f, d.weightKg)
    }

    @Test fun `w srodku zakresu przy RPE powyzej 8 - ciezar i powtorzenia bez zmian`() {
        val d = next(bench, session(1, set(60f, 9, 1), set(60f, 9, 1), set(60f, 9, 1)))
        assertEquals(ProgressionKind.HOLD, d.kind)
        assertEquals(60f, d.weightKg)
        assertEquals(9, d.targetReps)
    }

    @Test fun `niepowodzenie - seria ponizej dolnej granicy - ciezar zostaje`() {
        val d = next(bench, session(1, set(60f, 6, 1), set(60f, 5, 0), set(60f, 5, 0)))
        assertEquals(ProgressionKind.HOLD_FAILED, d.kind)
        assertEquals(60f, d.weightKg)
        assertEquals(6, d.targetReps)
        assertTrue(d.reason, "poniżej dolnej granicy 6" in d.reason)
    }

    @Test fun `granica niepowodzenia - dokladnie dolna granica to jeszcze nie porazka`() {
        val d = next(bench, session(1, set(60f, 6, 2), set(60f, 6, 2)))
        assertEquals(ProgressionKind.ADD_REPS, d.kind)
        assertEquals(7, d.targetReps)
    }

    @Test fun `serie rozgrzewkowe nie wplywaja na decyzje`() {
        val d = next(bench, session(1, set(20f, 10, 5), set(40f, 12, 4), set(60f, 12, 2), set(60f, 12, 2)))
        assertEquals(ProgressionKind.ADD_LOAD, d.kind) // rozgrzewki (20 i 40 kg) pominięte
        assertEquals(62.5f, d.weightKg)
    }

    @Test fun `decyduje ostatnia sesja, starsze tylko do stagnacji`() {
        val d = next(bench, session(2, set(62.5f, 8, 2), set(62.5f, 8, 2)), session(1, set(60f, 12, 2), set(60f, 12, 2)))
        assertEquals(62.5f, d.weightKg)
        assertEquals(9, d.targetReps)
    }

    @Test fun `ruch z masa ciala - po gornej granicy dochodzi dodatkowy ciezar`() {
        val d = next(pushup, session(1, set(0f, 12, 2), set(0f, 12, 2)))
        assertEquals(ProgressionKind.ADD_LOAD, d.kind)
        assertEquals(2.5f, d.weightKg)
        assertEquals(6, d.targetReps)
    }

    @Test fun `izolowane cwiczenia maja zakres 8-15`() {
        val d = next(curl, session(1, set(14f, 15, 2), set(14f, 15, 2)))
        assertEquals(16.5f, d.weightKg)
        assertEquals(8, d.targetReps)
    }

    @Test fun `cwiczenie wlasne - domyslny zakres 6-12 i krok 2,5 kg`() {
        val d = DoubleProgression.next(ProgressionSpec.CUSTOM, listOf(session(1, set(30f, 12, 2), set(30f, 12, 2))))
        assertEquals(32.5f, d.weightKg)
        val first = DoubleProgression.next(ProgressionSpec.CUSTOM, emptyList())
        assertEquals(ProgressionKind.START, first.kind)
        assertEquals(0f, first.weightKg)
    }

    // ---------- deload, stagnacja, „czuję się słabiej” ----------

    @Test fun `deload - ciezar bez progresji nawet po gornej granicy`() {
        val d = next(bench, session(1, set(60f, 12, 2), set(60f, 12, 2)), deload = true)
        assertEquals(ProgressionKind.DELOAD, d.kind)
        assertEquals(60f, d.weightKg)
        assertTrue(d.reason, "45%" in d.reason)
    }

    @Test fun `stagnacja - 3 sesje bez poprawy dopisuja podpowiedz o zamienniku`() {
        val flat = (1L..4L).map { session(5 - it, set(60f, 8, 2), set(60f, 8, 2)) } // 4 równe sesje, najnowsza pierwsza
        assertEquals(3, DoubleProgression.stalledSessions(flat))
        val d = next(bench, *flat.toTypedArray())
        assertEquals(3, d.stalledSessions)
        assertTrue(d.reason, "Brak postępu od 3 sesji" in d.reason)
    }

    @Test fun `postep w ostatniej sesji zeruje stagnacje`() {
        val s = listOf(session(3, set(62.5f, 8, 2)), session(2, set(60f, 8, 2)), session(1, set(60f, 8, 2)))
        assertEquals(0, DoubleProgression.stalledSessions(s))
    }

    @Test fun `czuje sie slabiej - minus 10 procent, zaokraglone do 0,5 kg`() {
        assertEquals(54f, DoubleProgression.feelWeakWeight(60f))
        assertEquals(90f, DoubleProgression.feelWeakWeight(100f))
        assertEquals(36f, DoubleProgression.feelWeakWeight(40f))
        assertEquals(0f, DoubleProgression.feelWeakWeight(0f))
    }

    // ---------- e1RM i grupowanie ----------

    @Test fun `e1RM tylko do wykresow - Epley i Brzycki`() {
        assertEquals(116.67f, E1rm.epley(100f, 5), 0.01f)
        assertEquals(112.5f, E1rm.brzycki(100f, 5), 0.01f)
        assertEquals(100f, E1rm.epley(100f, 1))
        assertEquals(100f, E1rm.brzycki(100f, 1))
    }

    @Test fun `grupowanie serii w sesje - najnowsza pierwsza`() {
        val rs = listOf(
            SetRecord("bench_bb", 1, 1000, 60f, 10, 2),
            SetRecord("bench_bb", 2, 3000, 62.5f, 8, 2),
            SetRecord("bench_bb", 2, 3500, 62.5f, 7, 1),
            SetRecord("bench_bb", 1, 1500, 60f, 9, 2)
        )
        val g = SessionGrouper.group(rs)
        assertEquals(listOf(2L, 1L), g.map { it.sessionId })
        assertEquals(listOf(8, 7), g[0].sets.map { it.reps })
        assertEquals(listOf(10, 9), g[1].sets.map { it.reps })
    }
}
