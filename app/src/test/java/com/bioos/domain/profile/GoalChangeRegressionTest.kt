package com.bioos.domain.profile

import com.bioos.data.profile.ProfileMapper
import com.bioos.domain.nutrition.DailyTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * Regresja: w Ustawienia → Profil zmiana celu (masa → redukcja) nie zapisywała się.
 * Przyczyna: chip celu zostawiał starą wagę docelową (88 kg), walidacja przy redukcji ją odrzucała,
 * `build()` zwracał null i zapis do bazy w ogóle się nie wykonywał.
 * Test przechodzi całą ścieżkę: zapisany profil → szkic → zmiana celu → build → encja → odczyt → DailyTargets.
 */
class GoalChangeRegressionTest {

    // Profil z onboardingu: masa, 80 kg -> cel 88 kg, tempo 0,25.
    private val saved = validProfile()

    private fun changeGoal(goal: Goal) = ProfileDraft.fromProfile(saved).withGoal(goal)

    @Test fun `zmiana celu na redukcje daje poprawny profil, ktory mozna zapisac`() {
        val result = changeGoal(Goal.CUT).build()
        assertEquals("błędy: ${result.errors}", emptyList<ValidationError>(), result.errors)
        assertNotNull(result.profile)
        assertEquals(Goal.CUT, result.profile!!.goal)
        assertEquals(0.5f, result.profile!!.paceKgPerWeek) // podpowiedź dla redukcji
    }

    @Test fun `po zapisie i odczycie cel i cele dzienne sie zmieniaja`() {
        val updated = changeGoal(Goal.CUT).build().profile!!
        val entity = ProfileMapper.toEntity(updated, 1, 1, 2)
        val reloaded = ProfileMapper.toDomain(entity, ProfileMapper.toExclusions(updated))!!

        assertEquals(Goal.CUT, reloaded.goal)
        val before = DailyTargets.targetKcal(saved, 0, DailyTargets.adjustmentFor(saved.goal, null))
        val after = DailyTargets.targetKcal(reloaded, 0, DailyTargets.adjustmentFor(reloaded.goal, null))
        assertEquals(700, before - after) // +300 (masa) -> -400 (redukcja)
        assertEquals(160, DailyTargets.macros(saved, 0, 300).proteinG)
        assertEquals(176, DailyTargets.macros(reloaded, 0, -400).proteinG)
    }

    @Test fun `wlasna waga docelowa pasujaca do nowego celu zostaje`() {
        val d = ProfileDraft.fromProfile(saved).copy(targetWeight = "72").withGoal(Goal.CUT)
        assertEquals("72", d.targetWeight)
        assertEquals(72f, d.build().profile!!.targetWeightKg)
    }

    @Test fun `niepasujaca waga docelowa jest czyszczona zamiast blokowac zapis`() {
        assertEquals("", changeGoal(Goal.CUT).targetWeight)                                   // 88 > 80
        assertEquals("", changeGoal(Goal.ENDURANCE).targetWeight)                             // brak wagi docelowej
        val cut = ProfileDraft.fromProfile(saved.copy(goal = Goal.CUT, targetWeightKg = 72f, paceKgPerWeek = 0.5f))
        assertEquals("", cut.withGoal(Goal.MASS).targetWeight)                                // 72 < 80
    }

    @Test fun `wlasne tempo uzytkownika nie jest nadpisywane podpowiedzia`() {
        val d = ProfileDraft.fromProfile(saved).copy(pace = "0,3").withGoal(Goal.CUT)
        assertEquals("0,3", d.pace)
        assertEquals(0.3f, d.build().profile!!.paceKgPerWeek)
    }

    @Test fun `wszystkie przejscia miedzy celami daja poprawny profil`() {
        for (from in Goal.entries) for (to in Goal.entries) {
            val start = ProfileDraft.fromProfile(
                saved.copy(
                    goal = from,
                    targetWeightKg = when (from) { Goal.MASS -> 88f; Goal.CUT -> 72f; Goal.ENDURANCE -> null },
                    paceKgPerWeek = ProfileValidation.suggestedPace(from)
                )
            )
            val result = start.withGoal(to).build()
            assertEquals("$from -> $to: ${result.errors}", emptyList<ValidationError>(), result.errors)
        }
    }
}
