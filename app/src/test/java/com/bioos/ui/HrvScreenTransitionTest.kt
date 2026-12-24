package com.bioos.ui

import com.bioos.TestLab
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.core.bus.HeartRateSnapshot
import com.bioos.core.bus.SensorStatus
import com.bioos.data.hr.MorningHrvService.ProtocolState
import com.bioos.domain.hrv.HrvProtocolParams
import com.bioos.domain.hrv.HrvScreenModel
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.BioTokens
import com.bioos.ui.newui.HrvActions
import com.bioos.ui.newui.NewHrvScreen
import com.bioos.ui.newui.NewUiFlag
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w390dp-h844dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HrvScreenTransitionTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun przygotowaniePrzechodziWNagrywanieZWidocznymCzasemIAkcja() {
        fun screen(state: ProtocolState) = HrvScreenModel.build(
            state, HeartRateSnapshot(bpm = 60, status = SensorStatus.LIVE, lastPacketTimestampMs = System.currentTimeMillis()),
            null, emptyList(), "2026-12-07", HrvProtocolParams(), "Bateria H9 · brak daty wymiany"
        )
        val ui = mutableStateOf(screen(ProtocolState.Preparing(12, 30)))
        val flag = NewUiFlag(initial = true)
        val actions = HrvActions({}, {}, {}, {}, {}, {})
        rule.setContent {
            BioThemeSwitch(flag) {
                Surface(color = BioTokens.Background, contentColor = BioTokens.Text) {
                    NewHrvScreen(ui.value, actions)
                }
            }
        }
        rule.onNodeWithText("KROK 1 Z 2 · PRZYGOTOWANIE").assertIsDisplayed()
        rule.runOnIdle { ui.value = screen(ProtocolState.Recording(46, 180, 47, 2)) }
        rule.onNodeWithText("2:14").assertIsDisplayed()
        rule.onNodeWithText("47").assertIsDisplayed()
        rule.onNodeWithTag("hrv_cancel").assertIsDisplayed()
        if (TestLab.current.option("BIOOS_SETTINGS_RENDER") == "1") rule.runOnIdle {
            val view = rule.activity.findViewById<View>(android.R.id.content)
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file = File(TestLab.current.reports("ui"), "hrv-pomiar-compose.png")
            file.parentFile?.mkdirs()
            file.toPath().let { java.nio.file.Files.newOutputStream(it, java.nio.file.StandardOpenOption.CREATE_NEW) }.use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
    }
}
