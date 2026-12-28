package com.bioos.audit

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.ui.nutrition.DayHistoryCard
import com.bioos.ui.nutrition.WeeklySummaryCard
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34], shadows = [CookingTestHost::class],
    qualifiers = "w440dp-h1260dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HistoryQualityTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private fun row(source: String, confirmed: Boolean, kcal: Int = 1500) = NutritionLogEntity(
        id = 1, dayKey = "2026-03-08", timestampMs = 0, mealDescription = "Śniadanie",
        calories = kcal, proteinG = 80, carbsG = 160, fatG = 60,
        estimateSource = source, estimateConfirmed = confirmed
    )
    private fun show(log: NutritionLogEntity) {
        rule.setContent { DayHistoryCard(log.dayKey, listOf(log), true, {}, 2000) }
        rule.onNodeWithText("Śniadanie", substring = true).assertExists()
    }
    private fun includes(text: String) = rule.onNodeWithText(text, substring = true, ignoreCase = true)
    private fun contains(text: String) =
        rule.onAllNodesWithText(text, substring = true, ignoreCase = true).assertAny(hasText(text, substring = true, ignoreCase = true))

    @Test fun aiEstimateStaysVisibleAfterConfirmation() {
        show(row(EstimateSource.AI, true))
        contains("szacun")
        contains("AI")
        includes("do potwierdzenia").assertDoesNotExist()
    }
    @Test fun databaseAwaitingVerification() {
        show(row(EstimateSource.DATABASE, false))
        contains("do potwierdzenia")
        contains("bazy")
    }
    @Test fun offlineEstimateDistinguishableFromDatabase() {
        show(row(EstimateSource.OFFLINE, false))
        contains("offline")
        contains("szacun")
        contains("do potwierdzenia")
    }
    @Test fun manualInputIsNotEstimated() {
        show(row(EstimateSource.USER, true))
        includes("szacun").assertDoesNotExist()
        includes("do potwierdzenia").assertDoesNotExist()
    }
    @Test fun sparseDayDoesNotGetFullDayAssessment() {
        show(row(EstimateSource.USER, true, 430))
        contains("niepełny")
        includes("szacun").assertDoesNotExist()
    }
    @Test fun weeklySummaryShowsWhenCompleteDaysContainEstimates() {
        val week = (1..7).map {
            val day = "2026-03-0$it"
            val source = if (it == 2) EstimateSource.AI else EstimateSource.USER
            day to listOf(row(source, true).copy(dayKey = day, id = it.toLong()))
        }
        rule.setContent { WeeklySummaryCard(week, 2000, 100, 200, 80) }
        contains("1500")
        contains("szacun")
    }
}
