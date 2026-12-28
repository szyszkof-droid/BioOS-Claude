package com.bioos.audit

import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SpokenTimeAndFractionsTest {
    private val fruit = ProductData(
        id = 16, name = "Gruszka", aliases = listOf("gruszki", "gruszkę"),
        nutrients = Nutrients100(57.0, 0.4, 0.1, 15.0), source = ProductSource.OWN,
        pieceWeightG = 159.0, confirmed = true
    )
    private val catalog = object : ProductCatalog {
        override suspend fun all() = listOf(fruit)
        override suspend fun setPieceWeight(id: Long, grams: Double): Result<ProductData> =
            error("Sam odczyt nie zmienia produktu")
    }

    private fun kitchen(text: String, pieces: Double) {
        val result = IngredientDictation.parse(text, allowBareNames = true)
        val entry = result.entries.single()
        assertTrue(result.toString(), result.unrecognized.isEmpty())
        assertTrue(entry.toString(), entry.name.startsWith("gruszk", ignoreCase = true))
        assertEquals(text, pieces, requireNotNull(entry.amount.quantity.pieces), 0.00001)
    }

    private fun diary(text: String, grams: Double) = runBlocking {
        val parsed = DietaVoiceMatcher.parseSpeechResult(text)
        val item = DietaVoiceMatcher.matchAll(parsed, catalog).single()
        assertEquals(fruit.id, item.product?.id)
        assertTrue(item.toString(), item.isDbMatched)
        assertEquals(grams, requireNotNull(item.parsedGrams), 0.01)
    }

    @Test fun kitchenTimeWithMinutes() = kitchen("o 13:15 zjadłam 2 gruszki", 2.0)
    @Test fun kitchenTimeWithoutMinutes() = kitchen("o 10 zjadłem 3 gruszki", 3.0)
    @Test fun diaryTimeWithMinutes() = diary("o 13:15 zjadłam 2 gruszki", 318.0)
    @Test fun diaryTimeWithoutMinutes() = diary("o 10 zjadłem 3 gruszki", 477.0)
    @Test fun diaryTimeBeforeGrams() = diary("o 11 zjadłam 85 g gruszki", 85.0)

    @Test fun kitchenThird() = kitchen("jedna trzecia gruszki", 1.0 / 3)
    @Test fun kitchenTwoThirds() = kitchen("dwie trzecie gruszki", 2.0 / 3)
    @Test fun diaryThird() = diary("jedna trzecia gruszki", 53.0)
    @Test fun diaryTwoThirds() = diary("dwie trzecie gruszki", 106.0)

    @Test fun ordinaryPieceCountInKitchen() = kitchen("3 gruszki", 3.0)
    @Test fun ordinaryPieceCountInDiary() = diary("2 gruszki", 318.0)
    @Test fun gramsAreNotHours() = diary("10 g gruszki", 10.0)
}
