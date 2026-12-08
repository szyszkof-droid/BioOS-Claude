package com.bioos.core.config

import android.app.Application
import android.content.Context
import com.bioos.domain.kitchen.AiConfigCheck
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AiSettingsPersistenceTest {
    @Test fun firstKeyAndModelAreAvailableImmediatelyAndAfterReopen() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("test-ai", Context.MODE_PRIVATE)
        val repo = ConfigRepository(prefs)
        repo.saveApiKey(AiProvider.GEMINI, "  fixture-token  ")
        assertEquals(AiProvider.GEMINI, repo.config.value.aiProvider)
        assertEquals("fixture-token", ConfigRepository(prefs).getApiKey(AiProvider.GEMINI))
        assertTrue(AiConfigCheck.problem(true, false, "", "Gemini")!!.contains("Klucz Gemini jest zapisany"))
        repo.saveModelList(AiProvider.GEMINI, listOf("fixture-text"), "fixture-text")
        repo.saveApiKey(AiProvider.GROQ, "fixture-backup")
        val reopened = ConfigRepository(prefs).config.value
        assertEquals(AiProvider.GEMINI, reopened.aiProvider)
        assertEquals("fixture-text", reopened.activeModelName())
        assertNull(AiConfigCheck.problem(true, false, reopened.activeModelName()))
    }

    @Test fun previousInstallationWithOnlyGeminiKeyUsesGemini() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("legacy-ai", Context.MODE_PRIVATE)
        prefs.edit().putString("ai_provider", "GROQ").putString("api_key_gemini", "fixture").commit()
        assertEquals(AiProvider.GEMINI, ConfigRepository(prefs).config.value.aiProvider)
    }
}
