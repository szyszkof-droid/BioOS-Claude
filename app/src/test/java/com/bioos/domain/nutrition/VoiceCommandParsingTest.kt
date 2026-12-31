package com.bioos.domain.nutrition

import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.SpeechEdit
import com.bioos.domain.kitchen.SpeechEdits
import org.junit.Assert.*
import org.junit.Test

class VoiceCommandParsingTest {
    private fun split(text: String, expected: Quantity, second: String) {
        val kitchen = IngredientDictation.parse(text)
        assertEquals(text, listOf(expected, Quantity(pieces = 0.5)), kitchen.ingredients.map { it.quantity })
        assertEquals(second, kitchen.ingredients.last().product)
        val rows = DietaVoiceMatcher.parseVoiceItems(text)
        assertEquals(2, rows.size)
        assertEquals("0.5 $second", rows.last().rawText)
        assertEquals(if (expected.grams == null) "3 jajka" else "150 g ryżu", rows.first().rawText)
    }

    @Test fun newHalfAvocado() = split("100 g ryżu jednak 150 i pół awokado", Quantity(grams = 150.0), "awokado")
    @Test fun newHalfBanana() = split("2 jajka poprawka 3 i pół banana", Quantity(pieces = 3.0), "banana")
    @Test fun trailingHalfIsFractionOfCorrection() {
        val text = "sto gramów kaszy jednak dwadzieścia i pół"
        assertEquals(20.5, IngredientDictation.parse(text).ingredients.single().quantity.grams)
        assertEquals(20.5, DietaVoiceMatcher.parseVoiceItems(text).single().parsedGrams)
    }
    @Test fun absurdCorrectionIsUnresolved() {
        val text = "0,5 kg ryżu jednak 250"
        val row = DietaVoiceMatcher.parseVoiceItems(text).single()
        assertNull(row.parsedGrams)
        assertTrue(row.needsUnitConfirmation)
        assertNotNull(IngredientDictation.parse(text).entries.single().amount.missingUnitFor)
    }
    @Test fun spokenScaleHasDirection() {
        assertEquals(SpeechEdit.ScalePortions(0.5, null), SpeechEdits.parse("zmniejsz porcje razy 2"))
        assertEquals(SpeechEdit.ScalePortions(2.0, null), SpeechEdits.parse("zwiększ porcje dwukrotnie"))
    }
    @Test fun abbreviationAndVulgarFractionAreOneIngredient() {
        val list = IngredientDictation.parse("- 1 szklanka mleka\n- ¾ szklanki wody (np. gazowanej)\n- 2 jajka", true)
        assertEquals(3, list.entries.size)
        assertTrue(list.unrecognized.isEmpty())
        assertEquals("wody", list.entries[1].name)
        assertEquals("0.75 szklanki", list.entries[1].amount.quantity.measure)
    }
}
