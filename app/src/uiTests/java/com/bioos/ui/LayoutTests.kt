package com.bioos.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bioos.ui.common.ButtonRow
import com.bioos.ui.dishes.LinkRecipeScreen
import com.bioos.ui.nav.BioBottomBar
import com.bioos.ui.nav.NavItem
import androidx.compose.ui.test.getBoundsInRoot
import org.junit.Assert.assertTrue
import androidx.compose.ui.unit.height as dpHeight
import androidx.compose.ui.unit.width as dpWidth
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Układ: brak ściśniętych przycisków, dolny pasek, ekran importu z linku w niskim oknie (jak z klawiaturą). */
@RunWith(AndroidJUnit4::class)
class LayoutTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun przyciskiWButtonRowMajaPelneNapisyIMinimalnePolaDotykowe() {
        val labels = listOf("Nowe danie", "Importuj z linku", "Wklej tekst przepisu", "Nowy przepis")
        rule.setContent {
            Box(Modifier.width(320.dp)) {          // wąski ekran: wcześniej pole przycisków ściskało je w pionowe paski
                ButtonRow {
                    labels.forEachIndexed { i, t -> if (i % 2 == 0) Button(onClick = {}) { Text(t) } else OutlinedButton(onClick = {}) { Text(t) } }
                }
            }
        }
        labels.forEach { t ->
            val node = rule.onNodeWithText(t).assertIsDisplayed().assertHeightIsAtLeast(40.dp)
            val b = node.getBoundsInRoot()
            assertTrue("przycisk „$t” jest ściśnięty: ${b.dpWidth} × ${b.dpHeight}", b.dpWidth > b.dpHeight)           // pełny napis, nie wąski pionowy pasek
        }
    }

    @Test fun dolnyPasekMaSiedemZakladekIPrzewijaSieDoOstatniej() {
        val titles = listOf("Dziś", "Siła PRO", "GPS/Kroki", "Dieta", "Kuchnia", "Trener AI", "Ustawienia")
        rule.setContent {
            Box(Modifier.width(360.dp)) { BioBottomBar(titles.map { NavItem(it, Icons.Default.Star) }, 0) { } }
        }
        titles.forEach { rule.onNodeWithText(it).assertExists() }
        rule.onNodeWithText("Dziś").assertIsDisplayed()
        rule.onNodeWithText("Siła PRO").assertIsDisplayed()
        rule.onNodeWithText("Ustawienia").performScrollTo().assertIsDisplayed()
    }

    @Test fun importZLinkuWNiskimOknieMaOsiagalnyPrzyciskWyslijTekstDoAI() {
        val graph = TestGraph(InstrumentationRegistry.getInstrumentation().targetContext, pages = mapOf("https://example.pl/przepis" to "<html><body><article><p>Ta strona jest zwykłym artykułem bez znaczników przepisu schema.org, więc import musi zapytać o zgodę na wysłanie tekstu do AI. Poniżej kilka zdań, które mają zapewnić odpowiednią długość tekstu strony do analizy: mieszamy składniki, dodajemy wodę, odstawiamy na kwadrans, pieczemy w piekarniku nagrzanym do dwustu stopni i podajemy ciepłe z masłem oraz dżemem.</p></article></body></html>"))
        rule.setContent {
            // okno 260 dp wysokości: tyle zostaje nad otwartą klawiaturą na typowym telefonie
            Box(Modifier.height(260.dp).fillMaxWidth().consumeWindowInsets(WindowInsets.ime)) { LinkRecipeScreen(graph.deps, "", onDraft = {}, onBack = {}) }
        }
        rule.withTree {
        rule.onNodeWithText("Adres strony (https://…)").performTextInput("https://example.pl/przepis")
        rule.onNodeWithText("Pobierz przepis").assertIsDisplayed().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount("Wyślij tekst do AI") > 0 }
        rule.onNodeWithText("Wyślij tekst do AI").performScrollTo().assertIsDisplayed()     // treść przewijana, przycisk osiągalny
        rule.onNodeWithText("Pobierz przepis").assertIsDisplayed()                            // przyciski dolne zostają widoczne
        }
        graph.close()
    }
}

private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithTextCount(t: String): Int =
    onAllNodes(androidx.compose.ui.test.hasText(t, substring = true)).fetchSemanticsNodes().size
