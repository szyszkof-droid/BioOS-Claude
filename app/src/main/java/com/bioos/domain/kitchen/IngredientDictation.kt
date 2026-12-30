package com.bioos.domain.kitchen

import com.bioos.domain.ingredients.PieceUnit
import com.bioos.domain.ingredients.QuantityGrammar
import com.bioos.domain.products.PolishText

/** Zachowujemy jednostkę sprzed normalizacji, bo np. 0,5 kg i 500 g wymagają innych poprawek. */
data class DictatedAmount(
    val quantity: Quantity = Quantity(),
    val spokenUnit: String? = null,
    val corrected: Boolean = false,
    val missingUnitFor: String? = null
)

data class DictatedIngredient(val name: String, val amount: DictatedAmount = DictatedAmount()) {
    val call get() = ToolCall.AddIngredient(name, amount.quantity)
}

/** Poprawka na początku wypowiedzi wymaga kontekstu poprzedniego wiersza lub poprzedniej tury. */
data class DictatedList(
    val entries: List<DictatedIngredient>,
    val leadingFix: DictatedAmount?,
    val unrecognized: List<String>
) {
    val ingredients = entries.map { it.call }
    val previousCorrection get() = leadingFix?.quantity
}

/**
 * Polskie liczebniki słowne do ilości w dyktowaniu: 1–19, 20–90, 100–1000, „pół”, „półtora/półtorej”, liczebniki złożone
 * („dwieście pięćdziesiąt” = 250, „sto pięćdziesiąt” = 150) i „N i pół” („dwa i pół” = 2,5). Wspólne dla [IngredientDictation],
 * [InputCoverage] i dopasowania głosowego w Diecie, żeby wszystkie dzieliły wypowiedź tak samo.
 */
object PolishNumberWords {
    /** Wartości po [PolishText.fold] (bez polskich znaków). */
    val ONES = mapOf(
        "jeden" to 1, "jedna" to 1, "jedno" to 1, "jednej" to 1, "dwa" to 2, "dwie" to 2, "dwoch" to 2, "trzy" to 3, "trzech" to 3,
        "cztery" to 4, "czterech" to 4, "piec" to 5, "szesc" to 6, "siedem" to 7, "osiem" to 8, "dziewiec" to 9
    )
    val TEENS = mapOf(
        "dziesiec" to 10, "jedenascie" to 11, "dwanascie" to 12, "trzynascie" to 13, "czternascie" to 14, "pietnascie" to 15,
        "szesnascie" to 16, "siedemnascie" to 17, "osiemnascie" to 18, "dziewietnascie" to 19
    )
    val TENS = mapOf(
        "dwadziescia" to 20, "trzydziesci" to 30, "czterdziesci" to 40, "piecdziesiat" to 50, "szescdziesiat" to 60,
        "siedemdziesiat" to 70, "osiemdziesiat" to 80, "dziewiecdziesiat" to 90
    )
    val HUNDREDS = mapOf(
        "sto" to 100, "dwiescie" to 200, "trzysta" to 300, "czterysta" to 400, "piecset" to 500, "szescset" to 600,
        "siedemset" to 700, "osiemset" to 800, "dziewiecset" to 900, "tysiac" to 1000
    )
    val HALVES = mapOf("cwierc" to 0.25, "pol" to 0.5, "poltora" to 1.5, "poltorej" to 1.5)

    /** Wszystkie słowa liczebników (po złożeniu znaków). */
    val ALL: Set<String> = ONES.keys + TEENS.keys + TENS.keys + HUNDREDS.keys + HALVES.keys

    private fun rank(w: String): Int = when (w) { in HUNDREDS -> 3; in TENS -> 2; in TEENS, in ONES -> 1; else -> 0 }
    private fun value(w: String): Int = HUNDREDS[w] ?: TENS[w] ?: TEENS[w] ?: ONES[w] ?: 0

    /** Czy słowo [w] (po złożeniu) to dalszy człon liczebnika złożonego po [prev] („dwieście” → „pięćdziesiąt”, „dwadzieścia” → „pięć”). */
    fun continuesCompound(prev: String, w: String): Boolean {
        val r = rank(w); val p = rank(prev)
        return r in 1..2 && p > r && !(p == 2 && w in TEENS)
    }

    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else v.toString()

    /** Zamienia liczebniki słowne (także złożone i „N i pół”) w tekście po złożeniu znaków na cyfry; „deko” → „dag”. */
    fun normalize(folded: String): String {
        val tk = folded.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return normalizeTokens(tk, tk)
    }

    /** Jak [normalize], ale słowa niebędące liczbami zostają w pisowni z wypowiedzi („dwa ząbki” → „2 ząbki”, nie „2 zabki”). */
    fun normalizeKeepingWords(raw: String): String {
        val shown = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return normalizeTokens(shown.map(PolishText::fold), shown)
    }

    /** [tk] — słowa po złożeniu znaków (do rozpoznania liczebników), [shown] — te same słowa w pisowni do wyniku. */
    private fun normalizeTokens(tk: List<String>, shown: List<String>): String {
        val out = ArrayList<String>()
        var i = 0
        while (i < tk.size) {
            val w = tk[i]
            when {
                rank(w) > 0 -> {
                    var total = value(w).toDouble(); var prev = w; i++
                    while (i < tk.size && continuesCompound(prev, tk[i])) { total += value(tk[i]); prev = tk[i]; i++ }
                    if (i + 1 < tk.size && tk[i] == "i" && tk[i + 1] == "pol") { total += 0.5; i += 2 }
                    out += fmt(total)
                }
                w in HALVES -> { out += fmt(HALVES.getValue(w)); i++ }
                w.firstOrNull()?.isDigit() == true && tk.getOrNull(i + 1) == "i" && tk.getOrNull(i + 2) == "pol" -> {
                    val d = w.replace(',', '.').toDoubleOrNull()
                    if (d != null) { out += fmt(d + 0.5); i += 3 } else { out += shown[i]; i++ }
                }
                w == "deko" -> { out += "dag"; i++ }
                else -> { out += shown[i]; i++ }
            }
        }
        return out.joinToString(" ")
    }
}

object IngredientDictation {
    /** Granica słowa niezależna od platformy (na JVM `\b` jest ASCII: po „ć”, „ł” nie działa; na Androidzie — Unicode). */
    private const val B = """(?![\p{L}\d])"""
    internal const val ONES = """jeden|jedna|jedno|jedną|jednej|dwa|dwie|dwóch|dwoch|trzy|trzech|cztery|czterech|pięć|piec|sześć|szesc|siedem|osiem|dziewięć|dziewiec"""
    internal const val TEENS = """dziesięć|dziesiec|jedenaście|jedenascie|dwanaście|dwanascie|trzynaście|trzynascie|czternaście|czternascie|piętnaście|pietnascie|szesnaście|szesnascie|siedemnaście|siedemnascie|osiemnaście|osiemnascie|dziewiętnaście|dziewietnascie"""
    internal const val TENS = """dwadzieścia|dwadziescia|trzydzieści|trzydziesci|czterdzieści|czterdziesci|pięćdziesiąt|piecdziesiat|sześćdziesiąt|szescdziesiat|siedemdziesiąt|siedemdziesiat|osiemdziesiąt|osiemdziesiat|dziewięćdziesiąt|dziewiecdziesiat"""
    internal const val HUNDREDS = """tysiąc|tysiac|dziewięćset|dziewiecset|osiemset|siedemset|sześćset|szescset|pięćset|piecset|czterysta|trzysta|dwieście|dwiescie|sto"""
    internal const val HALF = """półtorej|poltorej|półtora|poltora|pół|pol|ćwierć|cwierc"""
    /** Liczebnik słowny, także złożony („dwieście pięćdziesiąt”, „dwadzieścia pięć”) i z „i pół”; dłuższe formy przed krótszymi. */
    internal const val WORD_NUMBER =
        """(?:(?:(?:$HUNDREDS)$B(?:\s+(?:$TENS)$B)?(?:\s+(?:$TEENS|$ONES)$B)?|(?:$TENS)$B(?:\s+(?:$ONES)$B)?|(?:$TEENS)$B|(?:$ONES)$B)(?:\s+i\s+(?:pół|pol)$B)?|(?:$HALF)$B)"""
    internal const val NUMBER = """(?:\d+(?:[.,]\d+)?(?:/\d+)?(?:\s+i\s+(?:pół|pol)$B)?|$WORD_NUMBER)"""
    /** Jednostki i miary kuchenne (mianownik, dopełniacz, l. mn.); „dkg / dekagram / deko” = 10 g. */
    internal const val UNIT =
        """(?:kilogram\p{L}*|dekagram\p{L}*|gram\p{L}*|mililitr\p{L}*|litr\p{L}*|[łl]y[żz]ecz\p{L}*|[łl]y[żz](?:k\p{L}*|ek)|szklan\p{L}*|sztuk\p{L}*|szt|z[ąa]b(?:ek|ki|k[óo]w|kami)|gar[śs][ćc]\p{L}*|miar(?:k[aęei]|ek|kami)|kost(?:ka|ki|ek|kę|ke)|opakowa\p{L}*|opak|pusz(?:ka|ki|ek|kę|ke)|krom(?:ka|ki|ek|kę|ke)|plast(?:er|ry|rów|row|erek|erki|erków|erkow)|p[ęe]cz(?:ek|ki|k[óo]w)|s[łl]oik\p{L}*|kub(?:ek|ki|k[óo]w|ka)|szczypt\p{L}*|kilo|dek[ao]|dkg|kg|dag|ml|g|l)"""
    /** Miara w liczbie pojedynczej bez liczby = 1 („łyżkę”, „szczypta”, „garść”, „ząbek”, „kromka”, „plaster”). */
    internal const val SINGULAR =
        """(?:kilo|kilogram|[łl]y[żz]eczk[ęeaą]|[łl]y[żz]k[ęeaą]|szklank[ęeaą]|z[ąa]bek|gar[śs][ćc]|miark[aęe]|szczypt[aęe]|krom(?:ka|kę|ke)|plaster(?:ek)?|p[ęe]czek|kostk[aęe]|pusz(?:ka|kę|ke)|opakowanie|s[łl]oik|kubek)"""
    /** Po liczbie: nie procent (zawartość tłuszczu „3,2%”, „5 procent”), nie temperatura ani czas („180 stopniach”, „20 minut”). */
    internal const val NOT_UNIT_FOLLOW = """(?!\s*(?:%|procent|stopn|minut|godz|sekund|min$B|sek$B))"""
    /** Goła liczba to ilość tylko wtedy, gdy nie stoi za nią jednostka (inaczej „ryż | 100 g” rozcinałoby „100” od „g”). */
    private const val AMOUNT = """(?:$NUMBER\s*$UNIT$B|$SINGULAR$B|$NUMBER(?![\p{L}\d.,/%])$NOT_UNIT_FOLLOW(?!\s*$UNIT$B))"""

    private val prefix = Regex("""(?i)^($AMOUNT)\s+(.+)$""")
    private val suffix = Regex("""(?i)^(.+?)\s+($AMOUNT)$""")
    private val onlyAmount = Regex("""(?i)^$AMOUNT$""")
    private val incompleteCorrection = Regex("""(?i)^(?:poprawka|korekta|jednak|nie\s+(?:to\s+)?(?:było|bylo|chodziło o|chodzilo o|miało być|mialo byc))[\s:!?…]*$""")
    private val correction = Regex("""(?i)^(?:(?:a\s+)?nie\s+jednak|jednak|poprawka|korekta)[:,]?\s+($AMOUNT)$""")
    private val explicitUnit = Regex("""(?i)^(?:$NUMBER\s*)?($UNIT)$""")
    /**
     * Poprawka ilości powiedziana BEZ przecinków (systemowe rozpoznawanie mowy ich nie wstawia): „200 g ryżu nie jednak 150 g”, „… a nie jednak 150 g”,
     * „… jednak 150 g”, „… poprawka 150 g”, a także „…, nie, jednak 150 g” → jedna postać „…, a nie jednak 150 g”. Tylko gdy dalej stoi SAMA ilość
     * kończąca pozycję (koniec, przecinek, średnik, kropka albo „i / oraz”) — „jednak” w innym zdaniu niczego nie rozcina. Lookbehind ma stałą długość.
     */
    private val spokenCorrection = Regex(
        """(?i)\s*,?\s*(?<![\p{L}\d])(?:(?:a\s*,?\s+)?nie\s*,?\s*jednak|nie\s*,|(?:a\s+)?w[łl]a[śs]ciwie|jednak|poprawka|korekta)(?![\p{L}\d])\s*[:,]?\s*(?=$AMOUNT\s*(?:$|[,;.\n]|(?:i|oraz|jednak|poprawka|korekta)\s))"""
    )
    // „i” przed ilością dzieli pozycje („200 g ryżu i pół banana”); „dwa i pół” jest wcześniej zamieniane na „2.5” ([mixedHalf]), więc się nie rozpada
    private val split = Regex("""(?i)[;\n]+|(?<!\d)[.,]|[.,](?!\d)|\s+(?:i|oraz)\s+(?=$AMOUNT(?:\s|$))|\s+(?=(?:a\s+nie\s+jednak|poprawka)\b)""")
    /** „<liczba> i pół” = jedna ilość (bez lookbehindu o zmiennej długości: liczba jest grupą, a nie warunkiem wstecz). */
    private val mixedHalf = Regex("""(?i)(?<![\p{L}\d])(\d+|$TEENS|$ONES)\s+i\s+(?:pół|pol)(?![\p{L}\d])""")
    /** Własna etykieta zawartości („5% tłuszczu”, „3,2 procent”) po spójniku = osobny produkt, nie dalszy ciąg nazwy poprzedniego. */
    private val percentLabel = Regex("""(?i)(?<![\p{L}\d])\d+(?:[.,]\d+)?\s*(?:%|procent)""")
    private val preposition = Regex("""(?i)(?:^|\s)(?:z|ze|o\s+smaku)\s""")
    private val intro = Regex("""(?i)^(?:dodaj[ęe]?|(?:zjad[łl]|wypi[łl]|jad[łl]|spo[żz]y[łl])(?:em|am)|dorzu[ćc]|wlej)\s+(?:jeszcze\s+)?""")
    private val nextAmount = Regex("""(?i)\s+(?=$AMOUNT\s+(?!procent\b)\p{L})""")
    private val singularOnly = Regex(SINGULAR, RegexOption.IGNORE_CASE)
    /** Pozycja „nazwa + ilość z jednostką” na końcu („kurczak 200 g”, „czosnek 2 ząbki”). */
    private val trailingItem = Regex("""(?i)^(.*\p{L}.*?)\s+(?:$NUMBER\s*$UNIT|$SINGULAR)$B$""")
    private val unitWord = Regex("""(?i)^$UNIT$B""")
    /** Ilość z jednostką lub miarą („100 g”, „2 ząbki”, „łyżka”) — tylko taka uzasadnia podział na nową pozycję („mąka typ 500” nie). */
    private val unitAmount = Regex("""(?i)(?<![\p{L}\d])(?:$NUMBER\s*$UNIT|$SINGULAR)$B""")
    /** Słowa po liczbie, które nie czynią z niej ilości składnika: czas, temperatura, procent. */
    private val notUnitWord = Regex("""(?i)^(?:stopn|minut|godz|sekund|min$B|sek$B|%|procent)""")
    /** Wypowiedź z czasem albo temperaturą („20 minut w 180 stopniach”) to instrukcja, a nie składnik. */
    private val timeOrTemperature = Regex("""(?i)(?<![\p{L}\d])$NUMBER\s*(?:stopn|minut|godz|sekund|min$B|sek$B|°\s*[cf]$B)""")
    internal fun containsCookingParameter(text: String): Boolean = timeOrTemperature.containsMatchIn(text)
    private val CONNECTORS = setOf("i", "oraz")

    /** Prośba o przepis doczepiona do listy składników („100 g ryżu i 2 jajka, daj przepis”, „podaj przepis”, „zaproponuj przepis na obiad”). */
    private val recipeRequest = Regex(
        """(?i)(?:^|[,;.]\s*|\s+(?:i|a|oraz)\s+|\s+)(?:a\s+)?(?:teraz\s+)?(?:daj|podaj|zaproponuj|wymyśl|wymysl|poproszę|poprosze|proszę\s+o|prosze\s+o)\s+(?:mi\s+)?(?:jaki[śs]\s+)?(?:przepis\p{L}*|pomys[łl]\p{L}*\s+na)(?![\p{L}]).*$"""
    )

    /** Tekst bez doczepionej prośby o przepis i informacja, czy była — prośba NIGDY nie jest parsowana jako produkt („daj przepis” 0 g). */
    fun withoutRecipeRequest(text: String): Pair<String, Boolean> {
        val m = recipeRequest.find(text) ?: return text to false
        return text.substring(0, m.range.first).trim().trimEnd(',', ';', '.').trim() to true
    }

    /** Wyszukiwarka dostaje poprawną pisownię, a wiadomość zachowuje oryginalny transkrypt. */
    fun lookupName(spoken: String): String = spoken
        .replace(Regex("""(?i)\bkako\b"""), "kakao")
        .replace(Regex("""(?i)\bdeko\s?morr?eno\b"""), "DecoMorreno")

    /** Ujednolica poprawkę ilości z mowy ([spokenCorrection]) — wspólne dla Kuchni ([parse]) i dyktowania w Diecie. */
    private val correctedHalf = Regex("""(?i)(?<![\p{L}\d])(jednak|poprawka|korekta)[:,]?\s+(\d+|$WORD_NUMBER)\s+i\s+(?:pół|pol)$B""")
    private val listMarker = Regex("""(?m)^[ \t]*[-•–]\s+""")
    private val optionalExample = Regex("""(?i)\s*\(np\.\s*[^()]*\)""")

    // Przecinek pomiędzy cyframi jest separatorem dziesiętnym, pozostałe rozdzielają wpisy.
    internal val listSeparator = Regex("""[;\n·]+|\s+\+\s+|(?<!\d),|,(?!\d)""")
    private val unicodeFraction = Regex("""(?:(\d+)[ \t\u00a0]*)?([¼½¾])""")

    // Złóż jedną ilość przed podziałem na składniki. Jednostka zostaje, również dla późniejszej korekty.
    private val compoundNumber = Regex("""(?i)(?<![\d.,/])\d+\s+(?:i\s+)?\d+/[1-9]\d*(?=\s*$UNIT$B)""")
    private val percentage = Regex("""(?i)(?<![\p{L}\d.,])(\d+(?:[.,]\d+)?|$WORD_NUMBER|zero)(?:\s+przecinek\s+(\d+|$WORD_NUMBER|zero))?(?:\s+(?:procent(?:a|ów|ow)?|proc\.?)$B|\s*%)""")

    // Two numbers linked before a percent sign do not identify a single variant.
    // Keep the connector with them until the user resolves the whole expression.
    private val percentChoice = Regex("""(?i)(?<![\p{L}\d.,])(?:\d+(?:[.,]\d+)?|$WORD_NUMBER|zero)%?\s+(?:i|oraz|lub|albo|czy)\s+\d+(?:[.,]\d+)?%""")

    internal fun hasPercentChoice(text: String) = '%' in text && percentChoice.containsMatchIn(text)

    /** Odpowiedź jest dozwolona tylko dla jednego, nadal nierozstrzygniętego wariantu. */
    internal fun completePercentage(fragment: String, reply: String): String? {
        val percent = canonicalCorrections(reply).takeIf { percentage.matches(it) } ?: return null
        val choice = percentChoice.findAll(fragment).singleOrNull() ?: return null
        return fragment.replaceRange(choice.range, percent)
    }

    internal fun linksPercentages(left: String, right: String): Boolean {
        val next = right.takeWhile { !it.isWhitespace() }
        return next.endsWith('%') && hasPercentChoice("${left.takeLastWhile { !it.isWhitespace() }} i $next")
    }

    private fun normalizePercentages(text: String): String = percentage.replace(text) { m ->
        fun digits(value: String) = if (value.equals("zero", true)) "0"
            else PolishNumberWords.normalize(PolishText.fold(value))
        val whole = m.groupValues[1].let { if (it.first().isDigit()) it else digits(it) }
        val fraction = digits(m.groupValues[2])
        when {
            fraction.isEmpty() -> "$whole%"
            whole.all(Char::isDigit) && fraction.all(Char::isDigit) -> "$whole,$fraction%"
            else -> m.value
        }
    }

    private const val PACK = """(?:paczk(?:a|i|ę|e)|paczek|opakowa(?:nie|nia|ń|n)|torebk(?:a|i|ę|e)|torebek|saszetk(?:a|i|ę|e)|saszetek|pusz(?:ka|ki|ek)|butelek|butelk(?:a|i|ę|e)|kubeczk(?:i|a|ów|ow)|kubeczek|pude[łl](?:ko|ka|ek)|s[łl]oicz(?:ek|ki|ków|kow)|mis(?:ka|ki|ek|kę|eczk(?:a|i|ę)|eczek)|porcj(?:a|e|i|ę)|krom(?:ka|ki|ek|kę)|plast(?:er|ry|rów|row|erek|erki|erków|erkow)|sztuk(?:a|i|ę)?)"""
    private const val TIMES = """(?:\s*[×x]\s*|\s+razy\s+(?:po\s+)?|\s+$PACK\s+po\s+)"""
    private val productOfNumbers = Regex("""(?i)(?<![\p{L}\d.,/])($NUMBER)$TIMES($NUMBER)(?=\s*$UNIT$B|\s+\p{L})""")

    private fun factor(raw: String): Double? {
        val n = PolishNumberWords.normalize(PolishText.fold(raw)).replace(',', '.')
        val numerator = n.substringBefore('/').toDoubleOrNull() ?: return null
        val divisor = n.substringAfter('/', "1").toDoubleOrNull() ?: return null
        return (numerator / divisor).takeIf { it.isFinite() && it > 0.0 && divisor > 0 }
    }

    private val fractionBar = Regex("""(?<=\d)\s*/\s*(?=\d)""")
    private const val WEIGHT_CUE = """o\s+(?:masie|wadze|pojemno[śs]ci)"""
    private const val MASS_VOLUME = """(?:[kdm]?g|dkg|dag|kilo|dek[ao]|ml|l|mililitr\p{L}*|litr\p{L}*|(?:kilo|deka)?gram\p{L}*)"""
    // Neither join separate ingredients nor move weights across exclusions or corrections.
    private const val LABEL_WORD = """(?!(?:i|a|oraz|ale|bez|nie|lub|po|jednak|zamiast|$WEIGHT_CUE)$B)[\p{L}-]+"""
    private val namedPack = Regex(
        """(?i)(?<![\p{L}\d.,/])($NUMBER)\s+($PACK)\s+($LABEL_WORD(?:\s+$LABEL_WORD){0,5})\s+(?:(po|$WEIGHT_CUE)\s+)?($NUMBER)\s*($MASS_VOLUME)$B(?=$|\s*(?:[,;.!]|\n|\d+(?:[,.]\d+)?%|(?:i|oraz|jednak|dodaj)$B))"""
    )
    private val mealHeader = Regex(
        """(?i)^(?:na\s+(?:drugie\s+)?(?:[śs]niadanie|obiad|kolacj[ęe]|podwieczorek|przek[ąa]sk[ęe]))\s*[:,]?\s+(?=$AMOUNT\s+\p{L})"""
    )
    private val unclearPack = Regex("""(?i)(?<!\p{L})$PACK\s+[^;\n]*?$WEIGHT_CUE$B""")
    private val implicitPackSize = Regex(
        """(?i)(?<![\p{L}\d.,/])($NUMBER)\s+($PACK)\s+(?=$NUMBER\s*$MASS_VOLUME$B)"""
    )

    private fun normalizeCompoundNumbers(text: String, onPackage: (() -> Unit)? = null): String {
        // Form a complete operand before expanding multiplication or finding ingredient boundaries.
        val halves = halfNoun.replace(text) { it.groupValues[1] + "pół" }
        val joined = fractionBar.replace(halves, "/")
        val numbers = compoundNumber.replace(joined) { m ->
            val value = QuantityGrammar.parse(m.value + " g").grams
            if (value != null && value.isFinite() && value > 0) value.toBigDecimal().stripTrailingZeros().toPlainString()
            else m.value
        }
        // First put a stated package weight next to the count. Leave unclear scopes for review.
        val reordered = namedPack.replace(bindFractions(numbers)) { m ->
            onPackage?.invoke()
            val (count, pack, name, cue, size, unit) = m.destructured
            // Without "po", a weight after several packs may denote the total.
            if (cue.isBlank() && (factor(count) ?: return@replace m.value) > 1) m.value
            else "$count $pack po $size $unit $name"
        }
        val sized = implicitPackSize.replace(reordered) { onPackage?.invoke(); it.value + "po " }
        return productOfNumbers.replace(sized) { match ->
            if (onPackage != null && packageMarker.containsMatchIn(match.value)) onPackage()
            val count = factor(match.groupValues[1]) ?: return@replace match.value
            val amount = factor(match.groupValues[2]) ?: return@replace match.value
            val total = java.math.BigDecimal.valueOf(count).multiply(java.math.BigDecimal.valueOf(amount)).toDouble()
            if (total.isFinite() && total > 0.0) (if ('/' in match.value) (count * amount) else total).toBigDecimal().stripTrailingZeros().toPlainString()
            else match.value
        }
    }

    // A proper fraction before a mass is a factor, not a count of pieces.
    private val fractionOf = Regex(
        """(?i)(?<![\d.,/])([1-9]\d*)/([1-9]\d*)\s+(?:z\s+)?($NUMBER)(?=\s*$UNIT$B)"""
    )

    private fun bindFractions(text: String): String = fractionOf.replace(text) { m ->
        val (top, bottom, size) = m.destructured
        val numerator = top.toIntOrNull() ?: return@replace m.value
        val denominator = bottom.toIntOrNull() ?: return@replace m.value
        val base = factor(size) ?: return@replace m.value
        if (numerator >= denominator) return@replace m.value
        base.toBigDecimal().multiply(numerator.toBigDecimal())
            .divide(denominator.toBigDecimal(), java.math.MathContext.DECIMAL128)
            .stripTrailingZeros().toPlainString()
    }

    private val substitution = Regex("""(?i)(?<!\p{L})(?:zamiast|w\s+miejsce|w\s+zamian\s+za)$B""")
    // W zdaniu przeciwstawnym samo rozcięcie przy kolejnej liczbie może zmienić
    // odrzuconą alternatywę w składnik. Korekta i wyraźny zakaz mają własne reguły.
    private val contrast = Regex(
        """(?i)(?<![\p{L}\d])(?:(?:a|ale|lecz|tylko|natomiast)\s+(nie)$B(?!\s*,?\s*jednak$B)|nie\s+za[śs]$B)"""
    )
    private val additionalItem = Regex("""(?i)(?<!\S)(?:(?:i|a|oraz)\s+)?do\s+tego\s+(?=$AMOUNT\s+\p{L})""")
    private val sharedMeasure = Regex("""(?i)^po\s+($NUMBER\s*$UNIT)$B\s+(.+)$""")
    private val shareJoin = Regex("""(?i)\s+(?:i|oraz)\s+""")
    private val scopeChange = Regex("""(?i)(?<!\p{L})(?:z|ze|bez|na|o|do|po|dla|lub|albo|nie|tylko|oprócz|zamiast)$B""")
    private val measurePrefix = Regex("""(?i)^(?:$AMOUNT)$B""")

    /** Use one explicit measure for every unmeasured name in a simple list. */
    private fun distribute(text: String): String {
        val clause = text.trim().replaceFirst(intro, "")
        val m = sharedMeasure.matchEntire(clause) ?: return text
        val (amount, tail) = m.destructured
        if (scopeChange.containsMatchIn(tail) || listSeparator.containsMatchIn(tail)) return text
        val names = tail.split(shareJoin)
        if (names.size !in 2..12 || names.any { name ->
                name.none { it.isLetter() } || name.any { it.isDigit() } ||
                    measurePrefix.containsMatchIn(name.trim()) || massOrVolume.containsMatchIn(name)
            }) return text
        return names.joinToString("; ") { "$amount $it" }
    }

    // Miara na końcu może dotyczyć dodatku albo całego dania. Bez rozstrzygnięcia nie przypisuj jej żadnemu.
    private val measuredAddition = Regex(
        """(?i)\p{L}\s+ze?\s+(?:\p{L}+\s+){0,3}\p{L}+(?:em|ą|ami)\s+(?:$NUMBER\s*)?[łl]y[żz](?:ecz|k|ek)\p{L}*$B(?=\s*(?:$|[,;.\n]|(?:i|oraz)\s))"""
    )

    internal fun unclearScope(text: String): Boolean =
        exclusionHeading.containsMatchIn(text) || measuredAddition.containsMatchIn(text) ||
            substitution.containsMatchIn(text) || sharedMeasure.matches(text.trim().replaceFirst(intro, "")) ||
            contrast.findAll(text).any { match ->
                val position = match.groups[1]?.range?.first
                position == null || !negatedAction.matchesAt(text, position)
            }

    internal fun containsPackageMeasure(text: String): Boolean {
        var present = false
        normalizeCompoundNumbers(expandUnicodeFractions(SpokenAmounts.meal(text))) { present = true }
        return present
    }

    private val packageMarker = Regex("""(?i)(?<!\p{L})$PACK\s+po\b""")

    private val interval = Regex(
        """(?i)(?<![\p{L}\d.,/])$NUMBER(?:\s*$UNIT)?(?:\s+do\s+|\s*[-–—]\s*)(?:$NUMBER|stu|dwustu|trzystu)(?=\s|$|$UNIT$B)"""
    )
    private val halfNoun = Regex(
        """(^|[,;\n]\s*|(?<!\S)(?:i|oraz|dodaj|dorzu[ćc]|wlej|jeszcze|po)\s+)po[łl]ow[aęey](?=\s+\p{L})""",
        RegexOption.IGNORE_CASE
    )
    private val invalidNumber = Regex("""(?i)(?<![\p{L}\d])(?:[-−]\d|minus\s+(?=\d|\p{L})|(?:\d+|zero)\s*/\s*0+(?!\d))""")
    private val incompleteProduct = Regex("""(?i)(?<![\p{L}\d])(?:$NUMBER|zero)(?:\s+razy\b|\s+$PACK\s+po\b|\s*[×x](?=\s|\d))""")
    private val negatedAction = Regex("""(?i)(?<![\p{L}\d])nie\s+(?:(?:chc[ęe]|chcemy|nale[żz]y|trzeba|wolno)\s+)?(?:dodawa[jćc]|doda[jćc]|dorzuca[jć]|dorzu[ćc]|wlewaj|wlej|uwzgl[ęe]dniaj|(?:do)?licz(?:aj)?|wpisuj|wpisz)$B""")
    // Nagłówek wykluczenia obejmuje również dalsze pozycje po przecinku lub spójniku.
    private val exclusionHeading = Regex("""(?i)(?<!\p{L})(?:bez|without|nie|pomi[ńn]|usu[ńn]|wyklucz|wykluczenia|$negatedAction)\s*:""")
    // A quantified exclusion can follow a complete item without spoken punctuation.
    // Keep an ordinary product qualifier attached ("bez cukru", "bez laktozy").
    private val measuredExclusion = Regex("""(?i)(?<!\S)(?:bez|without)(?=\s+$AMOUNT(?:\s|$))""")
    private val excludedClause = Regex("""(?i)^\s*(?:bez|without)\s+""")
    private val cookingAction = Regex("""(?i)(?:^|\s)(?:piecz|gotuj|ugotuj|sma[żz]|podsma[żz]|grzej|podgrzej|du[śs])\s+.*$""")
    private val spokenSign = Regex("""^[-−]\s+(?=\d)""")

    /** Rozpoznawanie głosowe rozdziela minus i liczbę. Wklejone listy nadal używają punktorów. */
    fun speechInput(text: String): String =
        if ('\n' in text) text else text.trim().replaceFirst(spokenSign, "−")

    internal fun invalidExpression(text: String) = invalidNumber.containsMatchIn(text) ||
        interval.containsMatchIn(text) || incompleteProduct.containsMatchIn(text) || unclearPack.containsMatchIn(text) ||
            namedPack.containsMatchIn(text) ||
            negatedAction.containsMatchIn(text) || excludedClause.containsMatchIn(text) || measuredExclusion.containsMatchIn(text)

    private val massOrVolume = Regex("""(?i)(?<![\p{L}\d])$NUMBER\s*$MASS_VOLUME$B""")
    internal fun conflictingAmounts(part: String): Boolean {
        val measures = massOrVolume.findAll(part).take(2).toList()
        if (measures.size < 2) return false
        val gap = part.substring(measures[0].range.last + 1, measures[1].range.first)
        return gap.any(Char::isLetter) && !isAmountCorrection(part.substring(measures[0].range.last + 1).trim()) &&
            part.substring(measures[1].range.last + 1).isBlank()
    }

    internal fun withoutCookingInstructions(text: String): String {
        if (!timeOrTemperature.containsMatchIn(text)) return text
        return text.replace(cookingAction, "").trim()
    }

    private val action = Regex("""(?i)($negatedAction|$measuredExclusion)|(?<!\S)(?:dodaj|dorzu[ćc]|wlej)$B""")
    private val actionJoin = Regex("""(?i)\s+(?:ale|lecz|i|oraz|a)$""")

    // Dictation often omits the comma at an imperative. Only cut out a veto when
    // the other clause also has a clear boundary. Keep a trailing veto unresolved.
    private fun separateVetoes(text: String): String {
        if (!negatedAction.containsMatchIn(text) && !measuredExclusion.containsMatchIn(text)) return text
        val verbs = action.findAll(text).toList()
        var start = 0
        var negative = false
        return buildString {
            for ((i, verb) in verbs.withIndex()) {
                val veto = verb.groups[1] != null
                val left = text.substring(start, verb.range.first).trim()
                val subject = left.replace(actionJoin, "")
                val food = subject.replaceFirst(intro, "")
                val complete = prefix.matches(food) || trailingItem.matches(food)
                val end = verbs.getOrNull(i + 1)?.range?.first ?: text.length
                val objectText = text.substring(verb.range.last + 1, end).trim()
                if (left.isNotEmpty() && !left.endsWith(',') && !left.endsWith(';') &&
                    objectText.any(Char::isLetter) && !objectText.startsWith(',') &&
                    ((!veto && negative) || (veto && !negative && complete))) {
                    append(subject).append("; ")
                    start = verb.range.first
                }
                negative = veto
            }
            append(text.substring(start))
        }
    }

    private val seasoningPair = Regex(
        """(?i)(?<!\S)(\p{L}+)\s+(?:i|oraz)\s+(\p{L}+)\s+do\s+smaku$B"""
    )

    private fun separateSeasonings(text: String): String {
        if (!text.contains("smaku", ignoreCase = true)) return text
        return seasoningPair.replace(text) { pair ->
            val left = text.substring(0, pair.range.first).substringAfterLast(';').substringAfterLast(',').trim()
            val main = left.replaceFirst(intro, "")
            val first = pair.groupValues[1]
            val second = pair.groupValues[2]
            if (prefix.matches(main) && Seasonings.isSeasoning(first) && Seasonings.isSeasoning(second) &&
                !invalidExpression(left) && PolishText.tokens(left).none { it in setOf("bez", "z", "ze", "without", "with") }) {
                "; $first; $second do smaku"
            } else pair.value
        }
    }

    private fun protectExclusions(text: String): String {
        if (',' !in text) return text
        var start = 0
        return listSeparator.replace(text) { sep ->
            val left = text.substring(start, sep.range.first)
            val end = sep.range.last + 1
            val right = text.substring(end).substringBefore(';').substringBefore('\n').substringBefore(", ").trim()
            if (sep.value == "," && continuesExclusion(left, right) && !isAmountCorrection(right)) " i "
            else {
                start = end
                sep.value
            }
        }
    }

    private fun expandUnicodeFractions(text: String): String = unicodeFraction.replace(text) { match ->
        val whole = match.groupValues[1].ifEmpty { "0" }
        val decimal = when (match.groupValues[2]) {
            "¼" -> "25"
            "½" -> "5"
            else -> "75"
        }
        "$whole.$decimal"
    }

    internal fun normalizeFractions(text: String): String = normalizeCompoundNumbers(expandUnicodeFractions(text))

    // Stan dopowiedziany po masie zamyka tę samą pozycję. Przenieś go przed miarę, zanim rozdzielimy listę.
    private val stateAfterMeasure = Regex(
        """(?i)(?<=\p{L})\s+($NUMBER\s*$MASS_VOLUME)$B\s+((?:such|surow|ugotowan|gotowan|pieczon|smażon|grillowan)(?:y|e|a|ego|ej|ych|ą|i))(?=\s*(?:$|[,;.\n]|(?:i|oraz)\s))"""
    )

    /** Jednowyrazowy tytuł przed dwukropkiem nie jest pierwszym składnikiem listy. */
    private fun withoutListHeading(text: String): String {
        if (':' !in text || exclusionHeading.containsMatchIn(text)) return text
        val title = text.substringBefore(':').replaceFirst(intro, "").trim()
        val rest = text.substringAfter(':').trimStart()
        if (!isPlainLabel(title) || !unitAmount.matchesAt(rest, 0) || unitAmount.findAll(rest).take(2).count() < 2) return text
        return rest
    }

    private fun isPlainLabel(text: String): Boolean {
        if (text.isEmpty() || !text.all(Char::isLetter) || onlyAmount.matches(text)) return false
        val word = PolishText.fold(text)
        return word !in PolishNumberWords.ALL && word !in CONNECTORS &&
            word !in setOf("bez", "nie", "zamiast", "jednak", "poprawka", "korekta", "usun", "pomin", "without")
    }

    private val ambiguousSubject = Regex("""(?i)(?<!\p{L})(?:i|oraz|czy|lub|albo|nie|tylko|oprócz|zamiast|bez$|without$)$B""")

    // Przecinek między nazwą a samą miarą może być pauzą. Łączymy tylko
    // sąsiednie fragmenty, zanim Dieta i Kuchnia podzielą listę na wiersze.
    private fun attachTrailingMeasure(text: String): String {
        if (',' !in text) return text
        val boundaries = split.findAll(text).toList()
        val result = StringBuilder(text)
        for ((index, boundary) in boundaries.withIndex()) {
            if (boundary.value != ",") continue
            val start = boundaries.getOrNull(index - 1)?.range?.last?.plus(1) ?: 0
            val end = boundaries.getOrNull(index + 1)?.range?.first ?: text.length
            val right = text.substring(boundary.range.last + 1, end).trim()
            if (!unitAmount.matches(right) || invalidExpression(right)) continue
            val left = text.substring(start, boundary.range.first).trim().replaceFirst(intro, "")
            if (prefix.matches(left) || suffix.matches(left) || onlyAmount.matches(left) ||
                invalidExpression(left) || hasPercentChoice(left) || incompleteCorrection.matches(left) ||
                ambiguousSubject.containsMatchIn(left)) continue
            // Liczba w etykiecie procentowej nie jest ilością porcji.
            val name = percentLabel.replace(left, "").trim()
            if (name.any { !it.isLetter() && !it.isWhitespace() && it != '-' } ||
                !isPlainLabel(name.substringBefore(' '))) continue
            result[boundary.range.first] = ' '
        }
        return result.toString()
    }

    fun canonicalCorrections(text: String): String {
        val clean = normalizePercentages(normalizeFractions(SpokenAmounts.meal(text))).trimEnd().trimEnd('.', '!').replace(listMarker, "").replace(optionalExample, "")
            .replaceFirst(mealHeader, "")
        val clarified = correctedHalf.replace(withoutListHeading(clean)) { m ->
            val after = clean.substring(m.range.last + 1).trimStart()
            val (correctionWord, number) = m.destructured
            val next = after.takeWhile(Char::isLetter)
            if (next.isNotEmpty() && !unitWord.matches(next) && next !in CONNECTORS) {
                "$correctionWord $number; pół"
            } else "$correctionWord " + PolishNumberWords.normalize(PolishText.fold("$number i pół"))
        }
        val clauses = separateVetoes(clarified.replace(spokenCorrection, ", a nie jednak "))
        val separated = clauses.replace(additionalItem, "; ")
        val withState = stateAfterMeasure.replace(separated) { " ${it.groupValues[2]} ${it.groupValues[1]}" }
        return attachTrailingMeasure(distribute(protectExclusions(separateSeasonings(withState))))
    }

    internal fun isAmountOnly(text: String): Boolean =
        onlyAmount.matches(normalizeFractions(text.trim().trimEnd('.', '!')).replaceFirst(intro, ""))

    fun isAmountCorrection(text: String) = correction.matches(text.trim())

    private fun amount(raw: String, correction: Boolean = false): DictatedAmount? {
        val q = quantity(raw) ?: return null
        val unit = explicitUnit.matchEntire(raw)?.groupValues?.get(1)
        // Zwykła liczba przed nazwą oznacza sztuki. Sama liczba po „jednak” czeka na jednostkę.
        val spoken = unit ?: if (!correction && q.pieces != null) "szt" else null
        return DictatedAmount(q, spoken, corrected = correction)
    }

    /** Najpierw przywracamy jednostkę, dopiero potem przeliczamy, np. 0,25 × 1000. */
    fun correct(previousUnit: String?, fix: DictatedAmount): DictatedAmount {
        fun plausible(amount: DictatedAmount): Boolean {
            val q = amount.quantity
            val ml = q.measure?.removeSuffix(" ml")?.toDoubleOrNull()
            return (q.grams ?: 0.0) <= 5000 && (ml ?: 0.0) <= 5000 && (q.pieces ?: 0.0) <= 100
        }
        if (fix.spokenUnit != null) return if (plausible(fix)) fix
            else DictatedAmount(corrected = true, missingUnitFor = fix.quantity.grams?.let(::fmt) ?: fix.quantity.measure ?: fix.quantity.pieces?.let(::fmt).orEmpty())
        val value = fix.quantity.pieces?.let(::fmt) ?: fix.missingUnitFor.orEmpty()
        if (!previousUnit.isNullOrBlank() && unitWord.matches(previousUnit)) {
            amount("$value $previousUnit", correction = true)?.takeIf(::plausible)?.let { return it }
        }
        return DictatedAmount(corrected = true, missingUnitFor = value)
    }

    fun parse(transcript: String, allowBareNames: Boolean = false): DictatedList {
        val additions = mutableListOf<DictatedIngredient>()
        val unresolved = mutableListOf<String>()
        var previous: DictatedAmount? = null
        var lastIndex: Int? = null
        val text = normalizeMixedHalf(canonicalCorrections(transcript).replace(Regex("""(?i)\bnie,\s*jednak\b"""), "nie jednak"))
        if (unclearScope(text)) return DictatedList(emptyList(), null, listOf(transcript))
        val pieces = text.split(split).map { it.trim() }.filter { it.isNotEmpty() }.flatMap { item ->
            if (invalidExpression(item)) listOf(item) else separateQuantities(item)
        }.map { it.trim() }.filter { it.isNotEmpty() }
        // osobny produkt bez ilości po „i” wydzielamy jako nazwę, gdy nazwy są dozwolone albo dalej stoi kolejna pozycja z ilością
        val fragments = pieces.flatMapIndexed { idx, piece ->
            val followedByAmount = pieces.getOrNull(idx + 1)?.let { prefix.matchEntire(it.replaceFirst(intro, "")) != null } == true
            if (invalidExpression(piece)) listOf(piece) else splitConjunctions(piece, bareNamesOk = allowBareNames || followedByAmount)
        }
        for (fragment in fragments) {
            val part = fragment.replaceFirst(intro, "")
            if (incompleteCorrection.matches(part) || hasPercentChoice(part) ||
                invalidExpression(part) || conflictingAmounts(part)) {
                unresolved += fragment
                lastIndex = null
                continue
            }
            val fix = correction.matchEntire(part)
            if (fix != null) {
                val qty = amount(fix.groupValues[1], correction = true)
                val index = lastIndex
                when {
                    qty == null -> unresolved += fragment
                    index != null -> {
                        val old = additions[index]
                        additions[index] = old.copy(amount = correct(old.amount.spokenUnit, qty))
                    }
                    additions.isEmpty() && unresolved.isEmpty() ->
                        previous = previous?.spokenUnit?.let { correct(it, qty) } ?: qty
                    else -> unresolved += fragment
                }
                continue
            }
            if (PolishText.fold(part) in setOf("sol pieprz", "sol i pieprz", "sol", "pieprz")) {
                if (PolishText.fold(part).contains("sol")) additions += DictatedIngredient("sól")
                if (PolishText.fold(part).contains("pieprz")) additions += DictatedIngredient("pieprz")
                lastIndex = additions.lastIndex
                continue
            }
            if (onlyAmount.matches(part)) {
                unresolved += fragment
                lastIndex = null
                continue
            }
            val leading = prefix.matchEntire(part)
            val trailing = if (leading == null) suffix.matchEntire(part) else null
            val name = leading?.groupValues?.get(2) ?: trailing?.groupValues?.get(1)
            val qty = (leading?.groupValues?.get(1) ?: trailing?.groupValues?.get(2))?.let(::amount)
            if (name == null && timeOrTemperature.containsMatchIn(part)) {
                // „20 minut w 180 stopniach”: czas/temperatura, nie składnik — nie tworzymy pozycji z „minut” ani „stopniach”
                unresolved += fragment
                lastIndex = null
            } else if (allowBareNames && name == null && part.any(Char::isLetter) && '?' !in part) {
                additions += DictatedIngredient(part)
                lastIndex = additions.lastIndex
            } else if (name == null || qty == null || name.none(Char::isLetter) || name.contains('?')) {
                unresolved += fragment
                lastIndex = null
            } else {
                val bareSuffix = trailing != null && qty.quantity.pieces != null &&
                    !explicitUnit.matches(trailing.groupValues[2]) &&
                    PolishText.fold(trailing.groupValues[2]) !in setOf("jeden", "jedna", "jedno")
                val amount = if (bareSuffix) DictatedAmount(missingUnitFor = trailing.groupValues[2]) else qty
                additions += DictatedIngredient(name.trim(), amount)
                lastIndex = additions.lastIndex
            }
        }
        return DictatedList(additions, previous, unresolved)
    }

    /** Rozpoznawanie systemowe często oddaje kilka pozycji bez przecinków. */
    private fun separateQuantities(fragment: String): List<String> {
        val result = mutableListOf<String>()
        var start = 0
        for (boundary in nextAmount.findAll(fragment)) {
            if (percentChoice.matchesAt(fragment, boundary.range.last + 1) ||
                SpokenAmounts.inBlend(fragment.substring(boundary.range.last + 1))) continue
            val before = fragment.substring(start, boundary.range.first).replaceFirst(intro, "")
            val endsWithConnector = PolishText.fold(before.trim().substringAfterLast(' ')) in CONNECTORS   // „dwa i | pół jajka” to jedna ilość
            // poprzednia pozycja jest pełna: „200 ml mleka | 2 banany” albo z ilością na końcu „serek 5% 200 g | 2 banany”
            val beforeComplete = prefix.matchEntire(before) != null || trailingItem.matches(before.trim())
            // Bez interpunkcji nazwa dania może poprzedzać listę z miarami na początku.
            // Zostaw ją bez ilości do wyjaśnienia. Nie przenoś masy pierwszego składnika na tę nazwę.
            val next = boundary.range.last + 1
            val startsList = start == 0 && !beforeComplete && isPlainLabel(before) &&
                unitAmount.matchesAt(fragment, next) && !trailingItem.matches(fragment) &&
                nextAmount.findAll(fragment, next).any { unitAmount.matchesAt(fragment, it.range.last + 1) }
            if ((beforeComplete || startsList) && !endsWithConnector) {
                result += fragment.substring(start, boundary.range.first)
                start = boundary.range.last + 1
            }
        }
        result += fragment.substring(start)
        return result
    }

    /**
     * Zapis z ilością na końcu: „kurczak 200 g i ryż 100 g”, „200 g kurczaka i ryż 100 g” i bez spójnika „kurczak 200 g ryż 100 g”.
     * Słowa są przeglądane jawnie (bez lookbehindów o zmiennej długości). Podział:
     *  - na „i / oraz”, gdy lewa część to pełna pozycja z ilością, a prawa ma własną ilość;
     *  - bez spójnika: po „nazwa + ilość z jednostką”, gdy dalej stoi nowa nazwa z własną ilością.
     * Strażnik `leadingUnit`: nigdy tuż przed słowem-jednostką („200 | g”), czasem, temperaturą ani procentem.
     */
    private fun normalizeMixedHalf(text: String): String = mixedHalf.replace(text) { m ->
        val raw = m.groupValues[1]
        val folded = PolishText.fold(raw)
        val whole = raw.toIntOrNull() ?: PolishNumberWords.ONES[folded] ?: PolishNumberWords.TEENS[folded]
        if (whole != null) "$whole.5" else m.value
    }

    /**
     * Prawa strona „i / oraz” po pełnej pozycji z ilością to OSOBNY produkt (bez własnej ilości), a nie dalszy ciąg nazwy:
     *  - gdy ma własną etykietę zawartości („serek wiejski 5% tłuszczu” po „200 ml mleka 3,2%”);
     *  - gdy [bareNamesOk] i nazwa stoi w mianowniku („… i serek wiejski”, „… i chleb”), a nie w dopełniaczu wspólnej ilości („200 g sera i szynki”).
     * Dodatki w narzędniku po „z / ze” („owsianka z bananem i miodem”) zostają w nazwie.
     */
    internal fun singleTrailingMeasure(text: String): Boolean =
        trailingItem.matches(text) && !prefix.matches(text) && unitAmount.findAll(text).take(2).count() == 1

    private fun separateProduct(left: String, right: String, bareNamesOk: Boolean): Boolean {
        val words = right.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val first = words.firstOrNull()?.lowercase()?.trim(',', '.', ';', ':') ?: return false
        if (first.isEmpty() || !first.first().isLetter() || isInstrumental(first)) return false
        if (percentLabel.containsMatchIn(right)) return true
        if (!bareNamesOk || (preposition.containsMatchIn(" $left ") && "bez" !in PolishText.tokens(left))) return false
        return ("bez" in PolishText.tokens(left) && PolishText.fold(first) in inflectedNouns) || looksNominative(PolishText.fold(first), words.getOrNull(1)?.lowercase()?.let(PolishText::fold))
    }

    private fun isInstrumental(w: String): Boolean =
        w.endsWith("ą") || w.endsWith("em") || (w.length >= 5 && (w.endsWith("ami") || w.endsWith("ymi") || w.endsWith("imi")))

    /**
     * Ostrożna ocena mianownika: przymiotnik w mianowniku po rzeczowniku („serek wiejski”, „mleko łaciate”), rzeczownik nijaki na -o/-e („jabłko”)
     * albo zakończony spółgłoską („banan”, „chleb”). Końcówki dopełniacza (-a, -y, -i, -u, -ów; przymiotnik -ego, -ej, -ych) i dwuznaczne -ek („jajek”) — nie.
     */
    private fun looksNominative(first: String, second: String?): Boolean {
        if (first.length < 3) return false
        val firstGenitiveLike = first.last() in "ayiu" || first.endsWith("ow")
        if (second != null && second.length >= 4 && second.all(Char::isLetter)) {
            if (listOf("ego", "ej", "ych", "ich", "emu", "ym", "im").any { second.endsWith(it) }) return false
            if (second.last() in "yiae" && !firstGenitiveLike) return true
        }
        if (firstGenitiveLike) return false
        if (first.last() in "oe") return true
        return first.last() !in "aeiouy" && !first.endsWith("ek")
    }

    // Bez jawnej kolejnej ilości „bez X i Y” pozostaje jednym opisem produktu.
    internal fun continuesExclusion(left: String, right: String): Boolean {
        val scope = PolishText.tokens(left).lastOrNull { it in setOf("bez", "z", "ze", "with", "without") }
        if (scope != "bez" && scope != "without") return false
        val next = right.substringBefore(" i ").substringBefore(" oraz ").trim()
        if (intro.containsMatchIn(next)) return false
        if (excludedClause.containsMatchIn(next)) return true
        if (prefix.matches(next)) return false
        if (trailingItem.matches(next)) {
            // With a single trailing quantity, the excluded list still describes the leading food.
            // A quantity already attached on the left allows the next weighed item to stand alone.
            return !prefix.matches(left) && !trailingItem.matches(left)
        }
        val words = PolishText.tokens(next)
        val noun = words.firstOrNull() ?: return false
        // Polski przyimek „bez” wymaga dopełniacza. Samodzielny mianownik zaczyna nową pozycję.
        // Zero-ending genitive plurals also end in consonants. An unknown or
        // indeclinable noun is insufficient evidence for another portion.
        return scope == "without" || noun !in inflectedNouns
    }

    private fun splitConjunctions(fragment: String, bareNamesOk: Boolean = false): List<String> {
        val words = ArrayList<String>()
        var i = 0
        while (i < fragment.length) {                                   // jawne skanowanie białych znaków
            while (i < fragment.length && fragment[i].isWhitespace()) i++
            val from = i
            while (i < fragment.length && !fragment[i].isWhitespace()) i++
            if (i > from) words += fragment.substring(from, i)
        }
        if (words.size < 3) return listOf(fragment)
        val pieces = ArrayList<String>()
        var start = 0
        var k = start
        while (k < words.size - 1) {
            val isConnector = PolishText.fold(words[k]) in CONNECTORS
            val endOfLeft = if (isConnector) k - 1 else k
            val next = k + 1
            if (endOfLeft >= start && next < words.size) {
                val left = words.subList(start, endOfLeft + 1).joinToString(" ")
                val nextWord = words[next]
                val leadingUnit = unitWord.containsMatchIn(nextWord)
                val nextIsName = nextWord.first().isLetter() && !leadingUnit && !notUnitWord.containsMatchIn(PolishText.fold(nextWord)) &&
                    PolishText.fold(nextWord) !in CONNECTORS                       // spójnik obsługuje gałąź „i / oraz”
                val rest = words.subList(next, words.size).joinToString(" ")
                val leftItem = left.replaceFirst(intro, "")
                val leftComplete = (prefix.matchEntire(leftItem)?.groupValues?.get(2)?.any(Char::isLetter) == true) || trailingItem.matches(leftItem)
                val split = when {
                    isConnector -> leftComplete && !leadingUnit && !linksPercentages(left, rest) &&
                        !continuesExclusion(left, rest) && (unitAmount.containsMatchIn(rest) ||
                        separateProduct(leftItem, nextItem(words, next), bareNamesOk))
                    else -> trailingItem.matches(leftItem) && prefix.matchEntire(leftItem) == null && nextIsName && unitAmount.containsMatchIn(rest)
                }
                if (split) {
                    pieces += left
                    start = next
                    k = next
                    continue
                }
            }
            k++
        }
        pieces += words.subList(start, words.size).joinToString(" ")
        return pieces.filter { it.isNotBlank() }
    }

    /** Słowa od [from] do następnego spójnika (bez niego) — prawa pozycja po „i / oraz”. */
    private fun nextItem(words: List<String>, from: Int): String {
        var end = from
        while (end < words.size && PolishText.fold(words[end]) !in CONNECTORS) end++
        return words.subList(from, end).joinToString(" ")
    }

    private fun quantity(raw: String): Quantity? {
        val folded = PolishText.fold(raw)
        val singular = singularOnly.matches(raw)
        val normalized = if (singular) "1 $raw" else PolishNumberWords.normalize(folded)
        val q = QuantityGrammar.parse(normalized)
        return when {
            q.grams != null -> Quantity(grams = q.grams)
            q.ml != null -> Quantity(measure = "${fmt(q.ml)} ml")
            // miara domowa w pisowni z wypowiedzi („2 łyżki”, nie „2 lyzki”): tak ją pokazuje Dieta i tak rozpoznaje podpowiedź gramów i wyszukiwarka
            q.house != null -> Quantity(measure = if (singular) normalized else PolishNumberWords.normalizeKeepingWords(raw))
            q.smallAmount -> Quantity(measure = normalized)                       // „szczypta” → umowna mała ilość w MeasureResolver
            // każda konkretna jednostka poza zwykłą sztuką (plaster, ząbek, puszka, garść, pęczek, opakowanie, główka…) zostaje miarą:
            // gramy liczy MeasureResolver dla wybranego produktu (nigdy waga całej sztuki/główki jako ząbek ani surowego warzywa jako puszka)
            q.pieceUnit != null && q.pieceUnit != PieceUnit.PIECE ->
                Quantity(measure = if (singular) normalized else PolishNumberWords.normalizeKeepingWords(raw))
            q.pieces != null || q.numbers.size == 1 -> Quantity(pieces = q.pieces ?: q.numbers.single())
            else -> null
        }
    }

    private fun fmt(v: Double) = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()
}
