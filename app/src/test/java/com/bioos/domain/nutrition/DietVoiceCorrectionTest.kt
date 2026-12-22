package com.bioos.domain.nutrition

import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.Quantity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DietVoiceCorrectionTest {
    private fun corrected(spoken: String, expected: Quantity, shown: String) {
        val kitchen = IngredientDictation.parse(spoken)
        assertEquals(spoken, expected, kitchen.ingredients.single().quantity)
        assertTrue(spoken, kitchen.unrecognized.isEmpty())
        val diet = DietaVoiceMatcher.parseVoiceItems(spoken).single()
        assertEquals(spoken, shown, diet.rawText)
        expected.grams?.let { assertEquals(spoken, it, diet.parsedGrams) }
    }

    @Test fun leadingGrams() = corrected("80 g ryżu jednak 150", Quantity(grams = 150.0), "150 g ryżu")
    @Test fun trailingGrams() = corrected("ryż 65 g jednak 150", Quantity(grams = 150.0), "150 g ryż")
    @Test fun replaceDefaultLookingValue() = corrected("100 g ryżu jednak 180", Quantity(grams = 180.0), "180 g ryżu")
    @Test fun bread() = corrected("2 kromki chleba jednak 3", Quantity(measure = "3 kromki"), "3 kromki chleba")
    @Test fun ham() = corrected("3 plastry szynki jednak 4", Quantity(measure = "4 plastry"), "4 plastry szynki")
    @Test fun oil() = corrected("15 ml oliwy jednak 10", Quantity(measure = "10 ml"), "10 ml oliwy")
    @Test fun butter() = corrected("20 g masła jednak 15", Quantity(grams = 15.0), "15 g masła")
    @Test fun glasses() = corrected("1,5 szklanki mleka jednak 2", Quantity(measure = "2 szklanki"), "2 szklanki mleka")
    @Test fun fractionalKg() = corrected("0,5 kg ryżu jednak 0,25", Quantity(grams = 250.0), "250 g ryżu")
    @Test fun deko() = corrected("25 deko mięsa, poprawka 12,5", Quantity(grams = 125.0), "125 g mięsa")
    @Test fun liters() = corrected("pół litra wody, jednak 0,125", Quantity(measure = "125 ml"), "125 ml wody")
    @Test fun words() = corrected("Dodaj sto gramów ryżu, nie, jednak sto pięćdziesiąt.", Quantity(grams = 150.0), "150 g ryżu")
    @Test fun explicitUnitWins() = corrected("2 kromki chleba jednak 65 g", Quantity(grams = 65.0), "65 g chleba")
    @Test fun explicitPiecesWin() = corrected("90 g jajek jednak 3 sztuki", Quantity(pieces = 3.0), "3 jajek")
    @Test fun explicitNewUnitIsInheritedNext() = corrected("30 g ryżu, jednak 0,5 kg, jednak 0,125", Quantity(grams = 125.0), "125 g ryżu")
    @Test fun onlyLastRowChanges() {
        val spoken = "2 jajka i 80 gramów ryżu jednak 155"
        assertEquals(listOf("2 jajka", "155 g ryżu"), DietaVoiceMatcher.parseVoiceItems(spoken).map { it.rawText })
        assertEquals(listOf(Quantity(pieces = 2.0), Quantity(grams = 155.0)), IngredientDictation.parse(spoken).ingredients.map { it.quantity })
    }

    @Test fun calculateCorrectedMeasuresAfterProductSelection() = runBlocking {
        val catalog = Kit.FakeCatalog(mutableListOf(
            Kit.product(1, "Chleb żytni", n = Kit.rice),
            Kit.product(2, "Szynka", n = Kit.egg),
            Kit.product(3, "Ryż", n = Kit.rice)
        ))
        val cases = mapOf("2 kromki chleba jednak 3" to "105", "3 plastry szynki jednak 4" to "60",
            "ryż 65 g jednak 150" to "150", "0,5 kg ryżu jednak 0,25" to "250")
        for ((text, expected) in cases) {
            val row = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(text), catalog).single()
            assertNotNull(text, row.product)
            assertEquals(text, expected, row.gramsText)
        }
    }

    @Test fun unknownUnitRequiresConfirmationEvenAfterMatching() = runBlocking {
        val input = DietaVoiceMatcher.parseVoiceItems("ryż jednak 150")
        assertNull(input.single().parsedGrams)
        val row = DietaVoiceMatcher.matchAll(input, Kit.FakeCatalog()).single()
        assertNull(row.parsedGrams)
        assertTrue(row.rawText, row.rawText.contains("150"))
    }

    @Test fun unsupportedCorrectionDoesNotInventDefault() = runBlocking {
        val row = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems("pół kostki twarogu jednak 2"),
            Kit.FakeCatalog(mutableListOf(Kit.product(1, "Twaróg", n = Kit.cottage)))).single()
        assertNull(row.parsedGrams)
        assertTrue(row.rawText, "kostki" in row.rawText)
    }

    @Test fun correctionWithoutTargetDoesNotProduceMeal() {
        val rows = DietaVoiceMatcher.parseVoiceItems("jednak 150")
        assertTrue(rows.toString(), rows.isEmpty() || rows.all { it.parsedGrams == null })
    }

    @Test fun fractionalPieceIsNotRoundedBeforeMultiplication() = runBlocking {
        val banana = Kit.product(7, "Banan", n = Kit.rice, piece = 120.0)
        val row = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems("1 banan jednak 0,25"),
            Kit.FakeCatalog(mutableListOf(banana))).single()
        assertEquals("30", row.gramsText)
    }

    @Test fun unknownPieceWeightCannotUseDefaultOrReappearOnReselection() {
        val p = Kit.product(1, "Produkt", n = Kit.rice)
        val row = DietaVoiceMatcher.parseVoiceItems("2 sztuki produktu, jednak 5").single()
        assertNull(row.parsedGrams)
        assertEquals("", DietaVoiceMatcher.resolveGramsText(row, p))
        val missing = DietaVoiceMatcher.parseVoiceItems("produkt jednak 5").single()
        assertEquals("", DietaVoiceMatcher.resolveGramsText(missing, p.copy(pieceWeightG = 50.0)))
    }

    @Test fun decimalCommaAndMultipleCorrectionsDoNotAffectPercentage() {
        corrected("200 ml mleka 3,2%, jednak 0,5 l, jednak 0,125", Quantity(measure = "125 ml"), "125 ml mleka 3,2%")
    }

    @Test fun editingAnUnresolvedCorrectionRequiresAnActualProductAndGrams() {
        val initial = DietaVoiceMatcher.parseVoiceItems("ryż jednak 150").single()
        val valid = initial.copy(rawText = "150 g ryżu")
        val rice = Kit.product(7, "Ryż", n = Kit.rice)
        assertTrue(initial.needsUnitConfirmation)
        assertFalse(valid.needsUnitConfirmation)
        assertEquals("150", DietaVoiceMatcher.resolveGramsText(valid, rice))
        for (text in listOf("ryż", "150 g", "jednak 150 g", "0 g ryżu", "6000 g ryżu", "150 g ryżu, 2 jajka")) {
            val edited = valid.copy(rawText = text)
            assertTrue(text, edited.needsUnitConfirmation)
            assertEquals(text, "", DietaVoiceMatcher.resolveGramsText(edited, rice))
        }
    }
}
