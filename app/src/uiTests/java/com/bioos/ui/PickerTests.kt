package com.bioos.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.products.ProductPickerController
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.ui.dishes.FormLine
import com.bioos.ui.dishes.FormLines
import com.bioos.ui.products.ProductPickerBar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Atrapa katalogu produktów (bez bazy i sieci). */
private class FakeCatalog(val items: List<ProductData>) : ProductCatalog {
    override suspend fun all() = items
    override suspend fun setPieceWeight(id: Long, grams: Double) = Result.failure<ProductData>(UnsupportedOperationException())
    override suspend fun adopt(product: ProductData): ProductData? = product
}

private fun prod(id: Long, name: String, kcal: Double = 100.0) = ProductData(id, name, null, null, emptyList(), Nutrients100(kcal, 5.0, 2.0, 10.0), ProductSource.OWN, true)

/** Pasek wyboru produktu: otwarcie z etykietą „Edytujesz”, wyniki, wybór zachowujący ilość, ikony ≥ 48 dp i układ w niskim oknie (jak nad klawiaturą). */
@RunWith(AndroidJUnit4::class)
class PickerTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun controller(items: List<ProductData>) = ProductPickerController(FakeCatalog(items), CoroutineScope(Dispatchers.Default))

    @Test fun otwarcieWyszukanieWyborIZamkniecie() {
        val c = controller(listOf(prod(1, "Ryż biały"), prod(2, "Ryż brązowy"), prod(3, "Mleko")))
        var picked: ProductData? = null
        var closed = false
        rule.setContent {
            var q by remember { mutableStateOf("") }
            ProductPickerBar(c, repo = null, query = q, onQueryChange = { q = it }, onPicked = { picked = it }, onClose = { closed = true; c.close() }, onScan = {}, onPhotos = {}, onNew = {})
        }
        rule.runOnIdle { c.open("Ryż 100 g") }
        rule.withTree {
        rule.onNodeWithText("Edytujesz: Ryż 100 g").assertIsDisplayed()
        rule.onNodeWithText("Szukaj produktu").performTextInput("ryz")
        rule.waitUntil(5_000) { rule.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasScrollToIndexAction()).assertHeightIsAtLeast(48.dp).performScrollToNode(hasText("Ryż brązowy"))
        rule.onNodeWithText("Ryż brązowy").performClick()
        rule.waitUntil(5_000) { picked != null }
        }
        assertEquals("Ryż brązowy", picked!!.name)
        // po wyborze ILOŚĆ składnika zostaje (podstawienie rusza tylko produkt)
        val line = FormLine(null, "ryżu", "180", measure = "1 szklanka ryżu", optional = true, included = false)
        val after = FormLines.withProduct(line, picked!!)
        assertEquals("180", after.grams); assertEquals("1 szklanka ryżu", after.measure); assertEquals(2L, after.productId)
    }

    @Test fun ikonyMajaPolaDotykoweCoNajmniej48dpIKrzyzykZamyka() {
        val c = controller(listOf(prod(1, "Ryż")))
        var closed = false
        rule.setContent { ProductPickerBar(c, repo = null, query = "", onQueryChange = {}, onPicked = {}, onClose = { closed = true; c.close() }, onScan = {}, onPhotos = {}, onNew = {}) }
        rule.runOnIdle { c.open("Twaróg") }
        listOf("Aparat: skan kodu albo zdjęcia etykiety", "Dodaj jako nowy produkt", "Szacunek AI dla wpisanej nazwy", "Zamknij wybór produktu").forEach {
            rule.onNodeWithContentDescription(it).assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
        rule.onNodeWithContentDescription("Zamknij wybór produktu").performClick()
        assert(closed)
    }

    @Test fun wNiskimOknieZDuzaListaPoleIIkonyZostajaWidoczne() {
        // 60 wyników i okno 360 dp: wcześniej lista zjadała całe miejsce, a pole i ikony wychodziły poza ekran
        val c = controller((1..60).map { prod(it.toLong(), "Ryż odmiana $it") })
        rule.setContent {
            Column(Modifier.height(360.dp).fillMaxWidth().consumeWindowInsets(WindowInsets.ime)) {
                Box(Modifier.weight(1f)) { Text("treść ekranu") }
                var q by remember { mutableStateOf("") }
                ProductPickerBar(c, repo = null, query = q, onQueryChange = { q = it }, onPicked = {}, onClose = {}, onScan = {}, onPhotos = {}, onNew = {})
                Box(Modifier.height(72.dp)) { OutlinedTextField("", {}, label = { Text("Napisz lub powiedz…") }) }      // pole wiadomości pod paskiem (Kuchnia)
            }
        }
        rule.runOnIdle { c.open("Ryż") }
        rule.onNodeWithText("Szukaj produktu").performTextInput("ryz")
        rule.waitUntil(5_000) { rule.onAllNodes(androidx.compose.ui.test.hasText("Ryż odmiana", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Szukaj produktu").assertIsDisplayed()
        rule.onNodeWithContentDescription("Szacunek AI dla wpisanej nazwy").assertIsDisplayed()
        rule.onNodeWithContentDescription("Zamknij wybór produktu").assertIsDisplayed()
        rule.onNodeWithText("Napisz lub powiedz…").assertIsDisplayed()
    }

    @Test fun usuwanieJednegoChipsaPrzyWieluProduktachZIdZeroUsuwaTylkoTenJeden() {
        val c = controller(emptyList())
        val initial = listOf(
            ProductData(0L, "Twaróg półtłusty", "Piątnica", "59001", emptyList(), Nutrients100(100.0, 18.0, 3.0, 3.0), ProductSource.OFF, false),
            ProductData(0L, "Masło ekstra 82%", "Mlekovita", "59002", emptyList(), Nutrients100(740.0, 0.7, 82.0, 0.7), ProductSource.OFF, false),
            ProductData(0L, "Chleb wiejski", "Mister", "59003", emptyList(), Nutrients100(250.0, 7.0, 2.0, 50.0), ProductSource.OFF, false),
            ProductData(0L, "Tomatoes, red, ripe, raw, year round average", null, null, listOf("pomidor"), Nutrients100(18.0, 0.9, 0.2, 3.9), ProductSource.USDA, true, polishLabel = "Pomidor, surowy"),
            ProductData(0L, "Cucumber, with peel, raw", null, null, listOf("ogórek"), Nutrients100(15.0, 0.7, 0.1, 3.6), ProductSource.USDA, true, polishLabel = "Ogórek ze skórką, surowy")
        )
        val selected = mutableStateOf(initial)
        rule.setContent {
            ProductPickerBar(
                controller = c,
                repo = null,
                query = "",
                onQueryChange = {},
                onPicked = {},
                onClose = {},
                expanded = true,
                onQuickAdd = { p ->
                    selected.value = selected.value.filterNot { com.bioos.ui.newui.isSameBatchProduct(it, p) }
                },
                selectedProducts = selected.value,
                onProceedSelected = {},
                adoptOnPick = false
            )
        }
        rule.runOnIdle { c.open("Szukaj produktu") }
        rule.onNodeWithText("Wybrano (5)").assertIsDisplayed()
        // Etap 17: chipy wybranych są domyślnie zwinięte (więcej miejsca na wyniki); rozwija je stuknięcie w „Wybrano (N)”.
        rule.onAllNodesWithText("Chleb wiejski (Mister) ×").assertCountEquals(0)
        rule.onNodeWithTag("picker_selected_toggle").performClick()
        rule.onNodeWithText("Chleb wiejski (Mister) ×").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(4, selected.value.size)
        assert(selected.value.any { it.displayName == "Pomidor, surowy" })
        assert(selected.value.any { it.displayName == "Ogórek ze skórką, surowy" })
        assert(selected.value.none { it.name == "Chleb wiejski" })
        rule.onNodeWithText("Wybrano (4)").assertIsDisplayed()
    }
}
