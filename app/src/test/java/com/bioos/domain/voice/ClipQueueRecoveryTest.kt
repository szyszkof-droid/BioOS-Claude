package com.bioos.domain.voice

import com.bioos.data.voice.ClipQueueFiles
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ClipQueueRecoveryTest {
    @get:Rule val folder = TemporaryFolder()

    private object SilentMic : MicCapture {
        override fun start(vad: VadParams, source: CaptureSource, continuous: Boolean, onEvent: (CaptureEvent) -> Unit): AudioLossReason? = null
        override fun stop() = Unit
        override fun takeClip(): AudioClip? = null
        override fun stopAndTake(): AudioClip? = null
    }

    private fun recovery(stale: Boolean) = runTest {
        val dir = folder.newFolder()
        val files = ClipQueueFiles(dir)
        val clip = VoiceEngineTest.loud(1200)
        files.save(10L, clip, 6L)
        files.save(10L, clip, 7L)
        if (stale) {
            val a = dir.listFiles()!!.single { it.name.endsWith("_6.wav") }
            assertTrue(a.setLastModified(System.currentTimeMillis() - 25 * 3600000L))
        }
        val handled = mutableListOf<String>()
        val port = object : VoiceBrainPort {
            override val conversationId = 6L
            override suspend fun handle(transcript: String): BrainReply {
                handled += transcript
                return BrainReply("OK")
            }
            override suspend fun undo(refs: List<AddedRef>) = 0
        }
        var stt = 0
        repeat(2) {
            val storage = object : ClipQueueStore by ClipQueueFiles(dir) {
                override fun delete(id: Long, conversationId: Long?) { throw java.io.IOException("test") }
                override fun purgeStale(maxAgeMs: Long) = 0
            }
            val session = KitchenSession(this, SilentMic, { stt++; SttResult.Ok("50 g ryżu") }, port,
                object : Haptics { override fun tick() = Unit }, { VadParams() to CaptureSource.MIC },
                { SessionConfig() }, { 0L }, store = storage, knownProduct = { { true } })
            session.start()
            runCurrent()
            assertFalse(session.state.value.busy)
            if (it == 0) assertNotNull(session.state.value.notice)
            session.stop()
            runCurrent()
        }
        assertEquals(if (stale) 0 else 1, stt)
        assertEquals(stt, handled.size)
        assertTrue(ClipQueueFiles(dir).loadAll().any { it.id == 10L && it.conversationId == 7L })
    }

    @Test fun failedDeleteCannotReplayAfterFileStoreRecreation() = recovery(stale = false)
    @Test fun staleRecordingSurvivingPurgeNeverReachesStt() = recovery(stale = true)
}
