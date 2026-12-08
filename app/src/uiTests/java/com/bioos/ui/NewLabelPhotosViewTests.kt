package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.products.PhotoState
import com.bioos.data.products.PhotoStatus
import com.bioos.data.products.SessionState
import com.bioos.domain.products.LabelEdit
import com.bioos.domain.products.CaptureBasis
import com.bioos.domain.products.CaptureChoice
import com.bioos.domain.products.CaptureValue
import com.bioos.domain.products.LabelField
import com.bioos.domain.products.ReadOrigin
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.NewLabelPhotosView
import com.bioos.ui.newui.NewUiFlag
import com.bioos.ui.products.LabelViewActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Nowy układ zakładki „Etykieta” (2f2): te same teksty, stany i akcje co stary widok; pasek z potwierdzeniem przypięty (widoczny bez przewijania). */
@RunWith(AndroidJUnit4::class)
class NewLabelPhotosViewTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val events = mutableListOf<String>()
    private var lastEdit: LabelEdit? = null
    private fun actions(gate: com.bioos.data.products.AiGate = com.bioos.data.products.AiGate.Ready) = LabelViewActions(
        onTakePhoto = { events += "zdjecie" }, onGallery = { events += "galeria" }, onRemovePhoto = { events += "usun:$it" },
        onRunAi = { events += "ai" }, onSave = { events += "zapisz" }, onDone = { events += "gotowe:$it" }, aiGate = gate
    )
    private fun show(ui: SessionState, saving: Boolean = false, existing: String? = null, error: String? = null, edit: LabelEdit = LabelEdit(), gate: com.bioos.data.products.AiGate = com.bioos.data.products.AiGate.Ready) = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = true)) { NewLabelPhotosView(ui, edit, { lastEdit = it }, { null }, error, saving, existing, actions(gate)) }
    }
    private fun withPhoto() = SessionState(photos = listOf(PhotoState(1, PhotoStatus.DONE, text = "Wartość energetyczna 250 kcal")))

    @Test fun przyRozbieznosciMoznaWybracZdjecieIWrocicDoWizjera() {
        val live = CaptureChoice(CaptureValue(LabelField.PROTEIN, 7.09, CaptureBasis.GRAMS), ReadOrigin.VIEWFINDER, 1)
        val photo = live.copy(reading = live.reading.copy(value = 2.0), origin = ReadOrigin.LOCAL)
        val ui = withPhoto().let { it.copy(merged = it.merged.copy(captureChoices = mapOf(LabelField.PROTEIN to listOf(live, photo)))) }
        rule.setContent {
            var edit by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(LabelEdit()) }
            BioThemeSwitch(NewUiFlag(initial = true)) {
                NewLabelPhotosView(ui, edit, { edit = it }, { null }, null, false, null, actions())
            }
        }
        rule.onNodeWithTag("label_save").assertIsNotEnabled()
        rule.onNodeWithText("Zdjęcie 1 · 2 g / 100 g").performScrollTo().performClick()
        rule.onNodeWithTag("label_value_PROTEIN").assertTextContains("2")
        rule.onNodeWithText("Wizjer · 7,09 g / 100 g").performScrollTo().performClick()
        rule.onNodeWithTag("label_value_PROTEIN").assertTextContains("7,09")
    }

    @Test fun recznyWpisBezZdjeciaRozbieznoscWymagaOsobnejDecyzji() {
        rule.setContent {
            var edit by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(LabelEdit()) }
            BioThemeSwitch(NewUiFlag(initial = true)) {
                NewLabelPhotosView(SessionState(), edit, { edit = it }, { null }, null, false, null, actions())
            }
        }
        rule.onNodeWithTag("label_manual").performScrollTo().performClick()
        fun fill(tag: String, text: String) = rule.onNodeWithTag(tag).performScrollTo().performTextReplacement(text)
        fill("label_name", "Twaróg")
        fill("label_value_KCAL", "186")
        fill("label_value_PROTEIN", "19,8")
        fill("label_value_FAT", "0,5")
        fill("label_value_CARBS", "3,5")
        rule.onNodeWithTag("label_checked").performClick()
        rule.onNodeWithTag("label_save").performClick()
        rule.onNodeWithText("Wróć do korekty").performClick()
        assertTrue(events.isEmpty())
        rule.onNodeWithTag("label_save").performClick()
        rule.onNodeWithText("Zapisz mimo rozbieżności").performClick()
        assertEquals(listOf("zapisz"), events)
    }

    @Test fun brakOdczytuPozwalaUzupelnicPolaLokalnie() {
        show(withPhoto())
        rule.onNodeWithText("! Nie odczytano tabeli wartości odżywczych.").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("label_manual").performScrollTo().performClick()
        rule.onNodeWithTag("label_value_CARBS").performScrollTo().performTextReplacement("3,5")
        assertEquals("3,5", lastEdit?.texts?.get(com.bioos.domain.products.LabelField.CARBS))
        assertTrue(events.isEmpty())
    }

    @Test fun pustaSesjaMaTeSameTekstyCoStaryUklad() {
        show(SessionState())
        listOf("Zrób zdjęcie", "Z galerii", "0/6", "Zapisz produkt", "Anuluj").forEach { rule.onNodeWithText(it).assertIsDisplayed() }
        rule.onNodeWithText("Zdjęcia nie są zapisywane", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Zapisz produkt").assertIsNotEnabled()
        rule.onNodeWithText("Liczby sprawdzone z opakowaniem").assertDoesNotExist()
    }

    @Test fun potwierdzenieZOpakowaniemIZapisSaPrzypieteIWidoczneBezPrzewijania() {
        show(withPhoto())
        rule.onNodeWithTag("label_bar").assertIsDisplayed(); rule.onNodeWithText("Liczby sprawdzone z opakowaniem").assertIsDisplayed()
        rule.onNodeWithText("Zapisz produkt").assertIsEnabled()
        rule.onNodeWithTag("label_checked").performClick(); assertTrue(lastEdit!!.checkedWithPackage)          // warunek zapisu bez zmian
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("Sprawdź i popraw")); rule.onNodeWithText("Sprawdź i popraw").assertIsDisplayed()
    }

    @Test fun zdarzeniaPrzyciskowTrafiajDoTychSamychAkcji() {
        show(withPhoto())
        rule.onNodeWithText("Dodaj kolejne zdjęcie").performClick(); rule.onNodeWithText("Z galerii").performClick()
        rule.onNodeWithText("Usuń").performClick(); rule.onNodeWithText("Zapisz produkt").performClick(); rule.onNodeWithText("Anuluj").performClick()
        assertEquals(listOf("zdjecie", "galeria", "usun:1", "zapisz", "gotowe:null"), events)
    }

    @Test fun zapisywanieBlokujePrzycisk_bladIIstniejacyProduktSaWidoczne() {
        show(withPhoto(), saving = true, existing = "Ten kod ma już produkt w Twojej bazie: Mleko.", error = "Błąd testowy")
        rule.onNodeWithText("Zapisuję…").assertIsNotEnabled(); rule.onNodeWithTag("label_error").assertIsDisplayed()
        rule.onNodeWithText("Zamknij — produkt już jest").performScrollTo().assertIsDisplayed().performClick(); assertEquals(listOf("gotowe:Ten kod ma już produkt w Twojej bazie: Mleko."), events)
    }

    private fun badEdit() = LabelEdit(
        texts = mapOf(com.bioos.domain.products.LabelField.KCAL to "700", com.bioos.domain.products.LabelField.PROTEIN to "5", com.bioos.domain.products.LabelField.FAT to "76,3",
            com.bioos.domain.products.LabelField.SATURATED to "530", com.bioos.domain.products.LabelField.CARBS to "10"),
        touched = com.bioos.domain.products.LabelField.values().toSet(), checkedWithPackage = true
    )

    @Test fun niemozliwaWartoscMaCzerwonyKomunikatPrzyPoluPodpowiedzIBlokujeZapis() {
        show(withPhoto(), edit = badEdit())
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(androidx.compose.ui.test.hasTestTag("label_issue_SATURATED"))
        rule.onNodeWithTag("label_issue_SATURATED").assertTextContains("niemożliwa wartość: nasycone 530 g > tłuszcz 76,3 g — sprawdź przecinek", substring = true)
        rule.onNodeWithTag("label_suggest_SATURATED").assertTextContains("Czy chodziło o 53,0?")
        rule.onNodeWithTag("label_save").assertIsNotEnabled(); rule.onNodeWithTag("label_blocked").assertIsDisplayed()
        assertEquals("nic nie jest poprawiane automatycznie", null, lastEdit)
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(androidx.compose.ui.test.hasTestTag("label_suggest_SATURATED"))
        rule.onNodeWithTag("label_suggest_SATURATED").performClick()                                  // dopiero stuknięcie wpisuje podpowiedź
        assertEquals("53,0", lastEdit!!.texts[com.bioos.domain.products.LabelField.SATURATED])
    }

    @Test fun poPoprawcePrzecinkaZapisJestAktywny() {
        val fixed = badEdit().set(com.bioos.domain.products.LabelField.SATURATED, "53,0").withChecked(true)
        show(withPhoto(), edit = fixed)
        rule.onNodeWithTag("label_save").assertIsEnabled(); rule.onNodeWithTag("label_blocked").assertDoesNotExist()
    }

    @Test fun jedenPrzyciskWyslijDoAiZListaZdjecJakieIdaWJednymZapytaniu() {
        val ui = SessionState(photos = listOf(PhotoState(1, PhotoStatus.DONE), PhotoState(2, PhotoStatus.DONE), PhotoState(3, PhotoStatus.DONE)), aiAllSuggested = true, aiCandidates = listOf(2))
        show(ui)
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(androidx.compose.ui.test.hasTestTag("label_ai"))
        rule.onNodeWithTag("label_ai").assertTextContains("Wyślij do AI"); rule.onNodeWithTag("label_ai_plan").assertTextContains("Do AI trafią: zdjęcie 1, 2 i 3 (jedno zapytanie)")
        rule.onNodeWithText("Wyślij wszystkie zdjęcia do AI").assertDoesNotExist(); rule.onNodeWithText("Wyślij te zdjęcia do AI").assertDoesNotExist()
        rule.onNodeWithTag("label_ai").performClick()
        rule.onNodeWithText("Dostawca", substring = true).assertDoesNotExist()                          // pełny tekst zgody dla wszystkich zdjęć mówi o „całych obrazach”
        rule.onNodeWithText("całe obrazy", substring = true).assertIsDisplayed()
        assertEquals(emptyList<String>(), events)                                                        // nic nie idzie bez zgody
        rule.onNodeWithText("Wyślij").performClick(); assertEquals(listOf("ai"), events)
    }

    @Test fun numeracjaZdjecWgPozycjiNaEkranie_poUsunieciuSrodkowego() {
        // zdjęcie o id 2 usunięte: na ekranie są dwie miniatury, więc to zdjęcia 1 i 2 (nie „1 i 3”)
        show(SessionState(photos = listOf(PhotoState(1, PhotoStatus.DONE), PhotoState(3, PhotoStatus.DONE)), aiAllSuggested = true))
        rule.onNodeWithTag("label_photo_number_0").assertTextContains("Zdjęcie 1"); rule.onNodeWithTag("label_photo_number_1").assertTextContains("Zdjęcie 2")
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(androidx.compose.ui.test.hasTestTag("label_ai"))
        rule.onNodeWithTag("label_ai_plan").assertTextContains("Do AI trafią: zdjęcie 1 i 2 (jedno zapytanie)")
    }

    @Test fun niekompletneZdjeciaIdaOsobnoAZgodaMowiOCalymZdjeciu() {
        show(SessionState(photos = listOf(PhotoState(1, PhotoStatus.DONE), PhotoState(2, PhotoStatus.DONE, unreadable = true)), aiCandidates = listOf(2)))
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(androidx.compose.ui.test.hasTestTag("label_ai"))
        rule.onNodeWithTag("label_ai_plan").assertTextContains("Do AI trafią: zdjęcie 2 (osobne zapytanie dla każdego zdjęcia)")
        rule.onNodeWithTag("label_ai").performClick(); rule.onNodeWithText("Dostawca zobaczy całe zdjęcie", substring = true).assertIsDisplayed()
    }

    private val majonez = """
        Wartość odżywcza W 100 ml W 1 porcji (15 ml)
        Wartość energetyczna 2898 kJ / 704 kcal 432 kJ / 105 kcal
        Tłuszcz 76,3 g 11,4 g
        w tym kwasy tłuszczowe nasycone SAT g 0,8 g
        Węglowodany 2,9 g 0,4 g
        w tym cukry 2,3 g 0,3 g
        Błonnik 0,0 g 0,0 g
        Białko 1,5 g 0,2 g
        Sól 0,60 g 0,09 g
    """.trimIndent()

    private fun majonezState(sat: String): Pair<SessionState, LabelEdit> {
        val m = com.bioos.domain.products.LabelMerge.merge(listOf(com.bioos.domain.products.PhotoReading(1, com.bioos.domain.products.ReadOrigin.LOCAL, com.bioos.domain.products.LabelTable.parse(majonez.replace("SAT", sat)))))
        return SessionState(photos = listOf(PhotoState(1, PhotoStatus.DONE)), merged = m) to LabelEdit().sync(m, "Majonez").copy(name = "Majonez", checkedWithPackage = true)
    }

    @Test fun majonezNa100mlWymagaGestosciZapisZablokowanyPrzelicznikPoWpisaniu() {
        val (ui, edit) = majonezState("5,3")
        show(ui, edit = edit)
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(androidx.compose.ui.test.hasTestTag("label_density"))
        rule.onNodeWithText("Etykieta podaje wartości na 100 ml").assertIsDisplayed(); rule.onNodeWithTag("label_density").assertIsDisplayed()
        rule.onNodeWithTag("label_density_hint").assertDoesNotExist()                                  // majonez nie ma wpisu w tabeli gęstości — brak podpowiedzi, a nic nie jest domyślne
        rule.onNodeWithTag("label_save").assertIsNotEnabled(); rule.onNodeWithTag("label_density_blocked").assertIsDisplayed()
    }

    @Test fun majonezZGestosciaPokazujePrzeliczenieIOdblokowujeZapis() {
        val (ui, edit) = majonezState("5,3")
        show(ui, edit = edit.withDensity("0,92").withChecked(true))
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(androidx.compose.ui.test.hasTestTag("label_density_conv"))
        rule.onNodeWithTag("label_density_conv").assertTextContains("704 kcal/100 ml = 765 kcal/100 g przy gęstości 0,92 g/ml")
        rule.onNodeWithTag("label_save").assertIsEnabled(); rule.onNodeWithTag("label_density_blocked").assertDoesNotExist()
    }

    @Test fun nasycone53ZKolumnyPorcjiMaCzerwonyKomunikatPodpowiedz5i3BlokadaZapisu() {
        val (ui, edit) = majonezState("53")
        show(ui, edit = edit.withDensity("0,92").withChecked(true))
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(androidx.compose.ui.test.hasTestTag("label_issue_SATURATED"))
        rule.onNodeWithTag("label_issue_SATURATED").assertTextContains("nasycone 53 vs 0,8 g w porcji 15 ml = ok. 5,3 na 100 ml", substring = true)
        rule.onNodeWithTag("label_suggest_SATURATED").assertTextContains("Czy chodziło o 5,3?")
        rule.onNodeWithTag("label_save").assertIsNotEnabled()
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(androidx.compose.ui.test.hasTestTag("label_suggest_SATURATED"))
        rule.onNodeWithTag("label_suggest_SATURATED").performClick()
        assertEquals("5,3", lastEdit!!.texts[com.bioos.domain.products.LabelField.SATURATED])
    }

    @Test fun poleZgodneZKolumnaPorcjiMaInformacjeOSprawdzeniu() {
        val (ui, edit) = majonezState("5,3")
        show(ui, edit = edit.withDensity("0,92"))
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(androidx.compose.ui.test.hasTestTag("label_tag_FAT"))
        rule.onNodeWithTag("label_tag_FAT").assertTextContains("zgodne z kolumną porcji (sprawdzone)", substring = true)
    }

    @Test fun bezKolumnyPorcjiPoleJestNiezweryfikowane() {
        val m = com.bioos.domain.products.LabelMerge.merge(listOf(com.bioos.domain.products.PhotoReading(1, com.bioos.domain.products.ReadOrigin.LOCAL, com.bioos.domain.products.LabelTable.parse("Wartość odżywcza na 100 g\nWartość energetyczna 400 kcal\nTłuszcz 10 g\nWęglowodany 60 g\nBiałko 8 g"))))
        show(SessionState(photos = listOf(PhotoState(1, PhotoStatus.DONE)), merged = m), edit = LabelEdit().sync(m, "X"))
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(androidx.compose.ui.test.hasTestTag("label_tag_FAT"))
        rule.onNodeWithTag("label_tag_FAT").assertTextContains("niezweryfikowane (brak kolumny porcji)", substring = true)
    }

    // --- „Wyślij do AI”: zawsze gdy jest zdjęcie (scenariusze 1–8) ----------------------------------------------------------------------------------------

    private fun photos(n: Int) = (1..n).map { PhotoState(it, PhotoStatus.DONE) }
    private fun toAi() = rule.onAllNodes(hasScrollAction())[0].performScrollToNode(androidx.compose.ui.test.hasTestTag("label_ai"))

    @Test fun objawZTestu_tylkoNasyconeWKolumniePorcjiJednoZdjecie_przyciskJestAktywnyIWyrozniony() {
        val s = com.bioos.data.products.LabelSession(com.bioos.data.products.LabelOcr { Result.success(com.bioos.data.products.OcrOutput("Wartość odżywcza na porcję\nw tym kwasy tłuszczowe nasycone 53 g")) }, com.bioos.data.products.LabelBarcodeReader { null }, ai = null)
        kotlinx.coroutines.runBlocking { s.add(1) }
        show(s.state.value); toAi()
        rule.onNodeWithTag("label_ai").assertIsEnabled(); rule.onNodeWithTag("label_ai_plan").assertTextContains("Do AI trafią: zdjęcie 1 (jedno zapytanie)")
    }

    @Test fun niekompletnyOdczytZKluczemIZgoda_aktywny_ZgodaWOknieIWyslanieDopieroPoWyslij() {
        show(SessionState(photos = photos(2), aiCandidates = listOf(2)))
        toAi(); rule.onNodeWithTag("label_ai").assertIsEnabled(); rule.onNodeWithTag("label_ai_reason").assertDoesNotExist()
        rule.onNodeWithTag("label_ai").performClick()
        rule.onNodeWithText("Dostawca zobaczy całe zdjęcie", substring = true).assertIsDisplayed(); assertEquals("nic nie idzie bez zgody", emptyList<String>(), events)
        rule.onNodeWithText("Wyślij").performClick(); assertEquals("dopiero po zgodzie w oknie", listOf("ai"), events)
    }

    @Test fun kompletnyOdczyt_przyciskJestAktywnyBezBlokady() {
        val m = com.bioos.domain.products.LabelMerge.merge(listOf(com.bioos.domain.products.PhotoReading(1, com.bioos.domain.products.ReadOrigin.LOCAL, com.bioos.domain.products.LabelTable.parse("Wartość odżywcza na 100 g\nWartość energetyczna 400 kcal\nTłuszcz 10 g\nWęglowodany 60 g\nBiałko 8 g"))))
        show(SessionState(photos = photos(1), merged = m)); toAi()
        rule.onNodeWithTag("label_ai").assertIsEnabled(); assertTrue(m.missingRequired.isEmpty())
    }

    @Test fun brakKlucza_nieaktywnyZPowodem() {
        show(withPhoto(), gate = com.bioos.data.products.AiGate.of(hasKey = false, hasModel = true, online = true)); toAi()
        rule.onNodeWithTag("label_ai").assertIsNotEnabled(); rule.onNodeWithTag("label_ai_reason").assertTextContains("Dodaj klucz w Ustawieniach")
    }

    @Test fun brakInternetu_nieaktywnyZPowodem() {
        show(withPhoto(), gate = com.bioos.data.products.AiGate.of(hasKey = true, hasModel = true, online = false)); toAi()
        rule.onNodeWithTag("label_ai").assertIsNotEnabled(); rule.onNodeWithTag("label_ai_reason").assertTextContains("Brak internetu")
        rule.onNodeWithTag("label_ai_plan").assertIsDisplayed()                       // linia „Do AI trafią…” zostaje także przy blokadzie
    }

    private fun planLine(n: Int, txt: String) {
        show(SessionState(photos = photos(n))); toAi(); rule.onNodeWithTag("label_ai_plan").assertTextContains(txt, substring = true)
    }
    @Test fun jednoZdjecie_liniaListaZdjec() = planLine(1, "Do AI trafią: zdjęcie 1 (jedno zapytanie)")
    @Test fun trzyZdjecia_liniaListaZdjec() = planLine(3, "Do AI trafią: zdjęcie 1, 2 i 3 (jedno zapytanie)")
    @Test fun szescZdjec_liniaListaZdjec() = planLine(6, "Do AI trafią: zdjęcie 1, 2, 3, 4, 5 i 6 (jedno zapytanie)")

    @Test fun zeroZdjec_przyciskUkryty() {
        show(SessionState())
        rule.onNodeWithTag("label_ai").assertDoesNotExist(); rule.onNodeWithTag("label_ai_card").assertDoesNotExist()
    }

    @Test fun bladDostawcyPoWyslaniu_komunikatIPonowienieMozliwe() {
        show(SessionState(photos = photos(1), message = "AI: limit zapytań u dostawcy"))
        rule.onNodeWithText("AI: limit zapytań u dostawcy", substring = true).assertIsDisplayed()
        toAi(); rule.onNodeWithTag("label_ai").assertIsEnabled(); rule.onNodeWithTag("label_ai").performClick(); rule.onNodeWithText("Wyślij").performClick(); assertEquals(listOf("ai"), events)
    }

    @Test fun kodZNieznanegoEanJestWPoluKoduKreskowego() {
        show(withPhoto(), edit = LabelEdit(barcode = "5900000000008", barcodeTouched = false))
        rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText("5900000000008")); rule.onNodeWithText("5900000000008").assertIsDisplayed()
    }
}
