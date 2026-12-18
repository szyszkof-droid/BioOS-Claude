package com.bioos.domain

import com.bioos.domain.dishes.HouseUnit
import com.bioos.domain.dishes.IngredientLine
import com.bioos.domain.dishes.IngredientNameRules
import com.bioos.domain.dishes.RecipeParse
import com.bioos.domain.dishes.RecipeParser
import com.bioos.domain.dishes.SourceCoverage
import com.bioos.domain.kitchen.AmountInput
import com.bioos.domain.kitchen.AmountResult
import com.bioos.domain.kitchen.DraftEvaluator
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.LiquidDensity
import com.bioos.domain.kitchen.MeasureOutcome
import com.bioos.domain.kitchen.MeasureResolver
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.SpeechEdit
import com.bioos.domain.kitchen.SpeechEditRunner
import com.bioos.domain.kitchen.SpeechEdits
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.OffParser
import com.bioos.domain.products.OffResult
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.voice.SpeechGate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase15KitchenReplaceSpicesMlTest {

    // ---------- 1. Kuchnia: zamień X na Y ----------

    @Test fun `speech gate i speech edits rozpoznaja warianty zamiany skladnika`() {
        assertEquals(SpeechGate.Verdict.COMMAND, SpeechGate.classify("zamień grzyby suszone na majonez winiary") { false })
        assertEquals(SpeechGate.Verdict.COMMAND, SpeechGate.classify("podmień grzyby suszone na majonez") { false })
        assertEquals(SpeechGate.Verdict.COMMAND, SpeechGate.classify("zamiast grzybów suszonych daj majonez winiary") { false })

        assertEquals(
            SpeechEdit.Replace("grzyby suszone", "majonez winiary", hasQuantity = false),
            SpeechEdits.parse("Zamień grzyby suszone na majonez winiary.")
        )
        assertEquals(
            SpeechEdit.Replace("grzyby suszone", "30 g majonezu winiary", hasQuantity = true),
            SpeechEdits.parse("Zamień grzyby suszone na 30 g majonezu winiary")
        )
        assertEquals(
            SpeechEdit.Replace("grzybów suszonych", "majonez winiary", hasQuantity = false),
            SpeechEdits.parse("Zamiast grzybów suszonych daj majonez winiary.")
        )
        assertEquals(
            SpeechEdit.Replace("masło", "łyżkę oliwy", hasQuantity = true),
            SpeechEdits.parse("Podmień masło na łyżkę oliwy")
        )
        // Zmiana samej ilości lub nazwy szkicu nie może być mylona z zamianą produktu
        assertNull(SpeechEdits.parse("Zmień jajka na 200 g"))
        assertNull(SpeechEdits.parse("Zmień ilość jajek na 150 g"))
        assertNull(SpeechEdits.parse("Zmień nazwę na zupa"))
        assertNull(SpeechEdits.parse("Zmień wagę na 200 g"))
        assertNull(SpeechEdits.parse("Zmień gramaturę na 150 g"))
    }

    @Test fun `zamien grzyby suszone na majonez winiary - znajduje w bazie PL i zachowuje gramature`() = runBlocking {
        val e = Kit.Env()
        val mushrooms = ProductData(
            id = 30L,
            name = "Mushrooms, dried",
            brand = null,
            barcode = null,
            aliases = listOf("grzyby suszone"),
            nutrients = Nutrients100(296.0, 9.6, 1.0, 75.0),
            source = ProductSource.USDA,
            confirmed = true,
            polishLabel = "Grzyby suszone"
        )
        val winiary = ProductData(
            id = 0L,
            name = "Majonez Dekoracyjny",
            brand = "Winiary",
            barcode = "5900085010105",
            aliases = emptyList(),
            nutrients = Kit.mayo,
            source = ProductSource.OFF,
            confirmed = false
        )
        e.catalog.products += mushrooms
        e.catalog.communityCountValue = 1
        e.catalog.communityResults["majonez winiary"] = listOf(winiary)

        e.executor.execute(ToolCall.AddIngredient("grzyby suszone", Quantity(grams = 40.0), productId = 30L))
        val lines = DraftEvaluator.evaluate(e.drafts.load(), e.catalog.all().associateBy { it.id }, emptyList()).lines
        val edit = SpeechEdits.parse("Zamień grzyby suszone na majonez winiary")!!
        val outcome = SpeechEditRunner.run(edit, e.executor, lines)

        assertTrue(outcome.toString(), outcome is SpeechEditRunner.Outcome.Done)
        val res = (outcome as SpeechEditRunner.Outcome.Done).result
        assertTrue(res.toString(), res is ToolResult.Simulated && res.applied)
        val line = e.drafts.draft.ingredients.single()
        assertEquals("Majonez Dekoracyjny", line.name)
        assertEquals(40.0, line.grams, 0.001)
    }

    @Test fun `zamien z nowa iloscia oraz zamiana nieznanego skladnika`() = runBlocking {
        val e = Kit.Env()
        e.catalog.products += Kit.product(31L, "Grzyby suszone", n = Nutrients100(296.0, 9.6, 1.0, 75.0))
        e.executor.execute(ToolCall.AddIngredient("grzyby suszone", Quantity(grams = 50.0), productId = 31L))
        val lines = DraftEvaluator.evaluate(e.drafts.load(), e.catalog.all().associateBy { it.id }, emptyList()).lines

        val edit = SpeechEdits.parse("Zamień grzyby suszone na 30 g majonezu")!!
        val outcome = SpeechEditRunner.run(edit, e.executor, lines) as SpeechEditRunner.Outcome.Done
        assertTrue(outcome.result.toString(), outcome.result is ToolResult.Simulated && (outcome.result as ToolResult.Simulated).applied)
        val replaced = e.drafts.draft.ingredients.single()
        assertEquals(3L, replaced.productId)
        assertEquals(30.0, replaced.grams, 0.001)

        // Zamiana nieznanego składnika bez gramatury na znany produkt
        e.executor.execute(ToolCall.AddIngredient("tajemniczy sos", Quantity(grams = 25.0)))
        val lines2 = DraftEvaluator.evaluate(e.drafts.load(), e.catalog.all().associateBy { it.id }, emptyList()).lines
        val out2 = SpeechEditRunner.run(SpeechEdits.parse("Zamień tajemniczy sos na ryż")!!, e.executor, lines2) as SpeechEditRunner.Outcome.Done
        assertTrue(out2.result.toString(), out2.result is ToolResult.Ok)
        assertEquals(listOf(3L to 30.0, 2L to 25.0), e.drafts.draft.ingredients.map { it.productId to it.grams })
    }

    @Test fun `zamiana na niejednoznaczny produkt parkuje pozycje do wyboru w miejscu starej linii`() = runBlocking {
        val e = Kit.Env()
        e.catalog.products += listOf(
            Kit.product(32L, "Grzyby suszone Mun", n = Nutrients100(280.0, 9.0, 1.0, 70.0)),
            Kit.product(33L, "Grzyby suszone Shiitake", n = Nutrients100(296.0, 9.6, 1.0, 75.0))
        )
        e.executor.execute(ToolCall.AddIngredient("jajka", Quantity(grams = 60.0), productId = 1L))
        val lines = DraftEvaluator.evaluate(e.drafts.load(), e.catalog.all().associateBy { it.id }, emptyList()).lines

        val out = SpeechEditRunner.run(SpeechEdits.parse("Zamień jajka na grzyby suszone")!!, e.executor, lines) as SpeechEditRunner.Outcome.Done
        assertTrue(out.result.toString(), out.result is ToolResult.Ambiguous)
        val line = e.drafts.draft.ingredients.single()
        assertNull(line.productId)
        assertEquals("grzyby suszone", line.name)
        assertEquals(60.0, line.grams, 0.001)
        assertTrue("kandydaci zapisani w opcjach szkicu", e.drafts.draft.options.values.flatten().size >= 2)
    }

    // ---------- 2. Przepis „Zrazy”: rozdzielenie przypraw i nagłówek „Składniki” ----------

    @Test fun `zrazy - rozdziela linie z przyprawami po sredniku na dwa skladniki z wlasnymi ilosciami`() {
        val line = "przyprawy: pół łyżeczki pieprzu; płaska łyżeczka słodkiej papryki"
        val items = RecipeParser.ingredientsOf(line)
        assertEquals(2, items.size)
        assertEquals("pieprzu", items[0].name)
        assertEquals(HouseUnit.TSP, items[0].qty.house)
        assertEquals(0.5, items[0].qty.houseCount!!, 0.001)

        assertEquals("słodkiej papryki", items[1].name)
        assertEquals(HouseUnit.TSP, items[1].qty.house)
        assertEquals(1.0, items[1].qty.houseCount!!, 0.001)
    }

    @Test fun `zrazy - sciezka AI rozdziela scalona linie przypraw i przechodzi SourceCoverage`() {
        val source = """
            Zrazy wołowe
            Składniki około 700 g chudszej wołowiny - na osiem zrazów
            przyprawy: pół łyżeczki pieprzu; płaska łyżeczka słodkiej papryki
        """.trimIndent()
        val aiJson = """
            {
              "nazwa": "Zrazy wołowe",
              "porcje": 4,
              "czas_min": 90,
              "skladniki": [
                {"nazwa": "wołowina", "tekst": "Składniki około 700 g chudszej wołowiny - na osiem zrazów", "gramy": 700, "sztuki": null, "opcjonalny": false},
                {"nazwa": "przyprawy", "tekst": "przyprawy: pół łyżeczki pieprzu; płaska łyżeczka słodkiej papryki", "gramy": null, "sztuki": null, "opcjonalny": false}
              ],
              "kroki": ["Rozbij mięso.", "Przypraw i zwiń."]
            }
        """.trimIndent()

        val parsed = RecipeParser.parse(aiJson, foreign = false, source = source) as RecipeParse.Ok
        assertEquals(3, parsed.recipe.ingredients.size)
        assertEquals("wołowina", parsed.recipe.ingredients[0].name)
        assertEquals(700.0, parsed.recipe.ingredients[0].grams!!, 0.001)
        assertEquals("pieprzu", parsed.recipe.ingredients[1].name)
        assertEquals(0.5, parsed.recipe.ingredients[1].qty.houseCount!!, 0.001)
        assertEquals("słodkiej papryki", parsed.recipe.ingredients[2].name)
        assertEquals(1.0, parsed.recipe.ingredients[2].qty.houseCount!!, 0.001)

        val cov = SourceCoverage.check(source, parsed.recipe.ingredients)
        assertTrue("brak odrzuconych: ${cov.rejected}", cov.rejected.isEmpty())
        assertEquals(3, cov.kept.size)
        assertFalse(cov.kept[0].sourceFragment!!.startsWith("Składniki "))
    }

    @Test fun `rozdzielanie przypraw po etykiecie i przecinkach nie psuje pojedynczych modyfikatorow`() {
        val spices = RecipeParser.ingredientsOf("przyprawy: pieprz mielony, papryka wędzona, czosnek granulowany i majeranek")
        assertEquals(4, spices.size)
        assertEquals(listOf("pieprz mielony", "papryka wędzona", "czosnek granulowany", "majeranek"), spices.map { it.name })

        // Regresje: modyfikatory i uwagi po średniku zostają 1 składnikiem
        assertEquals(1, RecipeParser.ingredientsOf("mąka, przesiana").size)
        assertEquals(1, RecipeParser.ingredientsOf("1 łyżeczka sól; więcej do smaku").size)
        assertEquals("chudszej wołowiny", IngredientLine.nameOf("Składniki około 700 g chudszej wołowiny - na osiem zrazów"))
        assertNull(IngredientNameRules.splitCompoundLine("masło lub margaryna"))
    }

    // ---------- 3. Skaner / OFF: 150 ml Corona Extra i komunikat dla ml ----------

    @Test fun `off parser odczytuje categories_tags a Corona Extra przelicza 150 ml`() {
        val offJson = """
            {
              "status": 1,
              "product": {
                "product_name": "Corona Extra",
                "brands": "Corona",
                "categories_tags": ["en:beverages", "en:alcoholic-beverages", "en:beers", "en:lagers"],
                "nutriments": {
                  "energy-kcal_100g": 42,
                  "proteins_100g": 0.5,
                  "fat_100g": 0.0,
                  "carbohydrates_100g": 4.0
                }
              }
            }
        """.trimIndent()

        val found = OffParser.parse("7501064191459", offJson) as OffResult.Found
        assertTrue("en:beers" in found.product.categories)

        val withCats = AmountInput.parse("150 ml", found.product)
        assertTrue(withCats.toString(), withCats is AmountResult.Ok)
        assertEquals(150.0, (withCats as AmountResult.Ok).grams, 0.01)
        assertTrue(withCats.assumed)

        // Także bez categories_tags (po zapisaniu w Room) nazwa Corona Extra ma gęstość napoju
        val savedInRoom = found.product.copy(categories = emptyList())
        val withoutCats = AmountInput.parse("150 ml", savedInRoom)
        assertTrue(withoutCats.toString(), withoutCats is AmountResult.Ok)
        assertEquals(150.0, (withoutCats as AmountResult.Ok).grams, 0.01)

        // Produkt wyłącznie po kategorii OFF (np. egzotyczna nazwa napoju)
        val exoticDrink = found.product.copy(name = "XYZ 3000", brand = null, categories = listOf("en:fruit-juices"))
        val juice = AmountInput.parse("200 ml", exoticDrink) as AmountResult.Ok
        assertEquals(210.0, juice.grams, 0.01)
    }

    @Test fun `komunikat bledu dla ml nie prosi ponownie o podanie ml`() {
        val flour = Kit.product(50L, "Mąka pszenna", n = Nutrients100(340.0, 10.0, 1.0, 72.0))
        val res = MeasureResolver.resolve("150 ml", flour, "Mąka pszenna")
        assertTrue(res.toString(), res is MeasureOutcome.Unresolved)
        val msg = (res as MeasureOutcome.Unresolved).question
        assertFalse("Komunikat dla ml nie może pisać 'albo ml': $msg", msg.contains("albo ml"))
        assertTrue(msg, msg.contains("podaj gramy"))

        val inputBad = AmountInput.parse("150 ml", flour) as AmountResult.Bad
        assertFalse(inputBad.message, inputBad.message.contains("albo ml"))

        // Brak fałszywych trafień słów-kluczy (np. „papaja” nie pasuje do „apa”, „kawa ziarnista” nie jest płynem)
        assertNull(LiquidDensity.of("Papaja świeża"))
        assertNull(LiquidDensity.of("Kawa ziarnista"))
        assertNull(LiquidDensity.of("Mleko kokosowe"))
    }
}
