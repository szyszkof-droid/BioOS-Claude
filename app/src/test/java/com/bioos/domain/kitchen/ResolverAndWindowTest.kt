package com.bioos.domain.kitchen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolverAndWindowTest {
    private val products = Kit.catalogProducts()
    private fun resolve(q: String, ex: List<FoodExclusion> = emptyList()) = ProductResolver.resolve(q, products, ex)

    // ---------- ProductResolver ----------

    @Test fun `wyrazny zwyciezca - marka rozstrzyga`() {
        assertEquals(4L, (resolve("serek wiejski piątnica") as Resolution.Resolved).product.id)
        assertEquals(5L, (resolve("serek wiejski mlekovita") as Resolution.Resolved).product.id)
        assertEquals(6L, (resolve("kakao deco morena") as Resolution.Resolved).product.id)
    }

    @Test fun `rowne trafienia - pytamy, a kandydaci to tylko podobnie dobre`() {
        val r = resolve("mleko") as Resolution.Ambiguous
        assertEquals(setOf(8L, 9L), r.candidates.map { it.id }.toSet())
    }

    @Test fun `warianty tego samego produktu - wygrywa typowy (naturalny), light tylko gdy wpisany`() {
        val r = resolve("serek wiejski") as Resolution.Resolved
        assertEquals(4L, r.product.id)                                   // „Serek wiejski naturalny”, nie „light”
        assertEquals(5L, (resolve("serek wiejski light") as Resolution.Resolved).product.id)
    }

    @Test fun `brak trafienia - nieznany`() = assertTrue(resolve("pomidor") is Resolution.Unknown)

    @Test fun `wykluczenie po nazwie i po produkcie, a niezwiazane przechodzi`() {
        val nuts = listOf(FoodExclusion("alergia", "orzechy"))
        assertTrue(resolve("orzechy laskowe", nuts) is Resolution.Excluded)
        assertTrue(resolve("masło orzechowe", nuts) is Resolution.Excluded)
        assertTrue(resolve("masło extra", nuts) is Resolution.Resolved)
    }

    // ---------- ExclusionFilter ----------

    @Test fun `filtr wykluczen - odmiana, literowka i wielowyrazowe hasla`() {
        val e = listOf(FoodExclusion("nie jem", "mleko"), FoodExclusion("nie lubię", "serek wiejski"))
        assertEquals("mleko", ExclusionFilter.matchName("mleka", e)!!.term)
        assertEquals("serek wiejski", ExclusionFilter.matchName("Serek wiejski light", e)!!.term)
        assertNull(ExclusionFilter.matchName("serek homogenizowany", e))
        assertNull(ExclusionFilter.matchName("ryż", e)); assertNull(ExclusionFilter.matchName("ryż", emptyList()))
    }

    // ---------- ContextWindow ----------

    private fun msg(id: Long) = ChatMessage(id, 1, if (id % 2 == 1L) ChatRole.USER else ChatRole.ASSISTANT, "m$id", id)

    @Test fun `okno 12 wiadomosci - krotka rozmowa bez streszczenia`() {
        val plan = ContextWindow.plan((1L..8L).map(::msg), null)
        assertEquals(8, plan.recent.size); assertTrue(plan.toSummarize.isEmpty()); assertNull(plan.summaryText)
    }

    @Test fun `okno 12 - dokladnie 12 nie wymaga streszczenia, 13 wymaga streszczenia najstarszej`() {
        assertTrue(ContextWindow.plan((1L..12L).map(::msg), null).toSummarize.isEmpty())
        val p = ContextWindow.plan((1L..13L).map(::msg), null)
        assertEquals((2L..13L).toList(), p.recent.map { it.id }); assertEquals(listOf(1L), p.toSummarize.map { it.id }); assertTrue(p.needsSummary)
    }

    @Test fun `streszczenie obejmuje starsze - do zrolowania tylko nowe poza oknem`() {
        val p = ContextWindow.plan((1L..30L).map(::msg), KitchenSummary("Użytkownik robi omlet.", coversUpToMessageId = 10))
        assertEquals((19L..30L).toList(), p.recent.map { it.id })
        assertEquals((11L..18L).toList(), p.toSummarize.map { it.id })
        assertEquals("Użytkownik robi omlet.", p.summaryText)
        val covered = ContextWindow.plan((1L..30L).map(::msg), KitchenSummary("s", coversUpToMessageId = 18))
        assertTrue(covered.toSummarize.isEmpty())
    }

    @Test fun `wiadomosci nieposortowane i pusta lista`() {
        assertEquals(listOf(1L, 2L, 3L), ContextWindow.plan(listOf(msg(3), msg(1), msg(2)), null).recent.map { it.id })
        assertTrue(ContextWindow.plan(emptyList(), null).recent.isEmpty())
    }
}
