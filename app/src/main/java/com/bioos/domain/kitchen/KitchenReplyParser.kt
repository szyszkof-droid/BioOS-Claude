package com.bioos.domain.kitchen

import org.json.JSONArray
import org.json.JSONObject

/** Odpowiedź modelu po walidacji schematu: tekst, polecenia (część może być nieprawidłowa) i lista zignorowanych zdań. */
data class ModelReply(val reply: String, val calls: List<ParsedCall>, val ignored: List<String>)

sealed class ReplyParse {
    data class Ok(val reply: ModelReply) : ReplyParse()
    data class Bad(val reason: String) : ReplyParse()
}

/** Ścisły parser JSON z listą akcji (wspólna ścieżka dla wszystkich dostawców). Zły kształt = [ReplyParse.Bad] → ponowienie → reguły z kodu. */
object KitchenReplyParser {
    const val MAX_ACTIONS = 12

    fun parse(raw: String): ReplyParse {
        val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return ReplyParse.Bad("brak obiektu JSON")
        val root = runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull() ?: return ReplyParse.Bad("niepoprawny JSON")

        val actionsRaw: JSONArray? = when {
            !root.has("actions") || root.isNull("actions") -> null
            root.get("actions") is JSONArray -> root.getJSONArray("actions")
            else -> return ReplyParse.Bad("pole „actions” nie jest listą")
        }
        if (actionsRaw != null && actionsRaw.length() > MAX_ACTIONS) return ReplyParse.Bad("za dużo akcji (${actionsRaw.length()} > $MAX_ACTIONS)")

        val calls = buildList {
            if (actionsRaw != null) for (i in 0 until actionsRaw.length()) {
                val o = actionsRaw.optJSONObject(i)
                if (o == null) { add(ParsedCall.Invalid("akcja ${i + 1}", "akcja nie jest obiektem")); continue }
                val name = (if (o.has("tool")) o.optString("tool") else o.optString("name")).trim()
                if (name.isEmpty()) { add(ParsedCall.Invalid("akcja ${i + 1}", "brak nazwy narzędzia")); continue }
                add(ToolCallParser.parse(name, o.optJSONObject("args") ?: o.optJSONObject("arguments")))
            }
        }
        val ignored = buildList {
            root.optJSONArray("ignored")?.let { a -> for (i in 0 until a.length()) a.optString(i).trim().takeIf { it.isNotEmpty() }?.let { add(it) } }
        }
        val reply = if (root.isNull("reply")) "" else root.optString("reply").trim()
        if (reply.isEmpty() && calls.isEmpty() && ignored.isEmpty()) return ReplyParse.Bad("pusta odpowiedź")
        return ReplyParse.Ok(ModelReply(reply, calls, ignored))
    }
}
