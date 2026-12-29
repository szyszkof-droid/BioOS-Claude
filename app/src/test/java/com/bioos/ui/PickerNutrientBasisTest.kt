package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.products.ProductPickerController
import com.bioos.domain.kitchen.ProductCatalog
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.ui.products.ProductPickerBar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PickerNutrientBasisTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val scope = CoroutineScope(Dispatchers.Default)

    @After fun close() = scope.cancel()

    private fun verify(label: String?, mass: Double?, expected: String, forbidden: String) {
        val product = ProductData(
            7, "Kakao", null, null, emptyList(), Nutrients100(43.0, 1.0, 2.0, 5.0),
            ProductSource.OWN, true, pieceWeightG = mass,
            portionBased = label != null, portionLabel = label
        )
        val catalog = object : ProductCatalog {
            override suspend fun all() = listOf(product)
            override suspend fun setPieceWeight(id: Long, grams: Double) = error("Nieoczekiwana zmiana masy")
            override suspend fun adopt(product: ProductData) = error("Nieoczekiwany zapis")
        }
        val controller = ProductPickerController(catalog, scope)
        var picked: ProductData? = null
        rule.setContent {
            var query by remember { mutableStateOf("") }
            ProductPickerBar(
                controller, repo = null, query = query, onQueryChange = { query = it },
                onPicked = { picked = it }, onClose = controller::close, onScan = {},
                onPhotos = {}, onNew = {}, adoptOnPick = false
            )
        }
        rule.runOnIdle { controller.open("Napój") }
        rule.withTree {
            rule.onNodeWithText("Szukaj produktu").performTextInput("kaka")
            rule.waitUntil(5_000) {
                rule.onAllNodes(hasText("43 kcal", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText(expected, substring = true).assertIsDisplayed()
            rule.onNodeWithText(forbidden, substring = true).assertDoesNotExist()
            rule.onNodeWithText("Kakao").performClick()
            rule.waitUntil(5_000) { picked != null }
        }
        assertEquals(product, picked)
    }

    @Test fun portionWithoutMass() = verify("1 saszetka", null, "43 kcal na porcję • 1 saszetka", "kcal/100 g")
    @Test fun portionWithMass() = verify("1 kubek", 230.0, "43 kcal na porcję • 1 kubek", "kcal/100 g")
    @Test fun weighedProductWithPiece() = verify(null, 60.0, "43 kcal/100 g", "kcal na porcję")
    @Test fun portionWithoutLabel() = verify(" ", null, "43 kcal na porcję", "kcal/100 g")
}
