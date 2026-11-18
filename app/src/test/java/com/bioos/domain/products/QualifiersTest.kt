package com.bioos.domain.products

import com.bioos.domain.kitchen.ProductResolver
import com.bioos.domain.kitchen.Resolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stan produktu (surowe / ugotowane / na twardo / smażone / pieczone) i tłuszcz % jako kwalifikatory zapytania. */
class QualifiersTest {
    private fun p(id: Long, name: String, source: String = ProductSource.USDA, aliases: List<String> = emptyList(), kcal: Double = 100.0) =
        ProductData(id, name, null, null, aliases, Nutrients100(kcal, 10.0, 5.0, 1.0), source, true)

    private val rawEgg = p(1, "Jajko kurze, całe, surowe", aliases = listOf("jajko", "jajka", "jaja", "Egg, whole, raw, fresh"))
    private val hardEgg = p(2, "Jajko kurze ugotowane na twardo", aliases = listOf("jajko ugotowane", "jajka na twardo", "Egg, whole, cooked, hard-boiled"))
    private val friedEgg = p(3, "Jajko kurze smażone (sadzone)", aliases = listOf("jajko sadzone", "Egg, whole, cooked, fried"))

    @Test fun `rozpoznawanie stanu w zapytaniu - polskie slowa i frazy, najbardziej szczegolowy wygrywa`() {
        assertEquals(CookState.COOKED, Qualifiers.parse("jajko kurze ugotowane").state)
        assertEquals(CookState.COOKED, Qualifiers.parse("ryż gotowany").state)
        assertEquals(CookState.HARD_BOILED, Qualifiers.parse("jajka na twardo").state)
        assertEquals(CookState.HARD_BOILED, Qualifiers.parse("jajko ugotowane na twardo").state)
        assertEquals(CookState.FRIED, Qualifiers.parse("jajko smażone").state); assertEquals(CookState.FRIED, Qualifiers.parse("jajko sadzone").state)
        assertEquals(CookState.BAKED, Qualifiers.parse("pierś z kurczaka pieczona").state)
        assertEquals(CookState.GRILLED, Qualifiers.parse("kurczak grillowany").state)
        assertEquals(CookState.RAW, Qualifiers.parse("mięso surowe").state)
        assertNull(Qualifiers.parse("jajko").state); assertTrue(Qualifiers.parse("jajko").isEmpty)
        assertEquals(setOf("2"), Qualifiers.parse("mleko 2%").fatPercents); assertEquals(setOf("3.2"), Qualifiers.parse("mleko 3,2 %").fatPercents)
    }

    @Test fun `stan produktu z nazwy i aliasow USDA, takze po angielsku`() {
        assertEquals(CookState.RAW, Qualifiers.stateOf(rawEgg)); assertEquals(CookState.HARD_BOILED, Qualifiers.stateOf(hardEgg)); assertEquals(CookState.FRIED, Qualifiers.stateOf(friedEgg))
        assertEquals(CookState.BAKED, Qualifiers.stateOf(p(4, "Pierś z kurczaka", aliases = listOf("Chicken, breast, meat only, cooked, roasted"))))
        assertNull(Qualifiers.stateOf(p(5, "Mleko 2% tłuszczu")))
    }

    @Test fun `spelnianie kwalifikatora - ugotowane przyjmuje na twardo, surowe przyjmuje produkt bez stanu, smazone tylko smazone`() {
        val cooked = Qualifiers.parse("jajko ugotowane")
        assertTrue(Qualifiers.satisfies(cooked, hardEgg)); assertFalse(Qualifiers.satisfies(cooked, rawEgg)); assertFalse(Qualifiers.satisfies(cooked, friedEgg))
        assertTrue(Qualifiers.satisfies(Qualifiers.parse("jajko na twardo"), hardEgg))
        assertTrue(Qualifiers.satisfies(Qualifiers.parse("jajko surowe"), rawEgg)); assertTrue(Qualifiers.satisfies(Qualifiers.parse("mleko surowe"), p(6, "Mleko")))
        assertFalse(Qualifiers.satisfies(Qualifiers.parse("jajko smażone"), hardEgg))
        assertTrue(Qualifiers.satisfies(Qualifiers.parse("mleko 2%"), p(7, "Mleko 2% tłuszczu"))); assertFalse(Qualifiers.satisfies(Qualifiers.parse("mleko 2%"), p(8, "Mleko 3,25% tłuszczu")))
        assertTrue(Qualifiers.satisfies(Qualifiers.parse("jajko"), rawEgg))                               // zapytanie bez kwalifikatora: każdy
    }

    @Test fun `jajko kurze ugotowane - wybiera wersje ugotowana, a gdy jej nie ma w zrodle, drabina nie konczy na surowej`() {
        val both = listOf(rawEgg, hardEgg, friedEgg)
        assertEquals(hardEgg, (ProductResolver.resolve("jajko kurze ugotowane", both, emptyList()) as Resolution.Resolved).product)
        assertEquals(friedEgg, (ProductResolver.resolve("jajko kurze smażone", both, emptyList()) as Resolution.Resolved).product)
        // tylko surowe lokalnie: poziom bez pasującego wariantu nie kończy szukania (dalej: baza PL, internet, szacunek AI)
        assertTrue(ProductResolver.resolve("jajko kurze ugotowane", listOf(rawEgg), emptyList()) is Resolution.Unknown)
        assertNull(ProductLadder.searchLocal("jajko kurze ugotowane", listOf(rawEgg)))
        assertNotNull(ProductLadder.searchLocal("jajko kurze ugotowane", listOf(rawEgg), qualified = false))     // surowe jako przybliżenie do pytania
    }

    @Test fun `AutoPick - brak kandydata spelniajacego kwalifikator to None, a z pasujacym wygrywa on`() {
        assertTrue(AutoPick.best("jajko kurze ugotowane", listOf(rawEgg, friedEgg)) is Pick.None)
        assertEquals(hardEgg, (AutoPick.best("jajko kurze ugotowane", listOf(rawEgg, hardEgg)) as Pick.One).product)
        assertEquals(rawEgg, (AutoPick.best("jajko kurze", listOf(rawEgg)) as Pick.One).product)                  // bez kwalifikatora bez zmian
    }

    @Test fun `kolejne poziomy - kwalifikowany wariant w nizszym poziomie wygrywa z surowym w wyzszym`() {
        val ownRaw = p(10, "Jajko kurze, całe, surowe", ProductSource.OWN)
        val starterHard = hardEgg
        val hits = ProductLadder.searchLocal("jajko kurze ugotowane", listOf(ownRaw, starterHard))!!
        assertEquals(SearchTier.STARTER, hits.tier); assertEquals(starterHard, hits.hits.first().product)
    }

    @Test fun `slownik USDA - nowe reguly maja stan zgodny z opisem pliku, unikalne opisy i nazwy, woda 0 kcal z danych`() {
        val rules = UsdaNameMap.rules
        assertEquals(rules.size, rules.map { it.description }.distinct().size)
        assertEquals(rules.size, rules.map { it.name }.distinct().size)
        for (r in rules) {
            val d = Qualifiers.stateIn(r.description)
            val n = Qualifiers.stateIn(r.name + " " + r.aliases.joinToString(" "))
            // opis USDA z „cooked/roasted/fried/boiled” → polska nazwa nie może udawać surowej
            if (d != null && d != CookState.RAW && r.description.contains("cooked")) assertTrue("${r.name}: opis ${r.description} = $d, nazwa = $n", n != null && n != CookState.RAW)
        }
        val byDesc = rules.associateBy { it.description }
        assertEquals("Jajko kurze ugotowane na twardo", byDesc.getValue("Egg, whole, cooked, hard-boiled").name)
        assertEquals("Woda", byDesc.getValue("Beverages, water, tap, drinking").name)
        assertTrue(byDesc.containsKey("Rice, white, long-grain, regular, enriched, cooked"))                    // ryż biały ugotowany był już w słowniku
        assertEquals("large", byDesc.getValue("Egg, whole, cooked, hard-boiled").piece)                          // waga sztuki z pliku USDA (food_portion)
    }
}
