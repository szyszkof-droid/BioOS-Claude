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
import com.bioos.data.db.StrengthSetEntity
import com.bioos.data.strength.*
import com.bioos.domain.strength.*
import com.bioos.ui.newui.*
import com.bioos.ui.strength.PlanDayCardView
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Etap14StationUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ref = ExerciseRef.fromKey("bench_bb")
    private val set = StrengthSetEntity(id = 18, sessionId = 9, exerciseName = ref.name, exerciseId = ref.id,
        weightKg = 35f, reps = 9, rir = 2, timestampMs = 100L, restSecondsBeforeSet = 60,
        peakBpm = null, startBpm = null, setRole = SetRole.WORK.name, loadIdentity = "Podest/TOTAL")

    private fun plan(levels: List<Float>, needsWeight: Boolean = false) {
        val station = LoadOptions("Podest", LoadUnit.TOTAL, levels)
        val decision = ProgressionDecision(if (needsWeight) 0f else 35f, 9, RepRange(6, 12),
            ProgressionKind.HOLD, "Sprawdź zakres", 0, requiresSelection = needsWeight)
        val exercise = PlannedExercise(0, ref, MuscleGroup.CHEST, 3, decision, 90..120, station)
        rule.setContent { MaterialTheme {
            PlanDayCardView("Góra", listOf(exercise), emptyMap(), ref.key, true,
                { DoubleProgression.feelWeakWeight(it) }, {}, {}, {}, {})
        } }
    }

    private fun increasePlan(weak: Boolean, loads: List<Float>) {
        val station = LoadOptions("Prasa", LoadUnit.TOTAL, loads)
        val decision = ProgressionDecision(38f, 6, RepRange(6, 12), ProgressionKind.ADD_LOAD,
            "Kolejny ciężar 38 kg", 0, previousKg = 36f)
        val exercise = PlannedExercise(0, ref, MuscleGroup.CHEST, 3, decision, 90..120, station)
        rule.setContent { MaterialTheme {
            PlanDayCardView("Góra", listOf(exercise), emptyMap(), ref.key, weak,
                { DoubleProgression.feelWeakWeight(it) }, {}, {}, {}, {})
        } }
    }

    @Test fun weakPlanExplainsOnlyTheCurrentReachableTarget() {
        increasePlan(true, listOf(34f, 36f, 38f))
        rule.onNodeWithText("34 kg × 6", substring = true).assertExists()
        rule.onNodeWithText("Kolejny ciężar 38 kg", substring = true).assertDoesNotExist()
    }

    @Test fun unavailableWeakLoadDoesNotExplainAHeavierTarget() {
        increasePlan(true, listOf(38f))
        rule.onNodeWithText("Brak lżejszego", substring = true).assertExists()
        rule.onNodeWithText("Kolejny ciężar", substring = true).assertDoesNotExist()
    }

    @Test fun normalPlanRetainsTheReasonForProgression() {
        increasePlan(false, listOf(34f, 36f, 38f))
        rule.onNodeWithText("38 kg × 6", substring = true).assertExists()
        rule.onNodeWithText("Kolejny ciężar 38 kg", substring = true).assertExists()
    }

    @Test fun weakExplanationKeepsHistoryAgeAndSafetyWarnings() {
        val history = listOf(SessionSets(3, 10_000L, listOf(LoggedSet(32f, 12, 3))))
        val d = ProgressionDecision(34f, 6, RepRange(6, 12), ProgressionKind.ADD_LOAD,
            "Na zwykły dzień 34 kg", 0).withHistoryAge(history, 25L * 86400000L)
        assertTrue(d.displayedReason(true).contains("sprzed przerwy"))
        assertTrue(d.displayedReason(true).contains("Słabszy dzień"))
        assertFalse(d.displayedReason(true).contains("34 kg"))
        assertEquals(d.reason, d.displayedReason(false))
        val replaced = d.copy(reason = "Nowe zalecenie 30 kg")
        assertFalse(replaced.displayedReason(true).contains("sprzed przerwy"))
        assertFalse(replaced.displayedReason(true).contains("30 kg"))
        assertEquals(d, d.withHistoryAge(history, 25L * 86400000L))
        val stop = d.copy(kind = ProgressionKind.HOLD, reason = "STOP. Nie kontynuuj.")
        assertEquals(stop.reason, stop.displayedReason(true))
        assertEquals("Potrzebna kalibracja", d.copy(requiresSelection = true,
            reason = "Potrzebna kalibracja").displayedReason(true))
    }

    @Test fun weakDayDisplaysAvailableLoadForThisMachine() {
        plan(listOf(28f, 30f, 35f, 40f))
        rule.onNodeWithText("30 kg × 9", substring = true).assertExists()
        rule.onNodeWithText("31,5 kg", substring = true).assertDoesNotExist()
    }

    @Test fun noLighterLoadRequiresAnExplanation() {
        plan(listOf(35f, 39f))
        rule.onNodeWithText("Brak lżejszego", substring = true).assertExists()
        rule.onNodeWithText("31,5 kg", substring = true).assertDoesNotExist()
    }

    @Test fun uncalibratedStationDoesNotMeanBodyWeight() {
        plan(listOf(28f, 30f), true)
        rule.onNodeWithText("masa ciała", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Wybierz obciążenie", substring = true).assertExists()
    }

    @Test fun techniqueCorrectionTargetsOnlyTheDisplayedRow() {
        val flagged = set.copy(techniqueIssue = true)
        var row: StrengthSetEntity? = null
        rule.setContent { MaterialTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SetContextControls(ref.key, StationSettings(), ReturnState.NORMAL, SetRole.WORK, {},
                false, {}, false, {}, {}, {}, flagged) { row = it }
            }
        } }
        rule.onNodeWithTag("set_safety").performScrollTo().performClick()
        rule.onNodeWithTag("edit_technique").performClick()
        rule.runOnIdle { assertSame(flagged, row) }
    }

    @Test fun stationSwitchDoesNotRewritePreviousMovement() {
        val first = LoadOptions("Podest", LoadUnit.TOTAL, listOf(35f))
        val other = LoadOptions("Drugi", LoadUnit.TOTAL, listOf(25f))
        val original = StationSettings().select(other).select(first)
        var next: StationSettings? = null
        rule.setContent { MaterialTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SetContextControls(ref.key, original, ReturnState.NORMAL, SetRole.WORK, {},
                false, {}, false, {}, { next = it }, {}, null, {})
            }
        } }
        rule.onNodeWithTag("station").performScrollTo().performClick()
        rule.onNodeWithText("Wybierz Drugi", substring = true).performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(other, next?.current)
            assertFalse(set.matchesLive(9, ref.key, next?.current?.identity))
            assertTrue(set.matchesLive(9, ref.key, original.current?.identity))
            assertFalse(set.matchesLive(9, "squat_bb", original.current?.identity))
        }
    }

    @Test fun irregularMachineStepsUseNeighborsAndRespectBothEnds() {
        val kg = androidx.compose.runtime.mutableStateOf("17,5")
        val machine = LoadOptions("Maszyna", LoadUnit.PER_HAND, listOf(21f, 17.5f, 18f))
        rule.setContent {
            MaterialTheme {
                Column {
                    ActiveSetEditor(kg.value, "8", "2", 2.5f, { kg.value = it }, {}, {}, null, machine)
                }
            }
        }
        val less = rule.onNodeWithContentDescription("Zmniejsz: Obciążenie (kg)")
        val more = rule.onNodeWithContentDescription("Zwiększ: Obciążenie (kg)")
        less.assertIsNotEnabled()
        more.performClick()
        rule.runOnIdle { assertEquals("18", kg.value) }
        more.performClick()
        more.assertIsNotEnabled()
        rule.runOnIdle { assertEquals("21", kg.value) }
        less.performClick()
        rule.runOnIdle { assertEquals("18", kg.value) }
    }
}
