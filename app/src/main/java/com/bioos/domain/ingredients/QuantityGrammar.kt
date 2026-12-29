package com.bioos.domain.ingredients

import com.bioos.domain.dishes.HouseUnit
import com.bioos.domain.dishes.UnitConv
import com.bioos.domain.products.PolishText

/**
 * Formalna gramatyka ilości w linii składnika (PL i EN): tokenizer + reguły, jedno miejsce zamiast rozproszonych regexów.
 *
 * Tokeny: liczby (całkowite, dziesiętne z kropką lub przecinkiem, ułamki zwykłe i Unicode, mieszane „2 1/2”, „2½”, „2 i 1/2”, „2 and 1/4”, słowne „dwie i pół”, „półtorej”, „pół”),
 * słowa (jednostki, nazwy), nawiasy, myślniki/zakresy („8-10”, „175–200”, „2 to 3”, „2 do 3”), mnożnik („2 x 400 g”).
 * Reguły: [Measure] = liczba [zakres] [mnożnik] [jednostka] [(miara w nawiasie)]; „1 (14-oz) can” = liczba × waga w nawiasie × pojemnik.
 * ZASADA: ilość musi mieć pokrycie w tekście linii — brak liczby, jednostki albo słowa ilościowego daje [ParsedQuantity.hasAmount] = false (nigdy domyślne 1).
 */
enum class PieceUnit { PIECE, CLOVE, SLICE, BUNCH, LEAF, HANDFUL, SPRIG, STALK, HEAD, PACK, CAN, STICK_UNIT, SCOOP }

data class ParsedQuantity(
    val grams: Double? = null,
    val ml: Double? = null,
    val house: HouseUnit? = null,
    val houseCount: Double? = null,
    val pieces: Double? = null,
    val pieceUnit: PieceUnit? = null,
    val range: Boolean = false,
    val approx: Boolean = false,
    val smallAmount: Boolean = false,
    val smallCount: Double? = null,
    val toTaste: Boolean = false,
    val optional: Boolean = false,
    /** Wszystkie liczby z linii (do kontroli pokrycia: liczba od modelu bez odpowiednika tu jest ignorowana). */
    val numbers: List<Double> = emptyList()
) {
    val hasAmount: Boolean get() = grams != null || ml != null || house != null || pieces != null || smallAmount
}

object QuantityGrammar {
    // ---------- tokenizer ----------
    sealed class Tok {
        data class Num(val v: Double, val fraction: Boolean = false) : Tok()
        data class Word(val w: String) : Tok()
        object LP : Tok()
        object RP : Tok()
        object Dash : Tok()
        object Percent : Tok()
        object Sep : Tok()
    }

    private const val UFR = "½¼¾⅓⅔⅛⅜⅝⅞"
    private val UNICODE_FR = mapOf('½' to 0.5, '¼' to 0.25, '¾' to 0.75, '⅓' to 1.0 / 3, '⅔' to 2.0 / 3, '⅛' to 0.125, '⅜' to 0.375, '⅝' to 0.625, '⅞' to 0.875)
    private val TOKEN = Regex("""(\d+)\s*([$UFR])|(\d+)\s+(\d+)/(\d+)|(\d+)/(\d+)|(\d+(?:[.,]\d+)?)|([$UFR])|(\p{L}+(?:['’]\p{L}+)?)|(\()|(\))|([-–—−])|(%)|([,;/:])""")

    private val WORD_NUM = mapOf(
        "jeden" to 1.0, "jedna" to 1.0, "jedno" to 1.0, "jedną" to 1.0, "dwa" to 2.0, "dwie" to 2.0, "trzy" to 3.0, "cztery" to 4.0, "piec" to 5.0, "szesc" to 6.0, "siedem" to 7.0,
        "osiem" to 8.0, "dziewiec" to 9.0, "dziesiec" to 10.0, "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0, "six" to 6.0, "seven" to 7.0, "eight" to 8.0,
        "nine" to 9.0, "ten" to 10.0
    )
    private val HALF_WORDS = setOf("pol", "polowa", "polowe", "polowy", "half")
    private val ONE_HALF_WORDS = setOf("poltora", "poltorej", "poltory", "poltore", "poltoraj")
    private val AND_WORDS = setOf("i", "and")
    private val RANGE_WORDS = setOf("to", "do")
    private val APPROX_WORDS = setOf("okolo", "ok", "ca", "circa", "about", "approx", "approximately", "around", "niecala", "niecale", "niecaly", "scant", "nearly")
    /** Rzeczowniki w liczbie pojedynczej, które bez liczby oznaczają JEDNĄ sztukę („garść rodzynek”, „pęczek pietruszki”, „ząbek czosnku”). */
    private val SINGULAR_PIECES = setOf("miarka", "miarke", "garsc", "peczek", "plaster", "plasterek", "kromka", "zabek", "galazka", "lodyga", "glowka")
    private val MODIFIERS = setOf("heaping", "level", "rounded", "czubata", "czubate", "czubaty", "plaska", "plaskie", "plaski", "gladka", "gladkie", "kopiasta", "kopiaste", "large", "small", "medium")

    fun tokenize(line: String): List<Tok> {
        val s = PolishText.fold(line.replace(' ', ' '))
        val out = ArrayList<Tok>()
        for (m in TOKEN.findAll(s)) {
            val g = m.groupValues
            when {
                g[1].isNotEmpty() -> out += Tok.Num(g[1].toDouble() + (UNICODE_FR[g[2][0]] ?: 0.0))
                g[3].isNotEmpty() -> { val d = g[5].toDouble(); if (d != 0.0) out += Tok.Num(g[3].toDouble() + g[4].toDouble() / d) }
                g[6].isNotEmpty() -> { val d = g[7].toDouble(); if (d != 0.0) out += Tok.Num(g[6].toDouble() / d, fraction = true) }
                g[8].isNotEmpty() -> out += Tok.Num(g[8].replace(',', '.').toDouble())
                g[9].isNotEmpty() -> out += Tok.Num(UNICODE_FR[g[9][0]] ?: 0.0, fraction = true)
                g[10].isNotEmpty() -> out += Tok.Word(g[10].lowercase())
                g[11].isNotEmpty() -> out += Tok.LP
                g[12].isNotEmpty() -> out += Tok.RP
                g[13].isNotEmpty() -> out += Tok.Dash
                g[14].isNotEmpty() -> out += Tok.Percent
                g[15].isNotEmpty() -> out += Tok.Sep
            }
        }
        return numberWords(out)
    }

    /** Słowa liczbowe → liczby („dwie” → 2, „pół” → 0,5, „półtorej” → 1,5), potem łączenie „2 i 1/2”, „dwie i pół”, „2 and 1/4”. */
    private fun numberWords(t: List<Tok>): List<Tok> {
        val a = ArrayList<Tok>()
        for ((i, tok) in t.withIndex()) {
            if (tok is Tok.Word) {
                val w = tok.w
                val next = t.getOrNull(i + 1)
                when {
                    w in HALF_WORDS -> a += Tok.Num(0.5, fraction = true)
                    w in ONE_HALF_WORDS -> a += Tok.Num(1.5)
                    WORD_NUM.containsKey(w) && !(w == "one" && next is Tok.Word && next.w in setOf("of")) -> a += Tok.Num(WORD_NUM.getValue(w))
                    (w == "a" || w == "an") && next is Tok.Word && unitOf(next.w) != null -> a += Tok.Num(1.0)
                    else -> a += tok
                }
            } else a += tok
        }
        // „N i/and ułamek” → suma
        val b = ArrayList<Tok>()
        var i = 0
        while (i < a.size) {
            val x = a[i]
            val y = a.getOrNull(i + 1); val z = a.getOrNull(i + 2)
            if (x is Tok.Num && !x.fraction && y is Tok.Word && y.w in AND_WORDS && z is Tok.Num && z.fraction) { b += Tok.Num(x.v + z.v); i += 3; continue }
            b += x; i++
        }
        return b
    }

    // ---------- jednostki ----------
    enum class Kind { MASS, VOLUME, HOUSE, SMALL, STICK, CONTAINER, PIECE, LENGTH }
    data class Unit(val kind: Kind, val factor: Double = 1.0, val house: HouseUnit? = null, val piece: PieceUnit? = null, val metric: Boolean = true)

    fun unitOf(w: String): Unit? = when {
        w == "g" || w == "gr" || w.startsWith("gram") -> Unit(Kind.MASS, 1.0)
        w == "kg" || w == "kilo" || w.startsWith("kilogram") -> Unit(Kind.MASS, 1000.0)
        w == "dag" || w == "dkg" || w == "deka" || w == "deko" || w.startsWith("dekagram") -> Unit(Kind.MASS, 10.0)
        w == "oz" || w == "ounce" || w == "ounces" || w.startsWith("uncj") || w.startsWith("uncy") -> Unit(Kind.MASS, UnitConv.OZ_G, metric = false)
        w == "lb" || w == "lbs" || w == "pound" || w == "pounds" || w.startsWith("funt") -> Unit(Kind.MASS, UnitConv.LB_G, metric = false)
        w == "ml" || w.startsWith("mililitr") || w.startsWith("millilit") -> Unit(Kind.VOLUME, 1.0)
        w == "l" || w.startsWith("litr") || w == "liter" || w == "liters" || w == "litre" || w == "litres" -> Unit(Kind.VOLUME, 1000.0)
        w == "dl" || w.startsWith("decylitr") -> Unit(Kind.VOLUME, 100.0)
        w == "cl" -> Unit(Kind.VOLUME, 10.0)
        w == "pint" || w == "pints" || w == "pt" -> Unit(Kind.VOLUME, 473.176, metric = false)
        w == "quart" || w == "quarts" || w == "qt" -> Unit(Kind.VOLUME, 946.353, metric = false)
        w == "gallon" || w == "gallons" || w == "gal" -> Unit(Kind.VOLUME, 3785.41, metric = false)
        w.startsWith("szklank") || w == "szkl" -> Unit(Kind.HOUSE, house = HouseUnit.GLASS)   // „szkl.” — skrót szklanki w przepisach
        w.startsWith("lyzeczk") || w == "teaspoon" || w == "teaspoons" || w == "tsp" || w == "tsps" -> Unit(Kind.HOUSE, house = HouseUnit.TSP)
        w.startsWith("lyzk") || w == "lyzek" || w == "tablespoon" || w == "tablespoons" || w == "tbsp" || w == "tbsps" || w == "tbs" || w == "tbl" -> Unit(Kind.HOUSE, house = HouseUnit.TBSP)
        w == "cup" || w == "cups" || w == "kubek" || w.startsWith("kubk") -> Unit(Kind.HOUSE, house = HouseUnit.CUP)
        w.startsWith("szczypt") || w == "pinch" || w == "pinches" || w == "dash" || w == "dashes" || w.startsWith("odrobin") || w == "troche" || w == "trochu" -> Unit(Kind.SMALL)
        w == "stick" || w == "sticks" -> Unit(Kind.STICK)
        w == "can" || w == "cans" || w == "tin" || w == "tins" || w.startsWith("puszk") -> Unit(Kind.CONTAINER, piece = PieceUnit.CAN)
        w == "jar" || w == "jars" || w == "package" || w == "packages" || w == "pkg" || w == "packet" || w == "packets" || w == "bottle" || w == "bottles" || w == "box" ||
            w.startsWith("opakowan") || w.startsWith("sloik") || w.startsWith("saszetk") || w.startsWith("torebk") || w.startsWith("kostk") || w.startsWith("butelk") -> Unit(Kind.CONTAINER, piece = PieceUnit.PACK)
        w.startsWith("zabek") || w.startsWith("zabk") || w.startsWith("zabkow") || w == "clove" || w == "cloves" -> Unit(Kind.PIECE, piece = PieceUnit.CLOVE)
        w.startsWith("plast") || w.startsWith("kromk") || w == "slice" || w == "slices" -> Unit(Kind.PIECE, piece = PieceUnit.SLICE)
        w.startsWith("pecz") || w == "bunch" || w == "bunches" -> Unit(Kind.PIECE, piece = PieceUnit.BUNCH)
        w.startsWith("lisc") || w == "leaf" || w == "leaves" -> Unit(Kind.PIECE, piece = PieceUnit.LEAF)
        w in setOf("miarka", "miarke", "miarki", "miarek", "miarkami") -> Unit(Kind.PIECE, piece = PieceUnit.SCOOP)
        w.startsWith("garsc") || w == "handful" || w == "handfuls" -> Unit(Kind.PIECE, piece = PieceUnit.HANDFUL)
        w.startsWith("galazk") || w == "sprig" || w == "sprigs" -> Unit(Kind.PIECE, piece = PieceUnit.SPRIG)
        w.startsWith("lodyg") || w == "stalk" || w == "stalks" -> Unit(Kind.PIECE, piece = PieceUnit.STALK)
        w.startsWith("glowk") || w == "head" || w == "heads" -> Unit(Kind.PIECE, piece = PieceUnit.HEAD)
        w == "szt" || w.startsWith("sztuk") || w == "piece" || w == "pieces" || w == "pc" || w == "pcs" -> Unit(Kind.PIECE, piece = PieceUnit.PIECE)
        w == "inch" || w == "inches" || w == "cm" || w == "mm" -> Unit(Kind.LENGTH)
        else -> null
    }

    // ---------- reguły ----------
    private data class Measure(val value: Double, val hi: Double?, val unit: Unit?, val approx: Boolean, val inParen: Boolean)

    fun parse(line: String): ParsedQuantity {
        val toks = tokenize(line)
        val folded = PolishText.fold(line)
        val optional = OPTIONAL.containsMatchIn(folded)
        val numbers = toks.filterIsInstance<Tok.Num>().map { it.v }
        val measures = ArrayList<Measure>()
        var approxNext = false
        var toTaste = false
        var tasteSmall = false
        val leadingIdx = firstContentIndex(toks)
        var i = 0
        var depth = 0
        while (i < toks.size) {
            val t = toks[i]
            when {
                t is Tok.LP -> depth++
                t is Tok.RP -> if (depth > 0) depth--
                t is Tok.Word && t.w in APPROX_WORDS -> approxNext = true
                t is Tok.Word && t.w == "taste" && toks.getOrNull(i - 1).let { it is Tok.Word && it.w == "to" } -> tasteSmall = true
                t is Tok.Word && t.w == "smaku" && toks.getOrNull(i - 1).let { it is Tok.Word && it.w == "do" } -> tasteSmall = true
                t is Tok.Num -> {
                    if (toks.getOrNull(i + 1) is Tok.Percent) { i += 2; continue }
                    var j = i + 1
                    var hi: Double? = null
                    var value = t.v
                    // zakres: N - M / N to M / N do M (także „8-10”, „175–200”)
                    val sep = toks.getOrNull(j)
                    val afterSep = toks.getOrNull(j + 1)
                    if ((sep is Tok.Dash || sep is Tok.Word && sep.w in RANGE_WORDS) && afterSep is Tok.Num && toks.getOrNull(j + 2) !is Tok.Percent) { hi = afterSep.v; j += 2 }
                    // mnożnik: 2 x 400 g
                    var mult = 1.0
                    val mx = toks.getOrNull(j); val mn = toks.getOrNull(j + 1)
                    if (mx is Tok.Word && mx.w == "x" && mn is Tok.Num) { mult = value; value = mn.v; j += 2 }
                    // jednostka (także „14-oz”: myślnik jako łącznik)
                    if (toks.getOrNull(j) is Tok.Dash && toks.getOrNull(j + 1) is Tok.Word && unitOf((toks[j + 1] as Tok.Word).w) != null) j++
                    var unitTok = toks.getOrNull(j) as? Tok.Word
                    var unit = unitTok?.let { unitOf(it.w) }
                    if (unitTok != null && unitTok.w == "fl" && (toks.getOrNull(j + 1) as? Tok.Word)?.w.let { it == "oz" || it == "ounce" || it == "ounces" }) { unit = Unit(Kind.VOLUME, UnitConv.FL_OZ_ML, metric = false); j++ }
                    if (unitTok != null && unitTok.w == "fluid" && (toks.getOrNull(j + 1) as? Tok.Word)?.w.let { it == "ounce" || it == "ounces" }) { unit = Unit(Kind.VOLUME, UnitConv.FL_OZ_ML, metric = false); j++ }
                    if (unit != null) j++
                    // pojemnik z wagą w nawiasie: „1 (14-oz) can” (liczba, nawias, pojemnik) i „2 cans (15 ounce)” (liczba, pojemnik, nawias) = liczba × waga
                    if (unit == null && toks.getOrNull(j) is Tok.LP) {
                        val close = (j + 1 until toks.size).firstOrNull { toks[it] is Tok.RP }
                        if (close != null) {
                            val inner = innerMeasure(toks.subList(j + 1, close))
                            val container = (toks.getOrNull(close + 1) as? Tok.Word)?.let { unitOf(it.w) }
                            if (inner != null && inner.unit != null && inner.unit.kind in setOf(Kind.MASS, Kind.VOLUME) && container != null && container.kind == Kind.CONTAINER) {
                                measures += Measure(value * mult * inner.value, hi?.let { it * mult * inner.value }, inner.unit, approxNext, depth > 0)
                                approxNext = false; i = close + 2; continue
                            }
                        }
                    } else if (unit != null && unit.kind == Kind.CONTAINER && toks.getOrNull(j) is Tok.LP) {
                        val close = (j + 1 until toks.size).firstOrNull { toks[it] is Tok.RP }
                        val inner = close?.let { innerMeasure(toks.subList(j + 1, it)) }
                        if (close != null && inner != null && inner.unit != null && inner.unit.kind in setOf(Kind.MASS, Kind.VOLUME)) {
                            measures += Measure(value * mult * inner.value, hi?.let { it * mult * inner.value }, inner.unit, approxNext, depth > 0)
                            approxNext = false; i = close + 1; continue
                        }
                    }
                    val isLeading = i <= leadingIdx + 1 && depth == 0
                    if (unit != null) {
                        if (unit.kind != Kind.LENGTH) measures += Measure(value * mult, hi?.times(mult), unit, approxNext, depth > 0)
                    } else if (isLeading && value > 0.0) {
                        // „2 jajka”: sztuki bez jednostki, tylko na początku linii; jednostka sztuki może stać za przymiotnikiem lub nazwą („2 bay leaves”, „4 garlic cloves”, „2 large cloves”)
                        val ahead = (j until minOf(j + 3, toks.size)).takeWhile { toks[it] is Tok.Word }.firstNotNullOfOrNull { k -> unitOf((toks[k] as Tok.Word).w)?.takeIf { u -> u.kind == Kind.PIECE } }
                        measures += Measure(value * mult, hi?.times(mult), ahead, approxNext, depth > 0)
                    }
                    approxNext = false
                    i = j; continue
                }
                t is Tok.Word && (unitOf(t.w)?.kind.let { it == Kind.HOUSE || it == Kind.SMALL || it == Kind.CONTAINER || it == Kind.STICK } || t.w in SINGULAR_PIECES || t.w == "kilo" || t.w == "kilogram") && i <= leadingIdx + 1 && depth == 0 &&
                    toks.subList(0, i).none { it is Tok.Num } -> {
                    val u = unitOf(t.w)!!
                    // jednostka bez liczby na początku linii: „łyżeczka proszku”, „szczypta soli” = 1 jednostka
                    measures += Measure(1.0, null, u, approxNext, false)
                    approxNext = false
                }
            }
            i++
        }
        return decide(measures, optional, numbers, tasteSmall || (folded.contains("do smaku") || folded.contains("to taste")))
    }

    private fun firstContentIndex(toks: List<Tok>): Int {
        var i = 0
        while (i < toks.size) {
            val t = toks[i]
            if (t is Tok.Dash || t is Tok.Sep || t is Tok.Word && (t.w in APPROX_WORDS || t.w in MODIFIERS)) i++ else break
        }
        return i
    }

    private fun innerMeasure(inner: List<Tok>): Measure? {
        var i = 0
        var approx = false
        while (i < inner.size) {
            val t = inner[i]
            if (t is Tok.Word && t.w in APPROX_WORDS) approx = true
            if (t is Tok.Num) {
                var j = i + 1
                if (inner.getOrNull(j) is Tok.Dash) j++
                val w = (inner.getOrNull(j) as? Tok.Word)?.w
                val u = w?.let { unitOf(it) }
                if (u != null) return Measure(t.v, null, u, approx, true)
            }
            i++
        }
        return null
    }

    private val OPTIONAL = Regex("""(?<![a-z])(opcjonalnie|opcjonalny|opcjonalna|opcjonalne|ewentualnie|optional|optionally|mozna pominac|do pominiecia|nieobowiazkowo|nieobowiazkowy|nieobowiazkowa)(?![a-z])""")

    private fun mid(m: Measure) = if (m.hi != null) (m.value + m.hi) / 2 else m.value

    private fun decide(ms: List<Measure>, optional: Boolean, numbers: List<Double>, taste: Boolean): ParsedQuantity {
        val any = ms.any { it.hi != null }
        val approx = ms.any { it.approx }
        fun gramsOf(m: Measure) = mid(m) * m.unit!!.factor
        // (a) gramy: metryczne wygrywają z imperialnymi („4 oz (113 g)”)
        val masses = ms.filter { it.unit?.kind == Kind.MASS }
        masses.firstOrNull { it.unit!!.metric }?.let { return ParsedQuantity(grams = gramsOf(it), range = it.hi != null, approx = approx, optional = optional, numbers = numbers) }
        masses.firstOrNull()?.let { return ParsedQuantity(grams = gramsOf(it), range = it.hi != null, approx = approx, optional = optional, numbers = numbers) }
        // (b) mililitry (metryczne przed imperialnymi)
        val vols = ms.filter { it.unit?.kind == Kind.VOLUME }
        (vols.firstOrNull { it.unit!!.metric } ?: vols.firstOrNull())?.let { return ParsedQuantity(ml = gramsOf(it), range = it.hi != null, approx = approx, optional = optional, numbers = numbers) }
        // (c) stick masła
        ms.firstOrNull { it.unit?.kind == Kind.STICK }?.let { return ParsedQuantity(grams = mid(it) * UnitConv.STICK_BUTTER_OZ * UnitConv.OZ_G, range = it.hi != null, approx = approx, optional = optional, numbers = numbers) }
        // (d) miara domowa (pierwsza poza nawiasem)
        (ms.firstOrNull { it.unit?.kind == Kind.HOUSE && !it.inParen } ?: ms.firstOrNull { it.unit?.kind == Kind.HOUSE })?.let {
            return ParsedQuantity(house = it.unit!!.house, houseCount = mid(it), range = it.hi != null, approx = approx, optional = optional, numbers = numbers)
        }
        // (e) szczypta / do smaku — tylko gdy nie ma żadnej innej ilości
        val small = ms.firstOrNull { it.unit?.kind == Kind.SMALL }
        if (small != null || taste) return ParsedQuantity(smallAmount = true, smallCount = small?.let(::mid), toTaste = taste && small == null, optional = optional, approx = approx, numbers = numbers)
        // (f) sztuki: pojemniki, sztuki z jednostką (ząbek, plaster…), liczba bez jednostki na początku linii
        (ms.firstOrNull { it.unit?.kind == Kind.CONTAINER } ?: ms.firstOrNull { it.unit?.kind == Kind.PIECE } ?: ms.firstOrNull { it.unit == null })?.let {
            return ParsedQuantity(pieces = mid(it), pieceUnit = it.unit?.piece ?: PieceUnit.PIECE, range = it.hi != null, approx = approx, optional = optional, numbers = numbers)
        }
        return ParsedQuantity(optional = optional, numbers = numbers).copy(range = any)
    }
}
