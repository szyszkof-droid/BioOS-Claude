package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.ui.nav.AppRoute
import com.bioos.ui.nav.NewTab
import com.bioos.ui.nav.RouteState
import com.bioos.ui.nav.Routes
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.BioNavigationBar
import com.bioos.ui.newui.NewUiFlag
import com.bioos.ui.newui.SubTabs
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Etap (d): pasek 5 zakładek i przełączniki podekranów — wybór zakładki, cele dotykowe, powrót do ostatniego podekranu. */
@RunWith(AndroidJUnit4::class)
class NewNavTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun pasekMaPiecZakladekZCelamiDotykowymiIZaznaczonaAktywna() {
        val state = RouteState()
        rule.setContent { BioThemeSwitch(NewUiFlag(initial = true)) { BioNavigationBar(Routes.tabOf(state.current), onSelect = { state.selectTab(it) }) } }
        rule.onNodeWithTag("new_nav").assertHeightIsEqualTo(84.dp)
        NewTab.entries.forEach { rule.onNodeWithTag("tab_${it.name}").assertIsDisplayed().assertHeightIsAtLeast(48.dp) }
        rule.onNodeWithTag("tab_TODAY").assertIsSelected()
        rule.onNodeWithTag("tab_KITCHEN").performClick(); rule.waitForIdle()
        assertEquals(AppRoute.KITCHEN, state.current); rule.onNodeWithTag("tab_KITCHEN").assertIsSelected()
    }

    @Test fun przelacznikPodekranowPokazujeSieTylkoGdyZakladkaMaWiecejNizJedenEkran() {
        val state = RouteState(AppRoute.STRENGTH)
        rule.setContent { BioThemeSwitch(NewUiFlag(initial = true)) { Column { SubTabs(Routes.routesOf(Routes.tabOf(state.current)), state.current, onSelect = { state.go(it) }) } } }
        rule.onNodeWithTag("sub_STRENGTH").assertIsSelected(); rule.onNodeWithTag("sub_CARDIO").assertHeightIsAtLeast(48.dp).performClick(); rule.waitForIdle()
        assertEquals(AppRoute.CARDIO, state.current)
    }

    @Test fun zakladkaZJednymEkranemNieMaPrzelacznika() {
        rule.setContent { BioThemeSwitch(NewUiFlag(initial = true)) { Column { SubTabs(Routes.routesOf(NewTab.KITCHEN), AppRoute.KITCHEN, onSelect = {}) } } }
        assertEquals(0, rule.onAllNodesWithTag("sub_tabs").fetchSemanticsNodes().size)
    }

    @Test fun postepyMajaCzteryPodekrany() {
        rule.setContent { BioThemeSwitch(NewUiFlag(initial = true)) { Column { SubTabs(Routes.routesOf(NewTab.PROGRESS), AppRoute.CHECKIN, onSelect = {}) } } }
        listOf("BODY", "TRAINING_HISTORY", "CHECKIN", "COACH").forEach { rule.onNodeWithTag("sub_$it").assertIsDisplayed() }
        rule.onNodeWithTag("sub_CHECKIN").assertIsSelected()
    }
}
