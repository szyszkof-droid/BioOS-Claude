package com.bioos.data.dishes

import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSearch
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Błędy znalezione na telefonie: „proszek do pieczenia” trafiał w „mieszanka nasion do pieczywa” (samo „do” + podobne słowo), a zapisany szacunek AI wygrywał z bazą PL. */
class SearchPrecisionTest {
    private fun ai(id: Long, name: String) = ProductData(id, name, null, null, emptyList(), Nutrients100(545.0, 20.0, 40.0, 25.0), ProductSource.AI_ESTIMATE, confirmed = false)

    @Test fun `przyimek do nie wybiera produktu`() {
        val mix = ai(1, "mieszanka nasion do pieczywa")
        assertTrue(ProductSearch.search("proszek do pieczenia", listOf(mix)).isEmpty())
        assertEquals(listOf("Proszek do pieczenia"), ProductSearch.search("proszek do pieczenia", listOf(mix, Kit.product(2, "Proszek do pieczenia", n = Nutrients100(60.0, 0.0, 0.0, 30.0)))).map { it.product.name })
        assertEquals(1, ProductSearch.search("do", listOf(Kit.product(3, "Pasta do zębów", n = Nutrients100(1.0, 0.0, 0.0, 0.0)))).size)   // samo przyimkowe zapytanie nadal coś znajduje
    }

    @Test fun `zapisany niepotwierdzony szacunek AI nie wygrywa z baza polska`() = runBlocking {
        val cat = Kit.FakeCatalog(mutableListOf(ai(1, "posypka na wierzch bułek np. czarny sezam")))
        cat.communityCountValue = 1
        cat.communityFn = { q ->
            if ("sezam" in q) listOf(ProductData(0, "Ekologiczny sezam czarny niełuskany", "EUREKO!", "590777", emptyList(), Nutrients100(607.0, 21.0, 51.0, 10.0), ProductSource.OFF, false)) else emptyList()
        }
        val e = Kit.Env(cat)
        val r = DefaultKitchenToolExecutor(e.catalog, e.drafts, e.writer, e.diary, exclusions = { emptyList() }).execute(ToolCall.AddIngredient("czarny sezam", Quantity(grams = 15.0), null))
        assertTrue(r.toString(), r is ToolResult.Ok)
        assertEquals("Ekologiczny sezam czarny niełuskany", cat.all().first { it.id != 1L }.name)
    }
}
