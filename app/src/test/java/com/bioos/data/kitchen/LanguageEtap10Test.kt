package com.bioos.data.kitchen

import com.bioos.domain.kitchen.Kit
import com.bioos.domain.nutrition.DietaVoiceMatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Przypadki w języku polskim w Diecie. Żadna próba nie wysyła zapytania do sieci. */
class LanguageEtap10Test {
    private fun exclusion(text: String, lastWord: String) {
        val items = DietaVoiceMatcher.parseVoiceItems(text)
        assertEquals("Z wykluczenia powstała pozycja: ${items.map { it.rawText }}", 1, items.size)
        val raw = items.single().rawText.lowercase()
        assertTrue("Zgubiono wykluczenie: $raw", raw.contains("bez ") && raw.contains(lastWord))
    }

    @Test fun pastaWithoutEggs() = exclusion("200 g makaronu bez glutenu i jaj", "jaj")
    @Test fun breadWithoutEggs() = exclusion("100 g chleba bez mleka i jaj", "jaj")
    @Test fun pasteWithoutFish() = exclusion("100 g pasty bez jaj i ryb", "ryb")
    @Test fun pasteWithoutSeeds() = exclusion("100 g pasty bez cukru i nasion", "nasion")
    @Test fun controlLongerEggWord() = exclusion("200 g makaronu bez glutenu i jajek", "jajek")
    @Test fun controlSugar() = exclusion("100 g jogurtu bez laktozy i cukru", "cukru")

    private fun separate(text: String, second: String) {
        val items = DietaVoiceMatcher.parseVoiceItems(text).map { it.rawText.lowercase() }
        assertEquals("$text → $items", 2, items.size)
        assertTrue(items.first().contains("bez "))
        assertTrue(items.last().contains(second))
    }

    @Test fun pearFollowsYogurt() = separate("100 g jogurtu bez laktozy i gruszka", "gruszk")
    @Test fun controlBanana() = separate("100 g jogurtu bez laktozy i banan", "banan")
    @Test fun controlNumberedEggs() = separate("100 g chleba bez mleka i 2 jajka", "jaj")

    private fun rice(text: String, expected: Double) = runBlocking {
        val items = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(text), Kit.FakeCatalog())
        val desc = items.map { it.rawText to it.gramsText }.toString()
        assertTrue(desc, items.isNotEmpty() && items.all { it.isDbMatched && it.product?.name == "Ryż" })
        assertEquals(desc, expected, items.sumOf { checkNotNull(it.parsedGrams) }, 0.01)
    }

    @Test fun multiplyWords() = rice("2 razy 100 g ryżu", 200.0)
    @Test fun multiplyWordsPo() = rice("2 razy po 100 g ryżu", 200.0)
    @Test fun multiplyHalfKg() = rice("3 x 1/2 kg ryżu", 1500.0)
    @Test fun controlMultiplyDecimal() = rice("2 x 0,5 kg ryżu", 1000.0)
    @Test fun controlMultiplySymbol() = rice("2×125 g ryżu", 250.0)

    private fun milk(text: String) = runBlocking {
        val rows = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(text), Kit.FakeCatalog())
        assertEquals("Procent wydzielony jako osobna pozycja: ${rows.map { it.rawText }}", 1, rows.size)
        val r = rows.single()
        val names = (listOfNotNull(r.product) + r.localCandidates).map { it.name }.toSet()
        assertEquals(text, setOf("Mleko 3,2%"), names)
    }

    @Test fun numericDecimalSpokenPercent() = milk("200 ml mleka 3,2 procent")
    @Test fun percentAbbreviation() = milk("200 ml mleka 3,2 proc.")
    @Test fun controlSpokenDecimal() = milk("200 ml mleka trzy przecinek dwa procent")
}
