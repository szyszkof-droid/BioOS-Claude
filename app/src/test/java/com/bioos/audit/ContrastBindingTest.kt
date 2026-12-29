package com.bioos.audit

import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.nutrition.DietaVoiceMatcher
import org.junit.Assert.*
import org.junit.Test

class ContrastBindingTest {
    private fun clarify(input: String) {
        val diet = DietaVoiceMatcher.parseSpeechResult(input)
        val kitchen = IngredientDictation.parse(input, allowBareNames = true)
        assertTrue(input, diet.isNotEmpty() && diet.all { it.conflict != null && it.parsedGrams == null })
        assertTrue(input, kitchen.entries.isEmpty() && kitchen.unrecognized.isNotEmpty())
    }

    private fun positive(text: String, vararg amounts: Double) {
        val diet = DietaVoiceMatcher.parseSpeechResult(text)
        val kitchen = IngredientDictation.parse(text, allowBareNames = true)
        assertEquals(text, amounts.toList(), diet.map { it.parsedGrams })
        assertEquals(text, amounts.toList(), kitchen.entries.map { it.amount.quantity.grams })
        assertTrue(diet.none { it.conflict != null } && kitchen.unrecognized.isEmpty())
        assertFalse(kitchen.entries.any { it.name.contains("do tego") })
        assertFalse(diet.any { it.rawText.contains("do tego") })
    }

    @Test fun contrastingGrams() = clarify("pięć gramów cukru lecz nie 60 g dżemu")
    @Test fun negativeAlternativeAfterComma() = clarify("sto gramów kaszy, a nie dwieście gramów masła")
    @Test fun afterCountedItems() = clarify("dwa jajka ale nie 3 kromki chleba")
    @Test fun postfixedWeight() = clarify("ryż 18 g a nie 40 g sera")
    @Test fun unmeasuredAlternative() = clarify("50 g mąki a nie soli")
    @Test fun adjectiveInsteadOfNewItem() = clarify("40 ml śmietanki słodkiej a nie kwaśnej")
    @Test fun invertedConnector() = clarify("220 g wołowiny nie zaś 250 g wieprzowiny")
    @Test fun spellingVariant() = clarify("dwa pomidory NIE ZAS 300 g passaty")
    @Test fun punctuationBetweenAlternatives() = clarify("12 ml octu, ale nie masła")
    @Test fun clearCorrection() = positive("150 g sera, a nie jednak 125 g", 125.0)
    @Test fun pauseInCorrection() = positive("100 g ryżu, nie, jednak 200", 200.0)
    @Test fun clearAddition() = positive("100 g pomidora i 50 g cebuli", 100.0, 50.0)
    @Test fun explicitAddition() = positive("100 g pomidora i do tego 50 g cebuli", 100.0, 50.0)
    @Test fun additionalMeasuredFood() = positive("sok 80 g, do tego 40 g jabłka", 80.0, 40.0)
    @Test fun spokenAddition() = positive("90 g cukru a do tego pięć gramów soli", 90.0, 5.0)
    @Test fun noContrastInName() = positive("150 g mleka niesłodzonego", 150.0)
    @Test fun noInferredSecondFood() = positive("100 g chleba bez mleka", 100.0)
    @Test fun exclusionCommandKeepsFirst() {
        val input = "120 g sera ale nie dodawaj 30 g masła"
        val rows = DietaVoiceMatcher.parseSpeechResult(input)
        assertEquals(listOf(120.0), rows.mapNotNull { it.parsedGrams })
        val list = IngredientDictation.parse(input, allowBareNames = true)
        assertEquals(listOf(120.0), list.entries.map { it.amount.quantity.grams })
    }
}
