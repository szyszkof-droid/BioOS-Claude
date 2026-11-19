package com.bioos.domain.micro

import com.bioos.domain.nutrition.MicroNorm
import com.bioos.domain.nutrition.MicroNormTable
import com.bioos.domain.nutrition.NormEdition
import com.bioos.domain.nutrition.NormKind
import com.bioos.domain.nutrition.PolishNorms
import com.bioos.domain.profile.Sex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Warstwowanie wydań norm: wartość z 2024 ma pierwszeństwo, brak w 2024 odsyła do 2020; każdy wpis cytuje wydanie, tabelę i stronę. */
class NormLayersTest {
    private fun n(m: Micro, sex: Sex, from: Int, to: Int, amount: Double, ed: NormEdition, ref: String) =
        MicroNorm(m, sex, from, to, amount, NormKind.RDA, ref, null, ed)

    @Test fun `wartosc z 2024 ma pierwszenstwo nawet gdy wydanie 2020 podaje inna`() {
        val t = MicroNormTable.layered(
            "test",
            listOf(n(Micro.IRON, Sex.MALE, 19, 130, 9.0, NormEdition.E2024, "tab. 27, s. 453")),
            listOf(n(Micro.IRON, Sex.MALE, 19, 130, 10.0, NormEdition.E2020, "tab. 1, s. 277"))
        )
        val e = t.entryFor(Micro.IRON, Sex.MALE, 40)!!
        assertEquals(9.0, e.amount, 0.0); assertEquals(NormEdition.E2024, e.edition); assertEquals(1, t.norms.size)
    }

    @Test fun `brak wartosci w 2024 odsyla do wydania 2020 z jego cytowaniem`() {
        val t = MicroNormTable.layered(
            "test",
            listOf(n(Micro.IRON, Sex.MALE, 19, 130, 10.0, NormEdition.E2024, "tab. 27, s. 453")),
            listOf(n(Micro.IRON, Sex.MALE, 19, 130, 10.0, NormEdition.E2020, "tab. 1, s. 277"), n(Micro.ZINC, Sex.MALE, 19, 130, 11.0, NormEdition.E2020, "tab. 2, s. 289"))
        )
        assertEquals(NormEdition.E2024, t.entryFor(Micro.IRON, Sex.MALE, 30)!!.edition)
        val zinc = t.entryFor(Micro.ZINC, Sex.MALE, 30)!!
        assertEquals(NormEdition.E2020, zinc.edition); assertEquals(11.0, zinc.amount, 0.0)
        assertTrue(zinc.citation.contains("Jarosz") && zinc.citation.contains("2020") && zinc.citation.endsWith("tab. 2, s. 289"))
    }

    @Test fun `czesciowe pokrycie wieku - luka w 2024 jest uzupelniana wpisem 2020 tylko dla brakujacego przedzialu`() {
        val t = MicroNormTable.layered(
            "test",
            listOf(n(Micro.CALCIUM, Sex.FEMALE, 19, 50, 1000.0, NormEdition.E2024, "tab. 27, s. 453")),
            listOf(n(Micro.CALCIUM, Sex.FEMALE, 19, 50, 999.0, NormEdition.E2020, "tab. 1, s. 277"), n(Micro.CALCIUM, Sex.FEMALE, 51, 130, 1200.0, NormEdition.E2020, "tab. 1, s. 277"))
        )
        assertEquals(1000.0, t.normFor(Micro.CALCIUM, Sex.FEMALE, 40)!!, 0.0); assertEquals(NormEdition.E2024, t.entryFor(Micro.CALCIUM, Sex.FEMALE, 40)!!.edition)
        assertEquals(1200.0, t.normFor(Micro.CALCIUM, Sex.FEMALE, 60)!!, 0.0); assertEquals(NormEdition.E2020, t.entryFor(Micro.CALCIUM, Sex.FEMALE, 60)!!.edition)
        assertNull("brak w obu wydaniach = brak normy, nie zgadywanie", t.normFor(Micro.CALCIUM, Sex.MALE, 60))
    }

    @Test fun `prawdziwa tabela - wszystkie wpisy pochodza z 2024 i kazdy ma wydanie, tabele i strone`() {
        val t = PolishNorms.TABLE
        assertTrue("2024 jest kompletne, wiec zabezpieczenie 2020 nie jest uzyte", t.norms.all { it.edition == NormEdition.E2024 })
        for (e in t.norms) {
            assertTrue(e.ref, Regex("""tab\. \d+, s\. \d+""").matches(e.ref))
            assertTrue(e.citation.contains("wydanie 2024") && e.citation.contains("tabele zbiorcze") && e.citation.endsWith(e.ref))
        }
        assertEquals("tab. 27, s. 453", t.entryFor(Micro.MAGNESIUM, Sex.FEMALE, 40)!!.ref)
        assertEquals("tab. 29, s. 455", t.entryFor(Micro.POTASSIUM, Sex.MALE, 40)!!.ref)
        assertEquals("tab. 21, s. 447", t.entryFor(Micro.FIBER, Sex.MALE, 40)!!.ref)
    }

    @Test fun `wydania 2020 i 2024 maja te same wartosci dla wszystkich skladnikow - zmieniaja sie tylko cytowania`() {
        assertEquals(PolishNorms.NORMS_2024.size, PolishNorms.NORMS_2020.size)
        for (a in PolishNorms.NORMS_2024) {
            val b = PolishNorms.NORMS_2020.single { it.micro == a.micro && it.sex == a.sex && it.ageFrom == a.ageFrom }
            assertEquals("${a.micro} ${a.sex} ${a.ageFrom}", a.amount, b.amount, 0.0); assertEquals(a.kind, b.kind); assertEquals(a.ageTo, b.ageTo)
            assertEquals(NormEdition.E2020, b.edition)
        }
        assertNotNull(PolishNorms.NORMS_2020.first().citation.contains("2020"))
    }

    @Test fun `cytowanie 2024 zawiera opis pliku bez strony tytulowej`() {
        assertTrue(PolishNorms.CITE_2024.contains("NIZP PZH-PIB") && PolishNorms.CITE_2024.contains("wydanie 2024") && PolishNorms.CITE_2024.contains("plik bez strony tytułowej"))
        assertTrue(PolishNorms.CITE_2020.contains("Jarosz") && PolishNorms.CITE_2020.contains("2020"))
    }
}
