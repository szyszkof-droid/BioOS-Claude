package com.bioos.audit

import com.bioos.domain.cooking.CookingVoiceAction
import com.bioos.domain.cooking.CookingVoiceCommands
import com.bioos.domain.cooking.TimerHints
import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.nutrition.DictationReview
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.nutrition.EditableMenuIngredient
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import org.junit.Assert.*
import org.junit.Test

class SpokenDurationVariantTest {
    private fun timer(s: String, minutes: Double) =
        assertEquals(s, CookingVoiceAction.StartTimer(minutes), CookingVoiceCommands.parse(s))

    @Test fun pluralFromStt() = timer("minutnik na 3 kwadransy", 45.0)
    @Test fun wordNumber() = timer("odlicz dwa kwadransy", 30.0)
    @Test fun minutesAfterQuarterHours() = timer("ustaw minutnik na 2 kwadransy i 7 minut", 37.0)
    @Test fun recipeDuration() = assertEquals(60.0, checkNotNull(TimerHints.minutesIn("Odstaw na 4 kwadransy.")), 0.0)
    @Test fun negativeDoesNotStartTimer() = assertNull(CookingVoiceCommands.parse("nie ustawiaj timera na dwa kwadransy"))
    @Test fun unrelatedWord() = assertNull(CookingVoiceCommands.parse("odlicz 2 kwadransowe odcinki"))
    @Test fun regularForm() = timer("odlicz 5 kwadransów", 75.0)
}

class NamedUnitMassTest {
    private fun quantity(text: String, name: String, grams: Double) {
        val kitchen = IngredientDictation.parse(text, allowBareNames = true)
        val rows = DietaVoiceMatcher.parseSpeechResult(text)
        assertTrue(text, kitchen.unrecognized.isEmpty())
        assertEquals(text, 1, kitchen.entries.size)
        assertEquals(text, grams, kitchen.entries.single().amount.quantity.grams)
        assertEquals(text, name, kitchen.entries.single().name)
        assertEquals(text, 1, rows.size)
        assertEquals(text, grams, rows.single().parsedGrams)
        assertTrue(rows.single().rawText.contains(name))
        assertTrue(text, IngredientDictation.containsPackageMeasure(text))
    }

    @Test fun weighedSlicesWithName() = quantity("dwie kromki żytniego na zakwasie po 40 g", "żytniego na zakwasie", 80.0)
    @Test fun containerWithQualifier() = quantity("dwa kubeczki kefiru po 180 g 1,8%", "kefiru 1,8%", 360.0)
    @Test fun aDifferentContainer() = quantity("3 pudełka malin po 125 g", "malin", 375.0)
    @Test fun severalPortions() = quantity("cztery porcje gulaszu po 95 gramów", "gulaszu", 380.0)
    @Test fun countedRolls() = quantity("trzy sztuki pieczywa po 65 g", "pieczywa", 195.0)
    @Test fun measuredSlices() = quantity("3 plasterki boczku po 12,5 g", "boczku", 37.5)
    @Test fun miniatureJars() = quantity("2 słoiczki musu jabłkowego po 75 g", "musu jabłkowego", 150.0)
    @Test fun fiveTins() = quantity("5 puszek fasoli po 100 g", "fasoli", 500.0)
    @Test fun noNameBetween() = quantity("dwie torebki po 75 g kaszy", "kaszy", 150.0)
    @Test fun nameAndExplicitSize() = quantity("pół opakowania płatków o wadze 60 g", "płatków", 30.0)
    @Test fun thirdOfPack() = quantity("1/3 paczki kaszy 300 g", "kaszy", 100.0)
    @Test fun quarterOfPack() = quantity("¼ opakowania soczewicy 800 g", "soczewicy", 200.0)
    @Test fun exactDecimalFraction() = quantity("0,25 butelki soku 400 g", "soku", 100.0)
    @Test fun mixedList() {
        val text = "2 miseczki zupy po 210 g i 35 g chleba"
        assertEquals(listOf(420.0, 35.0), DietaVoiceMatcher.parseSpeechResult(text).map { it.parsedGrams })
        assertEquals(listOf(420.0, 35.0), IngredientDictation.parse(text).entries.map { it.amount.quantity.grams })
    }
    @Test fun implicitCountIsNotADistributor() {
        val rows = DietaVoiceMatcher.parseSpeechResult("2 paczki ryżu 350 g")
        assertTrue(rows.all { it.parsedGrams == null && it.conflict != null })
    }
    @Test fun noDistributionAcrossProducts() {
        val text = "dwa opakowania malin i śliwek po 50 g"
        assertFalse(DietaVoiceMatcher.parseSpeechResult(text).any { it.parsedGrams == 100.0 })
    }
    @Test fun afterTrainingIsNotPerUnit() {
        assertFalse(IngredientDictation.containsPackageMeasure("2 kromki chleba po treningu"))
    }
    @Test fun laterMassNotOwnedByPack() {
        val rows = DietaVoiceMatcher.parseSpeechResult("1/3 paczki kaszy i 120 g ryżu")
        assertEquals(2, rows.size)
        assertNull(rows.first().parsedGrams)
        assertEquals(120.0, rows.last().parsedGrams)
    }
}

class DictatedMeasureReviewTest {
    private val fruit = ProductData(
        id = 14, name = "Śliwka", nutrients = Nutrients100(46.0, 0.7, 0.3, 11.4),
        source = ProductSource.OWN, pieceWeightG = 50.0
    )
    private fun item(raw: String, grams: String = "600") = EditableMenuIngredient(1, raw, grams, fruit)
    private fun review(vararg rows: EditableMenuIngredient) = DictationReview.problems(rows.toList())

    @Test fun dozenNeedsReview() = assertEquals(listOf(0), review(item("12 śliwek")))
    @Test fun countNotWeight() = assertEquals(listOf(1), review(item("20 g śliwek", "20"), item("20 sztuk śliwek", "1000")))
    @Test fun editsSupersedeTheCount() = assertTrue(review(item("20 śliwek").editGrams("305")).isEmpty())
    @Test fun decimalCount() = assertTrue(review(item("1.5 śliwki", "75")).isEmpty())
    @Test fun ordinaryWeight() = assertTrue(review(item("600 g śliwek")).isEmpty())
    @Test fun largeLiquidAmountIsNotAPieceCount() = assertTrue(review(item("700 ml soku", "700")).isEmpty())
    @Test fun breakfastHeaderKeepsDifferentMeasures() {
        val line = "na śniadanie trzy jajka na miękko 50 g szynki z indyka pół czerwonej papryki i łyżeczka masła"
        val names = IngredientDictation.parse(line, allowBareNames = true).entries.map { it.name }
        assertEquals(listOf("jajka na miękko", "szynki z indyka", "czerwonej papryki", "masła"), names)
    }
    @Test fun lunchHeaderIsNotAProduct() {
        val line = "na obiad 130 g dorsza i 150 g ziemniaków"
        assertEquals(listOf("dorsza", "ziemniaków"), IngredientDictation.parse(line).entries.map { it.name })
        assertEquals(listOf(130.0, 150.0), DietaVoiceMatcher.parseSpeechResult(line).map { it.parsedGrams })
    }
    @Test fun headerDoesNotRemovePartOfName() {
        val row = IngredientDictation.parse("40 g płatków na śniadanie").entries.single()
        assertEquals("płatków na śniadanie", row.name)
    }

    @Test fun acceptanceIsBoundToOneRow() {
        val row = item("12 śliwek")
        val accepted = mapOf(row.id to row)
        assertTrue(DictationReview.problems(listOf(row), accepted).isEmpty())
        assertEquals(listOf(0), DictationReview.problems(listOf(row.copy()), accepted))
        val other = row.copy(product = fruit.copy(id = 18, name = "Morela"))
        assertEquals(listOf(0), DictationReview.problems(listOf(other), accepted))
        assertTrue(DictationReview.problems(listOf(row.editGrams("410")), accepted).isEmpty())
    }
    @Test fun countHasAVisibleBasis() {
        val row = item("12 śliwek")
        assertTrue(checkNotNull(DictationReview.conversionNote(row)).contains("50 g"))
        assertNull(DictationReview.conversionNote(row.editGrams("500")))
        assertNull(DictationReview.conversionNote(item("500 g śliwek", "500")))
    }
    @Test fun volumeConveyedSeparately() {
        assertTrue(checkNotNull(DictationReview.conversionNote(item("20 ml soku", "21"))).contains("objętości"))
    }
    @Test fun correctedAfterMealHeader() {
        val rows = DietaVoiceMatcher.parseSpeechResult("na obiad 200 g ryżu jednak 150 i pół awokado")
        assertEquals(2, rows.size)
        assertEquals(150.0, rows.first().parsedGrams)
        assertTrue(rows.last().rawText.contains("awokado"))
    }
    @Test fun adjacentProductIsNotServingMass() {
        val rows = DietaVoiceMatcher.parseSpeechResult("1 plaster szynki 30 g ryżu")
        assertEquals(2, rows.size)
        assertTrue(rows.first().rawText.contains("szynki"))
        assertEquals(30.0, rows.last().parsedGrams)
        assertTrue(rows.last().rawText.contains("ryżu"))
    }
    @Test fun cannotMultiplyExcludedWeight() {
        val rows = DietaVoiceMatcher.parseSpeechResult("2 porcje zupy bez ziemniaków po 110 g")
        assertFalse(rows.any { it.parsedGrams == 220.0 })
    }
}
