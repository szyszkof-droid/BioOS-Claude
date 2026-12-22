package com.bioos.domain.strength

import com.bioos.domain.profile.Experience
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

    @Test fun `rozgrzewka na ciezarze roboczym (RIR od 4 i mniej powtorzen niz dolna granica) nie blokuje ADD_LOAD`() {
        // 60 × 3 z zapasem 6 powt. to seria wprowadzająca, a nie porażka — bez filtra dawała HOLD_FAILED
        val d = next(bench, session(1, set(60f, 3, 6), set(60f, 12, 2), set(60f, 12, 2)))
        assertEquals(ProgressionKind.ADD_LOAD, d.kind)
        assertEquals(62.5f, d.weightKg)
        // granice: RIR 3 przy 5 powt. to porażka (nie rozgrzewka); RIR 4 przy pełnych powtórzeniach zostaje serią roboczą
        assertEquals(ProgressionKind.HOLD_FAILED, next(bench, session(1, set(60f, 5, 3), set(60f, 12, 2))).kind)
        assertEquals(ProgressionKind.ADD_LOAD, next(bench, session(1, set(60f, 12, 4), set(60f, 12, 2))).kind)
        // same „rozgrzewki”: zapas na wszystkie serie (jak dotąd), czyli porażka poniżej dolnej granicy
        assertEquals(ProgressionKind.HOLD_FAILED, next(bench, session(1, set(60f, 4, 5), set(60f, 4, 5))).kind)
    }

    @Test fun `po celowo lzejszej sesji (czuje sie slabiej, deload) baza ciezaru wraca do ostatniej pelnej sesji`() {
        // pełna sesja 60 × 10 (RPE 8), potem „czuję się słabiej” 54 kg (−10%) bez porażki
        val afterWeak = next(bench, session(2, set(54f, 10, 3), set(54f, 10, 3)), session(1, set(60f, 10, 2), set(60f, 10, 2)))
        assertEquals(60f, afterWeak.weightKg)
        assertEquals(ProgressionKind.ADD_REPS, afterWeak.kind)
        assertEquals(11, afterWeak.targetReps) // jak po pełnej sesji 60 × 10
        assertTrue(afterWeak.reason, "celowo lżejsza" in afterWeak.reason && "54 kg × 10" in afterWeak.reason && "60 kg × 10" in afterWeak.reason)

        // deload: ten sam ciężar, krótsze serie z zapasem ≥ 3 powt. — nie obniża celu powtórzeń
        val afterDeload = next(bench, session(2, set(60f, 6, 3), set(60f, 6, 4)), session(1, set(60f, 10, 2), set(60f, 10, 2)))
        assertEquals(60f, afterDeload.weightKg)
        assertEquals(11, afterDeload.targetReps)

        // pełna sesja na górnej granicy: po lekkiej sesji wraca ten sam ciężar (bez skoku), zwiększenie dopiero po pełnej sesji
        val afterWeakTop = next(bench, session(2, set(54f, 12, 3), set(54f, 12, 3)), session(1, set(60f, 12, 2), set(60f, 12, 2)))
        assertEquals(60f, afterWeakTop.weightKg)
        assertEquals(ProgressionKind.HOLD, afterWeakTop.kind)
        assertEquals(12, afterWeakTop.targetReps)
        assertTrue(afterWeakTop.reason, "Zwiększenie ciężaru po pełnej sesji" in afterWeakTop.reason)

        // tydzień deload nadal trzyma ciężar ostatniej sesji (bez zmian)
        assertEquals(ProgressionKind.DELOAD, next(bench, session(2, set(54f, 10, 3)), session(1, set(60f, 10, 2)), deload = true).kind)
    }

    @Test fun `lzejszy ciezar po porazce albo z wysokim RPE to nowa baza, nie celowo lekka sesja`() {
        // poprzednio porażka (60 × 5) → 55 × 9 to reakcja na porażkę: decyduje ostatnia sesja
        val afterFail = next(bench, session(2, set(55f, 9, 2)), session(1, set(60f, 5, 0), set(60f, 4, 0)))
        assertEquals(55f, afterFail.weightKg)
        assertEquals(ProgressionKind.ADD_REPS, afterFail.kind)
        // lżejsza sesja „na żyletkę” (RPE 9) to nie celowo lżejsza sesja
        val hardLight = next(bench, session(2, set(54f, 10, 1)), session(1, set(60f, 10, 2)))
        assertEquals(54f, hardLight.weightKg)
        // 58 kg to tylko −3,3% (powyżej progu 95%): zwykła sesja, decyduje ostatnia
        assertEquals(58f, next(bench, session(2, set(58f, 10, 2)), session(1, set(60f, 10, 2))).weightKg)
    }

    @Test fun `poczatkujacy z duzym zapasem dostaje podwojny krok ciezaru, sredniozaawansowany pojedynczy`() {
        val easy = listOf(session(1, set(60f, 15, 4), set(60f, 15, 5), set(60f, 16, 4))) // ≥ 12 + 3 powt., RPE ≤ 6
        val beginner = DoubleProgression.next(bench, easy, 80f, experience = Experience.BEGINNER)
        assertEquals(ProgressionKind.ADD_LOAD, beginner.kind)
        assertEquals(65f, beginner.weightKg) // 2 × 2,5 kg
        assertEquals(6, beginner.targetReps)
        assertTrue(beginner.reason, "podwójny krok +5 kg = 65 kg" in beginner.reason)
        assertEquals(62.5f, DoubleProgression.next(bench, easy, 80f, experience = Experience.INTERMEDIATE).weightKg)
        assertEquals(62.5f, DoubleProgression.next(bench, easy, 80f, experience = Experience.ADVANCED).weightKg)
        assertEquals(62.5f, DoubleProgression.next(bench, easy, 80f).weightKg) // domyślnie: pojedynczy krok
        // ćwiczenie dolne: 2 × 5 kg
        val squatEasy = listOf(session(2, set(100f, 15, 4), set(100f, 15, 4)))
        assertEquals(110f, DoubleProgression.next(squat, squatEasy, 80f, experience = Experience.BEGINNER).weightKg)
    }

    @Test fun `granice podwojnego kroku poczatkujacego - gorna granica plus 2 powtorzenia albo RPE 7 to pojedynczy krok`() {
        val plus2 = listOf(session(1, set(60f, 14, 4), set(60f, 15, 4)))           // najsłabsza seria 14 = 12 + 2
        assertEquals(62.5f, DoubleProgression.next(bench, plus2, 80f, experience = Experience.BEGINNER).weightKg)
        val rpe7 = listOf(session(1, set(60f, 15, 3), set(60f, 15, 4)))            // RIR 3 = RPE 7
        assertEquals(62.5f, DoubleProgression.next(bench, rpe7, 80f, experience = Experience.BEGINNER).weightKg)
        val exact = listOf(session(1, set(60f, 15, 4), set(60f, 15, 4)))           // dokładnie 12 + 3 przy RPE 6
        assertEquals(65f, DoubleProgression.next(bench, exact, 80f, experience = Experience.BEGINNER).weightKg)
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

    @Test fun `B01 - udany krok ciezaru 60 x 12 na 62,5 x 8 w zakresie zeruje stagnacje mimo nizszego ciezar x powtorzenia`() {
        val flat = (1L..3L).map { session(it, set(60f, 12, 2), set(60f, 12, 2), set(60f, 12, 2)) }.reversed()   // najnowsza pierwsza
        val history = listOf(session(4, set(62.5f, 8, 2), set(62.5f, 8, 2), set(62.5f, 8, 1))) + flat
        assertEquals(0, DoubleProgression.stalledSessions(history, bench.repRange))
        assertEquals(0, next(bench, *history.toTypedArray()).stalledSessions)
        assertEquals(3, DoubleProgression.stalledSessions(history))          // stary wynik „ciężar × powtórzenia” (bez zakresu) liczył to jako 3 sesje stagnacji
        // seria rozgrzewkowa przed seriami roboczymi nie zmienia wyniku
        val withWarmup = listOf(session(5, set(40f, 5, 5), set(62.5f, 8, 2), set(62.5f, 8, 2))) + flat
        assertEquals(0, DoubleProgression.stalledSessions(withWarmup, bench.repRange))
        // wyższy ciężar z porażką (62,5 × 5 < 6 powt.) i niższym e1RM to nie postęp
        val failed = listOf(session(6, set(62.5f, 5, 0), set(62.5f, 5, 0))) + flat
        assertEquals(3, DoubleProgression.stalledSessions(failed, bench.repRange))
        // ten sam ciężar: więcej powtórzeń = postęp (e1RM)
        assertEquals(0, DoubleProgression.stalledSessions(listOf(session(7, set(60f, 12, 2)), session(8, set(60f, 11, 2))), bench.repRange))
        assertEquals(1, DoubleProgression.stalledSessions(listOf(session(9, set(60f, 11, 2)), session(10, set(60f, 11, 2))), bench.repRange))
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
