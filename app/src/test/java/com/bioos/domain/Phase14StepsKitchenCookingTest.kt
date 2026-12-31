package com.bioos.domain

import com.bioos.core.ai.SttWire
import com.bioos.data.db.StepDayEntity
import com.bioos.data.db.exactStepDay
import com.bioos.domain.nutrition.Estimates
import com.bioos.domain.cooking.CookingCommand
import com.bioos.domain.cooking.CookingController
import com.bioos.domain.cooking.CookingVoiceAction
import com.bioos.domain.cooking.CookingVoiceCommands
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.domain.steps.StepState
import com.bioos.domain.steps.StepsTracker
import com.bioos.domain.voice.AddedRef
import com.bioos.domain.voice.AudioClip
import com.bioos.domain.voice.AudioLossReason
import com.bioos.domain.voice.BrainReply
import com.bioos.domain.voice.CaptureEvent
import com.bioos.domain.voice.CaptureSource
import com.bioos.domain.voice.ClipQueueStore
import com.bioos.domain.voice.EndReason
import com.bioos.domain.voice.Haptics
import com.bioos.domain.voice.KitchenSession
import com.bioos.domain.voice.MicCapture
import com.bioos.domain.voice.SessionConfig
import com.bioos.domain.voice.StoredClip
import com.bioos.domain.voice.SttAvailability
import com.bioos.domain.voice.SttChoice
import com.bioos.domain.voice.SttFailure
import com.bioos.domain.voice.SttResult
import com.bioos.domain.voice.SttSelection
import com.bioos.domain.voice.SttSource
import com.bioos.ui.nutrition.filterDecimalInput
import com.bioos.domain.voice.VadParams
import com.bioos.domain.voice.VoiceBrainPort
import com.bioos.domain.voice.VoiceEngineTest
import com.bioos.sensors.StepAnchorScheduler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class Phase14StepsKitchenCookingTest {

    // ---------- 1. Kroki: kalibracja i kotwica przed północą ----------

    @Test fun `reczna korekta krokow ustawia dokladna baze i kolejne kroki doliczaja sie od niej`() {
        val boot = 1_000_000L
        val day = 1_700_000_000_000L
        val inflated = StepState(dayKey = "2026-12-17", base = 2_595, carried = 0, lastTotal = 10_000, lastTsMs = day + 3600_000, bootTimeMs = boot)
        val calibrated = StepsTracker.calibrateToday(inflated, exactStepsToday = 2_850, todayKey = "2026-12-17", nowMs = day + 3700_000, bootTimeMs = boot)
        assertEquals(2_850, calibrated.stepsToday)
        assertFalse(calibrated.approximate)
        assertNull(calibrated.note)
        assertEquals(7_150L, calibrated.state.base)

        // kolejne 150 kroków z czujnika dolicza się dokładnie do 2850 → 3000
        val next = StepsTracker.apply(calibrated.state, total = 10_150, nowMs = day + 3800_000, todayKey = "2026-12-17", midnightMs = day, bootTimeMs = boot)
        assertEquals(3_000, next.stepsToday)
        assertFalse(next.approximate)
    }

    @Test fun `nocna kotwica krokow planuje 23_50 dzisiaj albo jutro gdy jest po 23_49`() {
        val zone = ZoneId.of("Europe/Warsaw")
        val noon = ZonedDateTime.of(2026, 12, 17, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val expectedToday = ZonedDateTime.of(2026, 12, 17, 23, 50, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(expectedToday, StepAnchorScheduler.nextMidnightAnchorMs(noon, zone))

        val late = ZonedDateTime.of(2026, 12, 17, 23, 50, 0, 0, zone).toInstant().toEpochMilli()
        val expectedTomorrow = ZonedDateTime.of(2026, 12, 18, 23, 50, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(expectedTomorrow, StepAnchorScheduler.nextMidnightAnchorMs(late, zone))
    }

    @Test fun `reczna korekta krokow w dol nadpisuje historie i zdejmuje flage przyblizenia`() {
        val old = StepDayEntity("2026-12-17", steps = 7405, goal = 10_000, approximate = true, updatedAtMs = 1_000L)
        val corrected = exactStepDay(old, "2026-12-17", steps = 2850, nowMs = 2_000L)
        assertEquals(2850, corrected.steps)
        assertEquals(10_000, corrected.goal)
        assertFalse(corrected.approximate)
        assertEquals(2_000L, corrected.updatedAtMs)
    }

    @Test fun `popraw liczby przepuszcza jeden przecinek i zaokragla zamiast mnozyc przez 10`() {
        assertEquals("12,5", filterDecimalInput("12,5"))
        assertEquals("12,54", filterDecimalInput("12,5,4"))
        assertEquals("12.5", filterDecimalInput("12.5g"))
        val res = Estimates.validateCorrection("100", filterDecimalInput("12,5"), "5", "20").getOrThrow()
        assertEquals(13, res.proteinG)
    }

    @Test fun `model Live w Gemini STT nie jest uznawany za gotowy`() {
        val liveOnly = SttAvailability(geminiKey = true, geminiModel = true, groqKey = false, groqModel = false, geminiModelIsVoice = true)
        assertFalse(liveOnly.usable(SttSource.GEMINI))
        val unavail = SttSelection.choose(SttSource.GEMINI, liveOnly) as SttChoice.Unavailable
        assertTrue(unavail.message.contains("Live"))

        val withGroqBackup = liveOnly.copy(groqKey = true, groqModel = true)
        val fallback = SttSelection.choose(SttSource.GEMINI, withGroqBackup) as SttChoice.Ready
        assertEquals(SttSource.GROQ_WHISPER, fallback.source)
        assertTrue(fallback.fellBack)
    }

    // ---------- 2. Kuchnia STT: ignorowanie thought parts + widoczne błędy + dyktowanie ----------

    @Test fun `SttWire geminiText pomija czesci myslenia thought_true`() {
        val json = """{
            "candidates": [{
                "content": {
                    "parts": [
                        {"thought": true, "text": "The user is speaking Polish about chicken."},
                        {"text": "200 g piersi z kurczaka"}
                    ]
                }
            }]
        }"""
        assertEquals("200 g piersi z kurczaka", SttWire.geminiText(json))
    }

    @Test fun `KitchenSession pokazuje blad STT w notice i nie trzyma trwalego bledu CONFIG w kolejce`() = runTest {
        var onEv: ((CaptureEvent) -> Unit)? = null
        val cap = object : MicCapture {
            override fun start(vad: VadParams, source: CaptureSource, continuous: Boolean, onEvent: (CaptureEvent) -> Unit): AudioLossReason? = null
            override fun startSegments(vad: VadParams, source: CaptureSource, onEvent: (CaptureEvent) -> Unit): AudioLossReason? { onEv = onEvent; return null }
            override fun stop() = Unit
            override fun takeClip(): AudioClip? = null
            override fun stopAndTake(): AudioClip? = null
        }
        val saved = linkedMapOf<Long, AudioClip>()
        val store = object : ClipQueueStore {
            override fun save(id: Long, clip: AudioClip, conversationId: Long?) { saved[id] = clip }
            override fun loadAll() = saved.map { StoredClip(it.key, it.value, 0L) }
            override fun delete(id: Long, conversationId: Long?) { saved.remove(id) }
            override fun purgeStale(maxAgeMs: Long) = 0
        }
        val brain = object : VoiceBrainPort {
            override suspend fun handle(transcript: String) = BrainReply("OK")
            override suspend fun undo(refs: List<AddedRef>) = 0
        }
        var calls = 0
        val session = KitchenSession(
            scope = this, capture = cap,
            transcribe = { calls++; SttResult.Failed(SttFailure.CONFIG, "Model nie obsługuje audio") },
            brain = brain, haptics = object : Haptics { override fun tick() = Unit },
            vad = { VadParams() to CaptureSource.MIC }, config = { SessionConfig() }, nowMs = { 0L },
            store = store
        )
        session.start(); runCurrent()
        onEv!!(CaptureEvent.SpeechStarted)
        onEv!!(CaptureEvent.Segment(VoiceEngineTest.loud(1200)))
        onEv!!(CaptureEvent.SpeechEnded(EndReason.SILENCE))
        advanceUntilIdle()

        assertEquals("błąd CONFIG nie jest ponawiany dwa razy", 1, calls)
        assertTrue("błąd jest widoczny w notice", session.state.value.noticeIsError)
        assertEquals("Model nie obsługuje audio", session.state.value.notice)
        assertTrue("segment z trwałym błędem CONFIG nie zostaje na zawsze w cache", saved.isEmpty())
    }

    @Test fun `KitchenSession przepuszcza poprawne dyktowanie skladnika z bazy referencyjnej mimo braku w produktach wlasnych`() = runTest {
        var onEv: ((CaptureEvent) -> Unit)? = null
        val cap = object : MicCapture {
            override fun start(vad: VadParams, source: CaptureSource, continuous: Boolean, onEvent: (CaptureEvent) -> Unit): AudioLossReason? = null
            override fun startSegments(vad: VadParams, source: CaptureSource, onEvent: (CaptureEvent) -> Unit): AudioLossReason? { onEv = onEvent; return null }
            override fun stop() = Unit
            override fun takeClip(): AudioClip? = null
            override fun stopAndTake(): AudioClip? = null
        }
        val handled = mutableListOf<String>()
        val brain = object : VoiceBrainPort {
            override suspend fun handle(transcript: String): BrainReply {
                handled += transcript
                return BrainReply("Dodano", added = listOf(AddedRef("Kurczak", 200.0)))
            }
            override suspend fun undo(refs: List<AddedRef>) = 0
        }
        val session = KitchenSession(
            scope = this, capture = cap,
            transcribe = { SttResult.Ok("200 g kurczaka") },
            brain = brain, haptics = object : Haptics { override fun tick() = Unit },
            vad = { VadParams() to CaptureSource.MIC }, config = { SessionConfig() }, nowMs = { 0L },
            knownProduct = { { false } },
            isDictation = { true }
        )
        session.start(); runCurrent()
        onEv!!(CaptureEvent.Segment(VoiceEngineTest.loud(1200)))
        advanceUntilIdle()

        assertEquals(listOf("200 g kurczaka"), handled)
        assertTrue(session.state.value.unsure.isEmpty())
    }

    // ---------- 3. Przepisy Gotuj: parser komend głosowych + czytanie składników ----------

    @Test fun `parser komend glosowych w Gotuj rozpoznaje nawigacje, skladniki i minutniki`() {
        assertEquals(CookingVoiceAction.Next, CookingVoiceCommands.parse("dalej"))
        assertEquals(CookingVoiceAction.Next, CookingVoiceCommands.parse("następny krok"))
        assertEquals(CookingVoiceAction.Previous, CookingVoiceCommands.parse("wstecz"))
        assertEquals(CookingVoiceAction.Previous, CookingVoiceCommands.parse("poprzedni krok"))
        assertEquals(CookingVoiceAction.Repeat, CookingVoiceCommands.parse("powtórz"))
        assertEquals(CookingVoiceAction.ShowIngredients, CookingVoiceCommands.parse("pokaż składniki"))
        assertEquals(CookingVoiceAction.BackToStep, CookingVoiceCommands.parse("wróć do kroku"))
        assertEquals(CookingVoiceAction.GoToStep(3), CookingVoiceCommands.parse("krok 3"))
        assertEquals(CookingVoiceAction.GoToStep(2), CookingVoiceCommands.parse("krok drugi"))
        assertEquals(CookingVoiceAction.StartTimer(10.0), CookingVoiceCommands.parse("ustaw minutnik na 10 minut"))
        assertEquals(CookingVoiceAction.StartTimer(5.0), CookingVoiceCommands.parse("minutnik pięć minut"))
        assertEquals(CookingVoiceAction.StartTimer(0.5), CookingVoiceCommands.parse("timer 30 sekund"))
        assertEquals(CookingVoiceAction.CancelTimer, CookingVoiceCommands.parse("wyłącz minutnik"))
        assertEquals(CookingVoiceAction.Close, CookingVoiceCommands.parse("zakończ gotowanie"))
        assertNull(CookingVoiceCommands.parse("ala ma kota"))
    }

    @Test fun `komendy glosowe w Gotuj - kolejnosc dopasowan, stoper, kroki do 20 i czasy slowami`() {
        // składniki: ukrycie przed pokazaniem, pokazanie przed „wróć”
        assertEquals(CookingVoiceAction.ShowIngredients, CookingVoiceCommands.parse("wróć do składników"))
        assertEquals(CookingVoiceAction.BackToStep, CookingVoiceCommands.parse("ukryj składniki"))
        assertEquals(CookingVoiceAction.BackToStep, CookingVoiceCommands.parse("schowaj listę składników"))
        assertEquals(CookingVoiceAction.BackToStep, CookingVoiceCommands.parse("wróć do kroku"))
        // „wstecz/dalej” przed „powtórz”
        assertEquals(CookingVoiceAction.Next, CookingVoiceCommands.parse("przeczytaj następny krok"))
        assertEquals(CookingVoiceAction.Previous, CookingVoiceCommands.parse("przeczytaj poprzedni krok"))
        assertEquals(CookingVoiceAction.Repeat, CookingVoiceCommands.parse("przeczytaj jeszcze raz"))
        // stoper jak minutnik
        assertEquals(CookingVoiceAction.StartTimer(10.0), CookingVoiceCommands.parse("stoper 10 minut"))
        assertEquals(CookingVoiceAction.StartTimer(3.0), CookingVoiceCommands.parse("stoper na 3"))
        assertEquals(CookingVoiceAction.CancelTimer, CookingVoiceCommands.parse("wyłącz stoper"))
        assertEquals(CookingVoiceAction.CancelTimer, CookingVoiceCommands.parse("stoper stop"))
        // kroki słownie do 20
        assertEquals(CookingVoiceAction.GoToStep(11), CookingVoiceCommands.parse("krok jedenasty"))
        assertEquals(CookingVoiceAction.GoToStep(15), CookingVoiceCommands.parse("przejdź do kroku piętnastego"))
        assertEquals(CookingVoiceAction.GoToStep(19), CookingVoiceCommands.parse("krok dziewiętnasty"))
        assertEquals(CookingVoiceAction.GoToStep(20), CookingVoiceCommands.parse("krok dwadzieścia"))
        // czasy słowami: najdłuższe frazy pierwsze
        assertEquals(CookingVoiceAction.StartTimer(90.0), CookingVoiceCommands.parse("ustaw minutnik na półtorej godziny"))
        assertEquals(CookingVoiceAction.StartTimer(90.0), CookingVoiceCommands.parse("stoper półtora godziny"))
        assertEquals(CookingVoiceAction.StartTimer(0.5), CookingVoiceCommands.parse("minutnik pół minuty"))
        assertEquals(CookingVoiceAction.StartTimer(120.0), CookingVoiceCommands.parse("minutnik na dwie godziny"))
        assertEquals(90.0, com.bioos.domain.cooking.TimerHints.minutesIn("Piecz około półtorej godziny.")!!, 1e-9)
        assertEquals(60.0, com.bioos.domain.cooking.TimerHints.minutesIn("Duś do miękkości, około godziny.")!!, 1e-9)
        assertEquals(30.0, com.bioos.domain.cooking.TimerHints.minutesIn("Odstaw na pół godziny.")!!, 1e-9)
        assertEquals(0.5, com.bioos.domain.cooking.TimerHints.minutesIn("Mieszaj przez pół minuty.")!!, 1e-9)
    }

    private fun omelet() = CookingController(RecipeSnapshot("Omlet", 2, listOf(IngredientRef(1, "Jajko", 120.0)), listOf("Roztrzep jajka.", "Usmaż.")))

    @Test fun `B18 - minutnik glosem - liczebniki zlozone, suma godzin minut i sekund, ponad 24 godziny bez krotszego zamiennika`() {
        assertEquals(CookingVoiceAction.StartTimer(25.0), CookingVoiceCommands.parse("ustaw minutnik na dwadzieścia pięć minut")) // nie 5 z „pięć minut”
        assertEquals(CookingVoiceAction.StartTimer(90.0), CookingVoiceCommands.parse("minutnik na 1 godzinę i 30 minut"))
        assertEquals(CookingVoiceAction.StartTimer(2.5), CookingVoiceCommands.parse("timer 2 minuty 30 sekund"))
        assertEquals(CookingVoiceAction.StartTimer(90.0), CookingVoiceCommands.parse("ustaw minutnik na półtorej godziny"))
        assertEquals(CookingVoiceAction.StartTimer(0.5), CookingVoiceCommands.parse("minutnik pół minuty"))
        assertEquals(CookingVoiceAction.StartTimer(75.0), CookingVoiceCommands.parse("minutnik na godzinę i kwadrans"))
        assertEquals(CookingVoiceAction.StartTimer(12.0), CookingVoiceCommands.parse("stoper na dwanaście"))      // goła liczba = minuty, jak dotąd

        val tooLong = CookingVoiceCommands.parse("ustaw minutnik na 25 godzin")
        assertEquals(CookingVoiceAction.StartTimer(1500.0), tooLong)                                           // nie 25 minut z gołej liczby
        val c = omelet()
        val ev = c.handle(CookingCommand.StartTimer((tooLong as CookingVoiceAction.StartTimer).minutes))
        assertFalse(ev.ok)
        assertTrue(ev.speech, "24 godziny" in ev.speech && "25 godz." in ev.speech)
        assertTrue(c.timers.isEmpty())
    }

    @Test fun `B17 - komunikat minutnika z sekundami - ten sam tekst na ekran i dla lektora`() {
        val c = omelet()
        assertEquals("Minutnik: 30 s (Krok 1).", c.handle(CookingCommand.StartTimer(0.5)).speech)            // nie „1 min”
        assertEquals("Minutnik: 2 min 30 s (Krok 1).", c.handle(CookingCommand.StartTimer(2.5)).speech)
        assertEquals(listOf(30_000L, 150_000L), c.timers.map { it.durationMs })
        assertEquals("Minutnik: 10 min (Krok 1).", c.handle(CookingCommand.StartTimer(10.0)).speech)
        assertEquals("1 godz. 30 min", com.bioos.domain.cooking.TimerFormat.describeMinutes(90.0))
        assertEquals("1 godz. 1 min 5 s", com.bioos.domain.cooking.TimerFormat.describe(3_665_000L))
    }

    @Test fun `CookingController buduje tekst listy skladnikow do przeczytania przez lektora`() {
        val snap = RecipeSnapshot(
            "Omlet", 2,
            listOf(IngredientRef(1, "Jajko", 120.0), IngredientRef(2, "Masło", 10.0)),
            listOf("Roztrzep jajka.", "Usmaż.")
        )
        val c = CookingController(snap)
        val text = c.ingredientsSpeech()
        assertTrue(text.contains("Składniki dla 2 porcji"))
        assertTrue(text.contains("Jajko 120 gramów"))
        assertTrue(text.contains("Masło 10 gramów"))
        assertNotNull(c.currentStep)
    }
}
