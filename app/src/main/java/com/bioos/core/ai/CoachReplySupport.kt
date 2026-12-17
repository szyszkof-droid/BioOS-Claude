package com.bioos.core.ai

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Jeden zapisany wpis historii konsultacji z Trenerem AI. */
data class CoachHistoryEntry(
    val id: String,
    val timestampMs: Long,
    val question: String,
    val reply: String,
    val recipient: String = ""
)

/** Czysto-kotlinowy kodek JSON dla lokalnej historii Trenera AI (testowalny na JVM bez Androida). */
object CoachHistoryCodec {
    const val DEFAULT_MAX_ENTRIES = 20

    fun encode(entries: List<CoachHistoryEntry>): String {
        val arr = JSONArray()
        entries.take(DEFAULT_MAX_ENTRIES).forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("timestampMs", e.timestampMs)
                    .put("question", e.question)
                    .put("reply", e.reply)
                    .put("recipient", e.recipient)
            )
        }
        return arr.toString()
    }

    fun decode(raw: String?): List<CoachHistoryEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val q = o.optString("question").trim()
                    val r = o.optString("reply").trim()
                    if (q.isEmpty() || r.isEmpty()) continue
                    add(
                        CoachHistoryEntry(
                            id = o.optString("id").ifBlank { "entry_$i" },
                            timestampMs = o.optLong("timestampMs", 0L),
                            question = q,
                            reply = r,
                            recipient = o.optString("recipient")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun append(
        entries: List<CoachHistoryEntry>,
        entry: CoachHistoryEntry,
        maxEntries: Int = DEFAULT_MAX_ENTRIES
    ): List<CoachHistoryEntry> =
        (listOf(entry) + entries.filterNot { it.id == entry.id }).take(maxEntries.coerceAtLeast(1))

    fun remove(entries: List<CoachHistoryEntry>, id: String): List<CoachHistoryEntry> =
        entries.filterNot { it.id == id }
}

/** Trwałe przechowywanie historii konsultacji Trenera AI na urządzeniu (SharedPreferences). */
class CoachHistoryStore(private val prefs: SharedPreferences) {
    companion object {
        private const val KEY_ENTRIES = "coach_history_v1"
    }

    fun load(): List<CoachHistoryEntry> = CoachHistoryCodec.decode(prefs.getString(KEY_ENTRIES, null))

    fun add(
        question: String,
        reply: String,
        recipient: String = "",
        timestampMs: Long = System.currentTimeMillis()
    ): List<CoachHistoryEntry> {
        val cleanQ = question.trim()
        val cleanR = reply.trim()
        if (cleanQ.isEmpty() || cleanR.isEmpty()) return load()
        val entry = CoachHistoryEntry(
            id = UUID.randomUUID().toString(),
            timestampMs = timestampMs,
            question = cleanQ,
            reply = cleanR,
            recipient = recipient.trim()
        )
        val updated = CoachHistoryCodec.append(load(), entry)
        save(updated)
        return updated
    }

    fun delete(id: String): List<CoachHistoryEntry> {
        val updated = CoachHistoryCodec.remove(load(), id)
        save(updated)
        return updated
    }

    fun clear(): List<CoachHistoryEntry> {
        prefs.edit().remove(KEY_ENTRIES).apply()
        return emptyList()
    }

    private fun save(entries: List<CoachHistoryEntry>) {
        prefs.edit().putString(KEY_ENTRIES, CoachHistoryCodec.encode(entries)).apply()
    }
}

/** Odcinek sformatowanego tekstu w odpowiedzi Trenera AI (bez surowych znaczników Markdown). */
data class CoachInlineSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false
)

sealed interface CoachTextBlock {
    data class Heading(val text: String) : CoachTextBlock
    data class Bullet(val spans: List<CoachInlineSpan>) : CoachTextBlock
    data class Numbered(val number: String, val spans: List<CoachInlineSpan>) : CoachTextBlock
    data class Paragraph(val spans: List<CoachInlineSpan>) : CoachTextBlock
}

data class CoachGuardResult(
    val blocks: List<CoachTextBlock>,
    val plainText: String,
    val warnings: List<String>
)

/**
 * Strażnik i parser odpowiedzi Trenera AI:
 * 1. Parsuje lekki Markdown (nagłówki ###, pogrubienia **, listy wypunktowane i numerowane) do czystych bloków.
 * 2. Wykrywa nieuprawnione recepty na korektę kcal/makro (w BioOS liczy je wyłącznie Check-in tygodniowy)
 *    oraz twierdzenia medyczne/fizjologiczne, pokazując jawne ostrzeżenie użytkownikowi.
 */
object CoachReplyGuard {
    const val KCAL_PRESCRIPTION_WARNING =
        "Odpowiedź AI wspomina o zmianie kalorii lub makroskładników. Liczbowe korekty podaży wylicza wyłącznie cotygodniowy Check-in w zakładce Postępy."

    const val MEDICAL_CLAIM_WARNING =
        "Odpowiedź AI zawiera sformułowanie medyczne lub fizjologiczne. Trener AI nie stawia diagnoz lekarskich — w sprawach zdrowotnych skonsultuj się z lekarzem."

    private val signedKcalDelta = Regex(
        """(?i)(?:^|[\s(])([+−-])\s*\d{2,4}(?:\s*[–-]\s*\d{2,4})?\s*kcal\b"""
    )
    private val verbKcalOrMacroChange = Regex(
        """(?i)\b(?:zwiększ|zmniejsz|dodaj|obetnij|podnieś|obniż|utnij|dołóż|zredukuj|podkręć|podbi[jć]|skoryguj)[^\n.!?]{0,48}\b\d{2,4}\s*(?:kcal|kalori|g\s*(?:białk|węgl|tłuszcz))"""
    )
    private val medicalClaims = Regex(
        """(?i)\b(?:wrażliwość\s+insulinow|insulinoopornoś|niedoczynnoś|nadczynnoś|stan\s+zapaln|zapalenie\s+staw|kortyzol\s+(?:jest|wskazuje)|hormon[a-ząćęłńóśźż]*\s+tarczyc|hipogonadyzm|arytmi[aę]|migotani[ae]\s+przedsionk|diagnoz[aęy]|zespół\s+przetrenowania\s+klinicz)"""
    )
    private val headingRegex = Regex("""^\s{0,3}#{1,6}\s+(.+?)\s*#*\s*$""")
    private val bulletRegex = Regex("""^\s*[-*•]\s+(.+)$""")
    private val numberedRegex = Regex("""^\s*(\d+[.)])\s+(.+)$""")
    private val dividerRegex = Regex("""^\s*([-*_])\1{2,}\s*$""")

    fun analyze(rawReply: String): CoachGuardResult {
        val normalized = rawReply.replace("\r\n", "\n").trim()
        val blocks = parseBlocks(normalized)
        val plain = toPlainText(blocks)
        val warnings = buildList {
            if (signedKcalDelta.containsMatchIn(normalized) || verbKcalOrMacroChange.containsMatchIn(normalized)) {
                add(KCAL_PRESCRIPTION_WARNING)
            }
            if (medicalClaims.containsMatchIn(normalized)) {
                add(MEDICAL_CLAIM_WARNING)
            }
        }
        return CoachGuardResult(blocks = blocks, plainText = plain, warnings = warnings)
    }

    fun parseBlocks(raw: String): List<CoachTextBlock> {
        if (raw.isBlank()) return emptyList()
        val lines = raw.replace("\r\n", "\n").lines()
        val out = mutableListOf<CoachTextBlock>()
        val paraBuf = mutableListOf<String>()

        fun flushPara() {
            if (paraBuf.isNotEmpty()) {
                val joined = paraBuf.joinToString(" ").trim()
                if (joined.isNotEmpty()) out += CoachTextBlock.Paragraph(parseInline(joined))
                paraBuf.clear()
            }
        }

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || dividerRegex.matches(trimmed)) {
                flushPara()
                continue
            }
            val h = headingRegex.matchEntire(trimmed)
            if (h != null) {
                flushPara()
                val title = stripInlineMarkers(h.groupValues[1]).trim()
                if (title.isNotEmpty()) out += CoachTextBlock.Heading(title)
                continue
            }
            val b = bulletRegex.matchEntire(trimmed)
            if (b != null) {
                flushPara()
                out += CoachTextBlock.Bullet(parseInline(b.groupValues[1].trim()))
                continue
            }
            val n = numberedRegex.matchEntire(trimmed)
            if (n != null) {
                flushPara()
                out += CoachTextBlock.Numbered(n.groupValues[1], parseInline(n.groupValues[2].trim()))
                continue
            }
            paraBuf += trimmed
        }
        flushPara()
        return out
    }

    fun parseInline(text: String): List<CoachInlineSpan> {
        if (text.isEmpty()) return emptyList()
        val spans = mutableListOf<CoachInlineSpan>()
        val tokenRegex = Regex("""(\*\*(.+?)\*\*|__(.+?)__|(?<!\x2A)\*(?!\*)([^*]+?)(?<!\x2A)\*(?!\*)|`([^`]+)`)""")
        var cursor = 0
        for (match in tokenRegex.findAll(text)) {
            if (match.range.first > cursor) {
                spans += CoachInlineSpan(text.substring(cursor, match.range.first))
            }
            val bold1 = match.groups[2]?.value
            val bold2 = match.groups[3]?.value
            val italic = match.groups[4]?.value
            val code = match.groups[5]?.value
            when {
                bold1 != null -> spans += CoachInlineSpan(bold1, bold = true)
                bold2 != null -> spans += CoachInlineSpan(bold2, bold = true)
                italic != null -> spans += CoachInlineSpan(italic, italic = true)
                code != null -> spans += CoachInlineSpan(code, bold = true)
            }
            cursor = match.range.last + 1
        }
        if (cursor < text.length) {
            spans += CoachInlineSpan(text.substring(cursor))
        }
        return spans.filter { it.text.isNotEmpty() }
    }

    private fun stripInlineMarkers(text: String): String =
        parseInline(text).joinToString("") { it.text }

    fun toPlainText(blocks: List<CoachTextBlock>): String =
        blocks.joinToString("\n") { block ->
            when (block) {
                is CoachTextBlock.Heading -> block.text
                is CoachTextBlock.Bullet -> "• " + block.spans.joinToString("") { it.text }
                is CoachTextBlock.Numbered -> "${block.number} " + block.spans.joinToString("") { it.text }
                is CoachTextBlock.Paragraph -> block.spans.joinToString("") { it.text }
            }
        }
}
