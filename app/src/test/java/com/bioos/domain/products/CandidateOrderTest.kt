package com.bioos.domain.products

import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateOrderTest {
    private fun p(id: Long, name: String) = ProductData(id = id, name = name, nutrients = Nutrients100(100.0, 1.0, 1.0, 1.0), source = ProductSource.OWN, confirmed = true)
    private val a = p(1, "A"); private val b = p(2, "B"); private val c = p(3, "C"); private val d = p(4, "D")
    private fun ref(x: ProductData) = "ref:${x.id}"

    @Test fun `moje domyslne na gorze, potem ostatnio uzyte, potem najczestsze, reszta w kolejnosci zrodla`() {
        val usage = mapOf(2L to UsageStat(1, 500L), 3L to UsageStat(9, 100L), 4L to UsageStat(2, 100L))
        assertEquals(listOf("D", "B", "C", "A"), CandidateOrder.order(listOf(a, b, c, d), usage, "ref:4", ::ref).map { it.name })
        assertEquals(listOf("B", "C", "D", "A"), CandidateOrder.order(listOf(a, b, c, d), usage, null, ::ref).map { it.name })
    }

    @Test fun `bez danych kolejnosc zrodla, liczba opcji niezmieniona, nic nie jest usuniete`() {
        val out = CandidateOrder.order(listOf(c, a, b), emptyMap(), null, ::ref)
        assertEquals(listOf("C", "A", "B"), out.map { it.name })
        assertEquals(setOf("A", "B", "C"), out.map { it.name }.toSet())
    }

    @Test fun `statystyki z zdarzen - liczba i ostatni czas`() {
        val s = CandidateOrder.stats(listOf(1L to 10L, 1L to 30L, 2L to 5L))
        assertEquals(UsageStat(2, 30L), s[1L]); assertEquals(UsageStat(1, 5L), s[2L])
    }
}
