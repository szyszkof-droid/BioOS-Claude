package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Przypadek z telefonu: majonez (tabela „W 100 ml” i „W 1 porcji (15 ml)”). Nagłówki z jednostką ml i wielkością porcji, kontrola krzyżowa kolumn (nasycone 53 vs 0,8 g w porcji 15 ml),
 * gęstość wpisana przez użytkownika (bez wartości domyślnej) i przeliczenie ml → g.
 */
class LabelMajonezTest {
    private fun table(sat: String = "5,3", headers: String = "Wartość odżywcza W 100 ml W 1 porcji (15 ml)") = """
        $headers
        Wartość energetyczna 2898 kJ / 704 kcal 432 kJ / 105 kcal
        Tłuszcz 76,3 g 11,4 g
        w tym kwasy tłuszczowe nasycone $sat g 0,8 g
        Węglowodany 2,9 g 0,4 g
        w tym cukry 2,3 g 0,3 g
        Błonnik 0,0 g 0,0 g
        Białko 1,5 g 0,2 g
        Sól 0,60 g 0,09 g
    """.trimIndent()

    private fun merged(text: String) = LabelMerge.merge(listOf(PhotoReading(1, ReadOrigin.LOCAL, LabelTable.parse(text))))
    private fun edit(m: MergedLabel) = LabelEdit(name = "Majonez", checkedWithPackage = true).sync(m, "Majonez").let { e -> e.copy(name = "Majonez", checkedWithPackage = true) }

    @Test fun `naglowki W 100 ml i W 1 porcji (15 ml) - kolumny, jednostka ml i wielkosc porcji`() {
        val r = LabelTable.parse(table())
        assertEquals(listOf(LabelColumn.PER_100, LabelColumn.PER_PORTION), r.columns); assertFalse(r.columnsAssumed)
        assertEquals("ml", r.per100Unit); assertEquals(15.0, r.portionSize!!, 0.0); assertEquals("ml", r.portionSizeUnit)
        assertEquals(704.0, r.per100[LabelField.KCAL]!!, 0.0); assertEquals(105.0, r.perPortion[LabelField.KCAL]!!, 0.0)
        assertEquals(76.3, r.per100[LabelField.FAT]!!, 1e-9); assertEquals(11.4, r.perPortion[LabelField.FAT]!!, 1e-9)
        assertEquals(5.3, r.per100[LabelField.SATURATED]!!, 1e-9); assertEquals(0.8, r.perPortion[LabelField.SATURATED]!!, 1e-9)
        assertTrue("nie ma ostrzezenia o braku naglowkow", r.warnings.none { it.contains("Nie znaleziono nagłówka") })
    }

    @Test fun `warianty naglowkow - osobne linie, na 100 ml, 1 porcja (15 ml), pomylki OCR l00 i mi`() {
        listOf(
            "W 100 ml\nW 1 porcji (15 ml)", "na 100 ml na 1 porcję (15 ml)", "Na 100 ml\n1 porcja (15 ml)", "Per 100 ml Per serving (15 ml)",
            "W l00 ml W 1 porcji (15 mi)", "w 100ml w 1 porcji(15ml)", "Wartość odżywcza W 100 ml Porcja 15 ml"
        ).forEach { h ->
            val r = LabelTable.parse(table(headers = h))
            assertEquals(h, listOf(LabelColumn.PER_100, LabelColumn.PER_PORTION), r.columns)
            assertEquals(h, "ml", r.per100Unit); assertEquals(h, 15.0, r.portionSize ?: -1.0, 0.0); assertEquals(h, "ml", r.portionSizeUnit)
            assertEquals(h, 76.3, r.per100[LabelField.FAT] ?: -1.0, 1e-9); assertEquals(h, 11.4, r.perPortion[LabelField.FAT] ?: -1.0, 1e-9)
        }
    }

    @Test fun `na 100 g zostaje g, a porcja w gramach daje jednostke g`() {
        val r = LabelTable.parse("Wartość odżywcza na 100 g na porcję (30 g)\nWartość energetyczna 400 kcal 120 kcal\nTłuszcz 10 g 3 g\nWęglowodany 60 g 18 g\nBiałko 8 g 2,4 g")
        assertEquals("g", r.per100Unit); assertEquals(30.0, r.portionSize!!, 0.0); assertEquals("g", r.portionSizeUnit); assertEquals(30.0, r.portionG!!, 0.0)
    }

    @Test fun `brak naglowkow albo tylko porcja, a wiersz energii ma dwie wartosci - przyjeto dwie kolumny i oznaczono jako przyjete`() {
        listOf("Informacja żywieniowa", "Informacja żywieniowa (porcja 15 ml)").forEach { h ->
            val r = LabelTable.parse(table(headers = h))
            assertEquals(h, listOf(LabelColumn.PER_100, LabelColumn.PER_PORTION), r.columns); assertTrue(r.columnsAssumed)
            assertEquals(704.0, r.per100[LabelField.KCAL]!!, 0.0); assertEquals(105.0, r.perPortion[LabelField.KCAL]!!, 0.0)
            assertTrue(r.warnings.any { it.contains("dwie wartości") })
        }
    }

    // --- kontrola krzyżowa -------------------------------------------------------------------------------------------------------------------------------

    @Test fun `53 vs 0,8 g w porcji 15 ml - wykryte z komunikatem i podpowiedzia 5,3, a 5,3 przechodzi`() {
        val bad = edit(merged(table(sat = "53")))
        val m = merged(table(sat = "53"))
        val i = bad.plausibility(m).single { it.field == LabelField.SATURATED }
        assertEquals("niezgodne z kolumną porcji: nasycone 53 vs 0,8 g w porcji 15 ml = ok. 5,3 na 100 ml — sprawdź przecinek", i.message)
        assertEquals("5,3", i.suggestionText)
        val okEdit = edit(merged(table(sat = "5,3")))
        assertTrue("5,3 przechodzi", okEdit.plausibility(merged(table(sat = "5,3"))).isEmpty())
        assertEquals(LabelCrossCheck.Status.VERIFIED, okEdit.crossCheck(merged(table(sat = "5,3"))).status[LabelField.SATURATED])
        assertEquals(LabelCrossCheck.Status.FAILED, bad.crossCheck(m).status[LabelField.SATURATED])
    }

    @Test fun `pozostale pola z etykiety majonezu przechodza kontrole z tolerancja na zaokraglenia - 704 vs 700 kcal, sol 0,60 vs 0,09`() {
        val m = merged(table()); val e = edit(m)
        val cross = e.crossCheck(m)
        assertTrue(cross.issues.joinToString { it.message }, cross.issues.isEmpty())
        listOf(LabelField.KCAL, LabelField.FAT, LabelField.CARBS, LabelField.SUGARS, LabelField.PROTEIN, LabelField.FIBER).forEach { assertEquals(it.name, LabelCrossCheck.Status.VERIFIED, cross.status[it]) }
    }

    @Test fun `bez kolumny porcji pole jest niezweryfikowane, a nie zweryfikowane`() {
        val m = merged("Wartość odżywcza na 100 ml\nWartość energetyczna 704 kcal\nTłuszcz 76,3 g\nWęglowodany 2,9 g\nBiałko 1,5 g")
        assertTrue(m.portionColumn.isEmpty())
        val cross = edit(m).crossCheck(m)
        assertTrue(cross.issues.isEmpty()); assertEquals(LabelCrossCheck.Status.UNVERIFIED, cross.status[LabelField.FAT])
    }

    @Test fun `tolerancja z precyzji - drobna roznica zaokraglen przechodzi, dziesieciokrotna nie`() {
        val portion = mapOf(LabelField.FAT to 11.4)
        assertTrue(LabelCrossCheck.check(mapOf(LabelField.FAT to 76.0), portion, 15.0, "ml", true).issues.isEmpty())
        assertTrue(LabelCrossCheck.check(mapOf(LabelField.FAT to 7.6), portion, 15.0, "ml", true).issues.isNotEmpty())
        assertTrue(LabelCrossCheck.check(mapOf(LabelField.FAT to 763.0), portion, 15.0, "ml", true).issues.isNotEmpty())
    }

    @Test fun `porcja w gramach przy podstawie ml - bez gestosci niezweryfikowane, z gestoscia sprawdzone`() {
        val per100 = mapOf<LabelField, Double?>(LabelField.FAT to 76.3); val portion = mapOf(LabelField.FAT to 11.4)
        assertEquals(LabelCrossCheck.Status.UNVERIFIED, LabelCrossCheck.check(per100, portion, 13.8, "g", true).status[LabelField.FAT])
        assertEquals(LabelCrossCheck.Status.VERIFIED, LabelCrossCheck.check(per100, portion, 13.8, "g", true, density = 0.92).status[LabelField.FAT])
    }

    // --- gęstość ------------------------------------------------------------------------------------------------------------------------------------------

    @Test fun `etykieta na 100 ml wymaga gestosci - zapis zablokowany bez niej, bez domyslnej 1 g na ml`() {
        val m = merged(table()); assertTrue(m.basisMl)
        val e = edit(m)
        assertNull(e.densityValue()); assertTrue(e.densityIssue(m)!!.contains("gęstość"))
        val b = e.build(m) as LabelBuild.Errors
        assertTrue(b.messages.joinToString(), b.messages.single().contains("gęstość"))
        assertTrue("0 i poza zakresem nie liczy sie", listOf("0", "5", "abc", "").all { e.withDensity(it).densityValue() == null })
    }

    @Test fun `z gestoscia 0,92 produkt jest przeliczony na 100 g i zapamietuje gestosc`() {
        val m = merged(table()); val e = edit(m).withDensity("0,92").withChecked(true)
        assertNull(e.densityIssue(m))
        val ok = e.build(m) as LabelBuild.Ok
        assertEquals(704.0 / 0.92, ok.product.nutrients.kcal, 1e-6); assertEquals(76.3 / 0.92, ok.product.nutrients.fatG, 1e-6)
        assertEquals(0.92, ok.product.densityGPerMl!!, 1e-9)
        assertEquals(765.2, e.per100g(704.0, 0.92), 0.05)
    }

    @Test fun `odczyt AI 5,3 przy lokalnym 53 nie zastepuje wartosci, tylko jest podpowiedzia`() {
        val local = PhotoReading(1, ReadOrigin.LOCAL, LabelTable.parse(table(sat = "53")))
        val ai = PhotoReading(1, ReadOrigin.AI, LabelReading(per100 = mapOf(LabelField.SATURATED to 5.3, LabelField.FAT to 76.3)))
        val m = LabelMerge.merge(listOf(local, ai))
        assertEquals("wartość lokalna zostaje", 53.0, m.values[LabelField.SATURATED]!!.value, 0.0)
        assertEquals(5.3, m.altReadings[LabelField.SATURATED]!!, 1e-9)
        assertNull("zgodny odczyt nie daje podpowiedzi", m.altReadings[LabelField.FAT])
    }

    @Test fun `zmiana gestosci cofa potwierdzenie z opakowaniem`() {
        val m = merged(table()); val e = edit(m).withDensity("0,92").withChecked(true)
        assertFalse(e.withDensity("0,95").checkedWithPackage)
    }
}
