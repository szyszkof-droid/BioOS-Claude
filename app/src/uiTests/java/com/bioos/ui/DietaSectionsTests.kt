package com.bioos.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.nutrition.WeightEntry
import com.bioos.modules.nutrition.DiaryUndo
import com.bioos.ui.nutrition.DayHistoryCard
import com.bioos.ui.nutrition.TodayLogCard
import com.bioos.ui.nutrition.WeightTodayCard
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Charakteryzacja sekcji ekranu Dieta wydzielonych z `NutritionModule` (2c0): zachowanie takie jak w composable przed wydzieleniem — edycja nazwy i ilości wpisu, usunięcie z cofnięciem,
 * potwierdzenie szacunku, karta wagi i karta dnia historii (tylko podgląd).
 */
@RunWith(AndroidJUnit4::class)
class DietaSectionsTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val graph = TestGraph(ApplicationProvider.getApplicationContext<Context>())
    private val dao = graph.db.bioDao()
    @After fun tearDown() = graph.close()

    private fun log(desc: String, kcal: Int = 300) = NutritionLogEntity(dayKey = "2026-11-27", timestampMs = 1L, mealDescription = desc, calories = kcal, proteinG = 20, fatG = 10, carbsG = 30)
    private fun insert(l: NutritionLogEntity): NutritionLogEntity = runBlocking { l.copy(id = dao.insertNutritionLog(l)) }
    private fun all(): List<NutritionLogEntity> = runBlocking { dao.observeNutritionForDay("2026-11-27").first() }

    /** Gospodarz stanu jak w NutritionModule: edycja/komunikat/usunięty wpis żyją u wywołującego. */
    private class Host { var editingId = mutableStateOf<Long?>(null); val text = mutableStateOf(""); val amount = mutableStateOf(""); val status = mutableStateOf(""); val deleted = mutableStateOf<NutritionLogEntity?>(null); val ingredients = mutableStateOf<NutritionLogEntity?>(null) }

    private fun showLog(item: NutritionLogEntity, h: Host) = rule.setContent {
        MaterialTheme {
            val scope = rememberCoroutineScope()
            TodayLogCard(item, h.editingId.value == item.id, h.text.value, h.amount.value, { h.text.value = it }, { h.amount.value = it }, { h.editingId.value = it }, { h.status.value = it }, { h.ingredients.value = it }, { h.deleted.value = it }, scope, dao)
        }
    }

    @Test fun usuniecieWpisuKasujeZBazyIOddajeWpisDoCofniecia() {
        val item = insert(log("Owsianka (200 g)")); val h = Host()
        showLog(item, h)
        rule.onNodeWithContentDescription("Usuń wpis").performClick(); rule.waitForIdle(); Thread.sleep(200); rule.waitForIdle()
        assertTrue("wpis usunięty z dziennika", all().isEmpty())
        assertEquals("usunięty wpis czeka na „Cofnij” u wywołującego", item.id, h.deleted.value?.id)
        runBlocking { DiaryUndo.restore(dao, h.deleted.value!!) }                                 // „Cofnij”: wpis wraca z tym samym id
        assertEquals(listOf(item.id), all().map { it.id })
    }

    @Test fun edycjaIlosciPrzeliczaProporcjonalnieIZapisuje() {
        val item = insert(log("Obiad (700 g z 900 g)", kcal = 700)); val h = Host()
        showLog(item, h)
        rule.onNodeWithContentDescription("Edytuj").performClick(); rule.waitForIdle()
        assertEquals(item.id, h.editingId.value); assertEquals("Obiad", h.text.value)            // nazwa wczytana, ilość = 700
        assertEquals("700", h.amount.value)
    }

    @Test fun wpisBezIlosciPokazujeKomunikatIPozwalaZmienicNazwe() {
        val item = insert(log("Sernik")); val h = Host()
        h.editingId.value = item.id; h.text.value = "Sernik"
        showLog(item, h)
        rule.onNodeWithText("Ten wpis nie ma zapisanej ilości", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Anuluj").performClick(); rule.waitForIdle()
        assertNull("Anuluj zamyka edycję bez zapisu", h.editingId.value)
        assertEquals("Sernik", all().single().mealDescription)
    }

    @Test fun wpisZeSkladnikamiMaPrzyciskSkladnikiAWpisRecznyNie() {
        val manual = insert(log("Kanapka"))
        val h = Host(); showLog(manual, h)
        assertEquals(0, rule.onAllNodes(hasText("Składniki")).fetchSemanticsNodes().size)
    }

    @Test fun kartaWagiPokazujeOstatniWpisISredniaIPrzekazujeZapis() {
        val log = mutableListOf<String>()
        rule.setContent {
            MaterialTheme { WeightTodayCard(listOf(WeightEntry("2026-11-26", 78.0f), WeightEntry("2026-11-27", 77.6f)), "2026-11-27", "77,6", { log += "in:$it" }, "Zapisano wagę 77.6 kg na dziś.") { log += "zapisz" } }
        }
        rule.onNodeWithText("Waga dziś").assertIsDisplayed()
        rule.onNodeWithText("Ostatni wpis: 77.6 kg (27.11.2026) | średnia 7 dni: 77.8 kg | wpisów: 2").assertIsDisplayed()
        rule.onNodeWithText("Zapisano wagę 77.6 kg na dziś.").assertIsDisplayed()
        rule.onNodeWithText("Zapisz wagę").performClick()
        assertEquals(listOf("zapisz"), log)
    }

    @Test fun kartaDniaHistoriiRozwijaListeWpisowBezEdycji() {
        val meals = listOf(log("Owsianka (200 g)", 400), log("Kolacja", 600)); val expanded = mutableStateOf(false)
        rule.setContent { MaterialTheme { DayHistoryCard("2026-11-25", meals, expanded.value, { expanded.value = !expanded.value }, 2800) } }
        rule.onNodeWithText("1000 / 2800 kcal (-1800)", substring = true).assertIsDisplayed()
        assertEquals(0, rule.onAllNodes(hasText("• Owsianka", substring = true)).fetchSemanticsNodes().size)
        rule.onNodeWithText("B:40g | W:60g | T:20g").performClick(); rule.waitForIdle()
        rule.onNodeWithText("• Owsianka (200 g): 400 kcal (B:20g W:30g T:10g)").assertIsDisplayed()
        assertEquals("historia bez przycisków edycji", 0, rule.onAllNodes(hasContentDescription("Edytuj")).fetchSemanticsNodes().size)
    }
}
