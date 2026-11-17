package com.bioos.core.ai

import com.bioos.core.config.AiProvider
import org.json.JSONObject

/**
 * Lista modeli pobrana z konta użytkownika (endpointy list modeli dostawców). Aplikacja nie wpisuje żadnych nazw modeli —
 * tylko FILTRUJE to, co zwrócił dostawca, do modeli zwykłego czatu tekstowego. Filtr to wzorce w nazwie (nie lista modeli) i,
 * gdzie dostawca to podaje (Gemini), deklarowane metody generowania.
 */
object ModelCatalog {
    /** Fragmenty nazw modeli, które nie służą do czatu tekstowego (osadzenia, obraz, mowa, moderacja…). */
    private val notChatTokens = setOf(
        "embedding", "embed", "whisper", "tts", "dall", "image", "imagen", "moderation", "transcribe", "guard", "rerank",
        "speech", "orpheus", "playai", "veo", "aqa", "omni-moderation", "sora", "davinci", "babbage", "robotics", "vision-only"
    )

    data class Fetched(val chat: List<String>, val voice: List<String>, val hidden: Int)

    fun usableForTextChat(name: String): Boolean {
        if (VoiceModels.looksVoice(name)) return false
        val tokens = name.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.toSet()
        return notChatTokens.none { it in tokens } && !name.lowercase().contains("embedding")
    }

    /** Parsuje odpowiedź endpointu listy modeli. Rzuca wyjątek przy nieczytelnej odpowiedzi (UI pokazuje komunikat). */
    fun parse(provider: AiProvider, json: String): Fetched {
        val root = JSONObject(json)
        val entries = mutableListOf<Pair<String, Boolean>>() // nazwa, czy dostawca deklaruje generowanie tekstu (null = nie wiadomo → true)
        when (provider) {
            AiProvider.GEMINI -> {
                val arr = root.optJSONArray("models") ?: error("Brak pola „models” w odpowiedzi.")
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val name = o.optString("name").removePrefix("models/")
                    if (name.isBlank()) continue
                    val methods = o.optJSONArray("supportedGenerationMethods")
                    val canGenerate = methods == null || (0 until methods.length()).any { methods.optString(it) == "generateContent" }
                    entries += name to canGenerate
                }
            }
            AiProvider.OPENAI, AiProvider.GROQ -> {
                val arr = root.optJSONArray("data") ?: error("Brak pola „data” w odpowiedzi.")
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.optString("id")
                    if (id.isBlank()) continue
                    val active = if (o.has("active")) o.optBoolean("active", true) else true
                    entries += id to active
                }
            }
        }
        val names = entries.map { it.first }.distinct().sorted()
        val declaredOk = entries.filter { it.second }.map { it.first }.toSet()
        val chat = names.filter { it in declaredOk && usableForTextChat(it) }
        val voice = names.filter { VoiceModels.looksVoice(it) }
        return Fetched(chat, voice, hidden = names.size - chat.size)
    }
}
