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

    @Test fun `czat - dodaje pierwsza alternatywe i proponuje zamiane na druga, bez laczenia w jeden produkt`() = runBlocking {
        val e = Kit.Env(Kit.FakeCatalog(all.toMutableList()))
        val r = e.executor.execute(ToolCall.AddIngredient("olej lub roztopione masło", Quantity(grams = 30.0))) as ToolResult.Ok
        assertEquals(1, e.drafts.draft.ingredients.size); assertEquals(oil.id, e.drafts.draft.ingredients.single().productId)
        assertEquals(listOf(butter.id), r.alternatives.map { it.id }); assertEquals(oil.id, r.alternativeFor)
        assertTrue(r.message.contains("Alternatywa"))
        // zamiana jednym stuknięciem: gramatura zostaje
        val swapped = e.executor.execute(ToolCall.SwapVariant(1, butter.id, oil.name)) as ToolResult.Ok
        assertEquals(butter.id, e.drafts.draft.ingredients.single().productId); assertEquals(30.0, e.drafts.draft.ingredients.single().grams, 0.0)
        assertFalse(swapped.message.isBlank())
    }

    @Test fun `czat - alternatywy bez ilosci i nieznana alternatywa nie psuja dodania pierwszej`() = runBlocking {
        val e = Kit.Env(Kit.FakeCatalog(all.toMutableList()))
        val r = e.executor.execute(ToolCall.AddIngredient("olej lub smalec gęsi", Quantity(grams = 20.0)))
        assertTrue(r is ToolResult.Ok); assertTrue((r as ToolResult.Ok).alternatives.isEmpty())
        assertEquals(oil.id, e.drafts.draft.ingredients.single().productId)
    }

    @Test fun `nie ma sztywnego mapowania maslo i olej w jeden produkt - slowniki i aliasy`() {
        val rules = com.bioos.domain.products.UsdaNameMap.rules
        for (r in rules) assertFalse(r.name + " " + r.aliases, (r.aliases + r.name).any { a -> val l = a.lowercase(); (" lub " in l || " albo " in l || "/" in l) && l.contains("masło") && l.contains("olej") })
        val butterRules = rules.filter { it.description.startsWith("Butter") }; assertTrue(butterRules.isNotEmpty())
        assertTrue(butterRules.all { r -> (r.aliases + r.name).none { it.lowercase().contains("olej") } })
        val oilRules = rules.filter { it.description.startsWith("Oil") }; assertTrue(oilRules.all { r -> (r.aliases + r.name).none { it.lowercase().contains("masło") } })
    }
}
