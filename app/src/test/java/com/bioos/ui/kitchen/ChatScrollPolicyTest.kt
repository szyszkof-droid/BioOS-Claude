package com.bioos.ui.kitchen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Skoki ekranu z diagnozy: widok nie przesuwa się przy wyborze produktu, usunięciu, „Cofnij” (nowa wiadomość/komunikat bez wysłania) ani gdy użytkownik ogląda szkic. */
class ChatScrollPolicyTest {
    private val viewport = 1000
    private val draftTop = 3000                       // szkic zaczyna się 3000 px od góry treści
    private val target = ChatScrollPolicy.target(draftTop, viewport)   // 3000 - 600 = 2400

    @Test fun `pozycja docelowa to ogon czatu i poczatek szkicu, nigdy ujemna`() {
        assertEquals(2400, target)
        assertEquals(0, ChatScrollPolicy.target(300, 1000))
    }

    @Test fun `uzytkownik wyslal wiadomosc - przewijamy zawsze`() {
        for (scroll in listOf(0, 1200, 2400, 3500)) assertTrue(ChatScrollPolicy.shouldScrollOnNewMessage(true, scroll, draftTop, viewport))
    }

    @Test fun `bez wyslania - przewijamy tylko gdy widok juz jest przy ogonie czatu`() {
        assertTrue("widok przy ogonie czatu", ChatScrollPolicy.shouldScrollOnNewMessage(false, target, draftTop, viewport))
        assertTrue(ChatScrollPolicy.shouldScrollOnNewMessage(false, target - 300, draftTop, viewport))
    }

    @Test fun `wybor produktu, usuniecie, Cofnij - uzytkownik ogladal szkic - widok stoi`() {
        // szkic oglądany: początek szkicu u góry okna (przewinięcie ≈ draftTop) albo głębiej
        for (scroll in listOf(draftTop, draftTop + 400, draftTop + 1500)) assertFalse("scroll=$scroll", ChatScrollPolicy.shouldScrollOnNewMessage(false, scroll, draftTop, viewport))
    }

    @Test fun `czytanie historii na gorze nie jest przewijane`() {
        assertFalse(ChatScrollPolicy.shouldScrollOnNewMessage(false, 200, draftTop, viewport))
    }

    @Test fun `brak pomiaru okna - nic nie robimy`() {
        assertFalse(ChatScrollPolicy.shouldScrollOnNewMessage(true, 0, 0, viewport))
        assertFalse(ChatScrollPolicy.shouldScrollOnNewMessage(true, 0, draftTop, 0))
    }
}
