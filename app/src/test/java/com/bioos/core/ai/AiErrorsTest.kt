package com.bioos.core.ai

import com.bioos.core.config.AiModelList
import com.bioos.core.config.AiProvider
import com.bioos.domain.kitchen.AiConfigCheck
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiErrorsTest {
    private fun http(code: Int, body: String, p: AiProvider = AiProvider.GEMINI, model: String = "m1") =
        AiErrorClassifier.classify(AiHttpException(code, body), p, model)

    // ---------- klasyfikacja błędów HTTP ----------
    @Test fun `400 z komunikatem o WebSocket to zly typ modelu z podpowiedzia`() {
        val e = http(400, """{"error":{"message":"models/gemini-x-live is only supported in the Live API (bidiGenerateContent) over WebSocket"}}""", model = "gemini-x-live")
        assertEquals(AiErrorKind.MODEL_TYPE, e.kind)
        assertTrue(e.message, "model głosowy" in e.message && "Modele tekstowe" in e.message)
        assertTrue("surowy JSON tylko w szczegolach", "{" !in e.message && "{" in e.details)
        assertTrue(e.needsSettings && !e.retryable)
    }

    @Test fun `400 bez wskazowek o glosie to ogolny blad zapytania`() {
        val e = http(400, """{"error":"bad param"}""")
        assertEquals(AiErrorKind.BAD_REQUEST, e.kind)
        assertFalse("{" in e.message)
    }

    @Test fun `400 z nieprawidlowym kluczem Gemini to blad klucza`() {
        assertEquals(AiErrorKind.KEY, http(400, """{"error":{"message":"API key not valid. Please pass a valid API key."}}""").kind)
    }

    @Test fun `401 to klucz bledny lub od innego dostawcy`() {
        val e = http(401, """{"error":{"message":"Invalid API Key"}}""", AiProvider.GROQ)
        assertEquals(AiErrorKind.KEY, e.kind)
        assertTrue(e.message, "innego dostawcy" in e.message && "Groq" in e.message)
        assertTrue(e.needsSettings)
    }

    @Test fun `403 to brak uprawnien`() = assertEquals(AiErrorKind.FORBIDDEN, http(403, "{}").kind)

    @Test fun `404 wymienia model i odsyla do listy z konta`() {
        val e = http(404, """{"error":{"message":"The model does not exist"}}""", AiProvider.OPENAI, "gpt-realtime-x")
        assertEquals(AiErrorKind.MODEL_UNAVAILABLE, e.kind)
        assertTrue(e.message, "gpt-realtime-x" in e.message && "listę modeli" in e.message)
    }

    @Test fun `429 to limit lub brak srodkow i da sie ponowic`() {
        val e = http(429, "{}")
        assertEquals(AiErrorKind.LIMIT, e.kind); assertTrue(e.retryable && !e.needsSettings)
        assertTrue("brak środków" in e.message)
    }

    @Test fun `5xx to awaria dostawcy i da sie ponowic`() {
        for (c in listOf(500, 502, 503, 599)) { val e = http(c, "oops"); assertEquals(AiErrorKind.SERVER, e.kind); assertTrue(e.retryable) }
    }

    @Test fun `inny kod to blad ogolny ze szczegolami`() {
        val e = http(418, "teapot"); assertEquals(AiErrorKind.OTHER, e.kind); assertTrue("teapot" in e.details)
    }

    @Test fun `brak sieci i timeout to NETWORK`() {
        assertEquals(AiErrorKind.NETWORK, AiErrorClassifier.classify(UnknownHostException("api.x"), AiProvider.OPENAI).kind)
        val e = AiErrorClassifier.classify(SocketTimeoutException("timeout"), AiProvider.GROQ)
        assertEquals(AiErrorKind.NETWORK, e.kind); assertTrue(e.retryable); assertTrue("timeout" in e.details)
    }

    @Test fun `blad z naszej warstwy zostaje po polsku`() {
        val e = AiErrorClassifier.classify(IllegalStateException("Nie wpisano nazwy modelu dla Groq"))
        assertEquals(AiErrorKind.OTHER, e.kind); assertEquals("Nie wpisano nazwy modelu dla Groq", e.message)
    }

    @Test fun `juz sklasyfikowany blad przechodzi bez zmian`() {
        val inner = http(404, "x", AiProvider.OPENAI, "abc")
        assertEquals(inner, AiErrorClassifier.classify(AiClassifiedException(inner)))
    }

    // ---------- modele głosowe ----------
    @Test fun `rozpoznaje modele glosowe po nazwie`() {
        for (n in listOf("gemini-3.8-live", "gpt-realtime-2.1-mini", "gpt-4o-audio-preview", "Gemini-2.5-Flash-Native-Audio", "gemini-live-2.5-flash", "gpt_realtime"))
            assertTrue(n, VoiceModels.looksVoice(n))
    }

    @Test fun `zwykle modele tekstowe nie sa uznane za glosowe`() {
        for (n in listOf("gemini-3.8-flash", "llama-4-scout", "gpt-6-luna", "deliver-1", "alive-model", "gemini-pro"))
            assertFalse(n, VoiceModels.looksVoice(n))
    }

    @Test fun `zapytanie tekstowe do modelu glosowego jest odrzucone bez sieci`() {
        val p = AiProviders { "" }
        for (provider in AiProvider.entries) {
            val r = p.callProviderText(provider, "xyz-live", "klucz", "i", "p", false)
            assertTrue(r.exceptionOrNull() is AiVoiceModelException)
            assertEquals(AiErrorKind.MODEL_TYPE, AiErrorClassifier.classify(r.exceptionOrNull()!!, provider).kind)
        }
    }

    @Test fun `zapasowy klucz nie maskuje glownego bledu`() {
        val p = AiProviders { "" } // model zapasowy pusty → zapas też zawiedzie bez sieci
        val r = p.callWithGroqBackup(AiProvider.GEMINI, "x-live", "klucz", "gsk_zapas", "i", "p", false)
        assertTrue(r.exceptionOrNull() is AiVoiceModelException)
    }

    @Test fun `kontrola ustawien Kuchni odrzuca model glosowy`() {
        val m = AiConfigCheck.problem(true, false, "gemini-live-x")
        assertTrue(m, m != null && "tylko w trybie głosowym" in m)
        assertNull(AiConfigCheck.problem(true, false, "gemini-flash"))
    }

    // ---------- klucze ----------
    @Test fun `czyszczenie klucza usuwa spacje i znaki nowej linii`() {
        assertEquals("gsk_abc123", ApiKeyCheck.clean("  gsk_abc\n123 \r\n"))
        assertEquals("AIzaX", ApiKeyCheck.clean("AIza​X "))
    }

    @Test fun `ostrzega gdy klucz wyglada na innego dostawce`() {
        assertEquals(AiProvider.GROQ, ApiKeyCheck.guessProvider("gsk_x"))
        assertEquals(AiProvider.GEMINI, ApiKeyCheck.guessProvider("AIzaSyX"))
        assertEquals(AiProvider.OPENAI, ApiKeyCheck.guessProvider("sk-proj-x"))
        assertNull(ApiKeyCheck.guessProvider("abcdef"))
        val w = ApiKeyCheck.warning(AiProvider.OPENAI, "gsk_abc")
        assertTrue(w, w != null && "Groq" in w && "OpenAI" in w)
        assertNull(ApiKeyCheck.warning(AiProvider.GROQ, "gsk_abc"))
        assertNull(ApiKeyCheck.warning(AiProvider.GROQ, ""))
        assertNull("nieznany prefiks nie jest ostrzezeniem", ApiKeyCheck.warning(AiProvider.GROQ, "xyz"))
    }

    @Test fun `ostrzezenie o bialych znakach w surowej wartosci`() {
        assertTrue(ApiKeyCheck.warning(AiProvider.GROQ, "gsk_a\n")!!.contains("spacje"))
    }

    // ---------- raport testu połączenia ----------
    @Test fun `raport testu mowi jasno co jest zle`() {
        val labels = mapOf(
            401 to "Problem z kluczem", 404 to "Problem z modelem", 400 to "Problem z modelem",
            429 to "Limit lub brak środków", 503 to "Awaria dostawcy", 403 to "Brak uprawnień"
        )
        for ((code, label) in labels) {
            val r = ConnectionTest.fromError(http(code, "{\"e\":1}"))
            assertFalse(r.ok); assertEquals(label, r.label); assertTrue(r.message.startsWith(label)); assertTrue(r.details.startsWith("HTTP $code"))
        }
        assertEquals("Brak sieci", ConnectionTest.fromError(AiErrorClassifier.classify(UnknownHostException("h"))).label)
        val ok = ConnectionTest.ok(AiProvider.GROQ, "m", 123, " OK ")
        assertTrue(ok.ok && "Działa" in ok.message && "123 ms" in ok.message)
    }

    // ---------- lista modeli z konta ----------
    @Test fun `Gemini - tylko generateContent i bez modeli glosowych oraz osadzen`() {
        val json = """{"models":[
          {"name":"models/gem-flash","supportedGenerationMethods":["generateContent","countTokens"]},
          {"name":"models/gem-live","supportedGenerationMethods":["bidiGenerateContent"]},
          {"name":"models/text-embedding-9","supportedGenerationMethods":["embedContent"]},
          {"name":"models/gem-embedding-1","supportedGenerationMethods":["generateContent"]},
          {"name":"models/gem-native-audio","supportedGenerationMethods":["generateContent"]},
          {"name":"models/gem-pro","supportedGenerationMethods":["generateContent"]}]}"""
        val f = ModelCatalog.parse(AiProvider.GEMINI, json)
        assertEquals(listOf("gem-flash", "gem-pro"), f.chat)
        assertTrue("gem-live" in f.voice && "gem-native-audio" in f.voice)
        assertEquals(4, f.hidden)
    }

    @Test fun `OpenAI - odrzuca realtime audio osadzenia obrazy i moderacje`() {
        val json = """{"data":[{"id":"gpt-a"},{"id":"gpt-realtime-b"},{"id":"gpt-4o-audio-preview"},{"id":"text-embedding-3-small"},
          {"id":"dall-e-3"},{"id":"whisper-1"},{"id":"tts-1"},{"id":"omni-moderation-latest"},{"id":"o9-mini"}]}"""
        val f = ModelCatalog.parse(AiProvider.OPENAI, json)
        assertEquals(listOf("gpt-a", "o9-mini"), f.chat)
        assertEquals(listOf("gpt-4o-audio-preview", "gpt-realtime-b"), f.voice)
    }

    @Test fun `Groq - odrzuca whisper guard tts i nieaktywne`() {
        val json = """{"data":[{"id":"llama-x","active":true},{"id":"whisper-large-v9","active":true},{"id":"llama-guard-4","active":true},
          {"id":"playai-tts","active":true},{"id":"old-model","active":false},{"id":"mix-1"}]}"""
        val f = ModelCatalog.parse(AiProvider.GROQ, json)
        assertEquals(listOf("llama-x", "mix-1"), f.chat)
    }

    @Test fun `nieczytelna odpowiedz listy modeli rzuca wyjatek`() {
        for (p in AiProvider.entries) assertTrue(runCatching { ModelCatalog.parse(p, """{"x":1}""") }.isFailure)
    }

    // ---------- rozdzielenie list tekstowa / głosowa (migracja) ----------
    @Test fun `modele glosowe ze starej listy tekstowej przechodza na liste glosowa`() {
        val s = AiModelList.split(listOf("gemini-3.8-live", "gemini-flash"), "gemini-3.8-live", storedVoice = null)
        assertEquals(listOf("gemini-flash"), s.text)
        assertEquals(listOf("gemini-3.8-live"), s.voice)
        assertEquals("wybrany model glosowy jest czyszczony, nie zgadujemy innego", "", s.selectedText)
    }

    @Test fun `zapisana lista glosowa jest zachowana a wybrany model tekstowy zostaje`() {
        val s = AiModelList.split(listOf("a", "b-realtime"), "a", storedVoice = listOf("x-live"))
        assertEquals(listOf("a"), s.text); assertEquals(listOf("x-live", "b-realtime"), s.voice); assertEquals("a", s.selectedText)
    }
}
