package com.bioos.domain.voice

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sesja kuchenna v1: licznik ciszy, reset po segmencie, wstrzymanie, wznowienie (dotyk/powiadomienie/BT), zatrzymanie w trakcie przetwarzania, kolejka, cofnięcie, limit sesji, bramka. */
@OptIn(ExperimentalCoroutinesApi::class)
class KitchenSessionTest {
    private class FakeCapture : MicCapture {
        var refuse: AudioLossReason? = null; var onEvent: ((CaptureEvent) -> Unit)? = null
        var starts = 0; var stops = 0; var takes = 0; var flush: AudioClip? = VoiceEngineTest.loud(1200)
        override fun start(vad: VadParams, source: CaptureSource, continuous: Boolean, onEvent: (CaptureEvent) -> Unit): AudioLossReason? = startSegments(vad, source, onEvent)
        override fun startSegments(vad: VadParams, source: CaptureSource, onEvent: (CaptureEvent) -> Unit): AudioLossReason? { starts++; if (refuse != null) return refuse; this.onEvent = onEvent; return null }
        override fun stop() { stops++ }
        override fun takeClip(): AudioClip? = null
        override fun stopAndTake(): AudioClip? { takes++; stops++; return flush }
        fun segment(ms: Int = 1200) { onEvent!!(CaptureEvent.SpeechStarted); onEvent!!(CaptureEvent.Segment(VoiceEngineTest.loud(ms))); onEvent!!(CaptureEvent.SpeechEnded(EndReason.SILENCE)) }
    }
    private class FakeHaptics : Haptics { var ticks = 0; override fun tick() { ticks++ } }
    private class FakeBrain : VoiceBrainPort {
        val handled = mutableListOf<String>(); var gate: CompletableDeferred<Unit>? = null
        var reply: (String) -> BrainReply = { BrainReply("Dodano.", added = listOf(AddedRef(it, 100.0))) }
        val undone = mutableListOf<List<AddedRef>>()
        override suspend fun handle(transcript: String): BrainReply { handled += transcript; gate?.await(); return reply(transcript) }
        override suspend fun undo(refs: List<AddedRef>): Int { undone += refs; return refs.size }
        val spokenAt = mutableListOf<Long?>()
        override suspend fun handleSpoken(transcript: String, spokenAtMs: Long?): BrainReply { spokenAt += spokenAtMs; return handle(transcript) }
    }

    private class MemStore(var staleToPurge: Int = 0) : ClipQueueStore {
        val clips = linkedMapOf<Long, AudioClip>()
        override fun save(id: Long, clip: AudioClip, conversationId: Long?) { clips[id] = clip }
        var savedAt = 0L
        override fun loadAll() = clips.map { StoredClip(it.key, it.value, savedAt) }
        override fun delete(id: Long, conversationId: Long?) { clips.remove(id) }
        override fun purgeStale(maxAgeMs: Long) = staleToPurge
    }

    private class Rig(val scope: TestScope, config: SessionConfig = SessionConfig(), known: (String) -> Boolean = { true }) {
        val cap = FakeCapture(); val hap = FakeHaptics(); val brain = FakeBrain(); val store = MemStore()
        var now = 0L; var cfg = config; val stt = ArrayDeque<SttResult>(); var sttCalls = 0; var sttHang = false
        val session = KitchenSession(scope, cap, { sttCalls++; if (sttHang) kotlinx.coroutines.awaitCancellation(); stt.removeFirstOrNull() ?: SttResult.Ok("dodaj jajka") }, brain, hap, { VadParams() to CaptureSource.MIC }, { cfg }, { now }, store = store, knownProduct = { known })
        fun at(ms: Long) { now = ms; session.tick() }
        val st get() = session.state.value
    }

    @Test fun `limit ciszy - odliczanie, zamkniecie okna, mikrofon zwolniony, wibracja`() = runTest {
        val r = Rig(this); r.session.start(); runCurrent()
        assertEquals(SessionPhase.LISTENING, r.st.phase); assertEquals(1, r.cap.starts)
        r.at(5_000); assertEquals(10_000L, r.st.remainingMs); assertEquals(SessionPhase.LISTENING, r.st.phase)
        r.at(14_999); assertEquals(SessionPhase.LISTENING, r.st.phase)
        val ticks = r.hap.ticks; r.at(15_000)
        assertEquals(SessionPhase.PAUSED, r.st.phase); assertEquals(1, r.cap.stops); assertEquals(ticks + 1, r.hap.ticks); assertNull(r.st.remainingMs)
    }

    @Test fun `gotowosc po kalibracji - wibracja i flaga ready dopiero po zdarzeniu Ready, nie od razu po Start`() = runTest {
        val r = Rig(this); r.session.start(); runCurrent()
        val ticks = r.hap.ticks
        assertFalse("tuż po Start mikrofon się kalibruje", r.st.ready)
        r.cap.onEvent!!(CaptureEvent.Ready); runCurrent()
        assertTrue(r.st.ready); assertEquals("krótka wibracja po kalibracji", ticks + 1, r.hap.ticks)
        // wstrzymanie i wznowienie otwiera mikrofon od nowa: znów kalibracja i znów sygnał
        r.at(15_000); r.session.resume(ResumeSource.TAP); runCurrent()
        assertFalse(r.st.ready)
    }

    @Test fun `mowa zaraz po starcie trafia do kolejki jak kazda inna`() = runTest {
        val r = Rig(this); r.session.start(); runCurrent()
        r.cap.segment(); runCurrent()          // pierwszy segment natychmiast po Start (przed zdarzeniem Ready)
        advanceUntilIdle()
        assertEquals(1, r.brain.handled.size)
    }

    @Test fun `czas wypowiedzi trafia do asystenta - zywy segment ma czas biezacy, przywrocony z poprzedniej sesji czas zapisu (stary)`() = runTest {
        val r = Rig(this); r.store.savedAt = 111L
        r.store.clips[7] = VoiceEngineTest.loud(1200)            // fragment zapisany w poprzedniej sesji
        r.session.start(); runCurrent(); advanceUntilIdle()
        assertEquals(listOf<Long?>(111L), r.brain.spokenAt)       // przywrócony: czas zapisu, nie „teraz”
        r.cap.segment(); advanceUntilIdle()
        assertEquals(2, r.brain.spokenAt.size); assertTrue("żywy segment: czas bieżący", r.brain.spokenAt[1]!! > 1_000_000_000L)
    }

    @Test fun `kazdy segment zeruje licznik`() = runTest {
        val r = Rig(this); r.session.start(); runCurrent()
        r.at(10_000); r.cap.segment(); runCurrent()
        r.at(24_999); assertEquals(SessionPhase.LISTENING, r.st.phase)
        r.at(25_000); assertEquals(SessionPhase.PAUSED, r.st.phase)
    }

    @Test fun `trwajaca mowa nie zamyka okna`() = runTest {
        val r = Rig(this); r.session.start(); runCurrent()
        r.at(1_000); r.cap.onEvent!!(CaptureEvent.SpeechStarted); runCurrent()
        r.at(40_000); assertEquals(SessionPhase.LISTENING, r.st.phase); assertTrue(r.st.speaking)
        r.at(40_100); r.cap.onEvent!!(CaptureEvent.SpeechEnded(EndReason.SILENCE)); runCurrent()
        r.at(55_100); assertEquals(SessionPhase.PAUSED, r.st.phase)
    }

    @Test fun `suwak - inny limit i tryb ciagly bez limitu`() = runTest {
        val r = Rig(this, SessionConfig(silenceLimitSec = 5)); r.session.start(); runCurrent(); r.at(5_000); assertEquals(SessionPhase.PAUSED, r.st.phase)
        val c = Rig(this, SessionConfig(silenceLimitSec = null, idleStopMs = Long.MAX_VALUE)); c.session.start(); runCurrent(); c.at(3_600_000); assertEquals(SessionPhase.LISTENING, c.st.phase); assertNull(c.st.remainingMs)
        assertEquals(15, SessionConfig.DEFAULT_SILENCE_SEC); assertEquals(listOf(5, 10, 15, 20, 30, 60), SessionConfig.STOPS)
    }

    @Test fun `wznowienie dotykiem, z powiadomienia i przyciskiem BT otwiera okno od nowa`() = runTest {
        for (src in listOf(ResumeSource.TAP, ResumeSource.NOTIFICATION, ResumeSource.BLUETOOTH)) {
            val r = Rig(this); r.session.start(); runCurrent(); r.at(15_000); assertEquals(SessionPhase.PAUSED, r.st.phase)
            r.at(20_000); r.session.resume(src)
            assertEquals(src.name, SessionPhase.LISTENING, r.st.phase); assertEquals(2, r.cap.starts)
            r.at(34_999); assertEquals(SessionPhase.LISTENING, r.st.phase); r.at(35_000); assertEquals(SessionPhase.PAUSED, r.st.phase)
        }
    }

    @Test fun `odmowa mikrofonu - komunikat, sesja nie startuje`() = runTest {
        val r = Rig(this); r.cap.refuse = AudioLossReason.MIC_TAKEN; r.session.start(); runCurrent()
        assertEquals(SessionPhase.OFF, r.st.phase); assertTrue(r.st.noticeIsError); assertNotNull(r.st.notice)
    }

    @Test fun `utrata mikrofonu wstrzymuje sesje z komunikatem`() = runTest {
        val r = Rig(this); r.session.start(); runCurrent(); r.cap.onEvent!!(CaptureEvent.Lost(AudioLossReason.PHONE_CALL)); runCurrent()
        assertEquals(SessionPhase.PAUSED, r.st.phase); assertTrue(r.st.noticeIsError)
        r.session.resume(ResumeSource.TAP); assertEquals(SessionPhase.LISTENING, r.st.phase)
    }

    @Test fun `kolejka - segmenty przetwarzane po kolei, wynik jako z mowy`() = runTest {
        val r = Rig(this); r.stt += SttResult.Ok("sto gramów twarogu"); r.stt += SttResult.Ok("dwa jajka"); r.stt += SttResult.Ok("szklanka mleka")
        r.brain.gate = CompletableDeferred(); r.session.start(); runCurrent()
        r.cap.segment(); r.cap.segment(); r.cap.segment(); runCurrent()
        assertTrue(r.st.processing); assertEquals(2, r.st.queued)
        r.brain.gate!!.complete(Unit); advanceUntilIdle()
        assertEquals(listOf("sto gramów twarogu", "dwa jajka", "szklanka mleka"), r.brain.handled)
        assertEquals(listOf(1, 2, 3), r.st.items.map { it.seq }); assertFalse(r.st.busy)
    }

    @Test fun `wstrzymanie w trakcie przetwarzania nie gubi kolejki`() = runTest {
        val r = Rig(this); r.brain.gate = CompletableDeferred(); r.session.start(); runCurrent(); r.cap.segment(); runCurrent()
        r.at(16_000); assertEquals(SessionPhase.PAUSED, r.st.phase); assertTrue(r.st.processing)
        r.brain.gate!!.complete(Unit); advanceUntilIdle(); assertEquals(1, r.st.items.size)
    }

    @Test fun `zatrzymanie w trakcie przetwarzania - mikrofon zwolniony, wynik dokonczony, sesja konczy sie po kolejce`() = runTest {
        val r = Rig(this); r.brain.gate = CompletableDeferred(); r.session.start(); runCurrent(); r.cap.segment(); r.cap.segment(); runCurrent()
        r.session.stop(); runCurrent()
        assertEquals(SessionPhase.OFF, r.st.phase); assertEquals(1, r.cap.stops); assertFalse(r.st.finished); assertTrue(r.st.busy)
        r.brain.gate!!.complete(Unit); advanceUntilIdle()
        assertEquals(2, r.st.items.size); assertTrue(r.st.finished)
    }

    @Test fun `Stop i Wyslij oddaja wypowiedz w toku - nigdy jej nie odrzucaja, odrzucenie to osobna akcja Odrzuc`() = runTest {
        val a = Rig(this); a.session.start(); runCurrent(); a.cap.onEvent!!(CaptureEvent.SpeechStarted); runCurrent()
        a.session.stop(); advanceUntilIdle(); assertEquals(1, a.cap.takes); assertEquals(1, a.brain.handled.size); assertTrue(a.st.finished)
        val b = Rig(this); b.session.start(); runCurrent(); b.cap.onEvent!!(CaptureEvent.SpeechStarted); runCurrent()
        b.session.discard(); advanceUntilIdle(); assertEquals(0, b.cap.takes); assertEquals(0, b.brain.handled.size); assertEquals(SessionPhase.OFF, b.st.phase); assertTrue(b.cap.stops >= 1)
    }

    @Test fun `Odrzuc usuwa kolejke, a Stop jej nie rusza`() = runTest {
        val r = Rig(this); r.brain.gate = CompletableDeferred(); r.session.start(); runCurrent(); r.cap.segment(); r.cap.segment(); r.cap.segment(); runCurrent()
        assertEquals(2, r.st.queued)
        r.session.discard(); runCurrent()
        assertEquals(0, r.st.queued); assertEquals(SessionPhase.OFF, r.st.phase)
        r.brain.gate!!.complete(Unit); advanceUntilIdle()
        assertEquals("tylko wypowiedz w toku jest dokonczona", 1, r.brain.handled.size)
    }

    @Test fun `polecenie wyslij zatrzymuje mikrofon od razu, jeszcze przed przetworzeniem, a kolejka jest dokonczona`() = runTest {
        val r = Rig(this); r.stt += SttResult.Ok("dodaj jajka"); r.stt += SttResult.Ok("dodaj mleko wyślij"); r.brain.gate = CompletableDeferred()
        r.session.start(); runCurrent(); r.cap.segment(); r.cap.segment(); runCurrent()
        // pierwsza wypowiedź czeka w asystencie; druga czeka w kolejce — mikrofon działa
        assertEquals(SessionPhase.LISTENING, r.st.phase); assertEquals(0, r.cap.stops)
        r.brain.gate!!.complete(Unit); runCurrent()
        // po rozpoznaniu „wyślij” mikrofon jest już zatrzymany (faza OFF), choć treść „dodaj mleko” nadal jest przetwarzana
        assertEquals(SessionPhase.OFF, r.st.phase); assertTrue(r.cap.stops >= 1)
        advanceUntilIdle()
        assertEquals(listOf("dodaj jajka", "dodaj mleko"), r.brain.handled); assertTrue(r.st.finished)
    }

    @Test fun `wypowiedzi w trakcie przetwarzania poprzednich trafiaja do kolejki i zadna nie ginie - licznik przetwarzania`() = runTest {
        val r = Rig(this); r.brain.gate = CompletableDeferred(); r.session.start(); runCurrent()
        repeat(4) { r.cap.segment() }; runCurrent()
        assertEquals(3, r.st.queued); assertTrue(r.st.processing); assertEquals(4, r.session.pendingCount)
        r.brain.gate!!.complete(Unit); advanceUntilIdle()
        assertEquals(4, r.brain.handled.size); assertEquals(0, r.session.pendingCount)
    }

    @Test fun `cofniecie obejmuje ostatnie N wypowiedzi z dodaniami`() = runTest {
        val r = Rig(this, SessionConfig(undoSegments = 2)); r.session.start(); runCurrent()
        for (t in listOf("dodaj a", "dodaj b", "dodaj c")) { r.stt += SttResult.Ok(t); r.cap.segment(); advanceUntilIdle() }
        r.session.undoLast(); advanceUntilIdle()
        assertEquals(listOf(listOf(AddedRef("dodaj b", 100.0), AddedRef("dodaj c", 100.0))), r.brain.undone)
        assertEquals(listOf("dodaj a"), r.st.items.map { it.text }); assertTrue(r.st.notice!!.startsWith("Cofnięto 2 z 2"))
    }

    @Test fun `cofniecie bez dodan z mowy daje komunikat`() = runTest {
        val r = Rig(this); r.session.start(); runCurrent(); r.session.undoLast(); advanceUntilIdle()
        assertTrue(r.brain.undone.isEmpty()); assertTrue(r.st.notice!!.contains("Nie ma dodań"))
    }

    @Test fun `limit sesji - brak mowy 30 min konczy sesje takze we wstrzymaniu`() = runTest {
        val r = Rig(this); r.session.start(); runCurrent(); r.at(16_000); assertEquals(SessionPhase.PAUSED, r.st.phase)
        r.at(29 * 60_000L); assertEquals(SessionPhase.PAUSED, r.st.phase)
        r.at(30 * 60_000L); assertEquals(SessionPhase.OFF, r.st.phase); assertTrue(r.st.stoppedBy!!.contains("30 min")); assertTrue(r.st.finished)
    }

    @Test fun `mowa odsuwa limit sesji`() = runTest {
        val r = Rig(this, SessionConfig(silenceLimitSec = null)); r.session.start(); runCurrent()
        r.at(20 * 60_000L); r.cap.segment(); runCurrent(); r.at(49 * 60_000L); assertEquals(SessionPhase.LISTENING, r.st.phase)
        r.at(50 * 60_000L); assertEquals(SessionPhase.OFF, r.st.phase)
    }

    @Test fun `wypowiedz uznana za nieadresowana trafia do Pominietych bez dodan`() = runTest {
        val r = Rig(this); r.brain.reply = { BrainReply("", ignored = listOf("dodajemy teraz masło do patelni")) }
        r.session.start(); runCurrent(); r.cap.segment(); advanceUntilIdle()
        assertEquals(listOf("„dodajemy teraz masło do patelni”"), r.st.skipped); assertTrue(r.st.items.isEmpty())
    }

    @Test fun `pusty transkrypt nic nie robi, dwa bledy rozpoznawania daja Pominiete z powodem`() = runTest {
        val r = Rig(this); r.stt += SttResult.Empty; r.session.start(); runCurrent(); r.cap.segment(); advanceUntilIdle()
        assertTrue(r.brain.handled.isEmpty()); assertTrue(r.st.skipped.isEmpty())
        r.stt += SttResult.Failed(SttFailure.NETWORK, "brak sieci"); r.stt += SttResult.Failed(SttFailure.NETWORK, "brak sieci"); r.cap.segment(); advanceUntilIdle()
        assertEquals(3, r.sttCalls)
        assertTrue(r.st.skipped.single().contains("brak sieci"))
    }

    @Test fun `pytania asystenta zbierane na koniec`() = runTest {
        val r = Rig(this); r.brain.reply = { BrainReply("Które mleko?", added = emptyList()) }; r.session.start(); runCurrent(); r.cap.segment(); advanceUntilIdle()
        assertEquals(listOf("Które mleko?"), r.st.questions)
    }

    @Test fun `koszt sesji liczony z sekund wyslanego dzwieku`() = runTest {
        val r = Rig(this); r.session.start(); runCurrent(); r.cap.segment(2000); r.cap.segment(3000); advanceUntilIdle()
        assertEquals(5.0, r.st.audioSentSec, 0.01); assertEquals(2, r.st.segmentsSent); assertEquals(5.0 * 32 * 0.5 / 1e6, r.st.costUsd, 1e-12)
    }

    // ---------- bramka (eksperymentalna) ----------

    @Test fun `bez bramki wstrzymanie zwalnia mikrofon i nic nie idzie do rozpoznawania`() = runTest {
        val r = Rig(this); r.session.start(); runCurrent(); r.at(16_000); assertEquals(1, r.cap.stops); assertEquals(0, r.sttCalls)
    }

    @Test fun `z bramka mikrofon zostaje, haslo otwiera okno a reszta mowy jest odrzucana`() = runTest {
        val r = Rig(this, SessionConfig(gateEnabled = true)); r.session.start(); runCurrent(); r.at(16_000)
        assertEquals(SessionPhase.PAUSED, r.st.phase); assertEquals(0, r.cap.stops)
        r.stt += SttResult.Ok("Kochanie, gdzie są kluczyki?"); r.cap.segment(); advanceUntilIdle()
        assertEquals(SessionPhase.PAUSED, r.st.phase); assertTrue(r.brain.handled.isEmpty()); assertEquals(0, r.st.gate.activations)
        r.stt += SttResult.Ok("Hej, Bajo, dodaj dwa jajka."); r.cap.segment(); advanceUntilIdle()
        assertEquals(SessionPhase.LISTENING, r.st.phase); assertEquals(listOf("dodaj dwa jajka."), r.brain.handled); assertEquals(1, r.st.gate.activations); assertEquals(2, r.st.gate.checked)
        assertTrue(r.st.gate.audioSec > 0)
    }

    @Test fun `okno otwarte haslem i zamkniete bez mowy liczy sie jako falszywa aktywacja`() = runTest {
        val r = Rig(this, SessionConfig(gateEnabled = true)); r.session.start(); runCurrent(); r.at(16_000)
        r.stt += SttResult.Ok("Hej Bajo"); r.cap.segment(); advanceUntilIdle()
        assertEquals(SessionPhase.LISTENING, r.st.phase); assertTrue(r.brain.handled.isEmpty())
        r.at(40_000); assertEquals(SessionPhase.PAUSED, r.st.phase); assertEquals(1, r.st.gate.falseClosed)
        r.stt += SttResult.Ok("Hej Bajo"); r.cap.segment(); advanceUntilIdle(); r.stt += SttResult.Ok("dwa jajka"); r.cap.segment(); advanceUntilIdle()
        r.at(70_000); assertEquals(1, r.st.gate.falseClosed); assertEquals(2, r.st.gate.activations)
    }

    @Test fun `z bramka dotyk nadal wznawia bez ponownego wlaczania mikrofonu`() = runTest {
        val r = Rig(this, SessionConfig(gateEnabled = true)); r.session.start(); runCurrent(); r.at(16_000)
        r.session.resume(ResumeSource.TAP); assertEquals(SessionPhase.LISTENING, r.st.phase); assertEquals(1, r.cap.starts)
    }

    // ---------- pamięć podręczna segmentów, rozpoznany tekst ----------

    @Test fun `segment jest zapisany przed przetworzeniem i skasowany po sukcesie`() = runTest {
        val r = Rig(this); r.brain.gate = CompletableDeferred(); r.session.start(); runCurrent(); r.cap.segment(); runCurrent()
        assertEquals(1, r.store.clips.size)                       // w trakcie przetwarzania plik istnieje
        r.brain.gate!!.complete(Unit); advanceUntilIdle(); assertTrue(r.store.clips.isEmpty())
    }

    @Test fun `blad rozpoznawania lub asystenta zostawia segment do nastepnej sesji`() = runTest {
        val r = Rig(this); r.stt += SttResult.Failed(SttFailure.NETWORK, "brak sieci"); r.stt += SttResult.Failed(SttFailure.NETWORK, "brak sieci")
        r.session.start(); runCurrent(); r.cap.segment(); advanceUntilIdle(); assertEquals(1, r.store.clips.size)
        val b = Rig(this); b.brain.reply = { BrainReply("", error = "brak połączenia") }; b.session.start(); runCurrent(); b.cap.segment(); advanceUntilIdle(); assertEquals(1, b.store.clips.size)
    }

    @Test fun `puste i za krotkie segmenty nie zostaja w pamieci`() = runTest {
        val r = Rig(this); r.stt += SttResult.Empty; r.session.start(); runCurrent(); r.cap.segment(); advanceUntilIdle(); assertTrue(r.store.clips.isEmpty())
        r.cap.segment(200); advanceUntilIdle(); assertTrue(r.store.clips.isEmpty())
    }

    @Test fun `nowa sesja przetwarza niedokonczone segmenty i kasuje je po sukcesie`() = runTest {
        val r = Rig(this); r.store.clips[7L] = VoiceEngineTest.loud(1500); r.store.clips[8L] = VoiceEngineTest.loud(1500)
        r.stt += SttResult.Ok("dodaj pierwszy"); r.stt += SttResult.Ok("dodaj drugi"); r.session.start(); advanceUntilIdle()
        assertEquals(listOf("dodaj pierwszy", "dodaj drugi"), r.brain.handled); assertTrue(r.store.clips.isEmpty()); assertNull("komunikat gaśnie po przetworzeniu", r.st.notice)
        r.cap.segment(); advanceUntilIdle(); assertTrue("nowy segment dostaje kolejny numer, nic nie nadpisuje", r.store.clips.isEmpty())
    }

    @Test fun `zbyt stare segmenty znikaja z komunikatem`() = runTest {
        val r = Rig(this); r.store.staleToPurge = 3; r.session.start(); advanceUntilIdle(); assertTrue(r.st.notice!!.contains("Usunięto 3 niedokończonych wypowiedzi starszych niż 24 h"))
    }

    @Test fun `rozpoznany tekst kazdej wypowiedzi jest widoczny z wynikiem`() = runTest {
        val r = Rig(this); r.stt += SttResult.Ok("dwa jajka"); r.stt += SttResult.Ok("dodajemy masło do patelni")
        r.brain.reply = { if (it.startsWith("dodajemy")) BrainReply("", ignored = listOf(it)) else BrainReply("Dodano.", added = listOf(AddedRef("jajka", 100.0))) }
        r.session.start(); runCurrent(); r.cap.segment(); advanceUntilIdle(); r.cap.segment(); advanceUntilIdle()
        assertEquals(listOf("dwa jajka", "dodajemy masło do patelni"), r.st.heard.map { it.text }); assertEquals("dodano: jajka", r.st.heard[0].note); assertTrue(r.st.heard[1].note.startsWith("niepewne"))
    }

    // ---------- bramka dodań z mowy ----------

    @Test fun `bez polecenia i bez ilosci z produktem wypowiedz idzie do Pominietych niepewnych, nie do szkicu`() = runTest {
        val r = Rig(this, known = { false }); r.session.start(); runCurrent()
        for (t in listOf("A też te", "Nie.", "Mhm", "dodajemy teraz masło do patelni")) { r.stt += SttResult.Ok(t); r.cap.segment(); advanceUntilIdle() }
        assertTrue(r.brain.handled.isEmpty()); assertEquals(4, r.st.unsure.size); assertTrue(r.st.items.isEmpty())
        assertTrue(r.st.heard.all { it.note.startsWith("niepewne") })
    }

    @Test fun `Dodaj jednak wysyla niepewna wypowiedz do asystenta`() = runTest {
        val r = Rig(this); r.session.start(); runCurrent(); r.stt += SttResult.Ok("masło orzechowe"); r.session.stop(send = false); advanceUntilIdle()
        val r2 = Rig(this, SessionConfig(silenceLimitSec = null)); r2.session.start(); runCurrent(); r2.stt += SttResult.Ok("A też te"); r2.cap.segment(); advanceUntilIdle()
        val seq = r2.st.unsure.single().seq
        r2.session.addAnyway(seq); advanceUntilIdle()
        assertEquals(listOf("A też te"), r2.brain.handled); assertTrue(r2.st.unsure.isEmpty()); assertEquals(1, r2.st.items.size)
    }

    @Test fun `czasownik polecenia, ilosc z produktem, sam produkt i sama ilosc przechodza`() = runTest {
        val known = setOf("jajka", "twaróg", "mleko")
        val r = Rig(this, known = { w -> known.any { k -> w.lowercase().startsWith(k.take(4)) } }); r.session.start(); runCurrent()
        for (t in listOf("dodaj coś", "2 jajka", "sto gramów twarogu", "jajka", "twaróg półtłusty".replace("półtłusty", "mleko"), "dwa", "200 g", "Zjadłam jajka", "mam mleko", "nie, to było mleko 2%", "usuń jajka", "ile to razem")) { r.stt += SttResult.Ok(t); r.cap.segment(); advanceUntilIdle() }
        assertEquals(12, r.brain.handled.size); assertTrue(r.st.unsure.isEmpty())
        val u = Rig(this, known = { w -> known.any { k -> w.lowercase().startsWith(k.take(4)) } }); u.session.start(); runCurrent()
        for (t in listOf("kochanie gdzie są kluczyki", "dodajemy jajka do miski", "tak dokładnie", "weźcie dwa jajka".replace("dwa jajka", "kilka"))) { u.stt += SttResult.Ok(t); u.cap.segment(); advanceUntilIdle() }
        assertEquals(0, u.brain.handled.size); assertEquals(4, u.st.unsure.size)
    }

    // ---------- polecenie głosowe stop ----------

    @Test fun `powiedzenie stop konczy sesje - samo i po tresci, tresc jest przetworzona, kolejka dokonczona`() = runTest {
        val a = Rig(this); a.stt += SttResult.Ok("stop"); a.session.start(); runCurrent(); a.cap.segment(); advanceUntilIdle()
        assertEquals(SessionPhase.OFF, a.st.phase); assertTrue(a.brain.handled.isEmpty()); assertEquals("polecenie: stop", a.st.heard.single().note); assertTrue(a.st.finished)
        val b = Rig(this); b.stt += SttResult.Ok("2 jajka i 100 g twarogu stop"); b.session.start(); runCurrent(); b.cap.segment(); advanceUntilIdle()
        assertEquals(listOf("2 jajka i 100 g twarogu"), b.brain.handled); assertEquals(SessionPhase.OFF, b.st.phase); assertEquals(1, b.st.items.size); assertTrue(b.cap.stops >= 1)
        val c = Rig(this); c.stt += SttResult.Ok("Stop i wyślij."); c.session.start(); runCurrent(); c.cap.segment(); advanceUntilIdle()
        assertEquals(SessionPhase.OFF, c.st.phase); assertTrue(c.st.stoppedBy!!.contains("wyślij")); assertEquals("polecenie: wyślij", c.st.heard.single().note)
    }

    @Test fun `stop mowiony w trakcie kolejki nie gubi wczesniejszych wypowiedzi`() = runTest {
        val r = Rig(this); r.stt += SttResult.Ok("dodaj jajka"); r.stt += SttResult.Ok("stop"); r.brain.gate = CompletableDeferred()
        r.session.start(); runCurrent(); r.cap.segment(); r.cap.segment(); runCurrent(); r.brain.gate!!.complete(Unit); advanceUntilIdle()
        assertEquals(listOf("dodaj jajka"), r.brain.handled); assertEquals(SessionPhase.OFF, r.st.phase); assertTrue(r.st.finished)
    }

    // ---------- wskaźnik „Przetwarzam N”: powód i limity czasu (zawieszone połączenie nie trzyma licznika) ----------

    @Test fun `przetwarzanie ma powod - rozpoznawanie mowy, potem odpowiedz modelu`() = runTest {
        val r = Rig(this); r.brain.gate = CompletableDeferred(); r.session.start(); runCurrent(); r.cap.segment(); runCurrent()
        assertEquals(ProcessStage.ASSISTANT, r.st.stage)
        assertEquals("Przetwarzam 1 wypowiedź — czekam na odpowiedź modelu", ProcessingText.of(r.session.pendingCount, r.st.stage, "wypowiedź"))
        r.brain.gate!!.complete(Unit); advanceUntilIdle()
        assertEquals(ProcessStage.IDLE, r.st.stage); assertFalse(r.st.busy)
        val s = Rig(this); s.sttHang = true; s.session.start(); runCurrent(); s.cap.segment(); runCurrent()
        assertEquals(ProcessStage.TRANSCRIBING, s.st.stage); assertEquals("Przetwarzam 1 wypowiedź — rozpoznaję mowę", ProcessingText.of(1, s.st.stage, "wypowiedź"))
        s.session.discard(); advanceUntilIdle()
    }

    @Test fun `zawieszone rozpoznawanie mowy - po limicie licznik schodzi do zera, segment zostaje w pamieci z powodem`() = runTest {
        val r = Rig(this); r.sttHang = true; r.session.start(); runCurrent(); r.cap.segment(); runCurrent()
        assertTrue(r.st.processing)
        advanceTimeBy(KitchenSession.STT_TIMEOUT_MS - 1); runCurrent(); assertTrue("przed limitem nadal przetwarza", r.st.processing)
        advanceTimeBy(2); runCurrent()
        assertFalse("po limicie licznik nie wisi", r.st.processing); assertEquals(0, r.session.pendingCount); assertEquals(ProcessStage.IDLE, r.st.stage)
        assertEquals("bez ponawiania po zawieszeniu", 1, r.sttCalls)
        assertTrue(r.st.skipped.any { it.contains("rozpoznawanie mowy nie odpowiada") && it.contains("pamięci") })
        assertEquals("segment zostaje w pamięci do następnej sesji", 1, r.store.clips.size); assertEquals(0, r.brain.handled.size)
    }

    @Test fun `zawieszony asystent - po limicie licznik schodzi do zera, jest komunikat bledu i segment zostaje`() = runTest {
        val r = Rig(this); r.brain.gate = CompletableDeferred(); r.session.start(); runCurrent(); r.cap.segment(); runCurrent()
        assertTrue(r.st.processing)
        advanceTimeBy(KitchenSession.ASSISTANT_TIMEOUT_MS + 1); runCurrent()
        assertFalse(r.st.processing); assertEquals(0, r.session.pendingCount); assertEquals(ProcessStage.IDLE, r.st.stage)
        assertTrue(r.st.noticeIsError); assertTrue(r.st.notice.orEmpty().contains("Asystent nie odpowiada"))
        assertEquals(1, r.store.clips.size)
    }

    @Test fun `zawieszenie jednej wypowiedzi nie blokuje nastepnej w kolejce`() = runTest {
        val r = Rig(this); r.sttHang = true; r.session.start(); runCurrent(); r.cap.segment(); r.cap.segment(); runCurrent()
        assertEquals(1, r.st.queued)
        r.sttHang = false; r.stt += SttResult.Ok("dwa jajka")
        advanceTimeBy(KitchenSession.STT_TIMEOUT_MS + 1); advanceUntilIdle()
        assertEquals(listOf("dwa jajka"), r.brain.handled); assertFalse(r.st.busy)
    }

    @Test fun discardForgetsTimedOutClipAfterWorkerIsIdle() = runTest {
        val r = Rig(this)
        r.sttHang = true
        r.session.start()
        r.cap.segment()
        advanceUntilIdle()
        assertFalse(r.st.busy)
        assertEquals(1, r.store.clips.size)
        r.session.discard()
        assertTrue(r.store.clips.isEmpty())
    }

    @Test fun discardForgetsRecoveredAndNewAssistantFailures() = runTest {
        val r = Rig(this)
        r.store.clips[3] = VoiceEngineTest.loud(1200)
        r.brain.reply = { BrainReply("", error = "offline") }
        r.session.start()
        r.cap.segment()
        advanceUntilIdle()
        assertEquals(2, r.store.clips.size)
        r.session.discard()
        assertTrue(r.store.clips.isEmpty())
    }
}
