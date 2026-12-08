package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.ui.newui.WeeklySetsChart
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class WeeklyChartSelectionTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun chartTapAndDateButtonSelectTheSameWeek() {
        val selected = mutableStateOf<Int?>(null)
        val weeks = List(4) { LocalDate.of(2026, 11, 10).plusWeeks(it.toLong()) }
        rule.setContent {
            Column { WeeklySetsChart("Triceps", weeks, listOf(1f, 0f, 2f, 2.5f), selected.value) { selected.value = it } }
        }
        val third = rule.onNodeWithContentDescription("Triceps · 24.11–30.11 · serie: 2")
        val last = rule.onNodeWithContentDescription("Triceps · 01.12–07.12 · serie: 2,5")
        rule.onNodeWithContentDescription("Wykres serii · Triceps").performTouchInput {
            click(Offset(width * 0.625f, height / 2f))
        }
        third.assertIsSelected()
        last.performClick().assertIsSelected()
        third.assertIsNotSelected()
    }
}
