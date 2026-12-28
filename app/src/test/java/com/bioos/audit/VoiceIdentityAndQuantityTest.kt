package com.bioos.audit

import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class VoiceIdentityAndQuantityTest {
    private val crumb = ProductData(
        id = 21, name = "Bread, crumbs, dry, grated, plain",
        polishLabel = "Bułka tarta", aliases = listOf("tarta bułka", "panko"),
        nutrients = Nutrients100(395.0, 13.35, 5.3, 71.98), source = ProductSource.USDA
    )
    private val roll = crumb.copy(id = 22, name = "Bułka", aliases = emptyList(),
        polishLabel = null, source = ProductSource.OWN, pieceWeightG = 50.0)
    private val oil = roll.copy(id = 23, name = "Olej rzepakowy", pieceWeightG = null)
    private val pears = roll.copy(id = 24, name = "Gruszka", pieceWeightG = 153.0)

    private fun result(text: String, product: ProductData, index: Boolean = false) = runBlocking {
        val catalog = object : ProductCatalog {
            override suspend fun all() = if (index) emptyList() else listOf(product)
            override suspend fun previewShared(phrase: String): SharedResolution =
                if (index) SharedResolution.Sure(product.copy(id = 0), verifiedByIndex = true)
                else SharedResolution.Unknown
            override suspend fun setPieceWeight(id: Long, grams: Double): Result<ProductData> =
                error("Podgląd nie aktualizuje katalogu")
        }
        DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseSpeechResult(text), catalog).single()
    }

    private fun uncertain(text: String, product: ProductData, index: Boolean = false) {
        val item = result(text, product, index)
        assertFalse("Dobór lub ilość wymagają decyzji dla $text", item.isDbMatched)
    }

    private fun known(text: String, product: ProductData, grams: Double) {
        val item = result(text, product)
        assertTrue(text, item.isDbMatched)
        assertEquals(product.id, item.product?.id)
        assertEquals(grams, checkNotNull(item.parsedGrams), 0.0001)
    }

    @Test fun flourIsNotItsMainIngredient() =
        uncertain("60 g ryżu", crumb.copy(name = "Rice flour", polishLabel = "Mąka ryżowa", aliases = emptyList()), true)
    @Test fun referenceCrumbsAreDifferentFood() = uncertain("80 g bułki", crumb, true)
    @Test fun adoptedCrumbsAreDifferentFood() = uncertain("95 g bułki", crumb)
    @Test fun wholeRollIsNotCrumbs() = uncertain("55 g bułki tartej", roll)
    @Test fun crumbsWithExactName() = known("45 g bułki tartej", crumb, 45.0)
    @Test fun gramsSpecifiedForRoll() = known("95 g bułki", roll, 95.0)
    @Test fun tooManyRollsWithoutUnit() = uncertain("bułka 32", roll)
    @Test fun numberAfterRollIsNotOneHundredGrams() = uncertain("bułka 84", roll)
    @Test fun noSilentMassForOil() = uncertain("olej rzepakowy", oil)
    @Test fun oilWithExactUnit() = known("100 g oleju rzepakowego", oil, 100.0)
    @Test fun unknownPieceMassIsNotOneHundredGrams() = uncertain("trzy sztuki bułek", roll.copy(pieceWeightG = null))
    @Test fun countedRollsAreUnambiguous() = known("3 bułki", roll, 150.0)
    @Test fun unknownCountPlural() = uncertain("gruszki", pears)
    @Test fun specifiedCountPlural() = known("2 gruszki", pears, 306.0)
    @Test fun madeOfFruitIsNotFruit() = uncertain("70 g gruszki", pears.copy(name = "Przecier z gruszki"))
    @Test fun dairyDrinkIsNotPowder() = uncertain("180 g mleka", roll.copy(name = "Mleko w proszku"))
    @Test fun sugarIsNotSugarCandy() = uncertain("30 g cukru", roll.copy(name = "Cukier wanilinowy"))
}
