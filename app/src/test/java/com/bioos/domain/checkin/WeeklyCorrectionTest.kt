package com.bioos.domain.checkin

import com.bioos.domain.profile.Goal
import com.bioos.domain.strength.MuscleGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeeklyCorrectionTest {

    // domyślnie: masa, naddatek +275 kcal, cel 2900 kcal, adherence w normie, kalorie wolno zmieniać
    private fun ctx(
        goal: Goal = Goal.MASS, offset: Int = 275, target: Int? = 2900, allowed: Boolean = true,
        diet: Adherence? = Adherence(6, 7), training: Adherence? = Adherence(3, 3),
        strength: Double? = null, weakest: MuscleGroup? = null,
        hrv: List<Double?> = emptyList(), sleep: Double? = null, extra: Map<MuscleGroup, Int> = emptyMap()
    ) = CorrectionContext(goal, offset, target, allowed, 1800, diet, training, strength, weakest, hrv, sleep, extra)

    private fun sig(
        wr: Double? = 0.3, prev: Double? = null, waist: Double? = 0.0, biceps: Double? = null, chest: Double? = null,
        thigh: Double? = null, calf: Double? = null, c4: Double? = null, b4: Double? = null
    ) = Signals(wr, prev, waist, biceps, chest, thigh, calf, c4, b4)

    private fun decide(s: Signals, c: CorrectionContext) = WeeklyCorrection.decide(s, c)
    private fun CorrectionReport.kcal() = changes.filterIsInstance<Change.KcalOffset>().singleOrNull()
    private fun CorrectionReport.volume() = changes.filterIsInstance<Change.Volume>()

    // =====================================================================================================
    // MASA — reguła 1: idealnie
    // =====================================================================================================

    @Test fun `R1 pozytywny - waga 0,25-0,5, talia stabilna, miesnie rosna - idealnie, bez zmian`() {
        val r = decide(sig(wr = 0.3, waist = 0.2, biceps = 0.4), ctx())
        assertEquals(VerdictKind.IDEAL, r.verdictKind)
        assertTrue(r.changes.isEmpty())
        assertTrue(1 in r.matchedRules)
        assertTrue(r.verdict, "Idealnie" in r.verdict && "+0,30" in r.verdict)
        assertTrue(r.unchanged.joinToString(), r.unchanged.any { it.startsWith("Kalorie bez zmian") })
    }

    @Test fun `R1 graniczny - 0,25 i 0,5 wlacznie, talia 0,5 wlacznie, wzrost 0,2 wlacznie`() {
        assertEquals(VerdictKind.IDEAL, decide(sig(wr = 0.25, waist = 0.5, biceps = 0.2), ctx()).verdictKind)
        assertEquals(VerdictKind.IDEAL, decide(sig(wr = 0.5, waist = -0.5, chest = 0.2), ctx()).verdictKind)
        // tuż poza granicą: wzrost 0,1 cm to jeszcze nie „rosną”, waga 0,24 poniżej zakresu
        assertFalse(decide(sig(wr = 0.3, waist = 0.2, biceps = 0.1, chest = 0.1), ctx()).verdictKind == VerdictKind.IDEAL)
        assertFalse(decide(sig(wr = 0.24, waist = 0.2, biceps = 0.4), ctx()).verdictKind == VerdictKind.IDEAL)
    }

    // =====================================================================================================
    // MASA — reguła 2: za dużo tłuszczu
    // =====================================================================================================

    @Test fun `R2 pozytywny - waga powyzej 0,5 i talia powyzej 1 cm - zmniejszam naddatek o 150, bialko bez zmian`() {
        val r = decide(sig(wr = 0.6, waist = 1.2, biceps = 0.5), ctx())
        val k = r.kcal()!!
        assertEquals(VerdictKind.CHANGES, r.verdictKind)
        assertEquals(-150, k.deltaKcal); assertEquals(125, k.newOffsetKcal)
        assertTrue(k.text, "150 kcal" in k.text && "+275 → +125" in k.text && "Białko bez zmian" in k.text)
        assertTrue(2 in r.matchedRules)
    }

    @Test fun `R2 graniczny - talia 1,0 i waga 0,5 to jeszcze nie, talia powyzej 1,5 daje wiekszy cios z zachowaniem nadwyzki`() {
        assertNull(decide(sig(wr = 0.6, waist = 1.0, biceps = 0.5), ctx()).kcal())
        assertNull(decide(sig(wr = 0.5, waist = 1.2, biceps = 0.5), ctx()).kcal())
        assertEquals(-150, decide(sig(wr = 0.6, waist = 1.5, biceps = 0.5), ctx()).kcal()!!.deltaKcal) // 1,5 nie jest > 1,5
        // > 1,5 cm: chciane −200, ale naddatek nie spada poniżej +100 → −175
        val big = decide(sig(wr = 0.6, waist = 1.6, biceps = 0.5), ctx()).kcal()!!
        assertEquals(-175, big.deltaKcal); assertEquals(100, big.newOffsetKcal)
    }

    // =====================================================================================================
    // MASA — reguła 3: stagnacja
    // =====================================================================================================

    @Test fun `R3 pozytywny - stagnacja 2 tygodnie przy dobrej adherence - plus 150 kcal i plus 2 serie dla lagujacej grupy`() {
        val r = decide(sig(wr = 0.05, prev = -0.05, waist = 0.3, biceps = 0.2, chest = 0.1), ctx(offset = 200))
        assertEquals(2, r.changes.size)
        val k = r.kcal()!!
        assertEquals(150, k.deltaKcal); assertEquals(350, k.newOffsetKcal)
        val v = r.volume().single()
        assertEquals(MuscleGroup.CHEST, v.group) // najniższy przyrost: klatka +0,1 vs biceps +0,2
        assertEquals(2, v.extraSets)
        assertTrue(3 in r.matchedRules)
    }

    @Test fun `R3 graniczny - 0,1 kg na tydzien to nie stagnacja, brak drugiego tygodnia nic nie robi, naddatek ma sufit 350`() {
        assertFalse(3 in decide(sig(wr = 0.1, prev = 0.0, waist = 0.0, biceps = 0.0), ctx(offset = 200)).matchedRules)
        val noPrev = decide(sig(wr = 0.0, prev = null, waist = 0.0, biceps = 0.0), ctx(offset = 200))
        assertFalse(3 in noPrev.matchedRules)
        // bez drugiego tygodnia nie oceniamy stagnacji — jawny werdykt „za mało danych”, nie cichy brak zmian
        assertEquals(VerdictKind.INSUFFICIENT_DATA, noPrev.verdictKind)
        assertTrue(noPrev.verdict, "drugiego tygodnia" in noPrev.verdict)
        val atCap = decide(sig(wr = 0.0, prev = 0.0, waist = 0.0, biceps = 0.0, chest = 0.1), ctx(offset = 350))
        assertNull(atCap.kcal()) // już na górnej granicy
        assertEquals(1, atCap.volume().size) // zostaje objętość
        assertTrue(atCap.advice.joinToString(), atCap.advice.any { "górnej granicy" in it })
    }

    // =====================================================================================================
    // MASA — reguła 4: tłuszcz, nie mięśnie
    // =====================================================================================================

    @Test fun `R4 pozytywny - waga i talia rosna, biceps nie - kalorie do utrzymania i porada o bialku i RIR`() {
        val r = decide(sig(wr = 0.3, waist = 0.8, biceps = 0.1), ctx())
        val k = r.kcal()!!
        assertEquals(0, k.newOffsetKcal); assertEquals(-275, k.deltaKcal)
        assertTrue(k.text, "tłuszcz, nie mięśnie" in k.text)
        assertTrue(r.advice.joinToString(), r.advice.any { "białko" in it && "RIR" in it })
    }

    @Test fun `R4 graniczny - talia dokladnie 0,5 i biceps 0,3 nie uruchamiaja, biceps 0,2 uruchamia`() {
        assertNull(decide(sig(wr = 0.3, waist = 0.5, biceps = 0.1), ctx()).kcal())
        assertNull(decide(sig(wr = 0.3, waist = 0.8, biceps = 0.3), ctx()).kcal())
        assertNull(decide(sig(wr = 0.25, waist = 0.8, biceps = 0.1), ctx()).kcal()) // waga dokładnie 0,25 to nie „rośnie” (> 0,25)
        assertEquals(0, decide(sig(wr = 0.3, waist = 0.8, biceps = 0.2), ctx()).kcal()!!.newOffsetKcal)
    }

    @Test fun `konflikt R4 kontra R2 - ostrzejsza regula 4 wygrywa, regula 2 nie dubluje zmiany`() {
        val r = decide(sig(wr = 0.6, waist = 1.2, biceps = 0.1), ctx())
        assertTrue(4 in r.matchedRules); assertFalse(2 in r.matchedRules)
        assertEquals(1, r.changes.count { it is Change.KcalOffset })
        assertEquals(0, r.kcal()!!.newOffsetKcal)
    }

    @Test fun `R4 nie tnie kalorii przy wyraznym wzroscie klatki albo uda od 0,4 cm, ponizej 0,4 nadal tnie`() {
        // waga i talia rosną, biceps stoi, ale klatka i/lub udo rosną wyraźnie — to nie sam tłuszcz
        listOf(sig(wr = 0.3, waist = 0.8, biceps = 0.1, chest = 0.4), sig(wr = 0.3, waist = 0.8, biceps = 0.1, thigh = 0.4),
            sig(wr = 0.4, waist = 0.8, biceps = 0.0, chest = 0.5, thigh = 0.4)).forEach { s ->
            val r = decide(s, ctx())
            assertNull(r.changes.joinToString { it.text }, r.kcal())
            assertFalse(4 in r.matchedRules)
        }
        // klatka i udo tylko +0,3 cm: reguła 4 działa jak dotąd (kalorie do utrzymania)
        val r4 = decide(sig(wr = 0.3, waist = 0.8, biceps = 0.1, chest = 0.3, thigh = 0.3), ctx())
        assertTrue(4 in r4.matchedRules)
        assertEquals(0, r4.kcal()!!.newOffsetKcal)
    }

    // =====================================================================================================
    // MASA — rekompozycja (mięśnie rosną przy stabilnej lub spadającej talii, waga stoi albo lekko spada)
    // =====================================================================================================

    @Test fun `rekompozycja na masie - waga stoi, talia stabilna, biceps i klatka rosna - idealnie, bez R3 i bez dokladania kalorii`() {
        // bez ochrony to byłaby „stagnacja” R3 (+150 kcal i +2 serie)
        val r = decide(sig(wr = 0.05, prev = 0.0, waist = 0.0, biceps = 0.3, chest = 0.3), ctx())
        assertEquals(VerdictKind.IDEAL, r.verdictKind)
        assertTrue(r.changes.isEmpty())
        assertFalse(3 in r.matchedRules)
        assertTrue(1 in r.matchedRules)
        assertTrue(r.verdict, r.verdict.startsWith("Rekompozycja") && "nie dokładam kalorii" in r.verdict)
        assertTrue(r.unchanged.joinToString(), r.unchanged.any { it.startsWith("Kalorie bez zmian") })
    }

    @Test fun `rekompozycja na masie - spadek talii o 0,8 cm i waga minus 0,1 kg na tydzien to nadal idealnie`() {
        val waistDown = decide(sig(wr = 0.0, prev = 0.0, waist = -0.8, biceps = 0.3, thigh = 0.3), ctx())
        assertEquals(VerdictKind.IDEAL, waistDown.verdictKind)
        assertTrue(waistDown.changes.isEmpty()); assertFalse(3 in waistDown.matchedRules)
        assertTrue(waistDown.verdict, "-0,8 cm" in waistDown.verdict)

        val weightDown = decide(sig(wr = -0.1, prev = -0.05, waist = -0.8, biceps = 0.2, chest = 0.4), ctx())
        assertEquals(VerdictKind.IDEAL, weightDown.verdictKind)
        assertTrue(weightDown.changes.isEmpty()); assertFalse(3 in weightDown.matchedRules)
        assertTrue(weightDown.verdict, "-0,10 kg/tydz." in weightDown.verdict)
    }

    @Test fun `rekompozycja na masie - granice i brak drugiego tygodnia wagi`() {
        // jeden mięsień od +0,4 cm wystarczy, gdy żaden nie spada (biceps bez pomiaru)
        assertEquals(VerdictKind.IDEAL, decide(sig(wr = 0.0, prev = 0.0, waist = 0.1, chest = 0.5), ctx()).verdictKind)
        // biceps spada: to nie rekompozycja (a klatka +0,5 wyklucza też stagnację R3) — bez zmian kalorii
        val bicepsDown = decide(sig(wr = 0.0, prev = 0.0, waist = 0.1, biceps = -0.1, chest = 0.5), ctx())
        assertFalse(bicepsDown.verdictKind == VerdictKind.IDEAL); assertNull(bicepsDown.kcal()); assertFalse(3 in bicepsDown.matchedRules)
        // talia +0,3 cm (> 0,2) albo waga 0,1 kg/tydz. (nie „stoi”) albo spadek szybszy niż 0,5 kg/tydz.: bez rekompozycji
        assertFalse(decide(sig(wr = 0.0, prev = 0.0, waist = 0.3, biceps = 0.3, chest = 0.3), ctx()).verdictKind == VerdictKind.IDEAL)
        assertFalse(decide(sig(wr = 0.1, prev = 0.0, waist = 0.0, biceps = 0.3, chest = 0.3), ctx()).verdictKind == VerdictKind.IDEAL)
        assertFalse(decide(sig(wr = -0.6, prev = -0.5, waist = -0.8, biceps = 0.3, chest = 0.3), ctx()).verdictKind == VerdictKind.IDEAL)
        assertEquals(VerdictKind.IDEAL, decide(sig(wr = -0.5, prev = -0.5, waist = -0.8, biceps = 0.3, chest = 0.3), ctx()).verdictKind)
        // bez drugiego tygodnia wagi rekompozycja nie czeka na ocenę stagnacji (brak „za mało danych”)
        val noPrev = decide(sig(wr = 0.0, prev = null, waist = 0.0, biceps = 0.3, chest = 0.3), ctx())
        assertEquals(VerdictKind.IDEAL, noPrev.verdictKind)
        assertTrue(noPrev.advice.joinToString(), noPrev.advice.none { "drugiego tygodnia" in it })
    }

    // =====================================================================================================
    // MASA — reguła 5: biceps laguje
    // =====================================================================================================

    @Test fun `R5 pozytywny - klatka plus 1 cm, biceps 0 w 4 tygodnie - plus 2 serie bicepsa i biceps na poczatku sesji`() {
        val r = decide(sig(wr = 0.3, waist = 0.2, biceps = 0.1, chest = 1.0, c4 = 1.0, b4 = 0.0), ctx())
        val v = r.volume().single { it.rule == 5 }
        assertEquals(MuscleGroup.BICEPS, v.group); assertEquals(2, v.extraSets); assertTrue(v.moveFirst)
        assertTrue(v.text, "początku sesji" in v.text && "+1,0" in v.text)
    }

    @Test fun `R5 graniczny - luka 0,9 nic, 1,5 daje 3 serie, 2,0 daje 4 serie, limit dodatkowych serii`() {
        fun gap(g: Double, extra: Map<MuscleGroup, Int> = emptyMap()) = decide(sig(wr = 0.3, waist = 0.2, biceps = 0.3, c4 = g, b4 = 0.0), ctx(extra = extra))
        assertTrue(gap(0.9).volume().isEmpty())
        assertEquals(2, gap(1.0).volume().single().extraSets)
        assertEquals(3, gap(1.5).volume().single().extraSets)
        assertEquals(4, gap(2.0).volume().single().extraSets)
        assertEquals(1, gap(2.0, mapOf(MuscleGroup.BICEPS to 3)).volume().single().extraSets) // limit 4 serii/grupa
        val capped = gap(2.0, mapOf(MuscleGroup.BICEPS to 4))
        assertTrue(capped.volume().isEmpty())
        assertTrue(capped.deferred.joinToString(), capped.deferred.any { "limit" in it.reason })
    }

    // =====================================================================================================
    // REDUKCJA — reguła 6: idealnie
    // =====================================================================================================

    private val cut = ctx(goal = Goal.CUT, offset = -400, target = 2300)

    @Test fun `R6 pozytywny - waga minus 0,25-0,5, talia spada, biceps stabilny - idealnie`() {
        val r = decide(sig(wr = -0.4, waist = -0.8, biceps = 0.0), cut)
        assertEquals(VerdictKind.IDEAL, r.verdictKind)
        assertTrue(6 in r.matchedRules); assertTrue(r.changes.isEmpty())
    }

    @Test fun `R6 graniczny - minus 0,25 i minus 0,5 wlacznie, talia minus 0,3 wlacznie, biceps minus 0,5 wlacznie`() {
        assertEquals(VerdictKind.IDEAL, decide(sig(wr = -0.25, waist = -0.3, biceps = -0.5), cut).verdictKind)
        assertEquals(VerdictKind.IDEAL, decide(sig(wr = -0.5, waist = -1.0), cut).verdictKind)
        assertFalse(decide(sig(wr = -0.4, waist = -0.2, biceps = 0.0), cut).verdictKind == VerdictKind.IDEAL) // talia spada za słabo
        assertFalse(decide(sig(wr = -0.4, waist = -0.8, biceps = -0.6), cut).verdictKind == VerdictKind.IDEAL) // biceps spada
    }

    // =====================================================================================================
    // REDUKCJA — reguła 7: deficyt za duży
    // =====================================================================================================

    @Test fun `R7 pozytywny - waga spada ponad 0,7 i miesnie tez - podnosze kalorie o 150, bialko w zakresie 2,0 do 2,4`() {
        val r = decide(sig(wr = -0.8, waist = -1.0, biceps = -0.6), cut)
        val k = r.kcal()!!
        assertEquals(150, k.deltaKcal); assertEquals(-250, k.newOffsetKcal)
        assertTrue(k.text, "2,0–2,4 g/kg" in k.text && "deficyt za duży" in k.text)
        assertEquals(200, decide(sig(wr = -1.1, biceps = -0.6), cut).kcal()!!.deltaKcal) // bardzo szybko: +200
    }

    @Test fun `R7 graniczny - dokladnie minus 0,7 nie, klatka minus 0,5 wystarczy zamiast bicepsa, po podwyzce nadal deficyt`() {
        assertNull(decide(sig(wr = -0.7, waist = -1.0, biceps = -0.6), cut).kcal())
        assertEquals(150, decide(sig(wr = -0.71, waist = -1.0, biceps = 0.0, chest = -0.5), cut).kcal()!!.deltaKcal)
        // deficyt −150 + 200 = +50 byłoby nadwyżką — sufit −100 (nadal deficyt)
        val r = decide(sig(wr = -1.1, biceps = -0.6), cut.copy(currentKcalOffset = -150))
        assertEquals(-100, r.kcal()!!.newOffsetKcal); assertEquals(50, r.kcal()!!.deltaKcal)
    }

    // =====================================================================================================
    // REDUKCJA — reguła 8: stagnacja
    // =====================================================================================================

    @Test fun `R8 pozytywny - waga i talia stoja 2 tygodnie - pogłebiam deficyt o 150`() {
        val r = decide(sig(wr = 0.0, prev = 0.05, waist = 0.1), cut.copy(currentKcalOffset = -300))
        val k = r.kcal()!!
        assertEquals(-150, k.deltaKcal); assertEquals(-450, k.newOffsetKcal)
        assertTrue(8 in r.matchedRules)
    }

    @Test fun `R8 graniczny - 0,1 kg to nie stagnacja, deficyt ma sufit minus 500, a przy suficie i adherence 80 procent - plus 2000 krokow`() {
        assertFalse(8 in decide(sig(wr = -0.1, prev = 0.0, waist = 0.0), cut).matchedRules)
        val partial = decide(sig(wr = 0.0, prev = 0.0, waist = 0.0), cut.copy(currentKcalOffset = -450))
        assertEquals(-50, partial.kcal()!!.deltaKcal) // do sufitu −500
        val atCap = ctx(goal = Goal.CUT, offset = -500, target = 2200, diet = Adherence(17, 20)) // 85%
        val steps = decide(sig(wr = 0.0, prev = 0.0, waist = 0.0), atCap).changes.single() as Change.StepsAdvice
        assertEquals(2000, steps.extraSteps); assertTrue(steps.text, "2000 kroków" in steps.text)
        // adherence 75%: ≥ 70% (zmiany dozwolone), ale < 80% (kroki nie) → odłożone z powodem
        val r75 = decide(sig(wr = 0.0, prev = 0.0, waist = 0.0), ctx(goal = Goal.CUT, offset = -500, target = 2200, diet = Adherence(15, 20)))
        assertTrue(r75.changes.isEmpty()); assertTrue(r75.deferred.joinToString(), r75.deferred.any { "80%" in it.reason })
    }

    // =====================================================================================================
    // REDUKCJA — reguła 9: ochrona mięśni
    // =====================================================================================================

    @Test fun `R9 pozytywny - waga i talia spadaja, ale sila spada - nie tne dalej, plus 2 serie dla slabszej grupy, porada o snie`() {
        val r = decide(sig(wr = -0.4, waist = -0.6, biceps = 0.0), cut.copy(strengthChangePct = -0.06, weakestGroup = MuscleGroup.CHEST))
        val v = r.volume().single()
        assertEquals(MuscleGroup.CHEST, v.group); assertEquals(2, v.extraSets)
        assertNull(r.kcal()) // deficytu nie pogłębiamy
        assertTrue(9 in r.matchedRules)
        assertFalse(r.verdictKind == VerdictKind.IDEAL) // regula 9 przesłania „idealnie”
        assertTrue(r.advice.joinToString(), r.advice.any { "sen" in it })
    }

    @Test fun `R9 graniczny - sila minus 5 procent wlacznie, minus 4 nie, waga minus 0,1 i talia minus 0,3 wlacznie`() {
        fun go(sc: Double, wr: Double = -0.4, waist: Double = -0.6) =
            decide(sig(wr = wr, waist = waist, biceps = 0.0), cut.copy(strengthChangePct = sc, weakestGroup = MuscleGroup.BACK))
        assertTrue(9 in go(-0.05).matchedRules)
        assertFalse(9 in go(-0.04).matchedRules)
        assertTrue(9 in go(-0.06, wr = -0.1, waist = -0.3).matchedRules)
        assertFalse(9 in go(-0.06, wr = -0.05).matchedRules)
        assertFalse(9 in go(-0.06, waist = -0.2).matchedRules)
    }

    // =====================================================================================================
    // BEZPIECZEŃSTWO
    // =====================================================================================================

    @Test fun `bezpieczenstwo - HRV spada 2 tygodnie z rzedu i sen ponizej 6 h - deload zamiast progresji (nawet gdy reguly proponuja zmiany)`() {
        val r = decide(sig(wr = 0.6, waist = 1.2, biceps = 0.5), ctx(hrv = listOf(45.0, 48.0, 52.0), sleep = 5.5))
        assertEquals(VerdictKind.DELOAD, r.verdictKind)
        assertTrue(r.changes.single() is Change.Deload)
        assertTrue(r.changes.single().text, "45,0" in r.changes.single().text && "5,5 h" in r.changes.single().text)
    }

    @Test fun `bezpieczenstwo - granice deloadu - sen 6,0 h to nie, spadek 2,9 procent to nie, brak snu daje prosbe o dane`() {
        assertFalse(decide(sig(), ctx(hrv = listOf(45.0, 48.0, 52.0), sleep = 6.0)).verdictKind == VerdictKind.DELOAD)
        assertFalse(decide(sig(), ctx(hrv = listOf(48.5, 50.0, 51.5), sleep = 5.0)).verdictKind == VerdictKind.DELOAD) // −3,0% i −2,9%: drugi poniżej progu
        assertTrue(decide(sig(), ctx(hrv = listOf(48.0, 50.0, 52.0), sleep = 5.9)).verdictKind == VerdictKind.DELOAD) // −4,0% i −3,8%
        val noSleep = decide(sig(wr = 0.3, waist = 0.2, biceps = 0.4), ctx(hrv = listOf(45.0, 48.0, 52.0), sleep = null))
        assertFalse(noSleep.verdictKind == VerdictKind.DELOAD)
        assertTrue(noSleep.advice.joinToString(), noSleep.advice.any { "sen codziennie na ekranie Dziś" in it })
        assertFalse(decide(sig(), ctx(hrv = listOf(45.0, null, 52.0), sleep = 5.0)).verdictKind == VerdictKind.DELOAD)
    }

    @Test fun `bezpieczenstwo - deload ma pierwszenstwo nawet przed brakiem danych wagi i przed celem utrzymanie`() {
        assertEquals(VerdictKind.DELOAD, decide(Signals(), ctx(hrv = listOf(45.0, 48.0, 52.0), sleep = 5.0)).verdictKind)
        assertEquals(VerdictKind.DELOAD, decide(sig(), ctx(goal = Goal.MAINTAIN, hrv = listOf(45.0, 48.0, 52.0), sleep = 5.0)).verdictKind)
    }

    @Test fun `brak danych wagi - za malo danych, zadnej zmiany, jawny komunikat`() {
        val r = decide(Signals(), ctx())
        assertEquals(VerdictKind.INSUFFICIENT_DATA, r.verdictKind)
        assertTrue(r.changes.isEmpty())
        assertTrue(r.verdict, "Za mało danych" in r.verdict && "3 pomiary wagi" in r.verdict)
        assertTrue(r.trends.joinToString(), r.trends.any { "Waga: za mało pomiarów" in it })
    }

    @Test fun `brak trendu talii - reguly z talia pominiete i werdykt za malo danych, a nie cichy brak zmian`() {
        val r = decide(sig(wr = 0.6, waist = null, biceps = 0.5), ctx())
        assertEquals(VerdictKind.INSUFFICIENT_DATA, r.verdictKind)
        assertTrue(r.verdict, "talii" in r.verdict)
        assertTrue(r.changes.isEmpty())
    }

    @Test fun `obwody - jeden tydzien to szum, dwa tygodnie to trend (przez SignalsBuilder)`() {
        fun m(day: String, w: Double) = com.bioos.domain.body.BodyMeasurement(day, 0, mapOf(com.bioos.domain.body.Site.WAIST to com.bioos.domain.body.Reading(w, w)))
        assertNull(SignalsBuilder.build("2026-03-30", emptyList(), listOf(m("2026-03-23", 84.0), m("2026-03-30", 85.5))).waist2w)
        assertEquals(1.5, SignalsBuilder.build("2026-03-30", emptyList(), listOf(m("2026-03-16", 84.0), m("2026-03-30", 85.5))).waist2w!!, 1e-9)
    }

    @Test fun `adherence 70 procent - granica - 69 procent blokuje zmiany kalorii, 70 procent przepuszcza`() {
        val signals = sig(wr = 0.6, waist = 1.2, biceps = 0.5)
        val low = decide(signals, ctx(diet = Adherence(69, 100)))
        assertEquals(VerdictKind.ADHERENCE_FIRST, low.verdictKind)
        assertTrue(low.changes.isEmpty())
        assertTrue(low.deferred.joinToString(), low.deferred.any { "adherence diety" in it.reason })
        assertTrue(low.advice.joinToString(), low.advice.any { "69%" in it && "70%" in it })
        val ok = decide(signals, ctx(diet = Adherence(70, 100)))
        assertEquals(VerdictKind.CHANGES, ok.verdictKind)
    }

    @Test fun `adherence - dieta i trening ponizej 70 procent - najpierw adherence i zero zmian bez liczenia regul`() {
        val r = decide(sig(wr = 0.6, waist = 1.2, biceps = 0.5), ctx(diet = Adherence(3, 7), training = Adherence(1, 3)))
        assertEquals(VerdictKind.ADHERENCE_FIRST, r.verdictKind)
        assertTrue(r.changes.isEmpty()); assertTrue(r.matchedRules.isEmpty())
        assertTrue(r.verdict, "Najpierw adherence" in r.verdict)
    }

    @Test fun `adherence - brak danych o diecie traktowany jak niewiarygodny, nie jak zaliczony`() {
        val r = decide(sig(wr = 0.6, waist = 1.2, biceps = 0.5), ctx(diet = null))
        assertTrue(r.changes.isEmpty())
        assertTrue(r.advice.joinToString(), r.advice.any { "brak danych o adherence" in it })
    }

    @Test fun `adherence treningu blokuje tylko objetosc, kalorie przechodza`() {
        // R4 (kalorie) + R5 (biceps odstaje w 4 tyg.: c4/b4). Klatka w oknie 2–4 tyg. +0,3 cm, czyli poniżej progu ochrony R4 (≥ 0,4 cm), żeby R4 nadal dawała zmianę kcal.
        val r = decide(sig(wr = 0.3, waist = 0.8, biceps = 0.1, chest = 0.3, c4 = 1.2, b4 = 0.0), ctx(training = Adherence(1, 3)))
        assertEquals(1, r.changes.size)
        assertTrue(r.changes.single() is Change.KcalOffset)
        assertTrue(r.deferred.joinToString(), r.deferred.any { "adherence treningu" in it.reason })
    }

    @Test fun `kalorie maks raz na 7 dni - zmiana kcal odlozona, objetosc nadal dozwolona`() {
        val blocked = decide(sig(wr = 0.6, waist = 1.2, biceps = 0.5), ctx(allowed = false))
        assertEquals(VerdictKind.NO_CHANGE, blocked.verdictKind)
        assertTrue(blocked.changes.isEmpty())
        assertTrue(blocked.deferred.single().reason, "7 dni" in blocked.deferred.single().reason)
        assertTrue(blocked.verdict, "niedawno" in blocked.verdict)

        val mixed = decide(sig(wr = 0.3, waist = 0.8, biceps = 0.1, chest = 1.2, c4 = 1.2, b4 = 0.0), ctx(allowed = false))
        assertTrue(mixed.changes.single() is Change.Volume) // objętość przechodzi, kcal czeka
    }

    @Test fun `dolna granica kalorii - nie zejdziemy ponizej 1800 kcal`() {
        val signals = sig(wr = 0.6, waist = 1.2, biceps = 0.5)
        assertEquals(-50, decide(signals, ctx(target = 1850)).kcal()!!.deltaKcal) // zostaje tylko 50 kcal do granicy
        val atFloor = decide(signals, ctx(target = 1800))
        assertNull(atFloor.kcal())
        assertTrue(atFloor.deferred.joinToString(), atFloor.deferred.any { "1800" in it.reason })
    }

    @Test fun `max 2 zmiany naraz - trzecia odlozona z powodem, kolejnosc wg waznosci`() {
        val r = decide(sig(wr = 0.0, prev = 0.0, waist = 0.0, biceps = 0.0, chest = 0.1, c4 = 1.2, b4 = 0.1), ctx(offset = 200))
        assertEquals(2, r.changes.size)
        assertTrue(r.changes[0] is Change.KcalOffset)
        assertEquals(5, (r.changes[1] as Change.Volume).rule) // R5 (biceps) ważniejszy niż ogólny „lagujący” z R3
        assertTrue(r.deferred.joinToString(), r.deferred.any { "maks. 2 zmiany" in it.reason })
    }

    @Test fun `konflikt bezpieczenstwo kontra reguly - deload wygrywa z reguly 2, adherence wygrywa z reguly 2`() {
        val signals = sig(wr = 0.6, waist = 1.2, biceps = 0.5)
        assertEquals(VerdictKind.DELOAD, decide(signals, ctx(hrv = listOf(45.0, 48.0, 52.0), sleep = 5.0)).verdictKind)
        assertEquals(VerdictKind.ADHERENCE_FIRST, decide(signals, ctx(diet = Adherence(2, 7))).verdictKind)
    }

    @Test fun `brak sygnalu - bez zmian z jasnym uzasadnieniem i lista co zostaje`() {
        val r = decide(sig(wr = 0.15, waist = 0.2, biceps = 0.1), ctx())
        assertEquals(VerdictKind.NO_CHANGE, r.verdictKind)
        assertTrue(r.changes.isEmpty())
        assertTrue(r.unchanged.size >= 3)
        assertTrue(r.unchanged.last().contains("Białko i makro bez zmian"))
    }

    @Test fun `zmiana kcal nigdy nie odwraca kierunku ani nie zamienia nadwyzki w deficyt`() {
        // R2 przy naddatku już poniżej minimum: nie robimy „zmniejszenia”, które by naddatek podniosło
        assertNull(decide(sig(wr = 0.6, waist = 1.2, biceps = 0.5), ctx(offset = 50)).kcal())
        // R4 przy deficycie (cel masa, ale offset ujemny): nic do zmiany
        assertNull(decide(sig(wr = 0.3, waist = 0.8, biceps = 0.1), ctx(offset = -50)).kcal())
    }

    @Test fun `C18 - stagnacja R3 nie doklada serii grupie nieobecnej w planie np czworoglowym przy blokadzie kolan`() {
        // Udo ma najmniejszy przyrost (-0,2 cm), ale QUADS nie ma w plannedGroups -> wybiera kolejną grupę z planu (CHEST +0,1 cm)
        val withoutQuads = ctx(offset = 200).copy(plannedGroups = MuscleGroup.entries.toSet() - MuscleGroup.QUADS)
        val r = decide(sig(wr = 0.0, prev = 0.0, waist = 0.0, biceps = 0.2, chest = 0.1, thigh = -0.2), withoutQuads)
        val v = r.volume().single()
        assertEquals(MuscleGroup.CHEST, v.group)
    }

    @Test fun `etap 1 - tempo zmiany wagi w procentach masy ciala oraz ostrzezenie talia do wzrostu WHtR powyzej 0,50`() {
        val s = Signals(
            weightRate = 0.4,
            waist2w = 0.2,
            bicepsDelta = 0.3,
            currentWeightKg = 80.0,
            currentWaistCm = 92.0,
            heightCm = 180
        )
        assertEquals(0.5, s.weightRatePct!!, 1e-6)
        assertEquals(0.511, s.waistToHeightRatio!!, 1e-6)
        val r = decide(s, ctx())
        assertTrue(r.trends.joinToString(), r.trends.any { "+0,50% masy/tydz." in it })
        assertTrue(r.trends.joinToString(), r.trends.any { "WHtR): 0,51" in it })
        assertTrue(r.advice.joinToString(), r.advice.any { "Stosunek talii do wzrostu wynosi 0,51" in it })
    }
}
