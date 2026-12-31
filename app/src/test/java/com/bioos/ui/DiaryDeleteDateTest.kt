package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.BioOsApp
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.format.PolishDates
import com.bioos.domain.nutrition.DayKeys
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.DiaryDeleteDialog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(AndroidJUnit4::class)
@Config(application = BioOsApp::class, qualifiers = "w390dp-h844dp-port-mdpi", instrumentedPackages = ["androidx.security.crypto"],
    shadows = [KitchenTestMasterKey::class, KitchenTestPreferences::class])
class DiaryDeleteDateTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun verifyDay(daysAgo: Int) {
        val calendar = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_MONTH, -daysAgo)
            set(Calendar.HOUR_OF_DAY, 13)
            set(Calendar.MINUTE, 24)
        }
        val ms = calendar.timeInMillis
        val key = DayKeys.of(ms)
        val row = NutritionLogEntity(dayKey = key, timestampMs = ms, mealDescription = "Porcja QA",
            calories = 245, proteinG = 42, fatG = 5, carbsG = 8, mealType = "LUNCH")
        val app = rule.activity.application as BioOsApp
        rule.setContent {
            BioThemeSwitch(app.newUi) {
                DiaryDeleteDialog(row, listOf(row), false, null, onCancel = {}, onConfirm = { error("Bez zapisu") })
            }
        }
        val label = if (daysAgo == 0) "dziś" else PolishDates.formatDayKey(key)
        rule.onNodeWithText("13:24 · $label", substring = true).assertExists()
        if (daysAgo > 0) rule.onNodeWithText("· dziś", substring = true).assertDoesNotExist()
        rule.onNodeWithText("245 → 0 kcal", substring = true).assertExists()
    }

    @Test fun todayIsToday() = verifyDay(0)
    @Test fun yesterdayHasDate() = verifyDay(1)
    @Test fun previousMonthHasDate() = verifyDay(32)
}
