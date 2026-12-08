package com.bioos.domain.hrv

import com.bioos.core.bus.HeartRateSnapshot
import com.bioos.core.bus.SensorStatus
import com.bioos.data.hr.MorningHrvService.ProtocolState
import com.bioos.domain.readiness.HrvBaseline
import com.bioos.domain.readiness.MorningRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plansza „Pomiar HRV” (3.1): tylko dane, które aplikacja ma; RMSSD na żywo nie jest pokazywany; stany protokołu, urządzenie, ostatni pomiar i trend. */
class HrvScreenModelTest {
    private val params = HrvProtocolParams()
    private val today = "2026-11-28"
    private val live = HeartRateSnapshot(bpm = 62, status = SensorStatus.LIVE, lastPacketTimestampMs = System.currentTimeMillis(), statusNote = "OK")
    private val off = HeartRateSnapshot()
    private fun build(state: ProtocolState, hr: HeartRateSnapshot = live, records: List<MorningRecord> = emptyList(), baseline: HrvBaseline? = null) =
        HrvScreenModel.build(state, hr, baseline, records, today, params, "bateria: ok")

    @Test fun `brak H9 - start nieaktywny z powodem w jednej linii, urzadzenie niepolaczone`() {
        val ui = build(ProtocolState.Idle, off)
        assertEquals(HrvPhase.IDLE, ui.phase); assertFalse(ui.startEnabled); assertNotNull(ui.startDisabledReason)
        assertTrue("aktualny sygnał H9" in ui.startDisabledReason!!)
        assertEquals("Polar H9 · niepołączony", ui.device.title); assertFalse(ui.device.connected); assertEquals(HrvTone.NEUTRAL, ui.device.tone)
    }

    @Test fun `pas z sygnalem - start aktywny, urzadzenie polaczone, tetno na zywo`() {
        val ui = build(ProtocolState.Idle)
        assertTrue(ui.startEnabled); assertNull(ui.startDisabledReason); assertEquals("Polar H9 · połączony", ui.device.title); assertTrue(ui.device.connected)
        assertEquals("Sygnał na żywo: 62 BPM", ui.device.signal); assertEquals("bateria: ok", ui.device.battery); assertEquals(HrvTone.OK, ui.device.tone)
    }

    @Test fun `stany urzadzenia - laczenie, nieaktualny sygnal, blad`() {
        assertEquals("Polar H9 · łączenie…", HrvScreenModel.device(HeartRateSnapshot(status = SensorStatus.CONNECTING), "").title)
        assertEquals("Polar H9 · sygnał nieaktualny", HrvScreenModel.device(HeartRateSnapshot(status = SensorStatus.STALE), "").title)
        val err = HrvScreenModel.device(HeartRateSnapshot(status = SensorStatus.ERROR, statusNote = "Błąd"), "")
        assertEquals("Polar H9 · błąd połączenia", err.title); assertFalse(err.connected); assertEquals(HrvTone.DANGER, err.tone)
    }

    @Test fun `przygotowanie - pierscien liczy sekundy do startu`() {
        val ui = build(ProtocolState.Preparing(secondsLeft = 12, totalSec = 30))
        assertEquals(HrvPhase.PREPARING, ui.phase); assertEquals("12", ui.ring!!.center); assertEquals("s do startu pomiaru", ui.ring!!.caption); assertEquals(0.6f, ui.ring!!.fraction, 0.001f)
        assertEquals("Pozostać w pozycji leżącej i oddychać spokojnie.", ui.message)
    }

    @Test fun `nagrywanie - odliczanie 3 min, tetno uderzenia i artefakty, BEZ RMSSD na zywo`() {
        val ui = build(ProtocolState.Recording(elapsedSec = 72, totalSec = 180, beats = 88, artifactPct = 3), HeartRateSnapshot(bpm = 61, rmssdMs = 54.0, status = SensorStatus.LIVE, lastPacketTimestampMs = System.currentTimeMillis()))
        assertEquals("1:48", ui.ring!!.center); assertEquals("z 3:00", ui.ring!!.caption); assertEquals(0.4f, ui.ring!!.fraction, 0.001f)
        assertEquals(HrvRecordingUi(61, 88, 3, "1:12"), ui.recording)
        assertEquals("Automatyczny zapis po zakończeniu nagrania (3:00).", ui.autoSaveNote)
    }

    @Test fun `zachowane tetno po utracie sygnalu i brak R-R nie udaja pomiarow`() {
        val stale = live.copy(lastPacketTimestampMs = System.currentTimeMillis() - 60_000)
        assertEquals(HrvRecordingUi(null, 0, null, "0:00"), build(ProtocolState.Recording(0, 180, 0, 0), stale).recording)
    }

    @Test fun `zapis i wynik - przyjety i odrzucony`() {
        assertEquals("Zapisywanie wyniku…", build(ProtocolState.Saving).message)
        val ok = build(ProtocolState.Done(HrvResult(54.4, 58, 200, 190, 180, 0.02, 180, com.bioos.domain.hrv.HrvQuality.OK, emptyList()), true, "Zapisano."))
        assertEquals(HrvPhase.DONE, ok.phase); assertEquals("HRV (RMSSD): 54 ms • tętno spoczynkowe: 58 BPM\nZapisano.", ok.message); assertFalse(ok.messageIsError)
        val bad = build(ProtocolState.Done(HrvResult(null, null, 50, 10, 5, 0.4, 180, com.bioos.domain.hrv.HrvQuality.TOO_MANY_ARTIFACTS, emptyList()), false, "Za dużo artefaktów."))
        assertEquals("Pomiar odrzucony\nZa dużo artefaktów.", bad.message); assertTrue(bad.messageIsError)
    }

    @Test fun `blad protokolu - komunikat serwisu i mozliwosc ponowienia przy sygnale`() {
        val ui = build(ProtocolState.Failed("Pas H9 nie przesyła tętna."))
        assertEquals(HrvPhase.FAILED, ui.phase); assertEquals("Pas H9 nie przesyła tętna.", ui.message); assertTrue(ui.messageIsError); assertTrue(ui.startEnabled)
    }

    @Test fun `ostatni pomiar i trend 7 dni z istniejacych zapisow`() {
        val recs = listOf(
            MorningRecord("2026-11-20", 0, rmssdMs = 40.0),                          // starszy niż 7 dni (okno: 22–28.11)
            MorningRecord("2026-11-23", 0, rmssdMs = 50.0), MorningRecord("2026-11-25", 0, rmssdMs = 52.0), MorningRecord("2026-11-26", 0, readiness = 6),   // bez HRV
            MorningRecord("2026-11-28", 0, rmssdMs = 54.0)
        )
        assertEquals(listOf(50.0, 52.0, 54.0), HrvScreenModel.trend7(recs, today))
        val last = build(ProtocolState.Idle, records = recs, baseline = HrvBaseline(51.0, 5)).last!!
        assertEquals("Ostatni pomiar, dziś rano", last.title); assertEquals("HRV 54 ms", last.valueText); assertEquals("Norma: 51 ms (średnia z 5 dni).", last.baselineText); assertEquals(3, last.trend.size)
    }

    @Test fun `ostatni pomiar sprzed dni i brak pomiarow - bez wartosci zastepczych`() {
        val old = HrvScreenModel.last(listOf(MorningRecord("2026-11-25", 0, rmssdMs = 47.0)), null, today)!!
        assertEquals("Ostatni pomiar, 25.11.2026", old.title); assertTrue(old.baselineText.startsWith("Norma 7 dni wymaga"))
        assertNull("brak pomiarów = brak karty, nie 0", HrvScreenModel.last(emptyList(), null, today)); assertNull(build(ProtocolState.Idle).last)
        assertEquals(emptyList<Double>(), HrvScreenModel.trend7(listOf(MorningRecord(today, 0, readiness = 7)), today))
    }

    @Test fun `czas mm ss`() { assertEquals("3:00", HrvScreenModel.mmss(180)); assertEquals("0:05", HrvScreenModel.mmss(5)); assertEquals("0:00", HrvScreenModel.mmss(-3)) }
}
