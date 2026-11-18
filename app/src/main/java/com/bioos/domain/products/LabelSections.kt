package com.bioos.domain.products

/** Para „nazwa → wartość” z podglądu: [byOrder] = dopasowano po kolejności (nazwy i wartości były w osobnych blokach / na osobnych zdjęciach). */
data class PairedRow(val section: String?, val name: String, val value: String, val field: LabelField?, val byOrder: Boolean)

/** Pozycja z tabeli, której nie śledzimy (np. mangan): pokazywana w zwiniętym bloku, nigdy zapisywana. */
data class SkippedRow(val name: String, val value: String)

data class OrderPairing(
    val pairs: List<PairedRow>,
    /** Indeksy wierszy tekstu zużytych na pary (nazwy i wartości) — parser nie liczy ich drugi raz. */
    val consumed: Set<Int>,
    val problems: List<String>
)

/**
 * Dopasowanie po KOLEJNOŚCI, gdy OCR (albo model) rozdzielił nazwy i wartości tabeli: blok samych nazw + sąsiedni blok samych wartości o TAKIEJ SAMEJ liczbie pozycji
 * = pary w kolejności. Nagłówek sekcji (np. „AF Tablet Complex (4 tablets)”) zamyka blok. Niezgodna liczba → nic nie jest parowane, tylko komunikat „do poprawy”.
 */
object LabelSections {
    private val VALUE_ONLY = Regex("""^[<>≤\s]*\d[\d.,]*\s*(?:kcal|kj|mg|mcg|ug|iu|g)\b(?:[\s/<>≤\d.,%()*]|kcal|kj|mg|mcg|ug|iu|g|α-?te|a-?te|dfe|rae)*$""")
    private val PERCENT_ONLY = Regex("""^[\s\d.,*<>≤]*%[\s*]*$""")
    private val HEADER = Regex("""\(\s*\d+\s*(?:tablet|tab\b|kaps|capsule|caps\b|softgel|saszet|sachet|miark|scoop|drazet)\w*\s*\)""")
    private val NOISE = Regex("""supplement facts|dietary supplement|suplement diety|amount|per serving|% ?nrv|nrv|% ?rws|rws|% ?dv|daily value|serving|porcj|na 100|w 100|wartosc odzywcza|wartosci odzywcze|informacje|nutrition|skladnik|ingredient|direction|warning|ostrzez|zalecane|stosowanie|dawkowanie|^\W*$|^\*""")
    private val LETTERS = Regex("""\p{L}""")

    private enum class Kind { NAME, VALUE, HEADER, IGNORE }

    private fun kind(folded: String): Kind {
        val s = folded.trim()
        if (s.isEmpty()) return Kind.IGNORE
        if (PERCENT_ONLY.matches(s)) return Kind.IGNORE
        if (VALUE_ONLY.matches(s)) return Kind.VALUE
        if (NOISE.containsMatchIn(s)) return Kind.IGNORE
        if (HEADER.containsMatchIn(s)) return Kind.HEADER
        if (s.length > 55 || s.count { LETTERS.matches(it.toString()) } < 3) return Kind.IGNORE
        if (NOISE.containsMatchIn(s)) return Kind.IGNORE
        if (Regex("""\d+(?:[.,]\d+)?\s*(?:kcal|kj|mg|mcg|ug|iu|g|ml)\b""").containsMatchIn(s)) return Kind.IGNORE   // wiersz z wartością w linii — obsługuje go zwykły parser
        return Kind.NAME
    }

    private data class Run(val kind: Kind, val header: String?, val idx: MutableList<Int> = mutableListOf())

    /** [folded] i [raw] to te same wiersze (po normalizacji i oryginalne — do wyświetlenia). */
    fun pairByOrder(folded: List<String>, raw: List<String>): OrderPairing {
        val runs = ArrayList<Run>(); var header: String? = null
        for (i in folded.indices) {
            when (val k = kind(folded[i])) {
                Kind.HEADER -> { header = raw[i].trim(); runs += Run(Kind.HEADER, header) }
                Kind.IGNORE -> Unit
                Kind.NAME, Kind.VALUE -> {
                    val last = runs.lastOrNull()
                    if (last != null && last.kind == k && last.header == header) last.idx += i else runs += Run(k, header, mutableListOf(i))
                }
            }
        }
        val used = HashSet<Run>(); val pairs = ArrayList<PairedRow>(); val consumed = HashSet<Int>(); val problems = ArrayList<String>()
        fun tryPair(names: Run, values: Run): Boolean {
            if (names.idx.size < 2 || values.idx.size < 2) return false
            if (names.idx.size != values.idx.size) {
                problems += "Sekcja${names.header?.let { " „$it”" } ?: ""}: ${names.idx.size} nazw, ale ${values.idx.size} wartości — nie sparowano; popraw ręcznie albo zrób zdjęcia z nakładaniem (z nagłówkami sekcji)."
                used += names; used += values
                return false
            }
            names.idx.zip(values.idx).forEach { (n, v) -> pairs += PairedRow(names.header, raw[n].trim(), raw[v].trim(), null, true); consumed += n; consumed += v }
            used += names; used += values
            return true
        }
        val content = runs.filter { it.kind != Kind.HEADER }
        for ((pos, r) in content.withIndex()) {
            if (r in used || r.kind != Kind.NAME) continue
            // sąsiedni blok wartości: następny lub poprzedni w kolejności (zdjęcie z wartościami może być przed albo po zdjęciu z nazwami)
            val next = content.getOrNull(pos + 1)?.takeIf { it.kind == Kind.VALUE && it !in used }
            val prev = content.getOrNull(pos - 1)?.takeIf { it.kind == Kind.VALUE && it !in used }
            val candidate = listOfNotNull(next, prev).firstOrNull { it.idx.size == r.idx.size } ?: next ?: prev ?: continue
            tryPair(r, candidate)
        }
        return OrderPairing(pairs, consumed, problems)
    }
}
