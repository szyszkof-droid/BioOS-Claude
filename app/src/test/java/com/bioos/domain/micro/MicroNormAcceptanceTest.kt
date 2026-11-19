package com.bioos.domain.micro

import com.bioos.data.micro.MicroTodayModel
import com.bioos.domain.nutrition.PolishNorms
import com.bioos.domain.profile.Sex
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testy akceptacyjne % normy: ten sam dzień i produkty (łącznie 10 mg żelaza i 15 µg witaminy D = 600 IU, kompletne dane) dają inne procenty zależnie od płci i wieku;
 * zmiana profilu przelicza od razu; zero znane ≠ brak danych; dane częściowe są oznaczone.
 */
class MicroNormAcceptanceTest {
    private val t = PolishNorms.TABLE
    private val dIu = 15.0 * PolishNorms.IU_PER_UG      // 15 µg witaminy D w IU (jednostka aplikacji)

    private fun day(iron: Double = 10.0, vitD: Double = dIu, mg: Double = 0.0, missing: Set<Micro> = emptySet()) =
        LoggedMicros(mapOf(Micro.VITAMIN_D to vitD, Micro.MAGNESIUM to mg), mapOf(Micro.IRON to iron), missing, emptySet(), false, "DATABASE")

    private fun rows(entries: List<LoggedMicros>, sex: Sex?, age: Int) = MicroReport.today(entries, t, sex, age).associateBy { it.micro }

    // ---------- mężczyzna i kobieta, 38 lat ----------

    @Test fun `mezczyzna 38 lat - 10 mg zelaza i 15 ug witaminy D to 100 procent i 100 procent`() {
        val r = rows(listOf(day()), Sex.MALE, 38)
        assertEquals(100.0, r.getValue(Micro.IRON).percent!!, 1e-9); assertEquals(100.0, r.getValue(Micro.VITAMIN_D).percent!!, 1e-9)
        assertFalse(r.getValue(Micro.IRON).incomplete); assertFalse(r.getValue(Micro.VITAMIN_D).incomplete)
    }

    @Test fun `kobieta 38 lat - to samo zelazo to ok 56 procent, a witamina D nadal 100 procent`() {
        val r = rows(listOf(day()), Sex.FEMALE, 38)
        assertEquals(10.0 / 18.0 * 100.0, r.getValue(Micro.IRON).percent!!, 1e-9)
        assertEquals(56L, Math.round(r.getValue(Micro.IRON).percent!!))
        assertEquals(100.0, r.getValue(Micro.VITAMIN_D).percent!!, 1e-9)
    }

    // ---------- granica wieku ----------

    @Test fun `granica wieku 30 i 31 lat - magnez kobiety 310 mg, od 31 lat 320 mg`() {
        assertEquals(310.0, t.normFor(Micro.MAGNESIUM, Sex.FEMALE, 30)!!, 0.0); assertEquals(320.0, t.normFor(Micro.MAGNESIUM, Sex.FEMALE, 31)!!, 0.0)
        val at30 = rows(listOf(day(mg = 310.0)), Sex.FEMALE, 30).getValue(Micro.MAGNESIUM).percent!!
        val at31 = rows(listOf(day(mg = 310.0)), Sex.FEMALE, 31).getValue(Micro.MAGNESIUM).percent!!
        assertEquals(100.0, at30, 1e-9); assertEquals(310.0 / 320.0 * 100.0, at31, 1e-9)
        // mężczyźni: 400 do 30 lat, 420 od 31
        assertEquals(400.0, t.normFor(Micro.MAGNESIUM, Sex.MALE, 30)!!, 0.0); assertEquals(420.0, t.normFor(Micro.MAGNESIUM, Sex.MALE, 31)!!, 0.0)
    }

    // ---------- zmiana profilu przelicza od razu (stan ekranu Dieta) ----------

    @Test fun `zmiana plci albo wieku przelicza procenty natychmiast w stanie ekranu Dieta`() = runBlocking {
        val model = MicroTodayModel(t)
        val entries = listOf(day(mg = 310.0))
        model.update(entries, Sex.MALE, 38)
        assertEquals(100.0, model.rows.value.first { it.micro == Micro.IRON }.percent!!, 1e-9)
        model.update(entries, Sex.FEMALE, 38)                                                    // zmiana płci
        assertEquals(10.0 / 18.0 * 100.0, model.rows.value.first { it.micro == Micro.IRON }.percent!!, 1e-9)
        model.update(entries, Sex.FEMALE, 30)
        assertEquals(100.0, model.rows.value.first { it.micro == Micro.MAGNESIUM }.percent!!, 1e-9)
        model.update(entries, Sex.FEMALE, 31)                                                    // zmiana wieku o rok
        assertEquals(310.0 / 320.0 * 100.0, model.rows.value.first { it.micro == Micro.MAGNESIUM }.percent!!, 1e-9)
        model.update(entries, Sex.FEMALE, 51)                                                    // żelazo kobiet po 50. r.ż.: 10 mg
        assertEquals(100.0, model.rows.value.first { it.micro == Micro.IRON }.percent!!, 1e-9)
        model.update(entries, null, 38)                                                          // bez płci brak procentów
        assertTrue(model.rows.value.all { it.percent == null })
    }

    // ---------- zero znane vs brak danych, dane częściowe ----------

    @Test fun `zero znane to 0 procent kompletne, a brak danych to niekompletne - nie to samo`() {
        val known = rows(listOf(day(iron = 0.0)), Sex.MALE, 38).getValue(Micro.IRON)
        assertEquals(0.0, known.percent!!, 0.0); assertFalse("zero znane jest pelna informacja", known.incomplete)
        val missing = rows(listOf(day(iron = 0.0, missing = setOf(Micro.IRON))), Sex.MALE, 38).getValue(Micro.IRON)
        assertTrue("brak danych jest oznaczony", missing.incomplete)
        assertNull("bez zadnych wpisow nie ma procentu", rows(emptyList(), Sex.MALE, 38).getValue(Micro.IRON).percent)
    }

    @Test fun `dane czesciowe - suma jest dolna granica z oznaczeniem, a chip pokazuje niekompletne`() {
        val entries = listOf(day(iron = 5.0), day(iron = 0.0, missing = setOf(Micro.IRON)))       // drugi produkt nie ma żelaza w bazie
        val r = rows(entries, Sex.FEMALE, 38).getValue(Micro.IRON)
        assertEquals(5.0, r.value, 0.0); assertEquals(5.0 / 18.0 * 100.0, r.percent!!, 1e-9); assertTrue(r.incomplete)
        val summary = MicroSummary.build(MicroReport.today(entries, t, Sex.FEMALE, 38), HighlightedMicros.resolve(Sex.FEMALE, null))
        assertTrue(summary.chips.first { it.micro == Micro.IRON }.incomplete)
        // niekompletna suma poniżej 100% nie jest „w normie”
        assertFalse(summary.inNorm > 0 && MicroReport.today(entries, t, Sex.FEMALE, 38).first { it.micro == Micro.IRON }.percent!! >= 100.0)
    }

    @Test fun `omega-3 i sod nie maja procentu przy zadnej plci i wieku`() {
        for (sex in listOf(Sex.MALE, Sex.FEMALE)) for (age in listOf(19, 38, 80)) {
            val r = rows(listOf(day()), sex, age)
            assertNull(r.getValue(Micro.OMEGA3).percent); assertNull(r.getValue(Micro.SODIUM).percent)
        }
    }
}
