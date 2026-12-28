package com.bioos.audit

import com.bioos.data.dishes.StrictIngredientMatcher
import com.bioos.data.products.MultiProductPhotoService
import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.ingredients.PolishMorphology
import com.bioos.domain.kitchen.*
import com.bioos.domain.products.MultiProductPhotoParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class InputMultiplicityTest {
    private fun call(product: String, grams: Double) =
        ParsedCall.Ok(ToolCall.AddIngredient(product, Quantity(grams = grams)))

    private fun missing(first: String, second: String) {
        val result = InputCoverage.check("40 g $first\n70 g $second", listOf(call(first, 40.0)), emptyList())
        assertEquals(2, result.total)
        assertEquals(1, result.coveredBy)
        assertEquals(second, result.missing.single().product)
        assertEquals(70.0, requireNotNull(result.missing.single().quantity.grams), 0.001)
    }

    @Test fun flourAndOil() = missing("olej lniany", "mąka lniana")
    @Test fun samePrefixDifferentFoods() = missing("pasta", "pasternak")
    @Test fun sameAdjectiveReversedOrder() = missing("sos czosnkowy", "masło czosnkowe")
    @Test fun pastaAndTomato() = missing("makaron", "pomidor")
    @Test fun repeatedIngredientWithDifferentWeight() = missing("cebula", "cebula")
    @Test fun twoSeparateQuantitiesAlreadyAccountedFor() {
        val result = InputCoverage.check("40 g cebuli\n70 g cebuli",
            listOf(call("cebula", 40.0), call("cebula", 70.0)), emptyList())
        assertEquals(2, result.coveredBy)
        assertTrue(result.missing.isEmpty())
    }

    @Test fun inflectedNamesDoNotCreateDuplicates() {
        val result = InputCoverage.check("40 g marchwi\n70 g fasoli",
            listOf(call("marchew", 40.0), call("fasola", 70.0)), emptyList())
        assertEquals(2, result.coveredBy)
        assertTrue(result.missing.isEmpty())
    }

    private fun photo(input: String, vararg labels: Double?) = runBlocking {
        val product = Kit.product(41, "Kasza gryczana", n = Kit.rice)
        val index = IngredientRecognizer(PolishMorphology(emptyMap())).index(listOf(product))
        val matcher = StrictIngredientMatcher({ index }, null, { require(it.id > 0); it }, { _, _ -> null }) { emptyList() }
        val photo = MultiProductPhotoService(matcher)
        val result = photo.resolveDetectedItems(MultiProductPhotoParser.parseVisionJson(input))
        assertEquals(labels.toList(), result.map { it.detected.suggestedGrams })
        assertEquals(result.size, result.distinctBy { it.id }.size)
        assertTrue(result.all { it.gramsText.isBlank() && !it.isReadyToAdd })
    }
    @Test fun twoEqualPacksUnbranded() = photo(
        """[{"name":"Kasza gryczana","grams":400},{"name":"Kasza gryczana","grams":400}]""", 400.0, 400.0
    )
    @Test fun differentSpellingDoesNotDropAPack() = photo(
        """[{"name":"Kasza gryczana","brand":"Pole","grams":300},{"name":"kasza gryczana","brand":"pole","grams":500}]""",
        300.0, 500.0
    )
    @Test fun unreadableLabelDoesNotInheritOtherWeight() = photo(
        """{"products":[{"name":"Kasza gryczana","grams":200,"grams_confidence":"low"},{"name":"Kasza gryczana","grams":320}]}""",
        null, 320.0
    )
    @Test fun multiplePacksKeepInputOrder() = photo(
        """[{"name":"Kasza gryczana","grams":450},{"name":"Ryż","grams":110},{"name":"Kasza gryczana","grams":90}]""",
        450.0, 110.0, 90.0
    )
    @Test fun singlePackOnlySuggestsThePrintedWeight() = photo(
        """[{"name":"Kasza gryczana","grams":240}]""", 240.0
    )
    @Test fun blankDetectionSkippedAndUnknownWeightStaysMissing() = photo(
        """[{"name":" "},{"name":"Kasza gryczana"}]""", null
    )
}
