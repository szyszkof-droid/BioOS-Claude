package com.bioos.audit

import com.bioos.data.dishes.*
import com.bioos.domain.dishes.*
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RecipeSectionRecoveryTest {
    private val source = "Placuszki\nSkładniki:\nCiasto:\n130 g mąki\n25 g cukru\nKrem:\n10 g cukru\n150 g sera\nWykonanie:\nWymieszaj składniki."
    private val sugar = "cukier" to "25 g cukru"
    private val topping = "cukier" to "10 g cukru"

    private fun read(rows: List<Pair<String, String>>, text: String? = null,
                     roles: List<String?> = emptyList()): ParsedRecipe {
        val array = JSONArray()
        rows.forEachIndexed { index, (name, fragment) ->
            array.put(JSONObject().put("nazwa", name).put("tekst", fragment)
                .put("sekcja", roles.getOrNull(index)))
        }
        val payload = JSONObject().put("nazwa", "Placuszki").put("skladniki", array)
            .put("kroki", JSONArray().put("Wymieszaj składniki."))
        return (RecipeParser.parse(payload.toString(), source = text) as RecipeParse.Ok).recipe
    }

    @Test fun legacyWithMatchingOriginal() {
        val items = read(listOf("mąka" to "130 g mąki", sugar, topping, "ser" to "150 g sera"), source).ingredients
        assertEquals(listOf("Ciasto", "Ciasto", "Krem", "Krem"), items.map { it.role })
        assertEquals(listOf(130.0, 25.0, 10.0, 150.0), items.map { it.grams })
    }

    @Test fun reorderedIngredientsUseSourceFragments() {
        val items = read(listOf(topping, sugar), source).ingredients
        assertEquals(listOf("Krem", "Ciasto"), items.map { it.role })
        assertEquals(listOf(10.0, 25.0), items.map { it.grams })
    }

    @Test fun absentSourceAndNoClaim() {
        assertTrue(read(listOf(sugar, topping)).ingredients.all { it.role == null })
    }

    @Test fun extraFlourRetainsOwnPurpose() {
        val recipe = read(listOf("mąka" to "200 g mąki + 20 g do podsypania"), roles = listOf("Spód"))
        assertEquals(listOf(200.0, 20.0), recipe.ingredients.map { it.grams })
        assertEquals("Spód", recipe.ingredients.first().role)
        val extra = recipe.ingredients.last()
        assertTrue(extra.optional)
        assertTrue(extra.role.orEmpty().contains("do podsypania"))
    }

    @Test fun unresolvedIdenticalFragmentIsNotSilentlyAssigned() {
        val same = source.replace("10 g cukru", "25 g cukru")
        val parsed = read(listOf(sugar), same)
        assertNull(parsed.ingredients.single().role)
        assertTrue(parsed.warnings.isNotEmpty())
    }

    @Test fun conflictingGroupNeedsWarningOrSource() {
        val parsed = read(listOf(sugar), source, listOf("Krem"))
        assertTrue(parsed.warnings.isNotEmpty() || parsed.ingredients.single().role == "Ciasto")
    }

    @Test fun localPasteKeepsSeparateRoles() {
        val parsed = requireNotNull(LocalRecipe.parse(source))
        assertEquals(listOf("Ciasto", "Ciasto", "Krem", "Krem"), parsed.ingredients.map { it.role })
    }

    private fun fromPage(lines: List<String>): ParsedRecipe = runBlocking {
        val body = JSONObject().put("@type", "Recipe").put("name", "Słodkie naleśniki")
            .put("recipeIngredient", JSONArray(lines))
            .put("recipeInstructions", JSONArray().put("Wymieszaj składniki i usmaż naleśniki."))
        val local = PageFetcher { url ->
            FetchResult.Ok("""<script type="application/ld+json">$body</script>""", url)
        }
        val importer = RecipeImportService(null) { row ->
            MatchedLine(row.name, row.grams, null, LineStatus.UNKNOWN)
        }
        val result = RecipeLinkService(local, importer).fetchAndParse("https://przepis.invalid/placuszki")
        assertTrue(result.toString(), result is LinkImportResult.Draft)
        (result as LinkImportResult.Draft).draft.recipe
    }

    @Test fun structuredHeadingsAreNotProducts() {
        val r = fromPage(listOf("Ciasto:", "125 g mąki", "Nadzienie:", "100 g twarogu", "10 g cukru"))
        assertEquals(listOf("Ciasto", "Nadzienie", "Nadzienie"), r.ingredients.map { it.role })
        assertEquals(listOf(125.0, 100.0, 10.0), r.ingredients.map { it.grams })
    }

    @Test fun structuredHeadingsKeepRepeats() {
        val r = fromPage(listOf("Spód:", "130 g masła", "Krem:", "75 g masła"))
        assertEquals(listOf("Spód", "Krem"), r.ingredients.map { it.role })
        assertEquals(listOf(130.0, 75.0), r.ingredients.map { it.grams })
    }

    @Test fun noStructuredHeadings() {
        val r = fromPage(listOf("120 g mąki", "40 g masła", "2 jajka"))
        assertEquals(3, r.ingredients.size)
        assertTrue(r.ingredients.all { it.role == null })
        assertTrue(r.source.orEmpty().endsWith("/placuszki"))
    }
}
