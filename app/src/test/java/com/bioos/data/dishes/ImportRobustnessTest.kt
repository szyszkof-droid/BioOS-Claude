package com.bioos.data.dishes

import com.bioos.core.ai.AiParsers
import com.bioos.core.ai.AiTruncatedException
import com.bioos.data.kitchen.KitchenLlm
import com.bioos.data.kitchen.LlmTask
import com.bioos.domain.dishes.RecipeCompleteness
import com.bioos.domain.kitchen.DefaultKitchenToolExecutor
import com.bioos.domain.kitchen.Kit
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.BrandMatch
import com.bioos.domain.products.CommunityProduct
import com.bioos.domain.products.CommunitySearch
import com.bioos.domain.products.CommunityStore
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.dishes.ParsedIngredient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Odporność importu: ucięta / niepełna odpowiedź modelu nie jest przyjmowana po cichu (ponowienie z większym limitem, ostrzeżenie „N z M”),
 * a składnik „twaróg” nie ginie przez to, że w bazie bywa też „marką”. Dopasowanie w imporcie i wyszukiwanie w ekranie Produkty to TA SAMA ścieżka.
 */
class ImportRobustnessTest {
    private val page: String = javaClass.getResource("/recipes/skutecznie_bulki.txt")!!.readText()

    private fun ing(name: String, text: String) = """{"nazwa":"$name","tekst":"$text"}"""
    private val fullIngredients = listOf(
        ing("twaróg", "250 g twarogu"), ing("jajka", "2 całe jajka"), ing("słonecznik", "2 łyżki słonecznika lub mieszanki nasion do pieczywa"),
        ing("czarny sezam", "1 łyżka czarnego sezamu (czasem biorę czarnuszkę)"), ing("sól", "1/2 łyżeczki soli"), ing("proszek do pieczenia", "1/2 łyżeczki proszku do pieczenia"),
        ing("płatki owsiane", "8-10 łyżek zblendowanych płatków owsianych lub kaszy gryczanej (w filmie: płatki owsiane górskie) +2-3 łyżki do podsypania przy formowaniu bułek")
    )
    private val fullSteps = listOf("Rozgnieć twaróg.", "Dodaj jajka.", "Dodaj nasiona, sól i proszek.", "Dosyp mąkę partiami.", "Rozgrzej piekarnik do 180 st. C.", "Podziel ciasto.", "Piecz 25-40 minut.", "Ostudź.")
    private fun json(ings: List<String>, steps: List<String>) =
        """{"nazwa":"Bułki twarogowe","skladniki":[${ings.joinToString(",")}],"kroki":[${steps.joinToString(",") { "\"$it\"" }}]}"""

    private val noMatch = IngredientMatcher { p -> MatchedLine(p.name, p.grams, null, LineStatus.UNKNOWN) }

    private class ScriptedLlm(val answers: MutableList<Result<String>>) : KitchenLlm {
        val largeFlags = mutableListOf<Boolean>()
        override suspend fun complete(system: String, prompt: String) = completeFor(LlmTask.CHAT, system, prompt)
        override suspend fun completeFor(task: LlmTask, system: String, prompt: String, jsonSchema: String?, large: Boolean): Result<String> {
            largeFlags += large
            return if (answers.size > 1) answers.removeAt(0) else answers.first()
        }
    }

    @Test fun `kontrola kompletnosci widzi pozycje i kroki w tekscie strony`() {
        assertTrue(RecipeCompleteness.ingredientLines(page).size in 7..9)
        assertTrue(RecipeCompleteness.stepLines(page).size >= 5)
        val r = RecipeCompleteness.check(page, ingredients = 1, steps = 1)
        assertTrue(r.ingredientsIncomplete); assertTrue(r.stepsIncomplete)
        assertTrue(r.warnings().first().startsWith("odpowiedź niepełna: 1 z "))
        assertFalse(RecipeCompleteness.check(page, ingredients = 7, steps = 8).incomplete)
    }

    @Test fun `B15 B16 - formularz przepisu - plastry i kromki waga plastra, a bledna waga sztuki banana nie daje 4 g`() {
        val ham = Kit.product(911, "Szynka konserwowa", n = Nutrients100(110.0, 18.0, 4.0, 1.0)).copy(pieceWeightG = 300.0)
        val bread = Kit.product(912, "Chleb wiejski", n = Nutrients100(250.0, 8.0, 2.0, 50.0)).copy(pieceWeightG = 600.0)
        fun line(label: String, measure: String, pieces: Double, unit: com.bioos.domain.ingredients.PieceUnit) =
            com.bioos.ui.dishes.FormLine(null, label, "", measure = measure, qty = com.bioos.domain.dishes.LineQuantity(pieces = pieces, pieceUnit = unit))
        val slices = com.bioos.ui.dishes.FormLines.regram(line("szynki", "2 plastry szynki", 2.0, com.bioos.domain.ingredients.PieceUnit.SLICE), ham)
        assertEquals("30", slices.grams); assertTrue(slices.warn)                                       // nie 600 g
        val kromki = com.bioos.ui.dishes.FormLines.regram(line("chleba", "2 kromki chleba", 2.0, com.bioos.domain.ingredients.PieceUnit.SLICE), bread)
        assertEquals("70", kromki.grams)                                                                  // nie 1200 g
        // ząbek bez wagi ząbka (nie czosnek) — pytanie o gramy zamiast mnożenia wagi sztuki
        val clove = com.bioos.ui.dishes.FormLines.regram(line("szynki", "2 ząbki szynki", 2.0, com.bioos.domain.ingredients.PieceUnit.CLOVE), ham)
        assertEquals("", clove.grams); assertTrue(clove.warn)

        // B16: ręczny wybór banana ze starą, błędną wagą 2 g/szt.: bezpieczne założenie 120 g/szt. z „!”, nie 4 g
        val banana = Kit.product(913, "Banan", n = Nutrients100(89.0, 1.1, 0.3, 23.0)).copy(pieceWeightG = 2.0)
        val bananas = com.bioos.ui.dishes.FormLines.regram(line("banany", "2 banany", 2.0, com.bioos.domain.ingredients.PieceUnit.PIECE), banana)
        assertEquals("240", bananas.grams)
        assertTrue(bananas.warn); assertTrue(bananas.note.orEmpty(), "przyjęto" in bananas.note.orEmpty())
    }

    @Test fun `B11 - skrot szkl to szklanka - 1,5 szkl maki to ok 198 g, a linie licza sie w kontroli kompletnosci`() {
        val q = com.bioos.domain.dishes.QuantityParser.parse("Mąka pszenna - 1,5 szkl.")
        assertEquals(com.bioos.domain.dishes.HouseUnit.GLASS, q.house)
        assertEquals(1.5, q.houseCount!!, 1e-9)
        val flour = Kit.product(901, "Mąka pszenna", n = Nutrients100(364.0, 10.0, 1.0, 76.0)).copy(cupG = 125.0)
        assertEquals(198.0, com.bioos.domain.dishes.QuantityResolver.grams(q, flour)!!.grams, 1.0)   // 1,5 × 250 ml przy 125 g na kubek USDA

        val text = """
            Drożdżówki z kruszonką
            Składniki na ciasto:
            Mąka pszenna - 1,5 szkl.
            Mleko - 1 szkl.
            Drożdże - 25 g
            Składniki na kruszonkę:
            Masło - 50 g
            Cukier - 0,5 szkl.
            Przygotowanie
            Wymieszaj mąkę z drożdżami i ciepłym mlekiem, odstaw do wyrośnięcia na godzinę.
            Posyp kruszonką i piecz 25 minut w 180°C, aż drożdżówki się zarumienią.
        """.trimIndent()
        assertEquals(listOf("Mąka pszenna - 1,5 szkl.", "Mleko - 1 szkl.", "Drożdże - 25 g", "Masło - 50 g", "Cukier - 0,5 szkl."), RecipeCompleteness.ingredientLines(text))
        assertFalse(RecipeCompleteness.check(text, ingredients = 5, steps = 2).ingredientsIncomplete)   // 5 z 5 pozycji
    }

    @Test fun `kompletnosc - nazwa przed iloscia, skroty jednostek z kropka na koncu, kroki konczy sekcja wskazowek i wartosci odzywczych`() {
        val text = """
            Leczo z cukinią i jajkiem
            Składniki
            Cukinia 1 szt.
            Jajka 2 szt.
            1 cebula, 1 szt.
            Czosnek 2 ząbki
            Oliwa 1 łyż.
            Pomidory krojone 400 g
            Sól i pieprz do smaku
            Przygotowanie
            Cukinię i cebulę pokrój w kostkę, podsmaż na oliwie przez 5 minut.
            Dodaj przeciśnięty czosnek i smaż jeszcze minutę, cały czas mieszając.
            Wlej pomidory, dopraw solą i pieprzem, duś pod przykryciem 15 minut.
            Na koniec wbij jajka i mieszaj, aż się zetną, około 2 minuty.
            Wskazówki
            Leczo można przygotować dzień wcześniej i odgrzać tuż przed podaniem.
            Zamiast cukinii możesz użyć bakłażana, czas duszenia będzie podobny.
            Wartości odżywcze (porcja): 250 kcal
            Białko w porcji jest wysokie dzięki jajkom, a tłuszcz pochodzi z oliwy.
        """.trimIndent()
        assertEquals(
            listOf("Cukinia 1 szt.", "Jajka 2 szt.", "1 cebula, 1 szt.", "Czosnek 2 ząbki", "Oliwa 1 łyż.", "Pomidory krojone 400 g"),
            RecipeCompleteness.ingredientLines(text)
        )
        val steps = RecipeCompleteness.stepLines(text)
        assertEquals(steps.joinToString("\n"), 4, steps.size)
        assertTrue(steps.none { "Leczo można" in it || "bakłażana" in it || "Białko" in it })
        // zdanie kroku z kropką na końcu nadal nie jest składnikiem
        assertTrue(RecipeCompleteness.ingredientLines("2 jajka wbij do miski i wymieszaj z mlekiem.").isEmpty())
        // inne nagłówki końcowe (EN) też kończą kroki
        val en = "Ingredients\n2 eggs\n1 cup milk\nWhisk the eggs with the milk until smooth and frothy.\nPour into a hot pan and cook for two minutes.\nNotes\nYou can add chopped herbs to the batter for more flavour."
        assertEquals(2, RecipeCompleteness.stepLines(en).size)
    }

    @Test fun `ucieta odpowiedz nie jest przyjeta - ponowienie z wiekszym limitem`() = runBlocking {
        val llm = ScriptedLlm(mutableListOf(Result.failure(AiTruncatedException("{\"nazwa\":\"Bu", "MAX_TOKENS")), Result.success(json(fullIngredients, fullSteps))))
        val r = RecipeImportService(llm, noMatch).structure(page) as RecipeImportResult.Draft
        assertEquals(listOf(false, true), llm.largeFlags)
        assertEquals(8, r.draft.lines.size)                       // 7 pozycji + „do podsypania”
        assertTrue(r.draft.recipe.warnings.toString(), r.draft.recipe.warnings.all { it.startsWith("Liczby porcji") })   // jedyne ostrzeżenie: strona nie podaje porcji
    }

    @Test fun `niepelna odpowiedz 1 skladnik - ponowienie, a przy dalszej niepelnosci ostrzezenie N z M`() = runBlocking {
        val partial = json(listOf(fullIngredients[0]), listOf("Rozgnieć twaróg."))
        val retry = ScriptedLlm(mutableListOf(Result.success(partial), Result.success(json(fullIngredients, fullSteps))))
        val ok = RecipeImportService(retry, noMatch).structure(page) as RecipeImportResult.Draft
        assertEquals(listOf(false, true), retry.largeFlags); assertEquals(8, ok.draft.lines.size); assertTrue(ok.draft.recipe.warnings.all { it.startsWith("Liczby porcji") })

        val stuck = ScriptedLlm(mutableListOf(Result.success(partial)))
        val d = (RecipeImportService(stuck, noMatch).structure(page) as RecipeImportResult.Draft).draft
        assertEquals(RecipeImportService.MAX_ATTEMPTS, stuck.largeFlags.size)
        assertEquals(1, d.lines.size)
        assertTrue(d.recipe.warnings.any { it.startsWith("odpowiedź niepełna: 1 z ") })
        assertTrue(d.recipe.warnings.any { it.startsWith("kroki: 1 z ") })
    }

    @Test fun `ucieta za kazdym razem to blad z przyczyna a nie pusty przepis`() = runBlocking {
        val llm = ScriptedLlm(mutableListOf(Result.failure(AiTruncatedException("{", "MAX_TOKENS"))))
        val r = RecipeImportService(llm, noMatch).structure(page) as RecipeImportResult.Failed
        assertTrue(r.message, r.message.contains("ucięta"))
    }

    @Test fun `parser Gemini - tekst bez myslenia, powod zakonczenia i tokeny`() {
        val body = """{"candidates":[{"content":{"parts":[{"thought":true,"text":"myślę"},{"text":"{\"a\":"},{"text":"1}"}]},"finishReason":"MAX_TOKENS"}],
            "usageMetadata":{"promptTokenCount":1200,"candidatesTokenCount":300,"thoughtsTokenCount":4000,"totalTokenCount":5500}}"""
        val r = AiParsers.parseGeminiReply(body)
        assertEquals("{\"a\":1}", r.text); assertEquals("MAX_TOKENS", r.finishReason); assertTrue(r.truncated)
        assertEquals(1200, r.promptTokens); assertEquals(300, r.outputTokens); assertEquals(4000, r.thoughtsTokens); assertEquals(5500, r.totalTokens)
        assertEquals("length", AiParsers.chatFinishReason("""{"choices":[{"finish_reason":"length","message":{"content":"x"}}]}"""))
        assertEquals("max_output_tokens", AiParsers.openAiIncompleteReason("""{"status":"incomplete","incomplete_details":{"reason":"max_output_tokens"}}"""))
    }

    // ---------- twaróg jako „marka” i ta sama ścieżka co ekran Produkty ----------
    private class MemStore(val items: List<CommunityProduct>) : CommunityStore {
        override suspend fun count() = items.size
        override suspend fun importedAtMs(): Long? = null
        override suspend fun candidates(queryTerms: List<String>, limit: Int): List<CommunityProduct> =
            items.filter { p -> val t = p.indexTerms().split(' '); queryTerms.any { q -> t.any { it.startsWith(q) } } }.take(limit)
        override suspend fun replaceAll(products: Sequence<CommunityProduct>, nowMs: Long, onProgress: (Int) -> Unit) {}
    }

    private fun cp(code: String, name: String, brand: String?, kcal: Double) = CommunityProduct(code, name, brand, kcal, 17.0, 4.0, 3.0, null, null, null, null)

    private val store = MemStore(listOf(
        cp("1", "Twaróg", "Polmlek", 119.0), cp("2", "Twaróg", "Włoszczowa", 129.0), cp("3", "Twaróg półtłusty", "Piątnica", 115.0), cp("4", "Naturalny twaróg", "Pilos", 120.0),
        cp("5", "Ser wiejski", "Twaróg", 98.0),                         // „marka” Twaróg — tak bywa w danych społeczności
        cp("6", "Serek wiejski naturalny", "Piątnica", 98.0)
    ))

    private fun catalog(): Kit.FakeCatalog {
        val cat = object : Kit.FakeCatalog(mutableListOf()) {
            override suspend fun isKnownBrand(text: String): Boolean = store.candidates(CommunitySearch.queryTerms(text), 300).map { it.toProductData() }.any { BrandMatch.isExactBrand(text, it) }
        }
        cat.communityCountValue = store.items.size; cat.communityFn = { q -> CommunitySearch.search(store, q) }
        return cat
    }

    @Test fun `twarog z baza w ktorej Twarog jest tez marka - import znajduje ten sam produkt co ekran Produkty`() = runBlocking {
        val cat = catalog()
        assertTrue(cat.isKnownBrand("twarogu"))                                                      // powód dawnego „nie znaleziono”
        val screen = CommunitySearch.search(store, "twarogu", 10)                                     // ścieżka ekranu Produkty
        assertTrue(screen.isNotEmpty())
        val matcher = ExecutorIngredientMatcher(
            { val e = Kit.Env(cat); DefaultKitchenToolExecutor(e.catalog, e.drafts, e.writer, e.diary, medianOfSameName = true, exclusions = { emptyList() }) to e.drafts },
            { cat.all() }, adopt = { cat.adopt(it) }, siblings = { cat.searchCommunity(it) }
        )
        val m = matcher.match(ParsedIngredient("twarogu", 250.0, null))
        assertNotNull("import nie znalazł twarogu: ${m.status}", m.product)
        assertTrue(m.product!!.barcode in screen.map { it.barcode })                                  // wynik należy do wyników ekranu Produkty
        assertTrue(m.status != LineStatus.UNKNOWN)
    }

    @Test fun `czat - twarog nie pyta o marke, a prawdziwa marka nadal tak`() = runBlocking {
        val cat = catalog()
        val e = Kit.Env(cat)
        val ex = DefaultKitchenToolExecutor(e.catalog, e.drafts, e.writer, e.diary, exclusions = { emptyList() })
        val tw = ex.execute(ToolCall.AddIngredient("twaróg", Quantity(grams = 100.0), null))
        assertFalse("twaróg potraktowany jak marka: $tw", tw is ToolResult.NeedProductName)
        val brand = DefaultKitchenToolExecutor(e.catalog, Kit.FakeDrafts(), e.writer, e.diary, exclusions = { emptyList() }).execute(ToolCall.AddIngredient("piątnica", Quantity(grams = 100.0), null))
        assertTrue("marka Piątnica powinna wywołać pytanie o produkt: $brand", brand is ToolResult.NeedProductName)
    }
}
