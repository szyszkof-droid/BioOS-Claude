package com.bioos.domain.dishes

import com.bioos.data.dishes.ExecutorIngredientMatcher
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
        assertEquals(242.0, UnitConv.CUP_ML, 0.0); assertEquals(236.588, UnitConv.CUP_USDA_ML, 0.0)
        assertEquals(175, UnitConv.fToCRounded(350.0)); assertEquals(0.0, UnitConv.fToC(32.0), 1e-9); assertEquals(100.0, UnitConv.fToC(212.0), 1e-9)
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

    @Test fun `kubek to stale 242 ml - wagi USDA skalowane proporcjonalnie, szklanka zostaje 250 ml, brak danych to brak gramow`() {
        fun prod(cup: Double?, d: Double?) = ProductData(1, "Mąka", null, null, emptyList(), Nutrients100(1.0, 1.0, 1.0, 1.0), "USDA", true, cupG = cup, densityGPerMl = d)
        val q = QuantityParser.parse("1 1/2 cups flour")
        val withData = QuantityResolver.grams(q, prod(125.0, 125.0 / 236.588))!!
        assertEquals(125.0 * 1.5 * 242.0 / 236.588, withData.grams, 1e-9); assertFalse(withData.warn)
        val glass = QuantityResolver.grams(QuantityParser.parse("1 szklanka mąki"), prod(125.0, 125.0 / 236.588))!!
        assertEquals(125.0 * 250.0 / 236.588, glass.grams, 1e-9)                                  // polska szklanka = 250 ml
        assertNull(QuantityResolver.grams(q, prod(null, null)))                                    // brak danych: nie zgadujemy (dawniej 1 g/ml z „!”)
    }

    // ---------- jednostki w krokach ----------
    @Test fun `kroki - F na C, cale na cm, oz lb cup, z nawiasem C zostaje podana wartosc`() {
        assertEquals("Rozgrzej piekarnik do 175°C.", StepUnits.convert("Rozgrzej piekarnik do 350°F."))
        assertEquals("Rozgrzej do 175°C.", StepUnits.convert("Rozgrzej do 350°F (175°C)."))
        assertEquals("Rozgrzej do 180°C.", StepUnits.convert("Rozgrzej do 350°F (180°C)."))           // podana wartość °C ma pierwszeństwo
        assertTrue(StepUnits.convert("Natłuść formę 9-inch.").contains("23 cm"))
        assertTrue(StepUnits.convert("Dodaj 8 oz sera.").contains("225 g"))
        assertTrue(StepUnits.convert("Dodaj 2 lbs banana.").contains("905 g"))
        assertTrue(StepUnits.convert("Odlej 1/2 cup wody.").contains("120 ml"))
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

    @Test fun `straznik liczb - poprawne przeliczenia na jednostki metryczne sa zgodne, przeklamane liczby nie`() {
        val orig = listOf("Preheat oven to 350°F.", "Roll the dough to 1/2 inch thick.", "Add 1 cup milk and 8 oz cheese.", "Add 1 lb ground beef and 4 fl oz stock.")
        // model sam przeliczył: 350°F ≈ 177°C → 180°C, ½ cala ≈ 1,3 cm, 1 cup ≈ 240 ml, 8 oz ≈ 227 g, 1 lb ≈ 454 g, 4 fl oz ≈ 118 ml
        val metric = listOf("Rozgrzej piekarnik do 180°C.", "Rozwałkuj ciasto na grubość 1,5 cm.", "Dodaj 240 ml mleka i 225 g sera.", "Dodaj 450 g mielonej wołowiny i 120 ml bulionu.")
        val ok = TranslationGuard.check(orig, metric)
        assertTrue(ok.joinToString(), ok.isEmpty())
        // 350°F → 360°F (zmieniona liczba, bez przeliczenia) i 8 oz → 300 g (nie pasuje do 227 g) nadal są niezgodne
        val bad = TranslationGuard.check(orig, listOf("Rozgrzej piekarnik do 360°F.", "Rozwałkuj ciasto na grubość 1,5 cm.", "Dodaj 240 ml mleka i 300 g sera.", "Dodaj 450 g mielonej wołowiny i 120 ml bulionu."))
        assertEquals(bad.joinToString(), 2, bad.size)
        assertTrue(bad[0], bad[0].startsWith("Krok 1") && bad[0].contains("350"))
        assertTrue(bad[1], bad[1].startsWith("Krok 3") && bad[1].contains("8"))
        // przeliczona liczba bez jednostki metrycznej nie wystarcza
        assertEquals(1, TranslationGuard.check(listOf("Bake at 350°F."), listOf("Piecz w 180.")).size)
        // 2 kubki (ok. 0,5 l) to nie 1 litr: zła wielkość mimo jednostki metrycznej
        assertEquals(1, TranslationGuard.check(listOf("Add 2 cups water."), listOf("Dodaj 1 l wody.")).size)
        assertTrue(TranslationGuard.check(listOf("Add 2 cups water."), listOf("Dodaj 0,5 l wody.")).isEmpty())

        // bez oryginału kroków (kontrola względem tekstu źródłowego)
        val source = "Preheat oven to 400 F. Melt 2 tbsp butter, add 2 cups flour and 1/2 lb sugar."
        assertTrue(TranslationGuard.checkAgainstSource(listOf("Rozgrzej piekarnik do 200°C.", "Dodaj 480 ml mąki i 225 g cukru."), source).isEmpty())
        val wrong = TranslationGuard.checkAgainstSource(listOf("Rozgrzej piekarnik do 220°C."), source)   // 400°F ≈ 204°C, 220 poza tolerancją
        assertEquals(1, wrong.size); assertTrue(wrong[0], wrong[0].contains("220"))
    }

    @Test fun `B12 - straznik porownuje wartosci z jednostka i wielkoscia - 350F to nie 350C, 25 min to nie 25 godzin`() {
        val f2c = TranslationGuard.check(listOf("Bake 25 min at 350°F."), listOf("Piecz 25 min w 350°C."))
        assertEquals(f2c.joinToString(), 1, f2c.size)
        assertTrue(f2c[0], "350°F" in f2c[0] && "350°C" in f2c[0])
        assertTrue(TranslationGuard.check(listOf("Bake 25 min at 350°F."), listOf("Piecz 25 min w 175°C.")).isEmpty())
        assertTrue(TranslationGuard.check(listOf("Bake 25 min at 350°F."), listOf("Piecz 25 min w 177°C.")).isEmpty())
        val hours = TranslationGuard.check(listOf("Simmer for 25 min."), listOf("Gotuj na wolnym ogniu 25 godzin."))
        assertEquals(1, hours.size)
        assertTrue(hours[0], "25 min" in hours[0] && "25 godzin" in hours[0])
        assertTrue(TranslationGuard.check(listOf("Bake for 1 hour."), listOf("Piecz 60 minut.")).isEmpty())       // przeliczenie czasu jest zgodne
        assertTrue(TranslationGuard.check(listOf("Bake for an hour."), listOf("Piecz 1 godzinę.")).isEmpty())     // liczebnik angielski przy jednostce
        // bez oryginału kroków: 350°F w źródle nie uzasadnia 350°C ani 25 godzin
        val source = "Bake 25 min at 350°F."
        assertEquals(1, TranslationGuard.checkAgainstSource(listOf("Piecz 25 min w 350°C."), source).size)
        assertTrue(TranslationGuard.checkAgainstSource(listOf("Piecz 25 min w 175°C."), source).isEmpty())
        assertEquals(1, TranslationGuard.checkAgainstSource(listOf("Piecz 25 godzin."), source).size)
    }

    @Test fun `B13 - straznik w obie strony - wartosc dopisana w tlumaczeniu, krotnosc, bez numeracji kroku`() {
        val added = TranslationGuard.check(listOf("Bake 25 min at 175°C."), listOf("Piecz 25 min w 175°C i jeszcze 7 min."))
        assertEquals(added.joinToString(), 1, added.size)
        assertTrue(added[0], "7 min" in added[0] && "nie ma w oryginale" in added[0])
        assertEquals(1, TranslationGuard.check(listOf("Bake 25 min."), listOf("Piecz 25 min, potem jeszcze 25 min.")).size)   // 1× w oryginale, 2× w tłumaczeniu
        assertTrue(TranslationGuard.check(listOf("3. Bake 25 min at 175°C."), listOf("Krok 3: Piecz 25 min w 175°C.")).isEmpty())
        assertTrue(TranslationGuard.check(listOf("Bake 25 min at 350°F."), listOf("Piecz 25 min w 350°F (175°C).")).isEmpty())  // przeliczenie podane obok
        assertTrue(TranslationGuard.check(listOf("Mix 2 eggs."), listOf("Wymieszaj 2 jajka, odstaw.")).isEmpty())
    }

    @Test fun `B14 - tbsp i tsp to objetosc 15 i 5 ml - zgodne przeliczenie, zla wielkosc i masa daja ostrzezenie`() {
        assertTrue(TranslationGuard.check(listOf("Add 2 tbsp olive oil."), listOf("Dodaj 30 ml oliwy.")).isEmpty())
        assertTrue(TranslationGuard.check(listOf("Add 2 tbsp olive oil."), listOf("Dodaj 2 łyżki oliwy.")).isEmpty())
        assertTrue(TranslationGuard.check(listOf("Add 1/2 tsp salt."), listOf("Dodaj 2,5 ml soli.")).isEmpty())
        assertEquals(1, TranslationGuard.check(listOf("Add 2 tbsp olive oil."), listOf("Dodaj 300 ml oliwy.")).size)
        assertEquals(1, TranslationGuard.check(listOf("Add 2 tbsp butter."), listOf("Dodaj 30 g masła.")).size)   // objętość ≠ masa bez gęstości
        assertEquals("Dodaj 30 ml oliwy.", StepUnits.convert("Dodaj 2 tbsp oliwy."))
        assertEquals("Dodaj 2,5 ml soli.", StepUnits.convert("Dodaj 1/2 tsp soli."))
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
        val d = (service(reply(steps, origSteps), seen).structure(eng) as RecipeImportResult.Draft).draft
        assertTrue(seen.single().contains("INNYM JĘZYKU")); assertEquals(RecipeLang.EN, d.recipe.language)
        assertTrue(d.recipe.originalText!!.contains("Preheat the oven"))
        assertTrue(d.recipe.warnings.toString(), d.recipe.warnings.isEmpty())
        assertEquals("Rozgrzej piekarnik do 175°C i natłuść formę 23 cm.", d.recipe.steps[0])
        assertEquals("Wymieszaj mąkę i cukier przez 5 minut. Piecz 55 do 60 minut w 175°C.", d.recipe.steps[1])
        val by = d.lines.associateBy { it.parsedName }
        assertEquals(1.5 * 125.0 * 242.0 / 236.588, by.getValue("mąka pszenna").grams!!, 1e-9)   // 1 1/2 cup × waga porcji USDA (cup 236,588 ml) przeskalowana do stałego 242 ml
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

    @Test fun `polski tekst nie jest tlumaczony`() = runBlocking {
        val seen = mutableListOf<String>()
        val pl = "{\"nazwa\":\"Jajka\",\"porcje\":2,\"skladniki\":[{\"nazwa\":\"jajka\",\"tekst\":\"2 jajka\"}],\"kroki\":[\"Usmaż.\"],\"tagi\":[]}"
        val r = service(pl, seen).structure("Składniki: 2 jajka. Usmaż jajka na patelni przez 3 minuty i podawaj z chlebem oraz solą.") as RecipeImportResult.Draft
        assertFalse(seen.single().contains("INNYM JĘZYKU")); assertEquals(RecipeLang.PL, r.draft.recipe.language); assertNull(r.draft.recipe.originalText)
        assertNotNull(r.draft.lines.single().product)
    }
}
