package com.bioos.data.kitchen

import com.bioos.data.products.LookupResult
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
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
import org.junit.Assert.assertTrue
import org.junit.Test

/** „Inny wariant” szuka we WSZYSTKICH źródłach (własne, startowe, zapisane z internetu, baza PL); wariant tej samej marki najpierw. */
class AllSourceVariantsTest {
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

    private val usda = ProductData(1, "Serek wiejski 2% tłuszczu", null, null, listOf("serek wiejski", "cottage"), Nutrients100(81.0, 10.45, 2.27, 4.76), ProductSource.USDA, true)
    private val own = ProductData(2, "Serek wiejski light", "Mlekovita", null, emptyList(), Nutrients100(70.0, 11.0, 1.0, 3.0), ProductSource.OWN, true)
    private val cached = ProductData(3, "Serek wiejski z ananasem", "Hochland", "5900000000013", emptyList(), Nutrients100(110.0, 8.0, 3.0, 12.0), ProductSource.OFF, false)

    private class Fixture(products: MutableList<ProductData>) {
        val storeK = FakeKitchenStore(); val catalog = Kit.FakeCatalog(products); val writer = Kit.FakeWriter(); val diary = Kit.FakeDiary(); val llm = FakeLlm()
        private var clock = 1_000L
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        fun repo() = KitchenRepository(storeK) { clock++ }
        fun brain(): KitchenBrain {
            val repo = repo()
            return KitchenBrain(llm, repo, { id -> val d = RepoDraftStore(repo, id); KitchenSession(id, DefaultKitchenToolExecutor(catalog, d, writer, diary) { emptyList() }, d, catalog) }, { emptyList() })
        }
        suspend fun conversation() = repo().newConversation()
        fun controller(id: Long) = KitchenChatController(id, brain(), repo(), { emptyList() }, { LookupResult.Failed("atrapa") }, scope)
    }

    private fun json(a: String) = "{\"reply\":\"Dodaję.\",\"actions\":[$a],\"ignored\":[]}"
    private fun add(name: String, g: Int) = "{\"tool\":\"dodaj_skladnik\",\"args\":{\"produkt\":\"$name\",\"gramy\":$g}}"

    @Test fun `wybrany produkt startowy USDA - lista zawiera warianty z bazy PL, wlasnych i zapisanych z internetu`() = runBlocking {
        val f = Fixture(mutableListOf(usda)); f.catalog.communityFn = { q -> CommunitySearch.search(store, q) }
        f.catalog.sharedFn = { p -> if (com.bioos.domain.products.PolishText.fold(p) == "serek wiejski") com.bioos.domain.kitchen.SharedResolution.Sure(usda) else com.bioos.domain.kitchen.SharedResolution.Unknown }   // baza startowa przez rozstrzygacz
        val c = f.controller(f.conversation())
        f.llm.reply(json(add("serek wiejski", 200))); c.send("x", askAi = true); c.join()
        assertEquals(1L, c.state.value.draft.ingredients.single().productId)                 // bez marki: USDA (jedyny lokalny)
        f.catalog.products += own; f.catalog.products += cached                              // pojawiają się później: własny i zapisany z internetu
        c.openVariants(1)
        val names = c.state.value.variants!!.items.map { it.displayName }
        assertTrue(names.toString(), names.any { it.startsWith("Serek wiejski lekki") && it.contains("Piątnica") })   // baza PL
        assertTrue(names.toString(), "Serek wiejski light (Mlekovita)" in names)             // własny
        assertTrue(names.toString(), "Serek wiejski z ananasem (Hochland)" in names)         // zapisany z internetu
        assertTrue(c.state.value.variants!!.items.all { it.nutrients.kcal > 0 })
    }

    @Test fun `wybrany produkt Piatnicy z bazy PL - na liscie takze USDA, wlasne i inne marki, ta sama marka najpierw`() = runBlocking {
        val f = Fixture(mutableListOf(usda, own, cached)); f.catalog.communityFn = { q -> CommunitySearch.search(store, q) }
        val c = f.controller(f.conversation())
        f.llm.reply(json(add("serek wiejski piątnica", 200))); c.send("x", askAi = true); c.join()
        val chosen = c.state.value.evaluation!!.lines.single().product!!
        assertEquals("Piątnica", chosen.brand)
        c.openVariants(1)
        val items = c.state.value.variants!!.items
        val names = items.map { it.displayName }
        assertTrue(names.toString(), names.any { it.startsWith("Serek wiejski 2% tłuszczu") })      // USDA
        assertTrue(names.toString(), "Serek wiejski light (Mlekovita)" in names)
        val firstOther = items.indexOfFirst { it.brand != "Piątnica" }
        assertTrue("warianty tej samej marki najpierw: $names", firstOther == -1 || items.take(firstOther).all { it.brand == "Piątnica" })
        assertTrue(firstOther != 0)
    }

    @Test fun `komunikat o braku wariantow tylko gdy naprawde nic nie ma`() = runBlocking {
        val f = Fixture(mutableListOf(Kit.product(9, "Kasza gryczana", n = Nutrients100(340.0, 12.0, 3.0, 66.0))))
        val c = f.controller(f.conversation())
        f.llm.reply(json(add("kasza gryczana", 100))); c.send("x", askAi = true); c.join()
        c.openVariants(1)
        assertTrue(c.state.value.variants!!.items.isEmpty())
    }

    @Test fun `markowy napoj - Inny wariant dodaje kandydatow tej samej kategorii z innych zrodel, bez siebie`() = runBlocking {
        val coke = Kit.product(20, "CocaCola 1.5 l", "Coca-cola", Nutrients100(42.0, 0.0, 0.0, 10.6))
        val f = Fixture(mutableListOf(coke))
        f.catalog.communityFn = { q -> if (q.contains("cola", true)) listOf(
            ProductData(0, "Pepsi Cola", "Pepsi", null, emptyList(), Nutrients100(41.0, 0.0, 0.0, 10.4), ProductSource.OFF, false),
            ProductData(0, "CocaCola 1.5 l", "Coca-cola", null, emptyList(), Nutrients100(42.0, 0.0, 0.0, 10.6), ProductSource.OFF, false)) else emptyList() }
        val c = f.controller(f.conversation())
        f.llm.reply(json(add("CocaCola 1.5 l", 250))); c.send("x", askAi = true); c.join()
        c.openVariants(1)
        val v = c.state.value.variants!!
        assertEquals("cola", v.category)
        assertTrue(v.categoryItems.any { it.name == "Pepsi Cola" })
        assertTrue("produkt wybrany nie wraca na liste", v.categoryItems.none { it.name == "CocaCola 1.5 l" })
    }

    @Test fun `kategoria produktu - tabela jawna, bez zgadywania spoza niej`() {
        fun p(n: String, b: String? = null) = Kit.product(1, n, b, Nutrients100(1.0, 0.0, 0.0, 0.0))
        assertEquals("cola", com.bioos.domain.products.VariantCategory.genericFor(p("Napój gazowany", "Coca-cola")))
        assertEquals("mleko", com.bioos.domain.products.VariantCategory.genericFor(p("Mleko UHT 3,2%", "Łaciate")))
        assertEquals("jogurt", com.bioos.domain.products.VariantCategory.genericFor(p("Jogurt naturalny", "Bakoma")))
        assertEquals(null, com.bioos.domain.products.VariantCategory.genericFor(p("Kasza gryczana")))
    }

    @Test fun `warianty mleka nie obejmuja czekolad Milka ani batonow z mlekiem w nazwie`() {
        val milk = Kit.product(30, "Milk, whole, 3.25% milkfat, with added vitamin D", n = Nutrients100(61.0, 3.2, 3.3, 4.8))
        val found = listOf(
            Kit.product(31, "Milka Toffee Wholenut", "Milka", Nutrients100(560.0, 6.0, 33.0, 55.0)),
            Kit.product(32, "Whole Almonds Milk Chocolate No Sugar Added", "Meltie Chocolatier", Nutrients100(535.0, 9.0, 40.0, 30.0)),
            Kit.product(33, "Milk, reduced fat, fluid, 2% milkfat", n = Nutrients100(50.0, 3.3, 2.0, 4.8)),
            Kit.product(34, "Milk, whole, UHT", n = Nutrients100(62.0, 3.1, 3.5, 4.7))
        )
        val names = com.bioos.domain.products.VariantRank.otherVariants(milk, found).map { it.name }
        assertTrue(names.toString(), names.none { it.contains("Milka") || it.contains("Chocolate") })
        assertTrue(names.toString(), "Milk, whole, UHT" in names)
    }
}
