package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.BioOsApp
import com.bioos.data.products.SaveResult
import com.bioos.domain.products.*
import com.bioos.ui.nutrition.AiMealIngredientsDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Test okna nie inicjuje cyklicznego pobierania bazy produktów.
@org.robolectric.annotation.Implements(com.bioos.data.products.WeeklyOffWorker.Companion::class, isInAndroidSdk = false)
class NoWeeklyImport {
    @org.robolectric.annotation.Implementation
    fun schedule(context: android.content.Context) = Unit
}

@RunWith(AndroidJUnit4::class)
@Config(application = BioOsApp::class, qualifiers = "w420dp-h900dp-port-mdpi",
    shadows = [KitchenTestMasterKey::class, KitchenTestPreferences::class, NoWeeklyImport::class],
    instrumentedPackages = ["androidx.security.crypto", "com.bioos.data.products"])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Stage8DietDialogTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    // Tylko wariant Debug dołącza ui-test-manifest.
    @get:Rule val rules: org.junit.rules.RuleChain = org.junit.rules.RuleChain.outerRule(
        object : org.junit.rules.ExternalResource() {
            override fun before() {
                val app = org.robolectric.RuntimeEnvironment.getApplication()
                org.robolectric.Shadows.shadowOf(app.packageManager)
                    .addActivityIfNotPresent(android.content.ComponentName(app, ComponentActivity::class.java))
            }
        }
    ).around(rule)

    private fun awaitNode(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        rule.waitUntil(15000) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        return rule.onAllNodes(matcher).onFirst()
    }

    @Test fun changingProductKeepsEditedGrams() {
        val app = rule.activity.application as BioOsApp
        fun seed(name: String) = runBlocking(Dispatchers.IO) {
            val p = ProductData(name = name, nutrients = Nutrients100(60.0, 3.0, 4.0, 3.0), source = ProductSource.OWN)
            check(app.productRepository.save(p, true) is SaveResult.Saved)
        }
        seed("Jogurt")
        val profile = app.configRepository.config.value
        rule.setContent {
            AiMealIngredientsDialog(app, "2026-01-01", "Test", "200 g jogurtu", null,
                configRepo = app.configRepository, config = profile, aiBridge = app.aiBridge,
                onDismiss = {}, onSaved = { _, _ -> error("Nieoczekiwany zapis") }, autoMatchLocal = true)
        }
        awaitNode(hasSetTextAction() and hasText("200")).performTextReplacement("80")
        awaitNode(hasSetTextAction() and hasText("80"))
        seed("Jogurt waniliowy")
        rule.onNodeWithText("Zmień produkt").performScrollTo().performClick()
        awaitNode(hasText("Jogurt waniliowy", substring = true)).performClick()
        awaitNode(hasText("Zmień produkt"))
        rule.onNode(hasSetTextAction() and hasText("80")).assertExists()
        rule.onNodeWithText("Jogurt waniliowy", substring = true).assertExists()
    }

    @Test fun delayedSearchPreservesDeletionAndManualEdits() {
        val app = rule.activity.application as BioOsApp
        val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
        val resume = kotlinx.coroutines.CompletableDeferred<Unit>()
        val catalog = object : com.bioos.domain.kitchen.Kit.FakeCatalog() {
            override suspend fun all(): List<ProductData> {
                entered.complete(Unit)
                resume.await()
                return super.all()
            }
        }
        val profile = app.configRepository.config.value
        rule.setContent {
            AiMealIngredientsDialog(app, "2026-01-01", "Test", "120 g ryżu, 45 g majonezu, 10 g masła", null,
                configRepo = app.configRepository, config = profile, aiBridge = app.aiBridge,
                onDismiss = {}, onSaved = { _, _ -> error("Nieoczekiwany zapis") },
                autoMatchLocal = true, matchCatalog = catalog)
        }
        try {
            rule.waitUntil(15000) { entered.isCompleted }
            rule.onAllNodesWithContentDescription("Usuń składnik").onFirst().performClick()
            awaitNode(hasSetTextAction() and hasText("majonezu", substring = true)).performTextReplacement("75 g pasty")
            awaitNode(hasSetTextAction() and hasText("75 g pasty"))
        } finally { resume.complete(Unit) }
        awaitNode(hasText("Zmień produkt"))
        rule.onNode(hasSetTextAction() and hasText("75 g pasty")).assertExists()
        rule.onNode(hasSetTextAction() and hasText("120")).assertDoesNotExist()
        rule.onAllNodesWithContentDescription("Usuń składnik").assertCountEquals(2)
        rule.onNode(hasSetTextAction() and hasText("10")).assertExists()
    }

    @Test fun removingPrefixThenRematchingRequiresAnExplicitProductChoice() {
        val app = rule.activity.application as BioOsApp
        runBlocking(Dispatchers.IO) {
            val p = ProductData(name = "Ryż", nutrients = Nutrients100(365.0, 7.0, 1.0, 77.0), source = ProductSource.OWN)
            check(app.productRepository.save(p, true) is SaveResult.Saved)
        }
        val profile = app.configRepository.config.value
        rule.setContent {
            AiMealIngredientsDialog(app, "2026-01-03", "Test", "west 100 g ryżu", null,
                configRepo = app.configRepository, config = profile, aiBridge = app.aiBridge,
                onDismiss = {}, onSaved = { _, _ -> error("Nieoczekiwany zapis") }, autoMatchLocal = true)
        }
        val locked = hasText("Potwierdź składnik lub go usuń")
        awaitNode(locked).assertIsNotEnabled()
        rule.onAllNodesWithContentDescription("Usuń składnik").onFirst().performClick()
        awaitNode(hasText("Dopasuj ponownie")).performScrollTo().performClick()
        awaitNode(locked).assertIsNotEnabled()
        rule.onNodeWithText("Zmień produkt").assertDoesNotExist()
        awaitNode(hasText("Ryż") and hasClickAction()).performScrollTo().performClick()
        awaitNode(hasText("Dodaj z bazy do dziennika", substring = true)).assertIsEnabled()
        rule.onNode(hasSetTextAction() and hasText("100")).assertExists()
        runBlocking(Dispatchers.IO) {
            check(app.database.bioDao().getNutritionBetween("2026-01-03", "2026-01-03").isEmpty())
        }
    }
}
