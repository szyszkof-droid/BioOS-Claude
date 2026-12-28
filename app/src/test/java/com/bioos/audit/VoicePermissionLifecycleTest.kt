package com.bioos.audit

import android.app.Application
import com.bioos.data.voice.ClipQueueFiles
import com.bioos.data.voice.VoiceSettingsStore
import com.bioos.domain.voice.SttSource
import com.bioos.domain.voice.VoiceEngineTest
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
