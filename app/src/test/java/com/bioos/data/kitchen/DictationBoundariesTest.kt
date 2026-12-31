package com.bioos.data.kitchen

import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.RuleFallback
import com.bioos.domain.nutrition.DietaVoiceMatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DictationBoundariesTest {
    @Test fun manualChoiceCannotCertifyAnUnlistedExclusion() {
        val card = Kit.product(60, "Kefir bez laktozy", n = Kit.rice)
        assertTrue(DietaVoiceMatcher.needsLabelCheck("150 g kefiru bez laktozy i cukru", card))
        assertTrue(DietaVoiceMatcher.needsLabelCheck("kefir bez cukru", card.copy(name = "Kefir z cukrem")))
        assertFalse(DietaVoiceMatcher.needsLabelCheck("kefir bez laktozy", card))
        assertFalse(DietaVoiceMatcher.needsLabelCheck("150 g kefiru", card))
    }

    private fun mass(text: String, expected: Double) = runBlocking {
        val items = DietaVoiceMatcher.parseVoiceItems(text)
        val catalog = Kit.FakeCatalog(mutableListOf(
            Kit.product(40, "Masło", n = Kit.butter),
            Kit.product(41, "Kurczak", n = Kit.rice),
            Kit.product(42, "Ryż", n = Kit.rice)
        ))
        val rows = DietaVoiceMatcher.matchAll(items, catalog)
        assertEquals(text, 1, rows.size)
        assertTrue(text, rows.single().isDbMatched)
        assertEquals(text, expected, rows.single().parsedGrams!!, 0.001)
        val kitchen = IngredientDictation.parse(text, allowBareNames = true)
        assertEquals(text, 1, kitchen.entries.size)
        assertEquals(text, expected, kitchen.ingredients.single().quantity.grams!!, 0.001)
    }

    @Test fun packsOfButter() = mass("cztery opakowania po pięćdziesiąt gramów masła", 200.0)
    @Test fun mixedNumberOfMeat() = mass("trzy razy po 0,15 kg kurczaka", 450.0)
    @Test fun bagsOfRice() = mass("pięć torebek po osiemdziesiąt gramów ryżu", 400.0)
    @Test fun compoundSpokenMass() = mass("dwa razy po sto dwadzieścia pięć gramów ryżu", 250.0)
    @Test fun bulletIsNotMinus() = mass("- 40 g ryżu", 40.0)
    @Test fun quarterTimesFour() = mass("cztery razy po ćwierć kilograma ryżu", 1000.0)

    @Test fun countedProductsHaveNoUnitToken() {
        val result = IngredientDictation.parse("trzy razy po dwa jajka")
        assertEquals(6.0, result.ingredients.single().quantity.pieces!!, 0.001)
    }

    @Test fun competingMassAndVolumeRequireCorrection() = unsafe("100 g oliwa 15 ml", "80 g mleka 200 ml")

    @Test fun negativeAmountsDoNotBecomePositive() = unsafe("-20 g masła", "minus trzydzieści gramów ryżu", "−10 g kurczaka")
    @Test fun divisionByZeroRemainsUnresolved() = unsafe("3/0 kg masła", "2 / 0 kg ryżu")
    @Test fun failedMultiplicationDoesNotKeepOneFactor() = unsafe("zero razy po 70 g ryżu", "0 × 15 g masła", "3 razy po 0 g ryżu")
    @Test fun negatedActionsCannotAddFood() = unsafe("nie dodawaj 150 g masła", "nie dorzucaj 100 gramów ryżu")
    @Test fun unmeasuredSeasoningIsNotAHundredGrams() = unsafe("sól do smaku", "sól i pieprz do smaku")

    @Test fun incompleteMultiplicationDoesNotKeepNextMass() =
        unsafe("3 razy pod 5 kg ryżu", "2 razy razy 100 g masła")

    @Test fun incompleteSpicePhraseDoesNotDefaultToOneHundredGrams() {
        val salt = Kit.product(80, "Sól kuchenna", n = Kit.rice)
        assertEquals("", DietaVoiceMatcher.resolveGramsText("na soli", "", salt))
        assertEquals("2", DietaVoiceMatcher.resolveGramsText("2 g soli", "", salt))
    }

    @Test fun translatedSeasoningNeedsAnAmountEvenWithAnIncompleteTranscript() {
        for ((i, pair) in listOf("Salt, table" to "Sól kuchenna", "Spices, cinnamon, ground" to "Cynamon mielony").withIndex()) {
            val card = Kit.product(81L + i, pair.first, n = Kit.rice)
                .copy(source = com.bioos.domain.products.ProductSource.USDA, polishLabel = pair.second)
            val fragment = listOf("na soli", "z cynamonem")[i]
            assertEquals("", DietaVoiceMatcher.resolveGramsText(fragment, "100", card))
            assertEquals("0.5", DietaVoiceMatcher.resolveGramsText("0,5 g " + pair.second, "", card))
        }
    }

    @Test fun openRangeRequiresOneAmount() = unsafe("120 do 185 g ryżu", "60 do 80 ml mleka")
    @Test fun rangeWrittenWithDashCannotSelectTheUpperEnd() = unsafe("80–140 g ryżu", "50-75 g masła")
    @Test fun bothEndsWithUnitsAreStillARange() = unsafe("70 g do 100 g ryżu", "0,1 kg do 0,2 kg masła")
    @Test fun ordinaryMeasuredPortionStillResolves() = mass("75 g masła", 75.0)

    private fun sameHalf(expanded: String, compact: String) {
        val expected = IngredientDictation.parse(compact, allowBareNames = true)
        assertTrue(expected.entries.isNotEmpty())
        assertEquals(expected, IngredientDictation.parse(expanded, allowBareNames = true))
        assertEquals(DietaVoiceMatcher.parseSpeechResult(compact), DietaVoiceMatcher.parseSpeechResult(expanded))
    }

    @Test fun halfAFruit() = sameHalf("połowa banana i dwie gruszki", "pół banana i dwie gruszki")
    @Test fun halfAJar() = sameHalf("dodaj połowę słoika miodu", "dodaj pół słoika miodu")
    @Test fun halfAtTheEndOfAList() = sameHalf("10 g masła i połowa jabłka", "10 g masła i pół jabłka")
    @Test fun halfDoesNotChangeTheInsideOfAWord() {
        val row = DietaVoiceMatcher.parseSpeechResult("80 g kiełbasy półsuchej").single()
        assertTrue(row.rawText.contains("półsuchej"))
    }

    private fun askAboutToppings(text: String) = runBlocking {
        val catalog = Kit.FakeCatalog(mutableListOf(Kit.product(9, "Chleb", n = Kit.rice)))
        val rows = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseSpeechResult(text), catalog)
        val bread = rows.single()
        assertFalse(bread.isDbMatched)
        assertTrue(bread.conflict.orEmpty().contains("iloś"))
        assertTrue(bread.rawText.contains("chleba"))
    }

    @Test fun spreadsWithoutAmounts() = askAboutToppings("2 kromki chleba z twarogiem i rzodkiewką")
    @Test fun sandwichNeedsSeparateQuantities() = askAboutToppings("3 kromki chleba z serem i ogórkiem")
    @Test fun measuredSeasoningAfterConjunctionIsUnchanged() {
        val rows = DietaVoiceMatcher.parseSpeechResult("80 g szpinaku i 2 g soli")
        assertEquals(2, rows.size)
        assertEquals("2", rows.last().gramsText)
    }

    private fun seasoningList(text: String, first: String) {
        val rows = DietaVoiceMatcher.parseSpeechResult(text)
        assertEquals(text, 3, rows.size)
        assertTrue(rows.first().rawText.endsWith(first))
        assertTrue(rows.drop(1).all { it.gramsText.isBlank() })
    }

    @Test fun listAfterMeasuredVegetables() = seasoningList("80 g brokułów sól i pieprz do smaku", "brokułów")
    @Test fun listAfterMeasuredProtein() = seasoningList("150 g tofu bazylia oraz oregano do smaku", "tofu")
    @Test fun excludeSeasoningsWithoutMakingANewIngredient() {
        val rows = DietaVoiceMatcher.parseSpeechResult("120 g tuńczyka bez soli i pieprzu")
        assertEquals(1, rows.size)
        assertTrue(rows.single().rawText.contains("bez soli"))
    }

    @Test fun halfByMassAfterTheName() = mass("pół opakowania ryżu o masie 250 g", 125.0)
    @Test fun multiplePacksWithTrailingWeight() = mass("3 torebki ryżu o wadze 0,08 kg", 240.0)
    @Test fun singlePackByWeight() = mass("1 paczka masła o masie 180 g", 180.0)
    @Test fun unstatedPackWeightDoesNotImplyTheWholePack() =
        unsafe("pół opakowania ryżu o masie dwustu pięćdziesięciu gramów", "pół paczki masła o wadze nieznanej")

    private fun requireName(fragment: String) = runBlocking {
        val catalog = Kit.FakeCatalog(mutableListOf(
            Kit.product(28, "Multi 0.62 g, Nycoplus", n = Kit.rice),
            Kit.product(29, "Sok 250 ml", n = Kit.rice)
        ))
        val parsed = DietaVoiceMatcher.parseSpeechResult(fragment)
        val rows = DietaVoiceMatcher.matchAll(parsed, catalog)
        val item = rows.single()
        assertNull(item.product)
        assertTrue(item.localCandidates.isEmpty())
        assertTrue(item.gramsText.isBlank())
        assertFalse(item.conflict.isNullOrBlank())
    }

    @Test fun noProductNameAfterTruncation() = requireName("50 g")
    @Test fun noBeverageWithoutAName() = requireName("250 ml")
    @Test fun spokenGramsAreNotASearchPhrase() = requireName("czterdzieści gramów")
    @Test fun namedWeightStillIndicatesAProduct() = mass("50 g ryżu", 50.0)

    private fun unsafe(vararg texts: String) = runBlocking {
        for (text in texts) {
            val rows = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(text), Kit.FakeCatalog())
            assertTrue(text, rows.none { it.isDbMatched })
            assertTrue(text, IngredientDictation.parse(text, allowBareNames = true).entries.none { it.amount.quantity.grams != null })
            assertTrue(text, RuleFallback.parse(text).calls.isEmpty())
        }
    }

    @Test fun exclusionListEndsWithNewMeasuredIngredient() {
        val text = "80 g sosu bez soi, orzechów, mleka i sera, 40 g ryżu"
        val rows = DietaVoiceMatcher.parseVoiceItems(text)
        assertEquals(2, rows.size)
        assertTrue(rows.first().rawText.contains("sera"))
        assertTrue(rows.last().rawText.contains("ryżu"))
        assertEquals(2, IngredientDictation.parse(text, allowBareNames = true).entries.size)
    }

    @Test fun percentagesRequireOneDecisionButKeepIndependentQuantity() = runBlocking {
        val rows = DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems("100 ml mleka 1 albo 2 procent i 80 g ryżu"), Kit.FakeCatalog())
        assertEquals(2, rows.size)
        assertNotNull(rows.first().conflict)
        assertFalse(rows.first().isDbMatched)
        assertEquals(80.0, rows.last().parsedGrams!!, 0.001)
    }
}
