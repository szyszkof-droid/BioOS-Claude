package com.bioos.domain.dishes

import com.bioos.domain.products.PolishText

/**
 * Pokrycie w tekście źródłowym: KAŻDY składnik zwrócony przez model musi mieć fragment w tekście, z którego model go odczytał
 * (po normalizacji: wielkość liter, polskie znaki, interpunkcja) i zgodne liczby. Składnik bez pokrycia („ciecierzyca”, której nie ma na stronie)
 * jest odrzucany i pokazany użytkownikowi jako „odrzucono: nie ma w tekście: X”. Kontrola jest w KODZIE i nie zależy od użytego modelu.
 */
object SourceCoverage {
    data class Rejected(val name: String, val reason: String) {
        val message: String get() = "odrzucono: $reason"
    }

    data class Result(val kept: List<ParsedIngredient>, val rejected: List<Rejected>)

    private val NUMBER = Regex("""\d+(?:[.,]\d+)?""")

    /** Postać porównawcza: małe litery bez polskich znaków, wszystko poza literami/cyframi → spacja, ułamki jako tekst. */
    fun norm(s: String): String {
        val t = s.replace("½", " 1/2 ").replace("¼", " 1/4 ").replace("¾", " 3/4 ").replace("⅓", " 1/3 ").replace("⅔", " 2/3 ")
        return PolishText.fold(t).replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    private fun numbers(s: String): Set<String> = NUMBER.findAll(s.replace(',', '.')).map { it.value.removeSuffix(".0") }.toSet()

    /** Dwa słowa są „takie same”, gdy mają wspólny początek (odmiana: twaróg/twarogu, jajka/jajek); krótkie słowa (≤ 4) wymagają 3 znaków. */
    internal fun sameWord(a: String, b: String): Boolean = prefixSame(a, b) || prefixSame(deE(a), b) || prefixSame(a, deE(b)) || prefixSame(deE(a), deE(b))

    private fun prefixSame(a: String, b: String): Boolean {
        val m = minOf(a.length, b.length)
        val need = if (m <= 4) 3 else 4
        if (m < need) return a == b
        return a.take(need) == b.take(need)
    }

    /** Wypadanie „e” w odmianie: cukier → cukr(u), serek → serk(a). */
    private fun deE(w: String): String = when {
        w.length > 5 && w.endsWith("ier") -> w.dropLast(3) + "r"
        w.length > 4 && w.endsWith("ek") -> w.dropLast(2) + "k"
        else -> w
    }

    private fun significant(name: String): List<String> = norm(name).split(' ').filter { it.length >= 3 && !it.all { c -> c.isDigit() } }

    /** Wszystkie istotne słowa nazwy występują (z odmianą) w fragmencie. */
    private fun nameCovered(name: String, fragmentWords: List<String>): Boolean {
        val words = significant(name)
        return words.all { w -> fragmentWords.any { sameWord(w, it) } }
    }

    /** Znajduje linię źródła dla składnika; null = brak pokrycia. */
    private fun fragmentFor(p: ParsedIngredient, lines: List<String>, normLines: List<String>, wholeNorm: String, checkNames: Boolean): String? {
        val text = p.text?.takeIf { it.isNotBlank() }
        val nt = text?.let { norm(it) }.orEmpty()
        val wantNumbers = text?.let { numbers(it) }.orEmpty()
        fun accepts(i: Int): Boolean {
            val words = normLines[i].split(' ')
            if (!wantNumbers.all { it in numbers(lines[i]) }) return false
            return !checkNames || nameCovered(p.name, words)
        }
        // 1) linia zawiera dokładnie tekst składnika (po normalizacji)
        if (nt.isNotEmpty()) {
            val exact = normLines.indices.firstOrNull { normLines[it].contains(nt) && accepts(it) }
            if (exact != null) return lines[exact]
            // 2) model lekko przeredagował linię: większość jej słów musi być w jednej linii źródła
            val tw = nt.split(' ').filter { it.length >= 3 && !it.all { c -> c.isDigit() } }
            if (tw.isNotEmpty()) {
                var best = -1; var bestRatio = 0.0
                for (i in normLines.indices) {
                    val words = normLines[i].split(' ')
                    val hit = tw.count { w -> words.any { sameWord(w, it) } }
                    val ratio = hit.toDouble() / tw.size
                    if (ratio > bestRatio && accepts(i)) { best = i; bestRatio = ratio }
                }
                if (best >= 0 && bestRatio >= 0.6) return lines[best]
            }
            // 3) składnik w jednej długiej linii (np. lista po przecinkach): sam tekst występuje w całości źródła
            val at = wholeNorm.indexOf(nt)
            if (at >= 0 && (!checkNames || nameCovered(p.name, nt.split(' ')))) return text
            return null
        }
        // bez tekstu linii: szukamy linii z całą nazwą
        if (significant(p.name).isEmpty()) return null
        return normLines.indices.firstOrNull { nameCovered(p.name, normLines[it].split(' ')) && (p.grams == null || p.grams.toLong().toString() in numbers(lines[it])) }?.let { lines[it] }
    }

    /** Długa linia (cały akapit w jednym wierszu) → krótki fragment wokół pierwszego słowa nazwy składnika. */
    internal fun snippet(line: String, p: ParsedIngredient, max: Int = 140): String {
        val clean = IngredientNameRules.stripSectionHeader(line).ifBlank { line }
        if (clean.length <= max) return clean
        val folded = PolishText.fold(clean)
        val key = significant(p.name).firstOrNull()?.take(4) ?: return clean.take(max) + "…"
        val at = folded.indexOf(key).takeIf { it >= 0 } ?: 0
        val from = (at - 50).coerceAtLeast(0); val to = (at + 90).coerceAtMost(clean.length)
        return (if (from > 0) "…" else "") + clean.substring(from, to).trim() + (if (to < clean.length) "…" else "")
    }

    /**
     * [checkNames] = false dla przepisów obcojęzycznych: nazwy są tłumaczone, więc pokrycie sprawdzamy po linii w oryginale (pole „tekst”) i liczbach.
     * Zwraca składniki z uzupełnionym [ParsedIngredient.sourceFragment] oraz odrzucone z powodem.
     */
    fun check(source: String, items: List<ParsedIngredient>, checkNames: Boolean = true): Result {
        val lines = source.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val normLines = lines.map { norm(it) }
        val whole = norm(source)
        val kept = ArrayList<ParsedIngredient>(); val rejected = ArrayList<Rejected>()
        for (p in items) {
            val frag = if (p.sourceFragment != null) p.sourceFragment else fragmentFor(p, lines, normLines, whole, checkNames)
            if (frag == null) rejected += Rejected(p.name, "nie ma w tekście: ${p.name}")
            else kept += p.copy(sourceFragment = snippet(frag, p))
        }
        return Result(kept, rejected)
    }
}
