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
    const val US_CUP_ML = 236.588  // szklanka USDA (cup) — do przeliczenia na polską szklankę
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
    fun portionsFrom(text: String): Int? {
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

enum class HouseUnit { GLASS, TBSP, TSP }

/** Ilość odczytana KODEM z linii składnika. [grams] = gramy wprost (w środku zakresu); [ml] = mililitry wprost; [house] × [houseCount] = miara domowa. */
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

object QuantityParser {
    private const val N = """\d+(?:[.,]\d+)?"""
    private val GRAMS = Regex("""(?<![a-z0-9])($N)(?:\s*[-–—]\s*($N))?\s*(kg|dag|g|gram\w*|dkg)(?![a-z0-9])""")
    private val ML = Regex("""(?<![a-z0-9])($N)(?:\s*[-–—]\s*($N))?\s*(ml|l|litr\w*|mililitr\w*)(?![a-z0-9])""")
    private val HOUSE = Regex("""(?<![a-z0-9])(?:($N)(?:\s*[-–—]\s*($N))?|(\d)\s*/\s*(\d)|pol|polowa|polowe)?\s*(szklank\w*|lyzeczk\w*|lyzk\w*|lyzek)(?![a-z0-9])""")
    private val LEADING = Regex("""^\s*[-•*]?\s*(?:ok\.?\s*|okolo\s+)?($N)(?:\s*[-–—]\s*($N))?\s+\S""")
    private val OPTIONAL = Regex("""(?<![a-z])(opcjonalnie|opcjonalny|opcjonalna|opcjonalne|ewentualnie)(?![a-z])""")

    private fun num(s: String) = s.replace(',', '.').toDouble()

    fun parse(line: String): LineQuantity {
        val f = PolishText.fold(line).replace('½', ' ').trim()
        val optional = OPTIONAL.containsMatchIn(f)
        // (a) gramy / mililitry wprost mają pierwszeństwo przed miarami domowymi i sztukami
        GRAMS.find(f)?.let { m ->
            val a = num(m.groupValues[1]); val b = m.groupValues[2].takeIf { it.isNotEmpty() }?.let(::num)
            val unit = m.groupValues[3]
            val k = when { unit == "kg" -> 1000.0; unit == "dag" || unit == "dkg" -> 10.0; else -> 1.0 }
            return LineQuantity(grams = (if (b != null) (a + b) / 2 else a) * k, range = b != null, optional = optional)
        }
        ML.find(f)?.let { m ->
            val a = num(m.groupValues[1]); val b = m.groupValues[2].takeIf { it.isNotEmpty() }?.let(::num)
            val k = if (m.groupValues[3].startsWith("l")) 1000.0 else 1.0
            return LineQuantity(ml = (if (b != null) (a + b) / 2 else a) * k, range = b != null, optional = optional)
        }
        HOUSE.find(f)?.let { m ->
            val unit = m.groupValues[5]
            val u = when { unit.startsWith("lyzeczk") -> HouseUnit.TSP; unit.startsWith("szklank") -> HouseUnit.GLASS; else -> HouseUnit.TBSP }
            val lead = m.value.trim()
            val count: Double; var range = false
            when {
                m.groupValues[1].isNotEmpty() -> {
                    val a = num(m.groupValues[1]); val b = m.groupValues[2].takeIf { it.isNotEmpty() }?.let(::num)
                    count = if (b != null) (a + b) / 2 else a; range = b != null
                }
                m.groupValues[3].isNotEmpty() && m.groupValues[4].isNotEmpty() -> count = m.groupValues[3].toDouble() / m.groupValues[4].toDouble().coerceAtLeast(1.0)
                lead.startsWith("pol") -> count = 0.5
                else -> count = 1.0
            }
            if (count > 0.0) return LineQuantity(house = u, houseCount = count, range = range, optional = optional)
        }
        // szczypta / do smaku: mała umowna ilość (tylko gdy nie ma żadnej innej)
        val pinch = f.contains("szczypt") || f.contains("odrobin")
        val taste = f.contains("do smaku")
        if (pinch || taste) return LineQuantity(smallAmount = true, toTaste = taste && !pinch, optional = optional)
        // sztuki: liczba na początku linii („2 duże jajka”); zakres → środek
        LEADING.find(f)?.let { m ->
            val a = num(m.groupValues[1]); val b = m.groupValues[2].takeIf { it.isNotEmpty() }?.let(::num)
            return LineQuantity(pieces = if (b != null) (a + b) / 2 else a, range = b != null, optional = optional)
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
        val label = when (h) { HouseUnit.GLASS -> "szklanka"; HouseUnit.TBSP -> "łyżka"; HouseUnit.TSP -> "łyżeczka" }
        // miara z pliku porcji USDA (gramy na 1 jednostkę); szklanka: USDA „cup” (236,588 ml) przeskalowana do 250 ml
        val perUnit = when (h) {
            HouseUnit.TBSP -> p.tbspG
            HouseUnit.TSP -> p.tspG
            HouseUnit.GLASS -> p.cupG?.let { it * RecipeQtyParams.ML_GLASS / RecipeQtyParams.US_CUP_ML }
        }
        if (perUnit != null) return ResolvedAmount(perUnit * n, "${fmt(n)} × $label (waga z danych USDA)" + if (q.range) ", zakres — przyjęto środek" else "", q.range)
        val mlEach = when (h) { HouseUnit.GLASS -> RecipeQtyParams.ML_GLASS; HouseUnit.TBSP -> RecipeQtyParams.ML_TBSP; HouseUnit.TSP -> RecipeQtyParams.ML_TSP }
        return fromMl(mlEach * n, p, q.range, "${fmt(n)} × $label")
    }

    private fun fromMl(ml: Double, p: ProductData, range: Boolean, what: String): ResolvedAmount {
        val d = p.densityGPerMl
        return if (d != null) ResolvedAmount(ml * d, "$what × gęstość z danych USDA" + if (range) ", zakres — przyjęto środek" else "", range)
        else ResolvedAmount(ml, "$what: brak gęstości w danych — przyjęto 1 g/ml !", true)
    }
}
