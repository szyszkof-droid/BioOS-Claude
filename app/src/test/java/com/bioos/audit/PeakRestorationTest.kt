package com.bioos.audit

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.core.bus.BioEventBus
import com.bioos.core.config.UserProfileConfig
import com.bioos.data.hr.HeartRateHub
import com.bioos.domain.hrv.HrPacket
import com.bioos.domain.profile.validProfile
import com.bioos.sensors.MockHeartRateSource
import com.bioos.ui.newui.HrTestScreen
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

class PeakTestApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        shadowOf(packageManager).addActivityIfNotPresent(ComponentName(this, ComponentActivity::class.java))
    }
}

@RunWith(AndroidJUnit4::class)
@Config(application = PeakTestApplication::class, qualifiers = "w440dp-h1260dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PeakRestorationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private fun source() = HeartRateHub(MockHeartRateSource(), BioEventBus(), scope)
    private var hub = source()
    private val saved = mutableListOf<Int>()

    @After fun close() { scope.cancel() }

    private fun start(): StateRestorationTester {
        val restore = StateRestorationTester(rule)
        restore.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HrTestScreen(hub, validProfile(), UserProfileConfig(), "Test", "Pas", {}, {}, { saved += it.peak })
            }
        }
        click("Rozpocznij pomiar")
        rule.onNodeWithText("Zakończ pomiar").assertExists()
        return restore
    }

    private fun click(label: String) {
        rule.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun read(peak: Int) {
        rule.runOnIdle {
            repeat(6) { hub.onPacket(HrPacket(System.currentTimeMillis() + 1000L + it, peak, emptyList())) }
        }
        rule.waitUntil(5000L) { rule.onAllNodesWithText("$peak bpm", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun activeMeasurementKeepsPeakAndRequiresExplicitStop() {
        val restore = start()
        read(157)
        restore.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Zakończ pomiar").assertExists()
        rule.onNodeWithText("Ustaw HRmax", substring = true).assertDoesNotExist()
        rule.onNodeWithText("157 bpm", substring = true).assertExists()
        read(162)
        click("Zakończ pomiar")
        rule.onNodeWithText("Ustaw HRmax 162 bpm").assertExists()
        rule.runOnIdle { assertTrue(saved.isEmpty()) }
    }

    @Test fun beforeFirstSampleRemainsWaitingAfterRestore() {
        val restore = start()
        restore.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Oczekiwanie na", substring = true).assertExists()
        read(160)
        rule.runOnIdle { assertTrue(saved.isEmpty()) }
    }

    @Test fun interruptedSourceCannotOfferAnUnfinishedResultForSaving() {
        val restore = start()
        read(164)
        rule.runOnIdle { hub = source() }
        restore.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Pomiar przerwany", substring = true).assertExists()
        rule.onNodeWithText("Ustaw HRmax", substring = true).assertDoesNotExist()
        click("Rozpocznij pomiar")
        rule.onNodeWithText("164 bpm", substring = true).assertDoesNotExist()
        read(155)
        rule.runOnIdle { assertTrue(saved.isEmpty()) }
    }

    @Test fun completedTrialDoesNotRestartOnRotation() {
        val restore = start()
        read(151)
        click("Zakończ pomiar")
        restore.emulateSavedInstanceStateRestore()
        rule.onNodeWithText("Zakończ pomiar").assertDoesNotExist()
        rule.onNodeWithText("Ustaw HRmax 151 bpm").assertExists()
        rule.runOnIdle { assertTrue(saved.isEmpty()) }
    }
}
