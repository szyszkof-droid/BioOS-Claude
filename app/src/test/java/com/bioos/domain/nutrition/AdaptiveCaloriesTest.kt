package com.bioos.domain.nutrition

import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.UserProfile
import com.bioos.domain.profile.validProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Profil bazowy: 30 lat, 180 cm, 80 kg, masa (tempo 0,25) → wzór: BMR 1780 × 1,35 = 2403 kcal,
 * start (wzór + korekta dla masy +300) = 2703 kcal, naddatek z tempa = 275 kcal.
 */
class AdaptiveCaloriesTest {

    private val today = "2026-11-16"
    private fun day(offset: Int) = DayKeys.plusDays(today, offset.toLong())

    private fun flatWeights(from: Int, to: Int, kg: Float = 80f) = (from..to).map { WeightEntry(day(it), kg) }
    private fun intake(from: Int, to: Int, kcal: Int) = (from..to).map { DayIntake(day(it), kcal) }

    /** 21 dni wagi (dziś i 20 wstecz) i 14 pełnych dni jedzenia (do wczoraj) — komplet danych. */
    private fun fullWeights(kg: Float = 80f) = flatWeights(-20, 0, kg)
    private fun fullIntake(kcal: Int = 2800) = intake(-14, -1, kcal)

    private fun decide(
        profile: UserProfile = validProfile(),
        weights: List<WeightEntry> = fullWeights(),
        intake: List<DayIntake> = fullIntake(),
        state: CalorieTargetState? = null,
        override: Int? = null,
        params: AdaptiveParams = AdaptiveParams()
    ) = AdaptiveCalories.evaluate(AdaptiveCalories.Input(profile, today, weights, intake, state, override, params))

    private fun CalorieDecision.text() = explanation.joinToString("\n")

    // ---------- za mało danych ----------

    @Test fun `brak danych - cel z wzoru i komunikat za malo danych`() {
        val d = decide(weights = emptyList(), intake = emptyList())
        assertEquals(CalorieMode.FORMULA, d.mode)
        assertNull(d.targetKcal)
        assertNull(d.newState)
        assertEquals(2403, d.maintenanceKcal)
        assertTrue(d.text(), d.explanation[0].startsWith("Za mało danych"))
        assertTrue(d.text(), "waga: 0 z 14" in d.text() && "jedzenie: 0 z 10" in d.text())
    }

    @Test fun `13 dni wagi to za malo, 14 wystarcza`() {
        val tooFew = decide(weights = flatWeights(-12, 0))
        assertEquals(CalorieMode.FORMULA, tooFew.mode)
        assertTrue(tooFew.text(), "waga: 13 z 14" in tooFew.text())

        val enough = decide(weights = flatWeights(-13, 0))
        assertEquals(CalorieMode.ADAPTIVE, enough.mode)
    }

    @Test fun `14 wpisow wagi ale bez trendu (pusty poprzedni tydzien) to za malo danych`() {
        val gap = flatWeights(-20, -14) + flatWeights(-6, 0) // 14 wpisów, w oknie -13..-7 zero
        val d = decide(weights = gap)
        assertEquals(CalorieMode.FORMULA, d.mode)
        assertTrue(d.text(), "do trendu trzeba min. 3 pomiarów" in d.text())
    }

    @Test fun `9 dni jedzenia to za malo, 10 wystarcza (71 procent)`() {
        val nine = decide(intake = intake(-9, -1, 2800))
        assertEquals(CalorieMode.FORMULA, nine.mode)
        assertTrue(nine.text(), "jedzenie: 9 z 10" in nine.text())

        val ten = decide(intake = intake(-10, -1, 2800))
        assertEquals(CalorieMode.ADAPTIVE, ten.mode)
    }

    @Test fun `adherence ponizej 70 procent - nic sie nie zmienia, nawet gdy dni jest 10 lub wiecej`() {
        // okno 20 dni, zalogowane 13 (65%) — liczba dni (13) przekracza minimum 10, ale adherence jest za niskie
        val params = AdaptiveParams(intakeWindowDays = 20)
        val d = decide(intake = intake(-20, -8, 2800), params = params)
        assertEquals(CalorieMode.FORMULA, d.mode)
        assertTrue(d.text(), "wymagane min. 70%" in d.text())
        assertNull(d.newState)
    }

    @Test fun `dni ponizej 1000 kcal to niekompletne logowanie i nie licza sie do srednich`() {
        val partial = intake(-14, -10, 600) + intake(-9, -1, 2800) // 5 dni "śniadanie", 9 pełnych dni
        val d = decide(intake = partial)
        assertEquals(CalorieMode.FORMULA, d.mode)
        assertTrue(d.text(), "jedzenie: 9 z 10" in d.text())
    }

    @Test fun `dzisiejszy niepelny dzien jedzenia jest ignorowany`() {
        val base = decide()
        val withToday = decide(intake = fullIntake() + DayIntake(today, 200))
        assertEquals(base.targetKcal, withToday.targetKcal)
        assertEquals(base.maintenanceKcal, withToday.maintenanceKcal)
    }

    @Test fun `wpisy wagi spoza okna 21 dni sa ignorowane`() {
        val old = flatWeights(-60, -30)
        val d = decide(weights = old + flatWeights(-12, 0)) // w oknie tylko 13 dni
        assertEquals(CalorieMode.FORMULA, d.mode)
    }

    // ---------- skok wagi z wody ----------

    @Test fun `jednodniowy skok wagi z wody nie zmienia wyniku`() {
        val baseline = decide()
        val spike = fullWeights().map { if (it.dayKey == day(-3)) it.copy(weightKg = 82.5f) else it }
        val withSpike = decide(weights = spike)
        assertEquals(baseline.maintenanceKcal, withSpike.maintenanceKcal)
        assertEquals(baseline.targetKcal, withSpike.targetKcal)
        assertTrue(withSpike.text(), "80,0 → 80,0 kg" in withSpike.text())
    }

    @Test fun `removeWaterSpikes - granica 1,5 kg i brak sasiadow`() {
        val base = flatWeights(-5, 0)
        val atLimit = base.map { if (it.dayKey == day(-2)) it.copy(weightKg = 81.5f) else it }
        assertEquals(6, AdaptiveCalories.removeWaterSpikes(atLimit, 1.5f).size)          // dokładnie 1,5 kg zostaje
        val over = base.map { if (it.dayKey == day(-2)) it.copy(weightKg = 81.6f) else it }
        assertEquals(5, AdaptiveCalories.removeWaterSpikes(over, 1.5f).size)             // > 1,5 kg wypada
        val lonely = listOf(WeightEntry(day(0), 90f), WeightEntry(day(-1), 80f))
        assertEquals(2, AdaptiveCalories.removeWaterSpikes(lonely, 1.5f).size)           // mniej niż 3 sąsiadów: nie oceniamy
    }

    @Test fun `removeWaterSpikes - po 2-dniowym skoku wody dzien powrotu do bazy zostaje, a oba dni skoku wypadaja`() {
        // rzadkie pomiary: dzień powrotu (−5) ma w ±3 dniach tylko 3 sąsiadów (−8, −7, −6), z czego 2 to skok — mediana 82,0 wyrzucała go jako „skok”;
        // przy < 4 sąsiadach okno poszerza się do ±5 dni (−10 … 0) i mediana wraca do 80,0
        val weights = listOf(
            WeightEntry(day(-12), 80.0f), WeightEntry(day(-10), 80.0f), WeightEntry(day(-8), 80.0f),
            WeightEntry(day(-7), 82.0f), WeightEntry(day(-6), 82.0f),  // 2 dni wody (+2,0 kg)
            WeightEntry(day(-5), 80.0f),                                 // powrót do bazy
            WeightEntry(day(-1), 80.0f), WeightEntry(day(0), 80.0f)
        )
        val kept = AdaptiveCalories.removeWaterSpikes(weights, 1.5f).map { it.dayKey }
        assertEquals(listOf(day(-12), day(-10), day(-8), day(-5), day(-1), day(0)), kept)
        assertTrue(day(-5) in kept)
        assertFalse(day(-7) in kept || day(-6) in kept)
    }

    @Test fun `trwala zmiana wagi nie jest traktowana jak woda`() {
        // 80 kg przez tydzień, potem stałe 81,2 kg: bez wpisów odstających
        val weights = flatWeights(-20, -7, 80f) + flatWeights(-6, 0, 81.2f)
        assertEquals(weights.size, AdaptiveCalories.removeWaterSpikes(weights, 1.5f).size)
    }

    // ---------- wzór a dane ----------

    @Test fun `plaska waga i 2800 kcal to TDEE 2800, mieszanka 90 do 10, zmiana ograniczona do +250`() {
        val d = decide()
        assertEquals(CalorieMode.ADAPTIVE, d.mode)
        assertEquals(2760, d.maintenanceKcal)          // 0,9 × 2800 + 0,1 × 2403
        assertEquals(2953, d.targetKcal)               // 2703 + 250 (propozycja 2760 + 275 = 3035)
        assertEquals(CalorieTargetState(2953, today, Goal.MASS, 2703), d.newState)
        val t = d.text()
        assertTrue(t, "Średnie spożycie: 2800 kcal/dzień (zalogowane 14 z 14 dni)" in t)
        assertTrue(t, "TDEE z danych: 2800 kcal, ze wzoru: 2403 kcal; mieszam 90% dane / 10% wzór → 2760 kcal" in t)
        assertTrue(t, "Zmieniam cel kcal: 2703 → 2953" in t && "±250" in t && "docelowo 3035" in t)
    }

    @Test fun `rosnaca waga obniza szacunek TDEE i ciagnie cel w dol, ale najwyzej o 250`() {
        val rising = flatWeights(-20, -7, 80.0f) + flatWeights(-6, 0, 80.7f) // +0,7 kg/tydz. = 770 kcal/dzień nadwyżki
        val d = decide(weights = rising)
        // TDEE z danych = 2800 − 770 = 2030; maint = 0,9×2030 + 0,1×2403 = 2067; +275 = 2342; start 2703 → −250
        assertEquals(2067, d.maintenanceKcal)
        assertEquals(2453, d.targetKcal)
        assertTrue(d.text(), "+0,7 kg/tydz." in d.text())
    }

    @Test fun `mala roznica miesci sie w limicie i nie jest przycinana`() {
        val d = decide(intake = fullIntake(2600)) // maint 2580, +275 = 2855, start 2703 → +152
        assertEquals(2855, d.targetKcal)
        assertTrue(d.text(), "Zmieniam cel kcal: 2703 → 2855 (+152 kcal)." in d.text())
    }

    @Test fun `im mniej danych tym mocniej wzor - minimum danych daje 67 procent danych`() {
        // 14 dni wagi (14/21) i 10 dni jedzenia (10/14): waga danych = min(0,714; 0,667) = 2/3
        val d = decide(weights = flatWeights(-13, 0), intake = intake(-10, -1, 2800))
        assertEquals(2668, d.maintenanceKcal) // 2/3 × 2800 + 1/3 × 2403
        assertTrue(d.text(), "67% dane / 33% wzór" in d.text())
    }

    @Test fun `TDEE z danych poza rozsadnym zakresem wzgledem wzoru jest przyciete`() {
        val d = decide(intake = fullIntake(9000)) // błąd logowania: 9000 kcal/dzień przy płaskiej wadze
        assertTrue(d.text(), "przycięte do rozsądnego zakresu" in d.text())
        assertTrue(d.targetKcal!! <= 2703 + 250)
    }

    // ---------- limity zmian ----------

    @Test fun `zmiana celu najwyzej raz na 7 dni - w dniach blokady cel stoi i jest wyjasnienie`() {
        val applied = CalorieTargetState(2953, day(-3), Goal.MASS, 2703)
        val d = decide(state = applied)
        assertEquals(2953, d.targetKcal)
        assertNull(d.newState)
        assertTrue(d.text(), "zmieniony 3 dni temu (z 2703 kcal, +250 kcal)" in d.text())
        assertTrue(d.text(), "kolejna możliwa za 4 dni" in d.text())
    }

    // ---------- B06: zablokowany cel respektuje aktualne granice profilu ----------

    @Test fun `B06 - zablokowany cel ponizej aktualnej dolnej granicy jest podniesiony, data zmiany i blokada zostaja`() {
        val params = AdaptiveParams(floorKcal = 2040) // np. po zmianie profilu dolna granica wzrosła
        val locked = CalorieTargetState(1900, day(-1), Goal.MASS, 1800)
        val d = decide(state = locked, params = params)
        assertEquals(CalorieMode.ADAPTIVE, d.mode)
        assertEquals(2040, d.targetKcal)
        assertEquals(CalorieTargetState(2040, day(-1), Goal.MASS, 1900), d.newState) // changedOnDayKey bez zmian
        assertTrue(d.text(), "poniżej aktualnej dolnej granicy bezpieczeństwa (2040 kcal" in d.text())
        assertTrue(d.text(), "kolejna możliwa za 6 dni" in d.text())

        // następna ocena na zapisanym stanie: nadal blokada (dzień od zmiany ten sam), cel w granicach — nic nie zapisujemy
        val next = decide(state = d.newState, params = params)
        assertEquals(2040, next.targetKcal)
        assertNull(next.newState)
    }

    @Test fun `B06 - zablokowany cel powyzej gornej granicy jest obnizony, a cel w granicach zostaje bez zapisu`() {
        val locked = CalorieTargetState(2953, day(-2), Goal.MASS, 2703)
        val d = decide(state = locked, params = AdaptiveParams(ceilingKcal = 2900))
        assertEquals(2900, d.targetKcal)
        assertEquals(CalorieTargetState(2900, day(-2), Goal.MASS, 2953), d.newState)
        assertTrue(d.text(), "przekracza górną granicę 2900 kcal" in d.text())

        val inside = decide(state = locked) // domyślne granice: 2953 mieści się — zachowanie bez zmian
        assertEquals(2953, inside.targetKcal)
        assertNull(inside.newState)
    }

    @Test fun `blokada konczy sie po 7 dniach - granica 6 i 7`() {
        val sixDays = decide(state = CalorieTargetState(2953, day(-6), Goal.MASS, 2703))
        assertNull(sixDays.newState)
        assertEquals(2953, sixDays.targetKcal)
        assertTrue(sixDays.text(), "za 1 dzień" in sixDays.text())

        val sevenDays = decide(state = CalorieTargetState(2953, day(-7), Goal.MASS, 2703))
        assertEquals(3035, sevenDays.targetKcal) // +82, w limicie
        assertEquals(CalorieTargetState(3035, today, Goal.MASS, 2953), sevenDays.newState)
    }

    @Test fun `ponowna ocena tego samego dnia po zapisie stanu niczego nie zmienia (idempotencja)`() {
        val first = decide()
        val second = decide(state = first.newState)
        assertEquals(first.targetKcal, second.targetKcal)
        assertNull(second.newState)
    }

    @Test fun `bez zmiany gdy propozycja rowna sie obecnemu celowi - nie zapisujemy stanu`() {
        val applied = CalorieTargetState(3035, day(-10), Goal.MASS, 2953)
        val d = decide(state = applied)
        assertEquals(3035, d.targetKcal)
        assertNull(d.newState)
        assertTrue(d.text(), "Cel kcal bez zmian: 3035 kcal" in d.text())
    }

    // ---------- granice bezpieczeństwa ----------

    @Test fun `dolna granica 1800 - nawet gdy dane i deficyt daja mniej`() {
        val cut = validProfile().copy(goal = Goal.CUT, weightKg = 70f, targetWeightKg = 65f, paceKgPerWeek = 0.5f)
        val d = decide(profile = cut, weights = fullWeights(70f), intake = fullIntake(1500))
        // wzór 2268, dane 1500 (przycięte do 0,7 × 2268 = 1588), deficyt −500 → ok. 1156 → podniesione do 1800
        assertEquals(1800, d.targetKcal)
        assertTrue(d.text(), "Dolna granica bezpieczeństwa to 1800 kcal" in d.text())
        assertTrue(d.targetKcal!! >= AdaptiveParams().floorFor(cut.sex))
    }

    @Test fun `dolna granica jest parametrem`() {
        val cut = validProfile().copy(goal = Goal.CUT, weightKg = 70f, targetWeightKg = 65f, paceKgPerWeek = 0.5f)
        val d = decide(profile = cut, weights = fullWeights(70f), intake = fullIntake(1500), params = AdaptiveParams(floorKcal = 2000))
        assertEquals(2000, d.targetKcal)
    }

    @Test fun `gorna granica`() {
        val applied = CalorieTargetState(2900, day(-10), Goal.MASS, 2800)
        val d = decide(state = applied, params = AdaptiveParams(ceilingKcal = 3000))
        assertEquals(3000, d.targetKcal)
        assertTrue(d.text(), "Górna granica to 3000 kcal" in d.text())
    }

    // ---------- cele: masa / redukcja / utrzymanie ----------

    @Test fun `naddatek i deficyt z tempa w granicach 200-350 i 300-500`() {
        fun mass(pace: Float) = AdaptiveCalories.goalOffsetKcal(validProfile().copy(goal = Goal.MASS, paceKgPerWeek = pace))
        fun cut(pace: Float) = AdaptiveCalories.goalOffsetKcal(validProfile().copy(goal = Goal.CUT, paceKgPerWeek = pace))
        assertEquals(200, mass(0.1f))   // 110 → minimum 200
        assertEquals(275, mass(0.25f))
        assertEquals(350, mass(0.5f))   // 550 → maksimum 350
        assertEquals(-300, cut(0.1f))   // 110 → minimum 300
        assertEquals(-330, cut(0.3f))
        assertEquals(-500, cut(0.7f))   // 770 → maksimum 500
        assertEquals(0, AdaptiveCalories.goalOffsetKcal(validProfile().copy(goal = Goal.MAINTAIN, paceKgPerWeek = 0f)))
    }

    @Test fun `utrzymanie to TDEE bez naddatku`() {
        val m = validProfile().copy(goal = Goal.MAINTAIN, paceKgPerWeek = 0f, targetWeightKg = null)
        val d = decide(profile = m)
        assertEquals(2760, d.maintenanceKcal)
        assertEquals(2653, d.targetKcal) // start 2403, propozycja 2760 → +250
    }

    @Test fun `zmiana celu w profilu zdejmuje blokade 7 dni, ale zmiana nadal jest maly krok`() {
        val massState = CalorieTargetState(2953, day(-2), Goal.MASS, 2703) // 2 dni temu, normalnie blokada
        val cut = validProfile().copy(goal = Goal.CUT, targetWeightKg = 70f, paceKgPerWeek = 0.5f)
        val d = decide(profile = cut, state = massState)
        // maint 2760, deficyt −500 → 2260; od 2953 w dół o max 250 → 2703
        assertEquals(2703, d.targetKcal)
        assertEquals(CalorieTargetState(2703, today, Goal.CUT, 2953), d.newState)
        assertTrue(d.text(), "Zmienił się cel żywieniowy (Masa → Redukcja)" in d.text())
    }

    @Test fun `zmiana celu bez zmiany kcal tylko aktualizuje cel w stanie`() {
        // stan = redukcja 2260, profil przestawiony na utrzymanie ... propozycja 2760 daleko, więc test na zgodną wartość:
        val cut = validProfile().copy(goal = Goal.CUT, targetWeightKg = 70f, paceKgPerWeek = 0.5f)
        val state = CalorieTargetState(2260, day(-20), Goal.MASS, 2000) // stary cel MASS, ale kcal = propozycja dla redukcji
        val d = decide(profile = cut, state = state)
        assertEquals(2260, d.targetKcal)
        assertNotNull(d.newState)
        assertEquals(Goal.CUT, d.newState!!.goal)
        assertEquals(day(-20), d.newState!!.changedOnDayKey) // kcal bez zmian, więc data ostatniej zmiany stoi
    }

    @Test fun `zmiana celu przy za malej ilosci danych daje wzor i nie rusza stanu`() {
        val cut = validProfile().copy(goal = Goal.CUT, targetWeightKg = 70f, paceKgPerWeek = 0.5f)
        val d = decide(profile = cut, weights = emptyList(), state = CalorieTargetState(2953, day(-2), Goal.MASS, 2703))
        assertEquals(CalorieMode.FORMULA, d.mode)
        assertNull(d.newState)
    }

    @Test fun `reczna korekta uzytkownika zastepuje naddatek z tempa i jest nazwana w wyjasnieniu`() {
        val d = decide(override = 100)
        // start: wzór 2403 + 100 = 2503; propozycja 2760 + 100 = 2860 → +250 = 2753
        assertEquals(2753, d.targetKcal)
        assertTrue(d.text(), "Twoja ręczna korekta: +100 kcal → 2860 kcal" in d.text())
    }

    @Test fun `tryb adaptacyjny mowi, ze kroki sa juz w TDEE`() =
        assertTrue(decide().text(), "Kroki są już w zmierzonym TDEE" in decide().text())

    @Test fun `forToday - tryb adaptacyjny uzywa celu z decyzji, tryb wzoru liczy z krokami`() {
        val p = validProfile()
        val adaptive = decide()
        val a = DailyTargets.forToday(p, adaptive, stepsToday = 9000, userOverrideKcal = null)
        assertEquals(2953, a.kcal) // kroki NIE dodają kalorii w trybie adaptacyjnym
        assertEquals(160, a.proteinG)
        assertEquals(80, a.fatG)
        assertEquals((2953 - 160 * 4 - 80 * 9) / 4, a.carbsG)

        val formula = decide(weights = emptyList())
        assertEquals(DailyTargets.today(p, 9000, null), DailyTargets.forToday(p, formula, 9000, null))
        assertEquals(DailyTargets.today(p, 9000, null), DailyTargets.forToday(p, null, 9000, null))
    }

    @Test fun `srednia wagi z ostatnich dni`() {
        val w = listOf(WeightEntry(day(-8), 90f), WeightEntry(day(-1), 80f), WeightEntry(day(0), 81f))
        assertEquals(80.5, WeightTrend.meanLastDays(w, today, 7)!!, 1e-6)
        assertNull(WeightTrend.meanLastDays(emptyList(), today, 7))
        assertFalse(WeightTrend.meanLastDays(w, today, 30)!!.isNaN())
    }
}
