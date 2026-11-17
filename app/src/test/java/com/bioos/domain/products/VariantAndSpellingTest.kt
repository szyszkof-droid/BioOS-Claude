package com.bioos.domain.products

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pisownia marek i nazw oraz wybór typowego wariantu — na PRAWDZIWYCH wierszach z pliku off_pl (wyciąg z eksportu Open Food Facts, produkty sprzedawane w Polsce). */
class VariantAndSpellingTest {
    private val real: List<CommunityProduct> by lazy {
        val out = mutableListOf<CommunityProduct>()
        checkNotNull(javaClass.getResourceAsStream("/offpl/real_pl.tsv")).bufferedReader().use { OffPlParser.parse(it.lineSequence(), { p -> out += p }) }
        out
    }
    private val data: List<ProductData> by lazy { real.map { it.toProductData() } }

    /** Jak FTS4 w aplikacji: słowo zapytania (początek rdzenia) musi być prefiksem rdzenia z indeksu; gdy nic — wersja z OR. */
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

    private fun top(query: String, n: Int = 5) = ProductSearch.search(query, data, n).map { it.product }
    private fun pick(query: String): ProductData? = (AutoPick.best(query, ProductSearch.search(query, data, 50).map { it.product }) as? Pick.One)?.product

    // ---------- pisownia ----------
    @Test fun `dane testowe pochodza z prawdziwego pliku - sa marki DecoMorreno i serki Piatnicy`() {
        assertTrue(data.any { it.brand == "DecoMorreno" }); assertTrue(data.count { it.brand == "Piątnica" && it.name.contains("wiejski", ignoreCase = true) } >= 10)
    }

    @Test fun `deco moreno znajduje DecoMorreno - laczenie i rozdzielanie slow, podwojne litery, literowki`() {
        for (q in listOf("deco moreno", "deco morreno", "decomoreno", "decomorreno", "Deco-Moreno", "dekomoreno", "deco morenno")) {
            val brands = top(q, 6).mapNotNull { it.brand }
            assertTrue("zapytanie „$q” → $brands", brands.any { it.replace(" ", "").equals("DecoMorreno", true) || it.replace(" ", "").equals("Decomoreno", true) } || top(q, 6).any { it.name.contains("Decomoreno", true) || it.name.contains("Decomorreno", true) })
        }
    }

    @Test fun `kakao deco moreno - na pierwszym miejscu kakao DecoMorreno`() {
        val first = top("kakao deco moreno", 3)
        assertTrue(first.toString(), first.any { it.name.contains("kakao", true) && (it.brand ?: "").replace(" ", "").contains("Deco", true) })
        assertTrue("kakao Decomorreno", top("kakao decomoreno", 3).any { it.name.contains("Kakao Decomorreno") })
    }

    @Test fun `tolerancja nie myli roznych marek`() {
        assertTrue(top("kakao piątnica", 5).none { it.brand == "DecoMorreno" })
        assertTrue(ProductSearch.search("decomoreno", data.filter { it.brand == "Piątnica" }).isEmpty())
    }

    @Test fun `wyszukiwanie w bazie PL z indeksem - literowki i odmiana, wynik rankingu jak w czacie`() = runBlocking {
        val r = CommunitySearch.search(store, "kakao deco morena")
        assertTrue(r.toString(), r.any { (it.brand ?: "").replace(" ", "").contains("Deco", true) })
        assertTrue(CommunitySearch.search(store, "serka wiejskiego piątnicy").isNotEmpty())
    }

    @Test fun `kanon liter - podwojne litery sa sklejane`() {
        assertEquals("decomoren", PolishText.canon("decomorreno")); assertEquals(PolishText.canon("decomoreno"), PolishText.canon("decomorreno"))
        assertEquals("mlek", PolishText.canon("mleeko"))
    }

    // ---------- wybór typowego wariantu ----------
    @Test fun `serek wiejski Piatnica - wybrany podstawowy wariant, nie light ani z dodatkami`() {
        val p = pick("serek wiejski piątnica")!!
        assertTrue(p.name, p.name.equals("Serek wiejski", ignoreCase = true))
        assertTrue(p.brand.orEmpty().equals("Piątnica", ignoreCase = true))
    }

    @Test fun `wpisany dopisek wygrywa - lekki, bez laktozy, ze szczypiorkiem, z jablkiem`() {
        assertTrue(pick("serek wiejski lekki piątnica")!!.name.contains("lekki", true))
        assertTrue(pick("serek wiejski bez laktozy")!!.name.contains("laktozy", true))
        assertTrue(pick("serek wiejski ze szczypiorkiem")!!.name.contains("szczypiorkiem", true))
        assertTrue(pick("serek wiejski z jabłkiem")!!.name.contains("jabłkiem", true))
    }

    @Test fun `klucz typowosci - dopiski i dodatkowe slowa`() {
        val q = PolishText.tokens("serek wiejski")
        fun k(n: String) = VariantRank.key(ProductData(0, n, "Piątnica", null, emptyList(), Nutrients100(97.0, 11.0, 4.0, 3.0), ProductSource.OFF, false), q)
        assertTrue(k("Serek wiejski") < k("Serek wiejski naturalny"))        // brak dodatkowych słów = najtypowszy
        assertTrue(k("Serek wiejski naturalny") < k("Serek wiejski lekki"))
        assertTrue(k("Serek wiejski lekki") < k("Serek wiejski z jagodami") || k("Serek wiejski lekki").qualifiers <= k("Serek wiejski z jagodami").qualifiers)
        assertTrue(k("Serek wiejski z ananasem").qualifiers >= 2)           // „z” + owoc
        assertEquals(0, k("Serek wiejski").qualifiers)
    }

    @Test fun `niejednoznaczne - rozne produkty o tym samym kluczu daja pytanie, Mleko 2 i 3,2 nie sa zlewane`() {
        fun p(n: String) = ProductData(0, n, null, null, emptyList(), Nutrients100(50.0, 3.0, 2.0, 5.0), ProductSource.OWN)
        assertNull(VariantRank.pickTypical("mleko", listOf(p("Mleko 2%"), p("Mleko 3,2%"))))
        assertNotNull(VariantRank.pickTypical("mleko", listOf(p("Mleko 2%"), p("Mleko 2% light"))))
        assertEquals("Cottage klasyczny", VariantRank.pickTypical("cottage", listOf(p("Cottage light"), p("Cottage klasyczny")))!!.name)
        assertNull(VariantRank.pickTypical("jogurt", listOf(p("Jogurt A"), p("Jogurt B"))))
    }

    // ---------- inne warianty ----------
    @Test fun `lista pozostalych wariantow - bez wybranego, z kcal, najtypowsze najpierw`() {
        val chosen = pick("serek wiejski piątnica")!!
        val core = VariantRank.coreQuery(chosen)
        assertTrue(core, core.contains("serek") && core.contains("wiejsk") && core.contains("piatnica"))
        val others = VariantRank.otherVariants(chosen, ProductSearch.search(core, data, 60).map { it.product })
        assertTrue(others.size >= 4)
        assertTrue(others.none { it.barcode == chosen.barcode })
        assertTrue(others.all { it.nutrients.kcal > 0 })
        assertTrue("najtypowsze najpierw: ${others.map { it.name }}", VariantRank.key(others.first(), PolishText.tokens(core)) <= VariantRank.key(others.last(), PolishText.tokens(core)))
        assertTrue(others.map { it.name }.toString(), others.any { it.name.contains("lekki", true) })
    }
}
