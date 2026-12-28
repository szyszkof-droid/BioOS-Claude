package com.bioos.domain.kitchen

import com.bioos.domain.products.PolishText

/**
 * Rozmiar jaja: litery S/M/L/XL (klasy wagowe UE) albo słowa EN (small/medium/large/extra large/jumbo = klasy USDA).
 * Wagi sztuki (bez skorupki) wyłącznie z pliku USDA SR Legacy, `food_portion.csv`, pozycja 171287 „Egg, whole, raw, fresh”: small 38 g, medium 44 g, large 50 g, extra large 56 g, jumbo 63 g.
 * Klasy UE przypisano do USDA po masie jaja w skorupce (UE: S <53 g, M 53–<63 g, L 63–<73 g, XL ≥73 g; USDA: medium ok. 49,6 g, large ok. 56,7 g, extra large ok. 63,8 g, jumbo ok. 70,9 g):
 * S → medium, M → large, L → extra large, XL → jumbo. To PRZYBLIŻENIE — wynik zawsze z uwagą „!”.
 */
enum class EggSize(val grams: Double, val label: String) {
    US_SMALL(38.0, "small"), US_MEDIUM(44.0, "medium"), US_LARGE(50.0, "large"), US_XL(56.0, "extra large"), US_JUMBO(63.0, "jumbo");

    /** Rozmiar w oznaczeniu UE (jak na opakowaniu jaj): odwrotność [ofEu]. */
    val eu: String get() = when (this) { US_SMALL -> "poniżej S"; US_MEDIUM -> "S"; US_LARGE -> "M"; US_XL -> "L"; US_JUMBO -> "XL" }

    companion object {
        fun ofEu(letter: String): EggSize? = when (letter.lowercase()) { "s" -> US_MEDIUM; "m" -> US_LARGE; "l" -> US_XL; "xl" -> US_JUMBO; else -> null }
        fun ofWord(word: String): EggSize? = when (PolishText.fold(word)) {
            "small", "male", "maly" -> US_SMALL
            "medium", "srednie", "sredni", "srednia" -> US_MEDIUM
            "large", "duze", "duzy", "duza" -> US_LARGE
            "jumbo" -> US_JUMBO
            else -> null
        }
    }
}

/** Wynik rozbicia wypowiedzianej nazwy składnika: czysta nazwa produktu + ilość „jak powiedziano” + ewentualny rozmiar jaja. */
data class PhraseSplit(val name: String, val measure: String?, val eggSize: EggSize?, val unitOnly: String?)

/**
 * Wycina z nazwy składnika WSZYSTKIE formy jednostek i liczby („łyżki pieprzu” → pieprzu; „szklanka coli” → coli + miara „szklanka”;
 * „jajka M 2 szt” → jajka + rozmiar M + „2 szt”), żeby produkt był szukany po samej nazwie. Ilość NIE jest zgadywana: jednostka bez liczby daje [PhraseSplit.unitOnly] (pytanie o liczbę).
 */
object ProductPhrase {
    private val UNIT = Regex("""^(lyzk\w*|lyzek|lyzecz\w*|lyzeck\w*|szklank\w*|szklanek|kubek|kubk\w*|kubeczk\w*|szczypt\w*|garsc\w*|puszk\w*|puszek|szt|sztuk\w*|ml|l|g|gr|gram\w*|dag|dkg|kg|tbsp|tsp|cups?|glass\w*|pinch|dash|oz|lb)$""")
    private val NUMBER = Regex("""^\d+(?:[.,]\d+)?$|^\d+/\d+$""")
    private val NUMBER_WORDS = setOf("jeden", "jedna", "jedno", "dwa", "dwie", "trzy", "cztery", "piec", "szesc", "siedem", "osiem", "pol", "poltorej", "poltora", "one", "two", "three", "four", "five", "half")
    private val SINGULAR_UNITS = setOf("lyzka", "lyzeczka", "szklanka", "szczypta", "garsc", "puszka", "kubek", "kubeczek", "cup", "glass", "pinch", "tbsp", "tsp")
    private val STATE_CONNECT = setOf("z", "ze", "w", "we", "from", "in")
    private val CONNECT = setOf("z", "ze", "of")
    private val SIZE_PREFIX = setOf("rozmiar", "rozmiaru", "size", "klasa", "klasy")

    fun split(raw: String): PhraseSplit {
        val toks = SpokenAmounts.numeric(raw.trim()).split(Regex("""[\s;]+|(?<!\d),|,(?!\d)""")).filter { it.isNotEmpty() }
        if (toks.isEmpty()) return PhraseSplit(raw.trim(), null, null, null)
        val folded = toks.map { PolishText.fold(it).trimEnd('.') }
        val isEggPhrase = folded.any { it.startsWith("jaj") || it.startsWith("egg") }
        val keep = BooleanArray(toks.size) { true }
        val measure = ArrayList<String>()
        var size: EggSize? = null
        var i = 0
        while (i < toks.size) {
            val bare = folded[i]
            val numberLike = NUMBER.matches(bare) || bare in NUMBER_WORDS
            when {
                isEggPhrase && size == null && bare in SIZE_PREFIX && i + 1 < toks.size && EggSize.ofEu(folded[i + 1]) != null -> { size = EggSize.ofEu(folded[i + 1]); keep[i] = false; keep[i + 1] = false; i += 2; continue }
                isEggPhrase && size == null && bare == "extra" && i + 1 < toks.size && folded[i + 1] == "large" -> { size = EggSize.US_XL; keep[i] = false; keep[i + 1] = false; i += 2; continue }
                isEggPhrase && size == null && bare in setOf("s", "m", "l", "xl") -> { size = EggSize.ofEu(bare); keep[i] = false }
                isEggPhrase && size == null && EggSize.ofWord(bare) != null -> { size = EggSize.ofWord(bare); keep[i] = false }
                numberLike && (i == 0 || size != null && i == toks.lastIndex || folded.getOrNull(i + 1)?.let(UNIT::matches) == true) -> {
                    measure += toks[i]; keep[i] = false
                }
                UNIT.matches(bare) && !(i > 0 && folded[i - 1] in STATE_CONNECT) -> {          // „z puszki”, „w puszce” to stan/opakowanie, nie ilość: zostaje w nazwie
                    measure += toks[i]; keep[i] = false
                    if (i + 1 < toks.size && folded[i + 1] in CONNECT) { keep[i + 1] = false; i++ }
                }
            }
            i++
        }
        val name = toks.filterIndexed { idx, _ -> keep[idx] }.joinToString(" ").trim()
        if (name.isEmpty()) return PhraseSplit(raw.trim(), null, null, null)      // sama ilość bez nazwy: nic nie wycinamy
        val hasNumber = measure.any { NUMBER.matches(PolishText.fold(it)) || PolishText.fold(it) in NUMBER_WORDS }
        val units = measure.filter { UNIT.matches(PolishText.fold(it).trimEnd('.')) }
        // pojedyncza forma mianownikowa bez liczby („szklanka coli”, „łyżeczka cukru”, „szczypta soli”) znaczy JEDNĄ; liczba mnoga bez liczby („łyżki pieprzu”) wymaga pytania
        val singular = units.singleOrNull()?.let { PolishText.fold(it) in SINGULAR_UNITS } == true
        val unitOnly = if (measure.isNotEmpty() && !hasNumber && units.isNotEmpty() && !singular) units.joinToString(" ") else null
        val measureText = when {
            hasNumber -> measure.joinToString(" ")
            singular && measure.size == 1 -> "1 ${measure[0]}"
            else -> null
        }
        return PhraseSplit(name, measureText, size, unitOnly)
    }
}
