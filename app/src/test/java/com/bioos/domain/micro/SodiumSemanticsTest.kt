package com.bioos.domain.micro

import com.bioos.domain.nutrition.NormKind
import com.bioos.domain.nutrition.PolishNorms
import com.bioos.domain.profile.Sex
import com.bioos.ui.nutrition.microLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sód: źródło podaje AI = wystarczające spożycie (1500 mg), nie limit i nie cel — jest tylko informacją: bez %, bez „w normie” i bez flagi „nisko od 3 dni”. Potas i reszta bez zmian. */
class SodiumSemanticsTest {
    private val t = PolishNorms.TABLE

    private fun logged(sodium: Double = 0.0, potassium: Double = 0.0, mg: Double = 0.0) =
        LoggedMicros(mapOf(Micro.SODIUM to sodium, Micro.POTASSIUM to potassium, Micro.MAGNESIUM to mg), emptyMap(), emptySet(), emptySet(), false, "DATABASE")

    @Test fun `tylko sod nie jest celem`() {
        assertFalse(PolishNorms.isTarget(Micro.SODIUM))
        for (m in Micro.ALL.filter { it != Micro.SODIUM }) assertTrue("$m", PolishNorms.isTarget(m))
        assertEquals(NormKind.AI, t.entryFor(Micro.SODIUM, Sex.MALE, 30)!!.kind); assertEquals(1500.0, t.normFor(Micro.SODIUM, Sex.MALE, 30)!!, 0.0)
    }

    @Test fun `wiersz sodu - norma widoczna, ale bez procentu nawet przy przekroczeniu`() {
        for (intake in listOf(300.0, 1500.0, 3200.0)) {
            val row = MicroReport.today(listOf(logged(sodium = intake)), t, Sex.MALE, 30).first { it.micro == Micro.SODIUM }
            assertNull("$intake mg", row.percent); assertNotNull(row.norm); assertEquals(intake, row.value, 0.0); assertEquals(1500.0, row.norm!!.amount, 0.0)
        }
        // potas nadal ma procent jak dotąd
        assertEquals(50.0, MicroReport.today(listOf(logged(potassium = 1750.0)), t, Sex.MALE, 30).first { it.micro == Micro.POTASSIUM }.percent!!, 1e-9)
    }

    @Test fun `podsumowanie w normie nie liczy sodu ani w liczniku ani w mianowniku`() {
        val rows = MicroReport.today(listOf(logged(sodium = 4000.0, potassium = 3600.0, mg = 100.0)), t, Sex.MALE, 30)
        val s = MicroSummary.build(rows, emptySet())
        assertEquals("14 skladnikow z norma minus sod = 13", 13, s.withNorm)
        assertEquals("tylko potas >= 100%; sod 4000 mg nie jest 'w normie'", 1, s.inNorm)
        assertEquals("mikro: 1/13 w normie", s.text)
    }

    @Test fun `flaga nisko od 3 dni nie obejmuje sodu, ale obejmuje potas i magnez`() {
        val day = listOf(logged(sodium = 200.0, potassium = 800.0, mg = 100.0))
        val flags = MicroReport.lowFlags(listOf(day, day, day), t, Sex.MALE, 30)
        assertFalse(Micro.SODIUM in flags)
        assertTrue(Micro.POTASSIUM in flags); assertTrue(Micro.MAGNESIUM in flags)
    }

    @Test fun `opis w UI - sod jako X mg z AI 1500 mg, pozostale z procentem i typem normy`() {
        val rows = MicroReport.today(listOf(logged(sodium = 1830.0, potassium = 1750.0, mg = 200.0)), t, Sex.MALE, 30).associateBy { it.micro }
        val sod = microLine(rows.getValue(Micro.SODIUM))
        assertTrue(sod, sod.startsWith("Sód: 1830 mg") && sod.contains("AI 1500 mg") && sod.contains("nie limit i nie cel"))
        assertFalse(sod, sod.contains("% normy"))
        val pot = microLine(rows.getValue(Micro.POTASSIUM)); assertTrue(pot, pot.contains("50% normy") && pot.contains("AI"))
        val mg = microLine(rows.getValue(Micro.MAGNESIUM)); assertTrue(mg, mg.contains("50% normy") && mg.contains("RDA"))
    }
}
