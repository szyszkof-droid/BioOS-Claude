package com.bioos.ui

import com.bioos.TestLab
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.BioOsApp
import com.bioos.BioOsMainApp
import com.bioos.data.checkin.RoomCheckInDataSource
import com.bioos.data.db.MorningReadinessEntity
import com.bioos.domain.checkin.DecisionStatus
import com.bioos.domain.checkin.VerdictKind
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.profile.validProfile
import com.bioos.ui.newui.BioThemeSwitch
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(application = BioOsApp::class, qualifiers = "w390dp-h844dp-port-mdpi",
    instrumentedPackages = ["androidx.security.crypto"], shadows = [KitchenTestMasterKey::class, KitchenTestPreferences::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeeklyCheckInNavigationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @After fun clearTestDatabase() {
        val app = rule.activity.application as BioOsApp
        runBlocking(Dispatchers.IO) {
            app.catalogWarmup.join()
            app.database.clearAllTables()
        }
    }

    @Test fun przyjecieKorektyZmieniaBlokTreningowy() = verifyDecision(accept = true)
    @Test fun odrzucenieKorektyZachowujeBlokTreningowy() = verifyDecision(accept = false)

    private fun awaitAction(text: String) {
        rule.waitUntil(10_000) {
            rule.onAllNodes(hasText(text) and isEnabled()).fetchSemanticsNodes().size == 1
        }
        rule.onNodeWithText(text).assertIsEnabled().assertIsDisplayed()
    }

    private fun verifyDecision(accept: Boolean) {
        val app = rule.activity.application as BioOsApp
        val dao = app.database.bioDao()
        app.newUi.set(true)
        runBlocking(Dispatchers.IO) { app.profileRepository.save(validProfile()) }
        rule.setContent { BioThemeSwitch(app.newUi) { BioOsMainApp(app) } }
        rule.onNodeWithTag("tab_PROGRESS").performClick()
        rule.onNodeWithText("Check-in", ignoreCase = true).performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Wygeneruj raport tygodnia").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Wygeneruj raport tygodnia").performClick()
        rule.waitUntil(10_000) { app.checkInService.current.value?.report?.verdictKind == VerdictKind.INSUFFICIENT_DATA }
        val first = app.checkInService.current.value!!
        val list = rule.onNodeWithTag("weekly_checkin")
        list.performScrollToNode(hasText("Przelicz raport ponownie"))
        // The report flow may emit before the busy flag clears and the dialog has its own root.
        awaitAction("Przelicz raport ponownie")
        rule.onNodeWithText("Przelicz raport ponownie").performClick()
        awaitAction("Anuluj")
        rule.onNodeWithText("Anuluj").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Anuluj").fetchSemanticsNodes().isEmpty() }
        assertEquals(first, app.checkInService.current.value)

        // Trzy tygodnie malejącego HRV i krótki sen w testowej bazie wywołują istniejącą regułę deloadu.
        runBlocking(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val today = DayKeys.of(now)
            for (daysAgo in listOf(0, 1, 2, 7, 8, 14, 15)) {
                val day = DayKeys.plusDays(today, -daysAgo.toLong())
                dao.upsertMorningReadiness(MorningReadinessEntity(day, now, 40.0 + 10 * (daysAgo / 7), null, null, 5.5, null))
            }
            app.readinessRepository.refresh()
        }
        list.performScrollToNode(hasText("Przelicz raport ponownie"))
        awaitAction("Przelicz raport ponownie")
        rule.onNodeWithText("Przelicz raport ponownie").performClick()
        awaitAction("Przelicz")
        rule.onNodeWithText("Przelicz").performClick()
        rule.waitUntil(10_000) { app.checkInService.current.value?.report?.verdictKind == VerdictKind.DELOAD }
        val decide = if (accept) "weekly_accept_0" else "weekly_reject_0"
        list.performScrollToNode(hasTestTag(decide))
        if (accept && TestLab.current.option("BIOOS_CHECKIN_RENDER") == "1") {
            list.performScrollToIndex(0)
            rule.runOnIdle {
                val view = rule.activity.findViewById<View>(android.R.id.content)
                val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(image))
                val file = File(TestLab.current.reports("ui"), "postepy-checkin-compose.png")
                file.parentFile?.mkdirs()
                file.toPath().let { java.nio.file.Files.newOutputStream(it, java.nio.file.StandardOpenOption.CREATE_NEW) }.use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            }
            list.performScrollToNode(hasTestTag(decide))
        }
        rule.onNodeWithTag(decide).performClick()
        val expected = if (accept) DecisionStatus.ACCEPTED else DecisionStatus.REJECTED
        rule.waitUntil(10_000) { app.checkInService.current.value?.decisions?.singleOrNull()?.status == expected }
        val saved = runBlocking(Dispatchers.IO) { RoomCheckInDataSource(dao).getReport(first.weekKey)!! }
        assertEquals(expected, saved.decisions.single().status)
        assertEquals(accept, app.trainingService.week.value?.isDeload == true)
        rule.onNodeWithTag(decide).assertDoesNotExist()
    }
}
