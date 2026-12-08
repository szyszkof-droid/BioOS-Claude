package com.bioos.domain.kitchen

import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Przypadki 16, 17, 34, 35 z testu na telefonie: powtórzony niejednoznaczny składnik („mleko”, „olej”) to NOWA pozycja „do wyboru” z własną ilością; ilość nie ginie, gdy produkt nie jest rozstrzygnięty. */
class RepeatedPendingTest {
    private fun milk(id: Long, n: String) = ProductData(id, n, null, null, emptyList(), Nutrients100(50.0, 3.4, 2.0, 4.8), ProductSource.OFF_TYPICAL, false)
    private val milks = listOf(milk(11, "Mleko 1,5%"), milk(12, "Mleko 2%"), milk(13, "Mleko 3,2%"))
    private val oils = listOf(11L to "Oil, canola", 12L to "Oil, sunflower", 13L to "Oil, olive").map { (i, n) -> ProductData(i + 10, n, null, null, emptyList(), Nutrients100(884.0, 0.0, 100.0, 0.0), ProductSource.USDA, true) }

    private fun env(): Kit.Env {
        val e = Kit.Env(catalog = Kit.FakeCatalog(mutableListOf()))
        e.catalog.sharedFn = { p -> if (p.contains("mlek")) SharedResolution.Choose(milks) else if (p.contains("ole")) SharedResolution.Choose(oils) else SharedResolution.Unknown }
        return e
    }
    private fun add(e: Kit.Env, p: String, q: Quantity) = runBlocking { e.executor.execute(ToolCall.AddIngredient(p, q)) }

    @Test fun `mleko 200 ml, pol szklanki mleka, 100 g mleka - trzy osobne pozycje z wlasna iloscia`() {
        val e = env()
        add(e, "mleko", Quantity(measure = "200 ml"))
        add(e, "mleko", Quantity(measure = "pół szklanki"))
        add(e, "mleko", Quantity(grams = 100.0))
        val ing = e.drafts.draft.ingredients
        assertEquals(ing.toString(), 3, ing.size)
        assertTrue("ilość z każdej wypowiedzi zachowana: $ing", ing.all { it.productId == null && it.grams > 0.0 })
        assertEquals(100.0, ing[2].grams, 1e-9)
        assertTrue("200 ml mleka ≈ 206 g (gęstość 1,03, z danych użytkownika)", ing[0].grams in 200.0..210.0)
        assertTrue("pół szklanki ≈ 125 ml", ing[1].grams in 120.0..135.0)
    }

    @Test fun `10 g oleju po wczesniejszym oleju do wyboru - nowa pozycja z 10 g`() {
        val e = env()
        add(e, "olej", Quantity(measure = "dwie i pół łyżki"))
        add(e, "olej", Quantity(grams = 10.0))
        val ing = e.drafts.draft.ingredients
        assertEquals(ing.toString(), 2, ing.size)
        assertEquals(10.0, ing[1].grams, 1e-9); assertTrue(ing[0].grams > 20.0)
    }
}
