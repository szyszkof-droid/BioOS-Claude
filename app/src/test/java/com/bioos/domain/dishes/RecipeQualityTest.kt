package com.bioos.domain.dishes

import com.bioos.core.ai.TextOptions
import com.bioos.core.config.AiProvider
import com.bioos.core.config.UserProfileConfig
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.products.BrandMatch
import com.bioos.domain.products.CookState
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductSearch
import com.bioos.domain.products.Qualifiers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Poprawki jakości importu: odmiana („płatków owsianych”), marka a słowo zwykłe, „prażona, sucha”, model do przepisów. */
class RecipeQualityTest {
    private val flakes = Kit.product(1, "Płatki owsiane, suche", n = Nutrients100(380.0, 13.0, 7.0, 68.0), aliases = listOf("płatki owsiane"))
    private val sunflower = Kit.product(2, "Pestki słonecznika", n = Nutrients100(584.0, 21.0, 51.0, 20.0), aliases = listOf("słonecznik"))
    private val kashaDry = Kit.product(3, "Kasza gryczana prażona, sucha", n = Nutrients100(346.0, 12.0, 3.0, 71.0), aliases = listOf("kasza gryczana", "Buckwheat groats, roasted, dry"))
    private val kashaCooked = Kit.product(4, "Kasza gryczana ugotowana", n = Nutrients100(92.0, 3.4, 0.6, 20.0), aliases = listOf("kasza gryczana ugotowana", "Buckwheat groats, roasted, cooked"))

    @Test fun `dopelniacz liczby mnogiej - plateków owsianych to ten sam rdzen co platki owsiane`() {
        assertEquals(PolishText.canon("owsiane"), PolishText.canon("owsianych"))
        assertEquals(listOf("Płatki owsiane, suche"), ProductSearch.search("zblendowanych płatków owsianych", listOf(flakes, sunflower), 3).map { it.product.name }.take(1))
    }

    @Test fun `slowo zwykle nie jest marka - slonecznika nie pasuje do marki Sloneczny ogrod`() {
        val paprika = Kit.product(9, "Papryka konserwowa", "Słoneczny ogród", Nutrients100(30.0, 1.0, 0.0, 6.0))
        assertTrue(BrandMatch.matches("słonecznika", paprika))                                    // samo rozmyte dopasowanie dałoby błąd
        assertFalse(BrandMatch.matchesBeyond("słonecznika", paprika, listOf(sunflower)))
        val serek = Kit.product(5, "Serek wiejski naturalny", "Piątnica", Kit.cottage)
        val local = Kit.product(6, "Serek wiejski 2% tłuszczu", n = Kit.cottage)
        assertTrue(BrandMatch.matchesBeyond("serek wiejski piątnica", serek, listOf(local)))     // prawdziwa marka nadal działa
    }

    @Test fun `prazona sucha kasza nie jest daniem pieczonym - zapytanie bez stanu wybiera sucha`() {
        assertNull(Qualifiers.stateOf(kashaDry))
        assertEquals(CookState.COOKED, Qualifiers.stateOf(kashaCooked))
        assertEquals(listOf("Kasza gryczana prażona, sucha"), Qualifiers.typical("kasza gryczana", listOf(kashaCooked, kashaDry)) { it }.map { it.name })
        assertEquals(CookState.BAKED, Qualifiers.stateIn("kurczak pieczony"))
        assertEquals(CookState.BAKED, Qualifiers.stateIn("Chicken, roasted"))
    }

    @Test fun `model do przepisow - domyslnie taki sam jak czat, wybor nie psuje czatu`() {
        val base = UserProfileConfig(aiProvider = AiProvider.GROQ, groqModel = "model-czat", modelLists = mapOf(AiProvider.GROQ to listOf("model-czat", "model-przepisy")))
        assertEquals("model-czat", base.recipeModelFor(AiProvider.GROQ))
        val chosen = base.copy(recipeModels = mapOf(AiProvider.GROQ to "model-przepisy"))
        assertEquals("model-przepisy", chosen.recipeModelFor(AiProvider.GROQ))
        assertEquals("model-czat", chosen.activeModelName())
        assertEquals("", base.recipeModelChoice(AiProvider.GROQ))
    }

    @Test fun `opcje zapytania - niska temperatura i schemat sa poprawnym JSON-em`() {
        assertTrue(TextOptions().isEmpty)
        assertFalse(TextOptions(temperature = 0.1, jsonSchema = RecipePrompts.SCHEMA).isEmpty)
        val schema = org.json.JSONObject(RecipePrompts.SCHEMA)
        assertEquals("object", schema.getString("type"))
        assertTrue(schema.getJSONArray("required").toString().contains("skladniki"))
    }

    @Test fun `prompt zabrania skladnikow spoza tekstu`() {
        assertTrue(RecipePrompts.SYSTEM.contains("WYŁĄCZNIE składniki, które są wypisane w tekście"))
        assertTrue(RecipePrompts.SYSTEM_FOREIGN.contains("WYŁĄCZNIE składniki"))
    }
}
