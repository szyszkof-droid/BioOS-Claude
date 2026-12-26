package com.bioos.ui

import com.bioos.TestLab
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.core.bus.GpsSnapshot
import com.bioos.core.bus.StepSnapshot
import com.bioos.domain.cardio.CardioSessionRow
import com.bioos.ui.cardio.CardioSessionsView
import com.bioos.ui.newui.*
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w390dp-h844dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CardioScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun brakSygnaluSesjaAktywnaIZakonczenieZHistorii() {
        var ready by mutableStateOf(false)
        var started by mutableStateOf<Long?>(null)
        val now = 3_000_000L
        var morningOpened = false
        var applied = false
        var deleted: Long? = null
        rule.setContent {
            BioThemeSwitch(remember { NewUiFlag(initial = true) }) {
                var follow by remember { mutableStateOf(true) }
                var history by remember { mutableStateOf(false) }
                var target by remember { mutableStateOf(110..128) }
                val running = started != null
                androidx.compose.material3.Surface(color = BioTokens.Background, contentColor = BioTokens.Text) {
                    NewCardioScreen(started, now, ready, if (running) 4820.0 else null,
                        if (running) GpsSnapshot(true, 52.0, 21.0, 2f, 3f, now) else GpsSnapshot(),
                        StepSnapshot(stepsToday = 2000, estimatedMetersToday = 1500.0, hasReading = running),
                        if (running) 129 else null, target, 123..137, { target = 123..137; applied = true },
                        follow, { follow = !follow }, 2, history, { history = !history },
                        { started = if (running) null else now - 2_058_000L }, routeMap = {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Podgląd testowy bez mapy") }
                        }, sessions = {
                            CardioSessionsView(listOf(CardioSessionRow(1, 0, 1000, 500.0), CardioSessionRow(2, now, null, 0.0)),
                                null, { deleted = it }, embedded = true)
                        }, restingSource = "Mediana z pomiarów", maximumSource = "HRmax z profilu", updateRest = false, onMorning = { morningOpened = true })
                }
            }
        }
        fun click(text: String) = rule.onNodeWithText(text).performScrollTo().performClick()
        val action = rule.onNodeWithTag("cardio_action")
        action.assertIsNotEnabled()
        rule.onNodeWithText("Kroki dziś: —").assertExists()
        rule.onNodeWithText("! Brak aktualnego sygnału z pasa H9").assertExists()
        rule.runOnIdle { ready = true }
        click("Poranny pomiar z H9")
        assertEquals(true, morningOpened)
        click("Zastosuj do spokojnego cardio")
        assertEquals(true, applied)
        action.performClick()
        rule.onNodeWithText("00:34:18").assertExists()
        rule.onNodeWithText("4,82 km").assertExists()
        rule.onNodeWithText("W strefie 2").assertExists()
        if (TestLab.current.option("BIOOS_SETTINGS_RENDER") == "1") rule.runOnIdle {
            val view = rule.activity.findViewById<View>(android.R.id.content)
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val file = File(TestLab.current.reports("ui"), "cardio-gps-compose.png")
            file.parentFile?.mkdirs()
            file.toPath().let { java.nio.file.Files.newOutputStream(it, java.nio.file.StandardOpenOption.CREATE_NEW) }.use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        click("Śledzenie pozycji: włączone")
        rule.onNodeWithText("Śledzenie pozycji: wyłączone").assertExists()
        click("Ostatnie sesje (2)")
        rule.onNodeWithTag("cardio_session_delete_2").assertDoesNotExist()
        rule.onNodeWithTag("cardio_session_delete_1").performScrollTo().performClick()
        rule.onNodeWithTag("cardio_delete_no").performClick()
        assertEquals(null, deleted)
        action.assertIsDisplayed().performClick()
        rule.onNodeWithText("Start GPS").assertIsDisplayed()
    }
}
