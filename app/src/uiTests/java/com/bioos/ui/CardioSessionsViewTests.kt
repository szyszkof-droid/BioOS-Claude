package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.domain.cardio.CardioSessionRow
import com.bioos.ui.cardio.CardioSessionsView
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Sekcja „Ostatnie sesje” (3.7b): wiersze, brak „Usuń” przy sesji trwającej, okno potwierdzenia z zatwierdzonym tekstem, anulowanie i usunięcie. */
@RunWith(AndroidJUnit4::class)
class CardioSessionsViewTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val deleted = mutableListOf<Long>()
    private val done = CardioSessionRow(1, 1_700_000_000_000L, 1_700_000_720_000L, 3210.0)
    private val running = CardioSessionRow(2, 1_700_100_000_000L, null, 0.0)

    private fun show(rows: List<CardioSessionRow>, message: String? = null) = rule.setContent { CardioSessionsView(rows, message, onDelete = { deleted += it }) }

    @Test fun pustaListaMowiZeNieMaSesji() {
        show(emptyList()); rule.onNodeWithTag("cardio_sessions_empty").assertTextContains("Brak zapisanych sesji."); rule.onNodeWithTag("cardio_sessions").assertIsDisplayed()
    }

    @Test fun wierszePokazujaDateCzasIDystans_sesjaTrwajacaNieMaPrzyciskuUsun() {
        show(listOf(running, done))
        rule.onNodeWithTag("cardio_session_text_1").assertTextContains("12 min", substring = true); rule.onNodeWithTag("cardio_session_text_1").assertTextContains("3,21 km", substring = true)
        rule.onNodeWithTag("cardio_session_text_2").assertTextContains("trwa", substring = true)
        rule.onNodeWithTag("cardio_session_delete_2").assertDoesNotExist(); rule.onNodeWithTag("cardio_session_delete_1").assertIsDisplayed()
    }

    @Test fun usuniecieWymagaPotwierdzeniaZZatwierdzonymTekstem_anulowanieNiczegoNieUsuwa() {
        show(listOf(done))
        rule.onNodeWithTag("cardio_session_delete_1").performClick()
        rule.onNodeWithTag("cardio_delete_confirm").assertTextContains("Usunąć sesję i jej ślad GPS? Tej operacji nie można cofnąć.")
        assertEquals("przed potwierdzeniem nic nie jest usunięte", emptyList<Long>(), deleted)
        rule.onNodeWithTag("cardio_delete_no").performClick(); assertEquals(emptyList<Long>(), deleted)
        rule.onNodeWithTag("cardio_delete_confirm").assertDoesNotExist()
        rule.onNodeWithTag("cardio_session_delete_1").performClick(); rule.onNodeWithTag("cardio_delete_yes").performClick()
        assertEquals(listOf(1L), deleted)
    }

    @Test fun komunikatOBledzieJestWidoczny() {
        show(listOf(done), message = "Nie usunięto: sesja trwa albo jej już nie ma."); rule.onNodeWithTag("cardio_sessions_message").assertTextContains("Nie usunięto", substring = true)
    }
}
