package com.bioos.domain.kitchen

import org.json.JSONObject

/** Obróbka końcowej odpowiedzi modelu (faza 2): sam tekst, krótko; pilnowanie, żeby nie twierdziła, że coś dodano, gdy nic nie dodano. */
object FinalReply {
    private const val MAX_CHARS = 400
    // „nie dodałem” / „nie dodano” to uczciwe zdanie — nie jest twierdzeniem o dodaniu
    private val CLAIM = Regex("(?<!nie )\\b(dodałem|dodałam|dodano|dodaję|dodaje|dodane|dodany|dodana|zapisałem|zapisałam|zapisano|zapisane|wpisałem|wpisałam)\\b", RegexOption.IGNORE_CASE)

    fun clean(raw: String): String {
        var t = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        if (t.startsWith("{")) t = runCatching { JSONObject(t).optString("reply") }.getOrDefault("").ifBlank { "" }
        return t.take(MAX_CHARS).trim()
    }

    fun claimsAdded(text: String): Boolean = CLAIM.containsMatchIn(text)
}
