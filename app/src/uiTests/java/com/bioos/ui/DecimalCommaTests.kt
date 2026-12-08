package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.domain.nutrition.WeightEntry
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.NewUiFlag
import com.bioos.ui.nutrition.WeightTodayCard
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Karta wagi współdzielona ze starym układem: z flagą „Nowy interfejs” liczby z przecinkiem („78,0 kg”), bez flagi bez zmian (kropka jak dotąd). */
@RunWith(AndroidJUnit4::class)
class DecimalCommaTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val weights = listOf(WeightEntry("2026-11-26", 77.5f), WeightEntry("2026-11-27", 78.0f))

    private fun show(newUi: Boolean, status: String? = "Zapisano wagę 78.0 kg na dziś.") = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = newUi)) { WeightTodayCard(weights, "2026-11-27", "", {}, status) {} }
    }

    @Test fun nowyInterfejsPokazujePrzecinek() {
        show(true)
        rule.onNodeWithText("Ostatni wpis: 78,0 kg (27.11.2026) | średnia 7 dni: 77,8 kg | wpisów: 2", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Zapisano wagę 78,0 kg na dziś.").assertIsDisplayed()
    }

    @Test fun staryUkladBezZmianKropka() {
        show(false)
        rule.onNodeWithText("Ostatni wpis: 78.0 kg (27.11.2026) | średnia 7 dni: 77.8 kg | wpisów: 2", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Zapisano wagę 78.0 kg na dziś.").assertIsDisplayed()
    }
}
