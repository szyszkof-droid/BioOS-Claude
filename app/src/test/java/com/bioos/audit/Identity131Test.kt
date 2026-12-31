package com.bioos.audit

import com.bioos.domain.kitchen.*
import com.bioos.domain.nutrition.DietaVoiceMatcher
import com.bioos.domain.products.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Identity131Test {
    private val gluten = FoodExclusion("alergia", "gluten")
    private fun product(id: Long, name: String) = Kit.product(id, name, n = Kit.rice)

    @Test fun genericNameExplainsWhyVariantsWereExcluded() = runBlocking {
        val catalog = Kit.FakeCatalog(mutableListOf(product(1, "Chleb pszenny"), product(2, "Chleb żytni")))
        val row = DietaVoiceMatcher.matchSpeechResult("100 g chleba", catalog, listOf(gluten)).single()
        assertNull(row.product)
        assertTrue(row.localCandidates.isEmpty())
        assertTrue(row.toString(), row.conflict.orEmpty().contains("gluten", ignoreCase = true))
    }

    @Test fun filteredUnrelatedItemsDoNotProduceWarnings() = runBlocking {
        val catalog = Kit.FakeCatalog(mutableListOf(product(1, "Chleb pszenny"), product(2, "Ryż")))
        val row = DietaVoiceMatcher.matchSpeechResult("100 g ryżu", catalog, listOf(gluten)).single()
        assertNull(row.conflict)
        assertEquals(2L, row.product?.id)
    }

    private fun brand(query: String, name: String, exact: Boolean) = runBlocking {
        val ref = product(11, name).copy(source = ProductSource.USDA)
        val catalog = object : Kit.FakeCatalog(mutableListOf()) {
            override suspend fun isKnownBrand(text: String) = exact
            override suspend fun mentionsKnownBrand(text: String) = true
            override suspend fun previewShared(phrase: String) = SharedResolution.Sure(ref, verifiedByIndex = true)
            override suspend fun resolveShared(phrase: String) = previewShared(phrase)
        }
        val drafts = Kit.FakeDrafts()
        val tools = DefaultKitchenToolExecutor(catalog, drafts, Kit.FakeWriter(), Kit.FakeDiary()) { emptyList() }
        val result = tools.execute(ToolCall.AddIngredient(query, Quantity(grams = 120.0)), true)
        val ids = drafts.draft.ingredients.mapNotNull { it.productId }
        if (exact) assertFalse(result.toString(), 11L in ids) else assertEquals(result.toString(), listOf(11L), ids)
    }

    @Test fun singleInflectionCanOutrankFuzzyBrand() = brand("coli", "Cola", false)
    @Test fun otherInflectedFoodCanOutrankFuzzyBrand() = brand("kaszy", "Kasza", false)
    @Test fun exactBrandRetainsPriority() = brand("Sady", "Sad", true)
}
