package com.bioos.audit

import com.bioos.domain.cooking.CookingVoiceAction as Action
import com.bioos.domain.cooking.CookingVoiceCommands
import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.nutrition.DietaVoiceMatcher
import org.junit.Assert.*
import org.junit.Test

class StepDirectionBoundaryTest {
    private fun command(words: String, expected: Action?) {
        assertEquals(words, expected, CookingVoiceCommands.parse(words))
    }

    @Test fun verbWithStepObject() = command("cofnij krok", Action.Previous)
    @Test fun moveBackByOne() = command("proszę cofnij się o jeden krok", Action.Previous)
    @Test fun stepBeforeDirection() = command("jeden krok wstecz", Action.Previous)
    @Test fun previousPoint() = command("wróć o punkt", Action.Previous)
    @Test fun explicitIndex() = command("cofnij do kroku 4", Action.GoToStep(4))
    @Test fun doNotMove() = command("nie cofaj kroku", null)
    @Test fun embeddedDirection() = command("gdy wystygnie cofnij krok", null)
    @Test fun relativePluralHasNoSingleStepAction() = command("cofnij się o dwa kroki", null)
    @Test fun unqualifiedStepIsNotADirection() = command("krok", null)
    @Test fun avoidImperativeInQuestion() = command("czy mam zrobić krok wstecz?", null)
}

class QuantityBindingTest {
    private fun both(input: String, vararg grams: Double) {
        val kitchen = IngredientDictation.parse(input, allowBareNames = true)
        val diet = DietaVoiceMatcher.parseSpeechResult(input)
        assertEquals(input, grams.toList(), kitchen.entries.map { it.amount.quantity.grams })
        assertEquals(input, grams.toList(), diet.map { it.parsedGrams })
        assertTrue(kitchen.unrecognized.isEmpty())
        assertTrue(diet.none { it.conflict != null })
    }

    private fun clarify(input: String) {
        val kitchen = IngredientDictation.parse(input, allowBareNames = true)
        val diet = DietaVoiceMatcher.parseSpeechResult(input)
        assertTrue(input, kitchen.entries.isEmpty() && kitchen.unrecognized.isNotEmpty())
        assertTrue(input, diet.isNotEmpty() && diet.all { it.conflict != null && it.parsedGrams == null })
    }

    @Test fun replacementIsNotTwoAdditions() = clarify("120 g grzybów zamiast 80 g cebuli")
    @Test fun replacementBeforeAmount() = clarify("zamiast 60 g puree dodaj 40 g groszku")
    @Test fun replacementWithoutUnit() = clarify("dwie marchewki w miejsce trzech buraków")
    @Test fun noReplacement() = both("45 g maku i 80 g sera", 45.0, 80.0)
    @Test fun sharedWeight() = both("po 42 g pora i cebuli", 42.0, 42.0)
    @Test fun sharedWeightWithVerb() = both("dodaj po 16 gramów cukru oraz kakao", 16.0, 16.0)
    @Test fun distributedThree() = both("po 9 g cynamonu i pieprzu oraz imbiru", 9.0, 9.0, 9.0)
    @Test fun packageCountStillMultiplies() = both("trzy paczki po 40 gramów sera", 120.0)
    @Test fun fractionalBase() = both("dwie trzecie 120 gramów arbuza", 80.0)
    @Test fun fractionalOfMeasure() = both("trzy czwarte z 80 g makaronu", 60.0)
    @Test fun typedFraction() = both("1/4 240 g kapusty", 60.0)
    @Test fun mixedNumberStillWorks() = both("1 i 1/2 kg dyni", 1500.0)
    @Test fun fractionOnSecondItem() = both("30 g masła i jedną trzecią 81 g mąki", 30.0, 27.0)
    @Test fun secondaryUnitNotASharedWeight() = clarify("po 45 g ananasa i 20 g mango")
}

class QuantitySourceReviewTest {
    private val jar = com.bioos.domain.products.ProductData(
        id = 4, name = "Dżem",
        nutrients = com.bioos.domain.products.Nutrients100(161.0, 0.4, 0.3, 40.0),
        source = com.bioos.domain.products.ProductSource.OWN
    )

    @Test fun explicitBagSizeIsVisible() {
        assertTrue(IngredientDictation.containsPackageMeasure("cztery torebki po 80 g maku"))
    }

    @Test fun namedCartonHasSource() {
        assertTrue(IngredientDictation.containsPackageMeasure("2 opakowania dżemu o masie 200 g"))
    }

    @Test fun proportionalAmountIsNotAPackage() {
        assertFalse(IngredientDictation.containsPackageMeasure("dwa razy po 150 gramów dyni"))
    }

    @Test fun rematchingCannotBindAnUnresolvedSubstitution() {
        val text = "100 g dżemu zamiast miodu"
        assertEquals("", DietaVoiceMatcher.resolveGramsText(text, "", jar))
    }

    @Test fun aSecondLookupMustNotClearTheConflict() {
        val catalog = object : com.bioos.domain.kitchen.ProductCatalog {
            override suspend fun all() = listOf(jar)
            override suspend fun setPieceWeight(id: Long, grams: Double) = error("Podgląd")
        }
        val row = com.bioos.domain.nutrition.EditableMenuIngredient(1, "100 g dżemu zamiast miodu", "100")
        val item = kotlinx.coroutines.runBlocking { DietaVoiceMatcher.matchAll(listOf(row), catalog).single() }
        assertFalse(item.isDbMatched)
        assertTrue(item.gramsText.isBlank())
        assertNotNull(item.conflict)
    }
}
