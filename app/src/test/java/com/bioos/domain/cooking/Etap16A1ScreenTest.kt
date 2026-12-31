package com.bioos.domain.cooking

import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.domain.voice.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/**
 * Podajemy zdarzenia w kolejności AudioRecordCapture.loop do zwykłego nasłuchu.
 * Są to testy warstwy pod ekranem. Nie uruchamiają Compose ani usług sieciowych.
 * Zmiana ręczna odpowiada kliknięciu "Dalej" przy wyłączonym lektorze.
 */
class Etap16A1ScreenTest {
    private enum class Touch { NONE, DURING_STT, IN_QUEUE }

    private class Cook {
        val controller = CookingController(RecipeSnapshot(
            "Próba", 2, emptyList(), listOf("Obierz", "Pokrój", "Ugotuj", "Odcedź")
        )) { 0L }
        val scheduled = mutableListOf<Int>()
        val cancelled = mutableListOf<Int>()
        val timers = CookingTimerActions(controller, { scheduled.add(it.id) }, { cancelled.add(it) })
        val session = CookingVoiceSession()
        val listen = session.listen { true }
        var deliveries = 0

        fun speak(text: String, end: EndReason, touch: Touch = Touch.NONE) {
            runBlocking {
                val started = CompletableDeferred<Unit>()
                val allowResult = CompletableDeferred<Unit>()
                val queue = mutableListOf<CookingVoiceSession.Delivery>()
                val stt = object : SpeechToText {
                    override val source = SttSource.GROQ_WHISPER
                    override suspend fun transcribe(clip: AudioClip, vocabulary: List<String>): SttResult {
                        started.complete(Unit)
                        allowResult.await()
                        return SttResult.Ok(text)
                    }
                }
                val router = SttRouter(
                    { VoiceSettings(sttSource = stt.source, consentGiven = true) },
                    { SttAvailability(true, true, true, true) },
                    mapOf(stt.source to stt), permitted = { listen.current() }
                )
                val jobs = mutableListOf<kotlinx.coroutines.Job>()
                val send = listen.bindCapture(controller) { event, target ->
                    if (event is CaptureEvent.Segment) {
                        jobs += launch(start = CoroutineStart.UNDISPATCHED) {
                            listen.processVoiceClip(
                                router, event.clip, false, target,
                                onBusy = {}, onStatus = {}, onError = { fail(it) },
                                onConfigFailure = { fail("Konfiguracja atrapy STT") },
                                onAction = { queue += it }
                            )
                        }
                    }
                }
                val bytes = if (end == EndReason.MAX_LENGTH) 30 * 32000 else 32000
                send(CaptureEvent.SpeechStarted)
                send(CaptureEvent.Segment(AudioClip(ByteArray(bytes) { (it * 7).toByte() }, 16000)))
                send(CaptureEvent.SpeechEnded(end))
                if (touch == Touch.DURING_STT) {
                    assertTrue("Próba wymaga trwającego STT", started.isCompleted)
                    assertTrue(controller.handle(CookingCommand.Next).ok)
                }
                allowResult.complete(Unit)
                jobs.forEach { it.join() }
                if (touch == Touch.IN_QUEUE) {
                    assertEquals("Zlecenie ma czekać na ekran", 1, queue.size)
                    assertTrue(controller.handle(CookingCommand.Next).ok)
                }
                for (delivery in queue) delivery.deliver { action ->
                    deliveries++
                    when (action) {
                        CookingVoiceAction.CancelTimer -> timers.cancel(delivery)
                        is CookingVoiceAction.StartTimer -> timers.start(action.minutes)
                        else -> controller.navigate(action, false)
                    }
                    Unit
                }
            }
        }
    }

    @Test fun ordinaryEndCancelsOnlyTheLastAlarm() {
        val c = Cook()
        val a = requireNotNull(c.timers.start(12.0).timer)
        val b = requireNotNull(c.timers.start(5.0).timer)
        c.speak("anuluj stoper", EndReason.SILENCE)
        assertEquals(listOf(a), c.controller.timers)
        assertEquals(listOf(b.id), c.cancelled)
    }

    @Test fun truncatedEndMustNotCancel() {
        val c = Cook()
        c.timers.start(12.0)
        c.timers.start(5.0)
        val before = c.controller.timers
        assertEquals(2, before.size)
        c.speak("anuluj stoper", EndReason.MAX_LENGTH)
        assertEquals(before, c.controller.timers)
        assertTrue(c.cancelled.isEmpty())
    }

    @Test fun truncatedEndMustNotStart() {
        val c = Cook()
        c.speak("minutnik 5 minut", EndReason.MAX_LENGTH)
        assertTrue(c.scheduled.isEmpty())
        assertTrue(c.controller.timers.isEmpty())
    }

    @Test fun truncatedEndMustNotAdvanceAndNewSpeechStillWorks() {
        val c = Cook()
        c.speak("następny krok", EndReason.MAX_LENGTH)
        assertEquals(0, c.controller.stepIndex)
        c.speak("następny krok", EndReason.SILENCE)
        assertEquals(1, c.controller.stepIndex)
    }

    @Test fun touchWhileRecognitionRunsMustNotSkipStepTwo() {
        val c = Cook()
        c.speak("dalej", EndReason.SILENCE, Touch.DURING_STT)
        assertEquals(1, c.controller.stepIndex)
    }

    @Test fun touchWhileDeliveryWaitsMustNotSkipStepTwo() {
        val c = Cook()
        c.speak("następny krok", EndReason.SILENCE, Touch.IN_QUEUE)
        assertEquals(1, c.controller.stepIndex)
    }

    @Test fun twoNewCommandsDoAdvanceTwice() {
        val c = Cook()
        c.speak("dalej", EndReason.SILENCE)
        c.speak("dalej", EndReason.SILENCE)
        assertEquals(2, c.controller.stepIndex)
        assertEquals(2, c.deliveries)
    }
}
