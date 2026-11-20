package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.domain.kitchen.ChatMessage
import com.bioos.domain.kitchen.ChatRole
import com.bioos.ui.kitchen.MessageBubble
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Komunikaty czatu Kuchni: „Pominięte (…)” z widocznym powodem oraz „BEZ ILOŚCI” z pytaniem o gramy — widoczne w bąbelku „Z aplikacji”. */
@RunWith(AndroidJUnit4::class)
class ChatMessagesTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun show(text: String) = rule.setContent { Column { MessageBubble(ChatMessage(1, 1, ChatRole.ASSISTANT, text, 0L)) } }

    @Test fun pominieteMaWidocznyPowod() {
        show("Z aplikacji:\n• Dodano 1 składnik (1 z bazy).\nPominięte (to nie jest składnik z ilością — rozmowa/komentarz): „umyłeś już łazienkę?”")
        rule.onNodeWithText("Pominięte (to nie jest składnik z ilością", substring = true).assertIsDisplayed()
        rule.onNodeWithText("umyłeś już łazienkę?", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Z aplikacji (liczy kod, nie model)").assertIsDisplayed()
    }

    @Test fun brakIlosciPytaOGramy() {
        show("Z aplikacji:\n• „Pieprz czarny” dodany do szkicu BEZ ILOŚCI. „2 łyżki pieprz”: nie znam gęstości ani wagi tej miary — podaj gramy albo ml.")
        rule.onNodeWithText("BEZ ILOŚCI", substring = true).assertIsDisplayed()
        rule.onNodeWithText("podaj gramy albo ml", substring = true).assertIsDisplayed()
    }
}
