package com.bioos.domain.products

import com.bioos.domain.kitchen.ProductResolver
import com.bioos.domain.kitchen.Resolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductLadderTest {
    private fun p(id: Long, name: String, source: String, brand: String? = null, confirmed: Boolean = true) =
        ProductData(id, name, brand, null, emptyList(), Nutrients100(100.0, 10.0, 5.0, 10.0), source, confirmed)

    private val own = p(1, "Serek wiejski", ProductSource.OWN, "Piątnica")
    private val usda = p(2, "Serek wiejski 2%", ProductSource.USDA)
    private val cached = p(3, "Serek wiejski light", ProductSource.OFF, confirmed = false)

    @Test fun `poziom zalezy od zrodla`() {
        assertEquals(SearchTier.OWN, SearchTier.of(own)); assertEquals(SearchTier.OWN, SearchTier.of(p(9, "x", ProductSource.LABEL)))
        assertEquals(SearchTier.STARTER, SearchTier.of(usda)); assertEquals(SearchTier.CACHED, SearchTier.of(cached))
    }

    @Test fun `pierwszy poziom z trafieniem konczy szukanie - wlasne przed baza startowa`() {
        val r = ProductLadder.searchLocal("serek wiejski", listOf(cached, usda, own))!!
        assertEquals(SearchTier.OWN, r.tier)
        assertEquals(listOf(1L), r.hits.map { it.product.id }) // produkty z niższych poziomów nie trafiają do wyników
    }

    @Test fun `gdy brak wlasnego - baza startowa, potem zapisane z internetu`() {
        assertEquals(SearchTier.STARTER, ProductLadder.searchLocal("serek wiejski", listOf(cached, usda))!!.tier)
        assertEquals(SearchTier.CACHED, ProductLadder.searchLocal("serek wiejski", listOf(cached))!!.tier)
    }

    @Test fun `wlasny produkt ktory nie pasuje nie blokuje nizszych poziomow`() {
        val other = p(4, "Masło", ProductSource.OWN)
        assertEquals(SearchTier.STARTER, ProductLadder.searchLocal("serek", listOf(other, usda))!!.tier)
    }

    @Test fun `nic lokalnie to null - dalej internet i reczne dodanie`() {
        assertNull(ProductLadder.searchLocal("cottage", listOf(own, usda)))
        assertNull(ProductLadder.searchLocal("   ", listOf(own)))
    }

    @Test fun `resolver uzywa drabiny - wlasny wygrywa bez pytania mimo podobnych z bazy startowej`() {
        val r = ProductResolver.resolve("serek wiejski", listOf(own, usda, cached), emptyList())
        assertTrue(r.toString(), r is Resolution.Resolved && r.product.id == 1L)
    }

    @Test fun `resolver bez trafienia lokalnie zwraca Unknown`() {
        assertEquals(Resolution.Unknown, ProductResolver.resolve("cottage", listOf(own), emptyList()))
    }

    @Test fun `ogranicznik zapytan - okno przesuwne i czas oczekiwania`() {
        var now = 0L
        val rl = RateLimiter(3, 60_000) { now }
        repeat(3) { assertEquals(0L, rl.tryAcquire()); now += 1000 }
        assertEquals(57_000L, rl.tryAcquire()) // najstarsze zapytanie z t=0 wygasa po 60 s; teraz t=3 s
        now = 60_000
        assertEquals("najstarsze wygasło", 0L, rl.tryAcquire())
    }
}
