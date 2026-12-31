package com.bioos.audit

import com.bioos.domain.kitchen.*
import com.bioos.domain.nutrition.AiMenuIngredients
import com.bioos.domain.nutrition.DietaVoiceMatcher
import org.junit.Assert.*
import org.junit.Test

class SpokenAmountsBoundaryTest {
    @Test fun leadingClockAndFractionDoNotAddAnotherIngredient() {
        val phrase = "O godzinie 17:05, wypiłem około trzy czwarte szklanki kefiru"
        val entry = IngredientDictation.parse(phrase, allowBareNames = true).entries.single()
        assertEquals("kefiru", entry.name)
        assertEquals(1, DietaVoiceMatcher.parseSpeechResult(phrase).size)
        val q = com.bioos.domain.dishes.QuantityParser.parse(requireNotNull(entry.amount.quantity.measure))
        assertEquals(.75, requireNotNull(q.houseCount), 1e-8)
    }

    @Test fun trailingNumberRequiresUnitEvenForSmallAmount() {
        val entry = IngredientDictation.parse("papryka 9", true).entries.single()
        assertEquals("9", entry.amount.missingUnitFor)
        assertNull(entry.amount.quantity.pieces)
        assertTrue(DietaVoiceMatcher.parseSpeechResult("papryka 9").single().needsUnitConfirmation)
    }

    @Test fun explicitUnitTakesPriorityAfterRephrasing() {
        val entry = IngredientDictation.parse("0,4 kg marchwi, a właściwie 290 g", true).entries.single()
        assertEquals(290.0, requireNotNull(entry.amount.quantity.grams), 0.0001)
    }

    @Test fun numbersInsideProductNamesAreNotPortions() {
        val product = ProductPhrase.split("pieczywo 6 ziaren")
        assertNull(product.measure)
        assertEquals("pieczywo 6 ziaren", product.name)
        val entry = IngredientDictation.parse("130 g pieczywa 6 ziaren", true).entries.single()
        assertEquals(130.0, requireNotNull(entry.amount.quantity.grams), 0.0001)
        assertEquals("pieczywa 6 ziaren", entry.name)
        assertEquals(1, DietaVoiceMatcher.parseSpeechResult("130 g pieczywa 6 ziaren").size)
    }

    @Test fun leadingUnitCannotStealFirstLetter() {
        assertEquals("limonki", AiMenuIngredients.searchQueryFor("2 limonki"))
        assertEquals("grejpfruty", AiMenuIngredients.searchQueryFor("2 grejpfruty"))
        assertEquals("gruszki", AiMenuIngredients.searchQueryFor("12g gruszki"))
    }

    @Test fun noAssumedMassForMissingQuantity() {
        assertEquals("", AiMenuIngredients.extractGramsHint("ocet"))
        assertEquals("100", AiMenuIngredients.extractGramsHint("100 g octu"))
    }

    @Test fun nonIngredientCountsDoNotBecomeFood() {
        val parts = listOf("weź 6 kubków", "będę o 11", "przygotuj 5 misek")
        assertEquals(parts, IgnoredGuard.reclassify(parts).ignored)
    }

    @Test fun blendedFoodsDoNotAcquireLiquidDensity() {
        for (name in listOf("Pasta z oliwy", "herbatniki z miodem", "czekolada z mlekiem", "płatki z jogurtem")) {
            assertNull(name, LiquidDensity.of(name))
        }
    }

    @Test fun weightDefinitionIsOneStatement() {
        for (text in listOf("jedna śliwka waży 30 g", "jeden seler to 300 g")) {
            assertEquals(listOf(text), InputCoverage.splitAtQuantities(text))
        }
        assertEquals(2, InputCoverage.splitAtQuantities("jeden seler 300 g ryżu").size)
    }

    @Test fun decimalCommaDoesNotAbsorbTheNextQuantity() {
        assertEquals("1,25, 30 ml", SpokenAmounts.numeric("1,25, 30 ml"))
        assertEquals("2,5%, 10 g", SpokenAmounts.numeric("2 , 5 %, 10 g"))
    }

    @Test fun onlyASeparateWordCanIndicateDrinkType() {
        assertNotNull(LiquidDensity.of("BioCola"))
        assertNull(LiquidDensity.of("Broccoli"))
        assertNull(LiquidDensity.of("Cukierki o smaku coli"))
    }

    @Test fun oneAfterANounDoesNotConfirmAnUnlabelledWeight() {
        assertEquals("1 seler", DietaVoiceMatcher.parseVoiceItems("seler jeden").single().rawText)
        assertTrue(DietaVoiceMatcher.parseSpeechResult("seler 65").single().needsUnitConfirmation)
    }

    @Test fun pluralAmountsAreNotDiscardedOnFoodCommand() {
        val request = LocalKitchenRequest.parse("50 g szpinaku i daj 3 pomidory")
        assertNull(request.hint)
        assertEquals(2, IngredientDictation.parse(request.ingredients, true).entries.size)
    }
}
