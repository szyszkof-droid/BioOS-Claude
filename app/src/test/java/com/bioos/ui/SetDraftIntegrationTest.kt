package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.BioOsApp
import com.bioos.BioOsMainApp
import com.bioos.data.db.SessionType
import com.bioos.data.strength.*
import com.bioos.domain.profile.validProfile
import com.bioos.domain.strength.*
import com.bioos.ui.newui.BioThemeSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Ostatnia seria pierwszego ruchu. Kolejny ruch w planie umożliwia wykrycie błędnego przejścia. */
@RunWith(AndroidJUnit4::class)
@Config(application = BioOsApp::class, qualifiers = "w390dp-h844dp-port-mdpi", instrumentedPackages = ["androidx.security.crypto"],
    shadows = [KitchenTestMasterKey::class, KitchenTestPreferences::class])
class SetDraftIntegrationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app by lazy { rule.activity.application as BioOsApp }
    private val dao by lazy { app.database.bioDao() }
    private val restore by lazy { StateRestorationTester(rule) }
    private val ladder = LoadOptions.ladder("A", LoadUnit.TOTAL, 50f, 5f, 60f)
    private val irregular = LoadOptions("A", LoadUnit.TOTAL, listOf(49f, 53.75f, 60f))
    private val stop = "Przerwano · STOP"
    private val issue = "Problem z techniką"
    private val list get() = rule.onNodeWithTag("set_content")

    private fun await(matcher: SemanticsMatcher) {
        try {
            rule.waitUntil(10_000) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (failure: Throwable) {
            runCatching { println(rule.onRoot().printToString()) }
            throw failure
        }
    }

    private fun open(equipment: LoadOptions): PlannedExercise {
        app.newUi.set(true)
        val first = runBlocking(Dispatchers.IO) {
            app.profileRepository.save(validProfile())
            app.trainingService.generatePlan()
            val plan = app.trainingService.workoutFor(0)
            assertTrue(plan.size > 1)
            // Ekran wyznacza ostatnią serię po zastosowaniu budżetu czasu treningu.
            val cfg = app.configRepository.config.value
            assertFalse(cfg.dailyStrengthCorrectorEnabled)
            val item = SessionTimeEstimator.applyBudget(plan, cfg.maxStrengthSessionMinutes).adjusted.first()
            assertEquals(plan.first().ref, item.ref)
            assertTrue(item.sets >= 2)
            println("Series in raw plan=" + plan.first().sets + ", shown=" + item.sets)
            val ref = item.ref
            val settings = StationSettings().select(equipment.copy(key = "B")).select(equipment)
            assertTrue(dao.setStrengthPreference(ref.key, settings.encode(), 0))
            val now = System.currentTimeMillis()
            var id: Long? = null
            repeat(item.sets - 1) { n ->
                id = SetWriter(dao).save(id, 0, now - (item.sets - n) * 1000, ref.name, ref.id,
                    60f, 10, 2, null, null, null, SetWriter.Intent(ref.key, dao.trainingContext(ref),
                        SetRole.WORK, dao.getTrainingPlan()!!.createdAtMs)).sessionId
            }
            item
        }
        restore.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        await(hasTestTag("tab_TRAINING"))
        rule.onNodeWithTag("tab_TRAINING").performClick()
        await(hasTestTag("training_start") and isEnabled() and
            hasText(if (first.sets > 1) "Kontynuuj trening" else "Zacznij trening"))
        rule.onNodeWithTag("training_start").performClick()
        await(hasText("Zapisz serię ${first.sets}"))
        rule.onNodeWithText(first.ref.name).assertExists()
        rule.onNodeWithText("Seria ${first.sets} / ${first.sets}").assertExists()
        entry()
        rule.onNodeWithTag("set_safety").performScrollTo().performClick()
        return first
    }

    private fun entry() {
        await(hasTestTag("set_content"))
        list.performScrollToKey("entry")
        await(hasTestTag("station") and hasText("A · kg łącznie"))
    }

    private fun station(action: String) {
        rule.onNodeWithTag("station").performScrollTo().performClick()
        rule.onNodeWithText(action).performScrollTo().assertIsDisplayed().performClick()
        rule.onNodeWithText("Zamknij bez zmian").assertDoesNotExist()
        if (rule.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty()) list.performScrollToKey("entry")
    }

    private fun submit(first: PlannedExercise, tech: Boolean, stopped: Boolean, kg: String) {
        rule.onNode(hasSetTextAction() and hasText("Obciążenie (kg)")).performTextReplacement(kg)
        rule.onNode(hasSetTextAction() and hasText("Powtórzenia")).performTextReplacement("10")
        rule.onNodeWithTag("rir_chip_2").performScrollTo().assertIsDisplayed().performClick()
        await(hasTestTag("set_save") and isEnabled())
        rule.onNodeWithTag("set_save").performClick()
        await(hasText("Zapisz serię ${first.sets + 1}"))
        list.performScrollToIndex(0)
        rule.onNodeWithText(first.ref.name).assertExists()
        runBlocking(Dispatchers.IO) {
            val rows = dao.getSetsForSession(dao.getActiveSession(SessionType.STRENGTH)!!.id)
            assertEquals(first.sets, rows.size)
            val last = rows.last()
            assertEquals(first.ref.key, last.movementKey)
            assertEquals(kg.replace(',', '.').toFloat(), last.weightKg)
            assertEquals(tech, last.techniqueIssue)
            assertEquals(stopped, last.stopped)
            assertEquals(stopped, StationSettings.readiness(dao.strengthPreference(StationSettings.READINESS)) == ReturnState.STOP)
        }
    }

    @Test fun unchangedLadderPreservesStopThroughSave() {
        val first = open(ladder)
        rule.onNodeWithText(stop).performScrollTo().performClick()
        rule.onNodeWithText(stop).assertIsSelected()
        repeat(2) { station("Zastosuj sprzęt") }
        rule.onNodeWithText(stop).assertIsSelected()
        assertEquals(1L, runBlocking { dao.trainingContext(first.ref) }.revision)
        submit(first, tech = false, stopped = true, kg = "60")
    }

    @Test fun sameStationPreservesTechniqueWithoutGlobalStop() {
        val first = open(irregular)
        rule.onNodeWithText(issue).performScrollTo().performClick()
        rule.onNodeWithText(issue).assertIsSelected()
        station("Wybierz A · łącznie")
        rule.onNodeWithText(issue).assertIsSelected()
        assertEquals(1L, runBlocking { dao.trainingContext(first.ref) }.revision)
        submit(first, tech = true, stopped = false, kg = "53,75")
    }

    @Test fun firstRoomEmissionAfterRestoreDoesNotClearBothFlags() {
        val first = open(irregular)
        rule.onNodeWithText(issue).performClick()
        rule.onNodeWithText(stop).performClick()
        restore.emulateSavedInstanceStateRestore()
        entry()
        rule.onNodeWithText(issue).assertIsSelected()
        rule.onNodeWithText(stop).assertIsSelected()
        submit(first, tech = true, stopped = true, kg = "53,75")
    }

    @Test fun differentStationCanBeCancelledAndStopCanBeClearedExplicitly() {
        open(ladder)
        rule.onNodeWithText(stop).performClick()
        station("Wybierz B · łącznie")
        rule.onNodeWithText("Zachowaj serię").performClick()
        entry()
        rule.onNodeWithText(stop).assertIsSelected().performClick()
        rule.onNodeWithText(stop).assertIsNotSelected()
        station("Wybierz B · łącznie")
        await(hasTestTag("station") and hasText("B · kg łącznie"))
        rule.onNodeWithText("Zachowaj serię").assertDoesNotExist()
    }

    @Test fun unitSwitchNeedsExplicitDecisionEvenWithTheSameStationName() {
        val first = open(ladder)
        rule.onNodeWithText(issue).performClick()
        fun switch() {
            rule.onNodeWithTag("station").performClick()
            rule.onNodeWithText("na rękę").performScrollTo().performClick()
            rule.onNodeWithText("Zastosuj sprzęt").performScrollTo().performClick()
        }
        switch()
        rule.onNodeWithText("Zachowaj serię").performClick()
        entry()
        rule.onNodeWithText(issue).assertIsSelected()
        assertEquals(ladder, runBlocking { dao.trainingContext(first.ref) }.equipment)
        switch()
        rule.onNodeWithText("Odrzuć oznaczenia i zmień sprzęt").performClick()
        // Po zwinięciu edytora pole sprzętu może wypaść z widocznego okna LazyColumn.
        list.performScrollToKey("entry")
        await(hasTestTag("station") and hasText("A · kg na rękę"))
        rule.onNodeWithText(issue).assertIsNotSelected()
        assertEquals(LoadUnit.PER_HAND, runBlocking { dao.trainingContext(first.ref) }.equipment?.unit)
    }
}
