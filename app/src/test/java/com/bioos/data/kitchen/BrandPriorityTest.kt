package com.bioos.data.kitchen

import com.bioos.domain.kitchen.AddOrigin
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.BrandMatch
import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.CommunitySearch
import com.bioos.domain.products.CommunityStore
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.OffPlParser
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ocena dopasowania: MARKA > nazwa > źródło — na prawdziwych wierszach bazy PL (offpl/real_pl.tsv) i produkcie startowym USDA. */
class BrandPriorityTest {
    private val real: List<CommunityProduct> by lazy {
        val out = mutableListOf<CommunityProduct>()
        checkNotNull(javaClass.getResourceAsStream("/offpl/real_pl.tsv")).bufferedReader().use { OffPlParser.parse(it.lineSequence(), { p -> out += p }) }
        out
    }

    private val store = object : CommunityStore {
        override suspend fun count() = real.size
        override suspend fun importedAtMs(): Long? = null
        override suspend fun candidates(queryTerms: List<String>, limit: Int): List<CommunityProduct> {
            fun m(p: CommunityProduct, all: Boolean): Boolean { val t = p.indexTerms().split(' '); val f = queryTerms.map { q -> t.any { it.startsWith(q) } }; return if (all) f.all { it } else f.any { it } }
            val and = real.filter { m(it, true) }
            return (if (and.isNotEmpty() || queryTerms.size < 2) and else real.filter { m(it, false) }).take(limit)
        }
        override suspend fun replaceAll(products: Sequence<CommunityProduct>, nowMs: Long, onProgress: (Int) -> Unit) {}
    }

    private val usda = ProductData(
        1, "Serek wiejski 2% tłuszczu", null, null, listOf("serek wiejski", "cottage", "Cheese, cottage, lowfat, 2% milkfat"),
        Nutrients100(81.0, 10.45, 2.27, 4.76), ProductSource.USDA, true
    )

    private fun env(extra: List<ProductData> = emptyList()): Kit.Env {
        val e = Kit.Env(catalog = Kit.FakeCatalog((listOf(usda) + extra).toMutableList()))
        e.catalog.communityFn = { q -> CommunitySearch.search(store, q) }
        e.catalog.knownBrands += "Piątnica"   // indeks marek z bazy PL (w aplikacji budowany z bazy społeczności)
        // baza startowa tylko przez rozstrzygacz: rozpoznawacz daje „serek wiejski” (bez znanej marki Piątnica) jako produkt startowy
        e.catalog.sharedFn = { p -> if (com.bioos.domain.products.PolishText.fold(p).startsWith("serek wiejski") && !p.contains("piatnic", ignoreCase = true) && !p.contains("piątnic", ignoreCase = true)) com.bioos.domain.kitchen.SharedResolution.Sure(usda) else com.bioos.domain.kitchen.SharedResolution.Unknown }
        return e
    }

    private fun add(e: Kit.Env, q: String, g: Double = 200.0) = runBlocking { e.executor.execute(ToolCall.AddIngredient(q, Quantity(grams = g))) }
    private fun chosen(e: Kit.Env) = e.catalog.products.first { it.id == e.drafts.draft.ingredients.single().productId }

    @Test fun `200 g serka wiejskiego Piatnica - wchodzi Piatnica z bazy PL, nie ogolny produkt USDA`() {
        val e = env()
        val r = add(e, "serka wiejskiego Piątnica") as ToolResult.Ok
        val p = chosen(e)
        assertEquals("Piątnica", p.brand); assertTrue(p.name, p.name.equals("Serek wiejski", ignoreCase = true))   // najtypowszy wariant
        assertEquals(ProductSource.OFF, p.source); assertFalse(p.confirmed); assertEquals(AddOrigin.COMMUNITY, r.origin)
        assertEquals(200.0, e.drafts.draft.ingredients.single().grams, 0.0)
    }

    @Test fun `bez marki w zapytaniu zwykly produkt startowy nadal wygrywa`() {
        val e = env()
        val r = add(e, "serek wiejski") as ToolResult.Ok
        assertEquals(1L, chosen(e).id); assertEquals(AddOrigin.LOCAL, r.origin)
        assertEquals(ProductSource.USDA, chosen(e).source)
    }

    @Test fun `marka z literowka i odmiana, zapytanie z marka przed nazwa`() {
        for (q in listOf("serek wiejski piątnicy", "serek wiejski piatnica", "Piątnica serek wiejski", "serka wiejskiego PIĄTNICA")) {
            val e = env(); add(e, q)
            assertEquals("zapytanie „$q”", "Piątnica", chosen(e).brand)
        }
    }

    @Test fun `marka bez wyniku w bazie PL - zostaje produkt lokalny`() {
        val e = env(); add(e, "serek wiejski Danone")
        assertEquals(1L, chosen(e).id)
    }

    @Test fun `wlasny produkt z ta marka nie jest wypierany, bez marki - wyparty przez produkt z marka`() {
        val own = ProductData(2, "Serek wiejski", "Piątnica", null, emptyList(), Nutrients100(97.0, 11.0, 4.0, 3.0), ProductSource.OWN, true)
        val e1 = env(listOf(own)); add(e1, "serek wiejski piątnica")
        assertEquals(2L, chosen(e1).id)                                  // własny z marką wygrywa, baza PL nie jest ruszana
        val ownNoBrand = own.copy(brand = null)
        val e2 = env(listOf(ownNoBrand)); add(e2, "serek wiejski piątnica")
        assertEquals("Piątnica", chosen(e2).brand)                       // marka > nazwa > źródło
    }

    @Test fun `BrandMatch - odmiana, literowki, laczenie i rozdzielanie slow, brak dopasowania`() {
        fun p(brand: String?) = ProductData(0, "X", brand, null, emptyList(), Nutrients100(1.0, 0.0, 0.0, 0.0), ProductSource.OFF, false)
        assertTrue(BrandMatch.matches("serek wiejski piątnica", p("Piątnica")))
        assertTrue(BrandMatch.matches("kakao deco moreno", p("DecoMorreno")))
        assertTrue(BrandMatch.matches("kakao decomoreno", p("Deco Moreno")))
        assertTrue(BrandMatch.matches("mleko łaciate", p("Łaciate")))
        assertFalse(BrandMatch.matches("serek wiejski", p("Piątnica")))
        assertFalse(BrandMatch.matches("serek wiejski piątnica", p(null)))
        assertFalse(BrandMatch.matches("masło", p("Mlekovita")))
    }
}
