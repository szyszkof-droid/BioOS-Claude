package com.bioos.domain.cooking

import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.domain.voice.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class CookingVoiceSessionTest {
    private val session = CookingVoiceSession()
    private val clip = AudioClip(ByteArray(32000) { (it * 7).toByte() }, 16000)
    private var allowed = true
    private var epoch = 0
    private val controller = CookingController(RecipeSnapshot("Test", 1, emptyList(), List(18) { "Krok" })) { 10L }
    private var busy = false
    private var error: String? = null
    private var status = ""
    private val actions = mutableListOf<CookingVoiceSession.Delivery>()
    private val results = mutableListOf<CompletableDeferred<SttResult>>()
    private val providers = mutableListOf<SttSource>()

    private fun begin(): CookingVoiceSession.Listen {
        val expected = epoch
        return session.listen { allowed && expected == epoch }
    }

    private fun CoroutineScope.submit(
        token: CookingVoiceSession.Listen,
        source: SttSource = SttSource.GEMINI,
        vocabulary: suspend () -> List<String> = { emptyList() }
    ) = launch(start = CoroutineStart.UNDISPATCHED) {
        val provider = object : SpeechToText {
            override val source = source
            override suspend fun transcribe(clip: AudioClip, vocabulary: List<String>): SttResult {
                providers += source
                val result = CompletableDeferred<SttResult>()
                results += result
                return result.await()
            }
        }
        val router = SttRouter(
            { VoiceSettings(sttSource = source, consentGiven = true) },
            { SttAvailability(true, true, true, true) },
            mapOf(source to provider), vocabulary, permitted = { token.current() }
        )
        token.processVoiceClip(
            router, clip, normalizeLevel = true, onBusy = { busy = it },
            onStatus = { status = it }, onError = { error = it },
            onConfigFailure = { session.stop() }, onAction = { actions += it }
        )
    }

    private fun late(a: SttResult, bFirst: Boolean = false) = runBlocking {
        controller.handle(CookingCommand.GoTo(12))
        val first = submit(begin())
        session.stop()
        val active = begin()
        val second = submit(active, SttSource.GROQ_WHISPER)
        controller.handle(CookingCommand.StartTimer(12.0))
        controller.handle(CookingCommand.StartTimer(3.0))
        val timers = controller.timers
        assertEquals(listOf(SttSource.GEMINI, SttSource.GROQ_WHISPER), providers)
        suspend fun finishB() {
            results.last().complete(SttResult.Ok("następny krok"))
            second.join()
            actions.single().deliver { action ->
                assertEquals(CookingVoiceAction.Next, action)
                controller.handle(CookingCommand.Next)
            }
            actions.clear()
        }
        if (bFirst) finishB()
        val priorStatus = status
        results.first().complete(a)
        first.join()
        assertTrue(active.current())
        assertNull(error)
        assertEquals(!bFirst, busy)
        assertEquals(priorStatus, status)
        assertTrue(actions.isEmpty())
        assertEquals(timers, controller.timers)
        assertEquals(if (bFirst) 13 else 12, controller.stepIndex + 1)
        if (!bFirst) finishB()
        assertEquals(13, controller.stepIndex + 1)
    }

    @Test fun previousFromOldSession() = late(SttResult.Ok("poprzedni krok"))
    @Test fun cancellationCannotTargetNewTimer() = late(SttResult.Ok("anuluj stoper"))
    @Test fun startFromOldSession() = late(SttResult.Ok("minutnik na pięć minut"))
    @Test fun closeFromOldSession() = late(SttResult.Ok("zamknij przepis"))
    @Test fun oldConfigurationErrorCannotStopNewCapture() = late(SttResult.Failed(SttFailure.CONFIG, "A"))
    @Test fun oldAuthFailureCannotStopNewCapture() = late(SttResult.Failed(SttFailure.AUTH, "A"))
    @Test fun oldEmptyResultCannotClearNewBusyState() = late(SttResult.Empty)
    @Test fun reverseOrder() = late(SttResult.Ok("cofnij krok"), true)

    @Test fun disabledBetweenRecognitionAndDispatch() = runBlocking {
        val job = submit(begin())
        results.single().complete(SttResult.Ok("anuluj stoper"))
        job.join()
        val pending = actions.single()
        session.stop()
        begin()
        pending.deliver { fail("old timer cancellation") }
        assertFalse(pending.current())
    }

    @Test fun delayedPermissionCheckAndLeavingRecipe() = runBlocking {
        val job = submit(begin())
        results.single().complete(SttResult.Ok("timer na 30 sekund"))
        job.join()
        val pending = actions.single()
        var checked = false
        pending.deliver { checked = true }
        assertTrue(checked)
        session.dispose()
        assertFalse(pending.current())
    }

    @Test fun oldSpeechCallbacksCannotResumeANewerReading() = runBlocking {
        val job = submit(begin())
        val first = session.reading()
        val second = session.reading()
        results.single().complete(SttResult.Ok("następny krok"))
        job.join()
        assertTrue(actions.isEmpty())
        assertFalse(session.finishReading(first))
        assertTrue(session.finishReading(second))
        val resumed = begin()
        assertFalse(session.finishReading(second))
        assertTrue(resumed.current())
        val last = session.reading()
        session.dispose()
        assertFalse(session.finishReading(last))
    }

    @Test fun newGrantDoesNotValidateAnOldResponse() = runBlocking {
        val token = begin()
        val job = submit(token)
        allowed = false
        assertFalse(token.current())
        epoch++
        allowed = true
        val current = begin()
        results.single().complete(SttResult.Ok("cofnij krok"))
        job.join()
        assertTrue(current.current())
        assertTrue(actions.isEmpty())
        assertNull(error)
    }

    @Test fun stopWhilePreparingVocabularyPreventsProviderInvocation() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val job = submit(begin()) { gate.await(); listOf("dom") }
        session.stop()
        gate.complete(Unit)
        job.join()
        assertTrue(providers.isEmpty())
        assertNull(error)
    }

    @Test fun twoIntentionalIdenticalCommandsDoNotCollapse() = runBlocking {
        val live = begin()
        val a = submit(live)
        val b = submit(live)
        assertEquals(1, results.size)
        results.first().complete(SttResult.Ok("dalej"))
        a.join()
        yield()
        assertEquals(2, results.size)
        results.last().complete(SttResult.Ok("dalej"))
        b.join()
        assertEquals(2, actions.size)
        repeat(2) {
            for (event in actions) event.deliver {
                assertEquals(CookingVoiceAction.Next, it)
                controller.handle(CookingCommand.Next)
            }
        }
        assertEquals(3, controller.stepIndex + 1)
    }

    @Test fun activeErrorAndNoResultRemainVisible() = runBlocking {
        val live = begin()
        val job = submit(live)
        results.single().complete(SttResult.Empty)
        job.join()
        assertTrue(status.contains("poprzedni krok"))
        assertTrue(live.current())
        val next = submit(live)
        results.last().complete(SttResult.Failed(SttFailure.CONFIG, "B"))
        next.join()
        assertEquals("B", error)
        assertFalse(live.current())
        assertFalse(busy)
    }
}
