package com.bioos.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

/** Maszyna stanów rozmowy, wykrywanie końca wypowiedzi (VAD), wybór źródła rozpoznawania, czyszczenie transkryptu i tekst do czytania. */
class VoiceCoreTest {

    // ---------- maszyna stanów ----------

    private fun step(p: VoicePhase, e: VoiceEvent) = VoiceMachine.reduce(p, e)

    @Test fun `pelna rozmowa - dotkniecie, mowa, koniec, transkrypt, odpowiedz, koniec czytania`() {
        var s = step(VoicePhase.IDLE, VoiceEvent.Tap)
        assertEquals(VoicePhase.LISTENING, s.phase); assertEquals(listOf(VoiceEffect.StartCapture, VoiceEffect.Vibrate), s.effects)
        s = step(s.phase, VoiceEvent.SpeechStarted); assertEquals(VoicePhase.CAPTURING, s.phase)
        s = step(s.phase, VoiceEvent.SpeechEnded)
        assertEquals(VoicePhase.TRANSCRIBING, s.phase)
        assertEquals(listOf(VoiceEffect.StopCapture, VoiceEffect.Vibrate, VoiceEffect.Transcribe), s.effects)
        s = step(s.phase, VoiceEvent.Transcript("  dodaj dwa jajka "))
        assertEquals(VoicePhase.THINKING, s.phase); assertEquals(listOf<VoiceEffect>(VoiceEffect.SendToBrain("dodaj dwa jajka")), s.effects)
        s = step(s.phase, VoiceEvent.ReplyReady("Dodano jajka."))
        assertEquals(VoicePhase.SPEAKING, s.phase); assertEquals(listOf<VoiceEffect>(VoiceEffect.Speak("Dodano jajka.")), s.effects)
        s = step(s.phase, VoiceEvent.SpeechOutputDone); assertEquals(VoicePhase.IDLE, s.phase)
    }

    @Test fun `dotkniecie w kazdej fazie ma jasne znaczenie - anuluje albo przerywa`() {
        assertEquals(listOf<VoiceEffect>(VoiceEffect.StopCapture), step(VoicePhase.LISTENING, VoiceEvent.Tap).effects)
        assertEquals(VoicePhase.IDLE, step(VoicePhase.CAPTURING, VoiceEvent.Tap).phase)
        assertEquals(listOf<VoiceEffect>(VoiceEffect.CancelWork), step(VoicePhase.TRANSCRIBING, VoiceEvent.Tap).effects)
        assertEquals(listOf<VoiceEffect>(VoiceEffect.CancelWork), step(VoicePhase.THINKING, VoiceEvent.Tap).effects)
        val interrupt = step(VoicePhase.SPEAKING, VoiceEvent.Tap)
        assertEquals(VoicePhase.IDLE, interrupt.phase); assertEquals(listOf<VoiceEffect>(VoiceEffect.StopSpeaking), interrupt.effects)
    }

    @Test fun `brak mowy, pusty transkrypt i blad rozpoznawania wracaja do spoczynku z komunikatem`() {
        val noSpeech = step(VoicePhase.LISTENING, VoiceEvent.NoSpeech())
        assertEquals(VoicePhase.IDLE, noSpeech.phase); assertTrue(noSpeech.effects.first() == VoiceEffect.StopCapture)
        assertTrue(noSpeech.effects.any { it is VoiceEffect.Notify && !it.isError })
        assertTrue(step(VoicePhase.TRANSCRIBING, VoiceEvent.TranscriptEmpty).effects.single() is VoiceEffect.Notify)
        assertTrue("sam odstep to tez pustka", step(VoicePhase.TRANSCRIBING, VoiceEvent.Transcript("   ")).effects.single() is VoiceEffect.Notify)
        val failed = step(VoicePhase.TRANSCRIBING, VoiceEvent.TranscriptFailed("Brak połączenia"))
        assertEquals(VoicePhase.IDLE, failed.phase); assertEquals(listOf<VoiceEffect>(VoiceEffect.Notify("Brak połączenia", true)), failed.effects)
    }

    @Test fun `utrata dzwieku konczy rozmowe w kazdej aktywnej fazie i zwalnia wlasciwy zasob`() {
        val expected = mapOf(
            VoicePhase.LISTENING to VoiceEffect.StopCapture, VoicePhase.CAPTURING to VoiceEffect.StopCapture,
            VoicePhase.TRANSCRIBING to VoiceEffect.CancelWork, VoicePhase.THINKING to VoiceEffect.CancelWork, VoicePhase.SPEAKING to VoiceEffect.StopSpeaking
        )
        for ((phase, release) in expected) for (reason in AudioLossReason.entries) {
            val s = step(phase, VoiceEvent.AudioLost(reason))
            assertEquals("$phase/$reason", VoicePhase.IDLE, s.phase)
            assertEquals(release, s.effects.first())
            assertEquals(VoiceEffect.Notify(reason.message, true), s.effects.last())
        }
        assertTrue("w spoczynku nic sie nie dzieje", step(VoicePhase.IDLE, VoiceEvent.AudioLost(AudioLossReason.PHONE_CALL)).effects.isEmpty())
    }

    @Test fun `spoznione zdarzenia po anulowaniu sa ignorowane`() {
        for (e in listOf(VoiceEvent.Transcript("x"), VoiceEvent.ReplyReady("y"), VoiceEvent.SpeechEnded, VoiceEvent.SpeechOutputDone, VoiceEvent.TranscriptEmpty)) {
            val s = step(VoicePhase.IDLE, e); assertEquals(VoicePhase.IDLE, s.phase); assertTrue(s.effects.isEmpty())
        }
        // odpowiedz po zamknieciu (blad tury) - tylko komunikat, bez czytania
        assertEquals(VoicePhase.IDLE, step(VoicePhase.THINKING, VoiceEvent.ReplyReady("  ")).phase)
        assertTrue(step(VoicePhase.THINKING, VoiceEvent.ReplyReady("  ")).effects.isEmpty())
        assertTrue(step(VoicePhase.THINKING, VoiceEvent.ReplyFailed("Brak sieci")).effects.single() is VoiceEffect.Notify)
    }

    // ---------- VAD ----------

    private fun frame(amp: Double, n: Int = 320) = ShortArray(n) { (amp * sin(it * 0.3)).toInt().toShort() }
    private fun EndpointDetector.run(amp: Double, frames: Int): VadEvent {
        var last: VadEvent = VadEvent.None
        repeat(frames) { val e = feed(frame(amp)); if (e != VadEvent.None) { last = e; return e } }
        return last
    }

    @Test fun `koniec wypowiedzi po 700 ms ciszy - nie wczesniej`() {
        val d = EndpointDetector(VadParams())
        assertEquals(VadEvent.None, d.run(60.0, 10))
        var started = false
        repeat(20) { if (d.feed(frame(6000.0)) == VadEvent.SpeechStarted) started = true }
        assertTrue(started)
        assertEquals("34 ramki ciszy po 20 ms = 680 ms - jeszcze trwa", VadEvent.None, d.run(60.0, 34))
        assertEquals(VadEvent.SpeechEnded(EndReason.SILENCE), d.feed(frame(60.0)))
    }

    @Test fun `cisza kończaca jest ustawialna`() {
        val d = EndpointDetector(VadParams(silenceMs = 1200))
        d.run(60.0, 10); d.run(6000.0, 20)
        assertEquals("700 ms to za malo przy ustawieniu 1200", VadEvent.None, d.run(60.0, 40))
        assertEquals(VadEvent.SpeechEnded(EndReason.SILENCE), d.run(60.0, 30))
        assertEquals(300, VadParams.clampSilence(10)); assertEquals(2500, VadParams.clampSilence(99999)); assertEquals(700, VadParams.clampSilence(700))
    }

    @Test fun `krotka pauza w trakcie mowy nie konczy wypowiedzi`() {
        val d = EndpointDetector(VadParams())
        d.run(60.0, 10); d.run(6000.0, 20)
        assertEquals(VadEvent.None, d.run(60.0, 20))   // 400 ms przerwy na zastanowienie
        assertEquals(VadEvent.None, d.run(6000.0, 20)) // dalszy ciąg
        assertEquals(VadEvent.SpeechEnded(EndReason.SILENCE), d.run(60.0, 40))
    }

    @Test fun `stuknięcie nie jest poczatkiem mowy a brak mowy konczy sie limitem czasu`() {
        val d = EndpointDetector(VadParams())
        d.run(60.0, 10)
        repeat(3) { assertEquals("60 ms halasu to za malo", VadEvent.None, d.feed(frame(9000.0))) }
        assertEquals(VadEvent.NoSpeech, d.run(60.0, 400))
        assertEquals("po zdarzeniu koncowym kolejne ramki sa ignorowane", VadEvent.None, d.feed(frame(9000.0)))
    }

    @Test fun `hałas tla nie jest mowa a glos ponad halasem tak`() {
        val d = EndpointDetector(VadParams())
        assertEquals("okap w kuchni (rms ok. 1400) nie uruchamia nagrywania", VadEvent.None, d.run(2000.0, 150))
        var started = false
        repeat(20) { if (d.feed(frame(14000.0)) == VadEvent.SpeechStarted) started = true }
        assertTrue(started)
    }

    @Test fun `bardzo dluga wypowiedz konczy sie limitem dlugosci`() {
        val d = EndpointDetector(VadParams(maxUtteranceMs = 3000))
        assertEquals(VadEvent.SpeechStarted, d.run(6000.0, 400))
        assertEquals(VadEvent.SpeechEnded(EndReason.MAX_LENGTH), d.run(6000.0, 400))
    }

    // ---------- wybór źródła rozpoznawania ----------

    private fun avail(gk: Boolean = true, gm: Boolean = true, rk: Boolean = true, rm: Boolean = true) = SttAvailability(gk, gm, rk, rm)

    @Test fun `wybrane zrodlo gotowe - uzywane bez uwag`() {
        val c = SttSelection.choose(SttSource.GROQ_WHISPER, avail()) as SttChoice.Ready
        assertEquals(SttSource.GROQ_WHISPER, c.source); assertFalse(c.fellBack); assertNull(c.note)
    }

    @Test fun `wybrane zrodlo niegotowe - zapasowe z jawna informacja`() {
        val c = SttSelection.choose(SttSource.GROQ_WHISPER, avail(rm = false)) as SttChoice.Ready
        assertEquals(SttSource.GEMINI, c.source); assertTrue(c.fellBack)
        assertTrue(c.note!!.contains("nazwa modelu Whisper"))
        val g = SttSelection.choose(SttSource.GEMINI, avail(gk = false)) as SttChoice.Ready
        assertEquals(SttSource.GROQ_WHISPER, g.source); assertTrue(g.note!!.contains("klucz Gemini"))
    }

    @Test fun `zadne zrodlo nie jest gotowe - komunikat z lista brakow`() {
        val c = SttSelection.choose(SttSource.GEMINI, avail(gk = false, gm = false, rk = false, rm = false)) as SttChoice.Unavailable
        assertTrue(c.message.contains("klucz Gemini") && c.message.contains("model Gemini"))
    }

    @Test fun `ustawienia glosu maja bezpieczne domyslne - cisza 700 ms, puste nazwy modeli`() {
        val s = VoiceSettings()
        assertEquals(700, s.silenceMs); assertEquals("", s.groqSttModel); assertEquals("", s.geminiSttModel); assertFalse(s.consentGiven); assertFalse(s.diagnostics)
    }

    // ---------- transkrypt: polskie nazwy produktów ----------

    @Test fun `transkrypt zachowuje polskie znaki i nazwy produktow`() {
        val polish = listOf(
            "Dodaj 200 g twarogu półtłustego i dwa jajka", "sto gramów płatków owsianych i banan", "łyżka masła orzechowego, szklanka mleka 2%",
            "pierś z kurczaka 150 g, ryż basmati 80 g", "kasza gryczana, żurek, kefir, ogórek kiszony", "Dodaj 30 g sera Gouda i 100 g jogurtu greckiego"
        )
        for (t in polish) assertEquals(t, TranscriptCleanup.clean(t))
    }

    @Test fun `czyszczenie usuwa opakowanie modelu i cudzyslowy`() {
        assertEquals("dodaj dwa jajka", TranscriptCleanup.clean("Transkrypcja: „dodaj dwa jajka”"))
        assertEquals("dodaj dwa jajka", TranscriptCleanup.clean("\"dodaj   dwa\njajka\""))
        assertEquals("dodaj mleko", TranscriptCleanup.clean("[muzyka] dodaj mleko"))
    }

    @Test fun `cisza i znane halucynacje whispera nie sa polecaniem`() {
        for (t in listOf("", "   ", "...", "Dziękuję za oglądanie.", "Napisy stworzone przez społeczność Amara.org", "[cisza]", "Thank you.")) assertNull(t, TranscriptCleanup.clean(t))
        assertNotNull("normalne zdanie z podziekowaniem zostaje", TranscriptCleanup.clean("dziękuję, dodaj jeszcze jajko"))
    }

    @Test fun `slownik nazw produktow - bez duplikatow, w limitach`() {
        val names = listOf("Twaróg półtłusty", "twaróg półtłusty", "ab", "x".repeat(60), "Płatki owsiane") + (1..200).map { "Produkt numer $it" }
        val v = SttVocabulary.build(names)
        assertEquals(listOf("Twaróg półtłusty", "Płatki owsiane"), v.take(2))
        assertTrue(v.size <= SttVocabulary.MAX_TERMS); assertTrue(v.sumOf { it.length + 2 } <= SttVocabulary.MAX_CHARS)
        assertTrue(SttVocabulary.asPrompt(v).contains("Twaróg półtłusty"))
        assertTrue("bez bazy jest tylko ogolna podpowiedz", SttVocabulary.asPrompt(emptyList()).startsWith("Dodaj składniki"))
    }

    // ---------- odpowiedź czytana głosem ----------

    @Test fun `czytanie - krotko, bez bloku z aplikacji, list i liczb`() {
        val reply = "Dodano jajka do szkicu. Mam jeszcze pytanie o ser.\n\nZ aplikacji:\n• 2 jajka (120 g)\n• ser (50 g)"
        assertEquals("Dodano jajka do szkicu. Mam jeszcze pytanie o ser.", SpokenReply.from(reply))
        assertEquals("zdanie z wieloma liczbami nie jest czytane", "Gotowe.", SpokenReply.from("Gotowe. Dodano 200 g twarogu, 2 jajka i 50 g płatków."))
        assertTrue(SpokenReply.from("To jest zdanie. ".repeat(40)).length <= SpokenReply.MAX_CHARS)
        assertEquals("", SpokenReply.from("Z aplikacji:\n• x"))
    }

    @Test fun `czytanie propozycji przepisu - tylko nazwa, szczegoly na ekranie`() {
        val t = SpokenReply.forProposal("Owsianka z bananem")
        assertEquals("Propozycja przepisu: Owsianka z bananem. Szczegóły i przyciski są na ekranie.", t)
        assertFalse(t.contains(Regex("\\d")))
    }

    @Test fun `plik WAV ma poprawny naglowek i dane`() {
        val pcm = ByteArray(3200) { (it % 7).toByte() }
        val wav = Wav.encode(pcm, 16_000)
        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4)); assertEquals("WAVE", String(wav, 8, 4)); assertEquals("data", String(wav, 36, 4))
        fun le(o: Int) = (wav[o].toInt() and 0xFF) or ((wav[o + 1].toInt() and 0xFF) shl 8) or ((wav[o + 2].toInt() and 0xFF) shl 16) or ((wav[o + 3].toInt() and 0xFF) shl 24)
        assertEquals(16_000, le(24)); assertEquals(32_000, le(28)); assertEquals(pcm.size, le(40)); assertEquals(36 + pcm.size, le(4))
        assertEquals(pcm.toList(), wav.copyOfRange(44, wav.size).toList())
        assertEquals(100L, AudioClip(ByteArray(3200), 16_000).durationMs)
    }

    // ---------- czułość, dBFS ----------

    @Test fun `dBFS - pelna skala 0, polowa amplitudy minus 6, cisza ograniczona`() {
        assertEquals(0.0, VadParams.dbfs(32768.0), 1e-9); assertEquals(-6.02, VadParams.dbfs(16384.0), 0.01)
        assertEquals(-120.0, VadParams.dbfs(0.0), 0.0); assertEquals(-120.0, VadParams.dbfs(1e-9), 0.0)
    }

    @Test fun `cicha mowa telefonu z przyciszonym wejsciem jest wykrywana przy czulosci domyslnej, a nie przy zbyt niskiej`() {
        // amplituda 280 = rms ok. 198 = ok. −44,3 dBFS: typowo cichy mikrofon VOICE_RECOGNITION
        fun started(sens: Double): Boolean {
            val d = EndpointDetector(VadParams.forSettings(700, sens))
            d.run(30.0, 10)
            var s = false; repeat(25) { if (d.feed(frame(280.0)) == VadEvent.SpeechStarted) s = true }
            return s
        }
        assertTrue("domyslna czulosc 1,0", started(1.0)); assertTrue("wysoka czulosc", started(2.0)); assertFalse("zbyt niska czulosc 0,5 tego nie slyszy", started(0.5))
        assertEquals(1.0, VadParams.clampSensitivity(Double.NaN), 0.0); assertEquals(VadParams.MAX_SENSITIVITY, VadParams.clampSensitivity(99.0), 0.0)
        assertTrue(VadParams.forSettings(700, 4.0).minRms < VadParams.forSettings(700, 1.0).minRms)
    }

    @Test fun `najglosniejsza ramka jest zapamietana do komunikatu o braku mowy`() {
        val d = EndpointDetector(VadParams())
        d.run(40.0, 20); d.feed(frame(120.0))
        assertEquals(120.0 / Math.sqrt(2.0), d.peakRms, 1.5)
    }

    @Test fun `komunikaty - brak mowy z VAD i pusty wynik rozpoznawania to dwa rozne teksty`() {
        val vad = (step(VoicePhase.LISTENING, VoiceEvent.NoSpeech(" (najgłośniej -60 dBFS)")).effects.last() as VoiceEffect.Notify).message
        val empty = (step(VoicePhase.TRANSCRIBING, VoiceEvent.TranscriptEmpty).effects.single() as VoiceEffect.Notify).message
        assertTrue(vad.startsWith("VAD nie wykrył mowy (najgłośniej -60 dBFS)")); assertTrue(empty.startsWith("Rozpoznawanie mowy zwróciło pusty tekst"))
        assertTrue(vad != empty)
        assertEquals(CaptureSource.entries.size, 3); assertEquals(CaptureSource.VOICE_RECOGNITION, VoiceSettings().audioSource); assertEquals(1.0, VoiceSettings().sensitivity, 0.0)
    }
}
