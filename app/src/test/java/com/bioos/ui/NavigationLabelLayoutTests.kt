package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.ui.nav.NewTab
import com.bioos.ui.newui.BioNavigationBar
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.NewUiFlag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavigationLabelLayoutTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun etykietySaCzytelnePrzy360dpICzcionce130procent() {
        rule.setContent {
            val density = Density(LocalDensity.current.density, fontScale = 1.3f)
            CompositionLocalProvider(LocalDensity provides density) {
                BioThemeSwitch(NewUiFlag(initial = true)) {
                    BioNavigationBar(NewTab.TODAY, onSelect = {}, modifier = Modifier.requiredWidth(360.dp))
                }
            }
        }
        NewTab.entries.forEach { tab ->
            rule.onNodeWithText(tab.title.uppercase(), useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayout ->
                    val results = mutableListOf<TextLayoutResult>()
                    assertTrue(getLayout(results))
                    val layout = results.single()
                    assertEquals(tab.title.length, layout.getLineEnd(0, visibleEnd = true))
                    // Semantyka Text odtwarza akapit na całą szerokość pola. Mierzymy sam napis.
                    val textWidth = layout.multiParagraph.maxIntrinsicWidth
                    assertTrue("Etykieta ${tab.title}: $textWidth px w polu ${layout.size.width} px",
                        textWidth <= layout.size.width + 1f)
                    assertTrue(layout.getLineBottom(0) <= layout.size.height + 1f)
                }
        }
    }
}
