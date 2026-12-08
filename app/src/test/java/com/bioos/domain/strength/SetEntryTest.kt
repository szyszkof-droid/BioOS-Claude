package com.bioos.domain.strength

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Testy charakteryzujące (etap 3.0): logika ekranu Siła wyciągnięta z composable — teksty i progi dokładnie jak w dotychczasowym ekranie. */
class SetEntryTest {
    private fun err(r: SetEntryResult) = (r as SetEntryResult.Error).message
    private fun ok(r: SetEntryResult) = r as SetEntryResult.Ok

    // ---------- walidacja wpisanej serii ----------

    @Test fun `poprawna seria - przecinek dziesietny i spacje`() {
        val r = ok(SetEntry.validate("Przysiad", " 47,5 ", " 9 ", " 2 "))
        assertEquals(47.5f, r.weightKg); assertEquals(9, r.reps); assertEquals(2, r.rir)
    }

    @Test fun `kolejnosc i komunikaty bledow`() {
        assertEquals("Wybierz ćwiczenie.", err(SetEntry.validate("  ", "abc", "x", "y")))               // nazwa przed wszystkim innym
        assertEquals("Podaj ciężar w kg (0 dla ruchu z masą ciała).", err(SetEntry.validate("A", "", "9", "2")))
        assertEquals("Podaj ciężar w kg (0 dla ruchu z masą ciała).", err(SetEntry.validate("A", "-1", "9", "2")))
        assertEquals("Podaj liczbę powtórzeń (1–200).", err(SetEntry.validate("A", "10", "0", "2")))
        assertEquals("Podaj liczbę powtórzeń (1–200).", err(SetEntry.validate("A", "10", "201", "2")))
        assertEquals("Podaj liczbę powtórzeń (1–200).", err(SetEntry.validate("A", "10", "9,5", "2")))
        assertEquals("RIR (zapas powtórzeń) musi być w zakresie 0–10.", err(SetEntry.validate("A", "10", "9", "11")))
        assertEquals("RIR (zapas powtórzeń) musi być w zakresie 0–10.", err(SetEntry.validate("A", "10", "9", "")))
    }

    @Test fun `granice - 0 kg to ruch z masa ciala, powtorzenia 1 i 200, RIR 0 i 10`() {
        assertEquals(0f, ok(SetEntry.validate("Pompki", "0", "1", "0")).weightKg)
        assertEquals(200, ok(SetEntry.validate("A", "5", "200", "10")).reps)
        assertTrue(SetEntry.validate("A", "5", "200", "10") is SetEntryResult.Ok)
    }

    // ---------- auto-przejście po zapisie serii ----------

    private fun ex(pos: Int, id: String, sets: Int): PlannedExercise {
        val e = ExerciseCatalog.get(id)!!
        return PlannedExercise(pos, ExerciseRef.of(e), e.group, sets, DoubleProgression.next(e, emptyList(), 80f, false), 120..180)
    }
    private val squat = ex(0, "squat_bb", 3); private val bench = ex(1, "bench_bb", 2); private val curl = ex(2, "curl_db", 2)
    private val plan = listOf(squat, bench, curl)

    @Test fun `brak przejscia, dopoki biezace cwiczenie nie ma kompletu serii`() {
        assertNull(SetEntry.nextAfterSet(plan, mapOf(squat.ref.key to 2), squat.ref.key))
    }

    @Test fun `komplet serii - nastepne cwiczenie z planu z niepelna liczba serii`() {
        assertEquals(bench, SetEntry.nextAfterSet(plan, mapOf(squat.ref.key to 3), squat.ref.key))
        assertEquals("pomija ukończone ćwiczenia", curl, SetEntry.nextAfterSet(plan, mapOf(squat.ref.key to 3, bench.ref.key to 2), squat.ref.key))
    }

    @Test fun `cwiczenie spoza planu albo plan ukonczony - bez przejscia`() {
        assertNull("spoza planu", SetEntry.nextAfterSet(plan, mapOf("custom" to 5), "custom"))
        assertNull("wszystko ukończone", SetEntry.nextAfterSet(plan, mapOf(squat.ref.key to 3, bench.ref.key to 2, curl.ref.key to 2), curl.ref.key))
        assertNull("pusty plan", SetEntry.nextAfterSet(emptyList(), emptyMap(), squat.ref.key))
    }

    // ---------- trener live ----------

    @Test fun `korekta live - tylko w dol, progi 12 BPM i RIR 0`() {
        assertNull("ciężar 0", LiveCoach.suggestedWeight(0f, 5, 0))
        assertEquals("wolny spadek tętna: −8%, krok 0,5 kg", DoubleProgression.feelWeakWeight(60f, 0.92f), LiveCoach.suggestedWeight(60f, 11, null))
        assertNull("spadek 12 = norma", LiveCoach.suggestedWeight(60f, 12, 3))
        assertEquals("RIR 0 → −2,5 kg", 57.5f, LiveCoach.suggestedWeight(60f, null, 0))
        assertEquals("nie poniżej 2,5 kg", 2.5f, LiveCoach.suggestedWeight(3f, null, 0))
        assertEquals("tętno ma pierwszeństwo przed RIR", DoubleProgression.feelWeakWeight(60f, 0.92f), LiveCoach.suggestedWeight(60f, 5, 0))
    }

    @Test fun `komunikaty trenera live - kolejnosc i teksty`() {
        assertEquals("NADZOR RYTMU: wykryto 2 skok(i) odstępu R-R. Pilnuj płynnego wydechu i poczekaj na uspokojenie tętna.", LiveCoach.advice(2, 5, 60f, 0, 120))
        assertEquals("ADAPTACJA LIVE: wolny spadek tętna w 60 s (−8 BPM). Wydłuż przerwę do 180 s i rozważ ciężar 55 kg.", LiveCoach.advice(0, 8, 60f, 0, 120))
        assertEquals("ADAPTACJA LIVE: poprzednia seria na 0 RIR (RPE 10). Zdejmij ok. 2,5 kg albo wydłuż przerwę.", LiveCoach.advice(0, 20, 60f, 0, 120))
        assertEquals("TRENER LIVE: wykonuj ruch płynnie i kontrolowanie. Start serii poniżej 110 BPM. Ból lub dyskomfort w stawie → przerwij i skonsultuj się z lekarzem lub fizjoterapeutą.", LiveCoach.advice(0, null, 60f, 2, 110))
    }

    // ---------- tekst wiersza planu ----------

    @Test fun `wiersz planu - tytul, ciezar, zakres, przerwa i oznaczenie -10 procent`() {
        assertEquals("1. ${squat.ref.name}", PlanRowText.title(squat))
        val w = squat.decision.weightKg
        assertEquals("0/3 serii • ${StrengthFormat.kg(w)} kg × ${squat.decision.targetReps} (zakres ${squat.decision.repRange}) • przerwa 120–180 s", PlanRowText.detail(0, squat, w, false))
        val shown = DoubleProgression.feelWeakWeight(w)
        assertEquals("2/3 serii • ${StrengthFormat.kg(shown)} kg × ${squat.decision.targetReps} (zakres ${squat.decision.repRange}) • przerwa 120–180 s • −10%", PlanRowText.detail(2, squat, shown, true))
    }

    @Test fun `ruch z masa ciala - masa ciala zamiast 0 kg i bez oznaczenia -10 procent`() {
        val push = ex(0, "pushup", 3)
        assertEquals(0f, push.decision.weightKg)
        assertTrue(PlanRowText.detail(0, push, 0f, true).contains("masa ciała") && !PlanRowText.detail(0, push, 0f, true).contains("−10%"))
    }

    @Test fun `format kg - calkowite bez kropki, ulamek z kropka`() {
        assertEquals("60", StrengthFormat.kg(60f)); assertEquals("47.5", StrengthFormat.kg(47.5f)); assertEquals("0", StrengthFormat.kg(0f))
    }
}
