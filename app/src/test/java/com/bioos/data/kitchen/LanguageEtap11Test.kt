package com.bioos.data.kitchen

import com.bioos.domain.kitchen.Kit
import com.bioos.domain.nutrition.DietaVoiceMatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Etap 11. Testy intencji tekstowej po STT, bez połączenia z rozpoznawaniem mowy. */
class LanguageEtap11Test {
    private suspend fun preview(q: String) =
        DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(q), Kit.FakeCatalog())

    private fun rice(q: String, grams: Double) = runBlocking {
        val rows = preview(q)
        val info = rows.map { Triple(it.rawText, it.gramsText, it.product?.name) }.toString()
        assertTrue(info, rows.isNotEmpty() && rows.all { it.isDbMatched && it.product?.name == "Ryż" })
        assertEquals(info, grams, rows.sumOf { checkNotNull(it.parsedGrams) }, 0.001)
    }

    @Test fun digitTimesPo() = rice("2 razy po 100 g ryżu", 200.0)
    @Test fun spokenMultiplierAndAmount() = rice("dwa razy po sto gramów ryżu", 200.0)
    @Test fun spokenMultiplierOnly() = rice("dwa razy po 100 g ryżu", 200.0)
    @Test fun spokenAmountOnly() = rice("2 razy po sto gramów ryżu", 200.0)
    @Test fun spokenHalf() = rice("dwa razy po pół kilograma ryżu", 1000.0)
    @Test fun spokenQuarter() = rice("trzy razy po ćwierć kilograma ryżu", 750.0)
    @Test fun mixedNumberTimes() = rice("2 razy po 1,5 kg ryżu", 3000.0)
    @Test fun packSizeTimesCount() = rice("dwie paczki po 100 g ryżu", 200.0)
    @Test fun threeThirds() = rice("3 x 1/3 kg ryżu", 1000.0)
    @Test fun independentSecondIngredient() = runBlocking {
        val rows = preview("2 x 0,25 kg ryżu i 30 g masła")
        assertEquals(2, rows.size)
        assertEquals(500.0, checkNotNull(rows[0].parsedGrams), 0.001)
        assertEquals(30.0, checkNotNull(rows[1].parsedGrams), 0.001)
    }

    private fun unsafe(q: String) = runBlocking {
        val rows = preview(q)
        assertTrue(rows.map { it.rawText to it.gramsText }.toString(), rows.none { it.isDbMatched })
    }
    @Test fun zeroGrams() = unsafe("0 g ryżu")
    @Test fun zeroMultiplier() = unsafe("0 razy po 100 g ryżu")
    @Test fun noSilentAbsoluteValue() = unsafe("-50 g ryżu")
    @Test fun zeroDenominator() = unsafe("1/0 kg ryżu")

    private fun noSeparateExcluded(q: String) {
        val rows = DietaVoiceMatcher.parseVoiceItems(q)
        assertEquals(rows.map { it.rawText }.toString(), 1, rows.size)
        assertTrue(rows.single().rawText.contains("jaj", true))
    }
    @Test fun twoExclusions() = noSeparateExcluded("130 g pasty bez ryb i jaj")
    @Test fun commaList() = noSeparateExcluded("130 g pasty bez ryb, nasion i jaj")
    @Test fun anotherCommaList() = noSeparateExcluded("200 g chleba bez mleka, jaj i sera")
    @Test fun explicitAmountEndsExclusionList() {
        val rows = DietaVoiceMatcher.parseVoiceItems("130 g pasty bez ryb i nasion, 2 jajka")
        assertEquals(2, rows.size)
        assertTrue(rows.last().rawText.contains("jaj", true))
    }
    @Test fun percentWithAlternative() = runBlocking {
        val rows = preview("200 ml mleka 3 lub 2 procent")
        assertEquals(rows.map { it.rawText }.toString(), 1, rows.size)
        assertFalse(rows.single().isDbMatched)
        assertNotNull(rows.single().conflict)
    }
}
