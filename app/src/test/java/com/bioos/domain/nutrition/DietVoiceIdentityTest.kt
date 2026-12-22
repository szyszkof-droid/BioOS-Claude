package com.bioos.domain.nutrition

import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.kitchen.ProductResolver
import com.bioos.domain.kitchen.Resolution
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.products.AutoPick
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.Pick
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSearch
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DietVoiceIdentityTest {
    private fun food(id: Long, name: String, source: String = ProductSource.OFF) =
        ProductData(id, name, nutrients = Nutrients100(110.0, 20.0, 2.0, 3.0), source = source)

    private val egg = food(1, "Jajko kurze, całe, surowe", ProductSource.USDA)
    private val duck = food(2, "Kaczka", ProductSource.USDA)
    private val chicken = food(3, "Filet z piersi kurczaka")
    private val groats = food(4, "Kasza gryczana")
    private val wrongMilk = food(0, "Mleko 2%")
    private val correctMilk = food(0, "Mleko 3,2%")

    private fun match(
        phrase: String,
        local: List<ProductData> = emptyList(),
        ref: List<ProductData> = emptyList(),
        off: List<ProductData> = emptyList(),
        shared: SharedResolution = SharedResolution.Unknown
    ) = runBlocking {
        val catalog = object : ProductCatalog {
            override suspend fun all() = local
            override suspend fun setPieceWeight(id: Long, grams: Double): Result<ProductData> = error("write")
            override suspend fun searchCommunity(query: String) = off
            override suspend fun searchReference(query: String, limit: Int) = ref
            override suspend fun resolveShared(phrase: String) = shared
        }
        DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(phrase), catalog).single()
    }

    @Test fun chickenBeatsEggInEarlierTier() {
        assertEquals(chicken, match("250 g kurczaka", listOf(egg, chicken)).product)
        assertEquals(chicken, match("kurczak 200 g", listOf(chicken, egg)).product)
        assertEquals(egg, match("2 jajka", listOf(chicken, egg)).product)
    }

    @Test fun groatsBeatDuckInEarlierTier() {
        assertEquals(groats, match("100 g kaszy", listOf(duck, groats)).product)
        assertEquals(groats, match("kasza 100 g", listOf(groats, duck)).product)
        assertEquals(duck, match("100 g kaczki", listOf(groats, duck)).product)
    }

    @Test fun weakSingleHitRequiresConfirmation() {
        for ((query, wrong) in listOf("kurczaka" to egg, "kaszy" to duck, "mak" to food(9, "Makaron"))) {
            assertTrue(query, ProductSearch.search(query, listOf(wrong)).isNotEmpty())
            assertNull(query, match("100 g $query", listOf(wrong)).product)
            assertNull(query, match("100 g $query", ref = listOf(wrong)).product)
            assertNull(query, match("100 g $query", off = listOf(wrong)).product)
        }
    }

    @Test fun searchKeepsTyposWithoutAutomaticallySelectingThem() {
        val yogurt = food(5, "Jogurt naturalny")
        for (q in listOf("jogutr", "jogurt natualny")) {
            assertEquals(yogurt, ProductSearch.search(q, listOf(yogurt)).single().product)
            val row = match(q, listOf(yogurt))
            assertNull(q, row.product)
            assertTrue(q, yogurt in row.localCandidates)
        }
    }

    @Test fun brandAloneDoesNotIdentifyFood() {
        val brand = food(6, "Krupnik").copy(brand = "Pan Pomidor")
        assertNull(match("pomidor", listOf(brand)).product)
        val tomato = food(7, "Pomidor")
        assertEquals(tomato, match("pomidora", listOf(brand), off = listOf(tomato)).product)
    }

    @Test fun resolverSearchesPastWeakTier() {
        assertEquals(Resolution.Resolved(groats), ProductResolver.resolve("kaszy", listOf(duck, groats), emptyList()))
        assertFalse(ProductResolver.resolve("kurczaka", listOf(egg), emptyList()) is Resolution.Resolved)
    }

    @Test fun weakReferenceAndSharedDoNotBlockBetterCommunityResult() {
        assertEquals(chicken, match("kurczaka", ref = listOf(egg), off = listOf(chicken)).product)
        assertEquals(chicken, match("kurczaka", shared = SharedResolution.Sure(egg), off = listOf(chicken)).product)
        assertEquals(chicken, match("kurczaka", shared = SharedResolution.Choose(listOf(egg)), off = listOf(chicken)).product)
        assertNull(match("kurczaka", shared = SharedResolution.Choose(listOf(chicken))).product)
    }

    @Test fun pickNoneNeverPromotesSingleWrongQualifier() {
        assertEquals(Pick.None, AutoPick.best("mleko 3,2%", listOf(wrongMilk)))
        assertNull(match("mleko 3,2%", off = listOf(wrongMilk)).product)
        assertEquals(correctMilk, match("mleko 3,2%", ref = listOf(wrongMilk), off = listOf(correctMilk)).product)
        assertNull(match("mleko 3,2%", shared = SharedResolution.Sure(wrongMilk, note = "twoje domyślne")).product)
    }

    @Test fun compositeNeverWinsOnItsOwn() {
        val dish = food(8, "Kurczak z ryżem i sosem")
        assertEquals(Pick.None, AutoPick.best("kurczak", listOf(dish)))
        assertNull(match("kurczak", listOf(dish)).product)
        assertNull(match("kurczak", off = listOf(dish)).product)
    }

    @Test fun exactIdentityInLaterSourceBeatsSeveralWeakHits() {
        val weak = listOf(egg, egg.copy(id = 9, name = "Jajko kurze, świeże"))
        assertEquals(chicken, match("kurczaka", weak, ref = listOf(chicken)).product)
        assertEquals(groats, match("kaszy", listOf(duck), off = listOf(groats)).product)
    }

    @Test fun trueAmbiguityAndPolishInflectionArePreserved() {
        val a = food(5, "Kasza jaglana")
        val two = match("100 g kaszy", listOf(duck, a, groats))
        assertNull(two.product)
        assertEquals(setOf(a, groats), two.localCandidates.toSet())
        assertEquals(a, match("kaszy jaglanej", listOf(duck, a, groats)).product)
        assertEquals(egg, match("jajko kurze", listOf(egg)).product)
    }
}
