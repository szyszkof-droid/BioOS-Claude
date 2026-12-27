package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.BioOsApp
import com.bioos.data.products.SaveResult
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.ui.dishes.DishUiDeps
import com.bioos.ui.dishes.FormLine
import com.bioos.ui.dishes.RecipeFormScreen
import com.bioos.ui.dishes.RecipeFormState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = BioOsApp::class, qualifiers = "w480dp-h2000dp-port-mdpi",
    shadows = [KitchenTestMasterKey::class, KitchenTestPreferences::class, NoWeeklyImport::class],
    instrumentedPackages = ["androidx.security.crypto", "com.bioos.data.products"])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecipePortionPreviewTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(android.content.ComponentName(app, ComponentActivity::class.java))
        }
    }).around(rule)

    private val total = "Razem: 500 kcal • B 16 g • T 12 g • W 82 g"
    private val portions = hasText("Porcje") and hasSetTextAction()

    private fun openForm(recipe: Boolean, count: String) {
        val app = rule.activity.application as BioOsApp
        val deps = DishUiDeps(app.dishLibrary, app.dishService, app.productRepository, app.recipeImport,
            app.recipeKitchen, app.recipeService, app.productCatalog, { app.configRepository },
            app.recipeLink, app.sharedRecipeText) { error("Nieoczekiwane przejście do Kuchni") }
        fun line(name: String, grams: String, nutrients: Nutrients100): FormLine {
            val card = ProductData(name = name, nutrients = nutrients, source = ProductSource.OWN)
            val result = runBlocking(Dispatchers.IO) { app.productRepository.save(card, true) }
            check(result is SaveResult.Saved)
            return FormLine(result.id, name, grams)
        }
        val state = RecipeFormState(editId = 1L, name = "Próba porcji", portions = count,
            recipe = recipe, recipeMode = recipe, steps = "Wymieszaj", lines = listOf(
                line("Mleko testowe", "200", Nutrients100(50.0, 3.0, 2.0, 5.0)),
                line("Płatki testowe", "100", Nutrients100(400.0, 10.0, 8.0, 72.0))
            ))
        rule.setContent { RecipeFormScreen(state, deps) { error("Nieoczekiwany zapis") } }
        rule.waitUntil(15000) { rule.onAllNodesWithText(total, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun change(count: String) {
        rule.onNode(portions).performTextReplacement(count)
        rule.onNode(portions).assertTextContains(count)
        rule.waitForIdle()
    }

    private fun expectPortion(kcal: Int, protein: Int) {
        rule.onNodeWithText(total, substring = true).assertTextContains(
            "na porcję: $kcal kcal, B $protein g", substring = true)
        rule.onNode(hasSetTextAction() and hasText("200")).assertExists()
        rule.onNode(hasSetTextAction() and hasText("100")).assertExists()
    }

    @Test fun changingRecipePortionsDividesTheSameIngredients() {
        openForm(recipe = true, count = "2")
        expectPortion(250, 8)
        change("4")
        expectPortion(125, 4)
        change("1")
        expectPortion(500, 16)
    }

    @Test fun blankAndRejectedCountsRemoveThePerServingValue() {
        openForm(recipe = false, count = "4")
        expectPortion(125, 4)
        for (invalid in listOf("", "0", "51")) {
            change(invalid)
            rule.onNodeWithText(total, substring = true).assertExists()
            rule.onNodeWithText("na porcję:", substring = true).assertDoesNotExist()
        }
        change("2")
        expectPortion(250, 8)
    }

    @Test fun addingPortionsToADishWithoutAnyRecalculatesThePreview() {
        openForm(recipe = false, count = "")
        rule.onNodeWithText("na porcję:", substring = true).assertDoesNotExist()
        change("5")
        expectPortion(100, 3)
    }
}
