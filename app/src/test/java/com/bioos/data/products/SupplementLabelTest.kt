package com.bioos.data.products

import com.bioos.domain.products.AiRow
import com.bioos.domain.products.AiSection
import com.bioos.domain.products.AiValue
import com.bioos.domain.products.LabelField
import com.bioos.domain.products.LabelRows
import com.bioos.domain.products.LabelRowsJson
import com.bioos.domain.products.LabelRowsResult
import com.bioos.domain.products.LabelSections
import com.bioos.domain.products.LabelTable
import com.bioos.domain.products.ReadOrigin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fikstura: suplement „Animal Flex” — tabela owinięta wokół opakowania, nazwy na jednym zdjęciu, wartości na drugim, wartości tylko NA PORCJĘ
 * (1 saszetka = 8 tabletek, bez wagi). Oczekiwane na porcję: 9 kcal, tłuszcz 1 g, wit. C 100 mg, wit. E 45 mg α-TE, cynk 9 mg, selen 70 µg; mangan 1 mg — nieśledzony.
 */
class SupplementLabelTest {
    private val namesPhoto = """
        Supplement Facts
        Serving size: 1 sachet (8 tablets)
        Amount per serving
        AF Tablet Complex (4 tablets)
        Energy
        Total Fat
        Vitamin C (as ascorbic acid)
        Vitamin E (as d-alpha tocopheryl)
        Zinc (as zinc citrate)
        Selenium (as selenomethionine)
        Manganese (as manganese sulphate)
    """.trimIndent()
    private val valuesPhoto = """
        37 kJ / 9 kcal
        1 g
        100 mg 125%
        45 mg α-TE 375%
        9 mg 90%
        70 µg 127%
        1 mg 50%
    """.trimIndent()

    private fun fakes(vararg texts: String, multi: LabelMultiAiReader? = null): LabelSession {
        val map = texts.mapIndexed { i, t -> i + 1 to t }.toMap()
        return LabelSession(
            LabelOcr { id -> Result.success(OcrOutput(map[id].orEmpty())) }, LabelBarcodeReader { null }, null, aiAllReader = multi
        )
    }

    private fun assertSupplementValues(m: com.bioos.domain.products.MergedLabel) {
        assertTrue(m.portionMode); assertEquals("1 sachet (8 tablets)", m.portionLabel)
        assertEquals(9.0, m.values[LabelField.KCAL]!!.value, 0.0); assertEquals(1.0, m.values[LabelField.FAT]!!.value, 0.0)
        assertEquals(100.0, m.values[LabelField.VITAMIN_C]!!.value, 0.0); assertEquals(45.0, m.values[LabelField.VITAMIN_E]!!.value, 0.0)
        assertEquals(9.0, m.values[LabelField.ZINC]!!.value, 0.0); assertEquals(70.0, m.values[LabelField.SELENIUM]!!.value, 0.0)
        assertFalse("mangan nie jest śledzony", m.values.keys.any { it.label.contains("angan") })
        assertEquals(listOf("Manganese (as manganese sulphate)"), m.skipped.map { it.name }); assertEquals("1 mg", m.skipped.single().value)
    }

    @Test fun `lokalnie - nazwy na jednym zdjeciu, wartosci na drugim, dopasowanie po kolejnosci, bez przeliczania na 100 g`() = runBlocking {
        val s = fakes(namesPhoto, valuesPhoto); s.add(1); s.add(2)
        val m = s.state.value.merged
        assertSupplementValues(m)
        assertTrue(m.values.getValue(LabelField.ZINC).byOrder); assertEquals(7, m.pairs.size); assertTrue(m.pairs.all { it.byOrder })
        assertEquals("Vitamin C (as ascorbic acid)" to "100 mg 125%", m.pairs[2].name to m.pairs[2].value)
        assertTrue(m.pairProblems.isEmpty()); assertTrue(s.state.value.aiCandidates.isEmpty()); assertFalse(s.state.value.aiAllSuggested)
        assertTrue(m.warnings.any { it.contains("kolejnością") })
        // kolejność dodawania zdjęć nie ma znaczenia
        val rev = fakes(valuesPhoto, namesPhoto); rev.add(1); rev.add(2)
        assertSupplementValues(rev.state.value.merged)
    }

    @Test fun `w jednym tekscie - parser tez paruje, niezgodna liczba nie jest parowana i daje komunikat`() {
        val ok = LabelTable.parse(namesPhoto + "\n" + valuesPhoto)
        assertEquals(9.0, ok.perPortion[LabelField.KCAL]!!, 0.0); assertEquals(70.0, ok.perPortion[LabelField.SELENIUM]!!, 0.0); assertTrue(ok.per100.isEmpty())
        val broken = LabelTable.parse(namesPhoto + "\n" + valuesPhoto.lines().dropLast(1).joinToString("\n"))      // brak jednej wartości
        assertTrue(broken.perPortion.isEmpty()); assertTrue(broken.pairProblems.single().contains("7 nazw, ale 6 wartości"))
        // pojedynczy blok bez nagłówka sekcji też działa; za mało pozycji = nic
        assertTrue(LabelSections.pairByOrder(listOf("energy", "37 kj / 9 kcal"), listOf("Energy", "37 kJ / 9 kcal")).pairs.isEmpty())
    }

    @Test fun `OCR zgubil jedna wartosc - lokalnie niezgodnosc oznaczona, AI ze wszystkich zdjec w jednym zapytaniu paruje po kolejnosci`() = runBlocking {
        val calls = mutableListOf<List<Int>>()
        val ai = LabelMultiAiReader { ids ->
            calls += ids
            Result.success(LabelRowsResult(
                "Animal Flex", null, "porcja", "1 saszetka (8 tabletek)", null,
                listOf(AiSection("AF Tablet Complex (4 tablets)",
                    listOf("Energy", "Total Fat", "Vitamin C", "Vitamin E", "Zinc", "Selenium", "Manganese"),
                    listOf(AiValue(37.0, "kJ", null, "wysoka"), AiValue(9.0, "kcal", null, "wysoka"), AiValue(1.0, "g", null, "wysoka"), AiValue(100.0, "mg", 125.0, "wysoka"),
                        AiValue(45.0, "mg α-TE", 375.0, "srednia"), AiValue(9.0, "mg", 90.0, "wysoka"), AiValue(70.0, "µg", 127.0, "wysoka"), AiValue(1.0, "mg", 50.0, "wysoka")).drop(1),
                    emptyList())),
                emptyList()
            ))
        }
        val s = fakes(namesPhoto, valuesPhoto.lines().dropLast(1).joinToString("\n"), multi = ai); s.add(1); s.add(2)
        assertTrue(s.state.value.merged.pairProblems.isNotEmpty()); assertTrue(s.state.value.aiAllSuggested)
        assertTrue("przed kliknięciem nic nie idzie do AI", calls.isEmpty())
        assertEquals(7, s.runAiAll()); assertEquals(listOf(listOf(1, 2)), calls)                // WSZYSTKIE zdjęcia, jedno zapytanie
        val m = s.state.value.merged
        assertTrue(m.portionMode); assertEquals(ReadOrigin.AI, m.values.getValue(LabelField.ZINC).origin); assertTrue(m.values.getValue(LabelField.ZINC).byOrder)
        assertEquals(9.0, m.values[LabelField.KCAL]!!.value, 0.0); assertEquals(45.0, m.values[LabelField.VITAMIN_E]!!.value, 0.0); assertEquals(70.0, m.values[LabelField.SELENIUM]!!.value, 0.0)
        assertEquals(listOf("Manganese"), m.skipped.map { it.name }); assertEquals(listOf(1, 2), s.state.value.sentToAi)
        assertEquals("1 sachet (8 tablets)", m.portionLabel)            // odczyt lokalny ma pierwszeństwo przed AI
    }

    @Test fun `AI - rozna liczba nazw i wartosci w sekcji to oznaczenie do poprawy, nic nie jest zgadywane`() {
        val r = LabelRowsResult(null, null, "porcja", null, null,
            listOf(AiSection("Sekcja A", listOf("Vitamin C", "Zinc", "Selenium"), listOf(AiValue(100.0, "mg", null, null), AiValue(9.0, "mg", null, null)), emptyList())),
            listOf("wiersz przy zagięciu opakowania"))
        val reading = LabelRows.toReading(r)
        assertTrue(reading.perPortion.isEmpty() && reading.per100.isEmpty())
        assertTrue(reading.pairProblems.any { it.contains("3 nazw, ale 2 wartości") }); assertTrue(reading.pairProblems.any { it.contains("wiersz przy zagięciu") })
    }

    @Test fun `JSON modelu - sekcje z nazwami i wartosciami, niesparowane, nieczytelna wartosc`() {
        val json = """{"nazwa":"Animal Flex","podstawa":"porcja","porcja":"1 saszetka (8 tabletek)","sekcje":[{"naglowek":"AF Tablet Complex (4 tablets)","nazwy":["Zinc","Selenium"],
            "wartosci":[{"ilosc":9,"jednostka":"mg","nrv":90,"pewnosc":"wysoka"},{"ilosc":null,"jednostka":"µg"}]}],"niesparowane":["x"]}"""
        val r = LabelRowsJson.parse(json)!!
        assertEquals("porcja", r.basis); assertEquals(2, r.sections.single().names.size); assertEquals(listOf("x"), r.unpaired)
        val reading = LabelRows.toReading(r)
        assertEquals(9.0, reading.perPortion[LabelField.ZINC]!!, 0.0); assertNull(reading.perPortion[LabelField.SELENIUM])
        assertTrue(reading.pairProblems.any { it.contains("Selenium") && it.contains("nieczytelna") })
        assertNull(LabelRowsJson.parse("nie json"))
    }

    @Test fun `bez zgody nic nie idzie do AI - brak czytnika to komunikat`() = runBlocking {
        val s = fakes(namesPhoto, valuesPhoto.lines().dropLast(1).joinToString("\n")); s.add(1); s.add(2)
        assertEquals(0, s.runAiAll()); assertTrue(s.state.value.message!!.contains("Brak skonfigurowanego AI"))
    }
}
