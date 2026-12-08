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
    val warnings: List<String> = emptyList(),
    /** Etykieta porcji z tekstu, np. „1 saszetka (8 tabletek)” — produkty liczone w porcjach/sztukach (suplementy). */
    val portionLabel: String? = null,
    /** Pary „nazwa → wartość” dopasowane po kolejności (podgląd) i pozycje, których nie śledzimy (zwinięty blok „pominięte”). */
    val pairs: List<PairedRow> = emptyList(),
    val skipped: List<SkippedRow> = emptyList(),
    /** Komunikaty o sekcjach, których nie dało się sparować (niezgodna liczba nazw i wartości). */
    val pairProblems: List<String> = emptyList(),
    /** Jednostka kolumny „na 100”: „g” albo „ml” (etykiety płynów: „W 100 ml”). */
    val per100Unit: String = "g",
    /** Wielkość porcji z nagłówka/tekstu i jej jednostka („15” + „ml”); [portionG] zostaje tylko dla porcji w gramach. */
    val portionSize: Double? = null,
    val portionSizeUnit: String? = null,
    val explicitPortionHeader: Boolean = false
) {
    val isEmpty: Boolean get() = per100.isEmpty() && perPortion.isEmpty() && portionG == null && packageG == null && pieceG == null && pairs.isEmpty()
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
    private val HEADER_100 = Regex("""(?:na|w|per|/)?\s*100\s*(g|ml)\b""")
    /** „1 porcja (15 ml)”, „porcja 15 ml” bez przyimka (nagłówek kolumny). */
    private val HEADER_PORTION_D = Regex("""(?:^|\s)(?:1\s+)?porcj\w*\s*\(?\s*$NUM\s*(g|ml)\b""")
    private val PORTION_SIZE = Regex("""(?:porcj\w*|portion\w*|serving\w*)[^0-9\n]{0,18}$NUM\s*(g|ml)""")
    /** Typowe pomyłki OCR w nagłówkach (po złożeniu do małych liter): „l00 ml”, „1OO ml”, „100 mi”. */
    private fun headerNorm(s: String): String = s
        .replace(Regex("""\b[1li|][0o][0o]\s*(g|ml|m[1li|])\b"""), "100 $1")
        .replace(Regex("""(\d)\s*m[1i|]\b"""), "$1 ml")
    private val HEADER_PORTION_A = Regex("""(?:na|w|per)\s+(?:1\s+)?(?:porcj\w*|portion\w*|serving\w*)(?:\s*\(?\s*$NUM\s*(g|ml))?""")
    private val HEADER_PORTION_C = Regex("""(?:serving size|amount per dose|wielkosc porcji|rozmiar porcji|zalecana porcja dzienna)""")
    private val SUPPLEMENT_UNITS = Regex("""tablet|capsule|saszet|sachet|kaps|softgel|tabletk|drazet""")
    private val PORTION_LABEL = Regex("""(?i)(?:serving size|wielko[sś][cć] porcji|rozmiar porcji|porcja|w 1 porcji|na 1 porcj[eę])\s*[:=\-]?\s*(\d+(?:[.,]\d+)?\s*(?:saszetk\w*|sachets?|packets?|tabletk\w*|tablets?|kapsu[lł]k\w*|capsules?|softgels?|dra[zż]etk\w*|miark\w*|scoops?)(?:\s*\(([^)]{1,30})\))?)""")
    private val PORTION_LABEL_BARE = Regex("""(?i)\b(\d+(?:[.,]\d+)?\s*(?:saszetk\w*|sachets?)(?:\s*\(([^)]{1,30})\))?)""")
    private val SKIP_NOISE = Regex("""netto|porcj|serving|opakowan|100 ?g|100 ?ml|kcal|kj\b|wartosc|nutrition|amount|zawarto|sztuk|waga|masa|gramatura""")
    private val SKIP_LINE = Regex("""^([a-z][a-z .()/-]{2,40}?)\s+([<>]?\d[\d.,]*\s*(?:mg|mcg|ug|g|iu))\b""")
    private val PERCENT_TAIL = Regex("""\s*\d+[.,]?\d*\s*%.*$""")
    private val HEADER_PORTION_B = Regex("""(?:porcj\w*|portion\w*|serving\w*)\s*\(\s*$NUM\s*(g|ml)\s*\)""")
    private val PORTION_G = Regex("""(?:porcj\w*|portion\w*|serving\w*)[^0-9\n]{0,18}$NUM\s*(g|ml)""")
    private val PACKAGE_G = Regex("""(?:zawartosc netto|masa netto|waga netto|netto|net weight|net wt|zawartosc opakowania)[^0-9\n]{0,14}$NUM\s*(kg|g|ml|l)\b""")
    private val PER_PACK = Regex("""(?:opakowanie zawiera|w opakowaniu)[^0-9\n]{0,14}$NUM\s*porcj|$NUM\s*porcj\w*\s*w\s*opakowaniu""")
    private val PIECE_G = Regex("""sztuk\w*[^0-9\n]{0,12}$NUM\s*g\b""")

    private data class Row(val field: LabelField?, val salt: Boolean, val keywordEnd: Int)

    /** Pole dla nazwy pozycji (po normalizacji tekstu); null = nie śledzimy. Sól zwraca [LabelField.SODIUM] (przeliczana z soli). */
    fun fieldFor(foldedName: String): LabelField? = rowOf(foldedName)?.let { it.field ?: if (it.salt) LabelField.SODIUM else null }

    private fun rowOf(line: String): Row? {
        // kolejność ma znaczenie: „nasycone” przed „tłuszcz”, „cukry” przed „węglowodany” itd.
        val table = listOf(
            Regex("""^\W*(?:w tym\s*)?(?:kwasy tluszczowe\s*)?nasycon\w*|^\W*(?:w tym\s*)?(?:saturat\w*)|^\W*w tym kwasy tluszczowe nasycone""") to LabelField.SATURATED,
            Regex("""^\W*(?:w tym\s*)?cukr\w*|^\W*(?:of which\s*)?sugars?""") to LabelField.SUGARS,
            Regex("""^\W*(?:wartosc energetyczna|energia|energy|calories|kalori\w*)""") to LabelField.KCAL,
            Regex("""^\W*tluszcz\w*|^\W*(?:total\s+)?fat\b""") to LabelField.FAT,
            Regex("""^\W*weglowodan\w*|^\W*(?:total\s+)?carbohydrate\w*""") to LabelField.CARBS,
            Regex("""^\W*blonnik\w*|^\W*(?:dietary\s+)?fib(?:re|er)\b""") to LabelField.FIBER,
            Regex("""^\W*bialk\w*|^\W*protein\w*""") to LabelField.PROTEIN,
            Regex("""^\W*sod\w*|^\W*sodium""") to LabelField.SODIUM,
            Regex("""^\W*potas\w*|^\W*potassium""") to LabelField.POTASSIUM,
            Regex("""^\W*magnez\w*|^\W*magnesium""") to LabelField.MAGNESIUM,
            Regex("""^\W*cynk\w*|^\W*zinc""") to LabelField.ZINC,
            Regex("""^\W*selen\w*""") to LabelField.SELENIUM,
            Regex("""^\W*(?:witamina|vitamin)\s*d\d?\b""") to LabelField.VITAMIN_D,
            Regex("""^\W*(?:witamina|vitamin)\s*b\s*12\b|^\W*kobalamin\w*""") to LabelField.VITAMIN_B12,
            Regex("""^\W*(?:witamina|vitamin)\s*c\b|^\W*kwas askorbinowy""") to LabelField.VITAMIN_C,
            Regex("""^\W*(?:witamina|vitamin)\s*e\b|^\W*tokoferol\w*|^\W*tocopherol\w*""") to LabelField.VITAMIN_E,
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
        val rawLines = raw.replace('\u00A0', ' ').lines()
        val foldedLines = t.lines()
        // nazwy i wartości w osobnych blokach (albo na osobnych zdjęciach): dopasowanie po kolejności, tylko przy zgodnej liczbie pozycji w sekcji
        val order = if (rawLines.size == foldedLines.size) LabelSections.pairByOrder(foldedLines, rawLines) else OrderPairing(emptyList(), emptySet(), emptyList())
        val pairLines = order.pairs.map { PolishText.fold((it.name + " " + it.value).replace('µ', 'u').replace('μ', 'u')) }
        // „Tłuszcz 12 g w tym kwasy nasycone 3 g” w jednej linii → dwa wiersze
        val lines = (foldedLines.filterIndexed { i, _ -> i !in order.consumed } + pairLines).flatMap { it.split(Regex("""(?=\bw tym\b)""")) }.map { it.trim() }.filter { it.isNotEmpty() }
        val warnings = ArrayList<String>()

        // kolumny: kolejność znaczników w wierszach nagłówka (bez słów kluczowych wierszy tabeli)
        val seen = ArrayList<LabelColumn>()
        var headerPortionG: Double? = null
        var per100Unit: String? = null
        var headerPortionSize: Double? = null; var headerPortionUnit: String? = null
        for (rawLine in lines) {
            if (rowOf(rawLine) != null) continue
            val line = headerNorm(rawLine)
            val marks = ArrayList<Pair<Int, LabelColumn>>()
            HEADER_100.findAll(line).forEach { marks += it.range.first to LabelColumn.PER_100; if (per100Unit == null) per100Unit = it.groupValues[1] }
            for (re in listOf(HEADER_PORTION_A, HEADER_PORTION_B, HEADER_PORTION_D)) re.findAll(line).forEach { m ->
                marks += m.range.first to LabelColumn.PER_PORTION
                if (headerPortionG == null) headerPortionG = number(m, 1)?.takeIf { m.groupValues[2] == "g" }
                if (headerPortionSize == null) number(m, 1)?.let { headerPortionSize = it; headerPortionUnit = m.groupValues[2].takeIf { u -> u.isNotEmpty() } }
            }
            marks.sortedBy { it.first }.forEach { (_, c) -> if (seen.lastOrNull() != c && c !in seen) seen += c }
        }
        if (seen.isEmpty() && HEADER_PORTION_C.containsMatchIn(t)) seen += LabelColumn.PER_PORTION
        // suplementy (tabletki, saszetki) bez nagłówka „na 100 g”: wartości są na porcję
        var portionAssumed = false
        if (seen.isEmpty() && SUPPLEMENT_UNITS.containsMatchIn(t) && !HEADER_100.containsMatchIn(t)) { seen += LabelColumn.PER_PORTION; portionAssumed = true }
        // brak rozpoznanych nagłówków, ale wiersz energii ma DWIE wartości w kcal (większa, mniejsza): tabela ma dwie kolumny — przyjmujemy [na 100, na porcję] i oznaczamy jako przyjęte (pewność niska)
        var inferredTwo = false
        if (seen.isEmpty() || (seen == listOf(LabelColumn.PER_PORTION) && !portionAssumed)) {
            val kcalRow = lines.firstOrNull { l -> rowOf(l)?.field == LabelField.KCAL }
            val kk = kcalRow?.let { l -> tokens(l.substring(rowOf(l)!!.keywordEnd.coerceAtMost(l.length))).filter { it.unit == "kcal" } }.orEmpty()
            if (kk.size >= 2 && kk[0].v > kk[1].v) { seen.clear(); seen += LabelColumn.PER_100; seen += LabelColumn.PER_PORTION; inferredTwo = true }
        }
        val columns = seen.take(2)
        val assumed = columns.isEmpty() || inferredTwo
        val cols = if (columns.isEmpty()) listOf(LabelColumn.PER_100) else columns

        val per100 = LinkedHashMap<LabelField, Double>(); val perPortion = LinkedHashMap<LabelField, Double>()
        fun put(col: LabelColumn, f: LabelField, v: Double) { (if (col == LabelColumn.PER_100) per100 else perPortion).putIfAbsent(f, v) }
        val saltValues = LinkedHashMap<LabelColumn, Double>()

        fun fill(row: Row, rest: String) {
            val toks = tokens(rest)
            if (toks.isEmpty()) return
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

        val skipped = ArrayList<SkippedRow>()
        val pairLineSet = pairLines.toSet()
        val rawOf = foldedLines.zip(rawLines).toMap()
        for (line in lines) {
            val row = rowOf(line)
            if (row != null) {
                // dla „witamina b12” liczby w nazwie nie liczą się jako wartość: bierzemy tekst po słowie kluczowym
                fill(row, line.substring(row.keywordEnd.coerceAtMost(line.length)))
            } else if (line !in pairLineSet && !SKIP_NOISE.containsMatchIn(line)) {
                SKIP_LINE.find(line)?.let { m ->
                    val shown = rawOf[line]?.let { r -> Regex("""^(.{2,45}?)\s+[<>]?\d""").find(r)?.groupValues?.get(1) } ?: m.groupValues[1]
                    skipped += SkippedRow(shown.trim(), PERCENT_TAIL.replace(m.groupValues[2], "").trim())
                }
            }
        }
        val pairs = order.pairs.map { p ->
            val f = fieldFor(PolishText.fold(p.name))
            if (f == null) skipped += SkippedRow(p.name, PERCENT_TAIL.replace(p.value, "").trim())
            p.copy(field = f)
        }
        if ((LabelField.FOLATE in per100 || LabelField.FOLATE in perPortion) && Regex("""kwas foliowy|folic acid""").containsMatchIn(t) && !t.contains("dfe")) warnings += "Foliany: etykieta podaje kwas foliowy, a normy są w równoważniku folianów (DFE) — wartość może być zaniżona."
        if (pairs.isNotEmpty()) warnings += "Nazwy i wartości w tabeli były w osobnych blokach — sparowano kolejnością; sprawdź każdy wiersz."
        order.problems.forEach { warnings += it }
        // sól → sód (tylko gdy sodu nie podano wprost)
        for ((c, salt) in saltValues) {
            val map = if (c == LabelColumn.PER_100) per100 else perPortion
            if (LabelField.SODIUM !in map) { map[LabelField.SODIUM] = salt * 1000.0 / LabelParams.SALT_PER_SODIUM; warnings += "Sód policzony z soli (sól ÷ 2,5) — przybliżenie." }
        }

        val portionG = headerPortionG ?: PORTION_G.find(t)?.let { m -> number(m, 1)?.takeIf { m.groupValues[2] == "g" } }
        val packageG = PACKAGE_G.find(t)?.let { m -> number(m, 1)?.let { v -> when (m.groupValues[2]) { "kg", "l" -> v * 1000.0; else -> v } } }
        val perPack = PER_PACK.find(t)?.let { m -> number(m, 1) ?: number(m, 2) }
        val pieceG = PIECE_G.find(t)?.let { number(it, 1) }
        val plabel = PORTION_LABEL.find(raw)?.groupValues?.get(1)?.trim()?.replace(Regex("""\s+"""), " ") ?: PORTION_LABEL_BARE.find(raw)?.groupValues?.get(1)?.trim()?.replace(Regex("""\s+"""), " ")
        if (portionAssumed && perPortion.isNotEmpty()) warnings += "Brak nagłówka kolumn, ale to tabletki/saszetki — przyjęto, że wartości są na porcję. Sprawdź."
        if (inferredTwo) warnings += "Nie rozpoznano nagłówków kolumn, ale wiersz energii ma dwie wartości — przyjęto: pierwsza (większa) = na 100, druga = na porcję. Sprawdź."
        else if (assumed && (per100.isNotEmpty())) warnings += "Nie znaleziono nagłówka kolumn („na 100 g” / „na porcję”) — przyjęto, że liczby są na 100 g. Sprawdź."
        if (cols.contains(LabelColumn.PER_PORTION) && !cols.contains(LabelColumn.PER_100)) warnings += "W tabeli są tylko wartości na porcję — przeliczenie na 100 g wymaga wagi porcji."
        val reading = LabelReading(per100, perPortion, portionG, packageG, perPack, pieceG, columns, assumed && per100.isNotEmpty(), null, null, warnings.distinct(), plabel, pairs, skipped.distinctBy { it.name.lowercase() }, order.problems)
        val sizeMatch = PORTION_SIZE.find(t)
        val psize = headerPortionSize ?: sizeMatch?.let { number(it, 1) }
        val punit = if (headerPortionSize != null) headerPortionUnit else sizeMatch?.groupValues?.get(2)
        return reading.copy(per100Unit = per100Unit ?: "g", portionSize = psize, portionSizeUnit = punit,
            explicitPortionHeader = !portionAssumed && LabelColumn.PER_PORTION in columns)
    }

    /** Zgadnięcie nazwy produktu z wysokości liter (przód opakowania): najwyższa linia bez cyfr i bez słów tabeli. Tylko propozycja — użytkownik potwierdza. */
    fun guessName(lines: List<OcrLine>): String? = lines
        .filter { l -> val s = l.text.trim(); s.length in 3..60 && s.count { it.isLetter() } >= 3 && s.none { it.isDigit() } && rowOf(PolishText.fold(s)) == null }
        .maxByOrNull { it.height }?.text?.trim()
}
