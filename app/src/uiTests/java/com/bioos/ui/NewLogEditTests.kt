package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.dishes.LogEditPreview
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.kitchen.AmountResult
import com.bioos.domain.nutrition.LogEditInputs
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.NewLogEditScreen
import com.bioos.ui.newui.NewUiFlag
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Plansza „Dziennik: edycja wpisu” (2e1): nagłówek, pola ilości z jednostkami, „Razem po zmianach”, przyciski Zapisz / Anuluj / Usuń wpis. */
@RunWith(AndroidJUnit4::class)
class NewLogEditTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val events = mutableListOf<String>()
    private val refs = listOf(IngredientRef(1, "Ryż", 100.0), IngredientRef(2, "Olej", 10.0))

    private fun show(
        texts: List<String> = listOf("100", "10"), preview: LogEditPreview? = LogEditPreview.Ok(450, 8, 11, 80, 450), known: List<Boolean> = listOf(true, true),
        error: String? = null, saving: Boolean = false, canSave: Boolean = true, missing: Boolean = false, pickerOpen: Boolean = false
    ) = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = true)) {
            NewLogEditScreen(
                title = "TEST", subtitle = "śniadanie · 11:28 · dziś", loaded = true, missing = missing, names = refs.map { it.name }, known = known, texts = texts,
                results = LogEditInputs.results(refs, texts), preview = preview, error = error, saving = saving, canSave = canSave, pickerOpen = pickerOpen,
                onText = { i, v -> events += "text:$i:$v" }, onChangeProduct = { events += "product:$it" }, onRemove = { events += "remove:$it" },
                onSave = { events += "save" }, onCancel = { events += "cancel" }, onDelete = { events += "delete" }, picker = {}
            )
        }
    }

    @Test fun naglowekIPolaIlosciZGramamiZPrzechowanychSkladnikow() {
        show()
        rule.onNodeWithTag("edit_title").assertIsDisplayed()
        rule.onNodeWithText("śniadanie · 11:28 · dziś").assertIsDisplayed()
        rule.onNodeWithText("Ryż").assertIsDisplayed(); rule.onNodeWithText("Olej").assertIsDisplayed()
        rule.onNodeWithTag("log_amount_0").assertIsDisplayed()
    }

    @Test fun razemPoZmianachPokazujeSumyZSilnikaIKcalSprzedZmiany() {
        show(preview = LogEditPreview.Ok(810, 15, 11, 160, 450))
        rule.onNodeWithText("810 kcal  (było 450)").assertIsDisplayed()
        rule.onNodeWithText("B 15 g · T 11 g · W 160 g").assertIsDisplayed()
        rule.onNodeWithTag("edit_total").assertIsDisplayed()
    }

    @Test fun brakPodgladuPokazujeMyslnikAZapisJestNieaktywnyGdyNiePoprawne() {
        show(texts = listOf("abc", "10"), preview = null, canSave = false)
        rule.onNodeWithTag("log_amount_error_0").assertIsDisplayed()
        rule.onNodeWithText("— (popraw ilości, aby zobaczyć sumę)").assertIsDisplayed()
        rule.onNodeWithTag("edit_save").assertIsNotEnabled()
    }

    @Test fun poleIlosciZJednostkamiZmieniaTekstZdarzeniem() {
        show()
        rule.onNodeWithTag("log_amount_1").performTextReplacement("15 g")
        assertEquals(listOf("text:1:15 g"), events)
    }

    @Test fun przyciskiZmienProduktUsunSkladnikZapiszAnulujUsunWpis() {
        show()
        rule.onNodeWithTag("edit_line_0").assertIsDisplayed()
        assertEquals("po jednym „Zmień produkt” i „Usuń składnik” na składnik", listOf(2, 2), listOf(rule.onAllNodes(androidx.compose.ui.test.hasText("Zmień produkt")).fetchSemanticsNodes().size, rule.onAllNodes(androidx.compose.ui.test.hasText("Usuń składnik")).fetchSemanticsNodes().size))
        rule.onNodeWithTag("edit_save").assertIsEnabled().performClick()
        rule.onNodeWithTag("edit_cancel").performClick()
        rule.onNodeWithTag("edit_delete").performClick()
        assertEquals(listOf("save", "cancel", "delete"), events)
    }

    @Test fun produktUsunietyZBazyJestOznaczonyIOdrzuconePrzeliczenieMaKomunikat() {
        show(known = listOf(true, false), preview = LogEditPreview.Rejected("Nie znam produktów: Olej — wybierz produkt z bazy."))
        rule.onNodeWithText("produktu nie ma już w bazie — wybierz inny").assertIsDisplayed()
        rule.onNodeWithText("Nie znam produktów: Olej — wybierz produkt z bazy.").assertIsDisplayed()
    }

    @Test fun podczasWyboruProduktuPasekAkcjiJestSchowany() {
        show(pickerOpen = true)
        assertEquals(0, rule.onAllNodesWithTagCount("edit_save"))
    }

    @Test fun wpisBezSkladnikowMaWyjasnienie() {
        rule.setContent {
            BioThemeSwitch(NewUiFlag(initial = true)) {
                NewLogEditScreen("Ręczny", "obiad · 12:00 · dziś", true, true, emptyList(), emptyList(), emptyList(), emptyList(), null, null, false, false, false,
                    { _, _ -> }, {}, {}, {}, {}, {}, {})
            }
        }
        rule.onNodeWithText("Ten wpis nie ma zapisanych składników", substring = true).assertIsDisplayed()
    }

    @Test fun jednostkaZZalozeniemMaZnakWykrzyknika() {
        val r = LogEditInputs.results(listOf(IngredientRef(3, "Mleko", 100.0)), listOf("200 ml"))[0] as AmountResult.Ok
        assertEquals(true, r.assumed)
        rule.setContent {
            BioThemeSwitch(NewUiFlag(initial = true)) {
                NewLogEditScreen("TEST", "x", true, false, listOf("Mleko"), listOf(true), listOf("200 ml"), listOf(r), LogEditPreview.Ok(100, 1, 1, 1, 90), null, false, true, false,
                    { _, _ -> }, {}, {}, {}, {}, {}, {})
            }
        }
        rule.onNodeWithTag("log_amount_label_0").assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithTagCount(tag: String): Int =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().size

    // ---- 2e2: typ posiłku i godzina ----

    private fun showMeta(meta: com.bioos.ui.newui.NewLogMeta) = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = true)) {
            NewLogEditScreen("TEST", "śniadanie · 12:20 · dziś", true, false, refs.map { it.name }, listOf(true, true), listOf("100", "10"), LogEditInputs.results(refs, listOf("100", "10")),
                LogEditPreview.Ok(450, 8, 11, 80, 450), null, false, true, false, { _, _ -> }, {}, {}, {}, {}, {}, {}, meta)
        }
    }

    @Test fun typPosilkuIGodzinaSaWKarciePosilek() {
        showMeta(com.bioos.ui.newui.NewLogMeta("BREAKFAST", { events += "type:$it" }, "12:20", { events += "time:$it" }, null))
        rule.onNodeWithTag("edit_meta").assertIsDisplayed()
        rule.onNodeWithTag("log_time_hint").assertIsDisplayed()
        rule.onNodeWithTag("meal_LUNCH").performClick(); rule.onNodeWithTag("meal_NONE").performClick()
        rule.onNodeWithTag("log_time").performTextReplacement("13:05")
        assertEquals(listOf("type:LUNCH", "type:null", "time:13:05"), events)
    }

    @Test fun bladGodzinyJestPokazanyPrzyPolu() {
        showMeta(com.bioos.ui.newui.NewLogMeta(null, {}, "25:00", {}, "Wpisz godzinę jako gg:mm (np. 12:20)."))
        rule.onNodeWithTag("log_time_error").assertIsDisplayed()
    }

    @Test fun bezMetaKartyPosilekNieMa() {
        show()
        assertEquals(0, rule.onAllNodes(androidx.compose.ui.test.hasTestTag("edit_meta")).fetchSemanticsNodes().size)
    }

    // ---- 2e3: dodawanie składnika ----

    private fun scrollToTag(tag: String) { rule.onNode(androidx.compose.ui.test.hasScrollAction()).performScrollToNode(androidx.compose.ui.test.hasTestTag(tag)) }

    private fun showAdd(canSave: Boolean = true, add: () -> com.bioos.ui.newui.NewLogAdd) = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = true)) {
            NewLogEditScreen("TEST", "obiad · 12:20 · dziś", true, false, refs.map { it.name }, listOf(true, true), listOf("100", "10"), LogEditInputs.results(refs, listOf("100", "10")),
                LogEditPreview.Ok(450, 8, 11, 80, 450), null, false, canSave, false, { _, _ -> }, {}, {}, {}, {}, {}, {}, null, add())
        }
    }

    private fun add(name: String? = null, text: String = "", result: AmountResult? = null, canAdd: Boolean = false, atLimit: Boolean = false, onText: (String) -> Unit = { events += "text:$it" }) = com.bioos.ui.newui.NewLogAdd(
        name, text, result, canAdd, atLimit, { events += "start" }, onText, { events += "change" }, { events += "confirm" }, { events += "cancel" }
    )

    @Test fun przyciskDodajSkladnikOtwieraPasekWyboru() {
        showAdd { add() }
        scrollToTag("edit_add"); rule.onNodeWithTag("edit_add").assertIsDisplayed().performClick()
        assertEquals(listOf("start"), events)
    }

    @Test fun szkicNowegoSkladnikaMaProduktPoleIlosciIDodajNieaktywneBezIlosci() {
        showAdd(canSave = false) { add(name = "Makaron", result = null, canAdd = false) }
        scrollToTag("edit_add_card"); rule.onNodeWithTag("edit_add_card").assertIsDisplayed()
        rule.onNodeWithTag("add_name").assertIsDisplayed(); rule.onNodeWithTag("add_amount_hint").assertIsDisplayed()
        rule.onNodeWithTag("add_confirm").assertIsNotEnabled()
        rule.onNodeWithTag("edit_save").assertIsNotEnabled()                              // zapis zablokowany do dodania albo anulowania nowego składnika
        assertEquals("przycisk startu ukryty przy otwartym szkicu", 0, rule.onAllNodes(androidx.compose.ui.test.hasTestTag("edit_add")).fetchSemanticsNodes().size)
    }

    @Test fun brakGestosciPokazujeProsbeOGramy() {
        showAdd { add(name = "Mąka", text = "1 szklanka", result = AmountResult.Bad("„1 szklanka Mąka”: nie znam gęstości ani wagi tej miary — podaj gramy albo ml."), canAdd = false) }
        scrollToTag("add_amount_error"); rule.onNodeWithTag("add_amount_error").assertIsDisplayed(); rule.onNodeWithTag("add_confirm").assertIsNotEnabled()
    }

    @Test fun poprawnaIloscOdblokowujeDodajIZdarzenia() {
        val amount = androidx.compose.runtime.mutableStateOf("120")
        showAdd {
            val result = amount.value.toDoubleOrNull()?.let { AmountResult.Ok(it, "${amount.value} g", false) }
            add(name = "Makaron", text = amount.value, result = result, canAdd = result != null) {
                amount.value = it
                events += "text:$it"
            }
        }
        scrollToTag("add_amount_label"); rule.onNodeWithTag("add_amount_label").assertIsDisplayed()
        rule.onNodeWithTag("add_amount").performTextReplacement("150")
        rule.onNodeWithTag("add_confirm").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        rule.onNodeWithTag("add_cancel").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf("text:150", "confirm", "cancel"), events)
    }

    @Test fun limitSkladnikowZamiastPrzycisku() {
        showAdd { add(atLimit = true) }
        scrollToTag("edit_add_limit"); rule.onNodeWithTag("edit_add_limit").assertIsDisplayed()
        assertEquals(0, rule.onAllNodes(androidx.compose.ui.test.hasTestTag("edit_add")).fetchSemanticsNodes().size)
    }
}
