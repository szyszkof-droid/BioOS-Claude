package com.bioos.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.core.bus.HeartRateSnapshot
import com.bioos.core.bus.SensorStatus
import com.bioos.data.hr.MorningHrvService.ProtocolState
import com.bioos.domain.hrv.HrvProtocolParams
import com.bioos.domain.hrv.HrvResult
import com.bioos.domain.hrv.HrvScreenModel
import com.bioos.domain.hrv.HrvScreenUi
import com.bioos.domain.readiness.HrvBaseline
import com.bioos.domain.readiness.MorningRecord
import com.bioos.ui.newui.BioThemeSwitch
import com.bioos.ui.newui.HrvActions
import com.bioos.ui.newui.HrvEntryCard
import com.bioos.ui.newui.NewHrvScreen
import com.bioos.ui.newui.NewUiFlag
import com.bioos.ui.newui.hrvEntrySummary
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Plansza „Pomiar HRV” (3.1, Compose): stany protokołu, brak H9 (przycisk nieaktywny z powodem), przyciski, ostatni pomiar i trend, karta wejścia. */
@RunWith(AndroidJUnit4::class)
class NewHrvScreenTests {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val events = mutableListOf<String>()
    private val today = "2026-11-28"
    private val live = HeartRateSnapshot(bpm = 62, status = SensorStatus.LIVE, lastPacketTimestampMs = System.currentTimeMillis(), statusNote = "OK")

    private fun ui(state: ProtocolState = ProtocolState.Idle, hr: HeartRateSnapshot = live, records: List<MorningRecord> = emptyList(), baseline: HrvBaseline? = null): HrvScreenUi =
        HrvScreenModel.build(state, hr, baseline, records, today, HrvProtocolParams(), "Bateria H9: wymiana za ok. 300 dni.")

    private fun show(ui: HrvScreenUi, message: String? = null) = rule.setContent {
        BioThemeSwitch(NewUiFlag(initial = true)) {
            NewHrvScreen(ui, HrvActions({ events += "wstecz" }, { events += "start" }, { events += "przerwij" }, { events += "zamknij" }, { events += "polacz" }, { events += "rozlacz" }), message)
        }
    }

    @Test fun brakH9_startNieaktywnyZPowodemIPolaczDostepne() {
        show(ui(hr = HeartRateSnapshot()))
        rule.onNodeWithTag("hrv_device_title").assertTextEquals("Polar H9 · niepołączony")
        rule.onNodeWithTag("hrv_start").assertIsNotEnabled(); rule.onNodeWithTag("hrv_start_reason").assertTextContains("aktualny sygnał H9", substring = true)
        rule.onNodeWithTag("hrv_autosave").assertTextEquals("Automatyczny zapis po zakończeniu nagrania (3:00).")
        rule.onNodeWithTag("hrv_device_toggle").assertTextEquals("Połącz").performClick(); assertEquals(listOf("polacz"), events)
        rule.onNodeWithTag("hrv_battery").assertTextContains("Bateria H9", substring = true); rule.onNodeWithTag("hrv_steps").assertIsDisplayed()
    }

    @Test fun pasZSygnalem_startAktywnyIRozlaczDostepne() {
        show(ui())
        rule.onNodeWithTag("hrv_device_title").assertTextEquals("Polar H9 · połączony"); rule.onNodeWithTag("hrv_device_signal").assertTextEquals("Sygnał na żywo: 62 BPM")
        rule.onNodeWithTag("hrv_start").assertIsEnabled().performClick(); rule.onNodeWithTag("hrv_start_reason").assertDoesNotExist()
        rule.onNodeWithTag("hrv_device_toggle").assertTextEquals("Rozłącz").performClick(); assertEquals(listOf("start", "rozlacz"), events)
    }

    @Test fun brakZgodyBluetoothPokazujeKomunikatPrzyUrzadzeniu() {
        show(ui(hr = HeartRateSnapshot()), message = "Bez zgody na Bluetooth nie połączę się z paskiem H9.")
        rule.onNodeWithTag("hrv_device_message").assertTextContains("Bez zgody na Bluetooth", substring = true)
    }

    @Test fun nagrywaniePokazujePierscienTetnoPrzerwijIBrakRmssdNaZywo() {
        show(ui(ProtocolState.Recording(72, 180, 88, 3), hr = HeartRateSnapshot(bpm = 61, rmssdMs = 54.0, status = SensorStatus.LIVE, lastPacketTimestampMs = System.currentTimeMillis())))
        rule.onNodeWithTag("hrv_ring_center").assertTextEquals("1:48"); rule.onNodeWithTag("hrv_ring_caption").assertTextEquals("z 3:00")
        rule.onNodeWithText("KROK 2 Z 2 · REJESTRACJA R-R").assertIsDisplayed()
        rule.onNodeWithText("61 BPM").assertExists()
        rule.onNodeWithText("88").assertExists()
        rule.onNodeWithText("3%").assertExists()
        rule.onNodeWithText("1:12").assertExists()
        rule.onNodeWithTag("hrv_start").assertDoesNotExist(); rule.onNodeWithTag("hrv_autosave").assertTextEquals("Automatyczny zapis po zakończeniu nagrania (3:00).")
        rule.onNodeWithTag("hrv_content").performScrollToNode(hasTestTag("hrv_device_toggle"))
        rule.onNodeWithTag("hrv_device_toggle").assertIsNotEnabled()
        rule.onNodeWithTag("hrv_cancel").assertTextEquals("Przerwij").performClick(); assertEquals(listOf("przerwij"), events)
        assertEquals("RMSSD na żywo nie jest pokazywany", 0, rule.onAllNodesWithTextSubstring("RMSSD"))
    }

    @Test fun przygotowaniePokazujeSekundyDoStartuIPrzerwij() {
        show(ui(ProtocolState.Preparing(12, 30)))
        rule.onNodeWithTag("hrv_ring_center").assertTextEquals("12"); rule.onNodeWithTag("hrv_message").assertTextContains("oddychać spokojnie", substring = true); rule.onNodeWithTag("hrv_cancel").assertIsDisplayed()
    }

    @Test fun zapisIWynikPokazujaKomunikatIZamknij() {
        show(ui(ProtocolState.Done(HrvResult(54.4, 58, 200, 190, 180, 0.02, 180, com.bioos.domain.hrv.HrvQuality.OK, emptyList()), true, "Zapisano jako HRV dnia.")))
        rule.onNodeWithTag("hrv_message").assertTextContains("HRV (RMSSD): 54 ms", substring = true); rule.onNodeWithTag("hrv_close").performClick(); assertEquals(listOf("zamknij"), events)
    }

    @Test fun bladProtokoluPokazujeKomunikatSerwisu() {
        show(ui(ProtocolState.Failed("Pas H9 nie przesyła tętna (Rozłączony).")))
        rule.onNodeWithTag("hrv_message").assertTextContains("Pas H9 nie przesyła tętna", substring = true); rule.onNodeWithTag("hrv_start").assertIsEnabled()
    }

    @Test fun ostatniPomiarZTrendem7DniIBackWolaWstecz() {
        val recs = listOf(MorningRecord("2026-11-24", 0, rmssdMs = 50.0), MorningRecord("2026-11-26", 0, rmssdMs = 52.0), MorningRecord(today, 0, rmssdMs = 54.0))
        show(ui(records = recs, baseline = HrvBaseline(51.0, 5)))
        rule.onNodeWithTag("hrv_last_title").assertTextEquals("Ostatni pomiar, dziś rano"); rule.onNodeWithTag("hrv_last_value").assertTextEquals("HRV 54 ms")
        rule.onNodeWithTag("hrv_trend").assertIsDisplayed(); rule.onNodeWithTag("hrv_baseline").assertTextContains("Norma: 51 ms", substring = true)
        rule.onNodeWithTag("hrv_back").performClick(); assertEquals(listOf("wstecz"), events)
    }

    @Test fun jedenPomiarBezTrendu_brakKartyTrendu() {
        show(ui(records = listOf(MorningRecord(today, 0, rmssdMs = 54.0))))
        rule.onNodeWithTag("hrv_trend").assertDoesNotExist(); rule.onNodeWithTag("hrv_baseline").assertTextContains("za mało pomiarów", substring = true)
    }

    @Test fun brakPomiarowPokazujePustyStanHistorii() {
        show(ui())
        rule.onNodeWithTag("hrv_content").performScrollToNode(androidx.compose.ui.test.hasText("HRV —"))
        rule.onNodeWithText("HRV —").assertIsDisplayed()
        rule.onNodeWithTag("hrv_trend").assertDoesNotExist()
    }

    @Test fun kartaWejsciaPokazujeStanIOtwieraPlansze() {
        val (summary, progress) = hrvEntrySummary(ui(ProtocolState.Recording(72, 180, 88, 3)))
        rule.setContent { BioThemeSwitch(NewUiFlag(initial = true)) { HrvEntryCard(summary, progress) { events += "otworz" } } }
        rule.onNodeWithTag("hrv_entry_summary").assertTextEquals("Pomiar trwa — zostało 1:48"); rule.onNodeWithTag("hrv_entry_open").assertTextEquals("Pokaż pomiar").performClick(); assertEquals(listOf("otworz"), events)
    }

    @Test fun kartaWejsciaWStanieSpoczynkuMowiOBrakuPomiaru() {
        val (summary, progress) = hrvEntrySummary(ui())
        rule.setContent { BioThemeSwitch(NewUiFlag(initial = true)) { HrvEntryCard(summary, progress) { } } }
        rule.onNodeWithTag("hrv_entry_summary").assertTextContains("Brak pomiaru", substring = true); rule.onNodeWithTag("hrv_entry_open").assertTextEquals("Pomiar HRV")
    }

    @Test fun kartaNaDzisPokazujePrzyczyneBleduPomiaru() {
        val state = ui(ProtocolState.Failed("Utracono sygnał H9."))
        val (summary, progress) = hrvEntrySummary(state)
        rule.setContent { BioThemeSwitch(NewUiFlag(initial = true)) { HrvEntryCard(summary, progress, state.messageIsError) {} } }
        rule.onNodeWithTag("hrv_entry_summary").assertTextContains("Utracono sygnał H9.", substring = true)
    }

    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithTextSubstring(t: String): Int =
        onAllNodes(androidx.compose.ui.test.hasText(t, substring = true)).fetchSemanticsNodes().size
}
