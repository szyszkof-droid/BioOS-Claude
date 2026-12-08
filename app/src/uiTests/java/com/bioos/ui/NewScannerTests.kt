package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.products.LookupResult
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.NewScannerScreen
import com.bioos.ui.newui.NewUiFlag
import com.bioos.ui.newui.ScannerDiaryPorts
import com.bioos.data.dishes.DishService
import com.bioos.data.products.ScanLogResult
import com.bioos.domain.dishes.Macros
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Plansza skanera (2f1): bez zgody na aparat = komunikat + EAN ręcznie, wynik z kartą (OFF !, kcal/B/T/W, „Potwierdzone…”, ilość), nieznany kod → zakładka Etykieta z kodem, „Użyj w Kuchni” bez zapisu. */
@RunWith(AndroidJUnit4::class)
class NewScannerTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val events = mutableListOf<String>()
    @org.junit.Before fun loadTypical() {
        val assets = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.assets
        com.bioos.domain.ingredients.TypicalReference.set = assets.open("typical_off.tsv").bufferedReader().useLines {
            com.bioos.domain.ingredients.TypicalOffAsset.parse(it)
        }
    }
    @org.junit.After fun clearTypical() { com.bioos.domain.ingredients.TypicalReference.set = com.bioos.domain.ingredients.TypicalSet.EMPTY }
    private val milk = ProductData(7, "Mleko", "Łaciate", "5900820000554", emptyList(), Nutrients100(60.5, 3.2, 3.2, 4.8), ProductSource.OFF, false, pieceWeightG = 250.0)

    private fun show(camera: Boolean = false, result: LookupResult = LookupResult.Local(milk)) = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = true)) {
            NewScannerScreen(
                cameraAvailable = camera, cameraNote = "Bez zgody na aparat nie zeskanuję kodu — możesz go wpisać ręcznie.", onRequestCamera = { events += "zgoda" },
                lookup = { events += "szukaj:$it"; result }, confirmProduct = { events += "potwierdz:$it"; true }, loadProduct = { milk.copy(confirmed = true) },
                onUseInKitchen = { p, g -> events += "kuchnia:${p.id}:$g" }, labelTab = { code, _, _ -> Text("ETYKIETA:$code") }, onClose = { events += "zamknij" },
                camera = { Text("KAMERA") }
            )
        }
    }

    private val added = mutableListOf<String>()
    private fun showDiary(result: LookupResult = LookupResult.Local(milk.copy(confirmed = true, source = ProductSource.OWN)), initialMeal: com.bioos.domain.dishes.MealType? = null) = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = true)) {
            NewScannerScreen(
                cameraAvailable = false, cameraNote = null, onRequestCamera = {},
                lookup = { result }, confirmProduct = { true }, loadProduct = { milk.copy(confirmed = true) },
                onUseInKitchen = { p, g -> events += "kuchnia:${p.id}:$g" }, labelTab = { _, _, _ -> Text("ETYKIETA") }, onClose = {},
                initialMeal = initialMeal, diary = ScannerDiaryPorts(
                    preview = { _, g -> DishService.ProductPreview(Macros(g * 0.6, 3.0, 3.0, 5.0), false, true) },
                    add = { p, ready, meal -> added += "${p.id}:${ready.grams}:${meal.id}"; ScanLogResult.Added(11, "Mleko", 120, 1530, false) },
                    undo = { added += "cofnij:$it"; true }
                )
            )
        }
    }
    private fun find(ean: String = "5900820000554") { rule.onNodeWithTag("scanner_ean").performTextInput(ean); rule.onNodeWithTag("scanner_search").performClick(); rule.waitForIdle() }

    @Test fun dziennikPrzyciskNieaktywnyDoPodaniaIlosciIPosilku() {
        showDiary(); find()
        rule.onNodeWithTag("scan_add_diary").assertIsNotEnabled(); rule.onNodeWithTag("scan_add_diary").assertTextContains("Podaj ilość")
        rule.onNodeWithTag("scan_amount").performTextInput("200 g"); rule.waitForIdle()
        rule.onNodeWithTag("scan_add_diary").assertTextContains("Wybierz posiłek"); rule.onNodeWithTag("scan_add_diary").assertIsNotEnabled()
        rule.onNodeWithText("Obiad").performScrollTo().assertIsDisplayed().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("scan_add_diary").assertIsEnabled()
        rule.mainClock.advanceTimeBy(400); rule.waitForIdle()
        rule.onNodeWithTag("scan_preview").assertTextContains("kcal", substring = true)            // podgląd z silnika dań
    }

    @Test fun dodanieDoDziennikaPokazujeKarteDodanoZSumaDniaIOknemCofania() {
        showDiary(); find()
        rule.onNodeWithTag("scan_amount").performTextInput("200 g"); rule.onNodeWithText("Obiad").performScrollTo().assertIsDisplayed().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("scan_add_diary").performScrollTo().assertIsDisplayed().performClick(); rule.waitForIdle()
        assertEquals(listOf("7:200.0:LUNCH"), added)
        rule.onNodeWithTag("scan_added_text").assertTextContains("Dodano do dziennika: Mleko (120 kcal)")
        rule.onNodeWithTag("scan_added_today").assertTextContains("Dziś razem: 1 530 kcal")
        rule.onNodeWithTag("scan_undo").assertIsDisplayed()
        rule.onNodeWithTag("scan_result").assertDoesNotExist()                                     // plansza gotowa na następny produkt
        rule.mainClock.advanceTimeBy(8_200); rule.waitForIdle()
        rule.onNodeWithTag("scan_undo").assertDoesNotExist()                                       // okno cofania 8 s minęło
        rule.onNodeWithTag("scan_added_text").assertIsDisplayed()                                  // informacja zostaje
    }

    @Test fun wejscieZKolacjiPrzekazujeKolacjeDoZapisuPoPodaniuIlosci() {
        showDiary(initialMeal = com.bioos.domain.dishes.MealType.DINNER)
        find()
        rule.onNodeWithTag("scan_add_diary").assertIsNotEnabled()
        rule.onNodeWithTag("scan_amount").performTextInput("200 g")
        rule.onNodeWithTag("scan_add_diary").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals(listOf("7:200.0:DINNER"), added)
    }

    @Test fun cofniecieWolaUndoIPokazujeCofnieto() {
        showDiary(); find()
        rule.onNodeWithTag("scan_amount").performTextInput("100 g"); rule.onNodeWithText("Obiad").performScrollTo().assertIsDisplayed().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("scan_add_diary").performScrollTo().assertIsDisplayed().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("scan_undo").performClick(); rule.waitForIdle()
        assertEquals("cofnij:11", added.last()); rule.onNodeWithTag("scan_added_text").assertTextEquals("Cofnięto: Mleko")
        rule.onNodeWithTag("scan_undo").assertDoesNotExist()
    }

    @Test fun odchylenie108BlokujeDopokiNiePotwierdzone() {
        val dev = milk.copy(name = "Łaciate mleko", nutrients = Nutrients100(499.0, 26.0, 27.0, 38.0), confirmed = false)
        showDiary(LookupResult.Fetched(dev)); find()
        rule.onNodeWithTag("scan_amount").performTextInput("100 g"); rule.onNodeWithText("Obiad").performScrollTo().assertIsDisplayed().performClick(); rule.waitForIdle()
        rule.onNodeWithTag("scan_add_diary").assertTextContains("Najpierw potwierdź z opakowaniem"); rule.onNodeWithTag("scan_add_diary").assertIsNotEnabled()
        rule.onNodeWithTag("scan_use").assertExists()                                          // „Użyj w Kuchni” zostaje jako druga opcja
    }

    @Test fun wyszukiwanieNadKartaWynikuWybranyProduktDajeKarte() {
        rule.setContent {
            BioThemeSwitch(NewUiFlag(initial = true)) {
                NewScannerScreen(
                    cameraAvailable = false, cameraNote = "Bez zgody", onRequestCamera = {}, lookup = { LookupResult.Failed("x") }, confirmProduct = { true }, loadProduct = { null },
                    onUseInKitchen = { _, _ -> }, labelTab = { _, _, _ -> }, onClose = {}, startInSearch = true,
                    searchBar = { onPicked, _ -> androidx.compose.material3.TextButton(onClick = { onPicked(milk.copy(confirmed = true, source = ProductSource.OWN)) }) { Text("WYBIERZ_MLEKO") } },
                    diary = null, initialMeal = com.bioos.domain.dishes.MealType.SECOND_BREAKFAST
                )
            }
        }
        rule.onNodeWithText("Dodaj produkt · Drugie śniadanie").assertIsDisplayed()
        rule.onNodeWithTag("scanner_search_bar").assertIsDisplayed()
        rule.onNodeWithTag("scanner_no_camera").assertDoesNotExist()                                // w trybie wyszukiwania nie ma karty „brak aparatu”
        rule.onNodeWithText("WYBIERZ_MLEKO").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("scan_result").assertIsDisplayed()
    }

    @Test fun wybranySzacunekMoznaPoprawicUsunacLubWrocicDoZapytania() {
        var product = milk.copy(name = "twaro", source = ProductSource.AI_ESTIMATE)
        val edited = androidx.compose.runtime.mutableStateOf(false)
        var deleted: Long? = null
        rule.setContent {
            BioThemeSwitch(NewUiFlag(initial = true)) {
                NewScannerScreen(false, null, {}, { LookupResult.Failed("x") }, { false }, { product },
                    { _, _ -> }, { _, _, _ -> }, {}, startInSearch = true,
                    searchBar = { pick, _ ->
                        val q = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
                        androidx.compose.foundation.layout.Column {
                            androidx.compose.material3.OutlinedTextField(q.value, { q.value = it })
                            androidx.compose.material3.TextButton(onClick = { pick(product) }) { Text("Wynik testowy") }
                        }
                    },
                    onEdit = { edited.value = true }, deleteProduct = { deleted = it },
                    editor = if (!edited.value) null else ({
                        androidx.compose.material3.TextButton(onClick = { product = product.copy(name = "Twaróg"); edited.value = false }) { Text("Zapisz zmianę") }
                    }))
            }
        }
        rule.onNodeWithText("Kod kreskowy").assertDoesNotExist()
        rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("twaro")
        rule.onNodeWithText("Wynik testowy").performClick()
        rule.onNodeWithText("Edytuj produkt").performClick()
        rule.onNodeWithText("Zapisz zmianę").performClick()
        rule.onNodeWithText("Twaróg", substring = true).assertExists()
        rule.onNodeWithText("Wróć do wyboru produktu").performClick()
        rule.onNodeWithText("twaro").assertExists()
        rule.onNodeWithText("Wynik testowy").performClick()
        rule.onNodeWithText("Usuń produkt").performClick()
        rule.onNodeWithText("Anuluj").performClick()
        org.junit.Assert.assertNull(deleted)
        rule.onNodeWithText("Usuń produkt").performClick()
        rule.onNodeWithText("Usuń").performClick()
        rule.onNodeWithText("twaro").assertExists()
        org.junit.Assert.assertEquals(product.id, deleted)
    }

    @Test fun wTrybieWyszukiwaniaNieMaKartyBrakAparatuPoWyborzeProduktu() {
        rule.setContent {
            BioThemeSwitch(NewUiFlag(initial = true)) {
                NewScannerScreen(
                    cameraAvailable = false, cameraNote = "Bez zgody", onRequestCamera = {}, lookup = { LookupResult.Failed("x") }, confirmProduct = { true }, loadProduct = { null },
                    onUseInKitchen = { _, _ -> }, labelTab = { _, _, _ -> }, onClose = {}, startInSearch = true,
                    searchBar = { onPicked, _ -> androidx.compose.material3.TextButton(onClick = { onPicked(milk.copy(confirmed = true, source = ProductSource.OWN)) }) { Text("WYBIERZ") } }
                )
            }
        }
        rule.onNodeWithText("WYBIERZ").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("scan_result").assertIsDisplayed()
        rule.onNodeWithTag("scanner_no_camera").assertDoesNotExist(); rule.onNodeWithTag("scanner_allow_camera").assertDoesNotExist()
    }

    @Test fun produktZapisanyZEtykietyPokazujeSieNaKarcieZPrzyciskiemDziennika() {
        val saved = milk.copy(confirmed = true, source = ProductSource.OWN, name = "Z etykiety")
        rule.setContent {
            BioThemeSwitch(NewUiFlag(initial = true)) {
                NewScannerScreen(
                    cameraAvailable = false, cameraNote = null, onRequestCamera = {}, lookup = { LookupResult.NotFound("5900000000008") }, confirmProduct = { true }, loadProduct = { if (it == 7L) saved else null },
                    onUseInKitchen = { _, _ -> }, labelTab = { _, onSaved, done -> androidx.compose.material3.TextButton(onClick = { onSaved(7L); done("Zapisano") }) { Text("ZAPISZ_ETYKIETE") } }, onClose = {},
                    diary = ScannerDiaryPorts(preview = { _, _ -> null }, add = { _, _, _ -> ScanLogResult.Rejected("x") }, undo = { true })
                )
            }
        }
        find("5900000000008")                                                   // nieznany kod → zakładka Etykieta
        rule.onNodeWithText("ZAPISZ_ETYKIETE").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("scan_result").assertIsDisplayed(); rule.onNodeWithTag("scan_add_diary").assertIsNotEnabled()   // dziennik tylko przyciskiem, po wyborze ilości i posiłku
    }

    @Test fun bezDziennikaZostajeStaryUkladKarty() {
        show(); find()
        rule.onNodeWithTag("scan_add_diary").assertDoesNotExist(); rule.onNodeWithTag("scan_use").performScrollTo().assertIsDisplayed()
    }

    @Test fun bezAparatuPokazujeKomunikatIPolaEan() {
        show()
        rule.onNodeWithTag("scanner_no_camera").assertIsDisplayed(); rule.onNodeWithTag("scanner_ean").assertIsDisplayed()
        rule.onNodeWithTag("scanner_allow_camera").performClick(); assertEquals(listOf("zgoda"), events)
    }

    @Test fun zAparatemJestOknoKamery() { show(camera = true); rule.onNodeWithTag("scanner_camera").assertIsDisplayed() }

    @Test fun wpisanyEanDajeKarteZPrzecinkiemOffIIlosciaPoJednostkach() {
        show()
        rule.onNodeWithTag("scanner_ean").performTextInput("5900820000554"); rule.onNodeWithTag("scanner_search").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("scan_result").assertIsDisplayed()
        rule.onNodeWithText("OFF !", substring = true).assertIsDisplayed(); rule.onNodeWithText("60,5", substring = true).assertIsDisplayed()
        rule.onNodeWithTag("scan_confirm").assertIsDisplayed(); rule.onNodeWithTag("scan_portion_chip").assertTextContains("1 porcja (250 g)")
        rule.onNodeWithTag("scan_use").assertIsEnabled()                                  // puste pole = „bez ilości”
        rule.onNodeWithTag("scan_portion_chip").performScrollTo().assertIsDisplayed().performClick(); rule.onNodeWithTag("scan_use").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf("szukaj:5900820000554", "kuchnia:7:250.0"), events)           // tylko szukanie i przejście do Kuchni, żadnego zapisu
    }

    @Test fun nieprawidlowaIloscBlokujeUzycie() {
        show(); rule.onNodeWithTag("scanner_ean").performTextInput("5900820000554"); rule.onNodeWithTag("scanner_search").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("scan_amount").performTextInput("abc xyz"); rule.onNodeWithTag("scan_use").assertIsNotEnabled()
    }

    @Test fun potwierdzenieZOpakowaniaWolaIstniejacyMechanizm() {
        show(); rule.onNodeWithTag("scanner_ean").performTextInput("5900820000554"); rule.onNodeWithTag("scanner_search").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("scan_confirm").performClick(); rule.waitForIdle()
        assertEquals("potwierdz:7", events.last())
    }

    @Test fun nieznanyKodPrzelaczaNaEtykieteZKodem() {
        show(result = LookupResult.NotFound("5900000000000"))
        rule.onNodeWithTag("scanner_ean").performTextInput("5900000000000"); rule.onNodeWithTag("scanner_search").performClick(); rule.waitForIdle()
        rule.onNodeWithText("ETYKIETA:5900000000000").assertIsDisplayed()
    }
}
