package com.bioos.domain.dishes

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Sekcja jest opcjonalnym polem w proponowanym kontrakcie JSON. Żaden test nie wywołuje AI. */
class Etap13SectionsTest {
    private val raw = """{"nazwa":"Dip","skladniki":[{"nazwa":"oliwa","tekst":"10 g oliwy","sekcja":"Ciasto"},{"nazwa":"oliwa","tekst":"20 g oliwy","sekcja":"Sos"},{"nazwa":"czosnek","tekst":"5 g czosnku","sekcja":"Sos"}],"kroki":["Wymieszaj."]}"""
    private fun parse(s: String) = (RecipeParser.parse(s) as RecipeParse.Ok).recipe
    @Test fun sectionsSurviveImport() {
        val rows = parse(raw).ingredients
        assertEquals(listOf("Ciasto","Sos","Sos"), rows.map { it.role })
        assertEquals(listOf(10.0,20.0,5.0), rows.map { it.grams })
    }
    @Test fun sectionInResponseSchema() {
        val ingredient = JSONObject(RecipePrompts.SCHEMA).getJSONObject("properties")
            .getJSONObject("skladniki").getJSONObject("items")
        assertTrue(ingredient.getJSONObject("properties").has("sekcja"))
    }
    @Test fun oldJsonWithoutSection() {
        val legacy = JSONObject(raw)
        val rows = legacy.getJSONArray("skladniki")
        for (i in 0 until rows.length()) rows.getJSONObject(i).remove("sekcja")
        val old = legacy.toString()
        assertFalse(old.contains("sekcja"))
        assertEquals(listOf(null,null,null), parse(old).ingredients.map { it.role })
    }
    @Test fun editAndReopenKeepsBothRoles() {
        val lines = listOf(RecipeIngredient(null,"oliwa",10.0,role="Ciasto"),
            RecipeIngredient(null,"oliwa",20.0,role="Sos"))
        val edited = lines.mapIndexed { i,r -> if(i==1) r.copy(grams=25.0) else r }
        assertEquals(edited, RecipeIngredientsJson.decode(RecipeIngredientsJson.encode(edited)))
    }
    @Test fun localParserKeepsTwoOccurrences() {
        val text = "Dip\nSkładniki:\nCiasto:\n10 g oliwy\nSos:\n20 g oliwy\n5 g czosnku\nWykonanie:\nWymieszaj."
        val p = checkNotNull(LocalRecipe.parse(text))
        assertEquals(listOf("Ciasto","Sos","Sos"), p.ingredients.map { it.role })
        assertEquals(listOf(10.0,20.0,5.0), p.ingredients.map { it.grams })
    }
    private fun warns(en: String, pl: String) = TranslationGuard.check(listOf(en),listOf(pl)).isNotEmpty()
    @Test fun sameUnitSmallDrift() = assertTrue(warns("Add 100 g rice.", "Dodaj 107 g ryżu."))
    @Test fun saltDoubled() = assertTrue(warns("Add 1 g salt.", "Dodaj 2 g soli."))
    @Test fun unitDropped() = assertTrue(warns("Add 150 g rice.", "Dodaj 150 ryżu."))
    @Test fun timeLostUnit() = assertTrue(warns("Bake for 25 minutes.", "Piecz przez 25."))
    @Test fun correctWeight() = assertFalse(warns("Add 100 g rice.", "Dodaj 100 g ryżu."))
    @Test fun correctConversion() = assertFalse(warns("Add 2 lb beef.", "Dodaj 907 g wołowiny."))
    @Test fun wrongTemperatureSameUnit() = assertTrue(warns("Preheat to 190°C.", "Nagrzej do 195°C."))
}
