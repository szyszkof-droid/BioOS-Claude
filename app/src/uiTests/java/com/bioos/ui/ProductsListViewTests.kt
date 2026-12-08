package com.bioos.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.products.ProductsUiState
import com.bioos.data.products.ProductsViewModel
import com.bioos.domain.products.ProductData
import com.bioos.ui.products.ProductsListView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Charakterystyka widoku listy ekranu „Produkty” wydzielonego w 2d0 (stary układ): teksty kart, „Pokaż wszystkie”, przyciski i zdarzenia. */
@RunWith(AndroidJUnit4::class)
class ProductsListViewTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val graph = TestGraph(ApplicationProvider.getApplicationContext<Context>())
    @After fun tearDown() { runCatching { rule.waitForIdle() }; graph.close() }

    private val events = mutableListOf<String>()

    private fun show(items: List<ProductData>, query: String = "", dishLog: Boolean = false, shown: List<ProductData> = items) = rule.setContent {
        val vm = ViewModelProvider(rule.activity, ProductsViewModel.Factory(graph.products, null, null, null))[ProductsViewModel::class.java]
        ProductsListView(
            ui = ProductsUiState(all = items, shown = shown, query = query), vm = vm, community = null, canLogPortions = dishLog, queryFocus = FocusRequester(),
            onScan = { events += "scan" }, onPhotos = { events += "photos:${it.barcode ?: it.name ?: ""}" }, onToDelete = { events += "delete:${it.displayName}" },
            onLogTarget = { events += "log:${it.displayName}" }, onShowAll = { events += "all" }
        )
    }

    private fun scrollTo(text: String) { rule.onNode(hasScrollAction()).performScrollToNode(hasText(text, substring = true)) }

    @Test fun pustaListaPokazujeNaglowekPrzyciskiIKomunikat() {
        show(emptyList())
        rule.onNodeWithText("Produkty").assertIsDisplayed()
        rule.onNodeWithText("Szukaj").assertIsDisplayed(); rule.onNodeWithText("Skanuj").assertIsDisplayed(); rule.onNodeWithText("Dodaj ze zdjęć").assertIsDisplayed()
        rule.onNodeWithText("Nie masz jeszcze produktów. Dodaj pierwszy z etykiety albo zeskanuj kod kreskowy.").assertIsDisplayed()
    }

    @Test fun kartaProduktuMaLiczbyNa100gZrodloIAkcje() {
        show(listOf(graph.product("Twaróg", 120.0, 18.0, 4.0, 3.0)))
        scrollTo("Twaróg")
        rule.onNodeWithText("Twaróg").assertIsDisplayed()
        rule.onNodeWithText("120 kcal • B 18 g • T 4 g • W 3 g", substring = true).assertIsDisplayed()
        rule.onNodeWithText("(na 100 g)", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Źródło: ", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Edytuj").assertIsDisplayed(); rule.onNodeWithText("Usuń").assertIsDisplayed()
    }

    @Test fun poNiePustejListePokazujeSiePierwszePiecIPrzyciskWszystkie() {
        val items = (1..7).map { graph.product("Produkt $it", 100.0 + it) }
        show(items)
        scrollTo("Pokaż wszystkie")
        rule.onNodeWithText("Pokaż wszystkie (7)").assertIsDisplayed().performClick()
        assertEquals(listOf("all"), events)
        assertEquals("poza podglądem 5 pozycji nie ma kart 6 i 7", 0, rule.onAllNodesWithText("Produkt 7").fetchSemanticsNodes().size)
    }

    @Test fun zdarzeniaSkanuIZdjecIUsuniecia() {
        show(listOf(graph.product("Mleko", 60.0)))
        rule.onNodeWithText("Skanuj").performClick()
        rule.onNodeWithText("Dodaj ze zdjęć").performClick()
        scrollTo("Usuń"); rule.onNodeWithText("Usuń").performClick()
        assertEquals(listOf("scan", "photos:", "delete:Mleko"), events)
    }

    @Test fun nicNiePasujeDoZapytania() {
        show(listOf(graph.product("Mleko", 60.0)), query = "xyz", shown = emptyList())
        rule.onNodeWithText("Nic nie pasuje do „xyz”.").assertIsDisplayed()
    }
}
