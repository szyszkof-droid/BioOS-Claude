package com.bioos.domain.dishes

import java.util.Locale
import kotlin.math.roundToInt

/** JEDNO miejsce na stałe przeliczniki jednostek (definicje, nie dane odżywcze). Przeliczanie robi KOD, nigdy AI. */
object UnitConv {
    const val OZ_G = 28.3495            // uncja (avoirdupois)
    const val LB_G = 453.592            // funt
    const val FL_OZ_ML = 29.5735        // fl oz (USA)
    const val CUP_ML = 242.0            // 1 cup = 242 ml (stała decyzja; bez wyboru kubka US/metrycznego)
    const val CUP_USDA_ML = 236.588     // objętość „cup” w danych USDA (wagi z pliku porcji są do niej odniesione)
    const val TBSP_ML = 14.7868         // łyżka stołowa (USA)
    const val TSP_ML = 4.92892          // łyżeczka (USA)
    const val STICK_BUTTER_OZ = 4.0     // „stick” masła = 4 oz (½ kubka)
    const val INCH_CM = 2.54
    /** Temperatury w krokach zaokrąglamy do 5 °C (jak w przepisach). */
    const val TEMP_ROUND_C = 5

    fun fToC(f: Double): Double = (f - 32.0) * 5.0 / 9.0
    fun fToCRounded(f: Double): Int = (fToC(f) / TEMP_ROUND_C).roundToInt() * TEMP_ROUND_C
}

enum class RecipeLang { PL, EN, OTHER }

/** Rozpoznanie języka tekstu przepisu (heurystyka na słowach funkcyjnych i znakach) — bez AI. */
object RecipeLanguage {
    private val EN = setOf("the", "and", "with", "of", "until", "minutes", "minute", "cup", "cups", "tablespoon", "tablespoons", "teaspoon", "teaspoons", "add", "mix", "stir", "bake", "preheat",
        "ingredients", "instructions", "directions", "heat", "pan", "oven", "serve", "salt", "pepper", "for", "to", "in", "into", "until", "oz", "lb", "lbs", "tbsp", "tsp", "large", "chopped", "sliced", "cook")
    private val PL = setOf("i", "w", "z", "do", "na", "się", "sie", "oraz", "lub", "minut", "minuty", "łyżka", "łyżki", "łyżeczka", "szklanka", "dodaj", "wymieszaj", "piekarnik", "patelni", "składniki", "przygotowanie",
        "sól", "pieprz", "jajka", "mąka", "mleko", "woda", "po", "aż", "az", "gotuj", "smaż", "smaz", "podawaj", "ok")
    private val OTHER_CHARS = Regex("[äöüßéèêàâçñìùõãœ]")
    private val PL_CHARS = Regex("[ąćęłńóśźż]")

    fun detect(text: String): RecipeLang {
        val words = Regex("""[\p{L}]+""").findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()
        if (words.size < 5) return RecipeLang.PL
        val pl = words.count { it in PL } + 3 * PL_CHARS.findAll(text.lowercase(Locale.ROOT)).count().coerceAtMost(10)
        val en = words.count { it in EN }
        return when {
            pl >= en && pl >= 2 -> RecipeLang.PL
            en >= 3 && en > pl -> RecipeLang.EN
            OTHER_CHARS.containsMatchIn(text.lowercase(Locale.ROOT)) && pl < 2 -> RecipeLang.OTHER
            else -> if (en > pl) RecipeLang.EN else RecipeLang.PL
        }
    }
}

/** Liczby w kroku (do strażnika po tłumaczeniu): całkowite, dziesiętne, ułamki („1/2”, „1 1/2”, „½”). Znormalizowane do tekstu. */
object StepNumbers {
    private val FR = mapOf('½' to 0.5, '¼' to 0.25, '¾' to 0.75, '⅓' to 1.0 / 3, '⅔' to 2.0 / 3, '⅛' to 0.125)
    private val NUM = Regex("""\d+\s+\d+/\d+|\d+/\d+|\d+(?:[.,]\d+)?\s*[½¼¾⅓⅔⅛]|\d+(?:[.,]\d+)?|[½¼¾⅓⅔⅛]""")

    fun value(token: String): Double? {
        var t = token.trim(); var total = 0.0
        t.lastOrNull()?.let { c -> FR[c]?.let { total += it; t = t.dropLast(1).trim() } }
        if (t.isEmpty()) return total
        for (part in t.split(Regex("\\s+"))) {
            if ('/' in part) { val (x, y) = part.split('/'); val d = y.toDoubleOrNull() ?: return null; if (d == 0.0) return null; total += (x.toDoubleOrNull() ?: return null) / d }
            else total += part.replace(',', '.').toDoubleOrNull() ?: return null
        }
        return total
    }

    fun extract(text: String): List<Double> = NUM.findAll(text).mapNotNull { value(it.value) }.toList()
}

/**
 * Przeliczenia jednostek imperialnych na metryczne w tekście kroków (°F → °C, cal → cm, fl oz / cup → ml, lb / oz → g), do strażnika liczb:
 * model tłumaczący czasem sam przelicza jednostki — taka liczba jest poprawna, jeśli mieści się w tolerancji przeliczenia i ma jednostkę metryczną.
 */
internal object MetricEquivalence {
    enum class Dim { TEMP, LENGTH, VOLUME, MASS }
    /** Wartość imperialna z tekstu i oczekiwane wartości metryczne (°C, cm, ml, g) — kilka, gdy definicja jednostki bywa różna (kubek). */
    data class Imperial(val value: Double, val dim: Dim, val expected: List<Double>)
    /** Wartość metryczna z tekstu w jednostce bazowej (°C, cm, ml, g). */
    data class Metric(val value: Double, val dim: Dim)

    private const val N = """(?:\d+\s+\d+/\d+|\d+/\d+|\d+(?:[.,]\d+)?[½¼¾⅓⅔⅛]?|[½¼¾⅓⅔⅛])"""
    private val IMPERIAL = Regex(
        """(?<![\d.,/])($N)\s*(?:((?:°|º|˚)\s*F\b|degrees\s+F\w*|F(?![\p{L}\d]))|(-?inch(?:es)?\b|″)|(fl\.?\s*oz\b|fluid\s+ounces?\b)|(cups?\b)|(lbs?\b|pounds?\b)|(oz\b|ounces?\b))""",
        RegexOption.IGNORE_CASE
    )
    private val METRIC = Regex(
        """(?<![\d.,/])($N)\s*(?:((?:°|º|˚)\s*C(?!\p{L})|stopni\p{L}*(?:\s+C\p{L}*)?|st\.\s*C(?!\p{L}))|(cm|mm)(?!\p{L})|(ml|l|litr\p{L}*)(?!\p{L})|(g|gram\p{L}*|kg|dag|dkg)(?!\p{L}))""",
        RegexOption.IGNORE_CASE
    )
    /** Kubek bywa 236,6 (USA), 240, 242 (stała aplikacji) albo 250 ml (metryczny). */
    private val CUPS_ML = listOf(UnitConv.CUP_USDA_ML, 240.0, UnitConv.CUP_ML, 250.0)

    fun imperial(text: String): List<Imperial> = IMPERIAL.findAll(text).mapNotNull { m ->
        val v = StepNumbers.value(m.groupValues[1]) ?: return@mapNotNull null
        val g = m.groupValues
        when {
            g[2].equals("F", ignoreCase = true) && v !in 100.0..600.0 -> null     // samo „F” bez znaku stopnia: tylko temperatury piekarnika (jak w [StepUnits])
            g[2].isNotEmpty() -> Imperial(v, Dim.TEMP, listOf(UnitConv.fToC(v)))
            g[3].isNotEmpty() -> Imperial(v, Dim.LENGTH, listOf(v * UnitConv.INCH_CM))
            g[4].isNotEmpty() -> Imperial(v, Dim.VOLUME, listOf(v * UnitConv.FL_OZ_ML))
            g[5].isNotEmpty() -> Imperial(v, Dim.VOLUME, CUPS_ML.map { v * it })
            g[6].isNotEmpty() -> Imperial(v, Dim.MASS, listOf(v * UnitConv.LB_G))
            else -> Imperial(v, Dim.MASS, listOf(v * UnitConv.OZ_G))
        }
    }.toList()

    fun metric(text: String): List<Metric> = METRIC.findAll(text).mapNotNull { m ->
        val v = StepNumbers.value(m.groupValues[1]) ?: return@mapNotNull null
        val g = m.groupValues
        when {
            g[2].isNotEmpty() -> Metric(v, Dim.TEMP)
            g[3].isNotEmpty() -> Metric(if (g[3].equals("mm", true)) v / 10.0 else v, Dim.LENGTH)
            g[4].isNotEmpty() -> Metric(if (g[4].equals("ml", true)) v else v * 1000.0, Dim.VOLUME)
            else -> Metric(when { g[5].equals("kg", true) -> v * 1000.0; g[5].lowercase().startsWith("d") -> v * 10.0; else -> v }, Dim.MASS)
        }
    }.toList()

    /** Czy [m] to poprawne przeliczenie [imp]: temperatura ±5 °C (zaokrąglenie do 5 °C), reszta ±6% albo ±5 jednostek (zaokrąglenia w przepisach). */
    fun matches(imp: Imperial, m: Metric): Boolean = imp.dim == m.dim && imp.expected.any { e ->
        when (imp.dim) {
            Dim.TEMP -> Math.abs(m.value - e) <= 5.0
            Dim.LENGTH -> Math.abs(m.value - e) <= maxOf(0.5, e * 0.06)
            else -> Math.abs(m.value - e) <= maxOf(5.0, e * 0.06)
        }
    }
}

/**
 * Strażnik liczb po tłumaczeniu: każda liczba z kroku oryginalnego musi wystąpić (co najmniej tyle razy) w kroku przetłumaczonym.
 * Zwraca opisy niezgodności (do oznaczenia „do poprawy”); pusta lista = zgodne. Sprawdzamy PRZED przeliczeniem jednostek.
 * Wyjątek: liczba z jednostką imperialną (°F, cal, fl oz, cup, lb, oz), zastąpiona poprawnym przeliczeniem z jednostką metryczną ([MetricEquivalence]).
 * Zmieniona liczba bez przeliczenia (np. 350°F → 360°F) albo gramatura niepasująca do przeliczenia nadal jest niezgodnością.
 */
object TranslationGuard {
    fun check(original: List<String>, translated: List<String>): List<String> {
        if (original.size != translated.size) return listOf("Liczba kroków po tłumaczeniu (${translated.size}) różni się od oryginału (${original.size}) — sprawdź kroki i liczby.")
        val out = ArrayList<String>()
        for (i in original.indices) {
            val want = StepNumbers.extract(original[i]).groupingBy { it }.eachCount()
            val have = StepNumbers.extract(translated[i]).groupingBy { it }.eachCount()
            val imperial = MetricEquivalence.imperial(original[i])
            val metric = MetricEquivalence.metric(translated[i]).toMutableList()
            val missing = want.filter { (v, n) ->
                var deficit = n - (have[v] ?: 0)
                // każde wystąpienie z jednostką imperialną, które ma w tłumaczeniu poprawny odpowiednik metryczny, pokrywa jedno brakujące
                for (imp in imperial.filter { it.value == v }) {
                    if (deficit <= 0) break
                    val hit = metric.firstOrNull { MetricEquivalence.matches(imp, it) } ?: continue
                    metric.remove(hit); deficit--
                }
                deficit > 0
            }.keys
            if (missing.isNotEmpty()) out += "Krok ${i + 1}: po tłumaczeniu brakuje liczb z oryginału (${missing.joinToString { fmt(it) }}) — popraw."
        }
        return out
    }

    /**
     * Gdy model nie zwrócił oryginału kroków: każda liczba w krokach (po tłumaczeniu, PRZED przeliczeniem jednostek) musi występować w tekście źródłowym.
     * Kontrola nie wymaga oryginału kroków, więc ostrzeżenie „liczb nie sprawdzono” nie jest potrzebne, gdy znamy tekst źródłowy.
     * Liczby z jednostką metryczną, które są poprawnym przeliczeniem wartości imperialnej ze źródła, są zgodne.
     */
    fun checkAgainstSource(translated: List<String>, source: String): List<String> {
        val inSource = StepNumbers.extract(source).toSet()
        val imperial = MetricEquivalence.imperial(source)
        val out = ArrayList<String>()
        for (i in translated.indices) {
            val converted = MetricEquivalence.metric(translated[i]).filter { m -> imperial.any { MetricEquivalence.matches(it, m) } }
            val missing = StepNumbers.extract(translated[i]).filter { it !in inSource && converted.none { m -> m.rawMatches(it) } }.distinct()
            if (missing.isNotEmpty()) out += "Krok ${i + 1}: liczby ${missing.joinToString { fmt(it) }} nie ma w tekście źródłowym — sprawdź."
        }
        return out
    }

    /** Liczba z kroku odpowiada wartości metrycznej (w jednostce z tekstu: ml/l, g/kg/dag, cm/mm). */
    private fun MetricEquivalence.Metric.rawMatches(v: Double): Boolean =
        v == value || v * 1000.0 == value || v * 10.0 == value || v / 10.0 == value

    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.2f".format(Locale.US, v)
}

/** Przeliczanie jednostek angielskich w tekście kroków (°F → °C, cale → cm, oz/lb → g, fl oz/cup → ml) — KODEM, po tłumaczeniu i strażniku liczb. */
object StepUnits {
    private const val N = """(?:\d+\s+\d+/\d+|\d+/\d+|\d+(?:[.,]\d+)?[½¼¾⅓⅔⅛]?|[½¼¾⅓⅔⅛])"""
    private val F_WITH_C = Regex("""($N)\s*(?:°|º|˚)\s*F\b\s*\(\s*($N)\s*(?:°|º|˚)?\s*C\s*\)""")
    private val F_RANGE = Regex("""($N)\s*(?:-|–|—|do|to)\s*($N)\s*(?:°|º|˚)\s*F\b""")
    private val TIME_RANGE = Regex("""(?<![\d.,/])(\d+(?:[.,]\d+)?)\s*(?:-|–|—|to)\s*(\d+(?:[.,]\d+)?)\s*(minutes?|mins?|hours?|hrs?|seconds?|secs?)\b""", RegexOption.IGNORE_CASE)
    private val TIME_ONE = Regex("""(?<![\d.,/])(\d+(?:[.,]\d+)?)\s*(minutes?|mins?|hours?|hrs?|seconds?|secs?)\b""", RegexOption.IGNORE_CASE)
    private fun timeUnit(w: String) = when { w.startsWith("h", true) -> "godz."; w.startsWith("s", true) -> "s"; else -> "min" }
    private val F_ONLY = Regex("""($N)\s*(?:°|º|˚)\s*F\b|($N)\s+degrees\s+F(?:ahrenheit)?\b|($N)\s+stopni\s+F(?:ahrenheita)?\b|(?<![\d.,/])($N)\s*F\b(?!\w)""")
    private val INCH = Regex("""($N)[\s-]?(?:inch(?:es)?\b|″|")""")
    private val OUNCE = Regex("""(?<![a-z])($N)\s*(?:oz|ounces?)\b(?!\s*\.?\s*can)""")
    private val POUND = Regex("""(?<![a-z])($N)\s*(?:lbs?|pounds?)\b""")
    private val FLOZ = Regex("""(?<![a-z])($N)\s*(?:fl\.?\s*oz|fluid ounces?)\b""")
    private val CUP = Regex("""(?<![a-z])($N)\s*(?:cups?)\b""")

    private fun fmtNum(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(Locale.US, v).replace('.', ',')
    private fun round(v: Double, step: Int): Long = (v / step).roundToInt().toLong() * step

    fun convert(step: String): String {
        var s = step
        // „350°F (175°C)” → zostaje podana wartość °C; samo „350°F” → przeliczone
        s = F_WITH_C.replace(s) { m -> "${fmtNum(StepNumbers.value(m.groupValues[2]) ?: 0.0)}°C" }
        // zakres temperatur „350–375°F”: oba końce przeliczone
        s = F_RANGE.replace(s) { m -> val a = StepNumbers.value(m.groupValues[1]); val b2 = StepNumbers.value(m.groupValues[2]); if (a == null || b2 == null) m.value else "${UnitConv.fToCRounded(a)}–${UnitConv.fToCRounded(b2)}°C" }
        s = F_ONLY.replace(s) { m ->
            val bare = m.groupValues[4]   // „350 F” bez znaku stopnia: tylko wartości sensowne dla piekarnika (100–600), żeby nie ruszać innych „F”
            val raw = bare.ifEmpty { m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } } }
            val f = StepNumbers.value(raw) ?: return@replace m.value
            if (bare.isNotEmpty() && f !in 100.0..600.0) return@replace m.value
            "${UnitConv.fToCRounded(f)}°C"
        }
        s = INCH.replace(s) { m -> val v = StepNumbers.value(m.groupValues[1]) ?: return@replace m.value; "${fmtNum(Math.round(v * UnitConv.INCH_CM * 2) / 2.0)} cm" }
        s = FLOZ.replace(s) { m -> val v = StepNumbers.value(m.groupValues[1]) ?: return@replace m.value; "${round(v * UnitConv.FL_OZ_ML, 5)} ml" }
        s = CUP.replace(s) { m -> val v = StepNumbers.value(m.groupValues[1]) ?: return@replace m.value; "${round(v * UnitConv.CUP_ML, 5)} ml" }
        s = POUND.replace(s) { m -> val v = StepNumbers.value(m.groupValues[1]) ?: return@replace m.value; "${round(v * UnitConv.LB_G, 5)} g" }
        // angielskie jednostki czasu → polskie (zakresy i pojedyncze wartości)
        s = TIME_RANGE.replace(s) { m -> "${m.groupValues[1]}–${m.groupValues[2]} ${timeUnit(m.groupValues[3])}" }
        s = TIME_ONE.replace(s) { m -> "${m.groupValues[1]} ${timeUnit(m.groupValues[2])}" }
        s = OUNCE.replace(s) { m -> val v = StepNumbers.value(m.groupValues[1]) ?: return@replace m.value; "${round(v * UnitConv.OZ_G, 5)} g" }
        return s
    }
}

