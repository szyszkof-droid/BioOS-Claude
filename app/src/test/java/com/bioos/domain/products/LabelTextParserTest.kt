package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelTextParserTest {

    @Test fun `typowa etykieta po polsku z przecinkami`() {
        val r = LabelTextParser.parse("Wartość energetyczna 1046 kJ / 250 kcal, tłuszcz 5,5 g w tym kwasy tłuszczowe nasycone 2 g, węglowodany 30 g w tym cukry 4 g, błonnik 3 g, białko 12 g, sól 1,2 g")
        assertEquals(250.0, r.kcal!!, 0.0)
        assertEquals(5.5, r.fatG!!, 0.0)
        assertEquals(30.0, r.carbsG!!, 0.0)
        assertEquals(3.0, r.fiberG!!, 0.0)
        assertEquals(12.0, r.proteinG!!, 0.0)
        assertEquals(480.0, r.sodiumMg!!, 0.001) // 1,2 g soli / 2,5 = 0,48 g sodu
        assertTrue(r.missingRequired.isEmpty())
        assertTrue(r.warnings.any { "soli" in it })
    }

    @Test fun `dyktowanie slowami kluczowymi bez jednostek`() {
        val r = LabelTextParser.parse("kalorie 120 białko 20 tłuszcz 2 węglowodany 4")
        assertEquals(listOf(120.0, 20.0, 2.0, 4.0), listOf(r.kcal, r.proteinG, r.fatG, r.carbsG))
        assertNull(r.fiberG)
    }

    @Test fun `tylko kJ jest przeliczone i oznaczone ostrzezeniem`() {
        val r = LabelTextParser.parse("energia 1046 kJ białko 10 tłuszcz 5 węglowodany 30")
        assertEquals(250.0, r.kcal!!, 0.0)
        assertTrue(r.warnings.any { "kJ" in it })
    }

    @Test fun `brakujace pola sa wymienione, nic nie jest zgadywane`() {
        val r = LabelTextParser.parse("białko 12 g tłuszcz 5 g")
        assertEquals(listOf("kalorie", "węglowodany"), r.missingRequired)
        assertNull(r.kcal); assertNull(r.carbsG)
    }

    @Test fun `wartosci na porcje bez 100 g daja ostrzezenie`() {
        val r = LabelTextParser.parse("na porcję: kcal 200 białko 5 tłuszcz 3 węglowodany 30")
        assertTrue(r.warnings.any { "porcję" in it })
    }

    @Test fun `tekst bez liczb daje pusty wynik`() {
        assertEquals(4, LabelTextParser.parse("nic tu nie ma").missingRequired.size)
    }

    @Test fun `sod podany w mg ma pierwszenstwo przed sola`() {
        val r = LabelTextParser.parse("sód 400 mg sól 1 g kcal 100 białko 1 tłuszcz 1 węglowodany 1")
        assertEquals(400.0, r.sodiumMg!!, 0.0)
    }
}
