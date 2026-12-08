package com.bioos.ui

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bioos.data.dishes.RecipeImportResult
import com.bioos.data.kitchen.KitchenLlm
import com.bioos.domain.dishes.RecipeIngredient
import com.bioos.domain.dishes.RecipeWrite
import com.bioos.ui.dishes.RecipeFormScreen
import com.bioos.ui.dishes.RecipeFormState
import com.bioos.ui.products.ProductsHubScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Zakładki, lista przepisów, „Gotuj” z listy oraz podgląd importu (fikstura skutecznie.tv + atrapa modelu), bez sieci i na bazie w pamięci. */
@RunWith(AndroidJUnit4::class)
class RecipesFlowTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private var graph: TestGraph? = null
    @After fun tearDown() { runCatching { rule.waitForIdle() }; graph?.close() }          // zakończ zapytania Compose przed zamknięciem bazy (wyścig pod obciążeniem)

    private val page: String = javaClass.getResource("/recipes/skutecznie_bulki.txt")!!.readText()

    private fun ing(name: String, text: String) = """{"nazwa":"$name","tekst":"$text"}"""
    private fun modelJson(extra: List<String> = emptyList()): String {
        val lines = listOf(
            ing("twaróg", "250 g twarogu"), ing("jajka", "2 całe jajka"), ing("słonecznik lub mieszanka nasion", "2 łyżki słonecznika lub mieszanki nasion do pieczywa"),
            ing("sól", "1/2 łyżeczki soli"), ing("proszek do pieczenia", "1/2 łyżeczki proszku do pieczenia"),
            ing("płatki owsiane lub kasza gryczana", "8-10 łyżek zblendowanych płatków owsianych lub kaszy gryczanej (w filmie: płatki owsiane górskie) +2-3 łyżki do podsypania przy formowaniu bułek")
        ) + extra
        return """{"nazwa":"Bułki twarogowe z ziarnem","porcje":4,"skladniki":[${lines.joinToString(",")}],"kroki":["Rozgnieć twaróg.","Dodaj jajka.","Dodaj nasiona i sól.","Dosyp mąkę.","Piecz 180 °C."]}"""
    }

    private fun seed(g: TestGraph) {
        g.product("Twaróg", 120.0, 18.0, 4.0, 3.0); g.product("Jajko", 140.0, 12.0, 10.0, 1.0); g.product("Pestki słonecznika", 584.0, 21.0, 51.0, 20.0)
        g.product("Sól kuchenna", 0.0, 0.0, 0.0, 0.0); g.product("Proszek do pieczenia", 51.0, 0.0, 0.0, 12.0); g.product("Płatki owsiane, suche", 379.0, 13.0, 7.0, 68.0)
    }

    @Test fun zakladkiPrzepisyIGotujZListy() {
        val g = TestGraph(context).also { graph = it }
        val tw = g.product("Twaróg", 120.0, 18.0, 4.0, 3.0)
        runBlocking {
            g.recipes.save(RecipeWrite("Bułki testowe", listOf(RecipeIngredient(tw.id, "Twaróg", 250.0, "250 g twarogu")), listOf("Rozgnieć twaróg.", "Piecz 25 minut."), prepMinutes = 30, pieces = 6))
        }
        rule.setContent { ProductsHubScreen(products = { Text("ekran produktów") }, deps = g.deps) }
        rule.withTree {
        rule.onNodeWithText("Produkty").assertIsDisplayed()
        rule.onNodeWithText("Moje dania").assertIsDisplayed()
        rule.onNodeWithText("Moje przepisy").assertIsDisplayed()
        rule.onNodeWithText("ekran produktów").assertIsDisplayed()
        rule.onNodeWithText("Moje przepisy").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Bułki testowe")).fetchSemanticsNodes().isNotEmpty() }       // lista płynie z bazy asynchronicznie
        rule.onNodeWithText("Bułki testowe").assertIsDisplayed()
        rule.onNodeWithText("Gotuj").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Krok 1 z 2")).fetchSemanticsNodes().isNotEmpty() }   // migawka przepisu z bazy jest asynchroniczna
        rule.onNodeWithText("Krok 1 z 2").assertIsDisplayed()
        rule.onNodeWithText("Dalej").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Krok 2 z 2")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Krok 2 z 2").assertIsDisplayed()
        }
    }

    @Test fun podgladImportuPokazujeFragmentyZrodlaIAlternatywyBezCiecierzycy() {
        val g = TestGraph(context, KitchenLlm { _, _ -> Result.success(modelJson(extra = listOf(ing("ciecierzyca ugotowana", "200 g ciecierzycy")))) }).also { graph = it }
        seed(g)
        val draft = runBlocking { (g.importService.structure(page) as RecipeImportResult.Draft).draft }
        rule.setContent { RecipeFormScreen(RecipeFormState.fromImport(draft), g.deps, onDone = {}) }
        rule.withTree {
        rule.onNodeWithText("Szkic importu", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Pominięto składniki, których nie ma w tekście źródłowym:").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("• odrzucono: nie ma w tekście: ciecierzyca ugotowana").assertExists()
        rule.onNodeWithText("Z tekstu: „250 g twarogu”").performScrollTo().assertIsDisplayed()
        // elementy listy leniwej: przewijamy do węzła (nie do elementu, którego jeszcze nie ma w kompozycji)
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("lub: kasza gryczana", substring = true))
        assertTrue(rule.onAllNodes(hasText("lub: kasza gryczana", substring = true)).fetchSemanticsNodes().isNotEmpty())                                                                        // alternatywa bez produktu w bazie nie znika: „lub: kasza gryczana — brak w bazie”
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("do podsypania", substring = true))
        assertTrue(rule.onAllNodes(hasText("do podsypania", substring = true)).fetchSemanticsNodes().isNotEmpty())                 // druga ilość z tej samej linii jako osobna pozycja
        }
    }

    @Test fun bannerPodgladuMowiZeSzkicJestZapisanyNaLiscie() {
        val g = TestGraph(context, KitchenLlm { _, _ -> Result.success(modelJson()) }).also { graph = it }
        seed(g)
        val draft = runBlocking { (g.importService.structure(page) as RecipeImportResult.Draft).draft }
        rule.setContent { RecipeFormScreen(RecipeFormState.fromImport(draft), g.deps, onDone = {}) }
        rule.onNode(hasText("Szkic importu jest zapisany na liście przepisów", substring = true)).assertIsDisplayed()
    }

    // ---- część (B): lista przeglądu składników w podglądzie importu ----

    @Test fun blednaGramaturaNieZapisujePrzepisuAPrzecinekZachowujeUlamek() {
        val g = TestGraph(context, KitchenLlm { _, _ -> Result.success("{}") }).also { graph = it }
        val product = g.product("Ryż", 350.0)
        val state = RecipeFormState(editId = null, name = "Ryż gotowany", steps = "Ugotuj.",
            lines = listOf(com.bioos.ui.dishes.FormLine(product.id, product.displayName, "100")),
            recipe = true, recipeMode = true)
        var saved: String? = null
        rule.setContent { RecipeFormScreen(state, g.deps, onDone = { saved = it }) }
        val list = rule.onNode(hasScrollAction() and !hasSetTextAction())
        val field = rule.onNode(hasText("Gramy") and hasSetTextAction())
        list.performScrollToNode(hasText("Gramy"))
        field.performTextReplacement("12,,5")
        rule.onNodeWithText("Zapisz").assertIsDisplayed().performClick()
        rule.onNodeWithText("Ryż — wpisz ilość w gramach większą od zera.").assertExists()
        assertTrue(saved == null)
        list.performScrollToNode(hasText("Gramy"))
        field.performTextReplacement("12,55")
        rule.onNodeWithText("Zapisz").performClick()
        rule.waitUntil(10_000) { saved != null }
        val card = runBlocking { g.recipes.cards().first().single() }
        org.junit.Assert.assertEquals(12.55, card.ingredients.single().grams, 0.0)
        org.junit.Assert.assertEquals("12,55", RecipeFormState.fromRecipe(card).lines.single().grams)
    }

    private fun reviewState(g: TestGraph): RecipeFormState {
        val mouka = g.product("Mąka pszenna", 350.0, 10.0, 1.0, 72.0); val maslo = g.product("Masło", 740.0, 0.6, 82.0, 0.6)
        val lines = listOf(
            com.bioos.ui.dishes.FormLine(mouka.id, mouka.displayName, "250", phrase = "mąki pszennej", approved = false),                                                    // pewne: widoczny produkt
            com.bioos.ui.dishes.FormLine(null, "budyń", "40", candidates = listOf(maslo.copy(id = 0L, name = "Pudding A"), maslo.copy(id = 0L, name = "Pudding B")), phrase = "budyń", kind = "CHOOSE"),
            com.bioos.ui.dishes.FormLine(null, "kajmak", "100", phrase = "kajmak", kind = "UNKNOWN")
        )
        return RecipeFormState(null, name = "Test przeglądu", steps = "Krok 1.", lines = lines, recipeMode = true, recipe = true, origin = "PASTE")
    }

    @Test fun listaPrzegladuWyroznia_DoWyboruINieznaneIBlokujeZapisDoDecyzji() {
        val g = TestGraph(context, KitchenLlm { _, _ -> Result.success("{}") }).also { graph = it }
        var done: String? = "nie"
        rule.setContent { RecipeFormScreen(reviewState(g), g.deps, onDone = { done = it }) }
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("DO WYBORU", substring = true))
        rule.onNodeWithText("DO WYBORU — wybierz jeden produkt, wyszukaj inny albo pomiń składnik").assertIsDisplayed()
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("NIEZNANE", substring = true))
        rule.onNodeWithText("NIEZNANE", substring = true).assertIsDisplayed()
        // pewne dopasowanie też widoczne z produktem i podpowiedzią zmiany jednym stuknięciem
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("przypisano automatycznie", substring = true))
        assertTrue(rule.onAllNodes(hasText("Mąka pszenna", substring = true)).fetchSemanticsNodes().isNotEmpty())
        // do wyboru: najwyżej 3 kandydatów jako chipy
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("Pudding A"))
        rule.onNodeWithText("Pudding A").assertIsDisplayed(); rule.onNodeWithText("Pudding B").assertExists()
        // zapis zablokowany do decyzji
        rule.onNodeWithText("Zapisz").assertIsDisplayed()
        rule.onNodeWithText("Zapisz").performClick()
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("Zdecyduj o składnikach", substring = true))
        rule.onNodeWithText("Zdecyduj o składnikach", substring = true).assertIsDisplayed()
        assertTrue("zapis nie może przejść przy niezdecydowanych składnikach", done == "nie")
    }

    @Test fun pominieciePrzeniesieSkladnikZStanuDoWyboruDoPominietych() {
        val g = TestGraph(context, KitchenLlm { _, _ -> Result.success("{}") }).also { graph = it }
        rule.setContent { RecipeFormScreen(reviewState(g), g.deps, onDone = {}) }
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("NIEZNANE", substring = true))
        val skipButtons = rule.onAllNodes(hasText("Pomiń składnik"))
        assertTrue("przyciski „Pomiń składnik” przy składnikach bez produktu: ${skipButtons.fetchSemanticsNodes().size}", skipButtons.fetchSemanticsNodes().size == 2)
        skipButtons[0].performScrollTo().performClick()
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("POMINIĘTY", substring = true))
        assertTrue(rule.onAllNodes(hasText("POMINIĘTY", substring = true)).fetchSemanticsNodes().size == 1)
        assertTrue("przycisk Przywróć", rule.onAllNodes(hasText("Przywróć")).fetchSemanticsNodes().size == 1)
    }

    // ---- „Zatwierdź pewne”, Cofnij, ilość wspólna dla opcji ----

    private fun approvalState(g: TestGraph): RecipeFormState {
        val a = g.product("Mąka pszenna", 350.0, 10.0, 1.0, 72.0); val c = g.product("Cukier", 400.0, 0.0, 0.0, 100.0)
        val lines = listOf(
            com.bioos.ui.dishes.FormLine(a.id, a.displayName, "250", phrase = "mąki", approved = false),
            com.bioos.ui.dishes.FormLine(c.id, c.displayName, "100", phrase = "cukru", approved = false)
        )
        return RecipeFormState(null, name = "Test zatwierdzania", steps = "Krok 1.", lines = lines, recipeMode = true, recipe = true, origin = "PASTE")
    }

    @Test fun zatwierdzPewneCofnijIBlokadaZapisuDoZatwierdzenia() {
        val g = TestGraph(context, KitchenLlm { _, _ -> Result.success("{}") }).also { graph = it }
        var done: String? = "nie"
        rule.setContent { RecipeFormScreen(approvalState(g), g.deps, onDone = { done = it }) }
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("Zatwierdź pewne (2)"))
        // pełne nazwy przypisanych produktów widoczne na liście
        assertTrue(rule.onAllNodes(hasText("Mąka pszenna", substring = true)).fetchSemanticsNodes().isNotEmpty())
        // zapis zablokowany, dopóki przypisania niezatwierdzone
        rule.onNodeWithText("Zapisz").assertIsDisplayed()
        rule.onNodeWithText("Zapisz").performClick()
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("Zatwierdź przypisania produktów", substring = true))
        rule.onNodeWithText("Zatwierdź przypisania produktów", substring = true).assertIsDisplayed()
        assertTrue(done == "nie")
        // zatwierdzenie jednym dotknięciem, potem cofnięcie
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("Zatwierdź pewne (2)"))
        rule.onNodeWithText("Zatwierdź pewne (2)").performClick()
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("Cofnij zatwierdzenie"))
        assertTrue(rule.onAllNodes(hasText("Zatwierdź pewne (", substring = true)).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText("Cofnij zatwierdzenie").performClick()
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("Zatwierdź pewne (2)"))
        assertTrue(rule.onAllNodes(hasText("Zatwierdź pewne (2)")).fetchSemanticsNodes().size == 1)
        rule.waitForIdle(); Thread.sleep(300); rule.waitForIdle()                                                  // dokończ odczyty podglądu sum przed zamknięciem bazy testowej
    }

    @Test fun iloscWspolnaDlaOpcjiWymagaPotwierdzeniaPrzedZapisem() {
        val g = TestGraph(context, KitchenLlm { _, _ -> Result.success("{}") }).also { graph = it }
        val m = g.product("Masło", 740.0, 0.6, 82.0, 0.6)
        val state = RecipeFormState(null, name = "Test alternatyw", steps = "Krok 1.", recipeMode = true, recipe = true, origin = "PASTE",
            lines = listOf(com.bioos.ui.dishes.FormLine(m.id, m.displayName, "30", phrase = "masło", altQty = true, qtyOk = false)))
        var done: String? = "nie"
        rule.setContent { RecipeFormScreen(state, g.deps, onDone = { done = it }) }
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("ilość wspólna dla opcji", substring = true))
        rule.onNodeWithText("Zapisz").assertIsDisplayed()
        rule.onNodeWithText("Zapisz").performClick()
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("Potwierdź ilość wspólną", substring = true))
        rule.onNodeWithText("Potwierdź ilość wspólną", substring = true).assertIsDisplayed()
        assertTrue(done == "nie")
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("Potwierdzam ilość"))
        rule.onNodeWithText("Potwierdzam ilość").performClick()
        rule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("potwierdzona", substring = true))
        assertTrue(rule.onAllNodes(hasText("potwierdzona", substring = true)).fetchSemanticsNodes().isNotEmpty())
        rule.waitForIdle(); Thread.sleep(300); rule.waitForIdle()
    }
}
