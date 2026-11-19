package com.bioos.domain.voice

import com.bioos.domain.products.PolishText

/** Podpowiedź fonetyczna: słowo/słowa z transkryptu ([from], tokeny od [start] do [endExclusive]) brzmią podobnie do znanej marki lub nazwy [to]. To tylko PYTANIE do użytkownika — nic nie jest podmieniane po cichu. */
data class PhoneticSuggestion(val from: String, val to: String, val similarity: Double, val start: Int, val endExclusive: Int)

/**
 * Dopasowanie FONETYCZNE do znanych marek i nazw (rozpoznawanie mowy myli podobnie brzmiące słowa: „tętnica” zamiast „Piątnica”, „dekomoreno” zamiast „Deco Morreno”).
 * Normalizacja dźwięków polskich: ą/ę → a/e, ó → u, ż/rz → z, ch → h, ń/ni, ś/si, ć/ci, ź/zi → n/s/c/z, ł → l, w → v, y → i, c/k przed a/o/u, podwójne litery.
 * Próg podobieństwa ([MIN_SIMILARITY]) jest OSOBNY od zwykłych literówek (tam jest ścisły, tu — luźniejszy, ale z dodatkowym warunkiem wspólnego początku lub końca), a krótkie słowa (< [MIN_LENGTH] znaków) nie są dopasowywane.
 */
object Phonetic {
    const val MIN_LENGTH = 5
    const val MIN_SIMILARITY = 0.62
    /** Dopasowanie pewniejsze (np. identyczny zapis fonetyczny po sklejeniu słów) nie wymaga wspólnego początku/końca. */
    private const val STRONG_SIMILARITY = 0.85
    private const val MIN_SHARED_EDGE = 3

    private val DIACRITICS = mapOf('ą' to 'a', 'ę' to 'e', 'ó' to 'u', 'ż' to 'Z', 'ź' to 'Z', 'ś' to 's', 'ć' to 'c', 'ń' to 'n', 'ł' to 'l')
    private val VOWELS = "aeiouy"

    /** Zapis fonetyczny (małe litery i wielkie jako znaczniki dźwięków; bez spacji i znaków innych niż litery). */
    fun key(raw: String): String {
        var s = raw.lowercase().filter { it.isLetter() }
        s = s.replace("dzi", "Zi").replace("rz", "Z").replace("dz", "Z").replace("cz", "C").replace("sz", "S").replace("ch", "h").replace("ci", "ci")
        val sb = StringBuilder()
        for (c in s) sb.append(DIACRITICS[c] ?: c)
        s = sb.toString().replace('w', 'v').replace('y', 'i').replace('q', 'k').replace("x", "ks")
        // „i” przed samogłoską to tylko zmiękczenie (pia → pa, nia → na, cia → ca)
        val t = StringBuilder()
        for (i in s.indices) {
            val c = s[i]
            if (c == 'i' && i > 0 && i + 1 < s.length && s[i + 1] in VOWELS && s[i - 1] !in VOWELS) continue
            t.append(c)
        }
        // c przed a/o/u/spółgłoską/końcem to /k/ (deco → deko), przed e/i — /c/
        val u = StringBuilder()
        for (i in t.indices) {
            val c = t[i]
            if (c == 'c') {
                val next = t.getOrNull(i + 1)
                u.append(if (next == null || next !in "ei") 'k' else 'c')
            } else u.append(c)
        }
        // podwójne litery (morreno → moreno)
        val out = StringBuilder()
        for (c in u) if (out.isEmpty() || out.last() != c) out.append(c)
        return out.toString()
    }

    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        return 1.0 - levenshtein(a, b).toDouble() / maxOf(a.length, b.length)
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }

    private fun commonPrefix(a: String, b: String) = a.zip(b).takeWhile { it.first == it.second }.size
    private fun commonSuffix(a: String, b: String) = a.reversed().zip(b.reversed()).takeWhile { it.first == it.second }.size

    private fun accepts(spoken: String, target: String): Double? {
        if (spoken.length < MIN_LENGTH || target.length < MIN_LENGTH) return null
        val sim = similarity(spoken, target)
        if (sim < MIN_SIMILARITY) return null
        val edge = maxOf(commonPrefix(spoken, target), commonSuffix(spoken, target))
        return if (sim >= STRONG_SIMILARITY || edge >= MIN_SHARED_EDGE) sim else null
    }

    /**
     * Najlepsza podpowiedź dla słów transkryptu [tokens] na pozycjach [start] do [endExclusive] (1–2 słowa sklejone) względem [targets] (marki i nazwy). null = nic nie brzmi dość podobnie.
     * Zwraca podpowiedź tylko, gdy zapis słowa NIE jest już identyczny z celem (wtedy nie ma czego poprawiać).
     */
    fun suggest(tokens: List<String>, start: Int, endExclusive: Int, targets: List<String>): PhoneticSuggestion? {
        val from = tokens.subList(start, endExclusive).joinToString(" ")
        val spoken = key(from)
        var best: PhoneticSuggestion? = null
        for (t in targets) {
            if (PolishText.fold(t) == PolishText.fold(from)) return null
            val sim = accepts(spoken, key(t)) ?: continue
            if (best == null || sim > best.similarity) best = PhoneticSuggestion(from, t, sim, start, endExclusive)
        }
        return best
    }
}
