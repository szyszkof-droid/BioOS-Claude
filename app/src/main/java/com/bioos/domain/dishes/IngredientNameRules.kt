package com.bioos.domain.dishes

import com.bioos.domain.products.PolishText

/**
 * Wydobycie NAZWY składnika z linii przepisu jako KLASY reguł (2026-11-24; pomiar zbioru 3 wykazał, że ok. połowa „nieznanych” to niedoczyszczona fraza, nie błąd rozpoznawacza):
 *  1. przypisy i oznaczenia ([1], *, †);
 *  2. ceny i waluty („$1.41)”, „5 zł”);
 *  3. nawiasy i uwagi (zagnieżdżone, niedomknięte);
 *  4. uwagi po przecinku, średniku, „np.”, „e.g.”, „plus…”, „+ …”;
 *  5. „do smaku / do podania / do smażenia / … ” (przeznaczenie, nie nazwa) i „to taste / to serve / for frying …”;
 *  6. opisy przygotowania na końcu („roughly chopped”, „drobno posiekany”);
 *  7. na początku: liczby, zakresy („3–4”, „125-150ml”), zlepione liczby z jednostkami („50g”), jednostki i miary („łyżka”, „płaska łyżeczka”, „kilka kropli”, „slices”), słowa „opcjonalnie”/„optional”.
 * Każda klasa jest czystą funkcją testowaną syntetycznie (`IngredientNameRulesTest`); nowych słów dopisujemy tylko z błędów z użycia. Ilość liczy osobno [QuantityParser] z całej linii.
 */
object IngredientNameRules {
    private val FOOTNOTE = Regex("""\[\s*\d+\s*]|[*†‡]+""")
    private val PRICE = Regex("""[$£€]\s?\d+(?:[.,]\d+)?\)?|\d+(?:[.,]\d+)?\s?(?:zł|pln|usd|gbp|eur)(?![\p{L}])\)?""", RegexOption.IGNORE_CASE)
    private val INNER_PAREN = Regex("""\([^()]*\)""")
    private val NOTE_MARKERS = Regex("""(?i)\s(?:np\.?|e\.g\.?|i\.e\.?|plus|or more|lub więcej)\s.*$|\s\+\s.*$|\s(?:około|ok\.|ca\.|about|approx\.?)\s.*$|\s(?:po|przed)\s+obrani\p{L}*.*$|\swaga\b.*$|\sz\s+\d+\s+sztuk\p{L}*.*$""")
    private val PURPOSE_PL = Regex("""(?i)\s+do\s+(?:smaku|podania|smażenia|posypania|dekoracji|dekorowania|natłuszczenia|oprószenia|posmarowania|polania|wałkowania|obtoczenia|panierowania|wysmarowania|formy|blaszki|gotowania|moczenia|duszenia|marynowania|zapiekania|grillowania|dolania|dodania|wyrabiania|prószenia|smarowania|zalania|przybrania|ozdoby|ozdobienia|risotto)\b.*$""")
    private val PURPOSE_EN = Regex("""(?i)\s+(?:to taste|to serve|to garnish|to drizzle|for serving|for frying|for dusting|for greasing|for garnish|for garnishing|for brushing|for the pan|as needed|divided|for\s+(?:the\s+)?(?:topping|decorat\p{L}*|dipping|drizzling|sprinkling|rolling|coating|baking\s+sheet|dish|tray|pan)|for\s+(?:the\s+)?\p{L}+ing)\b.*$""")
    private val ADVERB = "(?:roughly|finely|coarsely|thinly|freshly|lightly|well|very|drobno|grubo|cienko|świeżo|dokładnie)"
    private val PREP_EN = "(?:chopped|diced|sliced|minced|grated|crushed|melted|softened|peeled|cubed|halved|quartered|drained|rinsed|torn|beaten|shredded|trimmed|sifted|packed|toasted|crumbled|mashed|pitted|deseeded|seeded)"
    private val PREP_PL = "(?:posiekan\\p{L}*|pokrojon\\p{L}*|starty|starta|starte|utart\\p{L}*|rozdrobnion\\p{L}*|roztopion\\p{L}*|przesian\\p{L}*|obran\\p{L}*|umyt\\p{L}*|odsączon\\p{L}*|rozgniecion\\p{L}*|zmiażdżon\\p{L}*|pokrojone w \\p{L}+)"
    private val TRAILING_PREP = Regex("""(?i)(?:\s+$ADVERB)*\s+(?:$PREP_EN|$PREP_PL)(?:\s+(?:and|i)\s+(?:$PREP_EN|$PREP_PL))*\s*$""")
    private val LEADING_OPTIONAL = Regex("""(?i)^\s*(?:opcjonalnie|optional(?:ly)?|ewentualnie)\s*[:\-–]?\s*""")
    private val RANGE_WORD = Regex("""(?i)(\d)\s+(?:to|do|or|lub|-|–|—)\s+(\d)""")
    private val GLUED = Regex("""^(\d+(?:[.,]\d+)?(?:/\d+)?(?:\s?[-–−]\s?\d+(?:[.,]\d+)?)?)([\p{L}µ]+)\.?$""")
    private val NUMBERISH = Regex("""^[\d/.,½¼¾⅓⅔⅛\-–−x×]+$""")
    /** Liczba zlepiona z jednostką myślnikiem: „6-oz.”, „2-inch” (jednostka po myślniku). */
    private val HYPHEN_UNIT = Regex("""^\d+(?:[.,]\d+)?-([\p{L}]+)\.?$""")
    private val SPACES = Regex("""[\u00a0\u2007\u202f\u2009]""")
    /** Spacjowany myślnik / półpauza / pauza jako separator: „tort - opis”, „mąka - 200 g”, „250 g mąki - około 1,5 szklanki”. */
    private val SPACED_DASH = Regex("""\s[-–—−]\s""")
    private val NUMBER_WORDS = setOf("one", "two", "three", "four", "five", "six", "half", "jeden", "jedna", "jedno", "dwa", "dwie", "trzy", "cztery", "piec", "pol")
    private val SIZE_WORDS = setOf("spora", "duza", "mala", "niewielka", "pelna", "plaska", "czubata")
    /** Przecinek, który NIE jest separatorem dziesiętnym (1,5 kg zostaje; mąka, przesiana się tnie). */
    private val DECIMAL_SAFE_COMMA = Regex("""(?<!\d),|,(?!\d)""")
    private val LABEL = Regex("""^([^:\d]{1,30}):\s*(.+)$""")
    private val SECTION_HEADER = Regex("""(?i)^(?:składniki|skladniki|ingredients)\s*[:\-–—]?\s+(?=.+)""")
    private val NOTE_PART = Regex("""(?i)^(?:więcej\s+do\s+smaku|wiecej\s+do\s+smaku|do\s+smaku|według\s+uznania|wedlug\s+uznania|more\s+to\s+taste|to\s+taste|plus\s+more|opcjonalnie|ewentualnie|optional(?:ly)?)$""")

    /** Słowa (po złożeniu znaków) usuwane z POCZĄTKU nazwy: miary, opakowania, rozmiary i określenia ilości. */
    private val MEASURE_WORDS = setOf(
        "kilka", "kilku", "odrobina", "odrobine", "odrobinke", "sporo", "troche", "okolo", "ok", "garsc", "garsci", "plaska", "plaskie", "czubata", "czubate", "kopiasta", "kopiaste", "gladka", "gladkie",
        "kropla", "krople", "kropli", "kropel", "slice", "slices", "clove", "cloves", "each", "both", "pkg", "package", "packages", "bunch", "bunches", "handful", "handfuls", "sprig", "sprigs",
        "stalk", "stalks", "knob", "splash", "scoop", "scoops", "heaped", "heaping", "level", "rounded", "generous", "scant", "good", "po", "oba", "obie", "packed", "firmly", "loosely", "lightly"
    )

    /** Twarde spacje i cienkie spacje → zwykłe (Java `\\s` ich nie rozpoznaje: „½\u00a0cup” zostawało jednym tokenem). */
    fun normalizeSpaces(s: String) = SPACES.replace(s, " ").replace(Regex("""\s+"""), " ").trim()

    private fun isQuantityToken(t: String, units: Set<String>): Boolean {
        val fold = PolishText.fold(t).trim('.', ':', '-', ',')
        return NUMBERISH.matches(t) || GLUED.matchEntire(t)?.let { PolishText.fold(it.groupValues[2]) in units } == true ||
            HYPHEN_UNIT.matchEntire(t)?.let { PolishText.fold(it.groupValues[1]) in units } == true || fold in units || fold in MEASURE_WORDS
    }

    /** Spacjowany myślnik: lewa strona, gdy ma nazwę (nie same liczby/jednostki); inaczej prawa („200 g - mąka”, „1 - 3 łyżki cukru”). */
    fun splitDash(s: String, units: Set<String>): String {
        val m = SPACED_DASH.find(s) ?: return s
        val left = s.substring(0, m.range.first).trim(); val right = s.substring(m.range.last + 1).trim()
        val hasName = left.split(" ").filter { it.isNotEmpty() }.any { !isQuantityToken(it, units) && !PolishText.fold(it).trim('.', ':', ',') .let { f -> f in NUMBER_WORDS } }
        return if (hasName) left else right
    }

    /** Ilość PO nazwie: „oliwa 4 łyżki”, „masło 30 g”, „gałka spora szczypta” (liczba + jednostka na końcu; „typ 500”, „30%” zostają — brak jednostki). */
    fun stripTrailingQuantity(tokens: MutableList<String>, units: Set<String>) {
        while (tokens.size > 2) {
            val last = tokens.last(); val prev = tokens[tokens.size - 2]
            val lastUnit = PolishText.fold(last).trim('.', ':', ',') in units
            val glued = GLUED.matchEntire(last)?.let { PolishText.fold(it.groupValues[2]) in units } == true
            when {
                lastUnit && NUMBERISH.matches(prev) -> { tokens.removeAt(tokens.lastIndex); tokens.removeAt(tokens.lastIndex) }
                glued -> tokens.removeAt(tokens.lastIndex)
                lastUnit && PolishText.fold(prev) in SIZE_WORDS -> { tokens.removeAt(tokens.lastIndex); tokens.removeAt(tokens.lastIndex) }
                else -> return
            }
        }
    }

    fun stripFootnotes(s: String) = FOOTNOTE.replace(s, " ")
    fun stripPrices(s: String) = PRICE.replace(s, " ")

    /** Nawiasy: zagnieżdżone usuwane od środka; niedomknięty „(” do końca linii i zbłąkany „)” też. */
    fun stripParens(s: String): String {
        var t = s
        while (INNER_PAREN.containsMatchIn(t)) t = INNER_PAREN.replace(t, " ")
        t = t.replace(Regex("""\([^)]*$"""), " ")
        return t.replace(')', ' ').replace('(', ' ')
    }

    fun cutNotes(s: String) = NOTE_MARKERS.replace(s, "")
    fun cutPurpose(s: String) = PURPOSE_EN.replace(PURPOSE_PL.replace(s, ""), "")
    fun stripTrailingPrep(s: String): String { var t = s; var prev: String; do { prev = t; t = TRAILING_PREP.replace(t, "") } while (t != prev && t.isNotBlank()); return t }
    fun normalizeRanges(s: String) = RANGE_WORD.replace(s) { "${it.groupValues[1]}-${it.groupValues[2]}" }
    fun stripLabel(s: String): String = LABEL.find(s.trim())?.let { m -> if (m.groupValues[1].trim().split(' ').size <= 3) m.groupValues[2] else s } ?: s

    private fun isUnit(token: String, units: Set<String>) = PolishText.fold(token).trim('.', ':', '-', ',') in units

    private val CAN_EN = setOf("can", "cans", "tin", "tins")
    private val CAN_PL = setOf("puszka", "puszki", "puszek", "puszke")

    /**
     * Początek: liczby/zakresy/zlepione liczby z jednostkami/jednostki/miary. [units] = zbiór jednostek (złożone znaki) z [IngredientLine].
     * Opakowanie „puszka/can” NIE jest tylko jednostką: to STAN produktu (pomidory z puszki ≠ świeże), więc zwracamy [Container] i nazwa dostaje „z puszki” / „canned”.
     */
    enum class Container { NONE, CAN_PL, CAN_EN }

    fun stripLeading(tokens: MutableList<String>, units: Set<String>): Container {
        var container = Container.NONE
        while (tokens.size > 1) {
            val t = tokens.first()
            val glued = GLUED.matchEntire(t)
            val fold = PolishText.fold(t).trim('.', ':', '-', ',')
            when {
                NUMBERISH.matches(t) -> tokens.removeAt(0)
                glued != null && (PolishText.fold(glued.groupValues[2]) in units) -> tokens.removeAt(0)
                HYPHEN_UNIT.matchEntire(t)?.let { PolishText.fold(it.groupValues[1]) in units } == true -> tokens.removeAt(0)
                fold in NUMBER_WORDS && tokens.size > 2 && isQuantityToken(tokens[1], units) -> tokens.removeAt(0)
                fold in units || fold in MEASURE_WORDS -> {
                    if (fold in CAN_PL) container = Container.CAN_PL else if (fold in CAN_EN) container = Container.CAN_EN
                    tokens.removeAt(0)
                }
                else -> return container
            }
        }
        return container
    }

    /** Usuwa sklejony nagłówek sekcji z początku linii składnika („Składniki około 700 g wołowiny” → „około 700 g wołowiny”). */
    fun stripSectionHeader(line: String): String = SECTION_HEADER.replace(normalizeSpaces(HtmlText.plain(line)), "").trim()

    /** Nazwa składnika z linii (bez ilości, miar, uwag, cen i opisów przygotowania). */
    fun nameOf(line: String, units: Set<String>): String {
        var s = stripSectionHeader(line)
        s = stripFootnotes(s); s = stripPrices(s); s = stripParens(s); s = normalizeRanges(s)
        s = stripLabel(s)
        s = splitDash(s, units)
        s = DECIMAL_SAFE_COMMA.split(s, 2)[0].substringBefore(';').trim()
        s = cutNotes(s); s = cutPurpose(s)
        s = LEADING_OPTIONAL.replace(s, "")
        s = stripTrailingPrep(s)
        val tokens = s.split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        val container = stripLeading(tokens, units)
        stripTrailingQuantity(tokens, units)
        s = tokens.joinToString(" ").trim(' ', '.', ':', '-', '–')
        if (container != Container.NONE && !Regex("""(?i)puszk|canned|\btinned\b""").containsMatchIn(s)) s = if (container == Container.CAN_PL) "$s z puszki" else "canned $s"
        s = stripTrailingPrep(s).trim(' ', '.', ':', '-', '–')
        s = Regex("""(?i)^(garlic) cloves?$""").replace(s) { it.groupValues[1] }
        return s.ifBlank { line.trim() }.take(80)
    }

    /** Fragmenty będące tylko opisem/modyfikatorem, nie składnikiem („Red onions, sliced” → „sliced”; „Whipped cream, optional” → „optional”). */
    private val MODIFIER_ONLY = setOf("optional", "optionally", "opcjonalnie", "ewentualnie", "sliced", "chopped", "diced", "minced", "grated", "melted", "crushed", "shredded", "softened", "divided",
        "to taste", "do smaku", "for serving", "for garnish", "to serve", "pokrojony", "pokrojona", "posiekany", "posiekana", "starty", "starta", "rozpuszczone", "rozpuszczony", "roztopione", "roztopiony")

    /** Z listy części usuwa fragmenty będące samym modyfikatorem lub uwagą; pusty wynik albo 1 część = to nie jest lista („Red onions, sliced” = jeden składnik). */
    fun dropModifierParts(parts: List<String>): List<String> = parts.filter {
        val f = PolishText.fold(it).trim('.', ':', ',', ' ')
        f !in MODIFIER_ONLY && !NOTE_PART.matches(it.trim().trim('.', ':', ',', ';'))
    }

    /**
     * Linia z DWOMA lub więcej składnikami bez ilości: „lukier: cukier puder, sok z cytryny” (etykieta + lista), „each salt and pepper” (po…/each + „A i B”).
     * Zwraca nazwy albo null (zwykła linia z ilością).
     */
    fun listParts(line: String): List<String>? {
        var t = HtmlText.plain(line).trim().trim('.', ';')
        if (t.isEmpty() || t.any { it.isDigit() } || t.contains('(')) return null
        LABEL.find(t)?.let { m -> if (m.groupValues[1].trim().split(' ').size <= 3) t = m.groupValues[2].trim() }
        t = Regex("""(?i)^(?:each|both|po|oba|obie)\s+""").replace(t, "")
        if (Regex("""(?i)\b(lub|albo|or)\b""").containsMatchIn(t)) return null
        val parts = Regex("""\s*,\s*|\s+(?:i|oraz|and)\s+""", RegexOption.IGNORE_CASE).split(t).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size !in 2..4 || parts.any { it.split(' ').size > 4 || it.length < 3 }) return null
        if (parts.any { Regex("""(?i)(an[aey]|on[aey]|ęt[aey])$""").containsMatchIn(it) }) return null
        return parts
    }

    /**
     * Rozdziela złożoną linię z kilkoma składnikami lub przyprawami (także z ich własnymi ilościami), np.:
     *  - „przyprawy: pół łyżeczki pieprzu; płaska łyżeczka słodkiej papryki”
     *  - „przyprawy: pieprz mielony, papryka wędzona, czosnek granulowany i majeranek”
     * Zwraca osobne części albo null dla pojedynczego składnika.
     */
    fun splitCompoundLine(line: String): List<String>? {
        val cleaned = stripSectionHeader(line).trim().trimEnd('.', ';')
        if (cleaned.isEmpty()) return null
        val labelMatch = LABEL.find(cleaned)?.takeIf { it.groupValues[1].trim().split(' ').size <= 3 }
        val hasLabel = labelMatch != null
        val body = (labelMatch?.groupValues?.get(2) ?: cleaned).trim()
        if (';' in body) {
            val raw = body.split(Regex("""\s*;\s*""")).map { it.trim() }.filter { it.isNotEmpty() }
            val kept = dropModifierParts(raw).filter { part ->
                val name = IngredientLine.nameOf(part)
                name.any { it.isLetter() } && name.length >= 3
            }
            return if (kept.size in 2..10) kept else null
        }
        if (hasLabel && !Regex("""(?i)\b(lub|albo|or)\b""").containsMatchIn(body)) {
            val raw = Regex("""\s*(?:(?<!\d),|,(?!\d))\s*|\s+(?:i|oraz|and)\s+""", RegexOption.IGNORE_CASE)
                .split(body).map { it.trim() }.filter { it.isNotEmpty() }
            val kept = dropModifierParts(raw).filter { part ->
                val words = part.split(Regex("""\s+""")).filter { it.isNotEmpty() }
                val name = IngredientLine.nameOf(part)
                words.size <= 8 && name.any { it.isLetter() } && name.length >= 3
            }
            if (kept.size in 2..10) return kept
        }
        return listParts(cleaned)
    }
}
