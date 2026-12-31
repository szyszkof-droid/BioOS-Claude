package com.bioos.data.kitchen

import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.kitchen.*
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.nutrition.DictationReview
import com.bioos.domain.products.MultiProductPhotoParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/**
 * Etap 13. Kryteria zachowania i kontrole, w tym przypadki, które mogą być czerwone na 1af2869.
 * Prawdziwe parsery i syntetyczne produkty. Bez mikrofonu, zapisów, zdjęć lub sieci.
 */
class SonnetVoiceEtap13Test {
    private fun catalog() = Kit.FakeCatalog(mutableListOf(
        Kit.product(41, "Olej rzepakowy", n = Kit.butter),
        Kit.product(42, "Masło", n = Kit.butter),
        Kit.product(43, "Ryż", n = Kit.rice),
        Kit.product(44, "Banan", n = Kit.rice).copy(pieceWeightG = 118.0)
    ))

    private suspend fun preview(text: String) =
        DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseSpeechResult(text), catalog())

    private fun missingQuantity(text: String) = runBlocking {
        val rows = preview(text)
        assertEquals(text, 1, rows.size)
        val r = rows.single()
        assertTrue(text, r.rawText.isNotBlank())
        assertFalse("Nie wolno uznać domyślnej porcji za potwierdzoną: $text", r.isDbMatched)
        assertTrue(text, r.conflict != null || r.needsUnitConfirmation ||
            (r.product != null && r.parsedGrams == null))
    }

    private fun exact(text: String, id: Long, grams: Double) = runBlocking {
        val r = preview(text).single()
        assertTrue(text, r.isDbMatched)
        assertEquals(text, id, checkNotNull(r.product).id)
        assertEquals(text, grams, checkNotNull(r.parsedGrams), 0.001)
    }

    @Test fun bareOil() = missingQuantity("olej rzepakowy")
    @Test fun bareButter() = missingQuantity("masło")
    @Test fun lostCountLeavesPlural() = missingQuantity("banany")
    @Test fun explicitHundredIsValid() = exact("100 g oleju rzepakowego", 41L, 100.0)
    @Test fun twoBananasStillHaveAPieceWeight() = exact("dwa banany", 44L, 236.0)
    @Test fun threeQuartersOfOneBanana() = exact("trzy czwarte banana", 44L, 88.5)
    @Test fun correctionWithoutJednak() = exact("180 g ryżu, nie, 125 g", 43L, 125.0)
    @Test fun conversationalCorrection() = exact("220 g ryżu, a właściwie 175 g", 43L, 175.0)
    @Test fun approximateSpeech() = exact("około 160 gramów ryżu", 43L, 160.0)

    private fun separateVeto(text: String) = runBlocking {
        val rows = preview(text).filter { it.isDbMatched }
        assertEquals(text, 1, rows.size)
        assertEquals(text, 43L, checkNotNull(rows.single().product).id)
        assertEquals(text, 85.0, checkNotNull(rows.single().parsedGrams), 0.001)
        val kitchen = IngredientDictation.parse(text, allowBareNames = true).entries
        assertEquals(text, 1, kitchen.size)
        assertTrue(text, kitchen.single().name.startsWith("ryż", ignoreCase = true))
        assertEquals(text, 85.0, checkNotNull(kitchen.single().amount.quantity.grams), 0.001)
    }

    @Test fun omitOil() = separateVeto("85 g ryżu bez 12 g oleju rzepakowego")
    @Test fun anotherNegativeAction() = separateVeto("85 g ryżu nie doliczaj 15 g masła")
    @Test fun beforePositiveAction() = separateVeto("nie dodawaj 30 g masła dodaj 85 g ryżu")

    @Test fun uncertainQuestionCannotBecomeAnIngredient() {
        val req = LocalKitchenRequest.parse("podmienisz na kaszę")
        assertTrue(req.ingredients.isBlank())
        assertNull(req.command)
        assertFalse(req.hint.isNullOrBlank())
    }

    @Test fun joinedWordWithExclusionCannotBeAutoSplit() {
        assertNull(DictationReview.propose("pułbanana i jogurt bez cukru"))
    }

    @Test fun eggPreparationDoesNotConsumeAnExclusion() {
        val raw = "bez awokado i z jajkiem na miękko"
        assertEquals(raw, IngredientRecognizer.Doneness.rewrite(raw))
    }

    @Test fun cerealIsNotHoney() { assertNull(LiquidDensity.of("Płatki kukurydziane miodowe")) }
    @Test fun broccoliIsNotCola() { assertNull(LiquidDensity.of("Broccoli florets")) }
    @Test fun blackOlivesAreNotOil() { assertNull(LiquidDensity.of("Czarne oliwki drylowane")) }
    @Test fun plainMilkStillHasItsEstimate() {
        assertEquals(1.03, checkNotNull(LiquidDensity.of("Mleko")).gPerMl, 0.0001)
    }

    private fun keepAside(text: String) {
        val split = IgnoredGuard.reclassify(listOf(text))
        assertTrue(text, split.recovered.isEmpty())
        assertEquals(text, listOf(text), split.ignored)
    }
    @Test fun householdCountIsNotFood() = keepAside("przynieś 4 talerze")
    @Test fun clockTimeIsNotFood() = keepAside("wyjdziemy o 9")
    @Test fun rescueExplicitWeight() {
        val result = IgnoredGuard.reclassify(listOf("45 g ryżu"))
        assertTrue(result.ignored.isEmpty())
        assertEquals(45.0, checkNotNull(result.recovered.single().quantity.grams), 0.001)
    }

    private fun oneMissing(first: String, second: String) {
        val call = ParsedCall.Ok(ToolCall.AddIngredient(first, Quantity(grams = 95.0)))
        val result = InputCoverage.check("95 g $first\n20 g $second", listOf(call), emptyList())
        assertEquals(2, result.total)
        assertEquals(1, result.coveredBy)
        assertEquals(second, result.missing.single().product)
        assertEquals(20.0, checkNotNull(result.missing.single().quantity.grams), 0.001)
    }
    @Test fun prefixDoesNotCoverAnotherRoot() = oneMissing("marchew", "marcepan")
    @Test fun adjectiveIsNotASecondIngredient() = oneMissing("sos pomidorowy", "przecier pomidorowy")
    @Test fun unrelatedWordsStaySeparate() = oneMissing("chleb", "masło")

    private fun visiblePacks(a: Int, b: Int, secondBrand: String = "Górski") {
        val input = """[{"name":"Jogurt","brand":"Górski","grams":$a},{"name":"Jogurt","brand":"$secondBrand","grams":$b}]"""
        val items = MultiProductPhotoParser.parseVisionJson(input)
        assertEquals("Zachowaj obie detekcje do weryfikacji", 2, items.size)
        assertEquals(listOf(a.toDouble(), b.toDouble()).sorted(), items.map { checkNotNull(it.suggestedGrams) }.sorted())
    }
    @Test fun sameBrandTwoPackages() = visiblePacks(125, 350)
    @Test fun sameBrandSameSize() = visiblePacks(180, 180)
    @Test fun twoBrands() = visiblePacks(125, 350, "Łąka")
}
