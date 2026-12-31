package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.strength.StationSettings
import com.bioos.domain.strength.*
import com.bioos.ui.newui.SetContextControls
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Etap141StationRoundTripTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun roundTrip(station: LoadOptions) {
        val original = StationSettings().select(station)
        var after = original
        rule.setContent { MaterialTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SetContextControls("bench_bb", original, ReturnState.NORMAL, SetRole.WORK, {},
                    false, {}, false, {}, { after = it }, {}, null, {})
            }
        } }
        rule.onNodeWithTag("station").performScrollTo().performClick()
        rule.onNodeWithText("Zastosuj sprzęt").performScrollTo().performClick()
        rule.onNodeWithText("Zastosuj sprzęt").assertDoesNotExist()
        rule.runOnIdle {
            val current = requireNotNull(after.current)
            assertEquals(station.identity, current.identity)
            assertEquals(station.levels, current.levels)
            assertEquals(station.stepKg, current.stepKg)
            assertEquals(station.increase(50f, 2.5f, false), current.increase(50f, 2.5f, false))
        }
    }

    @Test fun applyingUntouchedLadderKeepsExplicitStep() {
        roundTrip(LoadOptions.ladder("Atlas A", LoadUnit.TOTAL, 50f, 5f, 60f))
    }

    @Test fun applyingIrregularSetDoesNotInventAStep() {
        roundTrip(LoadOptions("Atlas B", LoadUnit.PER_HAND, listOf(50f, 51.25f, 55f)))
    }
}
