package com.bioos.domain.products

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiAndCommunityTest {
    private fun est(kcal: Double, p: Double, f: Double, c: Double) = AiEstimate("Skyr", null, Nutrients100(kcal, p, f, c), AiConfidence.MEDIUM)

    // ---------- szacunek AI: parsowanie ----------
    @Test fun `parser - poprawna odpowiedz z pewnoscia`() {
        val r = AiEstimateParser.parse("Skyr", "Piątnica", """{"kcal":63,"bialko_g":11,"tluszcz_g":0.2,"weglowodany_g":4,"blonnik_g":null,"pewnosc":"wysoka"}""") as AiEstimateParse.Ok
        assertEquals(63.0, r.estimate.nutrients.kcal, 0.0); assertEquals(AiConfidence.HIGH, r.estimate.confidence); assertNull(r.estimate.nutrients.fiberG)
        assertEquals("Piątnica", r.estimate.brand)
    }

    @Test fun `parser - nieznany produkt, smieci i brak pol`() {
        assertEquals(AiEstimateParse.Unknown, AiEstimateParser.parse("x", null, """{"nieznany":true}"""))
        assertTrue(AiEstimateParser.parse("x", null, "nie wiem") is AiEstimateParse.Bad)
        assertTrue(AiEstimateParser.parse("x", null, """{"kcal":50}""") is AiEstimateParse.Bad)
        // JSON owinięty tekstem (częste u modeli) jest wyłuskiwany
        assertTrue(AiEstimateParser.parse("x", null, "Oto wynik: {\"kcal\":50,\"bialko_g\":5,\"tluszcz_g\":1,\"weglowodany_g\":6.5} gotowe") is AiEstimateParse.Ok)
    }

    // ---------- walidacja spójności ----------
    @Test fun `spojny szacunek przechodzi, niespojny z makroskladnikami jest odrzucony`() {
        assertEquals(AiEstimateCheck.Ok, AiEstimateValidator.validate(est(63.0, 11.0, 0.2, 4.0)))   // 4·11 + 4·4 + 9·0,2 = 61,8
        val bad = AiEstimateValidator.validate(est(500.0, 11.0, 0.2, 4.0)) as AiEstimateCheck.Rejected
        assertTrue(bad.reason, "niespójne" in bad.reason)
    }

    @Test fun `tolerancja jest parametrem - procent i prog bezwzgledny`() {
        val e = est(130.0, 10.0, 5.0, 10.0)        // z makro: 40 + 40 + 45 = 125
        assertEquals(AiEstimateCheck.Ok, AiEstimateValidator.validate(e))
        val strict = AiEstimateParams(kcalTolerancePct = 0.0, kcalToleranceAbs = 2.0)
        assertTrue(AiEstimateValidator.validate(e, strict) is AiEstimateCheck.Rejected)
        assertEquals(AiEstimateCheck.Ok, AiEstimateValidator.validate(est(127.0, 10.0, 5.0, 10.0), strict))
        assertEquals(AiEstimateCheck.Ok, AiEstimateValidator.validate(est(5.0, 0.0, 0.0, 0.5))) // próg bezwzględny dla produktów o ~0 kcal
    }

    @Test fun `zakresy - ujemne, ponad 900 kcal, makro ponad 100 g i zero kcal przy makro`() {
        assertTrue(AiEstimateValidator.validate(est(-5.0, 1.0, 1.0, 1.0)) is AiEstimateCheck.Rejected)
        assertTrue(AiEstimateValidator.validate(est(1200.0, 0.0, 100.0, 0.0)) is AiEstimateCheck.Rejected)
        assertTrue(AiEstimateValidator.validate(est(500.0, 60.0, 50.0, 40.0)) is AiEstimateCheck.Rejected)
        assertTrue(AiEstimateValidator.validate(est(0.0, 10.0, 5.0, 10.0)) is AiEstimateCheck.Rejected)
    }

    @Test fun `znacznik AI - tylko niepotwierdzony szacunek AI ma wykrzyknik`() {
        val n = Nutrients100(63.0, 11.0, 0.2, 4.0)
        fun p(source: String, confirmed: Boolean) = ProductData(1, "Skyr", null, null, emptyList(), n, source, confirmed)
        assertTrue(p(ProductSource.AI_ESTIMATE, false).isUnconfirmedAiEstimate)
        assertFalse(p(ProductSource.AI_ESTIMATE, true).isUnconfirmedAiEstimate)
        assertFalse(p(ProductSource.OFF, false).isUnconfirmedAiEstimate)
    }

    // ---------- automatyczny wybór ----------
    private fun prod(name: String, brand: String? = null) = ProductData(0, name, brand, null, emptyList(), Nutrients100(100.0, 5.0, 5.0, 10.0), ProductSource.OFF, false)

    @Test fun `AutoPick - wyrazny zwyciezca, ta sama nazwa u roznych marek, marka z zapytania, niejednoznacznosc, brak`() {
        assertEquals("Serek wiejski", ((AutoPick.best("serek wiejski", listOf(prod("Serek wiejski"), prod("Serek śmietankowy"))) as Pick.One).product.name))
        val same = AutoPick.best("cottage cheese", listOf(prod("Cottage cheese", "Hochland"), prod("Cottage cheese", "Mlekovita"))) as Pick.One
        assertEquals("Hochland", same.product.brand)                       // kolejność źródła
        val byBrand = AutoPick.best("cottage mlekovita", listOf(prod("Cottage klasyczny", "Hochland"), prod("Cottage light", "Mlekovita"))) as Pick.One
        assertEquals("Mlekovita", byBrand.product.brand)
        assertEquals("Cottage klasyczny", ((AutoPick.best("cottage", listOf(prod("Cottage light", "Mlekovita"), prod("Cottage klasyczny", "Hochland"))) as Pick.One).product.name)) // typowy wariant
        assertTrue(AutoPick.best("cottage", listOf(prod("Cottage Alfa", "Hochland"), prod("Cottage Beta", "Mlekovita"))) is Pick.Ambiguous)
        assertEquals(Pick.None, AutoPick.best("masło", listOf(prod("Cottage"))))
        assertEquals(Pick.None, AutoPick.best("masło", emptyList()))
    }

    // ---------- polska baza społeczności: import ----------
    private fun sample() = checkNotNull(javaClass.getResourceAsStream("/offpl/sample.tsv")).bufferedReader().lineSequence()

    @Test fun `import z prawdziwej probki OFF - tylko produkty sprzedawane w Polsce z kompletnymi wartosciami`() {
        val out = mutableListOf<CommunityProduct>()
        val st = OffPlParser.parse(sample(), { out += it })
        assertEquals(14, st.kept); assertEquals(14, out.size)
        assertEquals(2L, st.skippedOtherCountry)
        val cola = out.first { it.code == "5449000054227" }
        assertEquals("Coca-Cola Original Taste", cola.name); assertEquals("Coca-Cola", cola.brand); assertEquals(42.0, cola.kcal, 0.0); assertEquals(10.6, cola.carbsG, 0.0)
        assertTrue(out.none { it.code == "0000101209159" || it.code == "0000105000042" })   // sprzedawane tylko poza Polską (Francja, USA)
    }

    private val header = "code\tproduct_name\tbrands\tcountries_tags\tenergy-kcal_100g\tproteins_100g\tfat_100g\tcarbohydrates_100g\tfiber_100g\tsugars_100g\tsalt_100g\tsodium_100g"
    private fun row(code: String, name: String, tags: String, kcal: String, p: String = "5", f: String = "5", c: String = "10") = "$code\t$name\tMarka X\t$tags\t$kcal\t$p\t$f\t$c\t\t\t\t"

    @Test fun `produkty bez kompletnych wartosci, ze zlym EAN albo niespojne sa pomijane, brak zgadywania`() {
        val lines = sequenceOf(
            header,
            row("5900820000011", "Pełny", "en:poland", "120"),
            row("5900820000028", "Bez kcal", "en:poland", ""),
            row("5900820000035", "Bez białka", "en:poland", "100", p = ""),
            row("123", "Zły kod", "en:poland", "100"),
            row("5900820000042", "Niespójny", "en:poland", "100", p = "90", f = "50", c = "40"),
            row("5900820000059", "Z Niemiec", "en:germany", "100"),
            row("5900820000066", "Polska i inne", "en:germany,en:poland,en:france", "80", p = "2", f = "1", c = "15")
        )
        val out = mutableListOf<CommunityProduct>()
        val st = OffPlParser.parse(lines, { out += it })
        assertEquals(listOf("Pełny", "Polska i inne"), out.map { it.name })
        assertEquals(4, st.skippedIncomplete); assertEquals(1L, st.skippedOtherCountry); assertEquals(7L, st.rowsRead)
    }

    @Test fun `kolumny po nazwach - zmiana kolejnosci nie psuje, zly plik daje blad`() {
        val shuffled = "countries_tags\tcode\tproduct_name\tproteins_100g\tfat_100g\tcarbohydrates_100g\tenergy-kcal_100g"
        val out = mutableListOf<CommunityProduct>()
        OffPlParser.parse(sequenceOf(shuffled, "en:poland\t5900820000011\tTest\t5\t5\t10\t120"), { out += it })
        assertEquals(120.0, out.single().kcal, 0.0)
        val e = runCatching { OffPlParser.parse(sequenceOf("a\tb", "1\t2"), {}) }.exceptionOrNull()
        assertTrue(e!!.message!!, "Open Food Facts" in e.message!!)
    }

    @Test fun `postep wolany co ustalona liczbe wierszy`() {
        val lines = sequence { yield(header); repeat(45_000) { yield(row("59008200000${it % 10}1", "P$it", "en:germany", "100")) } }
        val marks = mutableListOf<Long>()
        OffPlParser.parse(lines, {}, { marks += it })
        assertEquals(listOf(20_000L, 40_000L), marks)
    }

    // ---------- wyszukiwanie w bazie PL (odmiany, literówki, marka) ----------
    private class MemStore(val items: List<CommunityProduct>) : CommunityStore {
        override suspend fun count() = items.size
        override suspend fun importedAtMs(): Long? = null
        /** Jak FTS4: słowo zapytania (początek rdzenia) musi być prefiksem któregoś rdzenia z indeksu; gdy nic — wersja z OR. */
        override suspend fun candidates(queryTerms: List<String>, limit: Int): List<CommunityProduct> {
            fun match(p: CommunityProduct, all: Boolean): Boolean {
                val terms = p.indexTerms().split(' ')
                val f = queryTerms.map { q -> terms.any { it.startsWith(q) } }
                return if (all) f.all { it } else f.any { it }
            }
            val and = items.filter { match(it, true) }
            return (if (and.isNotEmpty() || queryTerms.size < 2) and else items.filter { match(it, false) }).take(limit)
        }
        override suspend fun replaceAll(products: Sequence<CommunityProduct>, nowMs: Long, onProgress: (Int) -> Unit) {}
    }

    private fun cp(code: String, name: String, brand: String?) = CommunityProduct(code, name, brand, 98.0, 11.0, 4.0, 3.5, null, null, null, null)
    private val store = MemStore(listOf(
        cp("5900512300108", "Serek wiejski naturalny", "Piątnica"), cp("5900512300115", "Serek homogenizowany waniliowy", "Piątnica"),
        cp("5901234123457", "Kakao ciemne", "Deco Moreno"), cp("5900820000011", "Mleko 2%", "Łaciate")
    ))

    @Test fun `wyszukiwanie w bazie PL - odmiana, marka, literowka, brak`() = runBlocking {
        assertEquals("Serek wiejski naturalny", CommunitySearch.search(store, "serka wiejskiego").first().name)       // odmiana
        assertEquals("Kakao ciemne", CommunitySearch.search(store, "kakao deco morena").first().name)                // literówka w marce
        assertEquals("Serek wiejski naturalny", CommunitySearch.search(store, "serek piątnica wiejski").first().name) // marka
        assertEquals("Mleko 2%", CommunitySearch.search(store, "mleka").first().name)
        assertTrue(CommunitySearch.search(store, "kasza gryczana").isEmpty())
        assertTrue(CommunitySearch.search(store, "  ").isEmpty())
    }

    @Test fun `produkt z bazy PL ma zrodlo OFF i jest do potwierdzenia`() {
        val p = cp("5900512300108", "Serek", "Piątnica").toProductData()
        assertEquals(ProductSource.OFF, p.source); assertFalse(p.confirmed); assertEquals("5900512300108", p.barcode)
    }
}
