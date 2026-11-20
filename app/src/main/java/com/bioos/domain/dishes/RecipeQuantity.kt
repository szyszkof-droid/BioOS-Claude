package com.bioos.domain.dishes

import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData

/** Stałe przeliczeń ilości z przepisów. Objętości jednostek to definicje; „szczypta” i „do smaku” to umowna mała ilość (zawsze z „!”). */
object RecipeQtyParams {
    const val ML_GLASS = 250.0     // szklanka (polska) = 250 ml
    const val ML_TBSP = 15.0       // łyżka = 15 ml
    const val ML_TSP = 5.0         // łyżeczka = 5 ml
    const val PINCH_G = 0.5        // „szczypta”
    const val TO_TASTE_G = 1.0     // „do smaku”
    const val US_CUP_ML = UnitConv.CUP_USDA_ML  // „cup” USDA — do przeliczenia na szklankę i kubek
}

/** Tekst przepisu po oczyszczeniu: bez przypisów i linków markdown; pierwszy adres URL osobno jako źródło. */
data class CleanedRecipeText(val text: String, val sourceUrl: String?)

object RecipeText {
    private val MD_LINK = Regex("""\[([^\[\]]*)]\((https?://[^)\s]+)\)""")
    private val BARE_URL = Regex("""https?://[^\s)\]>]+""")
    private val FOOTNOTE = Regex("""\[\s*\d+(?:\s*[,–-]\s*\d+)*\s*]""")
    private val SPACES = Regex("""[ \t]{2,}""")
    private val TIME_WORDS = Regex("""^(minut|min\b|godzin|sekund|dni|dzien|stron|stopni|razy|raz\b)""")
    private val PORTIONS = Regex("""(?i)\bna\s+(?:ok\.?\s*|około\s+|okolo\s+)?(\d{1,3})(?:\s*[-–—]\s*(\d{1,3}))?\s+(\p{L}+)""")

    fun clean(raw: String): CleanedRecipeText {
        val urls = ArrayList<String>()
        var t = raw
        // [[1](url)] i [tekst](url): zostaje sam tekst (bez nawiasów), adres idzie do źródła
        repeat(3) { t = MD_LINK.replace(t) { m -> urls += m.groupValues[2]; m.groupValues[1] } }
        t = BARE_URL.replace(t) { m -> urls += m.value.trimEnd('.', ',', ';'); "" }
        t = FOOTNOTE.replace(t, "")
        t = t.lines().joinToString("\n") { SPACES.replace(it, " ").trimEnd() }.trim()
        return CleanedRecipeText(t, urls.firstOrNull())
    }

    /** „na ok. 8-10 sztuk” → 8 (dolna wartość); „na 4 porcje” → 4. Czas („na 2-3 minuty”) i pojedyncza liczba bez jednostki porcji są pomijane. */
    private val EN_YIELD = Regex("""(?i)\b(?:serves|servings?|makes|yields?)\s*[:\-]?\s*(?:about\s+|approx\.?\s*)?(\d{1,3})(?:\s*[-–]\s*(\d{1,3}))?""")
    private val PL_LABEL = Regex("""(?i)(?:liczba\s+porcji|ilo[sś][cć]\s+porcji|porcji|porcje|porcja|wydajno[sś][cć])\s*[:\-]\s*(?:ok\.?\s*|około\s+)?(\d{1,3})(?:\s*[-–]\s*(\d{1,3}))?""")
    private val PL_COUNT = Regex("""(?i)\b(\d{1,3})(?:\s*[-–]\s*(\d{1,3}))?\s+(?:porcji|porcje|porcja)\b|\bdla\s+(\d{1,3})(?:\s*[-–]\s*(\d{1,3}))?\s+os[oó]b""")

    fun portionsFrom(text: String): Int? {
        portionsFromLabels(text)?.let { return it }
        return portionsFromPhrases(text)
    }

    /** „Serves 4”, „Liczba porcji: 4”, „4 porcje”, „dla 6 osób” (zakres → dolna wartość). */
    private fun portionsFromLabels(text: String): Int? {
        for (m in EN_YIELD.findAll(text)) { val v = minOf(m.groupValues[1].toInt(), m.groupValues[2].toIntOrNull() ?: Int.MAX_VALUE); if (v in 1..50) return v }
        for (m in PL_LABEL.findAll(text)) { val v = minOf(m.groupValues[1].toInt(), m.groupValues[2].toIntOrNull() ?: Int.MAX_VALUE); if (v in 1..50) return v }
        for (m in PL_COUNT.findAll(text)) {
            val a = m.groupValues[1].ifEmpty { m.groupValues[3] }.toIntOrNull() ?: continue
            val b = m.groupValues[2].ifEmpty { m.groupValues[4] }.toIntOrNull()
            val v = minOf(a, b ?: Int.MAX_VALUE); if (v in 1..50) return v
        }
        return null
    }

    private fun portionsFromPhrases(text: String): Int? {
        for (m in PORTIONS.findAll(text)) {
            val word = PolishText.fold(m.groupValues[3])
            if (TIME_WORDS.containsMatchIn(word)) continue
            val lo = m.groupValues[1].toIntOrNull() ?: continue
            val isRange = m.groupValues[2].isNotEmpty()
            val unitOk = word.startsWith("szt") || word.startsWith("porcj") || word.startsWith("osob") || word.startsWith("nalesnik") || word.startsWith("placek") || word.startsWith("plack") ||
                word.startsWith("muffin") || word.startsWith("babeczek") || word.startsWith("racuch") || word.startsWith("kotlet") || word.startsWith("kawalk") || word.startsWith("rogal")
            if (!isRange && !unitOk) continue
            if (isRange && !unitOk && word.length < 4) continue
            val hi = m.groupValues[2].toIntOrNull()
            val v = if (hi != null) minOf(lo, hi) else lo
            if (v in 1..50) return v
        }
        return null
    }
}

enum class HouseUnit { GLASS, TBSP, TSP, CUP }

/** Ilość odczytana KODEM z linii składnika. [grams] = gramy wprost (w środku zakresu; uncje i funty już przeliczone); [ml] = mililitry wprost; [house] × [houseCount] = miara domowa. */
data class LineQuantity(
    val grams: Double? = null,
    val ml: Double? = null,
    val house: HouseUnit? = null,
    val houseCount: Double? = null,
    val pieces: Double? = null,
    val range: Boolean = false,
    val smallAmount: Boolean = false,
    val toTaste: Boolean = false,
    val optional: Boolean = false
) {
    /** Czy kod znalazł w tekście jakąkolwiek ilość. */
    val hasAmount: Boolean get() = grams != null || ml != null || house != null || pieces != null || smallAmount
    /** Ilość wymagająca produktu do przeliczenia na gramy (ml, miara domowa, szczypta). */
    val needsProduct: Boolean get() = grams == null && (ml != null || house != null || smallAmount)
}

/**
 * Zapisy ilości słowami i liczby mieszane sprowadzone do postaci, którą rozumie [QuantityParser]: „2 i 1/2” → „2 1/2”, „dwie i pół” → „2 1/2”, „półtorej” → „1 1/2”,
 * „jeden i pół” → „1 1/2”, „dwie szklanki” → „2 szklanki”. Wejście: tekst po [PolishText.fold] (małe litery, bez ogonków). Samo „pół” (bez liczby) zostaje — czyta je parser miar.
 */
object QuantityText {
    private val WORDS = mapOf("jeden" to 1, "jedna" to 1, "jedno" to 1, "dwa" to 2, "dwie" to 2, "trzy" to 3, "cztery" to 4, "piec" to 5, "szesc" to 6, "siedem" to 7, "osiem" to 8, "dziewiec" to 9, "dziesiec" to 10)
    private const val W = "jeden|jedna|jedno|dwa|dwie|trzy|cztery|piec|szesc|siedem|osiem|dziewiec|dziesiec"
    private val MIXED = Regex("""(?<![\d/.,])(\d+)\s+i\s+(\d+/\d+)""")
    private val DIGIT_HALF = Regex("""(?<![\d/.,])(\d+)\s+i\s+pol(?:owa|owy|owe)?(?![a-z])""")
    private val WORD_HALF = Regex("""(?<![a-z])($W)\s+i\s+pol(?:owa|owy|owe)?(?![a-z])""")
    private val ONE_HALF = Regex("""(?<![a-z])polto(?:ra|rej|rej|ry|re)(?![a-z])""")
    private val WORD_UNIT = Regex("""(?<![a-z])($W)\s+(?=szklank|lyzk|lyzeczk|cups?|tablespoon|teaspoon|kg\b|g\b|dag\b|ml\b|l\b|sztuk|opakowan|kostk|plast|zab)""")

    fun normalize(folded: String): String {
        var t = folded
        t = MIXED.replace(t) { "${it.groupValues[1]} ${it.groupValues[2]}" }
        t = DIGIT_HALF.replace(t) { "${it.groupValues[1]} 1/2" }
        t = WORD_HALF.replace(t) { "${WORDS[it.groupValues[1]]} 1/2" }
        t = ONE_HALF.replace(t, "1 1/2")
        t = WORD_UNIT.replace(t) { "${WORDS[it.groupValues[1]]} " }
        return t
    }
}

/** Odczyt ilości z linii składnika po polsku i po angielsku (g/kg/oz/lb, ml/l/fl oz, cup/tbsp/tsp, stick, puszka z wagą, ułamki, zakresy, pinch/dash/to taste). */
object QuantityParser {
    private const val FR = "½¼¾⅓⅔⅛"
    private const val N = """(?:\d+\s+\d+/\d+|\d+/\d+|\d+(?:[.,]\d+)?\s*[$FR]|\d+(?:[.,]\d+)?|[$FR])"""
    private const val SEP = """(?:\s*[-–—]\s*|\s+(?:to|do)\s+)"""
    private const val RANGE = """($N)(?:$SEP($N))?"""
    private val GRAMS = Regex("""(?<![a-z0-9])$RANGE\s*\(?\s*(?<!fl\s)(kg|dag|dkg|g|gram\w*|ounces?|oz|lbs?|pounds?)(?![a-z0-9])""")
    private val ML = Regex("""(?<![a-z0-9])$RANGE\s*\(?\s*(ml|l|litr\w*|mililitr\w*|fl\.?\s*oz|fluid ounces?)(?![a-z0-9])""")
    private val CAN = Regex("""(?<![a-z0-9])(?:($N)(?![\d.,/])\s*)?\(?\s*(?<![\d.,])($N)[-\s]*(oz|ounces?|g|grams?|ml)\s*\)?\s*(?:can|cans|tin|tins|jar|jars|package|packages|pkg|bottle|bottles)(?![a-z])""")
    private val STICK = Regex("""(?<![a-z0-9])(?:($N)\s*)?sticks?(?![a-z])""")
    private val HOUSE = Regex("""(?<![a-z0-9])(?:$RANGE|pol|polowa|polowe|half|an?)?\s*(szklank\w*|lyzeczk\w*|lyzk\w*|lyzek|cups?|tablespoons?|tbsps?|tbs|tbl|teaspoons?|tsps?)(?![a-z])""")
    private val LEADING = Regex("""^\s*[-•*]?\s*(?:ok\.?\s*|okolo\s+|about\s+|approx\.?\s*|approximately\s+)?$RANGE\s+\S""")
    private val OPTIONAL = Regex("""(?<![a-z])(opcjonalnie|opcjonalny|opcjonalna|opcjonalne|ewentualnie|optional|optionally|mozna pominac|do pominiecia|nieobowiazkowo|nieobowiazkowy|nieobowiazkowa)(?![a-z])""")

    private fun num(s: String): Double = StepNumbers.value(s) ?: 0.0
    private fun mid(a: String, b: String): Double = if (b.isNotEmpty()) (num(a) + num(b)) / 2 else num(a)

    private fun massG(unit: String): Double = when {
        unit == "kg" -> 1000.0
        unit == "dag" || unit == "dkg" -> 10.0
        unit.startsWith("oz") || unit.startsWith("ounce") -> UnitConv.OZ_G
        unit.startsWith("lb") || unit.startsWith("pound") -> UnitConv.LB_G
        else -> 1.0
    }

    fun parse(line: String): LineQuantity {
        val f = QuantityText.normalize(PolishText.fold(line).trim())
        val optional = OPTIONAL.containsMatchIn(f)
        // puszka/słoik z wagą: „1 (14 oz) can”, „2 14-oz cans” → liczba × waga
        CAN.find(f)?.let { m ->
            val count = m.groupValues[1].takeIf { it.isNotEmpty() }?.let(::num) ?: 1.0
            val w = num(m.groupValues[2]); val u = m.groupValues[3]
            return if (u == "ml") LineQuantity(ml = count * w, optional = optional) else LineQuantity(grams = count * w * massG(u), optional = optional)
        }
        // (a) gramy wprost (g/kg/dag, uncje, funty); miara metryczna wygrywa z imperialną, gdy podano obie („4 oz (113 g)”)
        val gm = GRAMS.findAll(f).toList()
        (gm.firstOrNull { it.groupValues[3] in setOf("g", "kg", "dag", "dkg") || it.groupValues[3].startsWith("gram") } ?: gm.firstOrNull())?.let { m ->
            val v = mid(m.groupValues[1], m.groupValues[2]) * massG(m.groupValues[3])
            return LineQuantity(grams = v, range = m.groupValues[2].isNotEmpty(), optional = optional)
        }
        val mm = ML.findAll(f).toList()
        (mm.firstOrNull { !it.groupValues[3].startsWith("fl") && !it.groupValues[3].startsWith("fluid") } ?: mm.firstOrNull())?.let { m ->
            val u = m.groupValues[3]
            val k = when { u.startsWith("fl") || u.startsWith("fluid") -> UnitConv.FL_OZ_ML; u.startsWith("l") -> 1000.0; else -> 1.0 }
            return LineQuantity(ml = mid(m.groupValues[1], m.groupValues[2]) * k, range = m.groupValues[2].isNotEmpty(), optional = optional)
        }
        // „stick” masła = 4 oz
        STICK.find(f)?.let { m ->
            val count = m.groupValues[1].takeIf { it.isNotEmpty() }?.let(::num) ?: 1.0
            return LineQuantity(grams = count * UnitConv.STICK_BUTTER_OZ * UnitConv.OZ_G, optional = optional)
        }
        HOUSE.find(f)?.let { m ->
            val unit = m.groupValues[3]
            val u = when {
                unit.startsWith("lyzeczk") || unit.startsWith("tea") || unit.startsWith("tsp") -> HouseUnit.TSP
                unit.startsWith("szklank") -> HouseUnit.GLASS
                unit.startsWith("cup") -> HouseUnit.CUP
                else -> HouseUnit.TBSP
            }
            val lead = m.value.trim()
            val count = when {
                m.groupValues[1].isNotEmpty() -> mid(m.groupValues[1], m.groupValues[2])
                lead.startsWith("pol") || lead.startsWith("half") -> 0.5
                else -> 1.0
            }
            if (count > 0.0) return LineQuantity(house = u, houseCount = count, range = m.groupValues[2].isNotEmpty(), optional = optional)
        }
        // pinch / dash / to taste / szczypta / do smaku: mała umowna ilość (tylko gdy nie ma żadnej innej)
        val pinch = f.contains("szczypt") || f.contains("odrobin") || Regex("""(?<![a-z])(pinch|dash|dashes|sprinkle|splash)(?![a-z])""").containsMatchIn(f)
        val taste = f.contains("do smaku") || f.contains("to taste")
        if (pinch || taste) return LineQuantity(smallAmount = true, toTaste = taste && !pinch, optional = optional)
        // sztuki: liczba na początku linii („2 duże jajka”, „1 1/2 onions”); zakres → środek
        LEADING.find(f)?.let { m ->
            return LineQuantity(pieces = mid(m.groupValues[1], m.groupValues[2]), range = m.groupValues[2].isNotEmpty(), optional = optional)
        }
        return LineQuantity(optional = optional)
    }
}

/** Gramy z ilości + produkt (dane z pliku porcji USDA); [note] opisuje przeliczenie, [warn] = oznaczone „!” (przybliżenie do sprawdzenia). */
data class ResolvedAmount(val grams: Double, val note: String, val warn: Boolean)

object QuantityResolver {
    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)

    fun grams(q: LineQuantity, p: ProductData): ResolvedAmount? {
        q.grams?.let { g -> return ResolvedAmount(g, if (q.range) "zakres w tekście — przyjęto środek" else "z tekstu", q.range) }
        if (q.smallAmount) {
            val g = if (q.toTaste) RecipeQtyParams.TO_TASTE_G else RecipeQtyParams.PINCH_G
            return ResolvedAmount(g, "„${if (q.toTaste) "do smaku" else "szczypta"}” = umowna mała ilość ${fmt(g)} g !", true)
        }
        q.ml?.let { ml -> return fromMl(ml, p, q.range, "${fmt(ml)} ml") }
        val h = q.house ?: return null
        val n = q.houseCount ?: 1.0
        val label = when (h) { HouseUnit.GLASS -> "szklanka"; HouseUnit.TBSP -> "łyżka"; HouseUnit.TSP -> "łyżeczka"; HouseUnit.CUP -> "kubek (${fmt(UnitConv.CUP_ML)} ml)" }
        // miara z pliku porcji USDA (gramy na 1 jednostkę); szklanka/kubek: USDA „cup” (236,588 ml) przeskalowana do wybranej objętości
        val perUnit = when (h) {
            HouseUnit.TBSP -> p.tbspG
            HouseUnit.TSP -> p.tspG
            HouseUnit.GLASS -> p.cupG?.let { it * RecipeQtyParams.ML_GLASS / RecipeQtyParams.US_CUP_ML }
            HouseUnit.CUP -> p.cupG?.let { it * UnitConv.CUP_ML / UnitConv.CUP_USDA_ML }
        }
        if (perUnit != null) return ResolvedAmount(perUnit * n, "${fmt(n)} × $label (waga z danych USDA)" + if (q.range) ", zakres — przyjęto środek" else "", q.range)
        val mlEach = when (h) { HouseUnit.GLASS -> RecipeQtyParams.ML_GLASS; HouseUnit.TBSP -> RecipeQtyParams.ML_TBSP; HouseUnit.TSP -> RecipeQtyParams.ML_TSP; HouseUnit.CUP -> UnitConv.CUP_ML }
        return fromMl(mlEach * n, p, q.range, "${fmt(n)} × $label")
    }

    private fun fromMl(ml: Double, p: ProductData, range: Boolean, what: String): ResolvedAmount {
        val d = p.densityGPerMl
        return if (d != null) ResolvedAmount(ml * d, "$what × gęstość z danych USDA" + if (range) ", zakres — przyjęto środek" else "", range)
        else ResolvedAmount(ml, "$what: brak gęstości w danych — przyjęto 1 g/ml !", true)
    }
}
