package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.domain.dishes.MealType
import com.bioos.ui.newui.BioFab
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.BioTone
import com.bioos.ui.newui.CalorieRingCard
import com.bioos.ui.newui.DayNavigator
import com.bioos.ui.newui.MacroBar
import com.bioos.ui.newui.MealTypeChips
import com.bioos.ui.newui.NewUiFlag
import com.bioos.ui.newui.ProductCard
import com.bioos.ui.newui.ProductTag
import com.bioos.ui.newui.ReadinessSlider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Transza 2, etap 2a: komponenty wspólne (suwak gotowości, kcal+makro, nawigacja po dniach, FAB, karta produktu, chipy posiłku). */
@RunWith(AndroidJUnit4::class)
class Transza2ComponentsTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private fun ui(content: @androidx.compose.runtime.Composable () -> Unit) = rule.setContent { BioThemeSwitch(NewUiFlag(initial = true)) { Column { content() } } }

    @Test fun suwakGotowosciPokazujeSkalaIJednaCyfreWybranej() {
        val log = mutableListOf<Int>()
        ui { ReadinessSlider(null, onChange = { log += it }) }
        rule.onNodeWithTag("readiness_value").assertTextEquals("nie wybrano")
        (1..10).forEach { rule.onNodeWithText("$it").assertIsDisplayed() }
        rule.onNodeWithText("wyczerpany").assertIsDisplayed(); rule.onNodeWithText("pełen sił").assertIsDisplayed()
        rule.onNodeWithTag("readiness_slider").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("readiness_slider_input").performSemanticsAction(SemanticsActions.SetProgress) { it(7f) }
        rule.waitForIdle()
        assertEquals(listOf(7), log)                                                 // skok 1: wartość całkowita
        rule.onNodeWithTag("readiness_value").assertTextEquals("7 z 10")
    }

    @Test fun suwakGotowosciPokazujeZapisanaWartosc() {
        ui { ReadinessSlider(8, onChange = {}) }
        rule.onNodeWithTag("readiness_value").assertTextEquals("8 z 10")
    }

    @Test fun czytnikEkranuMozeWybracPiecPrzyPustejGotowosci() {
        val chosen = mutableListOf<Int>()
        ui { ReadinessSlider(null, onChange = { chosen += it }) }
        rule.onNodeWithTag("readiness_slider_input").performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
        rule.onNodeWithTag("readiness_value").assertTextEquals("5 z 10")
        assertEquals(listOf(5), chosen)
    }

    @Test fun dotkniecieCyfryWybieraJejWartoscTakzePrzyPustymPoranku() {
        val chosen = mutableListOf<Int>()
        ui { ReadinessSlider(null, onChange = { chosen += it }) }
        val control = rule.onNodeWithTag("readiness_slider_input")
        listOf(5, 1, 10).forEach { level ->
            control.performTouchInput { click(Offset(width * (level - 0.5f) / 10f, centerY)) }
            rule.onNodeWithTag("readiness_value").assertTextEquals("$level z 10")
        }
        assertEquals(listOf(5, 1, 10), chosen)
    }

    @Test fun kartaKcalPokazujeLiczbyZKoduIBrakDanychJakoMyslnik() {
        val macros = listOf(MacroBar("Białko", 78, 130, Color.Blue), MacroBar("Tłuszcz", 41, 70, Color.Yellow), MacroBar("Węglowodany", 120, 240, Color.Green))
        ui { CalorieRingCard(1240, 2100, macros) }
        rule.onNodeWithTag("ring_eaten", useUnmergedTree = true).assertTextEquals("1 240"); rule.onNodeWithTag("ring_target", useUnmergedTree = true).assertTextEquals("z 2 100 kcal")
        rule.onNodeWithText("78 / 130 g").assertIsDisplayed(); rule.onNodeWithText("120 / 240 g").assertIsDisplayed()
    }

    @Test fun kartaKcalBezDanychNiePokazujeZera() {
        ui { CalorieRingCard(null, 2100, emptyList()) }
        rule.onNodeWithTag("ring_eaten", useUnmergedTree = true).assertTextEquals("—")
    }

    @Test fun nawigacjaPoDniachMaCeleDotykoweINieIdzieWPrzyszlosc() {
        val log = mutableListOf<String>()
        ui { DayNavigator("Dziś", canPrev = true, canNext = false, onPrev = { log += "wstecz" }, onNext = { log += "dalej" }) }
        rule.onNodeWithTag("day_prev").assertHeightIsAtLeast(44.dp).assertIsEnabled().performClick()
        rule.onNodeWithTag("day_next").assertIsNotEnabled()
        rule.onNodeWithTag("day_label").assertTextEquals("Dziś")
        assertEquals(listOf("wstecz"), log)
    }

    @Test fun fabGlownyMaMin64dpAPozostaleMin48dp() {
        val log = mutableListOf<String>()
        ui {
            BioFab("Dodaj głosem", { log += "glos" }, icon = Icons.Default.Mic, primary = true)
            BioFab("Skan kodu", { log += "skan" })
        }
        rule.onNodeWithText("Dodaj głosem").assertHeightIsAtLeast(64.dp).performClick()
        rule.onNodeWithText("Skan kodu").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("glos", "skan"), log)
    }

    @Test fun kartaProduktuPokazujeZnacznikiZrodlaIOstrzezenia() {
        ui {
            ProductCard("Twaróg półtłusty", "117 kcal", listOf(ProductTag("! typowy z 28 produktów OFF", BioTone.WARN), ProductTag("USDA", BioTone.OK)), note = "na 100 g")
            ProductCard("Żelki cola", "365 kcal", listOf(ProductTag("dane niespójne w OFF", BioTone.DANGER)), tone = BioTone.DANGER)
        }
        rule.onNodeWithText("Twaróg półtłusty").assertIsDisplayed(); rule.onNodeWithText("117 kcal").assertIsDisplayed()
        rule.onNodeWithText("! typowy z 28 produktów OFF").assertIsDisplayed(); rule.onNodeWithText("USDA").assertIsDisplayed(); rule.onNodeWithText("na 100 g").assertIsDisplayed()
        rule.onNodeWithText("dane niespójne w OFF").assertIsDisplayed()
    }

    @Test fun chipyPosilkuWybierajaTypIMajaCeleDotykowe() {
        val log = mutableListOf<MealType>()
        ui { MealTypeChips(MealType.LUNCH, onSelect = { log += it }) }
        rule.onNodeWithText("Obiad").assertHeightIsAtLeast(44.dp)
        rule.onNodeWithText("Kolacja").performClick()
        assertEquals(listOf(MealType.DINNER), log)
    }
}
