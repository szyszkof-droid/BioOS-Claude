package com.bioos.data.kitchen

import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.nutrition.DietaVoiceMatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class QuantityScopeTest {
    private fun amount(text: String, grams: Double) = runBlocking {
        val row = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseSpeechResult(text), Kit.FakeCatalog()).single()
        assertTrue(text, row.isDbMatched)
        assertEquals(text, grams, checkNotNull(row.parsedGrams), 0.001)
        val ingredient = IngredientDictation.parse(text, allowBareNames = true).ingredients.single()
        assertEquals(text, grams, checkNotNull(ingredient.quantity.grams), 0.001)
    }

    private fun excluded(text: String) = runBlocking {
        val rows = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseSpeechResult(text), Kit.FakeCatalog())
        assertFalse(text, rows.any { it.isDbMatched })
        assertTrue(text, IngredientDictation.parse(text, allowBareNames = true).ingredients.isEmpty())
    }

    @Test fun spacedQuarter() = amount("1 / 4 kg masła", 250.0)
    @Test fun unevenSpaces() = amount("3/  4 kg ryżu", 750.0)
    @Test fun plainFraction() = amount("3/4 kg ryżu", 750.0)
    @Test fun doubleMixed() = amount("2 razy po 1 i 1/4 kg masła", 2500.0)
    @Test fun mixedWithoutMultiplier() = amount("1 i 1 / 2 kg ryżu", 1500.0)
    @Test fun explicitProduct() = amount("3 razy po 50 g masła", 150.0)
    @Test fun halfBag() = amount("pół paczki 200 g masła", 100.0)
    @Test fun quarterPack() = amount("1/4 opakowania 400 g ryżu", 100.0)
    @Test fun explicitPack() = amount("2 opakowania po 125 g ryżu", 250.0)

    @Test fun negativeButter() = excluded("bez 15 g masła")
    @Test fun refuseButter() = excluded("nie chcę dodawać 45 gramów masła")
    @Test fun refuseRice() = excluded("nie chcę dodać 150 gramów ryżu")
    @Test fun zeroDivisor() = excluded("1 / 0 kg ryżu")
    @Test fun keepNextClause() = runBlocking {
        val rows = DietaVoiceMatcher.matchAll(
            DietaVoiceMatcher.parseSpeechResult("bez 50 g masła, dodaj 25 g ryżu"), Kit.FakeCatalog()
        ).filter { it.isDbMatched }
        assertEquals(25.0, checkNotNull(rows.single().parsedGrams), 0.001)
    }

    private fun scope(text: String, excluded: String) {
        val parts = DietaVoiceMatcher.parseSpeechResult(text)
        assertEquals(parts.joinToString { it.rawText }, 2, parts.size)
        assertTrue(parts.first().rawText.contains(excluded))
        assertTrue(parts.first().rawText.contains("bez"))
        assertEquals(55.0, checkNotNull(parts.last().parsedGrams), 0.001)
    }

    @Test fun repeatedConditions() = scope("70 g bułki bez jaj i bez mleka, 55 g ryżu", "mleka")
    @Test fun trailingAmount() = scope("sos bez jaj i mleka 120 g, 55 g ryżu", "mleka")
    @Test fun trailingFish() = scope("zupa bez selera i ryb 125 g, 55 g ryżu", "ryb")
    @Test fun repeatedAllergens() = scope("30 g ciasta bez kakao i bez orzechów, 55 g ryżu", "orzechów")
    @Test fun singleCondition() = scope("50 g pasty bez soi, 55 g ryżu", "soi")
}
