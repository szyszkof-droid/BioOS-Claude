package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.ui.cooking.CookingModeScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** „Gotuj” bez wywrotki: ekran startowy ze składnikami, powrót do składników 1 klikiem bez utraty kroku i kroki z minutnikami. */
@RunWith(AndroidJUnit4::class)
class CookingTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val recipe = RecipeSnapshot(
        "Bułki testowe", 6, listOf(IngredientRef(1, "Twaróg", 250.0), IngredientRef(2, "Jajko", 120.0)),
        listOf("Rozgnieć twaróg widelcem.", "Rozgrzej piekarnik do 180 st. C.", "Odstaw na godzinę.", "Piecz 25-40 minut.", "Podaj z pół godziny odpoczynku, kwadrans później."),
    )

    @Test fun przechodziPrzezWszystkieKrokiBezWywrotkiIPokazujeNumeracje() {
        var closed = false
        rule.setContent { CookingModeScreen(recipe, onClose = { closed = true }) }
        rule.onNodeWithText("Lista składników · przed krokiem 1").assertIsDisplayed()
        rule.onNodeWithText("Zacznij gotować · Krok 1").performClick()
        rule.onNodeWithText("Krok 1 z 5").assertIsDisplayed()
        repeat(4) { rule.onNodeWithText("Dalej").performClick() }
        rule.onNodeWithText("Krok 5 z 5").assertIsDisplayed()
        rule.onNodeWithText("Wstecz").performClick()
        rule.onNodeWithText("Krok 4 z 5").assertIsDisplayed()
        // powrót 1 klikiem do składników i powrót dokładnie na krok 4
        rule.onNodeWithText("Składniki (2)").performClick()
        rule.onNodeWithText("• Twaróg: 250 g").assertIsDisplayed()
        rule.onNodeWithText("Wróć do kroku 4").performClick()
        rule.onNodeWithText("Krok 4 z 5").assertIsDisplayed()
        rule.onNodeWithText("Zakończ").performClick()
        assert(closed)
    }

    @Test fun zmianaPorcjiPrzeliczaSkladnikiWWidoku() {
        rule.setContent { CookingModeScreen(recipe, onClose = {}) }
        rule.onNodeWithText("• Twaróg: 250 g").assertIsDisplayed()
        rule.onNodeWithText("+").performClick()                                 // 6 → 7 porcji
        rule.onNodeWithText("• Twaróg: 291,7 g").assertIsDisplayed()
    }

    @Test fun firstStepCanReturnToIngredientsAndBack() {
        rule.setContent { CookingModeScreen(recipe) {} }
        rule.onNodeWithText("Zacznij gotować · Krok 1").performClick()
        rule.onNodeWithText("Składniki").performClick()
        rule.onNodeWithText("Wróć do kroku 1").performClick()
        rule.onNodeWithText("Krok 1 z 5").assertIsDisplayed()
    }

    @Test fun firstAndLastStepWithoutIngredients() {
        val bare = RecipeSnapshot("Bez listy", 1, emptyList(), List(18) { "Opis kroku ${it + 1}" })
        rule.setContent { CookingModeScreen(bare) {} }
        rule.onNodeWithText("Wstecz").assertIsNotEnabled()
        for (i in 1..18) {
            rule.onNodeWithText("Krok $i z 18").assertIsDisplayed()
            if (i < 18) rule.onNodeWithText("Dalej").performClick()
        }
        rule.onNodeWithText("Dalej").assertIsNotEnabled()
    }
}
