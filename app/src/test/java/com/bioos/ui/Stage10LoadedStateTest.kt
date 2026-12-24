package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Stage10LoadedStateTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun changingKeyDropsPreviousDataAndIgnoresLateResults() {
        val id = mutableIntStateOf(0)
        val results = List(3) { CompletableDeferred<String>() }
        rule.setContent {
            val current = id.intValue
            val label by rememberLoadedState("loading", current) { results[current].await() }
            Text(label)
        }
        fun await(text: String) = rule.waitUntil(10000) {
            rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        results[0].complete("A")
        await("A")
        rule.runOnIdle { id.intValue = 1 }
        await("loading")
        rule.onNodeWithText("A").assertDoesNotExist()
        rule.runOnIdle { id.intValue = 2 }
        rule.waitForIdle()
        results[2].complete("C")
        await("C")
        results[1].complete("B")
        rule.waitForIdle()
        rule.onNodeWithText("C").assertExists()
        rule.onNodeWithText("B").assertDoesNotExist()
    }
}
