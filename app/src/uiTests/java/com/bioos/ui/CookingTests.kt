package com.bioos.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.ui.cooking.CookingModeScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** „Gotuj” bez wywrotki: kroki bez czasu, z godziną słowami i z „N min” (regex niedostępny na Androidzie wywracał aplikację na kroku bez minut). */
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
        rule.onNodeWithText("Krok 1 z 5").assertIsDisplayed()
        repeat(4) { rule.onNodeWithText("Dalej").performClick() }
        rule.onNodeWithText("Krok 5 z 5").assertIsDisplayed()
        rule.onNodeWithText("Wstecz").performClick()
        rule.onNodeWithText("Krok 4 z 5").assertIsDisplayed()
        rule.onNodeWithText("Zakończ").performClick()
        assert(closed)
    }

    @Test fun zmianaPorcjiPrzeliczaSkladnikiWWidoku() {
        rule.setContent { CookingModeScreen(recipe, onClose = {}) }
        rule.onNodeWithText("Składniki").performClick()
        rule.onNodeWithText("• Twaróg: 250 g").assertIsDisplayed()
        rule.onNodeWithText("+").performClick()                                 // 6 → 7 porcji
        rule.onNodeWithText("• Twaróg: 291,7 g").assertIsDisplayed()
    }
}
