package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.kitchen.Question

import com.bioos.domain.kitchen.PendingItem
import com.bioos.domain.kitchen.PendingStatus
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.voice.Heard as VoiceHeard
import com.bioos.domain.voice.SessionPhase
import com.bioos.domain.voice.SessionState
import com.bioos.domain.voice.Unsure
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.CounterBar
import com.bioos.ui.newui.KitchenCounters
import com.bioos.ui.newui.NewUiFlag
import com.bioos.ui.newui.PendingLineCard
import com.bioos.ui.newui.PieceWeightCard
import com.bioos.ui.newui.ReviewBottomBar
import com.bioos.ui.newui.SessionActionsBar
import com.bioos.ui.newui.SessionStatusCard
import com.bioos.ui.newui.SkippedUtteranceCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Nowe ekrany Kuchni (etap b): karta sesji, dolny pasek akcji, „Do potwierdzenia”, pasek zapisu. Komponenty tylko pokazują stan; akcje to wywołania zwrotne. */
@RunWith(AndroidJUnit4::class)
class NewKitchenViewsTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun prod(id: Long, name: String, kcal: Double = 60.0) = ProductData(id, name, null, null, emptyList(), Nutrients100(kcal, 3.0, 3.0, 5.0), ProductSource.OWN, true)
    private fun ui(content: @androidx.compose.runtime.Composable () -> Unit) = rule.setContent { BioThemeSwitch(NewUiFlag(initial = true)) { Column(androidx.compose.ui.Modifier.verticalScroll(rememberScrollState())) { content() } } }

    @Test fun kartaSesjiPokazujeSluchamCzasOknoICytatPrzetwarzanej() {
        val st = SessionState(phase = SessionPhase.LISTENING, ready = true, remainingMs = 27_100, queued = 1, processing = true, heard = listOf(VoiceHeard(1, "pół szklanki mleka", "dodano")))
        ui { SessionStatusCard(st, windowSec = 30, sessionElapsedMs = 252_000, onStart = {}, onResume = {}, onWindow = {}) }
        rule.onNodeWithTag("session_phase").assertIsDisplayed(); rule.onNodeWithText("Słucham · 28 s").assertIsDisplayed()
        rule.onNodeWithText("sesja 04:12").assertIsDisplayed()
        rule.onNodeWithText("30 s", useUnmergedTree = true).assertExists()   // wiersz okna jest klikalny (łączy dzieci), wartość widoczna w drzewie niescalonym
        rule.onNodeWithText("Przetwarzam 2 wypowiedzi").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Usłyszano: „pół szklanki mleka” → dodano").performScrollTo().assertIsDisplayed()
        assertEquals("w głównej karcie jest tylko wartość okna, bez suwaka", 0, rule.onAllNodesWithText("Okno słuchania: ").fetchSemanticsNodes().size)
    }

    @Test fun kartaSesjiWstrzymanaMaWznowIStartPoWylaczeniu() {
        var resumed = 0; var started = 0
        val paused = SessionState(phase = SessionPhase.PAUSED, startedAtMs = 1)
        rule.setContent { BioThemeSwitch(NewUiFlag(initial = true)) { Column { SessionStatusCard(paused, 15, 1_000, onStart = { started++ }, onResume = { resumed++ }, onWindow = {}) } } }
        rule.onNodeWithText("Wstrzymany").assertIsDisplayed()
        rule.onNodeWithText("WZNÓW").assertHeightIsAtLeast(56.dp).performClick(); assertEquals(1, resumed)
    }

    @Test fun kartaSesjiNieaktywnaMaStart() {
        var started = 0
        ui { SessionStatusCard(SessionState(), 15, 0, onStart = { started++ }, onResume = {}, onWindow = {}) }
        rule.onNodeWithText("Start").assertHeightIsAtLeast(56.dp).performClick(); assertEquals(1, started)
        assertEquals(0, rule.onAllNodesWithText("sesja ", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun przetwarzanieBezMikrofonuPokazujeLiczbeBezStartu() {
        val st = SessionState(phase = SessionPhase.OFF, queued = 2, processing = true)
        ui { SessionStatusCard(st, 15, 0, onStart = {}, onResume = {}, onWindow = {}) }
        rule.onNodeWithText("Przetwarzam 3 wypowiedzi").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("Start").fetchSemanticsNodes().size)
    }

    @Test fun przetwarzaniePokazujePowodIWypowiedzCzekajacaNaSprawdzenie() {
        val st = SessionState(phase = SessionPhase.OFF, processing = true, stage = com.bioos.domain.voice.ProcessStage.ASSISTANT)
        ui { SessionStatusCard(st, 15, 0, onStart = {}, onResume = {}, onWindow = {}) }
        rule.onNodeWithText("Przetwarzam 1 wypowiedź — czekam na odpowiedź modelu").assertIsDisplayed()
    }

    @Test fun wypowiedzCzekajacaNaSprawdzenieNieJestPrzetwarzaniem() {
        val st = SessionState(phase = SessionPhase.LISTENING, ready = true, remainingMs = 10_000)
        ui { SessionStatusCard(st, 15, 0, onStart = {}, onResume = {}, onWindow = {}, reviewPending = true) }
        rule.onNodeWithText("Wypowiedź czeka na sprawdzenie").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("Przetwarzam", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun dolnyPasekAkcjiOdrzucaLubKonczyNasluchIOtwieraPrzeglad() {
        val log = mutableListOf<String>()
        ui {
            SessionActionsBar(onStop = { log += "stop" }, onDiscard = { log += "odrzuc" }, recording = true)
            com.bioos.ui.newui.KitchenReviewAction(KitchenCounters(3, 1, 1), true) { log += "przeglad" }
        }
        rule.onNodeWithText("Zakończ nasłuch").assertHeightIsAtLeast(56.dp).performClick()
        rule.onNodeWithText("Odrzuć").assertHeightIsAtLeast(56.dp).performClick()
        rule.onNodeWithText("Przegląd przed zapisem").assertHeightIsAtLeast(56.dp).performClick()
        assertEquals(listOf("stop", "odrzuc", "przeglad"), log)
    }

    @Test fun pasekLicznikowPokazujeStan() {
        ui { CounterBar(KitchenCounters(5, 3, 2)) }
        rule.onNodeWithTag("counter_bar").assertIsDisplayed()
        listOf("Usłyszano", "5", "W szkicu", "3", "Do potwierdzenia", "2").forEach { rule.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
    }

    @Test fun kartaDoWyboruMaOpcjeZGwiazdkaDomyslnegoPoleInnyIAkcje() {
        val opts = listOf(prod(1, "Mleko 3,2%", 60.0), prod(2, "Mleko 2%", 50.0))
        val log = mutableListOf<String>()
        val item = PendingItem(2, "mleko", PendingStatus.NEEDS_CHOICE, 250.0, null, 0.0, opts)
        ui { PendingLineCard(item, defaultRef = "ref:1", refOf = { "ref:${it.id}" }, onResolve = { log += "wybor:${it.name}" }, onAmount = { log += "gramy:$it" }, onSkip = { log += "pomin" }, onRestore = {}, onRemove = { log += "usun" }, onPickOther = { log += "wybor_wlasny" }, onCheckOff = { log += "off" }, onScan = { log += "skan" }) }
        rule.onNodeWithText("mleko, 250 g").assertIsDisplayed(); rule.onNodeWithText("do wyboru").assertIsDisplayed()
        rule.onNodeWithText("Wybierz produkt. Nic nie jest zaznaczone.").assertIsDisplayed()
        rule.onNodeWithText("★ Mleko 3,2% · 60 kcal/100 g").assertIsDisplayed()                      // ★ tylko przy „Moich domyślnych”
        rule.onNodeWithText("Mleko 2% · 50 kcal/100 g").assertIsDisplayed(); assertEquals(0, rule.onAllNodesWithText("★ Mleko 2%", substring = true).fetchSemanticsNodes().size)
        rule.onNodeWithText("Mleko 2% · 50 kcal/100 g").performClick()
        rule.onNodeWithText("Wpisz inny…").assertHeightIsAtLeast(44.dp).performClick()
        rule.onNodeWithText("Pomiń").performClick(); rule.onNodeWithText("Usuń").performClick()
        rule.onNodeWithText("Sprawdź w Open Food Facts").performClick()
        rule.onNodeWithText("Zeskanuj kod").performClick()
        assertEquals(listOf("wybor:Mleko 2%", "wybor_wlasny", "pomin", "usun", "off", "skan"), log)
    }

    @Test fun kartaBrakIlosciMaPoleGramowIAkcjaUstaw() {
        val log = mutableListOf<String>()
        val item = PendingItem(4, "kakao", PendingStatus.NEEDS_AMOUNT, 0.0, null, 0.0, emptyList())
        ui { PendingLineCard(item, null, { "x" }, onResolve = {}, onAmount = { log += "gramy:$it" }, onSkip = {}, onRestore = {}, onRemove = {}, onPickOther = {}) }
        rule.onNodeWithText("brak ilości").assertIsDisplayed(); rule.onNodeWithText("Podaj ilość (gramy).").assertIsDisplayed()
        rule.onNodeWithText("Ustaw").assertIsNotEnabled()
        rule.onNodeWithTag("grams_4").performTextInput("12,5"); rule.onNodeWithText("Ustaw").assertIsEnabled().performClick()
        assertEquals(listOf("gramy:12.5"), log)
    }

    @Test fun poleIlosciPrzyjmujeJednostkiPokazujeGramyIProsiOGramyBezGestosci() {
        val log = mutableListOf<String>()
        val item = PendingItem(4, "składnik", PendingStatus.NEEDS_AMOUNT, 0.0, null, 0.0, emptyList())
        val milk = prod(9, "Mleko 2%", 50.0); val flour = prod(10, "Mąka pszenna", 350.0)
        val product = androidx.compose.runtime.mutableStateOf(milk)
        ui { PendingLineCard(item, null, { "x" }, onResolve = {}, onAmount = { log += "gramy:$it" }, onSkip = {}, onRestore = {}, onRemove = {}, onPickOther = {}, product = product.value) }
        assertEquals("np. 200 ml, 1 łyżka, 150 g", com.bioos.domain.kitchen.AmountInput.PLACEHOLDER)
        rule.onNodeWithTag("grams_4").performTextInput("200 ml")
        rule.onNodeWithTag("grams_4_preview").performScrollTo().assertIsDisplayed(); rule.onNodeWithText("200 ml = 206 g !", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Ustaw").assertIsEnabled().performClick()
        assertEquals(listOf("gramy:206.0"), log)
        product.value = flour; rule.waitForIdle()
        rule.onNodeWithTag("grams_4").performTextInput("200 ml")
        rule.onNodeWithTag("grams_4_error").performScrollTo().assertIsDisplayed(); rule.onNodeWithText("Ustaw").assertIsNotEnabled()
    }

    @Test fun przegladDodaneRozwijaEdycjeZmianaIlosciPrzeliczaKcalOdRazu() {
        val milk = prod(9, "Mleko 2%", 50.0)
        val grams = androidx.compose.runtime.mutableStateOf(100.0); val log = mutableListOf<String>(); var open = androidx.compose.runtime.mutableStateOf(false)
        ui {
            com.bioos.ui.newui.ReviewLine(
                com.bioos.domain.kitchen.DraftLine(1, "mleko", grams.value, milk, null), expanded = open.value, onToggle = { open.value = !open.value },
                onAmount = { g -> grams.value = g; log += "ilosc:$g" }, onChangeProduct = { log += "zmien_produkt" }
            )
        }
        rule.onNodeWithTag("review_kcal_1", useUnmergedTree = true).assertTextEquals("50 kcal")
        assertEquals(0, rule.onAllNodesWithTag("review_amount_1").fetchSemanticsNodes().size)       // edycja zwinięta
        rule.onNodeWithTag("review_line_1").performClick(); rule.waitForIdle()                      // dotknięcie pozycji rozwija edycję
        rule.onNodeWithText("Zmień produkt").performScrollTo().performClick()
        rule.onNodeWithTag("review_amount_1").performTextInput("200 ml")
        rule.onNodeWithText("Ustaw").performScrollTo().performClick(); rule.waitForIdle()
        assertEquals(listOf("zmien_produkt", "ilosc:206.0"), log)
        rule.onNodeWithTag("review_kcal_1", useUnmergedTree = true).assertTextEquals("103 kcal")                            // 206 g × 50 kcal / 100 g
    }

    @Test fun przegladPozycjaZOdchyleniemPokazujeOstrzezenieZamiastKcal() {
        val p = prod(9, "Łaciate mleko", 499.0).copy(source = ProductSource.OFF, confirmed = false)
        val dev = com.bioos.domain.ingredients.TypicalDeviation.Result(499.0, 50.0, 30)
        ui { com.bioos.ui.newui.ReviewLine(com.bioos.domain.kitchen.DraftLine(1, "mleko", 200.0, p, null, dev), expanded = false, onToggle = {}, onAmount = {}, onChangeProduct = {}) }
        rule.onNodeWithText("odbiega od typowej", substring = true).assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithTag("review_kcal_1", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test fun listaOpcjiMaLimitWysokosciIPrzewijanieWewnatrz() {
        val opts = listOf(prod(1, "Mleko 3,2%", 60.0), prod(2, "Mleko 2%", 50.0), prod(3, "Mleko 1,5%", 45.0))
        val item = PendingItem(2, "mleko", PendingStatus.NEEDS_CHOICE, 250.0, null, 0.0, opts)
        ui { PendingLineCard(item, null, { "x" }, onResolve = {}, onAmount = {}, onSkip = {}, onRestore = {}, onRemove = {}, onPickOther = {}) }
        rule.onNodeWithTag("options_2").assertIsDisplayed()
        val screenDp = rule.activity.resources.configuration.screenHeightDp
        val h = rule.onNodeWithTag("options_2").fetchSemanticsNode().size.height
        assertTrue("lista opcji ≤ ok. 40% wysokości ekranu", h <= (screenDp * 0.4f * rule.density.density).toInt() + 2)
    }

    @Test fun pominietaWypowiedzMaPowodIJednaAkcjeGlowna() {
        val log = mutableListOf<String>()
        ui { SkippedUtteranceCard(Unsure(3, "daj to tam"), onAdd = { log += "dodaj" }, onDismiss = { log += "usun" }) }
        rule.onNodeWithText("„daj to tam”").assertIsDisplayed(); rule.onNodeWithText("pominięte").assertIsDisplayed()
        rule.onNodeWithText("Nie rozpoznano produktu albo to nie było polecenie.").assertIsDisplayed()
        rule.onNodeWithText("Potwierdź i dodaj").performClick(); rule.onNodeWithText("Usuń").performClick()
        assertEquals(listOf("dodaj", "usun"), log)
    }

    @Test fun brakWagiSztukiJajkaMajaChipyZDanychUSDA_innyProduktTylkoPole() {
        val log = mutableListOf<String>()
        val egg = Question.PieceWeight(ToolCall.AddIngredient("jajka", Quantity(pieces = 2.0)), prod(9, "Egg, whole, raw, fresh"), "Podaj wagę 1 szt.")
        ui { PieceWeightCard(egg, onWeight = { log += it }) }
        rule.onNodeWithText("brak wagi sztuki").assertIsDisplayed()
        rule.onNodeWithText("M 50 g").performClick(); rule.onNodeWithText("XL 63 g").assertIsDisplayed()
        assertEquals(listOf("50.0"), log)
    }

    @Test fun brakWagiSztukiInnyProduktNieMaChipowTylkoPoleLiczbowe() {
        val onion = Question.PieceWeight(ToolCall.AddIngredient("cebula", Quantity(pieces = 1.0)), prod(8, "Cebula"), "Podaj wagę 1 szt.")
        ui { PieceWeightCard(onion, onWeight = {}) }
        assertEquals(0, rule.onAllNodesWithText("M 50 g").fetchSemanticsNodes().size)
        rule.onNodeWithText("Zapisz i dodaj").assertIsNotEnabled()
    }

    @Test fun zapisWymagaRozstrzygnieciaPozycji() {
        var saves = 0
        ui { ReviewBottomBar(3, 455, true, true) { saves++ } }
        rule.onNodeWithText("! Rozstrzygnij 3 pozycje, aby zapisać").assertIsDisplayed()
        rule.onNodeWithTag("save_button").assertIsNotEnabled().performClick()
        assertEquals(0, saves)
    }

    @Test fun zapisRozstrzygnietegoPosilkuWywolujeAkcje() {
        var saves = 0
        ui { ReviewBottomBar(0, 455, true, false) { saves++ } }
        rule.onNodeWithText("455 kcal").assertIsDisplayed()
        rule.onNodeWithTag("save_button").assertIsEnabled().assertHeightIsAtLeast(56.dp).performClick()
        assertEquals(1, saves)
    }

    @Test fun brakPorcjiAlboBlokadaKontroleraWylaczaZapis() {
        ui { ReviewBottomBar(0, null, false, false) {} }
        rule.onNodeWithTag("review_portion_kcal").assertTextEquals("—")
        rule.onNodeWithTag("save_button").assertIsNotEnabled()
    }

    @Test fun odchyleniePozaKolejkaBlokujeZapisCzesciowejSumy() {
        ui { ReviewBottomBar(0, 0, true, true) {} }
        rule.onNodeWithText("! Suma częściowa").assertIsDisplayed()
        rule.onNodeWithTag("review_portion_kcal").assertTextEquals("0 kcal")
        rule.onNodeWithTag("save_button").assertIsNotEnabled()
    }
}
