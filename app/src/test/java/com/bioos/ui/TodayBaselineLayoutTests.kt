package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.core.bus.HeartRateSnapshot
import com.bioos.core.bus.StepSnapshot
import com.bioos.ui.nav.NewTab
import com.bioos.ui.newui.BioNavigationBar
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.BioTokens
import com.bioos.ui.newui.BioTone
import com.bioos.ui.newui.HrvEntryCard
import com.bioos.ui.newui.MacroBar
import com.bioos.ui.newui.NewMorningState
import com.bioos.ui.newui.NewTodayScreen
import com.bioos.ui.newui.NewTrainingState
import com.bioos.ui.newui.NewUiFlag
import com.bioos.ui.newui.TodayHeader
import com.bioos.ui.newui.TodayAppBar
import org.junit.Rule
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TodayBaselineLayoutTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun show(fontScale: Float = 1f) {
        val morning = NewMorningState("71,4", {}, "Ostatnia waga: —", "7,5", {}, null, {}, "Pełny plan", BioTone.OK,
            listOf("Brak porannego pomiaru HRV.", "Brak oceny gotowości."), false, null, false, {})
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                BioThemeSwitch(NewUiFlag(initial = true)) {
                    Scaffold(
                        topBar = { TodayAppBar(onProfile = {}) },
                        bottomBar = { BioNavigationBar(NewTab.TODAY, {}) }
                    ) { padding ->
                        Box(Modifier.padding(padding)) {
                            NewTodayScreen(
                                header = { TodayHeader("wtorek, 01.12.2026", StepSnapshot(4210), HeartRateSnapshot(), {}, {}) },
                                targetKcal = 2100, eatenKcal = 1240, goalLabel = "Masa",
                                macros = listOf(
                                    MacroBar("Białko", 80, 130, BioTokens.DataBlue),
                                    MacroBar("Tłuszcz", 41, 70, BioTokens.Warn),
                                    MacroBar("Węgle", 120, 240, BioTokens.Accent)
                                ),
                                morning = morning, hrv = { HrvEntryCard("Brak pomiaru", null) {} },
                                training = NewTrainingState(null, null, null, BioTone.NEUTRAL, false) {}, more = {}
                            )
                        }
                    }
                }
            }
        }
    }

    @Test fun poPrzewinieciuZapisMiesciSieNadStalaNawigacja() {
        show()
        val originalBar = rule.onNodeWithTag("new_nav").getUnclippedBoundsInRoot()
        rule.onNodeWithTag("new_today").performScrollToNode(hasTestTag("morning_save"))
        rule.onNodeWithTag("morning_save").performScrollTo()
        val save = rule.onNodeWithTag("morning_save").getUnclippedBoundsInRoot()
        val bar = rule.onNodeWithTag("new_nav").getUnclippedBoundsInRoot()
        assertTrue(originalBar == bar)
        assertTrue(save.top > androidx.compose.ui.unit.Dp(0f))
        assertTrue("Przycisk zapisu kończy się na ${save.bottom}, pasek zaczyna na ${bar.top}", save.bottom <= bar.top)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-port-xhdpi")
    fun liczbyPierscieniaIKrokowMieszczaSiePrzy130Procentach() {
        show(fontScale = 1.3f)
        listOf("ring_eaten", "ring_target", "today_steps").forEach { tag ->
            rule.onNodeWithTag(tag, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { read ->
                    val results = mutableListOf<TextLayoutResult>()
                    assertTrue(read(results))
                    val layout = results.single()
                    assertTrue(tag, layout.lineCount == 1 && layout.multiParagraph.maxIntrinsicWidth <= layout.size.width + 1f)
                }
        }
    }
}
