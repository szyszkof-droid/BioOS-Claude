package com.bioos.domain.cooking

import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.domain.voice.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class CookingTimerCaptureTest {
    private var now = 0L
    private val recipe = RecipeSnapshot("Przepis", 1, emptyList(), listOf("Gotuj"))
    private val controller = CookingController(recipe) { now }
    private val session = CookingVoiceSession()
    private var epoch = 0
    private fun begin(): CookingVoiceSession.Listen {
        val grant = epoch
        return session.listen { grant == epoch }
    }
    private var listen = begin()
    private val cancelled = mutableListOf<Int>()
    private val pending = mutableListOf<CookingVoiceSession.Delivery>()
    private val replies = mutableListOf<CompletableDeferred<SttResult>>()
    private val provider = object : SpeechToText {
        override val source = SttSource.GROQ_WHISPER
        override suspend fun transcribe(clip: AudioClip, vocabulary: List<String>): SttResult {
            val reply = CompletableDeferred<SttResult>()
            replies += reply
            return reply.await()
        }
    }

    private fun timer(minutes: Double): CookingTimer {
        assertTrue(controller.handle(CookingCommand.StartTimer(minutes)).ok)
        return controller.timers.last()
    }

    private fun cancel(timer: CookingTimer) {
        cancelled += timer.id
        assertTrue(controller.handle(CookingCommand.CancelTimer(timer.id)).ok)
    }

    private fun start() {
        listen.captureSpeech(CaptureEvent.SpeechStarted, controller)
    }

    private fun CoroutineScope.segment(token: CookingVoiceSession.Listen = listen): Job {
        val event = CaptureEvent.Segment(AudioClip(ByteArray(32000) { (it * 7).toByte() }, 16000))
        val target = token.captureSpeech(event, controller)
        token.captureSpeech(CaptureEvent.SpeechEnded(EndReason.SILENCE), controller)
        val router = SttRouter(
            { VoiceSettings(sttSource = provider.source, consentGiven = true) },
            { SttAvailability(true, true, true, true) },
            mapOf(provider.source to provider), permitted = { token.current() }
        )
        return launch(start = CoroutineStart.UNDISPATCHED) {
            token.processVoiceClip(
                router, event.clip, normalizeLevel = false, speech = target,
                onBusy = {}, onStatus = { fail(it) }, onError = { fail(it) },
                onConfigFailure = { fail() }, onAction = { pending += it }
            )
        }
    }

    private suspend fun answer(job: Job, text: String = "anuluj stoper") {
        assertTrue(replies.first { !it.isCompleted }.complete(SttResult.Ok(text)))
        job.join()
    }

    private fun dispatch(expected: CookingVoiceAction = CookingVoiceAction.CancelTimer) {
        val delivery = pending.removeAt(0)
        var calls = 0
        repeat(2) {
            delivery.deliver { action ->
                calls++
                assertSame(expected, action)
                delivery.cancellationTarget(controller)?.let(::cancel)
            }
        }
        assertEquals(1, calls)
    }

    private fun verify(timers: List<CookingTimer>, vararg removed: CookingTimer) {
        assertEquals(timers, controller.timers)
        assertEquals(removed.map { it.id }, cancelled)
    }

    @Test fun expiryBetweenSpeechStartAndEndpointKeepsFirstDeadline() = runBlocking {
        val a = timer(12.0)
        val b = timer(0.5)
        now = 29_500
        start()
        now = 30_100
        assertEquals(listOf(b), controller.collectFinished())
        answer(segment())
        dispatch()
        verify(listOf(a))
        assertEquals(689_900L, controller.timers.single().remainingMs(now))
    }

    @Test fun touchRemovesLastDuringSpeech() = runBlocking {
        val a = timer(12.0)
        val b = timer(0.5)
        start()
        cancel(b)
        answer(segment())
        dispatch()
        verify(listOf(a), b)
    }

    @Test fun newTimerCannotBecomeTarget() = runBlocking {
        val a = timer(12.0)
        val b = timer(0.5)
        start()
        val c = timer(7.0)
        answer(segment())
        dispatch()
        verify(listOf(a, b, c))
    }

    @Test fun noTimerWhenSpeechStarts() = runBlocking {
        start()
        val a = timer(12.0)
        answer(segment())
        dispatch()
        verify(listOf(a))
    }

    @Test fun sameIdAfterRestoreIsNotTheOriginalTarget() = runBlocking {
        val a = timer(12.0)
        start()
        val restored = a.copy(startedAtMs = 5_000)
        controller.restore(0, 1, listOf(restored))
        answer(segment())
        dispatch()
        verify(listOf(restored))
    }

    @Test fun expiryDuringTranscriptionWithoutCollection() = runBlocking {
        val a = timer(12.0)
        val b = timer(0.5)
        start()
        val job = segment()
        now = 30_000
        answer(job)
        dispatch()
        verify(listOf(a, b))
        assertEquals(listOf(b), controller.collectFinished())
    }

    @Test fun transientChangeAfterRecognitionInvalidatesTarget() = runBlocking {
        val a = timer(12.0)
        start()
        answer(segment())
        val b = timer(7.0)
        cancel(b)
        dispatch()
        verify(listOf(a), b)
    }

    @Test fun emptyTickAndLevelDoNotCancelTheBinding() = runBlocking {
        val a = timer(12.0)
        val b = timer(0.5)
        start()
        now = 1_000
        listen.captureSpeech(CaptureEvent.Level(0.5f), controller)
        assertTrue(controller.collectFinished().isEmpty())
        answer(segment(), "anuluj stopper")
        dispatch()
        verify(listOf(a), b)
        answer(segment())
        dispatch()
        verify(listOf(a), b)
    }

    @Test fun missingAndInterruptedStartsNeverPickAtEndpoint() = runBlocking {
        val a = timer(12.0)
        answer(segment())
        dispatch()
        verify(listOf(a))
        for (event in listOf(
            CaptureEvent.SpeechStarted, CaptureEvent.SpeechEnded(EndReason.MAX_LENGTH),
            CaptureEvent.NoSpeech(-60.0, -36.0, -70.0), CaptureEvent.Ready,
            CaptureEvent.Lost(AudioLossReason.MIC_TAKEN)
        )) {
            start()
            listen.captureSpeech(event, controller)
            answer(segment())
            dispatch()
            verify(listOf(a))
        }
    }

    @Test fun queuedUtterancesCarryIndependentTargets() = runBlocking {
        val a = timer(12.0)
        start()
        val first = segment()
        val b = timer(0.5)
        start()
        val second = segment()
        assertEquals(1, replies.size)
        answer(first)
        dispatch()
        verify(listOf(a, b))
        yield()
        assertEquals(2, replies.size)
        answer(second)
        dispatch()
        verify(listOf(a), b)
    }

    @Test fun stopAndRestartCannotTransferSpeechStartOrOldSegment() = runBlocking {
        val a = timer(12.0)
        val old = listen
        start()
        session.stop()
        listen = begin()
        answer(segment())
        dispatch()
        verify(listOf(a))
        start()
        segment(old).join()
        assertEquals(1, replies.size)
        answer(segment())
        dispatch()
        verify(emptyList(), a)
    }

    @Test fun readingBreaksTheBinding() = runBlocking {
        val a = timer(12.0)
        start()
        val job = segment()
        val reading = session.reading()
        assertTrue(session.finishReading(reading))
        listen = begin()
        answer(job)
        assertTrue(pending.isEmpty())
        answer(segment())
        dispatch()
        verify(listOf(a))
    }

    @Test fun newConsentDoesNotRevivePendingCancellation() = runBlocking {
        val a = timer(12.0)
        start()
        answer(segment())
        epoch++
        pending.single().deliver { fail("old consent") }
        verify(listOf(a))
    }

    @Test fun reopeningSameRecipeWithSameTimerIdsIsIndependent() = runBlocking {
        val a = timer(12.0)
        start()
        answer(segment())
        val old = pending.single()
        session.dispose()
        val reopened = CookingController(recipe) { now }
        reopened.restore(0, 1, controller.timers)
        val fresh = CookingVoiceSession().listen { true }
        assertTrue(fresh.current())
        old.deliver { fail("old recipe") }
        assertNull(old.cancellationTarget(reopened))
        assertEquals(listOf(a), reopened.timers)
        verify(listOf(a))
    }

    @Test fun pluralCannotCancelEvenWithValidSpeechStartAndStableList() = runBlocking {
        for (count in 0..2) {
            if (count > 0) timer(3.0 + count)
            val before = controller.timers
            for (words in listOf("anuluj timery", "wyłącz stopery", "anuluj minutniki", "anuluj wszystkie minutniki")) {
                start()
                answer(segment(), words)
                dispatch(CookingVoiceAction.ChooseTimer)
                verify(before)
            }
        }
        start()
        answer(segment())
        val (a, b) = controller.timers
        dispatch()
        verify(listOf(a), b)
    }
}
