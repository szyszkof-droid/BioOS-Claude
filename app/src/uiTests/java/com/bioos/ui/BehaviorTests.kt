package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.products.ProductsViewModel
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.modules.nutrition.DeletedLogBar
import com.bioos.modules.nutrition.DiaryUndo
import com.bioos.ui.dishes.LinkRecipeScreen
import com.bioos.ui.products.ProductEditorScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Zachowania ekranów sprawdzane na JVM (Robolectric) i na telefonie, na bazie Room W PAMIĘCI:
 *  (k) akcja IME („Przejdź”/Enter) w imporcie linku pobiera stronę bez klikania „Pobierz”,
 *  (l) „Cofnij” po usunięciu wpisu z dziennika przywraca wpis (ten sam id i wartości),
 *  (j) „Przelicz na 100 g” w edytorze produktu w porcjach to tylko podgląd — zapis dopiero po „Zapisz produkt”.
 * Uwaga: Robolectric nie ma prawdziwej klawiatury — [performImeAction] wywołuje akcję IME pola tak, jak robi to klawisz „Przejdź”.
 */
@RunWith(AndroidJUnit4::class)
class BehaviorTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    // ---------- (k) Enter / akcja IME w imporcie linku ----------

    @Test fun akcjaIMEWPolaLinkuPobieraStroneBezKlikaniaPrzycisku() {
        val page = "<html><body><article><p>Ta strona jest zwykłym artykułem bez znaczników przepisu schema.org, więc import musi zapytać o zgodę na wysłanie tekstu do AI. Poniżej kilka zdań, które mają zapewnić odpowiednią długość tekstu strony do analizy: mieszamy składniki, dodajemy wodę, odstawiamy na kwadrans, pieczemy w piekarniku nagrzanym do dwustu stopni i podajemy ciepłe z masłem oraz dżemem.</p></article></body></html>"
        val graph = TestGraph(context, pages = mapOf("https://example.pl/przepis" to page))
        rule.setContent { LinkRecipeScreen(graph.deps, "", onDraft = {}, onBack = {}) }
        rule.withTree {
            rule.onNodeWithText("Adres strony (https://…)").performTextInput("https://example.pl/przepis")
            rule.onNodeWithText("Adres strony (https://…)").performImeAction()                 // bez dotykania „Pobierz przepis”
            rule.waitUntil(5_000) { rule.onAllNodes(hasText("Wyślij tekst do AI", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Wyślij tekst do AI").performScrollTo().assertIsDisplayed()
        }
        graph.close()
    }

    @Test fun akcjaIMEPrzyPustymAdresieNicNieRobi() {
        val graph = TestGraph(context)
        rule.setContent { LinkRecipeScreen(graph.deps, "", onDraft = {}, onBack = {}) }
        rule.onNodeWithText("Adres strony (https://…)").performImeAction()
        rule.waitForIdle()
        assertTrue(rule.onAllNodes(hasText("Wyślij tekst do AI", substring = true)).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText("Pobierz przepis").assertIsDisplayed()                              // nie utknęło w „Pobieram…”
        graph.close()
    }

    // ---------- (l) „Cofnij” po usunięciu wpisu z dziennika ----------

    @Test fun cofnijPrzywracaUsunietyWpisZDziennika() {
        val graph = TestGraph(context)
        val dao = graph.db.bioDao()
        val id = runBlocking { dao.insertNutritionLog(NutritionLogEntity(dayKey = "2026-11-20", timestampMs = 123_000L, mealDescription = "[TEST] jogurt", calories = 61, proteinG = 4, fatG = 3, carbsG = 5)) }
        var removed by mutableStateOf<NutritionLogEntity?>(null)
        rule.setContent { removed?.let { r -> DeletedLogBar(r, onUndo = { runBlocking { DiaryUndo.restore(dao, r) }; removed = null }) } ?: Text("brak paska") }

        removed = runBlocking { DiaryUndo.delete(dao, id) }                                   // to robi kosz przy wpisie
        rule.waitForIdle()
        assertNull("wpis usunięty", runBlocking { dao.getNutritionLog(id) })
        rule.onNodeWithText("Usunięto wpis: [TEST] jogurt").assertIsDisplayed()
        rule.onNodeWithText("Cofnij").performClick()
        rule.waitForIdle()
        val back = runBlocking { dao.getNutritionLog(id) }
        assertNotNull("wpis wrócił", back)
        assertEquals(id, back!!.id); assertEquals(123_000L, back.timestampMs); assertEquals(61, back.calories); assertEquals("[TEST] jogurt", back.mealDescription)
        rule.onNodeWithText("brak paska").assertIsDisplayed()                                  // pasek znika po cofnięciu
        graph.close()
    }

    // ---------- (j) „Przelicz na 100 g” = podgląd, zapis dopiero po „Zapisz produkt” ----------

    /** Magazyn produktów w pamięci (bez Room): zapis jest natychmiastowy i deterministyczny w testach interfejsu. */
    private class MemStore : com.bioos.data.products.ProductStore {
        val rows = linkedMapOf<Long, ProductData>(); var next = 1L
        override fun observeAll() = kotlinx.coroutines.flow.MutableStateFlow(rows.values.toList())
        override suspend fun byBarcode(code: String) = rows.values.firstOrNull { it.barcode == code }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun insert(product: ProductData, nowMs: Long): Long { val id = next++; rows[id] = product.copy(id = id); return id }
        override suspend fun update(product: ProductData, nowMs: Long) { rows[product.id] = product }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    private fun portionProduct(store: MemStore): Long = runBlocking {
        store.insert(
            ProductData(0, "suple", "Animal flex", null, emptyList(), Nutrients100(9.0, 0.0, 1.0, 0.0), ProductSource.LABEL, confirmed = true, portionBased = true, portionLabel = "1 packet"),
            System.currentTimeMillis()
        )
    }

    private fun showEditor(vm: ProductsViewModel) {
        rule.setContent {
            val ui by vm.state.collectAsState()
            ui.editor?.let { ProductEditorScreen(vm, it) { error("konfiguracja niedostępna w testach") } }
        }
    }

    @Test fun przeliczNa100gToPodgladZapisDopieroPoZapisz() {
        val store = MemStore()
        val id = portionProduct(store)
        val vm = ProductsViewModel(com.bioos.data.products.ProductRepository(store, { Result.failure(IllegalStateException("bez sieci")) }))
        showEditor(vm)
        rule.runOnIdle { vm.editById(id) }
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Edycja produktu")).fetchSemanticsNodes().isNotEmpty() }
        rule.withTree {
            rule.onNodeWithText("Waga porcji (g) — tylko do przeliczenia na 100 g").performScrollTo().performTextInput("20")
            rule.onNodeWithText("Przelicz na 100 g (podgląd)").performScrollTo().performClick()
            rule.waitUntil(5_000) { rule.onAllNodes(hasText("PODGLĄD", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        }
        // podgląd: pola na 100 g, baza nietknięta
        assertTrue("w bazie nadal produkt w porcjach", store.rows[id]!!.portionBased)
        assertEquals(9.0, store.rows[id]!!.nutrients.kcal, 1e-9)
        rule.onNodeWithText("Cofnij podgląd (wróć do wartości na porcję)").performScrollTo().assertIsDisplayed()

        // „Zapisz produkt” bez potwierdzenia jest zablokowany; po potwierdzeniu zapisuje przeliczenie
        rule.runOnIdle { vm.save() }                                                            // „Zapisz” bez potwierdzenia: błąd, baza nietknięta
        rule.waitForIdle()
        assertTrue("bez potwierdzenia zapis zablokowany", store.rows[id]!!.portionBased)
        assertTrue(vm.state.value.editor!!.errors.isNotEmpty())
        rule.runOnIdle { vm.setConfirmed(true) }
        rule.waitForIdle()                                                                       // przycisk „Zapisz produkt” staje się aktywny po rekompozycji
        rule.withTree { rule.onNodeWithText("Zapisz produkt").performScrollTo().assertIsEnabled().performClick() }
        rule.waitForIdle()
        try { rule.waitUntil(5_000) { vm.state.value.editor == null }; rule.waitUntil(5_000) { !store.rows[id]!!.portionBased } }
        catch (e: Throwable) { throw AssertionError("zapis przeliczenia nie nastąpił; stan edytora: ${vm.state.value.editor?.errors} confirmed=${vm.state.value.editor?.confirmed} preview=${vm.state.value.editor?.preview != null} msg=${vm.state.value.message} db=${store.rows[id]?.let { "porcje=${it.portionBased} kcal=${it.nutrients.kcal}" }}", e) }
        val saved = store.rows[id]!!
        assertFalse(saved.portionBased); assertEquals(45.0, saved.nutrients.kcal, 1e-6)
    }

    @Test fun cofnieciePodgladuNieZmieniaBazy() {
        val store = MemStore()
        val id = portionProduct(store)
        val vm = ProductsViewModel(com.bioos.data.products.ProductRepository(store, { Result.failure(IllegalStateException("bez sieci")) }))
        showEditor(vm)
        rule.runOnIdle { vm.editById(id) }
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Edycja produktu")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Waga porcji (g) — tylko do przeliczenia na 100 g").performScrollTo().performTextInput("20")
        rule.onNodeWithText("Przelicz na 100 g (podgląd)").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("PODGLĄD", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Cofnij podgląd (wróć do wartości na porcję)").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("PODGLĄD", substring = true)).fetchSemanticsNodes().isEmpty() }
        assertTrue(store.rows[id]!!.portionBased)
    }
}
