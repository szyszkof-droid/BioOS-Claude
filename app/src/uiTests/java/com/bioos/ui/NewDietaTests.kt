package com.bioos.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.domain.products.ProductSource
import com.bioos.ui.newui.DiaryEntryRow
import com.bioos.domain.nutrition.MacroSums
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.NewDietaScreen
import com.bioos.ui.newui.NewUiFlag
import kotlinx.coroutines.runBlocking
import com.bioos.domain.dishes.MealType
import com.bioos.modules.nutrition.DiaryMealCopies
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Dieta: dziennik w nowym interfejsie (2c): grupowanie po posiłkach, nawigacja po dniach tylko jako podgląd, FAB-y, „Więcej”, brak „Dyktuj” w głównym widoku. */
@RunWith(AndroidJUnit4::class)
class NewDietaTests {
    @Test fun secondTapOnDismissedMealEditorCannotStartDictation() {
        var time = 10L
        val guard = com.bioos.modules.nutrition.DictationTapGuard(300) { time }
        assertEquals(true, guard.canStart())
        guard.editorClosed()
        assertEquals(false, guard.canStart())
        time += 300
        assertEquals(false, guard.canStart())
        time++
        assertEquals(true, guard.canStart())
        guard.editorClosed()
        time += 150
        assertEquals(false, guard.canStart())
    }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val graph = TestGraph(ApplicationProvider.getApplicationContext<Context>())
    private val dao = graph.db.bioDao()
    @After fun tearDown() = graph.close()

    private val today = "2026-11-27"; private val yesterday = "2026-11-26"
    private fun log(day: String, desc: String, kcal: Int, type: String?, ts: Long = 1L) = NutritionLogEntity(dayKey = day, timestampMs = ts, mealDescription = desc, calories = kcal, proteinG = 10, fatG = 5, carbsG = 20, mealType = type)
    private fun insert(l: NutritionLogEntity) = runBlocking { dao.insertNutritionLog(l) }

    @Test fun wklejenieICofniecieDotyczaTylkoKopiiJednegoPosilku() = runBlocking {
        val clock = java.time.LocalDate.parse(today).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val scope = CoroutineScope(SupervisorJob())
        var elapsed = 0L
        val copies = DiaryMealCopies(graph.db, scope, { clock }, { elapsed })
        try {
            val source = log(yesterday, "Produkt", 200, "SNACK").copy(estimateConfirmed = false, needsAiSync = true,
                ingredientsJson = IngredientsJson.encode(listOf(IngredientRef(1, "Produkt", 50.0))))
            dao.insertNutritionLog(source)
            dao.insertNutritionLog(log(yesterday, "Drugi", 118, "SNACK"))
            dao.insertNutritionLog(log(yesterday, "Kolacja", 700, "DINNER"))
            dao.insertNutritionLog(log(today, "Dzisiejszy", 353, "SNACK"))
            val before = dao.getNutritionForDay(today)
            val yesterdayBefore = dao.getNutritionForDay(yesterday)
            assertEquals(false, copies.paste(today, MealType.LUNCH))
            assertEquals(false, copies.paste(yesterday, MealType.SNACK))
            assertEquals(true, copies.paste(today, MealType.SNACK))
            assertEquals(false, copies.paste(today, MealType.SNACK))
            val batch = copies.pending.value.single()
            val copied = batch.entries.single { it.mealDescription == source.mealDescription }
            assertEquals(source.copy(id = copied.id, dayKey = today, timestampMs = clock, needsAiSync = false), copied)
            assertEquals(671, dao.getNutritionForDay(today).sumOf { it.calories })
            assertEquals(true, copies.undo(batch))
            assertEquals(false, copies.undo(batch))
            assertEquals(before, dao.getNutritionForDay(today))
            assertEquals(yesterdayBefore, dao.getNutritionForDay(yesterday))
            assertEquals(true, copies.paste(today, MealType.SNACK))
            val editedBatch = copies.pending.value.single()
            dao.updateNutritionLog(editedBatch.entries.first().copy(calories = 101))
            assertEquals(false, copies.undo(editedBatch))
            assertEquals(3, dao.getNutritionForDay(today).size)
            assertEquals(true, copies.paste(today, MealType.DINNER))
            elapsed = 10_001
            assertEquals(false, copies.undo(copies.pending.value.single()))
        } finally { scope.cancel() }
    }

    @Test fun przeliczenieZachowujeEtykieteIDajeCofnacTylkoAktualnyWpis() {
        val product = graph.product("Etykieta", 465.0)
        runBlocking {
            val stored = requireNotNull(dao.getProduct(product.id))
            val ref = IngredientRef(product.id, product.name, 100.0)
            val row = log(today, "Etykieta (100 g)", 465, "BREAKFAST").copy(
                proteinG = 50, fatG = 1, carbsG = 9, estimateSource = EstimateSource.DATABASE,
                ingredientsJson = IngredientsJson.encode(listOf(ref)))
            val before = row.copy(id = dao.insertNutritionLog(row))
            suspend fun change(entry: NutritionLogEntity) = com.bioos.modules.nutrition.changeDiaryEnergy(graph.db, entry)
            assertEquals(false, change(before))
            dao.updateProduct(stored.copy(source = ProductSource.LABEL_PHOTO))
            assertEquals(true, change(before))
            assertEquals(false, change(before))
            val corrected = requireNotNull(dao.getNutritionLog(before.id))
            assertEquals(245, corrected.calories)
            assertEquals(465, com.bioos.domain.nutrition.DiaryEnergy.original(corrected))
            val scaled = com.bioos.domain.nutrition.LogEdit.rescale(corrected, 200.0) as com.bioos.domain.nutrition.LogEdit.Result.Ok
            assertEquals(490, scaled.log.calories)
            assertEquals(930, com.bioos.domain.nutrition.DiaryEnergy.original(scaled.log))
            assertEquals(true, change(corrected))
            assertEquals(false, change(corrected))
            assertEquals(before, dao.getNutritionLog(before.id))
        }
    }

    @Test fun ostrzezenieZalezyOdZapisanejPorcjiIJejZrodla() {
        fun ref(id: Long) = IngredientsJson.encode(listOf(IngredientRef(id, "Produkt", 100.0)))
        val label = log(today, "Produkt: 100 g", 465, "SNACK").copy(
            proteinG = 50, fatG = 1, carbsG = 9, estimateSource = EstimateSource.DATABASE, ingredientsJson = ref(1)
        )
        val entry = androidx.compose.runtime.mutableStateOf(label)
        rule.setContent {
            DiaryEntryRow(entry.value, { id -> when (id) {
                1L -> ProductSource.LABEL_PHOTO
                2L -> ProductSource.LABEL
                else -> ProductSource.OFF
            } })
        }
        val warning = rule.onNodeWithText("! Niespójne dane etykiety")
        val details = rule.onNodeWithText("Zapisano 465 kcal · z makro porcji ok. 245 kcal")
        details.assertIsDisplayed()
        rule.runOnIdle { entry.value = label.copy(calories = 250) }
        warning.assertDoesNotExist()
        rule.runOnIdle { entry.value = label.copy(ingredientsJson = ref(2)) }
        details.assertIsDisplayed()
        rule.runOnIdle { entry.value = label.copy(ingredientsJson = ref(3)) }
        warning.assertDoesNotExist()
        rule.runOnIdle { entry.value = label.copy(estimateSource = EstimateSource.USER) }
        warning.assertDoesNotExist()
    }

    private fun show(todayLogs: List<NutritionLogEntity> = emptyList(), kitchen: () -> Unit = {}, scan: () -> Unit = {}, search: () -> Unit = {}, add: ((com.bioos.domain.dishes.MealType) -> Unit)? = null, modifier: Modifier = Modifier) = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = true)) {
            Box(modifier) {
                NewDietaScreen(
                    today, MacroSums(2100, 130, 70, 240), dao, todayLogs, "", undoBar = {}, todayEntry = { e -> Text("wpis:${e.mealDescription}") },
                    more = { Text("ZAWARTOSC_WIECEJ") }, onOpenKitchen = kitchen, onOpenScanner = scan, onOpenSearch = search, onAddToMeal = add
                )
            }
        }
    }

    @Test fun pustyDzienPokazujeCzteryPosilkiISumeZCelem() {
        show()
        rule.onNodeWithTag("day_label").assertTextEquals("Dziś")
        rule.onNodeWithTag("summary_kcal").assertTextEquals("—"); rule.onNodeWithText(" / 2 100 kcal").assertIsDisplayed()
        listOf("BREAKFAST", "SECOND_BREAKFAST", "LUNCH", "DINNER").forEach {
            rule.onNodeWithTag("dieta_list").performScrollToNode(hasTestTag("meal_$it"))
            rule.onNodeWithTag("meal_$it").assertIsDisplayed()
        }
    }

    @Test fun wpisZerowyJestDanymiAPrzyciskObiaduPrzekazujeTyp() {
        val selected = mutableListOf<com.bioos.domain.dishes.MealType>()
        show(listOf(log(today, "Woda", 0, "LUNCH")), add = { selected += it })
        rule.onNodeWithTag("summary_kcal").assertTextEquals("0")
        rule.onNodeWithTag("dieta_list").performScrollToNode(hasTestTag("add_SECOND_BREAKFAST"))
        rule.onNodeWithTag("add_SECOND_BREAKFAST").performClick()
        rule.onNodeWithTag("dieta_list").performScrollToNode(hasTestTag("add_LUNCH"))
        rule.onNodeWithTag("add_LUNCH").performClick()
        rule.runOnIdle { assertEquals(listOf(MealType.SECOND_BREAKFAST, MealType.LUNCH), selected) }
    }

    @Test fun naTelefonieAkcjeDietyMieszczaSiePozaObszaremListy() {
        show(modifier = Modifier.height(620.dp))
        val list = rule.onNodeWithTag("dieta_list").getUnclippedBoundsInRoot()
        val actions = rule.onNodeWithTag("dieta_fabs").getUnclippedBoundsInRoot()
        org.junit.Assert.assertTrue(list.bottom <= actions.top)
        rule.onNodeWithContentDescription("Skanuj kod kreskowy").assertIsDisplayed()
        rule.onNodeWithContentDescription("Szukaj produktu i dodaj do dziennika").assertIsDisplayed()
        rule.onNodeWithContentDescription("Dodaj głosem (dyktuj posiłek)").assertIsDisplayed()
    }

    @Test fun wpisyGrupujaSiePoTypiePosilkuZSumami() {
        show(listOf(log(today, "Owsianka", 300, "BREAKFAST"), log(today, "Skyr", 90, "SECOND_BREAKFAST"), log(today, "Ryż z kurczakiem", 500, "LUNCH"), log(today, "Jabłko", 80, "SNACK"), log(today, "Coś", 40, null)))
        rule.onNodeWithTag("summary_kcal").assertTextEquals("1 010")
        for (label in listOf("wpis:Owsianka", "wpis:Skyr", "wpis:Ryż z kurczakiem", "wpis:Jabłko", "jeszcze pusto", "wpis:Coś")) {
            rule.onNodeWithTag("dieta_list").performScrollToNode(hasText(label))
            rule.onNodeWithText(label).assertIsDisplayed()
        }
    }

    @Test fun ostrzezenieWSumieDniaSledziEdycjePorcjiIWidocznyDzien() {
        fun entry(id: Long, kcal: Int) = log(today, "Produkt $id", kcal, "DINNER", ts = id).copy(
            proteinG = 50, fatG = 1, carbsG = 9, estimateSource = EstimateSource.DATABASE,
            ingredientsJson = IngredientsJson.encode(listOf(IngredientRef(id, "Produkt", 100.0)))
        )
        val label = entry(1, 465)
        val other = entry(2, 465)
        val todayRows = androidx.compose.runtime.mutableStateOf(listOf(label, other))
        insert(label.copy(dayKey = yesterday))
        rule.setContent {
            NewDietaScreen(today, MacroSums(2100, 130, 70, 240), dao, todayRows.value, "",
                undoBar = {}, todayEntry = {}, more = {}, onOpenKitchen = {}, onOpenScanner = {}, onOpenSearch = {},
                loadProductSource = { if (it == 1L) ProductSource.LABEL_PHOTO else ProductSource.OFF })
        }
        val warning = rule.onNodeWithText("! Rozbieżność kcal na etykiecie")
        warning.assertIsDisplayed()
        rule.onNodeWithTag("summary_kcal").assertTextEquals("930")
        rule.runOnIdle { todayRows.value = listOf(label.copy(calories = 245), other) }
        warning.assertDoesNotExist()
        rule.onNodeWithTag("summary_kcal").assertTextEquals("710")
        rule.onNodeWithTag("day_prev").performClick()
        rule.waitUntil(5000) { rule.onAllNodes(hasText("! Rozbieżność kcal na etykiecie")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("summary_kcal").assertTextEquals("465")
        rule.onNodeWithTag("day_next").performClick()
        rule.onNodeWithTag("summary_kcal").assertTextEquals("710")
        warning.assertDoesNotExist()
    }

    @Test fun poprzedniDzienToTylkoPodgladZWpisamiZBazyBezEdycji() {
        insert(log(yesterday, "Wczorajszy obiad", 700, "LUNCH")); insert(log(yesterday, "Wczorajsze śniadanie", 400, "BREAKFAST"))
        show(listOf(log(today, "Dzisiejszy", 100, "LUNCH")))
        rule.onNodeWithTag("day_next").assertIsNotEnabled()
        rule.onNodeWithTag("day_prev").assertIsEnabled().performClick(); rule.waitForIdle(); Thread.sleep(300); rule.waitForIdle()
        rule.onNodeWithTag("day_label").assertTextEquals("Wczoraj")
        rule.onNodeWithTag("summary_kcal").assertTextEquals("1 100")
        rule.onNodeWithText("Wczorajszy obiad").assertIsDisplayed()
        rule.onNodeWithTag("dieta_fabs").assertDoesNotExist()
        rule.onNodeWithTag("dieta_more").assertDoesNotExist()
        rule.onNodeWithText("Podgląd dnia 26.11.2026 — bez edycji.", substring = true).assertIsDisplayed()
        assertEquals("podgląd nie ma karty edycji dzisiejszego wpisu", 0, rule.onAllNodes(hasText("wpis:", substring = true)).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodes(hasContentDescription("Edytuj")).fetchSemanticsNodes().size)
        rule.onNodeWithTag("day_next").assertIsEnabled().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("day_label").assertTextEquals("Dziś"); rule.onNodeWithText("wpis:Dzisiejszy").assertIsDisplayed()
    }

    @Test fun dzienPonizej1000kcalJestOznaczonyJakoNiepelny() {
        insert(log(yesterday, "Mało", 300, "LUNCH"))
        show()
        rule.onNodeWithTag("day_prev").performClick(); rule.waitForIdle(); Thread.sleep(300); rule.waitForIdle()
        rule.onNodeWithTag("past_note").assertIsDisplayed()
        rule.onNodeWithText("Dzień niepełny", substring = true).assertIsDisplayed()
    }

    @Test fun fabyProwadzaDoKuchniIProduktowIBezDyktuj() {
        val log = mutableListOf<String>()
        show(kitchen = { log += "kuchnia" }, scan = { log += "skan" }, search = { log += "szukaj" })
        rule.onNodeWithContentDescription("Dodaj głosem (dyktuj posiłek)").performClick()
        rule.onNodeWithContentDescription("Skanuj kod kreskowy").performClick()
        rule.onNodeWithContentDescription("Szukaj produktu i dodaj do dziennika").performClick()
        assertEquals(listOf("kuchnia", "skan", "szukaj"), log)
        assertEquals("„Dyktuj” nie ma w głównym widoku", 0, rule.onAllNodes(hasText("Dyktuj")).fetchSemanticsNodes().size)
    }

    @Test fun fabyUkrytePrzyOtwartejKlawiaturzeIOdstepNaDoleListy() {
        assertEquals(true, com.bioos.ui.newui.DietaFabs.visible(false))
        assertEquals(false, com.bioos.ui.newui.DietaFabs.visible(true))
        assertEquals("odstęp pod listą ≥ wysokość 3 FAB-ów (3×~60 dp + odstępy)", true, com.bioos.ui.newui.DIETA_BOTTOM_SPACE.value >= 230f)
        show()
        rule.onNodeWithTag("dieta_fabs").assertIsDisplayed()
    }

    @Test fun staremoduluPodWiecejZwijaneIRozwijane() {
        show()
        assertEquals(0, rule.onAllNodes(hasText("ZAWARTOSC_WIECEJ")).fetchSemanticsNodes().size)
        rule.onNodeWithTag("dieta_more").performClick(); rule.waitForIdle()
        rule.onNodeWithText("ZAWARTOSC_WIECEJ").assertIsDisplayed()
        rule.onNodeWithTag("dieta_more").performClick(); rule.waitForIdle()
        assertEquals(0, rule.onAllNodes(hasText("ZAWARTOSC_WIECEJ")).fetchSemanticsNodes().size)
    }
}
