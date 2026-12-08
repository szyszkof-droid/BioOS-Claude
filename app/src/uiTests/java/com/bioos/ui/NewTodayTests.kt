package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import com.bioos.core.bus.BioEventBus
import com.bioos.core.bus.StepSnapshot
import com.bioos.ui.newui.TodayHeader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.BioTone
import com.bioos.ui.newui.MacroBar
import com.bioos.ui.newui.NewMorningState
import com.bioos.ui.newui.NewTodayScreen
import com.bioos.ui.newui.NewTrainingState
import com.bioos.ui.newui.NewUiFlag
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Ekran „Dziś” – wartości dziennika, poranek, stan czujników i nawigacja. */
@RunWith(AndroidJUnit4::class)
class NewTodayTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val events = mutableListOf<String>()

    private fun macros(p: Int?, f: Int?, c: Int?) = listOf(MacroBar("Białko", p, 130, Color.Blue), MacroBar("Tłuszcz", f, 70, Color.Yellow), MacroBar("Węgle", c, 240, Color.Green))

    private fun morning(readiness: Int? = null, message: String? = null, error: Boolean = false, weight: String = "", sleep: String = "", saving: Boolean = false) = NewMorningState(
        weightText = weight, onWeight = { events += "waga:$it" }, weightInfo = "Ostatni wpis: 78.0 kg (14.11.2026)", sleepText = sleep, onSleep = { events += "sen:$it" },
        readiness = readiness, onReadiness = { events += "got:$it" }, decisionTitle = "Pełny plan (brak danych porannych)", decisionTone = BioTone.OK, decisionReasons = listOf("Brak wpisu snu."),
        saving = saving, message = message, messageIsError = error, onSave = { events += "zapisz" }
    )

    private fun training(summary: String? = "Góra A (dzień 1 z 4) • 6 ćwiczeń, 18 serii") = NewTrainingState(summary, "Tydzień 2 z 5 bloku", "Decyzja dnia: wykonaj plan bez zmian.", BioTone.OK, false) { events += "trening" }

    private fun show(eaten: Int? = null, m: List<MacroBar> = macros(null, null, null), morning: NewMorningState = morning(), training: NewTrainingState = training()) = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = true)) {
            NewTodayScreen(2801, eaten, m, "Masa", morning, { Text("KARTA_HRV") }, training, { Text("ZAWARTOSC_WIECEJ") })
        }
    }

    private fun scrollTo(tag: String) { rule.onNode(hasScrollAction()).performScrollToNode(hasTestTag(tag)) }

    @Test fun brakDanychToMyslnikNieZero() {
        show()
        rule.onNodeWithTag("ring_eaten").assertTextEquals("—"); rule.onNodeWithTag("ring_target").assertTextContains("2 801", substring = true)
        listOf("— / 130 g", "— / 70 g", "— / 240 g").forEach { rule.onNodeWithText(it).assertIsDisplayed() }                                  // brak danych w paskach makro
        assertEquals("brak zerowych wartości zamiast braku danych", 0, rule.onAllNodes(hasText("0 /", substring = true)).fetchSemanticsNodes().size)
    }

    @Test fun zDanymiPokazujeSpozycieIMakro() {
        show(eaten = 1240, m = macros(80, 40, 150))
        rule.onNodeWithTag("ring_eaten").assertTextEquals("1 240")
        rule.onNodeWithText("80 / 130 g").assertIsDisplayed(); rule.onNodeWithText("40 / 70 g").assertIsDisplayed()
    }

    @Test fun kartaPoranekMaPolaSuwakNieWybranoIPrzycisk() {
        show(morning = morning(weight = "78,5"))
        scrollTo("morning_card")
        rule.onNodeWithTag("morning_card").assertIsDisplayed()
        rule.onNodeWithTag("morning_weight_info").assertTextContains("78.0 kg", substring = true)
        scrollTo("readiness_slider_box"); rule.onNodeWithText("nie wybrano").assertIsDisplayed()
        scrollTo("morning_decision")
        rule.onNodeWithText("• Brak wpisu snu.").assertExists()
        scrollTo("morning_save"); rule.onNodeWithTag("morning_save").performClick()
        assertEquals(listOf("zapisz"), events)
    }

    @Test fun pustyPoranekWyjasniaNieaktywnyZapis() {
        show()
        scrollTo("morning_save")
        rule.onNodeWithTag("morning_save").assertIsNotEnabled()
        rule.onNodeWithText("Do zapisu wystarczy waga, sen lub gotowość.").assertIsDisplayed()
    }

    @Test fun naglowekOdróżniaBrakOdczytuOdZeraISzacunku() {
        val bus = BioEventBus()
        rule.setContent {
            BioThemeSwitch(NewUiFlag(initial = true)) {
                TodayHeader("wtorek, 01.12.2026", bus.steps.collectAsState().value,
                    bus.heartRate.collectAsState().value, { events += "h9" }, { events += "ustawienia" })
            }
        }
        val count = rule.onNodeWithTag("today_steps", useUnmergedTree = true)
        count.assertTextEquals("—")
        rule.runOnIdle { bus.updateSteps(StepSnapshot(stepsToday = 0)) }
        count.assertTextEquals("0")
        rule.runOnIdle { bus.updateSteps(StepSnapshot(stepsToday = 1234, approximate = true)) }
        count.assertTextEquals("1 234")
        rule.onNodeWithText("!", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("H9 · rozłączony").performClick()
        rule.onNodeWithContentDescription("Ustawienia aplikacji").performClick()
        assertEquals(listOf("h9", "ustawienia"), events)
    }

    @Test fun poleWagiISnuPrzekazujaTekst() {
        show()
        scrollTo("morning_weight"); rule.onNodeWithTag("morning_weight").performTextReplacement("78,5")
        scrollTo("morning_sleep"); rule.onNodeWithTag("morning_sleep").performTextReplacement("7,5")
        assertEquals(listOf("waga:78,5", "sen:7,5"), events.filter { it != "waga:" })      // zamiana tekstu w pustym polu zgłasza też czyszczenie
    }

    @Test fun wybranaGotowoscPokazujeWartoscZ10() {
        show(morning = morning(readiness = 7))
        scrollTo("readiness_slider_box"); rule.onNodeWithText("7 z 10").assertIsDisplayed()
    }

    @Test fun komunikatCzesciowegoNiepowodzeniaPokazanyPoZapisie() {
        show(morning = morning(message = "Zapisano: sen, gotowość. NIE zapisano: waga (Nie udało się zapisać wagi.).", error = true))
        scrollTo("morning_message"); rule.onNodeWithTag("morning_message").assertTextContains("NIE zapisano: waga", substring = true)
    }

    @Test fun zacznijToPrzejscieDoTreninguABezPlanuOtworzTrening() {
        show()
        scrollTo("training_card"); rule.onNodeWithTag("training_summary").assertTextContains("Góra A", substring = true)
        scrollTo("training_start"); rule.onNodeWithText("Zacznij trening").performClick()
        assertEquals(listOf("trening"), events)
    }

    @Test fun brakPlanuToOtworzTreningINicNieStartujeSesji() {
        show(training = training(summary = null))
        scrollTo("training_none"); rule.onNodeWithTag("training_none").assertIsDisplayed()
        scrollTo("training_start"); rule.onNodeWithText("Otwórz trening").performClick()
        assertEquals(listOf("trening"), events)
    }

    @Test fun naDzisNieMaFabaDodajGlosem_KuchniaJestWDolnymPasku() {
        show()
        rule.onNodeWithContentDescription("Dodaj głosem (otwiera Kuchnię)").assertDoesNotExist()
        rule.onNodeWithText("Dodaj głosem").assertDoesNotExist()
        scrollTo("readiness_slider_box"); rule.onNodeWithTag("readiness_slider_box").assertIsDisplayed()
    }

    @Test fun hrvIWiecejISeriiOdznakNieMa() {
        show()
        scrollTo("today_more"); rule.onNodeWithText("KARTA_HRV").assertIsDisplayed()
        assertEquals(0, rule.onAllNodes(hasText("ZAWARTOSC_WIECEJ")).fetchSemanticsNodes().size)
        rule.onNodeWithTag("today_more").performClick(); scrollTo("today_more_content"); rule.onNodeWithText("ZAWARTOSC_WIECEJ").assertIsDisplayed()
        assertEquals("serie i odznaki dopiero w 2h", 0, rule.onAllNodes(hasText("seria", substring = true, ignoreCase = true)).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodes(hasText("odznak", substring = true, ignoreCase = true)).fetchSemanticsNodes().size)
    }
}
