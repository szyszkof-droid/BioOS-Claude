package com.bioos.domain.kitchen

import com.bioos.domain.dishes.IngredientLine
import com.bioos.domain.dishes.QuantityParser
import com.bioos.domain.products.PolishText

/**
 * Niezmiennik listy składników (zgłoszenie z telefonu: podyktowany przepis „prawie zniknął”): KAŻDA pozycja wejścia kończy jako
 * (a) pozycja szkicu, (b) „do wyboru”, (c) „brak ilości” albo (d) pominięta z powodem. Kod porównuje pozycje wejścia z poleceniami modelu;
 * pozycja, której nie ma w żadnym poleceniu ani w „zignorowanych”, jest dodawana KODEM (nazwa z [IngredientLine.nameOf], ilość odczytana kodem; bez ilości = „brak ilości”).
 * Tekst w nawiasie („(np. gazowanej)”) nie zmienia produktu; „lub” zostaje w nazwie (wykonawca zamienia je na wybór).
 */
object InputCoverage {
    private val BULLET = Regex("""^\s*(?:[-–—•*·▪]|\d{1,2}[.)])\s+""")
    private val QTY_START = Regex("""(?i)^\s*(?:[\d½¼¾⅓⅔⅛]|jedn|dwa|dwie|dwoch|trzy|cztery|piec|pięć|sześć|szesc|siedem|osiem|dziewi|dziesi|pół|pol\b|szczypt|kilka|garść|garsc|łyżk|lyzk|szklank|kubek|kubk|opakowani|kostk|ząbek|zabek|plaster|puszk)""")
    private val STOP = setOf("lub", "albo", "oraz", "czy", "do", "na", "dla", "ze", "z", "w", "np", "ok")

    private val LEAD_VERB = Regex("(?i)^(?:dodaj(?:ę|e)?|dorzuć|dorzucam|wrzuć|wrzucam|wpisz|zapisz|mam|użył\\w*|zjadł\\w*|jeszcze|potem|następnie|oraz|plus|i)\\s+")

    /** Pozycje wejścia: linie (bez punktorów); lista po przecinkach tylko gdy każda część zaczyna się od ilości; dyktowanie bez przecinków dzielone przy początkach ilości ([splitAtQuantities]). */
    fun items(text: String): List<String> {
        val lines = text.lines().map { BULLET.replace(it, "").trim() }.filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        for (l in lines) {
            val parts = splitTopLevel(l)
            val pieces = if (parts.size >= 2 && parts.all { QTY_START.containsMatchIn(it) }) parts else listOf(l)
            for (piece in pieces) out += splitAtQuantities(piece)
        }
        return out.map { stripLead(it) }.filter { it.any(Char::isLetter) }
    }

    private fun stripLead(s: String): String { var t = s.trim(); while (true) { val n = LEAD_VERB.replace(t, ""); if (n == t) break; t = n }; return t }

    // ---------- dzielenie przy początkach ilości (dyktowanie bez przecinków) ----------

    private val NUM = Regex("""^(?:\d+(?:[.,]\d+)?(?:/\d+)?|[½¼¾⅓⅔⅛]|\d+[½¼¾⅓⅔⅛])$""")
    /** Liczebniki słowne (po złożeniu znaków) — ten sam słownik co w dyktowaniu ([PolishNumberWords]): 1–19, 20–90, 100–1000, „pół”, „półtora”. */
    private val NUM_WORDS = PolishNumberWords.ALL
    private val WORD_QTY = listOf("szczypt", "kilka", "garsc", "odrobin", "troche")
    private val UNITS = listOf("g", "gr", "gram", "dag", "dkg", "deko", "dekagram", "kg", "ml", "l", "litr", "szt", "sztuk", "szklan", "lyzk", "lyzecz", "kubek", "kubk",
        "opakowan", "opak", "puszk", "puszek", "zabek", "zabk", "plaster", "plast", "kromk", "kromek", "kostk", "kostek", "garsc", "kropl", "peczek", "peczk", "sloik", "listk", "porcj", "szczypt")
    private val NOT_QTY_AFTER = listOf("minut", "min", "godz", "sekund", "sek", "stopni", "stopn", "dni", "dzien", "razy", "raz", "tygodn", "cm", "mm", "krok", "proc")
    private val NOT_QTY_BEFORE = setOf("typ", "nr", "x", "numer", "rozmiar", "temperaturze", "temp")
    private val CONNECTORS = setOf("i", "oraz", "plus", "a", "potem", "jeszcze", "dodatkowo")

    private fun fold(t: String) = PolishText.fold(t.trim('.', ',', ';', ':', '!', '?', '(', ')'))
    private fun isNumber(t: String) = NUM.matches(t.trim('.', ',', ';', ':').let { if (it.endsWith("°C") || it.endsWith("%")) "x" else it }) || fold(t) in NUM_WORDS

    /**
     * Token [i] to dalszy człon liczebnika złożonego albo „pół” w „dwa i pół” — nie zaczyna nowej ilości
     * („dwieście pięćdziesiąt gramów” to JEDNA ilość, nie „dwieście” + „pięćdziesiąt gramów”).
     */
    private fun continuesNumber(tk: List<String>, i: Int): Boolean {
        if (i == 0) return false
        val f = fold(tk[i]); val prev = fold(tk[i - 1])
        if (PolishNumberWords.continuesCompound(prev, f)) return true
        return f == "pol" && prev == "i" && i >= 2 && isNumber(tk[i - 2])
    }

    /** Czy token [i] zaczyna ilość: liczba + jednostka/miara albo sztuki + słowo (nie czas, temperatura, %, „typ 500”), albo słowna miara („szczypta”). */
    private fun isQtyStart(tk: List<String>, i: Int): Boolean {
        val t = tk[i]
        if (t.startsWith("(")) return false
        val f = fold(t)
        if (WORD_QTY.any { f.startsWith(it) } && !isNumber(t)) return true
        if (!isNumber(t)) return false
        if (continuesNumber(tk, i)) return false
        if (i > 0 && fold(tk[i - 1]) in NOT_QTY_BEFORE) return false
        val next = tk.getOrNull(i + 1)?.let(::fold) ?: return false
        if (next.isEmpty() || next.first().isDigit()) return false
        // „dwa i pół jajka”, „dwieście pięćdziesiąt gramów”: początek ilości wielowyrazowej
        if (next == "i" && tk.getOrNull(i + 2)?.let(::fold) == "pol") return true
        if (PolishNumberWords.continuesCompound(f, next)) return true
        if (NOT_QTY_AFTER.any { next == it || next.startsWith(it) } || t.contains('°')) return false
        if (UNITS.any { next == it || (it.length >= 3 && next.startsWith(it)) }) return true
        // liczba + rzeczownik („2 jajka”): tylko całkowita, niewielka; „pół/półtora” + słowo także
        val n = t.trim('.', ',').toIntOrNull()
        return (n != null && n in 1..100 || fold(t) in NUM_WORDS) && next.length >= 3 && next.all { it.isLetter() }
    }

    /**
     * Dyktowanie bez przecinków: tekst jest dzielony przy KAŻDYM początku ilości, gdy takich początków jest co najmniej 2. Podział tylko tam, gdzie poprzedni kawałek sam zaczął się od ilości
     * albo początek poprzedza spójnik („… i 100 g twarogu”); liczba w środku nazwy („cola 0,5 l”), czas („3 minuty”), temperatura i „typ 500” nie dzielą.
     */
    fun splitAtQuantities(text: String): List<String> {
        val tk = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val starts = tk.indices.filter { isQtyStart(tk, it) }
        if (starts.size < 2) return listOf(text.trim())
        val pieces = ArrayList<MutableList<String>>(); var cur = mutableListOf<String>(); var curStartsWithQty = false
        for ((i, t) in tk.withIndex()) {
            val isStart = i in starts
            val prevConn = i > 0 && fold(tk[i - 1]) in CONNECTORS
            val split = isStart && cur.isNotEmpty() && (curStartsWithQty || prevConn)
            if (split) { pieces += cur; cur = mutableListOf() }
            if (cur.isEmpty()) curStartsWithQty = isStart
            cur += t
        }
        if (cur.isNotEmpty()) pieces += cur
        return pieces.map { it.dropLastWhile { w -> fold(w) in CONNECTORS }.joinToString(" ") }.filter { it.isNotBlank() }
    }

    private fun splitTopLevel(s: String): List<String> {
        val parts = ArrayList<String>(); var depth = 0; val cur = StringBuilder()
        for ((i, c) in s.withIndex()) {
            when {
                c == '(' -> depth++
                c == ')' && depth > 0 -> depth--
            }
            val decimalComma = c == ',' && i > 0 && i < s.lastIndex && s[i - 1].isDigit() && s[i + 1].isDigit()
            if ((c == ',' || c == ';') && depth == 0 && !decimalComma) { parts += cur.toString().trim(); cur.clear() } else cur.append(c)
        }
        parts += cur.toString().trim()
        return parts.filter { it.isNotEmpty() }
    }

    private fun stem(w: String) = PolishText.fold(w).take(3)   // krótki rdzeń: końcówki (mąki/mąka, wody/woda) nie psują porównania
    private fun words(s: String): Set<String> = PolishText.tokens(s).filter { it.length >= 3 && it !in STOP && it.none(Char::isDigit) }.map(::stem).toSet()

    /** Nazwa składnika z pozycji wejścia: bez ilości, uwag i nawiasów; alternatywy „lub” zostają w nazwie. */
    fun nameOf(item: String): String = IngredientLine.nameOf(item)

    data class Result(val missing: List<ToolCall.AddIngredient>, val coveredBy: Int, val total: Int)

    /** Pozycje wejścia bez pokrycia w [calls] (AddIngredient/inne z nazwą) i w [ignored]; dla nich gotowe polecenia dodania. */
    fun check(userText: String, calls: List<ParsedCall>, ignored: List<String>): Result {
        val items = items(userText)
        if (items.size < 2) return Result(emptyList(), items.size, items.size)
        val named = calls.mapNotNull { (it as? ParsedCall.Ok)?.call }.flatMap { c ->
            when (c) {
                is ToolCall.AddIngredient -> listOf(c.product)
                is ToolCall.ChangeAmount -> listOf(c.target)
                is ToolCall.RemoveIngredient -> listOf(c.target)
                is ToolCall.ReplaceIngredient -> listOf(c.target, c.newProduct)
                else -> emptyList()
            }
        } + ignored
        val pool = named.flatMap { words(it) }.toSet()
        val missing = ArrayList<ToolCall.AddIngredient>()
        var covered = 0
        for (it in items) {
            val core = words(nameOf(it)).ifEmpty { words(it) }
            if (core.isEmpty() || core.any { w -> w in pool }) { covered++; continue }
            missing += ToolCall.AddIngredient(nameOf(it), quantityOf(it))
        }
        return Result(missing, covered, items.size)
    }

    /** Licznik pokrycia: „Usłyszano 6, w szkicu 4, do potwierdzenia 2” (+ „pominięto N” z powodem w bloku „Pominięte”). */
    fun counter(total: Int, inDraft: Int, toConfirm: Int, skipped: Int): String =
        "Usłyszano $total, w szkicu $inDraft, do potwierdzenia $toConfirm" + if (skipped > 0) ", pominięto $skipped (powód niżej)." else "."

    /** Ilość z pozycji odczytana KODEM: gramy, sztuki albo miara „jak podano” (gramy z miary liczy później [MeasureResolver]); brak = pusta ilość („brak ilości”). */
    fun quantityOf(item: String): Quantity {
        val clean = item.replace(Regex("""\([^)]*\)"""), " ").replace(Regex("\\s+"), " ").trim()
        val lq = QuantityParser.parse(clean)
        return when {
            lq.grams != null -> Quantity(grams = lq.grams)
            lq.pieces != null && lq.house == null && lq.ml == null && !lq.smallAmount -> Quantity(pieces = lq.pieces)
            lq.hasAmount -> Quantity(measure = clean)
            else -> Quantity()
        }
    }
}
