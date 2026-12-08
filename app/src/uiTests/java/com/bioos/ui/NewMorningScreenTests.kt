package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.BioTone
import com.bioos.ui.newui.NewMorningCard
import com.bioos.ui.newui.NewMorningScreen
import com.bioos.ui.newui.NewMorningState
import com.bioos.ui.newui.NewUiFlag
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Plansza „Dziś: check-in poranny” (2g1) i zwinięta karta „Poranek zapisany ✓ · Zmień” na Dziś. */
@RunWith(AndroidJUnit4::class)
class NewMorningScreenTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val events = mutableListOf<String>()

    private fun state(saveLabel: String = "Zapisz poranek", savedLine: String? = null, message: String? = null, error: Boolean = false, saving: Boolean = false) = NewMorningState(
        weightText = "", onWeight = {}, weightInfo = "Ostatni wpis: 78,0 kg (14.11.2026)", sleepText = "", onSleep = {}, readiness = null, onReadiness = {},
        decisionTitle = "Pełny plan (brak danych porannych)", decisionTone = BioTone.OK, decisionReasons = listOf("Brak wpisu snu."),
        saving = saving, message = message, messageIsError = error, onSave = { events += "zapisz" }, saveLabel = saveLabel, savedLine = savedLine, onChange = { events += "zmien" }
    )
    private fun screen(s: NewMorningState, saved: Boolean = false) = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = true)) { NewMorningScreen("piątek, 27.11.2026", s, saved, hrv = { Text("KARTA_HRV") }, hrvExtras = { Text("KARTA_H9") }, onClose = { events += "zamknij" }) }
    }
    private fun scrollTo(tag: String) { rule.onNode(hasScrollAction()).performScrollToNode(hasTestTag(tag)) }

    @Test fun planszaMaTytulKarteIPoleHrvJakoOpcjonalnyPomiar() {
        screen(state())
        rule.onNodeWithTag("morning_screen_title").assertTextContains("Dziś: check-in poranny", substring = true)
        rule.onNodeWithTag("morning_card").assertIsDisplayed(); rule.onNodeWithTag("morning_weight").assertIsDisplayed()
        scrollTo("morning_hrv_caption"); rule.onNodeWithTag("morning_hrv_caption").assertTextContains("opcjonalne, wymaga paska H9", substring = true)
        rule.onNodeWithTag("morning_save").assertTextContains("Zapisz poranek")
    }

    @Test fun pomijanieZamykaBezZapisu_PasekAkcjiJestPrzypiety() {
        screen(state())
        rule.onNodeWithTag("morning_bar").assertIsDisplayed()
        rule.onNodeWithTag("morning_skip").performClick(); assertEquals(listOf("zamknij"), events)          // żadnego zapisu
        rule.onNodeWithTag("morning_done").assertDoesNotExist()
    }

    @Test fun poZapisiePlanszaZostajeZPodsumowaniemIDecyzjaDnia_GotoweZamyka() {
        screen(state(saveLabel = "Zaktualizuj poranek", message = "Zapisano: waga, sen, gotowość."), saved = true)
        rule.onNodeWithTag("morning_message").assertTextContains("Zapisano: waga, sen, gotowość.", substring = true)
        rule.onNodeWithTag("morning_decision").assertIsDisplayed(); rule.onNodeWithTag("morning_save").assertTextContains("Zaktualizuj poranek")
        rule.onNodeWithTag("morning_skip").assertDoesNotExist()
        rule.onNodeWithTag("morning_done").performClick(); assertEquals(listOf("zamknij"), events)
    }

    @Test fun zapisCzesciowyZostajeNaEkranieZBledem() {
        screen(state(message = "Zapisano: sen. NIE zapisano: waga (błąd).", error = true))
        rule.onNodeWithTag("morning_message").assertTextContains("NIE zapisano: waga", substring = true)
        rule.onNodeWithTag("morning_skip").assertIsDisplayed()
    }

    @Test fun zwinietaKartaNaDzisMaLinieIZmien_ZmienOtwieraPelnyEkran_BezPrzyciskuZapisz() {
        rule.setContent { BioThemeSwitch(NewUiFlag(initial = true)) { NewMorningCard(state(savedLine = "Poranek zapisany ✓ · waga, sen")) } }
        rule.onNodeWithTag("morning_saved_line").assertTextContains("Poranek zapisany ✓ · waga, sen")
        rule.onNodeWithTag("morning_save").assertDoesNotExist(); rule.onNodeWithTag("morning_weight").assertDoesNotExist()
        rule.onNodeWithTag("morning_change").performClick(); assertEquals(listOf("zmien"), events)
    }

    @Test fun czesciowyZapisNaDzisZostawiaFormularzIBlad() {
        val message = "Zapisano sen. Nie udało się zapisać wagi."
        rule.setContent {
            BioThemeSwitch(NewUiFlag(initial = true)) {
                NewMorningCard(state(savedLine = "Poranek zapisany ✓ · sen", message = message, error = true))
            }
        }
        rule.onNodeWithTag("morning_collapsed").assertDoesNotExist()
        rule.onNodeWithTag("morning_message").assertTextContains(message)
    }

    @Test fun rozwinietaKartaBezZapisanegoPorankaJakDotychczas() {
        rule.setContent { BioThemeSwitch(NewUiFlag(initial = true)) { NewMorningCard(state()) } }
        rule.onNodeWithTag("morning_card").assertIsDisplayed(); rule.onNodeWithTag("morning_collapsed").assertDoesNotExist()
        rule.onNodeWithTag("morning_save").assertTextContains("Zapisz poranek")
    }
}
