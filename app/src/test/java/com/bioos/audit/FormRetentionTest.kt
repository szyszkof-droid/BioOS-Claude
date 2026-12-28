package com.bioos.audit

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.BioOsApp
import com.bioos.ui.KitchenTestMasterKey
import com.bioos.ui.KitchenTestPreferences
import com.bioos.ui.NoWeeklyImport
import com.bioos.ui.dishes.DishUiDeps
import com.bioos.ui.dishes.RecipeFormScreen
import com.bioos.ui.dishes.RecipeFormState
import com.bioos.ui.newui.MultiProductPhotoView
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
class FormRetentionTest {
    private val ui = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }).around(ui)

    private fun recipe(saved: Boolean = false): StateRestorationTester {
        val app = ui.activity.application as BioOsApp
        val deps = DishUiDeps(app.dishLibrary, app.dishService, app.productRepository, app.recipeImport,
            app.recipeKitchen, app.recipeService, app.productCatalog, { app.configRepository },
            app.recipeLink, app.sharedRecipeText) { error("Nieoczekiwane przejście") }
        val state = RecipeFormState.emptyRecipe().copy(name = "Pierogi", editId = if (saved) 73L else null)
        return StateRestorationTester(ui).apply {
            setContent { RecipeFormScreen(state, deps) { error("Nieoczekiwany zapis") } }
        }
    }

    private fun photos(): StateRestorationTester {
        val app = ui.activity.application as BioOsApp
        return StateRestorationTester(ui).apply {
            setContent {
                MaterialTheme {
                    MultiProductPhotoView(app.multiProductPhotoService, { _, _ -> error("Nieoczekiwana analiza") })
                }
            }
        }
    }

    private fun set(label: String, value: String) {
        ui.onNode(hasText(label) and hasSetTextAction()).performTextReplacement(value)
        ui.onNode(hasText(value) and hasSetTextAction()).assertExists()
    }

    @Test fun recipeNamePersists() {
        val state = recipe()
        set("Nazwa", "Kluski z jagodami")
        state.emulateSavedInstanceStateRestore()
        ui.onNodeWithText("Kluski z jagodami").assertExists()
    }

    @Test fun existingRecipeHasUnsavedPortionsAndTime() {
        val state = recipe(saved = true)
        set("Porcje", "6")
        set("Czas (min)", "41")
        state.emulateSavedInstanceStateRestore()
        ui.onNodeWithText("6").assertExists()
        ui.onNodeWithText("41").assertExists()
        ui.onNodeWithText("Pierogi").assertExists()
    }

    @Test fun untouchedRecipe() {
        recipe().emulateSavedInstanceStateRestore()
        ui.onNodeWithText("Pierogi").assertExists()
    }

    @Test fun manualRowWithNameAfterRecreation() {
        val state = photos()
        ui.onNodeWithText("+ Dopisz pozycję ręcznie").performClick()
        set("Nazwa produktu", "Płatki jaglane")
        state.emulateSavedInstanceStateRestore()
        ui.onNode(hasText("Płatki jaglane") and hasSetTextAction()).assertExists()
    }

    @Test fun manualRowWithGramsAfterRecreation() {
        val state = photos()
        ui.onNodeWithText("+ Dopisz pozycję ręcznie").performClick()
        set("Gramy", "56")
        state.emulateSavedInstanceStateRestore()
        ui.onNodeWithText("56").assertExists()
    }

    @Test fun hintPersistsWithoutReanalysis() {
        val state = photos()
        ui.onNodeWithTag("multi_photo_hint").performTextReplacement("do kanapek")
        state.emulateSavedInstanceStateRestore()
        ui.onNodeWithText("do kanapek").assertExists()
    }
}
