package com.bioos.domain.dishes

import com.bioos.data.dishes.ExecutorIngredientMatcher
import com.bioos.data.dishes.ImportOptions
import com.bioos.data.dishes.RecipeImportResult
import com.bioos.data.dishes.RecipeImportService
import com.bioos.data.kitchen.KitchenLlm
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Przepisy obcojęzyczne: język, przeliczniki (oz/lb/fl oz/cup/tbsp/tsp/stick/puszka/ułamki/zakresy/pinch), strażnik liczb po tłumaczeniu, jednostki w krokach. */
class ForeignRecipeTest {
    private val eng = """Classic Banana Bread
Ingredients:
- 1 1/2 cups all-purpose flour
- ½ cup (113 g) unsalted butter
- 1 stick butter, softened
- 8 oz cream cheese
- 2 lbs bananas
- 1 (14 oz) can sweetened condensed milk
- 8 fl oz milk
- 2-3 tbsp honey
- 1 tsp vanilla
- a pinch of salt
- cinnamon, to taste
- 2 large eggs
- optional: 1/2 cup walnuts
Instructions:
1. Preheat the oven to 350°F (175°C) and grease a 9-inch pan.
2. Mix flour and sugar for 5 minutes. Bake 55 to 60 minutes at 350°F."""

    // ---------- język ----------
    @Test fun `rozpoznanie jezyka - angielski, polski i krotki tekst`() {
        assertEquals(RecipeLang.EN, RecipeLanguage.detect(eng))
        assertEquals(RecipeLang.PL, RecipeLanguage.detect("Składniki: 2 jajka, mąka i mleko. Wymieszaj wszystko i smaż na patelni po 2 minuty."))
        assertEquals(RecipeLang.PL, RecipeLanguage.detect("jajko"))
    }

    // ---------- przeliczniki w jednym miejscu ----------
    @Test fun `stale przeliczniki`() {
        assertEquals(28.3495, UnitConv.OZ_G, 0.0); assertEquals(453.592, UnitConv.LB_G, 0.0); assertEquals(29.5735, UnitConv.FL_OZ_ML, 0.0)
        assertEquals(237.0, CupSystem.US.ml, 0.6); assertEquals(250.0, CupSystem.METRIC.ml, 0.0)
        assertEquals(175, UnitConv.fToCRounded(350.0)); assertEquals(0.0, UnitConv.fToC(32.0), 1e-9); assertEquals(100.0, UnitConv.fToC(212.0), 1e-9)
    }

    @Test fun `podpowiedz kubka z domeny - au uk nz metryczny, inne bez podpowiedzi`() {
        assertEquals(CupSystem.METRIC, CupSystem.suggestFor("https://www.taste.com.au/recipes/x"))
        assertEquals(CupSystem.METRIC, CupSystem.suggestFor("https://www.bbcgoodfood.co.uk/r"))
        assertNull(CupSystem.suggestFor("https://www.allrecipes.com/r")); assertNull(CupSystem.suggestFor(null))
    }

    // ---------- odczyt ilości z linii angielskich ----------
    @Test fun `ulamki i kubki`() {
        val a = QuantityParser.parse("1 1/2 cups all-purpose flour"); assertEquals(HouseUnit.CUP, a.house); assertEquals(1.5, a.houseCount!!, 0.0)
        val b = QuantityParser.parse("½ cup walnuts"); assertEquals(0.5, b.houseCount!!, 0.0)
        val c = QuantityParser.parse("1½ cups milk"); assertEquals(1.5, c.houseCount!!, 0.0)
        assertEquals(0.75, QuantityParser.parse("3/4 cup sugar").houseCount!!, 0.0)
    }

    @Test fun `uncje funty fl oz i metryczny odpowiednik w nawiasie`() {
        assertEquals(8 * UnitConv.OZ_G, QuantityParser.parse("8 oz cream cheese").grams!!, 1e-9)
        assertEquals(2 * UnitConv.LB_G, QuantityParser.parse("2 lbs bananas").grams!!, 1e-9)
        assertEquals(1.5 * UnitConv.LB_G, QuantityParser.parse("1 1/2 pounds chicken").grams!!, 1e-9)
        assertEquals(8 * UnitConv.FL_OZ_ML, QuantityParser.parse("8 fl oz milk").ml!!, 1e-9)
        assertEquals(113.0, QuantityParser.parse("4 oz (113 g) butter").grams!!, 0.0)           // metryczny w nawiasie wygrywa
        assertEquals(240.0, QuantityParser.parse("1 cup (240 ml) milk").ml!!, 0.0)
    }

    @Test fun `stick masla i puszka z waga`() {
        assertEquals(4 * UnitConv.OZ_G, QuantityParser.parse("1 stick butter, softened").grams!!, 1e-9)
        assertEquals(2 * 4 * UnitConv.OZ_G, QuantityParser.parse("2 sticks butter").grams!!, 1e-9)
        assertEquals(14 * UnitConv.OZ_G, QuantityParser.parse("1 (14 oz) can sweetened condensed milk").grams!!, 1e-9)
        assertEquals(2 * 14 * UnitConv.OZ_G, QuantityParser.parse("2 (14 oz) cans diced tomatoes").grams!!, 1e-9)
        assertEquals(14 * UnitConv.OZ_G, QuantityParser.parse("14 oz can chickpeas").grams!!, 1e-9)
        assertEquals(400.0, QuantityParser.parse("1 (400 g) can tomatoes").grams!!, 0.0)
    }

    @Test fun `zakresy lyzki pinch dash to taste optional`() {
        val r = QuantityParser.parse("2-3 tbsp honey"); assertEquals(HouseUnit.TBSP, r.house); assertEquals(2.5, r.houseCount!!, 0.0); assertTrue(r.range)
        assertEquals(2.5, QuantityParser.parse("2 to 3 tablespoons honey").houseCount!!, 0.0)
        assertEquals(HouseUnit.TSP, QuantityParser.parse("1 tsp vanilla").house)
        assertTrue(QuantityParser.parse("a pinch of salt").smallAmount); assertTrue(QuantityParser.parse("1 dash hot sauce").smallAmount)
        assertTrue(QuantityParser.parse("cinnamon, to taste").toTaste)
        assertTrue(QuantityParser.parse("optional: 1/2 cup walnuts").optional)
        assertEquals(2.0, QuantityParser.parse("2 large eggs").pieces!!, 0.0)
        assertEquals(1.5, QuantityParser.parse("1 1/2 onions").pieces!!, 0.0)
    }

    @Test fun `kubek na gramy wg wagi porcji USDA i wybor systemu, brak danych to wykrzyknik`() {
        fun prod(cup: Double?, d: Double?) = ProductData(1, "Mąka", null, null, emptyList(), Nutrients100(1.0, 1.0, 1.0, 1.0), "USDA", true, cupG = cup, densityGPerMl = d)
        val q = QuantityParser.parse("1 1/2 cups flour")
        val us = QuantityResolver.grams(q, prod(125.0, 125.0 / 236.588), CupSystem.US)!!
        assertEquals(125.0 * 1.5, us.grams, 1e-9); assertFalse(us.warn)
        val metric = QuantityResolver.grams(q, prod(125.0, 125.0 / 236.588), CupSystem.METRIC)!!
        assertEquals(125.0 * 1.5 * 250.0 / 236.588, metric.grams, 1e-9)
        val none = QuantityResolver.grams(q, prod(null, null), CupSystem.US)!!
        assertEquals(1.5 * CupSystem.US.ml, none.grams, 1e-9); assertTrue(none.warn); assertTrue(none.note.contains("!"))
    }

    // ---------- jednostki w krokach ----------
    @Test fun `kroki - F na C, cale na cm, oz lb cup, z nawiasem C zostaje podana wartosc`() {
        assertEquals("Rozgrzej piekarnik do 175°C.", StepUnits.convert("Rozgrzej piekarnik do 350°F."))
        assertEquals("Rozgrzej do 175°C.", StepUnits.convert("Rozgrzej do 350°F (175°C)."))
        assertEquals("Rozgrzej do 180°C.", StepUnits.convert("Rozgrzej do 350°F (180°C)."))           // podana wartość °C ma pierwszeństwo
        assertTrue(StepUnits.convert("Natłuść formę 9-inch.").contains("23 cm"))
        assertTrue(StepUnits.convert("Dodaj 8 oz sera.").contains("225 g"))
        assertTrue(StepUnits.convert("Dodaj 2 lbs banana.").contains("905 g"))
        assertTrue(StepUnits.convert("Odlej 1/2 cup wody.", CupSystem.US).contains("120 ml"))
        assertTrue(StepUnits.convert("Odlej 1/2 cup wody.", CupSystem.METRIC).contains("125 ml"))
        assertEquals("Piecz 55 minut.", StepUnits.convert("Piecz 55 minut."))                     // minuty zostają
    }

    // ---------- strażnik liczb po tłumaczeniu ----------
    @Test fun `straznik liczb - zgodne tlumaczenie, zmieniona liczba, brakujace kroki`() {
        val orig = listOf("Preheat oven to 350°F and bake 55 to 60 minutes.", "Add 1/2 cup water.")
        assertTrue(TranslationGuard.check(orig, listOf("Rozgrzej piekarnik do 350°F i piecz 55 do 60 minut.", "Dodaj 1/2 cup wody.")).isEmpty())
        val bad = TranslationGuard.check(orig, listOf("Rozgrzej piekarnik do 360°F i piecz 55 do 60 minut.", "Dodaj 1/2 cup wody."))
        assertEquals(1, bad.size); assertTrue(bad[0], bad[0].startsWith("Krok 1")); assertTrue(bad[0], bad[0].contains("350"))
        assertTrue(TranslationGuard.check(orig, listOf("Rozgrzej piekarnik do 350°F i piecz 55 do 60 minut.")).single().contains("Liczba kroków"))
        assertTrue(TranslationGuard.check(listOf("Mix 2 eggs, 2 cups flour."), listOf("Wymieszaj 2 jajka, mąkę.")).single().contains("2"))   // liczba występuje 2×, jest 1×
    }

    // ---------- cały import z atrapą modelu ----------
    private fun mk(id: Long, name: String, n: Nutrients100, aliases: List<String> = emptyList(), piece: Double? = null) =
        Kit.product(id, name, n = n, aliases = aliases, piece = piece).copy(source = "USDA")

    private fun reply(steps: List<String>, origSteps: List<String>): String {
        val lines = eng.lines().filter { it.startsWith("- ") }.map { it.removePrefix("- ") }
        val names = mapOf("flour" to ("Mąka pszenna" to "flour"), "butter" to ("Masło" to "butter"), "eggs" to ("Jajka" to "eggs"))
        val ing = lines.joinToString(",") { l ->
            val pl = when { l.contains("flour") -> "mąka pszenna"; l.contains("butter") -> "masło"; l.contains("eggs") -> "jajka"; l.contains("walnuts") -> "orzechy włoskie"; else -> "składnik" }
            val en = when { l.contains("flour") -> "flour"; l.contains("butter") -> "butter"; l.contains("eggs") -> "eggs"; l.contains("walnuts") -> "walnuts"; else -> "x" }
            "{\"nazwa\":\"$pl\",\"nazwa_oryg\":\"$en\",\"tekst\":\"${l.replace("\"", "'")}\"}"
        }
        fun arr(l: List<String>) = l.joinToString(",") { "\"$it\"" }
        return "{\"nazwa\":\"Klasyczny chleb bananowy\",\"porcje\":8,\"skladniki\":[$ing],\"kroki\":[${arr(steps)}],\"kroki_oryg\":[${arr(origSteps)}],\"tagi\":[]}"
    }

    private val origSteps = listOf("Preheat the oven to 350°F (175°C) and grease a 9-inch pan.", "Mix flour and sugar for 5 minutes. Bake 55 to 60 minutes at 350°F.")

    private fun service(model: String, seen: MutableList<String> = mutableListOf()): RecipeImportService {
        val all = listOf(
            mk(1, "Mąka pszenna", Nutrients100(364.0, 10.0, 1.0, 76.0), listOf("Wheat flour, white, all-purpose, enriched, bleached", "mąka")).copy(cupG = 125.0, densityGPerMl = 125.0 / 236.588),
            mk(2, "Masło", Nutrients100(717.0, 1.0, 81.0, 0.1), listOf("Butter, salted", "masło")),
            mk(3, "Jajka", Kit.egg, listOf("Egg, whole, raw, fresh", "jajka"), 50.0)
        )
        return RecipeImportService(KitchenLlm { s, _ -> seen += s; Result.success(model) }, ExecutorIngredientMatcher({ val e = Kit.Env(Kit.FakeCatalog(all.toMutableList())); e.executor to e.drafts }, { all }))
    }

    @Test fun `import angielskiego przepisu - tlumaczenie, przeliczone ilosci i kroki, oryginal do podgladu`() = runBlocking {
        val seen = mutableListOf<String>()
        val steps = listOf("Rozgrzej piekarnik do 350°F (175°C) i natłuść formę 9-inch.", "Wymieszaj mąkę i cukier przez 5 minut. Piecz 55 do 60 minut w 350°F.")
        val d = (service(reply(steps, origSteps), seen).structure(eng, ImportOptions(CupSystem.US)) as RecipeImportResult.Draft).draft
        assertTrue(seen.single().contains("INNYM JĘZYKU")); assertEquals(RecipeLang.EN, d.recipe.language)
        assertTrue(d.recipe.originalText!!.contains("Preheat the oven"))
        assertTrue(d.recipe.warnings.toString(), d.recipe.warnings.isEmpty())
        assertEquals("Rozgrzej piekarnik do 175°C i natłuść formę 23 cm.", d.recipe.steps[0])
        assertEquals("Wymieszaj mąkę i cukier przez 5 minut. Piecz 55 do 60 minut w 175°C.", d.recipe.steps[1])
        val by = d.lines.associateBy { it.parsedName }
        assertEquals(1.5 * 125.0, by.getValue("mąka pszenna").grams!!, 1e-9)                    // 1 1/2 cup × waga porcji USDA
        val butter = d.lines.filter { it.parsedName == "masło" }.map { it.grams!! }
        assertEquals(listOf(113.0, 4 * UnitConv.OZ_G), butter)                                  // ½ cup (113 g) → gramy z nawiasu; 1 stick = 4 oz
        assertEquals("Mąka pszenna", by.getValue("mąka pszenna").product!!.name)
        assertTrue(by.getValue("orzechy włoskie").optional)
    }

    @Test fun `import - model zmienil liczbe w kroku, niezgodnosc oznaczona do poprawy`() = runBlocking {
        val steps = listOf("Rozgrzej piekarnik do 360°F i natłuść formę 9-inch.", "Wymieszaj mąkę i cukier przez 5 minut. Piecz 55 do 60 minut w 350°F.")
        val d = (service(reply(steps, origSteps)).structure(eng) as RecipeImportResult.Draft).draft
        assertEquals(1, d.recipe.warnings.size); assertTrue(d.recipe.warnings[0].contains("Krok 1")); assertTrue(d.recipe.warnings[0].contains("350"))
    }

    @Test fun `metryczny kubek zmienia gramy, polski tekst nie jest tlumaczony`() = runBlocking {
        val steps = listOf("Rozgrzej do 350°F (175°C) i 9-inch.", "Mix 5 minut, 55 do 60 minut, 350°F.")
        val d = (service(reply(steps, origSteps)).structure(eng, ImportOptions(CupSystem.METRIC)) as RecipeImportResult.Draft).draft
        assertEquals(1.5 * 125.0 * 250.0 / 236.588, d.lines.first { it.parsedName == "mąka pszenna" }.grams!!, 1e-9)
        val seen = mutableListOf<String>()
        val pl = "{\"nazwa\":\"Jajka\",\"porcje\":2,\"skladniki\":[{\"nazwa\":\"jajka\",\"tekst\":\"2 jajka\"}],\"kroki\":[\"Usmaż.\"],\"tagi\":[]}"
        val r = service(pl, seen).structure("Składniki: 2 jajka. Usmaż jajka na patelni przez 3 minuty i podawaj z chlebem oraz solą.") as RecipeImportResult.Draft
        assertFalse(seen.single().contains("INNYM JĘZYKU")); assertEquals(RecipeLang.PL, r.draft.recipe.language); assertNull(r.draft.recipe.originalText)
        assertNotNull(r.draft.lines.single().product)
    }
}
