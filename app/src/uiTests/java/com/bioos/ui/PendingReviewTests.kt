package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.domain.kitchen.PendingItem
import com.bioos.domain.kitchen.PendingStatus
import com.bioos.domain.products.Nutrients100
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.ui.kitchen.PendingReview
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Lista przeglądu na końcu rozmowy: statusy wyróżnione, kandydaci, „Pomiń”/„Przywróć”, blokada zapisu do rozstrzygnięcia, jawne usunięcie pominiętych. */
@RunWith(AndroidJUnit4::class)
class PendingReviewTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun prod(id: Long, name: String) = ProductData(id, name, null, null, emptyList(), Nutrients100(60.0, 3.0, 3.0, 5.0), ProductSource.OWN, true)
    private val opts = listOf(prod(1, "Mleko 2%"), prod(2, "Mleko 3,2%"))
    private fun items() = listOf(
        PendingItem(1, "ryż", PendingStatus.RESOLVED, 100.0, 360.0, 0.8, emptyList()),
        PendingItem(2, "mleko", PendingStatus.NEEDS_CHOICE, 250.0, null, 0.0, opts),
        PendingItem(3, "tajemniczy twarożek", PendingStatus.UNKNOWN, 0.0, null, 0.0, emptyList()),
        PendingItem(4, "kakao", PendingStatus.NEEDS_AMOUNT, 0.0, null, 0.0, emptyList()),
        PendingItem(5, "cebula", PendingStatus.SKIPPED, 0.0, null, 0.0, emptyList())
    )

    private class Log { val events = mutableListOf<String>() }

    private fun show(items: List<PendingItem>, log: Log) = rule.setContent {
        Column(androidx.compose.ui.Modifier.verticalScroll(rememberScrollState())) {
            PendingReview(items, label = { it.name }, onResolve = { i, p -> log.events += "wybor:${i.id}:${p.name}" }, onAmount = { i, g -> log.events += "gramy:${i.id}:$g" },
                onSkip = { log.events += "pomin:${it.id}" }, onRestore = { log.events += "przywroc:${it.id}" }, onRemove = { log.events += "usun:${it.id}" },
                onRemoveSkipped = { log.events += "usun_pominiete" }, onClose = { log.events += "zamknij" })
        }
    }

    @Test fun statusyIBlokadaZapisu() {
        show(items(), Log())
        rule.onNodeWithText("Do uzupełnienia: 3", substring = true).assertIsDisplayed()
        rule.onNodeWithText("DO WYBORU").assertIsDisplayed(); rule.onNodeWithText("NIEZNANA").assertIsDisplayed(); rule.onNodeWithText("BRAK GRAMÓW").assertIsDisplayed()
        rule.onNodeWithText("POMINIĘTA").assertIsDisplayed()
        assertEquals(3, rule.onAllNodesWithText("Pomiń").fetchSemanticsNodes().size)       // tylko otwarte można pominąć
        assertEquals(1, rule.onAllNodesWithText("Przywróć").fetchSemanticsNodes().size)
    }

    @Test fun kandydaciPominieciePrzywrocenieIUsuniecie() {
        val log = Log(); show(items(), log)
        rule.onNodeWithText("Mleko 3,2%").performScrollTo().performClick()
        rule.onNodeWithText("Przywróć").performScrollTo().performClick()
        rule.onNodeWithText("Usuń pominięte (1) ze szkicu").performScrollTo().performClick()
        assertEquals(listOf("wybor:2:Mleko 3,2%", "przywroc:5", "usun_pominiete"), log.events)
    }

    @Test fun wszystkoRozstrzygniete() {
        show(items().filter { it.status == PendingStatus.RESOLVED }, Log())
        rule.onNodeWithText("Wszystko rozstrzygnięte — można zapisać.").assertIsDisplayed()
    }
}
