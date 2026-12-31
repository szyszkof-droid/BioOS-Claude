package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.BioOsApp
import com.bioos.BioOsMainApp
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.profile.validProfile
import com.bioos.modules.nutrition.DiaryDeletions
import com.bioos.ui.newui.BioThemeSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = BioOsApp::class, qualifiers = "w390dp-h844dp-port-mdpi", instrumentedPackages = ["androidx.security.crypto"],
    shadows = [KitchenTestMasterKey::class, KitchenTestPreferences::class])
class DiaryDeleteNavigationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app by lazy { rule.activity.application as BioOsApp }
    private fun entry() = NutritionLogEntity(dayKey = DayKeys.of(System.currentTimeMillis()), timestampMs = System.currentTimeMillis(),
        mealDescription = "Porcja testowa", calories = 245, proteinG = 42, fatG = 5, carbsG = 8, mealType = "BREAKFAST")

    @Test fun anulowanieUsuniecieICofniecieWpisu() {
        app.newUi.set(true)
        val dao = app.database.bioDao()
        val row = runBlocking(Dispatchers.IO) {
            app.profileRepository.save(validProfile())
            val e = entry()
            e.copy(id = dao.insertNutritionLog(e))
        }
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        rule.onNodeWithTag("tab_DIET").performClick()
        rule.onNodeWithTag("tab_DIET").assertIsSelected()
        assertEquals(row.dayKey, DayKeys.of(System.currentTimeMillis()))
        val list = rule.onNodeWithTag("dieta_list")
        // W świeżej bazie dopiero wczytanie jedynego wpisu odsłania stan kompletności.
        rule.waitUntil(5_000) {
            rule.onAllNodes(hasTestTag("intake_status") and hasAnyAncestor(hasTestTag("dieta_list")))
                .fetchSemanticsNodes().isNotEmpty()
        }
        val edit = hasContentDescription("Edytuj wpis: ${row.mealDescription}")
        list.performScrollToNode(edit)
        rule.onNode(edit).assertHasClickAction().performClick()
        val delete = rule.onNodeWithContentDescription("Usuń wpis")
        delete.performScrollTo().performClick()
        rule.onNodeWithText("−245 kcal").assertExists()
        rule.onNodeWithText("Białko −42 g · Tłuszcz −5 g · Węglowodany −8 g").assertExists()
        rule.onNode(hasText("Anuluj") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(row, runBlocking { dao.getNutritionLog(row.id) })
        delete.performClick()
        rule.onNodeWithTag("diary_confirm_delete").performClick()
        rule.waitUntil(5_000) { app.diaryDeletions.pending.value.any { it.entry.id == row.id } }
        assertNull(runBlocking { dao.getNutritionLog(row.id) })
        rule.onNodeWithText("Cofnij (", substring = true).performClick()
        rule.waitUntil(5_000) { app.diaryDeletions.pending.value.none { it.entry.id == row.id } }
        assertEquals(row, runBlocking { dao.getNutritionLog(row.id) })
    }

    @Test fun dziesiecSekundCofnieciaIOchronaPrzedNadpisaniemZmian() = runTest {
        val dao = app.database.bioDao()
        var time = 0L
        val deletes = DiaryDeletions(app.database, backgroundScope) { time }
        val initial = entry()
        val row = initial.copy(id = dao.insertNutritionLog(initial))
        assertFalse(deletes.delete(row.copy(calories = 1)))
        assertTrue(deletes.delete(row))
        val token = deletes.pending.value.single()
        time = 9_999
        assertTrue(deletes.restore(token))
        assertFalse(deletes.restore(token))
        assertEquals(row, dao.getNutritionLog(row.id))
        assertTrue(deletes.delete(row))
        time += 10_000
        assertFalse(deletes.restore(deletes.pending.value.single()))
        assertNull(dao.getNutritionLog(row.id))
    }
}
