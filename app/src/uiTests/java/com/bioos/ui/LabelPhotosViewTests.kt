package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.products.PhotoState
import com.bioos.data.products.PhotoStatus
import com.bioos.data.products.SessionState
import com.bioos.domain.products.LabelEdit
import com.bioos.ui.products.LabelPhotosView
import com.bioos.ui.products.LabelViewActions
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Testy charakteryzujące stary układ widoku zdjęć etykiety (2f2-0, wydzielony z LabelPhotosScreen bez zmiany zachowania): teksty, stany przycisków i zdarzenia. */
@RunWith(AndroidJUnit4::class)
class LabelPhotosViewTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val events = mutableListOf<String>()
    private fun actions(gate: com.bioos.data.products.AiGate = com.bioos.data.products.AiGate.Ready) = LabelViewActions(
        onTakePhoto = { events += "zdjecie" }, onGallery = { events += "galeria" }, onRemovePhoto = { events += "usun:$it" },
        onRunAi = { events += "ai" }, onSave = { events += "zapisz" }, onDone = { events += "gotowe:$it" }, aiGate = gate
    )
    private fun show(ui: SessionState, saving: Boolean = false, existing: String? = null, error: String? = null, gate: com.bioos.data.products.AiGate = com.bioos.data.products.AiGate.Ready) = rule.setContent {
        LabelPhotosView(ui, LabelEdit(), {}, { null }, error, saving, existing, actions(gate))
    }
    private fun withPhoto() = SessionState(photos = listOf(PhotoState(1, PhotoStatus.DONE, text = "Wartość energetyczna 250 kcal")))

    @Test fun pustaSesjaPokazujeInstrukcjeIPrzyciskiBezPolFormularza() {
        show(SessionState())
        listOf("Dodaj produkt ze zdjęć", "Zrób zdjęcie", "Z galerii", "0/6", "Zapisz produkt", "Anuluj").forEach { rule.onNodeWithText(it).assertIsDisplayed() }
        rule.onNodeWithText("Zdjęcia nie są zapisywane", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Zapisz produkt").assertIsNotEnabled()
        rule.onNodeWithText("Liczby sprawdzone z opakowaniem").assertDoesNotExist()
    }

    @Test fun zeZdjeciemPojawiaSiePotwierdzenieZOpakowaniemIFormularz() {
        show(withPhoto())
        rule.onNodeWithText("Dodaj kolejne zdjęcie").assertIsDisplayed(); rule.onNodeWithText("1/6").assertIsDisplayed()
        rule.onNodeWithText("Zapisz produkt").assertIsEnabled()
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Sprawdź i popraw"))
        rule.onNodeWithText("Sprawdź i popraw").assertIsDisplayed(); rule.onNodeWithText("Liczby sprawdzone z opakowaniem").assertIsDisplayed()
    }

    @Test fun staryUklad_wyslijDoAi_jestZawszeGdyJestZdjecie_zPowodemBlokady_zgodaPrzedWyslaniem() {
        show(withPhoto(), gate = com.bioos.data.products.AiGate.of(hasKey = false, hasModel = true, online = true))
        rule.onNodeWithText("Wyślij do AI").assertIsNotEnabled(); rule.onNodeWithText("Dodaj klucz w Ustawieniach").assertIsDisplayed()
        rule.onNodeWithText("Do AI trafią: zdjęcie 1 (jedno zapytanie)").assertIsDisplayed()
    }

    @Test fun staryUklad_zKluczem_zgodaPotemWyslanie_aBezZdjecPrzyciskaNie() {
        show(withPhoto())
        rule.onNodeWithText("Wyślij do AI").assertIsEnabled(); rule.onNodeWithText("Wyślij do AI").performClick()
        rule.onNodeWithText("całe obrazy", substring = true).assertExists(); assertEquals(emptyList<String>(), events)
    }

    @Test fun staryUklad_zeroZdjec_brakPrzyciskuAi() {
        show(SessionState()); rule.onNodeWithText("Wyślij do AI").assertDoesNotExist()
    }

    @Test fun zdarzeniaPrzyciskowTrafiajDoAkcji() {
        show(withPhoto())
        rule.onNodeWithText("Dodaj kolejne zdjęcie").performClick(); rule.onNodeWithText("Z galerii").performClick()
        rule.onNodeWithText("Usuń").performClick(); rule.onNodeWithText("Zapisz produkt").performClick(); rule.onNodeWithText("Anuluj").performClick()
        assertEquals(listOf("zdjecie", "galeria", "usun:1", "zapisz", "gotowe:null"), events)
    }

    @Test fun zapisywanieBlokujePrzycisk_istniejacyProduktIBladSaWidoczne() {
        show(withPhoto(), saving = true, existing = "Ten kod ma już produkt w Twojej bazie: Mleko.", error = "Błąd testowy")
        rule.onNodeWithText("Zapisuję…").assertIsNotEnabled()
        rule.onNodeWithText("Ten kod ma już produkt", substring = true).assertIsDisplayed(); rule.onNodeWithText("Błąd testowy").assertIsDisplayed()
        rule.onNodeWithText("Zamknij — produkt już jest").performClick(); assertEquals(listOf("gotowe:Ten kod ma już produkt w Twojej bazie: Mleko."), events)
    }
}
