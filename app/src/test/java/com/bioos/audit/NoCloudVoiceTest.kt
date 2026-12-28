package com.bioos.audit

import android.app.Application
import com.bioos.data.voice.VoiceSettingsStore
import com.bioos.domain.voice.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class NoCloudVoiceTest {
    private val ready = SttAvailability(true, true, true, true)
    private val noCloud = SttSource.LOCAL_ONLY

    @Test fun noLocalClipEngineBlocksEvenIfBothCloudModelsAreReady() {
        for (v in listOf(ready, ready.copy(geminiKey = false), SttAvailability(false, false, false, false))) {
            for (choice in listOf(SttSelection.choose(noCloud, v), SttSelection.selected(noCloud, v))) {
                val reason = (choice as SttChoice.Unavailable).message
                assertTrue(reason.contains("model", ignoreCase = true))
                assertTrue(reason.contains("lokal", ignoreCase = true))
            }
        }
        assertEquals(SttSource.GEMINI, VoiceSettings().sttSource)
        val choice = SttSelection.selected(SttSource.GROQ_WHISPER, ready) as SttChoice.Ready
        assertEquals(SttSource.GROQ_WHISPER, choice.source)
        assertFalse(choice.fellBack)
    }

    @Test fun routerDoesNotOpenAnySourceOrReadVocabulary() = runBlocking {
        var opens = 0
        val endpoints = SttSource.entries.associateWith { src ->
            object : SpeechToText {
                override val source = src
                override suspend fun transcribe(clip: AudioClip, vocabulary: List<String>): SttResult {
                    opens++
                    return SttResult.Ok("test")
                }
            }
        }
        val router = SttRouter({ VoiceSettings(sttSource = noCloud) }, { ready }, endpoints,
            vocabulary = { error("Nie wolno pobierać słownika") }, permitted = { true })
        for (audio in listOf(ByteArray(3200), ByteArray(6400) { it.toByte() })) {
            val result = router.transcribe(AudioClip(audio, 16000))
            assertNull(result.source)
            assertEquals(SttFailure.CONFIG, (result.result as SttResult.Failed).kind)
        }
        assertEquals(0, opens)
    }

    @Test fun staleDialogCannotGrantForAnotherProviderOrForTheSameOneAfterReturn() {
        val voice = VoiceSettingsStore(RuntimeEnvironment.getApplication())
        voice.modify { it.copy(sttSource = SttSource.GEMINI, consentGiven = false) }
        val former = voice.requestConsent(SttSource.GEMINI)
        voice.modify { it.copy(sttSource = SttSource.GROQ_WHISPER) }
        assertFalse(voice.grant(former))
        assertFalse(voice.state.value.consentGiven)
        voice.modify { it.copy(sttSource = SttSource.GEMINI) }
        assertFalse(voice.grant(former))
        assertTrue(voice.grant(voice.requestConsent(SttSource.GEMINI)))
        voice.modify { it.copy(consentGiven = false) }
        assertFalse(voice.grant(former))
        assertFalse(voice.state.value.consentGiven)
    }

    @Test fun localModeCannotBeGrantedThroughAStalePrompt() {
        val voice = VoiceSettingsStore(RuntimeEnvironment.getApplication())
        voice.modify { it.copy(sttSource = noCloud) }
        assertFalse(voice.grant(voice.requestConsent(noCloud)))
        assertFalse(voice.grant(voice.requestConsent(SttSource.GROQ_WHISPER)))
    }

    @Test fun revokingForLocalModeInvalidatesOldConsentAcrossRestart() {
        val app = RuntimeEnvironment.getApplication()
        val voice = VoiceSettingsStore(app)
        voice.modify { it.copy(sttSource = SttSource.GEMINI) }
        voice.modify { it.copy(consentGiven = true) }
        val epoch = voice.epoch
        assertTrue(voice.permits(SttSource.GEMINI, epoch))
        assertFalse(voice.selectWithoutRevocation(noCloud))
        voice.modify { it.copy(sttSource = noCloud, consentGiven = false) }
        voice.modify { it.copy(consentGiven = true) }
        val fresh = VoiceSettingsStore(app)
        assertFalse(fresh.permits(SttSource.GEMINI, epoch))
        assertFalse(fresh.permits(noCloud, fresh.epoch))
        assertEquals(noCloud, fresh.state.value.sttSource)
        assertFalse(fresh.state.value.consentGiven)
        assertTrue(fresh.selectWithoutRevocation(SttSource.GEMINI))
        assertFalse(fresh.permits(SttSource.GEMINI, fresh.epoch))
    }
}
