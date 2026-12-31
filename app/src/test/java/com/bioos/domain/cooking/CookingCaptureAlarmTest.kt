package com.bioos.domain.cooking

import android.app.AlarmManager
import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.domain.voice.*
import com.bioos.reminder.CookingTimers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [34])
class CookingCaptureAlarmTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val origin = System.currentTimeMillis()
    private var now = 0L
    private val recipe = RecipeSnapshot("Próba", 2, emptyList(), listOf("Gotuj"))
    private val controller = CookingController(recipe) { origin + now }
    private val actions = CookingTimers.forRecipe(context, 8000, controller)
    private val listen = CookingVoiceSession().listen { true }
    private var words = "anuluj stoper"
    private var calls = 0
    private val stt = object : SpeechToText {
        override val source = SttSource.GROQ_WHISPER
        override suspend fun transcribe(clip: AudioClip, vocabulary: List<String>) = SttResult.Ok(words).also { calls++ }
    }
    private val router = SttRouter(
        { VoiceSettings(sttSource = stt.source, consentGiven = true) },
        { SttAvailability(true, true, true, true) },
        mapOf(stt.source to stt), permitted = { listen.current() }
    )
    private val deliveries = mutableListOf<CookingVoiceSession.Delivery>()
    private val capture = listen.bindCapture(controller) { event, target ->
        if (event is CaptureEvent.Segment) runBlocking {
            listen.processVoiceClip(router, event.clip, false, target, onBusy = {},
                onStatus = { fail(it) }, onError = { fail(it) }, onConfigFailure = { fail() },
                onAction = { deliveries += it })
        }
    }

    private fun assertDeadlines(vararg ms: Long) {
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        assertEquals(ms.toList(), alarms.scheduledAlarms.map { it.triggerAtMs - origin }.filter { it > now }.sorted())
        assertEquals(ms.toList(), controller.timers.map { it.startedAtMs + it.durationMs - origin }.sorted())
    }

    private fun startPair() {
        assertTrue(actions.start(12.0).scheduled)
        assertTrue(actions.start(0.5).scheduled)
        assertDeadlines(30_000, 720_000)
        now = 29_500L
        capture(CaptureEvent.SpeechStarted)
    }

    private fun segment() {
        capture(CaptureEvent.Segment(AudioClip(ByteArray(32000) { (it * 7).toByte() }, 16000)))
        capture(CaptureEvent.SpeechEnded(EndReason.SILENCE))
    }

    private fun cancellations(): Int {
        val delivery = deliveries.single()
        var count = 0
        repeat(2) { delivery.deliver { if (actions.cancel(delivery)?.ok == true) count++ } }
        return count
    }

    @Test fun expiredDuringSpeechKeepsAndroidAlarmAndDeadline() {
        startPair()
        val (a, b) = controller.timers
        now = 30_100
        assertEquals(listOf(b), controller.collectFinished())
        segment()
        assertEquals(0, cancellations())
        assertEquals(a, controller.timers.single())
        assertEquals(689_900L, a.remainingMs(origin + now))
        assertDeadlines(720_000)
    }

    @Test fun stableListCancelsLastOnlyOnce() {
        startPair()
        segment()
        assertEquals(1, cancellations())
        assertDeadlines(720_000)
    }

    @Test fun newAlarmWhileSpeakingIsNotTheTarget() {
        startPair()
        assertTrue(actions.start(2.0).scheduled)
        segment()
        assertEquals(0, cancellations())
        assertDeadlines(30_000, 149_500, 720_000)
    }

    @Test fun manualCancellationBeforeDeliveryCannotRetarget() {
        startPair()
        segment()
        val b = controller.timers.last()
        CookingTimers.cancel(context, 8000 + b.id)
        assertTrue(controller.handle(CookingCommand.CancelTimer(b.id)).ok)
        assertEquals(0, cancellations())
        assertDeadlines(720_000)
    }

    @Test fun pluralRetainsBothAlarms() {
        startPair()
        words = "anuluj timery"
        segment()
        assertEquals(0, cancellations())
        assertDeadlines(30_000, 720_000)
    }

    @Test fun truncatedSpeechCannotCancelEvenWithAnImmediateRecognizer() {
        startPair()
        capture(CaptureEvent.Segment(AudioClip(ByteArray(32000) { (it * 7).toByte() }, 16000)))
        capture(CaptureEvent.SpeechEnded(EndReason.MAX_LENGTH))
        deliveries.forEach { delivery -> delivery.deliver { actions.cancel(delivery) } }
        assertDeadlines(30_000, 720_000)
        assertTrue(deliveries.isEmpty())
        assertEquals(0, calls)
        capture(CaptureEvent.SpeechStarted)
        segment()
        assertEquals(1, calls)
        assertEquals(1, cancellations())
        assertDeadlines(720_000)
    }
}
