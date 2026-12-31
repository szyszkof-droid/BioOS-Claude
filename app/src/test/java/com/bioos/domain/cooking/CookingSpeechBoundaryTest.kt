package com.bioos.domain.cooking

import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.domain.voice.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class CookingSpeechBoundaryTest {
    private class Input(scope: CoroutineScope, val session: CookingVoiceSession = CookingVoiceSession()) {
        val controller = CookingController(RecipeSnapshot("Zupa", 2, emptyList(), listOf("A", "B", "C", "D"))) { 0 }
        val cancelled = mutableListOf<Int>()
        val timers = CookingTimerActions(controller, { true }, { cancelled.add(it) })
        var permission = true
        val listen = session.listen { permission }
        val requests = mutableListOf<String>()
        val pending = mutableListOf<CookingVoiceSession.Delivery>()
        val performed = mutableListOf<CookingVoiceAction>()
        val jobs = mutableListOf<Job>()
        val release = CompletableDeferred<Unit>()
        var words = "dalej"
        var automatic = true
        private val provider = object : SpeechToText {
            override val source = SttSource.GROQ_WHISPER
            override suspend fun transcribe(clip: AudioClip, vocabulary: List<String>): SttResult {
                val text = words
                requests += text
                release.await()
                return SttResult.Ok(text)
            }
        }
        private val router = SttRouter(
            { VoiceSettings(sttSource = provider.source, consentGiven = true) },
            { SttAvailability(true, true, true, true) }, mapOf(provider.source to provider),
            permitted = { listen.current() }
        )
        val send = listen.bindCapture(controller) { event, origin ->
            if (event is CaptureEvent.Segment) jobs += scope.launch(start = CoroutineStart.UNDISPATCHED) {
                listen.processVoiceClip(router, event.clip, false, origin, onBusy = {}, onStatus = {},
                    onError = { fail(it) }, onConfigFailure = { fail() }, onAction = {
                        if (automatic) apply(it) else pending += it
                    })
            }
        }

        fun apply(delivery: CookingVoiceSession.Delivery) {
            delivery.deliver { command ->
                performed += command
                when (command) {
                    CookingVoiceAction.CancelTimer -> timers.cancel(delivery)
                    is CookingVoiceAction.StartTimer -> timers.start(command.minutes)
                    else -> controller.navigate(command, false)
                }
                Unit
            }
        }

        fun begin() = send(CaptureEvent.SpeechStarted)
        fun segment() = send(CaptureEvent.Segment(AudioClip(ByteArray(32000) { (it * 7).toByte() }, 16000)))
        fun end(reason: EndReason = EndReason.SILENCE) = send(CaptureEvent.SpeechEnded(reason))
        fun utter() { begin(); segment(); end() }
        suspend fun complete() { release.complete(Unit); jobs.joinAll() }
    }

    private fun truncatedCancel(fast: Boolean) = runBlocking {
        val c = Input(this)
        c.words = "anuluj stoper"
        val a = requireNotNull(c.timers.start(12.0).timer)
        val b = requireNotNull(c.timers.start(0.5).timer)
        if (fast) c.release.complete(Unit)
        c.begin()
        c.segment()
        val beforeEnd = c.cancelled.toList()
        c.end(EndReason.MAX_LENGTH)
        c.complete()
        val evidence = "beforeEnd=$beforeEnd after=${c.cancelled} STT=${c.requests.size}"
        assertEquals(evidence, listOf(a, b), c.controller.timers)
        assertTrue(evidence, c.cancelled.isEmpty())
        assertTrue(evidence, c.requests.isEmpty())
    }

    @Test fun fastEngineCannotCancelBeforeCutoff() = truncatedCancel(true)
    @Test fun lateEngineCannotCancelAfterCutoff() = truncatedCancel(false)

    @Test fun truncatedCloseAndMissingEndDoNotLeakIntoNextUtterance() = runBlocking {
        val c = Input(this)
        c.release.complete(Unit)
        c.words = "zakończ gotowanie"
        c.begin(); c.segment(); c.end(EndReason.MAX_LENGTH)
        c.begin(); c.segment()
        c.words = "dalej"
        c.utter()
        assertEquals(listOf("dalej"), c.requests)
        assertEquals(listOf(CookingVoiceAction.Next), c.performed)
        assertEquals(1, c.controller.stepIndex)
    }

    @Test fun lostMicBeforeTheEndpointDiscardsTheClip() = runBlocking {
        val c = Input(this)
        c.begin(); c.segment()
        c.send(CaptureEvent.Lost(AudioLossReason.MIC_TAKEN))
        c.end()
        c.complete()
        assertTrue(c.requests.isEmpty())
        assertTrue(c.performed.isEmpty())
    }

    @Test fun sttResultAfterBackAndForthIsObsolete() = runBlocking {
        val c = Input(this)
        c.utter()
        assertEquals(listOf("dalej"), c.requests)
        assertTrue(c.controller.handle(CookingCommand.Next).ok)
        assertTrue(c.controller.handle(CookingCommand.Previous).ok)
        c.complete()
        assertEquals(0, c.controller.stepIndex)
        assertTrue(c.performed.isEmpty())
        c.utter()
        assertEquals(1, c.controller.stepIndex)
    }

    @Test fun touchBeforeSegmentAlsoInvalidatesReverseMovement() = runBlocking {
        val c = Input(this)
        c.release.complete(Unit)
        c.words = "poprzedni krok"
        c.controller.handle(CookingCommand.GoTo(4))
        c.begin()
        c.controller.handle(CookingCommand.Previous)
        c.segment(); c.end()
        assertEquals(2, c.controller.stepIndex)
        assertTrue(c.performed.isEmpty())
    }

    @Test fun endOnlyOnceWithTwoRealRequestsInFlight() = runBlocking {
        val c = Input(this)
        c.utter(); c.end()
        c.utter()
        c.complete()
        assertEquals(listOf("dalej", "dalej"), c.requests)
        assertEquals(2, c.performed.size)
        assertEquals(2, c.controller.stepIndex)
    }

    @Test fun readerOrReplacedListenerCannotApplyOldSpeech() = runBlocking {
        for (reader in listOf(true, false)) {
            val c = Input(this)
            c.utter()
            if (reader) {
                val id = c.session.reading()
                assertTrue(c.session.finishReading(id))
            }
            c.session.listen { true }
            c.complete()
            assertTrue(c.performed.isEmpty())
            assertEquals(0, c.controller.stepIndex)
        }
    }

    @Test fun denialWhileWaitingDoesNotResumeAnAlarmOrNavigation() = runBlocking {
        val c = Input(this)
        c.words = "ustaw minutnik na 2 minuty"
        c.utter()
        c.permission = false
        c.complete()
        assertTrue(c.performed.isEmpty())
        assertTrue(c.controller.timers.isEmpty())
    }

    @Test fun queuedTouchChangesViewEvenWhenStepNumberIsTheSame() = runBlocking {
        for (returnToStep in listOf(false, true)) {
            val c = Input(this)
            c.automatic = false
            c.release.complete(Unit)
            c.utter()
            val old = c.pending.single()
            c.controller.showIngredients(true)
            if (returnToStep) c.controller.showIngredients(false)
            repeat(2) { c.apply(old) }
            assertTrue(c.performed.isEmpty())
            assertEquals(!returnToStep, c.controller.showingIngredients)
            assertEquals(0, c.controller.stepIndex)
        }
    }

    @Test fun noSynthesisOrReaderDoesNotAllowStaleSpeech() = runBlocking {
        for (available in listOf(false, true)) {
            val c = Input(this)
            c.automatic = false
            c.release.complete(Unit)
            c.utter()
            val old = c.pending.single()
            c.controller.handle(CookingCommand.Next)
            if (available) c.session.reading()
            c.apply(old)
            assertTrue(c.performed.isEmpty())
            assertEquals(1, c.controller.stepIndex)
            assertEquals(!available, c.listen.current())
        }
    }

    @Test fun losingCaptureRejectsAlreadyRecognizedAction() = runBlocking {
        val c = Input(this)
        c.automatic = false
        c.release.complete(Unit)
        c.utter()
        val delivery = c.pending.single()
        c.send(CaptureEvent.Lost(AudioLossReason.MIC_TAKEN))
        c.apply(delivery)
        assertTrue(c.performed.isEmpty())
        assertFalse(c.listen.current())
    }

    @Test fun extraSegmentsAndStaleEndCannotSubmitSpeech() = runBlocking {
        val c = Input(this)
        c.release.complete(Unit)
        c.segment(); c.end()
        c.begin(); c.segment(); c.segment(); c.end()
        c.begin(); c.end()
        assertTrue(c.requests.isEmpty())
        c.utter()
        assertEquals(1, c.requests.size)
        assertEquals(1, c.controller.stepIndex)
    }
}
