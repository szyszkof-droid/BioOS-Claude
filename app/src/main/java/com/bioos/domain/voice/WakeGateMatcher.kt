package com.bioos.domain.voice

/**
 * Dopasowanie hasła „Hej Bajo” do transkryptu segmentu mowy (bramka: VAD → rozpoznawanie mowy → to dopasowanie). Czysta funkcja, bez Androida.
 * Reguły ZAMROŻONE przed pomiarem na nagraniach (`tools/wake-gate/criteria.md`, skrót w `criteria.sha256`); zmiana progów po pomiarze = nowy pomiar.
 *  R1: w pierwszych [WINDOW] słowach transkryptu pojedyncze słowo albo dwa sąsiednie sklejone mają zapis fonetyczny ([Phonetic.key]) podobny do któregokolwiek celu (domyślnie „hej bajo” + „Moje słowa” użytkownika) co najmniej [MIN_SIMILARITY].
 *  R2 (luźniejsza, tylko do porównania): R1 albo pojedyncze słowo z pierwszych [WINDOW] podobne do samego „bajo” co najmniej [MIN_SIMILARITY_SHORT] (STT często gubi „hej”).
 */
object WakeGateMatcher {
    const val WINDOW = 3
    const val MIN_SIMILARITY = 0.80
    const val MIN_SIMILARITY_SHORT = 0.75
    const val DEFAULT_PHRASE = "hej bajo"

    enum class Rule { R1, R2 }

    fun tokens(transcript: String): List<String> = Regex("\\p{L}+").findAll(transcript.lowercase()).map { it.value }.toList()

    /** Podobieństwo najlepszego dopasowania lub 0.0; [targets] to całe frazy (np. „hej bajo”). */
    fun score(transcript: String, targets: List<String> = listOf(DEFAULT_PHRASE)): Double {
        val t = tokens(transcript).take(WINDOW); if (t.isEmpty()) return 0.0
        val keys = targets.map { Phonetic.key(it) }.filter { it.isNotEmpty() }
        var best = 0.0
        for (i in t.indices) {
            for (len in 1..2) {
                if (i + len > t.size) continue
                val spoken = Phonetic.key(t.subList(i, i + len).joinToString(""))
                for (k in keys) best = maxOf(best, Phonetic.similarity(spoken, k))
            }
        }
        return best
    }

    private fun shortScore(transcript: String): Double {
        val k = Phonetic.key("bajo")
        return tokens(transcript).take(WINDOW).filter { it.length >= 4 }.maxOfOrNull { Phonetic.similarity(Phonetic.key(it), k) } ?: 0.0
    }

    fun matches(transcript: String, rule: Rule = Rule.R1, targets: List<String> = listOf(DEFAULT_PHRASE)): Boolean {
        if (score(transcript, targets) >= MIN_SIMILARITY) return true
        return rule == Rule.R2 && shortScore(transcript) >= MIN_SIMILARITY_SHORT
    }

    /** Tekst po haśle (do przekazania asystentowi): wszystko po słowach, które utworzyły dopasowanie; null, gdy brak dopasowania R1. */
    fun remainder(transcript: String, targets: List<String> = listOf(DEFAULT_PHRASE)): String? {
        val words = Regex("\\p{L}+").findAll(transcript).toList(); val keys = targets.map { Phonetic.key(it) }
        val t = words.take(WINDOW)
        for (i in t.indices) for (len in 1..2) {
            if (i + len > t.size) continue
            val spoken = Phonetic.key(t.subList(i, i + len).joinToString("") { it.value.lowercase() })
            if (keys.any { Phonetic.similarity(spoken, it) >= MIN_SIMILARITY }) {
                val end = t[i + len - 1].range.last + 1
                return transcript.substring(end).trimStart(' ', ',', '.', ':', ';', '-', '!', '?').trim()
            }
        }
        return null
    }
}
