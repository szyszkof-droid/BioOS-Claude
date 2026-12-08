package com.bioos.data.dishes

import com.bioos.domain.dishes.Alternatives
import com.bioos.domain.dishes.ParsedRecipe
import com.bioos.domain.dishes.RecipeParser
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.Nutrients100
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** „X lub Y” (np. „olej lub roztopione masło”): dwa RÓŻNE produkty do wyboru — domyślnie pierwszy, zamiana jednym stuknięciem; nigdy jeden produkt z połączonej nazwy. Fikstura: naleśniki. */
class AlternativesTest {
    private val oil = Kit.product(301, "Olej rzepakowy", n = Nutrients100(900.0, 0.0, 100.0, 0.0), aliases = listOf("olej")).copy(tbspG = 13.5)
    private val butter = Kit.product(302, "Masło", n = Nutrients100(740.0, 0.7, 82.0, 0.7), aliases = listOf("masło", "masło roztopione")).copy(tbspG = 14.2)
    private val flour = Kit.product(303, "Mąka pszenna", n = Nutrients100(350.0, 10.0, 1.0, 72.0), aliases = listOf("mąka"))
    private val milk = Kit.product(304, "Mleko 2%", n = Nutrients100(50.0, 3.4, 2.0, 4.8), aliases = listOf("mleko")).copy(densityGPerMl = 1.03)
    private val egg = Kit.product(305, "Jajka", n = Kit.egg, piece = 60.0, aliases = listOf("jajko", "jajka"))
    private val all = listOf(oil, butter, flour, milk, egg)

    @Test fun `rozdzielanie alternatyw - lub, albo, or, ukosnik, a liczby i pojedyncze nazwy zostaja`() {
        assertEquals(listOf("olej", "roztopione masło"), Alternatives.split("olej lub roztopione masło"))
        assertEquals(listOf("masło", "margaryna"), Alternatives.split("masło albo margaryna"))
        assertEquals(listOf("oil", "melted butter"), Alternatives.split("oil or melted butter"))
        assertEquals(listOf("masło", "olej"), Alternatives.split("masło/olej"))
        assertEquals(listOf("mleko 2% lub 3,2%"), Alternatives.split("mleko 2% lub 3,2%"))        // druga część bez liter nie jest alternatywą
        assertEquals(listOf("jajka"), Alternatives.split("jajka")); assertEquals(listOf("pierś z kurczaka"), Alternatives.split("pierś z kurczaka"))
    }

    @Test fun `linia z alternatywa - nazwa to pierwsza alternatywa, reszta osobno, ilosc z calej linii`() {
        val p = RecipeParser.ingredientOf("olej lub roztopione masło", "3 łyżki oleju lub roztopionego masła")
        assertEquals("olej", p.name); assertEquals(listOf("roztopione masło"), p.alternatives)
        assertTrue("ilosc to 3 lyzki z calej linii", p.qty.needsProduct)
        assertTrue(RecipeParser.ingredientOf("mąka", "140 g mąki").alternatives.isEmpty())
    }

    private suspend fun draft(): RecipeDraft {
        val service = RecipeImportService(null, ExecutorIngredientMatcher({ val e = Kit.Env(Kit.FakeCatalog(all.toMutableList())); e.executor to e.drafts }, { all }))
        val recipe = ParsedRecipe(
            "Naleśniki", 8, 30,
            listOf(
                RecipeParser.ingredientOf("mąka", "140 g mąki"), RecipeParser.ingredientOf("mleko", "250 ml mleka"), RecipeParser.ingredientOf("jajka", "2 duże jajka"),
                RecipeParser.ingredientOf("olej lub roztopione masło", "3 łyżki oleju lub roztopionego masła")
            ),
            listOf("Wymieszaj."), emptyList()
        )
        return service.draftFrom(recipe, "test")
    }

    @Test fun `nalesniki - olej i maslo to dwa osobne produkty, domyslnie pierwszy, ta sama ilosc z miary lyzki`() = runBlocking {
        val line = draft().lines.last()
        assertEquals(oil.id, line.product!!.id); assertEquals(3 * 13.5, line.grams!!, 1e-9)
        val alt = line.alternatives.single()
        assertEquals(butter.id, alt.product!!.id); assertNotEquals("nie jeden produkt", line.product!!.id, alt.product!!.id)
        assertEquals("alternatywa liczy gramy ze swojej miary lyzki", 3 * 14.2, alt.grams!!, 1e-9)
    }

    @Test fun `pozostale skladniki naleniskow nie maja alternatyw`() = runBlocking {
        val lines = draft().lines
        assertTrue(lines.dropLast(1).all { it.alternatives.isEmpty() })
        assertEquals(listOf(flour.id, milk.id, egg.id, oil.id), lines.map { it.product!!.id })
    }

    // ---------- czat: „olej lub roztopione masło” ----------

    @Test fun `czat - lub to pytanie ktory - oba warianty do wyboru, nic nie dodane po cichu, wybor dodaje dokladnie wskazany produkt (decyzja 2026-11-25)`() = runBlocking {
        val e = Kit.Env(Kit.FakeCatalog(all.toMutableList()))
        val r = e.executor.execute(ToolCall.AddIngredient("olej lub roztopione masło", Quantity(grams = 30.0))) as ToolResult.Ambiguous
        assertEquals(setOf(oil.id, butter.id), r.candidates.map { it.id }.toSet())
        assertTrue("żaden produkt nie został dodany sam", e.drafts.draft.ingredients.none { it.productId != null })
        // wybór: dokładnie ten produkt, gramatura z wypowiedzi
        e.executor.execute(ToolCall.AddIngredient("olej lub roztopione masło", Quantity(grams = 30.0), productId = butter.id))
        assertTrue(e.drafts.draft.ingredients.any { it.productId == butter.id && it.grams == 30.0 })
    }

    @Test fun `czat - olej lub maslo - zawsze pytanie ktory, bez wyjatkow (obie w bazie, tylko jedna, zadna)`() = runBlocking {
        // obie w bazie: dwie opcje
        val both = Kit.Env(Kit.FakeCatalog(all.toMutableList()))
        val r1 = both.executor.execute(ToolCall.AddIngredient("olej lub masło", Quantity(grams = 20.0))) as ToolResult.Ambiguous
        assertEquals(setOf(oil.id, butter.id), r1.candidates.map { it.id }.toSet())
        assertTrue(both.drafts.draft.ingredients.none { it.productId != null })
        // tylko jedna w bazie: nadal pytanie (jedna opcja + informacja, że drugiej brak), nic dodane po cichu
        val one = Kit.Env(Kit.FakeCatalog(all.filter { it.id != butter.id }.toMutableList()))
        val r2 = one.executor.execute(ToolCall.AddIngredient("olej lub masło", Quantity(grams = 20.0))) as ToolResult.Ambiguous
        assertEquals(listOf(oil.id), r2.candidates.map { it.id }); assertTrue(r2.message, r2.message.contains("Nie znaleziono w bazach"))
        assertTrue(one.drafts.draft.ingredients.none { it.productId != null })
        // żadna w bazie: pytanie bez opcji (pole „Wpisz inny produkt”), pozycja czeka „do wyboru”
        val none = Kit.Env(Kit.FakeCatalog(all.filter { it.id != butter.id && it.id != oil.id }.toMutableList()))
        val r3 = none.executor.execute(ToolCall.AddIngredient("olej lub masło", Quantity(grams = 20.0))) as ToolResult.Ambiguous
        assertTrue(r3.candidates.isEmpty()); assertTrue(none.drafts.draft.ingredients.none { it.productId != null })
        assertEquals("pozycja czeka w szkicu", 1, none.drafts.draft.ingredients.size)
    }

    @Test fun `nie ma sztywnego mapowania maslo i olej w jeden produkt - slowniki i aliasy`() {
        val rules = com.bioos.domain.products.UsdaNameMap.rules
        for (r in rules) assertFalse(r.name + " " + r.aliases, (r.aliases + r.name).any { a -> val l = a.lowercase(); (" lub " in l || " albo " in l || "/" in l) && l.contains("masło") && l.contains("olej") })
        val butterRules = rules.filter { it.description.startsWith("Butter") }; assertTrue(butterRules.isNotEmpty())
        assertTrue(butterRules.all { r -> (r.aliases + r.name).none { it.lowercase().contains("olej") } })
        val oilRules = rules.filter { it.description.startsWith("Oil") }; assertTrue(oilRules.all { r -> (r.aliases + r.name).none { it.lowercase().contains("masło") } })
    }
}
