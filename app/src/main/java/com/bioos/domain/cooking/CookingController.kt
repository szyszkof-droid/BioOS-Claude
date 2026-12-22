package com.bioos.domain.cooking

import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.RecipeScaling
import com.bioos.domain.dishes.RecipeSnapshot

/**
 * Polecenia trybu gotowania. Ekran woła je przyciskami; później TO SAMO wywoła sterowanie głosem („następny krok”, „powtórz”, „ustaw minutnik na 10 minut”) —
 * dlatego logika jest czysta (bez Androida) i zwraca tekst do przeczytania ([CookingEvent.speech]).
 */
sealed class CookingCommand {
    object Next : CookingCommand()
    object Previous : CookingCommand()
    object Repeat : CookingCommand()
    data class GoTo(val step: Int) : CookingCommand()
    data class ScalePortions(val portions: Int) : CookingCommand()
    data class StartTimer(val minutes: Double, val stepNumber: Int? = null) : CookingCommand()
    data class CancelTimer(val id: Int) : CookingCommand()
}

/** Wynik polecenia: [speech] = krótki tekst (ekran albo lektor), [ok] = false przy odrzuceniu (np. koniec kroków). */
data class CookingEvent(val ok: Boolean, val speech: String)

data class CookingTimer(val id: Int, val label: String, val stepNumber: Int?, val startedAtMs: Long, val durationMs: Long) {
    fun remainingMs(nowMs: Long): Long = (startedAtMs + durationMs - nowMs).coerceAtLeast(0L)
    fun isDone(nowMs: Long): Boolean = remainingMs(nowMs) == 0L
}

/** Opis czasu minutnika z dokładnością do sekundy (ten sam tekst na ekranie i dla lektora): 30 s, 2 min 30 s, 1 godz. 30 min. */
object TimerFormat {
    fun describe(durationMs: Long): String {
        val total = Math.round(durationMs / 1000.0)
        val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
        val parts = buildList {
            if (h > 0) add("$h godz.")
            if (m > 0) add("$m min")
            if (s > 0 || isEmpty()) add("$s s")
        }
        return parts.joinToString(" ")
    }

    fun describeMinutes(minutes: Double): String = describe(Math.round(minutes * 60_000))
}

/** Minuty zapisane w tekście kroku („gotuj 15 minut”, „smaż 2–3 min”, „godzinę”, „30 sekund”) → podpowiedź minutnika. Bierze GÓRNĄ wartość przedziału. */
object TimerHints {
    private val range = Regex("(\\d+(?:[.,]\\d+)?)(?:\\s*[-–]\\s*(\\d+(?:[.,]\\d+)?))?\\s*(godz\\w*|h|min\\w*|sek\\w*|s)\\b", RegexOption.IGNORE_CASE)

    /**
     * Czas słowami, bez cyfry: „półtorej godziny”, „pół godziny”, „pół minuty”, „kwadrans”, „godzinę / godziny”.
     * Kolejność od najdłuższych fraz: „półtorej godziny” i „dwie godziny” nie mogą zostać przechwycone przez krótsze „godziny”.
     */
    private val WORD_TIMES: List<Pair<Regex, Double>> = listOf(
        // bez \b: w JDK 19+ \b jest ASCII-owe, a na Androidzie (ICU) Unicode — granicę słowa wyznaczamy jawnie przez \p{L}
        Regex("(?i)(?<!\\p{L})półtorej godziny(?!\\p{L})") to 90.0,
        Regex("(?i)(?<!\\p{L})półtora godziny(?!\\p{L})") to 90.0,
        Regex("(?i)(?<!\\p{L})dwie godziny(?!\\p{L})") to 120.0,
        Regex("(?i)(?<!\\p{L})trzy godziny(?!\\p{L})") to 180.0,
        Regex("(?i)(?<!\\p{L})cztery godziny(?!\\p{L})") to 240.0,
        Regex("(?i)(?<!\\p{L})pół godziny(?!\\p{L})") to 30.0,
        Regex("(?i)(?<!\\p{L})pół minuty(?!\\p{L})") to 0.5,
        Regex("(?i)(?<!\\p{L})kwadrans(?!\\p{L})") to 15.0,
        Regex("(?i)(?<!\\p{L})godzin[ęay](?!\\p{L})") to 60.0
    )

    private fun words(step: String): Double? = WORD_TIMES.firstOrNull { it.first.containsMatchIn(step) }?.second

    /** Minuty do ustawienia na minutniku albo null, gdy krok nie podaje czasu. */
    fun minutesIn(step: String): Double? {
        val m = range.find(step) ?: return words(step)
        val v = (m.groupValues[2].ifEmpty { m.groupValues[1] }).replace(',', '.').toDoubleOrNull() ?: return null
        val unit = m.groupValues[3].lowercase()
        val minutes = when {
            unit.startsWith("godz") || unit == "h" -> v * 60.0
            unit.startsWith("sek") || unit == "s" -> v / 60.0
            else -> v
        }
        return minutes.takeIf { it > 0.0 && it <= 24 * 60 }
    }
}

/**
 * Stan i logika trybu gotowania: krok po kroku (wstecz/dalej), skalowanie porcji w locie (tylko do wyświetlania — przepis się nie zmienia) i lokalne minutniki.
 * Zegar jest wstrzykiwany (testy); powiadomienie o końcu minutnika planuje warstwa Androida.
 */
class CookingController(private val recipe: RecipeSnapshot, private val clock: () -> Long = System::currentTimeMillis) {
    var stepIndex: Int = 0
        private set
    var portions: Int? = recipe.portions
        private set
    private val timersList = ArrayList<CookingTimer>()
    private var nextTimerId = 1

    val steps: List<String> get() = recipe.steps
    val stepCount: Int get() = recipe.steps.size
    val currentStep: String? get() = recipe.steps.getOrNull(stepIndex)
    val isFirst: Boolean get() = stepIndex <= 0
    val isLast: Boolean get() = stepIndex >= stepCount - 1
    val timers: List<CookingTimer> get() = timersList.toList()

    /** Składniki z gramaturami dla wybranej liczby porcji (bez zmiany przepisu). */
    fun ingredients(): List<IngredientRef> {
        val p = portions ?: return recipe.ingredients
        return RecipeScaling.scale(recipe, p)?.ingredients ?: recipe.ingredients
    }

    /** Krótki tekst listy składników do przeczytania przez lektora (TTS). */
    fun ingredientsSpeech(): String {
        val list = ingredients()
        if (list.isEmpty()) return "Ten przepis nie ma zapisanych składników."
        val header = portions?.let { p -> "Składniki dla $p porcji: " } ?: "Składniki: "
        return header + list.joinToString(", ") { i ->
            val g = com.bioos.domain.format.PolishNumbers.trimmed(i.grams)
            "${i.name} $g gramów"
        } + "."
    }

    /** Podpowiedź minutnika dla bieżącego kroku (null = krok nie podaje czasu). */
    fun timerHint(): Double? = currentStep?.let { TimerHints.minutesIn(it) }

    fun handle(cmd: CookingCommand): CookingEvent = when (cmd) {
        CookingCommand.Next -> if (stepCount == 0) CookingEvent(false, "Ten przepis nie ma kroków.") else if (isLast) CookingEvent(false, "To już ostatni krok.") else { stepIndex++; say() }
        CookingCommand.Previous -> if (isFirst) CookingEvent(false, "To pierwszy krok.") else { stepIndex--; say() }
        CookingCommand.Repeat -> if (stepCount == 0) CookingEvent(false, "Ten przepis nie ma kroków.") else say()
        is CookingCommand.GoTo -> if (cmd.step in 1..stepCount) { stepIndex = cmd.step - 1; say() } else CookingEvent(false, "Nie ma kroku ${cmd.step} (jest $stepCount).")
        is CookingCommand.ScalePortions -> scalePortions(cmd.portions)
        is CookingCommand.StartTimer -> startTimer(cmd)
        is CookingCommand.CancelTimer -> if (timersList.removeAll { it.id == cmd.id }) CookingEvent(true, "Minutnik wyłączony.") else CookingEvent(false, "Nie ma takiego minutnika.")
    }

    private fun say() = CookingEvent(true, "Krok ${stepIndex + 1} z $stepCount: ${currentStep.orEmpty()}")

    private fun scalePortions(n: Int): CookingEvent {
        if (recipe.portions == null) return CookingEvent(false, "Przepis nie ma liczby porcji — nie da się go przeliczyć.")
        if (n !in 1..RecipeScaling.MAX_PORTIONS) return CookingEvent(false, "Liczba porcji: od 1 do ${RecipeScaling.MAX_PORTIONS}.")
        portions = n
        return CookingEvent(true, "Przeliczono składniki na $n ${if (n == 1) "porcję" else "porcji"}.")
    }

    private fun startTimer(c: CookingCommand.StartTimer): CookingEvent {
        if (!c.minutes.isFinite() || c.minutes <= 0.0) return CookingEvent(false, "Czas minutnika: od chwili do 24 godzin.")
        if (c.minutes > MAX_TIMER_MINUTES) return CookingEvent(false,
            "Minutnik działa najwyżej 24 godziny — podano ${TimerFormat.describeMinutes(c.minutes)}. Nie ustawiono minutnika.")
        val step = c.stepNumber ?: (stepIndex + 1).takeIf { stepCount > 0 }
        val label = step?.let { "Krok $it" } ?: "Minutnik"
        val t = CookingTimer(nextTimerId++, label, step, clock(), Math.round(c.minutes * 60_000))
        timersList += t
        // opis z czasu trwania (z sekundami): 0,5 min = „30 s”, a nie „1 min”
        return CookingEvent(true, "Minutnik: ${TimerFormat.describe(t.durationMs)} ($label).")
    }

    companion object {
        const val MAX_TIMER_MINUTES = 24 * 60.0
    }

    /** Minutniki, które właśnie się skończyły (zwracane raz). */
    fun collectFinished(): List<CookingTimer> {
        val now = clock()
        val done = timersList.filter { it.isDone(now) }
        timersList.removeAll(done)
        return done
    }
}
