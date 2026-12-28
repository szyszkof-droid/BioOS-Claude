package com.bioos.audit

import com.bioos.domain.voice.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceQueueDecisionTest {
    private class Files(n: Int) : ClipQueueStore {
        val clips = (1..n).map { StoredClip(it.toLong(), VoiceEngineTest.loud(500)) }.toMutableList()
        var denyClaim = false
        var denyDelete = false
        override fun save(id: Long, clip: AudioClip, conversationId: Long?) = error("No new recording")
        override fun loadAll() = clips.toList()
        override fun purgeStale(maxAgeMs: Long) = 0
        override fun claim(id: Long, conversationId: Long?) {
            if (denyClaim) throw IOException("claim")
            super.claim(id, conversationId)
        }
        override fun delete(id: Long, conversationId: Long?) {
            if (denyDelete) throw IOException("delete")
            clips.removeAll { it.id == id }
        }
    }

    private class Sample(val files: Files, val scope: TestScope) {
        var requests = 0
        val heard = mutableListOf<String>()
        val stt = object : SpeechToText {
            override val source = SttSource.GEMINI
            override suspend fun transcribe(clip: AudioClip, vocabulary: List<String>): SttResult {
                requests++
                return SttResult.Ok("trzy pomidory")
            }
        }
        val engine = PushToTalkEngine(
            scope,
            object : MicCapture {
                override fun start(vad: VadParams, source: CaptureSource, continuous: Boolean, onEvent: (CaptureEvent) -> Unit) =
                    error("No microphone in this test")
                override fun stop() = Unit
                override fun takeClip(): AudioClip? = null
                override fun stopAndTake(): AudioClip? = null
            },
            object : SpeechOutput {
                override fun speak(text: String, onStart: () -> Unit, onDone: () -> Unit) = error("Unexpected speech")
                override fun stop() = Unit
            },
            object : Haptics { override fun tick() = Unit },
            SttRouter({ VoiceSettings() }, { SttAvailability(true, true, false, false) }, mapOf(stt.source to stt)),
            object : VoiceBrainPort {
                override suspend fun handle(transcript: String): BrainReply {
                    heard += transcript
                    return BrainReply("OK")
                }
            },
            { VoiceSettings() }, { scope.currentTime }, queueStore = files
        )
        val state get() = engine.state.value
        fun discard() {
            engine.onDiscardQueued()
            scope.runCurrent()
        }
    }

    @Test fun noRetryPromptAfterDiscardingTheLastItem() = runTest {
        val r = Sample(Files(1), this)
        assertTrue(r.state.queue.needsDecision)
        r.discard()
        assertEquals(0, r.state.queue.count)
        assertFalse(r.state.notice?.text.orEmpty().contains("Ponów", true))
    }

    @Test fun twoPendingClipsDoNotLeaveAnObsoleteCount() = runTest {
        val r = Sample(Files(2), this)
        r.discard()
        assertEquals(1, r.state.queue.count)
        assertTrue(r.state.queue.needsDecision)
        assertFalse(r.state.notice?.text.orEmpty().contains("2 nieprzetworzonych"))
    }

    @Test fun delayedRemovalDoesNotOfferToSendConsumedClip() = runTest {
        val files = Files(1).apply { denyDelete = true }
        val r = Sample(files, this)
        r.discard()
        assertEquals(0, Sample(files, this).state.queue.count)
        assertFalse(r.state.notice?.text.orEmpty().contains("Usuń nagranie", true))
    }

    @Test fun secondTapBeforeRecomposeMustNotDiscardTheNextClip() = runTest {
        val r = Sample(Files(2), this)
        repeat(2) { r.engine.onDiscardQueued() }
        runCurrent()
        assertEquals(listOf(2L), r.files.clips.map { it.id })
        assertEquals(0, r.requests)
    }

    @Test fun nextClipRequiresAnotherDecision() = runTest {
        val r = Sample(Files(2), this)
        r.discard()
        advanceTimeBy(300_000)
        assertTrue(r.state.queue.needsDecision)
        assertEquals(0, r.requests)
        assertEquals(listOf(2L), r.files.clips.map { it.id })
    }

    @Test fun failedClaimAndDeleteShowErrorAndDoNotSend() = runTest {
        val r = Sample(Files(1).apply { denyDelete = true; denyClaim = true }, this)
        r.discard()
        assertTrue(r.state.notice?.isError == true)
        assertEquals(0, r.requests)
        assertEquals(1, r.files.clips.size)
    }

    @Test fun explicitRetryAfterDiscardSendsOnlyTheRemainingClip() = runTest {
        val r = Sample(Files(2), this)
        r.discard()
        r.engine.onRetryQueued()
        runCurrent()
        assertEquals(1, r.requests)
        assertEquals(listOf("trzy pomidory"), r.heard)
        assertTrue(r.files.clips.isEmpty())
        assertEquals(0, r.state.queue.count)
    }
}
