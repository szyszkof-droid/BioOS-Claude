package com.bioos.audit

import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.Qualifiers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class KitchenCandidateExclusionTest {
    private fun exercise(query: String, names: List<String>, shared: Boolean, expected: Set<String>) = runBlocking {
        val catalog = Kit.FakeCatalog(mutableListOf())
        val products = names.map { Kit.product(0, it, n = Kit.rice).copy(source = ProductSource.OFF) }
        if (shared) catalog.sharedFn = { SharedResolution.Choose(products, "wybierz") }
        else catalog.communityFn = { products }
        val env = Kit.Env(catalog)
        env.executor.execute(ToolCall.AddIngredient(query, Quantity(grams = 53.0), localOnly = true), localOnly = true)
        val adopted = catalog.products.map { it.name }.toSet()
        assertEquals(query, expected, adopted)
        assertTrue(catalog.aiAsked.isEmpty())
    }

    @Test fun noForbiddenFlavourOnFallback() = exercise("pomarańczy bez mango",
        listOf("Nektar Pomarańcza Mango", "Sok 100% pomarańcza mango", "Smoothie mango-pomarańcza"), false, emptySet())

    @Test fun sharedChoicesSkipConflictBeforeAdoption() = exercise("napój bez mleka",
        listOf("Napój z mlekiem", "Napój bez mleka"), true, setOf("Napój bez mleka"))

    @Test fun exclusionAlsoAppliesAfterReordering() = exercise("chleb bez sezamu",
        listOf("Chleb bez sezamu", "Chleb z sezamem"), true, setOf("Chleb bez sezamu"))

    @Test fun unverifiedIsStillACandidate() = exercise("jogurt bez cukru",
        listOf("Jogurt naturalny", "Jogurt z cukrem"), true, setOf("Jogurt naturalny"))

    @Test fun instrumentalAfterG() = exercise("naleśniki bez twarogu",
        listOf("Naleśniki z twarogiem", "Naleśniki bez twarogu"), true, setOf("Naleśniki bez twarogu"))

    @Test fun instrumentalAfterK() = exercise("mus bez jabłka",
        listOf("Mus z jabłkiem", "Mus bez jabłka"), true, setOf("Mus bez jabłka"))

    @Test fun compatibleChoiceIsPreserved() = exercise("napój z mango",
        listOf("Napój z mango"), true, setOf("Napój z mango"))

    @Test fun dryIsIncompatibleWithCooked() {
        val cooked = Kit.product(99, "Ryż gotowany", n = Kit.rice)
        assertFalse(Qualifiers.satisfies(Qualifiers.parse("ryżu suchego"), cooked))
        assertFalse(Qualifiers.satisfies(Qualifiers.parse("suchy ryż"), cooked))
    }

    @Test fun ordinaryDryGoodsDoNotImplyBaking() {
        val raw = Kit.product(98, "Makaron surowy", n = Kit.rice)
        assertTrue(Qualifiers.satisfies(Qualifiers.parse("suchego makaronu"), raw))
        assertNull(Qualifiers.stateIn("prażona sucha"))
        assertNull(Qualifiers.stateIn("dry roasted"))
    }
}
