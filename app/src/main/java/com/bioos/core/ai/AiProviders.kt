package com.bioos.core.ai

import com.bioos.core.log.BioLog
import com.bioos.core.config.AiProvider
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Wywołania HTTP do dostawców AI (Gemini, Groq, OpenAI). Nazwy modeli NIE są wpisane w kodzie — zawsze przychodzą z ustawień użytkownika;
 * pusta nazwa to jawny błąd z komunikatem, a nie cichy domyślny model.
 *
 * @param backupGroqModel nazwa modelu Groq używana przy zapasowym kluczu Groq (z ustawień użytkownika)
 */
class AiProviders(private val backupGroqModel: () -> String = { "" }) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    /** Główny klucz najpierw; gdy zawiedzie (lub go nie ma) — zapasowy klucz Groq. */
    fun callWithGroqBackup(
        provider: AiProvider, model: String, primaryKey: String, backupGroqKey: String, instructions: String, prompt: String, forceJson: Boolean, options: TextOptions? = null
    ): Result<String> {
        var primaryFailure: Result<String>? = null
        if (primaryKey.isNotBlank()) {
            val res = callProviderText(provider, model, ApiKeyCheck.clean(primaryKey), instructions, prompt, forceJson, options)
            if (res.isSuccess) return res
            primaryFailure = res
        }
        if (backupGroqKey.isNotBlank()) {
            val backup = callProviderText(AiProvider.GROQ, backupGroqModel(), ApiKeyCheck.clean(backupGroqKey), instructions, prompt, forceJson,
                options?.let { TextOptions(maySend = it.maySend) })
            // główny błąd jest dla użytkownika ważniejszy niż porażka zapasu — nie maskujemy go ogólnym komunikatem
            return if (backup.isSuccess || primaryFailure == null) backup else primaryFailure
        }
        return primaryFailure ?: Result.failure(IllegalStateException("Brak klucza API — wpisz go w Ustawieniach."))
    }

    /** Pobiera surową listę modeli z konta (GET). Wynik parsuje [ModelCatalog.parse]. */
    fun listModels(provider: AiProvider, apiKey: String): Result<String> = runCatching {
        val key = ApiKeyCheck.clean(apiKey)
        val b = Request.Builder()
        when (provider) {
            AiProvider.GEMINI -> b.url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=1000").addHeader("x-goog-api-key", key)
            AiProvider.OPENAI -> b.url("https://api.openai.com/v1/models").addHeader("Authorization", "Bearer $key")
            AiProvider.GROQ -> b.url("https://api.groq.com/openai/v1/models").addHeader("Authorization", "Bearer $key")
        }
        client.newCall(b.get().build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw AiHttpException(resp.code, body)
            body
        }
    }

    /**
     * Zapytanie TEKSTOWE. Modele głosowe (live/realtime/audio) są odrzucane bez wywołania sieci.
     * [options] (niska temperatura, schemat JSON) to próba „jeśli dostawca wspiera”: odmowa HTTP 400 (model nie zna parametru/schematu) = automatyczny powrót do zwykłego żądania.
     */
    fun callProviderText(provider: AiProvider, model: String, apiKey: String, instructions: String, prompt: String, forceJson: Boolean, options: TextOptions? = null): Result<String> {
        if (VoiceModels.looksVoice(model)) return Result.failure(AiVoiceModelException(model.trim()))
        fun send(o: TextOptions?): Result<String> {
            if (options?.maySend?.invoke() == false) return Result.failure(IllegalStateException("Zgoda na wysłanie została wycofana."))
            return callProviderTextOnce(provider, model, apiKey, instructions, prompt, forceJson, o)
        }
        if (options != null && !options.isEmpty) {
            // 1) pełne opcje; 2) bez schematu i budżetu myślenia (zostaje temperatura i limit odpowiedzi); 3) zwykłe żądanie — przejście dalej tylko po HTTP 400 (model nie zna parametru)
            val variants = listOf(options, options.copy(jsonSchema = null, thinkingBudget = null)).distinct()
            for ((i, v) in variants.withIndex()) {
                val r = send(v)
                val failure = r.exceptionOrNull()
                if (failure == null || !(failure is AiHttpException && failure.code == 400)) return r
                BioLog.i("AI/${provider.name.lowercase()} model=$model: HTTP 400 przy opcjach #${i + 1} (schemat=${v.jsonSchema != null}, myslenie=${v.thinkingBudget}) — probuje prostszych")
            }
        }
        return send(options?.purpose?.let { TextOptions(purpose = it) })
    }

    private fun callProviderTextOnce(provider: AiProvider, model: String, apiKey: String, instructions: String, prompt: String, forceJson: Boolean, o: TextOptions?): Result<String> = when (provider) {
        AiProvider.GEMINI -> callGemini(model, apiKey, instructions, prompt, forceJson, o)
        AiProvider.GROQ -> callGroq(model, apiKey, instructions, prompt, forceJson, o)
        AiProvider.OPENAI -> callOpenAiResponses(model, apiKey, instructions, prompt, o)
    }

    /** Wywołanie ze zdjęciem modelem wybranym przez użytkownika (model musi obsługiwać obraz — to jego wybór). */
    fun callVision(provider: AiProvider, model: String, apiKey: String, prompt: String, base64Jpeg: String): Result<String> = callVisionMulti(provider, model, apiKey, prompt, listOf(base64Jpeg))

    /** Jedno zapytanie z WIELOMA zdjęciami (kolejność = kolejność zdjęć w sesji). */
    fun callVisionMulti(provider: AiProvider, model: String, apiKey: String, prompt: String, base64Jpegs: List<String>): Result<String> = when (provider) {
        AiProvider.GEMINI -> callGeminiVision(model, apiKey, prompt, base64Jpegs)
        AiProvider.GROQ -> callGroqVision(model, apiKey, prompt, base64Jpegs)
        AiProvider.OPENAI -> callOpenAiVision(model, apiKey, prompt, base64Jpegs)
    }

    fun callGroqBackupVision(apiKey: String, prompt: String, base64Jpeg: String): Result<String> = callGroqVision(backupGroqModel(), apiKey, prompt, listOf(base64Jpeg))
    fun callGroqBackupVisionMulti(apiKey: String, prompt: String, base64Jpegs: List<String>): Result<String> = callGroqVision(backupGroqModel(), apiKey, prompt, base64Jpegs)

    private fun requireModel(model: String, provider: String): String? = model.trim().ifBlank { null }

    private fun missingModel(providerName: String): Result<String> =
        Result.failure(IllegalStateException("Nie wpisano nazwy modelu dla $providerName — dodaj ją w Ustawieniach (lista modeli AI)."))

    private fun executePost(url: String, headerName: String, headerVal: String, payload: JSONObject): Result<String> = runCatching {
        val req = Request.Builder().url(url).addHeader(headerName, headerVal)
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw AiHttpException(resp.code, body)
            body
        }
    }

    private fun callGroq(model: String, apiKey: String, instructions: String, prompt: String, forceJson: Boolean, o: TextOptions? = null): Result<String> {
        val m = requireModel(model, "Groq") ?: return missingModel("Groq")
        val msgs = JSONArray()
            .put(JSONObject().put("role", "system").put("content", instructions))
            .put(JSONObject().put("role", "user").put("content", prompt))
        val payload = JSONObject()
            .put("model", m)
            .put("messages", msgs)
            .put("temperature", o?.temperature ?: 0.1)
        o?.maxOutputTokens?.let { payload.put("max_tokens", it) }
        if (forceJson) {
            payload.put("response_format", if (o?.jsonSchema != null) JSONObject().put("type", "json_schema").put("json_schema", JSONObject().put("name", "wynik").put("schema", JSONObject(o.jsonSchema)))
                else JSONObject().put("type", "json_object"))
        }
        return executePost("https://api.groq.com/openai/v1/chat/completions", "Authorization", "Bearer $apiKey", payload).mapCatching { body ->
            val text = AiParsers.extractChatCompletionText(body)
            val finish = AiParsers.chatFinishReason(body)
            BioLog.i("AI/groq cel=${o?.purpose ?: "ogolne"} model=$m finish=$finish dlugosc=${text.length} limit=${o?.maxOutputTokens} temp=${o?.temperature ?: 0.1} schemat=${o?.jsonSchema != null}")
            if (o != null && !o.isEmpty && finish == "length") throw AiTruncatedException(text, "length")
            text
        }
    }

    private fun callGroqVision(model: String, apiKey: String, prompt: String, base64Jpegs: List<String>): Result<String> {
        val m = requireModel(model, "Groq") ?: return missingModel("Groq")
        val contentArr = JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
        base64Jpegs.forEach { b -> contentArr.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b"))) }
        val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", contentArr))
        val payload = JSONObject()
            .put("model", m)
            .put("messages", msgs)
            .put("temperature", 0.1)
        val t0 = System.currentTimeMillis()
        return executePost("https://api.groq.com/openai/v1/chat/completions", "Authorization", "Bearer $apiKey", payload).mapCatching { body ->
            val text = AiParsers.extractChatCompletionText(body)
            val finish = AiParsers.chatFinishReason(body)
            val ms = System.currentTimeMillis() - t0
            BioLog.i("AI/groq-vision model=$m zdjecia=${base64Jpegs.size} czas=${ms}ms finish=$finish dlugosc=${text.length}")
            text
        }
    }

    private fun callGemini(model: String, apiKey: String, instructions: String, prompt: String, forceJson: Boolean, o: TextOptions? = null): Result<String> {
        val m = requireModel(model, "Gemini") ?: return missingModel("Google Gemini")
        val payload = JSONObject().apply {
            put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", instructions))))
            put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            if (forceJson || (o != null && !o.isEmpty)) {
                val g = JSONObject()
                if (forceJson) g.put("responseMimeType", "application/json")
                o?.temperature?.let { g.put("temperature", it) }
                if (forceJson) o?.jsonSchema?.let { g.put("responseJsonSchema", JSONObject(it)) }
                o?.maxOutputTokens?.let { g.put("maxOutputTokens", it) }
                o?.thinkingBudget?.let { g.put("thinkingConfig", JSONObject().put("thinkingBudget", it)) }
                put("generationConfig", g)
            }
        }
        return executePost("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent", "x-goog-api-key", apiKey, payload).mapCatching { body ->
            val r = AiParsers.parseGeminiReply(body)
            BioLog.i("AI/gemini cel=${o?.purpose ?: "ogolne"} model=$m finish=${r.finishReason} tokeny(wejscie/wyjscie/myslenie/razem)=${r.promptTokens}/${r.outputTokens}/${r.thoughtsTokens}/${r.totalTokens} " +
                "limit=${o?.maxOutputTokens} myslenie_budzet=${o?.thinkingBudget} temp=${o?.temperature} schemat=${o?.jsonSchema != null} dlugosc=${r.text.length}")
            if (o != null && !o.isEmpty && r.truncated) throw AiTruncatedException(r.text, r.finishReason ?: "MAX_TOKENS")
            r.text
        }
    }

    private fun callGeminiVision(model: String, apiKey: String, prompt: String, base64Jpegs: List<String>): Result<String> {
        val m = requireModel(model, "Gemini") ?: return missingModel("Google Gemini")
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        base64Jpegs.forEach { b -> parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", b))) }
        val payload = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
        val t0 = System.currentTimeMillis()
        return executePost("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent", "x-goog-api-key", apiKey, payload).mapCatching { body ->
            val r = AiParsers.parseGeminiReply(body)
            val ms = System.currentTimeMillis() - t0
            BioLog.i("AI/gemini-vision model=$m zdjecia=${base64Jpegs.size} czas=${ms}ms finish=${r.finishReason} " +
                "tokeny(wejscie/wyjscie/myslenie/razem)=${r.promptTokens}/${r.outputTokens}/${r.thoughtsTokens}/${r.totalTokens} dlugosc=${r.text.length}")
            r.text
        }
    }

    private fun callOpenAiResponses(model: String, apiKey: String, instructions: String, prompt: String, o: TextOptions? = null): Result<String> {
        val m = requireModel(model, "OpenAI") ?: return missingModel("OpenAI")
        val payload = JSONObject().put("model", m).put("instructions", instructions).put("input", prompt).put("store", false)
        o?.temperature?.let { payload.put("temperature", it) }
        o?.maxOutputTokens?.let { payload.put("max_output_tokens", it) }
        o?.jsonSchema?.let { payload.put("text", JSONObject().put("format", JSONObject().put("type", "json_schema").put("name", "wynik").put("schema", JSONObject(it)).put("strict", false))) }
        return executePost("https://api.openai.com/v1/responses", "Authorization", "Bearer $apiKey", payload).mapCatching { body ->
            val text = AiParsers.extractOpenAiText(body)
            val incomplete = AiParsers.openAiIncompleteReason(body)
            BioLog.i("AI/openai cel=${o?.purpose ?: "ogolne"} model=$m niepelna=$incomplete dlugosc=${text.length} limit=${o?.maxOutputTokens} temp=${o?.temperature} schemat=${o?.jsonSchema != null}")
            if (o != null && !o.isEmpty && incomplete != null) throw AiTruncatedException(text, incomplete)
            text
        }
    }

    private fun callOpenAiVision(model: String, apiKey: String, prompt: String, base64Jpegs: List<String>): Result<String> {
        val m = requireModel(model, "OpenAI") ?: return missingModel("OpenAI")
        val contentArr = JSONArray().put(JSONObject().put("type", "input_text").put("text", prompt))
        base64Jpegs.forEach { b -> contentArr.put(JSONObject().put("type", "input_image").put("image_url", "data:image/jpeg;base64,$b")) }
        val payload = JSONObject().put("model", m).put("input", JSONArray().put(JSONObject().put("role", "user").put("content", contentArr))).put("store", false)
        val t0 = System.currentTimeMillis()
        return executePost("https://api.openai.com/v1/responses", "Authorization", "Bearer $apiKey", payload).mapCatching { body ->
            val text = AiParsers.extractOpenAiText(body)
            val incomplete = AiParsers.openAiIncompleteReason(body)
            val ms = System.currentTimeMillis() - t0
            BioLog.i("AI/openai-vision model=$m zdjecia=${base64Jpegs.size} czas=${ms}ms niepelna=$incomplete dlugosc=${text.length}")
            text
        }
    }
}

/** Opcjonalne parametry zapytania tekstowego: niska temperatura i schemat JSON odpowiedzi (tryb strukturalny, jeśli dostawca go obsługuje). */
data class TextOptions(
    val temperature: Double? = null, val jsonSchema: String? = null,
    /** Limit długości odpowiedzi (tokeny; u Gemini obejmuje też „myślenie”). */
    val maxOutputTokens: Int? = null,
    /** Budżet „myślenia” modelu (Gemini: thinkingBudget; 0 = bez myślenia). null = domyślny modelu. */
    val thinkingBudget: Int? = null,
    /** Krótki opis celu wywołania do BioLog (nie wpływa na payload HTTP). */
    val purpose: String? = null,
    /** Weryfikowana ponownie przy uproszczeniu schematu oraz przejściu na zapasowego dostawcę. */
    val maySend: () -> Boolean = { true }
) {
    val isEmpty: Boolean get() = temperature == null && jsonSchema == null && maxOutputTokens == null && thinkingBudget == null
}
