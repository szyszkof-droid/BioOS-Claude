package com.bioos.audit

import android.app.Application
import com.bioos.data.voice.ClipQueueFiles
import com.bioos.data.voice.VoiceSettingsStore
import com.bioos.domain.voice.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34])
class VoicePermissionLifecycleTest {
    private val app get()=RuntimeEnvironment.getApplication()
    private val voice by lazy { VoiceSettingsStore(app) }
    private val clip by lazy { VoiceEngineTest.loud(800) }
    private val single by lazy { ClipQueueFiles(app) }
    private val session by lazy { ClipQueueFiles(File(app.cacheDir,"session_segments")) }

    private fun consent() {
        voice.modify { it.copy(consentGiven=true) }
        assertTrue(VoiceSettingsStore(app).state.value.consentGiven)
    }
    private fun revoke() {
        voice.modify { it.copy(consentGiven=false) }
        assertFalse(VoiceSettingsStore(app).state.value.consentGiven)
    }
    private fun stored(name:String)=File(app.cacheDir,name).listFiles().orEmpty().filter {
        it.extension in listOf("wav","claimed","done","tmp")
    }.map { it.name }

    @Test fun previousGrantCannotSaveAfterPermissionRestored() {
        consent()
        val old = voice.forSession(single, voice.epoch)
        old.save(11, clip, 5)
        revoke()
        consent()
        assertTrue(runCatching { old.save(12, clip, 5) }.isFailure)
        voice.forSession(single, voice.epoch).save(13, clip, 5)
        assertEquals(13L, single.loadAll().single().id)
    }

    private fun route(
        revokeBeforeCall: Boolean = false,
        revokeBeforeReturn: Boolean = false,
        otherProviderOnly: Boolean = false,
        expectedCalls: Int = 0
    ) = kotlinx.coroutines.runBlocking {
        voice.modify { it.copy(sttSource = SttSource.GEMINI) }
        consent()
        val epoch = voice.epoch
        var calls = 0
        val endpoints = SttSource.entries.associateWith { provider ->
            object : SpeechToText {
                override val source = provider
                override suspend fun transcribe(clip: AudioClip, vocabulary: List<String>): SttResult {
                    calls++
                    if (revokeBeforeReturn) revoke()
                    return SttResult.Ok("dwa jabłka")
                }
            }
        }
        val router = SttRouter(
            settings = { voice.state.value },
            availability = { SttAvailability(!otherProviderOnly, true, true, true) },
            sources = endpoints,
            vocabulary = {
                if (revokeBeforeCall) { revoke(); consent() }
                listOf("jabłka")
            },
            permitted = { voice.permits(it, epoch) }
        )
        val result = router.transcribe(clip)
        assertEquals(expectedCalls, calls)
        assertTrue(result.result is SttResult.Failed)
        assertNull(result.source)
    }

    @Test fun cannotSwitchProviderImplicitly() = route(otherProviderOnly = true)
    @Test fun withdrawalDuringCatalogLookupPreventsSending() = route(revokeBeforeCall = true)
    @Test fun withdrawalDuringRecognitionDropsText() = route(revokeBeforeReturn = true, expectedCalls = 1)

    @Test fun permissionAfterFailedPurgeRequiresCleanRestart() {
        consent()
        val inaccessible = File(app.cacheDir, "session_segments")
        assertTrue(inaccessible.createNewFile())
        revoke()
        voice.modify { it.copy(consentGiven = true) }
        assertFalse(voice.state.value.consentGiven)
        assertTrue(inaccessible.delete())
        val restarted = VoiceSettingsStore(app)
        assertFalse(restarted.state.value.consentGiven)
        restarted.modify { it.copy(consentGiven = true) }
        assertTrue(restarted.state.value.consentGiven)
    }

    @Test fun queuedSpeechCannotSurviveRevocationAndNewConsent() {
        consent()
        single.save(3,clip,61L)
        single.save(4,clip,62L)
        assertEquals(2,single.loadAll().size)
        revoke()
        consent()
        assertTrue(ClipQueueFiles(app).loadAll().isEmpty())
    }

    @Test fun speechFromPreviousSessionHasNoPermissionAfterRevocation() {
        consent()
        session.save(31,clip,161L)
        assertEquals(161L,session.loadAll().single().conversationId)
        revoke()
        assertTrue(stored("session_segments").isEmpty())
    }

    @Test fun revocationIncludesTemporaryAndClaimedAudio() {
        consent()
        for (clips in listOf(single,session)) {
            clips.save(5,clip,7L)
            clips.claim(5,7L)
            clips.save(6,clip,7L)
            clips.markConsumed(6,7L)
        }
        for (dir in listOf("session_segments","voice_queue")) {
            File(app.cacheDir,"$dir/0000000007_7.tmp").writeBytes(clip.pcm)
            assertEquals(3,stored(dir).size)
        }
        revoke()
        assertEquals(emptyList<String>(),stored("voice_queue")+stored("session_segments"))
    }

    @Test fun permissionForOneProviderCannotFollowAChangeOfProvider() {
        voice.modify { it.copy(sttSource=SttSource.GEMINI) }
        consent()
        voice.modify { it.copy(sttSource=SttSource.GROQ_WHISPER) }
        assertFalse(voice.state.value.consentGiven)
        assertFalse(VoiceSettingsStore(app).state.value.consentGiven)
    }

    @Test fun adjustingSilenceRetainsBothQueuesAndPermission() {
        consent()
        session.save(4,clip,9L)
        single.save(4,clip,9L)
        voice.modify { it.copy(silenceMs=1300) }
        assertTrue(VoiceSettingsStore(app).state.value.consentGiven)
        assertEquals(9L,single.loadAll().single().conversationId)
        assertEquals(9L,session.loadAll().single().conversationId)
    }

    @Test fun manualDiscardDoesNotCrossConversations() {
        consent()
        for (c in listOf(14L,15L)) single.save(5,clip,c)
        single.delete(5,14L)
        assertEquals(15L,single.loadAll().single().conversationId)
        assertTrue(voice.state.value.consentGiven)
    }
}
