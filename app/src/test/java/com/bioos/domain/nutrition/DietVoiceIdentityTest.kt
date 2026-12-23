package com.bioos.domain.nutrition

import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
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
            override suspend fun previewShared(phrase: String) = shared
        }
        DietaVoiceMatcher.matchAll(DietaVoiceMatcher.parseVoiceItems(phrase), catalog).single()
    }

    @Test fun statedPercentageAlsoFiltersIndexedSuggestions() {
        val options = listOf(food(0, "Mleko skondensowane słodzone"), correctMilk, wrongMilk)
        val r = match("szklanka mleka trzy przecinek dwa procent",
            shared = SharedResolution.Choose(options, verifiedByIndex = true))
        assertEquals(listOf(correctMilk), r.localCandidates)
        assertNull(r.product)
    }

    @Test fun contradictoryPercentDoesNotBlockBetterOffHit() {
        val wanted = food(0, "Jogurt 4%")
        val r = match("200 g jogurtu cztery procent", off = listOf(wanted),
            shared = SharedResolution.Choose(listOf(food(0, "Jogurt naturalny 1%")), verifiedByIndex = true))
        assertEquals(wanted, r.product)
    }

    @Test fun sizeAndCorrectionUseTheSameEggWeightAsKitchen() {
        val choices = listOf(egg.copy(pieceWeightG = 50.0))
        for ((text, expected) in listOf("2 jajka XL" to 126.0, "2 jajka XL jednak 3" to 189.0,
            "2 jajka L" to 112.0, "2 jajka" to 100.0, "80 g jajka XL" to 80.0)) {
            val row = match(text, local = choices)
            assertEquals(text, choices.single(), row.product)
            assertEquals(text, expected, row.parsedGrams)
        }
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

    @Test fun fatPercentageCannotBeInferredFromAnIsolatedSearchResult() {
        assertNull(match("mleko", local = listOf(wrongMilk.copy(id = 6))).product)
        assertNull(match("mleko", ref = listOf(wrongMilk)).product)
        assertNull(match("mleko", off = listOf(wrongMilk)).product)
        assertEquals(wrongMilk, match("mleko", shared = SharedResolution.Sure(wrongMilk, note = "twoje domyślne")).product)
        assertEquals(wrongMilk, match("mleko 2%", off = listOf(wrongMilk)).product)
    }

    @Test fun stateDoesNotOverrideWrongProductVariantInKitchen() {
        val white = food(11, "Ryż biały ugotowany")
        assertEquals(Pick.None, AutoPick.best("ryż czerwony ugotowany", listOf(white), allowStateMatch = true))
        val ambiguous = food(12, "Mak")
        assertNull(com.bioos.domain.kitchen.DictationProductChoice.choose("mąka", listOf(ambiguous), emptyMap(), emptyList()))
    }

    @Test fun shortNounIsNotAProductWhoseDiacriticWasRemoved() {
        val seeds = food(9, "Mak")
        val flour = food(10, "Mąka pszenna")
        assertNull(match("100 g mąka", listOf(seeds)).product)
        assertNull(match("100 g mak", listOf(flour)).product)
        assertEquals(flour, match("100 g maki pszennej", listOf(flour)).product)
    }

    @Test fun wrongBrandQualifierNeverBypassesPickNone() {
        val branded = wrongMilk.copy(brand = "Extra")
        assertNull(match("mleko Extra 3,2%", shared = SharedResolution.Sure(correctMilk), off = listOf(branded)).product)
        assertNull(match("mleko Extra 3,2%", ref = listOf(branded)).product)
        assertNull(match("mleko Extra 3,2%", off = listOf(branded)).product)
    }

    @Test fun autoPickCannotPromoteWeakHitsOrMixAliases() {
        assertEquals(Pick.None, AutoPick.best("kurczaka", listOf(egg)))
        assertEquals(Pick.One(groats), AutoPick.best("kaszy", listOf(duck, groats)))
        val soup = food(7, "Zupa").copy(aliases = listOf("Pomidor", "Krem grzybowy"))
        assertNull(match("krem pomidor", listOf(soup)).product)
    }

    @Test fun shortNounsInGenitiveAreNotArbitraryPrefixes() {
        for ((query, name) in listOf("ryżu" to "Ryż", "soku" to "Sok", "sera" to "Ser")) {
            val item = food(9, name)
            assertEquals(query, item, match("150 g $query", listOf(item)).product)
        }
        assertNull(match("150 g sera", listOf(food(9, "Serwatka"))).product)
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

    @Test fun kitchenSingleWeakChoiceCannotWinWhenAddingOrReplacing() = runBlocking {
        val env = Kit.Env(Kit.FakeCatalog(mutableListOf(egg, duck)))
        env.catalog.sharedFn = { SharedResolution.Choose(listOf(if (it == "kurczaka") egg else duck)) }
        env.catalog.communityResults["kurczaka"] = listOf(chicken.copy(id = 0))
        env.catalog.communityResults["kaszy"] = listOf(groats.copy(id = 0))
        env.executor.execute(ToolCall.AddIngredient("kurczaka", Quantity(grams = 250.0)))
        assertEquals(chicken.name, env.drafts.draft.ingredients.single().name)
        env.executor.execute(ToolCall.ReplaceIngredient("1", "kaszy", Quantity(grams = 100.0), apply = true))
        assertEquals(groats.name, env.drafts.draft.ingredients.single().name)
        assertTrue(env.writer.meals.isEmpty())
    }

    @Test fun kitchenSingleWeakChoiceWithoutBetterSourceRequiresConfirmation() = runBlocking {
        val env = Kit.Env(Kit.FakeCatalog(mutableListOf(egg)))
        env.catalog.sharedFn = { SharedResolution.Choose(listOf(egg)) }
        val result = env.executor.execute(ToolCall.AddIngredient("kurczaka", Quantity(grams = 250.0), localOnly = true))
        assertTrue(result.toString(), result is ToolResult.Ambiguous)
        assertNull(env.drafts.draft.ingredients.single().productId)
        assertTrue(env.writer.meals.isEmpty())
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
