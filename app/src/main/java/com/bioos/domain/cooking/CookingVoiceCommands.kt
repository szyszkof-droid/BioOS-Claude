package com.bioos.domain.cooking

/**
 * Rozpoznane polecenie głosowe w trybie „Gotuj” (czysta funkcja — bez Androida, w pełni testowalna).
 */
sealed interface CookingVoiceAction {
    data object Next : CookingVoiceAction
    data object Previous : CookingVoiceAction
    data object Repeat : CookingVoiceAction
    data object RepeatTemperature : CookingVoiceAction
    data object PauseSpeech : CookingVoiceAction
    data object ShowIngredients : CookingVoiceAction
    data object BackToStep : CookingVoiceAction
    data class GoToStep(val step: Int) : CookingVoiceAction
    data class StartTimer(val minutes: Double) : CookingVoiceAction
    data object CancelTimer : CookingVoiceAction
    data object ChooseTimer : CookingVoiceAction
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
 *  - liczba mnoga przy anulowaniu → [CookingVoiceAction.ChooseTimer] (wybór na ekranie)
 * Kolejność: ukrycie składników przed pokazaniem, pokazanie przed „wróć”; „wstecz/dalej” przed „powtórz” („przeczytaj następny krok” = dalej).
 *  - „zakończ gotowanie”, „zamknij przepis” → [CookingVoiceAction.Close]
 */
object CookingVoiceCommands {
    private const val TIMER = """(?:minutnik|timer|czasomierz|stopp?er)a?"""
    private const val TIMERS = """(?:minutnik(?:i|ow)|(?:timer|stopp?er)(?:y|ow)|czasomierz(?:e|y|ow))"""
    private fun cancellation(noun: String) = Regex(
        """(?:(?:wylacz|anuluj|zatrzymaj|usun|skasuj|kasuj|stop)\s+$noun|$noun\s+(?:stop|wylacz|anuluj))"""
    )
    private val cancel = cancellation(TIMER)
    private val chooseTimer = cancellation("""(?:(?:wszystkie|wszystkich|oba|obydwa)\s+)?$TIMERS""")
    private val timer = Regex("""(?:(?:(?:ustaw|uruchom|wlacz|zacznij|start)\s+)?$TIMER|odlicz(?:aj)?|ustaw czas)\s+(?:(?:na|przez)\s+)?(.+)""")
    private val navigate = Regex("""(?:(?:przejdz|wroc|wracaj|idz|skocz|powrot|przeczytaj|czytaj|pokaz|cofnij|cofnij sie)\s+)?(?:do\s+)?(?:krok(?:u)?|punkt(?:u)?)\s+([\p{L}\d]+)""")
    private val ordinal = Regex("""(?:(?:przejdz|wroc|wracaj|idz|skocz|powrot|przeczytaj|czytaj|pokaz|cofnij|cofnij sie)\s+)?(?:do\s+)?([\p{L}\d]+)\s+(?:krok(?:u)?|punkt(?:u)?)""")
    private val contrast = Regex("""^nie\s*[,–—-]\s*""")
    private val correction = Regex("""^(?:poprawka|korekta)\s*[:,–—-]?\s*""")
    private val polite = Regex("""^(?:prosze|teraz)\s*,?\s+|,?\s+prosze$""")
    private val ingredients = Regex("""(?:(?:pokaz|wyswietl|przeczytaj|wroc do|przejdz do)\s+)?(?:list[ae]\s+)?skladnik(?:i|ow)""")
    private val back = Regex("""(?:ukryj|schowaj)\s+(?:liste\s+)?skladnik(?:i|ow)|(?:wroc|wracaj|powrot|kontynuuj)(?: do kroku)?|do kroku""")
    private val close = Regex("""(?:zakoncz|zamknij|koniec)\s+(?:gotowani[ae]|przepis(?:u)?|tryb(?:u)?(?: gotowania)?)""")
    private val next = Regex("""nastepn(?:y|ego)|kolejn(?:y|ego)""")
    private val previous = Regex("""poprzedni(?:ego)?|wczesniejsz(?:y|ego)""")
    // A movement relative to this step is distinct from a request for step number one.
    private val retreat = Regex(
        """(?:(?:cofnij(?: sie)?|wroc|wstecz)(?: o)?(?: jeden| 1)? (?:krok|punkt)|(?:(?:jeden|1) )?(?:krok|punkt) (?:wstecz|do tylu))"""
    )
    private val temperature = Regex(
        """(?:(?:powtorz|odczytaj|przeczytaj|czytaj|podaj) temperature|jaka (?:jest )?temperatura)(?: (?:piekarnika|pieczenia|w piekarniku))?\??"""
    )
    private val pause = Regex("""(?:pauza|(?:pauza,? )?(?:wstrzymaj|zatrzymaj|przerwij|wylacz) (?:lektora|odczyt|czytanie|odczytywanie)(?: kroku| przepisu)?)""")
    private val heat = Regex("""(?i)(?<![\d.,])(?:-?\d{1,3}(?:[.,]\d+)?\s*(?:[-–—]|do)\s*)?-?\d{1,3}(?:[.,]\d+)?\s*(?:°\s*[CF]?|stopn(?:i|ie|ia|iach|iu)(?:\s+(?:Celsjusza|Fahrenheita|[CF]))?)(?!\p{L})""")

    /** Czytamy tylko dane bieżącego kroku. Przy kilku wartościach zachowujemy ich kontekst. */
    fun temperatureReply(step: String?): String {
        val text = step.orEmpty()
        val values = heat.findAll(text).toList()
        if (values.isEmpty()) return "W tym kroku nie podano temperatury."
        if (values.size > 1) return "W kroku jest kilka temperatur. $text"
        return "Temperatura w tym kroku to " + values.single().value.trim() + "."
    }

    private val repeat = Regex("""(?:(?:powtorz|przeczytaj|czytaj)(?:\s+(?:jeszcze raz|ten krok|krok|od nowa))?|jeszcze raz|od nowa)""")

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
    internal fun spokenMinutes(normalized: String) = CookingDuration.minutes(normalized, command = true)

    fun parse(transcript: String): CookingVoiceAction? {
        val t = com.bioos.domain.products.PolishText.fold(transcript).trim().trimEnd('!', '.', ' ')
            .replace(Regex("""\s+"""), " ").replace("'", "").replace("’", "")
        // A separate "nie," can correct navigation. Never turn it into a timer or exit request.
        val navigationCorrection = contrast.containsMatchIn(t)
        val command = parseCommand(t.replace(contrast, "").replace(correction, "").replace(polite, ""))
        if (!navigationCorrection) return command
        return when (command) {
            is CookingVoiceAction.GoToStep, CookingVoiceAction.Next, CookingVoiceAction.Previous -> command
            else -> null
        }
    }

    private fun parseCommand(t: String): CookingVoiceAction? {
        if (t.isBlank() || Regex("""\bnie\b""").containsMatchIn(t)) return null
        if (temperature.matches(t)) return CookingVoiceAction.RepeatTemperature
        if (pause.matches(t)) return CookingVoiceAction.PauseSpeech
        if (cancel.matches(t)) return CookingVoiceAction.CancelTimer
        if (chooseTimer.matches(t)) return CookingVoiceAction.ChooseTimer
        timer.matchEntire(t)?.let { match ->
            return spokenMinutes(match.groupValues[1])?.let(CookingVoiceAction::StartTimer)
        }
        if (close.matches(t)) return CookingVoiceAction.Close
        if (ingredients.matches(t)) return CookingVoiceAction.ShowIngredients
        if (back.matches(t)) return CookingVoiceAction.BackToStep

        if (retreat.matches(t)) return CookingVoiceAction.Previous
        val step = (navigate.matchEntire(t) ?: ordinal.matchEntire(t))?.groupValues?.get(1)
        if (step != null) {
            (step.toIntOrNull() ?: STEP_WORDS[step])?.takeIf { it in 1..99 }?.let {
                return CookingVoiceAction.GoToStep(it)
            }
        }
        val direction = step ?: t
        return when {
            previous.matches(direction) || t in setOf("wstecz", "cofnij", "cofnij sie") -> CookingVoiceAction.Previous
            next.matches(direction) || t in setOf("dalej", "idz dalej", "przejdz dalej", "zacznij", "start", "rozpocznij") -> CookingVoiceAction.Next
            repeat.matches(t) -> CookingVoiceAction.Repeat
            else -> null
        }
    }
}
