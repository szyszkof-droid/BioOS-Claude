package com.bioos.domain.voice

import com.bioos.core.ai.SttWire
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Silnik push-to-talk z atrapami mikrofonu, rozpoznawania, KitchenBrain i TTS: kolejność efektów, błędy, przerwania, pomiar czasu, wybór źródła. */
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceEngineTest {

    private class FakeCapture : MicCapture {
        var refuse: AudioLossReason? = null
        var onEvent: ((CaptureEvent) -> Unit)? = null
        var starts = 0; var stops = 0
        var clip: AudioClip? = AudioClip(ByteArray(32_000), 16_000)
        var lastVad: VadParams? = null
        var lastSource: CaptureSource? = null
        override fun start(vad: VadParams, source: CaptureSource, onEvent: (CaptureEvent) -> Unit): AudioLossReason? {
            starts++; lastVad = vad; lastSource = source
            if (refuse != null) return refuse
            this.onEvent = onEvent; return null
        }
        override fun stop() { stops++ }
        override fun takeClip(): AudioClip? = clip
        fun emit(e: CaptureEvent) = onEvent!!.invoke(e)
    }

    private class FakeSpeech : SpeechOutput {
        val spoken = mutableListOf<String>(); var stops = 0
        var onStart: (() -> Unit)? = null; var onDone: (() -> Unit)? = null
        override fun speak(text: String, onStart: () -> Unit, onDone: () -> Unit) { spoken += text; this.onStart = onStart; this.onDone = onDone }
        override fun stop() { stops++; onStart = null; onDone = null }
    }

    private class FakeHaptics : Haptics { var ticks = 0; override fun tick() { ticks++ } }
    private class FakeClips : ClipSink { var saved = 0; var cleared = 0; override fun save(clip: AudioClip) { saved++ }; override fun clear() { cleared++ } }

    private class FakeStt(override val source: SttSource, var result: SttResult = SttResult.Ok("dodaj dwa jajka"), var delayMs: Long = 0) : SpeechToText {
        val seenVocabulary = mutableListOf<List<String>>(); var calls = 0
        override suspend fun transcribe(clip: AudioClip, vocabulary: List<String>): SttResult { calls++; seenVocabulary += vocabulary; if (delayMs > 0) delay(delayMs); return result }
    }

    private class FakeBrain(var reply: BrainReply = BrainReply("Dodano jajka."), var delayMs: Long = 0) : VoiceBrainPort {
        val heard = mutableListOf<String>(); var gate: CompletableDeferred<Unit>? = null; var cancelled = false
        override suspend fun handle(transcript: String): BrainReply {
            heard += transcript
            try { if (delayMs > 0) delay(delayMs); gate?.await() } catch (e: kotlinx.coroutines.CancellationException) { cancelled = true; throw e }
            return reply
        }
    }

    private class Rig(scope: TestScope, settings: VoiceSettings = VoiceSettings(), avail: SttAvailability = SttAvailability(true, true, true, true), vocabulary: List<String> = emptyList()) {
        val capture = FakeCapture(); val speech = FakeSpeech(); val haptics = FakeHaptics(); val clips = FakeClips()
        val gemini = FakeStt(SttSource.GEMINI); val groq = FakeStt(SttSource.GROQ_WHISPER); val brain = FakeBrain()
        var cfg = settings
        val router = SttRouter({ cfg }, { avail }, mapOf(SttSource.GEMINI to gemini, SttSource.GROQ_WHISPER to groq), { vocabulary })
        val engine = PushToTalkEngine(scope, capture, speech, haptics, router, brain, { cfg }, { scope.currentTime }, clips)
        val phase get() = engine.state.value.phase
    }

    /** Przeprowadza rozmowę do momentu wysłania nagrania do rozpoznawania. */
    private suspend fun TestScope.speakUtterance(r: Rig) {
        r.engine.onMicTap(); runCurrent()
        r.capture.emit(CaptureEvent.SpeechStarted); runCurrent()
        r.capture.emit(CaptureEvent.SpeechEnded(EndReason.SILENCE)); runCurrent()
    }

    @Test fun `pelna rozmowa - transkrypt trafia do KitchenBrain, odpowiedz czytana, wibracja zamiast dzwieku`() = runTest {
        val r = Rig(this)
        speakUtterance(r); advanceUntilIdle()
        assertEquals(listOf("dodaj dwa jajka"), r.brain.heard)
        assertEquals(listOf("Dodano jajka."), r.speech.spoken)
        assertEquals(VoicePhase.SPEAKING, r.phase)
        assertEquals("dodaj dwa jajka", r.engine.state.value.lastTranscript)
        r.speech.onDone!!.invoke(); advanceUntilIdle()
        assertEquals(VoicePhase.IDLE, r.phase)
        assertEquals("wibracja przy starcie i przy koncu nagrania", 2, r.haptics.ticks)
        assertTrue("mikrofon zwolniony po wypowiedzi", r.capture.stops >= 1)
    }

    @Test fun `cisza konczaca z ustawien trafia do przechwytywania`() = runTest {
        val r = Rig(this, VoiceSettings(silenceMs = 1100))
        r.engine.onMicTap(); runCurrent()
        assertEquals(1100, r.capture.lastVad!!.silenceMs)
        r.cfg = VoiceSettings(silenceMs = 99_999); r.engine.onMicTap(); runCurrent(); r.engine.onMicTap(); runCurrent()
        assertEquals("wartosc spoza zakresu jest przycinana", VadParams.MAX_SILENCE_MS, r.capture.lastVad!!.silenceMs)
    }

    @Test fun `mikrofon zajety albo trwa rozmowa telefoniczna - komunikat i brak nagrywania`() = runTest {
        for (reason in listOf(AudioLossReason.MIC_TAKEN, AudioLossReason.PHONE_CALL, AudioLossReason.NO_PERMISSION)) {
            val r = Rig(this); r.capture.refuse = reason
            r.engine.onMicTap(); advanceUntilIdle()
            assertEquals(VoicePhase.IDLE, r.phase)
            assertEquals(VoiceNotice(reason.message, true), r.engine.state.value.notice)
        }
    }

    @Test fun `polaczenie telefoniczne w trakcie sluchania przerywa i zwalnia mikrofon`() = runTest {
        val r = Rig(this)
        r.engine.onMicTap(); runCurrent(); r.capture.emit(CaptureEvent.SpeechStarted); runCurrent()
        r.capture.emit(CaptureEvent.Lost(AudioLossReason.PHONE_CALL)); runCurrent()
        assertEquals(VoicePhase.IDLE, r.phase); assertEquals(AudioLossReason.PHONE_CALL.message, r.engine.state.value.notice?.text)
        assertTrue(r.capture.stops >= 1); assertEquals(0, r.gemini.calls)
    }

    @Test fun `zmiana sluchawek w trakcie czytania przerywa odpowiedz`() = runTest {
        val r = Rig(this)
        speakUtterance(r); advanceUntilIdle()
        assertEquals(VoicePhase.SPEAKING, r.phase)
        r.engine.stop(AudioLossReason.HEADSET_CHANGED); advanceUntilIdle()
        assertEquals(VoicePhase.IDLE, r.phase); assertEquals(1, r.speech.stops)
    }

    @Test fun `aplikacja znika z ekranu - rozmowa konczy sie z komunikatem`() = runTest {
        val r = Rig(this)
        r.engine.onMicTap(); runCurrent()
        r.engine.stop(AudioLossReason.APP_BACKGROUND); runCurrent()
        assertEquals(VoicePhase.IDLE, r.phase); assertEquals(AudioLossReason.APP_BACKGROUND.message, r.engine.state.value.notice?.text)
    }

    @Test fun `przerwanie odpowiedzi dotknieciem zatrzymuje TTS bez czytania dalej`() = runTest {
        val r = Rig(this)
        speakUtterance(r); advanceUntilIdle()
        r.engine.onMicTap(); advanceUntilIdle()
        assertEquals(VoicePhase.IDLE, r.phase); assertEquals(1, r.speech.stops)
    }

    @Test fun `anulowanie w trakcie pracy asystenta przerywa zapytanie`() = runTest {
        val r = Rig(this); r.brain.gate = CompletableDeferred()
        speakUtterance(r); advanceUntilIdle()
        assertEquals(VoicePhase.THINKING, r.phase)
        r.engine.onMicTap(); advanceUntilIdle()
        assertEquals(VoicePhase.IDLE, r.phase); assertTrue(r.brain.cancelled)
        r.brain.gate!!.complete(Unit); advanceUntilIdle()
        assertTrue("spozniona odpowiedz nic nie czyta", r.speech.spoken.isEmpty())
    }

    @Test fun `utrata sieci przy rozpoznawaniu - komunikat bez wywolania asystenta`() = runTest {
        val r = Rig(this); r.gemini.result = SttResult.Failed(SttFailure.NETWORK, "Rozpoznawanie mowy: brak połączenia z usługą AI.")
        speakUtterance(r); advanceUntilIdle()
        assertEquals(VoicePhase.IDLE, r.phase); assertEquals(VoiceNotice("Rozpoznawanie mowy: brak połączenia z usługą AI.", true), r.engine.state.value.notice)
        assertTrue(r.brain.heard.isEmpty())
    }

    @Test fun `halucynacja na ciszy i pusty wynik nie trafiaja do asystenta`() = runTest {
        val r = Rig(this); r.gemini.result = SttResult.Ok("Dziękuję za oglądanie.")
        speakUtterance(r); advanceUntilIdle()
        assertEquals(VoicePhase.IDLE, r.phase); assertTrue(r.brain.heard.isEmpty())
        assertTrue(r.engine.state.value.notice!!.text.contains("zwróciło pusty tekst"))
    }

    @Test fun `blad tury asystenta - komunikat, bez czytania`() = runTest {
        val r = Rig(this); r.brain.reply = BrainReply("", "Brak połączenia z usługą AI.")
        speakUtterance(r); advanceUntilIdle()
        assertEquals(VoicePhase.IDLE, r.phase); assertTrue(r.speech.spoken.isEmpty()); assertEquals("Brak połączenia z usługą AI.", r.engine.state.value.notice?.text)
    }

    @Test fun `czytanie wylaczone w ustawieniach - odpowiedz tylko na ekranie`() = runTest {
        val r = Rig(this, VoiceSettings(speakReplies = false))
        speakUtterance(r); advanceUntilIdle()
        assertEquals(VoicePhase.IDLE, r.phase); assertTrue(r.speech.spoken.isEmpty()); assertEquals(1, r.brain.heard.size)
    }

    @Test fun `po anulowaniu spozniony wynik rozpoznawania jest ignorowany`() = runTest {
        val r = Rig(this); r.gemini.delayMs = 1000
        speakUtterance(r); runCurrent()
        assertEquals(VoicePhase.TRANSCRIBING, r.phase)
        r.engine.onMicTap(); runCurrent()
        advanceUntilIdle()
        assertEquals(VoicePhase.IDLE, r.phase); assertTrue(r.brain.heard.isEmpty())
    }

    // ---------- pomiar opóźnienia ----------

    @Test fun `tryb diagnostyczny mierzy czas od konca wypowiedzi do pierwszego dzwieku`() = runTest {
        val r = Rig(this, VoiceSettings(diagnostics = true)); r.gemini.delayMs = 300; r.brain.delayMs = 500
        speakUtterance(r); advanceTimeBy(900); runCurrent()
        assertEquals(VoicePhase.SPEAKING, r.phase)
        advanceTimeBy(120); r.speech.onStart!!.invoke(); runCurrent()
        val l = r.engine.state.value.latency!!
        assertEquals(300L, l.transcribeMs); assertEquals(500L, l.brainMs)
        assertEquals(220L, l.speechStartMs); assertEquals(1020L, l.totalToFirstAudioMs)
        assertEquals(SttSource.GEMINI, l.source); assertEquals(700, l.silenceConfiguredMs)
        assertTrue(l.text().contains("1020 ms"))
    }

    @Test fun `bez trybu diagnostycznego nie ma pomiaru`() = runTest {
        val r = Rig(this)
        speakUtterance(r); advanceUntilIdle(); r.speech.onStart!!.invoke(); runCurrent()
        assertNull(r.engine.state.value.latency)
    }

    // ---------- wybór źródła rozpoznawania w działaniu ----------

    @Test fun `ustawienie Gemini - rozpoznaje Gemini, ustawienie Whisper - rozpoznaje Whisper`() = runTest {
        val a = Rig(this, VoiceSettings(sttSource = SttSource.GEMINI)); speakUtterance(a); advanceUntilIdle()
        assertEquals(1, a.gemini.calls); assertEquals(0, a.groq.calls)
        val b = Rig(this, VoiceSettings(sttSource = SttSource.GROQ_WHISPER)); speakUtterance(b); advanceUntilIdle()
        assertEquals(0, b.gemini.calls); assertEquals(1, b.groq.calls)
    }

    @Test fun `brak klucza wybranego zrodla - uzyte zapasowe i uzytkownik dostaje informacje`() = runTest {
        val r = Rig(this, VoiceSettings(sttSource = SttSource.GROQ_WHISPER), SttAvailability(geminiKey = true, geminiModel = true, groqKey = false, groqModel = true))
        speakUtterance(r); advanceUntilIdle()
        assertEquals(1, r.gemini.calls); assertEquals(0, r.groq.calls)
        assertTrue(r.engine.state.value.notice!!.text.contains("klucz Groq"))
    }

    @Test fun `zadne zrodlo nie jest skonfigurowane - blad konfiguracji, nic nie idzie do sieci`() = runTest {
        val r = Rig(this, avail = SttAvailability(false, false, false, false))
        speakUtterance(r); advanceUntilIdle()
        assertEquals(0, r.gemini.calls + r.groq.calls); assertEquals(VoicePhase.IDLE, r.phase)
        assertTrue(r.engine.state.value.notice!!.isError)
    }

    @Test fun `polskie nazwy produktow z bazy trafiaja do rozpoznawania jako podpowiedz`() = runTest {
        val r = Rig(this, vocabulary = listOf("Twaróg półtłusty", "Płatki owsiane", "Skyr naturalny"))
        r.gemini.result = SttResult.Ok("Dodaj 200 g twarogu półtłustego i 80 g płatków owsianych")
        speakUtterance(r); advanceUntilIdle()
        assertEquals(listOf("Twaróg półtłusty", "Płatki owsiane", "Skyr naturalny"), r.gemini.seenVocabulary.single())
        assertEquals("Dodaj 200 g twarogu półtłustego i 80 g płatków owsianych", r.brain.heard.single())
    }

    // ---------- zapytania do dostawców (bez sieci) ----------

    @Test fun `zapytanie Gemini niesie dzwiek WAV i polski prompt z nazwami produktow`() {
        val clip = AudioClip(ByteArray(6400), 16_000)
        val body = SttWire.geminiBody(clip, listOf("Twaróg półtłusty", "Płatki owsiane"))
        val parts = body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts")
        assertTrue(parts.getJSONObject(0).getString("text").contains("Twaróg półtłusty, Płatki owsiane"))
        val audio = parts.getJSONObject(1).getJSONObject("inline_data")
        assertEquals("audio/wav", audio.getString("mime_type"))
        val bytes = java.util.Base64.getDecoder().decode(audio.getString("data"))
        assertEquals("RIFF", String(bytes, 0, 4)); assertEquals(44 + 6400, bytes.size)
        assertEquals(0.0, body.getJSONObject("generationConfig").getDouble("temperature"), 0.0)
    }

    @Test fun `zapytanie Whisper bierze nazwe modelu z ustawien i jezyk polski`() {
        val f = SttWire.whisperFields("  moj-model-stt ", listOf("Skyr naturalny", "Kefir"))
        assertEquals("moj-model-stt", f["model"]); assertEquals("pl", f["language"]); assertEquals("0", f["temperature"])
        assertTrue(f["prompt"]!!.contains("Skyr naturalny, Kefir"))
        assertEquals("https://api.groq.com/openai/v1/audio/transcriptions", SttWire.GROQ_URL)
    }

    @Test fun `odpowiedzi dostawcow - tekst, pusty wynik i niepoprawny JSON`() {
        assertEquals("dodaj jajka", SttWire.whisperText("""{"text":"dodaj jajka"}"""))
        assertEquals("", SttWire.whisperText("to nie json"))
        val gem = """{"candidates":[{"content":{"parts":[{"text":"dodaj "},{"text":"mleko 2%"}]}}]}"""
        assertEquals("dodaj mleko 2%", SttWire.geminiText(gem))
        assertEquals("brak kandydatow to cisza, nie blad", "", SttWire.geminiText("""{"candidates":[]}"""))
        assertEquals("", SttWire.geminiText("""{"promptFeedback":{}}"""))
        assertNotNull(JSONObject(SttWire.geminiBody(AudioClip(ByteArray(2), 16_000), emptyList()).toString()))
        assertFalse(SttWire.geminiPrompt(emptyList()).contains("kcal"))
    }

    // ---------- diagnostyka mikrofonu ----------

    @Test fun `VAD nie wykryl mowy - komunikat z poziomami dBFS, rozny od pustego wyniku rozpoznawania`() = runTest {
        val r = Rig(this)
        r.engine.onMicTap(); runCurrent()
        r.capture.emit(CaptureEvent.NoSpeech(-61.0, -46.0, -70.0)); runCurrent()
        val vad = r.engine.state.value.notice!!.text
        assertTrue(vad, vad.startsWith("VAD nie wykrył mowy") && vad.contains("-61 dBFS") && vad.contains("próg VAD -46 dBFS") && vad.contains("szum tła -70 dBFS"))
        val r2 = Rig(this); r2.gemini.result = SttResult.Ok("[cisza]")
        speakUtterance(r2); advanceUntilIdle()
        val empty = r2.engine.state.value.notice!!.text
        assertTrue(empty, empty.contains("zwróciło pusty tekst") && !empty.contains("VAD nie wykrył"))
        val r3 = Rig(this); r3.gemini.result = SttResult.Failed(SttFailure.AUTH, "Rozpoznawanie mowy: klucz API jest błędny.")
        speakUtterance(r3); advanceUntilIdle()
        val auth = r3.engine.state.value.notice!!
        assertTrue(auth.isError && auth.text.contains("klucz API") && !auth.text.contains("VAD") && !auth.text.contains("pusty tekst"))
    }

    @Test fun `komunikat o bledzie znika przy kolejnej probie, takze gdy start jest odrzucony`() = runTest {
        val r = Rig(this)
        r.engine.onMicTap(); runCurrent(); r.capture.emit(CaptureEvent.NoSpeech(-80.0, -46.0, -85.0)); runCurrent()
        assertNotNull(r.engine.state.value.notice)
        r.engine.onMicTap(); runCurrent()
        assertNull("nowa proba kasuje stary komunikat", r.engine.state.value.notice)
        r.engine.onMicTap(); runCurrent()                                   // anulowanie
        r.capture.refuse = AudioLossReason.MIC_TAKEN
        r.engine.onMicTap(); runCurrent()
        assertEquals("zamiast starego jest nowy powod odmowy", AudioLossReason.MIC_TAKEN.message, r.engine.state.value.notice?.text)
    }

    @Test fun `tryb diagnostyczny - pomiar na zywo i zapis nagrania, takze gdy nic nie wykryto`() = runTest {
        val r = Rig(this, VoiceSettings(diagnostics = true))
        r.engine.onMicTap(); runCurrent()
        r.capture.emit(CaptureEvent.Meter(-52.0, -46.0, -63.0)); runCurrent()
        assertEquals(LiveMeter(-52.0, -46.0, -63.0), r.engine.state.value.meter); assertFalse(r.engine.state.value.meter!!.aboveThreshold)
        assertTrue(r.engine.state.value.meter!!.text().contains("-52 dBFS") && r.engine.state.value.meter!!.text().contains("-46 dBFS") && r.engine.state.value.meter!!.text().contains("-63 dBFS"))
        r.capture.emit(CaptureEvent.NoSpeech(-55.0, -46.0, -63.0)); runCurrent()
        assertEquals("nagranie bez wykrytej mowy zapisane do odsłuchu", 1, r.clips.saved); assertTrue(r.engine.state.value.clipSaved)
        assertNull("po zakonczeniu nagrywania pomiaru nie ma", r.engine.state.value.meter)
        val r2 = Rig(this, VoiceSettings(diagnostics = true)); speakUtterance(r2); advanceUntilIdle()
        assertEquals("nagranie wypowiedzi tez", 1, r2.clips.saved)
    }

    @Test fun `bez trybu diagnostycznego nagrania nie sa zapisywane, a pomiar nie jest pokazywany`() = runTest {
        val r = Rig(this)
        r.engine.onMicTap(); runCurrent(); r.capture.emit(CaptureEvent.Meter(-30.0, -46.0, -60.0)); runCurrent()
        assertNull(r.engine.state.value.meter)
        r.capture.emit(CaptureEvent.NoSpeech(-55.0, -46.0, -63.0)); runCurrent()
        assertEquals(0, r.clips.saved); assertFalse(r.engine.state.value.clipSaved)
    }

    @Test fun `zrodlo dzwieku i czulosc z ustawien trafiaja do przechwytywania, zamkniecie kasuje nagranie`() = runTest {
        val r = Rig(this, VoiceSettings(audioSource = CaptureSource.MIC, sensitivity = 2.0))
        r.engine.onMicTap(); runCurrent()
        assertEquals(CaptureSource.MIC, r.capture.lastSource)
        assertEquals(VadParams.forSettings(700, 2.0).minRms, r.capture.lastVad!!.minRms, 1e-9)
        r.engine.release(); runCurrent()
        assertEquals(1, r.clips.cleared)
    }

    @Test fun `sondowanie mikrofonu - przeszkody wymienione, a brak przeszkod bez ostrzezenia`() {
        val ok = MicProbeInfo(true, "normalny", 0, false, listOf("mikrofon telefonu"))
        assertTrue(ok.problems.isEmpty()); assertTrue(ok.text().contains("Uprawnienie: jest"))
        val bad = MicProbeInfo(false, "rozmowa telefoniczna", 2, true, emptyList())
        assertEquals(4, bad.problems.size); assertTrue(bad.text().contains("Możliwe przeszkody") && bad.text().contains("BRAK"))
    }
}
