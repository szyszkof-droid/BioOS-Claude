package com.bioos.domain.ingredients

import com.bioos.domain.kitchen.DraftEvaluator
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Kontrola odchylenia od typowej wartości (decyzja 108): produkt OFF „do potwierdzenia” z kcal/100 g > 3× albo < 1/3 mediany kategorii nie wchodzi do sum, dopóki nie zostanie potwierdzony. */
class TypicalDeviationTest {
    private val set = TypicalOffAsset.parse(File("src/main/assets/typical_off.tsv").readLines(Charsets.UTF_8).asSequence())

    @Before fun setUp() { TypicalReference.set = set }
    @After fun tearDown() { TypicalReference.set = TypicalSet.EMPTY }

    private fun off(name: String, kcal: Double, id: Long = 1, confirmed: Boolean = false, source: String = ProductSource.OFF) =
        ProductData(id, name, "Łaciate", null, emptyList(), Nutrients100(kcal, kcal / 20, kcal / 20, kcal / 10), source, confirmed)

    @Test fun `mleko w proszku nazwane po prostu mleko - 499 vs ok 50 jest ostrzezeniem z liczbami`() {
        val r = TypicalDeviation.check(off("Łaciate mleko", 499.0))
        assertNotNull(r); assertEquals("odbiega od typowej: 499 vs ok. 50 kcal/100 g", r!!.message)
    }

    @Test fun `zwykle mleko 3,2 procent nie jest ostrzezeniem`() {
        assertNull(TypicalDeviation.check(off("Mleko Łaciate 3,2%", 60.0)))
        assertNull(TypicalDeviation.check(off("Mleko 2%", 50.0)))
    }

    @Test fun `granica 3 razy - rowno nie, ponad tak, w dol tak`() {
        assertNull(TypicalDeviation.check(off("Mleko", 150.0)))
        assertNotNull(TypicalDeviation.check(off("Mleko", 150.5)))
        assertNull(TypicalDeviation.check(off("Mleko", 16.7)))
        assertNotNull(TypicalDeviation.check(off("Mleko", 16.0)))
    }

    @Test fun `potwierdzony produkt, inne zrodlo i nazwa spoza kategorii nie podlegaja kontroli`() {
        assertNull(TypicalDeviation.check(off("Łaciate mleko", 499.0, confirmed = true)))
        assertNull(TypicalDeviation.check(off("Łaciate mleko", 499.0, source = ProductSource.OWN)))
        assertNull(TypicalDeviation.check(off("Mleko", 499.0, source = ProductSource.USDA)))
        assertNull("brak pasującego rekordu = brak kontroli", TypicalDeviation.check(off("Pierś z kurczaka", 900.0)))
        assertNull("wykluczenie nazwy (w proszku) nie dopasowuje rekordu", TypicalDeviation.check(off("Mleko w proszku", 499.0)))
        // rekordy bez wartości (missing: twaróg chudy/tłusty) nie dają progu — liczy się mediana rekordów z wartościami (twaróg półtłusty 117,5): chudy 70 kcal przechodzi
        assertNull(TypicalDeviation.check(off("Twaróg chudy", 70.0)))
        assertEquals(117.5, TypicalDeviation.check(off("Twaróg chudy", 400.0))!!.typicalKcal, 0.01)
    }

    @Test fun `bez zaladowanych rekordow kontrola jest wylaczona`() {
        assertNull(TypicalDeviation.check(off("Łaciate mleko", 499.0), TypicalSet.EMPTY))
    }

    @Test fun `szkic - pozycja odbiegajaca nie wchodzi do sumy, blokuje zapis i wraca po potwierdzeniu`() {
        val powder = off("Łaciate mleko", 499.0, id = 1); val milk = off("Mleko Łaciate 3,2%", 60.0, id = 2, confirmed = true)
        val draft = KitchenDraft(ingredients = listOf(IngredientRef(1, "mleko", 200.0), IngredientRef(2, "mleko", 200.0)))
        val ev = DraftEvaluator.evaluate(draft, mapOf(1L to powder, 2L to milk), emptyList())
        assertEquals(1, ev.deviating.size); assertEquals(1, ev.deviating.single().index)
        assertEquals("suma tylko z potwierdzonego mleka (200 g × 60 kcal)", 120.0, ev.calculation!!.totals.macros.kcal, 0.5)
        assertTrue(ev.partial); assertFalse(ev.savable)
        val after = DraftEvaluator.evaluate(draft, mapOf(1L to powder.copy(confirmed = true), 2L to milk), emptyList())
        assertTrue(after.deviating.isEmpty()); assertEquals(998.0 + 120.0, after.calculation!!.totals.macros.kcal, 1.0); assertTrue(after.savable)
    }

    @Test fun `szkic z samą odbiegajaca pozycja - brak sumy, pozycja na liscie deviating`() {
        val ev = DraftEvaluator.evaluate(KitchenDraft(ingredients = listOf(IngredientRef(1, "mleko", 200.0))), mapOf(1L to off("Łaciate mleko", 499.0)), emptyList())
        assertNull(ev.calculation); assertEquals(1, ev.deviating.size); assertFalse(ev.savable)
    }

    @Test fun `asset ma kolumny nazw dla rekordow estimate`() {
        assertTrue(set.records.filter { it.mode == TypicalRecord.MODE_ESTIMATE }.all { it.nameRe.isNotBlank() })
    }
}
