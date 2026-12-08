package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.ui.newui.BioButton
import com.bioos.ui.newui.BioButtonKind
import com.bioos.ui.newui.BioChip
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.BioTokens
import com.bioos.ui.newui.BioTone
import com.bioos.ui.newui.ExperimentalSection
import com.bioos.ui.newui.NewUiFlag
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Etap (a) nowego interfejsu: flaga (domyślnie wyłączona), przełącznik w Ustawieniach → Eksperymentalne, motyw zależny od flagi, cele dotykowe komponentów. */
@RunWith(AndroidJUnit4::class)
class NewUiFoundationTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Composable private fun ThemeProbe() { Text("primary=" + MaterialTheme.colorScheme.primary.value.toString(), modifier = androidx.compose.ui.Modifier) }

    @Test fun flagaJestDomyslnieWylaczonaIPrzelacznikWUstawieniachJaZmienia() {
        val flag = NewUiFlag()
        assertFalse(flag.enabled.value)
        rule.setContent { ExperimentalSection(flag) }
        rule.onNodeWithText("Eksperymentalne").assertIsDisplayed()
        rule.onNodeWithText("Nowy interfejs").assertIsDisplayed()
        rule.onNode(androidx.compose.ui.test.isToggleable()).performClick(); rule.waitForIdle()
        assertTrue("przełącznik włączył flagę", flag.enabled.value)
        rule.onNode(androidx.compose.ui.test.isToggleable()).performClick(); rule.waitForIdle()
        assertFalse("przełącznik wyłączył flagę", flag.enabled.value)
    }

    @Test fun motywZalezyOdFlagi_wylaczonaDawnyKolor_wlaczonaAkcentBioOS() {
        val flag = NewUiFlag()
        rule.setContent { BioThemeSwitch(flag) { ThemeProbe() } }
        val off = BioTokens.Accent.value.toString()
        rule.onNodeWithText("primary=$off").let { runCatching { it.assertIsDisplayed() }.onSuccess { throw AssertionError("flaga wyłączona, a motyw ma nowy akcent") } }
        flag.set(true); rule.waitForIdle()
        rule.onNodeWithText("primary=$off").assertIsDisplayed()
        flag.set(false); rule.waitForIdle()
        runCatching { rule.onNodeWithText("primary=$off").assertIsDisplayed() }.onSuccess { throw AssertionError("po wyłączeniu motyw wrócił do poprzedniego") }
    }

    @Test fun podstawoweAkcjeMaja64i56dpAChipCoNajmniej48dp() {
        rule.setContent {
            BioThemeSwitch(NewUiFlag(initial = true)) {
                Column {
                    BioButton("Zapisz", {}, height = BioTokens.ActionHeight)
                    BioButton("Stop", {}, kind = BioButtonKind.OUTLINED)
                    BioButton("Wyślij", {})
                    BioChip("Wpisz inny…", {})
                }
            }
        }
        rule.onNodeWithText("Zapisz").assertIsDisplayed().assertHeightIsEqualTo(56.dp)
        rule.onNodeWithText("Stop").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("Wyślij").assertHeightIsEqualTo(64.dp)
        rule.onNodeWithText("Wpisz inny…").assertHeightIsAtLeast(48.dp)
    }

    @Test fun stanyChipowSaRozpoznawalneDlaCzytnikaEkranu() {
        rule.setContent {
            BioThemeSwitch(NewUiFlag(initial = true)) {
                Column {
                    BioChip("Zapisano", {}, tone = BioTone.OK)
                    BioChip("Szacunek", {}, tone = BioTone.WARN)
                    BioChip("Błąd zapisu", {}, tone = BioTone.DANGER, enabled = false)
                }
            }
        }
        listOf("Zapisano" to "OK", "Szacunek" to "Uwaga", "Błąd zapisu" to "Wymaga ostrożności").forEach { (text, state) ->
            rule.onNodeWithText(text)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state))
                .assertHeightIsAtLeast(48.dp)
        }
        rule.onNodeWithText("Błąd zapisu").assertIsNotEnabled()
    }
}
