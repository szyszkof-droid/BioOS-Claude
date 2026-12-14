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
    val smallCount: Double? = null,
    val toTaste: Boolean = false,
    val optional: Boolean = false,
    /** „około / about / approximately” przy ilości. */
    val approx: Boolean = false,
    /** Rodzaj sztuki (ząbek, plaster, puszka…) — wagi tych jednostek pochodzą z danych produktu, nie z kodu. */
    val pieceUnit: com.bioos.domain.ingredients.PieceUnit? = null,
    /** Liczby z linii (kontrola pokrycia liczb zwróconych przez model). */
    val numbers: List<Double> = emptyList()
) {
    /** Czy kod znalazł w tekście jakąkolwiek ilość. */
    val hasAmount: Boolean get() = grams != null || ml != null || house != null || pieces != null || smallAmount
    /** Ilość wymagająca produktu do przeliczenia na gramy (ml, miara domowa, szczypta). */
    val needsProduct: Boolean get() = grams == null && (ml != null || house != null || smallAmount)
}

/** Odczyt ilości z linii składnika (PL i EN) — cienka warstwa nad formalną gramatyką [com.bioos.domain.ingredients.QuantityGrammar]. */
object QuantityParser {
    fun parse(line: String): LineQuantity {
        val q = com.bioos.domain.ingredients.QuantityGrammar.parse(line)
        return LineQuantity(
            grams = q.grams, ml = q.ml, house = q.house, houseCount = q.houseCount, pieces = q.pieces, range = q.range, smallAmount = q.smallAmount, smallCount = q.smallCount, toTaste = q.toTaste,
            optional = q.optional, approx = q.approx, pieceUnit = q.pieceUnit, numbers = q.numbers
        )
    }
}

/** Gramy z ilości + produkt (dane z pliku porcji USDA); [note] opisuje przeliczenie, [warn] = oznaczone „!” (przybliżenie do sprawdzenia). */
data class ResolvedAmount(val grams: Double, val note: String, val warn: Boolean)

object QuantityResolver {
    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v).replace('.', ',')
    private fun fmtDensity(v: Double) = "%.2f".format(java.util.Locale.US, v).trimEnd('0').trimEnd('.').replace('.', ',')

    fun grams(q: LineQuantity, p: ProductData, ingredientText: String = ""): ResolvedAmount? {
        q.grams?.let { g -> return ResolvedAmount(g, if (q.range) "zakres w tekście — przyjęto środek" else "z tekstu", q.range) }
        if (q.smallAmount) {
            val count = if (q.toTaste) 1.0 else (q.smallCount ?: 1.0).coerceAtLeast(0.5)
            val g = if (q.toTaste) RecipeQtyParams.TO_TASTE_G else RecipeQtyParams.PINCH_G * count
            val lbl = if (q.toTaste) "do smaku" else if (count == 1.0) "szczypta" else "${fmt(count)} szczypty"
            return ResolvedAmount(g, "„$lbl” = przybliżone: umowna mała ilość ${fmt(g)} g !", true)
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
        val ml = mlEach * n
        fromMl(ml, p, q.range, "${fmt(ml)} ml")?.let { return it }
        // Qualified USDA SR Legacy measures, including products saved before those measures were available.
        val name = PolishText.fold(p.name.trim())
        val gramsPerUnit = when (name) {
            "spices, pepper, black", "black pepper", "pieprz", "pieprz czarny", "pieprz czarny mielony", "pieprz mielony", "pieprz czarny ziarnisty" -> {
                val whole = Regex("ziarn|ziaren|whole").containsMatchIn(PolishText.fold("$ingredientText $name"))
                when (h) {
                    HouseUnit.TSP -> if (whole) 2.9 else 2.3
                    HouseUnit.TBSP -> if (whole) null else 6.9
                    else -> null
                }
            }
            "smalec", "smalec wieprzowy", "lard" -> if (h == HouseUnit.TBSP) 12.8 else null
            "olej", "olej roslinny", "olej rzepakowy", "oil, canola" -> if (h == HouseUnit.TBSP) 14.0 else null
            else -> null
        } ?: return null
        return ResolvedAmount(n * gramsPerUnit, "${fmt(ml)} ml · orientacyjna masa z miary domowej USDA !", true)
    }

    /**
     * Objętość → gramy WYŁĄCZNIE z gęstości z danych produktu. Brak gęstości = null (użytkownik wpisuje gramy): zapasowe „1 g/ml” dawało błędy rzędu +90% dla mąki i +690% dla szpinaku (pomiar 2026-11-20),
     * więc dla produktów niewodnych niczego nie zgadujemy.
     */
    private fun fromMl(ml: Double, p: ProductData, range: Boolean, what: String): ResolvedAmount? {
        val d = p.densityGPerMl ?: return null
        return ResolvedAmount(ml * d, "$what × gęstość z danych produktu" + if (range) ", zakres — przyjęto środek" else "", range)
    }

    /**
     * Przeliczenie z jawnym awaryjnym założeniem („!”) dla znanych płynów (mleko, woda, olej, bulion…) i smarowideł na łyżki,
     * gdy produkt z OFF/bazy nie ma gęstości ani miar USDA. Produkty sypkie bez gęstości (mąka, szpinak) nadal zwracają null.
     */
    fun gramsWithAssumed(q: LineQuantity, p: ProductData, ingredientText: String = ""): ResolvedAmount? {
        grams(q, p, ingredientText)?.let { return it }
        val ml: Double? = when {
            q.ml != null -> q.ml
            q.house != null -> {
                val n = q.houseCount ?: 1.0
                val each = when (q.house) {
                    HouseUnit.GLASS -> RecipeQtyParams.ML_GLASS
                    HouseUnit.TBSP -> RecipeQtyParams.ML_TBSP
                    HouseUnit.TSP -> RecipeQtyParams.ML_TSP
                    HouseUnit.CUP -> UnitConv.CUP_ML
                }
                each * n
            }
            else -> null
        }
        if (ml != null) {
            com.bioos.domain.kitchen.LiquidDensity.of(p.displayName, p.name, ingredientText)?.let { hit ->
                return ResolvedAmount(ml * hit.gPerMl, "${fmt(ml)} ml × założona gęstość: ${hit.what} (${fmtDensity(hit.gPerMl)} g/ml) !", true)
            }
        }
        val h = q.house
        if (h == HouseUnit.TBSP || h == HouseUnit.TSP) {
            val n = q.houseCount ?: 1.0
            com.bioos.domain.kitchen.AssumedCulinaryMeasures.spoonWeight(h, p.displayName, p.name, ingredientText)?.let { hit ->
                return ResolvedAmount(n * hit.grams, "założono ${hit.what} (${fmt(hit.grams)} g/${if (h == HouseUnit.TBSP) "łyżka" else "łyżeczka"}) !", true)
            }
        }
        return null
    }
}
