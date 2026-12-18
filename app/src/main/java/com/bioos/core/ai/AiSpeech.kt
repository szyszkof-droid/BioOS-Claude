package com.bioos.core.ai

import com.bioos.core.config.AiProvider
import com.bioos.core.log.BioLog
import com.bioos.domain.voice.ClipCheck
import com.bioos.domain.voice.AudioClip
import com.bioos.domain.voice.SpeechToText
import com.bioos.domain.voice.SttFailure
import com.bioos.domain.voice.SttResult
import com.bioos.domain.voice.SttSource
import com.bioos.domain.voice.SttVocabulary
import com.bioos.domain.voice.Wav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Budowanie zapytań i czytanie odpowiedzi rozpoznawania mowy — czyste funkcje (testy bez sieci). */
object SttWire {
    const val GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent"
    const val GROQ_URL = "https://api.groq.com/openai/v1/audio/transcriptions"

    fun geminiPrompt(vocabulary: List<String>): String =
        "Przepisz DOSŁOWNIE po polsku to, co mówi osoba na nagraniu. Zwróć wyłącznie tekst wypowiedzi, bez komentarza, bez cudzysłowów i bez tłumaczenia. " +
            "To krótkie polecenia do aplikacji kuchennej (składniki, gramatury, nazwy produktów z polskich sklepów). " +
            "Polecenia, które mogą paść: dodaj, usuń, popraw, wpisz, „nie, to było…”, „ile to razem”, „stop”, „wyślij”, „stop i wyślij”." +
            "Zapisuj liczby cyframi (np. 200 g, 2 jajka). Pomocnicza lista nazw, które mogą paść: ${vocabulary.joinToString(", ").ifEmpty { "brak" }}. " +
            "Jeśli na nagraniu nie ma mowy albo słychać tylko szum, zwróć pusty tekst."

    fun geminiBody(clip: AudioClip, vocabulary: List<String>): JSONObject {
        val wav = Wav.encode(clip.pcm, clip.sampleRate)
        val b64 = Base64.getEncoder().encodeToString(wav)
        val parts = JSONArray()
            .put(JSONObject().put("text", geminiPrompt(vocabulary)))
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "audio/wav").put("data", b64)))
        return JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put("generationConfig", JSONObject().put("temperature", 0.0))
    }

    /** Tekst z odpowiedzi Gemini (pomija części myślenia `thought: true`); brak kandydatów/części = pusty wynik (cisza), nie błąd. */
    fun geminiText(body: String): String = runCatching {
        val cand = JSONObject(body).optJSONArray("candidates")?.optJSONObject(0)
        val parts = cand?.optJSONObject("content")?.optJSONArray("parts")
        buildString {
            if (parts != null) for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                if (!p.optBoolean("thought", false)) append(p.optString("text"))
            }
        }
    }.getOrDefault("")

    /** Pola formularza Whisper (poza plikiem) — nazwa modelu pochodzi z ustawień użytkownika. */
    fun whisperFields(model: String, vocabulary: List<String>): Map<String, String> = linkedMapOf(
        "model" to model.trim(),
        "language" to "pl",
        "response_format" to "json",
        "temperature" to "0",
        "prompt" to SttVocabulary.asPrompt(vocabulary)
    )

    fun whisperText(body: String): String = runCatching { JSONObject(body).optString("text") }.getOrDefault("")
}

private fun classify(t: Throwable, provider: AiProvider, model: String): SttResult.Failed {
    val e = AiErrorClassifier.classify(t, provider, model)
    val kind = when (e.kind) {
        AiErrorKind.NETWORK -> SttFailure.NETWORK
        AiErrorKind.KEY, AiErrorKind.FORBIDDEN -> SttFailure.AUTH
        AiErrorKind.LIMIT -> SttFailure.LIMIT
        AiErrorKind.CONFIG, AiErrorKind.MODEL_UNAVAILABLE, AiErrorKind.MODEL_TYPE -> SttFailure.CONFIG
        else -> SttFailure.OTHER
    }
    val msg = when (e.kind) {
        AiErrorKind.BAD_REQUEST, AiErrorKind.MODEL_TYPE ->
            "Rozpoznawanie mowy: model „$model” nie przyjął nagrania (400). Sprawdź w Ustawieniach → Głos, czy to model obsługujący dźwięk na wejściu."
        else -> "Rozpoznawanie mowy: ${e.message}"
    }
    return SttResult.Failed(kind, msg, e.details)
}

private val sttClient: OkHttpClient by lazy {
    OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS).build()
}

/** Gemini: zwykły model tekstowy z dźwiękiem jako wejściem (klucz z Ustawień; nazwa modelu z ustawień głosu albo z modelu tekstowego). */
class GeminiStt(private val apiKey: () -> String, private val model: () -> String) : SpeechToText {
    override val source = SttSource.GEMINI

    override suspend fun transcribe(clip: AudioClip, vocabulary: List<String>): SttResult = withContext(Dispatchers.IO) {
        val m = model().trim()
        if (m.isEmpty()) {
            BioLog.e("STT/gemini konfiguracja: brak nazwy modelu")
            return@withContext SttResult.Failed(SttFailure.CONFIG, "Nie wpisano modelu Gemini do rozpoznawania mowy — uzupełnij w Ustawieniach → Głos.")
        }
        if (VoiceModels.looksVoice(m)) {
            BioLog.e("STT/gemini konfiguracja: model Live/Realtime model=$m")
            return@withContext SttResult.Failed(SttFailure.CONFIG, "Model „$m” to model głosowy (Live/Realtime) — do rozpoznawania podaj zwykły model tekstowy z dźwiękiem na wejściu.")
        }
        val key = ApiKeyCheck.clean(apiKey())
        if (key.isEmpty()) {
            BioLog.e("STT/gemini konfiguracja: brak klucza API model=$m")
            return@withContext SttResult.Failed(SttFailure.CONFIG, "Brak klucza Gemini — wpisz go w Ustawieniach AI.")
        }
        val peak = ClipCheck.peakDbfs(clip).toInt()
        try {
            val req = Request.Builder().url(SttWire.GEMINI_URL.format(m)).addHeader("x-goog-api-key", key)
                .post(SttWire.geminiBody(clip, vocabulary).toString().toRequestBody("application/json".toMediaType())).build()
            val body = sttClient.newCall(req).execute().use { r ->
                val b = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw AiHttpException(r.code, b)
                b
            }
            val text = SttWire.geminiText(body).trim()
            BioLog.i("STT/gemini model=$m dlugosc=${clip.durationMs}ms szczyt=${peak}dBFS wynik=${if (text.isEmpty()) "pusty" else "${text.length} zn."}")
            if (text.isEmpty()) SttResult.Empty else SttResult.Ok(text)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) {
            val failed = classify(e, AiProvider.GEMINI, m)
            BioLog.e("STT/gemini błąd model=$m dlugosc=${clip.durationMs}ms szczyt=${peak}dBFS rodzaj=${failed.kind}: ${failed.message}")
            failed
        }
    }
}

/** Whisper w Groq: endpoint /audio/transcriptions; nazwa modelu rozpoznawania mowy wpisana przez użytkownika. */
class GroqWhisperStt(private val apiKey: () -> String, private val model: () -> String) : SpeechToText {
    override val source = SttSource.GROQ_WHISPER

    override suspend fun transcribe(clip: AudioClip, vocabulary: List<String>): SttResult = withContext(Dispatchers.IO) {
        val m = model().trim()
        if (m.isEmpty()) {
            BioLog.e("STT/groq konfiguracja: brak nazwy modelu")
            return@withContext SttResult.Failed(SttFailure.CONFIG, "Nie wpisano nazwy modelu Whisper w Groq — uzupełnij w Ustawieniach → Głos.")
        }
        val key = ApiKeyCheck.clean(apiKey())
        if (key.isEmpty()) {
            BioLog.e("STT/groq konfiguracja: brak klucza API model=$m")
            return@withContext SttResult.Failed(SttFailure.CONFIG, "Brak klucza Groq — wpisz go w Ustawieniach AI.")
        }
        val peak = ClipCheck.peakDbfs(clip).toInt()
        try {
            val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
            SttWire.whisperFields(m, vocabulary).forEach { (k, v) -> mb.addFormDataPart(k, v) }
            mb.addFormDataPart("file", "wypowiedz.wav", Wav.encode(clip.pcm, clip.sampleRate).toRequestBody("audio/wav".toMediaType()))
            val req = Request.Builder().url(SttWire.GROQ_URL).addHeader("Authorization", "Bearer $key").post(mb.build()).build()
            val body = sttClient.newCall(req).execute().use { r ->
                val b = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw AiHttpException(r.code, b)
                b
            }
            val text = SttWire.whisperText(body).trim()
            BioLog.i("STT/groq model=$m dlugosc=${clip.durationMs}ms szczyt=${peak}dBFS wynik=${if (text.isEmpty()) "pusty" else "${text.length} zn."}")
            if (text.isEmpty()) SttResult.Empty else SttResult.Ok(text)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: IOException) {
            val failed = classify(e, AiProvider.GROQ, m)
            BioLog.e("STT/groq błąd model=$m dlugosc=${clip.durationMs}ms szczyt=${peak}dBFS rodzaj=${failed.kind}: ${failed.message}")
            failed
        }
        catch (e: Exception) {
            val failed = classify(e, AiProvider.GROQ, m)
            BioLog.e("STT/groq błąd model=$m dlugosc=${clip.durationMs}ms szczyt=${peak}dBFS rodzaj=${failed.kind}: ${failed.message}")
            failed
        }
    }
}
