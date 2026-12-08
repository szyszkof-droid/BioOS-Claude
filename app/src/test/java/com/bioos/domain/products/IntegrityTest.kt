package com.bioos.domain.products

import com.bioos.data.products.AdoptResult
import com.bioos.data.products.SaveResult
import com.bioos.domain.dishes.Alternatives
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Integralność dopasowania (poprawki po teście na telefonie): nazwy złożone z alternatyw, pierwszeństwo źródeł, rzeczownik główny, przegląd bazy. */
class IntegrityTest {
    private val n = Nutrients100(100.0, 5.0, 5.0, 10.0)
    private fun p(id: Long, name: String, source: String = ProductSource.USDA, aliases: List<String> = emptyList(), confirmed: Boolean = true, brand: String? = null) =
        ProductData(id, name, brand, null, aliases, n, source, confirmed)

    private class Store : com.bioos.data.products.ProductStore {
        val rows = linkedMapOf<Long, ProductData>(); var next = 1L
        override fun observeAll(): kotlinx.coroutines.flow.Flow<List<ProductData>> = kotlinx.coroutines.flow.MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = next++; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    @Test fun `nazwa z alternatywa jest zlozona`() {
        assertTrue(Alternatives.isComposite("olej lub roztopione masło"))
        assertTrue(Alternatives.isComposite("masło albo margaryna"))
        assertTrue(Alternatives.isComposite("masło/olej"))
        assertTrue(Alternatives.isComposite("oil or melted butter"))
        assertFalse(Alternatives.isComposite("Mleko 2% tłuszczu"))
        assertFalse(Alternatives.isComposite("Mleko 2/3,2%"))     // części bez liter nie są alternatywami
    }

    @Test fun `produkt o nazwie zlozonej nigdy nie jest dopasowywany`() {
        val composite = p(1, "olej lub roztopione masło", ProductSource.AI_ESTIMATE, confirmed = false)
        val oil = p(2, "Olej rzepakowy")
        val butter = p(3, "Masło extra")
        // oba pojedyncze składniki („oleju”, „masła”) nie mogą skończyć na produkcie złożonym
        assertEquals(listOf("Olej rzepakowy"), ProductSearch.search("oleju", listOf(composite, oil, butter)).map { it.product.name })
        assertEquals(listOf("Masło extra"), ProductSearch.search("masła", listOf(composite, oil, butter)).map { it.product.name })
        assertTrue(ProductSearch.search("olej lub roztopione masło", listOf(composite)).isEmpty())
        assertTrue(ProductSearch.search("masła", listOf(composite)).isEmpty())
    }

    @Test fun `repozytorium nie zapisuje produktu o nazwie zlozonej`() = runBlocking {
        val store = Store()
        val repo = com.bioos.data.products.ProductRepository(store, { Result.failure(Exception()) })
        val r = repo.save(p(0, "olej lub roztopione masło", ProductSource.OWN), userConfirmed = true)
        assertTrue(r.toString(), r is SaveResult.Rejected)
        assertTrue(repo.adoptOnline(p(0, "masło/olej", ProductSource.OFF)) is AdoptResult.Rejected)
        assertTrue(repo.addAiEstimate(AiEstimate("olej lub masło", null, n, AiConfidence.LOW)) is AdoptResult.Rejected)
        assertTrue(store.rows.isEmpty())
    }

    @Test fun `niepotwierdzony szacunek AI jest ostatnim poziomem drabiny`() {
        val aiEgg = p(1, "duże jajka", ProductSource.AI_ESTIMATE, confirmed = false)
        val usda = p(2, "Jajko kurze, całe, surowe", ProductSource.USDA, aliases = listOf("jajko", "jajka", "jaja"))
        assertEquals(SearchTier.ESTIMATE, SearchTier.of(aiEgg))
        assertEquals(SearchTier.OWN, SearchTier.of(aiEgg.copy(confirmed = true)))
        // „jajka” i „duże jajka” → całe jajko USDA, nie szacunek AI
        for (q in listOf("jajka", "duże jajka", "2 jajka")) {
            val hit = ProductLadder.searchLocal(q, listOf(aiEgg, usda))!!
            assertEquals(q, SearchTier.STARTER, hit.tier)
            assertEquals(q, "Jajko kurze, całe, surowe", hit.hits.first().product.name)
        }
        // bez USDA szacunek zostaje jako ostatnia deska ratunku
        assertEquals(SearchTier.ESTIMATE, ProductLadder.searchLocal("jajka", listOf(aiEgg))!!.tier)
    }

    @Test fun `slowa po przyimku w to dopowiedzenie a nie nazwa produktu`() {
        val szprot = p(1, "Szprot w oleju roślinnym", ProductSource.OFF, brand = "EvraFish")
        val sardynki = p(2, "Sardynki w oleju roślinnym", ProductSource.OFF, brand = "Marinero")
        val oil = p(3, "Olej rzepakowy")
        val hits = ProductSearch.search("olej roślinny", listOf(szprot, sardynki, oil)).map { it.product.name }
        assertTrue(hits.toString(), "Szprot w oleju roślinnym" !in hits && "Sardynki w oleju roślinnym" !in hits)
        // sam użytkownik pisze „w oleju” → pełna nazwa; rzeczownik główny nadal działa
        assertEquals("Szprot w oleju roślinnym", ProductSearch.search("szprot w oleju", listOf(szprot, sardynki, oil)).first().product.name)
        assertEquals("Szprot w oleju roślinnym", ProductSearch.search("szprot", listOf(szprot, sardynki, oil)).first().product.name)
    }

    @Test fun `przeglad bazy nie zglasza luznych podobienstw`() {
        val mix = p(1, "mieszanka nasion do pieczywa", ProductSource.AI_ESTIMATE, confirmed = false)
        val bread = p(2, "Chleb z mąką krojony - pieczywo mieszane", ProductSource.OFF)
        assertTrue(ProductAudit.audit(listOf(mix, bread)).isEmpty())
    }

    @Test fun `przeglad bazy znajduje zlozone nazwy i szacunki przeslaniajace lepsze dane`() {
        val composite = p(1, "olej lub roztopione masło", ProductSource.AI_ESTIMATE, confirmed = false)
        val aiEgg = p(2, "duże jajka", ProductSource.AI_ESTIMATE, confirmed = false)
        val aiLonely = p(3, "kasztany jadalne", ProductSource.AI_ESTIMATE, confirmed = false)
        val usda = p(4, "Jajko kurze, całe, surowe", ProductSource.USDA, aliases = listOf("jajka"))
        val found = ProductAudit.audit(listOf(composite, aiEgg, aiLonely, usda))
        assertEquals(listOf(1L to ProductAudit.Kind.COMPOSITE_NAME, 2L to ProductAudit.Kind.SHADOWS_BETTER), found.map { it.product.id to it.kind })
        // lepsze źródło z bazy PL (osobny plik) też przesłania
        val withPl = ProductAudit.audit(listOf(aiLonely)) { name -> if ("kasztan" in name) p(0, "Kasztany jadalne", ProductSource.OFF, brand = "PL") else null }
        assertEquals(1, withPl.size)
        // potwierdzony szacunek nie jest zgłaszany
        assertTrue(ProductAudit.audit(listOf(aiEgg.copy(confirmed = true), usda)).isEmpty())
    }
}
