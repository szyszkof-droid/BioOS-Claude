package com.bioos.audit

import com.bioos.domain.dishes.QuantityParser
import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.nutrition.DietaVoiceMatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SpokenMassUnitTest {
    private fun mass(text: String, product: String, expected: Double, piece: Double? = null) = runBlocking {
        val p = Kit.product(817, product, n = Kit.egg, piece = piece)
        val rows = DietaVoiceMatcher.parseSpeechResult(text)
        val grams = DietaVoiceMatcher.resolveGramsText(rows.single(), p)
        assertEquals(text, expected, grams.replace(',', '.').toDoubleOrNull())
        val result = DietaVoiceMatcher.matchAll(rows, Kit.FakeCatalog(mutableListOf(p))).single()
        assertEquals(text, expected, result.parsedGrams)
        assertEquals(text, expected, IngredientDictation.parse(text, true).entries.single().amount.quantity.grams)
    }

    @Test fun halfKiloWithoutPieceWeight() = mass("pół kilo kurczaka", "Kurczak", 500.0)
    @Test fun notHalfOfOneFruit() = mass("pół kilo banana", "Banan", 500.0, 118.0)
    @Test fun singularKilo() = mass("kilo jabłek", "Jabłko", 1000.0, 180.0)
    @Test fun neverTwoRolls() = mass("2 kilo bułek", "Bułka", 2000.0, 60.0)
    @Test fun countAfterName() = mass("truskawek 1,25 kilo", "Truskawki", 1250.0)
    @Test fun decimalComma() = mass("0,5 kilo ryżu", "Ryż", 500.0)
    @Test fun deka() = mass("20 deka szynki", "Szynka", 200.0, 15.0)
    @Test fun deko() = mass("osiem deko szynki", "Szynka", 80.0, 15.0)
    @Test fun longKilogram() = mass("pół kilograma banana", "Banan", 500.0, 118.0)
    @Test fun shortKg() = mass("pół kg banana", "Banan", 500.0, 118.0)
    @Test fun correctionKeepsKilo() = mass("0,5 kilo ryżu jednak 0,25", "Ryż", 250.0)
    @Test fun correctionReplacesUnit() = mass("0,5 kilo ryżu jednak 250 g", "Ryż", 250.0)
    @Test fun kitchenRecipeSharesUnitScale() {
        assertEquals(1250.0, QuantityParser.parse("1,25 kilo kaszy").grams)
        assertEquals(250.0, QuantityParser.parse("25 deka marchewki").grams)
        assertEquals(120.0, QuantityParser.parse("12 deko masła").grams)
    }

    @Test fun wordBoundaries() {
        for (text in listOf("2 kilometry", "5 kilokalorii", "3 dekoracje", "6 dekad")) {
            assertNull(text, QuantityParser.parse(text).grams)
        }
    }

    @Test fun preserveHalfPiece() {
        val item = IngredientDictation.parse("pół bułki", true).entries.single()
        assertEquals(.5, item.amount.quantity.pieces)
        assertNull(item.amount.quantity.grams)
    }

    @Test fun countDoesNotTurnIntoGramsAtAnArbitraryLimit() {
        val p = Kit.product(883, "Bułka", n = Kit.rice, piece = 60.0)
        for (n in listOf(25, 26, 30, 31, 80)) {
            val count = DietaVoiceMatcher.parseSpeechResult("$n sztuk bułek").single()
            assertEquals((n * 60).toString(), DietaVoiceMatcher.resolveGramsText(count, p))
            val ambiguous = DietaVoiceMatcher.parseSpeechResult("bułka $n").single()
            assertTrue(ambiguous.needsUnitConfirmation)
            assertEquals("", DietaVoiceMatcher.resolveGramsText(ambiguous, p))
        }
    }
}
