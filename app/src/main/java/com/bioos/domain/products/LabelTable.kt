package com.bioos.domain.products

import com.bioos.domain.micro.Micro

/** Parametry odczytu i kontroli etykiet (w jednym miejscu; zmiana = zmiana tu, nie w logice). */
object LabelParams {
    /** Tolerancja zgodności kcal z makro (4·B + 4·W + 9·T): względna, z dolnym progiem bezwzględnym (zaokrąglenia i polialkohole na etykietach). */
    const val KCAL_TOLERANCE = 0.15
    const val KCAL_TOLERANCE_MIN_ABS = 20.0
    /** Różnice mniejsze niż to są uznawane za zgodne odczyty (zaokrąglenia): względnie albo bezwzględnie (zależnie od pola, patrz [LabelField.agreeAbs]). */
    const val AGREE_REL = 0.05
    const val KJ_PER_KCAL = 4.184
    const val SALT_PER_SODIUM = 2.5          // sól = sód × 2,5
    const val VITAMIN_D_IU_PER_UG = 40.0     // 1 µg witaminy D = 40 IU (definicja jednostek)
    const val MAX_PHOTOS = 6
    /** Cukry i tłuszcze nasycone nie mogą przekraczać „rodzica” o więcej niż to (zaokrąglenia), g. */
    const val SUBFIELD_SLACK_G = 0.6
}

/** Pole odczytywane z tabeli wartości odżywczych (na 100 g). [unit] = jednostka zapisu; [micro] = powiązany mikroelement produktu (null = pole tylko do kontroli). */
enum class LabelField(val label: String, val unit: String, val micro: Micro?, val agreeAbs: Double) {
    KCAL("Energia", "kcal", null, 3.0),
    PROTEIN("Białko", "g", null, 0.3),
    FAT("Tłuszcz", "g", null, 0.3),
    SATURATED("w tym nasycone", "g", null, 0.3),
    CARBS("Węglowodany", "g", null, 0.3),
    SUGARS("w tym cukry", "g", null, 0.3),
    FIBER("Błonnik", "g", Micro.FIBER, 0.3),
    SODIUM("Sód", "mg", Micro.SODIUM, 5.0),
    POTASSIUM("Potas", "mg", Micro.POTASSIUM, 5.0),
    MAGNESIUM("Magnez", "mg", Micro.MAGNESIUM, 2.0),
    ZINC("Cynk", "mg", Micro.ZINC, 0.3),
    SELENIUM("Selen", "µg", Micro.SELENIUM, 1.0),
    VITAMIN_D("Witamina D", "IU", Micro.VITAMIN_D, 20.0),
    IRON("Żelazo", "mg", Micro.IRON, 0.3),
    CALCIUM("Wapń", "mg", Micro.CALCIUM, 5.0),
    PHOSPHORUS("Fosfor", "mg", Micro.PHOSPHORUS, 5.0),
    VITAMIN_B12("Witamina B12", "µg", Micro.VITAMIN_B12, 0.2),
    VITAMIN_C("Witamina C", "mg", Micro.VITAMIN_C, 1.0),
    VITAMIN_E("Witamina E", "mg", Micro.VITAMIN_E, 0.3),
    FOLATE("Foliany", "µg", Micro.FOLATE, 5.0);

    val required: Boolean get() = this == KCAL || this == PROTEIN || this == FAT || this == CARBS
    val isMacro: Boolean get() = this == PROTEIN || this == FAT || this == SATURATED || this == CARBS || this == SUGARS || this == FIBER

    companion object { val REQUIRED = values().filter { it.required } }
}

enum class LabelColumn { PER_100, PER_PORTION }

/** Odczyt jednej tabeli/zdjęcia: wartości NA 100 g i NA PORCJĘ osobno (przeliczenia robi dopiero [LabelMerge], z jawną wagą porcji). */
data class LabelReading(
    val per100: Map<LabelField, Double> = emptyMap(),
    val perPortion: Map<LabelField, Double> = emptyMap(),
    val portionG: Double? = null,
    val packageG: Double? = null,
    val portionsPerPack: Double? = null,
    val pieceG: Double? = null,
    /** Kolejność kolumn w tabeli (pusta = nie rozpoznano nagłówków). */
    val columns: List<LabelColumn> = emptyList(),
    /** true = nagłówków kolumn nie znaleziono, a liczby przyjęto jako „na 100 g”. */
    val columnsAssumed: Boolean = false,
    val name: String? = null,
    val brand: String? = null,
    val warnings: List<String> = emptyList()
) {
    val isEmpty: Boolean get() = per100.isEmpty() && perPortion.isEmpty() && portionG == null && packageG == null && pieceG == null
    val hasCore: Boolean get() = LabelField.REQUIRED.all { it in per100 || it in perPortion }
}

/** Linia tekstu z OCR z wysokością (px) — do zgadywania nazwy produktu z zdjęcia przodu opakowania. */
data class OcrLine(val text: String, val height: Float)

/**
 * Parser tekstu z OCR tabeli wartości odżywczych (czysty kod, bez Androida). Rozpoznaje kolumny „na 100 g” i „na porcję”, kJ→kcal, sól→sód,
 * cukry, tłuszcze nasycone, błonnik, witaminy i sole mineralne (mg/µg; „% RWS” jest pomijane). Niczego nie zgaduje: pole bez odczytu zostaje puste.
 */
object LabelTable {
    private const val NUM = """(\d+(?:[.,]\d+)?)"""
    private val VALUE = Regex("""([<>≤]?)\s*$NUM\s*(kcal|kj|mg|mcg|ug|iu|g|ml|%)?""")
    private val HEADER_100 = Regex("""(?:na|w|per|/)?\s*100\s*(?:g|ml)\b""")
    private val HEADER_PORTION_A = Regex("""(?:na|w|per)\s+(?:1\s+)?(?:porcj\w*|portion\w*|serving\w*)(?:\s*\(?\s*$NUM\s*(g|ml))?""")
    private val HEADER_PORTION_B = Regex("""(?:porcj\w*|portion\w*|serving\w*)\s*\(\s*$NUM\s*(g|ml)\s*\)""")
    private val PORTION_G = Regex("""(?:porcj\w*|portion\w*|serving\w*)[^0-9\n]{0,18}$NUM\s*(g|ml)""")
    private val PACKAGE_G = Regex("""(?:zawartosc netto|masa netto|waga netto|netto|net weight|net wt|zawartosc opakowania)[^0-9\n]{0,14}$NUM\s*(kg|g|ml|l)\b""")
    private val PER_PACK = Regex("""(?:opakowanie zawiera|w opakowaniu)[^0-9\n]{0,14}$NUM\s*porcj|$NUM\s*porcj\w*\s*w\s*opakowaniu""")
    private val PIECE_G = Regex("""sztuk\w*[^0-9\n]{0,12}$NUM\s*g\b""")

    private data class Row(val field: LabelField?, val salt: Boolean, val keywordEnd: Int)

    private fun rowOf(line: String): Row? {
        // kolejność ma znaczenie: „nasycone” przed „tłuszcz”, „cukry” przed „węglowodany” itd.
        val table = listOf(
            Regex("""^\W*(?:w tym\s*)?(?:kwasy tluszczowe\s*)?nasycon\w*|^\W*(?:w tym\s*)?(?:saturat\w*)|^\W*w tym kwasy tluszczowe nasycone""") to LabelField.SATURATED,
            Regex("""^\W*(?:w tym\s*)?cukr\w*|^\W*(?:of which\s*)?sugars?""") to LabelField.SUGARS,
            Regex("""^\W*(?:wartosc energetyczna|energia|energy|kalori\w*)""") to LabelField.KCAL,
            Regex("""^\W*tluszcz\w*|^\W*fat\b""") to LabelField.FAT,
            Regex("""^\W*weglowodan\w*|^\W*carbohydrate\w*""") to LabelField.CARBS,
            Regex("""^\W*blonnik\w*|^\W*fib(?:re|er)\b""") to LabelField.FIBER,
            Regex("""^\W*bialk\w*|^\W*protein\w*""") to LabelField.PROTEIN,
            Regex("""^\W*sod\w*|^\W*sodium""") to LabelField.SODIUM,
            Regex("""^\W*potas\w*|^\W*potassium""") to LabelField.POTASSIUM,
            Regex("""^\W*magnez\w*|^\W*magnesium""") to LabelField.MAGNESIUM,
            Regex("""^\W*cynk\w*|^\W*zinc""") to LabelField.ZINC,
            Regex("""^\W*selen\w*""") to LabelField.SELENIUM,
            Regex("""^\W*(?:witamina|vitamin)\s*d\d?\b""") to LabelField.VITAMIN_D,
            Regex("""^\W*(?:witamina|vitamin)\s*b\s*12\b|^\W*kobalamin\w*""") to LabelField.VITAMIN_B12,
            Regex("""^\W*(?:witamina|vitamin)\s*c\b|^\W*kwas askorbinowy""") to LabelField.VITAMIN_C,
            Regex("""^\W*(?:witamina|vitamin)\s*e\b""") to LabelField.VITAMIN_E,
            Regex("""^\W*(?:kwas foliowy|foliany|folate|folic acid)""") to LabelField.FOLATE,
            Regex("""^\W*(?:zelazo|iron)\b""") to LabelField.IRON,
            Regex("""^\W*(?:wapn|calcium)\b""") to LabelField.CALCIUM,
            Regex("""^\W*(?:fosfor|phosph\w*)""") to LabelField.PHOSPHORUS
        )
        for ((re, f) in table) re.find(line)?.let { return Row(f, false, it.range.last + 1) }
        Regex("""^\W*(?:sol|salt)\b""").find(line)?.let { return Row(null, true, it.range.last + 1) }
        return null
    }

    private data class Tok(val v: Double, val unit: String, val lt: Boolean)

    private fun tokens(text: String): List<Tok> = VALUE.findAll(text).mapNotNull { m ->
        val unit = m.groupValues[3]
        if (unit == "%") return@mapNotNull null
        val v = m.groupValues[2].replace(',', '.').toDoubleOrNull() ?: return@mapNotNull null
        Tok(v, unit, m.groupValues[1] == "<" || m.groupValues[1] == "≤")
    }.toList()

    private fun toFieldUnit(f: LabelField, t: Tok): Double? {
        val u = if (t.unit == "mcg") "ug" else t.unit
        return when (f) {
            LabelField.KCAL -> when (u) { "kcal" -> t.v; "kj" -> t.v / LabelParams.KJ_PER_KCAL; else -> null }
            LabelField.PROTEIN, LabelField.FAT, LabelField.SATURATED, LabelField.CARBS, LabelField.SUGARS, LabelField.FIBER ->
                when (u) { "", "g" -> t.v; "mg" -> t.v / 1000.0; "ug" -> t.v / 1_000_000.0; else -> null }
            LabelField.SODIUM, LabelField.POTASSIUM, LabelField.MAGNESIUM, LabelField.ZINC, LabelField.IRON, LabelField.CALCIUM, LabelField.PHOSPHORUS, LabelField.VITAMIN_C, LabelField.VITAMIN_E ->
                when (u) { "mg", "" -> t.v; "g" -> t.v * 1000.0; "ug" -> t.v / 1000.0; else -> null }
            LabelField.SELENIUM, LabelField.VITAMIN_B12, LabelField.FOLATE -> when (u) { "ug", "" -> t.v; "mg" -> t.v * 1000.0; else -> null }
            LabelField.VITAMIN_D -> when (u) { "ug", "" -> t.v * LabelParams.VITAMIN_D_IU_PER_UG; "iu" -> t.v; "mg" -> t.v * 1000.0 * LabelParams.VITAMIN_D_IU_PER_UG; else -> null }
        }
    }

    private fun number(m: MatchResult, group: Int): Double? = m.groupValues[group].replace(',', '.').toDoubleOrNull()

    fun parse(raw: String): LabelReading {
        // µ / μ → u (unikamy zależności od znaków specjalnych); reszta jak w całym kodzie: małe litery bez ogonków
        val t = PolishText.fold(raw.replace('µ', 'u').replace('μ', 'u')).replace(' ', ' ')
        // „Tłuszcz 12 g w tym kwasy nasycone 3 g” w jednej linii → dwa wiersze
        val lines = t.lines().flatMap { it.split(Regex("""(?=\bw tym\b)""")) }.map { it.trim() }.filter { it.isNotEmpty() }
        val warnings = ArrayList<String>()

        // kolumny: kolejność znaczników w wierszach nagłówka (bez słów kluczowych wierszy tabeli)
        val seen = ArrayList<LabelColumn>()
        var headerPortionG: Double? = null
        for (line in lines) {
            if (rowOf(line) != null) continue
            val marks = ArrayList<Pair<Int, LabelColumn>>()
            HEADER_100.findAll(line).forEach { marks += it.range.first to LabelColumn.PER_100 }
            for (re in listOf(HEADER_PORTION_A, HEADER_PORTION_B)) re.findAll(line).forEach { m ->
                marks += m.range.first to LabelColumn.PER_PORTION
                if (headerPortionG == null) headerPortionG = number(m, 1)?.takeIf { m.groupValues[2] == "g" }
            }
            marks.sortedBy { it.first }.forEach { (_, c) -> if (seen.lastOrNull() != c && c !in seen) seen += c }
        }
        val columns = seen.take(2)
        val assumed = columns.isEmpty()
        val cols = if (assumed) listOf(LabelColumn.PER_100) else columns

        val per100 = LinkedHashMap<LabelField, Double>(); val perPortion = LinkedHashMap<LabelField, Double>()
        fun put(col: LabelColumn, f: LabelField, v: Double) { (if (col == LabelColumn.PER_100) per100 else perPortion).putIfAbsent(f, v) }
        val saltValues = LinkedHashMap<LabelColumn, Double>()
        val pendingRows = ArrayList<Row>()           // wiersze bez liczb w tej samej linii (OCR rozdzielił nazwy i wartości)

        fun fill(row: Row, rest: String) {
            val toks = tokens(rest)
            if (toks.isEmpty()) { pendingRows += row; return }
            if (row.field == LabelField.KCAL) {
                val kcal = toks.filter { it.unit == "kcal" }; val kj = toks.filter { it.unit == "kj" }
                cols.forEachIndexed { i, c ->
                    val v = kcal.getOrNull(i)?.v ?: kj.getOrNull(i)?.v?.let { it / LabelParams.KJ_PER_KCAL }
                    if (v != null) { put(c, LabelField.KCAL, Math.round(v).toDouble()); if (kcal.getOrNull(i) == null) warnings += "Podano tylko kJ — przeliczono na kcal (÷ 4,184)." }
                }
                return
            }
            val usable = toks.filter { it.unit != "kcal" && it.unit != "kj" }
            cols.forEachIndexed { i, c ->
                val tk = usable.getOrNull(i) ?: return@forEachIndexed
                if (row.salt) { toFieldUnit(LabelField.PROTEIN, tk)?.let { saltValues[c] = it } ; return@forEachIndexed }
                val f = row.field ?: return@forEachIndexed
                val v = toFieldUnit(f, tk) ?: return@forEachIndexed
                if (tk.lt) { if (f.micro == null || f.isMacro) { put(c, f, 0.0); warnings += "${f.label}: podano „<…” — przyjęto 0." } }
                else put(c, f, v)
            }
        }

        val valueOnly = ArrayList<String>()
        for (line in lines) {
            val row = rowOf(line)
            if (row != null) {
                // dla „witamina b12” liczby w nazwie nie liczą się jako wartość: bierzemy tekst po słowie kluczowym
                fill(row, line.substring(row.keywordEnd.coerceAtMost(line.length)))
            } else if (Regex("""^[<>≤\s\d.,/%()]*(?:(?:kcal|kj|mg|ug|mcg|iu|g)\b[\s/<>≤\d.,%()]*)+$""").containsMatchIn(line) && tokens(line).isNotEmpty()) {
                valueOnly += line
            }
        }
        // wartości w osobnym bloku niż nazwy: parujemy kolejnością, tylko gdy liczby wierszy się zgadzają
        if (pendingRows.isNotEmpty() && per100.size + perPortion.size < 2) {
            val usableLines = valueOnly.filter { tokens(it).isNotEmpty() }
            if (usableLines.size == pendingRows.size) {
                pendingRows.zip(usableLines).forEach { (row, l) -> fill(row, l) }
                warnings += "Nazwy i wartości w tabeli były w osobnych blokach — sparowano kolejnością; sprawdź każdy wiersz."
            }
        }
        // sól → sód (tylko gdy sodu nie podano wprost)
        for ((c, salt) in saltValues) {
            val map = if (c == LabelColumn.PER_100) per100 else perPortion
            if (LabelField.SODIUM !in map) { map[LabelField.SODIUM] = salt * 1000.0 / LabelParams.SALT_PER_SODIUM; warnings += "Sód policzony z soli (sól ÷ 2,5) — przybliżenie." }
        }

        val portionG = headerPortionG ?: PORTION_G.find(t)?.let { m -> number(m, 1)?.takeIf { m.groupValues[2] == "g" } }
        val packageG = PACKAGE_G.find(t)?.let { m -> number(m, 1)?.let { v -> when (m.groupValues[2]) { "kg", "l" -> v * 1000.0; else -> v } } }
        val perPack = PER_PACK.find(t)?.let { m -> number(m, 1) ?: number(m, 2) }
        val pieceG = PIECE_G.find(t)?.let { number(it, 1) }
        if (assumed && (per100.isNotEmpty())) warnings += "Nie znaleziono nagłówka kolumn („na 100 g” / „na porcję”) — przyjęto, że liczby są na 100 g. Sprawdź."
        if (cols.contains(LabelColumn.PER_PORTION) && !cols.contains(LabelColumn.PER_100)) warnings += "W tabeli są tylko wartości na porcję — przeliczenie na 100 g wymaga wagi porcji."
        return LabelReading(per100, perPortion, portionG, packageG, perPack, pieceG, columns, assumed && per100.isNotEmpty(), null, null, warnings.distinct())
    }

    /** Zgadnięcie nazwy produktu z wysokości liter (przód opakowania): najwyższa linia bez cyfr i bez słów tabeli. Tylko propozycja — użytkownik potwierdza. */
    fun guessName(lines: List<OcrLine>): String? = lines
        .filter { l -> val s = l.text.trim(); s.length in 3..60 && s.count { it.isLetter() } >= 3 && s.none { it.isDigit() } && rowOf(PolishText.fold(s)) == null }
        .maxByOrNull { it.height }?.text?.trim()
}
