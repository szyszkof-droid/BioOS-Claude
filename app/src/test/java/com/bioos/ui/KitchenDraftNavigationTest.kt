package com.bioos.ui

import com.bioos.TestLab
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.BioOsApp
import com.bioos.data.kitchen.KitchenEntry
import com.bioos.data.products.SaveResult
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.products.*
import com.bioos.domain.voice.SessionState
import com.bioos.domain.voice.SessionPhase
import com.bioos.ui.kitchen.KitchenLiveScreen
import com.bioos.ui.nav.NewTab
import com.bioos.ui.newui.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

// Robolectric does not provide AndroidKeyStore. This route only reads ordinary UI preferences.
@Implements(MasterKey.Builder::class, isInAndroidSdk = false)
class KitchenTestMasterKey {
    @Implementation fun build(): MasterKey = org.robolectric.shadow.api.Shadow.newInstanceOf(MasterKey::class.java)
}

@Implements(EncryptedSharedPreferences::class, isInAndroidSdk = false)
class KitchenTestPreferences {
    companion object {
        @JvmStatic @Implementation
        fun create(context: android.content.Context, name: String, key: MasterKey, keys: EncryptedSharedPreferences.PrefKeyEncryptionScheme,
                   values: EncryptedSharedPreferences.PrefValueEncryptionScheme): android.content.SharedPreferences =
            context.getSharedPreferences("kitchen-route-test", android.content.Context.MODE_PRIVATE)
    }
}

@RunWith(AndroidJUnit4::class)
@Config(application = BioOsApp::class, qualifiers = "w390dp-h844dp-port-mdpi", instrumentedPackages = ["androidx.security.crypto"],
    shadows = [KitchenTestMasterKey::class, KitchenTestPreferences::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KitchenDraftNavigationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun openDraft(withUnknown: Boolean = false) {
        val app = rule.activity.application as BioOsApp
        app.newUi.set(true)
        runBlocking(Dispatchers.IO) {
            val id = KitchenEntry.openNew(app.kitchenRepository, app.kitchenOpenRequest)
            val product = ProductData(name = "Skyr naturalny", nutrients = Nutrients100(62.0, 11.0, 0.2, 4.0), source = ProductSource.OWN)
            val saved = app.productRepository.save(product, true) as SaveResult.Saved
            val ingredients = buildList {
                add(IngredientRef(saved.id, product.name, 150.0))
                if (withUnknown) add(IngredientRef(null, "Sos domowy", 20.0))
            }
            app.kitchenRepository.saveDraft(id, KitchenDraft(ingredients = ingredients))
        }
        rule.setContent {
            BioThemeSwitch(app.newUi) {
                Scaffold(bottomBar = { BioNavigationBar(NewTab.KITCHEN, {}) }) { insets ->
                    Box(Modifier.padding(insets)) { KitchenLiveScreen(app) {} }
                }
            }
        }
        rule.waitUntil(15_000) { rule.onAllNodesWithTag("open_review").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun nextConversation(): Long {
        val app = rule.activity.application as BioOsApp
        return runBlocking(Dispatchers.IO) {
            val product = ProductData(name = "Kefir testowy", nutrients = Nutrients100(50.0, 3.0, 2.0, 5.0), source = ProductSource.OWN)
            val item = app.productRepository.save(product, true) as SaveResult.Saved
            val id = app.kitchenRepository.newConversation()
            app.kitchenRepository.saveDraft(id, KitchenDraft(name = "Drugi szkic", ingredients = listOf(IngredientRef(item.id, product.name, 250.0))))
            id
        }
    }

    private fun switchTo(id: Long) {
        val app = rule.activity.application as BioOsApp
        rule.runOnIdle { app.kitchenOpenRequest.value = id }
        rule.waitUntil(10_000) { app.kitchenOpenRequest.value == null }
        rule.waitForIdle()
    }

    @Test fun przejscieBezListyWczytujeSkladDrugiejRozmowy() {
        openDraft()
        switchTo(nextConversation())
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("open_review").fetchSemanticsNodes().isNotEmpty() }
        openReview()
        rule.onNodeWithTag("review_portion_kcal").assertTextEquals("125 kcal")
    }

    @Test fun niewyslanyTekstNiePrzechodziDoInnegoSzkicu() {
        openDraft()
        val field = rule.onNodeWithTag("kitchen_input")
        field.performTextInput("pierwszy składnik")
        field.assertTextContains("pierwszy składnik")
        switchTo(nextConversation())
        field.assert(hasSetTextAction() and !hasText("pierwszy składnik", substring = true))
        field.performTextInput("gruszka")
        field.assertTextContains("gruszka")
    }

    @Test fun ponowneOtwarcieTejSamejRozmowyNieKasujePola() {
        openDraft()
        val id = nextConversation()
        switchTo(id)
        val field = rule.onNodeWithTag("kitchen_input")
        field.performTextInput("sok z cytryny")
        switchTo(id)
        field.assertTextContains("sok z cytryny")
    }

    @Test fun nowaRozmowaMaWlasnyTrybWprowadzania() {
        openDraft()
        val gpt = com.bioos.BuildConfig.BUILD_TYPE == "gpt"
        if (gpt) {
            rule.onNodeWithText("Zapytaj AI").performClick()
            rule.waitForIdle()
            if (rule.onAllNodesWithText("Rozumiem").fetchSemanticsNodes().isNotEmpty()) rule.onNodeWithText("Rozumiem").performClick()
            rule.onNodeWithText("Pytanie do asystenta AI").assertExists()
        }
        switchTo(nextConversation())
        rule.onNodeWithText(if (gpt) "Produkt, np. serek wiejski" else "Napisz lub powiedz, co dodajesz…").assertExists()
    }

    private fun openReview() {
        rule.onNodeWithTag("open_review").performScrollTo().performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("new_review").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun nowySzkicChroniSkladnikiAPoWyczyszczeniuOtwieraPoleIPozwalaCofnac() {
        openDraft()
        val newDraft = rule.onNodeWithText("Nowy szkic", substring = false)
        newDraft.performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Zostaw").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Zostaw").performClick()
        rule.onNodeWithTag("open_review").assertExists()
        newDraft.performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Wyczyść szkic").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Wyczyść szkic").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("open_review").fetchSemanticsNodes().isEmpty() }
        newDraft.performScrollTo().performClick()
        val field = rule.onNodeWithTag("kitchen_input")
        field.assertIsFocused().performTextInput("jogurt")
        newDraft.performScrollTo().performClick()
        field.assertTextContains("jogurt")
        rule.onNodeWithText("Cofnij", substring = false).performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("open_review").fetchSemanticsNodes().isNotEmpty() }
        openReview()
        rule.onNodeWithTag("review_portion_kcal").assertTextEquals("93 kcal")
    }

    @Test fun wejscieGlosoweOtwieraPrzegladIZapisujeWybranaPorcje() {
        openDraft()
        rule.onNodeWithText("Start").assertIsDisplayed()
        capture("kuchnia-compose")
        openReview()
        rule.onNodeWithTag("review_portion_kcal").assertTextEquals("93 kcal")
        capture("kuchnia-przeglad")
        rule.onNodeWithTag("review_line_1").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("review_portion").performScrollTo().performTextReplacement("151")
        rule.onNodeWithTag("save_button").assertIsNotEnabled()
        rule.onNodeWithTag("review_portion").performTextReplacement("75")
        rule.onNodeWithTag("review_portion_kcal").assertTextEquals("47 kcal")
        rule.onNodeWithText("kolacja").performScrollTo().performClick()
        rule.onNodeWithTag("save_button").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Zapisano jako kolacja ✓").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("save_button").assertIsNotEnabled()
    }

    @Test fun nieznanySkladnikBlokujeZapisDoUsuniecia() {
        openDraft(withUnknown = true)
        openReview()
        rule.onNodeWithTag("review_status").assertTextEquals("! Do rozstrzygnięcia: 1")
        rule.onNodeWithTag("review_portion_kcal").assertTextEquals("93 kcal")
        rule.onNodeWithTag("save_button").assertIsNotEnabled()
        capture("kuchnia-przeglad-decyzja")
        rule.onNodeWithText("Usuń").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Zmienić szkic?").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Anuluj").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Zmienić szkic?").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithTag("review_status").assertTextEquals("! Do rozstrzygnięcia: 1")
        rule.onNodeWithTag("review_portion_kcal").assertTextEquals("93 kcal")
        rule.onNodeWithTag("save_button").assertIsNotEnabled()
        rule.onNodeWithText("Usuń").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Zmienić szkic?").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Zastosuj zmianę").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("✓ Wszystkie pozycje rozstrzygnięte").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("save_button").assertIsEnabled()
    }

    @Test fun aktywnyNasluchPokazujeKolejkeICzytelneLicznikiNaTelefonie() {
        rule.setContent {
            BioThemeSwitch(androidx.compose.runtime.remember { NewUiFlag(initial = true) }) {
                SessionStatusCard(SessionState(phase = SessionPhase.LISTENING, ready = true, processing = true),
                    windowSec = 15, sessionElapsedMs = 28_000, onStart = {}, onResume = {}, onWindow = {},
                    counters = KitchenCounters(4, 3, 1))
            }
        }
        rule.onNodeWithTag("session_processing").assertTextContains("1 wypowiedź", substring = true)
        rule.onNodeWithTag("session_time").assertTextEquals("sesja 00:28")
        val bottom = rule.onNodeWithTag("session_status").getUnclippedBoundsInRoot().bottom.value.toInt()
        capture("kuchnia-nasluch", bottom)
    }

    private fun capture(name: String, heightDp: Int? = null) {
        if (TestLab.current.option("BIOOS_KITCHEN_RENDER") != "1") return
        rule.runOnIdle {
            val view = rule.activity.findViewById<View>(android.R.id.content)
            val height = heightDp?.let { (it * view.resources.displayMetrics.density).toInt() } ?: view.height
            val image = Bitmap.createBitmap(view.width, height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            val file = File(TestLab.current.reports("ui"), "$name.png")
            file.parentFile?.mkdirs()
            file.toPath().let { java.nio.file.Files.newOutputStream(it, java.nio.file.StandardOpenOption.CREATE_NEW) }.use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
    }
}
