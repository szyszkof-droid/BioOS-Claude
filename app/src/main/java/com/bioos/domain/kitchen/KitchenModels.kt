package com.bioos.domain.kitchen

import com.bioos.domain.dishes.IngredientRef

enum class ChatRole { USER, ASSISTANT }

enum class ConversationStatus { ACTIVE, ARCHIVED }

/** [recipeId] != null = rozmowa powiązana z przepisem (zapisanym daniem z krokami) — „Otwórz w Kuchni”. */
data class Conversation(val id: Long, val title: String, val createdAtMs: Long, val updatedAtMs: Long, val status: ConversationStatus, val recipeId: Long? = null)

/** Wiadomość rozmowy — tylko tekst (transkrypt). [detailsJson]: wynik akcji (co dodano do szkicu, co zignorowano), pokazywany po wznowieniu. */
data class ChatMessage(val id: Long, val conversationId: Long, val role: ChatRole, val text: String, val timestampMs: Long, val detailsJson: String? = null)

/** Streszczenie kroczące starszych wiadomości; obejmuje wiadomości do [coversUpToMessageId] włącznie. */
data class KitchenSummary(val text: String, val coversUpToMessageId: Long)

/** Szkic dania rozmowy: składniki jako odwołania do produktów (wartości odżywcze liczy kod z bazy produktów). */
data class KitchenDraft(
    val name: String = "",
    val ingredients: List<IngredientRef> = emptyList(),
    val cookedWeightG: Double? = null,
    val portions: Int? = null,
    /** Kroki przepisu (rozmowa o przepisie); puste dla zwykłego szkicu dania. */
    val steps: List<String> = emptyList(),
    /** Opcje pozycji „do wyboru” (klucz = [PendingState.key] nazwy linii): id produktów z bazy i etykiety. Zapisywane razem ze szkicem, żeby przeżyły restart. */
    val options: Map<String, List<OptionRef>> = emptyMap(),
    /**
     * Ilość z wypowiedzi dla linii zapisanej z 0 g, bo bez produktu nie dało się jej przeliczyć („3 ząbki czosnku”, „2 plastry sera”, „1 puszka”) —
     * klucz = [PendingState.key] nazwy linii. Po wyborze produktu kod przelicza ją na gramy (zamiast zostawić 0 g). Zapis razem z opcjami.
     */
    val pendingQuantities: Map<String, Quantity> = emptyMap()
)

/** Kandydat pozycji „do wyboru”: [id] produktu w bazie i [label] (nazwa pokazana użytkownikowi w chwili zapisu). */
data class OptionRef(val id: Long, val label: String)

/**
 * Kodek opcji szkicu (JSON: {"klucz":[{"id":1,"l":"nazwa"}]}); uszkodzony tekst = brak opcji (pozycje wracają jako „nieznane”, nic nie jest zgadywane).
 * Oczekujące ilości ([KitchenDraft.pendingQuantities]) leżą w tym samym obiekcie pod kluczem [PENDING] — bez zmiany schematu Room; stary zapis bez niego = brak.
 */
object DraftOptionsJson {
    private const val PENDING = "__pending_qty"
    internal const val RECEIPT = "__meal_receipt"

    fun encode(m: Map<String, List<OptionRef>>, pending: Map<String, Quantity> = emptyMap()): String {
        if (m.isEmpty() && pending.isEmpty()) return ""
        val o = org.json.JSONObject()
        for ((k, v) in m) o.put(k, org.json.JSONArray().also { a -> v.forEach { a.put(org.json.JSONObject().put("id", it.id).put("l", it.label)) } })
        if (pending.isNotEmpty()) o.put(PENDING, org.json.JSONObject().also { p ->
            for ((k, q) in pending) p.put(k, org.json.JSONObject().apply {
                q.grams?.let { put("g", it) }; q.pieces?.let { put("p", it) }; q.measure?.let { put("m", it) }
                q.eggSize?.let { put("e", it.name) }; q.unitOnly?.let { put("u", it) }
            })
        })
        return o.toString()
    }

    fun decode(s: String?): Map<String, List<OptionRef>> {
        if (s.isNullOrBlank()) return emptyMap()
        return runCatching {
            val o = org.json.JSONObject(s); val out = LinkedHashMap<String, List<OptionRef>>()
            for (k in o.keys()) {
                if (k == PENDING || k == RECEIPT) continue
                val a = o.getJSONArray(k)
                out[k] = (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { OptionRef(it.getLong("id"), it.optString("l")) } }
            }
            out
        }.getOrDefault(emptyMap())
    }

    fun decodePending(s: String?): Map<String, Quantity> {
        if (s.isNullOrBlank()) return emptyMap()
        return runCatching {
            val p = org.json.JSONObject(s).optJSONObject(PENDING) ?: return emptyMap()
            p.keys().asSequence().associateWith { k ->
                val q = p.getJSONObject(k)
                fun d(n: String) = if (q.has(n) && !q.isNull(n)) q.getDouble(n) else null
                fun t(n: String) = if (q.has(n) && !q.isNull(n)) q.getString(n) else null
                Quantity(d("g"), d("p"), t("m"), t("e")?.let { e -> EggSize.entries.firstOrNull { it.name == e } }, t("u"))
            }
        }.getOrDefault(emptyMap())
    }
}

/** Tytuł rozmowy tworzony automatycznie z pierwszej wiadomości użytkownika. */
object ConversationTitle {
    const val DEFAULT = "Nowa rozmowa"
    /** Tytuł do pokazania, gdy rozmowa nie ma jawnej nazwy. */
    const val UNNAMED_LABEL = "Nowy szkic"
    /** Tytuł do pokazania: jawna nazwa albo „Nowy szkic · 26 lis, 13:41” (data i godzina utworzenia, gdy znana) — rozmowy bez nazwy da się odróżnić. */
    fun display(title: String, createdAtMs: Long = 0L, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        if (title.isNotBlank() && title != DEFAULT) return title
        if (createdAtMs <= 0L) return UNNAMED_LABEL
        val c = java.util.Calendar.getInstance(zone).apply { timeInMillis = createdAtMs }
        return "$UNNAMED_LABEL · ${c.get(java.util.Calendar.DAY_OF_MONTH)} ${MONTHS[c.get(java.util.Calendar.MONTH)]}, %02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
    }
    private val MONTHS = listOf("sty", "lut", "mar", "kwi", "maj", "cze", "lip", "sie", "wrz", "paź", "lis", "gru")
    private const val MAX = 40

    fun from(firstUserText: String): String {
        val clean = firstUserText.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return DEFAULT
        val sentence = clean.split(Regex("(?<=[.!?])\\s")).first().trimEnd('.', '!', '?', ',', ';', ':')
        val base = sentence.ifEmpty { clean }
        if (base.length <= MAX) return base.replaceFirstChar { it.uppercase() }
        val cut = base.take(MAX).substringBeforeLast(' ', base.take(MAX))
        return cut.trimEnd(',', ';', ':', '-').replaceFirstChar { it.uppercase() } + "…"
    }
}
