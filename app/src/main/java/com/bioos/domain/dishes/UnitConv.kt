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
 * Wartości z jednostką w tekście kroku (do strażnika po tłumaczeniu): temperatura (°F/°C, „degrees”, „stopni”), czas (s/min/godz., „minutes”, „hours”),
 * masa (g/kg/dag, oz, lb), objętość (ml/l, fl oz, cup/kubek, szklanka, tbsp/łyżka = 15 ml, tsp/łyżeczka = 5 ml) i długość (cm/mm, cal/inch).
 * Każda wartość ma wielkość fizyczną i wartości w jednostce bazowej (°C, min, g, ml, cm) — kilka, gdy definicja jednostki bywa różna (kubek, łyżka US).
 * Objętość i masa to RÓŻNE wielkości (łyżka oleju ≠ 15 g bez gęstości). Liczby bez jednostki są osobno (wielkość null).
 */
internal object MetricEquivalence {
    enum class Dim { TEMP, LENGTH, VOLUME, MASS, TIME }

    /** [dim] null = liczba bez jednostki; [tag] = jednostka po normalizacji (np. „F”, „C”, „min”, „g”, „oz”, „tbsp”); [canon] = wartości w jednostce bazowej. */
    data class Measured(val value: Double, val dim: Dim?, val tag: String, val canon: List<Double>, val text: String, val ingredients: Set<String> = emptySet())

    private data class UnitInfo(val dim: Dim, val tag: String, val canon: (Double) -> List<Double>, val bareF: Boolean = false)

    private const val N = """(?:\d+\s+\d+/\d+|\d+/\d+|\d+(?:[.,]\d+)?[½¼¾⅓⅔⅛]?|[½¼¾⅓⅔⅛])"""
    private const val UNIT =
        """(?:°|º|˚)\s*[FC](?![\p{L}])|degrees?\s+[FC]\p{L}*|degrees?|stopni\p{L}*(?:\s+[FC]\p{L}*)?|st\.\s*C(?![\p{L}])""" +
            """|godz\p{L}*\.?|hours?|hrs?|h(?![\p{L}])|minut\p{L}*|minutes?|mins?|min\.?|sekund\p{L}*|seconds?|secs?|sek\.?|s(?![\p{L}])""" +
            """|kilogram\p{L}*|dekagram\p{L}*|kg|dag|dkg|gram\p{L}*|g(?![\p{L}])|ounces?|oz|pounds?|lbs?|funt\p{L}*|uncj\p{L}*""" +
            """|mililitr\p{L}*|ml|litr\p{L}*|l(?![\p{L}])|fl\.?\s*oz|fluid\s+ounces?|cups?|kub(?:ek|ki|ka|k[óo]w)|szklan\p{L}*|szkl\.?""" +
            """|tablespoons?|tbsps?|tbs|łyżecz\p{L}*|lyzecz\p{L}*|teaspoons?|tsps?|łyż(?:k\p{L}*|ek)|lyz(?:k\p{L}*|ek)""" +
            """|inch(?:es)?|cal[eia]?(?![\p{L}])|cm|mm|″|F(?![\p{L}\d])"""
    /** Liczba (albo zakres „55 to 60”, „350–375”) z jednostką; obie wartości zakresu dostają jednostkę po drugiej. */
    private val WITH_UNIT = Regex("""(?<![\d.,/])($N)(?:\s*(?:-|–|—|to|do)\s*($N))?\s*(?:[-‑](?=inch(?:es)?(?!\p{L})))?($UNIT)""", RegexOption.IGNORE_CASE)

    /** Kubek bywa 236,6 (USA), 240, 242 (stała aplikacji) albo 250 ml (metryczny). */
    private val CUPS_ML = listOf(UnitConv.CUP_USDA_ML, 240.0, UnitConv.CUP_ML, 250.0)
    /** Łyżka 15 ml (metryczna) albo 14,8 ml (USA); łyżeczka 5 ml albo 4,9 ml. */
    const val TBSP_METRIC_ML = 15.0
    const val TSP_METRIC_ML = 5.0

    private fun classify(rawUnit: String): UnitInfo? {
        val u = com.bioos.domain.products.PolishText.fold(rawUnit.trim()).replace(Regex("\\s+"), " ")
        fun temp(f: Boolean) = UnitInfo(Dim.TEMP, if (f) "F" else "C", { v -> listOf(if (f) UnitConv.fToC(v) else v) })
        return when {
            u.first() in "°º˚" -> temp(u.last() == 'f')
            u.startsWith("degree") -> temp(!u.endsWith(" c") && !u.contains(" c"))    // samo „degrees” w przepisie angielskim = °F
            u.startsWith("stopni") -> temp(u.contains(" f"))
            u.startsWith("st.") -> temp(false)
            u == "f" -> UnitInfo(Dim.TEMP, "F", { v -> listOf(UnitConv.fToC(v)) }, bareF = true)
            u.startsWith("godz") || u.startsWith("hour") || u.startsWith("hr") || u == "h" -> UnitInfo(Dim.TIME, "h", { v -> listOf(v * 60.0) })
            u.startsWith("min") -> UnitInfo(Dim.TIME, "min", { v -> listOf(v) })
            u.startsWith("sek") || u.startsWith("sec") || u == "s" -> UnitInfo(Dim.TIME, "s", { v -> listOf(v / 60.0) })
            u.startsWith("kilogram") || u == "kg" -> UnitInfo(Dim.MASS, "g", { v -> listOf(v * 1000.0) })
            u.startsWith("dekagram") || u == "dag" || u == "dkg" -> UnitInfo(Dim.MASS, "g", { v -> listOf(v * 10.0) })
            u.startsWith("gram") || u == "g" -> UnitInfo(Dim.MASS, "g", { v -> listOf(v) })
            u.startsWith("ounce") || u == "oz" || u.startsWith("uncj") -> UnitInfo(Dim.MASS, "oz", { v -> listOf(v * UnitConv.OZ_G) })
            u.startsWith("pound") || u.startsWith("lb") || u.startsWith("funt") -> UnitInfo(Dim.MASS, "lb", { v -> listOf(v * UnitConv.LB_G) })
            u.startsWith("fl") -> UnitInfo(Dim.VOLUME, "floz", { v -> listOf(v * UnitConv.FL_OZ_ML) })
            u.startsWith("mililitr") || u == "ml" -> UnitInfo(Dim.VOLUME, "ml", { v -> listOf(v) })
            u.startsWith("litr") || u == "l" -> UnitInfo(Dim.VOLUME, "ml", { v -> listOf(v * 1000.0) })
            u.startsWith("cup") || u.startsWith("kub") -> UnitInfo(Dim.VOLUME, "cup", { v -> CUPS_ML.map { v * it } })
            u.startsWith("szkl") -> UnitInfo(Dim.VOLUME, "szkl", { v -> listOf(v * 250.0) })
            u.startsWith("lyzecz") || u.startsWith("teaspoon") || u.startsWith("tsp") -> UnitInfo(Dim.VOLUME, "tsp", { v -> listOf(v * TSP_METRIC_ML, v * UnitConv.TSP_ML) })
            u.startsWith("lyz") || u.startsWith("tablespoon") || u.startsWith("tbs") -> UnitInfo(Dim.VOLUME, "tbsp", { v -> listOf(v * TBSP_METRIC_ML, v * UnitConv.TBSP_ML) })
            u.startsWith("inch") || u.startsWith("cal") || u == "″" -> UnitInfo(Dim.LENGTH, "inch", { v -> listOf(v * UnitConv.INCH_CM) })
            u == "cm" -> UnitInfo(Dim.LENGTH, "cm", { v -> listOf(v) })
            u == "mm" -> UnitInfo(Dim.LENGTH, "cm", { v -> listOf(v / 10.0) })
            else -> null
        }
    }

    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.2f".format(Locale.US, v).trimEnd('0').trimEnd('.')

    /** Wszystkie wartości z tekstu: z jednostką (ze swoją wielkością) i — z pozostałego tekstu — liczby bez jednostki. */
    fun measured(text: String): List<Measured> {
        val out = ArrayList<Measured>()
        val masked = StringBuilder(text)
        for (m in WITH_UNIT.findAll(text)) {
            val info = classify(m.groupValues[3]) ?: continue
            val values = listOfNotNull(StepNumbers.value(m.groupValues[1]), m.groupValues[2].takeIf { it.isNotEmpty() }?.let { StepNumbers.value(it) })
            if (values.isEmpty()) continue
            if (info.bareF && values.any { it !in 100.0..600.0 }) continue   // samo „F” bez znaku stopnia: tylko temperatury piekarnika
            val unitText = m.groupValues[3].trim()
            val ingredients = if (info.dim == Dim.MASS || info.dim == Dim.VOLUME)
                IngredientAnchors.after(text, m.range.last + 1) else emptySet()
            for (v in values) out += Measured(v, info.dim, info.tag, info.canon(v), fmt(v) + (if (unitText.first() in "°º˚") "" else " ") + unitText, ingredients)
            for (k in m.range) masked.setCharAt(k, ' ')
        }
        StepNumbers.extract(masked.toString()).forEach { out += Measured(it, null, "", listOf(it), fmt(it)) }
        return out
    }

    /** Ta sama wartość w tej samej jednostce (albo ta sama liczba bez jednostki). */
    fun same(a: Measured, b: Measured): Boolean = a.dim == b.dim && a.tag == b.tag && a.value == b.value

    /**
     * Zgodność wartości: ta sama wielkość i bliskie wartości w jednostce bazowej (temperatura ±5 °C — zaokrąglenie do 5 °C, czas dokładnie,
     * masa/objętość ±8% albo ±1, długość ±8% albo ±0,5 cm). Liczba bez jednostki pasuje do tej samej liczby z jednostką (kontekst nieznany).
     * 350°F ≠ 350°C, 25 min ≠ 25 godzin, 2 łyżki (30 ml) ≠ 300 ml, 2 łyżki (objętość) ≠ 30 g (masa).
     */
    fun compatible(a: Measured, b: Measured): Boolean {
        if (a.dim == null || b.dim == null) return a.value == b.value
        if (a.dim != b.dim) return false
        return a.canon.any { x -> b.canon.any { y ->
            val big = maxOf(Math.abs(x), Math.abs(y))
            when (a.dim) {
                Dim.TEMP -> Math.abs(x - y) <= 5.0
                Dim.TIME -> Math.abs(x - y) <= 0.01
                Dim.LENGTH -> Math.abs(x - y) <= maxOf(0.5, big * 0.08)
                else -> Math.abs(x - y) <= maxOf(1.0, big * 0.08)
            }
        } }
    }
}

/**
 * Strażnik liczb po tłumaczeniu (sprawdzany PRZED przeliczeniem jednostek). Porównuje wartości RAZEM z wielkością fizyczną i jednostką
 * ([MetricEquivalence]) w obie strony: brak wartości z oryginału (z krotnością wystąpień) i wartość z jednostką dopisaną w tłumaczeniu
 * (np. „i jeszcze 7 min”). Poprawne przeliczenie na inną jednostkę (350°F → 175°C, 2 tbsp → 30 ml, 1 cup → 240 ml) jest zgodne;
 * zmiana jednostki bez przeliczenia (350°F → 350°C, 25 min → 25 godzin) — nie. Numeracja kroku („1.”, „Krok 2:”) jest pomijana.
 * Zwraca opisy niezgodności (do oznaczenia „do poprawy”), jedną linię na krok; pusta lista = zgodne.
 */
object TranslationGuard {
    private val NUMBERING = Regex("""(?i)^\s*(?:(?:krok|step)\s*)?\d+\s*[.):]\s+""")
    private val EN_NUMBERS = mapOf(
        "a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
        "eleven" to 11, "twelve" to 12, "fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty" to 40, "forty-five" to 45, "fifty" to 50, "sixty" to 60, "ninety" to 90
    )
    private val EN_WORD_BEFORE_UNIT = Regex(
        """(?i)(?<![\p{L}])(${EN_NUMBERS.keys.sortedByDescending { it.length }.joinToString("|")})\s+(?=(?:minutes?|mins?|hours?|hrs?|seconds?|secs?|degrees?)(?![\p{L}]))"""
    )
    private val HALF_HOUR = Regex("""(?i)(?<![\p{L}])half\s+an\s+hour(?![\p{L}])""")

    /** Liczebniki angielskie przy jednostkach czasu/temperatury („an hour”, „ten minutes”, „half an hour”) → cyfry, żeby „1 godzinę” w tłumaczeniu nie była „dopisana”. */
    private fun englishNumbers(text: String): String =
        EN_WORD_BEFORE_UNIT.replace(HALF_HOUR.replace(text, "30 minutes")) { m -> "${EN_NUMBERS.getValue(m.groupValues[1].lowercase())} " }

    private fun values(text: String) = MetricEquivalence.measured(text.replaceFirst(NUMBERING, ""))

    fun check(original: List<String>, translated: List<String>): List<String> {
        if (original.size != translated.size) return listOf("Liczba kroków po tłumaczeniu (${translated.size}) różni się od oryginału (${original.size}) — sprawdź kroki i liczby.")
        val out = ArrayList<String>()
        for (i in original.indices) {
            val o = values(englishNumbers(original[i]))
            val t = values(translated[i])
            val used = BooleanArray(t.size)
            val matched = BooleanArray(o.size)
            // 1) ta sama wartość w tej samej jednostce, 2) poprawne przeliczenie albo liczba bez jednostki
            for (pass in 0..1) for (a in o.indices) {
                if (matched[a]) continue
                val b = t.indices.firstOrNull { !used[it] && (if (pass == 0) MetricEquivalence.same(o[a], t[it]) else MetricEquivalence.compatible(o[a], t[it])) } ?: continue
                used[b] = true; matched[a] = true
            }
            // brak: wartość z oryginału bez odpowiednika; wyjątek — wartość z jednostką podana w tłumaczeniu tylko po przeliczeniu (inna jednostka)
            val missing = o.indices.filter { a ->
                !matched[a] && !(o[a].dim != null && t.any { it.dim != null && it.tag != o[a].tag && MetricEquivalence.compatible(o[a], it) })
            }.map { o[it].text }
            // dopisane: wartość z jednostką bez odpowiednika w oryginale; wyjątek — przeliczenie wartości z oryginału podane obok („350°F (175°C)”)
            val extra = t.indices.filter { b ->
                !used[b] && t[b].dim != null && o.none { it.dim != null && it.tag != t[b].tag && MetricEquivalence.compatible(it, t[b]) }
            }.map { t[it].text }
            // Compare equivalent amounts, independent of the order used by the translator.
            val displaced = o.filter { it.ingredients.isNotEmpty() }.filter { src ->
                val equivalents = t.filter { MetricEquivalence.same(src, it) || MetricEquivalence.compatible(src, it) }
                equivalents.isNotEmpty() && equivalents.all { dst ->
                    dst.ingredients.isNotEmpty() && dst.ingredients.none { it in src.ingredients }
                }
            }
            if (missing.isEmpty() && extra.isEmpty() && displaced.isEmpty()) continue
            val parts = buildList {
                if (displaced.isNotEmpty()) add("sprawdź składniki przypisane do ilości (" + displaced.joinToString { it.text } + ")")
                if (missing.isNotEmpty()) add("po tłumaczeniu brakuje wartości z oryginału (${missing.joinToString()})")
                if (extra.isNotEmpty()) add("tłumaczenie ma wartości, których nie ma w oryginale (${extra.joinToString()})")
            }
            out += "Krok ${i + 1}: ${parts.joinToString("; ")} — popraw."
        }
        return out
    }

    /**
     * Gdy model nie zwrócił oryginału kroków: każda wartość w krokach (po tłumaczeniu, PRZED przeliczeniem jednostek) musi mieć odpowiednik w tekście
     * źródłowym — z tą samą wielkością i jednostką albo jako poprawne przeliczenie (400 F → 200°C, 2 cups → 480 ml); 350°F w źródle nie uzasadnia 350°C.
     */
    fun checkAgainstSource(translated: List<String>, source: String): List<String> {
        val src = MetricEquivalence.measured(englishNumbers(source))
        val out = ArrayList<String>()
        for (i in translated.indices) {
            val bad = values(translated[i]).filter { v -> src.none { MetricEquivalence.same(it, v) || MetricEquivalence.compatible(it, v) } }
                .map { it.text }.distinct()
            if (bad.isNotEmpty()) out += "Krok ${i + 1}: wartości ${bad.joinToString()} nie ma w tekście źródłowym — sprawdź."
        }
        return out
    }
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
    /** Łyżka 15 ml i łyżeczka 5 ml (objętość — bez przeliczania na gramy, które zależą od gęstości). */
    private val TBSP = Regex("""(?<![a-z])($N)\s*(?:tbsps?|tbs|tablespoons?)\b""", RegexOption.IGNORE_CASE)
    private val TSP = Regex("""(?<![a-z])($N)\s*(?:tsps?|teaspoons?)\b""", RegexOption.IGNORE_CASE)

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
        s = TBSP.replace(s) { m -> val v = StepNumbers.value(m.groupValues[1]) ?: return@replace m.value; "${fmtNum(v * MetricEquivalence.TBSP_METRIC_ML)} ml" }
        s = TSP.replace(s) { m -> val v = StepNumbers.value(m.groupValues[1]) ?: return@replace m.value; "${fmtNum(v * MetricEquivalence.TSP_METRIC_ML)} ml" }
        s = POUND.replace(s) { m -> val v = StepNumbers.value(m.groupValues[1]) ?: return@replace m.value; "${round(v * UnitConv.LB_G, 5)} g" }
        // angielskie jednostki czasu → polskie (zakresy i pojedyncze wartości)
        s = TIME_RANGE.replace(s) { m -> "${m.groupValues[1]}–${m.groupValues[2]} ${timeUnit(m.groupValues[3])}" }
        s = TIME_ONE.replace(s) { m -> "${m.groupValues[1]} ${timeUnit(m.groupValues[2])}" }
        s = OUNCE.replace(s) { m -> val v = StepNumbers.value(m.groupValues[1]) ?: return@replace m.value; "${round(v * UnitConv.OZ_G, 5)} g" }
        return s
    }
}

