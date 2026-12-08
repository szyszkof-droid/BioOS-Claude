package com.bioos.ui

import androidx.test.core.app.ApplicationProvider
import com.bioos.data.voice.SessionPrefs
import com.bioos.domain.kitchen.AskMode
import com.bioos.domain.kitchen.KitchenPrompts
import com.bioos.domain.kitchen.SpeechFilter
import com.bioos.domain.voice.AddedRef
import com.bioos.domain.voice.SessionConfig
import com.bioos.domain.voice.SessionPhase
import com.bioos.domain.voice.SessionState
import com.bioos.domain.voice.SpeechItem
import com.bioos.sensors.SessionNotification
import com.bioos.ui.kitchen.SESSION_CONTINUOUS_WARNING
import com.bioos.ui.kitchen.SESSION_GATE_WARNING
import com.bioos.ui.kitchen.indexOfSilence
import com.bioos.ui.kitchen.silenceFromIndex
import com.bioos.ui.kitchen.silenceLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Logika wokół sesji kuchennej: suwak limitu ciszy, domyślne ustawienia (bramka wyłączona), neutralne powiadomienie, reguła filtru mowy w prompcie tylko dla tur z mowy. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KitchenSessionUiLogicTest {
    @Test fun `suwak - przystanki 5-10-15-20-30-60 i ciagly na koncu`() {
        assertEquals(listOf(5, 10, 15, 20, 30, 60), SessionConfig.STOPS)
        assertEquals(5, silenceFromIndex(0)); assertEquals(60, silenceFromIndex(5)); assertNull(silenceFromIndex(6))
        assertEquals(2, indexOfSilence(15)); assertEquals(6, indexOfSilence(null)); assertEquals("ciągły (bez limitu)", silenceLabel(null)); assertEquals("15 s", silenceLabel(15))
        assertEquals("nieznana wartość wraca do domyślnej", 2, indexOfSilence(17))
    }

    @Test fun `domyslne ustawienia - limit 15 s, bramka wylaczona, zapis i tryb ciagly`() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        ctx.getSharedPreferences("kitchen_session_v1", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        val p = SessionPrefs(ctx)
        assertEquals(15, p.config().silenceLimitSec); assertFalse(p.config().gateEnabled)
        p.setSilenceLimit(30); assertEquals(30, SessionPrefs(ctx).config().silenceLimitSec)
        p.setSilenceLimit(null); assertNull(SessionPrefs(ctx).config().silenceLimitSec)
        p.setGate(true); assertTrue(SessionPrefs(ctx).config().gateEnabled)
    }

    @Test fun `powiadomienie jest neutralne - bez nazw produktow i transkryptow`() {
        val st = SessionState(phase = SessionPhase.LISTENING, remainingMs = 7_200, items = listOf(SpeechItem(1, "dwa jajka z cebulą", listOf(AddedRef("jajka", 2.0)))))
        val (title, body) = SessionNotification.text(st)
        assertEquals("Tryb kuchenny: słucham", title); assertEquals("Okno zamknie się po 8 s ciszy.", body)
        assertFalse((title + body).contains("jajk")); assertFalse((title + body).contains("cebul"))
        assertEquals("Tryb kuchenny: wstrzymany", SessionNotification.text(SessionState(phase = SessionPhase.PAUSED)).first)
        assertEquals("Tryb ciągły — mikrofon włączony.", SessionNotification.text(SessionState(phase = SessionPhase.LISTENING, remainingMs = null)).second)
        assertEquals("Tryb kuchenny", SessionNotification.text(null).first)
    }

    @Test fun `przyciski powiadomienia maja stale akcje`() {
        assertEquals("com.bioos.action.SESSION_RESUME", SessionNotification.ACTION_RESUME); assertEquals("com.bioos.action.SESSION_STOP", SessionNotification.ACTION_STOP)
    }

    @Test fun `regula filtru mowy tylko w turach z mowy`() {
        val typed = KitchenPrompts.system(emptyList(), AskMode.END)
        val spoken = KitchenPrompts.system(emptyList(), AskMode.END, fromSpeech = true)
        assertFalse(typed.contains(SpeechFilter.RULE)); assertTrue(spoken.contains(SpeechFilter.RULE))
        for (key in listOf("telewizora", "radia", "w razie wątpliwości NIE wywołuj narzędzia", "ignored", "pierwszej osobie")) assertTrue(key, SpeechFilter.RULE.contains(key, ignoreCase = true))
    }

    @Test fun `ostrzezenia o prywatnosci wymieniaja ryzyko`() {
        assertTrue(SESSION_CONTINUOUS_WARNING.contains("telewizor")); assertTrue(SESSION_CONTINUOUS_WARNING.contains("cofnąć"))
        assertTrue(SESSION_GATE_WARNING.contains("cała mowa słyszana w kuchni idzie do dostawcy AI")); assertTrue(SESSION_GATE_WARNING.contains("EKSPERYMENTALNA"))
    }
}
