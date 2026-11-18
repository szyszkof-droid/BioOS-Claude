package com.bioos.domain.products

import com.bioos.domain.kitchen.ProductResolver
import com.bioos.domain.kitchen.Resolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Typowość: „jajko/jajka” = całe jajko (białko i żółtko tylko gdy wpisane); „woda” = zwykła woda przed wodami marek. */
class TypicalityTest {
    private fun p(id: Long, name: String, brand: String? = null, source: String = ProductSource.USDA, aliases: List<String> = emptyList(), kcal: Double = 100.0) =
        ProductData(id, name, brand, null, aliases, Nutrients100(kcal, 10.0, 5.0, 1.0), source, true)

    private val whole = p(1, "Jajko kurze, całe, surowe", aliases = listOf("jajko", "jajka", "jaja"))
    private val white = p(2, "Białko jaja kurzego, surowe", aliases = listOf("białko jajka", "jajko białko"))
    private val yolk = p(3, "Żółtko jaja kurzego, surowe", aliases = listOf("żółtko jajka"))
    private val hard = p(4, "Jajko kurze ugotowane na twardo", aliases = listOf("jajko ugotowane"))
    private val all = listOf(white, yolk, hard, whole)

    @Test fun `jajka bez pytania - cale jajko surowe`() {
        for (q in listOf("jajko", "jajka", "jaja", "jajko kurze")) {
            val r = ProductResolver.resolve(q, all, emptyList())
            assertTrue("$q -> $r", r is Resolution.Resolved)
            assertEquals(q, whole, (r as Resolution.Resolved).product)
        }
        assertEquals(whole, (AutoPick.best("jajka", all) as Pick.One).product)
    }

    @Test fun `bialko i zoltko tylko gdy wpisane`() {
        assertEquals(white, (ProductResolver.resolve("białko jajka", all, emptyList()) as Resolution.Resolved).product)
        assertEquals(yolk, (ProductResolver.resolve("żółtko jajka", all, emptyList()) as Resolution.Resolved).product)
        assertEquals(hard, (ProductResolver.resolve("jajko ugotowane", all, emptyList()) as Resolution.Resolved).product)
    }

    @Test fun `gdy jedyne trafienie to bialko, nie jest odrzucane`() {
        assertEquals(white, (AutoPick.best("jajko", listOf(white)) as Pick.One).product)
    }

    @Test fun `woda - zwykla woda z danych wygrywa z wodami marek`() {
        val plain = p(10, "Woda", kcal = 0.0, aliases = listOf("woda pitna"))
        val brand1 = p(11, "Woda niegazowana", "Cisowianka", ProductSource.OFF, kcal = 0.0)
        val brand2 = p(12, "Woda mineralna", "Żywiec Zdrój", ProductSource.OFF, kcal = 0.0)
        val r = ProductResolver.resolve("woda", listOf(brand1, brand2, plain), emptyList())
        assertEquals(plain, (r as Resolution.Resolved).product)
        assertEquals(0.0, plain.nutrients.kcal, 0.0)
        assertEquals(plain, (AutoPick.best("woda", listOf(brand1, brand2, plain)) as Pick.One).product)
        // z marką w zapytaniu wygrywa woda marki
        assertEquals(brand1, (AutoPick.best("woda Cisowianka", listOf(brand1, brand2, plain)) as Pick.One).product)
    }
}
