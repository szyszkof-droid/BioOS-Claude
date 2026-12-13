package com.bioos.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.products.ProductsUiState
import com.bioos.data.products.ProductsViewModel
import com.bioos.domain.dishes.DishCard
import com.bioos.domain.dishes.DishLibrary
import com.bioos.domain.dishes.DishOrigin
import com.bioos.domain.dishes.DishSort
import com.bioos.domain.dishes.RecipeIngredient
import com.bioos.domain.dishes.RecipeWrite
import com.bioos.domain.products.ProductData
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.FabZone
import com.bioos.ui.newui.NewDishesList
import com.bioos.ui.newui.NewProductsListView
import com.bioos.ui.newui.NewUiFlag
import com.bioos.ui.products.ProductsHubScreen
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Produkty i dania w nowym interfejsie (2d): karty ze źródłem i „na 100 g”, FAB-y, zakładki, stan „składniki do sprawdzenia”, sekcje dań. */
@RunWith(AndroidJUnit4::class)
class NewProductsDishesTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val graph = TestGraph(ApplicationProvider.getApplicationContext<Context>())
    @After fun tearDown() { runCatching { rule.waitForIdle() }; graph.close() }

    private val events = mutableListOf<String>()
    private fun scrollTo(text: String) { rule.onNode(hasScrollAction()).performScrollToNode(hasText(text, substring = true)) }

    private fun showProducts(items: List<ProductData>, shown: List<ProductData> = items) = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = true)) {
            val vm = ViewModelProvider(rule.activity, ProductsViewModel.Factory(graph.products, null, null, null))[ProductsViewModel::class.java]
            NewProductsListView(
                ui = ProductsUiState(all = items, shown = shown), vm = vm, community = null, canLogPortions = false, queryFocus = FocusRequester(),
                onScan = { events += "scan" }, onPhotos = { events += "photos" }, onToDelete = { events += "delete:${it.displayName}" }, onLogTarget = {}, onShowAll = { events += "all" },
                onAddOwn = { events += "own" }
            )
        }
    }

    @Test fun kartaProduktuMaZrodloNa100gIAkcje() {
        showProducts(listOf(graph.product("Twaróg", 120.0, 18.0, 4.0, 3.0)))
        scrollTo("Twaróg")
        rule.onNodeWithText("Twaróg").assertIsDisplayed()
        rule.onNodeWithText("120 kcal").assertIsDisplayed()
        rule.onNodeWithText("B 18 g • T 4 g • W 3 g • na 100 g").assertIsDisplayed()
        rule.onNodeWithText("własny").assertIsDisplayed()
        rule.onNodeWithText("Edytuj").assertIsDisplayed(); rule.onNodeWithText("Usuń").assertIsDisplayed()
    }

    @Test fun fabyDodajWlasnyISkanujKodWolajaTeSameZdarzenia() {
        showProducts(emptyList())
        rule.onNodeWithContentDescription("Skanuj kod kreskowy produktu").performClick()
        rule.onNodeWithContentDescription("Dodaj własny produkt").performClick()
        assertEquals(listOf("scan", "own"), events)
        rule.onNodeWithText("Nie masz jeszcze produktów. Dodaj pierwszy z etykiety albo zeskanuj kod kreskowy.").assertIsDisplayed()
    }

    @Test fun podglad5PozycjiIPrzyciskPokazWszystkie() {
        val items = (1..7).map { graph.product("Produkt $it", 100.0 + it) }
        showProducts(items)
        scrollTo("Pokaż wszystkie")
        rule.onNodeWithText("Pokaż wszystkie (7)").performClick()
        assertEquals(listOf("all"), events)
        assertEquals(0, rule.onAllNodesWithText("Produkt 7").fetchSemanticsNodes().size)
    }

    @Test fun fabyZnikajaPrzyKlawiaturzeAOdstepPodListaJestWiekszyNizKolumnaFabow() {
        assertEquals(true, FabZone.visible(false)); assertEquals(false, FabZone.visible(true))
        assert(FabZone.BOTTOM_SPACE_2.value >= 160f && FabZone.BOTTOM_SPACE_3.value >= FabZone.BOTTOM_SPACE_2.value)
        showProducts(emptyList())
        rule.onNodeWithTag("fab_zone").assertIsDisplayed()
    }

    @Test fun zakladkiHubaIPrzepisZeStanemSkladnikiDoSprawdzenia() {
        val tw = graph.product("Twaróg", 120.0, 18.0, 4.0, 3.0)
        runBlocking {
            graph.recipes.save(
                RecipeWrite(
                    "Bułki testowe", listOf(RecipeIngredient(tw.id, "Twaróg", 250.0, "250 g twarogu"), RecipeIngredient(null, "Sól", 2.0, "szczypta soli"), RecipeIngredient(null, "Nasiona", 30.0, "2 łyżki nasion")),
                    listOf("Rozgnieć twaróg.", "Piecz 25 minut."), prepMinutes = 30
                )
            )
        }
        rule.setContent { BioThemeSwitch(NewUiFlag(initial = true)) { ProductsHubScreen(products = { Text("ekran produktów") }, deps = graph.deps, newUi = true) } }
        rule.onNodeWithTag("hub_tabs").assertIsDisplayed()
        rule.onNodeWithText("ekran produktów").assertIsDisplayed()
        rule.onNodeWithTag("hub_tab_2").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Bułki testowe").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Bułki testowe").assertIsDisplayed()
        rule.onNodeWithTag("recipe_review_state").assertIsDisplayed()
        rule.onNodeWithText("2 składniki do sprawdzenia").assertIsDisplayed()
        rule.onNodeWithText("Przejrzyj składniki").assertIsDisplayed()
        rule.onNodeWithText("Gotuj").assertIsDisplayed()
        rule.onNodeWithTag("recipes_fab_toggle").assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("Importuj przepis z linku").assertIsDisplayed()
        rule.onNodeWithContentDescription("Dodaj nowy przepis ręcznie").assertIsDisplayed()
        rule.onNodeWithContentDescription("Importuj przepis z wklejonego tekstu").assertIsDisplayed()
    }

    private fun dish(id: Long, name: String, confirmed: Boolean = true, steps: List<String> = emptyList()) =
        DishCard(id, name, "jajka 100 g, twaróg 200 g", 300, 450, 40, 2, 20, steps, "", listOf("obiad"), DishOrigin.MANUAL, false, null, true, confirmed)

    @Test fun listaDanPokazujeKartyZZnacznikamiISekcje() {
        val cards = listOf(dish(1, "Omlet"), dish(2, "Gulasz", confirmed = false, steps = listOf("Gotuj.")))
        val sec = DishLibrary.sections(emptyList(), emptyList(), cards, filtering = false)
        rule.setContent {
            BioThemeSwitch(NewUiFlag(initial = true)) {
                NewDishesList(
                    message = null, onDismissMessage = {}, isEmpty = false, query = "", onQuery = {}, favoritesOnly = false, onFavorites = {}, maxMinutes = null, onMaxMinutes = {},
                    minProtein = null, onMinProtein = {}, sort = DishSort.RECENT, onSort = {}, sections = sec, shownCount = cards.size, onNew = { events += "nowe" },
                    card = { c -> com.bioos.ui.newui.NewDishCardView(c, {}, { events += "zjedzone:${c.name}" }, {}, {}, {}) }
                )
            }
        }
        rule.onNodeWithText("Moje dania").assertIsDisplayed()
        rule.onNodeWithText("Omlet").assertIsDisplayed()
        assertEquals("obie karty mają kcal z zapisanych sum", 2, rule.onAllNodesWithText("450 kcal").fetchSemanticsNodes().size)
        rule.onNodeWithText("wartości do potwierdzenia !").assertIsDisplayed()
        rule.onNodeWithText("z krokami").assertIsDisplayed()
        rule.onAllNodesWithText("Zjedzone").onFirst().performClick()
        rule.onNodeWithContentDescription("Dodaj nowe danie").performClick()
        assertEquals(listOf("zjedzone:Omlet", "nowe"), events)
    }
}
