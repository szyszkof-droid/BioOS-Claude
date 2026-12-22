package com.bioos.domain.cooking

/**
 * Rozpoznane polecenie głosowe w trybie „Gotuj” (czysta funkcja — bez Androida, w pełni testowalna).
 */
sealed interface CookingVoiceAction {
    data object Next : CookingVoiceAction
    data object Previous : CookingVoiceAction
    data object Repeat : CookingVoiceAction
    data object ShowIngredients : CookingVoiceAction
    data object BackToStep : CookingVoiceAction
    data class GoToStep(val step: Int) : CookingVoiceAction
    data class StartTimer(val minutes: Double) : CookingVoiceAction
    data object CancelTimer : CookingVoiceAction
    data object Close : CookingVoiceAction
}

/**
 * Parser polskich komend głosowych dla trybu gotowania:
 *  - „dalej”, „następny krok”, „kolejny”, „zacznij” → [CookingVoiceAction.Next]
 *  - „wstecz”, „poprzedni krok”, „cofnij” → [CookingVoiceAction.Previous]
 *  - „powtórz”, „jeszcze raz”, „przeczytaj” → [CookingVoiceAction.Repeat]
 *  - „składniki”, „pokaż składniki”, „lista składników”, „wróć do składników” → [CookingVoiceAction.ShowIngredients]
 *  - „wróć”, „wróć do kroku”, „ukryj składniki”, „kontynuuj” → [CookingVoiceAction.BackToStep]
 *  - „krok 3”, „krok trzeci”, „przejdź do kroku dwudziestego” (do 20) → [CookingVoiceAction.GoToStep]
 *  - „minutnik 10 minut”, „ustaw minutnik na pięć minut”, „timer 30 sekund”, „stoper na półtorej godziny” → [CookingVoiceAction.StartTimer]
 *  - „wyłącz minutnik”, „anuluj stoper” → [CookingVoiceAction.CancelTimer]
 * Kolejność: ukrycie składników przed pokazaniem, pokazanie przed „wróć”; „wstecz/dalej” przed „powtórz” („przeczytaj następny krok” = dalej).
 *  - „zakończ gotowanie”, „zamknij przepis” → [CookingVoiceAction.Close]
 */
object CookingVoiceCommands {
    private const val L = """(?<![\p{L}])"""
    private const val R = """(?![\p{L}])"""

    private const val TIMER_WORD = """minutnik\w*|timer\w*|czasomierz\w*|stoper\w*"""
    private val CANCEL_TIMER = Regex("""(?i)$L(wyłącz|wylacz|anuluj|zatrzymaj|usuń|usun|stop)\s+($TIMER_WORD)$R|(?i)$L(minutnik\w*|timer\w*|stoper\w*)\s+(stop|wyłącz|wylacz|anuluj)$R""")
    private val TIMER_HINT = Regex("""(?i)$L($TIMER_WORD|odlicz\w*|ustaw\s+czas)$R""")
    private val GO_TO_DIGIT = Regex("""(?i)$L(?:przejdź\s+do\s+kroku|przejdz\s+do\s+kroku|krok(?:u)?|punkt(?:u)?)\s+(\d{1,2})$R""")
    private val GO_TO_WORD = Regex("""(?i)$L(?:przejdź\s+do\s+kroku|przejdz\s+do\s+kroku|krok(?:u)?)\s+([\p{L}]+)$R""")
    private val CLOSE = Regex("""(?i)$L(zakończ|zakoncz|zamknij|koniec)\s+(gotowani\w*|przepis\w*|tryb\w*)$R""")
    /** „Ukryj składniki” = powrót do kroku; sprawdzane PRZED pokazaniem składników (to samo słowo „składniki”). */
    // \p{L}* zamiast \w*: na JVM \w jest ASCII („składników” urywało się na „ó”), na Androidzie (ICU) — Unicode; \p{L} działa tak samo w obu
    private val HIDE_INGREDIENTS = Regex("""(?i)$L(ukryj|schowaj)\s+(?:list\p{L}*\s+)?(składnik\p{L}*|skladnik\p{L}*)$R""")
    private val SHOW_INGREDIENTS = Regex("""(?i)$L(składnik\p{L}*|skladnik\p{L}*|lista\s+składnik\p{L}*|lista\s+skladnik\p{L}*)$R""")
    private val BACK_TO_STEP = Regex("""(?i)$L(wróć|wroc|powrót|powrot|kontynuuj|wracaj|do\s+kroku)$R""")
    private val NEXT = Regex("""(?i)$L(dalej|następn\w*|nastepn\w*|kolejn\w*|zacznij\w*|start|rozpocznij\w*)$R""")
    private val PREV = Regex("""(?i)$L(wstecz|poprzedn\w*|cofnij|wcześniejsz\w*|wczesniejsz\w*)$R""")
    private val REPEAT = Regex("""(?i)$L(powtórz|powtorz|jeszcze\s+raz|przeczytaj|czytaj|od\s+nowa)$R""")
    private val TIMER_BARE_NUM = Regex("""(?i)$L($TIMER_WORD|odlicz\w*)\s+(?:na\s+)?(\d{1,3})$R""")

    private val STEP_WORDS: Map<String, Int> = mapOf(
        "jeden" to 1, "pierwszy" to 1, "pierwszego" to 1,
        "dwa" to 2, "drugi" to 2, "drugiego" to 2,
        "trzy" to 3, "trzeci" to 3, "trzeciego" to 3,
        "cztery" to 4, "czwarty" to 4, "czwartego" to 4,
        "pięć" to 5, "piec" to 5, "piąty" to 5, "piaty" to 5, "piątego" to 5, "piatego" to 5,
        "sześć" to 6, "szesc" to 6, "szósty" to 6, "szosty" to 6, "szóstego" to 6, "szostego" to 6,
        "siedem" to 7, "siódmy" to 7, "siodmy" to 7, "siódmego" to 7, "siodmego" to 7,
        "osiem" to 8, "ósmy" to 8, "osmy" to 8, "ósmego" to 8, "osmego" to 8,
        "dziewięć" to 9, "dziewiec" to 9, "dziewiąty" to 9, "dziewiaty" to 9, "dziewiątego" to 9, "dziewiatego" to 9,
        "dziesięć" to 10, "dziesiec" to 10, "dziesiąty" to 10, "dziesiaty" to 10, "dziesiątego" to 10, "dziesiatego" to 10,
        "jedenaście" to 11, "jedenascie" to 11, "jedenasty" to 11, "jedenastego" to 11,
        "dwanaście" to 12, "dwanascie" to 12, "dwunasty" to 12, "dwunastego" to 12,
        "trzynaście" to 13, "trzynascie" to 13, "trzynasty" to 13, "trzynastego" to 13,
        "czternaście" to 14, "czternascie" to 14, "czternasty" to 14, "czternastego" to 14,
        "piętnaście" to 15, "pietnascie" to 15, "piętnasty" to 15, "pietnasty" to 15, "piętnastego" to 15, "pietnastego" to 15,
        "szesnaście" to 16, "szesnascie" to 16, "szesnasty" to 16, "szesnastego" to 16,
        "siedemnaście" to 17, "siedemnascie" to 17, "siedemnasty" to 17, "siedemnastego" to 17,
        "osiemnaście" to 18, "osiemnascie" to 18, "osiemnasty" to 18, "osiemnastego" to 18,
        "dziewiętnaście" to 19, "dziewietnascie" to 19, "dziewiętnasty" to 19, "dziewietnasty" to 19, "dziewiętnastego" to 19, "dziewietnastego" to 19,
        "dwadzieścia" to 20, "dwadziescia" to 20, "dwudziesty" to 20, "dwudziestego" to 20
    )

    /** Składnik czasu po zamianie liczebników na cyfry: „25 minut”, „1 godzinę”, „30 sekund”, „1.5 godziny”. */
    private val TIME_PART = Regex("""(?i)(?<![\p{L}\d.,])(\d+(?:[.,]\d+)?)\s*(godz\p{L}*|h|minut\p{L}*|min|sekund\p{L}*|sek|s)$R""")
    /** Jednostka czasu bez liczby („godzinę”, „minutę”, „sekundę”, „kwadrans”) = jedna jednostka. */
    private val BARE_TIME: List<Pair<Regex, Double>> = listOf(
        Regex("""(?i)${L}godzin[ęea]$R""") to 60.0,
        Regex("""(?i)${L}minut[ęea]$R""") to 1.0,
        Regex("""(?i)${L}sekund[ęea]$R""") to 1.0 / 60.0,
        Regex("""(?i)${L}kwadrans$R""") to 15.0
    )

    /** Liczebniki słowne (także złożone: „dwadzieścia pięć”, „półtorej”) na cyfry, pozostałe słowa bez zmian. */
    private fun normalizeNumbers(t: String): String =
        com.bioos.domain.kitchen.PolishNumberWords.normalizeKeepingWords(t.replace(Regex("""[!?;:]"""), " ").trimEnd('.', ' '))

    /**
     * Łączny czas z wypowiedzi w minutach: godziny × 60 + minuty + sekundy / 60 („1 godzinę i 30 minut” = 90, „2 minuty 30 sekund” = 2,5,
     * „dwadzieścia pięć minut” = 25, „półtorej godziny” = 90). Null, gdy wypowiedź nie podaje jednostki czasu. Bez limitu — limit sprawdza kontroler.
     */
    internal fun spokenMinutes(normalized: String): Double? {
        var total = 0.0
        var found = false
        val masked = StringBuilder(normalized)
        for (m in TIME_PART.findAll(normalized)) {
            val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: continue
            val u = com.bioos.domain.products.PolishText.fold(m.groupValues[2])
            total += when {
                u.startsWith("godz") || u == "h" -> v * 60.0
                u.startsWith("sek") || u == "s" -> v / 60.0
                else -> v
            }
            found = true
            for (k in m.range) masked.setCharAt(k, ' ')
        }
        for ((re, minutes) in BARE_TIME) re.findAll(masked).forEach { total += minutes; found = true }
        return if (found) total else null
    }

    fun parse(transcript: String): CookingVoiceAction? {
        val t = transcript.trim()
        if (t.isEmpty()) return null
        if (CANCEL_TIMER.containsMatchIn(t)) return CookingVoiceAction.CancelTimer
        if (TIMER_HINT.containsMatchIn(t)) {
            val normalized = normalizeNumbers(t)
            // jawna jednostka czasu: zawsze ten czas — także ponad limit 24 godzin (kontroler odrzuci go z komunikatem o limicie),
            // nigdy krótszy zamiennik z gołej liczby („25 godzin” to nie 25 minut)
            spokenMinutes(normalized)?.let { return CookingVoiceAction.StartTimer(it) }
            TIMER_BARE_NUM.find(normalized)?.groupValues?.get(2)?.toDoubleOrNull()?.takeIf { it > 0 && it <= 24 * 60 }
                ?.let { return CookingVoiceAction.StartTimer(it) }
        }
        GO_TO_DIGIT.find(t)?.groupValues?.get(1)?.toIntOrNull()?.let { n ->
            if (n > 0) return CookingVoiceAction.GoToStep(n)
        }
        GO_TO_WORD.find(t)?.groupValues?.get(1)?.lowercase()?.let { w ->
            STEP_WORDS[w]?.let { return CookingVoiceAction.GoToStep(it) }
        }
        if (CLOSE.containsMatchIn(t)) return CookingVoiceAction.Close
        // „ukryj składniki” przed „składniki”, a „wróć do składników” to pokazanie składników (dopiero potem samo „wróć”)
        if (HIDE_INGREDIENTS.containsMatchIn(t)) return CookingVoiceAction.BackToStep
        if (SHOW_INGREDIENTS.containsMatchIn(t)) return CookingVoiceAction.ShowIngredients
        if (BACK_TO_STEP.containsMatchIn(t)) return CookingVoiceAction.BackToStep
        // „przeczytaj następny krok” to przejście dalej, a nie powtórzenie bieżącego
        if (PREV.containsMatchIn(t)) return CookingVoiceAction.Previous
        if (NEXT.containsMatchIn(t)) return CookingVoiceAction.Next
        if (REPEAT.containsMatchIn(t)) return CookingVoiceAction.Repeat
        return null
    }
}
