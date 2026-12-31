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
    companion object {
        /** Nagranie z głośnym tonem (nie cisza): [ms] milisekund, 16 kHz mono. */
        fun loud(ms: Int): AudioClip { val n = 16 * ms; val b = ByteArray(n * 2); for (i in 0 until n) { val v = (8000 * kotlin.math.sin(i * 0.3)).toInt(); b[2 * i] = (v and 0xFF).toByte(); b[2 * i + 1] = ((v shr 8) and 0xFF).toByte() }; return AudioClip(b, 16_000) }
        fun silent(ms: Int) = AudioClip(ByteArray(16 * ms * 2), 16_000)
    }

    private class FakeCapture : MicCapture {
        var refuse: AudioLossReason? = null
        var onEvent: ((CaptureEvent) -> Unit)? = null
        var starts = 0; var stops = 0
        var clip: AudioClip? = loud(1000)
        /** To, co „zostało nagrane” do momentu Stop/utraty dźwięku (flush). */
        var flushClip: AudioClip? = loud(1000)
        var flushes = 0
        var lastVad: VadParams? = null
        var lastSource: CaptureSource? = null
        override fun start(vad: VadParams, source: CaptureSource, continuous: Boolean, onEvent: (CaptureEvent) -> Unit): AudioLossReason? {
            starts++; lastVad = vad; lastSource = source
            if (refuse != null) return refuse
            this.onEvent = onEvent; return null
        }
        override fun stop() { stops++ }
        override fun takeClip(): AudioClip? = clip
        override fun stopAndTake(): AudioClip? { flushes++; stops++; return flushClip }
        fun emit(e: CaptureEvent) = onEvent!!.invoke(e)
    }

    private class FakeSpeech : SpeechOutput {
        val spoken = mutableListOf<String>(); var stops = 0
        var onStart: (() -> Unit)? = null; var onDone: (() -> Unit)? = null
        override fun speak(text: String, onStart: () -> Unit, onDone: () -> Unit) { spoken += text; this.onStart = onStart; this.onDone = onDone }
        override fun stop() { stops++; onStart = null; onDone = null }
    }

    private class FakeHaptics : Haptics { var ticks = 0; override fun tick() { ticks++ } }
    /** Magazyn plików kolejki w pamięci: id → nagranie (kolejność = kolejność id). */
    private class FakeStore(initial: List<AudioClip> = emptyList()) : ClipQueueStore {
        val files = java.util.TreeMap<Long, AudioClip>().also { m -> initial.forEachIndexed { i, c -> m[100L + i] = c } }
        var saves = 0; var deletes = 0; var purged = 0
        override fun save(id: Long, clip: AudioClip, conversationId: Long?) { saves++; files[id] = clip }
        override fun loadAll() = files.map { StoredClip(it.key, it.value) }
        override fun delete(id: Long, conversationId: Long?) { deletes++; files.remove(id) }
        override fun purgeStale(maxAgeMs: Long) = purged
    }
    private class FakeClips : ClipSink { var saved = 0; var cleared = 0; override fun save(clip: AudioClip) { saved++ }; override fun clear() { cleared++ } }

    private class FakeStt(override val source: SttSource, var result: SttResult = SttResult.Ok("dodaj dwa jajka"), var delayMs: Long = 0) : SpeechToText {
        val seenVocabulary = mutableListOf<List<String>>(); var calls = 0
        val seenClips = mutableListOf<AudioClip>()
        /** Wyniki kolejnych wywołań (gdy pusta — [result]); pozwala testować kolejność nagrań. */
        val script = ArrayDeque<SttResult>()
        override suspend fun transcribe(clip: AudioClip, vocabulary: List<String>): SttResult { calls++; seenClips += clip; seenVocabulary += vocabulary; if (delayMs > 0) delay(delayMs); return script.removeFirstOrNull() ?: result }
    }

    private class FakeBrain(var reply: BrainReply = BrainReply("Dodano jajka."), var delayMs: Long = 0) : VoiceBrainPort {
        val heard = mutableListOf<String>(); var gate: CompletableDeferred<Unit>? = null; var cancelled = false
        override suspend fun handle(transcript: String): BrainReply {
            heard += transcript
            try { if (delayMs > 0) delay(delayMs); gate?.await() } catch (e: kotlinx.coroutines.CancellationException) { cancelled = true; throw e }
            return reply
        }
    }

    private class Rig(scope: TestScope, settings: VoiceSettings = VoiceSettings(), avail: SttAvailability = SttAvailability(true, true, true, true), vocabulary: List<String> = emptyList(), initialQueue: List<AudioClip> = emptyList(), params: QueueParams = QueueParams()) {
        val capture = FakeCapture(); val speech = FakeSpeech(); val haptics = FakeHaptics(); val clips = FakeClips(); val store = FakeStore(initialQueue)
        val gemini = FakeStt(SttSource.GEMINI); val groq = FakeStt(SttSource.GROQ_WHISPER); val brain = FakeBrain()
        var cfg = settings
        val router = SttRouter({ cfg }, { avail }, mapOf(SttSource.GEMINI to gemini, SttSource.GROQ_WHISPER to groq), { vocabulary })
        val engine = PushToTalkEngine(scope, capture, speech, haptics, router, brain, { cfg }, { scope.currentTime }, clips, store, params)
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
        r.cfg = VoiceSettings(silenceMs = 99_999); r.engine.onDiscard(); runCurrent(); r.engine.onMicTap(); runCurrent()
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

    @Test fun `polaczenie telefoniczne w trakcie mowy - mikrofon zwolniony, a nagranie z ciszy nie idzie do dostawcy`() = runTest {
        val r = Rig(this); r.capture.flushClip = silent(1000)
        r.engine.onMicTap(); runCurrent(); r.capture.emit(CaptureEvent.SpeechStarted); runCurrent()
        r.capture.emit(CaptureEvent.Lost(AudioLossReason.PHONE_CALL)); runCurrent()
        assertEquals(VoicePhase.IDLE, r.phase); assertTrue(r.engine.state.value.notice?.text!!.startsWith(AudioLossReason.PHONE_CALL.message))
        assertTrue(r.capture.stops >= 1); assertEquals(0, r.gemini.calls)
    }

    @Test fun `zmiana sluchawek w trakcie czytania przerywa odpowiedz`() = runTest {
        val r = Rig(this)
        speakUtterance(r); advanceUntilIdle()
        assertEquals(VoicePhase.SPEAKING, r.phase)
        r.engine.stop(AudioLossReason.HEADSET_CHANGED); advanceUntilIdle()
        assertEquals(VoicePhase.IDLE, r.phase); assertEquals(1, r.speech.stops)
    }

    @Test fun `aplikacja znika z ekranu przy samej ciszy - komunikat z powodem, nic nie wyslano`() = runTest {
        val r = Rig(this); r.capture.flushClip = silent(1000)
        r.engine.onMicTap(); runCurrent()
        r.engine.stop(AudioLossReason.APP_BACKGROUND); runCurrent()
        assertEquals(VoicePhase.IDLE, r.phase); assertTrue(r.engine.state.value.notice!!.text.startsWith(AudioLossReason.APP_BACKGROUND.message)); assertEquals(0, r.gemini.calls)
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

    @Test fun `utrata sieci przy rozpoznawaniu - nagranie w kolejce, mikrofon wolny, asystent nie wywolany`() = runTest {
        val r = Rig(this); r.gemini.result = SttResult.Failed(SttFailure.NETWORK, "Rozpoznawanie mowy: brak połączenia z usługą AI.")
        speakUtterance(r); runCurrent()
        assertEquals(VoicePhase.IDLE, r.phase)
        assertTrue(r.engine.state.value.notice!!.text, r.engine.state.value.notice!!.text.contains("ponowię automatycznie"))
        assertEquals(1, r.engine.state.value.queue.count); assertFalse(r.engine.state.value.queue.needsDecision)
        assertTrue(r.brain.heard.isEmpty()); assertEquals("plik w kolejce", 1, r.store.files.size)
        r.engine.release()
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
        r.engine.onDiscard(); runCurrent()
        advanceUntilIdle()
        assertEquals(VoicePhase.IDLE, r.phase); assertTrue(r.brain.heard.isEmpty()); assertTrue("jawne Anuluj kasuje plik", r.store.files.isEmpty())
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
        // błąd konfiguracji też zachowuje nagranie: po wpisaniu klucza wystarczy „Ponów” (nic nie ginie)
        assertEquals(0, r.gemini.calls + r.groq.calls); assertEquals(VoicePhase.IDLE, r.phase)
        assertTrue(r.engine.state.value.queue.needsDecision); assertEquals("nagranie zachowane", 1, r.store.files.size)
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
        r.engine.onDiscard(); runCurrent()                                  // jawne anulowanie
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

    // ---------- „Stop” = zakończ i wyślij (błąd utraty danych) ----------

    @Test fun `Stop w trakcie mowy wysyla dotychczasowe nagranie do rozpoznawania i dalej do asystenta`() = runTest {
        val r = Rig(this)
        r.engine.onMicTap(); runCurrent(); r.capture.emit(CaptureEvent.SpeechStarted); runCurrent()
        assertEquals(VoicePhase.CAPTURING, r.phase)
        r.engine.onMicTap(); advanceUntilIdle()                                         // „Stop” w środku wypowiedzi
        assertEquals(1, r.capture.flushes); assertEquals(1, r.gemini.calls)
        assertEquals(listOf("dodaj dwa jajka"), r.brain.heard)
        assertTrue("po sukcesie plik jest skasowany", r.store.files.isEmpty()); assertTrue(r.store.saves >= 1 && r.store.deletes >= 1)
    }

    @Test fun `Stop bez wykrytej mowy ale z dzwiekiem tez wysyla nagranie`() = runTest {
        val r = Rig(this)
        r.engine.onMicTap(); runCurrent()
        r.engine.onMicTap(); advanceUntilIdle()
        assertEquals(1, r.gemini.calls); assertEquals(1, r.brain.heard.size)
    }

    @Test fun `Stop przy ciszy albo bardzo krotkim nagraniu - komunikat zamiast pustego wyniku, nic nie idzie do dostawcy`() = runTest {
        val quiet = Rig(this); quiet.capture.flushClip = silent(2000)
        quiet.engine.onMicTap(); runCurrent(); quiet.engine.onMicTap(); advanceUntilIdle()
        assertEquals(VoicePhase.IDLE, quiet.phase); assertEquals(0, quiet.gemini.calls)
        assertTrue(quiet.engine.state.value.notice!!.text, quiet.engine.state.value.notice!!.text.contains("cisza"))
        val short = Rig(this); short.capture.flushClip = loud(300)
        short.engine.onMicTap(); runCurrent(); short.engine.onMicTap(); advanceUntilIdle()
        assertEquals(0, short.gemini.calls); assertTrue(short.engine.state.value.notice!!.text.contains("zbyt krótkie"))
        val none = Rig(this); none.capture.flushClip = null
        none.engine.onMicTap(); runCurrent(); none.engine.onMicTap(); advanceUntilIdle()
        assertEquals(0, none.gemini.calls); assertTrue(none.engine.state.value.notice!!.text.contains("Nie ma nagrania"))
        assertTrue(none.store.files.isEmpty() && short.store.files.isEmpty() && quiet.store.files.isEmpty())
    }

    @Test fun `Anuluj w trakcie mowy odrzuca nagranie jawnie - bez wysylania, kolejka pusta`() = runTest {
        val r = Rig(this)
        r.engine.onMicTap(); runCurrent(); r.capture.emit(CaptureEvent.SpeechStarted); runCurrent()
        r.engine.onDiscard(); advanceUntilIdle()
        assertEquals(VoicePhase.IDLE, r.phase); assertEquals(0, r.gemini.calls); assertEquals(0, r.capture.flushes); assertTrue(r.store.files.isEmpty())
    }

    @Test fun `dotkniecie w trakcie rozpoznawania nie anuluje po cichu`() = runTest {
        val r = Rig(this); r.gemini.delayMs = 1000
        speakUtterance(r); runCurrent()
        r.engine.onMicTap(); runCurrent()
        assertEquals(VoicePhase.TRANSCRIBING, r.phase)
        advanceUntilIdle(); assertEquals(1, r.brain.heard.size)
    }

    @Test fun `ekran w tle w trakcie nagrywania wysyla dotychczasowe nagranie, a w trakcie rozpoznawania nie przerywa pracy`() = runTest {
        val r = Rig(this)
        r.engine.onMicTap(); runCurrent(); r.capture.emit(CaptureEvent.SpeechStarted); runCurrent()
        r.engine.stop(AudioLossReason.APP_BACKGROUND); advanceUntilIdle()
        assertEquals(1, r.capture.flushes); assertEquals(listOf("dodaj dwa jajka"), r.brain.heard)
        val r2 = Rig(this); r2.gemini.delayMs = 1000
        speakUtterance(r2); runCurrent()
        r2.engine.stop(AudioLossReason.APP_BACKGROUND); runCurrent()
        assertEquals(VoicePhase.TRANSCRIBING, r2.phase)
        advanceUntilIdle(); assertEquals(1, r2.brain.heard.size)
    }

    // ---------- kolejka nieudanych nagrań ----------

    @Test fun `po bledzie sieci mikrofon slucha dalej, a ponawianie idzie samo az do sukcesu`() = runTest {
        val r = Rig(this); r.gemini.result = SttResult.Failed(SttFailure.NETWORK, "brak sieci")
        speakUtterance(r); runCurrent()
        assertEquals(VoicePhase.IDLE, r.phase); assertEquals(1, r.engine.state.value.queue.count)
        val starts = r.capture.starts
        r.engine.onMicTap(); runCurrent(); assertEquals("mikrofon wolny — nowe nagrywanie startuje", starts + 1, r.capture.starts)
        r.engine.onDiscard(); runCurrent()
        advanceTimeBy(5_001); runCurrent()                                              // 1. ponowienie po 5 s: znów błąd
        assertEquals(2, r.gemini.calls); assertEquals(1, r.engine.state.value.queue.count)
        r.gemini.result = SttResult.Ok("dodaj jajka")
        advanceTimeBy(15_001); runCurrent()                                             // 2. ponowienie po 15 s: sukces
        assertEquals(listOf("dodaj jajka"), r.brain.heard); assertEquals(0, r.engine.state.value.queue.count); assertTrue(r.store.files.isEmpty())
    }

    @Test fun `wyczerpanie prob - decyzja uzytkownika, nic nie jest kasowane po cichu, Ponow zaczyna od nowa`() = runTest {
        val r = Rig(this); r.gemini.result = SttResult.Failed(SttFailure.NETWORK, "brak sieci")
        speakUtterance(r); runCurrent()
        advanceTimeBy(5_001); runCurrent(); advanceTimeBy(15_001); runCurrent(); advanceTimeBy(60_001); runCurrent()
        assertEquals("1 + 3 ponowienia", 4, r.gemini.calls)
        val q = r.engine.state.value.queue
        assertTrue(q.needsDecision); assertEquals(1, q.count); assertTrue(q.headError!!.contains("4 próbach"))
        assertEquals("plik zachowany", 1, r.store.files.size)
        advanceTimeBy(600_000); runCurrent(); assertEquals("po wyczerpaniu nie ma dalszych prob", 4, r.gemini.calls)
        r.gemini.result = SttResult.Ok("dodaj mleko")
        r.engine.onRetryQueued(); advanceUntilIdle()
        assertEquals(listOf("dodaj mleko"), r.brain.heard); assertTrue(r.store.files.isEmpty())
    }

    @Test fun `blad konfiguracji od razu czeka na decyzje bez ponawiania`() = runTest {
        val r = Rig(this); r.gemini.result = SttResult.Failed(SttFailure.AUTH, "Rozpoznawanie mowy: klucz API jest błędny.")
        speakUtterance(r); runCurrent()
        assertTrue(r.engine.state.value.queue.needsDecision)
        advanceTimeBy(300_000); runCurrent(); assertEquals(1, r.gemini.calls)
        assertTrue(r.engine.state.value.notice!!.text.contains("Ponów"))
    }

    @Test fun `Usun nagranie to jawne odrzucenie pierwszego nagrania z kolejki`() = runTest {
        val r = Rig(this); r.gemini.result = SttResult.Failed(SttFailure.AUTH, "zły klucz")
        speakUtterance(r); runCurrent()
        r.engine.onDiscardQueued(); runCurrent()
        assertEquals(0, r.engine.state.value.queue.count); assertTrue(r.store.files.isEmpty())
    }

    @Test fun `kolejnosc nagran - nowe nagranie czeka za starszym i trafia do asystenta po nim`() = runTest {
        val r = Rig(this); r.gemini.result = SttResult.Failed(SttFailure.NETWORK, "brak sieci")
        speakUtterance(r); runCurrent()                                                  // nagranie nr 1 w kolejce (ponowienie za 5 s)
        speakUtterance(r); runCurrent()                                                  // nagranie nr 2: starsze jeszcze czeka → dołącza do kolejki (bez żywej próby)
        assertEquals("nr 2 nie wyprzedza nr 1", 0, r.brain.heard.size); assertEquals(2, r.engine.state.value.queue.count)
        assertTrue(r.engine.state.value.notice!!.text.contains("Nagrania czekają: 2"))
        r.gemini.script += listOf(SttResult.Ok("pierwsze"), SttResult.Ok("drugie"))
        advanceUntilIdle()
        assertEquals(listOf("pierwsze", "drugie"), r.brain.heard)
        assertEquals(0, r.engine.state.value.queue.count); assertTrue(r.store.files.isEmpty())
    }

    @Test fun `pelna kolejka - nowe nagrywanie nie startuje, komunikat zamiast cichej utraty`() = runTest {
        val r = Rig(this, initialQueue = List(2) { loud(1000) }, params = QueueParams(capacity = 2))
        assertEquals(2, r.engine.state.value.queue.count)
        r.engine.onMicTap(); runCurrent()
        assertEquals(0, r.capture.starts); assertTrue(r.engine.state.value.notice!!.text.contains("pełna"))
        r.engine.onDiscardQueued(); runCurrent()
        r.engine.onMicTap(); runCurrent(); assertEquals(1, r.capture.starts)
    }

    @Test fun `nagrania z poprzedniej rozmowy sa odzyskane po otwarciu, czekaja na decyzje i nic nie idzie do sieci bez wiedzy uzytkownika`() = runTest {
        val r = Rig(this, initialQueue = listOf(loud(4000), loud(2000)))
        assertEquals(2, r.engine.state.value.queue.count); assertTrue(r.engine.state.value.queue.needsDecision)
        assertTrue(r.engine.state.value.notice!!.text.contains("2 nieprzetworzonych nagrań"))
        advanceTimeBy(300_000); runCurrent(); assertEquals(0, r.gemini.calls)
        r.engine.onRetryQueued(); advanceUntilIdle()                                     // Ponów: pierwsze, potem drugie (kolejka po kolei)
        assertEquals(listOf("dodaj dwa jajka", "dodaj dwa jajka"), r.brain.heard); assertEquals(0, r.engine.state.value.queue.count)
    }

    @Test fun `zbyt stare nagrania sa usuwane z komunikatem przy otwarciu`() = runTest {
        val store = FakeStore(); store.purged = 3
        val r = Rig(this, initialQueue = emptyList())
        val e = PushToTalkEngine(this, r.capture, r.speech, r.haptics, r.router, r.brain, { r.cfg }, { currentTime }, null, store)
        assertTrue(e.state.value.notice!!.text.contains("Usunięto 3 nieprzetworzonych nagrań"))
    }

    @Test fun `zamkniecie ekranu w trakcie nagrywania zapisuje nagranie w kolejce, niczego nie kasuje`() = runTest {
        val r = Rig(this)
        r.engine.onMicTap(); runCurrent(); r.capture.emit(CaptureEvent.SpeechStarted); runCurrent()
        r.engine.release(); runCurrent()
        assertEquals(1, r.store.files.size); assertEquals(0, r.store.deletes)
        val quiet = Rig(this); quiet.capture.flushClip = silent(1000)
        quiet.engine.onMicTap(); runCurrent(); quiet.engine.release(); runCurrent()
        assertTrue("cisza nie jest zapisywana", quiet.store.files.isEmpty())
    }

    @Test fun `kontrola nagrania - granice dlugosci i ciszy`() {
        assertNull(ClipCheck.problem(loud(500))); assertNotNull(ClipCheck.problem(loud(499)))
        assertNotNull(ClipCheck.problem(silent(1000))); assertNotNull(ClipCheck.problem(null))
        assertEquals(-120.0, ClipCheck.peakDbfs(silent(100)), 0.0)
        assertTrue(ClipCheck.peakDbfs(loud(100)) > -20.0)
    }

    @Test fun `plik WAV z kolejki wraca jako to samo nagranie`() {
        val c = loud(300); val back = Wav.decode(Wav.encode(c.pcm, c.sampleRate))!!
        assertEquals(c.sampleRate, back.sampleRate); assertTrue(c.pcm.contentEquals(back.pcm))
        assertNull(Wav.decode(ByteArray(10)))
    }

    // ---------- programowe wyrównanie głośności ----------

    private fun peakOf(c: AudioClip): Int { var p = 0; for (i in 0 until c.pcm.size / 2) p = maxOf(p, kotlin.math.abs(((c.pcm[2 * i + 1].toInt() shl 8) or (c.pcm[2 * i].toInt() and 0xFF)).toShort().toInt())); return p }

    private fun quiet(ms: Int): AudioClip { val n = 16 * ms; val b = ByteArray(n * 2); for (i in 0 until n) { val v = (1000 * kotlin.math.sin(i * 0.3)).toInt(); b[2 * i] = (v and 0xFF).toByte(); b[2 * i + 1] = ((v shr 8) and 0xFF).toByte() }; return AudioClip(b, 16_000) }

    @Test fun `cicha wypowiedz jest wzmocniona przed rozpoznawaniem, a poziomy trafiaja do stanu`() = runTest {
        val r = Rig(this, VoiceSettings(diagnostics = true)); r.capture.clip = quiet(1500)
        speakUtterance(r); advanceUntilIdle()
        val sent = r.gemini.seenClips.single()
        assertTrue("do rozpoznawania idzie wzmocnione nagranie (${peakOf(sent)})", peakOf(sent) > 20_000)
        val lv = r.engine.state.value.lastLevels!!
        assertTrue(lv.applied && lv.gainDb > 20.0 && lv.peakAfterDbfs > -6.0)
    }

    @Test fun `z wylaczonym przelacznikiem nagranie idzie bez zmian`() = runTest {
        val r = Rig(this, VoiceSettings(normalizeLevel = false)); val q = quiet(1500); r.capture.clip = q
        speakUtterance(r); advanceUntilIdle()
        assertTrue(q.pcm.contentEquals(r.gemini.seenClips.single().pcm))
        assertTrue(!r.engine.state.value.lastLevels!!.applied)
    }

    @Test fun `wyrownanie dotyczy tez nagran z Stop i z kolejki`() = runTest {
        val r = Rig(this); r.capture.flushClip = quiet(1500)
        r.engine.onMicTap(); runCurrent(); r.engine.onMicTap(); advanceUntilIdle()
        assertTrue(peakOf(r.gemini.seenClips.single()) > 20_000)
        assertTrue("kolejka i bufor dostają to samo nagranie", r.store.files.isEmpty())
    }
}
