package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.checkin.*
import com.bioos.domain.profile.Goal
import com.bioos.ui.newui.weeklyCheckInItems
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.nutrition.EstimateSource
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.ui.nutrition.DayHistoryCard
import com.bioos.ui.nutrition.WeeklySummaryCard
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryPrecision131Test {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val item = ProductData(id = 8L, name = "Produkt", source = ProductSource.OWN,
        nutrients = Nutrients100(381.14, 20.6, 10.4, 28.2836))
    private val products = mapOf(item.id to item)
    private fun meals(day: String) = (1L..5L).map { id ->
        NutritionLogEntity(id = id, dayKey = day, timestampMs = id, mealDescription = item.name,
            calories = 381, proteinG = 21, fatG = 10, carbsG = 28, estimateSource = EstimateSource.DATABASE,
            ingredientsJson = IngredientsJson.encode(listOf(IngredientRef(item.id, item.name, 100.0))))
    }

    @Test fun duplicateRiskIsVisibleWithTheVerdict() {
        val warning = "Możliwe powielone pozycje w dzienniku (2026-12-10)."
        val report = CorrectionReport(Goal.MASS, VerdictKind.CHANGES, "Korekta",
            listOf(Change.KcalOffset(2, 200, -150, "Zmiana")), emptyList(), emptyList(), emptyList(),
            listOf(warning), listOf(2), intakeWarning = warning)
        val stored = StoredReport(1, "2026-12-07", "2026-12-11", 1, null, report, listOf(ChangeDecision()))
        rule.setContent { MaterialTheme {
            LazyColumn {
                weeklyCheckInItems(stored, Goal.MASS, emptyList(), emptyList(), emptyList(), false, {},
                    { _, _ -> error("Nie wybrano decyzji") }, {})
            }
        } }
        rule.onNodeWithTag("weekly_intake_warning").assertTextEquals(warning)
        rule.onNodeWithText(warning).assertExists()
    }

    @Test fun dayRoundsOnceAcrossFiveRows() {
        val day = "2026-12-10"
        rule.setContent { MaterialTheme { DayHistoryCard(day, meals(day), false, {}, 2000, products) } }
        rule.onNodeWithText("1906 / 2000 kcal", substring = true).assertExists()
        rule.onNodeWithText("B:103g | W:141g | T:52g").assertExists()
    }

    @Test fun missingProductsKeepStoredRowValues() {
        val day = "2026-12-10"
        rule.setContent { MaterialTheme { DayHistoryCard(day, meals(day), false, {}, 2000) } }
        rule.onNodeWithText("1905 / 2000 kcal", substring = true).assertExists()
        rule.onNodeWithText("B:105g | W:140g | T:50g").assertExists()
    }

    @Test fun weekUsesTheSamePrecisionAndOmitsMarkedDays() {
        val week = (10..16).map { "2026-12-$it" }.map { day ->
            day to meals(day).take(if (day == "2026-12-10") 3 else 5)
        }
        rule.setContent { MaterialTheme {
            WeeklySummaryCard(week, 2000, 120, 150, 60, setOf("2026-12-10"), products)
        } }
        rule.onNodeWithText("1906 / 2000 kcal", substring = true).assertExists()
        rule.onNodeWithText("białko 103/120 g | węglowodany 141/150 g | tłuszcze 52/60 g", substring = true).assertExists()
        rule.onNodeWithText("Dni pominięte ręcznie · 1").assertExists()
    }
}
