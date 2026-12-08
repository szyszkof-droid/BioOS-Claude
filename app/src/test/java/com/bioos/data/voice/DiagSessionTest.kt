package com.bioos.data.voice

import com.bioos.domain.voice.AudioClip
import com.bioos.domain.voice.AudioLossReason
import com.bioos.domain.voice.C01Scenario
import com.bioos.domain.voice.CaptureEvent
import com.bioos.domain.voice.CaptureSource
import com.bioos.domain.voice.CueKind
import com.bioos.domain.voice.DiagKind
import com.bioos.domain.voice.DiagPlan
import com.bioos.domain.voice.DiagPrecheck
import com.bioos.domain.voice.DiagSession
import com.bioos.domain.voice.EndReason
import com.bioos.domain.voice.MicCapture
import com.bioos.domain.voice.VadParams
import com.bioos.domain.voice.VoiceSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.sin

/** Sesja nagrań (29 pozycji): plan z rozkładem odległości, scenariusz C01, przebieg (następna pozycja, Pomiń, Powtórz, wznowienie), automatyczne zakończenie i kontrola ustawień. */
class DiagSessionTest {
    @get:Rule val tmp = TemporaryFolder()

    // ---------- plan ----------

    @Test fun `rozklad odleglosci W01-W20 jak w poleceniu`() {
        fun d(n: Int) = DiagPlan.byName("W%02d".format(n))!!
        assertTrue((1..5).all { d(it).distance.contains("0,5 m") && d(it).condition.contains("okap wyłączony") })
        assertTrue((6..10).all { d(it).distance.startsWith("ok. 1 m") && d(it).condition.contains("okap wyłączony") })
        assertTrue((11..14).all { d(it).distance.contains("1,5 m") })
        assertTrue((15..17).all { d(it).distance.contains("2 m") && d(it).condition.contains("okap wyłączony") })
        assertTrue((18..19).all { d(it).distance.startsWith("ok. 1 m") && d(it).condition.contains("okap WŁĄCZONY") })
        assertTrue(d(20).distance.contains("3 m") && d(20).note!!.contains("CICHO") && d(20).condition.contains("cichy pokój"))
        assertTrue((1..20).all { d(it).say == "Hej Bajo." })
    }

    @Test fun `komendy WK to Hej Bajo plus rozne skladniki z dluzsza cisza konczaca`() {
        val wk = DiagPlan.items.filter { it.kind == DiagKind.COMMAND }
        assertEquals(5, wk.size); assertTrue(wk.all { it.say!!.startsWith("Hej Bajo, ") })
        assertEquals(5, wk.map { it.say }.toSet().size)
        assertTrue(wk.all { it.silenceMsOverride == 1000 })
        assertTrue(wk.any { it.say!!.contains("jajka") } && wk.any { it.say!!.contains("twarogu") } && wk.any { it.say!!.contains("mleka") })
    }

    @Test fun `tlo - N po 60 s i C po 3 min, bez slow uzytkownika w N`() {
        for (n in listOf("N03", "N04", "N05")) { val i = DiagPlan.byName(n)!!; assertEquals(60, i.autoStopSec); assertNull(i.say) }
        assertEquals(180, DiagPlan.byName("C01")!!.autoStopSec)
        assertTrue(DiagPlan.byName("N05")!!.condition.contains("BEZ ŻADNYCH SŁÓW"))
        assertTrue(DiagPlan.byName("N03")!!.distance.contains("telewizor"))
    }

    @Test fun `kazda pozycja ma odliczanie i kazda W-WK-N-C ma odleglosc i warunek`() {
        for (i in DiagPlan.items) { assertTrue(i.name, i.countdownSec in 2..10); assertTrue(i.distance.isNotBlank() && i.condition.isNotBlank()) }
        assertTrue("dalej od telefonu = dłuższe odliczanie", DiagPlan.byName("W20")!!.countdownSec > DiagPlan.byName("W11")!!.countdownSec && DiagPlan.byName("W11")!!.countdownSec > DiagPlan.byName("W01")!!.countdownSec)
    }

    // ---------- scenariusz C01 ----------

    @Test fun `scenariusz C01 - 8 skladnikow, dwie rozmowy obok, jedna poprawka, przerwy 5-10 s`() {
        val cues = C01Scenario.cues
        val dictate = cues.filter { it.kind == CueKind.DICTATE }
        assertTrue("składników (bez „usuń” i „ile to razem”): ${dictate.size}", dictate.size - 2 in 6..8)
        assertEquals(2, cues.count { it.kind == CueKind.ASIDE }); assertEquals(1, cues.count { it.kind == CueKind.CORRECTION })
        assertTrue(cues.single { it.kind == CueKind.CORRECTION }.text.contains("mleko dwa procent"))
        assertTrue(cues.zipWithNext().all { (a, b) -> b.atSec > a.atSec }); assertTrue(cues.last().atSec < C01Scenario.DURATION_SEC)
        // odstępy między początkami wypowiedzi: zdanie ok. 3 s + przerwa 5-10 s => 8-14 s
        assertTrue(cues.zipWithNext().dropLast(1).all { (a, b) -> b.atSec - a.atSec in 8..14 })
        assertEquals(DiagPlan.byName("C01")!!.autoStopSec, C01Scenario.DURATION_SEC)
    }

    @Test fun `stan scenariusza w czasie`() {
        assertNull(C01Scenario.stateAt(0).current); assertEquals(2, C01Scenario.stateAt(0).nextInSec)
        val s = C01Scenario.stateAt(20)
        assertEquals("Dwie łyżki oliwy z oliwek.", s.current!!.text); assertEquals(C01Scenario.cues[2].atSec - 20, s.nextInSec)
        val last = C01Scenario.stateAt(179); assertEquals(CueKind.END, last.current!!.kind); assertNull(last.nextInSec)
    }

    // ---------- automatyczne zakończenie ----------

    @Test fun `W i WK koncza sie po koncu mowy, N i C po czasie`() {
        val w = DiagPlan.byName("W01")!!; val n = DiagPlan.byName("N03")!!; val c = DiagPlan.byName("C01")!!
        assertFalse(DiagSession.shouldAutoStop(w, 3_000, speechStarted = false, speechEnded = false))
        assertFalse(DiagSession.shouldAutoStop(w, 3_000, speechStarted = true, speechEnded = false))
        assertTrue(DiagSession.shouldAutoStop(w, 3_000, speechStarted = true, speechEnded = true))
        assertTrue("limit czasu W", DiagSession.shouldAutoStop(w, 8_000, false, false))
        assertFalse("N nie kończy się po końcu mowy (telewizor)", DiagSession.shouldAutoStop(n, 10_000, true, true)); assertFalse(DiagSession.shouldAutoStop(n, 59_999, true, true)); assertTrue(DiagSession.shouldAutoStop(n, 60_000, false, false))
        assertFalse(DiagSession.shouldAutoStop(c, 179_999, true, true)); assertTrue(DiagSession.shouldAutoStop(c, 180_000, false, false))
    }

    // ---------- kontrola ustawień ----------

    @Test fun `kontrola ustawien - zrodlo MIC, czulosc i cisza domyslne`() {
        assertTrue(DiagPrecheck.problems(VoiceSettings(audioSource = CaptureSource.MIC)).isEmpty())
        assertEquals(3, DiagPrecheck.problems(VoiceSettings(audioSource = CaptureSource.VOICE_COMMUNICATION, sensitivity = 2.0, silenceMs = 1500)).size)
        val fixed = DiagPrecheck.fixed(VoiceSettings(audioSource = CaptureSource.UNPROCESSED, sensitivity = 4.0, silenceMs = 2500))
        assertEquals(CaptureSource.MIC, fixed.audioSource); assertEquals(1.0, fixed.sensitivity, 0.0); assertEquals(VadParams.DEFAULT_SILENCE_MS, fixed.silenceMs)
        assertTrue(DiagPrecheck.problems(fixed).isEmpty())
    }

    // ---------- przebieg sesji ----------

    private fun item(n: String) = DiagPlan.byName(n)!!

    @Test fun `po zapisie automatycznie nastepna pozycja i podsumowanie`() {
        val saved = mutableSetOf<String>(); val flow = DiagSessionFlow({ saved }, MemoryDiagProgress())
        assertEquals("W01", flow.current()!!.name); assertEquals("Gotowe: 0 z 29", flow.summary())
        saved += "W01"; flow.onSaved(item("W01"), speechDetected = true)
        assertEquals("W02", flow.current()!!.name); assertEquals(0, flow.ui.value.previousIndex); assertEquals("Gotowe: 1 z 29", flow.summary())
    }

    @Test fun `brak wykrytej mowy zostawia pozycje do powtorzenia z komunikatem`() {
        val saved = mutableSetOf<String>(); val flow = DiagSessionFlow({ saved }, MemoryDiagProgress())
        saved += "W01"; flow.onSaved(item("W01"), speechDetected = false)
        assertEquals("W01", flow.current()!!.name); assertTrue(flow.ui.value.notice!!.contains("Nie wykryto mowy"))
        flow.onSaved(item("W01"), speechDetected = true)       // po ponownym nagraniu
        assertEquals("W02", flow.current()!!.name); assertNull(flow.ui.value.notice)
    }

    @Test fun `tlo bez tekstu nie wymaga wykrytej mowy`() {
        val saved = mutableSetOf("W01"); val flow = DiagSessionFlow({ saved }, MemoryDiagProgress(setOf()))
        // przejście na N03 przez pominięcie reszty
        for (k in 2..20) flow.skip(); for (k in 1..5) flow.skip()
        assertEquals("N03", flow.current()!!.name)
        saved += "N03"; flow.onSaved(item("N03"), speechDetected = false)
        assertEquals("N04", flow.current()!!.name)
    }

    @Test fun `Pomin zapamietuje pozycje, Powtorz poprzednie wraca do ostatniego nagrania`() {
        val saved = mutableSetOf<String>(); val progress = MemoryDiagProgress(); val flow = DiagSessionFlow({ saved }, progress)
        saved += "W01"; flow.onSaved(item("W01"), true)
        flow.skip(); assertEquals("W03", flow.current()!!.name); assertEquals(setOf("W02"), progress.skipped())
        assertTrue(flow.repeatPrevious()); assertEquals("W01", flow.current()!!.name)
        saved += "W01"; flow.onSaved(item("W01"), true)                      // po powtórce idzie do pierwszej niezałatwionej, nie do W02 (pominięte)
        assertEquals("W03", flow.current()!!.name)
    }

    @Test fun `wznowienie po przerwie - pierwsza pozycja bez nagrania i bez Pomin`() {
        val saved = mutableSetOf("W01", "W02", "W04"); val flow = DiagSessionFlow({ saved }, MemoryDiagProgress(setOf("W03")))
        assertEquals("W05", flow.current()!!.name)
        assertEquals("Gotowe: 3 z 29 (pominięte: 1)", flow.summary())
    }

    @Test fun `koniec sesji - podsumowanie i powrot do pominietych`() {
        val saved = DiagPlan.items.map { it.name }.filter { it != "W03" }.toMutableSet(); val flow = DiagSessionFlow({ saved }, MemoryDiagProgress(setOf("W03")))
        assertTrue(flow.finished()); assertEquals("Gotowe: 28 z 29 (pominięte: 1)", flow.summary()); assertEquals(listOf("W03"), flow.skippedPending())
        assertTrue(flow.revisitSkipped()); assertEquals("W03", flow.current()!!.name)
        saved += "W03"; flow.onSaved(item("W03"), true)
        assertTrue(flow.finished()); assertEquals("Gotowe: 29 z 29", flow.summary()); assertTrue(flow.skippedPending().isEmpty())
    }

    // ---------- rejestrator: zdarzenia mowy, cisza WK, wynik ----------

    private class FakeCapture : MicCapture {
        var clip: AudioClip? = null; var timeline: List<String> = emptyList(); var lastVad: VadParams? = null; var onEvent: ((CaptureEvent) -> Unit)? = null
        override fun start(vad: VadParams, source: CaptureSource, continuous: Boolean, onEvent: (CaptureEvent) -> Unit): AudioLossReason? { lastVad = vad; this.onEvent = onEvent; return null }
        override fun stop() {}
        override fun takeClip(): AudioClip? = null
        override fun stopAndTake(): AudioClip? = clip
        override fun takeTimeline(): List<String> = timeline.also { timeline = emptyList() }
    }

    private fun tone(): AudioClip { val n = 16 * 1500; val b = ByteArray(n * 2); for (i in 0 until n) { val v = (3000 * sin(i * 0.3)).toInt(); b[2 * i] = (v and 0xFF).toByte(); b[2 * i + 1] = ((v shr 8) and 0xFF).toByte() }; return AudioClip(b, 16_000) }
    private fun rig(): Pair<DiagRecorder, FakeCapture> { val c = FakeCapture(); return DiagRecorder(c, DiagFiles(File(tmp.root, "d")), { VoiceSettings(audioSource = CaptureSource.MIC) }, { 1_000L }) to c }

    @Test fun `zdarzenia poczatku i konca mowy trafiaja do stanu, nowe nagranie je zeruje`() {
        val (rec, cap) = rig(); cap.clip = tone()
        assertNull(rec.start(item("W01")))
        cap.onEvent!!(CaptureEvent.SpeechStarted); cap.onEvent!!(CaptureEvent.SpeechEnded(EndReason.SILENCE))
        assertTrue(rec.state.value.speechStarted && rec.state.value.speechEnded)
        rec.stop()
        assertNull(rec.start(item("W02"))); assertFalse(rec.state.value.speechStarted || rec.state.value.speechEnded)
    }

    @Test fun `WK uzywa dluzszej ciszy koncowej niz ustawienia, W ta z ustawien`() {
        val (rec, cap) = rig()
        rec.start(item("WK01")); assertEquals(1000, cap.lastVad!!.silenceMs); rec.cancel()
        rec.start(item("W01")); assertEquals(VadParams.DEFAULT_SILENCE_MS, cap.lastVad!!.silenceMs)
    }

    @Test fun `wynik zapisu - wykryta mowa albo ostrzezenie dla pozycji z tekstem`() {
        val (rec, cap) = rig(); cap.clip = tone()
        cap.timeline = listOf("400\tPOCZĄTEK MOWY\tpoziom -40 dBFS, próg -50 dBFS, szum -60 dBFS", "1100\tKONIEC MOWY (SILENCE)\tpoziom -60 dBFS, próg -50 dBFS, szum -60 dBFS")
        rec.start(item("W01")); rec.stop()
        val ok = rec.state.value.lastResult!!; assertTrue(ok.saved && ok.speechDetected); assertFalse(rec.state.value.messageIsError)
        rec.start(item("W02")); rec.stop()          // bez znaczników = bez mowy
        val bad = rec.state.value.lastResult!!; assertTrue(bad.saved && !bad.speechDetected); assertTrue(rec.state.value.messageIsError); assertTrue(rec.state.value.message!!.contains("NIE wykryto mowy"))
        rec.start(item("N03")); rec.stop()          // tło: brak mowy jest oczekiwany
        assertFalse(rec.state.value.messageIsError)
    }

    @Test fun `postep sesji nie traci nagran po ponownym otwarciu`() {
        val (rec, cap) = rig(); cap.clip = tone()
        cap.timeline = listOf("400\tPOCZĄTEK MOWY\tx"); rec.start(item("W01")); rec.stop()
        val (again, _) = rig(); val flow = DiagSessionFlow({ again.state.value.saved }, MemoryDiagProgress())
        assertEquals("W02", flow.current()!!.name); assertNotNull(again.state.value.saved.firstOrNull { it == "W01" })
    }
}
